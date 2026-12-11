package com.bmkf.tv.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.screens.BrowseCategoryScreen
import com.bmkf.tv.ui.screens.DetailScreen
import com.bmkf.tv.ui.screens.HomeScreen
import com.bmkf.tv.ui.screens.LibraryScreen
import com.bmkf.tv.ui.screens.SearchScreen
import com.bmkf.tv.ui.screens.SettingsScreen
import com.bmkf.tv.ui.screens.SportTvScreen
import com.bmkf.tv.ui.theme.CinemaAccent
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class TvNavTab(
    val label: String,
    val icon: ImageVector,
    val isSecondarySection: Boolean = false
) {
    SEARCH("Tìm kiếm", Icons.Rounded.Search),
    HOME("Trang chủ", Icons.Rounded.Home),
    MOVIES("Phim lẻ", Icons.Rounded.Movie),
    SERIES("Phim bộ", Icons.Rounded.LiveTv),
    LIBRARY("Thư viện", Icons.Rounded.Bookmarks),
    SPORT_TV("Sport TV", Icons.Rounded.SportsSoccer, isSecondarySection = true),
    SETTINGS("Cài đặt", Icons.Rounded.Settings, isSecondarySection = true)
}

private val COLLAPSED_RAIL_WIDTH = 56.dp
private val EXPANDED_RAIL_WIDTH = 220.dp
private val RailItemShape = RoundedCornerShape(10.dp)
private val RailRightFeather = Brush.horizontalGradient(
    0.0f to CinemaBackground,
    0.45f to CinemaBackground.copy(alpha = 0.72f),
    1.0f to Color.Transparent
)

@Composable
fun BmkfTvRoot(
    app: BmkfTvApp,
    searchShortcutTick: Int = 0,
    onExitApp: () -> Unit = {},
    onLaunchPlayer: (PlayerLaunchPayload) -> Unit
) {
    val scope = rememberCoroutineScope()

    var currentTab by remember { mutableStateOf(TvNavTab.HOME) }
    var activeDetailMovie by remember { mutableStateOf<MovieItem?>(null) }
    var searchInitialQuery by remember { mutableStateOf("") }
    var isQuickLoading by remember { mutableStateOf(false) }

    var railExpanded by remember { mutableStateOf(false) }
    var exitToastVisible by remember { mutableStateOf(false) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    val navFocusRequesters = remember { TvNavTab.entries.associateWith { FocusRequester() } }
    val contentFocusRequester = remember { FocusRequester() }
    val activeRailFocusRequester = navFocusRequesters[currentTab] ?: navFocusRequesters.getValue(TvNavTab.HOME)

    LaunchedEffect(searchShortcutTick) {
        if (searchShortcutTick > 0) {
            activeDetailMovie = null
            currentTab = TvNavTab.SEARCH
        }
    }

    LaunchedEffect(exitToastVisible) {
        if (exitToastVisible) {
            delay(2300L)
            exitToastVisible = false
        }
    }

    // Pure Netflix TV Back flow:
    // Detail -> closes Detail; Non-Home content -> opens Left Rail; Left Rail (non-Home) -> Home; Home -> double-Back exits
    BackHandler(enabled = true) {
        when {
            activeDetailMovie != null -> {
                activeDetailMovie = null
            }
            !railExpanded -> {
                runCatching { activeRailFocusRequester.requestFocus() }
            }
            currentTab != TvNavTab.HOME -> {
                currentTab = TvNavTab.HOME
                scope.launch {
                    delay(60L)
                    runCatching { contentFocusRequester.requestFocus() }
                }
            }
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs < 2400L) {
                    onExitApp()
                } else {
                    lastBackPressMs = now
                    exitToastVisible = true
                }
            }
        }
    }

    fun handleQuickPlay(movie: MovieItem) {
        scope.launch {
            isQuickLoading = true
            val detail = runCatching { app.repository.getMovieDetail(movie) }.getOrNull()
            isQuickLoading = false
            if (detail != null && detail.servers.isNotEmpty() && detail.servers.first().episodes.isNotEmpty()) {
                val saved = app.storage.getWatchProgress(movie.uniqueKey)
                val exactSrvIdx = saved?.let { prog ->
                    detail.servers.indexOfFirst { s -> s.episodes.any { it.id == prog.episodeId } }
                }?.takeIf { it >= 0 }
                val srvIdx = exactSrvIdx ?: saved?.let { prog ->
                    detail.servers.indexOfFirst { s -> prog.findMatchingEpisodeIndex(s.episodes) >= 0 }
                }?.takeIf { it >= 0 } ?: 0
                val eps = detail.servers[srvIdx].episodes
                val matchedEpIdx = saved?.findMatchingEpisodeIndex(eps) ?: -1
                val epIdx = matchedEpIdx.takeIf { it >= 0 } ?: 0
                val resumeMs = if (saved != null && matchedEpIdx >= 0) saved.positionMs else 0L

                val detailTitle = detail.item.title.trim()
                val looksRawSlug = detailTitle.length >= 12 &&
                    detailTitle == detailTitle.lowercase() &&
                    detailTitle.all { it.isLowerCase() || it.isDigit() || it == ' ' || it == '-' }
                val mergedMovie = detail.item.copy(
                    title = if (detailTitle.isBlank() || detailTitle.equals("Xem trực tiếp", ignoreCase = true) || looksRawSlug) {
                        movie.title.ifBlank { detail.item.title }
                    } else {
                        detail.item.title
                    },
                    posterUrl = detail.item.posterUrl.ifBlank { movie.posterUrl },
                    backdropUrl = detail.item.backdropUrl.ifBlank { movie.backdropUrl },
                    originTitle = detail.item.originTitle.ifBlank { movie.originTitle },
                    year = detail.item.year.ifBlank { movie.year },
                    quality = detail.item.quality.ifBlank { movie.quality }
                )

                onLaunchPlayer(
                    PlayerLaunchPayload(
                        movie = mergedMovie,
                        servers = detail.servers,
                        initialServerIndex = srvIdx,
                        initialEpisodeIndex = epIdx,
                        resumePositionMs = resumeMs,
                        imdbId = detail.imdbId
                    )
                )
            } else {
                activeDetailMovie = movie
            }
        }
    }

    fun handleOpenItem(movie: MovieItem) {
        if (movie.source == SourceId.SPORT_TV) {
            handleQuickPlay(movie)
        } else {
            activeDetailMovie = movie
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
    ) {
        AnimatedContent(
            targetState = activeDetailMovie,
            transitionSpec = {
                fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(120))
            },
            label = "rootDetailTransition"
        ) { detailMovie ->
            if (detailMovie != null) {
                DetailScreen(
                    movie = detailMovie,
                    repository = app.repository,
                    onBack = { activeDetailMovie = null },
                    onPlay = onLaunchPlayer,
                    onSearchOtherSources = { title ->
                        activeDetailMovie = null
                        searchInitialQuery = title
                        currentTab = TvNavTab.SEARCH
                    }
                )
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Main content area sits cleanly beside the 56dp rail — NEVER shifts when rail expands!
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = COLLAPSED_RAIL_WIDTH)
                    ) {
                        AnimatedContent(
                            targetState = currentTab,
                            transitionSpec = {
                                fadeIn(animationSpec = tween(140)) togetherWith fadeOut(animationSpec = tween(100))
                            },
                            label = "tabTransition",
                            modifier = Modifier.fillMaxSize()
                        ) { tab ->
                            when (tab) {
                                TvNavTab.HOME -> HomeScreen(
                                    repository = app.repository,
                                    leftRailFocusRequester = activeRailFocusRequester,
                                    contentFocusRequester = contentFocusRequester,
                                    onOpenDetail = ::handleOpenItem,
                                    onQuickPlay = ::handleQuickPlay
                                )

                                TvNavTab.MOVIES -> BrowseCategoryScreen(
                                    mediaType = MediaType.MOVIE,
                                    repository = app.repository,
                                    leftRailFocusRequester = activeRailFocusRequester,
                                    contentFocusRequester = contentFocusRequester,
                                    onOpenDetail = ::handleOpenItem
                                )

                                TvNavTab.SERIES -> BrowseCategoryScreen(
                                    mediaType = MediaType.SERIES,
                                    repository = app.repository,
                                    leftRailFocusRequester = activeRailFocusRequester,
                                    contentFocusRequester = contentFocusRequester,
                                    onOpenDetail = ::handleOpenItem
                                )

                                TvNavTab.SEARCH -> SearchScreen(
                                    repository = app.repository,
                                    initialQuery = searchInitialQuery,
                                    leftRailFocusRequester = activeRailFocusRequester,
                                    contentFocusRequester = contentFocusRequester,
                                    onOpenDetail = ::handleOpenItem
                                )

                                TvNavTab.LIBRARY -> LibraryScreen(
                                    storage = app.storage,
                                    leftRailFocusRequester = activeRailFocusRequester,
                                    contentFocusRequester = contentFocusRequester,
                                    onOpenDetail = ::handleOpenItem,
                                    onQuickPlay = ::handleQuickPlay
                                )

                                TvNavTab.SPORT_TV -> SportTvScreen(
                                    repository = app.repository,
                                    leftRailFocusRequester = activeRailFocusRequester,
                                    contentFocusRequester = contentFocusRequester,
                                    onPlayLive = onLaunchPlayer
                                )

                                TvNavTab.SETTINGS -> SettingsScreen(
                                    storage = app.storage,
                                    leftRailFocusRequester = activeRailFocusRequester,
                                    contentFocusRequester = contentFocusRequester
                                )
                            }
                        }
                    }

                    // Always-mounted Netflix TV Collapsible Left Navigation Rail (full-screen dim veil + 100% opaque rail when expanded!)
                    if (railExpanded) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(9f)
                                .background(CinemaBackground.copy(alpha = 0.68f))
                        )
                    }
                    NetflixLeftNavRail(
                        currentTab = currentTab,
                        expanded = railExpanded,
                        focusRequesters = navFocusRequesters,
                        contentFocusRequester = contentFocusRequester,
                        onExpandedChanged = { railExpanded = it },
                        onSelectTab = { tab ->
                            if (tab != TvNavTab.SEARCH) searchInitialQuery = ""
                            val changed = currentTab != tab
                            currentTab = tab
                            scope.launch {
                                delay(if (changed) 90L else 20L)
                                runCatching { contentFocusRequester.requestFocus() }
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .zIndex(10f)
                    )
                }
            }
        }

        // Clean Netflix quick-play loading veil
        AnimatedVisibility(
            visible = isQuickLoading,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground.copy(alpha = 0.74f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(38.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Đang chuẩn bị phát...",
                        color = CinemaTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Double-Back exit confirmation pill
        AnimatedVisibility(
            visible = exitToastVisible,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(CinemaGlassStrong)
                    .border(1.dp, CinemaGlassRim, RoundedCornerShape(50))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Nhấn Quay lại lần nữa để thoát BMKF TV",
                    color = CinemaTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun NetflixLeftNavRail(
    currentTab: TvNavTab,
    expanded: Boolean,
    focusRequesters: Map<TvNavTab, FocusRequester>,
    contentFocusRequester: FocusRequester,
    onExpandedChanged: (Boolean) -> Unit,
    onSelectTab: (TvNavTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val railWidth by animateDpAsState(
        targetValue = if (expanded) EXPANDED_RAIL_WIDTH else COLLAPSED_RAIL_WIDTH,
        animationSpec = tween(durationMillis = 140),
        label = "railWidth"
    )

    val primaryTabs = remember { TvNavTab.entries.filter { !it.isSecondarySection } }
    val secondaryTabs = remember { TvNavTab.entries.filter { it.isSecondarySection } }

    Row(
        modifier = modifier.fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(railWidth)
                .background(CinemaBackground)
                .onFocusChanged { onExpandedChanged(it.hasFocus) }
                .padding(vertical = 22.dp, horizontal = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Subtle Brand Monogram
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (expanded) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "BMKF",
                            color = CinemaAccent,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "TV",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Text(
                        text = "B",
                        color = CinemaAccent,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            }

            // Primary Cinema Tabs (Search, Home, Movies, Series, Library)
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                primaryTabs.forEach { tab ->
                    NetflixRailItem(
                        tab = tab,
                        selected = tab == currentTab,
                        expanded = expanded,
                        modifier = Modifier
                            .focusRequester(focusRequesters.getValue(tab))
                            .focusProperties { right = contentFocusRequester },
                        onClick = { onSelectTab(tab) }
                    )
                }
            }

            // Secondary Section cleanly pushed to BOTTOM (Sport TV + Settings)
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.14f),
                    thickness = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
                secondaryTabs.forEach { tab ->
                    NetflixRailItem(
                        tab = tab,
                        selected = tab == currentTab,
                        expanded = expanded,
                        modifier = Modifier
                            .focusRequester(focusRequesters.getValue(tab))
                            .focusProperties { right = contentFocusRequester },
                        onClick = { onSelectTab(tab) }
                    )
                }
            }
        }

        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(96.dp)
                    .background(RailRightFeather)
            )
        }
    }
}

@Composable
private fun NetflixRailItem(
    tab: TvNavTab,
    selected: Boolean,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val bg = when {
        focused -> Color.White
        selected && expanded -> Color.White.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    val contentColor = when {
        focused -> CinemaBackground
        selected -> Color.White
        else -> CinemaTextMuted
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RailItemShape)
            .background(bg)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = if (expanded) 10.dp else 0.dp)
    ) {
        // Subtle Netflix-style active indicator strip when collapsed & selected
        if (selected && !focused && !expanded) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(CinemaAccent)
            )
            Spacer(Modifier.width(7.dp))
        }

        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = contentColor,
            modifier = Modifier.size(21.dp)
        )

        if (expanded) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = tab.label,
                color = contentColor,
                fontSize = 14.sp,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
