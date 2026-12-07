package chat.simplex.common.views.chatlist

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.AppLock
import chat.simplex.common.model.*
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.call.ShapatCallsTab
import chat.simplex.common.views.chat.clearChatDialog
import chat.simplex.common.views.chat.clearNoteFolderDialog
import chat.simplex.common.views.chat.deleteContactDialog
import chat.simplex.common.views.chat.group.deleteGroupDialog
import chat.simplex.common.views.chat.group.leaveGroupDialog
import chat.simplex.common.views.chat.item.ItemAction
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.newchat.*
import chat.simplex.common.views.onboarding.SetNotificationsModeAdditions
import chat.simplex.common.views.usersettings.*
import chat.simplex.common.views.usersettings.networkAndServers.SapatTorCheck
import chat.simplex.res.*
import dev.icerock.moko.resources.ImageResource
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

// Shapat home, laid out like the common messenger home: a top bar (title, camera, menu), a search field,
// filters, the chat list, a floating button for a new chat, and tabs at the bottom (Chats, Calls).
// The look is the graphite terminal skin: dark, monospace, square edges, one green accent.

enum class HomeTab { Chats, Calls }

@Composable
fun ShapatHomeView(chatModel: ChatModel, userPickerState: MutableStateFlow<AnimatedViewState>, stopped: Boolean) {
  val userId = chatModel.currentUser.value?.userId
  LaunchedEffect(userId, chatModel.chatRunning.value) {
    if (userId != null && chatModel.chatRunning.value == true && !stopped) {
      withBGApi { SapatTorCheck.checkOnStart() }
      withBGApi { SapatDirectory.ensureRegistered(chatModel.remoteHostId()) }
      val user = chatModel.currentUser.value
      if (user != null) withBGApi { ShapatCallLog.backfill(chatModel.remoteHostId(), user) }
    }
  }
  LaunchedEffect(Unit) {
    // the missed-calls badge counts from the first start of v21, not every missed call ever
    val seen = chatModel.controller.appPrefs.shapatCallsSeen
    if (seen.get() == 0L) seen.set(kotlinx.datetime.Clock.System.now().toEpochMilliseconds())
  }
  val tab = rememberSaveable { mutableStateOf(HomeTab.Chats) }
  val selected = remember { mutableStateOf<Set<String>>(emptySet()) }
  // a chat removed from the list is no longer selected
  val chatIds = chatModel.chats.value.map { it.id }.toSet()
  if (selected.value.any { it !in chatIds }) selected.value = selected.value.intersect(chatIds)
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    if (selected.value.isNotEmpty() && tab.value == HomeTab.Chats) {
      ChatSelectionBar(selected)
    } else {
      HomeTopBar(if (tab.value == HomeTab.Chats) stringResource(MR.strings.app_name) else stringResource(MR.strings.shapat_tab_calls), stopped)
    }
    Box(Modifier.weight(1f)) {
      when (tab.value) {
        HomeTab.Chats -> ChatsTab(selected, stopped)
        HomeTab.Calls -> ShapatCallsTab()
      }
      HomeFab(tab.value, stopped, Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
    if (appPlatform.isDesktop) {
      // desktop: the way back to an active call, as upstream shows it under the chat list
      val call = remember { chatModel.activeCall }.value
      if (call != null) ActiveCallInteractiveArea(call)
    }
    HomeTabs(tab) { selected.value = emptySet() }
  }
  if (appPlatform.isAndroid) {
    val canEnableNotifications = remember { derivedStateOf { chatModel.chatRunning.value == true } }
    if (canEnableNotifications.value) SetNotificationsModeAdditions()
    tryOrShowError("UserPicker", error = {}) {
      UserPicker(chatModel = chatModel, userPickerState = userPickerState, setPerformLA = AppLock::setPerformLA)
    }
  }
}

fun openShapatSettings() {
  ModalManager.start.showCustomModal { close ->
    CompositionLocalProvider(LocalSettingsBack provides close) { SettingsView(chatModel, AppLock::setPerformLA, close) }
  }
}

fun openPrivateNotes() {
  val notes = chatModel.chats.value.firstOrNull { it.chatInfo is ChatInfo.Local }?.chatInfo as? ChatInfo.Local ?: return
  withBGApi { noteFolderChatAction(chatModel.remoteHostId(), notes.noteFolder) }
}

@Composable
private fun HomeTopBar(title: String, stopped: Boolean) {
  val showMenu = remember { mutableStateOf(false) }
  Row(
    Modifier.fillMaxWidth().background(KaliBar).statusBarsPadding().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(title, Modifier.weight(1f), color = KaliName, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (appPlatform.isAndroid) {
      IconButton({ openScanQRCode() }, enabled = !stopped) {
        Icon(painterResource(MR.images.ic_photo_camera), stringResource(MR.strings.scan_code), tint = KaliText)
      }
    }
    Box {
      IconButton({ showMenu.value = true }) {
        Icon(painterResource(MR.images.ic_more_vert), stringResource(MR.strings.icon_descr_more_button), tint = KaliText)
      }
      DefaultDropdownMenu(showMenu) {
        ItemAction(stringResource(MR.strings.sapat_new_group), painterResource(MR.images.ic_group), onClick = { showMenu.value = false; openNewGroup() })
        ItemAction(stringResource(MR.strings.shapat_linked_devices), painterResource(MR.images.ic_devices), onClick = { showMenu.value = false; linkDevicesAction()() })
        ItemAction(stringResource(MR.strings.shapat_saved_messages), painterResource(MR.images.ic_bookmark), onClick = { showMenu.value = false; openPrivateNotes() })
        ItemAction(stringResource(MR.strings.shapat_settings), painterResource(MR.images.ic_settings), onClick = { showMenu.value = false; openShapatSettings() })
      }
    }
  }
}

@Composable
private fun ChatsTab(selected: MutableState<Set<String>>, stopped: Boolean) {
  val search = rememberSaveable { mutableStateOf("") }
  val filter = rememberSaveable { mutableStateOf(HomeFilter.All) }
  val chats = chatModel.chats.value
  val tags = chatModel.userTags.value
  val archivedTag = ShapatTags.tagId(tags, ShapatTags.ARCHIVED)
  val pinnedTag = ShapatTags.tagId(tags, ShapatTags.PINNED)
  val shown = remember(chats.toList(), tags, search.value, filter.value) {
    ShapatTags.homeChats(chats, filter.value, search.value, archivedTag, pinnedTag)
  }
  val archived = remember(chats.toList(), tags) { ShapatTags.archivedChats(chats, archivedTag) }
  LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
    item(key = "search") { HomeSearchField(search) }
    if (search.value.isEmpty()) item(key = "filters") { HomeFilters(filter) }
    if (search.value.isEmpty() && filter.value == HomeFilter.All && archived.isNotEmpty()) {
      item(key = "archived") { ArchivedRow(archived) }
    }
    when {
      chatModel.chatRunning.value == null -> item(key = "loading") { HomeNote(stringResource(MR.strings.loading_chats)) }
      shown.isEmpty() && search.value.isNotBlank() -> item(key = "none") { SearchNoneView(search.value) }
      shown.isEmpty() -> item(key = "empty") { EmptyChatsView(filter.value) }
      else -> items(shown, key = { it.remoteHostId to it.id }) { chat ->
        ShapatChatListItem(chat, selected, pinned = ShapatTags.has(chat, pinnedTag), archived = false, stopped = stopped)
      }
    }
  }
}

@Composable
fun HomeSearchField(search: MutableState<String>, placeholder: String = stringResource(MR.strings.shapat_search)) {
  Row(
    Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().heightIn(min = 44.dp)
      .clip(RoundedCornerShape(6.dp)).background(KaliBar).border(1.dp, KaliLine, RoundedCornerShape(6.dp)).padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(painterResource(MR.images.ic_search), null, Modifier.size(20.dp), tint = KaliMuted)
    Spacer(Modifier.width(10.dp))
    Box(Modifier.weight(1f)) {
      if (search.value.isEmpty()) Text(placeholder, color = KaliMuted, fontSize = 15.sp, maxLines = 1)
      BasicTextField(
        search.value, { search.value = it },
        Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        singleLine = true,
        textStyle = MaterialTheme.typography.body1.copy(color = KaliText, fontSize = 15.sp),
        cursorBrush = SolidColor(KaliOk)
      )
    }
    if (search.value.isNotEmpty()) {
      IconButton({ search.value = "" }, Modifier.size(36.dp)) {
        Icon(painterResource(MR.images.ic_close), stringResource(MR.strings.cancel_verb), Modifier.size(18.dp), tint = KaliMuted)
      }
    }
  }
}

@Composable
private fun HomeFilters(filter: MutableState<HomeFilter>) {
  LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
    items(HomeFilter.values().toList()) { f ->
      FilterChip(filterLabel(f), filter.value == f) { filter.value = f }
    }
  }
}

@Composable
fun filterLabel(f: HomeFilter): String = when (f) {
  HomeFilter.All -> stringResource(MR.strings.chat_list_all)
  HomeFilter.Unread -> stringResource(MR.strings.shapat_filter_unread)
  HomeFilter.Favourites -> stringResource(MR.strings.shapat_filter_favourites)
  HomeFilter.Groups -> stringResource(MR.strings.chat_list_groups)
}

@Composable
fun FilterChip(label: String, active: Boolean, onClick: () -> Unit) {
  val shape = RoundedCornerShape(6.dp)
  Box(
    Modifier.heightIn(min = 36.dp).clip(shape)
      .background(if (active) KaliSelected else Color.Transparent)
      .border(1.dp, if (active) KaliOk else KaliLine, shape)
      .clickable(role = Role.Tab, onClick = onClick)
      .padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center
  ) {
    Text(label, color = if (active) KaliOk else KaliSecondary, fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
  }
}

@Composable
private fun ArchivedRow(archived: List<Chat>) {
  val unread = archived.count { it.unreadTag }
  Row(
    Modifier.fillMaxWidth().clickable { openArchivedChats() }.heightIn(min = 52.dp).padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) {
      Icon(painterResource(MR.images.ic_archive), null, tint = KaliSecondary)
    }
    Spacer(Modifier.width(12.dp))
    Text(stringResource(MR.strings.shapat_archived), Modifier.weight(1f), color = KaliText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    Text(if (unread > 0) unread.toString() else archived.size.toString(), color = if (unread > 0) KaliOk else KaliMuted, fontSize = 14.sp)
  }
}

fun openArchivedChats() {
  ModalManager.start.showCustomModal { close -> ArchivedChatsView(close) }
}

@Composable
private fun ArchivedChatsView(close: () -> Unit) {
  val selected = remember { mutableStateOf<Set<String>>(emptySet()) }
  val chats = chatModel.chats.value
  val tags = chatModel.userTags.value
  val archived = remember(chats.toList(), tags) { ShapatTags.archivedChats(chats, ShapatTags.tagId(tags, ShapatTags.ARCHIVED)) }
  Column(Modifier.fillMaxSize().background(MaterialTheme.colors.background)) {
    if (selected.value.isNotEmpty()) ChatSelectionBar(selected)
    else ShapatScreenBar(stringResource(MR.strings.shapat_archived), close)
    LazyColumn(Modifier.weight(1f)) {
      item(key = "note") { HomeNote(stringResource(MR.strings.shapat_archived_note)) }
      items(archived, key = { it.remoteHostId to it.id }) { chat ->
        ShapatChatListItem(chat, selected, pinned = false, archived = true, stopped = false)
      }
    }
  }
}

// A plain screen bar: back arrow, title and an optional subtitle, actions on the right
@Composable
fun ShapatScreenBar(title: String, back: (() -> Unit)?, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
  // the system back closes the screen (these screens are custom modals, without ModalView's back handler)
  if (back != null) BackHandler(onBack = back)
  Row(
    Modifier.fillMaxWidth().background(KaliBar).statusBarsPadding().heightIn(min = 56.dp).padding(end = 4.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    if (back != null) {
      IconButton(back) { Icon(painterResource(MR.images.ic_arrow_back_ios_new), stringResource(MR.strings.back), tint = KaliText) }
    } else Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
      Text(title, color = KaliName, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
      if (subtitle != null) Text(subtitle, color = KaliMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    actions()
  }
}

@Composable
fun HomeNote(text: String) {
  Text(text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), color = KaliMuted, fontSize = 14.sp)
}

@Composable
private fun EmptyChatsView(filter: HomeFilter) {
  Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Icon(painterResource(MR.images.ic_chat_bubble), null, Modifier.size(48.dp), tint = KaliMuted)
    Spacer(Modifier.height(12.dp))
    Text(
      when (filter) {
        HomeFilter.All -> stringResource(MR.strings.sapat_empty_title)
        HomeFilter.Unread -> stringResource(MR.strings.shapat_no_unread)
        HomeFilter.Favourites -> stringResource(MR.strings.shapat_no_favourites)
        HomeFilter.Groups -> stringResource(MR.strings.shapat_no_groups)
      },
      color = KaliText, fontSize = 17.sp, fontWeight = FontWeight.Bold
    )
    if (filter == HomeFilter.All) {
      Spacer(Modifier.height(8.dp))
      Text(stringResource(MR.strings.shapat_empty_hint), color = KaliMuted, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
  }
}

@Composable
private fun SearchNoneView(q: String) {
  Column(Modifier.fillMaxWidth()) {
    HomeNote(stringResource(MR.strings.sapat_search_none))
    if (SapatDirectory.connectTarget(q.trim()) != null) {
      ShapatActionRow(MR.images.ic_person_add, String.format(stringResource(MR.strings.sapat_search_add_by_name), q.trim())) { openAddContact(q.trim()) }
    }
  }
}

// An action row with a round accent icon, as at the top of the new chat screen
@Composable
fun ShapatActionRow(icon: ImageResource, text: String, subtitle: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(6.dp)).background(KaliSelected).border(1.dp, KaliLine, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
      Icon(painterResource(icon), null, tint = if (enabled) KaliOk else KaliMuted)
    }
    Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
      Text(text, color = if (enabled) KaliText else KaliMuted, fontSize = 16.sp, fontWeight = FontWeight.Medium)
      if (subtitle != null) Text(subtitle, color = KaliMuted, fontSize = 13.sp)
    }
  }
}

@Composable
private fun HomeFab(tab: HomeTab, stopped: Boolean, modifier: Modifier) {
  val (icon, label, action) = when (tab) {
    HomeTab.Chats -> Triple(MR.images.ic_add, stringResource(MR.strings.shapat_new_chat), { openShapatNewChat() })
    HomeTab.Calls -> Triple(MR.images.ic_call, stringResource(MR.strings.shapat_new_call), { openShapatNewChat(forCall = true) })
  }
  val enabled = !stopped && chatModel.chatRunning.value == true
  Box(
    modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(KaliSelected).border(1.dp, if (enabled) KaliOk else KaliLine, RoundedCornerShape(10.dp))
      .clickable(enabled = enabled, role = Role.Button, onClick = action).semantics { contentDescription = label },
    contentAlignment = Alignment.Center
  ) {
    Icon(painterResource(icon), null, Modifier.size(26.dp), tint = if (enabled) KaliOk else KaliMuted)
  }
}

@Composable
private fun HomeTabs(tab: MutableState<HomeTab>, onChange: () -> Unit) {
  val unread = chatModel.chats.value.count { it.unreadTag && !ShapatTags.isArchived(it) }
  val seen = remember { chatModel.controller.appPrefs.shapatCallsSeen.state }.value
  val missed = ShapatCallLog.forUser(chatModel.remoteHostId(), chatModel.currentUser.value?.userId).count { it.missed && it.ts.toEpochMilliseconds() > seen }
  Column(Modifier.fillMaxWidth().background(KaliBar)) {
    Divider(color = KaliLine)
    Row(Modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
      HomeTabButton(MR.images.ic_chat_bubble, stringResource(MR.strings.sapat_tab_chats), tab.value == HomeTab.Chats, unread) { if (tab.value != HomeTab.Chats) { tab.value = HomeTab.Chats; onChange() } }
      HomeTabButton(MR.images.ic_call, stringResource(MR.strings.shapat_tab_calls), tab.value == HomeTab.Calls, missed) { if (tab.value != HomeTab.Calls) { tab.value = HomeTab.Calls; onChange() } }
    }
  }
}

@Composable
private fun RowScope.HomeTabButton(icon: ImageResource, label: String, active: Boolean, badge: Int, onClick: () -> Unit) {
  Column(
    Modifier.weight(1f).clickable(role = Role.Tab, onClick = onClick).padding(vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally
  ) {
    Box {
      Box(
        Modifier.clip(RoundedCornerShape(14.dp)).background(if (active) KaliSelected else Color.Transparent).padding(horizontal = 18.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
      ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = if (active) KaliOk else KaliSecondary)
      }
      if (badge > 0) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp).defaultMinSize(18.dp, 18.dp).clip(CircleShape).background(KaliOk).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
          Text(unreadCountStr(badge), color = KaliWindow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
      }
    }
    Text(label, color = if (active) KaliName else KaliSecondary, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
  }
}

// --- selection (long press on a chat) ---

private fun selectedChats(selected: Set<String>): List<Chat> = chatModel.chats.value.filter { it.id in selected }

@Composable
private fun ChatSelectionBar(selected: MutableState<Set<String>>) {
  val chats = selectedChats(selected.value)
  val showMenu = remember { mutableStateOf(false) }
  val clear = { selected.value = emptySet() }
  val tagged = chats.filter { it.chatInfo is ChatInfo.Direct || it.chatInfo is ChatInfo.Group }
  val allPinned = tagged.isNotEmpty() && tagged.all { ShapatTags.isPinned(it) }
  val allArchived = tagged.isNotEmpty() && tagged.all { ShapatTags.isArchived(it) }
  val allMuted = chats.isNotEmpty() && chats.all { it.chatInfo.chatSettings?.enableNtfs == MsgFilter.None }
  val single = chats.singleOrNull()
  Row(
    Modifier.fillMaxWidth().background(KaliSelected).statusBarsPadding().heightIn(min = 56.dp).padding(end = 4.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    IconButton(clear) { Icon(painterResource(MR.images.ic_arrow_back_ios_new), stringResource(MR.strings.back), tint = KaliText) }
    Text(chats.size.toString(), Modifier.weight(1f), color = KaliName, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    if (tagged.isNotEmpty()) {
      BarAction(if (allPinned) MR.images.ic_keep_off else MR.images.ic_keep, stringResource(if (allPinned) MR.strings.shapat_unpin else MR.strings.shapat_pin)) {
        withBGApi {
          var refused = false
          tagged.forEach { if (!ShapatTags.setPinned(it, !allPinned)) refused = true }
          if (refused && !allPinned) AlertManager.shared.showAlertMsg(generalGetString(MR.strings.shapat_pin_limit_title), generalGetString(MR.strings.shapat_pin_limit))
        }
        clear()
      }
    }
    if (single != null && (single.chatInfo is ChatInfo.Direct || single.chatInfo is ChatInfo.Group)) {
      BarAction(MR.images.ic_delete, stringResource(MR.strings.delete_verb)) { deleteChatFromList(single); clear() }
    }
    if (chats.any { it.chatInfo.chatSettings != null }) {
      BarAction(if (allMuted) MR.images.ic_notifications else MR.images.ic_notifications_off, stringResource(if (allMuted) MR.strings.unmute_chat else MR.strings.mute_chat)) {
        chats.forEach { c -> if (c.chatInfo.chatSettings != null) toggleNotifications(c.remoteHostId, c.chatInfo, if (allMuted) MsgFilter.All else MsgFilter.None, chatModel) }
        clear()
      }
    }
    if (tagged.isNotEmpty()) {
      BarAction(if (allArchived) MR.images.ic_unarchive else MR.images.ic_archive, stringResource(if (allArchived) MR.strings.shapat_unarchive else MR.strings.shapat_archive)) {
        withBGApi { tagged.forEach { ShapatTags.setArchived(it, !allArchived) } }
        clear()
      }
    }
    Box {
      BarAction(MR.images.ic_more_vert, stringResource(MR.strings.icon_descr_more_button)) { showMenu.value = true }
      DefaultDropdownMenu(showMenu) {
        val anyUnread = chats.any { it.unreadTag }
        ItemAction(stringResource(if (anyUnread) MR.strings.mark_read else MR.strings.mark_unread), painterResource(if (anyUnread) MR.images.ic_check else MR.images.ic_mark_chat_unread), onClick = {
          chats.forEach { if (anyUnread) markChatRead(it) else markChatUnread(it, chatModel) }
          showMenu.value = false; clear()
        })
        val favs = chats.filter { it.chatInfo.chatSettings != null }
        if (favs.isNotEmpty()) {
          val allFav = favs.all { it.chatInfo.chatSettings?.favorite == true }
          ItemAction(stringResource(if (allFav) MR.strings.shapat_remove_favourite else MR.strings.shapat_add_favourite), painterResource(if (allFav) MR.images.ic_star_off else MR.images.ic_star), onClick = {
            favs.forEach { toggleChatFavorite(it.remoteHostId, it.chatInfo, !allFav, chatModel) }
            showMenu.value = false; clear()
          })
        }
        if (single != null && single.chatInfo !is ChatInfo.ContactRequest && single.chatInfo !is ChatInfo.ContactConnection) {
          ItemAction(stringResource(MR.strings.clear_chat_menu_action), painterResource(MR.images.ic_settings_backup_restore), onClick = {
            if (single.chatInfo is ChatInfo.Local) clearNoteFolderDialog(single) else clearChatDialog(single)
            showMenu.value = false; clear()
          })
        }
        if (single != null && single.chatInfo is ChatInfo.Direct) {
          ItemAction(stringResource(MR.strings.shapat_block), painterResource(MR.images.ic_block), onClick = {
            blockContactDialog(single); showMenu.value = false; clear()
          }, color = MaterialTheme.colors.error)
        }
      }
    }
  }
}

@Composable
private fun BarAction(icon: ImageResource, label: String, onClick: () -> Unit) {
  IconButton(onClick) { Icon(painterResource(icon), label, tint = KaliText) }
}

fun deleteChatFromList(chat: Chat) {
  when (val cInfo = chat.chatInfo) {
    is ChatInfo.Direct -> deleteContactDialog(chat, chatModel)
    is ChatInfo.Group -> {
      val g = cInfo.groupInfo
      if (g.membership.memberCurrent) leaveGroupDialog(chat.remoteHostId, g, chatModel) else deleteGroupDialog(chat, g, chatModel)
    }
    else -> {}
  }
}

// The engine has no block list for one-to-one chats: the only way to stop someone writing is to delete the contact.
fun blockContactDialog(chat: Chat) {
  AlertManager.shared.showAlertDialog(
    title = String.format(generalGetString(MR.strings.shapat_block_title), chat.chatInfo.chatViewName),
    text = generalGetString(MR.strings.shapat_block_text),
    confirmText = generalGetString(MR.strings.shapat_block_and_delete),
    destructive = true,
    onConfirm = { deleteContactDialog(chat, chatModel) }
  )
}

// --- one row of the chat list ---

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterialApi::class)
@Composable
fun ShapatChatListItem(chat: Chat, selected: MutableState<Set<String>>, pinned: Boolean, archived: Boolean, stopped: Boolean) {
  val cInfo = chat.chatInfo
  if (cInfo is ChatInfo.ContactRequest || cInfo is ChatInfo.ContactConnection || cInfo is ChatInfo.InvalidJSON) {
    // requests and pending invitations keep their own row and menu
    ChatListNavLinkView(chat, remember { mutableStateOf(false) })
    return
  }
  val isSelected = chat.id in selected.value
  val selecting = selected.value.isNotEmpty()
  val disabled = stopped || chatModel.chatRunning.value == false || chatModel.deletedChats.value.contains(chat.remoteHostId to cInfo.id)
  val scope = rememberCoroutineScope()
  val inProgress = remember { mutableStateOf(false) }
  val open = {
    if (chatModel.chatId.value != chat.id) scope.launch {
      when (cInfo) {
        is ChatInfo.Direct -> directChatAction(chat.remoteHostId, cInfo.contact, chatModel)
        is ChatInfo.Group -> if (!inProgress.value) groupChatAction(chat.remoteHostId, cInfo.groupInfo, chatModel, inProgress)
        is ChatInfo.Local -> noteFolderChatAction(chat.remoteHostId, cInfo.noteFolder)
        else -> {}
      }
    }
  }
  val toggle = { selected.value = if (isSelected) selected.value - chat.id else selected.value + chat.id }
  val canArchive = cInfo is ChatInfo.Direct || cInfo is ChatInfo.Group
  // the current chat at the time of the swipe: the dismiss state keeps its first callback
  val current = rememberUpdatedState(chat)
  val isArchived = rememberUpdatedState(archived)
  val dismissState = rememberDismissState(confirmStateChange = { value ->
    if (value != DismissValue.Default && canArchive) {
      val c = chatModel.getChat(current.value.id) ?: current.value
      withBGApi { ShapatTags.setArchived(c, !isArchived.value) }
    }
    false
  })
  val row = @Composable {
    ShapatChatRow(
      chat, pinned, isSelected, disabled,
      Modifier.combinedClickable(
        enabled = !disabled,
        onClick = { if (selecting) toggle() else open() },
        onLongClick = toggle
      ).onRightClick(toggle)
    )
  }
  if (canArchive && !selecting && !disabled) {
    SwipeToDismiss(
      dismissState,
      directions = setOf(DismissDirection.StartToEnd, DismissDirection.EndToStart),
      dismissThresholds = { FractionalThreshold(0.35f) },
      background = {
        Row(Modifier.fillMaxSize().background(KaliSelected).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = if (dismissState.dismissDirection == DismissDirection.EndToStart) Arrangement.End else Arrangement.Start) {
          Icon(painterResource(if (archived) MR.images.ic_unarchive else MR.images.ic_archive), null, tint = KaliOk)
          Spacer(Modifier.width(8.dp))
          Text(stringResource(if (archived) MR.strings.shapat_unarchive else MR.strings.shapat_archive), color = KaliOk, fontSize = 14.sp)
        }
      }
    ) { row() }
  } else row()
}

@Composable
fun ShapatChatRow(chat: Chat, pinned: Boolean, isSelected: Boolean, disabled: Boolean, modifier: Modifier = Modifier) {
  val cInfo = chat.chatInfo
  val last = chat.chatItems.lastOrNull()?.takeIf { it.content !is CIContent.ChatBanner }
  val unread = chat.chatStats.unreadCount
  val hasUnread = unread > 0 || chat.chatStats.unreadChat
  val muted = cInfo.chatSettings?.enableNtfs == MsgFilter.None
  val openNow = chatModel.chatId.value == chat.id
  Row(
    modifier.fillMaxWidth()
      .background(if (isSelected || (openNow && appPlatform.isDesktop)) KaliSelected else MaterialTheme.colors.background)
      .heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Box {
      SapatAvatar(cInfo, 52.dp)
      if (isSelected) {
        Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(KaliOk).border(2.dp, KaliSelected, CircleShape), contentAlignment = Alignment.Center) {
          Icon(painterResource(MR.images.ic_check), null, Modifier.size(14.dp), tint = KaliWindow)
        }
      }
    }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          cInfo.chatViewName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
          fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (disabled) KaliMuted else KaliName
        )
        val ts = last?.meta?.itemTs ?: cInfo.chatTs
        Text(getTimestampText(ts), Modifier.padding(start = 8.dp), fontSize = 12.sp, color = if (hasUnread && !muted) KaliOk else KaliMuted)
      }
      Spacer(Modifier.height(4.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        ChatRowPreview(chat, last, Modifier.weight(1f))
        if (muted) RowIcon(MR.images.ic_notifications_off)
        if (pinned) RowIcon(MR.images.ic_keep)
        if (unread > 0 || chat.chatStats.unreadChat) {
          Box(
            Modifier.padding(start = 6.dp).defaultMinSize(20.dp, 20.dp).clip(CircleShape).background(if (muted) KaliMuted else KaliOk).padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center
          ) {
            Text(if (unread > 0) unreadCountStr(unread) else "", color = KaliWindow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
          }
        }
      }
    }
  }
}

@Composable
private fun RowIcon(icon: ImageResource) {
  Icon(painterResource(icon), null, Modifier.padding(start = 6.dp).size(16.dp), tint = KaliMuted)
}

@Composable
private fun ChatRowPreview(chat: Chat, last: ChatItem?, modifier: Modifier) {
  val cInfo = chat.chatInfo
  val draft = chatModel.draft.value?.takeIf { chatModel.draftChatId.value == chat.id && it.message.text.isNotBlank() }
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    when {
      draft != null -> {
        Text(stringResource(MR.strings.shapat_draft) + " ", color = KaliOk, fontSize = 14.sp, maxLines = 1)
        Text(draft.message.text, color = KaliMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      cInfo is ChatInfo.Direct && !cInfo.contact.ready && cInfo.contact.active && last == null -> {
        Text(stringResource(MR.strings.shapat_waiting_approval), color = KaliMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      cInfo is ChatInfo.Group && cInfo.groupInfo.membership.memberStatus == GroupMemberStatus.MemInvited -> {
        Text(stringResource(MR.strings.shapat_group_invitation), color = KaliOk, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      last != null -> {
        if (last.chatDir.sent && last.meta.itemDeleted == null) {
          val (ticks, color) = sentTicks(last.meta.itemStatus)
          if (ticks.isNotEmpty()) Text("$ticks ", color = color, fontSize = 13.sp, maxLines = 1)
        }
        val sender = (last.chatDir as? CIDirection.GroupRcv)?.groupMember?.displayName
        val text = when {
          last.meta.itemDeleted != null -> stringResource(MR.strings.sapat_deleted_message)
          else -> previewText(last)
        }
        Text(if (sender != null) "$sender: $text" else text, color = KaliMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

fun previewText(item: ChatItem): String {
  val t = item.text
  if (t.isNotBlank()) return t
  return when (val mc = item.content.msgContent) {
    is MsgContent.MCImage -> generalGetString(MR.strings.shapat_photo)
    is MsgContent.MCVideo -> generalGetString(MR.strings.shapat_video)
    is MsgContent.MCVoice -> generalGetString(MR.strings.shapat_voice_message)
    is MsgContent.MCFile -> item.file?.fileName ?: generalGetString(MR.strings.shapat_file)
    else -> if (mc == null) item.content.text else t
  }
}

// ✓ sent, ✓✓ received by the other side (the engine has no "read" state to show), ! error
fun sentTicks(status: CIStatus): Pair<String, Color> = when (status) {
  is CIStatus.SndNew -> "◷" to KaliMuted
  is CIStatus.SndSent -> "✓" to KaliMuted
  is CIStatus.SndRcvd -> "✓✓" to KaliOk
  is CIStatus.SndErrorAuth, is CIStatus.CISSndError -> "!" to KaliError
  is CIStatus.SndWarning -> "!" to KaliMuted
  else -> "" to KaliMuted
}

fun openAddContact(initial: String = "") {
  val closeAll = { ModalManager.start.closeModals() }
  ModalManager.start.showCustomModal { close -> AddByNameView(chatModel.currentRemoteHost.value?.remoteHostId, close = { close(); closeAll() }, initial = initial) }
}

fun openNewGroup() {
  val closeAll = { ModalManager.start.closeModals() }
  ModalManager.start.showCustomModal { close -> AddGroupView(chatModel, chatModel.currentRemoteHost.value, close, closeAll) }
}

fun openInviteContacts() {
  val e = chatModel.currentUser.value?.userId?.let { SapatDirectory.shownEntry(it, chatModel.remoteHostId()) }
  val text = String.format(generalGetString(MR.strings.sapat_invite_text), e?.name ?: chatModel.currentUser.value?.profile?.displayName ?: "", e?.code ?: "")
  ModalManager.start.showModalCloseable { _ -> SapatInviteContactsView(text, SapatInviteLabels(
    generalGetString(MR.strings.sapat_invite_contacts), generalGetString(MR.strings.sapat_invite_permission), generalGetString(MR.strings.sapat_invite_grant),
    generalGetString(MR.strings.sapat_invite_none), generalGetString(MR.strings.sapat_invite_sent), generalGetString(MR.strings.sapat_invite_send),
    { n -> String.format(generalGetString(MR.strings.sapat_invite_next), n) })) }
}

private fun initials(name: String): String {
  val parts = name.trim().split(Regex("[\\s._-]+")).filter { it.isNotEmpty() }
  return when {
    parts.isEmpty() -> "?"
    parts.size == 1 -> parts[0].take(2)
    else -> "${parts[0].first()}${parts[1].first()}"
  }.uppercase()
}

// A square terminal tile with initials, or the profile picture
@Composable
fun SapatInitials(name: String, size: Dp) {
  Box(Modifier.size(size).clip(RoundedCornerShape(4.dp)).background(KaliBar).border(1.dp, KaliLine, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
    Text(initials(name), color = KaliText, fontSize = (size.value * 0.36f).sp, fontWeight = FontWeight.Medium)
  }
}

@Composable
fun SapatAvatar(cInfo: ChatInfo, size: Dp) {
  when {
    cInfo.image != null -> ChatInfoImage(cInfo, size = size)
    cInfo is ChatInfo.Local -> Box(Modifier.size(size).clip(RoundedCornerShape(4.dp)).background(KaliBar).border(1.dp, KaliLine, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
      Icon(painterResource(MR.images.ic_bookmark), null, Modifier.size(size * 0.5f), tint = KaliSecondary)
    }
    cInfo is ChatInfo.Group || cInfo is ChatInfo.Direct -> SapatInitials(cInfo.chatViewName, size)
    else -> ChatInfoImage(cInfo, size = size)
  }
}
