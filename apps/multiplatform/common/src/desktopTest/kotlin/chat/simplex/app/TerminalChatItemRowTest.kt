package chat.simplex.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chat.simplex.common.views.chat.item.*
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TerminalChatItemRowTest {
  private val density = Density(1f)
  private val alice = ChatItemSender("alice", null, null, own = false, image = null)
  private val placed = mutableMapOf<String, Placed>()

  private fun messagePlaced(sender: ChatItemSender?, gutter: Dp = 0.dp, topGap: Dp = 0.dp, fontScale: Float = 1f, time: String? = null, message: @Composable (Modifier) -> Unit): Placed {
    renderScene {
      CompositionLocalProvider(LocalTerminalLayout provides true, LocalDensity provides Density(1f, fontScale)) {
        Box(Modifier.width(300.dp).record(placed, "row")) {
          TerminalChatItemRow(sender, gutter, topGap, time = time) { message(Modifier.record(placed, "message")) }
        }
      }
    }
    return placed.getValue("message").relativeTo(placed.getValue("row"))
  }

  private fun messageTop(sender: ChatItemSender?, message: @Composable (Modifier) -> Unit): Int = messagePlaced(sender, message = message).y

  // Shapat: every message is one log line, "12:38 alice> text": the time and name are a prefix on the first line
  // and the message hangs after it, on the same line, with no gap above — text and cards alike.
  @Test
  fun messageStartsOnThePrefixLine() {
    assertEquals(0, messageTop(alice) { Box(it.fixed(100, 22, 17)) })
    assertEquals(0, messageTop(alice) { Box(it.messageCard().fixed(100, 40, null)) })
    assertEquals(20, messagePlaced(alice, topGap = 20.dp) { Box(it.fixed(100, 22, 17)) }.y)
  }

  @Test
  fun messageHangsAfterThePrefix() {
    val short = messagePlaced(ChatItemSender("al", null, null, own = false, image = null), time = "12:38") { Box(it.fixed(100, 22, 17)) }
    val long = messagePlaced(ChatItemSender("alexandra", null, null, own = false, image = null), time = "12:38") { Box(it.fixed(100, 22, 17)) }
    assertTrue(short.x > 0, "after the prefix: ${short.x}")
    assertTrue(long.x > short.x, "a longer name pushes the text: ${short.x} ${long.x}")
  }

  @Test
  fun prefixTakesAtMostAboutHalfTheRow() {
    val m = messagePlaced(ChatItemSender("a".repeat(80), null, null, own = false, image = null), time = "12:38") { Box(it.fixed(100, 22, 17)) }
    assertTrue(m.x <= 300 * 0.45f + 10, "message at ${m.x}")
  }

  @Test
  fun withoutSenderTheMessageStartsAtTheGutter() {
    assertEquals(0, messagePlaced(null) { Box(it.fixed(100, 22, 17)) }.x)
    assertEquals(0, messageTop(null) { Box(it.messageCard().fixed(100, 40, null)) })
  }
}
