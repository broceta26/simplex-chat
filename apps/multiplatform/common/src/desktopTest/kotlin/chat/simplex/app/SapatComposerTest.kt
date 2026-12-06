package chat.simplex.app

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

  @Test
  fun attachmentCommandIsAboveTheInputAndOpensTheChooser() = runComposeUiTest {
    val parseMarkdown = chatParseMarkdown
    chatParseMarkdown = { "{\"formattedText\":null}" }
    try {
      var opened = false
      setContent {
        SimpleXTheme {
          ComposeView(
            rhId = null,
            chatModel = ChatModel,
            chatsCtx = ChatModel.chatsContext,
            chat = Chat.sampleData,
            composeState = remember { mutableStateOf(ComposeState(useLinkPreviews = false)) },
            showCommandsMenu = remember { mutableStateOf(false) },
            attachmentOption = remember { mutableStateOf<AttachmentOption?>(null) },
            showChooseAttachment = { opened = true },
            focusRequester = null,
          )
        }
      }
      onNodeWithContentDescription("Attach", useUnmergedTree = true).assertDoesNotExist()
      val attach = onNodeWithText("[att]")
      val input = onNode(hasSetTextAction())
      assertTrue(attach.fetchSemanticsNode().boundsInRoot.bottom <= input.fetchSemanticsNode().boundsInRoot.top, "[att] is in the row above the input")
      attach.performClick()
      runOnIdle { assertTrue(opened) }
    } finally {
      chatParseMarkdown = parseMarkdown
    }
  }

  @Test
  fun attachmentAndVoiceCommandsAreInARowAboveThePromptAndOnlySendIsInThePromptRow() = runComposeUiTest {
    val parseMarkdown = chatParseMarkdown
    chatParseMarkdown = { "{\"formattedText\":null}" }
    try {
      val composeState = mutableStateOf(ComposeState(useLinkPreviews = false))
      setContent {
        SimpleXTheme {
          ComposeView(
            rhId = null,
            chatModel = ChatModel,
            chatsCtx = ChatModel.chatsContext,
            chat = Chat.sampleData,
            composeState = remember { composeState },
            showCommandsMenu = remember { mutableStateOf(false) },
            attachmentOption = remember { mutableStateOf<AttachmentOption?>(null) },
            showChooseAttachment = {},
            focusRequester = null,
          )
        }
      }
      onNodeWithContentDescription("Record voice message", useUnmergedTree = true).assertDoesNotExist()
      val attach = onNodeWithText("[att]").fetchSemanticsNode().boundsInRoot
      val mic = onNodeWithText("[mic]").assertIsEnabled()
      val micBounds = mic.fetchSemanticsNode().boundsInRoot
      val input = onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
      val prompt = onNodeWithText("$", substring = true).fetchSemanticsNode().boundsInRoot
      // [att] [mic], left-aligned, in the row above the prompt
      assertTrue(attach.right <= micBounds.left, "[att] is left of [mic]")
      assertTrue(attach.bottom <= input.top && micBounds.bottom <= input.top, "[att] and [mic] are above the input")
      assertTrue(attach.bottom <= prompt.top, "[att] is above the prompt")
      // [↑] (previous message) opens the row, left of [att]: [↑] [att] [mic]
      val history = onNodeWithText("[↑]").fetchSemanticsNode().boundsInRoot
      assertTrue(history.right <= attach.left, "[↑] is left of [att]")
      assertTrue(history.bottom <= input.top, "[↑] is above the input, away from the send key")
      assertTrue(history.left <= prompt.left, "the command row starts at the left edge, as the prompt does")
      onNodeWithText("[↓]").assertDoesNotExist()
      assertTrue(prompt.right <= input.left, "the prompt is left of the input")

      // In the prompt row there is nothing to tap but the field itself, and the send key once a message is typed.
      fun keysInPromptRow() = onAllNodes(hasClickAction() and !hasSetTextAction()).fetchSemanticsNodes()
        .filter { it.boundsInRoot.center.y in input.top..input.bottom }
        .map { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: it.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: "" }
      assertEquals(emptyList(), keysInPromptRow())
      assertTrue(onAllNodesWithText("[att]").fetchSemanticsNodes().none { it.boundsInRoot.center.y in input.top..input.bottom })

      onNode(hasSetTextAction()).performTextInput("hello")
      onNodeWithText("[mic]").assertIsNotEnabled()
      runOnIdle { assertEquals("hello", composeState.value.message.text) }
      assertEquals(listOf("Send Message"), keysInPromptRow())
      val send = onNodeWithContentDescription("Send Message").fetchSemanticsNode().boundsInRoot
      assertTrue(send.left >= input.right - 1f, "the send key is right of the input, as in v17")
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

  // On the phone: [↑] in the command row recalls your previous sent message of this chat as a new message;
  // [↓] appears while going back and returns forward.
  @Test
  fun historyKeyRecallsYourPreviousSentMessage() = runComposeUiTest {
    val parseMarkdown = chatParseMarkdown
    chatParseMarkdown = { "{\"formattedText\":null}" }
    val items = ChatModel.chatsContext.chatItems.value
    val saved = items.toList()
    try {
      items.clear()
      items.addAll(listOf(
        ChatItem.getSampleData(1, CIDirection.DirectSnd(), text = "see you at 8"),
        ChatItem.getSampleData(2, CIDirection.DirectRcv(), text = "ok"),
        ChatItem.getSampleData(3, CIDirection.DirectSnd(), text = "on my way"),
      ))
      val composeState = mutableStateOf(ComposeState(useLinkPreviews = false))
      setContent {
        SimpleXTheme {
          ComposeView(
            rhId = null,
            chatModel = ChatModel,
            chatsCtx = ChatModel.chatsContext,
            chat = Chat.sampleData,
            composeState = remember { composeState },
            showCommandsMenu = remember { mutableStateOf(false) },
            attachmentOption = remember { mutableStateOf<AttachmentOption?>(null) },
            showChooseAttachment = {},
            focusRequester = null,
          )
        }
      }
      onNodeWithText("[↓]").assertDoesNotExist()
      onNodeWithText("[↑]").performClick()
      runOnIdle {
        assertEquals("on my way", composeState.value.message.text)
        assertTrue(composeState.value.contextItem is chat.simplex.common.views.chat.ComposeContextItem.NoContextItem, "a new message, not an edit")
      }
      onNodeWithText("[↑]").performClick()
      runOnIdle { assertEquals("see you at 8", composeState.value.message.text) }
      onNodeWithText("[↓]").performClick()
      runOnIdle { assertEquals("on my way", composeState.value.message.text) }
      onNodeWithText("[↓]").performClick()
      runOnIdle { assertEquals("", composeState.value.message.text) }
      onNodeWithText("[↓]").assertDoesNotExist()
    } finally {
      items.clear()
      items.addAll(saved)
      chatParseMarkdown = parseMarkdown
    }
  }
}
