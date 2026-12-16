package com.bmkf.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Studio Apple TV+ tvOS 18 Obsidian Palette — tuned for 60fps zero-blur Skia OpenGL on 960x540dp TV
val CinemaBackground = Color(0xFF07080C)
val CinemaSurface = Color(0xFF131620)
val CinemaSurfaceElevated = Color(0xFF1B202E)
val CinemaSurfaceFocused = Color(0xFF22293B)

val CinemaGlass = Color(0xE6151822)
val CinemaGlassStrong = Color(0xF410131B)
val CinemaGlassPill = Color(0xB3171B26)
val CinemaGlassRim = Color(0x26FFFFFF)

// Unmistakable Selected-Unfocused state (never collides with Pure White D-Pad Focus!)
val CinemaGlassActive = Color(0xF028324A)
val CinemaActiveRim = Color(0x59FFFFFF)

// Functional accents (Pure White #FFFFFF is reserved STRICTLY for the active D-Pad Focus cursor!)
val CinemaAccent = Color(0xFFE50914)
val CinemaLiveRed = Color(0xFFFF3B30)
val CinemaGold = Color(0xFFF5C518)
val CinemaLiveGreen = Color(0xFF30D158)

// Crisp 10-foot TV Typography Hierarchy (>= 7:1 primary, >= 4.8:1 muted contrast)
val CinemaTextPrimary = Color(0xFFF8FAFC)
val CinemaTextSecondary = Color(0xFFD2DAE6)
val CinemaTextMuted = Color(0xFF96A1B5)
val CinemaBorderSubtle = Color(0xFF232838)

private val CinemaColorScheme = darkColorScheme(
    primary = Color.White,
    onPrimary = CinemaBackground,
    secondary = CinemaLiveRed,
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
