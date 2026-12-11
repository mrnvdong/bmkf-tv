package com.bmkf.tv.ui.screens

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
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.ui.components.EmptyState
import com.bmkf.tv.ui.components.LoadingState
import com.bmkf.tv.ui.components.PosterMovieCard
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.WideFeatureCard
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.rememberNetflixBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val QUICK_SEARCH_TAGS = listOf(
    "Avengers", "One Piece", "Conan", "Harry Potter",
    "Doraemon", "Spider-Man", "Tây Du Ký", "Hàn Quốc", "4K"
)

private const val SEARCH_GRID_COLUMNS = 6
private val SearchTriggerShape = RoundedCornerShape(10.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    repository: MovieRepository,
    initialQuery: String = "",
    leftRailFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    onOpenDetail: (MovieItem) -> Unit
) {
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var isEditingQuery by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var movieResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var sportResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }

    val textFieldFocusRequester = remember { FocusRequester() }

    // Trending movies immediately populate idle Search so there is ZERO dead empty void!
    val trendingSuggestions = remember {
        repository.getCachedHomeIfValid()
            .orEmpty()
            .filter { it.source != SourceId.SPORT_TV }
            .flatMap { it.movies }
            .distinctBy { it.uniqueKey }
            .take(12)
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
                repository.searchUnified(clean)
            }.getOrDefault(emptyList<MovieItem>() to emptyList())
            movieResults = movies
            sportResults = sports
            isSearching = false
        }
    }

    // Pressing BACK while typing exits IME mode cleanly back to non-IME search bar (never traps D-pad!)
    BackHandler(enabled = isEditingQuery) {
        isEditingQuery = false
        keyboardController?.hide()
        scope.launch {
            delay(40L)
            runCatching { contentFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(isEditingQuery) {
        if (isEditingQuery) {
            delay(40L)
            runCatching { textFieldFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    LaunchedEffect(initialQuery) {
        if (initialQuery.trim().length >= 2) {
            executeSearch(initialQuery)
        }
    }

    val horizontalSpec = rememberNetflixBringIntoViewSpec(leadingOffset = 28.dp)
    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 16.dp, bottomMargin = 24.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(top = 22.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
        ) {
            if (isEditingQuery) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Nhập tên phim, diễn viên, trận bóng...", color = CinemaTextMuted) },
                    singleLine = true,
                    shape = SearchTriggerShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = CinemaSurface,
                        unfocusedContainerColor = CinemaSurface,
                        focusedTextColor = CinemaTextPrimary,
                        unfocusedTextColor = CinemaTextPrimary,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = CinemaBorderSubtle,
                        cursorColor = Color.White
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { executeSearch(query) }),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(textFieldFocusRequester)
                )
            } else {
                // Non-IME clickable trigger bar: NEVER opens TV keyboard or traps DPAD_LEFT until user clicks OK!
                SearchTriggerBar(
                    query = query,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(contentFocusRequester)
                        .focusProperties { left = leftRailFocusRequester },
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
            if (query.isNotEmpty()) {
                TvActionButton(
                    label = "Xóa",
                    icon = Icons.Rounded.Clear,
                    primary = false,
                    onClick = {
                        query = ""
                        isEditingQuery = false
                        movieResults = emptyList()
                        sportResults = emptyList()
                        hasSearched = false
                    }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Clean single row of quick suggestions (DPAD_LEFT on index 0 returns to Left Rail!)
        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalSpec) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(QUICK_SEARCH_TAGS) { idx, tag ->
                    TvFilterChip(
                        label = tag,
                        selected = query.equals(tag, ignoreCase = true),
                        modifier = if (idx == 0) Modifier.focusProperties { left = leftRailFocusRequester } else Modifier,
                        onClick = {
                            query = tag
                            executeSearch(tag)
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            isSearching -> LoadingState("Đang tìm \"$query\"...")
            !hasSearched -> {
                if (trendingSuggestions.isNotEmpty()) {
                    Text(
                        text = "Phim được tìm kiếm nhiều",
                        color = CinemaTextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 28.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(SEARCH_GRID_COLUMNS),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 4.dp, bottom = 36.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            itemsIndexed(
                                items = trendingSuggestions,
                                key = { _, m -> "trend_${m.uniqueKey}" }
                            ) { idx, movie ->
                                PosterMovieCard(
                                    movie = movie,
                                    cardWidth = 128.dp,
                                    modifier = if (idx % SEARCH_GRID_COLUMNS == 0) {
                                        Modifier.focusProperties { left = leftRailFocusRequester }
                                    } else Modifier,
                                    onClick = { onOpenDetail(movie) }
                                )
                            }
                        }
                    }
                } else {
                    EmptyState(
                        title = "Tìm kiếm phim & thể thao",
                        subtitle = "Nhấn OK vào ô tìm kiếm hoặc chọn từ khóa gợi ý phía trên."
                    )
                }
            }
            movieResults.isEmpty() && sportResults.isEmpty() -> EmptyState(
                title = "Không tìm thấy kết quả cho \"$query\"",
                subtitle = "Hãy thử rút gọn từ khóa hoặc gõ tên tiếng Anh của phim."
            )
            else -> {
                CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(SEARCH_GRID_COLUMNS),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 6.dp, bottom = 36.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        itemsIndexed(
                            items = movieResults,
                            key = { _, m -> "sm_${m.uniqueKey}" },
                            contentType = { _, _ -> "search_poster" }
                        ) { idx, movie ->
                            PosterMovieCard(
                                movie = movie,
                                cardWidth = 128.dp,
                                modifier = if (idx % SEARCH_GRID_COLUMNS == 0) {
                                    Modifier.focusProperties { left = leftRailFocusRequester }
                                } else Modifier,
                                onClick = { onOpenDetail(movie) }
                            )
                        }

                        if (sportResults.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "search_sport_header") {
                                Column(modifier = Modifier.padding(top = 12.dp)) {
                                    Text(
                                        text = "Thể thao trực tiếp (${sportResults.size})",
                                        color = CinemaTextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        contentPadding = PaddingValues(vertical = 4.dp)
                                    ) {
                                        itemsIndexed(sportResults, key = { _, s -> "ss_${s.uniqueKey}" }) { idx, match ->
                                            WideFeatureCard(
                                                movie = match,
                                                modifier = if (idx == 0) Modifier.focusProperties { left = leftRailFocusRequester } else Modifier,
                                                onClick = { onOpenDetail(match) }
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
}

@Composable
private fun SearchTriggerBar(
    query: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.015f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "searchTriggerScale"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(SearchTriggerShape)
            .background(if (focused) Color.White else CinemaSurface)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = SearchTriggerShape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = "Tìm kiếm",
            tint = if (focused) CinemaBackground else CinemaTextMuted,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = query.ifBlank { "Nhấn OK để nhập tên phim, diễn viên, trận bóng..." },
            color = when {
                focused -> CinemaBackground
                query.isNotBlank() -> CinemaTextPrimary
                else -> CinemaTextMuted
            },
            fontSize = 14.sp,
            fontWeight = if (focused || query.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
