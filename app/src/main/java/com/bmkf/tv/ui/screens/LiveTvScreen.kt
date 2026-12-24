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
import androidx.compose.material3.CircularProgressIndicator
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
import com.bmkf.tv.ui.components.tvClickableWithMenu
import com.bmkf.tv.ui.components.tvFocusScale
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.TvTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val LIVE_TV_GRID_COLUMNS = 3
private const val MAX_RAIL_GROUPS = 9
private val RailContainerShape = RoundedCornerShape(16.dp)
private val RailItemShape = RoundedCornerShape(10.dp)
private val ChannelTileShape = RoundedCornerShape(13.dp)
private val ChannelNumShape = RoundedCornerShape(5.dp)
private val ProgressTrackShape = RoundedCornerShape(50)
private val RailPanelBg = Color(0xFF0E111A)
private val EpgStripBg = Color(0xFF10141F)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun LiveTvScreen(
    app: BmkfTvApp,
    gridState: LazyGridState,
    selectedGroupIndex: Int = 0,
    onSelectGroupIndex: (Int) -> Unit = {},
    contentFocusRequester: FocusRequester? = null,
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
        app.liveTvRepository.railGroups(settings.showAllVmttvChannels, favoriteIds).take(MAX_RAIL_GROUPS)
    }

    val safeGroupIndex = selectedGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
    val activeGroup = groups.getOrNull(safeGroupIndex)
    val channels = activeGroup?.channels.orEmpty()

    val focusedChannelState = remember { mutableStateOf<LiveChannel?>(null) }
    val lastChannelByGroup = remember { HashMap<String, String>() }
    val savedScrollByGroup = remember { HashMap<String, Int>() }
    var gridHasFocus by remember { mutableStateOf(false) }
    var isRefreshingManual by remember { mutableStateOf(false) }
    var statusFlash by remember { mutableStateOf<String?>(null) }

    val fallbackRailRequester = remember { FocusRequester() }
    val activeRailFocusRequester = contentFocusRequester ?: fallbackRailRequester
    val gridContainerFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        app.liveTvRepository.loadInitialIfNeeded()
    }

    LaunchedEffect(statusFlash) {
        if (statusFlash != null) {
            delay(2200L)
            statusFlash = null
        }
    }

    LaunchedEffect(groups.size) {
        if (groups.isNotEmpty() && selectedGroupIndex != safeGroupIndex) {
            onSelectGroupIndex(safeGroupIndex)
        }
    }

    LaunchedEffect(activeGroup?.id) {
        val gId = activeGroup?.id ?: return@LaunchedEffect
        val targetScrollIdx = savedScrollByGroup[gId] ?: 0
        runCatching { gridState.scrollToItem(targetScrollIdx.coerceIn(0, (channels.size - 1).coerceAtLeast(0))) }
        val rememberedId = lastChannelByGroup[gId]
        focusedChannelState.value = channels.firstOrNull { it.id == rememberedId } ?: channels.firstOrNull()
    }

    BackHandler(enabled = gridHasFocus && groups.isNotEmpty()) {
        activeGroup?.id?.let { savedScrollByGroup[it] = gridState.firstVisibleItemIndex }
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

    val bringIntoViewSpec = rememberGentleBringIntoViewSpec(topMargin = 14.dp, bottomMargin = 18.dp)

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

                        LaunchedEffect(focused, idx, safeGroupIndex) {
                            if (focused && idx != safeGroupIndex) {
                                delay(180L)
                                activeGroup?.id?.let { savedScrollByGroup[it] = gridState.firstVisibleItemIndex }
                                onSelectGroupIndex(idx)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(35.dp)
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
                                        activeGroup?.id?.let { savedScrollByGroup[it] = gridState.firstVisibleItemIndex }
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
                                            .height(14.dp)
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
                                    fontSize = TvTypography.CardTitle,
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
                            if (!isRefreshingManual) {
                                scope.launch {
                                    isRefreshingManual = true
                                    statusFlash = "Đang cập nhật danh sách kênh & lịch phát sóng…"
                                    app.liveTvRepository.refreshPlaylist(force = true)
                                    app.liveTvRepository.refreshEpg(force = true)
                                    isRefreshingManual = false
                                    statusFlash = "Đã cập nhật danh sách kênh mới nhất"
                                }
                            }
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isRefreshingManual) {
                        CircularProgressIndicator(
                            color = if (refreshFocused) CinemaBackground else Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(13.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Làm mới kênh",
                            tint = if (refreshFocused) CinemaBackground else CinemaTextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = if (isRefreshingManual) "Đang cập nhật…" else "Làm mới kênh",
                        color = if (refreshFocused) CinemaBackground else CinemaTextMuted,
                        fontSize = 12.5.sp,
                        fontWeight = if (refreshFocused) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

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
                    gridHasFocus = gridHasFocus,
                    statusFlash = statusFlash,
                    epgMap = epgMap
                )

                Spacer(Modifier.height(8.dp))

                if (channels.isEmpty()) {
                    EmptyState(
                        title = "Chưa có kênh trong nhóm này",
                        subtitle = "Nhấn giữ OK / MENU trên kênh bất kỳ để lưu Yêu thích, hoặc chọn nhóm khác bên trái",
                        fillMaxSize = true
                    )
                } else {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(LIVE_TV_GRID_COLUMNS),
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
                                val nowProg = remember(channel.tvgId, epgMap) {
                                    app.liveTvRepository.nowNextFor(channel).now
                                }
                                val isLeftColumn = idx % LIVE_TV_GRID_COLUMNS == 0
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
                                    onFocused = {
                                        focusedChannelState.value = channel
                                        activeGroup?.id?.let { lastChannelByGroup[it] = channel.id }
                                    },
                                    onToggleFavorite = {
                                        val added = app.storage.toggleFavoriteChannel(channel.id)
                                        statusFlash = if (added) {
                                            "Đã lưu ${channel.name} vào Kênh yêu thích"
                                        } else {
                                            "Đã bỏ ${channel.name} khỏi Kênh yêu thích"
                                        }
                                    },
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
    gridHasFocus: Boolean,
    statusFlash: String?,
    epgMap: Map<String, List<EpgProgram>>
) {
    var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowTick = System.currentTimeMillis()
        }
    }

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
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(EpgStripBg)
            .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(12.dp))
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        if (statusFlash != null) {
            Text(
                text = statusFlash,
                color = CinemaLiveGreen,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else if (channel != null) {
            AppleTvFormatBadge(text = "Kênh ${channel.number.toString().padStart(2, '0')}")
            Text(
                text = channel.name,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(text = "·", color = CinemaTextMuted, fontSize = 14.sp)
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
                fontSize = 12.5.sp,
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
            text = if (gridHasFocus) "Số 1–9: VTV1–9 · BACK Nhóm · MENU ★" else "Số 1–9: VTV1–9 · OK / → Chọn kênh",
            color = CinemaTextMuted,
            fontSize = 12.sp,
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
    onToggleFavorite: () -> Unit,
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
            .zIndex(if (focused) 2f else 0f)
            .tvFocusScale(focused = focused, focusedScale = 1.03f, durationMillis = 85)
            .clip(ChannelTileShape)
            .background(if (focused) CinemaSurfaceFocused else CinemaSurface)
            .border(
                width = if (focused) 2.5.dp else 0.75.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = ChannelTileShape
            )
            .tvClickableWithMenu(
                interactionSource = interaction,
                onClick = onClick,
                onMenuOrLongClick = onToggleFavorite
            )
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
                modifier = Modifier.size(width = 52.dp, height = 36.dp)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(ChannelNumShape)
                            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.07f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = channel.number.toString().padStart(2, '0'),
                            color = if (focused) Color.White else CinemaTextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = channel.name,
                        color = Color.White,
                        fontSize = TvTypography.CardTitle,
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
                    color = if (focused) CinemaTextPrimary.copy(alpha = 0.90f) else CinemaTextSecondary,
                    fontSize = TvTypography.CardSubtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (nowProgram != null) {
            LeafEpgProgressBar(
                program = nowProgram,
                focused = focused,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun LeafEpgProgressBar(
    program: EpgProgram,
    focused: Boolean,
    modifier: Modifier = Modifier
) {
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(program.startEpochMs, program.endEpochMs) {
        while (true) {
            delay(60_000L)
            tick = System.currentTimeMillis()
        }
    }
    val fraction = remember(program, tick) { program.progressFraction(tick).coerceIn(0.05f, 1f) }
    Box(
        modifier = modifier
            .height(2.5.dp)
            .clip(ProgressTrackShape)
            .background(Color.White.copy(alpha = 0.14f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(if (focused) Color.White else Color.White.copy(alpha = 0.72f))
        )
    }
}
