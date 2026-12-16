package com.bmkf.tv.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Tv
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.components.onRightCloseMenu
import com.bmkf.tv.ui.screens.BrowseCategoryScreen
import com.bmkf.tv.ui.screens.DetailScreen
import com.bmkf.tv.ui.screens.HomeScreen
import com.bmkf.tv.ui.screens.LibraryScreen
import com.bmkf.tv.ui.screens.LiveTvScreen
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    LIVE_TV("Truyền hình", Icons.Rounded.Tv, isSecondarySection = true),
    SPORT_TV("Sport TV", Icons.Rounded.SportsSoccer, isSecondarySection = true),
    SETTINGS("Cài đặt", Icons.Rounded.Settings, isSecondarySection = true)
}

private val FloatingSidebarShape = RoundedCornerShape(24.dp)
private val SidebarPillShape = RoundedCornerShape(12.dp)
private val AppleGlassSurface = Brush.verticalGradient(
    listOf(
        Color(0xF61B1C23),
        Color(0xF815161C),
        Color(0xFA101116)
    )
)
private val AppleGlassBorder = Color.White.copy(alpha = 0.16f)
private val SidebarDimScrim = Brush.horizontalGradient(
    0.0f to Color(0xB8000000),
    0.45f to Color(0x66000000),
    1.0f to Color.Transparent
)

@Composable
fun BmkfTvRoot(
    app: BmkfTvApp,
    searchShortcutTick: Int = 0,
    onExitApp: () -> Unit = {},
    onLaunchPlayer: (PlayerLaunchPayload) -> Unit,
    onLaunchLiveTv: (LiveChannel) -> Unit = {}
) {
    val scope = rememberCoroutineScope()

    var currentTab by remember { mutableStateOf(TvNavTab.HOME) }
    var activeDetailMovie by remember { mutableStateOf<MovieItem?>(null) }
    var searchInitialQuery by remember { mutableStateOf("") }
    var isQuickLoading by remember { mutableStateOf(false) }

    // True tvOS 18 Apple TV floating sidebar: HIDDEN (0dp!) during browsing so cinema fills 100% edge-to-edge!
    var sidebarOpen by remember { mutableStateOf(false) }
    var exitToastVisible by remember { mutableStateOf(false) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    val navFocusRequesters = remember { TvNavTab.entries.associateWith { FocusRequester() } }
    val contentFocusRequester = remember { FocusRequester() }

    fun openSidebar() {
        if (!sidebarOpen) {
            sidebarOpen = true
        }
        scope.launch {
            delay(50L)
            runCatching { navFocusRequesters[currentTab]?.requestFocus() }
        }
    }

    fun closeSidebarAndFocusContent(tabChanged: Boolean = false) {
        sidebarOpen = false
        scope.launch {
            delay(if (tabChanged) 100L else 40L)
            runCatching { contentFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(searchShortcutTick) {
        if (searchShortcutTick > 0) {
            activeDetailMovie = null
            sidebarOpen = false
            currentTab = TvNavTab.SEARCH
        }
    }

    LaunchedEffect(exitToastVisible) {
        if (exitToastVisible) {
            delay(2300L)
            exitToastVisible = false
        }
    }

    // True tvOS 18 Apple TV Back flow:
    // Detail -> close Detail; Content -> summon Floating Sidebar; Sidebar (non-Home) -> jump to Home; Sidebar (Home) -> double-Back exits
    BackHandler(enabled = true) {
        when {
            activeDetailMovie != null -> {
                activeDetailMovie = null
            }
            !sidebarOpen -> {
                openSidebar()
            }
            currentTab != TvNavTab.HOME -> {
                currentTab = TvNavTab.HOME
                closeSidebarAndFocusContent(tabChanged = true)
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
                    // 100% FULL-SCREEN EDGE-TO-EDGE CONTENT (ZERO permanent sidebar eating the left edge!)
                    AnimatedContent(
                        targetState = currentTab,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(150)) togetherWith fadeOut(animationSpec = tween(110))
                        },
                        label = "tabTransition",
                        modifier = Modifier.fillMaxSize()
                    ) { tab ->
                        when (tab) {
                            TvNavTab.HOME -> HomeScreen(
                                repository = app.repository,
                                sidebarOpen = sidebarOpen,
                                contentFocusRequester = contentFocusRequester,
                                onRequestOpenMenu = ::openSidebar,
                                onOpenDetail = ::handleOpenItem,
                                onQuickPlay = ::handleQuickPlay
                            )

                            TvNavTab.MOVIES -> BrowseCategoryScreen(
                                mediaType = MediaType.MOVIE,
                                repository = app.repository,
                                contentFocusRequester = contentFocusRequester,
                                onRequestOpenMenu = ::openSidebar,
                                onOpenDetail = ::handleOpenItem
                            )

                            TvNavTab.SERIES -> BrowseCategoryScreen(
                                mediaType = MediaType.SERIES,
                                repository = app.repository,
                                contentFocusRequester = contentFocusRequester,
                                onRequestOpenMenu = ::openSidebar,
                                onOpenDetail = ::handleOpenItem
                            )

                            TvNavTab.SEARCH -> SearchScreen(
                                repository = app.repository,
                                initialQuery = searchInitialQuery,
                                contentFocusRequester = contentFocusRequester,
                                onRequestOpenMenu = ::openSidebar,
                                onOpenDetail = ::handleOpenItem
                            )

                            TvNavTab.LIBRARY -> LibraryScreen(
                                storage = app.storage,
                                contentFocusRequester = contentFocusRequester,
                                onRequestOpenMenu = ::openSidebar,
                                onOpenDetail = ::handleOpenItem,
                                onQuickPlay = ::handleQuickPlay
                            )

                            TvNavTab.LIVE_TV -> LiveTvScreen(
                                app = app,
                                contentFocusRequester = contentFocusRequester,
                                onRequestOpenMenu = ::openSidebar,
                                onPlayChannel = onLaunchLiveTv
                            )

                            TvNavTab.SPORT_TV -> SportTvScreen(
                                repository = app.repository,
                                contentFocusRequester = contentFocusRequester,
                                onRequestOpenMenu = ::openSidebar,
                                onPlayLive = onLaunchPlayer
                            )

                            TvNavTab.SETTINGS -> SettingsScreen(
                                storage = app.storage,
                                contentFocusRequester = contentFocusRequester,
                                onRequestOpenMenu = ::openSidebar,
                                onInvalidateCaches = {
                                    app.repository.trimCaches()
                                    scope.launch { app.liveTvRepository.refreshPlaylist(force = true) }
                                }
                            )
                        }
                    }

                    // Soft edge veil when Apple TV Floating Sidebar is open (keeps full-bleed Hero glowing on the right!)
                    AnimatedVisibility(
                        visible = sidebarOpen,
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(140)),
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(9f)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(SidebarDimScrim)
                        )
                    }

                    // True tvOS 18 Floating Rounded Frosted-Glass Sidebar Card
                    AnimatedVisibility(
                        visible = sidebarOpen,
                        enter = slideInHorizontally(tween(170)) { -it } + fadeIn(tween(150)),
                        exit = slideOutHorizontally(tween(150)) { -it } + fadeOut(tween(130)),
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .zIndex(10f)
                    ) {
                        AppleTvFloatingSidebar(
                            currentTab = currentTab,
                            focusRequesters = navFocusRequesters,
                            onSelectTab = { tab ->
                                if (tab != TvNavTab.SEARCH) searchInitialQuery = ""
                                val changed = currentTab != tab
                                currentTab = tab
                                closeSidebarAndFocusContent(tabChanged = changed)
                            },
                            onDismissRight = { closeSidebarAndFocusContent(tabChanged = false) }
                        )
                    }
                }
            }
        }

        // Clean Apple TV quick-play loading veil
        AnimatedVisibility(
            visible = isQuickLoading,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.16f),
                        strokeWidth = 3.5.dp,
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

/**
 * True tvOS 18 Apple TV Floating Frosted-Glass Sidebar Card:
 * Rounded 24dp card floating with 20dp margins from top/left/bottom edges,
 * brand + live clock header, crisp solid-white focused pill, Sport TV cleanly pushed below divider.
 */
@Composable
private fun AppleTvFloatingSidebar(
    currentTab: TvNavTab,
    focusRequesters: Map<TvNavTab, FocusRequester>,
    onSelectTab: (TvNavTab) -> Unit,
    onDismissRight: () -> Unit
) {
    var clockText by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(15_000L)
        }
    }

    val primaryTabs = remember { TvNavTab.entries.filter { !it.isSecondarySection } }
    val secondaryTabs = remember { TvNavTab.entries.filter { it.isSecondarySection } }

    Box(
        modifier = Modifier
            .fillMaxHeight()
            .padding(start = 22.dp, top = 20.dp, bottom = 20.dp)
            .width(218.dp)
            .clip(FloatingSidebarShape)
            .background(AppleGlassSurface)
            .border(1.dp, AppleGlassBorder, FloatingSidebarShape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Header: Brand Emblem + Live Clock (exact tvOS 18 Apple TV sidebar top row!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(CinemaAccent),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "B",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.width(9.dp))
                        Text(
                            text = "BMKF TV",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (clockText.isNotBlank()) {
                        Text(
                            text = clockText,
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                primaryTabs.forEach { tab ->
                    AppleTvSidebarPill(
                        tab = tab,
                        selected = tab == currentTab,
                        modifier = Modifier.focusRequester(focusRequesters.getValue(tab)),
                        onRightPressed = onDismissRight,
                        onClick = { onSelectTab(tab) }
                    )
                }
            }

            // Secondary section cleanly at the bottom of the floating glass card (Sport TV + Settings)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.12f),
                    thickness = 1.dp,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                )
                secondaryTabs.forEach { tab ->
                    AppleTvSidebarPill(
                        tab = tab,
                        selected = tab == currentTab,
                        modifier = Modifier.focusRequester(focusRequesters.getValue(tab)),
                        onRightPressed = onDismissRight,
                        onClick = { onSelectTab(tab) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AppleTvSidebarPill(
    tab: TvNavTab,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onRightPressed: () -> Unit,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val bg = when {
        focused -> Color.White
        selected -> Color.White.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    val contentColor = when {
        focused -> Color(0xFF0B0C10)
        selected -> Color.White
        else -> CinemaTextSecondary.copy(alpha = 0.84f)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(SidebarPillShape)
            .background(bg)
            .onRightCloseMenu(onRightPressed)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp)
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = contentColor,
            modifier = Modifier.size(19.dp)
        )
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
