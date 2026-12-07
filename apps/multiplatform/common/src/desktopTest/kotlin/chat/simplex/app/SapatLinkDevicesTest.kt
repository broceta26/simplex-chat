package chat.simplex.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import chat.simplex.common.views.helpers.LocalAppBarHandler
import chat.simplex.common.views.helpers.rememberAppBarHandler
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import chat.simplex.common.simplexWindowState
import chat.simplex.common.ui.theme.SimpleXTheme
import chat.simplex.common.views.usersettings.SettingsLayout
import kotlin.test.BeforeTest
import kotlin.test.Test

// Shapat: linking a phone and a computer must be reachable from the settings ([⚙] config): the home screen has no avatar
// that opens the profile picker, where upstream keeps this entry.
@OptIn(ExperimentalTestApi::class)
class SapatLinkDevicesTest {
  @BeforeTest
  fun setUp() {
    simplexWindowState.windowState = WindowState(size = DpSize(390.dp, 844.dp))
  }

  @Test
  fun settingsShowLinkAMobile() = runComposeUiTest {
    setContent {
      CompositionLocalProvider(LocalAppBarHandler provides rememberAppBarHandler()) { SimpleXTheme {
        SettingsLayout(
          stopped = false, encrypted = false, passphraseSaved = false, setPerformLA = {},
          showModal = { {} }, showSettingsModal = { {} }, showSettingsModalWithSearch = {}, showCustomModal = { {} },
          showVersion = {}, withAuth = { _, _, _ -> }, versionInfo = "7.1.7" to 178,
        )
      } }
    }
    // desktop tests run as the desktop app: the row "Linked devices", with "Link a mobile" under it (Android: "Use from desktop")
    onNodeWithText("Linked devices", substring = true).assertExists().assertHasClickAction()
    onNodeWithText("Link a mobile", substring = true).assertExists()
  }
}
