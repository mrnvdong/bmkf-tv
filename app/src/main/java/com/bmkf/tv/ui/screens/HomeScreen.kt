package com.bmkf.tv.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import com.bmkf.tv.data.daily.TizenTubeSuggestRepository
import com.bmkf.tv.data.daily.TizenTubeVideoItem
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
import com.bmkf.tv.ui.components.WeatherHomeGlancePill
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.XsmbHomeGlancePill
import com.bmkf.tv.ui.components.normalizeEpisodeLabel
import com.bmkf.tv.ui.components.normalizeLanguageLabel
import com.bmkf.tv.ui.components.normalizeYearLabel
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberThumbRequest
import com.bmkf.tv.ui.components.tvFocusScale
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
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
    data class YouTubeVideo(val video: TizenTubeVideoItem) : BmkfHomePreviewTarget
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
    homeResetSignal: Int = 0,
    restorePillTarget: String? = null,
    onConsumedRestorePill: () -> Unit = {},
    onRetry: () -> Unit,
    onOpenDetail: (MovieItem) -> Unit,
    onQuickPlay: (MovieItem) -> Unit,
    onPlayLiveChannel: (LiveChannel) -> Unit,
    onSwitchToSportTab: () -> Unit = {},
    onLaunchExternalApp: (String) -> Unit = {},
    onOpenFamilyGlance: () -> Unit = {},
    onOpenWeather: () -> Unit = {},
    onOpenXsmbLottery: () -> Unit = {},
    onPlayTizenTubeVideo: (TizenTubeVideoItem) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tizenTubeVideos by app.tizenTubeRepository.videos.collectAsState()
    val sportzXInstalled = remember(context) {
        runCatching {
            context.packageManager.getLeanbackLaunchIntentForPackage("com.sportzx.live") != null ||
                context.packageManager.getLaunchIntentForPackage("com.sportzx.live") != null
        }.getOrDefault(false)
    }
    val tizenTubeInstalled = remember(context) {
        runCatching {
            context.packageManager.getLeanbackLaunchIntentForPackage(TizenTubeSuggestRepository.TIZENTUBE_PACKAGE) != null ||
                context.packageManager.getLaunchIntentForPackage(TizenTubeSuggestRepository.TIZENTUBE_PACKAGE) != null
        }.getOrDefault(false)
    }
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
    val sportMatches = remember(sportSections) {
        sportSections.flatMap { it.movies }.distinctBy { it.uniqueKey }.take(12)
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
        is BmkfHomePreviewTarget.YouTubeVideo -> activeTarget.video.thumbnailUrl
        is BmkfHomePreviewTarget.Channel -> null
        null -> null
    }
    var hasFocusedColdStart by remember { mutableStateOf(false) }
    val heroCtaFocusRequester = remember { FocusRequester() }
    val heroDetailCtaFocusRequester = remember { FocusRequester() }
    val familyStripFocusRequester = remember { FocusRequester() }
    val weatherStripFocusRequester = remember { FocusRequester() }
    val xsmbStripFocusRequester = remember { FocusRequester() }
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
    LaunchedEffect(homeResetSignal) {
        if (homeResetSignal > 0) {
            contextMovieTarget = null
            runCatching { listState.scrollToItem(0) }
            withFrameNanos { }
            for (waitMs in longArrayOf(0L, 60L, 160L)) {
                if (waitMs > 0L) delay(waitMs)
                if (runCatching { heroCtaFocusRequester.requestFocus() }.isSuccess) break
            }
        }
    }
    LaunchedEffect(restorePillTarget) {
        val target = restorePillTarget ?: return@LaunchedEffect
        val req = when (target) {
            "xsmb" -> xsmbStripFocusRequester
            "weather" -> weatherStripFocusRequester
            "family" -> familyStripFocusRequester
            else -> heroCtaFocusRequester
        }
        withFrameNanos { }
        for (waitMs in longArrayOf(0L, 50L, 140L, 260L)) {
            if (waitMs > 0L) delay(waitMs)
            if (runCatching { req.requestFocus() }.isSuccess) break
        }
        onConsumedRestorePill()
    }
    val previewTint = when (activeTarget) {
        is BmkfHomePreviewTarget.Channel -> Color(0xFF1E1320)
        is BmkfHomePreviewTarget.YouTubeVideo -> Color(0xFF211014)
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

                                is BmkfHomePreviewTarget.YouTubeVideo -> {
                                    val v = activeTarget.video
                                    Text(
                                        text = v.title,
                                        color = Color.White,
                                        fontSize = 26.sp,
                                        lineHeight = 31.sp,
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
                                        AppleTvFormatBadge(text = v.categoryTag.uppercase(), isLive = false)
                                        Text(
                                            text = listOfNotNull(
                                                "TizenTube · Không quảng cáo",
                                                v.channelName,
                                                v.durationText.takeIf(String::isNotBlank)
                                            ).joinToString("  ·  "),
                                            color = CinemaTextPrimary.copy(alpha = 0.90f),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    AppleGlassButton(
                                        text = "Mở trên TizenTube",
                                        icon = Icons.Rounded.PlayArrow,
                                        emphasized = true,
                                        modifier = Modifier
                                            .focusRequester(heroCtaFocusRequester)
                                            .onFocusChanged { if (it.isFocused) lastFocusedHeroBtnIdx = 0 },
                                        onClick = { onPlayTizenTubeVideo(v) }
                                    )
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

                // 1b. Living-Room Bar: Family Daily Glance (55%) + Weather (25%) + XSMB Lottery (20%)
                if (settings.showFamilyGlanceBar) {
                    item(key = "family_daily_glance", contentType = "family_strip") {
                        val upHeroReq = {
                            val hasSecondaryBtn = (activeTarget as? BmkfHomePreviewTarget.Movie)?.item?.source != SourceId.SPORT_TV &&
                                activeTarget is BmkfHomePreviewTarget.Movie
                            when {
                                activeTarget == null -> FocusRequester.Default
                                hasSecondaryBtn && lastFocusedHeroBtnIdx == 1 -> heroDetailCtaFocusRequester
                                else -> heroCtaFocusRequester
                            }
                        }
                        val scrollToTopIfNeeded = {
                            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                                scope.launch { listState.animateScrollToItem(0) }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 36.dp),
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FamilyDailyGlanceStrip(
                                repository = app.familyDailyRepository,
                                upFocusRequesterProvider = upHeroReq,
                                stripFocusRequester = familyStripFocusRequester,
                                rightFocusRequester = weatherStripFocusRequester,
                                horizontalPadding = 0.dp,
                                compactForWeatherBar = true,
                                onFocused = scrollToTopIfNeeded,
                                onOpenDetail = onOpenFamilyGlance,
                                modifier = Modifier.weight(0.55f)
                            )
                            WeatherHomeGlancePill(
                                repository = app.weatherRepository,
                                upFocusRequesterProvider = upHeroReq,
                                leftFocusRequester = familyStripFocusRequester,
                                rightFocusRequester = xsmbStripFocusRequester,
                                pillFocusRequester = weatherStripFocusRequester,
                                onFocused = scrollToTopIfNeeded,
                                onOpenWeather = onOpenWeather,
                                modifier = Modifier.weight(0.25f)
                            )
                            XsmbHomeGlancePill(
                                repository = app.xsmbRepository,
                                upFocusRequesterProvider = upHeroReq,
                                leftFocusRequester = weatherStripFocusRequester,
                                pillFocusRequester = xsmbStripFocusRequester,
                                onFocused = scrollToTopIfNeeded,
                                onOpenXsmb = onOpenXsmbLottery,
                                modifier = Modifier.weight(0.20f)
                            )
                        }
                    }
                }

                // 2. Prominent Football & Live Sports Shelf (TOP OF HOME + SportzX 1-Click Card!)
                if (sportMatches.isNotEmpty() || sportzXInstalled) {
                    item(key = "home_live_sports_top", contentType = "shelf_sport") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeaderRow(
                                title = "Bóng đá Trực tiếp & Lịch thi đấu",
                                subtitle = if (sportzXInstalled) "5 đài BLV tiếng Việt · SportzX Live" else "5 đài BLV tiếng Việt & Kênh FAST 24/7",
                                modifier = Modifier.padding(horizontal = 36.dp)
                            )
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                                LazyRow(
                                    state = shelfState("live_sport_top"),
                                    contentPadding = PaddingValues(horizontal = 36.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(
                                        items = sportMatches,
                                        key = { "hsport_${it.uniqueKey}" },
                                        contentType = { "movie_card" }
                                    ) { match ->
                                        WideFeatureCard(
                                            movie = match,
                                            cardWidth = 200.dp,
                                            onFocused = { pendingTarget = BmkfHomePreviewTarget.Movie(match) },
                                            onClick = { onQuickPlay(match) }
                                        )
                                    }
                                    if (sportzXInstalled) {
                                        item(key = "hsport_app_sportzx", contentType = "quick_action") {
                                            BmkfQuickAppShelfCard(
                                                badge = "APP THỂ THAO",
                                                title = "Mở SportzX Live",
                                                subtitle = "Bóng đá · Ngoại Hạng Anh · C1",
                                                accentColor = CinemaLiveGreen,
                                                cardBg = Color(0xFF0D231A),
                                                onClick = { onLaunchExternalApp("com.sportzx.live") }
                                            )
                                        }
                                    }
                                    item(key = "hsport_open_hub", contentType = "quick_action") {
                                        BmkfQuickAppShelfCard(
                                            badge = "LỊCH ĐẤU",
                                            title = "Xem tất cả Thể thao",
                                            subtitle = "Đủ 5 đài BLV & kênh 24/7",
                                            accentColor = CinemaGold,
                                            cardBg = Color(0xFF1A1710),
                                            onClick = onSwitchToSportTab
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2b. TizenTube Suggested YouTube Videos Shelf (1-Click ad-free playback!)
                if (tizenTubeVideos.isNotEmpty() || tizenTubeInstalled) {
                    item(key = "home_tizentube_suggest", contentType = "shelf_youtube") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeaderRow(
                                title = "TizenTube · Video YouTube Gợi Ý",
                                subtitle = "Thời sự VTV24 · Highlight Bóng đá · Nhạc Bolero (Không quảng cáo)",
                                modifier = Modifier.padding(horizontal = 36.dp)
                            )
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                                LazyRow(
                                    state = shelfState("tizentube_row"),
                                    contentPadding = PaddingValues(horizontal = 36.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(
                                        items = tizenTubeVideos,
                                        key = { "ytt_${it.videoId}" },
                                        contentType = { "yt_card" }
                                    ) { video ->
                                        BmkfTizenTubeVideoCard(
                                            video = video,
                                            onFocused = { pendingTarget = BmkfHomePreviewTarget.YouTubeVideo(video) },
                                            onClick = { onPlayTizenTubeVideo(video) }
                                        )
                                    }
                                    if (tizenTubeInstalled) {
                                        item(key = "ytt_open_app", contentType = "quick_action") {
                                            BmkfQuickAppShelfCard(
                                                badge = "YOUTUBE TV",
                                                title = "Mở TizenTube",
                                                subtitle = "YouTube sạch 0 quảng cáo",
                                                accentColor = CinemaLiveRed,
                                                cardBg = Color(0xFF211014),
                                                onClick = { onLaunchExternalApp(TizenTubeSuggestRepository.TIZENTUBE_PACKAGE) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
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

@Composable
private fun BmkfTizenTubeVideoCard(
    video: TizenTubeVideoItem,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val thumbReq = rememberThumbRequest(video.thumbnailUrl)

    Column(
        modifier = Modifier
            .width(204.dp)
            .zIndex(if (focused) 3f else 0f)
            .tvFocusScale(focused = focused, focusedScale = 1.045f),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(13.dp))
                .background(CinemaSurface)
                .border(
                    width = if (focused) 2.5.dp else 0.75.dp,
                    color = if (focused) Color.White else CinemaBorderSubtle,
                    shape = RoundedCornerShape(13.dp)
                )
                .onFocusChanged { if (it.isFocused) onFocused() }
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        ) {
            AsyncImage(
                model = thumbReq,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xD9E50914))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = video.categoryTag,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
            if (video.durationText.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = video.durationText,
                        color = Color.White,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = video.title,
                color = if (focused) Color.White else CinemaTextPrimary,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = video.channelName,
                color = CinemaTextSecondary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BmkfQuickAppShelfCard(
    badge: String,
    title: String,
    subtitle: String,
    accentColor: Color,
    cardBg: Color,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    Column(
        modifier = Modifier
            .width(196.dp)
            .zIndex(if (focused) 3f else 0f)
            .tvFocusScale(focused = focused, focusedScale = 1.045f),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(13.dp))
                .background(if (focused) CinemaSurfaceFocused else cardBg)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else accentColor.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(13.dp)
                )
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = badge,
                    color = accentColor,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        color = CinemaTextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
