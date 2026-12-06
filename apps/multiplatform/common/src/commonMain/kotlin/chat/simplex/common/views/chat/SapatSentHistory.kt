package chat.simplex.common.views.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import chat.simplex.common.model.ChatItem
import chat.simplex.common.model.MsgContent

// Shapat: the shell's command history for the message field. Up puts your previous sent message into the
// field as a new message (the old one is not edited), Up again goes further back, Down comes forward, and
// Down after the newest one gives back what you were typing.
class SapatSentHistory {
  // -1: not browsing, the field holds your own draft; 0: the newest sent message, 1: the one before, …
  var position by mutableStateOf(-1)
    private set
  private var draft: String = ""

  val browsing: Boolean get() = position >= 0

  // The text for the field after Up, or null when there is nothing further back.
  fun up(history: List<String>, current: String): String? {
    if (position + 1 >= history.size) return null
    if (position < 0) draft = current
    position += 1
    return history[history.size - 1 - position]
  }

  // The text for the field after Down, or null when not browsing.
  fun down(history: List<String>): String? {
    if (position < 0) return null
    position -= 1
    return if (position < 0) draft.also { draft = "" } else history[history.size - 1 - position]
  }

  // After sending, or when the chat changes: the next Up starts from the newest message again.
  fun reset() {
    position = -1
    draft = ""
  }

  companion object {
    // On the desktop the arrows reach the history only from the first line (Up) or the last line (Down).
    fun onEdgeLine(up: Boolean, caretLine: Int, lineCount: Int): Boolean =
      if (up) caretLine <= 0 else caretLine >= lineCount - 1

    // Your sent text messages in this chat, oldest first, the way a shell keeps history: deleted, live and
    // empty ones are left out, and a message repeated right after itself is kept once.
    fun sentTexts(items: List<ChatItem>): List<String> {
      val out = ArrayList<String>()
      for (ci in items) {
        if (!ci.chatDir.sent || ci.meta.itemDeleted != null || ci.meta.isLive) continue
        val text = when (val mc = ci.content.msgContent) {
          is MsgContent.MCText -> mc.text
          is MsgContent.MCLink -> mc.text
          else -> null
        }
        if (text.isNullOrBlank()) continue
        if (out.lastOrNull() != text) out.add(text)
      }
      return out
    }
  }
}
