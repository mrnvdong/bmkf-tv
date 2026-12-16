package com.bmkf.tv.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.data.storage.LocalStorage
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.PosterMovieCard
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.onLeftOpenMenu
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaTextMuted

private const val CW_COLUMNS = 4
private const val FAV_COLUMNS = 6

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    storage: LocalStorage,
    contentFocusRequester: FocusRequester,
    onRequestOpenMenu: () -> Unit,
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit = onOpenDetail
) {
    val rawHistory by storage.history.collectAsState()
    val rawFavorites by storage.favorites.collectAsState()
    val settings by storage.settings.collectAsState()
    val history = remember(rawHistory, settings.hideAdultContent) {
        rawHistory.filter {
            (it.movie.source != SourceId.SPORT_TV || it.durationMs > 0L) &&
                (!settings.hideAdultContent || !AdultContentFilter.isAdultMovie(it.movie))
        }
    }
    val favorites = remember(rawFavorites, settings.hideAdultContent) {
        if (!settings.hideAdultContent) rawFavorites
        else rawFavorites.filterNot { AdultContentFilter.isAdultMovie(it) }
    }
    var activeTab by remember { mutableIntStateOf(0) }
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 16.dp, bottomMargin = 24.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(top = 24.dp, start = 40.dp, end = 40.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Thư viện cá nhân",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Nhấn OK để tiếp tục phát ngay đúng giây đã dừng",
                    color = CinemaTextMuted,
                    fontSize = 12.sp
                )
            }
            if (activeTab == 0 && history.isNotEmpty()) {
                TvActionButton(
                    label = "Xóa lịch sử",
                    icon = Icons.Rounded.DeleteOutline,
                    primary = false,
                    onClick = { storage.clearHistory() }
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvFilterChip(
                label = "Tiếp tục xem (${history.size})",
                selected = activeTab == 0,
                modifier = Modifier
                    .focusRequester(contentFocusRequester)
                    .onLeftOpenMenu(onRequestOpenMenu),
                onClick = { activeTab = 0 }
            )
            TvFilterChip(
                label = "Danh sách đã lưu (${favorites.size})",
                selected = activeTab == 1,
                onClick = { activeTab = 1 }
            )
        }

        Spacer(Modifier.height(16.dp))

        if (activeTab == 0) {
            if (history.isEmpty()) {
                EmptyState(
                    title = "Chưa có phim đang xem",
                    subtitle = "Các phim bạn xem sẽ tự động lưu tiến độ để phát tiếp ngay tại đây."
                )
            } else {
                CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(CW_COLUMNS),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        itemsIndexed(history, key = { _, e -> "hist_${e.movie.uniqueKey}" }) { idx, entry ->
                            ContinueWatchingCard(
                                entry = entry,
                                cardWidth = 208.dp,
                                modifier = if (idx % CW_COLUMNS == 0) {
                                    Modifier.onLeftOpenMenu(onRequestOpenMenu)
                                } else Modifier,
                                onClick = { onQuickPlay(entry.movie) }
                            )
                        }
                    }
                }
            }
        } else {
            if (favorites.isEmpty()) {
                EmptyState(
                    title = "Danh sách trống",
                    subtitle = "Mở chi tiết phim bất kỳ và chọn 'Danh sách' để lưu lại."
                )
            } else {
                CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(FAV_COLUMNS),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        itemsIndexed(favorites, key = { _, m -> "fav_${m.uniqueKey}" }) { idx, movie ->
                            PosterMovieCard(
                                movie = movie,
                                cardWidth = 134.dp,
                                modifier = if (idx % FAV_COLUMNS == 0) {
                                    Modifier.onLeftOpenMenu(onRequestOpenMenu)
                                } else Modifier,
                                onClick = { onOpenDetail(movie) }
                            )
                        }
                    }
                }
            }
        }
    }
}
