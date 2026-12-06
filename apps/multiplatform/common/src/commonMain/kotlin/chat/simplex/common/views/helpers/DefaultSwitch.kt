package chat.simplex.common.views.helpers

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.ui.theme.KaliAccent

// Shapat: a switch is a terminal checkbox, [x] in green or [ ]; the whole 48×44dp box is the touch target.
@Composable
fun DefaultSwitch(
  checked: Boolean,
  onCheckedChange: ((Boolean) -> Unit)?,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
  @Suppress("UNUSED_PARAMETER") colors: SwitchColors? = null
) {
  Box(
    modifier.sizeIn(minWidth = 48.dp, minHeight = 44.dp)
      .then(if (onCheckedChange != null) Modifier.toggleable(checked, interactionSource, LocalIndication.current, enabled = enabled, role = Role.Switch) { onCheckedChange(it) } else Modifier),
    contentAlignment = Alignment.Center
  ) {
    Text(
      if (checked) "[x]" else "[ ]",
      color = when {
        !enabled -> MaterialTheme.colors.secondary
        checked -> KaliAccent
        else -> MaterialTheme.colors.onBackground
      },
      fontFamily = FontFamily.Monospace, fontSize = 15.sp
    )
  }
}
