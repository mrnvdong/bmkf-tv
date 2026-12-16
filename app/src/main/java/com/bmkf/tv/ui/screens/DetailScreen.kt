package com.bmkf.tv.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.FullBleedAppleBackdrop
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay

private fun cleanUserFacingServerName(raw: String): String {
    var s = raw.trim()
    s = s.replace(Regex("""^(?:KKPhim|VSMOV|NguonC|CoBePhim|KhoPhim)\s*(?:HLS)?\s*[•\-:]\s*""", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("""\s*\((?:KK|VS|NC|OP|CB|KP|SB|Vietsub\s*KK)\)\s*""", RegexOption.IGNORE_CASE), " ")
    s = s.replace(Regex("""ShowBox\s+4K""", RegexOption.IGNORE_CASE), "Quốc tế 4K")
    s = s.replace(Regex("""ShowBox\s+1080P""", RegexOption.IGNORE_CASE), "Quốc tế 1080p")
    s = s.replace("1080P", "1080p")
    s = s.replace(Regex("""\s+"""), " ").trim(' ', '•', '-')
    return s.ifBlank { "Mặc định" }
}

private const val EPISODE_CHUNK_SIZE = 40
private val EpisodeTileShape = RoundedCornerShape(10.dp)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    movie: MovieItem,
    repository: MovieRepository,
    onBack: () -> Unit,
    onPlay: (PlayerLaunchPayload) -> Unit,
    onSearchOtherSources: (String) -> Unit
) {
    val favorites by repository.storage.favorites.collectAsState()
    val history by repository.storage.history.collectAsState()
    val speedSnap by MovieSpeedRegistry.snapshot.collectAsState()

    val isFav = remember(favorites, movie) { favorites.any { it.uniqueKey == movie.uniqueKey } }
    val savedProgress = remember(history, movie) { history.firstOrNull { it.movie.uniqueKey == movie.uniqueKey } }

    var detail by remember(movie.uniqueKey) { mutableStateOf<MovieDetail?>(null) }
    var isLoading by remember(movie.uniqueKey) { mutableStateOf(true) }
    var errorMessage by remember(movie.uniqueKey) { mutableStateOf<String?>(null) }
    var selectedServerIdx by remember(movie.uniqueKey) { mutableIntStateOf(0) }
    var selectedChunkIdx by remember(movie.uniqueKey) { mutableIntStateOf(0) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val detailListState = rememberLazyListState()
    val watchFocusRequester = remember { FocusRequester() }
    val isScrolledDown by remember {
        derivedStateOf { detailListState.firstVisibleItemIndex > 0 || detailListState.firstVisibleItemScrollOffset > 90 }
    }

    LaunchedEffect(movie.uniqueKey, reloadKey) {
        isLoading = true
        errorMessage = null
        runCatching { repository.getMovieDetail(movie) }
            .onSuccess { d ->
                detail = d
                val exactSrvIdx = savedProgress?.let { prog ->
                    d.servers.indexOfFirst { s -> s.episodes.any { it.id == prog.episodeId } }
                }?.takeIf { it >= 0 }
                val savedServerIdx = exactSrvIdx ?: savedProgress?.let { prog ->
                    d.servers.indexOfFirst { s -> prog.findMatchingEpisodeIndex(s.episodes) >= 0 }
                }?.takeIf { it >= 0 } ?: 0
                selectedServerIdx = savedServerIdx
                val savedEpIdx = savedProgress?.let { prog ->
                    d.servers.getOrNull(savedServerIdx)?.episodes?.let { prog.findMatchingEpisodeIndex(it) }
                }?.takeIf { it >= 0 } ?: 0
                selectedChunkIdx = savedEpIdx / EPISODE_CHUNK_SIZE
                isLoading = false
            }
            .onFailure { err ->
                errorMessage = "Không tải được chi tiết phim: ${err.message.orEmpty()}"
                isLoading = false
            }
    }

    LaunchedEffect(detail) {
        if (detail != null) {
            delay(60L)
            runCatching { watchFocusRequester.requestFocus() }
        }
    }

    val backdropUrl = (detail?.item?.backdropUrl ?: movie.backdropUrl).ifBlank { movie.posterUrl }
    val gentleSpec = rememberGentleBringIntoViewSpec(topMargin = 24.dp, bottomMargin = 32.dp)
    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 44.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
    ) {
        // 100% Full-Screen Edge-to-Edge 16:9 Apple TV Backdrop (ZERO cropped heads, ZERO poster box slap!)
        FullBleedAppleBackdrop(
            imageUrl = backdropUrl,
            contentDescription = movie.title,
            darkenForContent = isScrolledDown
        )

        when {
            isLoading -> LoadingState("Đang tải thông tin phim...")
            errorMessage != null -> ErrorRetryState(
                message = errorMessage!!,
                onRetry = { reloadKey++ }
            )
            detail != null -> {
                val d = detail!!
                val servers = d.servers
                val activeServer = servers.getOrNull(selectedServerIdx)
                val episodes = activeServer?.episodes.orEmpty()

                val matchedResumeIdx = remember(savedProgress, episodes) {
                    savedProgress?.findMatchingEpisodeIndex(episodes) ?: -1
                }
                val resumeEpIndex = if (matchedResumeIdx >= 0) matchedResumeIdx else 0

                val totalChunks = ((episodes.size + EPISODE_CHUNK_SIZE - 1) / EPISODE_CHUNK_SIZE).coerceAtLeast(1)
                val safeChunkIdx = selectedChunkIdx.coerceIn(0, totalChunks - 1)
                val chunkStart = safeChunkIdx * EPISODE_CHUNK_SIZE
                val chunkEnd = (chunkStart + EPISODE_CHUNK_SIZE).coerceAtMost(episodes.size)
                val visibleEpisodes = remember(episodes, chunkStart, chunkEnd) {
                    if (episodes.isEmpty()) emptyList() else episodes.subList(chunkStart, chunkEnd)
                }

                CompositionLocalProvider(LocalBringIntoViewSpec provides gentleSpec) {
                    LazyColumn(
                        state = detailListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 128.dp, bottom = 44.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        // 1. Clean Apple TV Editorial Hero Block floating cleanly over lower-left of full-bleed backdrop
                        item(key = "detail_hero") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.58f)
                                    .padding(start = 44.dp, end = 16.dp)
                            ) {
                                if (d.genres.isNotEmpty()) {
                                    Text(
                                        text = d.genres.take(3).joinToString("  •  "),
                                        color = CinemaTextSecondary.copy(alpha = 0.78f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(6.dp))
                                }

                                Text(
                                    text = d.item.title,
                                    color = Color.White,
                                    fontSize = 33.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 38.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (d.item.originTitle.isNotBlank() && d.item.originTitle != d.item.title) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = d.item.originTitle,
                                        color = CinemaTextSecondary.copy(alpha = 0.72f),
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(10.dp))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (d.item.rating.isNotBlank()) {
                                        Text(
                                            text = "★ ${d.item.rating}",
                                            color = CinemaGold,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    val metaLine = remember(d) {
                                        listOfNotNull(
                                            d.item.year.takeIf { it.isNotBlank() },
                                            d.runtime.takeIf { it.isNotBlank() },
                                            d.status.takeIf { it.isNotBlank() }
                                                ?.replace(Regex("""Hoàn\s+Tất""", RegexOption.IGNORE_CASE), "Hoàn tất"),
                                            d.item.quality.takeIf { it.isNotBlank() },
                                            d.item.lang.takeIf { it.isNotBlank() }
                                        ).joinToString("  •  ")
                                    }
                                    if (metaLine.isNotBlank()) {
                                        Text(
                                            text = if (d.item.rating.isNotBlank()) "•  $metaLine" else metaLine,
                                            color = CinemaTextPrimary.copy(alpha = 0.88f),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (d.description.isNotBlank()) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = d.description,
                                        color = CinemaTextSecondary,
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (d.directors.isNotEmpty() || d.cast.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    val credits = buildList {
                                        if (d.directors.isNotEmpty()) add("Đạo diễn: ${d.directors.take(2).joinToString(", ")}")
                                        if (d.cast.isNotEmpty()) add("Diễn viên: ${d.cast.take(4).joinToString(", ")}")
                                    }.joinToString("  •  ")
                                    Text(
                                        text = credits,
                                        color = CinemaTextMuted,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(18.dp))

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val watchLabel = when {
                                        savedProgress != null && matchedResumeIdx >= 0 -> "Tiếp tục • ${episodes[matchedResumeIdx].name}"
                                        savedProgress != null -> "Tiếp tục • ${savedProgress.episodeName}"
                                        episodes.size > 1 -> "Phát ngay • ${episodes.first().name}"
                                        episodes.isNotEmpty() -> "Phát ngay"
                                        else -> "Chưa có tập"
                                    }

                                    TvActionButton(
                                        label = watchLabel,
                                        icon = Icons.Rounded.PlayArrow,
                                        primary = true,
                                        modifier = Modifier.focusRequester(watchFocusRequester),
                                        onClick = {
                                            if (servers.isNotEmpty()) {
                                                val resumeMs = if (savedProgress != null && matchedResumeIdx >= 0) {
                                                    savedProgress.positionMs
                                                } else {
                                                    0L
                                                }
                                                onPlay(
                                                    PlayerLaunchPayload(
                                                        movie = d.item,
                                                        servers = servers,
                                                        initialServerIndex = selectedServerIdx,
                                                        initialEpisodeIndex = resumeEpIndex,
                                                        resumePositionMs = resumeMs,
                                                        imdbId = d.imdbId
                                                    )
                                                )
                                            }
                                        }
                                    )

                                    TvActionButton(
                                        label = if (isFav) "Đã lưu" else "Danh sách",
                                        icon = if (isFav) Icons.Rounded.Check else Icons.Rounded.Add,
                                        primary = false,
                                        onClick = { repository.storage.toggleFavorite(d.item) }
                                    )
                                }
                            }
                        }

                        // 2. Episodes FIRST
                        if (episodes.size > 1) {
                            if (totalChunks > 1) {
                                item(key = "detail_ep_chunks") {
                                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                                        LazyRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentPadding = PaddingValues(horizontal = 44.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            items(totalChunks) { chunkIdx ->
                                                val startNum = chunkIdx * EPISODE_CHUNK_SIZE + 1
                                                val endNum = ((chunkIdx + 1) * EPISODE_CHUNK_SIZE).coerceAtMost(episodes.size)
                                                TvFilterChip(
                                                    label = "Tập $startNum – $endNum",
                                                    selected = chunkIdx == safeChunkIdx,
                                                    onClick = { selectedChunkIdx = chunkIdx }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item(key = "detail_episodes") {
                                Column(modifier = Modifier.padding(horizontal = 44.dp)) {
                                    Text(
                                        text = "Danh sách tập (${episodes.size})",
                                        color = CinemaTextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        visibleEpisodes.forEachIndexed { localIdx, ep ->
                                            val globalIdx = chunkStart + localIdx
                                            val isLastWatched = matchedResumeIdx == globalIdx
                                            EpisodeTile(
                                                label = ep.name,
                                                watched = isLastWatched,
                                                onClick = {
                                                    onPlay(
                                                        PlayerLaunchPayload(
                                                            movie = d.item,
                                                            servers = servers,
                                                            initialServerIndex = selectedServerIdx,
                                                            initialEpisodeIndex = globalIdx,
                                                            resumePositionMs = if (isLastWatched) savedProgress?.positionMs ?: 0L else 0L,
                                                            imdbId = d.imdbId
                                                        )
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Clean user-facing Audio / Quality selector (zero scraper tags!)
                        if (servers.size > 1) {
                            item(key = "detail_servers") {
                                Column {
                                    Text(
                                        text = "Âm thanh & Chất lượng",
                                        color = CinemaTextSecondary.copy(alpha = 0.78f),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 44.dp)
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                                        val cleanServerLabels = remember(servers, speedSnap) {
                                            val rawCleaned = servers.map { cleanUserFacingServerName(it.serverName) }
                                            val totals = rawCleaned.groupingBy { it.lowercase() }.eachCount()
                                            val seenCounts = HashMap<String, Int>()
                                            rawCleaned.mapIndexed { idx, base ->
                                                val key = base.lowercase()
                                                val srv = servers[idx]
                                                val inferredSrc = MovieSpeedRegistry.inferSourceFromServer(srv, d.item.source)
                                                val mbpsBadge = MovieSpeedRegistry.measuredMbpsLabel(inferredSrc)?.let { " · $it" }.orEmpty()
                                                val epSuffix = if (episodes.size > 1) " (${srv.episodes.size})" else ""
                                                if ((totals[key] ?: 0) > 1) {
                                                    val n = (seenCounts[key] ?: 0) + 1
                                                    seenCounts[key] = n
                                                    "$base #$n$epSuffix$mbpsBadge"
                                                } else {
                                                    "$base$epSuffix$mbpsBadge"
                                                }
                                            }
                                        }
                                        LazyRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentPadding = PaddingValues(horizontal = 44.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            itemsIndexed(servers) { idx, srv ->
                                                TvFilterChip(
                                                    label = cleanServerLabels[idx],
                                                    selected = idx == selectedServerIdx,
                                                    onClick = {
                                                        selectedServerIdx = idx
                                                        val targetMatched = savedProgress?.findMatchingEpisodeIndex(srv.episodes) ?: -1
                                                        selectedChunkIdx = if (targetMatched >= 0) targetMatched / EPISODE_CHUNK_SIZE else 0
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeTile(
    label: String,
    watched: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "epScale"
    )

    val bg = when {
        focused -> Color.White
        watched -> Color.White.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val textColor = when {
        focused -> CinemaBackground
        watched -> Color.White
        else -> CinemaTextSecondary
    }
    val borderColor = when {
        focused -> Color.White
        watched -> Color.White.copy(alpha = 0.30f)
        else -> Color.White.copy(alpha = 0.12f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(EpisodeTileShape)
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, borderColor, EpisodeTileShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 15.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = if (focused || watched) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
