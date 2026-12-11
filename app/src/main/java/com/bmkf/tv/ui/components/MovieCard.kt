package com.bmkf.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.WatchHistoryEntry
import com.bmkf.tv.ui.theme.CinemaAccent
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary

// Hoisted static shapes & brushes for silky 60fps D-pad browsing on 2GB TV hardware
private val PosterCardShape = RoundedCornerShape(10.dp)
private val WideCardShape = RoundedCornerShape(10.dp)
private val MicroPillShape = RoundedCornerShape(5.dp)
private val ProgressShape = RoundedCornerShape(3.dp)
private val UnfocusedBorder = Color.White.copy(alpha = 0.08f)
private val DarkPillBg = Color(0xCC08090C)
private val ProgressTrackBg = Color.White.copy(alpha = 0.24f)

private val PosterBottomScrim = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.45f to Color(0x7808090C),
    1.0f to Color(0xF008090C)
)

private val WideBottomScrim = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.38f to Color(0x7008090C),
    1.0f to Color(0xF508090C)
)

private val FallbackArtGradient = Brush.linearGradient(
    listOf(Color(0xFF1A1E2B), Color(0xFF0E1017))
)

internal fun prettifyCardTitle(raw: String): String {
    val cleaned = raw.trim()
        .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF\\u2600-\\u27BF]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    if (cleaned.isBlank()) return "Đang phát"
    val looksLikeSlug = cleaned.length >= 12 &&
        cleaned == cleaned.lowercase() &&
        !cleaned.contains(':') &&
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
 * Clean Netflix / Apple TV 2:3 cinema poster card.
 * - Pure artwork (no noisy source tags!)
 * - Snappy 100ms GPU focus scale (`1.05f`) + luminous 2.5dp `#FFFFFF` rim (zero shadow-pass lag!)
 * - Single focus node (`.clickable(interactionSource)` only — zero duplicate `.focusable()`)
 */
private fun formatPosterBottomBadge(movie: MovieItem): String {
    val epRaw = movie.episodeCurrent.trim()
    val isMovieSingle = movie.mediaType == MediaType.MOVIE ||
        epRaw.equals("Full", ignoreCase = true) ||
        epRaw.equals("HD", ignoreCase = true) ||
        epRaw.equals("SD", ignoreCase = true) ||
        epRaw.equals("CAM", ignoreCase = true) ||
        Regex("""^hoàn\s*tất\s*\(?1\s*/\s*1\)?$""", RegexOption.IGNORE_CASE).matches(epRaw)

    if (isMovieSingle) {
        return movie.year.trim().takeIf { it.length == 4 } ?: ""
    }
    if (epRaw.isBlank()) {
        return movie.year.trim().takeIf { it.length == 4 } ?: ""
    }
    // Normalize bare episode numbers ("6" -> "Tập 6"), zero-padded ("Tập 01" -> "Tập 1"), casing ("Hoàn Tất" -> "Hoàn tất")
    val normalized = when {
        Regex("""^\d{1,4}$""").matches(epRaw) -> "Tập ${epRaw.toIntOrNull() ?: epRaw}"
        else -> epRaw
            .replace(Regex("""^Tập\s+0+(\d+)""", RegexOption.IGNORE_CASE), "Tập $1")
            .replace(Regex("""Hoàn\s+Tất""", RegexOption.IGNORE_CASE), "Hoàn tất")
            .replace(Regex("""Thêm\s+tập\s+0*(\d+)""", RegexOption.IGNORE_CASE), "Tập $1")
    }
    return normalized
}

private fun normalizeEpisodeLabel(raw: String): String {
    val clean = prettifyCardTitle(raw)
    if (clean.isBlank()) return ""
    return when {
        Regex("""^\d{1,4}$""").matches(clean) -> "Tập ${clean.toIntOrNull() ?: clean}"
        else -> clean.replace(Regex("""^Tập\s+0+(\d+)""", RegexOption.IGNORE_CASE), "Tập $1")
    }
}

@Composable
fun PosterMovieCard(
    movie: MovieItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 128.dp,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "posterScale"
    )

    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }

    val imageUrl = movie.posterUrl.ifBlank { movie.backdropUrl }
    val request = rememberPosterRequest(imageUrl)
    var imageError by remember(imageUrl) { mutableStateOf(false) }

    val cornerTag = remember(movie.rating, movie.quality) {
        when {
            movie.quality.contains("4K", ignoreCase = true) -> "4K"
            movie.rating.isNotBlank() -> "★ ${movie.rating}"
            else -> ""
        }
    }
    val bottomBadge = remember(movie.episodeCurrent, movie.year, movie.mediaType) {
        formatPosterBottomBadge(movie)
    }

    Column(
        modifier = modifier
            .width(cardWidth)
            .zIndex(if (focused) 3f else 0f)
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
        // Outer white ring + 2dp dark inner frame keeps focus unmistakable even on pure-white posters!
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(PosterCardShape)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else UnfocusedBorder,
                    shape = PosterCardShape
                )
                .background(CinemaBackground)
                .padding(if (focused) 2.5.dp else 0.dp)
                .clip(RoundedCornerShape(if (focused) 8.dp else 10.dp))
                .background(FallbackArtGradient)
        ) {
            if (imageUrl.isNotBlank() && !imageError) {
                AsyncImage(
                    model = request,
                    contentDescription = movie.title,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    onError = { imageError = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Resilient typographic fallback so a broken URL NEVER renders as a dead grey box
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = movie.title,
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 16.sp
                    )
                    if (movie.year.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = movie.year,
                            color = CinemaTextMuted,
                            fontSize = 10.5.sp
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.BottomCenter)
                    .background(PosterBottomScrim)
            )

            if (cornerTag.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(MicroPillShape)
                        .background(DarkPillBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = cornerTag,
                        color = if (cornerTag.startsWith("★")) CinemaGold else Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            if (bottomBadge.isNotBlank()) {
                Text(
                    text = bottomBadge,
                    color = Color.White.copy(alpha = 0.90f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 7.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = movie.title,
            color = if (focused) Color.White else CinemaTextPrimary.copy(alpha = 0.84f),
            fontSize = 12.5.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Clean 16:9 card used for Sport TV bottom row on Home (with Alignment.TopCenter & crest-safe Fit).
 */
@Composable
fun WideFeatureCard(
    movie: MovieItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 232.dp,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "wideScale"
    )

    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }

    val imageUrl = movie.backdropUrl.ifBlank { movie.posterUrl }
    val request = rememberThumbRequest(imageUrl)
    val isCrest = remember(imageUrl) { isSquareCrestUrl(imageUrl) }
    val cleanTitle = remember(movie.title) { prettifyCardTitle(movie.title) }

    Box(
        modifier = modifier
            .width(cardWidth)
            .aspectRatio(16f / 9f)
            .zIndex(if (focused) 3f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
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
                alignment = Alignment.TopCenter,
                modifier = if (isCrest) {
                    Modifier.fillMaxSize().padding(top = 10.dp, bottom = 56.dp, start = 52.dp, end = 52.dp)
                } else {
                    Modifier.fillMaxSize()
                }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WideBottomScrim)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp)
        ) {
            Text(
                text = cleanTitle,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOf(movie.year, movie.episodeCurrent)
                .map { prettifyCardTitle(it) }
                .filter { it.isNotBlank() && !it.equals(cleanTitle, ignoreCase = true) }
                .distinct()
                .take(2)
                .joinToString(" • ")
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
 * Netflix "Tiếp tục xem" 16:9 card with crimson progress rail, top-right play badge on focus,
 * and zero head/title collisions.
 */
@Composable
fun ContinueWatchingCard(
    entry: WatchHistoryEntry,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 236.dp,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 100),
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
        val rawEp = normalizeEpisodeLabel(entry.episodeName)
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
            .width(cardWidth)
            .aspectRatio(16f / 9f)
            .zIndex(if (focused) 3f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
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
                alignment = Alignment.TopCenter,
                modifier = if (isCrest) {
                    Modifier.fillMaxSize().padding(top = 10.dp, bottom = 52.dp, start = 46.dp, end = 46.dp)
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
                    .size(44.dp)
                    .align(Alignment.Center)
                    .padding(bottom = 14.dp)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(WideBottomScrim)
        )

        if (focused) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(9.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Tiếp tục phát",
                    tint = CinemaBackground,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp)
        ) {
            Text(
                text = cleanTitle,
                color = Color.White,
                fontSize = 13.5.sp,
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
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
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
