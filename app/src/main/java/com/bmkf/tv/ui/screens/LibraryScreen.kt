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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.ui.components.AppleTvChannelCard
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaTextMuted

private const val LIBRARY_COLUMNS = 4

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    app: BmkfTvApp,
    gridState: LazyGridState,
    activeTab: Int,
    onSelectTab: (Int) -> Unit,
    contentFocusRequester: FocusRequester,
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit = onOpenDetail,
    onPlayChannel: (LiveChannel) -> Unit = {}
) {
    val storage = app.storage
    val rawHistory by storage.history.collectAsState()
    val rawFavorites by storage.favorites.collectAsState()
    val favoriteChannelIds by storage.favoriteChannelIds.collectAsState()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val epgMap by app.liveTvRepository.epgByChannel.collectAsState()
    val settings by storage.settings.collectAsState()

    val history = remember(rawHistory, settings.hideAdultContent) {
        rawHistory.filter {
            it.movie.source != SourceId.SPORT_TV &&
                (!settings.hideAdultContent || !AdultContentFilter.isAdultMovie(it.movie))
        }
    }
    val favorites = remember(rawFavorites, settings.hideAdultContent) {
        if (!settings.hideAdultContent) rawFavorites
        else rawFavorites.filterNot { AdultContentFilter.isAdultMovie(it) }
    }
    val favoriteChannels = remember(allChannels, favoriteChannelIds, settings.hideAdultContent) {
        val visible = app.liveTvRepository.visibleChannels(showAll = true)
        val byId = visible.associateBy { it.id }
        favoriteChannelIds.mapNotNull { byId[it] }
    }

    val safeTab = activeTab.coerceIn(0, 2)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 56.dp, bottomMargin = 32.dp)

    CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(LIBRARY_COLUMNS),
            state = gridState,
            contentPadding = PaddingValues(top = 64.dp, start = 36.dp, end = 36.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaBackground)
        ) {
            item(span = { GridItemSpan(LIBRARY_COLUMNS) }, key = "library_header") {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Thư viện Cá nhân",
                                color = Color.White,
                                fontSize = 25.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.4).sp
                            )
                            Text(
                                text = "Phát tiếp đúng giây đã dừng  ·  Phim đã lưu  ·  Kênh Truyền hình yêu thích",
                                color = CinemaTextMuted,
                                fontSize = 12.5.sp
                            )
                        }
                        if (safeTab == 0 && history.isNotEmpty()) {
                            TvActionButton(
                                label = "Xóa lịch sử",
                                icon = Icons.Rounded.DeleteOutline,
                                primary = false,
                                onClick = { storage.clearHistory() }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvFilterChip(
                            label = "Tiếp tục xem (${history.size})",
                            selected = safeTab == 0,
                            modifier = if (safeTab == 0) Modifier.focusRequester(contentFocusRequester) else Modifier,
                            onClick = { onSelectTab(0) }
                        )
                        TvFilterChip(
                            label = "Phim đã lưu (${favorites.size})",
                            selected = safeTab == 1,
                            modifier = if (safeTab == 1) Modifier.focusRequester(contentFocusRequester) else Modifier,
                            onClick = { onSelectTab(1) }
                        )
                        TvFilterChip(
                            label = "Kênh TV yêu thích (${favoriteChannels.size})",
                            selected = safeTab == 2,
                            modifier = if (safeTab == 2) Modifier.focusRequester(contentFocusRequester) else Modifier,
                            onClick = { onSelectTab(2) }
                        )
                    }
                }
            }

            when (safeTab) {
                0 -> {
                    if (history.isEmpty()) {
                        item(span = { GridItemSpan(LIBRARY_COLUMNS) }, key = "empty_history") {
                            EmptyState(
                                title = "Chưa có phim đang xem dở",
                                subtitle = "Mọi bộ phim bạn xem sẽ tự động lưu tiến độ để phát tiếp ngay tại đây.",
                                fillMaxSize = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 64.dp)
                            )
                        }
                    } else {
                        items(history, key = { "hist_${it.movie.uniqueKey}" }) { entry ->
                            ContinueWatchingCard(
                                entry = entry,
                                cardWidth = null,
                                onClick = { onQuickPlay(entry.movie) }
                            )
                        }
                    }
                }

                1 -> {
                    if (favorites.isEmpty()) {
                        item(span = { GridItemSpan(LIBRARY_COLUMNS) }, key = "empty_fav_movies") {
                            EmptyState(
                                title = "Danh sách phim đã lưu đang trống",
                                subtitle = "Mở chi tiết phim bất kỳ và nhấn 'Danh sách' để lưu vào thư viện của bạn.",
                                fillMaxSize = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 64.dp)
                            )
                        }
                    } else {
                        items(favorites, key = { "fav_${it.uniqueKey}" }) { movie ->
                            WideFeatureCard(
                                movie = movie,
                                cardWidth = null,
                                onClick = { onOpenDetail(movie) }
                            )
                        }
                    }
                }

                else -> {
                    if (favoriteChannels.isEmpty()) {
                        item(span = { GridItemSpan(LIBRARY_COLUMNS) }, key = "empty_fav_channels") {
                            EmptyState(
                                title = "Chưa có kênh Truyền hình yêu thích",
                                subtitle = "Khi đang xem Truyền hình, nhấn phím đánh dấu ★ để ghim kênh hay xem vào đây.",
                                fillMaxSize = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 64.dp)
                            )
                        }
                    } else {
                        items(favoriteChannels, key = { "fav_ch_${it.id}" }) { channel ->
                            val nowProg = remember(channel.id, epgMap) {
                                app.liveTvRepository.nowNextFor(channel).now
                            }
                            AppleTvChannelCard(
                                channel = channel,
                                nowProgram = nowProg,
                                isFavorite = true,
                                cardWidth = null,
                                onClick = { onPlayChannel(channel) }
                            )
                        }
                    }
                }
            }
        }
    }
}
