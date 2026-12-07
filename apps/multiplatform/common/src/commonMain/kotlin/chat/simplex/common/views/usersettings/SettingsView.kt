package chat.simplex.common.views.usersettings

import SectionBottomSpacer
import itemHPadding
import SectionItemView
import SectionDividerSpaced
import SectionTextFooter
import SectionView
import TextIconSpaced
import androidx.compose.desktop.ui.tooling.preview.Preview
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import chat.simplex.common.model.*
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.badges.currentShownBadge
import chat.simplex.common.views.database.DatabaseView
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.migration.MigrateFromDeviceView
import chat.simplex.common.views.onboarding.GetStakeView
import chat.simplex.common.views.onboarding.SimpleXInfo
import chat.simplex.common.views.onboarding.WhatsNewView
import chat.simplex.common.views.onboarding.crowdfundingAvailable
import chat.simplex.common.views.remote.ConnectDesktopView
import chat.simplex.common.views.remote.ConnectMobileView
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.capitalize
import chat.simplex.common.views.usersettings.networkAndServers.NetworkAndServersView
import chat.simplex.res.*

@Composable
fun SettingsView(chatModel: ChatModel, setPerformLA: (Boolean) -> Unit, close: () -> Unit) {
  val stopped = chatModel.chatRunning.value == false
  val showSettingsModal: (@Composable (ChatModel) -> Unit) -> (() -> Unit) = { modalView -> { ModalManager.start.showModal(settings = true, cardScreen = true) { modalView(chatModel) } } }
  SettingsLayout(
    stopped,
    chatModel.chatDbEncrypted.value == true,
    remember { chatModel.controller.appPrefs.storeDBPassphrase.state }.value,
    setPerformLA = setPerformLA,
    showModal = { modalView -> { ModalManager.start.showModal { modalView(chatModel) } } },
    showSettingsModal = showSettingsModal,
    showSettingsModalWithSearch = { modalView ->
      ModalManager.start.showCustomModal { close ->
        val search = rememberSaveable { mutableStateOf("") }
        ModalView(
          { close() },
          cardScreen = true,
          showSearch = true,
          searchAlwaysVisible = true,
          onSearchValueChanged = { search.value = it },
          content = { modalView(chatModel, search) })
      }
    },
    showCustomModal = { modalView -> { ModalManager.start.showCustomModal { close -> modalView(chatModel, close) } } },
    showVersion = {
      ModalManager.start.showModal(cardScreen = true) { VersionInfoView(showSettingsModal, ::doWithAuth) }
    },
    withAuth = ::doWithAuth,
  )
  KeyChangeEffect(chatModel.updatingProgress.value != null) {
    close()
  }
}

val simplexTeamUri =
  "simplex:/a#lrdvu2d8A1GumSmoKb2krQmtKhWXq-tyGpHuM7aMwsw?h=smp6.simplex.im"

val simplexNewsUri =
  "simplex:/c#grcfG3ulVI4Sh6ow33qBsmSk7uEy3gRSl2KkJ5ER6tA?h=smp18.simplex.im"

@Composable
fun SettingsLayout(
  stopped: Boolean,
  encrypted: Boolean,
  passphraseSaved: Boolean,
  setPerformLA: (Boolean) -> Unit,
  showModal: (@Composable (ChatModel) -> Unit) -> (() -> Unit),
  showSettingsModal: (@Composable (ChatModel) -> Unit) -> (() -> Unit),
  showSettingsModalWithSearch: (@Composable (ChatModel, MutableState<String>) -> Unit) -> Unit,
  showCustomModal: (@Composable ModalData.(ChatModel, () -> Unit) -> Unit) -> (() -> Unit),
  showVersion: () -> Unit,
  withAuth: (title: String, desc: String, block: () -> Unit) -> Unit,
  versionInfo: Pair<String, Int?> = appVersionInfo,
) {
  val view = LocalMultiplatformView()
  LaunchedEffect(Unit) {
    hideKeyboard(view)
  }
  val notificationsMode = remember { chatModel.controller.appPrefs.notificationsMode.state }
  val protectScreen = remember { chatModel.controller.appPrefs.privacyProtectScreen.state }
  val me = chatModel.currentUser.value?.displayName ?: "shapat"
  val userId = chatModel.currentUser.value?.userId
  val rh = chatModel.remoteHostId()
  val dirName = remember(userId, rh, SapatDirectory.saved.value) { userId?.let { SapatDirectory.shownEntry(it, rh) } }?.let { it.name ?: it.code }
    ?: SapatDirectory.claimedName(chatModel.currentUser.value) ?: me
  // Shapat: settings as in the usual messenger: your profile on top (name and code), then one row per area
  val back = LocalSettingsBack.current
  val entry = remember(userId, rh, SapatDirectory.saved.value) { userId?.let { SapatDirectory.shownEntry(it, rh) } }
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    chat.simplex.common.views.chatlist.ShapatScreenBar(stringResource(MR.strings.shapat_settings), back)
    ColumnWithScrollBarNoAppBar(Modifier.weight(1f)) {
      Row(
        Modifier.fillMaxWidth().clickable(enabled = !stopped, onClick = showSettingsModal { SapatIdentityView() }).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        val user = chatModel.currentUser.value
        if (user?.image != null) ProfileImage(64.dp, user.image) else chat.simplex.common.views.chatlist.SapatInitials(dirName, 64.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
          Text(dirName, color = KaliName, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(
            if (entry != null) String.format(stringResource(MR.strings.shapat_code_line), entry.code.chunked(3).joinToString("-"))
            else stringResource(if (SapatDirectory.managedHere(rh)) MR.strings.sapat_registering else MR.strings.sapat_code_on_phone),
            color = KaliSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
          )
        }
        IconButton({ chat.simplex.common.views.newchat.openMyQRCode() }, enabled = !stopped) {
          Icon(painterResource(MR.images.ic_qr_code), stringResource(MR.strings.shapat_my_qr), tint = KaliOk)
        }
      }
      Divider(color = KaliLine)
      ShapatSettingsRow(MR.images.ic_vpn_key_filled, stringResource(MR.strings.shapat_account), stringResource(MR.strings.shapat_account_descr), showSettingsModal { SapatIdentityView() }, enabled = !stopped)
      ShapatSettingsRow(MR.images.ic_lock, stringResource(MR.strings.privacy_and_security), stringResource(MR.strings.shapat_privacy_descr), showSettingsModal { PrivacySettingsView(it, showSettingsModal, setPerformLA) }, enabled = !stopped)
      if (appPlatform.isAndroid) {
        Row(Modifier.fillMaxWidth().clickable { chatModel.controller.appPrefs.privacyProtectScreen.set(!protectScreen.value) }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
          Icon(painterResource(MR.images.ic_shield), null, Modifier.size(24.dp), tint = KaliSecondary)
          Spacer(Modifier.width(24.dp))
          Text(stringResource(MR.strings.shapat_block_screenshots), Modifier.weight(1f), color = KaliText, fontSize = 16.sp)
          DefaultSwitch(checked = protectScreen.value, onCheckedChange = { chatModel.controller.appPrefs.privacyProtectScreen.set(it) })
        }
      }
      ShapatSettingsRow(MR.images.ic_database, stringResource(MR.strings.shapat_chats_backup), stringResource(MR.strings.shapat_chats_backup_descr), showSettingsModal { DatabaseView() }, enabled = !stopped)
      if (appPlatform.isAndroid) {
        ShapatSettingsRow(MR.images.ic_notifications, stringResource(MR.strings.notifications), notificationsMode.value.name.lowercase().replaceFirstChar { it.uppercase() }, showSettingsModal { NotificationsSettingsView(it) }, enabled = !stopped)
      }
      ShapatSettingsRow(MR.images.ic_call, stringResource(MR.strings.settings_audio_video_calls), null, showSettingsModal { CallSettingsView(it, showModal) }, enabled = !stopped)
      ShapatSettingsRow(MR.images.ic_devices, stringResource(MR.strings.shapat_linked_devices), linkDevicesLabel(), linkDevicesAction(), enabled = !stopped)
      ShapatSettingsRow(MR.images.ic_smartphone, stringResource(MR.strings.shapat_move_phone), stringResource(MR.strings.shapat_move_phone_descr), {
        withAuth(generalGetString(MR.strings.auth_open_migration_to_another_device), generalGetString(MR.strings.auth_log_in_using_credential)) { ModalManager.fullscreen.showCustomModal { close -> MigrateFromDeviceView(close) } }
      }, enabled = !stopped)
      ShapatSettingsRow(MR.images.ic_settings, stringResource(MR.strings.sapat_advanced), stringResource(MR.strings.shapat_advanced_descr), showSettingsModal { SapatAdvancedView(it, showSettingsModal, stopped) })
      if (appPlatform.isAndroid) {
        ShapatSettingsRow(MR.images.ic_add_link, stringResource(MR.strings.shapat_invite_friend), null, { chat.simplex.common.views.chatlist.openInviteContacts() }, enabled = !stopped)
      }
      ShapatSettingsRow(MR.images.ic_help, stringResource(MR.strings.shapat_help), null, showSettingsModal { HelpView(chatModel.currentUser.value?.displayName ?: "") })
      // Shapat: developer tools only in test builds
      if (appPlatform.isAndroid && chatModel.controller.appPrefs.developerTools.get()) {
        AdvancedSettingsAppSection(showSettingsModal, withAuth)
      }
      AppShutdownItem()
      Text(
        "Shapat $SAPAT_RELEASE · " + versionInfo.first,
        Modifier.fillMaxWidth().clickable(onClick = showVersion).padding(vertical = 20.dp),
        color = KaliMuted, fontSize = 13.sp, textAlign = TextAlign.Center
      )
    }
  }
}

@Composable
fun ShapatSettingsRow(icon: dev.icerock.moko.resources.ImageResource, title: String, subtitle: String?, onClick: () -> Unit, enabled: Boolean = true) {
  Row(
    Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(painterResource(icon), null, Modifier.size(24.dp), tint = if (enabled) KaliSecondary else KaliMuted)
    Spacer(Modifier.width(24.dp))
    Column(Modifier.weight(1f)) {
      Text(title, color = if (enabled) KaliText else KaliMuted, fontSize = 16.sp)
      if (subtitle != null) Text(subtitle, color = KaliMuted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
  }
}

// Set by the screen that opens the settings, so the key bar can close them
val LocalSettingsBack = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
fun ConfigSection(name: String) {
  SapatLabel(name, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp))
}

@Composable
fun HelpAndSupportView(
  chatModel: ChatModel,
  showModal: (@Composable (ChatModel) -> Unit) -> (() -> Unit),
  showCustomModal: (@Composable ModalData.(ChatModel, () -> Unit) -> Unit) -> (() -> Unit),
) {
  val uriHandler = LocalUriHandler.current
  val stopped = chatModel.chatRunning.value == false
  val userDisplayName = chatModel.currentUser.value?.displayName ?: ""
  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.help_and_support))

    SectionView(stringResource(MR.strings.settings_section_title_help)) {
      SettingsActionItem(painterResource(MR.images.ic_help), stringResource(MR.strings.how_to_use_simplex_chat), showModal { HelpView(userDisplayName) }, disabled = stopped)
      SettingsActionItem(painterResource(MR.images.ic_info), stringResource(MR.strings.about_simplex_chat), showModal { SimpleXInfo(it, onboarding = false) })
    }
    SectionDividerSpaced()


    SectionView(stringResource(MR.strings.settings_section_title_support_project)) {
      if (!platform.androidIsPlayStoreBuild) {
        ContributeItem(uriHandler)
      }
      if (appPlatform.isAndroid) {
        RateAppItem(uriHandler)
      }
      StarOnGithubItem(uriHandler)
    }
    SectionBottomSpacer()
  }
}

// Shapat: phone <-> computer linking. Upstream shows it only in the profile picker, so it is also here, in [devices].
@Composable
fun linkDevicesLabel(): String =
  if (appPlatform.isAndroid) {
    generalGetString(MR.strings.settings_section_title_use_from_desktop).lowercase().capitalize(Locale.current)
  } else {
    generalGetString(if (remember { chatModel.remoteHosts }.isEmpty()) MR.strings.link_a_mobile else MR.strings.linked_mobiles)
  }

fun linkDevicesAction(): () -> Unit =
  if (appPlatform.isAndroid) {{ ModalManager.start.showCustomModal { close -> ConnectDesktopView(close) } }}
  else {{ ModalManager.start.showModal { ConnectMobileView() } }}

@Composable
fun LinkDevicesItem(stopped: Boolean) {
  if (appPlatform.isAndroid) {
    SettingsActionItem(painterResource(MR.images.ic_desktop), linkDevicesLabel(), {
      ModalManager.start.showCustomModal { close -> ConnectDesktopView(close) }
    }, disabled = stopped)
  } else {
    SettingsActionItem(painterResource(MR.images.ic_smartphone_300), linkDevicesLabel(), {
      ModalManager.start.showModal { ConnectMobileView() }
    }, disabled = stopped)
  }
}

@Composable
expect fun AdvancedSettingsAppSection(
  showSettingsModal: (@Composable (ChatModel) -> Unit) -> (() -> Unit),
  withAuth: (title: String, desc: String, block: () -> Unit) -> Unit,
)

// Shutdown is only available on Android; on desktop the app is closed via the window.
@Composable
expect fun AppShutdownItem()

@Composable private fun DatabaseItem(encrypted: Boolean, saved: Boolean, openDatabaseView: () -> Unit, stopped: Boolean) {
  SectionItemView(openDatabaseView) {
    Row(
      Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
        Icon(
          painterResource(MR.images.ic_database),
          contentDescription = stringResource(MR.strings.chat_data),
          tint = if (encrypted && (appPlatform.isAndroid || !saved)) MaterialTheme.colors.secondary else WarningOrange,
        )
        TextIconSpaced(false)
        Text(stringResource(MR.strings.chat_data))
      }
      if (stopped) {
        Icon(
          painterResource(MR.images.ic_report_filled),
          contentDescription = stringResource(MR.strings.chat_is_stopped),
          tint = Color.Red,
          modifier = Modifier.padding(end = 6.dp)
        )
      }
    }
  }
}

@Composable fun ChatPreferencesItem(showCustomModal: ((@Composable ModalData.(ChatModel, () -> Unit) -> Unit) -> (() -> Unit)), stopped: Boolean) {
  SettingsActionItem(
    painterResource(MR.images.ic_toggle_on),
    stringResource(MR.strings.chat_preferences),
    click = if (stopped) null else ({
      showCustomModal { m, close ->
        PreferencesView(m, m.currentUser.value ?: return@showCustomModal, close)
      }()
    }),
    disabled = stopped
  )
}

@Composable
fun ChatLockItem(
  showSettingsModal: (@Composable (ChatModel) -> Unit) -> (() -> Unit),
  setPerformLA: (Boolean) -> Unit
) {
  val performLA = remember { appPrefs.performLA.state }
  val currentLAMode = remember { ChatModel.controller.appPrefs.laMode }
  SettingsActionItemWithContent(
    click = showSettingsModal { SimplexLockView(ChatModel, currentLAMode, setPerformLA) },
    icon = if (performLA.value) painterResource(MR.images.ic_lock_filled) else painterResource(MR.images.ic_lock),
    text = stringResource(MR.strings.chat_lock),
    iconColor = if (performLA.value) SimplexGreen else MaterialTheme.colors.secondary
  ) {
    Text(if (performLA.value) remember { currentLAMode.state }.value.text else generalGetString(MR.strings.la_mode_off), color = MaterialTheme.colors.secondary)
  }
}

@Composable fun ContributeItem(uriHandler: UriHandler) {
  SectionItemView({ uriHandler.openExternalLink("https://github.com/broceta26/simplex-chat#contribute", linkLabel = "GitHub") }) {
    Icon(
      painterResource(MR.images.ic_keyboard),
      contentDescription = "GitHub",
      tint = MaterialTheme.colors.secondary,
    )
    TextIconSpaced()
    Text(generalGetString(MR.strings.contribute), color = MaterialTheme.colors.primary)
  }
}

@Composable fun RateAppItem(uriHandler: UriHandler) {
  SectionItemView({
    runCatching { uriHandler.openUriCatching("market://details?id=chat.simplex.app") }
      .onFailure { uriHandler.openUriCatching("https://play.google.com/store/apps/details?id=chat.simplex.app") }
  }
  ) {
    Icon(
      painterResource(MR.images.ic_star),
      contentDescription = "Google Play",
      tint = MaterialTheme.colors.secondary,
    )
    TextIconSpaced()
    Text(generalGetString(MR.strings.rate_the_app), color = MaterialTheme.colors.primary)
  }
}

@Composable fun StarOnGithubItem(uriHandler: UriHandler) {
  SectionItemView({ uriHandler.openExternalLink("https://github.com/broceta26/simplex-chat", linkLabel = "GitHub") }) {
    Icon(
      painter = painterResource(MR.images.ic_github),
      contentDescription = "GitHub",
      tint = MaterialTheme.colors.secondary,
    )
    TextIconSpaced()
    Text(generalGetString(MR.strings.star_on_github), color = MaterialTheme.colors.primary)
  }
}

@Composable fun ChatConsoleItem(showTerminal: () -> Unit) {
  SectionItemView(showTerminal) {
    Icon(
      painter = painterResource(MR.images.ic_outline_terminal),
      contentDescription = stringResource(MR.strings.chat_console),
      tint = MaterialTheme.colors.secondary,
    )
    TextIconSpaced()
    Text(stringResource(MR.strings.chat_console))
  }
}

@Composable fun TerminalAlwaysVisibleItem(pref: SharedPreference<Boolean>, onChange: (Boolean) -> Unit) {
  SettingsActionItemWithContent(painterResource(MR.images.ic_engineering), stringResource(MR.strings.terminal_always_visible)) {
    DefaultSwitch(
      checked = remember { pref.state }.value,
      onCheckedChange = onChange,
    )
  }
}

@Composable fun InstallTerminalAppItem(uriHandler: UriHandler) {
  SectionItemView({ uriHandler.openExternalLink("https://github.com/broceta26/simplex-chat", linkLabel = "GitHub") }) {
    Icon(
      painter = painterResource(MR.images.ic_github),
      contentDescription = "GitHub",
      tint = MaterialTheme.colors.secondary,
    )
    TextIconSpaced()
    Text(generalGetString(MR.strings.install_simplex_chat_for_terminal), color = MaterialTheme.colors.primary)
  }
}

@Composable fun ResetHintsItem(unchangedHints: MutableState<Boolean>) {
  SectionItemView({
    resetHintPreferences()
    unchangedHints.value = true
  }, disabled = unchangedHints.value) {
    Icon(
      painter = painterResource(MR.images.ic_lightbulb),
      contentDescription = "Lightbulb",
      tint = MaterialTheme.colors.secondary,
    )
    TextIconSpaced()
    Text(generalGetString(MR.strings.reset_all_hints), color = if (unchangedHints.value) MaterialTheme.colors.secondary else MaterialTheme.colors.primary)
  }
}

private fun resetHintPreferences() {
  appPreferences.hintPreferences.forEach { it.reset() }
}

fun unchangedHintPreferences(): Boolean = appPreferences.hintPreferences.all { it.isUnchanged() }

@Composable
fun AppVersionItem(showVersion: () -> Unit, versionInfo: Pair<String, Int?> = appVersionInfo) {
  SectionItemView(showVersion) { AppVersionText(versionInfo) }
}

@Composable fun AppVersionText(versionInfo: Pair<String, Int?> = appVersionInfo) {
  Text(versionInfo.first + (if (versionInfo.second != null) " (" + versionInfo.second + ")" else ""))
}

@Composable fun ProfilePreview(profileOf: NamedChat, size: Dp = 60.dp, iconColor: Color = MaterialTheme.colors.secondaryVariant, textColor: Color = MaterialTheme.colors.onBackground, stopped: Boolean = false, badge: LocalBadge? = null) {
  ProfileImage(size = size - 10.dp, image = profileOf.image, color = iconColor, modifier = Modifier.centeredIn(size))
  Spacer(Modifier.padding(horizontal = 8.dp))
  Column(Modifier.height(size), verticalArrangement = Arrangement.Center) {
    NameWithBadge(
      profileOf.displayName,
      badge,
      style = MaterialTheme.typography.caption,
      fontWeight = FontWeight.Bold,
      color = if (stopped) MaterialTheme.colors.secondary else textColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis
    )
    if (profileOf.fullName.isNotEmpty() && profileOf.fullName != profileOf.displayName) {
      Text(
        profileOf.fullName,
        Modifier.padding(vertical = 5.dp),
        color = if (stopped) MaterialTheme.colors.secondary else textColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}

@Composable
fun SettingsActionItem(icon: Painter, text: String, click: (() -> Unit)? = null, textColor: Color = Color.Unspecified, iconColor: Color = MaterialTheme.colors.secondary, disabled: Boolean = false, extraPadding: Boolean = false) {
  SectionItemView(click, disabled = disabled, extraPadding = extraPadding) {
    Icon(icon, text, tint = if (disabled) MaterialTheme.colors.secondary else iconColor)
    TextIconSpaced(extraPadding)
    Text(text, color = if (disabled) MaterialTheme.colors.secondary else textColor)
  }
}

@Composable
fun SettingsActionItemWithContent(icon: Painter?, text: String? = null, click: (() -> Unit)? = null, iconColor: Color = MaterialTheme.colors.secondary, textColor: Color = MaterialTheme.colors.onBackground, disabled: Boolean = false, extraPadding: Boolean = false, content: @Composable RowScope.() -> Unit) {
  SectionItemView(
    click,
    extraPadding = extraPadding,
    padding = if (extraPadding && icon != null)
      PaddingValues(start = DEFAULT_PADDING * 1.7f, end = itemHPadding)
    else
      PaddingValues(horizontal = itemHPadding),
    disabled = disabled
  ) {
    if (icon != null) {
      Icon(icon, text, Modifier, tint = if (disabled) MaterialTheme.colors.secondary else iconColor)
      TextIconSpaced(extraPadding)
    }
    if (text != null) {
      val padding = with(LocalDensity.current) { 6.sp.toDp() }
      Text(text, Modifier.weight(1f).padding(vertical = padding), color = if (disabled) MaterialTheme.colors.secondary else textColor)
      Spacer(Modifier.width(DEFAULT_PADDING))
      Row(Modifier.widthIn(max = (windowWidth() - DEFAULT_PADDING * 2) / 2)) {
        content()
      }
    } else {
      Row {
        content()
      }
    }
  }
}

@Composable
fun SettingsPreferenceItem(
  icon: Painter?,
  text: String,
  pref: SharedPreference<Boolean>,
  iconColor: Color = MaterialTheme.colors.secondary,
  enabled: Boolean = true,
  onChange: ((Boolean) -> Unit)? = null,
) {
  SettingsActionItemWithContent(icon, text, iconColor = iconColor,) {
    SharedPreferenceToggle(pref, enabled, onChange)
  }
}

@Composable
fun PreferenceToggle(
  text: String,
  disabled: Boolean = false,
  checked: Boolean,
  onChange: (Boolean) -> Unit = {},
) {
  SettingsActionItemWithContent(null, text, disabled = disabled) {
    DefaultSwitch(
      checked = checked,
      onCheckedChange = onChange,
      enabled = !disabled
    )
  }
}

@Composable
fun PreferenceToggleWithIcon(
  text: String,
  icon: Painter? = null,
  iconColor: Color? = MaterialTheme.colors.secondary,
  disabled: Boolean = false,
  checked: Boolean,
  extraPadding: Boolean = false,
  onChange: (Boolean) -> Unit = {},
) {
  SettingsActionItemWithContent(icon, text, iconColor = iconColor ?: MaterialTheme.colors.secondary, extraPadding = extraPadding) {
    DefaultSwitch(
      checked = checked,
      onCheckedChange = {
        onChange(it)
      },
      enabled = !disabled
    )
  }
}

fun doWithAuth(title: String, desc: String, block: () -> Unit) {
  val requireAuth = chatModel.controller.appPrefs.performLA.get()
  if (!requireAuth) {
    block()
  } else {
    var autoShow = true
    ModalManager.fullscreen.showModalCloseable { close ->
      val onFinishAuth = { success: Boolean ->
        if (success) {
          close()
          block()
        }
      }

      LaunchedEffect(Unit) {
        if (autoShow) {
          autoShow = false
          runAuth(title, desc, onFinishAuth)
        }
      }
      Surface(color = MaterialTheme.colors.background.copy(1f), contentColor = LocalContentColor.current) {
        Box(
          Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center
        ) {
          SimpleButton(
            stringResource(MR.strings.auth_unlock),
            icon = painterResource(MR.images.ic_lock),
            click = {
              runAuth(title, desc, onFinishAuth)
            }
          )
        }
      }
    }
  }
}

private fun runAuth(title: String, desc: String, onFinish: (success: Boolean) -> Unit) {
  authenticate(
    title,
    desc,
    oneTime = true,
    completed = { laResult ->
      onFinish(laResult == LAResult.Success || laResult is LAResult.Unavailable)
    }
  )
}

@Preview/*(
  uiMode = Configuration.UI_MODE_NIGHT_YES,
  showBackground = true,
  name = "Dark Mode"
)*/
@Composable
fun PreviewSettingsLayout() {
  SimpleXTheme {
    SettingsLayout(
      stopped = false,
      encrypted = false,
      passphraseSaved = false,
      setPerformLA = { _ -> },
      showModal = { {} },
      showSettingsModal = { {} },
      showSettingsModalWithSearch = { },
      showCustomModal = { {} },
      showVersion = {},
      withAuth = { _, _, _ -> },
      versionInfo = "7.1" to 172,
    )
  }
}
