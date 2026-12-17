package com.bmkf.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.voice.QrCodeGenerator
import com.bmkf.tv.ui.components.AppleGlassButton
import com.bmkf.tv.ui.components.AppleTvChannelCard
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.SectionHeaderRow
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.nonFocusableTap
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.components.tvFocusScale
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.CinemaVoiceBlue
import kotlinx.coroutines.Job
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
    val recentSearches by app.storage.recentSearches.collectAsState()
    val preferredRemoteUrl by app.preferredRemoteUrl.collectAsState()
    val favChannelSet = remember(favoriteChannelIds) { favoriteChannelIds.toSet() }
    val settings by app.storage.settings.collectAsState()

    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var lastExecutedQuery by remember { mutableStateOf("") }
    var isEditingQuery by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var showPhoneQrModal by remember { mutableStateOf(false) }
    var movieResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var sportResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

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

    fun executeSearch(term: String, saveHistory: Boolean = true, hideKeyboard: Boolean = true) {
        val clean = term.trim()
        if (clean.length < 2) return
        if (hideKeyboard) {
            isEditingQuery = false
            keyboardController?.hide()
        }
        if (saveHistory) {
            app.storage.addRecentSearch(clean)
        }
        lastExecutedQuery = clean
        searchJob?.cancel()
        searchJob = scope.launch {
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

    LaunchedEffect(query, isEditingQuery) {
        val clean = query.trim()
        if (isEditingQuery && clean.length >= 2 && !clean.equals(lastExecutedQuery, ignoreCase = true)) {
            delay(380L)
            executeSearch(clean, saveHistory = false, hideKeyboard = false)
        }
    }

    BackHandler(enabled = true) {
        if (isEditingQuery) {
            isEditingQuery = false
            keyboardController?.hide()
            if (query.trim().length >= 2) {
                app.storage.addRecentSearch(query.trim())
            }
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
            executeSearch(initialQuery, saveHistory = true)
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

    val chipItems = remember(recentSearches) {
        val recentFormatted = recentSearches.map { "recent" to it }
        val quickFiltered = QUICK_SEARCH_TAGS
            .filter { tag -> recentSearches.none { it.equals(tag, ignoreCase = true) } }
            .map { "quick" to it }
        recentFormatted + quickFiltered
    }

    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 36.dp)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 20.dp, bottomMargin = 32.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(top = 18.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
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
                                        val nk = ev.nativeKeyEvent
                                        if (nk.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                        when (nk.keyCode) {
                                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                                isEditingQuery = false
                                                keyboardController?.hide()
                                                if (query.trim().length >= 2) app.storage.addRecentSearch(query.trim())
                                                scope.launch {
                                                    delay(30L)
                                                    runCatching { firstChipFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            KeyEvent.KEYCODE_ESCAPE -> {
                                                isEditingQuery = false
                                                keyboardController?.hide()
                                                scope.launch {
                                                    delay(30L)
                                                    runCatching { triggerFocusRequester.requestFocus() }
                                                }
                                                true
                                            }
                                            else -> false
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

            if (!preferredRemoteUrl.isNullOrBlank()) {
                TvActionButton(
                    label = "QR ĐT",
                    icon = Icons.Rounded.QrCode2,
                    primary = false,
                    onClick = { showPhoneQrModal = true }
                )
            }

            if (query.isNotEmpty()) {
                TvActionButton(
                    label = "Xóa",
                    icon = Icons.Rounded.Clear,
                    primary = false,
                    onClick = {
                        searchJob?.cancel()
                        isSearching = false
                        query = ""
                        lastExecutedQuery = ""
                        isEditingQuery = false
                        hasSearched = false
                        movieResults = emptyList()
                        sportResults = emptyList()
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(chipItems, key = { _, pair -> "${pair.first}_${pair.second}" }) { idx, (kind, tag) ->
                    TvFilterChip(
                        label = if (kind == "recent") "⟲ $tag" else tag,
                        selected = query.equals(tag, ignoreCase = true),
                        modifier = if (idx == 0) Modifier.focusRequester(firstChipFocusRequester) else Modifier,
                        onClick = {
                            query = tag
                            executeSearch(tag)
                        }
                    )
                }
                if (recentSearches.isNotEmpty()) {
                    item(key = "clear_recent_searches") {
                        TvFilterChip(
                            label = "Xóa gần đây",
                            selected = false,
                            onClick = { app.storage.clearRecentSearches() }
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = isSearching) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Đang tìm “${query.trim()}” trên toàn bộ 7 nguồn phim, truyền hình & thể thao…",
                    color = CinemaTextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        when {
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
                                    onMenuOrLongClick = { app.storage.toggleFavoriteChannel(ch.id) },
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

            !isSearching && channelResults.isEmpty() && sportResults.isEmpty() && movieResults.isEmpty() -> {
                EmptyState(
                    title = "Không tìm thấy kết quả cho “${query.trim()}”",
                    subtitle = "Thử tìm tên tiếng Anh, tên kênh (HBO, VTV3) hoặc bấm “QR ĐT” để gõ tiếng Việt từ điện thoại."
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
                                    onMenuOrLongClick = { app.storage.toggleFavoriteChannel(ch.id) },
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
                                    onClick = {
                                        app.storage.addRecentSearch(query.trim())
                                        onPlaySport(match)
                                    }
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
                                    onClick = {
                                        app.storage.addRecentSearch(query.trim())
                                        onOpenMovieDetail(movie)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val remoteUrl = preferredRemoteUrl
    if (showPhoneQrModal && !remoteUrl.isNullOrBlank()) {
        PhoneSearchQrDialog(
            remoteUrl = remoteUrl,
            onDismiss = { showPhoneQrModal = false }
        )
    }
}

@Composable
private fun PhoneSearchQrDialog(
    remoteUrl: String,
    onDismiss: () -> Unit
) {
    val closeFocus = remember { FocusRequester() }
    val qrBitmap = remember(remoteUrl) { QrCodeGenerator.generate(remoteUrl, sizePx = 220) }
    val shortUrl = remember(remoteUrl) {
        remoteUrl.removePrefix("https://").removePrefix("http://").substringBefore('?')
    }

    LaunchedEffect(Unit) {
        delay(40L)
        runCatching { closeFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaBackground.copy(alpha = 0.84f))
                .nonFocusableTap { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(440.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(CinemaGlassStrong)
                    .border(1.25.dp, CinemaActiveRim, RoundedCornerShape(22.dp))
                    .nonFocusableTap { }
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Nhập & Điều khiển từ Điện thoại",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Mở Camera iPhone hoặc Android quét mã QR bên dưới để gõ tên phim tiếng Việt có dấu hoặc nói vào Mic điện thoại.",
                    color = CinemaTextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center
                )
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier
                            .size(164.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White)
                            .padding(8.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap,
                            contentDescription = "QR tìm kiếm điện thoại",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Text(
                    text = shortUrl,
                    color = if (remoteUrl.startsWith("https://", true)) CinemaLiveGreen else CinemaVoiceBlue,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                AppleGlassButton(
                    text = "Đóng",
                    emphasized = true,
                    modifier = Modifier.focusRequester(closeFocus),
                    onClick = onDismiss
                )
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

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .tvFocusScale(focused = focused, focusedScale = 1.015f, durationMillis = 85)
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
