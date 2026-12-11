package com.bmkf.tv.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.HeroSpotlight
import com.bmkf.tv.ui.components.HomeSkeletonLoading
import com.bmkf.tv.ui.components.PosterMovieCard
import com.bmkf.tv.ui.components.SourceBadge
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val HomeScrollTopFade = Brush.verticalGradient(
    listOf(CinemaBackground, CinemaBackground.copy(alpha = 0.65f), Color.Transparent)
)

@Composable
fun HomeScreen(
    repository: MovieRepository,
    scrollToTopTick: Int = 0,
    topNavFocusRequester: FocusRequester? = null,
    onScrollAtTopChanged: (Boolean) -> Unit = {},
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit,
    onBrowseSource: (SourceId, String?) -> Unit
) {
    val history by repository.storage.history.collectAsState()
    val settings by repository.storage.settings.collectAsState()

    val cachedInitial = remember { repository.getCachedHomeIfValid().orEmpty() }
    var sections by remember { mutableStateOf(cachedInitial) }
    var isLoading by remember { mutableStateOf(cachedInitial.isEmpty()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val heroWatchFocus = remember { FocusRequester() }
    var initialHeroFocused by remember { mutableStateOf(false) }

    val isAtTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 80
        }
    }
    LaunchedEffect(isAtTop) {
        onScrollAtTopChanged(isAtTop)
    }

    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0) {
            listState.animateScrollToItem(0)
        }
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
            val featured = remember(sections) {
                sections
                    .flatMap { it.movies.take(2) }
                    .filter { it.backdropUrl.isNotBlank() || it.posterUrl.isNotBlank() }
                    .distinctBy { it.uniqueKey }
                    .take(6)
            }

            var heroIndex by remember(featured) { mutableIntStateOf(0) }
            var hoveredPreviewMovie by remember { mutableStateOf<MovieItem?>(null) }
            var debouncedHeroMovie by remember(featured) {
                mutableStateOf(featured.firstOrNull())
            }

            // Smoothly sync Hero backdrop with hovered top-row movie (debounced 140ms so rapid scrolling stays locked 60fps!)
            LaunchedEffect(hoveredPreviewMovie, heroIndex, featured) {
                val target = hoveredPreviewMovie ?: featured.getOrNull(heroIndex % featured.size.coerceAtLeast(1))
                if (target != null) {
                    if (hoveredPreviewMovie != null) delay(140L)
                    debouncedHeroMovie = target
                }
            }

            // Land initial focus cleanly on Hero's "Xem ngay" pill AND override TV 30%-pivot BringIntoView so Top Nav & Hero stay flush at (0, 0)!
            LaunchedEffect(featured.isNotEmpty()) {
                if (featured.isNotEmpty() && !initialHeroFocused) {
                    initialHeroFocused = true
                    delay(80L)
                    runCatching { heroWatchFocus.requestFocus() }
                    delay(60L)
                    listState.scrollToItem(0, 0)
                    delay(180L)
                    if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset > 0) {
                        listState.scrollToItem(0, 0)
                    }
                }
            }

            val heroMovie = debouncedHeroMovie ?: featured.firstOrNull()

            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 44.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                // 1. Edge-to-Edge Full-Bleed Apple TV Hero Stage (sits flush at y=0 behind translucent Top Nav Pill!)
                if (heroMovie != null) {
                    item(key = "apple_hero", contentType = "hero") {
                        val safeIdx = if (featured.isEmpty()) 0 else heroIndex % featured.size
                        HeroSpotlight(
                            movie = heroMovie,
                            featuredCount = featured.size,
                            activeIndex = safeIdx,
                            onPrevFeatured = {
                                hoveredPreviewMovie = null
                                if (featured.isNotEmpty()) {
                                    heroIndex = if (safeIdx == 0) featured.lastIndex else safeIdx - 1
                                }
                            },
                            onNextFeatured = {
                                hoveredPreviewMovie = null
                                if (featured.isNotEmpty()) {
                                    heroIndex = (safeIdx + 1) % featured.size
                                }
                            },
                            onWatchNow = onQuickPlay,
                            onOpenDetail = onOpenDetail,
                            onHeroFocused = {
                                scope.launch {
                                    delay(90L)
                                    if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                                        listState.scrollToItem(0, 0)
                                    }
                                }
                            },
                            watchFocusRequester = heroWatchFocus,
                            upFocusTarget = topNavFocusRequester
                        )
                    }
                }

                // 2. Netflix "Tiếp tục xem" Row (1-click direct resume + live hero preview!)
                if (history.isNotEmpty()) {
                    item(key = "continue_watching", contentType = "continue_row") {
                        Column {
                            Text(
                                text = "Tiếp tục xem",
                                color = CinemaTextPrimary,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 42.dp)
                            )
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                contentPadding = PaddingValues(horizontal = 42.dp, vertical = 10.dp)
                            ) {
                                items(
                                    items = history.take(12),
                                    key = { "cw_${it.movie.uniqueKey}" },
                                    contentType = { "cw_card" }
                                ) { entry ->
                                    ContinueWatchingCard(
                                        entry = entry,
                                        onFocused = { hoveredPreviewMovie = entry.movie },
                                        onClick = { onQuickPlay(entry.movie) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Curated Cinema Shelves (First shelf uses Apple TV 16:9 Wide cards, following shelves use crisp 2:3 Posters!)
                itemsIndexed(
                    items = sections,
                    key = { _, sec -> sec.id },
                    contentType = { idx, _ -> if (idx == 0) "wide_section" else "poster_section" }
                ) { secIdx, section ->
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 42.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = section.title,
                                    color = CinemaTextPrimary,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(10.dp))
                                SourceBadge(source = section.source, compact = true)
                            }
                            TvFilterChip(
                                label = "Xem thêm ›",
                                selected = false,
                                onClick = { onBrowseSource(section.source, section.catalogId) }
                            )
                        }

                        Spacer(Modifier.height(6.dp))

                        if (secIdx == 0) {
                            // Apple TV+ Signature 16:9 Widescreen Top Shelf
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                contentPadding = PaddingValues(horizontal = 42.dp, vertical = 10.dp)
                            ) {
                                items(
                                    items = section.movies,
                                    key = { "w_${section.id}_${it.uniqueKey}" },
                                    contentType = { "wide_card" }
                                ) { movie ->
                                    WideFeatureCard(
                                        movie = movie,
                                        onFocused = { hoveredPreviewMovie = movie },
                                        onClick = { onOpenDetail(movie) }
                                    )
                                }
                            }
                        } else {
                            // Crisp Netflix / Apple TV 2:3 Vertical Poster Shelf
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                contentPadding = PaddingValues(horizontal = 42.dp, vertical = 10.dp)
                            ) {
                                items(
                                    items = section.movies,
                                    key = { "${section.id}_${it.uniqueKey}" },
                                    contentType = { "poster_card" }
                                ) { movie ->
                                    PosterMovieCard(
                                        movie = movie,
                                        onFocused = if (secIdx == 1 && history.isEmpty()) {
                                            { hoveredPreviewMovie = movie }
                                        } else null,
                                        onClick = { onOpenDetail(movie) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!isAtTop) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.TopCenter)
                        .background(HomeScrollTopFade)
                )
            }
            }
        }
    }
}
