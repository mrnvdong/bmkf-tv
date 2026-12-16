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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.ui.components.AppleTvHeroOverlay
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.FullBleedAppleBackdrop
import com.bmkf.tv.ui.components.HomeSkeletonLoading
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.onLeftOpenMenu
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    repository: MovieRepository,
    sidebarOpen: Boolean = false,
    contentFocusRequester: FocusRequester,
    onRequestOpenMenu: () -> Unit,
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit
) {
    val rawHistory by repository.storage.history.collectAsState()
    val settings by repository.storage.settings.collectAsState()

    val vodHistory = remember(rawHistory, settings.hideAdultContent) {
        rawHistory.filter {
            (it.movie.source != SourceId.SPORT_TV || it.durationMs > 0L) &&
                (!settings.hideAdultContent || !AdultContentFilter.isAdultMovie(it.movie))
        }
    }

    val cachedInitial = remember { repository.getCachedHomeIfValid().orEmpty() }
    var sections by remember { mutableStateOf(cachedInitial) }
    var isLoading by remember { mutableStateOf(cachedInitial.isEmpty()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val listState = rememberLazyListState()
    var initialFocused by remember { mutableStateOf(false) }

    val isScrolledDown by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 56 }
    }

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
        settings.colaTvUrl,
        settings.sutBongUrl,
        settings.hideAdultContent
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
            val hasContinueRow = vodHistory.isNotEmpty()
            val primaryRowMovies = remember(hasContinueRow, vodHistory, sections) {
                if (hasContinueRow) vodHistory.take(8).map { it.movie }
                else sections.firstOrNull { it.source != SourceId.SPORT_TV }?.movies?.take(8).orEmpty()
            }
            val lowerSections = remember(hasContinueRow, sections) {
                if (hasContinueRow) sections else sections.drop(1)
            }

            val defaultHero = primaryRowMovies.firstOrNull()
                ?: sections.firstOrNull { it.source != SourceId.SPORT_TV }?.movies?.firstOrNull()
                ?: sections.firstOrNull()?.movies?.firstOrNull()

            var hoveredMovie by remember { mutableStateOf<MovieItem?>(null) }
            var activeDotIdx by remember { mutableIntStateOf(0) }
            var heroMovie by remember(defaultHero) { mutableStateOf(defaultHero) }

            // Smooth 140ms debounce for full-screen 16:9 backdrop updates during rapid D-pad taps
            LaunchedEffect(hoveredMovie) {
                val target = hoveredMovie ?: return@LaunchedEffect
                delay(140L)
                heroMovie = target
            }

            // Land initial focus directly on Card #1 of the Apple TV bottom floating 16:9 shelf
            LaunchedEffect(primaryRowMovies.isNotEmpty()) {
                if (primaryRowMovies.isNotEmpty() && !initialFocused) {
                    initialFocused = true
                    delay(80L)
                    runCatching { contentFocusRequester.requestFocus() }
                }
            }

            val gentleVertSpec = rememberGentleBringIntoViewSpec(topMargin = 20.dp, bottomMargin = 28.dp)
            val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 40.dp)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground)
            ) {
                // Layer 0: 100% FULL-SCREEN EDGE-TO-EDGE 16:9 APPLE TV CINEMA BACKDROP!
                val displayHero = heroMovie ?: defaultHero
                if (displayHero != null) {
                    FullBleedAppleBackdrop(
                        imageUrl = displayHero.backdropUrl.ifBlank { displayHero.posterUrl },
                        contentDescription = displayHero.title,
                        darkenForContent = isScrolledDown
                    )
                }

                // Layer 1: Scrolling Apple TV Cinema Content
                CompositionLocalProvider(LocalBringIntoViewSpec provides gentleVertSpec) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 44.dp),
                        verticalArrangement = Arrangement.spacedBy(26.dp)
                    ) {
                        // ITEM 0: Full 540dp tvOS 18 Hero Stage + Floating Bottom 16:9 Apple TV Row!
                        item(key = "apple_tv_stage", contentType = "stage") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(532.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .padding(bottom = 14.dp)
                                ) {
                                    // Editorial title + metadata + centered translucent dot-pill indicator
                                    // Smoothly hides when Floating Sidebar opens OR user scrolls into lower shelves!
                                    if (displayHero != null) {
                                        AppleTvHeroOverlay(
                                            movie = displayHero,
                                            totalDots = primaryRowMovies.size,
                                            activeDotIndex = activeDotIdx,
                                            textVisible = !sidebarOpen && !isScrolledDown
                                        )
                                    }

                                    Spacer(Modifier.height(6.dp))

                                    // Floating 16:9 pure Apple TV shelf (4 full cards + 5th peeking on right!)
                                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            contentPadding = PaddingValues(horizontal = 40.dp, vertical = 6.dp)
                                        ) {
                                            if (hasContinueRow) {
                                                itemsIndexed(
                                                    items = vodHistory.take(12),
                                                    key = { _, e -> "stage_cw_${e.movie.uniqueKey}" },
                                                    contentType = { _, _ -> "apple_cw" }
                                                ) { idx, entry ->
                                                    val cardMod = Modifier
                                                        .let { if (idx == 0) it.focusRequester(contentFocusRequester) else it }
                                                        .let { if (idx == 0) it.onLeftOpenMenu(onRequestOpenMenu) else it }
                                                    ContinueWatchingCard(
                                                        entry = entry,
                                                        cardWidth = 208.dp,
                                                        modifier = cardMod,
                                                        onFocused = {
                                                            hoveredMovie = entry.movie
                                                            activeDotIdx = idx % primaryRowMovies.size.coerceAtLeast(1)
                                                        },
                                                        onClick = { onQuickPlay(entry.movie) }
                                                    )
                                                }
                                            } else {
                                                val firstSec = sections.firstOrNull()
                                                itemsIndexed(
                                                    items = firstSec?.movies.orEmpty(),
                                                    key = { _, m -> "stage_m_${m.uniqueKey}" },
                                                    contentType = { _, _ -> "apple_wide" }
                                                ) { idx, movie ->
                                                    val cardMod = Modifier
                                                        .let { if (idx == 0) it.focusRequester(contentFocusRequester) else it }
                                                        .let { if (idx == 0) it.onLeftOpenMenu(onRequestOpenMenu) else it }
                                                    WideFeatureCard(
                                                        movie = movie,
                                                        cardWidth = 208.dp,
                                                        modifier = cardMod,
                                                        onFocused = {
                                                            hoveredMovie = movie
                                                            activeDotIdx = idx % primaryRowMovies.size.coerceAtLeast(1)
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

                        // LOWER SHELVES: Clean Apple TV 16:9 Cinema Rows (Sport TV strictly at bottom!)
                        itemsIndexed(
                            items = lowerSections,
                            key = { _, sec -> sec.id },
                            contentType = { _, _ -> "apple_shelf" }
                        ) { _, section ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            ) {
                                Text(
                                    text = section.title,
                                    color = CinemaTextPrimary,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 40.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 6.dp)
                                    ) {
                                        itemsIndexed(
                                            items = section.movies,
                                            key = { _, m -> "${section.id}_${m.uniqueKey}" },
                                            contentType = { _, _ -> "apple_wide" }
                                        ) { idx, movie ->
                                            val cardMod = if (idx == 0) Modifier.onLeftOpenMenu(onRequestOpenMenu) else Modifier
                                            WideFeatureCard(
                                                movie = movie,
                                                cardWidth = 208.dp,
                                                modifier = cardMod,
                                                onFocused = { hoveredMovie = movie },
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
