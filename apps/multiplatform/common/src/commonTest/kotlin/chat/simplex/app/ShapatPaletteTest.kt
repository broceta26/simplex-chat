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

  // Terminal (the default): every text colour on every surface it is drawn on, 4.5:1; outlines and icons, 3:1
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
      "title" to a.title, "error" to c.error, "ok" to KaliOk, "warning" to KaliWarn,
    )
    check("terminal", surfaces.flatMap { (sn, sc) -> inks.map { (iname, ic) -> Triple("$iname on $sn", ic, sc) } } + listOf(
      Triple("on accent", c.onPrimary, c.primary),
      Triple("on error", c.onError, c.error),
      Triple("on secondary", c.onSecondary, c.secondary),
      // the PIN pad: the red X and the green check on the background
      Triple("PIN check", SimplexGreen, c.background),
      Triple("PIN cancel", c.error, c.background),
    ))
    checkLarge("terminal", listOf(
      Triple("input outline on background", c.secondary, c.background),
      Triple("input outline on surface", c.secondary, c.surface),
      Triple("accent outline on background", c.primary, c.background),
    ))
    // always dark, in light and dark system mode
    assertTrue(!c.isLight, "terminal palette is dark")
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
