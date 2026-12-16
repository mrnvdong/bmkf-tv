package com.bmkf.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// True Netflix TV & Apple TV+ Theater Dark Palette
val CinemaBackground = Color(0xFF08090C)
val CinemaSurface = Color(0xFF14161D)
val CinemaSurfaceElevated = Color(0xFF1D202A)
val CinemaGlass = Color(0xD912141B)
val CinemaGlassStrong = Color(0xF00E1016)
val CinemaGlassPill = Color(0x9E171B26)
val CinemaGlassRim = Color(0x20FFFFFF)
val CinemaGlassActive = Color(0xCC272D3F)

// Netflix Crimson & Warm Cinema Gold accents (used with strict restraint)
val CinemaAccent = Color(0xFFE50914)
val CinemaLiveRed = Color(0xFFFF3B30)
val CinemaGold = Color(0xFFF5C518)
val CinemaLiveGreen = Color(0xFF22C55E)

// Crisp 10-foot TV Typography Hierarchy
val CinemaTextPrimary = Color(0xFFF6F7F9)
val CinemaTextSecondary = Color(0xFFC4CBD6)
val CinemaTextMuted = Color(0xFF838C9E)
val CinemaBorderSubtle = Color(0xFF252936)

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
