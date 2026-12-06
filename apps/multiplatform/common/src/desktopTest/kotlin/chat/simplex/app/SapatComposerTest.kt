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
          onUpArrow = {},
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
            onUpArrow = {},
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
      assertTrue(attach.left <= prompt.left, "the command row starts at the left edge, as the prompt does")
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
}
