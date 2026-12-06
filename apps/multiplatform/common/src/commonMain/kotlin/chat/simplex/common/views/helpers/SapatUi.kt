package chat.simplex.common.views.helpers

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.ui.theme.*

// Shapat building blocks. The whole app is one dark terminal: monospace, square edges, bracketed buttons,
// a green tmux status bar on top, prompts and key bars at the bottom.
// Interactive outlines use the muted colour (3:1 or more on the background); the line colour is only for decorative edges.

private val termRadius = RoundedCornerShape(3.dp)
private val mono = FontFamily.Monospace

// The Shapat release number people see ("Shapat 16 (tty1)", "version = 16 (7.1.8)"); raise it with every release
const val SAPAT_RELEASE = 18

// the smallest touch target for anything tappable
val SAPAT_TOUCH: Dp = 44.dp

@Composable
fun SapatPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
  val color = if (enabled) KaliAccent else MaterialTheme.colors.secondary
  Box(
    modifier.fillMaxWidth().heightIn(min = 52.dp).clip(termRadius).border(1.dp, color, termRadius)
      .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center
  ) {
    Text("[ $text ]", color = color, fontFamily = mono, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
  }
}

@Composable
fun SapatSecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
  Box(
    modifier.heightIn(min = 46.dp).clip(termRadius).border(1.dp, MaterialTheme.colors.secondary, termRadius)
      .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center
  ) {
    Text("[ $text ]", color = if (enabled) MaterialTheme.colors.onBackground else MaterialTheme.colors.secondary, fontFamily = mono, fontWeight = FontWeight.Medium)
  }
}

@Composable
fun SapatCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Column(
    modifier.fillMaxWidth().clip(termRadius)
      .background(MaterialTheme.colors.surface)
      .border(1.dp, MaterialTheme.colors.secondaryVariant, termRadius)
      .padding(16.dp),
    content = content
  )
}

// A section label like a config file section: [profile]
@Composable
fun SapatLabel(text: String, modifier: Modifier = Modifier) {
  Text("[${text.lowercase().replace(' ', '_')}]", modifier, color = KaliWhite, fontFamily = mono, fontWeight = FontWeight.Bold, fontSize = 14.sp)
}

@Composable
fun SapatCodeText(code: String) {
  Text(code, fontFamily = mono, fontSize = 26.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colors.primary)
}

@Composable
fun sapatFieldColors(): TextFieldColors =
  TextFieldDefaults.outlinedTextFieldColors(
    backgroundColor = MaterialTheme.colors.background,
    // the muted colour, not the line colour: an input needs a 3:1 outline
    unfocusedBorderColor = MaterialTheme.colors.secondary,
    focusedBorderColor = KaliAccent,
    cursorColor = MaterialTheme.colors.onBackground,
    focusedLabelColor = KaliAccent,
  )

fun sapatFieldShape(): androidx.compose.ui.graphics.Shape = termRadius

// --- terminal pieces ---

// One tmux window tab: the active one is white bold, the others muted.
class TmuxTab(val label: String, val active: Boolean, val onClick: (() -> Unit)? = null)

// The dark top bar (a tmux status line): window tabs on the left, a muted status on the right.
@Composable
fun TmuxBar(tabs: List<TmuxTab>, status: String?, modifier: Modifier = Modifier, onStatusClick: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) {
  Row(
    modifier.fillMaxWidth().background(TopBar).heightIn(min = 36.dp).padding(start = 6.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
      tabs.forEach { tab ->
        val click = tab.onClick
        Box(
          Modifier.heightIn(min = 36.dp).then(if (click != null) Modifier.clickable(role = Role.Tab, onClick = click) else Modifier).padding(horizontal = 1.dp),
          contentAlignment = Alignment.Center
        ) {
          Text(
            tab.label,
            Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            color = if (tab.active) TopBarInk else KaliMuted,
            fontFamily = mono, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false
          )
        }
      }
    }
    if (status != null) {
      Text(
        status,
        Modifier.then(if (onStatusClick != null) Modifier.heightIn(min = 36.dp).clickable(onClick = onStatusClick).wrapContentHeight() else Modifier).padding(horizontal = 6.dp),
        color = KaliMuted, fontFamily = mono, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
      )
    }
    trailing()
  }
}

// The shell prompt in the Kali zsh shape, on two lines:
//   ┌──(you㉿shapat)-[~]
//   └─$ command
// The frame, your name and the $ are the one blue accent; the path is white.
// Kali's ㉿ between the user and the host; Android's monospace font has no ㉿, and its fallback glyph runs over the
// name, so the phone shows @ there.
val sapatPromptAt: String get() = if (chat.simplex.common.platform.appPlatform.isAndroid) "@" else "㉿"

fun sapatPromptHead(user: String, host: String = "shapat", path: String = "~"): AnnotatedString = buildAnnotatedString {
  withStyle(SpanStyle(color = KaliMe)) { append("┌──(") }
  withStyle(SpanStyle(color = KaliMe, fontWeight = FontWeight.Bold)) { append("$user$sapatPromptAt$host") }
  withStyle(SpanStyle(color = KaliMe)) { append(")-[") }
  withStyle(SpanStyle(color = KaliWhite, fontWeight = FontWeight.Bold)) { append(path) }
  withStyle(SpanStyle(color = KaliMe)) { append("]") }
}

fun sapatPromptTail(command: String = ""): AnnotatedString = buildAnnotatedString {
  withStyle(SpanStyle(color = KaliMe)) { append("└─") }
  withStyle(SpanStyle(color = KaliMe, fontWeight = FontWeight.Bold)) { append("$ ") }
  if (command.isNotEmpty()) withStyle(SpanStyle(color = KaliText)) { append(command) }
}

fun sapatPrompt(user: String, host: String = "shapat", path: String = "~", command: String = ""): AnnotatedString =
  buildAnnotatedString {
    append(sapatPromptHead(user, host, path))
    append("\n")
    append(sapatPromptTail(command))
  }

// A blinking block cursor.
@Composable
fun TermCursor(height: Dp = 18.dp, color: Color = KaliText) {
  val t = rememberInfiniteTransition()
  val a by t.animateFloat(1f, 0f, infiniteRepeatable(keyframes { durationMillis = 1100; 1f at 0; 1f at 549; 0f at 550; 0f at 1099 }))
  Box(Modifier.padding(start = 1.dp).size(width = 9.dp, height = height).alpha(a).background(color))
}

// A prompt line with a blinking cursor at the end.
@Composable
fun PromptLine(prompt: AnnotatedString, modifier: Modifier = Modifier, cursor: Boolean = true, fontSize: TextUnit = 15.sp) {
  val lines = prompt.text.count { it == '\n' } + 1
  // a two-line Kali prompt: the cursor stands after the "└─$" on the second line
  Row(modifier, verticalAlignment = if (lines > 1) Alignment.Bottom else Alignment.CenterVertically) {
    Text(prompt, fontFamily = mono, fontSize = fontSize, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
    if (cursor) Box(if (lines > 1) Modifier.padding(bottom = 1.dp) else Modifier) { TermCursor() }
  }
}

// A key in a bottom key bar: [+] new
@Composable
fun TermKey(
  key: String,
  label: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  contentDescription: String? = null,
  interactionSource: MutableInteractionSource? = null,
  muted: Boolean = !enabled,
) {
  Box(
    modifier.heightIn(min = SAPAT_TOUCH).widthIn(min = SAPAT_TOUCH)
      .clickable(interactionSource, LocalIndication.current, enabled = enabled, onClickLabel = contentDescription, role = Role.Button, onClick = onClick)
      .padding(horizontal = 8.dp),
    contentAlignment = Alignment.Center
  ) {
    Text(
      buildAnnotatedString {
        withStyle(SpanStyle(color = if (muted) KaliMuted else KaliAccent)) { append("[$key]") }
        if (label.isNotEmpty()) withStyle(SpanStyle(color = if (muted) KaliMuted else KaliText)) { append(" $label") }
      },
      fontFamily = mono, fontSize = 15.sp, maxLines = 1
    )
  }
}

// The bottom key bar.
@Composable
fun KeyBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
  Column(modifier.fillMaxWidth().background(KaliBar)) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(KaliLine))
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically, content = content)
  }
}

// A bordered square key, as on the lock keypad and next to the message prompt.
@Composable
fun BoxKey(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, contentDescription: String? = null, content: @Composable BoxScope.() -> Unit) {
  Box(
    modifier.sizeIn(minWidth = SAPAT_TOUCH, minHeight = SAPAT_TOUCH).clip(termRadius).border(1.dp, KaliMuted.copy(alpha = 0.55f), termRadius)
      .clickable(enabled = enabled, role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
    contentAlignment = Alignment.Center,
    content = content
  )
}

// A dashed separator line between rows.
@Composable
fun DashedLine(modifier: Modifier = Modifier, color: Color = KaliLine) {
  androidx.compose.foundation.Canvas(modifier.fillMaxWidth().height(1.dp)) {
    drawLine(color, androidx.compose.ui.geometry.Offset(0f, 0.5f), androidx.compose.ui.geometry.Offset(size.width, 0.5f), 1.dp.toPx(),
      pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
  }
}

// A config file line: key = value, or key [x], or key → action. The whole row is tappable.
@Composable
fun ConfigLine(key: String, value: AnnotatedString, onClick: (() -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
  Row(
    modifier.fillMaxWidth().heightIn(min = SAPAT_TOUCH).then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
      .padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(key, Modifier.weight(1f).padding(end = 8.dp), color = if (enabled) KaliText else KaliMuted, fontFamily = mono, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(value, fontFamily = mono, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
  }
}

fun configValue(v: String): AnnotatedString = buildAnnotatedString {
  withStyle(SpanStyle(color = KaliText)) { append("= ") }
  withStyle(SpanStyle(color = KaliText)) { append(v) }
}

fun configAction(v: String): AnnotatedString = buildAnnotatedString {
  withStyle(SpanStyle(color = KaliAccent)) { append("→ $v") }
}

fun configToggle(on: Boolean): AnnotatedString = buildAnnotatedString {
  withStyle(SpanStyle(color = if (on) KaliAccent else KaliText)) { append(if (on) "[x]" else "[ ]") }
}

// A config key from a label: "Your privacy" → your_privacy
fun configKey(label: String): String =
  label.trim().lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "_").trim('_')

// A group member's name colour: everyone else is white, you are always the blue accent.
fun memberColor(name: String, own: Boolean): Color =
  if (own) KaliMe else KaliMemberColors[Math.floorMod(name.hashCode(), KaliMemberColors.size)]
