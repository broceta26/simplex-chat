package chat.simplex.common.views.localauth

import androidx.compose.foundation.layout.*
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import chat.simplex.common.ui.theme.*
import androidx.compose.material.Icon
import androidx.compose.ui.text.style.TextAlign
import dev.icerock.moko.resources.compose.painterResource
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.DEFAULT_PADDING
import chat.simplex.common.views.chat.group.ProgressIndicator
import chat.simplex.common.views.helpers.*
import chat.simplex.res.*

@Composable
fun PasscodeView(
  passcode: MutableState<String>,
  title: String,
  reason: String? = null,
  submitLabel: String,
  submitEnabled: ((String) -> Boolean)? = null,
  buttonsEnabled: State<Boolean> = remember { mutableStateOf(true) },
  showCancel: Boolean = true,
  @Suppress("UNUSED_PARAMETER") checkOnly: Boolean = false,
  submit: () -> Unit,
  cancel: () -> Unit,
) {
  val focusRequester = remember { FocusRequester() }

  @Composable
  fun Modifier.handleKeyboard(): Modifier {
    val numbers = remember {
      arrayOf(
        Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine,
        Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9
      )
    }
    return onPreviewKeyEvent {
      if (it.key in numbers && it.type == KeyEventType.KeyDown) {
        if (passcode.value.length < 16) {
          passcode.value += numbers.indexOf(it.key) % 10
        }
        true
      } else if (it.key == Key.Backspace && it.type == KeyEventType.KeyDown && (it.isCtrlPressed || it.isMetaPressed)) {
        passcode.value = ""
        true
      } else if (it.key == Key.Backspace && it.type == KeyEventType.KeyDown) {
        passcode.value = passcode.value.dropLast(1)
        true
      } else if ((it.key == Key.Enter || it.key == Key.NumPadEnter) && it.type == KeyEventType.KeyUp) {
        if ((submitEnabled?.invoke(passcode.value) != false && passcode.value.length >= 4)) {
          submit()
        }
        true
      } else {
        false
      }
    }
  }

  // Shapat: the keypad itself carries Submit (green check, bottom right) and Cancel (red X, bottom left);
  // where cancelling is not allowed the X clears the entered digits instead.
  val submitAllowed = submitEnabled?.invoke(passcode.value) != false && passcode.value.length >= 4 && buttonsEnabled.value
  val keys = PasscodeKeys(
    submitLabel = submitLabel,
    submitEnabled = submitAllowed,
    submit = submit,
    cancelLabel = generalGetString(MR.strings.cancel_verb),
    cancel = if (showCancel) cancel else null,
    cancelEnabled = buttonsEnabled.value,
  )

  @Composable
  fun VerticalLayout() {
    Column(
      Modifier.fillMaxSize().systemBarsPadding().handleKeyboard().focusRequester(focusRequester),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      TtyLogin(passcode, title, reason, Modifier.fillMaxWidth().padding(horizontal = DEFAULT_PADDING).padding(top = DEFAULT_PADDING))
      PasscodeEntry(passcode, true, keys, Modifier.weight(1f).padding(horizontal = DEFAULT_PADDING, vertical = DEFAULT_PADDING))
    }
  }

  @Composable
  fun HorizontalLayout() {
    Row(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = DEFAULT_PADDING).handleKeyboard().focusRequester(focusRequester), horizontalArrangement = Arrangement.Center) {
      Column(
        Modifier.weight(1f, fill = false).padding(start = DEFAULT_PADDING, end = DEFAULT_PADDING, top = DEFAULT_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
      ) {
        TtyLogin(passcode, title, reason, Modifier.fillMaxWidth())
        PasscodeEntry(passcode, false, keys, Modifier.weight(1f).padding(vertical = DEFAULT_PADDING))
      }
    }
  }

  if (windowOrientation() == WindowOrientation.PORTRAIT || appPlatform.isDesktop) {
    VerticalLayout()
  } else {
    HorizontalLayout()
  }
  if (!buttonsEnabled.value) {
    ProgressIndicator()
  }
  val view = LocalMultiplatformView()
  LaunchedEffect(Unit) {
    hideKeyboard(view, true)
    focusRequester.requestFocus()
    // Disallow to steal a focus by clicking on buttons or using Tab
    focusRequester.captureFocus()
  }
}

// the small line on the lock screen: the app and its version
fun ttyBanner(versionName: String = appVersionInfo.first): String = "Shapat $versionName"

// Shapat: the lock screen: a lock, what to do ("Enter PIN", "New PIN"), the digits as dots; the keypad is below.
@Composable
private fun TtyLogin(passcode: MutableState<String>, title: String, reason: String?, modifier: Modifier) {
  Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Icon(painterResource(MR.images.ic_lock), null, Modifier.size(36.dp), tint = KaliOk)
    Spacer(Modifier.height(12.dp))
    Text(title, color = KaliText, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    if (reason != null) {
      Text(reason, Modifier.padding(top = 4.dp), color = MaterialTheme.colors.secondary, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
    Spacer(Modifier.height(16.dp))
    Text(
      if (passcode.value.isEmpty()) "○ ○ ○ ○" else "●".repeat(passcode.value.length).toList().joinToString(" "),
      Modifier.heightIn(min = 28.dp),
      color = if (passcode.value.isEmpty()) KaliMuted else KaliText, fontSize = 22.sp, letterSpacing = 2.sp
    )
    Spacer(Modifier.height(8.dp))
    Text(ttyBanner(), color = KaliMuted, fontSize = 12.sp)
  }
}
