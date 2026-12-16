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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.bmkf.tv.ui.components.ContinueWatchingCard
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.HomeSkeletonLoading
import com.bmkf.tv.ui.components.SectionHeaderRow
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.normalizeEpisodeLabel
import com.bmkf.tv.ui.components.normalizeYearLabel
import com.bmkf.tv.ui.components.prettifyCardTitle
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay

private val FEATURED_TV_IDS = listOf(
    "vtv1", "vtv3", "htv7", "onsports", "hbo", "cinemax",
    "warnertv", "discovery", "cartoonnetwork", "kbsworld", "sctv6", "thvl1"
)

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
    onPlayLiveChannel: (LiveChannel) -> Unit
) {
    val rawHistory by app.storage.history.collectAsState()
    val settings by app.storage.settings.collectAsState()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val epgMap by app.liveTvRepository.epgByChannel.collectAsState()
    val favoriteChannelIds by app.storage.favoriteChannelIds.collectAsState()
    val recentChannelIds by app.storage.recentChannelIds.collectAsState()
    val favChannelSet = remember(favoriteChannelIds) { favoriteChannelIds.toSet() }
    val recentChannelSet = remember(recentChannelIds) { recentChannelIds.toSet() }

    // Strictly filter out Sport TV matches from movie Continue Watching shelf!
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

    val heroPool = remember(movieSections) {
        movieSections.firstOrNull()?.movies?.take(8).orEmpty()
    }
    var pendingFocusedMovie by remember { mutableStateOf<MovieItem?>(null) }
    var settledHeroMovie by remember { mutableStateOf<MovieItem?>(null) }

    // 140ms settle debounce so rapid D-Pad sweeps across cards never thrash backdrop decoding!
    LaunchedEffect(pendingFocusedMovie) {
        val candidate = pendingFocusedMovie ?: return@LaunchedEffect
        delay(140L)
        settledHeroMovie = candidate
    }

    val heroMovie = settledHeroMovie ?: heroPool.firstOrNull()
    val activeDotIdx = remember(heroMovie, heroPool) {
        heroPool.indexOfFirst { it.uniqueKey == heroMovie?.uniqueKey }.takeIf { it >= 0 } ?: 0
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
    val columnSpec = rememberGentleBringIntoViewSpec(topMargin = 54.dp, bottomMargin = 24.dp)

    Box(modifier = Modifier.fillMaxSize().background(CinemaBackground)) {
        AppleTvHeroBackdrop(
            imageUrl = heroMovie?.backdropUrl?.ifBlank { heroMovie.posterUrl },
            fallbackTint = Color(0xFF161F33),
            dimmed = isScrolled
        )

        CompositionLocalProvider(LocalBringIntoViewSpec provides columnSpec) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 58.dp, bottom = 34.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Proportionally sized Top Shelf Editorial Hero (178.dp -> first shelf fits 100% on 540dp TV!)
                item(key = "home_editorial_hero") {
                    val m = heroMovie
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 36.dp)
                            .height(178.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth(0.60f),
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Text(
                                text = m?.let { prettifyCardTitle(it.title) } ?: "BMKF TV Cinema 4K",
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.5).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(Modifier.height(5.dp))

                            if (m != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val fmtBadge = when {
                                        m.quality.contains("4K", true) -> "4K"
                                        m.quality.isNotBlank() -> "HD"
                                        else -> "HD"
                                    }
                                    AppleTvFormatBadge(text = fmtBadge)

                                    val rating = m.rating.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
                                    if (rating != null) {
                                        Text(
                                            text = "★ $rating",
                                            color = CinemaGold,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    val metaParts = buildList {
                                        normalizeYearLabel(m.year).takeIf { it.isNotBlank() }?.let { add(it) }
                                        val ep = m.episodeCurrent.trim()
                                        if (m.mediaType == MediaType.SERIES && ep.isNotBlank() && !ep.equals("Full", true)) {
                                            add(normalizeEpisodeLabel(ep))
                                        }
                                        if (m.lang.isNotBlank()) {
                                            add(if (m.lang.contains("Thuyết", true)) "Thuyết minh" else "Vietsub")
                                        }
                                    }.joinToString("  ·  ")

                                    if (metaParts.isNotBlank()) {
                                        Text(
                                            text = metaParts,
                                            color = CinemaTextPrimary.copy(alpha = 0.88f),
                                            fontSize = 12.5.sp,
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
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = desc,
                                        color = CinemaTextSecondary.copy(alpha = 0.86f),
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(10.dp))

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    AppleGlassButton(
                                        text = "Phát ngay",
                                        icon = Icons.Rounded.PlayArrow,
                                        emphasized = true,
                                        modifier = Modifier.focusRequester(contentFocusRequester),
                                        onClick = { onQuickPlay(m) }
                                    )
                                    AppleGlassButton(
                                        text = "Chi tiết",
                                        icon = Icons.Rounded.Info,
                                        onClick = { onOpenDetail(m) }
                                    )
                                }
                            }
                        }

                        if (heroPool.size > 1) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                repeat(heroPool.size) { dotIdx ->
                                    val active = dotIdx == activeDotIdx
                                    Box(
                                        modifier = Modifier
                                            .width(if (active) 16.dp else 5.dp)
                                            .height(5.dp)
                                            .clip(CircleShape)
                                            .background(if (active) Color.White else Color.White.copy(alpha = 0.28f))
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Continue Watching Shelf (Movies & Series only)
                if (vodHistory.isNotEmpty()) {
                    item(key = "home_continue_watching") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeaderRow(
                                title = "Tiếp tục xem",
                                subtitle = "${vodHistory.size} phim đang dở",
                                modifier = Modifier.padding(horizontal = 36.dp)
                            )
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 36.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = vodHistory,
                                        key = { _, entry -> "cw_${entry.movie.uniqueKey}" }
                                    ) { _, entry ->
                                        ContinueWatchingCard(
                                            entry = entry,
                                            cardWidth = 196.dp,
                                            onFocused = { pendingFocusedMovie = entry.movie },
                                            onClick = { onQuickPlay(entry.movie) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Quick Live TV Shelf (VTV, HTV, ON Sports, HBO, Discovery, Cartoon Network...)
                if (featuredChannels.isNotEmpty()) {
                    item(key = "home_quick_livetv") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeaderRow(
                                title = "Truyền hình Trực tiếp",
                                subtitle = "VTV · HTV · Quốc Tế · Thể thao",
                                modifier = Modifier.padding(horizontal = 36.dp)
                            )
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 36.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    itemsIndexed(
                                        items = featuredChannels,
                                        key = { _, ch -> "home_tv_${ch.id}" }
                                    ) { _, channel ->
                                        val nowProg = remember(channel.tvgId, channel.id, epgMap) {
                                            app.liveTvRepository.nowNextFor(channel).now
                                        }
                                        AppleTvChannelCard(
                                            channel = channel,
                                            nowProgram = nowProg,
                                            isFavorite = channel.id in favChannelSet,
                                            isRecent = channel.id in recentChannelSet,
                                            cardWidth = 196.dp,
                                            onClick = { onPlayLiveChannel(channel) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Curated Movie & Series Shelves
                itemsIndexed(
                    items = movieSections,
                    key = { _, sec -> "sec_${sec.id}" }
                ) { _, section ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeaderRow(
                            title = prettifyCardTitle(section.title),
                            modifier = Modifier.padding(horizontal = 36.dp)
                        )
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                itemsIndexed(
                                    items = section.movies,
                                    key = { _, m -> "${section.id}_${m.uniqueKey}" }
                                ) { _, movie ->
                                    WideFeatureCard(
                                        movie = movie,
                                        cardWidth = 196.dp,
                                        onFocused = { pendingFocusedMovie = movie },
                                        onClick = { onOpenDetail(movie) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Live Sports Shelf at Bottom
                itemsIndexed(
                    items = sportSections,
                    key = { _, sec -> "sport_sec_${sec.id}" }
                ) { _, section ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeaderRow(
                            title = prettifyCardTitle(section.title),
                            subtitle = "Trực tiếp BLV & FAST 24/7",
                            modifier = Modifier.padding(horizontal = 36.dp)
                        )
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 36.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                itemsIndexed(
                                    items = section.movies,
                                    key = { _, m -> "sp_${section.id}_${m.uniqueKey}" }
                                ) { _, match ->
                                    WideFeatureCard(
                                        movie = match,
                                        cardWidth = 196.dp,
                                        onClick = { onQuickPlay(match) }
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
