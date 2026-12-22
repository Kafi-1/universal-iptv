package com.universal.iptv.core.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.universal.iptv.core.settings.ThemeMode

object IptvColors {
    val Gold = Color(0xFFF2B84B)
    val GoldDim = Color(0xFFC7952F)
    val DarkBg = Color(0xFF0C1016)
    val DarkSurface = Color(0xFF151C25)
    val DarkSurfaceHigh = Color(0xFF1E2733)
    val DarkOutline = Color(0xFF2B3747)
    val DarkText = Color(0xFFE7EDF5)
    val DarkMuted = Color(0xFF96A5B8)
    val Teal = Color(0xFF4DD0E1)
    val Danger = Color(0xFFEF5B5B)
}

private val DarkScheme = darkColorScheme(
    primary = IptvColors.Gold,
    onPrimary = Color(0xFF1C1500),
    primaryContainer = Color(0xFF3A2E10),
    onPrimaryContainer = Color(0xFFFFE3A8),
    secondary = IptvColors.Teal,
    onSecondary = Color(0xFF06232A),
    background = IptvColors.DarkBg,
    onBackground = IptvColors.DarkText,
    surface = IptvColors.DarkSurface,
    onSurface = IptvColors.DarkText,
    surfaceVariant = IptvColors.DarkSurfaceHigh,
    onSurfaceVariant = IptvColors.DarkMuted,
    outline = IptvColors.DarkOutline,
    error = IptvColors.Danger,
    onError = Color.White
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF9A6B00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE7B8),
    onPrimaryContainer = Color(0xFF2E1F00),
    secondary = Color(0xFF00707F),
    onSecondary = Color.White,
    background = Color(0xFFF5F7FA),
    onBackground = Color(0xFF141A22),
    surface = Color.White,
    onSurface = Color(0xFF141A22),
    surfaceVariant = Color(0xFFE9EEF4),
    onSurfaceVariant = Color(0xFF556172),
    outline = Color(0xFFC9D2DE),
    error = Color(0xFFC62828),
    onError = Color.White
)

private val IptvTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

/** Televizo-inspired Material3 theme: deep dark surfaces with a warm gold accent. */
@Composable
fun UniversalIptvTheme(themeMode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = IptvTypography,
        content = content
    )
}
