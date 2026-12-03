package chat.simplex.common.views.usersettings

import SectionBottomSpacer
import SectionDividerSpaced
import SectionItemViewSpaceBetween
import SectionTextFooter
import SectionView
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import chat.simplex.common.model.ChatModel
import chat.simplex.common.platform.ColumnWithScrollBar
import chat.simplex.common.platform.appPlatform
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.database.DatabaseView
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.usersettings.networkAndServers.toggleSocksProxyAlert
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource

// Shapat: two styles — Terminal (the default, always dark) and Classic, which has a light (paper terminal)
// and a dark (Commodore 64) theme or follows the phone.
@Composable
fun SapatThemeView() {
  val current = remember { ChatModel.controller.appPrefs.currentTheme.state }
  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.sapat_theme))
    // Terminal is the default; installs that stored the old "C" (Midnight and gold) read as Terminal too
    val style = if (sapatStyleIsClassic(remember { ChatModel.controller.appPrefs.sapatStyle.state }.value)) SAPAT_STYLE_CLASSIC else SAPAT_STYLE_TERMINAL
    SectionView(stringResource(MR.strings.sapat_style)) {
      listOf(SAPAT_STYLE_TERMINAL to MR.strings.sapat_style_terminal, SAPAT_STYLE_CLASSIC to MR.strings.sapat_style_a).forEach { (st, label) ->
        SectionItemViewSpaceBetween({
          ChatModel.controller.appPrefs.sapatStyle.set(st)
          ThemeManager.applyTheme(current.value ?: DefaultTheme.SYSTEM_THEME_NAME)
        }) {
          Text(stringResource(label))
          if (style == st) {
            Icon(painterResource(MR.images.ic_check), null, tint = MaterialTheme.colors.primary)
          }
        }
      }
    }
    SectionTextFooter(stringResource(MR.strings.sapat_style_footer))
    if (style == SAPAT_STYLE_CLASSIC) SectionView {
      listOf(
        DefaultTheme.SYSTEM_THEME_NAME to MR.strings.theme_system,
        DefaultTheme.LIGHT.themeName to MR.strings.theme_light,
        DefaultTheme.DARK.themeName to MR.strings.theme_dark,
      ).forEach { (name, label) ->
        SectionItemViewSpaceBetween({ ThemeManager.applyTheme(name) }) {
          Text(stringResource(label))
          if ((current.value ?: DefaultTheme.SYSTEM_THEME_NAME) == name) {
            Icon(painterResource(MR.images.ic_check), null, tint = MaterialTheme.colors.primary)
          }
        }
      }
    }
    // the light/dark choice exists only in Classic; Terminal is always dark
    if (style == SAPAT_STYLE_CLASSIC) SectionTextFooter(stringResource(MR.strings.sapat_theme_footer))
    SectionBottomSpacer()
  }
}

// Shapat: what most people never need — incognito, Tor, the database.
@Composable
fun SapatAdvancedView(chatModel: ChatModel, showSettingsModal: (@Composable (ChatModel) -> Unit) -> (() -> Unit), stopped: Boolean) {
  val incognito = remember { chatModel.controller.appPrefs.incognito.state }
  val useTor = remember { mutableStateOf(chatModel.controller.appPrefs.networkUseSocksProxy.get()) }
  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.sapat_advanced))
    SectionView {
      PreferenceToggle(stringResource(MR.strings.incognito), disabled = stopped, checked = incognito.value) {
        chatModel.controller.appPrefs.incognito.set(it)
      }
    }
    SectionTextFooter(stringResource(MR.strings.sapat_incognito_footer))
    SectionDividerSpaced()
    SectionView {
      PreferenceToggle(stringResource(MR.strings.sapat_use_tor), disabled = stopped, checked = useTor.value) { enable ->
        toggleSocksProxyAlert(enable, chatModel.controller.appPrefs.networkProxy.get().port) { useTor.value = it }
      }
    }
    SectionTextFooter(stringResource(MR.strings.sapat_use_tor_footer))
    SectionDividerSpaced()
    SectionView {
      SettingsActionItem(painterResource(MR.images.ic_database), stringResource(MR.strings.your_chat_database), showSettingsModal { DatabaseView() }, disabled = stopped)
    }
    SectionBottomSpacer()
  }
}
