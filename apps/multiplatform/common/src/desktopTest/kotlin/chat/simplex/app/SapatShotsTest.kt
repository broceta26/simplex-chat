package chat.simplex.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.ModalBottomSheetValue
import androidx.compose.material.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import chat.simplex.common.model.*
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.simplexWindowState
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chat.*
import chat.simplex.common.views.chat.item.LocalBubbleLayout
import chat.simplex.common.views.chat.item.LocalTerminalLayout
import chat.simplex.common.views.chatlist.ShapatHomeView
import chat.simplex.common.views.call.ShapatCallsTab
import chat.simplex.common.views.newchat.ShapatNewChatView
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.localauth.PasscodeView
import chat.simplex.common.views.newchat.AddByNameView
import chat.simplex.common.views.usersettings.LocalSettingsBack
import chat.simplex.common.views.usersettings.SettingsLayout
import chat.simplex.res.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.Instant
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import java.io.File
import java.util.Locale
import java.util.TimeZone
import kotlin.test.Test

// Renders Shapat's screens — the six phone screens of the approved terminal mockups and the desktop two-pane window —
// for review against docs/shapat-terminal-design. Runs only when SAPAT_SHOTS is set.
// Names and messages are made up, as in the mockups.
class SapatShotsTest {
  private val w = 390
  private val h = 844

  private fun profile(name: String) = LocalProfile.sampleData.copy(displayName = name, fullName = "")
  private fun contact(id: Long, name: String) =
    ChatInfo.Direct(Contact.sampleData.copy(contactId = id, localDisplayName = name, profile = profile(name)))
  private fun member(id: Long, name: String) =
    GroupMember.sampleData.copy(groupMemberId = id, memberId = "m$id", localDisplayName = name, memberProfile = GroupMember.sampleData.memberProfile.copy(displayName = name, fullName = ""))
  private val me = member(100, "nikola")
  private val group = ChatInfo.Group(
    GroupInfo.sampleData.copy(groupId = 9, localDisplayName = "fx-ekipa", groupProfile = GroupProfile.sampleData.copy(displayName = "fx-ekipa", fullName = ""),
      membership = me, groupSummary = GroupSummary(currentMembers = 4)),
    groupChatScope = null
  )
  private val ana = contact(2, "ana")

  private fun ts(hm: String) = Instant.parse("2026-12-04T${hm}:00Z").minus(kotlin.time.Duration.parse("1h"))
  private val read = CIStatus.RcvRead()
  private val delivered = CIStatus.SndRcvd(MsgReceiptStatus.Ok, SndCIStatusProgress.Complete)
  private val sent = CIStatus.SndSent(SndCIStatusProgress.Complete)

  private fun rcv(id: Long, text: String, hm: String, m: GroupMember? = null, quote: CIQuote? = null) =
    ChatItem.getSampleData(id = id, dir = if (m != null) CIDirection.GroupRcv(m) else CIDirection.DirectRcv(), ts = ts(hm), text = text, status = read, quotedItem = quote)
      .copy(content = CIContent.RcvMsgContent(MsgContent.MCText(text)))
  private fun snd(id: Long, text: String, hm: String, status: CIStatus, groupChat: Boolean = false) =
    ChatItem.getSampleData(id = id, dir = if (groupChat) CIDirection.GroupSnd() else CIDirection.DirectSnd(), ts = ts(hm), text = text, status = status)
  private fun banner(id: Long, hm: String) = ChatItem.getSampleData(id = id, dir = CIDirection.DirectRcv(), ts = ts(hm), text = "").copy(content = CIContent.ChatBanner)

  private fun chatList(): List<Chat> = listOf(
    Chat(null, ana, listOf(rcv(1, "vidimo se sutra u 10", "12:41")), Chat.ChatStats(unreadCount = 2)),
    Chat(null, contact(3, "gile"), listOf(rcv(2, "poslao sam ti fajl", "11:05"))),
    Chat(null, group, listOf(rcv(3, "EURUSD iznad 1.09", "10:12", member(4, "bojan"))), Chat.ChatStats(unreadCount = 5)),
    Chat(null, contact(5, "sonja"), listOf(snd(4, "ok", "09:00", delivered))),
    Chat(null, ChatInfo.Group(GroupInfo.sampleData.copy(groupId = 10, localDisplayName = "porodica", groupProfile = GroupProfile.sampleData.copy(displayName = "porodica", fullName = "")), groupChatScope = null),
      listOf(rcv(5, "slike sa slave", "08:00", member(6, "ana")))),
  )

  private fun directItems() = listOf(
    banner(10, "12:30"),
    rcv(11, "jesi li stigao?", "12:38"),
    snd(12, "jesam, u kancelariji sam", "12:39", delivered),
    rcv(13, "vidimo se sutra u 10", "12:41"),
    snd(14, "može", "12:41", sent),
  )

  private fun groupItems(): List<ChatItem> {
    val bojan = member(4, "bojan"); val stefan = member(7, "stefan"); val milos = member(8, "milos")
    val mine = snd(23, "ulazim posle vesti", "10:06", delivered, groupChat = true)
    return listOf(
      banner(20, "10:00"),
      rcv(21, "EURUSD iznad 1.09", "10:02", bojan),
      rcv(22, "čekam retest", "10:04", stefan),
      mine,
      rcv(24, "koliki lot?", "10:09", milos, quote = CIQuote.getSample(23, ts("10:06"), "ulazim posle vesti", chatDir = CIDirection.GroupSnd())),
      rcv(25, "stop ispod 1.085", "10:12", bojan),
      ChatItem.getSampleData(id = 26, dir = CIDirection.GroupRcv(milos), ts = ts("10:13"), text = "").copy(content = CIContent.RcvGroupEventContent(RcvGroupEvent.MemberConnected())),
    )
  }

  private fun shot(file: File, width: Int = w, height: Int = h, content: @Composable () -> Unit) {
    val frame = renderScene(width = width, height = height, frames = 4) {
      AppBarHandler.appBarMaxHeightPx = with(LocalDensity.current) { AppBarHeight.roundToPx() }
      Box(Modifier.size(width.dp, height.dp).background(CurrentColors.collectAsState().value.colors.background)) {
        CompositionLocalProvider(LocalAppBarHandler provides rememberAppBarHandler()) { SimpleXTheme { content() } }
      }
    }
    val img = Surface.makeRasterN32Premul(width, height).run { canvas.drawImage(frame, 0f, 0f); makeImageSnapshot() }
    file.writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
  }

  @OptIn(ExperimentalMaterialApi::class)
  @Composable
  private fun ChatScreen(chat: Chat, items: List<ChatItem>) {
    val chatsCtx = remember { ChatModel.ChatsContext(secondaryContextFilter = null).also { it.chatItems.replaceAll(items) } }
    val composeState = remember { mutableStateOf(ComposeState(useLinkPreviews = false)) }
    val showCommandsMenu = remember { mutableStateOf(false) }
    val attachmentOption = remember { mutableStateOf<AttachmentOption?>(null) }
    CompositionLocalProvider(LocalTerminalLayout provides true, LocalBubbleLayout provides false) {
      SimpleXThemeOverride(retroTheme(CurrentColors.collectAsState().value), RetroTypography) {
        ChatLayout(
          chatsCtx = chatsCtx,
          remoteHostId = remember { mutableStateOf(null) },
          chat = remember { mutableStateOf(chat) },
          unreadCount = remember { mutableStateOf(0) },
          composeState = composeState,
          composeView = { _ -> ComposeView(null, ChatModel, chatsCtx, chat, composeState, showCommandsMenu, attachmentOption, {}, null) },
          scrollToItemId = remember { mutableStateOf(null) },
          attachmentOption = attachmentOption,
          attachmentBottomSheetState = rememberModalBottomSheetState(initialValue = ModalBottomSheetValue.Hidden),
          remember { mutableStateOf("") },
          useLinkPreviews = false,
          linkMode = SimplexLinkMode.DESCRIPTION,
          selectedChatItems = remember { mutableStateOf(null) },
          back = {}, info = {}, showReports = {}, showSupportChats = {}, showMemberInfo = { _, _ -> },
          loadMessages = { _, _, _ -> }, deleteMessage = { _, _ -> }, deleteMessages = { _ -> }, archiveReports = { _, _ -> },
          receiveFile = { _ -> }, cancelFile = {}, joinGroup = { _, _ -> }, startCall = {}, endCall = {}, acceptCall = { _ -> },
          acceptFeature = { _, _, _ -> }, openDirectChat = { _ -> }, forwardItem = { _, _ -> }, updateContactStats = { },
          updateMemberStats = { _, _ -> }, syncContactConnection = { }, syncMemberConnection = { _, _ -> }, findModelChat = { null },
          findModelMember = { null }, setReaction = { _, _, _, _ -> }, showItemDetails = { _, _ -> }, addMembers = { _ -> },
          openGroupLink = {}, markItemsRead = { _ -> }, markChatRead = {}, changeNtfsState = { _ -> }, onSearchValueChanged = {},
          closeSearch = {}, onComposed = {}, developerTools = false, showViaProxy = false,
          showSearch = remember { mutableStateOf(false) }, showCommandsMenu = showCommandsMenu,
          contentFilter = remember { mutableStateOf(null) }, availableContent = remember { mutableStateOf(listOf()) },
          searchPlaceholder = null
        )
      }
    }
  }

  @Test
  fun renderSapatScreens() {
    val dir = System.getenv("SAPAT_SHOTS")?.let { File(it).apply { mkdirs() } } ?: return
    val theme = appPrefs.currentTheme.get()!!
    val overrides = appPrefs.themeOverrides.get()
    val user = ChatModel.currentUser.value
    Locale.setDefault(Locale.forLanguageTag("en-GB"))
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/Belgrade"))
    simplexWindowState.windowState = WindowState(size = DpSize(w.dp, h.dp))
    appPrefs.densityScale.set(1f)
    appPrefs.themeOverrides.set(listOf())
    // the system in light mode: the app is dark anyway
    ThemeManager.applyTheme(DefaultTheme.LIGHT.themeName)
    ChatModel.currentUser.value = User.sampleData.copy(localDisplayName = "nikola", profile = profile("nikola"))
    val chats = chatList()
    // no chat core in tests: the compose field's markdown parse returns plain text
    val parseMarkdown = chat.simplex.common.platform.chatParseMarkdown
    chat.simplex.common.platform.chatParseMarkdown = { "{\"formattedText\":null}" }
    try {
      ChatModel.chatRunning.value = true
      ChatModel.chatsContext.chats.value = androidx.compose.runtime.snapshots.SnapshotStateList<Chat>().apply { addAll(chats) }
      shot(File(dir, "ekran-1-lock.png")) {
        PasscodeView(remember { mutableStateOf("1379") }, generalGetString(MR.strings.la_enter_app_passcode), generalGetString(MR.strings.auth_unlock), generalGetString(MR.strings.submit_passcode), submit = {}, cancel = {})
      }
      shot(File(dir, "ekran-2-chats.png")) { ShapatHomeView(ChatModel, MutableStateFlow(AnimatedViewState.GONE), stopped = false) }
      shot(File(dir, "ekran-2b-new-chat.png")) { ShapatNewChatView(forCall = false, close = {}) }
      shot(File(dir, "ekran-2c-calls.png")) { ShapatCallsTab() }
      shot(File(dir, "ekran-3-chat.png")) { ChatScreen(Chat(null, ana, listOf()), directItems()) }
      shot(File(dir, "ekran-4-group.png")) { ChatScreen(Chat(null, group, listOf()), groupItems()) }
      shot(File(dir, "ekran-5-settings.png")) {
        CompositionLocalProvider(LocalSettingsBack provides {}) {
          SettingsLayout(
            stopped = false, encrypted = false, passphraseSaved = false, setPerformLA = {},
            showModal = { {} }, showSettingsModal = { {} }, showSettingsModalWithSearch = {}, showCustomModal = { {} },
            showVersion = {}, withAuth = { _, _, _ -> }, versionInfo = "7.1.7" to 178,
          )
        }
      }
      shot(File(dir, "ekran-6-add.png")) { AddByNameView(null, close = {}, initial = "ana") }
      // "Link a mobile": only the Wi-Fi/LAN address is offered (Tailscale and the WSL adapter are left out), no port field
      val inv = "xrcp:/abcdefghijklmnopqrstuvwxyz0123456789@192.168.1.112:51234#/?v=2-4&app=%7B%22v%22%3A%227.1.7%22%7D&ts=1764900000&skey=abcdef&idkey=ghijkl&device=ofis-pc"
      val linkAddrs = listOf(RemoteCtrlAddress("100.90.59.17", "Tailscale"), RemoteCtrlAddress("172.28.176.1", "vEthernet (WSL (Hyper-V firewall))"),
        RemoteCtrlAddress("192.168.1.112", "Ethernet"), RemoteCtrlAddress("127.0.0.1", "Loopback Pseudo-Interface 1"))
      shot(File(dir, "ekran-link-a-mobile.png"), width = 520, height = 760) {
        val started = CR.RemoteHostStarted(null, inv, linkAddrs, "51234")
        val addr = remember { mutableStateOf(chat.simplex.common.views.remote.lanLinkAddresses(linkAddrs).firstOrNull()) }
        chat.simplex.common.views.remote.ConnectMobileViewLayout(
          title = generalGetString(MR.strings.link_a_mobile), invitation = inv, deviceName = null, sessionCode = null, port = "51234",
          UnderQrLayout = { chat.simplex.common.views.remote.UnderQrLayout(started, addr) }
        )
      }
      shot(File(dir, "ekran-link-a-mobile-no-wifi.png"), width = 520, height = 400) {
        chat.simplex.common.views.remote.ConnectMobileViewLayout(
          title = generalGetString(MR.strings.link_a_mobile), invitation = inv, deviceName = null, sessionCode = null, port = "51234", noLanAddress = true,
        )
      }
      // the desktop window: the chat list on the left with the open chat highlighted, the conversation on the right
      ChatModel.chatId.value = ana.id
      simplexWindowState.windowState = WindowState(size = DpSize(1100.dp, 520.dp))
      shot(File(dir, "ekran-windows.png"), width = 1100, height = 520) {
        Row(Modifier.fillMaxSize()) {
          Box(Modifier.width(320.dp).fillMaxHeight()) { ShapatHomeView(ChatModel, MutableStateFlow(AnimatedViewState.GONE), stopped = false) }
          Box(Modifier.width(1.dp).fillMaxHeight().background(KaliLine))
          Box(Modifier.weight(1f).fillMaxHeight()) { ChatScreen(Chat(null, ana, listOf()), directItems().take(4)) }
        }
      }
    } finally {
      chat.simplex.common.platform.chatParseMarkdown = parseMarkdown
      ChatModel.chatId.value = null
      ChatModel.currentUser.value = user
      appPrefs.themeOverrides.set(overrides)
      ThemeManager.applyTheme(theme)
    }
  }
}
