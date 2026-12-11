package com.bmkf.tv.ui.screens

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
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.storage.LocalStorage
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.PosterMovieCard
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.theme.CinemaTextMuted

@Composable
fun LibraryScreen(
    storage: LocalStorage,
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit = onOpenDetail
) {
    val history by storage.history.collectAsState()
    val favorites by storage.favorites.collectAsState()
    var activeTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 42.dp)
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
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 250.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp, start = 4.dp, end = 4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(history, key = { "hist_${it.movie.uniqueKey}" }) { entry ->
                        ContinueWatchingCard(
                            entry = entry,
                            onClick = { onQuickPlay(entry.movie) }
                        )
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
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 148.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp, start = 4.dp, end = 4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(favorites, key = { "fav_${it.uniqueKey}" }) { movie ->
                        PosterMovieCard(
                            movie = movie,
                            onClick = { onOpenDetail(movie) }
                        )
                    }
                }
            }
        }
    }
}
