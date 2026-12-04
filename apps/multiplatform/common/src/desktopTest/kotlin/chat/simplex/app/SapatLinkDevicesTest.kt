package chat.simplex.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import chat.simplex.common.views.helpers.LocalAppBarHandler
import chat.simplex.common.views.helpers.rememberAppBarHandler
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.simplexWindowState
import chat.simplex.common.ui.theme.SimpleXTheme
import chat.simplex.common.views.usersettings.SettingsLayout
import kotlin.test.BeforeTest
import kotlin.test.Test

// Shapat: linking a phone and a computer must be reachable from the settings (bottom-left gear) in every style.
// The Terminal style (the default) has no avatar that opens the profile picker, where upstream keeps this entry.
@OptIn(ExperimentalTestApi::class)
class SapatLinkDevicesTest {
  @BeforeTest
  fun setUp() {
    simplexWindowState.windowState = WindowState(size = DpSize(390.dp, 844.dp))
  }

  private fun settingsHaveLinkEntry(style: String) {
    val saved = appPrefs.sapatStyle.get()
    appPrefs.sapatStyle.set(style)
    try {
      runComposeUiTest {
        setContent {
          CompositionLocalProvider(LocalAppBarHandler provides rememberAppBarHandler()) { SimpleXTheme {
            SettingsLayout(
              stopped = false, encrypted = false, passphraseSaved = false, setPerformLA = {},
              showModal = { {} }, showSettingsModal = { {} }, showSettingsModalWithSearch = {}, showCustomModal = { {} },
              showVersion = {}, withAuth = { _, _, _ -> }, versionInfo = "7.1.5" to 176,
            )
          } }
        }
        // desktop tests run as the desktop app: "Link a mobile" (Android shows "Use from desktop")
        onNodeWithText("Link a mobile").assertExists().assertIsEnabled()
      }
    } finally {
      appPrefs.sapatStyle.set(saved)
    }
  }

  @Test
  fun terminalSettingsShowLinkAMobile() = settingsHaveLinkEntry("K")

  @Test
  fun classicSettingsShowLinkAMobile() = settingsHaveLinkEntry("A")
}
