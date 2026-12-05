package chat.simplex.common.model

import androidx.compose.runtime.mutableStateOf
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.platform.Log
import chat.simplex.common.platform.TAG
import chat.simplex.common.platform.appPlatform
import chat.simplex.common.platform.chatModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.net.URL
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.*

// Shapat directory: each profile has a code (permanent, can be replaced) and a name (a mask over the code).
// Both resolve to the profile's contact address; a contact request still needs the owner's approval.
// The API certificate is pinned, so only our directory gets the token.
object SapatDirectory {
  private const val API = "https://dir.shapat.app:5224/api/v1/"
  private const val CERT_SHA256 = "A1163DA99BC420B89569B67E9030C825AEBF45EB6B1321E7549C9465943DF386"
  private const val HEARTBEAT_EVERY_MS = 24 * 3600 * 1000L
  const val TLD = "simplex"

  @Serializable
  data class Entry(
    val token: String,
    val code: String,
    val name: String? = null,
    val reserved: Boolean = false,
    val reservableAt: Long = 0,
    val canReserve: Boolean = false,
    val address: String? = null,
    val checkedAt: Long = 0,
    val chosen: Boolean = false,
  )

  private val NAME_RE = Regex("^[a-z][a-z0-9-]{2,31}$")
  private val TEMPORARY_NAME_RE = Regex("^[a-z]+-[0-9]{5}$")

  fun validName(name: String): Boolean = NAME_RE.matches(name)

  /** The directory gives each new profile a temporary name (a word and 5 digits); the user has to choose their own. */
  fun nameChosen(e: Entry?): Boolean {
    val name = e?.name ?: return false
    return e.chosen || !TEMPORARY_NAME_RE.matches(name)
  }

  // Profiles created with a directory name as their display name: the name is claimed for them once the chat runs.
  private fun claims(): Set<String> = (appPrefs.sapatClaimName.get() ?: "").split(",").filter { it.isNotEmpty() }.toSet()
  fun claimOnStart(userId: Long) = appPrefs.sapatClaimName.set((claims() + userId.toString()).joinToString(","))
  fun wantsClaim(userId: Long): Boolean = userId.toString() in claims()
  fun clearClaim(userId: Long) = appPrefs.sapatClaimName.set((claims() - userId.toString()).joinToString(",").ifEmpty { null })

  class DirectoryError(val error: String, val status: Int? = null) : Exception(error)

  private val json = Json { ignoreUnknownKeys = true }

  private fun entries(): MutableMap<String, Entry> =
    runCatching { json.decodeFromString<Map<String, Entry>>(appPrefs.sapatDirectory.get() ?: "{}").toMutableMap() }
      .getOrElse { mutableMapOf() }

  fun entry(userId: Long): Entry? = entries()[userId.toString()]

  /** The token, name and code live in Shapat on the phone, next to the profile they belong to. A desktop keeps none:
   * linked to a phone it would register the phone's profile a second time (a new temporary name and code for the same
   * address) and claim that temporary name on the phone. */
  fun managedHere(android: Boolean, rh: Long?): Boolean = android && rh == null
  fun managedHere(rh: Long?): Boolean = managedHere(appPlatform.isAndroid, rh)

  /** The entry to show for the current profile: on a desktop there is none, see [managedHere]. */
  fun shownEntry(userId: Long, rh: Long?): Entry? = if (managedHere(rh)) entry(userId) else null

  /** The name the profile claims in its contact card: what a linked desktop can show instead of the phone's entry. */
  fun claimedName(user: User?): String? = user?.profile?.contactDomain?.shortName

  /** Changes with each saved entry, for the screens that show the name and code. */
  val saved = mutableStateOf(0)

  private fun save(userId: Long, e: Entry) {
    val all = entries()
    all[userId.toString()] = e
    appPrefs.sapatDirectory.set(json.encodeToString(all))
    saved.value += 1
  }

  fun forget(userId: Long) {
    val all = entries()
    all.remove(userId.toString())
    appPrefs.sapatDirectory.set(json.encodeToString(all))
    saved.value += 1
  }

  private val registering = Mutex()

  /** Registers the current profile once, keeps its address up to date and sends the daily heartbeat. */
  suspend fun ensureRegistered(rh: Long?, refresh: Boolean = false): Entry? = registering.withLock {
    if (!managedHere(rh)) return@withLock null
    val userId = chatModel.currentUser.value?.userId ?: return@withLock null
    val address = currentAddress(rh) ?: return@withLock null
    val existing = entry(userId)
    try {
      val updated = when {
        existing == null -> register(userId, address)
        existing.address != address -> update(rh, userId, "address", buildJsonObject { put("address", address) }, address = address)
        refresh || System.currentTimeMillis() - existing.checkedAt > HEARTBEAT_EVERY_MS ->
          update(rh, userId, "heartbeat", buildJsonObject { }, address = address)
        else -> existing
      }
      claimName(rh, userId, updated.name)
      updated
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e(TAG, "SapatDirectory.ensureRegistered: ${e.message}")
      entry(userId)
    }
  }

  // The core accepts a contact request by name only when the profile behind the address claims the same name.
  // shortcut: only the name is claimed, a code alone does not resolve to a confirmed contact.
  private suspend fun claimName(rh: Long?, userId: Long, name: String?) {
    if (name == null) return
    val user = chatModel.currentUser.value?.takeIf { it.userId == userId && it.remoteHostId == rh } ?: return
    val domain = "$name.$TLD"
    if (user.profile.contactDomain?.domain == domain) return
    // shortcut: apiSetUserDomain shows the core's error as an alert, kept while the name claim is being verified on devices
    try {
      val u = chatModel.controller.apiSetUserDomain(rh, domain, userId = userId)
      withContext(Dispatchers.Main) {
        if (chatModel.remoteHostId() == rh) chatModel.updateUser(u)
      }
    } catch (e: Exception) {
      Log.e(TAG, "SapatDirectory.claimName: ${e.message}")
    }
  }

  private suspend fun register(userId: Long, address: String): Entry {
    val r = post("register", buildJsonObject { put("address", address) }, null)
    return fromStatus(r, r["token"]!!.jsonPrimitive.content, address).also { save(userId, it) }
  }

  suspend fun setName(userId: Long, name: String): Entry? = registering.withLock {
    val rh = chatModel.remoteHostId()
    if (!managedHere(rh)) throw DirectoryError("onPhone")
    if (chatModel.currentUser.value?.userId != userId) throw DirectoryError("noProfile")
    val normalized = name.trim().lowercase()
    val updated = update(rh, userId, "name", buildJsonObject { put("name", normalized) }, chosen = true)

    claimName(rh, userId, updated.name)
    val user = chatModel.currentUser.value?.takeIf { it.userId == userId && it.remoteHostId == rh }
      ?: throw DirectoryError("noProfile")
    val displayName = updated.name ?: throw DirectoryError("badName")
    if (user.profile.displayName != displayName) {
      val profile = user.profile.toProfile().copy(displayName = displayName)
      val result = chatModel.controller.apiUpdateProfile(rh, profile, userId = userId) ?: return@withLock null
      withContext(Dispatchers.Main) {
        if (chatModel.currentUser.value?.let { it.userId == userId && it.remoteHostId == rh } == true) {
          chatModel.updateCurrentUser(rh, result.first)
        }
      }
    }
    updated
  }

  suspend fun reserveName(userId: Long): Entry = registering.withLock {
    update(chatModel.remoteHostId(), userId, "reserve", buildJsonObject { })
  }

  suspend fun newCode(userId: Long): Entry = registering.withLock {
    update(chatModel.remoteHostId(), userId, "rotate", buildJsonObject { })
  }

  private suspend fun update(rh: Long?, userId: Long, op: String, body: JsonObject, chosen: Boolean = false, address: String? = null): Entry {
    if (!managedHere(rh)) throw DirectoryError("onPhone")
    val existing = entry(userId) ?: throw DirectoryError("noProfile")
    val updatedAddress = address ?: existing.address

    suspend fun send(e: Entry): Entry {
      val r = try {
        post(op, body, e.token)
      } catch (err: DirectoryError) {
        if (err.status == 404 && err.error == "noProfile") forget(userId)
        throw err
      }
      return fromStatus(r, e.token, updatedAddress ?: e.address, chosen || e.chosen).also { save(userId, it) }
    }

    return try {
      send(existing)
    } catch (err: DirectoryError) {
      if (err.status != 404 || err.error != "noProfile") throw err
      val registrationAddress = updatedAddress ?: run {
        val user = chatModel.currentUser.value
        if (user?.userId != userId || user.remoteHostId != rh) throw err
        currentAddress(rh) ?: throw err
      }
      val registered = register(userId, registrationAddress)
      if (op == "address" || op == "heartbeat") return registered
      try {
        send(registered)
      } finally {
        claimName(rh, userId, entry(userId)?.name)
      }
    }
  }

  /** What the core resolves: a name or a code, as a contact name in the directory's top-level part. */
  fun connectTarget(input: String): String? {
    val typed = input.trim().removePrefix("@").lowercase().removeSuffix(".$TLD")
    // a code is shown and read in groups of three, with hyphens or spaces between them
    val s = if (typed.any { it.isDigit() } && typed.all { it.isDigit() || it == '-' || it == ' ' }) typed.filter { it.isDigit() } else typed
    val ok = Regex("^[a-z0-9][a-z0-9-]{2,31}$").matches(s)
    return if (ok) "@$s.$TLD" else null
  }

  private fun fromStatus(r: JsonObject, token: String, address: String?, chosen: Boolean = false): Entry =
    Entry(
      token = token,
      code = r["code"]!!.jsonPrimitive.content,
      name = r["name"]?.jsonPrimitive?.contentOrNull,
      reserved = r["reserved"]?.jsonPrimitive?.booleanOrNull ?: false,
      reservableAt = r["reservableAt"]?.jsonPrimitive?.longOrNull ?: 0,
      canReserve = r["canReserve"]?.jsonPrimitive?.booleanOrNull ?: false,
      address = address,
      checkedAt = System.currentTimeMillis(),
      chosen = chosen,
    )

  private suspend fun currentAddress(rh: Long?): String? {
    val link = chatModel.controller.apiGetUserAddressRec(rh)?.connLinkContact ?: createAddressSilently(rh)
    if (link != null) applyAccept(rh)
    return link?.connShortLink ?: link?.connFullLink
  }

  /** The address settings to set, or null when they already are as the user wants them. */
  fun acceptSettings(current: AddressSettings, manualAccept: Boolean): AddressSettings? = when {
    manualAccept && current.autoAccept != null -> current.copy(autoAccept = null)
    !manualAccept && current.autoAccept == null -> current.copy(autoAccept = AutoAccept(acceptIncognito = false))
    else -> null
  }

  // By default the user approves requests sent via their name or code.
  suspend fun applyAccept(rh: Long?) {
    val rec = chatModel.controller.apiGetUserAddressRec(rh) ?: return
    val settings = acceptSettings(rec.addressSettings, appPrefs.sapatManualAccept.get()) ?: return
    val updated = chatModel.controller.apiSetUserAddressSettings(rh, settings)
    if (updated != null) chatModel.userAddress.value = updated
  }

  // No alerts: this runs in the background on start; a failure is retried on the next start.
  private suspend fun createAddressSilently(rh: Long?): CreatedConnLink? {
    val userId = chatModel.currentUser.value?.userId ?: return null
    val r = chatModel.controller.sendCmd(rh, CC.ApiCreateMyAddress(userId))
    return if (r is API.Result && r.res is CR.UserContactLinkCreated) r.res.connLinkContact else null
  }

  private suspend fun post(op: String, body: JsonObject, token: String?): JsonObject = withContext(Dispatchers.IO) {
    val conn = URL(API + op).openConnection() as HttpsURLConnection
    conn.sslSocketFactory = pinnedContext.socketFactory
    conn.hostnameVerifier = HostnameVerifier { _, _ -> true } // the pinned certificate is the check
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    conn.requestMethod = "POST"
    conn.doOutput = true
    conn.setRequestProperty("Content-Type", "application/json")
    if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
    conn.outputStream.use { it.write(body.toString().toByteArray()) }
    val code = conn.responseCode
    val text = (if (code < 400) conn.inputStream else conn.errorStream)?.use { it.readBytes().decodeToString() } ?: "{}"
    val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { JsonObject(emptyMap()) }
    if (code >= 400) throw DirectoryError(obj["error"]?.jsonPrimitive?.contentOrNull ?: "http$code", status = code)
    obj
  }

  private val pinnedContext: SSLContext by lazy {
    val tm = object : X509TrustManager {
      override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw java.security.cert.CertificateException()
      override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw java.security.cert.CertificateException("no certificate")
        val fp = MessageDigest.getInstance("SHA-256").digest(leaf.encoded).joinToString("") { "%02X".format(it) }
        if (fp != CERT_SHA256) throw java.security.cert.CertificateException("directory certificate mismatch")
      }
      override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
  }
}
