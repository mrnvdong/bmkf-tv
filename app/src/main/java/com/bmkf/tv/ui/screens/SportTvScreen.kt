package com.bmkf.tv.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.SportReminderEntry
import com.bmkf.tv.data.source.FreeGlobalSportsCatalog
import com.bmkf.tv.data.source.SportMatchMerger
import com.bmkf.tv.ui.components.AppleTvChannelCard
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.AppleTvHeroBackdrop
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.TvContextAction
import com.bmkf.tv.ui.components.TvContextActionDialog
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberChannelLogoRequest
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberThumbRequest
import com.bmkf.tv.ui.components.stripDecorativeEmojis
import com.bmkf.tv.ui.components.tvClickableWithMenu
import com.bmkf.tv.ui.components.tvFocusScale
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.TvTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SPORT_GRID_COLUMNS = 3
private const val RAIL_ID_VN_247 = "__sport_vn_247__"
private const val RAIL_ID_FAST_247 = "__sport_fast_247__"
private const val SPORTZX_PACKAGE = "com.sportzx.live"

private val SportRailShape = RoundedCornerShape(16.dp)
private val SportRailItemShape = RoundedCornerShape(10.dp)
private val SportStripShape = RoundedCornerShape(13.dp)
private val SportMatchCardShape = RoundedCornerShape(13.dp)
private val SportRailBg = Color(0xD90E111A)
private val SportStripBg = Color(0xE010141F)

private val SportCardGradient = Brush.linearGradient(
    listOf(Color(0xFF12231E), Color(0xFF101520))
)
private val SportCardFocusedGradient = Brush.linearGradient(
    listOf(Color(0xFF1A312A), Color(0xFF171E2E))
)

private data class SportRailEntry(
    val id: String,
    val label: String,
    val countBadge: String = ""
)

private fun cleanSportTabLabel(raw: String): String =
    stripDecorativeEmojis(raw)
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifBlank { raw }

private fun compactSportRailLabel(raw: String): String =
    cleanSportTabLabel(raw)
        .replace(Regex("""\s*[•·]\s*Bóng đá$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*[•·]\s*Trực tiếp$""", RegexOption.IGNORE_CASE), "")
        .replace("Thể thao Quốc tế 24/7", "Quốc tế FAST 24/7")
        .trim()

private fun extractClubMonogram(teamName: String): String {
    val lettersOnly = teamName.filter { it.isLetterOrDigit() || it == ' ' }.trim()
    val words = lettersOnly.split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        words.size >= 2 -> (words[0].take(1) + words[1].take(2)).uppercase()
        lettersOnly.isNotBlank() -> lettersOnly.take(3).uppercase()
        else -> "FC"
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun SportTvScreen(
    app: BmkfTvApp,
    gridState: LazyGridState,
    selectedTabId: String?,
    onSelectTabId: (String?) -> Unit,
    contentFocusRequester: FocusRequester,
    initialSearchQuery: String? = null,
    onPlayLive: (PlayerLaunchPayload) -> Unit,
    onPlayLiveChannel: (LiveChannel) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allLiveChannels by app.liveTvRepository.allChannels.collectAsState()
    val epgMap by app.liveTvRepository.epgByChannel.collectAsState()
    val favoriteChannelIds by app.storage.favoriteChannelIds.collectAsState()
    val favChannelSet = remember(favoriteChannelIds) { favoriteChannelIds.toSet() }
    val reminders by app.storage.sportReminders.collectAsState()
    val remindedKeys = remember(reminders) { reminders.map { it.matchKey }.toSet() }

    val sportzXLaunchIntent = remember(context) {
        runCatching {
            context.packageManager.getLeanbackLaunchIntentForPackage(SPORTZX_PACKAGE)
                ?: context.packageManager.getLaunchIntentForPackage(SPORTZX_PACKAGE)
        }.getOrNull()
    }
    val globalFastSportChannels = remember(allLiveChannels) {
        allLiveChannels.filter { it.curatedGroup == VmtTvParser.GROUP_GLOBAL_SPORTS }
    }
    val vnSport247Channels = remember(allLiveChannels) {
        allLiveChannels.filter { ch ->
            !ch.isDuplicateContent && (
                ch.curatedGroup == VmtTvParser.GROUP_TV360_SPORT ||
                    ch.id == "htvthethao" ||
                    ch.id.startsWith("onsport") ||
                    ch.id.startsWith("onfoot") ||
                    ch.id.startsWith("ongolf")
                )
        }.take(24)
    }

    var catalogTabs by remember { mutableStateOf<List<CatalogTab>>(emptyList()) }
    var items by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusFlash by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var launchingId by remember { mutableStateOf<String?>(null) }
    var gridHasFocus by remember { mutableStateOf(false) }

    val focusedMatchState = remember { mutableStateOf<MovieItem?>(null) }
    var settledBackdropUrl by remember { mutableStateOf<String?>(null) }
    var menuMatch by remember { mutableStateOf<MovieItem?>(null) }
    var menuResolvedDetail by remember { mutableStateOf<MovieDetail?>(null) }
    var isResolvingMenuServers by remember { mutableStateOf(false) }

    val gridContainerFocusRequester = remember { FocusRequester() }

    val railEntries = remember(catalogTabs, vnSport247Channels.size, globalFastSportChannels.size) {
        buildList {
            val eligible = catalogTabs
                .filterNot { it.id.contains("fast", ignoreCase = true) && globalFastSportChannels.isNotEmpty() }
            val seenBroadcasters = HashSet<String>()
            val primaryTabs = ArrayList<CatalogTab>(8)
            for (tab in eligible) {
                if (primaryTabs.size >= 8) break
                val prefix = if (tab.id.startsWith("all|")) tab.id else tab.id.substringBefore('|')
                if (seenBroadcasters.add(prefix)) {
                    primaryTabs += tab
                }
            }
            primaryTabs.forEach { tab ->
                add(SportRailEntry(id = tab.id, label = compactSportRailLabel(tab.title)))
            }
            if (vnSport247Channels.isNotEmpty()) {
                add(SportRailEntry(id = RAIL_ID_VN_247, label = "Kênh Thể thao VN", countBadge = vnSport247Channels.size.toString()))
            }
            if (globalFastSportChannels.isNotEmpty()) {
                add(SportRailEntry(id = RAIL_ID_FAST_247, label = "Kênh Quốc tế 24/7", countBadge = globalFastSportChannels.size.toString()))
            }
        }
    }

    val activeRailId = remember(selectedTabId, railEntries) {
        selectedTabId?.takeIf { id -> railEntries.any { it.id == id } }
            ?: railEntries.firstOrNull()?.id
    }
    val isChannelRailMode = activeRailId == RAIL_ID_VN_247 || activeRailId == RAIL_ID_FAST_247
    val activeChannels247 = when (activeRailId) {
        RAIL_ID_VN_247 -> vnSport247Channels
        RAIL_ID_FAST_247 -> globalFastSportChannels
        else -> emptyList()
    }

    LaunchedEffect(statusFlash) {
        if (statusFlash != null) {
            delay(3200L)
            statusFlash = null
        }
    }

    LaunchedEffect(focusedMatchState.value?.uniqueKey) {
        val m = focusedMatchState.value ?: return@LaunchedEffect
        delay(150L)
        val candidate = m.backdropUrl.ifBlank { m.posterUrl }
        val isSmallBadge = candidate.contains("/team/", true) ||
            candidate.contains("/badges/", true) ||
            candidate.contains("logo", true) ||
            candidate.contains("imgts.", true) ||
            candidate.contains("vnres.co", true) ||
            candidate.contains("cltvap.cc", true)
        settledBackdropUrl = if (isSmallBadge) null else candidate.takeIf { it.isNotBlank() }
    }

    LaunchedEffect(refreshTick) {
        val loadedTabs = runCatching {
            app.repository.getCatalogTabs(SourceId.SPORT_TV)
        }.getOrDefault(emptyList())
        catalogTabs = loadedTabs
        if (selectedTabId == null) {
            onSelectTabId(loadedTabs.firstOrNull()?.id ?: RAIL_ID_VN_247)
        }
    }

    LaunchedEffect(activeRailId, refreshTick, initialSearchQuery) {
        val tabId = activeRailId ?: return@LaunchedEffect
        if (tabId == RAIL_ID_VN_247 || tabId == RAIL_ID_FAST_247) {
            isLoading = false
            errorMessage = null
            return@LaunchedEffect
        }
        isLoading = true
        errorMessage = null
        val res = runCatching {
            if (!initialSearchQuery.isNullOrBlank()) {
                app.repository.provider(SourceId.SPORT_TV).search(initialSearchQuery, 1)
            } else {
                app.repository.getCatalog(
                    sourceId = SourceId.SPORT_TV,
                    catalogId = tabId,
                    page = 1,
                    bypassCache = refreshTick > 0
                ).items
            }
        }
        res.onSuccess { list ->
            val deduped = list.distinctBy { it.uniqueKey }
            items = deduped
            focusedMatchState.value = deduped.firstOrNull()
            isLoading = false
        }.onFailure { err ->
            if (err is kotlinx.coroutines.CancellationException) throw err
            items = emptyList()
            errorMessage = "Không tải được lịch thi đấu: ${err.message.orEmpty()}"
            isLoading = false
        }
    }

    fun toggleReminderForMatch(match: MovieItem) {
        val sig = SportMatchMerger.canonicalMatchSignature(
            title = match.title,
            kickoffHint = match.episodeCurrent.ifBlank { match.originTitle }
        )
        val kickoffMs = SportMatchMerger.parseKickoffEpochMs(
            match.episodeCurrent.ifBlank { match.originTitle }
        )
        val added = app.storage.toggleSportReminder(
            SportReminderEntry(
                matchKey = sig,
                matchId = match.id,
                title = prettifyCardTitle(match.title),
                league = match.originTitle,
                posterUrl = match.posterUrl,
                backdropUrl = match.backdropUrl,
                kickoffText = match.episodeCurrent.ifBlank { match.quality },
                kickoffEpochMs = kickoffMs
            )
        )
        statusFlash = if (added) {
            "Đã đặt nhắc giờ bóng lăn: ${prettifyCardTitle(match.title)}"
        } else {
            "Đã hủy nhắc trận: ${prettifyCardTitle(match.title)}"
        }
    }

    fun launchMatch(match: MovieItem, preferredServerIndex: Int = 0) {
        if (FreeGlobalSportsCatalog.isFastItemId(match.id)) {
            val rawId = FreeGlobalSportsCatalog.rawChannelIdFromSportId(match.id)
            val liveCh = allLiveChannels.firstOrNull { it.id == rawId }
            if (liveCh != null) {
                onPlayLiveChannel(liveCh)
                return
            }
        }
        if (launchingId != null) return
        launchingId = match.uniqueKey
        statusFlash = "Đang kết nối luồng trực tiếp tốc độ cao nhất…"
        scope.launch {
            runCatching { app.repository.getMovieDetail(match) }
                .onSuccess { detail ->
                    launchingId = null
                    statusFlash = null
                    val servers = detail.servers.ifEmpty {
                        listOf(
                            EpisodeServer(
                                serverName = "Trực tiếp",
                                episodes = listOf(EpisodeItem(id = match.id, name = match.title))
                            )
                        )
                    }
                    val safeSrv = preferredServerIndex.coerceIn(0, (servers.size - 1).coerceAtLeast(0))
                    onPlayLive(
                        PlayerLaunchPayload(
                            movie = detail.item,
                            servers = servers,
                            initialServerIndex = safeSrv,
                            initialEpisodeIndex = 0
                        )
                    )
                }
                .onFailure {
                    launchingId = null
                    statusFlash = "Trận đấu chưa lên sóng hoặc đang cập nhật luồng — bạn có thể nhấn MENU để đặt nhắc bóng lăn."
                }
        }
    }

    fun openMatchBroadcasterMenu(match: MovieItem) {
        menuMatch = match
        menuResolvedDetail = null
        isResolvingMenuServers = false
        if (!FreeGlobalSportsCatalog.isFastItemId(match.id)) {
            isResolvingMenuServers = true
            scope.launch {
                val detail = runCatching { app.repository.getMovieDetail(match) }.getOrNull()
                if (menuMatch?.uniqueKey == match.uniqueKey) {
                    menuResolvedDetail = detail
                    isResolvingMenuServers = false
                }
            }
        }
    }

    BackHandler(enabled = gridHasFocus && railEntries.isNotEmpty()) {
        runCatching { contentFocusRequester.requestFocus() }
    }

    val isScrolled by remember(gridState) {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 36
        }
    }
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 14.dp, bottomMargin = 20.dp)
    val hasRightContent = if (isChannelRailMode) activeChannels247.isNotEmpty() else items.isNotEmpty()

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        AppleTvHeroBackdrop(
            imageUrl = if (isChannelRailMode) null else settledBackdropUrl,
            fallbackTint = Color(0xFF0F261D),
            dimmed = isScrolled,
            stageHeight = 286.dp
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 26.dp, end = 26.dp, top = 56.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(192.dp)
                    .fillMaxHeight()
                    .clip(SportRailShape)
                    .background(SportRailBg)
                    .border(0.75.dp, CinemaGlassRim, SportRailShape)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    railEntries.forEach { entry ->
                        val interaction = remember { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        val selected = entry.id == activeRailId

                        LaunchedEffect(focused, entry.id, activeRailId, gridHasFocus) {
                            if (focused && entry.id != activeRailId && !gridHasFocus) {
                                delay(180L)
                                if (!gridHasFocus) {
                                    onSelectTabId(entry.id)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                                .then(if (selected) Modifier.focusRequester(contentFocusRequester) else Modifier)
                                .focusProperties {
                                    if (hasRightContent) {
                                        right = gridContainerFocusRequester
                                    }
                                }
                                .clip(SportRailItemShape)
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
                                    shape = SportRailItemShape
                                )
                                .clickable(interactionSource = interaction, indication = null) {
                                    if (entry.id != activeRailId) {
                                        onSelectTabId(entry.id)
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
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.White)
                                    )
                                    Spacer(Modifier.width(7.dp))
                                }
                                Text(
                                    text = entry.label,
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
                            if (entry.countBadge.isNotBlank()) {
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = entry.countBadge,
                                    color = if (focused) CinemaBackground.copy(alpha = 0.72f) else CinemaTextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(CinemaBorderSubtle)
                )
                Spacer(Modifier.height(4.dp))

                val refreshInteraction = remember { MutableInteractionSource() }
                val refreshFocused by refreshInteraction.collectIsFocusedAsState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(31.dp)
                        .then(if (railEntries.isEmpty()) Modifier.focusRequester(contentFocusRequester) else Modifier)
                        .focusProperties {
                            if (hasRightContent) right = gridContainerFocusRequester
                            if (sportzXLaunchIntent == null) down = FocusRequester.Cancel
                        }
                        .clip(SportRailItemShape)
                        .background(if (refreshFocused) Color.White else Color.Transparent)
                        .clickable(interactionSource = refreshInteraction, indication = null) {
                            statusFlash = "Đang làm mới lịch thi đấu từ 5 nhà đài BLV…"
                            refreshTick++
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = if (refreshFocused) CinemaBackground else CinemaTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Cập nhật lịch đấu",
                        color = if (refreshFocused) CinemaBackground else CinemaTextMuted,
                        fontSize = 12.5.sp,
                        fontWeight = if (refreshFocused) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }

                if (sportzXLaunchIntent != null) {
                    val sxInteraction = remember { MutableInteractionSource() }
                    val sxFocused by sxInteraction.collectIsFocusedAsState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(31.dp)
                            .focusProperties {
                                if (hasRightContent) right = gridContainerFocusRequester
                                down = FocusRequester.Cancel
                            }
                            .clip(SportRailItemShape)
                            .background(if (sxFocused) Color.White else Color.Transparent)
                            .clickable(interactionSource = sxInteraction, indication = null) {
                                runCatching {
                                    context.startActivity(
                                        Intent(sportzXLaunchIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = if (sxFocused) CinemaBackground else CinemaTextMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Mở app SportzX",
                            color = if (sxFocused) CinemaBackground else CinemaTextMuted,
                            fontSize = 12.5.sp,
                            fontWeight = if (sxFocused) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                SportFocusedSpotlightStrip(
                    focusedMatchState = focusedMatchState,
                    fallbackMatch = items.firstOrNull(),
                    sectionLabel = railEntries.firstOrNull { it.id == activeRailId }?.label ?: "Thể thao Trực tiếp",
                    isChannelMode = isChannelRailMode,
                    channelCount = activeChannels247.size,
                    matchCount = items.size,
                    statusFlash = statusFlash,
                    gridHasFocus = gridHasFocus
                )

                Spacer(Modifier.height(9.dp))

                if (isChannelRailMode) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(SPORT_GRID_COLUMNS),
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(gridContainerFocusRequester)
                                .focusGroup()
                                .onFocusChanged { gridHasFocus = it.hasFocus },
                            contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp, start = 4.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(13.dp)
                        ) {
                            itemsIndexed(
                                items = activeChannels247,
                                key = { _, ch -> "${activeRailId}_${ch.id}" },
                                contentType = { _, _ -> "sport_channel_247" }
                            ) { idx, ch ->
                                val nowProg = remember(ch.tvgId, ch.id, epgMap) {
                                    app.liveTvRepository.nowNextFor(ch).now
                                }
                                val isLeftCol = idx % SPORT_GRID_COLUMNS == 0
                                val mod = if (isLeftCol) {
                                    Modifier.focusProperties { left = contentFocusRequester }
                                } else Modifier
                                AppleTvChannelCard(
                                    channel = ch,
                                    nowProgram = nowProg,
                                    isFavorite = ch.id in favChannelSet,
                                    cardWidth = null,
                                    modifier = mod,
                                    onMenuOrLongClick = {
                                        val added = app.storage.toggleFavoriteChannel(ch.id)
                                        statusFlash = if (added) "Đã lưu ${ch.name} vào Kênh yêu thích" else "Đã bỏ ${ch.name} khỏi Kênh yêu thích"
                                    },
                                    onClick = { onPlayLiveChannel(ch) }
                                )
                            }
                        }
                    }
                } else {
                    when {
                        isLoading && items.isEmpty() -> {
                            LoadingState(
                                message = "Đang đồng bộ lịch thi đấu & luồng BLV tiếng Việt…",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        errorMessage != null && items.isEmpty() -> {
                            ErrorRetryState(
                                message = errorMessage!!,
                                onRetry = { refreshTick++ },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        items.isEmpty() -> {
                            EmptyState(
                                title = "Hiện chưa có trận đấu trong mục này",
                                subtitle = "Chọn nhà đài BLV khác hoặc xem Kênh Thể thao VN / Quốc tế 24/7 ở cột trái.",
                                fillMaxSize = true
                            )
                        }
                        else -> {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                                LazyVerticalGrid(
                                    state = gridState,
                                    columns = GridCells.Fixed(SPORT_GRID_COLUMNS),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .focusRequester(gridContainerFocusRequester)
                                        .focusGroup()
                                        .onFocusChanged { gridHasFocus = it.hasFocus },
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(13.dp)
                                ) {
                                    itemsIndexed(
                                        items = items,
                                        key = { _, m -> "${activeRailId}_${m.uniqueKey}" },
                                        contentType = { _, _ -> "sport_match_3col" }
                                    ) { idx, match ->
                                        val matchSig = remember(match.title, match.episodeCurrent) {
                                            SportMatchMerger.canonicalMatchSignature(
                                                title = match.title,
                                                kickoffHint = match.episodeCurrent.ifBlank { match.originTitle }
                                            )
                                        }
                                        val isLeftCol = idx % SPORT_GRID_COLUMNS == 0
                                        val cardMod = if (isLeftCol) {
                                            Modifier.focusProperties { left = contentFocusRequester }
                                        } else Modifier

                                        AppleSportsMatchCard(
                                            match = match,
                                            isReminded = matchSig in remindedKeys,
                                            isLaunching = launchingId == match.uniqueKey,
                                            modifier = cardMod,
                                            onFocused = { focusedMatchState.value = match },
                                            onMenuOrLongClick = { openMatchBroadcasterMenu(match) },
                                            onClick = { launchMatch(match) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        menuMatch?.let { targetMatch ->
            val matchSig = SportMatchMerger.canonicalMatchSignature(
                title = targetMatch.title,
                kickoffHint = targetMatch.episodeCurrent.ifBlank { targetMatch.originTitle }
            )
            val isReminded = matchSig in remindedKeys
            val servers = menuResolvedDetail?.servers.orEmpty()
            val actions = buildList {
                add(
                    TvContextAction(
                        id = "play_best",
                        label = "Phát tự động luồng tốc độ cao nhất",
                        subtitle = if (isResolvingMenuServers) "Đang quét danh sách BLV…" else "Ưu tiên đài Mbps cao nhất từ Note 8"
                    )
                )
                servers.take(5).forEachIndexed { sIdx, srv ->
                    add(
                        TvContextAction(
                            id = "srv_$sIdx",
                            label = "Xem trên: ${cleanSportTabLabel(srv.serverName)}",
                            badge = "BLV #${sIdx + 1}"
                        )
                    )
                }
                if (!FreeGlobalSportsCatalog.isFastItemId(targetMatch.id)) {
                    add(
                        TvContextAction(
                            id = "toggle_remind",
                            label = if (isReminded) "Hủy nhắc giờ bóng lăn" else "Đặt nhắc giờ bóng lăn (báo trước 5 phút)",
                            destructive = isReminded
                        )
                    )
                }
            }
            TvContextActionDialog(
                title = prettifyCardTitle(targetMatch.title),
                subtitle = cleanSportTabLabel(targetMatch.originTitle.ifBlank { "Chọn nhà đài BLV & Lịch hẹn" }),
                actions = actions,
                onSelectAction = { act ->
                    menuMatch = null
                    when {
                        act.id == "play_best" -> launchMatch(targetMatch, 0)
                        act.id.startsWith("srv_") -> {
                            val idx = act.id.removePrefix("srv_").toIntOrNull() ?: 0
                            val readyDetail = menuResolvedDetail
                            if (readyDetail != null && readyDetail.servers.isNotEmpty()) {
                                onPlayLive(
                                    PlayerLaunchPayload(
                                        movie = readyDetail.item,
                                        servers = readyDetail.servers,
                                        initialServerIndex = idx.coerceIn(0, readyDetail.servers.lastIndex),
                                        initialEpisodeIndex = 0
                                    )
                                )
                            } else {
                                launchMatch(targetMatch, idx)
                            }
                        }
                        act.id == "toggle_remind" -> toggleReminderForMatch(targetMatch)
                    }
                },
                onDismiss = {
                    isResolvingMenuServers = false
                    menuMatch = null
                }
            )
        }
    }
}

@Composable
private fun SportFocusedSpotlightStrip(
    focusedMatchState: MutableState<MovieItem?>,
    fallbackMatch: MovieItem?,
    sectionLabel: String,
    isChannelMode: Boolean,
    channelCount: Int,
    matchCount: Int,
    statusFlash: String?,
    gridHasFocus: Boolean
) {
    val m = if (isChannelMode) null else (focusedMatchState.value ?: fallbackMatch)
    val badge = m?.episodeCurrent?.ifBlank { m.quality }.orEmpty()
    val isLive = m != null && (
        m.quality.contains("LIVE", true) ||
            badge.contains("LIVE", true) ||
            badge.contains("'")
        )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SportStripShape)
            .background(SportStripBg)
            .border(0.75.dp, CinemaGlassRim, SportStripShape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isChannelMode) {
                AppleTvFormatBadge(text = "24/7 LIVE", isLive = true)
                Text(
                    text = "$sectionLabel ($channelCount kênh phát sóng liên tục)",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else if (m != null) {
                AppleTvFormatBadge(
                    text = when {
                        m.quality.contains("ĐÀI", true) -> m.quality
                        isLive -> "LIVE"
                        else -> badge.ifBlank { "SPORT" }
                    },
                    isLive = isLive
                )
                Text(
                    text = prettifyCardTitle(m.title),
                    color = Color.White,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Text(
                    text = "$sectionLabel ($matchCount trận)",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = if (gridHasFocus) {
                    if (isChannelMode) "BACK Đổi mục · MENU Yêu thích"
                    else "BACK Đổi đài · MENU Chọn BLV / Hẹn giờ"
                } else {
                    "OK / → Chọn trận"
                },
                color = CinemaTextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }

        if (statusFlash != null) {
            Text(
                text = statusFlash,
                color = if (statusFlash.contains("chưa lên sóng", true)) CinemaGold else CinemaLiveGreen,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else if (isChannelMode) {
            Text(
                text = "Truyền hình thể thao trực tiếp 24/7  ·  Nâng nét AI Sport 2K 60fps  ·  Tự động chuyển luồng dự phòng",
                color = CinemaTextSecondary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else if (m != null) {
            val meta = listOfNotNull(
                badge.takeIf { it.isNotBlank() }?.let(::cleanSportTabLabel),
                m.originTitle.takeIf { it.isNotBlank() }?.let(::cleanSportTabLabel),
                m.lang.takeIf { it.isNotBlank() }?.let(::cleanSportTabLabel),
                sectionLabel
            ).distinct().joinToString("  ·  ")
            Text(
                text = meta,
                color = CinemaTextSecondary,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AppleSportsMatchCard(
    match: MovieItem,
    isReminded: Boolean = false,
    isLaunching: Boolean = false,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit,
    onMenuOrLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val homeArt = match.posterUrl
    val awayArt = match.backdropUrl.takeIf { it.isNotBlank() && it != homeArt }.orEmpty()
    val isFastChannelCard = FreeGlobalSportsCatalog.isFastItemId(match.id) ||
        match.quality.contains("24/7", true)
    val isClubBadgeArt = homeArt.contains("/team/", true) ||
        homeArt.contains("/badges/", true) ||
        homeArt.contains("logo", true) ||
        homeArt.contains("imgts.", true) ||
        homeArt.contains("cltvap.cc", true) ||
        homeArt.contains("vnres.co", true) ||
        homeArt.contains("thesports.com", true) ||
        awayArt.isNotBlank()

    val preferredBadgeSource = if (match.quality.contains("ĐÀI", true)) {
        match.quality
    } else {
        match.episodeCurrent.ifBlank { match.quality }
    }
    val rawBadge = cleanSportTabLabel(preferredBadgeSource)
    val isLive = match.quality.contains("LIVE", true) ||
        rawBadge.contains("LIVE", true) ||
        rawBadge.contains("'")
    val badge = if (isLive && (rawBadge.isBlank() || rawBadge.equals("LIVE", true))) "LIVE" else rawBadge
    val cleanTitle = remember(match.title) { prettifyCardTitle(match.title) }
    val subtitle = remember(match) {
        val kickoff = cleanSportTabLabel(match.episodeCurrent)
        val league = cleanSportTabLabel(
            match.originTitle.ifBlank {
                listOfNotNull(
                    match.lang.takeIf(String::isNotBlank),
                    match.year.takeIf(String::isNotBlank)
                ).joinToString(" · ")
            }
        )
        listOfNotNull(
            kickoff.takeIf { it.isNotBlank() && !it.equals(badge, true) },
            league.takeIf { it.isNotBlank() }
        ).distinct().joinToString(" · ")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 2f else 0f)
            .tvFocusScale(focused = focused, focusedScale = 1.04f)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .tvClickableWithMenu(
                interactionSource = interaction,
                onClick = onClick,
                onMenuOrLongClick = onMenuOrLongClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(SportMatchCardShape)
                .background(if (focused) SportCardFocusedGradient else SportCardGradient)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else CinemaBorderSubtle,
                    shape = SportMatchCardShape
                )
        ) {
            if (isFastChannelCard && homeArt.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 26.dp, vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = rememberChannelLogoRequest(homeArt),
                        contentDescription = cleanTitle,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else if (homeArt.isNotBlank() && !isClubBadgeArt) {
                AsyncImage(
                    model = rememberThumbRequest(homeArt),
                    contentDescription = cleanTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val vsParts = remember(cleanTitle) {
                    val cleaned = cleanTitle.replace(Regex("""^\[[^\]]+\]\s*"""), "")
                    val split = cleaned.split(Regex("""\s+(?:vs\.?|v|-|–)\s+""", RegexOption.IGNORE_CASE))
                    if (split.size >= 2) {
                        extractClubMonogram(split[0]) to extractClubMonogram(split[1])
                    } else null
                }
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (homeArt.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = rememberChannelLogoRequest(homeArt),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else if (vsParts != null) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(vsParts.first, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }

                        if (awayArt.isNotBlank() || vsParts != null) {
                            Text("VS", color = CinemaTextSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                        }

                        if (awayArt.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = rememberChannelLogoRequest(awayArt),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else if (vsParts != null) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(vsParts.second, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        } else if (homeArt.isBlank()) {
                            Icon(
                                imageVector = Icons.Rounded.SportsSoccer,
                                contentDescription = null,
                                tint = CinemaLiveGreen.copy(alpha = 0.70f),
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }
                }
            }

            if (badge.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isLive) CinemaLiveRed else Color(0xD907080C))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        color = Color.White,
                        fontSize = TvTypography.BadgeLabel,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }

            if (isReminded && !isLive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(CinemaLiveGreen)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "ĐÃ HẸN",
                        color = CinemaBackground,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }

            if (isLaunching) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xB807080C)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = cleanTitle,
            color = if (focused) Color.White else CinemaTextPrimary,
            fontSize = TvTypography.CardTitle,
            lineHeight = 18.5.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = if (focused) CinemaTextSecondary else CinemaTextMuted,
                fontSize = TvTypography.CardSubtitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
