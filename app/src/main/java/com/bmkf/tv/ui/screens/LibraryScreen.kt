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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.zIndex
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.SportReminderEntry
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.data.sync.CloudWatchSyncManager
import com.bmkf.tv.ui.components.AppleGlassButton
import com.bmkf.tv.ui.components.AppleTvChannelCard
import com.bmkf.tv.ui.components.CloudWatchSyncDialog
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvConfirmDialog
import com.bmkf.tv.ui.components.TvContextAction
import com.bmkf.tv.ui.components.TvContextActionDialog
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.tvClickableWithMenu
import com.bmkf.tv.ui.components.tvFocusScale
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceElevated
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.TvTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val LIBRARY_COLUMNS = 3
private val LibraryRailShape = RoundedCornerShape(16.dp)
private val LibraryRailItemShape = RoundedCornerShape(10.dp)
private val LibraryStripShape = RoundedCornerShape(13.dp)
private val LibraryCardShape = RoundedCornerShape(13.dp)
private val LibraryRailBg = Color(0xFF0E111A)
private val LibraryStripBg = Color(0xFF10141F)

private data class LibraryRailTab(
    val index: Int,
    val title: String,
    val badge: String,
    val description: String
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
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
    val scope = rememberCoroutineScope()
    val storage = app.storage
    val rawHistory by storage.history.collectAsState()
    val rawFavorites by storage.favorites.collectAsState()
    val favoriteChannelIds by storage.favoriteChannelIds.collectAsState()
    val sportReminders by storage.sportReminders.collectAsState()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val epgMap by app.liveTvRepository.epgByChannel.collectAsState()
    val settings by storage.settings.collectAsState()
    val isSyncingCloud by CloudWatchSyncManager.isSyncing.collectAsState()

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
        favoriteChannelIds.mapNotNull { id ->
            byId[id]?.takeIf { ch -> !settings.hideAdultContent || !AdultContentFilter.isAdultLiveChannel(ch) }
        }
    }

    val safeTab = activeTab.coerceIn(0, 4)
    val sectionGridStates = remember(gridState) {
        listOf(gridState, LazyGridState(), LazyGridState(), LazyGridState())
    }
    val activeGridState = sectionGridStates.getOrElse(safeTab) { gridState }

    var rightPaneHasFocus by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var showCloudSyncModal by remember { mutableStateOf(false) }
    var statusFlash by remember { mutableStateOf<String?>(null) }
    var historyActionItem by remember { mutableStateOf<MovieItem?>(null) }
    var favMovieActionItem by remember { mutableStateOf<MovieItem?>(null) }

    val rightContainerFocusRequester = remember { FocusRequester() }

    LaunchedEffect(statusFlash) {
        if (statusFlash != null) {
            delay(2800L)
            statusFlash = null
        }
    }

    val railTabs = remember(history.size, favorites.size, favoriteChannels.size, sportReminders.size, settings.watchSyncCode) {
        listOf(
            LibraryRailTab(0, "Tiếp tục xem", history.size.toString(), "Phát tiếp đúng giây đang dở · Nhấn giữ OK / MENU để xóa từng phim"),
            LibraryRailTab(1, "Phim đã lưu", favorites.size.toString(), "Tủ phim yêu thích của gia đình · Nhấn giữ OK / MENU để bỏ lưu"),
            LibraryRailTab(2, "Kênh TV yêu thích", favoriteChannels.size.toString(), "Mở nhanh các kênh Truyền hình hay xem · Nhấn giữ OK / MENU để bỏ ghim"),
            LibraryRailTab(3, "Lịch hẹn bóng đá", sportReminders.size.toString(), "Tự nhắc trên góc màn hình 5 phút trước giờ bóng lăn"),
            LibraryRailTab(
                4,
                "Đồng bộ Gia đình",
                if (settings.watchSyncCode.isNotBlank()) "Đã nối" else "6 số",
                "Đồng bộ xem tiếp & yêu thích giữa BMKF TV, BMK TV Home và màn hình xe CarHub VF5"
            )
        )
    }

    val hasRightFocusableItems = when (safeTab) {
        0 -> history.isNotEmpty()
        1 -> favorites.isNotEmpty()
        2 -> favoriteChannels.isNotEmpty()
        3 -> sportReminders.isNotEmpty()
        else -> true
    }

    BackHandler(enabled = rightPaneHasFocus) {
        runCatching { contentFocusRequester.requestFocus() }
    }

    LaunchedEffect(settings.hideAdultContent) {
        if (settings.hideAdultContent) {
            historyActionItem = null
            favMovieActionItem = null
        }
    }

    LaunchedEffect(hasRightFocusableItems) {
        if (!hasRightFocusableItems && rightPaneHasFocus) {
            delay(30L)
            runCatching { contentFocusRequester.requestFocus() }
        }
    }

    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 14.dp, bottomMargin = 20.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(start = 26.dp, end = 26.dp, top = 56.dp, bottom = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(200.dp)
                    .fillMaxHeight()
                    .clip(LibraryRailShape)
                    .background(LibraryRailBg)
                    .border(0.75.dp, CinemaGlassRim, LibraryRailShape)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                railTabs.forEach { tab ->
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    val selected = tab.index == safeTab

                    LaunchedEffect(focused, tab.index, safeTab, rightPaneHasFocus) {
                        if (focused && tab.index != safeTab && !rightPaneHasFocus) {
                            delay(180L)
                            if (!rightPaneHasFocus) {
                                onSelectTab(tab.index)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .then(if (selected) Modifier.focusRequester(contentFocusRequester) else Modifier)
                            .focusProperties {
                                if (hasRightFocusableItems) {
                                    right = rightContainerFocusRequester
                                }
                            }
                            .clip(LibraryRailItemShape)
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
                                shape = LibraryRailItemShape
                            )
                            .clickable(interactionSource = interaction, indication = null) {
                                if (tab.index != safeTab) {
                                    onSelectTab(tab.index)
                                }
                                if (hasRightFocusableItems) {
                                    scope.launch {
                                        delay(40L)
                                        runCatching { rightContainerFocusRequester.requestFocus() }
                                    }
                                }
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (selected && !focused) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(15.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White)
                                )
                                Spacer(Modifier.width(7.dp))
                            }
                            Text(
                                text = tab.title,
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
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = tab.badge,
                            color = when {
                                focused -> CinemaBackground.copy(alpha = 0.75f)
                                tab.index == 4 && settings.watchSyncCode.isNotBlank() -> CinemaLiveGreen
                                selected -> Color.White.copy(alpha = 0.88f)
                                else -> CinemaTextMuted
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            val activeInfo = railTabs[safeTab]
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(LibraryStripShape)
                        .background(LibraryStripBg)
                        .border(0.75.dp, CinemaGlassRim, LibraryStripShape)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeInfo.title,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = statusFlash ?: activeInfo.description,
                            color = if (statusFlash != null) CinemaLiveGreen else CinemaTextSecondary,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (safeTab == 0 && history.isNotEmpty()) {
                        Spacer(Modifier.width(10.dp))
                        TvActionButton(
                            label = "Xóa tất cả",
                            icon = Icons.Rounded.DeleteOutline,
                            primary = false,
                            onClick = { confirmClearHistory = true }
                        )
                    } else if (safeTab == 3 && sportReminders.isNotEmpty()) {
                        Spacer(Modifier.width(10.dp))
                        TvActionButton(
                            label = "Xóa hết hẹn",
                            icon = Icons.Rounded.DeleteOutline,
                            primary = false,
                            onClick = {
                                storage.clearSportReminders()
                                statusFlash = "Đã xóa toàn bộ lịch hẹn bóng đá."
                            }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                when (safeTab) {
                    0 -> {
                        if (history.isEmpty()) {
                            EmptyState(
                                title = "Chưa có phim đang xem dở",
                                subtitle = "Mọi bộ phim bạn xem sẽ tự động lưu tiến độ để phát tiếp đúng giây tại đây.",
                                fillMaxSize = true
                            )
                        } else {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(LIBRARY_COLUMNS),
                                    state = activeGridState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .focusRequester(rightContainerFocusRequester)
                                        .focusGroup()
                                        .onFocusChanged { rightPaneHasFocus = it.hasFocus },
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = history,
                                        key = { _, it -> "hist_${it.movie.uniqueKey}" },
                                        contentType = { _, _ -> "cw_card" }
                                    ) { idx, entry ->
                                        val mod = if (idx % LIBRARY_COLUMNS == 0) {
                                            Modifier.focusProperties { left = contentFocusRequester }
                                        } else Modifier
                                        ContinueWatchingCard(
                                            entry = entry,
                                            modifier = mod,
                                            cardWidth = null,
                                            onMenuOrLongClick = { historyActionItem = entry.movie },
                                            onClick = { onQuickPlay(entry.movie) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        if (favorites.isEmpty()) {
                            EmptyState(
                                title = "Danh sách phim đã lưu đang trống",
                                subtitle = "Mở chi tiết phim bất kỳ hoặc nhấn giữ OK / MENU trên thẻ phim để lưu vào Thư viện.",
                                fillMaxSize = true
                            )
                        } else {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(LIBRARY_COLUMNS),
                                    state = activeGridState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .focusRequester(rightContainerFocusRequester)
                                        .focusGroup()
                                        .onFocusChanged { rightPaneHasFocus = it.hasFocus },
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = favorites,
                                        key = { _, it -> "fav_${it.uniqueKey}" },
                                        contentType = { _, _ -> "movie_card" }
                                    ) { idx, movie ->
                                        val mod = if (idx % LIBRARY_COLUMNS == 0) {
                                            Modifier.focusProperties { left = contentFocusRequester }
                                        } else Modifier
                                        WideFeatureCard(
                                            movie = movie,
                                            modifier = mod,
                                            cardWidth = null,
                                            onMenuOrLongClick = { favMovieActionItem = movie },
                                            onClick = { onOpenDetail(movie) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        if (favoriteChannels.isEmpty()) {
                            EmptyState(
                                title = "Chưa có kênh Truyền hình yêu thích",
                                subtitle = "Nhấn giữ OK / MENU trên kênh bất kỳ ở mục Truyền hình hoặc khi đang xem để ghim vào đây.",
                                fillMaxSize = true
                            )
                        } else {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(LIBRARY_COLUMNS),
                                    state = activeGridState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .focusRequester(rightContainerFocusRequester)
                                        .focusGroup()
                                        .onFocusChanged { rightPaneHasFocus = it.hasFocus },
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = favoriteChannels,
                                        key = { _, it -> "fav_ch_${it.id}" },
                                        contentType = { _, _ -> "tv_card" }
                                    ) { idx, channel ->
                                        val nowProg = remember(channel.id, epgMap) {
                                            app.liveTvRepository.nowNextFor(channel).now
                                        }
                                        val mod = if (idx % LIBRARY_COLUMNS == 0) {
                                            Modifier.focusProperties { left = contentFocusRequester }
                                        } else Modifier
                                        AppleTvChannelCard(
                                            channel = channel,
                                            nowProgram = nowProg,
                                            isFavorite = true,
                                            cardWidth = null,
                                            modifier = mod,
                                            onMenuOrLongClick = {
                                                storage.toggleFavoriteChannel(channel.id)
                                                statusFlash = "Đã bỏ ${channel.name} khỏi Kênh TV yêu thích"
                                            },
                                            onClick = { onPlayChannel(channel) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    3 -> {
                        if (sportReminders.isEmpty()) {
                            EmptyState(
                                title = "Chưa có lịch hẹn bóng đá nào",
                                subtitle = "Ở mục Thể thao, nhấn giữ OK / MENU trên trận đấu sắp diễn ra để đặt nhắc giờ bóng lăn.",
                                fillMaxSize = true
                            )
                        } else {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(LIBRARY_COLUMNS),
                                    state = activeGridState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .focusRequester(rightContainerFocusRequester)
                                        .focusGroup()
                                        .onFocusChanged { rightPaneHasFocus = it.hasFocus },
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = sportReminders,
                                        key = { _, r -> "rem_${r.matchKey}" },
                                        contentType = { _, _ -> "reminder_card" }
                                    ) { idx, rem ->
                                        val mod = if (idx % LIBRARY_COLUMNS == 0) {
                                            Modifier.focusProperties { left = contentFocusRequester }
                                        } else Modifier
                                        SportReminderLibraryCard(
                                            entry = rem,
                                            modifier = mod,
                                            onRemove = {
                                                storage.removeSportReminder(rem.matchKey)
                                                statusFlash = "Đã hủy nhắc trận ${rem.title}"
                                            },
                                            onClick = {
                                                onQuickPlay(
                                                    MovieItem(
                                                        source = SourceId.SPORT_TV,
                                                        id = rem.matchId,
                                                        title = rem.title,
                                                        originTitle = rem.league,
                                                        posterUrl = rem.posterUrl,
                                                        backdropUrl = rem.backdropUrl,
                                                        mediaType = MediaType.TV
                                                    )
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        val hasCode = settings.watchSyncCode.isNotBlank()
                        val lastSyncFormatted = remember(settings.lastWatchSyncEpochMs) {
                            if (settings.lastWatchSyncEpochMs > 0L) {
                                SimpleDateFormat("HH:mm · dd/MM/yyyy", Locale.getDefault())
                                    .format(Date(settings.lastWatchSyncEpochMs))
                            } else "Chưa đồng bộ lần nào"
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(rightContainerFocusRequester)
                                .focusGroup()
                                .onFocusChanged { rightPaneHasFocus = it.hasFocus }
                                .clip(RoundedCornerShape(18.dp))
                                .background(CinemaSurface)
                                .border(1.dp, CinemaBorderSubtle, RoundedCornerShape(18.dp))
                                .padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Column {
                                Text(
                                    text = if (hasCode) "Mã Gia đình đang kết nối: ${settings.watchSyncCode}" else "Chưa gắn Mã Đồng bộ Gia đình (6 số)",
                                    color = if (hasCode) CinemaLiveGreen else Color.White,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Đồng bộ gần nhất: $lastSyncFormatted",
                                    color = CinemaTextSecondary,
                                    fontSize = 13.sp
                                )
                            }

                            Text(
                                text = "Nhập chung 1 mã 6 chữ số trên BMKF TV, BMK TV Home (phòng khách / phòng ngủ) và màn hình xe CarHub VF5 để tự động đồng bộ toàn bộ tiến độ xem phim, tủ phim đã lưu và danh sách kênh TV yêu thích.",
                                color = CinemaTextSecondary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                SyncMetricTile("Phim xem dở", "${history.size} mục", Modifier.weight(1f))
                                SyncMetricTile("Phim đã lưu", "${favorites.size} mục", Modifier.weight(1f))
                                SyncMetricTile("Kênh yêu thích", "${favoriteChannels.size} kênh", Modifier.weight(1f))
                            }

                            Spacer(Modifier.height(4.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (hasCode) {
                                    AppleGlassButton(
                                        text = if (isSyncingCloud) "Đang đồng bộ…" else "Đồng bộ ngay",
                                        icon = Icons.Rounded.Sync,
                                        emphasized = true,
                                        modifier = Modifier.focusProperties { left = contentFocusRequester },
                                        onClick = {
                                            if (!isSyncingCloud) {
                                                scope.launch {
                                                    val res = CloudWatchSyncManager.syncNow(
                                                        storage = storage,
                                                        appLabel = "BMKF TV"
                                                    )
                                                    res.onSuccess { sum ->
                                                        statusFlash = "Đồng bộ mã ${sum.code} thành công (${sum.historyCount} xem dở · ${sum.movieFavoritesCount} phim · ${sum.tvFavoritesCount} kênh)"
                                                    }.onFailure { err ->
                                                        statusFlash = err.message ?: "Không thể đồng bộ lúc này."
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                                AppleGlassButton(
                                    text = if (hasCode) "Đổi / Quản lý mã 6 số" else "Thiết lập mã 6 số ngay",
                                    emphasized = !hasCode,
                                    modifier = if (!hasCode) Modifier.focusProperties { left = contentFocusRequester } else Modifier,
                                    onClick = { showCloudSyncModal = true }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (confirmClearHistory) {
            TvConfirmDialog(
                title = "Xóa toàn bộ lịch sử xem?",
                message = "Toàn bộ ${history.size} bộ phim đang xem dở trong mục Tiếp tục xem sẽ bị xóa khỏi thiết bị này.",
                confirmLabel = "Xóa lịch sử",
                destructive = true,
                onConfirm = {
                    confirmClearHistory = false
                    storage.clearHistory()
                    statusFlash = "Đã xóa lịch sử Tiếp tục xem."
                },
                onDismiss = { confirmClearHistory = false }
            )
        }

        historyActionItem?.let { movie ->
            TvContextActionDialog(
                title = prettifyCardTitle(movie.title),
                subtitle = "Tiếp tục xem",
                actions = listOf(
                    TvContextAction("play", "Phát tiếp ngay"),
                    TvContextAction("detail", "Xem chi tiết & chọn tập"),
                    TvContextAction("remove", "Xóa khỏi Tiếp tục xem", destructive = true)
                ),
                onSelectAction = { act ->
                    historyActionItem = null
                    when (act.id) {
                        "play" -> onQuickPlay(movie)
                        "detail" -> onOpenDetail(movie)
                        "remove" -> {
                            storage.removeFromHistory(movie.uniqueKey)
                            statusFlash = "Đã xóa ${prettifyCardTitle(movie.title)} khỏi Tiếp tục xem"
                        }
                    }
                },
                onDismiss = { historyActionItem = null }
            )
        }

        favMovieActionItem?.let { movie ->
            TvContextActionDialog(
                title = prettifyCardTitle(movie.title),
                subtitle = "Phim đã lưu",
                actions = listOf(
                    TvContextAction("play", "Phát ngay"),
                    TvContextAction("detail", "Xem chi tiết & danh sách tập"),
                    TvContextAction("remove", "Bỏ khỏi Phim đã lưu", destructive = true)
                ),
                onSelectAction = { act ->
                    favMovieActionItem = null
                    when (act.id) {
                        "play" -> onQuickPlay(movie)
                        "detail" -> onOpenDetail(movie)
                        "remove" -> {
                            storage.toggleFavorite(movie)
                            statusFlash = "Đã bỏ ${prettifyCardTitle(movie.title)} khỏi Phim đã lưu"
                        }
                    }
                },
                onDismiss = { favMovieActionItem = null }
            )
        }

        if (showCloudSyncModal) {
            CloudWatchSyncDialog(
                storage = storage,
                appLabel = "BMKF TV",
                onSyncedSummary = { msg -> statusFlash = msg },
                onDismiss = { showCloudSyncModal = false }
            )
        }
    }
}

@Composable
private fun SyncMetricTile(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(CinemaSurfaceElevated)
            .border(1.dp, CinemaBorderSubtle, RoundedCornerShape(13.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(text = title, color = CinemaTextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(2.dp))
        Text(text = value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun SportReminderLibraryCard(
    entry: SportReminderEntry,
    modifier: Modifier = Modifier,
    onRemove: () -> Unit,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 2f else 0f)
            .tvFocusScale(focused = focused, focusedScale = 1.04f)
            .tvClickableWithMenu(
                interactionSource = interaction,
                onClick = onClick,
                onMenuOrLongClick = onRemove
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(LibraryCardShape)
                .background(if (focused) CinemaSurfaceElevated else CinemaSurface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else CinemaBorderSubtle,
                    shape = LibraryCardShape
                )
                .padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = CinemaLiveGreen,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = entry.kickoffText.ifBlank { "ĐÃ HẸN NHẮC" },
                    color = CinemaLiveGreen,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Text(
                text = entry.title,
                color = Color.White,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterStart)
            )

            Text(
                text = "OK Xem  ·  MENU Hủy hẹn",
                color = CinemaTextMuted,
                fontSize = 11.sp,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = entry.title,
            color = if (focused) Color.White else CinemaTextPrimary,
            fontSize = TvTypography.CardTitle,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = entry.league.ifBlank { "Lịch hẹn thể thao" },
            fontSize = TvTypography.CardSubtitle,
            color = CinemaTextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
