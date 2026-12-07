package chat.simplex.common.model

import chat.simplex.common.model.ChatModel.controller
import chat.simplex.common.platform.Log
import chat.simplex.common.platform.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant

// Shapat home: the filters above the chat list
enum class HomeFilter { All, Unread, Favourites, Groups }

// The engine has no archive and no pinned chats; both are chat tags (lists) with reserved names,
// so a linked desktop sees the same archive and the same pinned chats.
object ShapatTags {
  const val ARCHIVED = "Archived"
  const val PINNED = "Pinned"
  const val MAX_PINNED = 3

  fun tagId(userTags: List<ChatTag>, text: String): Long? = userTags.firstOrNull { it.chatTagText == text }?.chatTagId

  fun has(chat: Chat, tagId: Long?): Boolean = tagId != null && chat.chatInfo.chatTags?.contains(tagId) == true

  fun isArchived(chat: Chat): Boolean = has(chat, tagId(ChatModel.userTags.value, ARCHIVED))
  fun isPinned(chat: Chat): Boolean = has(chat, tagId(ChatModel.userTags.value, PINNED))

  // the chats a filter shows, pinned first (in the order of the list), archived ones left out
  fun homeChats(chats: List<Chat>, filter: HomeFilter, query: String, archivedTag: Long?, pinnedTag: Long?, openChatId: String? = null): List<Chat> {
    val q = query.trim().lowercase()
    val shown = chats.filter { chat ->
      val cInfo = chat.chatInfo
      if (cInfo.chatDeleted || cInfo.contactCard) return@filter false
      if (q.isNotEmpty()) return@filter when (cInfo) {
        is ChatInfo.Direct -> cInfo.anyNameContains(q)
        is ChatInfo.Group -> cInfo.anyNameContains(q)
        is ChatInfo.Local -> cInfo.anyNameContains(q)
        is ChatInfo.ContactRequest -> cInfo.anyNameContains(q)
        is ChatInfo.ContactConnection -> cInfo.contactConnection.localAlias.lowercase().contains(q)
        is ChatInfo.InvalidJSON -> false
      }
      if (has(chat, archivedTag) && chat.id != openChatId) return@filter false
      when (filter) {
        HomeFilter.All -> cInfo !is ChatInfo.Local
        HomeFilter.Unread -> chat.unreadTag || cInfo is ChatInfo.ContactRequest
        HomeFilter.Favourites -> cInfo.chatSettings?.favorite == true
        HomeFilter.Groups -> cInfo is ChatInfo.Group && cInfo.groupInfo.businessChat == null
      }
    }
    val (pinned, rest) = shown.partition { has(it, pinnedTag) }
    return pinned + rest
  }

  fun archivedChats(chats: List<Chat>, archivedTag: Long?): List<Chat> =
    if (archivedTag == null) emptyList() else chats.filter { has(it, archivedTag) && !it.chatInfo.chatDeleted }

  fun withTag(current: List<Long>?, tagId: Long, on: Boolean): List<Long> {
    val ids = current.orEmpty()
    return if (on) (if (ids.contains(tagId)) ids else ids + tagId) else ids - tagId
  }

  private suspend fun ensureTag(rh: Long?, text: String): Long? {
    tagId(ChatModel.userTags.value, text)?.let { return it }
    val tags = controller.apiCreateChatTag(rh, ChatTagData(null, text)) ?: return null
    withContext(Dispatchers.Main) { ChatModel.userTags.value = tags }
    return tagId(tags, text)
  }

  suspend fun set(chat: Chat, text: String, on: Boolean): Boolean {
    val cInfo = chat.chatInfo
    if (cInfo !is ChatInfo.Direct && cInfo !is ChatInfo.Group) return false
    val rh = chat.remoteHostId
    val id = ensureTag(rh, text) ?: return false
    val old = cInfo.chatTags
    val result = controller.apiSetChatTags(rh, cInfo.chatType, cInfo.apiId, withTag(old, id, on)) ?: return false
    withContext(Dispatchers.Main) {
      ChatModel.userTags.value = result.first
      when (cInfo) {
        is ChatInfo.Direct -> ChatModel.chatsContext.updateContact(rh, cInfo.contact.copy(chatTags = result.second))
        is ChatInfo.Group -> ChatModel.chatsContext.updateGroup(rh, cInfo.groupInfo.copy(chatTags = result.second))
        else -> {}
      }
      ChatModel.moveChatTagUnread(chat, old, result.second)
    }
    return true
  }

  suspend fun setArchived(chat: Chat, on: Boolean) = set(chat, ARCHIVED, on)

  suspend fun setPinned(chat: Chat, on: Boolean): Boolean {
    if (on == isPinned(chat)) return true
    if (on) {
      val pinnedId = tagId(ChatModel.userTags.value, PINNED)
      val count = ChatModel.chats.value.count { has(it, pinnedId) }
      if (count >= MAX_PINNED) return false
    }
    return set(chat, PINNED, on)
  }
}

// The Calls tab: calls are chat items (sndCall / rcvCall) in direct chats. The core can't list them across chats,
// so the app reads them from the direct chats when the home screen opens and adds the call items it sees after that.
// The log is kept only in memory: names and call times stay in the encrypted database, not in the app's settings.
data class CallLogEntry(
  val rhId: Long?,
  val userId: Long,
  val chatId: String,
  val contactId: Long,
  val name: String,
  val itemId: Long,
  val incoming: Boolean,
  val status: CICallStatus,
  val duration: Int,
  val ts: Instant,
) {
  val missed: Boolean get() = incoming && (status == CICallStatus.Missed || status == CICallStatus.Rejected)
}

object ShapatCallLog {
  const val MAX = 200

  fun entryOf(rhId: Long?, userId: Long, cInfo: ChatInfo, item: ChatItem): CallLogEntry? {
    if (cInfo !is ChatInfo.Direct) return null
    return when (val c = item.content) {
      is CIContent.SndCall -> CallLogEntry(rhId, userId, cInfo.id, cInfo.contact.contactId, cInfo.chatViewName, item.id, incoming = false, c.status, c.duration, item.meta.itemTs)
      is CIContent.RcvCall -> CallLogEntry(rhId, userId, cInfo.id, cInfo.contact.contactId, cInfo.chatViewName, item.id, incoming = true, c.status, c.duration, item.meta.itemTs)
      else -> null
    }
  }

  // one entry per call item, the newest state wins; newest call first
  fun merge(log: List<CallLogEntry>, e: CallLogEntry): List<CallLogEntry> =
    (listOf(e) + log.filterNot { it.rhId == e.rhId && it.userId == e.userId && it.chatId == e.chatId && it.itemId == e.itemId })
      .sortedByDescending { it.ts }
      .take(MAX)

  val entries = androidx.compose.runtime.mutableStateOf<List<CallLogEntry>>(emptyList())

  fun observe(rhId: Long?, userId: Long, cInfo: ChatInfo, item: ChatItem) {
    val e = entryOf(rhId, userId, cInfo, item) ?: return
    entries.value = merge(entries.value, e)
  }

  fun forUser(rhId: Long?, userId: Long?): List<CallLogEntry> = entries.value.filter { it.rhId == rhId && it.userId == userId }

  private val filled = mutableSetOf<String>()

  // once per profile and app start: the calls already in the direct chats (the last 300 items of each).
  // Only chats the core returns for this very user count; a pass with errors is tried again next time.
  suspend fun backfill(rh: Long?, user: User) {
    val key = "${rh ?: 0}:${user.userId}"
    if (key in filled) return
    val contacts = ChatModel.chats.value.mapNotNull { it.chatInfo as? ChatInfo.Direct }.filter { !it.contact.chatDeleted }
    var complete = true
    for (c in contacts) {
      val r = controller.sendCmd(rh, CC.ApiGetChat(ChatType.Direct, c.apiId, null, null, ChatPagination.Last(300), ""), log = false)
      val res = (r as? API.Result)?.res as? CR.ApiChat
      if (res == null || res.user.userId != user.userId) { complete = false; continue }
      val found = res.chat.chatItems.mapNotNull { entryOf(rh, user.userId, c, it) }
      if (found.isNotEmpty()) withContext(Dispatchers.Main) {
        var log = entries.value
        found.forEach { log = merge(log, it) }
        entries.value = log
      }
    }
    if (complete && ChatModel.currentUser.value?.userId == user.userId) filled.add(key)
  }
}
