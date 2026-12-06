package chat.simplex.common.ui.theme

import androidx.compose.material.Typography as MaterialTypography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

// Shapat: the whole app is a dark terminal (graphite palette with one green accent, monospace text).
fun retroTheme(theme: ThemeManager.ActiveTheme): ThemeManager.ActiveTheme =
  theme.copy(colors = KaliColorPalette, appColors = KaliColorPaletteApp, wallpaper = AppWallpaper(background = KaliColorPalette.background))

private val mono = FontFamily.Monospace

val RetroTypography = MaterialTypography(
  h1 = Typography.h1.copy(fontFamily = mono),
  h2 = Typography.h2.copy(fontFamily = mono),
  h3 = Typography.h3.copy(fontFamily = mono),
  h4 = Typography.h4.copy(fontFamily = mono),
  h5 = Typography.h5.copy(fontFamily = mono),
  h6 = Typography.h6.copy(fontFamily = mono),
  subtitle1 = Typography.subtitle1.copy(fontFamily = mono),
  subtitle2 = Typography.subtitle2.copy(fontFamily = mono),
  body1 = Typography.body1.copy(fontFamily = mono),
  body2 = Typography.body2.copy(fontFamily = mono),
  button = Typography.button.copy(fontFamily = mono),
  caption = Typography.caption.copy(fontFamily = mono),
  overline = Typography.overline.copy(fontFamily = mono),
)
