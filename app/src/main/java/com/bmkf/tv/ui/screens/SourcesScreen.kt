package com.bmkf.tv.ui.screens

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.PosterMovieCard
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.theme.CinemaTextMuted
import kotlinx.coroutines.launch

@Composable
fun SourcesScreen(
    repository: MovieRepository,
    initialSource: SourceId,
    initialCatalogId: String?,
    onOpenDetail: (MovieItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    val movieSources = remember { SourceId.entries.filter { it != SourceId.SPORT_TV } }
    val safeInitial = if (initialSource == SourceId.SPORT_TV) SourceId.KKPHIM else initialSource
    var selectedSource by remember(safeInitial) { mutableStateOf(safeInitial) }
    var catalogTabs by remember { mutableStateOf<List<CatalogTab>>(emptyList()) }
    var selectedCatalogId by remember(initialSource, initialCatalogId) { mutableStateOf(initialCatalogId) }
    var selectedGenre by remember { mutableStateOf<String?>(null) }

    var movies by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedSource) {
        isLoading = true
        errorMessage = null
        selectedGenre = null
        val tabs = runCatching { repository.getCatalogTabs(selectedSource) }.getOrDefault(emptyList())
        catalogTabs = tabs
        val validInitial = tabs.firstOrNull { it.id == selectedCatalogId }?.id
        selectedCatalogId = validInitial ?: tabs.firstOrNull()?.id
    }

    LaunchedEffect(selectedSource, selectedCatalogId, selectedGenre) {
        val catId = selectedCatalogId ?: return@LaunchedEffect
        isLoading = true
        errorMessage = null
        currentPage = 1
        val result = runCatching {
            repository.getCatalog(selectedSource, catId, page = 1, genre = selectedGenre)
        }
        result.onSuccess { paged ->
            movies = paged.items
            hasMore = paged.hasMore
            isLoading = false
        }.onFailure { err ->
            movies = emptyList()
            hasMore = false
            isLoading = false
            errorMessage = "Lỗi tải dữ liệu từ ${selectedSource.displayName}: ${err.message.orEmpty()}"
        }
    }

    fun loadNextPage() {
        val catId = selectedCatalogId ?: return
        if (isLoadingMore || !hasMore) return
        scope.launch {
            isLoadingMore = true
            val nextPage = currentPage + 1
            runCatching {
                repository.getCatalog(selectedSource, catId, page = nextPage, genre = selectedGenre)
            }.onSuccess { paged ->
                movies = (movies + paged.items).distinctBy { it.uniqueKey }
                currentPage = nextPage
                hasMore = paged.hasMore && paged.items.isNotEmpty()
            }
            isLoadingMore = false
        }
    }

    val activeTab = catalogTabs.firstOrNull { it.id == selectedCatalogId }
    val genres = activeTab?.genres.orEmpty()

    val sourceTagline = when (selectedSource) {
        SourceId.KKPHIM -> "Phim bộ, phim lẻ & hoạt hình tốc độ cao"
        SourceId.VSMOV -> "Kho phim HD sắc nét kèm phụ đề Tiếng Việt"
        SourceId.COBEPHIM -> "Đa máy chủ, thuyết minh & song ngữ chọn lọc"
        SourceId.K20 -> "Hơn 33.800 tựa phim bộ & chiếu rạp cập nhật mỗi ngày"
        SourceId.SHOWBOX -> "Phim chiếu rạp quốc tế 4K & 1080p phụ đề Việt"
        SourceId.KHOPHIM -> "Kho phim tổng hợp Full HD tốc độ ổn định"
        SourceId.SPORT_TV -> "Thể thao trực tiếp & kênh TV 24/7"
    }

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 42.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Kho phim",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = sourceTagline,
                color = CinemaTextMuted,
                fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(10.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 42.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(movieSources) { src ->
                TvFilterChip(
                    label = src.displayName,
                    selected = src == selectedSource,
                    onClick = {
                        if (selectedSource != src) {
                            selectedCatalogId = null
                            selectedGenre = null
                            selectedSource = src
                        }
                    }
                )
            }
        }

        if (catalogTabs.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 42.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(catalogTabs, key = { "${selectedSource.name}_${it.id}" }) { tab ->
                    TvFilterChip(
                        label = tab.title,
                        selected = tab.id == selectedCatalogId && selectedGenre == null,
                        onClick = {
                            selectedGenre = null
                            selectedCatalogId = tab.id
                        }
                    )
                }
            }
        }

        if (genres.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 42.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "genre_all") {
                    TvFilterChip(
                        label = "Tất cả thể loại",
                        selected = selectedGenre == null,
                        onClick = { selectedGenre = null }
                    )
                }
                items(genres.take(24), key = { "${selectedSource.name}_g_${it.slug}" }) { g ->
                    TvFilterChip(
                        label = g.name,
                        selected = selectedGenre == g.slug,
                        onClick = { selectedGenre = g.slug }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        when {
            isLoading -> LoadingState("Đang tải ${selectedSource.displayName}...")
            errorMessage != null -> ErrorRetryState(
                message = errorMessage!!,
                onRetry = {
                    val c = selectedCatalogId
                    selectedCatalogId = null
                    selectedCatalogId = c
                }
            )
            movies.isEmpty() -> EmptyState(
                title = "Không có phim trong mục này",
                subtitle = "Hãy thử chọn danh mục hoặc thể loại khác."
            )
            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 148.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp, start = 42.dp, end = 42.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(
                        items = movies,
                        key = { it.uniqueKey },
                        contentType = { "poster_card" }
                    ) { movie ->
                        PosterMovieCard(
                            movie = movie,
                            onClick = { onOpenDetail(movie) }
                        )
                    }

                    if (hasMore) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "load_more_footer") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(color = Color.White)
                                } else {
                                    TvActionButton(
                                        label = "Tải thêm trang ${currentPage + 1}",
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
