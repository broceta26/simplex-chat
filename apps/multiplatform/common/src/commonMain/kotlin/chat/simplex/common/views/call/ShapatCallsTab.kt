package chat.simplex.common.views.call

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.*
import chat.simplex.common.platform.chatModel
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chat.startChatCall
import chat.simplex.common.views.chatlist.*
import chat.simplex.common.views.helpers.*
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock

// The Calls tab: recent one-to-one calls, newest first. Tap a row to open the chat, the phone icon to call back.
@Composable
fun ShapatCallsTab() {
  val userId = chatModel.currentUser.value?.userId
  val calls = ShapatCallLog.entries.value.let { ShapatCallLog.forUser(userId) }
  DisposableEffect(Unit) { onDispose { ShapatCallsSeen.value = Clock.System.now() } }
  LaunchedEffect(Unit) { ShapatCallsSeen.value = Clock.System.now() }
  val user = chatModel.currentUser.value
  LaunchedEffect(user?.userId, chatModel.chatRunning.value) {
    if (user != null && chatModel.chatRunning.value == true) withBGApi { ShapatCallLog.backfill(chatModel.remoteHostId(), user) }
  }
  val scope = rememberCoroutineScope()
  LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
    if (calls.isEmpty()) {
      item(key = "empty") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          Icon(painterResource(MR.images.ic_call), null, Modifier.size(48.dp), tint = KaliMuted)
          Spacer(Modifier.height(12.dp))
          Text(stringResource(MR.strings.shapat_no_calls), color = KaliText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
          Spacer(Modifier.height(8.dp))
          Text(stringResource(MR.strings.shapat_no_calls_hint), color = KaliMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
        }
      }
    } else {
      item(key = "recent") { Text(stringResource(MR.strings.shapat_recent), Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp), color = KaliMuted, fontSize = 13.sp) }
      items(calls, key = { "${it.chatId}/${it.itemId}" }) { e ->
        val chat = chatModel.chats.value.firstOrNull { it.id == e.chatId }
        CallRow(e, chat,
          open = { if (chat != null) scope.launch { openDirectChat(chatModel.remoteHostId(), e.contactId) } },
          call = { if (chat != null) startChatCall(chatModel.remoteHostId(), chat.chatInfo, CallMediaType.Audio) }
        )
      }
    }
  }
}

@Composable
private fun CallRow(e: CallLogEntry, chat: Chat?, open: () -> Unit, call: () -> Unit) {
  Row(Modifier.fillMaxWidth().clickable(enabled = chat != null, onClick = open).heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    if (chat != null) SapatAvatar(chat.chatInfo, 52.dp) else SapatInitials(e.name, 52.dp)
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Text(chat?.chatInfo?.chatViewName ?: e.name, color = if (e.missed) KaliError else KaliName, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          painterResource(when { e.missed -> MR.images.ic_call_missed; e.incoming -> MR.images.ic_call_received; else -> MR.images.ic_call_made }),
          null, Modifier.size(16.dp), tint = if (e.missed) KaliError else KaliOk
        )
        Spacer(Modifier.width(6.dp))
        val dur = if (e.duration > 0) " · " + durationText(e.duration) else ""
        Text(getTimestampText(e.ts) + dur, color = KaliMuted, fontSize = 13.sp, maxLines = 1)
      }
    }
    val canCall = chat?.chatInfo is ChatInfo.Direct && (chat.chatInfo as ChatInfo.Direct).contact.ready
    IconButton(call, enabled = canCall) {
      Icon(painterResource(MR.images.ic_call), stringResource(MR.strings.shapat_call_back), tint = if (canCall) KaliOk else KaliMuted)
    }
  }
}
