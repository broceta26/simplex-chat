package chat.simplex.common.views.localauth

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import dev.icerock.moko.resources.compose.painterResource
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import chat.simplex.common.platform.appPlatform
import chat.simplex.common.ui.theme.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import chat.simplex.common.views.helpers.generalGetString
import chat.simplex.res.*

// Shapat: the keypad's action keys. Submit is the green check; cancel is the red X, or clears the digits when cancel is null.
class PasscodeKeys(
  val submitLabel: String,
  val submitEnabled: Boolean,
  val submit: () -> Unit,
  val cancelLabel: String,
  val cancel: (() -> Unit)?,
  val cancelEnabled: Boolean = true,
)

@Composable
fun PasscodeEntry(
  password: MutableState<String>,
  vertical: Boolean,
  keys: PasscodeKeys,
  modifier: Modifier = Modifier,
) {
  // Shapat: the entered PIN is shown on the "Password:" line above, so the keypad stands alone
  Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
    BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
      if (vertical) {
        VerticalPasswordGrid(password, keys)
      } else {
        HorizontalPasswordGrid(password, keys)
      }
    }
  }
}

@Composable
fun PasscodeView(password: MutableState<String>) {
  var showPasscode by rememberSaveable { mutableStateOf(false) }
  Text(
    if (password.value.isEmpty()) "" else remember(password.value, showPasscode) { splitPassword(showPasscode, password.value) },
    Modifier.padding(vertical = 10.dp).clickable { showPasscode = !showPasscode },
    style = MaterialTheme.typography.body1
  )
}

// the keypad fills the space down to the bottom edge; on a wide desktop window the keys stop growing in width
private val DesktopKeyMax = 160.dp

private val KeyGap = 8.dp

@Composable
private fun BoxWithConstraintsScope.VerticalPasswordGrid(password: MutableState<String>, keys: PasscodeKeys) {
  var w = (maxWidth - KeyGap * 2) / 3
  var h = minOf((maxHeight - KeyGap * 3) / 4, 64.dp)
  if (!appPlatform.isAndroid) {
    w = minOf(w, DesktopKeyMax)
  }
  Column(verticalArrangement = Arrangement.spacedBy(KeyGap)) {
    DigitsRow(w, h, 1, 2, 3, password)
    DigitsRow(w, h, 4, 5, 6, password)
    DigitsRow(w, h, 7, 8, 9, password)
    Row(Modifier.requiredHeight(h), horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
      CancelKey(w, h, password, keys)
      PasswordDigit(w, h, 0, password)
      SubmitKey(w, h, keys)
    }
  }
}

@Composable
private fun BoxWithConstraintsScope.HorizontalPasswordGrid(password: MutableState<String>, keys: PasscodeKeys) {
  val w = minOf((maxWidth - KeyGap * 3) / 4, maxHeight / 3 * 1.5f)
  val h = (maxHeight - KeyGap * 2) / 3
  Column(verticalArrangement = Arrangement.spacedBy(KeyGap)) {
    Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
      DigitsRow(w, h, 1, 2, 3, password)
      CancelKey(w, h, password, keys)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
      DigitsRow(w, h, 4, 5, 6, password)
      PasswordDigit(w, h, 0, password)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
      DigitsRow(w, h, 7, 8, 9, password)
      SubmitKey(w, h, keys)
    }
  }
}

@Composable
private fun CancelKey(w: Dp, h: Dp, password: MutableState<String>, keys: PasscodeKeys) {
  val cancel = keys.cancel
  val enabled = cancel == null || keys.cancelEnabled
  PasswordButton(w, h, enabled = enabled, action = { if (cancel != null) cancel() else password.value = "" }) {
    Text(
      "✕", Modifier.clearAndSetSemantics { contentDescription = if (cancel != null) keys.cancelLabel else generalGetString(MR.strings.clear_verb) },
      color = KaliError.copy(alpha = if (enabled) 1f else DisabledAlpha), fontSize = 24.sp, fontFamily = FontFamily.Monospace
    )
  }
}

@Composable
private fun SubmitKey(w: Dp, h: Dp, keys: PasscodeKeys) {
  PasswordButton(w, h, enabled = keys.submitEnabled, action = keys.submit) {
    Text(
      "⏎", Modifier.clearAndSetSemantics { contentDescription = keys.submitLabel },
      color = KaliAccent.copy(alpha = if (keys.submitEnabled) 1f else DisabledAlpha), fontSize = 26.sp, fontFamily = FontFamily.Monospace
    )
  }
}

private val KeyIconSize = 36.dp
private const val DisabledAlpha = 0.3f

private fun splitPassword(showPassword: Boolean, password: String): String {
  val n = if (password.length < 8) 8 else 4
  return password.mapIndexed { index, c -> (if (showPassword) c.toString() else "●") + (if ((index + 1) % n == 0) " " else "") }.joinToString("")
}

@Composable
private fun DigitsRow(w: Dp, h: Dp, d1: Int, d2: Int, d3: Int, password: MutableState<String>) {
  Row(Modifier.height(h), horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
    PasswordDigit(w, h, d1, password)
    PasswordDigit(w, h, d2, password)
    PasswordDigit(w, h, d3, password)
  }
}

@Composable
private fun PasswordDigit(w: Dp, h: Dp, d: Int, password: MutableState<String>) {
  val s = d.toString()
  return PasswordButton(w, h, action = {
    if (password.value.length < 16) {
      password.value += s
    }
  }) {
    Text(
      s,
      style = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        fontFamily = FontFamily.Monospace
      ),
      color = KaliText
    )
  }
}

@Composable
private fun PasswordButton(w: Dp, h: Dp, action: () -> Unit, enabled: Boolean = true, content: @Composable BoxScope.() -> Unit) {
  return Box(
    // Shapat: a bordered square key
    Modifier.size(w, h)
      .clip(RoundedCornerShape(3.dp))
      .border(1.dp, KaliLine, RoundedCornerShape(3.dp))
      .clickable(enabled = enabled) { action() },
    contentAlignment = Alignment.Center
  ) {
    content()
  }
}

@Composable
fun VerticalDivider(
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colors.onSurface.copy(alpha = DividerAlpha),
  thickness: Dp = 1.dp,
  startIndent: Dp = 0.dp
) {
  val indentMod = if (startIndent.value != 0f) {
    Modifier.padding(top = startIndent)
  } else {
    Modifier
  }
  val targetThickness = if (thickness == Dp.Hairline) {
    (1f / LocalDensity.current.density).dp
  } else {
    thickness
  }
  Box(
    modifier.then(indentMod)
      .fillMaxHeight()
      .width(targetThickness)
      .background(color = color)
  )
}

private const val DividerAlpha = 0.12f
