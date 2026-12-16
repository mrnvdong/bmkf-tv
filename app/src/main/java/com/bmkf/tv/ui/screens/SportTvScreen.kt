package com.bmkf.tv.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsSoccer
import com.bmkf.tv.data.model.SportReminderEntry
import com.bmkf.tv.data.source.SportMatchMerger
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.source.FreeGlobalSportsCatalog
import com.bmkf.tv.ui.components.AppleGlassButton
import com.bmkf.tv.ui.components.AppleTvChannelCard
import com.bmkf.tv.ui.components.SectionHeaderRow
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.AppleTvHeroBackdrop
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.HorizontalPillRowFade
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberChannelLogoRequest
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberThumbRequest
import com.bmkf.tv.ui.components.stripDecorativeEmojis
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.launch

private const val SPORT_GRID_COLUMNS = 4
private val SportMatchCardShape = RoundedCornerShape(12.dp)
private val SportCardGradient = Brush.linearGradient(
    listOf(Color(0xFF12231E), Color(0xFF101520))
)
private val SportCardFocusedGradient = Brush.linearGradient(
    listOf(Color(0xFF1A312A), Color(0xFF171E2E))
)

private fun cleanSportTabLabel(raw: String): String =
    stripDecorativeEmojis(raw)
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifBlank { raw }

private fun compactSportChipLabel(raw: String): String =
    cleanSportTabLabel(raw)
        .replace(Regex("""\s*[•·]\s*Bóng đá$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*[•·]\s*Trực tiếp$""", RegexOption.IGNORE_CASE), " · Live")
        .replace("Thể thao Quốc tế 24/7", "Quốc tế 24/7")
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

private const val SPORTZX_PACKAGE = "com.sportzx.live"

@OptIn(ExperimentalFoundationApi::class)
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
        }.take(16)
    }

    var tabs by remember { mutableStateOf<List<CatalogTab>>(emptyList()) }
    var items by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var focusedMatch by remember { mutableStateOf<MovieItem?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var launchingId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refreshTick) {
        val loadedTabs = runCatching {
            app.repository.getCatalogTabs(SourceId.SPORT_TV)
        }.getOrDefault(emptyList())
        tabs = loadedTabs
        if (selectedTabId == null || loadedTabs.none { it.id == selectedTabId }) {
            onSelectTabId(loadedTabs.firstOrNull()?.id)
        }
    }

    LaunchedEffect(selectedTabId, refreshTick, initialSearchQuery) {
        val tabId = selectedTabId ?: return@LaunchedEffect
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
            items = list
            if (focusedMatch == null || list.none { it.uniqueKey == focusedMatch?.uniqueKey }) {
                focusedMatch = list.firstOrNull()
            }
            isLoading = false
        }.onFailure { err ->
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
        app.storage.toggleSportReminder(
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
    }

    fun launchMatch(match: MovieItem) {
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
        scope.launch {
            runCatching { app.repository.getMovieDetail(match) }
                .onSuccess { detail ->
                    launchingId = null
                    val servers = detail.servers.ifEmpty {
                        listOf(
                            EpisodeServer(
                                serverName = "Trực tiếp",
                                episodes = listOf(EpisodeItem(id = match.id, name = match.title))
                            )
                        )
                    }
                    onPlayLive(
                        PlayerLaunchPayload(
                            movie = detail.item,
                            servers = servers,
                            initialServerIndex = 0,
                            initialEpisodeIndex = 0
                        )
                    )
                }
                .onFailure {
                    launchingId = null
                    errorMessage = "Trận đấu chưa lên sóng hoặc đang cập nhật luồng phát."
                }
        }
    }

    val heroMatch = focusedMatch ?: items.firstOrNull()
    val heroImage = remember(heroMatch) {
        val candidate = heroMatch?.backdropUrl?.ifBlank { heroMatch.posterUrl }.orEmpty()
        val isSmallBadge = candidate.contains("/team/", true) ||
            candidate.contains("/badges/", true) ||
            candidate.contains("logo", true) ||
            candidate.contains("imgts.", true) ||
            candidate.contains("vnres.co", true) ||
            candidate.contains("cltvap.cc", true)
        if (isSmallBadge) null else candidate.takeIf { it.isNotBlank() }
    }

    val isScrolled by remember(gridState) {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 36
        }
    }

    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 36.dp)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 54.dp, bottomMargin = 24.dp)

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        AppleTvHeroBackdrop(
            imageUrl = heroImage,
            fallbackTint = Color(0xFF102820),
            dimmed = isScrolled
        )

        CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(SPORT_GRID_COLUMNS),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 58.dp, bottom = 34.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                // 1. Apple Sports Editorial Broadcast Hero
                item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_hero") {
                    val m = heroMatch
                    val badge = m?.episodeCurrent?.ifBlank { m.quality }.orEmpty()
                    val isLive = m != null && (
                        m.quality.contains("LIVE", true) ||
                            badge.contains("LIVE", true) ||
                            badge.contains("'")
                        )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(152.dp),
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Text(
                            text = m?.let { prettifyCardTitle(it.title) } ?: "Thể thao Trực tiếp 24/7",
                            color = Color.White,
                            fontSize = 27.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.5).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(0.66f)
                        )
                        Spacer(Modifier.height(5.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppleTvFormatBadge(
                                text = if (m != null && m.quality.contains("ĐÀI", true)) {
                                    m.quality
                                } else if (isLive) {
                                    "LIVE"
                                } else {
                                    badge.ifBlank { "SPORT" }
                                },
                                isLive = isLive
                            )
                            val meta = listOfNotNull(
                                m?.originTitle?.takeIf { it.isNotBlank() }?.let(::cleanSportTabLabel),
                                m?.lang?.takeIf { it.isNotBlank() }?.let(::cleanSportTabLabel)
                            ).distinct().joinToString("  ·  ")
                            Text(
                                text = meta.ifBlank { "5 nhà đài BLV Việt  ·  28 kênh Thể thao Quốc tế FAST 24/7" },
                                color = CinemaTextPrimary.copy(alpha = 0.88f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (m != null) {
                                AppleGlassButton(
                                    text = if (launchingId == m.uniqueKey) "Đang kết nối…" else "Xem trực tiếp",
                                    icon = Icons.Rounded.PlayArrow,
                                    emphasized = true,
                                    onClick = { launchMatch(m) }
                                )
                                if (!isLive && !FreeGlobalSportsCatalog.isFastItemId(m.id)) {
                                    val mSig = SportMatchMerger.canonicalMatchSignature(
                                        title = m.title,
                                        kickoffHint = m.episodeCurrent.ifBlank { m.originTitle }
                                    )
                                    val isReminded = mSig in remindedKeys
                                    AppleGlassButton(
                                        text = if (isReminded) "Đã hẹn nhắc" else "Nhắc bóng lăn",
                                        icon = if (isReminded) Icons.Rounded.NotificationsActive else Icons.Rounded.Notifications,
                                        onClick = { toggleReminderForMatch(m) }
                                    )
                                }
                            }
                            AppleGlassButton(
                                text = "Cập nhật lịch",
                                icon = Icons.Rounded.Refresh,
                                onClick = { refreshTick++ }
                            )
                            if (sportzXLaunchIntent != null) {
                                AppleGlassButton(
                                    text = "Mở SportzX",
                                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(sportzXLaunchIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                // 2. Speed-Sorted Sport Provider Capsules
                if (tabs.isNotEmpty()) {
                    item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_tabs") {
                        val tabRowState = rememberLazyListState()
                        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                            HorizontalPillRowFade(canFadeRight = tabRowState.canScrollForward) {
                                LazyRow(
                                    state = tabRowState,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(top = 2.dp, bottom = 2.dp, end = 28.dp)
                                ) {
                                    itemsIndexed(tabs, key = { _, t -> t.id }) { _, tab ->
                                        val selected = tab.id == selectedTabId
                                        TvFilterChip(
                                            label = compactSportChipLabel(tab.title),
                                            selected = selected,
                                            modifier = if (selected) Modifier.focusRequester(contentFocusRequester) else Modifier,
                                            onClick = {
                                                if (selectedTabId != tab.id) {
                                                    focusedMatch = null
                                                    onSelectTabId(tab.id)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. 4-Column Apple Sports Dual-Crest Match Grid
                when {
                    isLoading && items.isEmpty() -> {
                        item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_loading") {
                            LoadingState(
                                message = "Đang tải lịch thi đấu & kênh thể thao...",
                                modifier = Modifier.fillMaxWidth().height(200.dp)
                            )
                        }
                    }
                    errorMessage != null && items.isEmpty() -> {
                        item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_error") {
                            ErrorRetryState(
                                message = errorMessage!!,
                                onRetry = { refreshTick++ },
                                modifier = Modifier.fillMaxWidth().height(210.dp)
                            )
                        }
                    }
                    items.isEmpty() -> {
                        item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_empty") {
                            EmptyState(
                                title = "Hiện chưa có trận đấu trong mục này",
                                subtitle = "Hãy chuyển sang nhà đài BLV kế tiếp hoặc mục Kênh Thể Thao FAST 24/7.",
                                fillMaxSize = false,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp)
                            )
                        }
                    }
                    else -> {
                        itemsIndexed(
                            items = items,
                            key = { idx, m -> "${selectedTabId}_${idx}_${m.uniqueKey}" },
                            contentType = { _, _ -> "sport_match_16_9" }
                        ) { _, match ->
                            val matchSig = remember(match.title, match.episodeCurrent) {
                                SportMatchMerger.canonicalMatchSignature(
                                    title = match.title,
                                    kickoffHint = match.episodeCurrent.ifBlank { match.originTitle }
                                )
                            }
                            AppleSportsMatchCard(
                                match = match,
                                isReminded = matchSig in remindedKeys,
                                onFocused = { focusedMatch = match },
                                onClick = { launchMatch(match) }
                            )
                        }
                    }
                }

                // 4. Global 24/7 FAST Sports Channels Shelf (FIFA+, Red Bull TV, Realmadrid TV, Trace Sport...)
                if (globalFastSportChannels.isNotEmpty()) {
                    item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_global_fast_header") {
                        Spacer(Modifier.height(6.dp))
                        SectionHeaderRow(
                            title = "Kênh Thể thao Quốc tế 24/7 (FAST)",
                            subtitle = "${globalFastSportChannels.size} kênh trực tiếp miễn phí"
                        )
                    }
                    item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_global_fast_row") {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                itemsIndexed(globalFastSportChannels, key = { _, ch -> "spfast_${ch.id}" }) { _, ch ->
                                    val nowProg = remember(ch.tvgId, ch.id, epgMap) {
                                        app.liveTvRepository.nowNextFor(ch).now
                                    }
                                    AppleTvChannelCard(
                                        channel = ch,
                                        nowProgram = nowProg,
                                        cardWidth = 196.dp,
                                        onClick = { onPlayLiveChannel(ch) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Vietnamese 24/7 Sports Channels Shelf (ON Football, ON Sports, HTV Thể Thao, TV360...)
                if (vnSport247Channels.isNotEmpty()) {
                    item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_vn_247_header") {
                        Spacer(Modifier.height(6.dp))
                        SectionHeaderRow(
                            title = "Kênh Thể thao Việt Nam 24/7",
                            subtitle = "ON Football · ON Sports · HTV Thể Thao · TV360"
                        )
                    }
                    item(span = { GridItemSpan(SPORT_GRID_COLUMNS) }, key = "sport_vn_247_row") {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                itemsIndexed(vnSport247Channels, key = { _, ch -> "sp247_${ch.id}" }) { _, ch ->
                                    val nowProg = remember(ch.tvgId, ch.id, epgMap) {
                                        app.liveTvRepository.nowNextFor(ch).now
                                    }
                                    AppleTvChannelCard(
                                        channel = ch,
                                        nowProgram = nowProg,
                                        cardWidth = 196.dp,
                                        onClick = { onPlayLiveChannel(ch) }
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

@Composable
private fun AppleSportsMatchCard(
    match: MovieItem,
    isReminded: Boolean = false,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(90),
        label = "sportCardScale"
    )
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
        cleanSportTabLabel(
            match.originTitle.ifBlank {
                listOfNotNull(
                    match.lang.takeIf(String::isNotBlank),
                    match.year.takeIf(String::isNotBlank)
                ).joinToString(" · ")
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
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
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (homeArt.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(5.dp),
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
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(vsParts.first, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }

                        if (awayArt.isNotBlank() || vsParts != null) {
                            Text("VS", color = CinemaTextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                        }

                        if (awayArt.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(5.dp),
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
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(vsParts.second, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        } else if (homeArt.isBlank()) {
                            Icon(
                                imageVector = Icons.Rounded.SportsSoccer,
                                contentDescription = null,
                                tint = CinemaLiveGreen.copy(alpha = 0.65f),
                                modifier = Modifier.size(36.dp)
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
                        .background(if (isLive) CinemaLiveRed else Color(0xCC07080C))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        color = Color.White,
                        fontSize = 10.sp,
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
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = cleanTitle,
            color = if (focused) Color.White else CinemaTextPrimary,
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = if (focused) CinemaTextSecondary else CinemaTextMuted,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
