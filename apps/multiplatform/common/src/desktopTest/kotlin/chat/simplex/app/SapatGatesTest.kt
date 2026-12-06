package chat.simplex.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import chat.simplex.common.AppLock
import chat.simplex.common.simplexWindowState
import chat.simplex.common.model.AddressSettings
import chat.simplex.common.model.AutoAccept
import chat.simplex.common.model.NetworkProxy
import chat.simplex.common.model.SapatDirectory
import chat.simplex.common.views.usersettings.networkAndServers.socksProxyRunning
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import chat.simplex.common.ui.theme.SimpleXTheme
import chat.simplex.common.views.chatlist.SapatName
import chat.simplex.common.views.helpers.generalGetString
import chat.simplex.common.views.localauth.SapatWipe
import chat.simplex.common.views.localauth.PasscodeView
import chat.simplex.common.views.localauth.SetAppPasscodeView
import chat.simplex.res.*
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Shapat: the app opens only with a PIN, wrong PINs make the user wait unless they chose the wipe, and each profile chooses its name.
@OptIn(ExperimentalTestApi::class)
class SapatGatesTest {
  private fun entry(name: String?, chosen: Boolean = false) = SapatDirectory.Entry(token = "t", code = "123456789", name = name, chosen = chosen)

  @BeforeTest
  fun setUp() {
    // the PIN pad reads the window's orientation
    simplexWindowState.windowState = WindowState(size = DpSize(390.dp, 844.dp))
  }

  @Test
  fun pinIsRequiredOnAndroidUntilItIsSet() {
    assertTrue(AppLock.pinRequired(performLA = false, android = true))
    assertFalse(AppLock.pinRequired(performLA = true, android = true))
    assertFalse(AppLock.pinRequired(performLA = false, android = false))
  }

  @Test
  fun mandatoryPinCanNotBeCancelled() = runComposeUiTest {
    var cancelled = false
    setContent { SimpleXTheme { SetAppPasscodeView(mandatory = true, submit = {}, cancel = { cancelled = true }, close = { cancelled = true }) } }
    // no bottom buttons and no cancel key: the red X only clears the digits
    onAllNodesWithText(generalGetString(MR.strings.cancel_verb)).assertCountEquals(0)
    onAllNodesWithContentDescription(generalGetString(MR.strings.cancel_verb)).assertCountEquals(0)
    // a tty login with the app's own version; the digits go into "PIN:", not "Password:" (that is the database's)
    onNodeWithText("Shapat ${chat.simplex.common.platform.appVersionInfo.first} (tty1)").assertExists()
    onNodeWithText("Shapat 16 (tty1)").assertDoesNotExist()
    for (d in "1379") onNodeWithText(d.toString()).performClick()
    onNodeWithText("PIN: ●●●●").assertExists()
    onAllNodesWithText("Password:", substring = true).assertCountEquals(0)
    onNodeWithContentDescription(generalGetString(MR.strings.clear_verb)).performClick()
    onNodeWithText("PIN: ●●●●").assertDoesNotExist()
    onNodeWithText(generalGetString(MR.strings.new_passcode)).assertExists()
    assertFalse(cancelled)
    // the green check is the submit key, disabled until 4 digits
    onNodeWithContentDescription(generalGetString(MR.strings.save_verb)).assertIsNotEnabled()
    for (d in "1379") onNodeWithText(d.toString()).performClick()
    onNodeWithContentDescription(generalGetString(MR.strings.save_verb)).assertIsEnabled().performClick()
    // the confirmation can be cancelled with the X key, back to the first entry
    onNodeWithText(generalGetString(MR.strings.confirm_passcode)).assertExists()
    onAllNodesWithText(generalGetString(MR.strings.cancel_verb)).assertCountEquals(0)
    onNodeWithContentDescription(generalGetString(MR.strings.cancel_verb)).performClick()
    onNodeWithText(generalGetString(MR.strings.new_passcode)).assertExists()
    onAllNodesWithContentDescription(generalGetString(MR.strings.cancel_verb)).assertCountEquals(0)
    assertFalse(cancelled)
  }

  @Test
  fun optionalPasscodeCanBeCancelled() = runComposeUiTest {
    var cancelled = false
    setContent { SimpleXTheme { SetAppPasscodeView(submit = {}, cancel = { cancelled = true }, close = {}) } }
    onAllNodesWithText(generalGetString(MR.strings.cancel_verb)).assertCountEquals(0)
    onNodeWithContentDescription(generalGetString(MR.strings.cancel_verb)).performClick()
    assertTrue(cancelled)
  }

  @Test
  fun checkKeySubmitsTheEnteredPin() = runComposeUiTest {
    var submitted: String? = null
    var cancelled = false
    val pin = mutableStateOf("")
    setContent {
      SimpleXTheme {
        PasscodeView(pin, generalGetString(MR.strings.la_enter_app_passcode), generalGetString(MR.strings.auth_unlock), generalGetString(MR.strings.submit_passcode),
          submit = { submitted = pin.value }, cancel = { cancelled = true })
      }
    }
    onNodeWithText(generalGetString(MR.strings.la_enter_app_passcode)).assertExists()
    onNodeWithText(generalGetString(MR.strings.auth_unlock)).assertExists()
    onAllNodesWithText(generalGetString(MR.strings.submit_passcode)).assertCountEquals(0)
    for (d in "246") onNodeWithText(d.toString()).performClick()
    onNodeWithContentDescription(generalGetString(MR.strings.submit_passcode)).assertIsNotEnabled()
    onNodeWithText("0").performClick()
    onNodeWithContentDescription(generalGetString(MR.strings.submit_passcode)).assertIsEnabled().performClick()
    assertEquals("2460", submitted)
    onNodeWithContentDescription(generalGetString(MR.strings.cancel_verb)).performClick()
    assertTrue(cancelled)
  }

  @Test
  fun wrongPinsPauseLongerEachTime() {
    assertEquals(listOf(0, 0, 30, 60, 300, 900, 900), (1..7).map { SapatWipe.pauseSeconds(it) })
    assertEquals("0:30", SapatWipe.pauseText(30))
    assertEquals("15:00", SapatWipe.pauseText(900))
  }

  @Test
  fun wrongPinsWipeOnlyWhenTheUserChoseIt() {
    for (wrong in 1..20) assertIs<SapatWipe.WrongPin.Pause>(SapatWipe.afterWrongPin(wrong, wipeOnWrongPin = false))
    assertEquals(30, (SapatWipe.afterWrongPin(3, wipeOnWrongPin = false) as SapatWipe.WrongPin.Pause).seconds)
    assertIs<SapatWipe.WrongPin.Pause>(SapatWipe.afterWrongPin(1, wipeOnWrongPin = true))
    assertIs<SapatWipe.WrongPin.LastAttempt>(SapatWipe.afterWrongPin(2, wipeOnWrongPin = true))
    assertIs<SapatWipe.WrongPin.Wipe>(SapatWipe.afterWrongPin(3, wipeOnWrongPin = true))
  }

  @Test
  fun directoryNames() {
    for (name in listOf("nikola", "ana-2", "abc", "a".repeat(32))) assertTrue(SapatDirectory.validName(name), name)
    for (name in listOf("", "ab", "Nikola", "1nikola", "-ana", "ana maria", "šapat", "a".repeat(33))) assertFalse(SapatDirectory.validName(name), name)
  }

  @Test
  fun temporaryNameIsNotChosen() {
    assertFalse(SapatDirectory.nameChosen(null))
    assertFalse(SapatDirectory.nameChosen(entry(null)))
    assertFalse(SapatDirectory.nameChosen(entry("sova-48213")))
    assertTrue(SapatDirectory.nameChosen(entry("sova-48213", chosen = true)))
    assertTrue(SapatDirectory.nameChosen(entry("nikola")))
  }

  @Test
  fun nameGate() {
    fun check(android: Boolean = true, remote: Boolean = false, hidden: Boolean = false, later: Boolean = false, e: SapatDirectory.Entry? = null, wantsClaim: Boolean = false, displayName: String = "nikola") =
      SapatName.check(android, remote, hidden, later, e, wantsClaim, displayName)
    // a new profile's name is claimed without asking
    assertEquals("nikola", (check(wantsClaim = true) as SapatName.Check.ClaimName).name)
    assertIs<SapatName.Check.ClaimName>(check(wantsClaim = true, e = entry("sova-48213")))
    // an earlier profile, or a display name that can't be a directory name, is asked
    assertIs<SapatName.Check.Ask>(check())
    assertIs<SapatName.Check.Ask>(check(e = entry("sova-48213")))
    assertIs<SapatName.Check.Ask>(check(wantsClaim = true, displayName = "Nikola B"))
    // nothing once the name is chosen, after "continue without a name" in this run, or where the gate doesn't apply
    assertIs<SapatName.Check.Nothing>(check(e = entry("nikola")))
    assertIs<SapatName.Check.Nothing>(check(later = true))
    assertIs<SapatName.Check.Nothing>(check(android = false))
    assertIs<SapatName.Check.Nothing>(check(remote = true))
    assertIs<SapatName.Check.Nothing>(check(hidden = true))
  }

  // The name and code belong to the phone: a desktop, alone or linked to a phone, must not register the phone's
  // profile again (that gave a linked desktop a second, temporary name for the same address).
  @Test
  fun directoryIsKeptOnlyOnThePhone() {
    assertTrue(SapatDirectory.managedHere(android = true, rh = null))
    assertFalse(SapatDirectory.managedHere(android = true, rh = 1))
    assertFalse(SapatDirectory.managedHere(android = false, rh = null))
    assertFalse(SapatDirectory.managedHere(android = false, rh = 1))
    // these tests run as the desktop app
    runBlocking {
      assertNull(SapatDirectory.ensureRegistered(rh = 1, refresh = true))
      assertNull(SapatDirectory.ensureRegistered(rh = null, refresh = true))
    }
    assertNull(SapatDirectory.shownEntry(1, rh = 1))
  }

  // With Tor on and nothing on the proxy port Shapat reaches no server; the check tells the two apart.
  @Test
  fun torProxyCheck() = runBlocking {
    ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { open ->
      assertTrue(socksProxyRunning(NetworkProxy(host = "127.0.0.1", port = open.localPort)))
    }
    val closed = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    assertFalse(socksProxyRunning(NetworkProxy(host = "127.0.0.1", port = closed)))
  }

  // A code is shown in groups of three ("123-456-789" or "123 456 789"): it has to connect as it is read or typed.
  @Test
  fun codeConnectsAsItIsShown() {
    for (code in listOf("123456789", "123-456-789", "123 456 789", " 123-456 789 ")) assertEquals("@123456789.simplex", SapatDirectory.connectTarget(code), code)
  }

  @Test
  fun nameConnects() {
    assertEquals("@nikola.simplex", SapatDirectory.connectTarget("Nikola"))
    assertEquals("@nikola.simplex", SapatDirectory.connectTarget("@nikola "))
    assertEquals("@nikola.simplex", SapatDirectory.connectTarget("@Nikola.Simplex "))
    assertEquals("@ana-2.simplex", SapatDirectory.connectTarget("ana-2"))
    for (bad in listOf("", "ab", "ana maria", "-ana", "ana.b")) assertEquals(null, SapatDirectory.connectTarget(bad), bad)
  }

  @Test
  fun addressRequiresApprovalUnlessAutoAcceptIsEnabled() {
    val manual = AddressSettings(businessAddress = false, autoAccept = null, autoReply = null)
    val auto = manual.copy(autoAccept = AutoAccept(acceptIncognito = false))
    assertEquals(manual, SapatDirectory.acceptSettings(auto, manualAccept = true))
    assertEquals(null, SapatDirectory.acceptSettings(manual, manualAccept = true))
    assertEquals(auto, SapatDirectory.acceptSettings(manual, manualAccept = false))
    assertEquals(null, SapatDirectory.acceptSettings(auto, manualAccept = false))
  }

  // Shapat has one look. Whatever an older version saved (Classic "A", Midnight and gold "C", a light or system theme),
  // every install shows the dark terminal palette, and every chat is a terminal log.
  @Test
  fun terminalIsTheOnlyLook() {
    val prefs = chat.simplex.common.model.ChatController.appPrefs
    val theme = prefs.currentTheme.get()!!
    val settings = chat.simplex.common.platform.settings
    val oldStyle = settings.getStringOrNull("SapatStyle")
    try {
      for (st in listOf("A", "C", "K", null)) for (base in chat.simplex.common.ui.theme.DefaultTheme.entries) {
        if (st == null) settings.remove("SapatStyle") else settings.putString("SapatStyle", st)
        chat.simplex.common.ui.theme.ThemeManager.applyTheme(base.themeName)
        val colors = chat.simplex.common.ui.theme.CurrentColors.value.colors
        assertEquals(chat.simplex.common.ui.theme.KaliColorPalette, colors, "$st in ${base.themeName} uses the terminal palette")
        assertFalse(colors.isLight, "$st in ${base.themeName} is dark")
      }
      assertEquals(chat.simplex.common.model.ChatLayoutMode.Terminal, chat.simplex.common.model.ChatInfo.Direct.sampleData.activeChatLayout(null))
    } finally {
      if (oldStyle == null) settings.remove("SapatStyle") else settings.putString("SapatStyle", oldStyle)
      chat.simplex.common.ui.theme.ThemeManager.applyTheme(theme)
    }
  }

  @Test
  fun lockScreenBannerShowsTheAppVersion() {
    assertEquals("Shapat 7.1.12 (tty1)", chat.simplex.common.views.localauth.ttyBanner("7.1.12"))
    assertEquals("Shapat ${chat.simplex.common.platform.appVersionInfo.first} (tty1)", chat.simplex.common.views.localauth.ttyBanner())
  }
}
