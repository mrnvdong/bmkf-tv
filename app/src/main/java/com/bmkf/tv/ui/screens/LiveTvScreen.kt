package com.bmkf.tv.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.runtime.mutableIntStateOf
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
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.onLeftOpenMenu
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val LIVE_TV_COLUMNS = 4

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiveTvScreen(
    app: BmkfTvApp,
    contentFocusRequester: FocusRequester,
    onRequestOpenMenu: () -> Unit,
    onPlayChannel: (LiveChannel) -> Unit
) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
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
    var selectedGroupIndex by remember { mutableIntStateOf(0) }
    var focusedChannel by remember { mutableStateOf<LiveChannel?>(null) }
    var initialFocused by remember { mutableStateOf(false) }

    val safeGroupIndex = selectedGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
    val activeGroup = groups.getOrNull(safeGroupIndex)
    val channels = activeGroup?.channels.orEmpty()
    val heroChannel = focusedChannel ?: channels.firstOrNull() ?: app.liveTvRepository.defaultStartChannel()
    val heroNowNext = remember(heroChannel, epgMap) {
        heroChannel?.let { app.liveTvRepository.nowNextFor(it) }
    }
    val isScrolled by remember(gridState) {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 28
        }
    }

    LaunchedEffect(Unit) {
        app.liveTvRepository.loadInitialIfNeeded()
    }

    LaunchedEffect(groups.isNotEmpty()) {
        if (groups.isNotEmpty() && !initialFocused) {
            initialFocused = true
            delay(50L)
            runCatching { contentFocusRequester.requestFocus() }
        }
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

    val bringIntoViewSpec = rememberGentleBringIntoViewSpec(topMargin = 34.dp, bottomMargin = 28.dp)

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        AppleTvHeroBackdrop(
            imageUrl = null,
            fallbackTint = Color(0xFF1D1322),
            dimmed = isScrolled,
            modifier = Modifier.fillMaxSize()
        )

        if (!isScrolled && heroChannel != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 48.dp, end = 56.dp)
            ) {
                ChannelLogoBadge(
                    channel = heroChannel,
                    transparentContainer = true,
                    modifier = Modifier.size(width = 120.dp, height = 66.dp)
                )
            }
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(LIVE_TV_COLUMNS),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 38.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                item(span = { GridItemSpan(LIVE_TV_COLUMNS) }, key = "livetv_hero") {
                    val ch = heroChannel
                    val now = heroNowNext?.now
                    val next = heroNowNext?.next
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 152.dp),
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Text(
                            text = ch?.name ?: "Truyền hình Trực tiếp",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(0.62f)
                        )
                        Spacer(Modifier.height(6.dp))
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
                                        now?.formatTimeRange()
                                    ).joinToString("  ·  "),
                                    color = CinemaTextPrimary.copy(alpha = 0.88f),
                                    fontSize = 13.sp,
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
                                color = CinemaTextSecondary.copy(alpha = 0.88f),
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(0.64f)
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.36f)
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
                                text = "Phát sóng trực tiếp 24/7  ·  Đầy đủ VTV · HTV · SCTV · VTVcab · Quốc Tế · Châu Á",
                                color = CinemaTextSecondary.copy(alpha = 0.84f),
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (ch != null) {
                                AppleGlassButton(
                                    text = "Xem trực tiếp",
                                    icon = Icons.Rounded.PlayArrow,
                                    emphasized = true,
                                    modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                                    onClick = { onPlayChannel(ch) }
                                )
                            }
                            AppleGlassButton(
                                text = "Làm mới",
                                icon = Icons.Rounded.Refresh,
                                modifier = if (ch == null) Modifier.onLeftOpenMenu(onRequestOpenMenu) else Modifier,
                                onClick = {
                                    scope.launch {
                                        app.liveTvRepository.refreshPlaylist(force = true)
                                        app.liveTvRepository.refreshEpg(force = true)
                                    }
                                }
                            )
                        }
                    }
                }

                item(span = { GridItemSpan(LIVE_TV_COLUMNS) }, key = "livetv_groups") {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp)
                    ) {
                        itemsIndexed(groups) { idx, group ->
                            val interaction = remember { MutableInteractionSource() }
                            val focused by interaction.collectIsFocusedAsState()
                            val selected = idx == safeGroupIndex
                            LaunchedEffect(focused) {
                                if (focused && (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0)) {
                                    scope.launch { gridState.animateScrollToItem(0) }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .let { if (idx == 0) it.focusRequester(contentFocusRequester).onLeftOpenMenu(onRequestOpenMenu) else it }
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        when {
                                            focused -> Color.White
                                            selected -> CinemaGlassActive
                                            else -> CinemaGlassPill
                                        }
                                    )
                                    .clickable(interactionSource = interaction, indication = null) {
                                        selectedGroupIndex = idx
                                    }
                                    .padding(horizontal = 16.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "${group.title} (${group.channels.size})",
                                    color = when {
                                        focused -> CinemaBackground
                                        selected -> Color.White
                                        else -> CinemaTextSecondary
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (channels.isEmpty()) {
                    item(span = { GridItemSpan(LIVE_TV_COLUMNS) }, key = "livetv_empty") {
                        EmptyState(
                            title = "Chưa có kênh trong nhóm này",
                            subtitle = "Nhấn MENU khi đang xem kênh để lưu vào Yêu thích, hoặc chọn nhóm khác",
                            fillMaxSize = false,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp)
                        )
                    }
                } else {
                    itemsIndexed(channels, key = { idx, ch -> "${activeGroup?.id}_${idx}_${ch.id}" }) { index, channel ->
                        val nowProg = remember(channel.tvgId, epgMap) {
                            app.liveTvRepository.nowNextFor(channel).now
                        }
                        AppleTvChannelCard(
                            channel = channel,
                            nowProgram = nowProg,
                            isFavorite = channel.id in favSet,
                            cardWidth = null,
                            modifier = if (index % LIVE_TV_COLUMNS == 0) {
                                Modifier.onLeftOpenMenu(onRequestOpenMenu)
                            } else Modifier,
                            onFocused = { focusedChannel = channel },
                            onClick = { onPlayChannel(channel) }
                        )
                    }
                }
            }
        }
    }
}
