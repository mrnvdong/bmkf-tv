package com.bmkf.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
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
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceElevated
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

private val CardShape = RoundedCornerShape(12.dp)
private val ProgressRailShape = RoundedCornerShape(50)
private val BadgeShape = RoundedCornerShape(4.dp)

internal fun stripDecorativeEmojis(raw: String): String {
    val sb = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
        val cp = Character.codePointAt(raw, i)
        val count = Character.charCount(cp)
        val isEmoji = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp == 0xFE0F || cp == 0x200D
        if (!isEmoji) {
            sb.appendCodePoint(cp)
        }
        i += count
    }
    return sb.toString()
}

internal fun prettifyCardTitle(raw: String): String {
    val cleaned = stripDecorativeEmojis(raw.trim())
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

internal fun normalizeYearLabel(raw: String): String {
    val clean = raw.trim().trimEnd('-', '–', '—', ' ')
    val fourDigit = Regex("""\b(19|20)\d{2}\b""").find(clean)?.value
    return fourDigit ?: if (clean.length == 4 && clean.all { it.isDigit() }) clean else ""
}

internal fun buildCleanMovieSubtitle(movie: MovieItem): String {
    val epRaw = movie.episodeCurrent.trim()
    val isSingle = movie.mediaType == MediaType.MOVIE ||
        epRaw.equals("Full", ignoreCase = true) ||
        epRaw.equals("HD", ignoreCase = true) ||
        epRaw.equals("FHD", ignoreCase = true) ||
        epRaw.equals("SD", ignoreCase = true) ||
        epRaw.equals("CAM", ignoreCase = true) ||
        Regex("""^hoàn\s*tất\s*\(?1\s*/\s*1\)?$""", RegexOption.IGNORE_CASE).matches(epRaw)

    val cleanYear = normalizeYearLabel(movie.year)

    return buildList {
        if (!isSingle && epRaw.isNotBlank()) {
            add(normalizeEpisodeLabel(epRaw))
        }
        if (cleanYear.isNotBlank()) {
            add(cleanYear)
        }
        if (movie.quality.contains("4K", ignoreCase = true)) {
            add("4K")
        } else if (movie.rating.isNotBlank() && movie.rating != "0" && movie.rating != "0.0") {
            add("★ ${movie.rating}")
        } else if (movie.lang.isNotBlank()) {
            add(
                when {
                    movie.lang.contains("Thuyết", true) -> "Thuyết minh"
                    movie.lang.contains("Lồng", true) -> "Lồng tiếng"
                    else -> "Vietsub"
                }
            )
        }
    }.distinct().take(2).joinToString(" · ")
}

private fun isSquareLogoUrl(url: String): Boolean =
    url.contains("imgts.", ignoreCase = true) ||
        url.contains("static.sportsfeed.pro", ignoreCase = true) ||
        url.contains("img.thesports.com", ignoreCase = true) ||
        url.contains("img.cltvap.cc", ignoreCase = true) ||
        url.contains("vnres.co", ignoreCase = true) ||
        url.contains("apiv3.apifootball.com/badges", ignoreCase = true)

/**
 * 60fps Apple TV+ 16:9 Feature Card:
 * - Single `AsyncImage` node (zero portrait-flip remount thrash!).
 * - Pure Draw-phase scale (`graphicsLayer { scaleState.value }`) -> zero recomposition per frame!
 * - Clean 2-line typography strictly BELOW the 16:9 artwork tile.
 */
@Composable
fun WideFeatureCard(
    movie: MovieItem,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = 196.dp,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 90),
        label = "wideCardScale"
    )

    val imageUrl = movie.backdropUrl.ifBlank { movie.posterUrl }
    val request = rememberThumbRequest(imageUrl)
    val squareCrest = remember(imageUrl) { isSquareLogoUrl(imageUrl) }
    val cleanTitle = remember(movie.title) { prettifyCardTitle(movie.title) }
    val subtitle = remember(movie) { buildCleanMovieSubtitle(movie) }
    val is4k = remember(movie.quality) { movie.quality.contains("4K", ignoreCase = true) }
    val isLive = remember(movie.quality, movie.episodeCurrent) {
        movie.quality.contains("LIVE", true) || movie.episodeCurrent.contains("LIVE", true)
    }

    var imageLoaded by remember(imageUrl) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(CardShape)
                .background(if (focused) CinemaSurfaceElevated else CinemaSurface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else CinemaBorderSubtle,
                    shape = CardShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (!imageLoaded) {
                Text(
                    text = cleanTitle,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
            if (imageUrl.isNotBlank()) {
                AsyncImage(
                    model = request,
                    contentDescription = cleanTitle,
                    contentScale = if (squareCrest) ContentScale.Fit else ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    onSuccess = { imageLoaded = true },
                    onError = { imageLoaded = false },
                    modifier = if (squareCrest) {
                        Modifier.fillMaxSize().padding(18.dp)
                    } else {
                        Modifier.fillMaxSize()
                    }
                )
            }

            if (isLive || is4k) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(BadgeShape)
                        .background(if (isLive) CinemaLiveRed else Color(0xCC07080C))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (isLive) "LIVE" else "4K",
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = cleanTitle,
            color = if (focused) Color.White else CinemaTextPrimary,
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = if (focused) CinemaTextSecondary else CinemaTextMuted,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ContinueWatchingCard(
    entry: WatchHistoryEntry,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = 196.dp,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 90),
        label = "cwCardScale"
    )

    val movie = entry.movie
    val imageUrl = movie.backdropUrl.ifBlank { movie.posterUrl }
    val request = rememberThumbRequest(imageUrl)
    val cleanTitle = remember(movie.title) { prettifyCardTitle(movie.title) }
    val epSub = remember(entry.episodeName, entry.positionMs, entry.durationMs) {
        val ep = normalizeEpisodeLabel(entry.episodeName).takeIf {
            !it.equals("Full", true) && !it.equals("HD", true)
        }
        val remainMin = if (entry.durationMs > entry.positionMs && entry.durationMs > 60_000L) {
            "Còn ${((entry.durationMs - entry.positionMs) / 60_000L).coerceAtLeast(1)} phút"
        } else null
        listOfNotNull(ep, remainMin).joinToString(" · ").ifBlank { "Tiếp tục xem" }
    }
    var imageLoaded by remember(imageUrl) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(CardShape)
                .background(if (focused) CinemaSurfaceElevated else CinemaSurface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else CinemaBorderSubtle,
                    shape = CardShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (!imageLoaded) {
                Text(
                    text = cleanTitle,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
            if (imageUrl.isNotBlank()) {
                AsyncImage(
                    model = request,
                    contentDescription = cleanTitle,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    onSuccess = { imageLoaded = true },
                    onError = { imageLoaded = false },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Slim pure-white Apple TV progress rail
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp)
                    .height(3.5.dp)
                    .clip(ProgressRailShape)
                    .background(Color.White.copy(alpha = 0.28f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(entry.progressFraction.coerceIn(0.06f, 1f))
                        .fillMaxHeight()
                        .background(Color.White)
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = cleanTitle,
            color = if (focused) Color.White else CinemaTextPrimary,
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = epSub,
            color = if (focused) CinemaTextSecondary else CinemaTextMuted,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PosterMovieCard(
    movie: MovieItem,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = 148.dp,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    WideFeatureCard(
        movie = movie,
        modifier = modifier,
        cardWidth = cardWidth,
        onFocused = onFocused,
        onClick = onClick
    )
}
