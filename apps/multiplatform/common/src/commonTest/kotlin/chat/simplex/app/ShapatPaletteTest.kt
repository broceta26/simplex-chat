package chat.simplex.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import chat.simplex.common.ui.theme.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShapatPaletteTest {
  private fun contrast(a: Color, b: Color): Float {
    val l1 = maxOf(a.luminance(), b.luminance())
    val l2 = minOf(a.luminance(), b.luminance())
    return (l1 + 0.05f) / (l2 + 0.05f)
  }

  private fun check(name: String, pairs: List<Triple<String, Color, Color>>) =
    pairs.forEach { (what, fg, bg) -> assertTrue(contrast(fg, bg) >= 4.5f, "$name $what contrast ${contrast(fg, bg)}") }

  private fun checkLarge(name: String, pairs: List<Triple<String, Color, Color>>) =
    pairs.forEach { (what, fg, bg) -> assertTrue(contrast(fg, bg) >= 3f, "$name $what contrast ${contrast(fg, bg)}") }

  // Terminal (the only look): every text colour on every surface it is drawn on, 4.5:1; outlines and icons, 3:1
  @Test
  fun terminalTextIsReadable() {
    val c = KaliColorPalette
    val a = KaliColorPaletteApp
    val surfaces = listOf(
      "background" to c.background, "surface" to c.surface, "sent" to a.sentMessage, "received" to a.receivedMessage,
      "sent quote" to a.sentQuote, "received quote" to a.receivedQuote, "desktop" to KaliDesktop,
    )
    val inks = listOf(
      "text" to c.onBackground, "surface text" to c.onSurface, "muted" to c.secondary, "accent" to c.primary,
      "title" to a.title, "error" to c.error, "accent key" to KaliAccent, "delivered" to KaliDelivered, "white" to KaliWhite,
    )
    check("terminal", surfaces.flatMap { (sn, sc) -> inks.map { (iname, ic) -> Triple("$iname on $sn", ic, sc) } } + listOf(
      Triple("on accent", c.onPrimary, c.primary),
      Triple("on error", c.onError, c.error),
      Triple("on secondary", c.onSecondary, c.secondary),
      // the PIN pad: the red ✕ and the blue ⏎ on the background
      Triple("PIN submit", KaliAccent, c.background),
      Triple("PIN cancel", KaliError, c.background),
    ))
    checkLarge("terminal", listOf(
      Triple("input outline on background", c.secondary, c.background),
      Triple("input outline on surface", c.secondary, c.surface),
      Triple("accent outline on background", c.primary, c.background),
    ))
    // always dark, in light and dark system mode
    assertTrue(!c.isLight, "terminal palette is dark")
  }

  // the terminal pieces: every text colour on the window, the bars and the selected desktop row, the top bar's
  // title and tabs, each group member's colour
  @Test
  fun terminalPiecesAreReadable() {
    val surfaces = listOf("window" to KaliWindow, "bar" to KaliBar, "selected row" to KaliSelected, "top bar" to TopBar)
    val inks = listOf(
      "text" to KaliText, "muted" to KaliMuted, "you (blue)" to KaliMe, "path (blue)" to KaliPath, "accent" to KaliAccent,
      "delivered (green)" to KaliDelivered, "names (white)" to KaliWhite, "group" to KaliGroup, "error" to KaliError, "top bar title" to TopBarInk,
    ) + KaliMemberColors.mapIndexed { i, mc -> "member colour $i" to mc }
    check("terminal pieces", surfaces.flatMap { (sn, sc) -> inks.map { (iname, ic) -> Triple("$iname on $sn", ic, sc) } })
  }

  // Nikola, 06.12.2026: calm, like a Kali terminal. A dark window and a dark top bar (not green), one blue accent,
  // white for names and titles, green only for delivered, red only for errors.
  @Test
  fun terminalIsCalmWithOneAccent() {
    fun hex(c: Color) = "%08X".format(c.value.shr(32).toLong())
    assertEquals("FF1C1E24", hex(KaliWindow))
    assertEquals("FF23262E", hex(KaliBar))
    assertEquals("FF2C3038", hex(KaliLine))
    assertEquals("FFD0D3D8", hex(KaliText))
    assertEquals("FF4C8DF6", hex(KaliAccent))
    assertEquals("FFF2F3F5", hex(KaliWhite))
    assertEquals("FF58A65C", hex(KaliDelivered))
    assertEquals(KaliBar, TopBar)
    assertEquals(KaliWhite, TopBarInk)
    assertEquals(KaliWhite, KaliColorPaletteApp.title)
    // one accent: the prompt, your name, the path and the keys are the same blue
    assertEquals(setOf(KaliAccent), setOf(KaliMe, KaliPath, KaliColorPalette.primary))
    // names: contacts, groups and other members are white
    assertEquals(setOf(KaliWhite), (KaliMemberColors + KaliGroup).toSet())
    // no green, amber or violet among the colours text is drawn in, except the delivered ticks
    val inks = listOf(KaliText, KaliMuted, KaliWhite, KaliAccent, KaliError)
    for (c in inks) assertTrue(c != KaliDelivered, hex(c))
  }

  @Test
  fun youAreTheAccentAndEveryoneElseIsWhite() {
    assertEquals(KaliMe, chat.simplex.common.views.helpers.memberColor("bojan", own = true))
    for (name in listOf("bojan", "stefan", "milos", "ana")) {
      assertEquals(KaliWhite, chat.simplex.common.views.helpers.memberColor(name, own = false), name)
    }
  }

  // The prompt in the Kali zsh shape
  @Test
  fun promptIsKaliShaped() {
    val p = chat.simplex.common.views.helpers.sapatPrompt("stiv", command = "ls chats/").text
    assertEquals("┌──(stiv㉿shapat)-[~]\n└─$ ls chats/", p)
    assertEquals("└─$ grep ", chat.simplex.common.views.helpers.sapatPromptTail("grep ").text)
  }

  @Test
  fun nordTextIsReadable() {
    val c = NordColorPalette
    val a = NordColorPaletteApp
    check("nord", listOf(
      Triple("text on background", c.onBackground, c.background),
      Triple("muted on background", c.secondary, c.background),
      Triple("error on background", c.error, c.background),
      Triple("accent on background", c.primary, c.background),
      Triple("text on sent", c.onBackground, a.sentMessage),
      Triple("muted on surface", c.secondary, c.surface),
    ))
  }
}
