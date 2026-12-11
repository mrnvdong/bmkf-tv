package com.bmkf.tv.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.WatchHistoryEntry
import com.bmkf.tv.ui.theme.CinemaAccent
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary

// Hoisted static shapes & brushes for locked 60fps D-pad scrolling
private val PosterCardShape = RoundedCornerShape(12.dp)
private val WideCardShape = RoundedCornerShape(14.dp)
private val MicroPillShape = RoundedCornerShape(6.dp)
private val ProgressShape = RoundedCornerShape(3.dp)
private val UnfocusedBorder = Color.White.copy(alpha = 0.08f)
private val DarkPillBg = Color(0xBD06080D)
private val ProgressTrackBg = Color.White.copy(alpha = 0.24f)

private val PosterBottomScrim = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.42f to Color(0x88050608),
    1.0f to Color(0xF2050608)
)

private val WideBottomScrim = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.35f to Color(0x70050608),
    1.0f to Color(0xF5050608)
)

private val FallbackArtGradient = Brush.linearGradient(
    listOf(Color(0xFF1A202E), Color(0xFF0D1018))
)

internal fun prettifyCardTitle(raw: String): String {
    val cleaned = raw.trim().removePrefix("🔴").trim()
    if (cleaned.isBlank()) return "Đang phát"
    val looksLikeSlug = cleaned.length >= 12 &&
        cleaned == cleaned.lowercase() &&
        !cleaned.contains(':', ignoreCase = false) &&
        cleaned.all { it.isLowerCase() || it.isDigit() || it == ' ' || it == '-' }
    return if (looksLikeSlug) {
        cleaned.replace('-', ' ')
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                if (word in setOf("fc", "vs", "tv", "hd", "4k", "nba", "ufc", "u23", "u19")) {
                    word.uppercase()
                } else {
                    word.replaceFirstChar { it.uppercase() }
                }
            }
    } else {
        cleaned
    }
}

private fun isSquareCrestUrl(url: String): Boolean =
    url.contains("imgts.", ignoreCase = true) ||
        url.contains("static.sportsfeed.pro", ignoreCase = true) ||
        url.contains("img.thesports.com", ignoreCase = true) ||
        url.contains("img.cltvap.cc", ignoreCase = true) ||
        url.contains("apiv3.apifootball.com/badges", ignoreCase = true)

/**
 * Apple TV / Netflix 2:3 vertical cinema poster card.
 * - Clean edge-to-edge artwork (zero loud badges when resting)
 * - Silky tvOS spring focus scale (`1.08f`) + luminous white 2.5dp focus rim + soft shadow elevation
 * - Single focus node (`.clickable(interactionSource)` only — zero duplicate `.focusable()`!)
 */
@Composable
fun PosterMovieCard(
    movie: MovieItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 142.dp,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.08f else 1.0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "posterScale"
    )

    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }

    val imageUrl = movie.posterUrl.ifBlank { movie.backdropUrl }
    val request = rememberPosterRequest(imageUrl)

    val cornerTag = remember(movie.rating, movie.quality) {
        when {
            movie.quality.contains("4K", ignoreCase = true) -> "4K"
            movie.rating.isNotBlank() -> "★ ${movie.rating}"
            else -> ""
        }
    }
    val bottomBadge = remember(movie.episodeCurrent, movie.year) {
        movie.episodeCurrent.ifBlank { movie.year }
    }

    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .graphicsLayer {
                    shadowElevation = if (focused) 22f else 0f
                    shape = PosterCardShape
                    clip = false
                }
                .clip(PosterCardShape)
                .background(CinemaSurface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else UnfocusedBorder,
                    shape = PosterCardShape
                )
        ) {
            AsyncImage(
                model = request,
                contentDescription = movie.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Soft bottom gradient for subtle tag readability even over bright scenes
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(78.dp)
                    .align(Alignment.BottomCenter)
                    .background(PosterBottomScrim)
            )

            // Subtle corner badge only for 4K / high-signal rating (keeps artwork pure)
            if (cornerTag.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(MicroPillShape)
                        .background(DarkPillBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = cornerTag,
                        color = if (cornerTag.startsWith("★")) CinemaGold else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            // Show subtle source indicator ONLY when focused (clean Apple TV aesthetic)
            if (focused) {
                SourceBadge(
                    source = movie.source,
                    compact = true,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                )
            }

            if (bottomBadge.isNotBlank()) {
                Text(
                    text = bottomBadge,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                )
            }
        }

        Spacer(Modifier.height(7.dp))

        Text(
            text = movie.title,
            color = if (focused) Color.White else CinemaTextPrimary.copy(alpha = 0.88f),
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        val subtitle = movie.originTitle.ifBlank { movie.year }
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = if (focused) CinemaTextPrimary.copy(alpha = 0.68f) else CinemaTextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Apple TV+ signature 16:9 widescreen editorial spotlight card for top featured rows.
 */
@Composable
fun WideFeatureCard(
    movie: MovieItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 252.dp,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "wideScale"
    )

    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }

    val imageUrl = movie.backdropUrl.ifBlank { movie.posterUrl }
    val request = rememberThumbRequest(imageUrl)

    Box(
        modifier = modifier
            .width(cardWidth)
            .aspectRatio(16f / 9f)
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                shadowElevation = if (focused) 22f else 0f
                shape = WideCardShape
                clip = false
            }
            .clip(WideCardShape)
            .background(CinemaSurface)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else UnfocusedBorder,
                shape = WideCardShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        AsyncImage(
            model = request,
            contentDescription = movie.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WideBottomScrim)
        )

        if (focused) {
            SourceBadge(
                source = movie.source,
                compact = true,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(9.dp)
            )
        }

        val topRight = movie.quality.ifBlank { movie.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }.orEmpty() }
        if (topRight.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(9.dp)
                    .clip(MicroPillShape)
                    .background(DarkPillBg)
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = topRight,
                    color = if (topRight.startsWith("★")) CinemaGold else Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = movie.title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOf(movie.year, movie.episodeCurrent, movie.lang)
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("  •  ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = CinemaTextPrimary.copy(alpha = 0.72f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Netflix / Apple TV "Tiếp tục xem" 16:9 card with crisp playback progress rail and quick-resume icon on focus.
 */
@Composable
fun ContinueWatchingCard(
    entry: WatchHistoryEntry,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "cwScale"
    )

    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }

    val imageUrl = entry.movie.backdropUrl.ifBlank { entry.movie.posterUrl }
    val request = rememberThumbRequest(imageUrl)
    val isCrest = remember(imageUrl) { isSquareCrestUrl(imageUrl) }
    val cleanTitle = remember(entry.movie.title) { prettifyCardTitle(entry.movie.title) }
    val cleanSubtitle = remember(entry.episodeName, cleanTitle, entry.movie.source) {
        val rawEp = entry.episodeName.trim().removePrefix("🔴").trim()
        when {
            rawEp.isBlank() ||
                rawEp.equals(cleanTitle, ignoreCase = true) ||
                rawEp.equals("Xem trực tiếp", ignoreCase = true) ||
                cleanTitle.startsWith(rawEp.take(18), ignoreCase = true) ->
                entry.movie.source.displayName
            else -> rawEp
        }
    }

    Box(
        modifier = modifier
            .width(256.dp)
            .aspectRatio(16f / 9f)
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                shadowElevation = if (focused) 22f else 0f
                shape = WideCardShape
                clip = false
            }
            .clip(WideCardShape)
            .background(FallbackArtGradient)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else UnfocusedBorder,
                shape = WideCardShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        if (imageUrl.isNotBlank()) {
            AsyncImage(
                model = request,
                contentDescription = cleanTitle,
                contentScale = if (isCrest) ContentScale.Fit else ContentScale.Crop,
                modifier = if (isCrest) {
                    Modifier.fillMaxSize().padding(top = 12.dp, bottom = 52.dp, start = 48.dp, end = 48.dp)
                } else {
                    Modifier.fillMaxSize()
                }
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.14f),
                modifier = Modifier
                    .size(48.dp)
                    .align(Alignment.Center)
                    .padding(bottom = 14.dp)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WideBottomScrim)
        )

        // Compact top-right luminous play badge on focus — NEVER collides with bottom title text!
        if (focused) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Tiếp tục phát",
                    tint = CinemaBackground,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = cleanTitle,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = cleanSubtitle,
                    color = CinemaTextPrimary.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (entry.durationMs > 0L) {
                    val remMin = ((entry.durationMs - entry.positionMs).coerceAtLeast(0L) / 60_000L)
                    val label = if (remMin > 0L) "Còn ${remMin}p" else "${(entry.progressFraction * 100).toInt()}%"
                    Text(
                        text = label,
                        color = CinemaTextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .clip(ProgressShape)
                    .background(ProgressTrackBg)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(entry.progressFraction.coerceIn(0.06f, 1f))
                        .clip(ProgressShape)
                        .background(CinemaAccent)
                )
            }
        }
    }
}
