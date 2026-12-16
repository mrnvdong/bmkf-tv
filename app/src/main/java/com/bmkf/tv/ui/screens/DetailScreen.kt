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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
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
import com.bmkf.tv.ui.components.AppleGlassButton
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.AppleTvHeroBackdrop
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.HorizontalPillRowFade
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.normalizeEpisodeLabel
import com.bmkf.tv.ui.components.normalizeYearLabel
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay

private fun cleanUserFacingServerName(raw: String): String {
    var s = raw.trim()
    s = s.replace(Regex("""^(?:KKPhim|VSMOV|NguonC|CoBePhim|KhoPhim)\s*(?:HLS)?\s*[•\-:]\s*""", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("""#\s*(?:Hà\s*Nội|Đà\s*Nẵng|Sài\s*Gòn|TP\.?\s*HCM|VIP)\s*""", RegexOption.IGNORE_CASE), "")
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
    val isScrolledDown by remember(detailListState) {
        derivedStateOf { detailListState.firstVisibleItemIndex > 0 || detailListState.firstVisibleItemScrollOffset > 64 }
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
                errorMessage = err.message ?: "Không tải được chi tiết phim."
                isLoading = false
            }
    }

    LaunchedEffect(detail != null) {
        if (detail != null) {
            delay(50L)
            runCatching { watchFocusRequester.requestFocus() }
        }
    }

    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 40.dp)
    val verticalSpec = rememberGentleBringIntoViewSpec(topMargin = 28.dp, bottomMargin = 28.dp)

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        when {
            isLoading -> LoadingState("Đang chuẩn bị danh sách máy chủ tốc độ cao...")
            errorMessage != null -> ErrorRetryState(
                message = errorMessage!!,
                onRetry = { reloadKey++ }
            )
            detail != null -> {
                val d = detail!!
                val servers = d.servers
                val safeServerIdx = selectedServerIdx.coerceIn(0, (servers.size - 1).coerceAtLeast(0))
                val currentServer = servers.getOrNull(safeServerIdx)
                val episodes = currentServer?.episodes.orEmpty()
                val matchedResumeIdx = remember(savedProgress, episodes) {
                    savedProgress?.findMatchingEpisodeIndex(episodes) ?: -1
                }
                val resumeEpIndex = matchedResumeIdx.takeIf { it >= 0 } ?: 0
                val totalChunks = if (episodes.isEmpty()) 0 else (episodes.size + EPISODE_CHUNK_SIZE - 1) / EPISODE_CHUNK_SIZE
                val safeChunkIdx = selectedChunkIdx.coerceIn(0, (totalChunks - 1).coerceAtLeast(0))
                val chunkStart = safeChunkIdx * EPISODE_CHUNK_SIZE
                val chunkEpisodes = if (episodes.isEmpty()) emptyList() else {
                    episodes.subList(chunkStart, (chunkStart + EPISODE_CHUNK_SIZE).coerceAtMost(episodes.size))
                }

                val backdropArt = d.item.backdropUrl.ifBlank { movie.backdropUrl }.ifBlank { d.item.posterUrl.ifBlank { movie.posterUrl } }
                AppleTvHeroBackdrop(
                    imageUrl = backdropArt,
                    fallbackTint = Color(0xFF1A1F33),
                    dimmed = isScrolledDown
                )

                CompositionLocalProvider(LocalBringIntoViewSpec provides verticalSpec) {
                    LazyColumn(
                        state = detailListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 42.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item(key = "detail_hero_stage") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .padding(start = 40.dp, end = 24.dp)
                            ) {
                                if (d.genres.isNotEmpty()) {
                                    Text(
                                        text = d.genres.take(3).joinToString("  •  "),
                                        color = CinemaTextSecondary.copy(alpha = 0.80f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(5.dp))
                                }

                                Text(
                                    text = prettifyCardTitle(d.item.title.ifBlank { movie.title }),
                                    color = Color.White,
                                    fontSize = 30.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.5).sp,
                                    maxLines = 2,
                                    lineHeight = 35.sp,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (d.item.originTitle.isNotBlank() && !d.item.originTitle.equals(d.item.title, true)) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = d.item.originTitle,
                                        color = CinemaTextSecondary,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(8.dp))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AppleTvFormatBadge(
                                        text = if (d.item.quality.contains("4K", true)) "4K" else "HD"
                                    )
                                    AppleTvFormatBadge(text = "CC")
                                    if (d.item.rating.isNotBlank() && d.item.rating != "0" && d.item.rating != "0.0") {
                                        Text(
                                            text = "★ ${d.item.rating}",
                                            color = CinemaGold,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                    val metaLine = remember(d) {
                                        listOfNotNull(
                                            normalizeYearLabel(d.item.year).takeIf { it.isNotBlank() },
                                            d.runtime.takeIf { it.isNotBlank() },
                                            d.status.takeIf { it.isNotBlank() }?.let(::normalizeEpisodeLabel),
                                            d.genres.take(3).joinToString(", ").takeIf { it.isNotBlank() }
                                        ).joinToString("  ·  ")
                                    }
                                    if (metaLine.isNotBlank()) {
                                        Text(
                                            text = metaLine,
                                            color = CinemaTextPrimary.copy(alpha = 0.88f),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                if (d.description.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = d.description,
                                        color = CinemaTextSecondary,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                val cleanDirectors = remember(d.directors) {
                                    d.directors.filter { it.isNotBlank() && !it.contains("Đang cập nhật", true) && !it.equals("N/A", true) }
                                }
                                val cleanCast = remember(d.cast) {
                                    d.cast.filter { it.isNotBlank() && !it.contains("Đang cập nhật", true) && !it.equals("N/A", true) }
                                }
                                if (cleanDirectors.isNotEmpty() || cleanCast.isNotEmpty()) {
                                    Spacer(Modifier.height(5.dp))
                                    val credits = buildList {
                                        if (cleanDirectors.isNotEmpty()) add("Đạo diễn: ${cleanDirectors.take(2).joinToString(", ")}")
                                        if (cleanCast.isNotEmpty()) add("Diễn viên: ${cleanCast.take(4).joinToString(", ")}")
                                    }.joinToString("  ·  ")
                                    Text(
                                        text = credits,
                                        color = CinemaTextMuted,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(14.dp))

                                val watchLabel = when {
                                    savedProgress != null && matchedResumeIdx >= 0 ->
                                        "Tiếp tục · ${normalizeEpisodeLabel(episodes[matchedResumeIdx].name)}"
                                    savedProgress != null ->
                                        "Tiếp tục · ${normalizeEpisodeLabel(savedProgress.episodeName)}"
                                    episodes.size > 1 ->
                                        "Phát ngay · ${normalizeEpisodeLabel(episodes.first().name)}"
                                    episodes.isNotEmpty() -> "Phát ngay"
                                    else -> "Tìm nguồn khác"
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppleGlassButton(
                                        text = watchLabel,
                                        icon = Icons.Rounded.PlayArrow,
                                        emphasized = true,
                                        modifier = Modifier.focusRequester(watchFocusRequester),
                                        onClick = {
                                            if (servers.isNotEmpty() && episodes.isNotEmpty()) {
                                                val resumeMs = if (savedProgress != null && matchedResumeIdx >= 0) {
                                                    savedProgress.positionMs
                                                } else 0L
                                                onPlay(
                                                    PlayerLaunchPayload(
                                                        movie = d.item,
                                                        servers = servers,
                                                        initialServerIndex = safeServerIdx,
                                                        initialEpisodeIndex = resumeEpIndex,
                                                        resumePositionMs = resumeMs,
                                                        imdbId = d.imdbId
                                                    )
                                                )
                                            } else {
                                                onSearchOtherSources(prettifyCardTitle(d.item.title.ifBlank { movie.title }))
                                            }
                                        }
                                    )

                                    AppleGlassButton(
                                        text = if (isFav) "Đã lưu" else "Danh sách",
                                        icon = if (isFav) Icons.Rounded.Check else Icons.Rounded.Add,
                                        onClick = { repository.storage.toggleFavorite(d.item) }
                                    )

                                    AppleGlassButton(
                                        text = "Nguồn khác",
                                        icon = Icons.Rounded.Search,
                                        onClick = { onSearchOtherSources(prettifyCardTitle(d.item.title.ifBlank { movie.title })) }
                                    )

                                    AppleGlassButton(
                                        text = "Đóng",
                                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                        onClick = onBack
                                    )
                                }
                            }
                        }

                        // 2. Speed-Sorted Audio / Quality Server Selector (with live Note 8 Mbps badges!)
                        if (servers.size > 1) {
                            item(key = "detail_servers") {
                                Column {
                                    Text(
                                        text = "Máy chủ & Chất lượng (đã xếp ưu tiên tốc độ cao nhất)",
                                        color = CinemaTextSecondary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 40.dp)
                                    )
                                    Spacer(Modifier.height(8.dp))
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
                                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                                        val serverRowState = rememberLazyListState()
                                        HorizontalPillRowFade(canFadeRight = serverRowState.canScrollForward) {
                                            LazyRow(
                                                state = serverRowState,
                                                modifier = Modifier.fillMaxWidth(),
                                                contentPadding = PaddingValues(start = 40.dp, end = 52.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsIndexed(servers, key = { idx, s -> "srv_${idx}_${s.serverName}" }) { idx, srv ->
                                                    TvFilterChip(
                                                        label = cleanServerLabels[idx],
                                                        selected = idx == safeServerIdx,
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

                        // 3. Episode Selector
                        if (episodes.size > 1) {
                            if (totalChunks > 1) {
                                item(key = "detail_ep_chunks") {
                                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                                        LazyRow(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentPadding = PaddingValues(horizontal = 40.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            items(totalChunks, key = { "chunk_$it" }) { chunkIdx ->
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

                            item(key = "detail_episodes_grid") {
                                Column(modifier = Modifier.padding(horizontal = 40.dp)) {
                                    Text(
                                        text = "Danh sách tập (${episodes.size} tập)",
                                        color = CinemaTextSecondary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        chunkEpisodes.forEachIndexed { localIdx, ep ->
                                            val globalIdx = chunkStart + localIdx
                                            val isResumeTarget = globalIdx == matchedResumeIdx
                                            EpisodePillTile(
                                                label = normalizeEpisodeLabel(ep.name),
                                                active = isResumeTarget,
                                                onClick = {
                                                    val resumeMs = if (isResumeTarget && savedProgress != null) {
                                                        savedProgress.positionMs
                                                    } else 0L
                                                    onPlay(
                                                        PlayerLaunchPayload(
                                                            movie = d.item,
                                                            servers = servers,
                                                            initialServerIndex = safeServerIdx,
                                                            initialEpisodeIndex = globalIdx,
                                                            resumePositionMs = resumeMs,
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
}

@Composable
private fun EpisodePillTile(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "epScale"
    )

    val bg = when {
        focused -> Color.White
        active -> CinemaGlassActive
        else -> CinemaGlassPill
    }
    val textColor = when {
        focused -> CinemaBackground
        active -> Color.White
        else -> CinemaTextSecondary
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(EpisodeTileShape)
            .background(bg)
            .then(
                when {
                    focused -> Modifier.border(1.5.dp, Color.White, EpisodeTileShape)
                    active -> Modifier.border(1.25.dp, CinemaActiveRim, EpisodeTileShape)
                    else -> Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 15.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.5.sp,
            fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
