package chat.simplex.common.ui.theme

import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlin.math.cos
import kotlin.math.sin

fun oklch(L: Float, C: Float, H: Float, alpha: Float = 1f): Color {
  val hRad = H * (Math.PI.toFloat() / 180f)
  return Color(L, C * cos(hRad), C * sin(hRad), alpha, ColorSpaces.Oklab)
}

val Indigo = Color(0xFF9966FF)
val SimplexBlue = Color(0xFF2F4F9F)  // Shapat accent, readable on light and dark; also #4f79a6 in string resource files
val SimplexGreen = Color(77, 218, 103, 255)
val SecretColor = Color(0x40808080)
val LightGray = Color(241, 242, 246, 255)
val DarkGray = Color(43, 44, 46, 255)
val HighOrLowlight = Color(139, 135, 134, 255)
val MessagePreviewDark = Color(179, 175, 174, 255)
val MessagePreviewLight = Color(49, 45, 44, 255)
val ToolbarLight = Color(220, 220, 220, 12)
val ToolbarDark = Color(80, 80, 80, 12)
val SettingsSecondaryLight = Color(200, 196, 195, 90)
val GroupDark = Color(80, 80, 80, 60)
val IncomingCallLight = Color(239, 237, 236, 255)
val WarningOrange = Color(255, 127, 0, 255)
val WarningYellow = Color(255, 192, 0, 255)
val FileLight = Color(191, 194, 199, 255)
val FileDark = Color(94, 94, 98, 255)

// onSurface, not LocalContentColor: Material picks the menu's content colour by matching the surface against
// the other palette roles, and the terminal palette's surface equals its secondaryVariant (content colour onSecondary, dark).
val MenuTextColor: Color @Composable get () = if (isInDarkTheme()) MaterialTheme.colors.onSurface.copy(alpha = 0.8f) else Color.Black
// destructive menu items (delete, moderate, cancel): the palette's error colour, readable on its own surface
val MenuDangerColor: Color @Composable get () = MaterialTheme.colors.error
val NoteFolderIconColor: Color @Composable get() = MaterialTheme.appColors.primaryVariant2
