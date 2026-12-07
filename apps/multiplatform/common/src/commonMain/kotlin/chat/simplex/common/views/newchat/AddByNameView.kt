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
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chatlist.ShapatActionRow
import chat.simplex.common.views.chatlist.ShapatScreenBar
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

  val focus = remember { FocusRequester() }
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    ShapatScreenBar(stringResource(MR.strings.shapat_add_by_name), close)
    ColumnWithScrollBarNoAppBar(Modifier.weight(1f).padding(horizontal = 16.dp)) {
      Spacer(Modifier.height(16.dp))
      Text(stringResource(MR.strings.shapat_add_by_name_text), color = KaliSecondary, fontSize = 14.sp)
      Spacer(Modifier.height(16.dp))
      OutlinedTextField(
        value = text,
        onValueChange = { text = it.trimStart() },
        label = { Text(stringResource(MR.strings.sapat_name_or_code)) },
        singleLine = true,
        enabled = !inProgress,
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        shape = sapatFieldShape(),
        colors = sapatFieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = { connect() }),
      )
      Spacer(Modifier.height(8.dp))
      if (text.isNotBlank() && target == null) {
        Text(stringResource(MR.strings.shapat_not_name_or_code), color = KaliError, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
      }
      SapatPrimaryButton(stringResource(MR.strings.sapat_send_request), { connect() }, enabled = target != null && !inProgress)
      Spacer(Modifier.height(8.dp))
      Text(stringResource(MR.strings.shapat_request_note), color = KaliMuted, fontSize = 13.sp)
      Spacer(Modifier.height(16.dp))
    }
    Column(Modifier.fillMaxWidth()) {
      ShapatActionRow(MR.images.ic_link, stringResource(MR.strings.sapat_add_paste_link)) {
        ModalManager.start.showModalCloseable { c -> NewChatView(chatModel.currentRemoteHost.value, NewChatOption.CONNECT, close = c) }
      }
      Column(Modifier.padding(16.dp)) { SapatMyName() }
    }
  }
  LaunchedEffect(Unit) { focus.requestFocus() }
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
