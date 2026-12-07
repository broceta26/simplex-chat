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
import chat.simplex.common.ui.theme.*

// Shapat: a switch in the graphite skin: green when on, grey when off; the whole 48×44dp box is the touch target.
@Composable
fun DefaultSwitch(
  checked: Boolean,
  onCheckedChange: ((Boolean) -> Unit)?,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
  colors: SwitchColors? = null
) {
  Box(modifier.sizeIn(minWidth = 48.dp, minHeight = 44.dp), contentAlignment = Alignment.Center) {
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      enabled = enabled,
      interactionSource = interactionSource,
      colors = colors ?: SwitchDefaults.colors(
        checkedThumbColor = KaliOk,
        checkedTrackColor = KaliOk,
        checkedTrackAlpha = 0.5f,
        uncheckedThumbColor = KaliSecondary,
        uncheckedTrackColor = KaliLine,
        uncheckedTrackAlpha = 1f,
      )
    )
  }
}
