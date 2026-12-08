package com.nothing.browse.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nothing.browse.data.Settings
import com.nothing.browse.data.ThemeMode

val NothingRed = Color(0xFFD71921)

@Immutable
data class NbColors(
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val line: Color,
    val text: Color,
    val textDim: Color,
    val textFaint: Color,
    val accent: Color,
    val danger: Color,
    val dark: Boolean,
)

private val Dark = NbColors(
    bg = Color(0xFF000000), surface = Color(0xFF111111), surfaceHigh = Color(0xFF1C1C1C),
    line = Color(0xFF2A2A2A), text = Color(0xFFF2F2F0), textDim = Color(0xFF9A9A98), textFaint = Color(0xFF5C5C5A),
    accent = NothingRed, danger = NothingRed, dark = true,
)
private val Light = NbColors(
    bg = Color(0xFFF4F4F2), surface = Color(0xFFFFFFFF), surfaceHigh = Color(0xFFE8E8E5),
    line = Color(0xFFD8D8D4), text = Color(0xFF0E0E0E), textDim = Color(0xFF5E5E5C), textFaint = Color(0xFF9C9C98),
    accent = NothingRed, danger = NothingRed, dark = false,
)

val LocalNb = staticCompositionLocalOf { Dark }

object Nb {
    val c: NbColors @Composable get() = LocalNb.current
}

@Composable
fun NothingTheme(settings: Settings, forceDark: Boolean = false, content: @Composable () -> Unit) {
    val dark = forceDark || when (settings.theme) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val base = if (dark) Dark else Light
    val c = if (settings.redAccent) base else base.copy(accent = base.text)
    val scheme = if (dark) darkColorScheme(
        primary = c.accent, onPrimary = Color.White, background = c.bg, onBackground = c.text,
        surface = c.bg, onSurface = c.text, surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.textDim,
        surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceHigh, surfaceContainerHighest = c.surfaceHigh,
        surfaceContainerLow = c.surface, surfaceContainerLowest = c.bg, outline = c.line, outlineVariant = c.line,
        error = c.danger, secondaryContainer = c.surfaceHigh, onSecondaryContainer = c.text,
    ) else lightColorScheme(
        primary = c.accent, onPrimary = Color.White, background = c.bg, onBackground = c.text,
        surface = c.bg, onSurface = c.text, surfaceVariant = c.surfaceHigh, onSurfaceVariant = c.textDim,
        surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surfaceHigh,
        surfaceContainerLow = c.surface, surfaceContainerLowest = c.bg, outline = c.line, outlineVariant = c.line,
        error = c.danger, secondaryContainer = c.surfaceHigh, onSecondaryContainer = c.text,
    )
    val f = FontFamily.Default
    val mono = FontFamily.Monospace
    val typo = Typography(
        headlineMedium = TextStyle(fontFamily = f, fontWeight = FontWeight.Normal, fontSize = 28.sp, letterSpacing = (-0.5).sp),
        titleLarge = TextStyle(fontFamily = f, fontWeight = FontWeight.Normal, fontSize = 20.sp, letterSpacing = (-0.2).sp),
        titleMedium = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 16.sp),
        bodyLarge = TextStyle(fontFamily = f, fontSize = 16.sp),
        bodyMedium = TextStyle(fontFamily = f, fontSize = 14.sp),
        bodySmall = TextStyle(fontFamily = mono, fontSize = 11.5.sp, letterSpacing = 0.2.sp, fontFeatureSettings = "tnum"),
        labelLarge = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 14.sp, letterSpacing = 0.4.sp),
        labelMedium = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.4.sp),
        labelSmall = TextStyle(fontFamily = mono, fontSize = 11.sp, letterSpacing = 1.6.sp),
    )
    CompositionLocalProvider(LocalNb provides c) {
        MaterialTheme(colorScheme = scheme, typography = typo, content = content)
    }
}
