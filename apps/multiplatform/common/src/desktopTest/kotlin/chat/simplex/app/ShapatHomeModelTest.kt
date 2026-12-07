package chat.simplex.app

import chat.simplex.common.model.*
import kotlinx.datetime.Instant
import kotlin.test.*

// The home screen's chat list: filters, search, pinned and archived chats (chat tags), and the call log.
class ShapatHomeModelTest {
  private val archived = 1L
  private val pinned = 2L

  private fun profile(name: String) = LocalProfile.sampleData.copy(displayName = name, fullName = "")
  private fun contact(id: Long, name: String, tags: List<Long> = listOf(), favorite: Boolean = false) =
    ChatInfo.Direct(Contact.sampleData.copy(contactId = id, localDisplayName = name, profile = profile(name), chatTags = tags,
      chatSettings = Contact.sampleData.chatSettings.copy(favorite = favorite)))
  private fun group(id: Long, name: String, tags: List<Long> = listOf()) = ChatInfo.Group(
    GroupInfo.sampleData.copy(groupId = id, localDisplayName = name, groupProfile = GroupProfile.sampleData.copy(displayName = name, fullName = ""), chatTags = tags),
    groupChatScope = null
  )
  private fun chat(cInfo: ChatInfo, unread: Int = 0) = Chat(null, cInfo, listOf(), Chat.ChatStats(unreadCount = unread))

  private val ana = chat(contact(2, "ana"), unread = 2)
  private val gile = chat(contact(3, "gile", tags = listOf(pinned)))
  private val sonja = chat(contact(4, "sonja", favorite = true))
  private val old = chat(contact(5, "old", tags = listOf(archived)))
  private val ekipa = chat(group(9, "fx-ekipa"))
  private val notes = chat(ChatInfo.Local(NoteFolder.sampleData))
  private val all = listOf(ana, gile, sonja, old, ekipa, notes)

  private fun names(l: List<Chat>) = l.map { it.chatInfo.chatViewName }

  @Test
  fun allShowsPinnedFirstWithoutArchivedOrNotes() {
    assertEquals(listOf("gile", "ana", "sonja", "fx-ekipa"), names(ShapatTags.homeChats(all, HomeFilter.All, "", archived, pinned)))
  }

  @Test
  fun filters() {
    assertEquals(listOf("ana"), names(ShapatTags.homeChats(all, HomeFilter.Unread, "", archived, pinned)))
    assertEquals(listOf("sonja"), names(ShapatTags.homeChats(all, HomeFilter.Favourites, "", archived, pinned)))
    assertEquals(listOf("fx-ekipa"), names(ShapatTags.homeChats(all, HomeFilter.Groups, "", archived, pinned)))
  }

  @Test
  fun searchFindsArchivedChatsToo() {
    assertEquals(listOf("old"), names(ShapatTags.homeChats(all, HomeFilter.All, "OL", archived, pinned)))
  }

  @Test
  fun withoutTagsNothingIsPinnedOrArchived() {
    assertEquals(listOf("ana", "gile", "sonja", "old", "fx-ekipa"), names(ShapatTags.homeChats(all, HomeFilter.All, "", null, null)))
    assertEquals(listOf(), ShapatTags.archivedChats(all, null))
  }

  @Test
  fun archivedList() {
    assertEquals(listOf("old"), names(ShapatTags.archivedChats(all, archived)))
  }

  @Test
  fun anOpenArchivedChatStaysInTheList() {
    assertEquals(listOf("gile", "ana", "sonja", "old", "fx-ekipa"), names(ShapatTags.homeChats(all, HomeFilter.All, "", archived, pinned, openChatId = old.id)))
  }

  @Test
  fun withTagKeepsOtherTags() {
    assertEquals(listOf(7L, 1L), ShapatTags.withTag(listOf(7L), 1L, on = true))
    assertEquals(listOf(7L, 1L), ShapatTags.withTag(listOf(7L, 1L), 1L, on = true))
    assertEquals(listOf(7L), ShapatTags.withTag(listOf(7L, 1L), 1L, on = false))
    assertEquals(listOf(1L), ShapatTags.withTag(null, 1L, on = true))
  }

  private fun callItem(id: Long, content: CIContent, ts: String) =
    ChatItem.getSampleData(id = id, ts = Instant.parse(ts)).copy(content = content)

  @Test
  fun callLogKeepsOneEntryPerCallWithTheNewestState() {
    val anaInfo = contact(2, "ana")
    val pending = ShapatCallLog.entryOf(null, 1, anaInfo, callItem(10, CIContent.RcvCall(CICallStatus.Pending, 0), "2026-12-07T10:00:00Z"))!!
    val missed = ShapatCallLog.entryOf(null, 1, anaInfo, callItem(10, CIContent.RcvCall(CICallStatus.Missed, 0), "2026-12-07T10:00:00Z"))!!
    val out = ShapatCallLog.entryOf(null, 1, anaInfo, callItem(11, CIContent.SndCall(CICallStatus.Ended, 65), "2026-12-07T11:00:00Z"))!!
    var log = ShapatCallLog.merge(listOf(), pending)
    log = ShapatCallLog.merge(log, missed)
    log = ShapatCallLog.merge(log, out)
    assertEquals(listOf(11L, 10L), log.map { it.itemId })
    assertTrue(log[1].missed)
    assertFalse(log[0].missed)
    assertEquals(65, log[0].duration)
  }

  @Test
  fun callsOfALinkedPhoneAndOfThisDeviceAreKeptApart() {
    val anaInfo = contact(2, "ana")
    val local = ShapatCallLog.entryOf(null, 1, anaInfo, callItem(10, CIContent.RcvCall(CICallStatus.Missed, 0), "2026-12-07T10:00:00Z"))!!
    val remote = ShapatCallLog.entryOf(5, 1, anaInfo, callItem(10, CIContent.SndCall(CICallStatus.Ended, 3), "2026-12-07T10:00:00Z"))!!
    val log = ShapatCallLog.merge(ShapatCallLog.merge(listOf(), local), remote)
    assertEquals(2, log.size)
  }

  @Test
  fun onlyCallsInDirectChatsAreLogged() {
    assertNull(ShapatCallLog.entryOf(null, 1, contact(2, "ana"), callItem(1, CIContent.SndMsgContent(MsgContent.MCText("hi")), "2026-12-07T10:00:00Z")))
    assertNull(ShapatCallLog.entryOf(null, 1, group(9, "g"), callItem(2, CIContent.RcvCall(CICallStatus.Missed, 0), "2026-12-07T10:00:00Z")))
  }
}
