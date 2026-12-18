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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.ui.components.AppleGlassButton
import com.bmkf.tv.ui.components.AppleTvChannelCard
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.AppleTvHeroBackdrop
import com.bmkf.tv.ui.components.ChannelLogoBadge
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.FamilyDailyGlanceStrip
import com.bmkf.tv.ui.components.HomeSkeletonLoading
import com.bmkf.tv.ui.components.SectionHeaderRow
import com.bmkf.tv.ui.components.TvContextAction
import com.bmkf.tv.ui.components.TvContextActionDialog
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.normalizeEpisodeLabel
import com.bmkf.tv.ui.components.normalizeLanguageLabel
import com.bmkf.tv.ui.components.normalizeYearLabel
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val FEATURED_TV_IDS = listOf(
    "vtv1", "vtv3", "htv7", "onsports", "hbo", "cinemax",
    "warnertv", "discovery", "cartoonnetwork", "kbsworld", "sctv6", "thvl1"
)

private sealed interface BmkfHomePreviewTarget {
    data class Movie(val item: MovieItem) : BmkfHomePreviewTarget
    data class Channel(val channel: LiveChannel) : BmkfHomePreviewTarget
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    app: BmkfTvApp,
    sections: List<HomeSection>,
    isLoading: Boolean,
    errorMessage: String?,
    listState: LazyListState,
    contentFocusRequester: FocusRequester,
    onRetry: () -> Unit,
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit,
    onPlayLiveChannel: (LiveChannel) -> Unit,
    onOpenFamilyGlance: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val rawHistory by app.storage.history.collectAsState()
    val favorites by app.storage.favorites.collectAsState()
    val settings by app.storage.settings.collectAsState()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val epgMap by app.liveTvRepository.epgByChannel.collectAsState()
    val favoriteChannelIds by app.storage.favoriteChannelIds.collectAsState()
    val recentChannelIds by app.storage.recentChannelIds.collectAsState()
    val favChannelSet = remember(favoriteChannelIds) { favoriteChannelIds.toSet() }
    val recentChannelSet = remember(recentChannelIds) { recentChannelIds.toSet() }

    val vodHistory = remember(rawHistory, settings.hideAdultContent) {
        rawHistory.filter {
            it.movie.source != SourceId.SPORT_TV &&
                (!settings.hideAdultContent || !AdultContentFilter.isAdultMovie(it.movie))
        }
    }

    val featuredChannels = remember(allChannels, settings.hideAdultContent, recentChannelIds, favoriteChannelIds) {
        val visible = app.liveTvRepository.visibleChannels(showAll = false)
        if (visible.isEmpty()) emptyList()
        else {
            val byId = visible.associateBy { it.id }
            val picked = LinkedHashMap<String, LiveChannel>()
            recentChannelIds.forEach { id -> byId[id]?.let { picked.putIfAbsent(it.id, it) } }
            favoriteChannelIds.forEach { id -> byId[id]?.let { picked.putIfAbsent(it.id, it) } }
            FEATURED_TV_IDS.forEach { id -> byId[id]?.let { picked.putIfAbsent(it.id, it) } }
            if (picked.size < 12) {
                visible.forEach { ch ->
                    if (picked.size < 12) picked.putIfAbsent(ch.id, ch)
                }
            }
            picked.values.take(12).toList()
        }
    }

    val movieSections = remember(sections) {
        sections.filter { it.source != SourceId.SPORT_TV && it.movies.isNotEmpty() }
    }
    val sportSections = remember(sections) {
        sections.filter { it.source == SourceId.SPORT_TV && it.movies.isNotEmpty() }
    }

    // Hoisted horizontal scroll states per shelf so scrolling down/up NEVER resets shelf offsets!
    val rowScrollStates = remember { HashMap<String, LazyListState>() }
    fun shelfState(id: String): LazyListState = rowScrollStates.getOrPut(id) { LazyListState() }

    val defaultMovie = remember(movieSections, vodHistory) {
        vodHistory.firstOrNull()?.movie ?: movieSections.firstOrNull()?.movies?.firstOrNull()
    }
    var pendingTarget by remember { mutableStateOf<BmkfHomePreviewTarget?>(null) }
    var settledTarget by remember { mutableStateOf<BmkfHomePreviewTarget?>(null) }
    var contextMovieTarget by remember { mutableStateOf<Pair<MovieItem, Boolean>?>(null) }

    // 150ms settle debounce across ALL card types (Movies, Live TV, Live Sport) -> 0 backdrop decode thrash!
    LaunchedEffect(pendingTarget) {
        val candidate = pendingTarget ?: return@LaunchedEffect
        delay(150L)
        settledTarget = candidate
    }

    val activeTarget = settledTarget ?: defaultMovie?.let { BmkfHomePreviewTarget.Movie(it) }
    val previewBackdropUrl = when (activeTarget) {
        is BmkfHomePreviewTarget.Movie -> activeTarget.item.backdropUrl.ifBlank { activeTarget.item.posterUrl }
        is BmkfHomePreviewTarget.Channel -> null
        null -> null
    }
    var hasFocusedColdStart by remember { mutableStateOf(false) }
    val heroCtaFocusRequester = remember { FocusRequester() }
    val heroDetailCtaFocusRequester = remember { FocusRequester() }
    val familyStripFocusRequester = remember { FocusRequester() }
    var lastFocusedHeroBtnIdx by remember { mutableIntStateOf(0) }
    LaunchedEffect(sections.isNotEmpty()) {
        if (sections.isNotEmpty() && !hasFocusedColdStart &&
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        ) {
            hasFocusedColdStart = true
            delay(65L)
            runCatching { heroCtaFocusRequester.requestFocus() }
        }
    }
    val previewTint = when (activeTarget) {
        is BmkfHomePreviewTarget.Channel -> Color(0xFF1E1320)
        is BmkfHomePreviewTarget.Movie ->
            if (activeTarget.item.source == SourceId.SPORT_TV) Color(0xFF0D2118) else Color(0xFF161F33)
        null -> Color(0xFF161F33)
    }

    val isScrolled by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 36
        }
    }

    if (isLoading && sections.isEmpty()) {
        HomeSkeletonLoading()
        return
    }
    if (sections.isEmpty() && errorMessage != null) {
        ErrorRetryState(message = errorMessage, onRetry = onRetry)
        return
    }

    val rowSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 36.dp)
    val columnSpec = rememberGentleBringIntoViewSpec(topMargin = 50.dp, bottomMargin = 24.dp)

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        AppleTvHeroBackdrop(
            imageUrl = previewBackdropUrl,
            fallbackTint = previewTint,
            dimmed = isScrolled,
            stageHeight = 316.dp
        )

        if (!isScrolled && activeTarget is BmkfHomePreviewTarget.Channel) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 74.dp, end = 56.dp)
            ) {
                ChannelLogoBadge(
                    channel = activeTarget.channel,
                    transparentContainer = true,
                    modifier = Modifier.size(width = 112.dp, height = 58.dp)
                )
            }
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides columnSpec) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 52.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Editorial Hero Stage (152dp, 2-line title, no fake static carousel dots!)
                item(key = "home_editorial_hero", contentType = "hero_stage") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 36.dp)
                            .height(152.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth(0.64f),
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            when (activeTarget) {
                                is BmkfHomePreviewTarget.Channel -> {
                                    val ch = activeTarget.channel
                                    val nowNext = remember(ch.id, epgMap) { app.liveTvRepository.nowNextFor(ch) }
                                    Text(
                                        text = ch.name,
                                        color = Color.White,
                                        fontSize = 28.sp,
                                        lineHeight = 33.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-0.5).sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        AppleTvFormatBadge(text = "LIVE", isLive = true)
                                        Text(
                                            text = listOfNotNull(
                                                "Kênh ${ch.number.toString().padStart(2, '0')}",
                                                ch.curatedGroup,
                                                nowNext.now?.formatTimeRange()
                                            ).joinToString("  ·  "),
                                            color = CinemaTextPrimary.copy(alpha = 0.90f),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = nowNext.now?.title ?: "Truyền hình trực tiếp đa luồng dự phòng tự động.",
                                        color = CinemaTextSecondary.copy(alpha = 0.88f),
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    AppleGlassButton(
                                        text = "Xem kênh ngay",
                                        icon = Icons.Rounded.PlayArrow,
                                        emphasized = true,
                                        modifier = Modifier
                                            .focusRequester(heroCtaFocusRequester)
                                            .onFocusChanged { if (it.isFocused) lastFocusedHeroBtnIdx = 0 },
                                        onClick = { onPlayLiveChannel(ch) }
                                    )
                                }

                                is BmkfHomePreviewTarget.Movie -> {
                                    val m = activeTarget.item
                                    val isSport = m.source == SourceId.SPORT_TV
                                    Text(
                                        text = prettifyCardTitle(m.title),
                                        color = Color.White,
                                        fontSize = 28.sp,
                                        lineHeight = 33.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-0.5).sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val fmtBadge = when {
                                            isSport -> "LIVE"
                                            m.quality.contains("4K", true) -> "4K"
                                            else -> "HD"
                                        }
                                        AppleTvFormatBadge(text = fmtBadge, isLive = isSport)

                                        val rating = m.rating.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
                                        if (rating != null) {
                                            Text(
                                                text = "★ $rating",
                                                color = CinemaGold,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }

                                        val metaParts = buildList {
                                            normalizeYearLabel(m.year).takeIf { it.isNotBlank() }?.let { add(it) }
                                            val ep = m.episodeCurrent.trim()
                                            if (m.mediaType == MediaType.SERIES && ep.isNotBlank() && !ep.equals("Full", true)) {
                                                add(normalizeEpisodeLabel(ep))
                                            }
                                            normalizeLanguageLabel(m.lang).takeIf { it.isNotBlank() }?.let { add(it) }
                                        }.joinToString("  ·  ")

                                        if (metaParts.isNotBlank()) {
                                            Text(
                                                text = metaParts,
                                                color = CinemaTextPrimary.copy(alpha = 0.90f),
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    val desc = m.description.trim().ifBlank {
                                        m.originTitle.takeIf { it.isNotBlank() && !it.equals(m.title, true) }.orEmpty()
                                    }
                                    if (desc.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = desc,
                                            color = CinemaTextSecondary.copy(alpha = 0.88f),
                                            fontSize = 13.sp,
                                            lineHeight = 17.5.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Spacer(Modifier.height(10.dp))

                                    val savedEntry = remember(m.uniqueKey, vodHistory) {
                                        vodHistory.firstOrNull { it.movie.uniqueKey == m.uniqueKey }
                                    }
                                    val primaryPlayLabel = when {
                                        isSport -> "Xem trực tiếp"
                                        savedEntry != null -> {
                                            val epTxt = normalizeEpisodeLabel(savedEntry.episodeName).trim()
                                            if (epTxt.isNotBlank() && !epTxt.startsWith("Full", true)) "Xem tiếp $epTxt" else "Xem tiếp"
                                        }
                                        else -> "Phát ngay"
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        AppleGlassButton(
                                            text = primaryPlayLabel,
                                            icon = Icons.Rounded.PlayArrow,
                                            emphasized = true,
                                            modifier = Modifier
                                                .focusRequester(heroCtaFocusRequester)
                                                .onFocusChanged { if (it.isFocused) lastFocusedHeroBtnIdx = 0 },
                                            onClick = { onQuickPlay(m) }
                                        )
                                        if (!isSport) {
                                            AppleGlassButton(
                                                text = "Chi tiết",
                                                icon = Icons.Rounded.Info,
                                                modifier = Modifier
                                                    .focusRequester(heroDetailCtaFocusRequester)
                                                    .onFocusChanged { if (it.isFocused) lastFocusedHeroBtnIdx = 1 },
                                                onClick = { onOpenDetail(m) }
                                            )
                                        }
                                    }
                                }

                                null -> {
                                    Text(
                                        text = "BMKF TV Cinema 4K",
                                        color = Color.White,
                                        fontSize = 28.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }

                // 1b. Single-Focus 48dp Family Daily Glance Strip (Lunar Calendar · Gold · USD · Petrolimex Fuel)
                if (settings.showFamilyGlanceBar) {
                    item(key = "family_daily_glance", contentType = "family_strip") {
                        FamilyDailyGlanceStrip(
                            repository = app.familyDailyRepository,
                            upFocusRequesterProvider = {
                                val hasSecondaryBtn = (activeTarget as? BmkfHomePreviewTarget.Movie)?.item?.source != SourceId.SPORT_TV &&
                                    activeTarget is BmkfHomePreviewTarget.Movie
                                when {
                                    activeTarget == null -> FocusRequester.Default
                                    hasSecondaryBtn && lastFocusedHeroBtnIdx == 1 -> heroDetailCtaFocusRequester
                                    else -> heroCtaFocusRequester
                                }
                            },
                            stripFocusRequester = familyStripFocusRequester,
                            onFocused = {
                                if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                                    scope.launch { listState.animateScrollToItem(0) }
                                }
                            },
                            onOpenDetail = onOpenFamilyGlance
                        )
                    }
                }

                // 2. Continue Watching Shelf (Movies & Series only)
                if (vodHistory.isNotEmpty()) {
                    item(key = "home_continue_watching", contentType = "shelf_cw") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeaderRow(
                                title = "Tiếp tục xem",
                                subtitle = "${vodHistory.size} phim đang dở · Nhấn giữ OK / MENU để quản lý",
                                modifier = Modifier.padding(horizontal = 36.dp)
                            )
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                                LazyRow(
                                    state = shelfState("cw_row"),
                                    contentPadding = PaddingValues(horizontal = 36.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(
                                        items = vodHistory,
                                        key = { "cw_${it.movie.uniqueKey}" },
                                        contentType = { "cw_card" }
                                    ) { entry ->
                                        ContinueWatchingCard(
                                            entry = entry,
                                            cardWidth = 200.dp,
                                            onFocused = { pendingTarget = BmkfHomePreviewTarget.Movie(entry.movie) },
                                            onMenuOrLongClick = { contextMovieTarget = entry.movie to true },
                                            onClick = { onQuickPlay(entry.movie) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Quick Live TV Shelf (Now updates Hero preview on focus + Long-Press Favorite!)
                if (featuredChannels.isNotEmpty()) {
                    item(key = "home_quick_livetv", contentType = "shelf_tv") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeaderRow(
                                title = "Truyền hình Trực tiếp",
                                subtitle = "VTV · HTV · Quốc Tế · Thể thao",
                                modifier = Modifier.padding(horizontal = 36.dp)
                            )
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                                LazyRow(
                                    state = shelfState("quick_tv_row"),
                                    contentPadding = PaddingValues(horizontal = 36.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(
                                        items = featuredChannels,
                                        key = { "home_tv_${it.id}" },
                                        contentType = { "tv_card" }
                                    ) { channel ->
                                        val nowProg = remember(channel.tvgId, channel.id, epgMap) {
                                            app.liveTvRepository.nowNextFor(channel).now
                                        }
                                        AppleTvChannelCard(
                                            channel = channel,
                                            nowProgram = nowProg,
                                            isFavorite = channel.id in favChannelSet,
                                            isRecent = channel.id in recentChannelSet,
                                            cardWidth = 200.dp,
                                            onFocused = { pendingTarget = BmkfHomePreviewTarget.Channel(channel) },
                                            onMenuOrLongClick = { app.storage.toggleFavoriteChannel(channel.id) },
                                            onClick = { onPlayLiveChannel(channel) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Live Sports Shelf (Promoted above deep movie catalogs + updates Hero preview on focus!)
                items(
                    items = sportSections,
                    key = { "sport_sec_${it.id}" },
                    contentType = { "shelf_sport" }
                ) { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeaderRow(
                            title = prettifyCardTitle(section.title),
                            subtitle = "Trực tiếp 5 đài BLV & FAST 24/7",
                            modifier = Modifier.padding(horizontal = 36.dp)
                        )
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                            LazyRow(
                                state = shelfState("sport_${section.id}"),
                                contentPadding = PaddingValues(horizontal = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(
                                    items = section.movies,
                                    key = { "sp_${section.id}_${it.uniqueKey}" },
                                    contentType = { "movie_card" }
                                ) { match ->
                                    WideFeatureCard(
                                        movie = match,
                                        cardWidth = 200.dp,
                                        onFocused = { pendingTarget = BmkfHomePreviewTarget.Movie(match) },
                                        onClick = { onQuickPlay(match) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Curated Movie & Series Shelves
                items(
                    items = movieSections,
                    key = { "sec_${it.id}" },
                    contentType = { "shelf_movies" }
                ) { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeaderRow(
                            title = prettifyCardTitle(section.title),
                            modifier = Modifier.padding(horizontal = 36.dp)
                        )
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                            LazyRow(
                                state = shelfState("sec_${section.id}"),
                                contentPadding = PaddingValues(horizontal = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(
                                    items = section.movies,
                                    key = { "${section.id}_${it.uniqueKey}" },
                                    contentType = { "movie_card" }
                                ) { movie ->
                                    WideFeatureCard(
                                        movie = movie,
                                        cardWidth = 200.dp,
                                        onFocused = { pendingTarget = BmkfHomePreviewTarget.Movie(movie) },
                                        onMenuOrLongClick = { contextMovieTarget = movie to false },
                                        onClick = { onOpenDetail(movie) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        contextMovieTarget?.let { (movie, fromHistory) ->
            val isSaved = favorites.any { it.uniqueKey == movie.uniqueKey }
            val actions = buildList {
                add(TvContextAction("play", if (fromHistory) "Phát tiếp ngay" else "Phát ngay", "Chọn server tốc độ cao nhất"))
                add(TvContextAction("detail", "Xem chi tiết & danh sách tập", "Chọn thuyết minh / phụ đề / máy chủ"))
                add(
                    TvContextAction(
                        id = "fav",
                        label = if (isSaved) "Bỏ khỏi Phim đã lưu" else "Lưu vào Thư viện gia đình"
                    )
                )
                if (fromHistory) {
                    add(
                        TvContextAction(
                            id = "remove_history",
                            label = "Xóa khỏi Tiếp tục xem",
                            destructive = true
                        )
                    )
                }
            }
            TvContextActionDialog(
                title = prettifyCardTitle(movie.title),
                subtitle = "Tùy chọn nhanh",
                actions = actions,
                onSelectAction = { act ->
                    contextMovieTarget = null
                    when (act.id) {
                        "play" -> onQuickPlay(movie)
                        "detail" -> onOpenDetail(movie)
                        "fav" -> app.storage.toggleFavorite(movie)
                        "remove_history" -> app.storage.removeFromHistory(movie.uniqueKey)
                    }
                },
                onDismiss = { contextMovieTarget = null }
            )
        }
    }
}
