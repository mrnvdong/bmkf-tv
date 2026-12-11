package com.bmkf.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

// True tvOS 18 Apple TV bottom-weighted cinema vignette:
// Top 50% stays 100% pure, luminous full-screen artwork; bottom 50% melts gracefully into dark obsidian!
private val AppleHeroBottomScrim = Brush.verticalGradient(
    0.00f to Color.Transparent,
    0.42f to Color.Transparent,
    0.66f to Color(0x8808090C),
    0.84f to Color(0xDC08090C),
    1.00f to CinemaBackground
)

private val AppleHeroLeftSoftScrim = Brush.horizontalGradient(
    0.00f to Color(0xA808090C),
    0.40f to Color(0x5A08090C),
    0.66f to Color.Transparent
)

private val DotCapsuleShape = RoundedCornerShape(50)

/**
 * True tvOS 18 Full-Screen Edge-to-Edge 16:9 Cinema Backdrop (`960 x 540 dp = exact 16:9`).
 *
 * Because the entire TV viewport IS 16:9, full-screen 16:9 backdrops render 1:1 with ZERO cropping!
 * If a provider supplies a portrait/tall image (`w/h < 1.35`), automatically displays an ambient
 * dimmed full-screen layer behind a crisp right-aligned uncropped `ContentScale.Fit` frame so
 * heads and faces are NEVER sliced!
 */
@Composable
fun FullBleedAppleBackdrop(
    imageUrl: String,
    contentDescription: String,
    darkenForContent: Boolean = false,
    modifier: Modifier = Modifier
) {
    var isPortraitImage by remember(imageUrl) { mutableStateOf(false) }
    val request = rememberBackdropRequest(imageUrl)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CinemaBackground)
    ) {
        if (imageUrl.isNotBlank()) {
            if (isPortraitImage) {
                // Soft ambient backdrop + crisp uncropped portrait frame on the right
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    alpha = 0.24f,
                    modifier = Modifier.fillMaxSize()
                )
                AsyncImage(
                    model = request,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.TopEnd,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 36.dp)
                )
            } else {
                AsyncImage(
                    model = request,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    onSuccess = { state ->
                        val d = state.result.drawable
                        val w = d.intrinsicWidth
                        val h = d.intrinsicHeight
                        if (w > 0 && h > 0) {
                            isPortraitImage = (w.toFloat() / h.toFloat()) < 1.35f
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Gentle lower-left reading cushion + deep tvOS bottom fade
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppleHeroLeftSoftScrim)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AppleHeroBottomScrim)
        )

        val dimAlpha by animateFloatAsState(
            targetValue = if (darkenForContent) 0.86f else 0f,
            animationSpec = tween(durationMillis = 220),
            label = "appleBackdropDim"
        )
        if (dimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground.copy(alpha = dimAlpha))
            )
        }
    }
}

/**
 * True tvOS 18 Apple TV Hero Editorial Overlay + Centered Translucent Dot-Pill Indicator.
 * Sits gracefully in the middle-left above the bottom floating 16:9 card shelf (exact Apple TV layout!).
 */
@Composable
fun AppleTvHeroOverlay(
    movie: MovieItem,
    totalDots: Int,
    activeDotIndex: Int,
    textVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val cleanTitle = remember(movie.title) { prettifyCardTitle(movie.title) }
    val overlayAlpha by animateFloatAsState(
        targetValue = if (textVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "appleHeroTextAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp)
            .alpha(overlayAlpha)
    ) {
        // Editorial Title & Concise Metadata (capped at 45% width so line 2 stays clear of centered dot-pill!)
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.45f)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = cleanTitle,
                color = Color.White,
                fontSize = 31.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 36.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(6.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (movie.rating.isNotBlank()) {
                    Text(
                        text = "★ ${movie.rating}",
                        color = CinemaGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                val meta = remember(movie) {
                    listOfNotNull(
                        movie.year.takeIf { it.isNotBlank() },
                        movie.quality.takeIf { it.isNotBlank() && movie.source != SourceId.SPORT_TV },
                        movie.episodeCurrent.takeIf { it.isNotBlank() && it != movie.title }
                            ?.replace(Regex("""Hoàn\s+Tất""", RegexOption.IGNORE_CASE), "Hoàn tất"),
                        movie.lang.takeIf { it.isNotBlank() }
                    ).take(3).joinToString("  •  ")
                }
                if (meta.isNotBlank()) {
                    Text(
                        text = if (movie.rating.isNotBlank()) "•  $meta" else meta,
                        color = CinemaTextPrimary.copy(alpha = 0.88f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val blurb = remember(movie.description, movie.originTitle, cleanTitle) {
                when {
                    movie.description.isNotBlank() -> movie.description
                    movie.originTitle.isNotBlank() && !movie.originTitle.equals(cleanTitle, ignoreCase = true) -> movie.originTitle
                    else -> ""
                }
            }
            if (blurb.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = blurb,
                    color = CinemaTextSecondary.copy(alpha = 0.90f),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Apple TV centered translucent dot-pill indicator right above the bottom shelf!
        if (totalDots > 1) {
            val dotCount = totalDots.coerceAtMost(8)
            val safeIdx = activeDotIndex.coerceIn(0, dotCount - 1)
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp)
                    .clip(DotCapsuleShape)
                    .background(Color(0x8814151A))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                for (i in 0 until dotCount) {
                    val active = i == safeIdx
                    Box(
                        modifier = Modifier
                            .height(5.dp)
                            .width(if (active) 16.dp else 5.dp)
                            .clip(CircleShape)
                            .background(if (active) Color.White else Color.White.copy(alpha = 0.34f))
                    )
                }
            }
        }
    }
}
