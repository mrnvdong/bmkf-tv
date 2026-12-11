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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary

// Hoisted static shapes & brushes for silky 60fps tvOS browsing on 2GB hardware
private val AppleWideShape = RoundedCornerShape(14.dp)
private val AppleWideInnerShape = RoundedCornerShape(11.dp)
private val ApplePosterShape = RoundedCornerShape(12.dp)
private val ApplePosterInnerShape = RoundedCornerShape(9.dp)
private val ProgressRailShape = RoundedCornerShape(50)
private val UnfocusedBorder = Color.White.copy(alpha = 0.08f)
private val ProgressTrackBg = Color.White.copy(alpha = 0.30f)

private val ProgressBottomShadow = Brush.verticalGradient(
    listOf(Color.Transparent, Color(0x99000000))
)

private val FallbackArtGradient = Brush.linearGradient(
    listOf(Color(0xFF1E2230), Color(0xFF101219))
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

internal fun normalizeEpisodeLabel(raw: String): String {
    val clean = prettifyCardTitle(raw)
    if (clean.isBlank()) return ""
    return when {
        Regex("""^\d{1,4}$""").matches(clean) -> "Tập ${clean.toIntOrNull() ?: clean}"
        else -> clean
            .replace(Regex("""^Tập\s+0+(\d+)""", RegexOption.IGNORE_CASE), "Tập $1")
            .replace(Regex("""Hoàn\s+Tất""", RegexOption.IGNORE_CASE), "Hoàn tất")
            .replace(Regex("""Thêm\s+tập\s+0*(\d+)""", RegexOption.IGNORE_CASE), "Tập $1")
    }
}

private fun buildCleanMovieSubtitle(movie: MovieItem): String {
    val epRaw = movie.episodeCurrent.trim()
    val isSingle = movie.mediaType == MediaType.MOVIE ||
        epRaw.equals("Full", ignoreCase = true) ||
        epRaw.equals("HD", ignoreCase = true) ||
        epRaw.equals("SD", ignoreCase = true) ||
        epRaw.equals("CAM", ignoreCase = true) ||
        Regex("""^hoàn\s*tất\s*\(?1\s*/\s*1\)?$""", RegexOption.IGNORE_CASE).matches(epRaw)

    return buildList {
        if (!isSingle && epRaw.isNotBlank()) {
            add(normalizeEpisodeLabel(epRaw))
        }
        if (movie.year.trim().length == 4) {
            add(movie.year.trim())
        }
        if (movie.quality.contains("4K", ignoreCase = true)) {
            add("4K")
        } else if (movie.rating.isNotBlank()) {
            add("★ ${movie.rating}")
        }
    }.distinct().take(2).joinToString(" • ")
}

/**
 * True tvOS 18 Apple TV 16:9 Cinema Card (`For All Mankind`, `Foundation`, `CODA`, `Silo`):
 * - 100% pure rounded 16:9 artwork (ZERO title/rating/play-circle clutter stamped on the photo!)
 * - Optional subtle white progress rail near bottom edge (for Continue Watching, exact `CODA` style!)
 * - Crisp 2-line Title + Subtitle cleanly BELOW the artwork!
 * - Double-ring focus (2.5dp pure white + 2dp dark inner gap) so focus pops even on bright posters.
 */
@Composable
fun AppleTvWideCard(
    title: String,
    subtitle: String,
    imageUrl: String,
    progressFraction: Float? = null,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 208.dp,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "appleWideScale"
    )

    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }

    val request = rememberThumbRequest(imageUrl)
    val isCrest = remember(imageUrl) { isSquareCrestUrl(imageUrl) }
    var imageError by remember(imageUrl) { mutableStateOf(false) }
    var isPortraitArt by remember(imageUrl) { mutableStateOf(false) }
    val cleanTitle = remember(title) { prettifyCardTitle(title) }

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
        // Pure 16:9 artwork frame (NO text inside!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(AppleWideShape)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else UnfocusedBorder,
                    shape = AppleWideShape
                )
                .background(CinemaBackground)
                .padding(if (focused) 2.5.dp else 0.dp)
                .clip(if (focused) AppleWideInnerShape else AppleWideShape)
                .background(FallbackArtGradient)
        ) {
            if (imageUrl.isNotBlank() && !imageError) {
                if (isCrest || isPortraitArt) {
                    // Ambient fill + uncropped center art so logos & portrait-only posters never slice faces!
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alpha = 0.22f,
                        modifier = Modifier.fillMaxSize()
                    )
                    AsyncImage(
                        model = request,
                        contentDescription = cleanTitle,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.Center,
                        onError = { imageError = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 8.dp, horizontal = 18.dp)
                    )
                } else {
                    AsyncImage(
                        model = request,
                        contentDescription = cleanTitle,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        onSuccess = { state ->
                            val d = state.result.drawable
                            val w = d.intrinsicWidth
                            val h = d.intrinsicHeight
                            if (w > 0 && h > 0) {
                                isPortraitArt = (w.toFloat() / h.toFloat()) < 1.15f
                            }
                        },
                        onError = { imageError = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                // Clean typographic fallback on missing/broken artwork
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = cleanTitle,
                        color = Color.White.copy(alpha = 0.84f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Subtle white progress rail ONLY for Continue Watching (exact `CODA` card on Apple TV!)
            if (progressFraction != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .align(Alignment.BottomCenter)
                        .background(ProgressBottomShadow)
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                        .height(3.5.dp)
                        .clip(ProgressRailShape)
                        .background(ProgressTrackBg)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction.coerceIn(0.06f, 1f))
                            .clip(ProgressRailShape)
                            .background(Color.White)
                    )
                }
            }
        }

        Spacer(Modifier.height(7.dp))

        // Clean 2-line Apple TV typography BELOW the artwork
        Text(
            text = cleanTitle,
            color = if (focused) Color.White else CinemaTextPrimary.copy(alpha = 0.90f),
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(1.dp))
            Text(
                text = subtitle,
                color = if (focused) Color.White.copy(alpha = 0.72f) else CinemaTextMuted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun WideFeatureCard(
    movie: MovieItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 208.dp,
    modifier: Modifier = Modifier
) {
    val imageUrl = movie.backdropUrl.ifBlank { movie.posterUrl }
    val subtitle = remember(movie) { buildCleanMovieSubtitle(movie) }
    AppleTvWideCard(
        title = movie.title,
        subtitle = subtitle,
        imageUrl = imageUrl,
        progressFraction = null,
        onClick = onClick,
        onFocused = onFocused,
        cardWidth = cardWidth,
        modifier = modifier
    )
}

@Composable
fun ContinueWatchingCard(
    entry: WatchHistoryEntry,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 208.dp,
    modifier: Modifier = Modifier
) {
    val imageUrl = entry.movie.backdropUrl.ifBlank { entry.movie.posterUrl }
    val cleanTitle = remember(entry.movie.title) { prettifyCardTitle(entry.movie.title) }
    val subtitle = remember(entry) {
        val ep = normalizeEpisodeLabel(entry.episodeName)
        val epClean = if (ep.isBlank() || ep.equals(cleanTitle, ignoreCase = true) || ep.equals("Xem trực tiếp", ignoreCase = true)) {
            ""
        } else ep
        val remText = if (entry.durationMs > 0L) {
            val remMin = ((entry.durationMs - entry.positionMs).coerceAtLeast(0L) / 60_000L)
            if (remMin > 0L) "Còn ${remMin}p" else "Tiếp tục"
        } else "Tiếp tục"
        listOf(epClean, remText).filter { it.isNotBlank() }.joinToString(" • ")
    }

    AppleTvWideCard(
        title = cleanTitle,
        subtitle = subtitle,
        imageUrl = imageUrl,
        progressFraction = entry.progressFraction,
        onClick = onClick,
        onFocused = onFocused,
        cardWidth = cardWidth,
        modifier = modifier
    )
}

/**
 * Pure Apple TV 2:3 vertical poster card (for 6-column Phim lẻ / Phim bộ grids):
 * 100% pure artwork inside (ZERO badges or text stamped over poster art!),
 * double-ring focus, crisp Title + Subtitle cleanly BELOW!
 */
@Composable
fun PosterMovieCard(
    movie: MovieItem,
    onClick: () -> Unit,
    onFocused: (() -> Unit)? = null,
    cardWidth: Dp = 136.dp,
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
    val subtitle = remember(movie) { buildCleanMovieSubtitle(movie) }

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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(ApplePosterShape)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else UnfocusedBorder,
                    shape = ApplePosterShape
                )
                .background(CinemaBackground)
                .padding(if (focused) 2.5.dp else 0.dp)
                .clip(if (focused) ApplePosterInnerShape else ApplePosterShape)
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
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = movie.title,
            color = if (focused) Color.White else CinemaTextPrimary.copy(alpha = 0.90f),
            fontSize = 12.5.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = if (focused) Color.White.copy(alpha = 0.68f) else CinemaTextMuted,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
