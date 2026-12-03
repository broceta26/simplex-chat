package chat.simplex.app

import androidx.compose.foundation.layout.*
import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chat.item.ItemAction
import chat.simplex.common.views.helpers.DefaultDropdownMenu
import chat.simplex.res.MR
import dev.icerock.moko.resources.compose.painterResource
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import java.io.File
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

// Shapat: the long-press message menu must be readable in every style — Terminal (the default, in system light and dark
// mode, on its screens and its chat screen; "C" is a stored value from before Terminal and reads as Terminal), Classic light
// and dark, and the Classic terminal chat screen (C64 dark, paper light). Checks the colours the menu really resolves inside its popup,
// and the pixels it really draws.
class MenuContrastTest {
  private data class Variant(val tag: String, val style: String, val base: DefaultTheme, val terminal: Boolean)

  private val variants = listOf(
    Variant("K-light", "K", DefaultTheme.LIGHT, false),
    Variant("K-dark", "K", DefaultTheme.DARK, false),
    Variant("K-terminal-light", "K", DefaultTheme.LIGHT, true),
    Variant("K-terminal-dark", "K", DefaultTheme.DARK, true),
    Variant("C-legacy-terminal", "C", DefaultTheme.DARK, true),
    Variant("A-light", "A", DefaultTheme.LIGHT, false),
    Variant("A-dark", "A", DefaultTheme.DARK, false),
    Variant("A-terminal-light", "A", DefaultTheme.LIGHT, true),
    Variant("A-terminal-dark", "A", DefaultTheme.DARK, true),
  )

  private class Probe {
    var surface = Color.Unspecified
    var text = Color.Unspecified
    var error = Color.Unspecified
    var menu: androidx.compose.ui.geometry.Rect? = null
    val rows = mutableMapOf<String, androidx.compose.ui.geometry.Rect>()
  }

  private fun contrast(a: Color, b: Color): Float {
    val l1 = maxOf(a.luminance(), b.luminance())
    val l2 = minOf(a.luminance(), b.luminance())
    return (l1 + 0.05f) / (l2 + 0.05f)
  }

  // a colour with alpha, as it lands on the background
  private fun over(fg: Color, bg: Color) = Color(
    fg.red * fg.alpha + bg.red * (1 - fg.alpha),
    fg.green * fg.alpha + bg.green * (1 - fg.alpha),
    fg.blue * fg.alpha + bg.blue * (1 - fg.alpha),
  )

  private val w = 390
  private val h = 500

  private fun render(v: Variant, probe: Probe): Image {
    appPrefs.sapatStyle.set(v.style)
    ThemeManager.applyTheme(v.base.themeName)
    return renderScene(width = w, height = h, frames = 4) {
      SimpleXTheme {
        val content: @Composable () -> Unit = {
          Box(Modifier.fillMaxSize()) {
            DefaultDropdownMenu(remember { mutableStateOf(true) }, Modifier.onGloballyPositioned { probe.menu = it.boundsInWindow() }) {
              probe.surface = MaterialTheme.colors.surface
              probe.text = over(MenuTextColor, MaterialTheme.colors.surface)
              probe.error = MenuDangerColor
              Box(Modifier.onGloballyPositioned { probe.rows["reply"] = it.boundsInWindow() }) {
                ItemAction("Reply", androidx.compose.ui.graphics.painter.ColorPainter(Color.White), onClick = {})
              }
              Box(Modifier.onGloballyPositioned { probe.rows["copy"] = it.boundsInWindow() }) {
                ItemAction("Copy", androidx.compose.ui.graphics.painter.ColorPainter(Color.White), onClick = {})
              }
              Box(Modifier.onGloballyPositioned { probe.rows["delete"] = it.boundsInWindow() }) {
                ItemAction("Delete", androidx.compose.ui.graphics.painter.ColorPainter(Color.White), onClick = {}, color = MenuDangerColor)
              }
            }
          }
        }
        if (v.terminal) SimpleXThemeOverride(retroTheme(CurrentColors.collectAsState().value), RetroTypography, content) else content()
      }
    }
  }

  private fun pixel(bmp: Bitmap, x: Int, y: Int): Color = Color(bmp.getColor(x, y))

  // the colour that stands out most from the background inside a row: the core of the glyphs and icon
  private fun ink(bmp: Bitmap, r: androidx.compose.ui.geometry.Rect, bg: Color): Color {
    var best = bg
    for (y in r.top.roundToInt() until r.bottom.roundToInt()) for (x in r.left.roundToInt() until r.right.roundToInt()) {
      if (x !in 0 until w || y !in 0 until h) continue
      val c = pixel(bmp, x, y)
      if (contrast(c, bg) > contrast(best, bg)) best = c
    }
    return best
  }

  @Test
  fun menuTextIsReadableInEveryStyle() {
    val theme = appPrefs.currentTheme.get()!!
    val style = appPrefs.sapatStyle.get()
    val overrides = appPrefs.themeOverrides.get()
    appPrefs.themeOverrides.set(listOf())
    val dir = System.getenv("SAPAT_SHOTS")?.let { File(it).apply { mkdirs() } }
    val failures = mutableListOf<String>()
    try {
      for (v in variants) {
        val probe = Probe()
        val img = render(v, probe)
        dir?.let { File(it, "${v.tag}-5-meni.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        val bmp = Bitmap.makeFromImage(img)
        val reply = probe.rows["reply"]!!
        // the menu's own background, just inside the left edge of the first row
        val bg = pixel(bmp, reply.left.roundToInt() + 3, reply.top.roundToInt() + 3)
        val resolved = contrast(probe.text, probe.surface)
        val drawnText = contrast(ink(bmp, probe.rows["copy"]!!, bg), bg)
        val drawnDelete = contrast(ink(bmp, probe.rows["delete"]!!, bg), bg)
        val resolvedDelete = contrast(probe.error, probe.surface)
        println("menu ${v.tag}: surface=${probe.surface} drawnBg=$bg text=${probe.text} resolved=$resolved drawnText=$drawnText delete=$resolvedDelete drawnDelete=$drawnDelete")
        if (resolved < 4.5f) failures += "${v.tag} text $resolved"
        if (drawnText < 4.5f) failures += "${v.tag} drawn text $drawnText"
        if (resolvedDelete < 4.5f) failures += "${v.tag} delete $resolvedDelete"
        if (drawnDelete < 4.5f) failures += "${v.tag} drawn delete $drawnDelete"
      }
    } finally {
      appPrefs.sapatStyle.set(style)
      appPrefs.themeOverrides.set(overrides)
      ThemeManager.applyTheme(theme)
    }
    assertTrue(failures.isEmpty(), failures.joinToString("; "))
  }
}
