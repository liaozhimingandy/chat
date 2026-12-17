package com.aim.core.design.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

object AimColor {
    val Brand = Color(0xFF027AFF)
    val BrandDark = Color(0xFF0068DB)
    val BrandSoft = Color(0xFFE6F2FF)
    val BrandSoftDark = Color(0xFF12365C)
    val Ink = Color(0xFF101828)
    val InkSecondary = Color(0xFF667085)
    val Line = Color(0xFFE7EBF0)
    val Background = Color(0xFFF4F6FA)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceVariant = Color(0xFFEEF2F7)
    val Success = Color(0xFF12B76A)
    val Warning = Color(0xFFF79009)
    val Danger = Color(0xFFF04438)
    val ChatMine = Color(0xFF027AFF)
    val ChatOther = Color(0xFFFFFFFF)
    val DarkBackground = Color(0xFF0A0F16)
    val DarkSurface = Color(0xFF121A24)
    val DarkSurfaceVariant = Color(0xFF1B2633)
    val DarkLine = Color(0xFF263241)
    val DarkInk = Color(0xFFF2F5F9)
    val DarkInkSecondary = Color(0xFF98A5B6)

    val LightScheme = lightColorScheme(
        primary = Brand, onPrimary = Color.White, primaryContainer = BrandSoft, onPrimaryContainer = Color(0xFF00478F),
        secondary = Color(0xFF0E7490), onSecondary = Color.White, secondaryContainer = Color(0xFFE0F4FA), onSecondaryContainer = Color(0xFF074B5E),
        tertiary = Color(0xFF7A5AF8), onTertiary = Color.White,
        background = Background, onBackground = Ink, surface = Surface, onSurface = Ink,
        surfaceVariant = SurfaceVariant, onSurfaceVariant = InkSecondary,
        outline = Color(0xFFD5DCE5), outlineVariant = Line,
        error = Danger, onError = Color.White, errorContainer = Color(0xFFFEE4E2), onErrorContainer = Color(0xFF7A1B14),
        surfaceContainer = Color(0xFFF8FAFC), surfaceContainerHigh = Color(0xFFF1F4F8), surfaceContainerLow = Surface,
    )

    val DarkScheme = darkColorScheme(
        primary = Color(0xFF4DA3FF), onPrimary = Color(0xFF002A52), primaryContainer = BrandSoftDark, onPrimaryContainer = Color(0xFFCFE6FF),
        secondary = Color(0xFF4BC3DD), onSecondary = Color(0xFF003441), secondaryContainer = Color(0xFF0B3F4E), onSecondaryContainer = Color(0xFFC4EEF8),
        tertiary = Color(0xFFA99BFF), onTertiary = Color(0xFF261A62),
        background = DarkBackground, onBackground = DarkInk, surface = DarkSurface, onSurface = DarkInk,
        surfaceVariant = DarkSurfaceVariant, onSurfaceVariant = DarkInkSecondary,
        outline = Color(0xFF344356), outlineVariant = DarkLine,
        error = Color(0xFFFF7B72), onError = Color(0xFF4A0D08), errorContainer = Color(0xFF4D1A16), onErrorContainer = Color(0xFFFFD7D3),
        surfaceContainer = Color(0xFF0F1620), surfaceContainerHigh = Color(0xFF172130), surfaceContainerLow = DarkSurface,
    )
}