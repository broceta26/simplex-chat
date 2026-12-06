package chat.simplex.common.views.chatlist

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.AppLock
import chat.simplex.common.model.*
import chat.simplex.common.model.ChatModel.controller
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chat.item.ItemAction
import chat.simplex.common.views.onboarding.SetNotificationsModeAdditions
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.newchat.*
import chat.simplex.common.views.usersettings.*
import chat.simplex.common.views.usersettings.networkAndServers.SapatTorCheck
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.flow.MutableStateFlow

// Shapat home: a terminal session. A green tmux bar (0:chats 1:groups … status), the prompt that "ran" ls,
// the chats as its output, a prompt with a cursor, and a key bar: [+] new, [/] find, [⚙] config.
@Composable
fun SapatHomeView(chatModel: ChatModel, userPickerState: MutableStateFlow<AnimatedViewState>, stopped: Boolean) {
  val userId = chatModel.currentUser.value?.userId
  LaunchedEffect(userId, chatModel.chatRunning.value) {
    if (userId != null && chatModel.chatRunning.value == true && !stopped) {
      withBGApi { SapatTorCheck.checkOnStart() }
      withBGApi { SapatDirectory.ensureRegistered(chatModel.remoteHostId()) }
    }
  }
  val searching = remember { mutableStateOf(false) }
  val search = remember { mutableStateOf("") }
  // 0: all chats, 1: groups
  val filter = remember { mutableStateOf(0) }
  val chats = chatModel.chats.value
  val shown = remember(chats.toList(), search.value, filter.value) {
    val q = search.value.trim().lowercase()
    chats.filter { it.chatInfo.chatType != ChatType.Local || q.isNotEmpty() }
      .filter { filter.value != 1 || it.chatInfo.chatType == ChatType.Group }
      .filter { q.isEmpty() || it.chatInfo.chatViewName.lowercase().contains(q) }
  }
  val me = chatModel.currentUser.value?.displayName ?: "shapat"
  val openSettings = {
    ModalManager.start.showCustomModal { close ->
      CompositionLocalProvider(LocalSettingsBack provides close) { SettingsView(chatModel, AppLock::setPerformLA, close) }
    }
  }
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    val linked = chatModel.currentRemoteHost.value?.hostDeviceName
    TmuxBar(
      listOfNotNull(
        TmuxTab("0:chats", filter.value == 0) { filter.value = 0 },
        TmuxTab("1:groups", filter.value == 1) { filter.value = 1 },
        if (appPlatform.isDesktop) TmuxTab("2:config", false, openSettings) else null,
      ),
      when {
        linked != null -> "● linked to $linked"
        chatModel.chatRunning.value == true -> "● online"
        stopped -> "○ stopped"
        else -> "○ starting"
      },
      Modifier.statusBarsPadding(),
      onStatusClick = if (appPlatform.isAndroid) ({ userPickerState.value = AnimatedViewState.VISIBLE }) else null
    )
    Box(Modifier.weight(1f)) {
      LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "prompt") {
          if (searching.value) {
            SapatFindPrompt(me, search) { searching.value = false; search.value = "" }
          } else {
            Text(
              sapatPrompt(me, command = if (filter.value == 1) "ls groups/" else "ls chats/"),
              Modifier.padding(horizontal = 12.dp).padding(top = 10.dp, bottom = 4.dp),
              fontFamily = FontFamily.Monospace, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
          }
        }
        when {
          chatModel.chatRunning.value == null -> item(key = "loading") { TermOutput(stringResource(MR.strings.loading_chats)) }
          shown.isEmpty() && search.value.isNotEmpty() -> item(key = "none") { SapatSearchEmpty(search.value) }
          shown.isEmpty() -> item(key = "empty") { TermOutput(if (filter.value == 1) "ls: no groups yet — [+] new" else "ls: no chats yet — [+] new") }
          else -> items(shown, key = { it.remoteHostId to it.id }) { chat ->
            ChatListNavLinkView(chat, remember { mutableStateOf(false) })
          }
        }
        if (!searching.value) item(key = "cursor") {
          PromptLine(sapatPrompt(me), Modifier.padding(horizontal = 12.dp).padding(top = 14.dp))
        }
      }
    }
    if (appPlatform.isDesktop) {
      // desktop: the way back to an active call, as upstream shows it under the chat list
      val call = remember { chatModel.activeCall }.value
      if (call != null) ActiveCallInteractiveArea(call)
    }
    KeyBar {
      TermKey("+", stringResource(MR.strings.sapat_key_new), { if (!stopped) openAddContact() }, enabled = !stopped && chatModel.chatRunning.value == true)
      TermKey("/", stringResource(MR.strings.sapat_key_find), { searching.value = !searching.value; if (!searching.value) search.value = "" })
      TermKey("⚙", stringResource(MR.strings.sapat_key_config), openSettings)
    }
  }
  if (appPlatform.isAndroid) {
    val canEnableNotifications = remember { derivedStateOf { chatModel.chatRunning.value == true } }
    if (canEnableNotifications.value) SetNotificationsModeAdditions()
    tryOrShowError("UserPicker", error = {}) {
      UserPicker(chatModel = chatModel, userPickerState = userPickerState, setPerformLA = AppLock::setPerformLA)
    }
  }
}

// Command output in the muted colour
@Composable
private fun TermOutput(text: String) {
  Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = MaterialTheme.colors.secondary, fontFamily = FontFamily.Monospace, fontSize = 15.sp)
}

// [/] find: the prompt becomes "└─$ grep " with the query typed after it
@Composable
private fun SapatFindPrompt(me: String, search: MutableState<String>, close: () -> Unit) {
  val focus = remember { FocusRequester() }
  Column(Modifier.fillMaxWidth()) {
    Text(sapatPromptHead(me), Modifier.padding(start = 12.dp, top = 10.dp), fontFamily = FontFamily.Monospace, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row(Modifier.fillMaxWidth().padding(start = 12.dp).heightIn(min = SAPAT_TOUCH), verticalAlignment = Alignment.CenterVertically) {
      Text(sapatPromptTail("grep "), fontFamily = FontFamily.Monospace, fontSize = 15.sp, maxLines = 1)
      BasicTextField(
        search.value, { search.value = it },
        Modifier.weight(1f).focusRequester(focus),
        singleLine = true,
        textStyle = MaterialTheme.typography.body1.copy(color = MaterialTheme.colors.onBackground, fontSize = 15.sp, fontFamily = FontFamily.Monospace),
        cursorBrush = SolidColor(MaterialTheme.colors.onBackground)
      )
      TermKey("x", "", close, contentDescription = stringResource(MR.strings.back))
    }
  }
  LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun SapatSearchEmpty(q: String) {
  Column(Modifier.fillMaxWidth()) {
    TermOutput("grep: " + stringResource(MR.strings.sapat_search_none).lowercase())
    TermKey("+", String.format(stringResource(MR.strings.sapat_search_add_by_name), q.trim()), { openAddContact() }, Modifier.padding(start = 4.dp))
  }
}

fun openInviteContacts() {
  val e = chatModel.currentUser.value?.userId?.let { SapatDirectory.shownEntry(it, chatModel.remoteHostId()) }
  val text = String.format(generalGetString(MR.strings.sapat_invite_text), e?.name ?: chatModel.currentUser.value?.profile?.displayName ?: "", e?.code ?: "")
  ModalManager.start.showModalCloseable { _ -> SapatInviteContactsView(text, SapatInviteLabels(
    generalGetString(MR.strings.sapat_invite_contacts), generalGetString(MR.strings.sapat_invite_permission), generalGetString(MR.strings.sapat_invite_grant),
    generalGetString(MR.strings.sapat_invite_none), generalGetString(MR.strings.sapat_invite_sent), generalGetString(MR.strings.sapat_invite_send),
    { n -> String.format(generalGetString(MR.strings.sapat_invite_next), n) })) }
}

private fun openAddContact() {
  val closeAll = { ModalManager.start.closeModals() }
  ModalManager.start.showCustomModal { close -> AddByNameView(chatModel.currentRemoteHost.value?.remoteHostId, close = { close(); closeAll() }) }
}

fun openNewGroup() {
  val closeAll = { ModalManager.start.closeModals() }
  ModalManager.start.showCustomModal { close -> AddGroupView(chatModel, chatModel.currentRemoteHost.value, close, closeAll) }
}

// One chat row, as a line of ls output: a status mark (● unread, ○ read, @ group), the name in white bold,
// "[n] time" in the blue accent when unread, and the last message muted on the second line.
@Composable
fun SapatChatRow(chat: Chat, disabled: Boolean) {
  val cInfo = chat.chatInfo
  val last = chat.chatItems.lastOrNull()?.takeIf { it.content !is CIContent.ChatBanner }
  val unread = chat.chatStats.unreadCount
  val hasUnread = unread > 0 || chat.chatStats.unreadChat
  val muted = !cInfo.ntfsEnabled(false) && (cInfo is ChatInfo.Direct || cInfo is ChatInfo.Group)
  val group = cInfo is ChatInfo.Group
  val mono = FontFamily.Monospace
  Row(Modifier.fillMaxWidth().heightIn(min = SAPAT_TOUCH), verticalAlignment = Alignment.Top) {
    Text(
      when { group -> "@"; hasUnread -> "●"; else -> "○" },
      Modifier.width(22.dp),
      color = if (hasUnread && !group) KaliAccent else MaterialTheme.colors.secondary,
      fontFamily = mono, fontSize = 15.sp
    )
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          cInfo.chatViewName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
          fontFamily = mono, fontSize = 15.sp, fontWeight = FontWeight.Bold,
          color = if (disabled) MaterialTheme.colors.secondary else KaliWhite
        )
        if (muted) {
          Icon(painterResource(MR.images.ic_notifications_off), null, Modifier.padding(start = 6.dp).size(14.dp), tint = MaterialTheme.colors.secondary)
        }
        val time = getTimestampText(last?.meta?.itemTs ?: cInfo.chatTs)
        Text(
          (if (unread > 0) "[${unreadCountStr(unread)}] " else "") + time,
          Modifier.padding(start = 8.dp),
          fontFamily = mono, fontSize = 14.sp,
          color = if (hasUnread && !muted) KaliAccent else MaterialTheme.colors.secondary
        )
      }
      Spacer(Modifier.height(4.dp))
      val sender = (last?.chatDir as? CIDirection.GroupRcv)?.groupMember?.displayName
      val preview = when {
        last == null -> ""
        last.meta.itemDeleted != null -> stringResource(MR.strings.sapat_deleted_message)
        last.chatDir.sent -> stringResource(MR.strings.sapat_you_prefix).lowercase() + " " + last.text
        sender != null -> "$sender: ${last.text}"
        else -> last.text
      }
      Text(preview, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = mono, fontSize = 14.sp, color = MaterialTheme.colors.secondary)
    }
  }
}

private fun initials(name: String): String {
  val parts = name.trim().split(Regex("[\\s._-]+")).filter { it.isNotEmpty() }
  return when {
    parts.isEmpty() -> "?"
    parts.size == 1 -> parts[0].take(2)
    else -> "${parts[0].first()}${parts[1].first()}"
  }.uppercase()
}

// A square terminal tile with initials (contact and group info, calls)
@Composable
fun SapatInitials(name: String, size: androidx.compose.ui.unit.Dp) {
  Box(Modifier.size(size).clip(RoundedCornerShape(3.dp)).background(KaliBar).border(1.dp, KaliLine, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
    Text(initials(name), color = KaliText, fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace)
  }
}

@Composable
fun SapatAvatar(cInfo: ChatInfo, size: androidx.compose.ui.unit.Dp) {
  when {
    cInfo.image != null -> ChatInfoImage(cInfo, size = size)
    cInfo is ChatInfo.Group || cInfo is ChatInfo.Direct -> SapatInitials(cInfo.chatViewName, size)
    else -> ChatInfoImage(cInfo, size = size)
  }
}
