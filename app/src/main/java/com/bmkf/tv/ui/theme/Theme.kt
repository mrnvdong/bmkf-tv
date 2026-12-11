package com.bmkf.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Pure OLED Cinema & Apple TV Dark Palette
val CinemaBackground = Color(0xFF050608)
val CinemaSurface = Color(0xFF111319)
val CinemaSurfaceElevated = Color(0xFF1B1F2A)
val CinemaGlass = Color(0xCC181B23)
val CinemaGlassStrong = Color(0xE812141B)
val CinemaGlassPill = Color(0x26FFFFFF)
val CinemaGlassRim = Color(0x24FFFFFF)

// Netflix Crimson & Warm Cinema Gold accents (used with restraint)
val CinemaAccent = Color(0xFFE50914)
val CinemaGold = Color(0xFFF5C518)
val CinemaLiveGreen = Color(0xFF22C55E)

// Crisp 10-foot TV Typography Hierarchy
val CinemaTextPrimary = Color(0xFFF8FAFC)
val CinemaTextSecondary = Color(0xFFCBD5E1)
val CinemaTextMuted = Color(0xFF8E97A8)
val CinemaBorderSubtle = Color(0xFF242936)

private val CinemaColorScheme = darkColorScheme(
    primary = Color.White,
    onPrimary = CinemaBackground,
    secondary = CinemaAccent,
    onSecondary = Color.White,
    tertiary = CinemaGold,
    onTertiary = CinemaBackground,
    background = CinemaBackground,
    onBackground = CinemaTextPrimary,
    surface = CinemaSurface,
    onSurface = CinemaTextPrimary,
    surfaceVariant = CinemaSurfaceElevated,
    onSurfaceVariant = CinemaTextSecondary,
    outline = CinemaBorderSubtle
)

@Composable
fun BmkfTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CinemaColorScheme,
        content = content
    )
}
