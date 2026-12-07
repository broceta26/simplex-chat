package chat.simplex.common.views.newchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.*
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chatlist.*
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.call.CallMediaType
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The new chat screen (the floating button on the home screen): ways to add someone on top,
// then the contacts you already have. Shapat has no phone numbers: people are added by name or code,
// by a QR code, or by a link.
fun openShapatNewChat(forCall: Boolean = false) {
  ModalManager.start.showCustomModal { close -> ShapatNewChatView(forCall, close) }
}

@Composable
fun ShapatNewChatView(forCall: Boolean, close: () -> Unit) {
  val search = remember { mutableStateOf("") }
  val contacts = remember(chatModel.chats.value.toList(), search.value) {
    val q = search.value.trim().lowercase()
    chatModel.chats.value.mapNotNull { it.chatInfo as? ChatInfo.Direct }
      .filter { !it.contact.chatDeleted && !it.contact.isContactCard && (!forCall || it.contact.ready) }
      .filter { q.isEmpty() || it.anyNameContains(q) }
      .sortedBy { it.chatViewName.lowercase() }
  }
  val all = chatModel.chats.value.count { it.chatInfo is ChatInfo.Direct && !it.chatInfo.chatDeleted && !it.chatInfo.contactCard }
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    ShapatScreenBar(
      stringResource(if (forCall) MR.strings.shapat_new_call else MR.strings.shapat_new_chat),
      close,
      subtitle = String.format(stringResource(MR.strings.shapat_contacts_count), all)
    )
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
      item(key = "search") { HomeSearchField(search, stringResource(MR.strings.shapat_search_contacts)) }
      if (search.value.isEmpty() && !forCall) {
        item(key = "actions") {
          Column {
            ShapatActionRow(MR.images.ic_group, stringResource(MR.strings.sapat_new_group)) { openNewGroup() }
            ShapatActionRow(MR.images.ic_person_add, stringResource(MR.strings.shapat_add_by_name), stringResource(MR.strings.shapat_add_by_name_descr)) { openAddContact() }
            if (appPlatform.isAndroid) {
              ShapatActionRow(MR.images.ic_qr_code_scanner, stringResource(MR.strings.shapat_scan_qr), stringResource(MR.strings.shapat_scan_qr_descr)) { openScanQRCode() }
            }
            ShapatActionRow(MR.images.ic_qr_code, stringResource(MR.strings.shapat_my_qr), stringResource(MR.strings.shapat_my_qr_descr)) { openMyQRCode() }
          }
        }
      }
      item(key = "header") {
        Text(stringResource(MR.strings.shapat_contacts_on_shapat), Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), color = KaliMuted, fontSize = 13.sp)
      }
      if (contacts.isEmpty()) {
        item(key = "none") { HomeNote(stringResource(if (search.value.isEmpty()) MR.strings.shapat_no_contacts else MR.strings.sapat_search_none)) }
        if (search.value.isNotBlank() && SapatDirectory.connectTarget(search.value.trim()) != null) {
          item(key = "add") {
            ShapatActionRow(MR.images.ic_person_add, String.format(stringResource(MR.strings.sapat_search_add_by_name), search.value.trim())) { openAddContact(search.value.trim()) }
          }
        }
      }
      items(contacts, key = { it.id }) { c ->
        ContactPickRow(c, forCall) {
          // not in this screen's scope: closing the screen would cancel it
          val rh = chatModel.remoteHostId()
          withBGApi {
            openDirectChat(rh, c.contact.contactId)
            if (forCall) chat.simplex.common.views.chat.startChatCall(rh, c, CallMediaType.Audio)
            withContext(Dispatchers.Main) { ModalManager.start.closeModals() }
          }
        }
      }
      if (!forCall && appPlatform.isAndroid) {
        item(key = "invite") { ShapatActionRow(MR.images.ic_add_link, stringResource(MR.strings.shapat_invite_friend)) { openInviteContacts() } }
      }
    }
  }
}

@Composable
private fun ContactPickRow(c: ChatInfo.Direct, forCall: Boolean, onClick: () -> Unit) {
  Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    SapatAvatar(c, 46.dp)
    Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
      Text(c.chatViewName, color = KaliName, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
      val sub = c.contact.profile.contactDomain?.shortName ?: if (!c.contact.ready) stringResource(MR.strings.shapat_waiting_approval) else null
      if (sub != null) Text(sub, color = KaliMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (forCall) Icon(painterResource(MR.images.ic_call), null, tint = KaliOk)
  }
}

fun openScanQRCode() {
  ModalManager.start.showCustomModal { close -> ShapatScanQRView(close) }
}

@Composable
private fun ShapatScanQRView(close: () -> Unit) {
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    ShapatScreenBar(stringResource(MR.strings.shapat_scan_qr), close)
    Text(stringResource(MR.strings.shapat_scan_qr_hint), Modifier.padding(16.dp), color = KaliSecondary, fontSize = 14.sp)
    QRCodeScanner { text ->
      if (strIsSimplexLink(text)) {
        planAndConnect(chatModel.remoteHostId(), text, close = { ModalManager.start.closeModals() }).await()
      } else {
        AlertManager.shared.showAlertMsg(generalGetString(MR.strings.invalid_qr_code), generalGetString(MR.strings.shapat_scan_qr_not_shapat))
        false
      }
    }
  }
}

fun openMyQRCode() {
  ModalManager.start.showCustomModal { close -> ShapatMyQRView(close) }
}

@Composable
fun ShapatMyQRView(close: () -> Unit) {
  val user = chatModel.currentUser.value ?: return
  val rh = chatModel.remoteHostId()
  val entry = remember(SapatDirectory.saved.value) { SapatDirectory.shownEntry(user.userId, rh) }
  val address = chatModel.userAddress.value
  val clipboard = LocalClipboardManager.current
  LaunchedEffect(Unit) {
    if (chatModel.userAddress.value == null && SapatDirectory.managedHere(rh)) withBGApi { SapatDirectory.ensureRegistered(rh) }
  }
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    ShapatScreenBar(stringResource(MR.strings.shapat_my_qr), close)
    ColumnWithScrollBarNoAppBar(Modifier.weight(1f)) {
      Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SapatInitials(user.displayName, 72.dp)
        Spacer(Modifier.height(10.dp))
        Text(entry?.name ?: SapatDirectory.claimedName(user) ?: user.displayName, color = KaliName, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (entry != null) Text(String.format(stringResource(MR.strings.shapat_code_line), entry.code.chunked(3).joinToString("-")), color = KaliSecondary, fontSize = 15.sp)
        Spacer(Modifier.height(16.dp))
        if (address != null) {
          SimpleXCreatedLinkQRCode(address.connLinkContact, short = true, withLogo = false)
          Spacer(Modifier.height(8.dp))
          Text(stringResource(MR.strings.shapat_my_qr_note), color = KaliMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
          Spacer(Modifier.height(16.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SapatSecondaryButton(stringResource(MR.strings.copy_verb), { clipboard.setText(AnnotatedString(address.connLinkContact.simplexChatUri(short = true))) }, Modifier.weight(1f))
            SapatSecondaryButton(stringResource(MR.strings.share_verb), {
              val text = if (entry != null) String.format(generalGetString(MR.strings.sapat_share_my_name), entry.name ?: user.displayName, entry.code.chunked(3).joinToString("-")) + "\n" else ""
              clipboard.shareText(text + address.connLinkContact.simplexChatUri(short = true))
            }, Modifier.weight(1f))
          }
        } else {
          Text(stringResource(if (SapatDirectory.managedHere(rh)) MR.strings.sapat_registering else MR.strings.sapat_code_on_phone), color = KaliMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
        }
      }
    }
  }
}
