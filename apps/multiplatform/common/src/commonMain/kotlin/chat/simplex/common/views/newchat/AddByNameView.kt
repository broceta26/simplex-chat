package chat.simplex.common.views.newchat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.*
import chat.simplex.common.platform.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import chat.simplex.common.views.helpers.*
import androidx.compose.ui.text.style.TextOverflow
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chatlist.openInviteContacts
import chat.simplex.common.views.chatlist.openNewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.stringResource

// Shapat: add a contact by name or code, in one step. The other side is connected at once, unless they chose to approve each request.
@Composable
fun AddByNameView(rhId: Long?, close: () -> Unit, initial: String = "") {
  var text by remember { mutableStateOf(initial) }
  var inProgress by remember { mutableStateOf(false) }
  val target = SapatDirectory.connectTarget(text)

  fun connect() {
    val t = target ?: return
    inProgress = true
    withBGApi {
      try {
        sapatConnect(rhId, t, close)
      } finally {
        inProgress = false
      }
    }
  }

  // Shapat: adding someone is an interactive prompt, "shapat add", not a form
  val me = chatModel.currentUser.value?.displayName ?: "shapat"
  val mono = FontFamily.Monospace
  val focus = remember { FocusRequester() }
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    TmuxBar(listOf(TmuxTab("new", true)), null, Modifier.statusBarsPadding())
    Box(Modifier.weight(1f)) {
    ColumnWithScrollBarNoAppBar(Modifier.padding(horizontal = 14.dp)) {
      Spacer(Modifier.height(10.dp))
      Text(sapatPrompt(me, command = "shapat add"), fontFamily = mono, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Text(stringResource(MR.strings.sapat_add_who), color = KaliText, fontFamily = mono, fontSize = 15.sp, fontWeight = FontWeight.Bold)
      Text(stringResource(MR.strings.sapat_add_type_name), color = MaterialTheme.colors.secondary, fontFamily = mono, fontSize = 15.sp)
      Spacer(Modifier.height(14.dp))
      Row(Modifier.fillMaxWidth().heightIn(min = SAPAT_TOUCH), verticalAlignment = Alignment.CenterVertically) {
        Text("> ", color = KaliText, fontFamily = mono, fontSize = 16.sp)
        BasicTextField(
          text, { text = it.trimStart() },
          Modifier.weight(1f).focusRequester(focus),
          singleLine = true,
          textStyle = MaterialTheme.typography.body1.copy(color = KaliText, fontSize = 16.sp, fontFamily = mono),
          cursorBrush = SolidColor(KaliText),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send),
          keyboardActions = KeyboardActions(onSend = { connect() }),
        )
      }
      Spacer(Modifier.height(10.dp))
      when {
        target != null -> {
          Text(
            buildAnnotatedString {
              withStyle(SpanStyle(color = KaliAccent)) { append("[+] ") }
              withStyle(SpanStyle(color = KaliText)) { append(String.format(generalGetString(MR.strings.sapat_add_found), "")) }
              withStyle(SpanStyle(color = KaliPath, fontWeight = FontWeight.Bold)) { append(text.trim()) }
            },
            fontFamily = mono, fontSize = 15.sp
          )
          Row(Modifier.padding(start = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(MR.strings.sapat_add_send_request), color = KaliText, fontFamily = mono, fontSize = 15.sp)
            TermChoice(stringResource(MR.strings.sapat_yes), KaliAccent, enabled = !inProgress) { connect() }
            TermChoice(stringResource(MR.strings.sapat_no), KaliText, enabled = !inProgress) { text = "" }
          }
        }
        text.isNotEmpty() -> Text("[!] " + stringResource(MR.strings.sapat_name_or_code).lowercase() + "?", color = KaliError, fontFamily = mono, fontSize = 15.sp)
      }
      Spacer(Modifier.height(22.dp))
      Text(stringResource(MR.strings.sapat_add_other), color = MaterialTheme.colors.secondary, fontFamily = mono, fontSize = 15.sp)
      OtherOption("lnk", stringResource(MR.strings.sapat_add_paste_link)) {
        ModalManager.start.showModalCloseable { c -> NewChatView(chatModel.currentRemoteHost.value, NewChatOption.CONNECT, close = c) }
      }
      OtherOption("grp", stringResource(MR.strings.sapat_add_new_group)) { openNewGroup() }
      if (appPlatform.isAndroid) OtherOption("inv", stringResource(MR.strings.sapat_add_invite)) { openInviteContacts() }
      Spacer(Modifier.height(DEFAULT_PADDING * 2))
      SapatMyName()
      Spacer(Modifier.height(DEFAULT_PADDING))
    }
    }
    KeyBar {
      TermKey("←", stringResource(MR.strings.back).lowercase(), close)
    }
  }
  LaunchedEffect(Unit) { focus.requestFocus() }
}

// [ yes ] — a bracketed choice in a prompt, 44dp tall
@Composable
private fun TermChoice(label: String, color: androidx.compose.ui.graphics.Color, enabled: Boolean, onClick: () -> Unit) {
  Box(Modifier.heightIn(min = SAPAT_TOUCH).widthIn(min = SAPAT_TOUCH).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
    Text("[ ${label.lowercase()} ]", color = if (enabled) color else MaterialTheme.colors.secondary, fontFamily = FontFamily.Monospace, fontSize = 15.sp, maxLines = 1)
  }
}

// [grp] new group
@Composable
private fun OtherOption(key: String, label: String, onClick: () -> Unit) {
  Row(Modifier.fillMaxWidth().heightIn(min = SAPAT_TOUCH).clickable(onClick = onClick).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(
      buildAnnotatedString {
        withStyle(SpanStyle(color = KaliAccent)) { append("[$key]".padEnd(6)) }
        withStyle(SpanStyle(color = KaliText)) { append(label) }
      },
      fontFamily = FontFamily.Monospace, fontSize = 15.sp
    )
  }
}

// The request is sent as soon as the name or code resolves: the chat opens connected, with nothing more to tap.
// Anything else the name resolves to (a known contact, the user's own name, a group) is shown as for any link.
private suspend fun sapatConnect(rhId: Long?, target: String, close: () -> Unit) {
  val inProgress = mutableStateOf(true)
  val r = chatModel.controller.apiConnectPlan(rhId, target, inProgress = inProgress) ?: return
  val plan = (r.connectionPlan as? ConnectionPlan.ContactAddress)?.contactAddressPlan
  val lapsed = (r.connectionPlan.nameChange as? NameChange.Lapsed)?.nameWarning != null
  val data = (plan as? ContactAddressPlan.Ok)?.contactSLinkData_
  val prepared = (plan as? ContactAddressPlan.ContactViaAddress)?.contact?.takeIf { it.nextConnectPrepared }
  when {
    lapsed -> planAndConnect(rhId, target, close = close)
    data != null -> {
      val chat = chatModel.controller.apiPrepareContact(rhId, r.connLink, data, r.planSimplexName?.nameDomain) ?: return
      withContext(Dispatchers.Main) { chatModel.chatsContext.addChat(chat) }
      sapatConnectPrepared(rhId, chat.chatInfo.apiId)
      withContext(Dispatchers.Main) { openChat_(chatModel, rhId, close, chat) }
    }
    prepared != null -> {
      sapatConnectPrepared(rhId, prepared.contactId)
      withContext(Dispatchers.Main) { openKnownContact(chatModel, rhId, close, prepared) }
    }
    else -> planAndConnect(rhId, target, close = close)
  }
}

private suspend fun sapatConnectPrepared(rhId: Long?, contactId: Long) {
  val contact = chatModel.controller.apiConnectPreparedContact(rhId, contactId, incognito = false, msg = null) ?: return
  withContext(Dispatchers.Main) { chatModel.chatsContext.updateContact(rhId, contact) }
}

// A desktop shows the name the profile claims; the code is only in Shapat on the phone.
@Composable
private fun SapatMyNameFromPhone(name: String?) {
  val clipboard = LocalClipboardManager.current
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (name != null) {
      SapatLabel(stringResource(MR.strings.sapat_your_name))
      Text(name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colors.onBackground)
    }
    Text(stringResource(if (name != null) MR.strings.sapat_code_on_phone else MR.strings.sapat_name_on_phone), color = MaterialTheme.colors.secondary, fontSize = 14.sp)
    if (name != null) {
      SapatSecondaryButton(stringResource(MR.strings.copy_verb), { clipboard.setText(AnnotatedString(name)) }, Modifier.fillMaxWidth())
    }
  }
}

// The user's own name and code, to send to the people who want to add them.
@Composable
fun SapatMyName() {
  val userId = chatModel.currentUser.value?.userId ?: return
  val running = chatModel.chatRunning.value
  LaunchedEffect(userId, running) {
    if (running == true) withBGApi { SapatDirectory.ensureRegistered(chatModel.remoteHostId()) }
  }
  val rh = chatModel.remoteHostId()
  // read again when the entry is saved: the name is claimed after the home screen shows
  val e = remember(userId, rh, SapatDirectory.saved.value) { SapatDirectory.shownEntry(userId, rh) }
  if (e == null) {
    if (!SapatDirectory.managedHere(rh)) SapatMyNameFromPhone(SapatDirectory.claimedName(chatModel.currentUser.value))
    return
  }
  val name = e.name ?: e.code
  val clipboard = LocalClipboardManager.current
  val invite = String.format(generalGetString(MR.strings.sapat_share_my_name), name, e.code)
  Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SapatLabel(stringResource(MR.strings.sapat_your_name))
    Text(name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colors.onBackground)
    Text(String.format(generalGetString(MR.strings.sapat_my_name_text), e.code.chunked(3).joinToString("-")), color = MaterialTheme.colors.secondary, fontSize = 14.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      SapatSecondaryButton(stringResource(MR.strings.copy_verb), { clipboard.setText(AnnotatedString(name)) }, Modifier.weight(1f))
      SapatSecondaryButton(stringResource(MR.strings.share_verb), { clipboard.shareText(invite) }, Modifier.weight(1f))
    }
  }
}
