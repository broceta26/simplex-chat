package chat.simplex.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import chat.simplex.common.ui.theme.*
import kotlin.test.Test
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

  // Terminal (the default, graphite): every text colour on the window, 4.5:1. The muted grey (#7d7f82, as approved)
  // is 4.5:1 only on the window; on the bars, the composer and the selected row it is 3:1 or more, so it is kept for
  // times, system lines, icons and disabled commands. Outlines and icons, 3:1.
  @Test
  fun terminalTextIsReadable() {
    val c = KaliColorPalette
    val a = KaliColorPaletteApp
    val surfaces = listOf(
      "background" to c.background, "surface" to c.surface, "sent" to a.sentMessage, "received" to a.receivedMessage,
      "sent quote" to a.sentQuote, "received quote" to a.receivedQuote, "desktop" to KaliDesktop, "composer" to KaliCompose,
    )
    val inks = listOf(
      "text" to c.onBackground, "surface text" to c.onSurface, "accent" to c.primary,
      "title" to a.title, "error" to c.error, "ok" to KaliOk, "secondary" to KaliSecondary, "names" to KaliName,
    )
    check("terminal", surfaces.flatMap { (sn, sc) -> inks.map { (iname, ic) -> Triple("$iname on $sn", ic, sc) } } + listOf(
      Triple("muted on background", c.secondary, c.background),
      Triple("on accent", c.onPrimary, c.primary),
      Triple("on error", c.onError, c.error),
      Triple("on secondary", c.onSecondary, c.secondary),
      // the PIN pad: the ✕ in the error colour and the green ⏎ on the background
      Triple("PIN submit", KaliOk, c.background),
      Triple("PIN cancel", KaliError, c.background),
    ))
    checkLarge("terminal", surfaces.map { (sn, sc) -> Triple("muted on $sn", c.secondary, sc) } + listOf(
      Triple("input outline on background", c.secondary, c.background),
      Triple("input outline on surface", c.secondary, c.surface),
      Triple("accent outline on background", c.primary, c.background),
    ))
    // always dark, in light and dark system mode
    assertTrue(!c.isLight, "terminal palette is dark")
  }

  // the terminal pieces: every text colour on the window, the bars, the composer and the selected desktop row;
  // the tmux bar's text and its green active tab (the chat name); the members' names
  @Test
  fun terminalPiecesAreReadable() {
    val surfaces = listOf("window" to KaliWindow, "bar" to KaliBar, "composer" to KaliCompose, "selected row" to KaliSelected)
    val inks = listOf(
      "text" to KaliText, "your text" to KaliOwnText, "you" to KaliRoot, "contact in the prompt" to KaliPath, "ok (green)" to KaliOk,
      "unread" to KaliWarn, "group" to KaliGroup, "error" to KaliError,
    ) + KaliMemberColors.mapIndexed { i, mc -> "member colour $i" to mc }
    check("terminal pieces", surfaces.flatMap { (sn, sc) -> inks.map { (iname, ic) -> Triple("$iname on $sn", ic, sc) } } + listOf(
      Triple("tmux bar text", TmuxInk, TmuxGreen),
      Triple("tmux active tab", KaliWindow, KaliOk),
    ))
    checkLarge("terminal pieces", surfaces.map { (sn, sc) -> Triple("muted on $sn", KaliMuted, sc) })
  }

  // graphite: only grey and white, the one green accent and the error colour; no red, blue, violet or amber
  @Test
  fun terminalIsGraphiteWithOneAccent() {
    fun isGrey(c: Color) = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue) < 0.03f
    val c = KaliColorPalette
    val a = KaliColorPaletteApp
    listOf(
      "background" to c.background, "surface" to c.surface, "text" to c.onBackground, "muted" to c.secondary, "title" to a.title,
      "window" to KaliWindow, "bar" to KaliBar, "line" to KaliLine, "composer" to KaliCompose, "selected" to KaliSelected,
      "you" to KaliRoot, "path" to KaliPath, "unread" to KaliWarn, "group" to KaliGroup, "names" to KaliName, "secondary" to KaliSecondary,
      "tmux bar" to TmuxGreen, "tmux text" to TmuxInk,
    ).forEach { (n, col) -> assertTrue(isGrey(col), "$n is grey or white") }
    // the names of others are muted tints: never grey (so they differ from you), never bright
    KaliMemberColors.forEach { assertTrue(!isGrey(it) && maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) < 0.22f, "member colour is a muted tint") }
    assertTrue(KaliMemberColors.toSet().size == KaliMemberColors.size && KaliRoot !in KaliMemberColors, "member colours are distinct and not yours")
    assertTrue(isGrey(KaliOwnText) && KaliOwnText != KaliText, "your text is a grey apart from the received text")
    assertTrue(c.primary == KaliOk && KaliOk == Color(0xFF3DDC84), "the accent is the one green")
  }

  // the values approved for "Graphite + one accent"
  @Test
  fun terminalUsesTheApprovedGraphiteValues() {
    val expected = listOf(
      "window" to (KaliWindow to 0xFF111213), "text" to (KaliText to 0xFFE6E6E6), "muted" to (KaliMuted to 0xFF7D7F82),
      "secondary" to (KaliSecondary to 0xFFB5B7BA), "bar" to (KaliBar to 0xFF1D1F21), "names" to (KaliName to 0xFFFFFFFF),
      "you" to (KaliRoot to 0xFFB5B7BA), "composer" to (KaliCompose to 0xFF18191B), "line" to (KaliLine to 0xFF2C2E31),
      "accent" to (KaliOk to 0xFF3DDC84),
    )
    expected.forEach { (n, v) -> assertTrue(v.first == Color(v.second), "$n is ${v.second.toString(16)}") }
    val c = KaliColorPalette
    assertTrue(c.background == KaliWindow && c.onBackground == KaliText && c.secondary == KaliMuted && c.primary == KaliOk)
  }

  @Test
  fun youAreGreyAndOthersTinted() {
    assertTrue(chat.simplex.common.views.helpers.memberColor("bojan", own = true) == KaliRoot)
    val names = listOf("bojan", "stefan", "milos", "ana", "marko", "jelena")
    val colours = names.map { chat.simplex.common.views.helpers.memberColor(it, own = false) }
    colours.forEachIndexed { i, mc -> assertTrue(mc in KaliMemberColors && mc != KaliRoot, names[i]) }
    assertTrue(colours.toSet().size > 1, "members differ")
    assertTrue(colours == names.map { chat.simplex.common.views.helpers.memberColor(it, own = false) }, "steady per name")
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
