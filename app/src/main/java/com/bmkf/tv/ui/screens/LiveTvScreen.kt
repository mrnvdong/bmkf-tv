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
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.EpgProgram
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.ChannelLogoBadge
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val LIVE_TV_COLUMNS = 3
private val RailContainerShape = RoundedCornerShape(16.dp)
private val RailItemShape = RoundedCornerShape(10.dp)
private val ChannelTileShape = RoundedCornerShape(13.dp)
private val ProgressTrackShape = RoundedCornerShape(50)
private val RailPanelBg = Color(0xFF0E111A)
private val EpgStripBg = Color(0xFF10141F)

/**
 * 10-Foot TV Live Broadcast Browser (Gemini × Muse Hardened Blueprint):
 * - Non-lazy fixed 186dp Left Rail with <= 9 logical groups (9×38dp + spacing = 358dp, always fits 480dp-540dp
 *   without scrolling — every FocusRequester is guaranteed attached, zero relayout!)
 * - Structured-concurrency 180ms focus dwell (auto-cancels immediately on unfocus/Right/Up/dispose!)
 * - Scoped EPG Status Strip (reads focused channel state internally -> zero full-screen recomposition on D-pad move!)
 * - 3-column high-density horizontal EPG cards (15-18 channels visible at 3m, graphicsLayer only on focused tile, 0 blur)
 * - 3-key group switching from anywhere in the grid: BACK -> Down -> Right!
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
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
        app.liveTvRepository.railGroups(settings.showAllVmttvChannels, favoriteIds)
    }

    val safeGroupIndex = selectedGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
    val activeGroup = groups.getOrNull(safeGroupIndex)
    val channels = activeGroup?.channels.orEmpty()

    // Single global 60s clock for EPG progress bars (zero per-card timers!)
    var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowTick = System.currentTimeMillis()
        }
    }

    // Isolated state holder read ONLY by LiveTvEpgStatusStrip so D-pad moves never recompose Rail or Grid!
    val focusedChannelState = remember { mutableStateOf<LiveChannel?>(null) }
    var gridHasFocus by remember { mutableStateOf(false) }

    val activeRailFocusRequester = contentFocusRequester
    // Always attached to the LazyVerticalGrid focusGroup container -> never uninitialized on scroll!
    val gridContainerFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        app.liveTvRepository.loadInitialIfNeeded()
    }

    LaunchedEffect(groups.size) {
        if (groups.isNotEmpty() && selectedGroupIndex != safeGroupIndex) {
            onSelectGroupIndex(safeGroupIndex)
        }
    }

    LaunchedEffect(activeGroup?.id) {
        runCatching { gridState.scrollToItem(0) }
        focusedChannelState.value = channels.firstOrNull()
    }

    // Pressing BACK anywhere inside the channel grid returns focus immediately to the active Rail item!
    BackHandler(enabled = gridHasFocus && groups.isNotEmpty()) {
        runCatching { activeRailFocusRequester.requestFocus() }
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

    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 14.dp, bottomMargin = 18.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(start = 26.dp, end = 26.dp, top = 58.dp, bottom = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Fixed Non-Lazy 186dp Left Rail (<= 9 items, always composed, fits even 480dp!)
            Column(
                modifier = Modifier
                    .width(186.dp)
                    .fillMaxHeight()
                    .clip(RailContainerShape)
                    .background(RailPanelBg)
                    .border(0.75.dp, CinemaGlassRim, RailContainerShape)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    groups.forEachIndexed { idx, group ->
                        val interaction = remember { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        val selected = idx == safeGroupIndex

                        // Structured concurrency: cancels automatically the instant focus leaves this item!
                        LaunchedEffect(focused, idx, safeGroupIndex) {
                            if (focused && idx != safeGroupIndex) {
                                delay(180L)
                                onSelectGroupIndex(idx)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .then(if (selected) Modifier.focusRequester(activeRailFocusRequester) else Modifier)
                                .focusProperties {
                                    if (channels.isNotEmpty()) {
                                        right = gridContainerFocusRequester
                                    }
                                }
                                .clip(RailItemShape)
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
                                    shape = RailItemShape
                                )
                                .clickable(interactionSource = interaction, indication = null) {
                                    if (idx != safeGroupIndex) {
                                        onSelectGroupIndex(idx)
                                    }
                                    scope.launch {
                                        delay(40L)
                                        runCatching { gridContainerFocusRequester.requestFocus() }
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
                                            .clip(ProgressTrackShape)
                                            .background(Color.White)
                                    )
                                    Spacer(Modifier.width(7.dp))
                                }
                                Text(
                                    text = group.title,
                                    color = when {
                                        focused -> CinemaBackground
                                        selected -> Color.White
                                        else -> CinemaTextSecondary
                                    },
                                    fontSize = 14.5.sp,
                                    fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = group.channels.size.toString(),
                                color = when {
                                    focused -> CinemaBackground.copy(alpha = 0.72f)
                                    selected -> Color.White.copy(alpha = 0.85f)
                                    else -> CinemaTextMuted
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(CinemaBorderSubtle)
                )
                Spacer(Modifier.height(5.dp))

                // Quiet Refresh button anchored safely at foot of Rail (never blocks channel grid Up/Down)
                val refreshInteraction = remember { MutableInteractionSource() }
                val refreshFocused by refreshInteraction.collectIsFocusedAsState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .focusProperties {
                            if (channels.isNotEmpty()) {
                                right = gridContainerFocusRequester
                            }
                            down = FocusRequester.Cancel
                        }
                        .clip(RailItemShape)
                        .background(if (refreshFocused) Color.White else Color.Transparent)
                        .clickable(interactionSource = refreshInteraction, indication = null) {
                            scope.launch {
                                app.liveTvRepository.refreshPlaylist(force = true)
                                app.liveTvRepository.refreshEpg(force = true)
                            }
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Làm mới kênh",
                        tint = if (refreshFocused) CinemaBackground else CinemaTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Làm mới kênh",
                        color = if (refreshFocused) CinemaBackground else CinemaTextMuted,
                        fontSize = 12.sp,
                        fontWeight = if (refreshFocused) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            // 2. Right Broadcast Pane: Scoped EPG Status Strip + 3-Column EPG Channel Grid
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                LiveTvEpgStatusStrip(
                    app = app,
                    focusedChannelState = focusedChannelState,
                    fallbackChannel = channels.firstOrNull() ?: app.liveTvRepository.defaultStartChannel(),
                    groupTitle = activeGroup?.title.orEmpty(),
                    channelCount = channels.size,
                    epgMap = epgMap,
                    nowTick = nowTick
                )

                Spacer(Modifier.height(9.dp))

                if (channels.isEmpty()) {
                    EmptyState(
                        title = "Chưa có kênh trong nhóm này",
                        subtitle = "Nhấn MENU khi đang xem kênh để thêm vào Yêu thích, hoặc chọn nhóm khác bên trái.",
                        fillMaxSize = true
                    )
                } else {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(LIVE_TV_COLUMNS),
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(gridContainerFocusRequester)
                                .focusGroup()
                                .onFocusChanged { gridHasFocus = it.hasFocus },
                            contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp, start = 4.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            itemsIndexed(
                                items = channels,
                                key = { _, ch -> ch.id },
                                contentType = { _, _ -> "live_tv_tile_3col" }
                            ) { idx, channel ->
                                val nowProg = remember(channel.tvgId, epgMap, nowTick) {
                                    app.liveTvRepository.nowNextFor(channel, nowTick).now
                                }
                                val isLeftColumn = idx % LIVE_TV_COLUMNS == 0
                                val tileModifier = if (isLeftColumn) {
                                    Modifier.focusProperties { left = activeRailFocusRequester }
                                } else {
                                    Modifier
                                }

                                LiveTvCompactChannelCard(
                                    channel = channel,
                                    nowProgram = nowProg,
                                    isFavorite = channel.id in favSet,
                                    modifier = tileModifier,
                                    onFocused = { focusedChannelState.value = channel },
                                    onClick = { onPlayChannel(channel) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTvEpgStatusStrip(
    app: BmkfTvApp,
    focusedChannelState: MutableState<LiveChannel?>,
    fallbackChannel: LiveChannel?,
    groupTitle: String,
    channelCount: Int,
    epgMap: Map<String, List<EpgProgram>>,
    nowTick: Long
) {
    val rawFocused = focusedChannelState.value
    var debouncedChannel by remember(fallbackChannel?.id) { mutableStateOf(rawFocused ?: fallbackChannel) }
    LaunchedEffect(rawFocused?.id, fallbackChannel?.id) {
        val target = rawFocused ?: fallbackChannel
        if (rawFocused != null) delay(120L)
        debouncedChannel = target
    }

    val channel = debouncedChannel ?: fallbackChannel
    val nowNext = remember(channel?.id, epgMap, nowTick) {
        channel?.let { app.liveTvRepository.nowNextFor(it, nowTick) }
    }
    val nowProgram = nowNext?.now
    val nextProgram = nowNext?.next

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(EpgStripBg)
            .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(12.dp))
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        if (channel != null) {
            AppleTvFormatBadge(text = "Kênh ${channel.number.toString().padStart(2, '0')}")
            Text(
                text = channel.name,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "·",
                color = CinemaTextMuted,
                fontSize = 14.sp
            )
            val epgLine = when {
                nowProgram != null && nextProgram != null ->
                    "${nowProgram.formatTimeRange()} ${nowProgram.title}  ·  Tiếp ${nextProgram.formatStartTime()}: ${nextProgram.title}"
                nowProgram != null ->
                    "${nowProgram.formatTimeRange()}  ${nowProgram.title}"
                else ->
                    "$groupTitle ($channelCount kênh)  ·  ${channel.effectiveMirrors.size} nguồn dự phòng"
            }
            Text(
                text = epgLine,
                color = CinemaTextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Text(
                text = "$groupTitle ($channelCount kênh)",
                color = CinemaTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            text = "BACK Đổi nhóm  ·  OK Xem",
            color = CinemaTextMuted,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun LiveTvCompactChannelCard(
    channel: LiveChannel,
    nowProgram: EpgProgram?,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    LaunchedEffect(focused) {
        if (focused) onFocused()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
            .then(
                if (focused) {
                    Modifier
                        .zIndex(2f)
                        .graphicsLayer {
                            scaleX = 1.03f
                            scaleY = 1.03f
                        }
                } else {
                    Modifier
                }
            )
            .clip(ChannelTileShape)
            .background(if (focused) CinemaSurfaceFocused else CinemaSurface)
            .border(
                width = if (focused) 2.5.dp else 0.75.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = ChannelTileShape
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = if (nowProgram != null) 9.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            ChannelLogoBadge(
                channel = channel,
                transparentContainer = true,
                modifier = Modifier.size(width = 54.dp, height = 36.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = channel.name,
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isFavorite) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = CinemaGold,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = nowProgram?.title ?: channel.curatedGroup,
                    color = if (focused) CinemaTextPrimary.copy(alpha = 0.9f) else CinemaTextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (nowProgram != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .height(2.5.dp)
                    .clip(ProgressTrackShape)
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(nowProgram.progressFraction().coerceIn(0.05f, 1f))
                        .fillMaxHeight()
                        .background(if (focused) Color.White else Color.White.copy(alpha = 0.72f))
                )
            }
        }
    }
}
