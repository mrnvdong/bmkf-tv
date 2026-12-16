package com.bmkf.tv.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.bmkf.tv.ui.components.AppleGlassButton
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.AppleTvHeroBackdrop
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.HorizontalPillRowFade
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.normalizeEpisodeLabel
import com.bmkf.tv.ui.components.normalizeYearLabel
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class CinemaFilterOption(
    val id: String,
    val label: String,
    val mediaType: MediaType = MediaType.MOVIE,
    val slug: String? = null
)

private val CINEMA_FILTERS = listOf(
    CinemaFilterOption("movies_all", "Phim lẻ", MediaType.MOVIE, null),
    CinemaFilterOption("series_all", "Phim bộ", MediaType.SERIES, null),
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

private const val MOVIES_GRID_COLUMNS = 4

@OptIn(ExperimentalFoundationApi::class)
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
    val safeIdx = selectedFilterIdx.coerceIn(0, CINEMA_FILTERS.lastIndex)
    val activeFilter = CINEMA_FILTERS[safeIdx]

    var items by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }

    var pendingFocused by remember { mutableStateOf<MovieItem?>(null) }
    var settledHero by remember { mutableStateOf<MovieItem?>(null) }

    LaunchedEffect(pendingFocused) {
        val cand = pendingFocused ?: return@LaunchedEffect
        delay(140L)
        settledHero = cand
    }

    // Coalesced progressive browse load — renders first fast batch immediately, updates smoothly without grid flicker!
    LaunchedEffect(activeFilter.id, settings.hideAdultContent) {
        isLoading = true
        currentPage = 1
        pendingFocused = null
        settledHero = null
        var lastEmitMs = 0L
        var latestList: List<MovieItem> = emptyList()
        var latestHasMore = true
        runCatching {
            repository.streamUnifiedBrowse(
                mediaType = activeFilter.mediaType,
                filterSlug = activeFilter.slug,
                page = 1
            ).collect { paged ->
                latestList = paged.items
                latestHasMore = paged.hasMore
                val now = System.currentTimeMillis()
                if (items.isEmpty() || now - lastEmitMs >= 380L) {
                    items = latestList
                    hasMore = latestHasMore
                    isLoading = false
                    lastEmitMs = now
                }
            }
        }
        if (latestList.isNotEmpty()) {
            items = latestList
            hasMore = latestHasMore
        }
        isLoading = false
    }

    fun loadMore() {
        if (isLoadingMore || !hasMore) return
        scope.launch {
            isLoadingMore = true
            val nextPage = currentPage + 1
            runCatching {
                repository.getUnifiedBrowse(activeFilter.mediaType, activeFilter.slug, page = nextPage)
            }.onSuccess { paged ->
                items = (items + paged.items).distinctBy { it.uniqueKey }
                currentPage = nextPage
                hasMore = paged.hasMore && paged.items.isNotEmpty()
            }
            isLoadingMore = false
        }
    }

    val fallbackHero = remember(homeSections) {
        homeSections.firstOrNull { it.source != SourceId.SPORT_TV }?.movies?.firstOrNull()
    }
    val heroMovie = settledHero ?: items.firstOrNull() ?: fallbackHero
    val isScrolled by remember(gridState) {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 36
        }
    }

    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 36.dp)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 54.dp, bottomMargin = 24.dp)

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        AppleTvHeroBackdrop(
            imageUrl = heroMovie?.backdropUrl?.ifBlank { heroMovie.posterUrl },
            fallbackTint = Color(0xFF1A152B),
            dimmed = isScrolled
        )

        CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(MOVIES_GRID_COLUMNS),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 58.dp, bottom = 34.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                // 1. Compact Editorial Cinema Hero
                item(span = { GridItemSpan(MOVIES_GRID_COLUMNS) }, key = "cinema_hero") {
                    val m = heroMovie
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(152.dp),
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Text(
                            text = m?.let { prettifyCardTitle(it.title) } ?: activeFilter.label,
                            color = Color.White,
                            fontSize = 27.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(0.62f)
                        )
                        if (m != null) {
                            Spacer(Modifier.height(5.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppleTvFormatBadge(
                                    text = if (m.quality.contains("4K", true)) "4K" else "HD"
                                )
                                val rating = m.rating.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
                                if (rating != null) {
                                    Text("★ $rating", color = CinemaGold, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                }
                                val meta = listOfNotNull(
                                    normalizeYearLabel(m.year).takeIf { it.isNotBlank() },
                                    m.episodeCurrent.trim().takeIf { m.mediaType == MediaType.SERIES && it.isNotBlank() }?.let(::normalizeEpisodeLabel),
                                    activeFilter.label
                                ).joinToString("  ·  ")
                                Text(
                                    text = meta,
                                    color = CinemaTextPrimary.copy(alpha = 0.88f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AppleGlassButton(
                                    text = "Phát ngay",
                                    icon = Icons.Rounded.PlayArrow,
                                    emphasized = true,
                                    onClick = { onQuickPlay(m) }
                                )
                                AppleGlassButton(
                                    text = "Chi tiết",
                                    icon = Icons.Rounded.Info,
                                    onClick = { onOpenDetail(m) }
                                )
                            }
                        } else {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Tổng hợp 6 nguồn Phim Việt & 5 Engine Quốc tế 4K  ·  Tự chọn server Mbps nhanh nhất",
                                color = CinemaTextSecondary,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                // 2. Unmistakable 3-State Category Filter Capsules
                item(span = { GridItemSpan(MOVIES_GRID_COLUMNS) }, key = "cinema_filter_row") {
                    val filterRowState = rememberLazyListState()
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                        HorizontalPillRowFade(canFadeRight = filterRowState.canScrollForward) {
                            LazyRow(
                                state = filterRowState,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(top = 2.dp, bottom = 2.dp, end = 28.dp)
                            ) {
                                itemsIndexed(CINEMA_FILTERS, key = { _, f -> f.id }) { idx, filter ->
                                    TvFilterChip(
                                        label = filter.label,
                                        selected = idx == safeIdx,
                                        modifier = if (idx == safeIdx) Modifier.focusRequester(contentFocusRequester) else Modifier,
                                        onClick = { onSelectFilterIdx(idx) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. 4-Column Responsive 16:9 Grid (zero edge clipping on 960dp!)
                when {
                    isLoading && items.isEmpty() -> {
                        item(span = { GridItemSpan(MOVIES_GRID_COLUMNS) }, key = "cinema_loading") {
                            LoadingState(
                                message = "Đang tải ${activeFilter.label.lowercase()}...",
                                modifier = Modifier.fillMaxWidth().height(200.dp)
                            )
                        }
                    }
                    items.isEmpty() -> {
                        item(span = { GridItemSpan(MOVIES_GRID_COLUMNS) }, key = "cinema_empty") {
                            EmptyState(
                                title = "Chưa có phim trong mục ${activeFilter.label}",
                                subtitle = "Hãy chọn danh mục khác hoặc kiểm tra kết nối mạng.",
                                fillMaxSize = false,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp)
                            )
                        }
                    }
                    else -> {
                        itemsIndexed(
                            items = items,
                            key = { idx, m -> "${activeFilter.id}_${idx}_${m.uniqueKey}" },
                            contentType = { _, _ -> "movie_16_9" }
                        ) { _, movie ->
                            WideFeatureCard(
                                movie = movie,
                                cardWidth = null,
                                onFocused = { pendingFocused = movie },
                                onClick = { onOpenDetail(movie) }
                            )
                        }

                        if (hasMore) {
                            item(span = { GridItemSpan(MOVIES_GRID_COLUMNS) }, key = "cinema_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isLoadingMore) {
                                        CircularProgressIndicator(color = Color.White)
                                    } else {
                                        TvActionButton(
                                            label = "Tải thêm phim (${items.size}+)",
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
