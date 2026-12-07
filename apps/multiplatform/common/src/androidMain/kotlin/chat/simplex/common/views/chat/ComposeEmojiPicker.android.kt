package chat.simplex.common.views.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import chat.simplex.common.ui.theme.*
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource

// Shapat: the emoji button at the left end of the message field opens a panel of common emoji above it.
// The keyboard's own emoji panel works as well.
private val commonEmoji = listOf(
  "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇", "🙂", "🙃", "😉", "😌", "😍", "🥰",
  "😘", "😗", "😙", "😚", "😋", "😛", "😝", "😜", "🤪", "🤨", "🧐", "🤓", "😎", "🥳", "😏", "😒",
  "😞", "😔", "😟", "😕", "🙁", "😣", "😖", "😫", "😩", "🥺", "😢", "😭", "😤", "😠", "😡", "🤯",
  "😳", "🥵", "🥶", "😱", "😨", "😰", "😥", "😓", "🤗", "🤔", "🤭", "🤫", "🤥", "😶", "😐", "😑",
  "😬", "🙄", "😯", "😦", "😧", "😮", "😲", "🥱", "😴", "🤤", "😪", "😵", "🤐", "🥴", "🤢", "🤮",
  "👍", "👎", "👌", "✌️", "🤞", "🤝", "👏", "🙌", "🙏", "💪", "👋", "🤙", "👀", "🫶", "❤️", "🧡",
  "💛", "💚", "💙", "💜", "🖤", "🤍", "💔", "💯", "🔥", "✨", "🎉", "🎂", "🍻", "☕", "⚽", "🚗",
  "✅", "❌", "⚠️", "❓", "❗", "💤", "💰", "📈", "📉", "📌", "📎", "📷", "🎵", "🌞", "🌙", "⭐",
)

@Composable
actual fun ComposeEmojiButton(pickerShown: MutableState<Boolean>, enabled: Boolean, onEmoji: (String) -> Unit) {
  Box {
    IconButton({ pickerShown.value = !pickerShown.value }, Modifier.size(44.dp), enabled = enabled) {
      Icon(painterResource(MR.images.ic_mood), stringResource(MR.strings.icon_descr_emoji), Modifier.size(24.dp), tint = if (enabled) KaliSecondary else KaliMuted)
    }
    if (pickerShown.value) {
      Popup(popupPositionProvider = AboveFieldPosition, onDismissRequest = { pickerShown.value = false }, properties = PopupProperties(focusable = false)) {
        Surface(Modifier.fillMaxWidth().heightIn(max = 280.dp), shape = RoundedCornerShape(10.dp), color = KaliBar, elevation = 8.dp) {
          LazyVerticalGrid(GridCells.Adaptive(44.dp), contentPadding = PaddingValues(6.dp)) {
            items(commonEmoji) { e ->
              Box(Modifier.size(44.dp).clickable { onEmoji(e) }, contentAlignment = Alignment.Center) {
                Text(e, fontSize = 24.sp, fontFamily = EmojiFont)
              }
            }
          }
        }
      }
    }
  }
}

private object AboveFieldPosition : PopupPositionProvider {
  override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
    IntOffset(0, (anchorBounds.top - popupContentSize.height - 8).coerceAtLeast(0))
}
