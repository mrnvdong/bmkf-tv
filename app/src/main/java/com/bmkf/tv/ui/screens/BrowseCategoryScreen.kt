package com.bmkf.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.AppleTvHeroBackdrop
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvContextAction
import com.bmkf.tv.ui.components.TvContextActionDialog
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.normalizeEpisodeLabel
import com.bmkf.tv.ui.components.normalizeLanguageLabel
import com.bmkf.tv.ui.components.normalizeYearLabel
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.TvTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class CinemaFilterOption(
    val id: String,
    val label: String,
    val mediaType: MediaType = MediaType.MOVIE,
    val slug: String? = null
)

private val CINEMA_FILTERS = listOf(
    CinemaFilterOption("movies_all", "Phim lẻ mới", MediaType.MOVIE, null),
    CinemaFilterOption("series_all", "Phim bộ mới", MediaType.SERIES, null),
    CinemaFilterOption("4k", "Quốc tế 4K", MediaType.MOVIE, "4k"),
    CinemaFilterOption("hanh-dong", "Hành động", MediaType.MOVIE, "hanh-dong"),
    CinemaFilterOption("han-quoc", "Hàn Quốc", MediaType.SERIES, "han-quoc"),
    CinemaFilterOption("trung-quoc", "Trung Quốc", MediaType.SERIES, "trung-quoc"),
    CinemaFilterOption("hoat-hinh", "Hoạt hình", MediaType.SERIES, "hoat-hinh"),
    CinemaFilterOption("vien-tuong", "Viễn tưởng", MediaType.MOVIE, "vien-tuong"),
    CinemaFilterOption("kinh-di", "Kinh dị", MediaType.MOVIE, "kinh-di"),
    CinemaFilterOption("tinh-cam", "Tình cảm", MediaType.SERIES, "tinh-cam"),
    CinemaFilterOption("co-trang", "Cổ trang", MediaType.SERIES, "co-trang")
)

private const val MOVIES_GRID_COLUMNS = 3
private val MoviesRailShape = RoundedCornerShape(16.dp)
private val MoviesRailItemShape = RoundedCornerShape(10.dp)
private val MoviesStripShape = RoundedCornerShape(13.dp)
private val MoviesRailBg = Color(0xD90E111A)
private val MoviesStripBg = Color(0xE010141F)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun BrowseCategoryScreen(
    repository: MovieRepository,
    homeSections: List<HomeSection>,
    gridState: LazyGridState,
    selectedFilterIdx: Int,
    onSelectFilterIdx: (Int) -> Unit,
    contentFocusRequester: FocusRequester,
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by repository.storage.settings.collectAsState()
    val favorites by repository.storage.favorites.collectAsState()
    val safeIdx = selectedFilterIdx.coerceIn(0, CINEMA_FILTERS.lastIndex)
    val activeFilter = CINEMA_FILTERS[safeIdx]

    var items by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var loadMoreError by remember { mutableStateOf(false) }
    var gridHasFocus by remember { mutableStateOf(false) }
    var contextMovie by remember { mutableStateOf<MovieItem?>(null) }

    val focusedMovieState = remember { mutableStateOf<MovieItem?>(null) }
    var settledBackdropUrl by remember { mutableStateOf<String?>(null) }
    val gridContainerFocusRequester = remember { FocusRequester() }

    LaunchedEffect(focusedMovieState.value?.uniqueKey) {
        val cand = focusedMovieState.value ?: return@LaunchedEffect
        delay(150L)
        settledBackdropUrl = cand.backdropUrl.ifBlank { cand.posterUrl }
    }

    LaunchedEffect(activeFilter.id, settings.hideAdultContent) {
        isLoading = true
        currentPage = 1
        loadMoreError = false
        focusedMovieState.value = null
        var lastEmitMs = 0L
        var latestList: List<MovieItem> = emptyList()
        var latestHasMore = true
        runCatching {
            repository.streamUnifiedBrowse(
                mediaType = activeFilter.mediaType,
                filterSlug = activeFilter.slug,
                page = 1
            ).collect { paged ->
                latestList = paged.items.distinctBy { it.uniqueKey }
                latestHasMore = paged.hasMore
                val now = System.currentTimeMillis()
                if (items.isEmpty() || now - lastEmitMs >= 380L) {
                    items = latestList
                    hasMore = latestHasMore
                    if (focusedMovieState.value == null) {
                        focusedMovieState.value = latestList.firstOrNull()
                    }
                    isLoading = false
                    lastEmitMs = now
                }
            }
        }
        if (latestList.isNotEmpty()) {
            items = latestList
            hasMore = latestHasMore
            if (focusedMovieState.value == null) {
                focusedMovieState.value = latestList.firstOrNull()
            }
        }
        isLoading = false
    }

    fun loadMore() {
        if (isLoading || isLoadingMore || !hasMore) return
        scope.launch {
            isLoadingMore = true
            loadMoreError = false
            val nextPage = currentPage + 1
            runCatching {
                repository.getUnifiedBrowse(activeFilter.mediaType, activeFilter.slug, page = nextPage)
            }.onSuccess { paged ->
                items = (items + paged.items).distinctBy { it.uniqueKey }
                currentPage = nextPage
                hasMore = paged.hasMore && paged.items.isNotEmpty()
            }.onFailure {
                loadMoreError = true
            }
            isLoadingMore = false
        }
    }

    val nearBottom by remember(gridState, items.size) {
        derivedStateOf {
            val lastVis = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            items.isNotEmpty() && lastVis >= (items.size - 6).coerceAtLeast(0)
        }
    }
    LaunchedEffect(nearBottom, hasMore, isLoadingMore, loadMoreError) {
        if (nearBottom && hasMore && !isLoadingMore && !loadMoreError) {
            loadMore()
        }
    }

    BackHandler(enabled = gridHasFocus) {
        runCatching { contentFocusRequester.requestFocus() }
    }

    val fallbackHero = remember(homeSections) {
        homeSections.firstOrNull { it.source != SourceId.SPORT_TV }?.movies?.firstOrNull()
    }
    val isScrolled by remember(gridState) {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 36
        }
    }
    val activeBackdrop = settledBackdropUrl
        ?: items.firstOrNull()?.let { it.backdropUrl.ifBlank { it.posterUrl } }
        ?: fallbackHero?.let { it.backdropUrl.ifBlank { it.posterUrl } }

    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 14.dp, bottomMargin = 20.dp)

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        AppleTvHeroBackdrop(
            imageUrl = activeBackdrop,
            fallbackTint = Color(0xFF1A152B),
            dimmed = isScrolled,
            stageHeight = 290.dp
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 26.dp, end = 26.dp, top = 56.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(182.dp)
                    .fillMaxHeight()
                    .clip(MoviesRailShape)
                    .background(MoviesRailBg)
                    .border(0.75.dp, CinemaGlassRim, MoviesRailShape)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                CINEMA_FILTERS.forEachIndexed { idx, filter ->
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    val selected = idx == safeIdx

                    LaunchedEffect(focused, idx, safeIdx) {
                        if (focused && idx != safeIdx) {
                            delay(180L)
                            onSelectFilterIdx(idx)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .then(if (selected) Modifier.focusRequester(contentFocusRequester) else Modifier)
                            .focusProperties {
                                if (items.isNotEmpty()) {
                                    right = gridContainerFocusRequester
                                }
                            }
                            .clip(MoviesRailItemShape)
                            .background(
                                when {
                                    focused -> Color.White
                                    selected -> CinemaGlassActive
                                    else -> Color.Transparent
                                }
                            )
                            .border(
                                width = if (selected && !focused) 1.dp else 0.dp,
                                color = if (selected && !focused) CinemaActiveRim else Color.Transparent,
                                shape = MoviesRailItemShape
                            )
                            .clickable(interactionSource = interaction, indication = null) {
                                if (idx != safeIdx) {
                                    onSelectFilterIdx(idx)
                                }
                                scope.launch {
                                    delay(40L)
                                    runCatching { gridContainerFocusRequester.requestFocus() }
                                }
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (selected && !focused) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White)
                            )
                            Spacer(Modifier.width(7.dp))
                        }
                        Text(
                            text = filter.label,
                            color = when {
                                focused -> CinemaBackground
                                selected -> Color.White
                                else -> CinemaTextSecondary
                            },
                            fontSize = TvTypography.CardTitle,
                            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                MoviesFocusedSpotlightStrip(
                    focusedMovieState = focusedMovieState,
                    fallbackMovie = items.firstOrNull() ?: fallbackHero,
                    categoryLabel = activeFilter.label,
                    totalLoaded = items.size,
                    gridHasFocus = gridHasFocus
                )

                Spacer(Modifier.height(9.dp))

                when {
                    isLoading && items.isEmpty() -> {
                        LoadingState(
                            message = "Đang tải ${activeFilter.label.lowercase()} từ 7 nguồn tốc độ cao…",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    items.isEmpty() -> {
                        EmptyState(
                            title = "Chưa có phim trong mục ${activeFilter.label}",
                            subtitle = "Hãy chọn danh mục khác bên trái hoặc kiểm tra kết nối mạng.",
                            fillMaxSize = true
                        )
                    }
                    else -> {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Fixed(MOVIES_GRID_COLUMNS),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .focusRequester(gridContainerFocusRequester)
                                    .focusGroup()
                                    .onFocusChanged { gridHasFocus = it.hasFocus },
                                contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp, start = 4.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(13.dp)
                            ) {
                                itemsIndexed(
                                    items = items,
                                    key = { _, m -> "${activeFilter.id}_${m.uniqueKey}" },
                                    contentType = { _, _ -> "movie_16_9_3col" }
                                ) { idx, movie ->
                                    val isLeftCol = idx % MOVIES_GRID_COLUMNS == 0
                                    val cardMod = if (isLeftCol) {
                                        Modifier.focusProperties { left = contentFocusRequester }
                                    } else {
                                        Modifier
                                    }
                                    WideFeatureCard(
                                        movie = movie,
                                        modifier = cardMod,
                                        cardWidth = null,
                                        onFocused = {
                                            focusedMovieState.value = movie
                                            if (idx >= items.size - 8 && hasMore && !isLoadingMore && !loadMoreError) {
                                                loadMore()
                                            }
                                        },
                                        onMenuOrLongClick = { contextMovie = movie },
                                        onClick = { onOpenDetail(movie) }
                                    )
                                }

                                if (isLoadingMore || loadMoreError) {
                                    item(
                                        span = { GridItemSpan(MOVIES_GRID_COLUMNS) },
                                        key = "cinema_footer_state",
                                        contentType = "footer"
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isLoadingMore) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    CircularProgressIndicator(
                                                        color = Color.White,
                                                        strokeWidth = 2.5.dp,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                    Text(
                                                        text = "Đang tải thêm phim (${items.size}+)…",
                                                        color = CinemaTextSecondary,
                                                        fontSize = 13.sp
                                                    )
                                                }
                                            } else if (loadMoreError) {
                                                TvActionButton(
                                                    label = "Thử tải thêm (${items.size}+)",
                                                    primary = false,
                                                    onClick = { loadMore() }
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

        contextMovie?.let { movie ->
            val isSaved = favorites.any { it.uniqueKey == movie.uniqueKey }
            TvContextActionDialog(
                title = prettifyCardTitle(movie.title),
                subtitle = activeFilter.label,
                actions = listOf(
                    TvContextAction("play", "Phát ngay", "Vào xem ngay trên server Mbps nhanh nhất"),
                    TvContextAction("detail", "Xem chi tiết & danh sách tập", "Chọn thuyết minh / phụ đề / máy chủ"),
                    TvContextAction("fav", if (isSaved) "Bỏ khỏi Phim đã lưu" else "Lưu vào Thư viện gia đình")
                ),
                onSelectAction = { act ->
                    contextMovie = null
                    when (act.id) {
                        "play" -> onQuickPlay(movie)
                        "detail" -> onOpenDetail(movie)
                        "fav" -> repository.storage.toggleFavorite(movie)
                    }
                },
                onDismiss = { contextMovie = null }
            )
        }
    }
}

@Composable
private fun MoviesFocusedSpotlightStrip(
    focusedMovieState: MutableState<MovieItem?>,
    fallbackMovie: MovieItem?,
    categoryLabel: String,
    totalLoaded: Int,
    gridHasFocus: Boolean
) {
    val raw = focusedMovieState.value
    var debounced by remember(fallbackMovie?.uniqueKey) { mutableStateOf(raw ?: fallbackMovie) }
    LaunchedEffect(raw?.uniqueKey, fallbackMovie?.uniqueKey) {
        val target = raw ?: fallbackMovie
        if (raw != null) delay(110L)
        debounced = target
    }
    val m = debounced

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MoviesStripShape)
            .background(MoviesStripBg)
            .border(0.75.dp, CinemaGlassRim, MoviesStripShape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (m != null) {
                AppleTvFormatBadge(
                    text = if (m.quality.contains("4K", true)) "4K" else "HD"
                )
                Text(
                    text = prettifyCardTitle(m.title),
                    color = Color.White,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Text(
                    text = "$categoryLabel ($totalLoaded phim)",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = if (gridHasFocus) "BACK Danh mục · MENU Phát nhanh" else "OK / → Duyệt $totalLoaded phim",
                color = CinemaTextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }

        if (m != null) {
            val meta = buildList {
                val rating = m.rating.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
                if (rating != null) add("★ $rating")
                normalizeYearLabel(m.year).takeIf { it.isNotBlank() }?.let { add(it) }
                val ep = m.episodeCurrent.trim()
                if (m.mediaType == MediaType.SERIES && ep.isNotBlank() && !ep.equals("Full", true)) {
                    add(normalizeEpisodeLabel(ep))
                }
                normalizeLanguageLabel(m.lang).takeIf { it.isNotBlank() }?.let { add(it) }
                add(categoryLabel)
                val synopsis = m.description.trim().ifBlank {
                    m.originTitle.takeIf { it.isNotBlank() && !it.equals(m.title, true) }.orEmpty()
                }
                if (synopsis.isNotBlank()) add(synopsis)
            }.joinToString("  ·  ")

            Text(
                text = meta,
                color = if (m.rating.isNotBlank() && m.rating != "0") CinemaTextPrimary.copy(alpha = 0.90f) else CinemaTextSecondary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
