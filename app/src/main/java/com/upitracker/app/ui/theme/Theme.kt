package com.upitracker.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** "Midnight neon": the app's own palette. Phone wallpaper colours are deliberately not used. */
@Immutable
data class AppColors(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val stroke: Color,
    val text: Color,
    val textDim: Color,
    /** Lime. Used for fills and glows; put [onAccent] on top of it. */
    val accent: Color,
    val onAccent: Color,
    /** Accent for text and icons drawn on [background] (lime is unreadable on light backgrounds). */
    val accentText: Color,
    val positive: Color,
    val negative: Color,
    /** Tint over the blurred glass navigation bar. */
    val glass: Color,
)

val DarkColors = AppColors(
    isDark = true,
    background = Color(0xFF0B0D10),
    surface = Color(0xFF14171C),
    surfaceHigh = Color(0xFF1C2027),
    stroke = Color(0x1FFFFFFF),
    text = Color(0xFFF2F4F7),
    textDim = Color(0xFF8A93A3),
    accent = Color(0xFFC6FF3D),
    onAccent = Color(0xFF0B0D10),
    accentText = Color(0xFFC6FF3D),
    positive = Color(0xFF3DDC97),
    negative = Color(0xFFFF5C7A),
    glass = Color(0xB314171C),
)

val LightColors = AppColors(
    isDark = false,
    background = Color(0xFFF3F4EF),
    surface = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFE9EBE4),
    stroke = Color(0x14000000),
    text = Color(0xFF0B0D10),
    textDim = Color(0xFF5F6672),
    accent = Color(0xFFC6FF3D),
    onAccent = Color(0xFF0B0D10),
    accentText = Color(0xFF4C7A00),
    positive = Color(0xFF0E9F62),
    negative = Color(0xFFE0284E),
    glass = Color(0xC7FFFFFF),
)

val LocalAppColors = staticCompositionLocalOf { DarkColors }

/** Shorthand: `Neon.colors.accent`. */
object Neon {
    val colors: AppColors
        @Composable get() = LocalAppColors.current
}

/** Vivid category colours that glow on the dark background, in default-category order. */
val CategoryPalette = listOf(
    Color(0xFFFF7A45), // Food
    Color(0xFF3DDC97), // Groceries
    Color(0xFFFF5CA8), // Shopping
    Color(0xFF4DA3FF), // Travel
    Color(0xFFFFC53D), // Fuel
    Color(0xFFA78BFA), // Bills & Recharge
    Color(0xFF2DD4BF), // Rent
    Color(0xFFFF5C7A), // Health
    Color(0xFFE879F9), // Entertainment
    Color(0xFF38BDF8), // Education
    Color(0xFFC6FF3D), // Investments
    Color(0xFFFDBA74), // Personal Transfers
    Color(0xFF94A3B8), // Miscellaneous
)

enum class ThemeMode { DARK, LIGHT, SYSTEM }

@Composable
fun resolveDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun ExpenseTheme(dark: Boolean, content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    // Material components (switches, fields, sheets, dialogs, date picker) pick these up.
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.accent, onPrimary = c.onAccent,
            primaryContainer = c.accent.copy(alpha = 0.16f), onPrimaryContainer = c.accent,
            secondary = c.textDim, onSecondary = c.background,
            secondaryContainer = c.surfaceHigh, onSecondaryContainer = c.text,
            tertiary = c.positive, tertiaryContainer = c.accent.copy(alpha = 0.12f), onTertiaryContainer = c.text,
            background = c.background, onBackground = c.text,
            surface = c.background, onSurface = c.text, onSurfaceVariant = c.textDim,
            surfaceVariant = c.surfaceHigh,
            surfaceContainerLowest = c.background, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceHigh, surfaceContainerHighest = c.surfaceHigh,
            outline = Color(0x33FFFFFF), outlineVariant = c.stroke,
            error = c.negative, onError = c.onAccent,
        )
    } else {
        lightColorScheme(
            primary = c.text, onPrimary = c.accent,
            primaryContainer = c.accent.copy(alpha = 0.35f), onPrimaryContainer = c.text,
            secondary = c.textDim, onSecondary = c.surface,
            secondaryContainer = c.surfaceHigh, onSecondaryContainer = c.text,
            tertiary = c.positive, tertiaryContainer = c.accent.copy(alpha = 0.3f), onTertiaryContainer = c.text,
            background = c.background, onBackground = c.text,
            surface = c.background, onSurface = c.text, onSurfaceVariant = c.textDim,
            surfaceVariant = c.surfaceHigh,
            surfaceContainerLowest = c.surface, surfaceContainerLow = c.surface,
            surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceHigh, surfaceContainerHighest = c.surfaceHigh,
            outline = Color(0x33000000), outlineVariant = c.stroke,
            error = c.negative, onError = Color.White,
        )
    }
    CompositionLocalProvider(LocalAppColors provides c) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography) {
            // No Surface at the root, so give plain Text a readable default colour.
            CompositionLocalProvider(LocalContentColor provides c.text, content = content)
        }
    }
}
