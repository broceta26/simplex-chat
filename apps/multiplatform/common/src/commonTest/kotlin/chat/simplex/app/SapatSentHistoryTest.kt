package chat.simplex.app

import chat.simplex.common.model.*
import chat.simplex.common.views.chat.SapatSentHistory
import kotlin.test.*

class SapatSentHistoryTest {
  private fun sent(id: Long, text: String, deleted: Boolean = false, live: Boolean = false) = ChatItem.getSampleData(
    id, CIDirection.DirectSnd(), text = text,
    itemDeleted = if (deleted) CIDeleted.Deleted(null) else null, itemLive = live
  )
  private fun received(id: Long, text: String) = ChatItem.getSampleData(id, CIDirection.DirectRcv(), text = text)

  @Test
  fun historyHasOnlyYourSentTextOldestFirst() {
    val items = listOf(
      sent(1, "first"), received(2, "theirs"), sent(3, "second"), sent(4, "second"),
      sent(5, "gone", deleted = true), sent(6, "typing…", live = true), sent(7, "  "), sent(8, "third"),
      ChatItem.getFileMsgContentSample(9, text = "a caption"),
    )
    assertEquals(listOf("first", "second", "third"), SapatSentHistory.sentTexts(items))
  }

  @Test
  fun upGoesBackDownComesForwardAndGivesBackTheDraft() {
    val history = listOf("first", "second", "third")
    val h = SapatSentHistory()
    assertNull(h.down(history), "Down does nothing before Up")
    assertFalse(h.browsing)
    assertEquals("third", h.up(history, "my draft"))
    assertTrue(h.browsing)
    assertEquals("second", h.up(history, "third"))
    assertEquals("first", h.up(history, "second"))
    assertNull(h.up(history, "first"), "nothing before the oldest")
    assertEquals("second", h.down(history))
    assertEquals("third", h.down(history))
    assertEquals("my draft", h.down(history), "after the newest comes the draft")
    assertFalse(h.browsing)
    assertNull(h.down(history))
  }

  @Test
  fun resetStartsFromTheNewestAgain() {
    val history = listOf("first", "second")
    val h = SapatSentHistory()
    h.up(history, "")
    h.up(history, "second")
    h.reset()
    assertFalse(h.browsing)
    assertEquals("second", h.up(history, ""))
  }

  @Test
  fun emptyHistoryDoesNothing() {
    val h = SapatSentHistory()
    assertNull(h.up(emptyList(), "draft"))
    assertFalse(h.browsing)
  }

  @Test
  fun arrowsReachTheHistoryOnlyFromTheEdgeLines() {
    assertTrue(SapatSentHistory.onEdgeLine(up = true, caretLine = 0, lineCount = 3))
    assertFalse(SapatSentHistory.onEdgeLine(up = true, caretLine = 1, lineCount = 3))
    assertTrue(SapatSentHistory.onEdgeLine(up = false, caretLine = 2, lineCount = 3))
    assertFalse(SapatSentHistory.onEdgeLine(up = false, caretLine = 1, lineCount = 3))
    assertTrue(SapatSentHistory.onEdgeLine(up = false, caretLine = 0, lineCount = 1))
  }
}
