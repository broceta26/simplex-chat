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
