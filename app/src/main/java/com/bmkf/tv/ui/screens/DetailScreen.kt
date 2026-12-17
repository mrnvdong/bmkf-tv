package com.bmkf.tv.ui.screens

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
import com.bmkf.tv.ui.components.normalizeLanguageLabel
import com.bmkf.tv.ui.components.normalizeYearLabel
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.components.tvFocusScale
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.TvTypography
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

private fun formatCompactEpisodeGridLabel(raw: String, fallbackNum: Int): String {
    val clean = raw.trim()
    val pureNum = Regex("""^(?:Tập|Tap|Ep\.?|Episode)?\s*0*(\d{1,4})$""", RegexOption.IGNORE_CASE)
        .find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
    return if (pureNum != null) {
        "Tập ${pureNum.toString().padStart(2, '0')}"
    } else {
        normalizeEpisodeLabel(clean).ifBlank { "Tập ${fallbackNum.toString().padStart(2, '0')}" }
    }
}

private const val EPISODE_GRID_COLS = 8
private const val EPISODE_CHUNK_SIZE = 48
private val EpisodeTileShape = RoundedCornerShape(10.dp)

@OptIn(ExperimentalFoundationApi::class)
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
    val settings by repository.storage.settings.collectAsState()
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

                val backdropArt = d.item.backdropUrl
                    .ifBlank { movie.backdropUrl }
                    .ifBlank { d.item.posterUrl.ifBlank { movie.posterUrl } }

                AppleTvHeroBackdrop(
                    imageUrl = backdropArt,
                    fallbackTint = Color(0xFF1A1F33),
                    dimmed = isScrolledDown,
                    stageHeight = 330.dp
                )

                CompositionLocalProvider(LocalBringIntoViewSpec provides verticalSpec) {
                    LazyColumn(
                        state = detailListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 38.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item(key = "detail_hero_stage", contentType = "hero") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .padding(start = 40.dp, end = 24.dp)
                            ) {
                                val eyebrow = remember(d.genres, d.countries) {
                                    (d.countries.take(1) + d.genres.take(3))
                                        .filter { it.isNotBlank() }
                                        .distinct()
                                        .joinToString("  •  ")
                                }
                                if (eyebrow.isNotBlank()) {
                                    Text(
                                        text = eyebrow,
                                        color = CinemaTextSecondary.copy(alpha = 0.84f),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(5.dp))
                                }

                                Text(
                                    text = prettifyCardTitle(d.item.title.ifBlank { movie.title }),
                                    color = Color.White,
                                    fontSize = TvTypography.HeroTitle,
                                    lineHeight = TvTypography.HeroTitleLineHeight,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.5).sp,
                                    maxLines = 2,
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

                                val cleanLang = remember(d.item.lang, movie.lang) {
                                    normalizeLanguageLabel(d.item.lang.ifBlank { movie.lang })
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AppleTvFormatBadge(
                                        text = if (d.item.quality.contains("4K", true)) "4K" else "HD"
                                    )
                                    if (cleanLang.isNotBlank()) {
                                        AppleTvFormatBadge(text = cleanLang)
                                    }
                                    if (settings.aiAutoTranslateSubtitles) {
                                        AppleTvFormatBadge(text = "AI SUB")
                                    }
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
                                            if (servers.size > 1) "${servers.size} máy chủ" else null
                                        ).joinToString("  ·  ")
                                    }
                                    if (metaLine.isNotBlank()) {
                                        Text(
                                            text = metaLine,
                                            color = CinemaTextPrimary.copy(alpha = 0.90f),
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
                                        lineHeight = 18.5.sp,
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
                                    Spacer(Modifier.height(6.dp))
                                    val credits = buildList {
                                        if (cleanDirectors.isNotEmpty()) add("Đạo diễn: ${cleanDirectors.take(2).joinToString(", ")}")
                                        if (cleanCast.isNotEmpty()) add("Diễn viên: ${cleanCast.take(5).joinToString(", ")}")
                                    }.joinToString("  ·  ")
                                    Text(
                                        text = credits,
                                        color = CinemaTextMuted,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp,
                                        maxLines = 2,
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
                                }
                            }
                        }

                        if (servers.size > 1) {
                            item(key = "detail_servers", contentType = "servers") {
                                Column {
                                    Text(
                                        text = "Máy chủ & Âm thanh (đã xếp ưu tiên tốc độ cao nhất)",
                                        color = CinemaTextSecondary,
                                        fontSize = 14.sp,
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

                        if (episodes.size > 1) {
                            item(key = "detail_ep_header", contentType = "ep_header") {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 40.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Danh sách tập (${episodes.size} tập)",
                                            color = CinemaTextPrimary,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (matchedResumeIdx >= 0) {
                                            Text(
                                                text = "● Đang xem dở: ${normalizeEpisodeLabel(episodes[matchedResumeIdx].name)}",
                                                color = CinemaLiveGreen,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    if (totalChunks > 1) {
                                        Spacer(Modifier.height(8.dp))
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
                            }

                            val epRows = chunkEpisodes.chunked(EPISODE_GRID_COLS)
                            itemsIndexed(
                                items = epRows,
                                key = { rIdx, _ -> "ep_row_${safeServerIdx}_${safeChunkIdx}_$rIdx" },
                                contentType = { _, _ -> "ep_grid_row_8col" }
                            ) { rIdx, rowItems ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 40.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowItems.forEachIndexed { colIdx, ep ->
                                        val globalIdx = chunkStart + rIdx * EPISODE_GRID_COLS + colIdx
                                        val isResumeTarget = globalIdx == matchedResumeIdx
                                        val isWatchedBeforeResume = matchedResumeIdx > 0 && globalIdx < matchedResumeIdx
                                        EpisodeGridTile(
                                            label = formatCompactEpisodeGridLabel(ep.name, globalIdx + 1),
                                            active = isResumeTarget,
                                            watched = isWatchedBeforeResume,
                                            modifier = Modifier.weight(1f),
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
                                    val emptySlots = EPISODE_GRID_COLS - rowItems.size
                                    repeat(emptySlots) {
                                        Spacer(modifier = Modifier.weight(1f))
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
private fun EpisodeGridTile(
    label: String,
    active: Boolean,
    watched: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val bg = when {
        focused -> Color.White
        active -> CinemaGlassActive
        else -> CinemaGlassPill
    }
    val textColor = when {
        focused -> CinemaBackground
        active -> Color.White
        watched -> CinemaTextMuted
        else -> CinemaTextPrimary.copy(alpha = 0.92f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(38.dp)
            .tvFocusScale(focused = focused, focusedScale = 1.045f, durationMillis = 85)
            .clip(EpisodeTileShape)
            .background(bg)
            .border(
                width = when {
                    focused -> 2.dp
                    active -> 1.25.dp
                    else -> 0.75.dp
                },
                color = when {
                    focused -> Color.White
                    active -> CinemaActiveRim
                    else -> CinemaBorderSubtle
                },
                shape = EpisodeTileShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 6.dp)
    ) {
        Text(
            text = if (active && !focused) "● $label" else label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
