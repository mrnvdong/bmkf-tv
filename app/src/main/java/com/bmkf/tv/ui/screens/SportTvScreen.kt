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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.ErrorRetryState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.onLeftOpenMenu
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberThumbRequest
import com.bmkf.tv.ui.theme.CinemaAccent
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.launch

private const val SPORT_COLUMNS = 3
private val SportCardShape = RoundedCornerShape(10.dp)
private val SportBadgeShape = RoundedCornerShape(5.dp)
private val SportCardBorderUnfocused = Color.White.copy(alpha = 0.08f)
private val SportCardScrim = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.45f to Color(0x5508090C),
    1.0f to Color(0xEE08090C)
)

private fun cleanSportTabLabel(raw: String): String {
    return raw
        .replace(Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF\\u2600-\\u27BF]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifBlank { raw }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SportTvScreen(
    repository: MovieRepository,
    contentFocusRequester: FocusRequester,
    onRequestOpenMenu: () -> Unit,
    onPlayLive: (PlayerLaunchPayload) -> Unit
) {
    val scope = rememberCoroutineScope()

    var tabs by remember { mutableStateOf<List<CatalogTab>>(emptyList()) }
    var selectedTabId by remember { mutableStateOf<String?>(null) }
    var selectedGenre by remember { mutableStateOf<String?>(null) }

    var items by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var tabsLoadedFocused by remember { mutableStateOf(false) }

    LaunchedEffect(refreshTick) {
        if (tabs.isEmpty() || refreshTick > 0) {
            val loadedTabs = runCatching {
                repository.getCatalogTabs(SourceId.SPORT_TV)
            }.getOrDefault(emptyList())
            tabs = loadedTabs
            if (selectedTabId == null || loadedTabs.none { it.id == selectedTabId }) {
                selectedTabId = loadedTabs.firstOrNull()?.id
            }
        }
    }

    LaunchedEffect(tabs.isNotEmpty()) {
        if (tabs.isNotEmpty() && !tabsLoadedFocused) {
            tabsLoadedFocused = true
            kotlinx.coroutines.delay(50L)
            runCatching { contentFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(selectedTabId, selectedGenre, refreshTick) {
        val tabId = selectedTabId ?: return@LaunchedEffect
        isLoading = true
        errorMessage = null
        currentPage = 1
        val result = runCatching {
            repository.getCatalog(
                sourceId = SourceId.SPORT_TV,
                catalogId = tabId,
                page = 1,
                genre = selectedGenre,
                bypassCache = refreshTick > 0
            )
        }
        result.onSuccess { paged ->
            items = paged.items
            hasMore = paged.hasMore
            isLoading = false
        }.onFailure { err ->
            items = emptyList()
            hasMore = false
            isLoading = false
            errorMessage = "Không tải được danh sách Sport TV: ${err.message.orEmpty()}"
        }
    }

    fun loadMore() {
        val tabId = selectedTabId ?: return
        if (isLoadingMore || !hasMore) return
        scope.launch {
            isLoadingMore = true
            val nextPage = currentPage + 1
            runCatching {
                repository.getCatalog(SourceId.SPORT_TV, tabId, page = nextPage, genre = selectedGenre)
            }.onSuccess { paged ->
                items = (items + paged.items).distinctBy { it.uniqueKey }
                currentPage = nextPage
                hasMore = paged.hasMore && paged.items.isNotEmpty()
            }
            isLoadingMore = false
        }
    }

    fun launchMatchDirectly(clickedIndex: Int) {
        val clicked = items.getOrNull(clickedIndex) ?: return
        val playlistWindow = items.take(60)
        val safeIdx = clickedIndex.coerceAtMost(playlistWindow.lastIndex).coerceAtLeast(0)
        val serverTitle = tabs.firstOrNull { it.id == selectedTabId }?.title ?: "Sport TV"
        val episodes = playlistWindow.mapIndexed { idx, match ->
            EpisodeItem(
                id = match.id,
                name = match.title,
                season = 1,
                episodeNumber = idx + 1,
                serverName = serverTitle,
                k20VideoId = match.id
            )
        }
        onPlayLive(
            PlayerLaunchPayload(
                movie = clicked,
                servers = listOf(EpisodeServer(serverName = serverTitle, season = 1, episodes = episodes)),
                initialServerIndex = 0,
                initialEpisodeIndex = safeIdx,
                resumePositionMs = 0L
            )
        )
    }

    val activeTab = tabs.firstOrNull { it.id == selectedTabId }
    val genres = activeTab?.genres.orEmpty()
    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 40.dp)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 16.dp, bottomMargin = 24.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(top = 24.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Sport TV Trực tiếp",
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Nhấn OK phát trực tiếp  •  CH+/CH- chuyển trận nhanh",
                    color = CinemaTextMuted,
                    fontSize = 12.sp
                )
            }
            TvActionButton(
                label = "Cập nhật",
                icon = Icons.Rounded.Refresh,
                primary = false,
                modifier = Modifier
                    .let { if (tabs.isEmpty()) it.focusRequester(contentFocusRequester) else it }
                    .onLeftOpenMenu(onRequestOpenMenu),
                onClick = { refreshTick++ }
            )
        }

        Spacer(Modifier.height(12.dp))

        if (tabs.isNotEmpty()) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(tabs, key = { _, t -> t.id }) { idx, tab ->
                        val chipMod = Modifier
                            .let { if (idx == 0) it.focusRequester(contentFocusRequester) else it }
                            .let { if (idx == 0) it.onLeftOpenMenu(onRequestOpenMenu) else it }
                        TvFilterChip(
                            label = cleanSportTabLabel(tab.title),
                            selected = tab.id == selectedTabId,
                            modifier = chipMod,
                            onClick = {
                                if (selectedTabId != tab.id) {
                                    selectedGenre = null
                                    selectedTabId = tab.id
                                }
                            }
                        )
                    }
                }
            }
        }

        if (genres.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "sport_genre_all") {
                        TvFilterChip(
                            label = "Tất cả môn",
                            selected = selectedGenre == null,
                            modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                            onClick = { selectedGenre = null }
                        )
                    }
                    itemsIndexed(genres, key = { _, g -> "sg_${g.slug}" }) { _, g ->
                        TvFilterChip(
                            label = cleanSportTabLabel(g.name),
                            selected = selectedGenre == g.slug,
                            onClick = { selectedGenre = g.slug }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            isLoading -> LoadingState("Đang tải lịch thi đấu & kênh thể thao...")
            errorMessage != null -> ErrorRetryState(
                message = errorMessage!!,
                onRetry = { refreshTick++ }
            )
            items.isEmpty() -> EmptyState(
                title = "Hiện chưa có trận đấu trong mục này",
                subtitle = "Hãy thử chuyển sang Kênh TV 24/7 hoặc Xem lại."
            )
            else -> {
                CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(SPORT_COLUMNS),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp, start = 40.dp, end = 40.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        itemsIndexed(
                            items = items,
                            key = { _, item -> item.uniqueKey },
                            contentType = { _, _ -> "sport_card" }
                        ) { index, match ->
                            SportMatchCard(
                                match = match,
                                modifier = if (index % SPORT_COLUMNS == 0) {
                                    Modifier.onLeftOpenMenu(onRequestOpenMenu)
                                } else Modifier,
                                onClick = { launchMatchDirectly(index) }
                            )
                        }

                        if (hasMore) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "sport_load_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isLoadingMore) {
                                        CircularProgressIndicator(color = Color.White)
                                    } else {
                                        TvActionButton(
                                            label = "Tải thêm (${items.size}+)",
                                            primary = false,
                                            onClick = { loadMore() }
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
}

@Composable
private fun SportMatchCard(
    match: MovieItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "sportScale"
    )

    val imageUrl = match.backdropUrl.ifBlank { match.posterUrl }
    val request = rememberThumbRequest(imageUrl)

    val isLive = match.quality.contains("LIVE", ignoreCase = true) ||
        match.title.contains("LIVE", ignoreCase = true) ||
        match.title.startsWith("🔴")
    val cleanTitle = remember(match.title) { cleanSportTabLabel(match.title) }
    val cleanBadge = remember(match.quality, isLive) {
        val stripped = cleanSportTabLabel(match.quality)
        when {
            isLive && (stripped.isBlank() || stripped.equals("LIVE", ignoreCase = true)) -> "● LIVE"
            else -> stripped
        }
    }
    val dedupMeta = remember(match.episodeCurrent, match.originTitle, cleanTitle, cleanBadge) {
        val badgeTokens = cleanBadge
            .removePrefix("●")
            .split("•", "|")
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .toSet()
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        listOf(match.episodeCurrent, match.originTitle)
            .flatMap { it.split("•", "|") }
            .forEach { rawPart ->
                val cleaned = cleanSportTabLabel(rawPart)
                    .replace(Regex("""\b(\w+)\s+\1\b""", RegexOption.IGNORE_CASE), "$1")
                    .trim()
                val norm = cleaned.lowercase()
                if (cleaned.isNotBlank() &&
                    norm != cleanTitle.lowercase() &&
                    norm !in badgeTokens &&
                    seen.add(norm)
                ) {
                    result.add(cleaned)
                }
            }
        result.take(3).joinToString(" • ")
    }
    val isHot = cleanBadge.equals("HOT", ignoreCase = true)
    val badgeBg = when {
        isLive || isHot -> CinemaAccent
        match.quality == "24/7 TV" -> CinemaLiveGreen.copy(alpha = 0.85f)
        else -> CinemaBackground.copy(alpha = 0.84f)
    }
    val isCrestLogo = match.quality.contains("24/7", ignoreCase = true) ||
        imageUrl.contains("imgts.", ignoreCase = true) ||
        imageUrl.contains("static.sportsfeed.pro", ignoreCase = true) ||
        imageUrl.contains("img.thesports.com", ignoreCase = true) ||
        imageUrl.contains("img.cltvap.cc", ignoreCase = true) ||
        imageUrl.contains("vnres.co", ignoreCase = true) ||
        imageUrl.contains("wikimedia.org", ignoreCase = true) ||
        imageUrl.contains("imgur.com", ignoreCase = true) ||
        imageUrl.contains("apiv3.apifootball.com/badges", ignoreCase = true)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .zIndex(if (focused) 3f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(SportCardShape)
            .background(CinemaSurface)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else SportCardBorderUnfocused,
                shape = SportCardShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        AsyncImage(
            model = request,
            contentDescription = cleanTitle,
            contentScale = if (isCrestLogo) ContentScale.Fit else ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = if (isCrestLogo) {
                Modifier.fillMaxSize().padding(top = 12.dp, bottom = 72.dp, start = 62.dp, end = 62.dp)
            } else {
                Modifier.fillMaxSize()
            }
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SportCardScrim)
        )

        if (cleanBadge.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(SportBadgeShape)
                    .background(badgeBg)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = cleanBadge,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp)
        ) {
            Text(
                text = cleanTitle,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 17.sp
            )
            if (dedupMeta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = dedupMeta,
                    color = CinemaTextPrimary.copy(alpha = 0.74f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
