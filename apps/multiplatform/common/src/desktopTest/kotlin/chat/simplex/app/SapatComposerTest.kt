package chat.simplex.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextStyle
import chat.simplex.common.model.Chat
import chat.simplex.common.model.ChatModel
import chat.simplex.common.platform.PlatformTextField
import chat.simplex.common.platform.chatParseMarkdown
import chat.simplex.common.ui.theme.SimpleXTheme
import chat.simplex.common.views.helpers.AttachmentOption
import chat.simplex.common.views.chat.ComposeState
import chat.simplex.common.views.chat.ComposeView
import chat.simplex.common.views.chat.ComposeMessage
import chat.simplex.common.views.chat.SapatSentHistory
import chat.simplex.common.model.CIDirection
import chat.simplex.common.model.ChatItem
import java.net.URI
import kotlin.io.path.createTempFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class SapatComposerTest {
  @Test
  fun enterSendsAndShiftEnterInsertsLineBreak() = runComposeUiTest {
    val state = mutableStateOf(ComposeState(useLinkPreviews = false))
    val sent = mutableListOf<String>()
    setContent {
      SimpleXTheme {
        PlatformTextField(
          composeState = state,
          sendMsgEnabled = true,
          disabledText = null,
          sendMsgButtonDisabled = state.value.message.text.isBlank(),
          textStyle = mutableStateOf(TextStyle.Default),
          showDeleteTextButton = mutableStateOf(false),
          placeholder = "",
          showVoiceButton = false,
          onMessageChange = { state.value = state.value.copy(message = it) },
          onHistory = { false },
          onFilesPasted = {},
          focusRequester = null,
          onDone = { sent.add(state.value.message.text) },
        )
      }
    }

    val input = onNode(hasSetTextAction()).performClick()
    input.performKeyInput { pressKey(Key.Enter) }
    runOnIdle { assertTrue(sent.isEmpty()) }
    input.performTextInput("first line")
    input.performKeyInput {
      keyDown(Key.ShiftLeft)
      pressKey(Key.Enter)
      keyUp(Key.ShiftLeft)
    }
    runOnIdle {
      assertEquals("first line\n", state.value.message.text)
      assertTrue(sent.isEmpty())
    }
    input.performTextInput("second line")
    input.performKeyInput { pressKey(Key.Enter) }
    runOnIdle { assertEquals(listOf("first line\nsecond line"), sent) }
  }

  @Test
  fun pastingAFilePathAttachesIt() = runComposeUiTest {
    val state = mutableStateOf(ComposeState(useLinkPreviews = false))
    val attached = mutableListOf<URI>()
    val file = createTempFile("shapat compose ", ".txt").toFile()
    try {
      setContent {
        SimpleXTheme {
          PlatformTextField(
            composeState = state,
            sendMsgEnabled = true,
            disabledText = null,
            sendMsgButtonDisabled = true,
            textStyle = mutableStateOf(TextStyle.Default),
            showDeleteTextButton = mutableStateOf(false),
            placeholder = "",
            showVoiceButton = false,
            onMessageChange = { state.value = state.value.copy(message = it) },
            onHistory = { false },
            onFilesPasted = { attached.addAll(it) },
            focusRequester = null,
            onDone = {},
          )
        }
      }
      onNode(hasSetTextAction()).performClick().performTextInput(file.absolutePath)
      runOnIdle {
        assertEquals(listOf(file.toURI()), attached)
        assertEquals("", state.value.message.text)
      }
    } finally {
      file.delete()
    }
  }

  @Composable
  private fun Composer(composeState: MutableState<ComposeState>, onAttach: () -> Unit = {}) {
    SimpleXTheme {
      ComposeView(
        rhId = null,
        chatModel = ChatModel,
        chatsCtx = ChatModel.chatsContext,
        chat = Chat.sampleData,
        composeState = remember { composeState },
        showCommandsMenu = remember { mutableStateOf(false) },
        attachmentOption = remember { mutableStateOf<AttachmentOption?>(null) },
        showChooseAttachment = onAttach,
        focusRequester = null,
      )
    }
  }

  // v21: as in the usual messenger, the paperclip is inside the message field, on its right
  @Test
  fun attachmentIsInsideTheFieldOnTheRightAndOpensTheChooser() = runComposeUiTest {
    val parseMarkdown = chatParseMarkdown
    chatParseMarkdown = { "{\"formattedText\":null}" }
    try {
      var opened = false
      setContent { Composer(mutableStateOf(ComposeState(useLinkPreviews = false))) { opened = true } }
      val attach = onNodeWithContentDescription("Attach")
      val a = attach.fetchSemanticsNode().boundsInRoot
      val input = onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
      assertTrue(a.left >= input.right - 1f, "the paperclip is right of the text")
      assertTrue(a.center.y in input.top - 24f..input.bottom + 24f, "the paperclip is in the field's row")
      onNodeWithText("[att]").assertDoesNotExist()
      attach.performClick()
      runOnIdle { assertTrue(opened) }
    } finally {
      chatParseMarkdown = parseMarkdown
    }
  }

  // Emoji on the left of the text; right of the field the voice button, which turns into send once there is text
  @Test
  fun voiceButtonTurnsIntoSendWhenThereIsText() = runComposeUiTest {
    val parseMarkdown = chatParseMarkdown
    chatParseMarkdown = { "{\"formattedText\":null}" }
    try {
      val composeState = mutableStateOf(ComposeState(useLinkPreviews = false))
      setContent { Composer(composeState) }
      val input = onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
      val emoji = onNodeWithContentDescription("Emoji").fetchSemanticsNode().boundsInRoot
      assertTrue(emoji.right <= input.left + 1f, "emoji is left of the text")
      val attach = onNodeWithContentDescription("Attach").fetchSemanticsNode().boundsInRoot
      val mic = onNodeWithContentDescription("Record voice message").assertIsEnabled().fetchSemanticsNode().boundsInRoot
      assertTrue(mic.left >= attach.right - 1f, "the voice button is right of the paperclip")
      onNodeWithContentDescription("Send Message").assertDoesNotExist()
      onNodeWithText("[mic]").assertDoesNotExist()
      onNodeWithText("$", substring = true).assertDoesNotExist()

      onNode(hasSetTextAction()).performTextInput("hello")
      runOnIdle { assertEquals("hello", composeState.value.message.text) }
      onNodeWithContentDescription("Record voice message").assertDoesNotExist()
      onNodeWithContentDescription("Attach").assertDoesNotExist()
      val send = onNodeWithContentDescription("Send Message").assertIsEnabled().fetchSemanticsNode().boundsInRoot
      assertTrue(send.left >= onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot.right - 1f, "send is right of the field")
      assertTrue(kotlin.math.abs(send.center.x - mic.center.x) < 2f, "send stands where the voice button was")
    } finally {
      chatParseMarkdown = parseMarkdown
    }
  }

  // Like a shell: Up in the field brings your previous sent message, Up again an older one, Down comes forward and,
  // after the newest, gives back the draft. Inside multi-line text the arrows still move between lines.
  @Test
  fun upAndDownWalkThroughSentMessagesLikeAShell() = runComposeUiTest {
    val state = mutableStateOf(ComposeState(useLinkPreviews = false))
    val sentMessages = listOf("first", "second")
    val h = SapatSentHistory()
    setContent {
      SimpleXTheme {
        PlatformTextField(
          composeState = state,
          sendMsgEnabled = true,
          disabledText = null,
          sendMsgButtonDisabled = false,
          textStyle = mutableStateOf(TextStyle.Default),
          showDeleteTextButton = mutableStateOf(false),
          placeholder = "",
          showVoiceButton = false,
          onMessageChange = { state.value = state.value.copy(message = it) },
          onHistory = { up ->
            val t = if (up) h.up(sentMessages, state.value.message.text) else h.down(sentMessages)
            if (t != null) state.value = state.value.copy(message = ComposeMessage(t))
            t != null
          },
          onFilesPasted = {},
          focusRequester = null,
          onDone = {},
        )
      }
    }
    val input = onNode(hasSetTextAction()).performClick()
    input.performTextInput("my draft")
    fun press(key: Key) { input.performKeyInput { pressKey(key) }; waitForIdle() }
    fun text() = runOnIdle { state.value.message.text }
    press(Key.DirectionUp); assertEquals("second", text())
    press(Key.DirectionUp); assertEquals("first", text())
    press(Key.DirectionUp); assertEquals("first", text(), "nothing older")
    press(Key.DirectionDown); assertEquals("second", text())
    press(Key.DirectionDown); assertEquals("my draft", text(), "after the newest comes the draft")
    press(Key.DirectionDown); assertEquals("my draft", text())

    // multi-line text, the cursor at the end of the second line: Up moves to the first line, the next Up recalls
    runOnIdle { state.value = state.value.copy(message = ComposeMessage("line one\nline two")) }
    waitForIdle()
    press(Key.DirectionUp)
    runOnIdle {
      assertEquals("line one\nline two", state.value.message.text, "Up inside the text moves the cursor")
      assertTrue(state.value.message.selection.start <= "line one".length, "the cursor is on the first line")
    }
    press(Key.DirectionUp); assertEquals("second", text())
  }
}
