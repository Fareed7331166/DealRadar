package com.dealradar.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dealradar.domain.model.ThemeMode

/**
 * DealRadar design tokens. Dark is the "home" look (ink background, neon radar-green accent); light is a clean,
 * high-contrast counterpart. Text colours (text, textDim, textFaint, accent, hot, warn, info, violet) are all >= 4.5:1 (WCAG AA)
 * on bg, surface and surfaceHigh in both themes, and onAccent is >= 4.5:1 on accent; computed, not eyeballed. Re-check the
 * ratios if you change a colour here.
 */
@Immutable
class DrColors(
    val isDark: Boolean,
    val bg: Color, val surface: Color, val surfaceHigh: Color, val border: Color,
    val text: Color, val textDim: Color, val textFaint: Color,
    val accent: Color, val accentDeep: Color, val onAccent: Color,
    val violet: Color, val hot: Color, val warn: Color, val info: Color,
) {
    val accentGradient: Brush get() = Brush.linearGradient(listOf(accent, accentDeep))
    val heroGradient: Brush get() = Brush.linearGradient(listOf(violet, accent))
    val ok: Color get() = accent
}

val DarkDr = DrColors(
    isDark = true,
    bg = Color(0xFF0A0E14), surface = Color(0xFF121821), surfaceHigh = Color(0xFF1A222D), border = Color(0xFF273244),
    text = Color(0xFFF2F5F9), textDim = Color(0xFFA2ADBC), textFaint = Color(0xFF808C9C),
    accent = Color(0xFF35F0A1), accentDeep = Color(0xFF12C9B0), onAccent = Color(0xFF03150D),
    violet = Color(0xFF8B7BFF), hot = Color(0xFFFF5D73), warn = Color(0xFFFFC24B), info = Color(0xFF4CC2FF),
)

val LightDr = DrColors(
    isDark = false,
    bg = Color(0xFFF3F5F8), surface = Color(0xFFFFFFFF), surfaceHigh = Color(0xFFEBEFF4), border = Color(0xFFDCE2EA),
    text = Color(0xFF0F1720), textDim = Color(0xFF515C6B), textFaint = Color(0xFF5F6B7A),
    accent = Color(0xFF087A52), accentDeep = Color(0xFF066B50), onAccent = Color(0xFFFFFFFF),
    violet = Color(0xFF634EE4), hot = Color(0xFFC42A42), warn = Color(0xFF8F5A00), info = Color(0xFF0A6FA8),
)

val LocalDr = staticCompositionLocalOf { DarkDr }

object Dr {
    val c: DrColors @Composable @ReadOnlyComposable get() = LocalDr.current
}

/** Spacing scale in dp. */
object Sp { val xs = 4.dp; val s = 8.dp; val m = 12.dp; val l = 16.dp; val xl = 20.dp; val xxl = 28.dp }

private val DrTypography = Typography(
    displayLarge = TextStyle(fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp),
    headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp),
)

private val DrShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun DealRadarTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.System -> isSystemInDarkTheme(); ThemeMode.Dark -> true; ThemeMode.Light -> false }
    val c = if (dark) DarkDr else LightDr
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.surfaceHigh, onPrimaryContainer = c.text,
        secondary = c.violet, onSecondary = Color.White, secondaryContainer = c.surfaceHigh, onSecondaryContainer = c.text,
        tertiary = c.info, onTertiary = c.onAccent,
        background = c.bg, onBackground = c.text, surface = c.surface, onSurface = c.text,
        surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.textDim, surfaceTint = Color.Transparent,
        surfaceContainerLowest = c.bg, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.surfaceHigh, surfaceContainerHighest = c.surfaceHigh,
        error = c.hot, onError = Color.White, outline = c.border, outlineVariant = c.border, scrim = Color.Black,
    )
    CompositionLocalProvider(LocalDr provides c) {
        MaterialTheme(colorScheme = scheme, typography = DrTypography, shapes = DrShapes, content = content)
    }
}
