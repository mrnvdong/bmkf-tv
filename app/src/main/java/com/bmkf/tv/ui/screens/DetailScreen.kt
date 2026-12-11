package com.bmkf.tv.ui.screens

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.SourceBadge
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.rememberBackdropRequest
import com.bmkf.tv.ui.components.rememberPosterRequest
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val EPISODE_CHUNK_SIZE = 40
private val PosterShape = RoundedCornerShape(14.dp)
private val MetaPillShape = RoundedCornerShape(6.dp)
private val EpisodeTileShape = RoundedCornerShape(10.dp)

private val DetailBackdropBottomScrim = Brush.verticalGradient(
    0.0f to CinemaBackground.copy(alpha = 0.25f),
    0.45f to CinemaBackground.copy(alpha = 0.65f),
    0.85f to CinemaBackground.copy(alpha = 0.96f),
    1.0f to CinemaBackground
)
private val DetailBackdropLeftScrim = Brush.horizontalGradient(
    0.0f to CinemaBackground.copy(alpha = 0.92f),
    0.55f to CinemaBackground.copy(alpha = 0.55f),
    1.0f to Color.Transparent
)

@OptIn(ExperimentalLayoutApi::class)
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

    val isFav = remember(favorites, movie) { favorites.any { it.uniqueKey == movie.uniqueKey } }
    val savedProgress = remember(history, movie) { history.firstOrNull { it.movie.uniqueKey == movie.uniqueKey } }

    var detail by remember(movie.uniqueKey) { mutableStateOf<MovieDetail?>(null) }
    var isLoading by remember(movie.uniqueKey) { mutableStateOf(true) }
    var errorMessage by remember(movie.uniqueKey) { mutableStateOf<String?>(null) }
    var selectedServerIdx by remember(movie.uniqueKey) { mutableIntStateOf(0) }
    var selectedChunkIdx by remember(movie.uniqueKey) { mutableIntStateOf(0) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()
    val detailListState = rememberLazyListState()
    val watchFocusRequester = remember { FocusRequester() }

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
            delay(60L)
            detailListState.scrollToItem(0, 0)
            delay(180L)
            if (detailListState.firstVisibleItemIndex == 0 && detailListState.firstVisibleItemScrollOffset > 0) {
                detailListState.scrollToItem(0, 0)
            }
        }
    }

    val backdropUrl = (detail?.item?.backdropUrl ?: movie.backdropUrl).ifBlank { movie.posterUrl }
    val backdropRequest = rememberBackdropRequest(backdropUrl)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
    ) {
        // Full-bleed Apple TV cinema backdrop melting smoothly into pure obsidian black
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(410.dp)
        ) {
            AsyncImage(
                model = backdropRequest,
                contentDescription = movie.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(modifier = Modifier.fillMaxSize().background(DetailBackdropLeftScrim))
            Box(modifier = Modifier.fillMaxSize().background(DetailBackdropBottomScrim))
        }

        when {
            isLoading -> LoadingState("Đang tải thông tin từ ${movie.source.displayName}...")
            errorMessage != null -> ErrorRetryState(
                message = errorMessage!!,
                onRetry = { reloadKey++ }
            )
            detail != null -> {
                val d = detail!!
                val servers = d.servers
                val activeServer = servers.getOrNull(selectedServerIdx)
                val episodes = activeServer?.episodes.orEmpty()
                val posterRequest = rememberPosterRequest(d.item.posterUrl.ifBlank { d.item.backdropUrl })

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

                LazyColumn(
                    state = detailListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 28.dp, bottom = 36.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    // Immersive Apple TV Hero Detail Block
                    item(key = "detail_hero") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 44.dp),
                            horizontalArrangement = Arrangement.spacedBy(28.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    SourceBadge(source = d.item.source, compact = false)
                                    if (d.genres.isNotEmpty()) {
                                        Text(
                                            text = d.genres.take(3).joinToString("  •  "),
                                            color = CinemaTextSecondary.copy(alpha = 0.85f),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))

                                Text(
                                    text = d.item.title,
                                    color = Color.White,
                                    fontSize = 33.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 38.sp,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (d.item.originTitle.isNotBlank() && d.item.originTitle != d.item.title) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = d.item.originTitle,
                                        color = CinemaTextMuted,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(12.dp))

                                val metaPieces = remember(d) {
                                    listOfNotNull(
                                        d.item.year.takeIf { it.isNotBlank() },
                                        d.runtime.takeIf { it.isNotBlank() },
                                        d.status.takeIf { it.isNotBlank() },
                                        d.item.quality.takeIf { it.isNotBlank() },
                                        d.item.lang.takeIf { it.isNotBlank() },
                                        d.item.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
                                    )
                                }
                                if (metaPieces.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        metaPieces.forEach { piece ->
                                            Box(
                                                modifier = Modifier
                                                    .clip(MetaPillShape)
                                                    .background(
                                                        if (piece.startsWith("★")) CinemaGold.copy(alpha = 0.2f)
                                                        else Color.White.copy(alpha = 0.12f)
                                                    )
                                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    text = piece,
                                                    color = if (piece.startsWith("★")) CinemaGold else CinemaTextPrimary,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }

                                if (d.description.isNotBlank()) {
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = d.description,
                                        color = CinemaTextSecondary,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (d.directors.isNotEmpty() || d.cast.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    val credits = buildList {
                                        if (d.directors.isNotEmpty()) add("Đạo diễn: ${d.directors.take(2).joinToString(", ")}")
                                        if (d.cast.isNotEmpty()) add("Diễn viên: ${d.cast.take(5).joinToString(", ")}")
                                    }.joinToString("   •   ")
                                    Text(
                                        text = credits,
                                        color = CinemaTextMuted,
                                        fontSize = 12.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(20.dp))

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.onFocusChanged { state ->
                                        if (state.hasFocus) {
                                            scope.launch {
                                                delay(90L)
                                                if (detailListState.firstVisibleItemIndex > 0 || detailListState.firstVisibleItemScrollOffset > 0) {
                                                    detailListState.scrollToItem(0, 0)
                                                }
                                            }
                                        }
                                    }
                                ) {
                                    val watchLabel = when {
                                        savedProgress != null && matchedResumeIdx >= 0 -> "Tiếp tục • ${episodes[matchedResumeIdx].name}"
                                        savedProgress != null -> "Tiếp tục • ${savedProgress.episodeName}"
                                        episodes.isNotEmpty() -> "Xem ngay • ${episodes.first().name}"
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

                                    TvActionButton(
                                        label = "Nguồn khác",
                                        icon = Icons.Rounded.Search,
                                        primary = false,
                                        onClick = { onSearchOtherSources(d.item.title) }
                                    )
                                }
                            }

                            // Crisp framed cinema poster on the right
                            AsyncImage(
                                model = posterRequest,
                                contentDescription = d.item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(172.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(PosterShape)
                                    .background(CinemaSurface)
                                    .border(1.dp, CinemaGlassRim, PosterShape)
                            )
                        }
                    }

                    // Server Selector (edge-to-edge bleed so overflowing pills never clip mid-word at margin)
                    if (servers.isNotEmpty()) {
                        item(key = "detail_servers") {
                            Column {
                                Text(
                                    text = "Server phát (${servers.size})",
                                    color = CinemaTextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 44.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 44.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    itemsIndexed(servers) { idx, srv ->
                                        TvFilterChip(
                                            label = "${srv.serverName} (${srv.episodes.size})",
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

                        if (totalChunks > 1) {
                            item(key = "detail_ep_chunks") {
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

                        item(key = "detail_episodes") {
                            Column(modifier = Modifier.padding(horizontal = 44.dp)) {
                                Text(
                                    text = "Danh sách tập (${episodes.size})",
                                    color = CinemaTextPrimary,
                                    fontSize = 17.sp,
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
        targetValue = if (focused) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "epScale"
    )

    val bg = when {
        focused -> Color.White
        watched -> Color.White.copy(alpha = 0.20f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val textColor = when {
        focused -> CinemaBackground
        watched -> Color.White
        else -> CinemaTextSecondary
    }
    val borderColor = when {
        focused -> Color.White
        watched -> Color.White.copy(alpha = 0.30f)
        else -> Color.White.copy(alpha = 0.10f)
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
            .padding(horizontal = 16.dp, vertical = 10.dp)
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
