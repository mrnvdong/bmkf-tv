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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.PosterMovieCard
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import kotlinx.coroutines.launch

private data class SimpleFilter(val slug: String?, val label: String)

private val MOVIE_FILTERS = listOf(
    SimpleFilter(null, "Tất cả"),
    SimpleFilter("4k", "4K Quốc tế"),
    SimpleFilter("hanh-dong", "Hành động"),
    SimpleFilter("tinh-cam", "Tình cảm"),
    SimpleFilter("hai-huoc", "Hài hước"),
    SimpleFilter("kinh-di", "Kinh dị"),
    SimpleFilter("vien-tuong", "Viễn tưởng"),
    SimpleFilter("tam-ly", "Tâm lý"),
    SimpleFilter("hoat-hinh", "Hoạt hình"),
    SimpleFilter("phieu-luu", "Phiêu lưu"),
    SimpleFilter("hinh-su", "Hình sự")
)

private val SERIES_FILTERS = listOf(
    SimpleFilter(null, "Tất cả"),
    SimpleFilter("han-quoc", "Hàn Quốc"),
    SimpleFilter("trung-quoc", "Trung Quốc"),
    SimpleFilter("4k", "4K Quốc tế"),
    SimpleFilter("hoat-hinh", "Hoạt hình"),
    SimpleFilter("hanh-dong", "Hành động"),
    SimpleFilter("tinh-cam", "Tình cảm"),
    SimpleFilter("co-trang", "Cổ trang"),
    SimpleFilter("kinh-di", "Kinh dị"),
    SimpleFilter("tam-ly", "Tâm lý"),
    SimpleFilter("hai-huoc", "Hài hước")
)

private const val GRID_COLUMNS = 6

/**
 * Effortless Netflix-style unified Movies / Series screen:
 * - Zero technical source-picking rows (merges & deduplicates all enabled movie sources automatically)
 * - ONE clean edge-bleeding genre row
 * - Crisp 6-column cinema poster grid with deterministic Left-Rail escape on every first column!
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowseCategoryScreen(
    mediaType: MediaType,
    repository: MovieRepository,
    leftRailFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    onOpenDetail: (MovieItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    val filters = remember(mediaType) {
        if (mediaType == MediaType.SERIES) SERIES_FILTERS else MOVIE_FILTERS
    }
    var selectedFilter by remember(mediaType) { mutableStateOf<String?>(null) }

    var movies by remember(mediaType) { mutableStateOf<List<MovieItem>>(emptyList()) }
    var currentPage by remember(mediaType) { mutableIntStateOf(1) }
    var hasMore by remember(mediaType) { mutableStateOf(false) }
    var isLoading by remember(mediaType) { mutableStateOf(true) }
    var isLoadingMore by remember(mediaType) { mutableStateOf(false) }
    var errorMessage by remember(mediaType) { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(mediaType, selectedFilter, retryTick) {
        isLoading = true
        errorMessage = null
        currentPage = 1
        val result = runCatching {
            repository.getUnifiedBrowse(mediaType, selectedFilter, page = 1)
        }
        result.onSuccess { paged ->
            movies = paged.items
            hasMore = paged.hasMore
            isLoading = false
        }.onFailure { err ->
            movies = emptyList()
            hasMore = false
            isLoading = false
            errorMessage = "Không tải được danh sách phim: ${err.message.orEmpty()}"
        }
    }

    fun loadNextPage() {
        if (isLoadingMore || !hasMore) return
        scope.launch {
            isLoadingMore = true
            val nextPage = currentPage + 1
            runCatching {
                repository.getUnifiedBrowse(mediaType, selectedFilter, page = nextPage)
            }.onSuccess { paged ->
                val existing = movies.map { it.uniqueKey }.toHashSet()
                val fresh = paged.items.filter { it.uniqueKey !in existing }
                movies = movies + fresh
                currentPage = nextPage
                hasMore = paged.hasMore && fresh.isNotEmpty()
            }
            isLoadingMore = false
        }
    }

    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 28.dp)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 16.dp, bottomMargin = 24.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(top = 22.dp)
    ) {
        Text(
            text = if (mediaType == MediaType.SERIES) "Phim bộ" else "Phim lẻ",
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 28.dp)
        )

        Spacer(Modifier.height(12.dp))

        // ONE clean edge-bleeding genre row — zero scraper-source noise!
        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(filters, key = { _, f -> f.slug ?: "all" }) { idx, f ->
                    val chipMod = Modifier
                        .let { if (idx == 0) it.focusRequester(contentFocusRequester) else it }
                        .let { if (idx == 0) it.focusProperties { left = leftRailFocusRequester } else it }
                    TvFilterChip(
                        label = f.label,
                        selected = selectedFilter == f.slug,
                        modifier = chipMod,
                        onClick = { selectedFilter = f.slug }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            isLoading -> LoadingState("Đang tổng hợp phim hay...")
            errorMessage != null -> ErrorRetryState(
                message = errorMessage!!,
                onRetry = { retryTick++ }
            )
            movies.isEmpty() -> EmptyState(
                title = "Chưa có phim trong thể loại này",
                subtitle = "Hãy chọn thể loại khác phía trên."
            )
            else -> {
                CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(GRID_COLUMNS),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 6.dp, bottom = 36.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        itemsIndexed(
                            items = movies,
                            key = { _, m -> m.uniqueKey },
                            contentType = { _, _ -> "browse_poster" }
                        ) { idx, movie ->
                            val leftMod = if (idx % GRID_COLUMNS == 0) {
                                Modifier.focusProperties { left = leftRailFocusRequester }
                            } else {
                                Modifier
                            }
                            PosterMovieCard(
                                movie = movie,
                                cardWidth = 128.dp,
                                modifier = leftMod,
                                onClick = { onOpenDetail(movie) }
                            )
                        }

                        if (hasMore) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "browse_load_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isLoadingMore) {
                                        CircularProgressIndicator(color = Color.White)
                                    } else {
                                        TvActionButton(
                                            label = "Xem thêm phim",
                                            primary = false,
                                            onClick = { loadNextPage() }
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
