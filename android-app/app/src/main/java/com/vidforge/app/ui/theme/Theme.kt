package com.vidforge.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Violet = Color(0xFF7C5CFF)
val Cyan = Color(0xFF22D3EE)
val Mint = Color(0xFF34D399)
val Amber = Color(0xFFFFC857)
val Rose = Color(0xFFFB7185)

@Immutable
data class Extra(
    val gradient: Brush,
    val card: Color,
    val cardBorder: Color,
    val subtle: Color,
    val muted: Color,
    val handle: Color,
    val isDark: Boolean,
)

val LocalExtra = staticCompositionLocalOf {
    Extra(Brush.linearGradient(listOf(Violet, Cyan)), Color.White, Color.LightGray, Color.LightGray, Color.Gray, Amber, false)
}

private val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFF8E74FF),
    onPrimary = Color.White,
    secondary = Cyan,
    onSecondary = Color(0xFF00222A),
    tertiary = Mint,
    background = Color(0xFF09090F),
    onBackground = Color(0xFFECEEF6),
    surface = Color(0xFF111219),
    onSurface = Color(0xFFECEEF6),
    surfaceVariant = Color(0xFF1A1B25),
    onSurfaceVariant = Color(0xFF9A9FB5),
    surfaceContainer = Color(0xFF14151D),
    surfaceContainerHigh = Color(0xFF1B1C26),
    outline = Color(0xFF2A2C3A),
    outlineVariant = Color(0xFF21222E),
    error = Rose,
)

private val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF6A4BFF),
    onPrimary = Color.White,
    secondary = Color(0xFF0BB5D3),
    tertiary = Color(0xFF10B981),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF12131A),
    surface = Color.White,
    onSurface = Color(0xFF12131A),
    surfaceVariant = Color(0xFFEEF0F6),
    onSurfaceVariant = Color(0xFF656A7E),
    surfaceContainer = Color(0xFFF1F2F7),
    surfaceContainerHigh = Color(0xFFE9EBF2),
    outline = Color(0xFFDCDFE8),
    outlineVariant = Color(0xFFE7E9F0),
    error = Color(0xFFE11D48),
)

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, lineHeight = 38.sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
)

@Composable
fun VidForgeTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkColors else LightColors
    val extra = Extra(
        gradient = Brush.linearGradient(listOf(Violet, Cyan)),
        card = if (dark) Color(0xFF13141C) else Color.White,
        cardBorder = if (dark) Color(0x14FFFFFF) else Color(0x0F12131A),
        subtle = if (dark) Color(0x0DFFFFFF) else Color(0x0A12131A),
        muted = colors.onSurfaceVariant,
        handle = Amber,
        isDark = dark,
    )
    CompositionLocalProvider(LocalExtra provides extra) {
        MaterialTheme(colorScheme = colors, typography = AppTypography) {
            // No Surface wraps the screens, so give plain Text a readable default colour in both themes.
            CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
        }
    }
}
