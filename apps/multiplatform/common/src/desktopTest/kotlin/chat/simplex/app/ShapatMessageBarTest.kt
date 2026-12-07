package chat.simplex.app

import androidx.compose.material.Divider
import androidx.compose.material.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import chat.simplex.common.ui.theme.SimpleXTheme
import chat.simplex.common.views.chat.item.ItemAction
import chat.simplex.common.views.chat.item.LocalMessageBarPass
import chat.simplex.common.views.chat.item.MessageBarPass
import chat.simplex.common.views.chat.item.MessageMenu
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// A long press on a message (Android): the actions become icons in a bar on top, the reactions a row under it.
@OptIn(ExperimentalTestApi::class)
class ShapatMessageBarTest {
  @Test
  fun actionsAreIconsInTheTopBarAndReactionsARowUnderIt() = runComposeUiTest {
    val show = mutableStateOf(true)
    var replied = false
    setContent {
      SimpleXTheme {
        MessageMenu(show, asBar = true) {
          if (LocalMessageBarPass.current != MessageBarPass.Actions) Text("👍 ❤️")
          ItemAction("Reply", painterResource(MR.images.ic_reply), onClick = { replied = true; show.value = false })
          ItemAction("Copy", painterResource(MR.images.ic_content_copy), onClick = {})
          Divider()
          ItemAction("Delete", painterResource(MR.images.ic_delete), onClick = {})
        }
      }
    }
    // icons with their names for accessibility, no text rows
    onNodeWithText("Reply").assertDoesNotExist()
    val reply = onNodeWithContentDescription("Reply").assertHasClickAction()
    val delete = onNodeWithContentDescription("Delete").fetchSemanticsNode().boundsInRoot
    val copy = onNodeWithContentDescription("Copy").fetchSemanticsNode().boundsInRoot
    assertEquals(reply.fetchSemanticsNode().boundsInRoot.top, delete.top, "the actions are in one row")
    assertTrue(copy.left < delete.left, "in the menu's order")
    val reactions = onNodeWithText("👍 ❤️").fetchSemanticsNode().boundsInRoot
    assertTrue(reactions.top >= delete.bottom, "the reactions are under the bar")
    onAllNodesWithText("👍 ❤️").assertCountEquals(1)
    reply.performClick()
    runOnIdle { assertTrue(replied); assertFalse(show.value) }
  }

  @Test
  fun desktopKeepsTheMenuAtTheMessage() = runComposeUiTest {
    val show = mutableStateOf(true)
    setContent {
      SimpleXTheme {
        MessageMenu(show, asBar = false) {
          ItemAction("Reply", painterResource(MR.images.ic_reply), onClick = {})
        }
      }
    }
    onNodeWithText("Reply").assertExists()
  }
}
