package com.bmkf.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.components.AppleTvChannelCard
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.SectionHeaderRow
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.Normalizer

private val QUICK_SEARCH_TAGS = listOf(
    "HBO",
    "VTV3",
    "Ngoại hạng Anh",
    "4K",
    "Hàn Quốc",
    "Hành động",
    "Hoạt hình",
    "Conan",
    "Avengers"
)

private val FEATURED_IDLE_CHANNEL_IDS = listOf("hbo", "vtv3", "cartoonnetwork", "discovery")
private const val SEARCH_COLUMNS = 4
private val SearchCapsuleShape = RoundedCornerShape(50)

private fun normalizeSearchToken(raw: String): String {
    val decomposed = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
    return decomposed
        .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        .replace('đ', 'd')
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    app: BmkfTvApp,
    homeSections: List<HomeSection> = emptyList(),
    initialQuery: String = "",
    onBack: () -> Unit,
    onOpenVoice: (() -> Unit)? = null,
    onPlayChannel: (LiveChannel) -> Unit,
    onPlaySport: (MovieItem) -> Unit,
    onOpenMovieDetail: (MovieItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val epgMap by app.liveTvRepository.epgByChannel.collectAsState()
    val favoriteChannelIds by app.storage.favoriteChannelIds.collectAsState()
    val favChannelSet = remember(favoriteChannelIds) { favoriteChannelIds.toSet() }
    val settings by app.storage.settings.collectAsState()

    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var isEditingQuery by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var movieResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var sportResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }

    val triggerFocusRequester = remember { FocusRequester() }
    val textFieldFocusRequester = remember { FocusRequester() }
    val firstChipFocusRequester = remember { FocusRequester() }

    val visibleChannels = remember(allChannels, settings.hideAdultContent) {
        app.liveTvRepository.visibleChannels(showAll = false)
    }

    val idleFeaturedChannels = remember(visibleChannels) {
        val byId = visibleChannels.associateBy { it.id }
        val picked = FEATURED_IDLE_CHANNEL_IDS.mapNotNull { byId[it] }.toMutableList()
        visibleChannels.forEach { ch ->
            if (picked.size < 4 && picked.none { it.id == ch.id }) picked += ch
        }
        picked
    }

    val trendingSuggestions = remember(homeSections) {
        val base = homeSections.ifEmpty { app.repository.getCachedHomeIfValid().orEmpty() }
        base
            .filter { it.source != SourceId.SPORT_TV }
            .flatMap { it.movies }
            .distinctBy { it.uniqueKey }
            .take(12)
    }

    val channelResults = remember(query, visibleChannels) {
        val clean = query.trim()
        if (clean.length < 2) emptyList()
        else {
            val normQ = normalizeSearchToken(clean)
            visibleChannels.filter { ch ->
                normalizeSearchToken(ch.name).contains(normQ) ||
                    normalizeSearchToken(ch.curatedGroup).contains(normQ) ||
                    ch.number.toString() == clean
            }.take(12)
        }
    }

    fun executeSearch(term: String) {
        val clean = term.trim()
        if (clean.length < 2) return
        isEditingQuery = false
        keyboardController?.hide()
        scope.launch {
            isSearching = true
            hasSearched = true
            val (movies, sports) = runCatching {
                app.repository.searchUnified(clean)
            }.getOrDefault(emptyList<MovieItem>() to emptyList())
            movieResults = movies
            sportResults = sports
            isSearching = false
        }
    }

    BackHandler(enabled = true) {
        if (isEditingQuery) {
            isEditingQuery = false
            keyboardController?.hide()
            scope.launch {
                delay(40L)
                runCatching { triggerFocusRequester.requestFocus() }
            }
        } else {
            onBack()
        }
    }

    LaunchedEffect(Unit) {
        delay(45L)
        if (initialQuery.trim().length >= 2) {
            executeSearch(initialQuery)
        }
        runCatching { triggerFocusRequester.requestFocus() }
    }

    LaunchedEffect(isEditingQuery) {
        if (isEditingQuery) {
            delay(45L)
            runCatching { textFieldFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 36.dp)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 20.dp, bottomMargin = 32.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(top = 20.dp)
    ) {
        // Top Apple TV Frosted Search Capsule Row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 36.dp)
        ) {
            TvActionButton(
                label = "Quay lại",
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                primary = false,
                onClick = onBack
            )

            if (isEditingQuery) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(SearchCapsuleShape)
                        .background(CinemaSurfaceFocused)
                        .border(2.25.dp, Color.White, SearchCapsuleShape)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "Nhập tên phim, kênh TV (HBO, VTV3) hoặc trận cầu…",
                                    color = CinemaTextMuted,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                cursorBrush = SolidColor(Color.White),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { executeSearch(query) }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(textFieldFocusRequester)
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                                            ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                                        ) {
                                            isEditingQuery = false
                                            keyboardController?.hide()
                                            scope.launch {
                                                delay(30L)
                                                runCatching { firstChipFocusRequester.requestFocus() }
                                            }
                                            true
                                        } else {
                                            false
                                        }
                                    }
                            )
                        }
                    }
                }
            } else {
                SearchCapsuleTrigger(
                    query = query,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(triggerFocusRequester),
                    onClick = { isEditingQuery = true }
                )
            }

            TvActionButton(
                label = "Tìm",
                icon = Icons.Rounded.Search,
                primary = true,
                onClick = {
                    if (query.trim().length >= 2) executeSearch(query) else isEditingQuery = true
                }
            )

            if (onOpenVoice != null) {
                TvActionButton(
                    label = "Nói",
                    icon = Icons.Rounded.Mic,
                    primary = false,
                    onClick = onOpenVoice
                )
            }

            if (query.isNotEmpty()) {
                TvActionButton(
                    label = "Xóa",
                    icon = Icons.Rounded.Clear,
                    primary = false,
                    onClick = {
                        query = ""
                        isEditingQuery = false
                        hasSearched = false
                        movieResults = emptyList()
                        sportResults = emptyList()
                    }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // 1-Click Quick Capsules (Channels, Leagues & Movie Genres)
        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(QUICK_SEARCH_TAGS) { idx, tag ->
                    TvFilterChip(
                        label = tag,
                        selected = query.equals(tag, ignoreCase = true),
                        modifier = if (idx == 0) Modifier.focusRequester(firstChipFocusRequester) else Modifier,
                        onClick = {
                            query = tag
                            executeSearch(tag)
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        when {
            isSearching -> {
                LoadingState("Đang tìm kiếm \"$query\" trên toàn bộ nguồn…")
            }

            !hasSearched && channelResults.isEmpty() -> {
                CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(SEARCH_COLUMNS),
                        contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 4.dp, bottom = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (idleFeaturedChannels.isNotEmpty()) {
                            item(span = { GridItemSpan(SEARCH_COLUMNS) }, key = "idle_tv_header") {
                                SectionHeaderRow(
                                    title = "Kênh Truyền hình Nổi bật",
                                    subtitle = "Mở nhanh HBO · VTV3 · Quốc Tế"
                                )
                            }
                            items(idleFeaturedChannels, key = { "idle_ch_${it.id}" }) { ch ->
                                val nowProg = remember(ch.tvgId, ch.id, epgMap) { app.liveTvRepository.nowNextFor(ch).now }
                                AppleTvChannelCard(
                                    channel = ch,
                                    nowProgram = nowProg,
                                    isFavorite = ch.id in favChannelSet,
                                    cardWidth = null,
                                    onClick = { onPlayChannel(ch) }
                                )
                            }
                        }

                        if (trendingSuggestions.isNotEmpty()) {
                            item(span = { GridItemSpan(SEARCH_COLUMNS) }, key = "idle_movies_header") {
                                SectionHeaderRow(
                                    title = "Phim & Series Thịnh hành",
                                    subtitle = "Gợi ý xem ngay hôm nay"
                                )
                            }
                            items(trendingSuggestions, key = { "idle_mv_${it.uniqueKey}" }) { movie ->
                                WideFeatureCard(
                                    movie = movie,
                                    cardWidth = null,
                                    onClick = { onOpenMovieDetail(movie) }
                                )
                            }
                        }
                    }
                }
            }

            channelResults.isEmpty() && sportResults.isEmpty() && movieResults.isEmpty() -> {
                EmptyState(
                    title = "Không tìm thấy kết quả cho \"$query\"",
                    subtitle = "Thử tìm tên tiếng Anh, tên kênh (HBO, VTV3) hoặc chọn gợi ý phía trên."
                )
            }

            else -> {
                CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(SEARCH_COLUMNS),
                        contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 4.dp, bottom = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (channelResults.isNotEmpty()) {
                            item(span = { GridItemSpan(SEARCH_COLUMNS) }, key = "res_tv_header") {
                                SectionHeaderRow(
                                    title = "Kênh Truyền hình (${channelResults.size})",
                                    subtitle = "Phát trực tiếp"
                                )
                            }
                            items(channelResults, key = { "res_ch_${it.id}" }) { ch ->
                                val nowProg = remember(ch.tvgId, ch.id, epgMap) { app.liveTvRepository.nowNextFor(ch).now }
                                AppleTvChannelCard(
                                    channel = ch,
                                    nowProgram = nowProg,
                                    isFavorite = ch.id in favChannelSet,
                                    cardWidth = null,
                                    onClick = { onPlayChannel(ch) }
                                )
                            }
                        }

                        if (sportResults.isNotEmpty()) {
                            item(span = { GridItemSpan(SEARCH_COLUMNS) }, key = "res_sport_header") {
                                SectionHeaderRow(
                                    title = "Thể thao Trực tiếp (${sportResults.size})",
                                    subtitle = "Trận cầu & Giải đấu"
                                )
                            }
                            items(sportResults, key = { "res_sp_${it.uniqueKey}" }) { match ->
                                WideFeatureCard(
                                    movie = match,
                                    cardWidth = null,
                                    onClick = { onPlaySport(match) }
                                )
                            }
                        }

                        if (movieResults.isNotEmpty()) {
                            item(span = { GridItemSpan(SEARCH_COLUMNS) }, key = "res_movie_header") {
                                SectionHeaderRow(
                                    title = "Phim & Series (${movieResults.size})",
                                    subtitle = "Đa nguồn tốc độ cao"
                                )
                            }
                            items(movieResults, key = { "res_mv_${it.uniqueKey}" }) { movie ->
                                WideFeatureCard(
                                    movie = movie,
                                    cardWidth = null,
                                    onClick = { onOpenMovieDetail(movie) }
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
private fun SearchCapsuleTrigger(
    query: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.015f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "searchTriggerScale"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(SearchCapsuleShape)
            .background(if (focused) CinemaSurfaceFocused else CinemaSurface)
            .border(
                width = if (focused) 2.25.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = SearchCapsuleShape
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = if (focused) Color.White else CinemaTextMuted,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = query.ifBlank { "Nhấn OK để nhập tên phim, kênh TV (HBO, VTV3) hoặc trận bóng…" },
            color = if (query.isNotBlank()) CinemaTextPrimary else if (focused) Color.White.copy(alpha = 0.90f) else CinemaTextMuted,
            fontSize = 13.5.sp,
            fontWeight = if (query.isNotBlank() || focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
