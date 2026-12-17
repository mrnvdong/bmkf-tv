package com.bmkf.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Studio Apple TV+ tvOS 18 Obsidian Palette — tuned for 60fps zero-blur Skia OpenGL on 960x540dp TV
val CinemaBackground = Color(0xFF07080C)
val CinemaSurface = Color(0xFF131620)
val CinemaSurfaceElevated = Color(0xFF1B202E)
val CinemaSurfaceFocused = Color(0xFF22293B)

val CinemaGlass = Color(0xE6151822)
val CinemaGlassStrong = Color(0xF410131B)
val CinemaDockGlass = Color(0x6B1C202C)
val CinemaGlassPill = Color(0xB3171B26)
val CinemaGlassRim = Color(0x26FFFFFF)

// Quiet Selected-Unfocused state (never competes visually with Pure White D-Pad Focus!)
val CinemaGlassActive = Color(0x521E2638)
val CinemaActiveRim = Color(0x22FFFFFF)

// Functional accents (Pure White #FFFFFF is reserved STRICTLY for the active D-Pad Focus cursor!)
val CinemaAccent = Color(0xFFE50914)
val CinemaLiveRed = Color(0xFFFF3B30)
val CinemaGold = Color(0xFFF5C518)
val CinemaLiveGreen = Color(0xFF30D158)
val CinemaVoiceBlue = Color(0xFF38BDF8)

// Crisp 10-foot TV Typography Hierarchy (>= 7:1 primary, >= 4.8:1 muted contrast)
val CinemaTextPrimary = Color(0xFFF8FAFC)
val CinemaTextSecondary = Color(0xFFD2DAE6)
val CinemaTextMuted = Color(0xFF96A1B5)
val CinemaBorderSubtle = Color(0xFF232838)

/**
 * 10-foot (3m) Living Room Typography Tokens for 960x540dp logical viewport.
 * Enforces >= 12.sp floor for all readable Vietnamese text (10.5.sp strictly for uppercase format badges).
 */
object TvTypography {
    val HeroTitle = 29.sp
    val HeroTitleLineHeight = 34.sp
    val ScreenTitle = 22.sp
    val SectionTitle = 17.sp
    val CardTitle = 14.5.sp
    val CardSubtitle = 12.5.sp
    val SettingTitle = 15.sp
    val SettingSubtitle = 12.5.sp
    val PillLabel = 13.5.sp
    val MetaCaption = 12.sp
    val BadgeLabel = 10.5.sp
}

object TvRadius {
    val Card = 12.dp
    val Row = 13.dp
    val Sheet = 20.dp
    val Dialog = 22.dp
    val Badge = 5.dp
}

private val CinemaTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = TvTypography.HeroTitle,
        lineHeight = TvTypography.HeroTitleLineHeight,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontSize = TvTypography.ScreenTitle,
        lineHeight = 27.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = TvTypography.SectionTitle,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp
    ),
    bodyLarge = TextStyle(
        fontSize = TvTypography.CardTitle,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = TvTypography.CardSubtitle,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium
    ),
    labelMedium = TextStyle(
        fontSize = TvTypography.MetaCaption,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold
    )
)

private val CinemaColorScheme = darkColorScheme(
    primary = Color.White,
    onPrimary = CinemaBackground,
    secondary = CinemaTextSecondary,
    background = CinemaBackground,
    surface = CinemaSurface,
    surfaceVariant = CinemaSurfaceElevated,
    onBackground = CinemaTextPrimary,
    onSurface = CinemaTextPrimary,
    onSurfaceVariant = CinemaTextSecondary,
    outline = CinemaBorderSubtle
)

@Composable
fun BmkfTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CinemaColorScheme,
        typography = CinemaTypography,
        content = content
    )
}
