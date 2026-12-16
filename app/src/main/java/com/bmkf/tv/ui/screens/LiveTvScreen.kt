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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.ui.components.AppleGlassButton
import com.bmkf.tv.ui.components.AppleTvChannelCard
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.AppleTvHeroBackdrop
import com.bmkf.tv.ui.components.ChannelLogoBadge
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.HorizontalPillRowFade
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.launch

private const val LIVE_TV_COLUMNS = 4

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiveTvScreen(
    app: BmkfTvApp,
    gridState: LazyGridState,
    selectedGroupIndex: Int,
    onSelectGroupIndex: (Int) -> Unit,
    contentFocusRequester: FocusRequester,
    onPlayChannel: (LiveChannel) -> Unit
) {
    val scope = rememberCoroutineScope()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val epgMap by app.liveTvRepository.epgByChannel.collectAsState()
    val isLoading by app.liveTvRepository.isLoading.collectAsState()
    val error by app.liveTvRepository.errorMessage.collectAsState()
    val settings by app.storage.settings.collectAsState()
    val favoriteIds by app.storage.favoriteChannelIds.collectAsState()
    val favSet = remember(favoriteIds) { favoriteIds.toSet() }

    val groups = remember(allChannels, settings.showAllVmttvChannels, settings.hideAdultContent, favoriteIds) {
        app.liveTvRepository.groupedChannels(settings.showAllVmttvChannels, favoriteIds)
    }
    var focusedChannel by remember { mutableStateOf<LiveChannel?>(null) }

    val safeGroupIndex = selectedGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
    val activeGroup = groups.getOrNull(safeGroupIndex)
    val channels = activeGroup?.channels.orEmpty()
    val heroChannel = focusedChannel ?: channels.firstOrNull() ?: app.liveTvRepository.defaultStartChannel()
    val heroNowNext = remember(heroChannel, epgMap) {
        heroChannel?.let { app.liveTvRepository.nowNextFor(it) }
    }
    val isScrolled by remember(gridState) {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 36
        }
    }

    LaunchedEffect(Unit) {
        app.liveTvRepository.loadInitialIfNeeded()
    }

    if (isLoading && allChannels.isEmpty()) {
        LoadingState("Đang tải danh sách kênh Truyền hình & EPG...")
        return
    }
    if (error != null && allChannels.isEmpty()) {
        ErrorRetryState(
            message = error.orEmpty(),
            onRetry = { scope.launch { app.liveTvRepository.refreshPlaylist(force = true) } }
        )
        return
    }

    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 36.dp)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 54.dp, bottomMargin = 24.dp)

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        AppleTvHeroBackdrop(
            imageUrl = null,
            fallbackTint = Color(0xFF192238),
            dimmed = isScrolled
        )

        CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(LIVE_TV_COLUMNS),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 58.dp, bottom = 34.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                // 1. Cohesive Editorial Broadcast Hero (Channel emblem neatly anchored right inside Hero!)
                item(span = { GridItemSpan(LIVE_TV_COLUMNS) }, key = "livetv_hero") {
                    val ch = heroChannel
                    val now = heroNowNext?.now
                    val next = heroNowNext?.next
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(154.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Text(
                                text = ch?.name ?: "Truyền hình Trực tiếp",
                                color = Color.White,
                                fontSize = 27.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.5).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(5.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AppleTvFormatBadge(text = "LIVE", isLive = true)
                                if (ch != null) {
                                    AppleTvFormatBadge(text = ch.qualityBadge)
                                    Text(
                                        text = listOfNotNull(
                                            "Kênh ${ch.number.toString().padStart(2, '0')}",
                                            ch.curatedGroup,
                                            "${ch.effectiveMirrors.size} nguồn",
                                            now?.formatTimeRange()
                                        ).joinToString("  ·  "),
                                        color = CinemaTextPrimary.copy(alpha = 0.88f),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            if (now != null) {
                                val nextNote = next?.let { "  ·  Tiếp theo ${it.formatStartTime()}: ${it.title}" }.orEmpty()
                                Text(
                                    text = "${now.title}$nextNote",
                                    color = CinemaTextSecondary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(5.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.45f)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.22f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(now.progressFraction().coerceIn(0.05f, 1f))
                                            .fillMaxHeight()
                                            .background(Color.White)
                                    )
                                }
                            } else {
                                Text(
                                    text = "Đầy đủ VTV · HTV · SCTV · VTVcab · Quốc Tế (48) · Châu Á (40)  ·  Tự chuyển luồng khi nghẽn",
                                    color = CinemaTextSecondary,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (ch != null) {
                                    AppleGlassButton(
                                        text = "Xem trực tiếp",
                                        icon = Icons.Rounded.PlayArrow,
                                        emphasized = true,
                                        onClick = { onPlayChannel(ch) }
                                    )
                                }
                                AppleGlassButton(
                                    text = "Làm mới",
                                    icon = Icons.Rounded.Refresh,
                                    onClick = {
                                        scope.launch {
                                            app.liveTvRepository.refreshPlaylist(force = true)
                                            app.liveTvRepository.refreshEpg(force = true)
                                        }
                                    }
                                )
                            }
                        }

                        if (ch != null) {
                            ChannelLogoBadge(
                                channel = ch,
                                transparentContainer = false,
                                modifier = Modifier
                                    .padding(start = 20.dp, bottom = 6.dp)
                                    .size(width = 124.dp, height = 62.dp)
                            )
                        }
                    }
                }

                // 2. Unmistakable 3-State Group Capsules
                item(span = { GridItemSpan(LIVE_TV_COLUMNS) }, key = "livetv_groups") {
                    val groupRowState = rememberLazyListState()
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                        HorizontalPillRowFade(canFadeRight = groupRowState.canScrollForward) {
                            LazyRow(
                                state = groupRowState,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(top = 2.dp, bottom = 2.dp, end = 28.dp)
                            ) {
                                itemsIndexed(groups, key = { _, g -> "grp_${g.id}" }) { idx, group ->
                                    TvFilterChip(
                                        label = "${group.title} (${group.channels.size})",
                                        selected = idx == safeGroupIndex,
                                        modifier = if (idx == safeGroupIndex) Modifier.focusRequester(contentFocusRequester) else Modifier,
                                        onClick = {
                                            focusedChannel = null
                                            onSelectGroupIndex(idx)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. 4-Column Apple TV Broadcast Channel Grid
                if (channels.isEmpty()) {
                    item(span = { GridItemSpan(LIVE_TV_COLUMNS) }, key = "livetv_empty") {
                        EmptyState(
                            title = "Chưa có kênh trong nhóm này",
                            subtitle = "Nhấn MENU khi đang xem kênh để lưu vào Yêu thích, hoặc chọn nhóm khác.",
                            fillMaxSize = false,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp)
                        )
                    }
                } else {
                    itemsIndexed(
                        items = channels,
                        key = { idx, ch -> "${activeGroup?.id}_${idx}_${ch.id}" },
                        contentType = { _, _ -> "tv_channel_16_9" }
                    ) { _, channel ->
                        val nowProg = remember(channel.tvgId, epgMap) {
                            app.liveTvRepository.nowNextFor(channel).now
                        }
                        AppleTvChannelCard(
                            channel = channel,
                            nowProgram = nowProg,
                            isFavorite = channel.id in favSet,
                            cardWidth = null,
                            onFocused = { focusedChannel = channel },
                            onClick = { onPlayChannel(channel) }
                        )
                    }
                }
            }
        }
    }
}
