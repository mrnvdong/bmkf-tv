package com.bmkf.tv.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.HomeSkeletonLoading
import com.bmkf.tv.ui.components.NetflixHomeBillboard
import com.bmkf.tv.ui.components.PosterMovieCard
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    repository: MovieRepository,
    leftRailFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit
) {
    val rawHistory by repository.storage.history.collectAsState()
    val settings by repository.storage.settings.collectAsState()

    // Keep Continue Watching focused on real VOD movies/series (never stale live sport channels with 0 duration)
    val vodHistory = remember(rawHistory) {
        rawHistory.filter { it.movie.source != SourceId.SPORT_TV || it.durationMs > 0L }
    }

    val cachedInitial = remember { repository.getCachedHomeIfValid().orEmpty() }
    var sections by remember { mutableStateOf(cachedInitial) }
    var isLoading by remember { mutableStateOf(cachedInitial.isEmpty()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val listState = rememberLazyListState()
    var initialFocused by remember { mutableStateOf(false) }

    LaunchedEffect(
        reloadKey,
        settings.enabledSources,
        settings.kkPhimBaseUrl,
        settings.vsMovBaseUrl,
        settings.coBeApiBaseUrl,
        settings.coBeWebBaseUrl,
        settings.k20ManifestUrl,
        settings.showBoxManifestUrl,
        settings.khoPhimApiBaseUrl,
        settings.khoPhimApiKey,
        settings.khoPhimWebBaseUrl,
        settings.sportTvUrl,
        settings.highFlySportUrl,
        settings.xoiLacUrl,
        settings.gaVangUrl,
        settings.xoiCheUrl,
        settings.colaTvUrl
    ) {
        val force = reloadKey > 0
        if (force || sections.isEmpty()) {
            isLoading = true
        }
        errorMessage = null

        var latest: List<HomeSection> = sections
        runCatching {
            repository.streamUnifiedHome(forceRefresh = force).collect { progressive ->
                latest = progressive
                if (progressive.isNotEmpty()) {
                    sections = progressive
                    isLoading = false
                }
            }
        }
        isLoading = false
        if (latest.isEmpty()) {
            errorMessage = "Không thể tải danh sách phim. Hãy kiểm tra kết nối mạng hoặc cài đặt nguồn."
        }
    }

    when {
        isLoading && sections.isEmpty() -> {
            HomeSkeletonLoading()
        }

        errorMessage != null && sections.isEmpty() -> {
            ErrorRetryState(
                message = errorMessage!!,
                onRetry = { reloadKey++ }
            )
        }

        else -> {
            val defaultMovie = remember(vodHistory, sections) {
                vodHistory.firstOrNull()?.movie
                    ?: sections.firstOrNull { it.source != SourceId.SPORT_TV }?.movies?.firstOrNull()
                    ?: sections.firstOrNull()?.movies?.firstOrNull()
            }

            var hoveredMovie by remember { mutableStateOf<MovieItem?>(null) }
            var hoveredContext by remember { mutableStateOf("") }
            var hoveredHint by remember { mutableStateOf("Nhấn OK để xem chi tiết") }

            var billboardMovie by remember(defaultMovie) { mutableStateOf(defaultMovie) }
            var billboardContext by remember(vodHistory, sections) {
                mutableStateOf(
                    if (vodHistory.isNotEmpty()) "Tiếp tục xem"
                    else sections.firstOrNull()?.title.orEmpty()
                )
            }
            var billboardHint by remember(vodHistory) {
                mutableStateOf(
                    if (vodHistory.isNotEmpty()) "Nhấn OK để tiếp tục phát ngay"
                    else "Nhấn OK để xem chi tiết"
                )
            }

            // Lightweight 160ms debounce so rapid D-pad tapping stays silky 60fps
            LaunchedEffect(hoveredMovie, hoveredContext, hoveredHint) {
                val target = hoveredMovie ?: return@LaunchedEffect
                delay(160L)
                billboardMovie = target
                billboardContext = hoveredContext
                billboardHint = hoveredHint
            }

            // Land initial focus directly onto Row 1 Card 1 (pure Netflix TV launch ergonomics!)
            LaunchedEffect(sections.isNotEmpty(), vodHistory.isNotEmpty()) {
                if ((sections.isNotEmpty() || vodHistory.isNotEmpty()) && !initialFocused) {
                    initialFocused = true
                    delay(80L)
                    runCatching { contentFocusRequester.requestFocus() }
                }
            }

            val verticalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 4.dp)
            val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 28.dp)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground)
            ) {
                // 1. Fixed Exact-16:9 Netflix Cinema Billboard (NEVER scrolls, NEVER cuts heads!)
                val displayMovie = billboardMovie ?: defaultMovie
                if (displayMovie != null) {
                    NetflixHomeBillboard(
                        movie = displayMovie,
                        shelfContextLabel = billboardContext,
                        actionHint = billboardHint
                    )
                }

                // 2. Deterministic Netflix Scrolling Rows (ONLY cards are focusable — zero stray buttons!)
                CompositionLocalProvider(LocalBringIntoViewSpec provides verticalSpec) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 44.dp),
                        verticalArrangement = Arrangement.spacedBy(38.dp)
                    ) {
                        // Row 0: Continue Watching (if VOD history exists)
                        if (vodHistory.isNotEmpty()) {
                            item(key = "home_continue_watching", contentType = "cw_row") {
                                Column {
                                    Text(
                                        text = "Tiếp tục xem",
                                        color = CinemaTextPrimary,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 28.dp)
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 6.dp)
                                        ) {
                                            itemsIndexed(
                                                items = vodHistory.take(12),
                                                key = { _, e -> "cw_${e.movie.uniqueKey}" },
                                                contentType = { _, _ -> "cw_card" }
                                            ) { idx, entry ->
                                                val cardMod = Modifier
                                                    .let { if (idx == 0) it.focusRequester(contentFocusRequester) else it }
                                                    .let { if (idx == 0) it.focusProperties { left = leftRailFocusRequester } else it }
                                                val remMin = if (entry.durationMs > 0L) {
                                                    ((entry.durationMs - entry.positionMs).coerceAtLeast(0L) / 60_000L)
                                                } else 0L
                                                val hint = if (remMin > 0L) {
                                                    "Nhấn OK để tiếp tục xem • Còn ${remMin} phút"
                                                } else {
                                                    "Nhấn OK để tiếp tục phát ngay"
                                                }
                                                ContinueWatchingCard(
                                                    entry = entry,
                                                    modifier = cardMod,
                                                    onFocused = {
                                                        hoveredMovie = entry.movie
                                                        hoveredContext = "Tiếp tục xem • ${entry.episodeName}"
                                                        hoveredHint = hint
                                                    },
                                                    onClick = { onQuickPlay(entry.movie) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Rows 1..N: Curated Content-First Movie Shelves (Sport TV strictly last!)
                        itemsIndexed(
                            items = sections,
                            key = { _, sec -> sec.id },
                            contentType = { _, sec -> if (sec.source == SourceId.SPORT_TV) "sport_row" else "poster_row" }
                        ) { secIdx, section ->
                            val isFirstFocusRow = vodHistory.isEmpty() && secIdx == 0
                            Column {
                                Text(
                                    text = section.title,
                                    color = CinemaTextPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 28.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                                    if (section.source == SourceId.SPORT_TV) {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 6.dp)
                                        ) {
                                            itemsIndexed(
                                                items = section.movies,
                                                key = { _, m -> "${section.id}_${m.uniqueKey}" },
                                                contentType = { _, _ -> "sport_card" }
                                            ) { idx, match ->
                                                val cardMod = Modifier
                                                    .let { if (isFirstFocusRow && idx == 0) it.focusRequester(contentFocusRequester) else it }
                                                    .let { if (idx == 0) it.focusProperties { left = leftRailFocusRequester } else it }
                                                WideFeatureCard(
                                                    movie = match,
                                                    modifier = cardMod,
                                                    onFocused = {
                                                        hoveredMovie = match
                                                        hoveredContext = section.title
                                                        hoveredHint = "Nhấn OK để xem trực tiếp"
                                                    },
                                                    onClick = { onOpenDetail(match) }
                                                )
                                            }
                                        }
                                    } else {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 6.dp)
                                        ) {
                                            itemsIndexed(
                                                items = section.movies,
                                                key = { _, m -> "${section.id}_${m.uniqueKey}" },
                                                contentType = { _, _ -> "poster_card" }
                                            ) { idx, movie ->
                                                val cardMod = Modifier
                                                    .let { if (isFirstFocusRow && idx == 0) it.focusRequester(contentFocusRequester) else it }
                                                    .let { if (idx == 0) it.focusProperties { left = leftRailFocusRequester } else it }
                                                PosterMovieCard(
                                                    movie = movie,
                                                    cardWidth = 122.dp,
                                                    modifier = cardMod,
                                                    onFocused = {
                                                        hoveredMovie = movie
                                                        hoveredContext = section.title
                                                        hoveredHint = "Nhấn OK để xem chi tiết"
                                                    },
                                                    onClick = { onOpenDetail(movie) }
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
