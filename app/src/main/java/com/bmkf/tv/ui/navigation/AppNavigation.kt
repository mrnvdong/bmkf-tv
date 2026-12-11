package com.bmkf.tv.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.screens.DetailScreen
import com.bmkf.tv.ui.screens.HomeScreen
import com.bmkf.tv.ui.screens.LibraryScreen
import com.bmkf.tv.ui.screens.SearchScreen
import com.bmkf.tv.ui.screens.SettingsScreen
import com.bmkf.tv.ui.screens.SourcesScreen
import com.bmkf.tv.ui.screens.SportTvScreen
import com.bmkf.tv.ui.theme.CinemaAccent
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlass
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class TvNavTab(
    val label: String,
    val icon: ImageVector
) {
    HOME("Trang chủ", Icons.Rounded.Home),
    SPORT_TV("Sport TV", Icons.Rounded.SportsSoccer),
    SOURCES("Kho phim", Icons.Rounded.GridView),
    SEARCH("Tìm kiếm", Icons.Rounded.Search),
    LIBRARY("Thư viện", Icons.Rounded.Bookmarks),
    SETTINGS("Cài đặt", Icons.Rounded.Settings)
}

private val TopNavCapsuleShape = RoundedCornerShape(50)
private val TopBarFadeScrim = Brush.verticalGradient(
    0.0f to CinemaBackground.copy(alpha = 0.88f),
    0.7f to CinemaBackground.copy(alpha = 0.42f),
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
    var sourcesInitialSource by remember { mutableStateOf(SourceId.KKPHIM) }
    var sourcesInitialCatalog by remember { mutableStateOf<String?>(null) }
    var searchInitialQuery by remember { mutableStateOf("") }
    var isQuickLoading by remember { mutableStateOf(false) }

    // Home scroll state controls graceful Apple TV top-bar reveal/hide
    var homeAtTop by remember { mutableStateOf(true) }
    var topNavHasFocus by remember { mutableStateOf(false) }
    var scrollHomeToTopTick by remember { mutableStateOf(0) }
    var exitToastVisible by remember { mutableStateOf(false) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    val navFocusRequesters = remember { TvNavTab.entries.associateWith { FocusRequester() } }
    val activeTabFocusRequester = navFocusRequesters[currentTab] ?: navFocusRequesters.getValue(TvNavTab.HOME)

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

    // Apple TV / Netflix Back button flow:
    // Detail -> previous tab; Deep Home scroll -> glide back to top bar; Non-Home tab -> Home; Home top -> double-Back to exit
    BackHandler(enabled = true) {
        when {
            activeDetailMovie != null -> {
                activeDetailMovie = null
            }
            currentTab != TvNavTab.HOME -> {
                currentTab = TvNavTab.HOME
                homeAtTop = true
                scope.launch {
                    delay(80L)
                    runCatching { navFocusRequesters[TvNavTab.HOME]?.requestFocus() }
                }
            }
            !homeAtTop -> {
                scrollHomeToTopTick += 1
                homeAtTop = true
                scope.launch {
                    delay(120L)
                    runCatching { navFocusRequesters[TvNavTab.HOME]?.requestFocus() }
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
                fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160))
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
                val showTopNav = currentTab != TvNavTab.HOME || homeAtTop || topNavHasFocus

                Box(modifier = Modifier.fillMaxSize()) {
                    // Main Full-Bleed Screen Area (100% viewport width!)
                    AnimatedContent(
                        targetState = currentTab,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(120))
                        },
                        label = "tabTransition",
                        modifier = Modifier.fillMaxSize()
                    ) { tab ->
                        when (tab) {
                            TvNavTab.HOME -> HomeScreen(
                                repository = app.repository,
                                scrollToTopTick = scrollHomeToTopTick,
                                topNavFocusRequester = activeTabFocusRequester,
                                onScrollAtTopChanged = { homeAtTop = it },
                                onOpenDetail = ::handleOpenItem,
                                onQuickPlay = ::handleQuickPlay,
                                onBrowseSource = { src, catId ->
                                    if (src == SourceId.SPORT_TV) {
                                        currentTab = TvNavTab.SPORT_TV
                                    } else {
                                        sourcesInitialSource = src
                                        sourcesInitialCatalog = catId
                                        currentTab = TvNavTab.SOURCES
                                    }
                                }
                            )

                            TvNavTab.SPORT_TV -> Box(modifier = Modifier.fillMaxSize().padding(top = 80.dp)) {
                                SportTvScreen(
                                    repository = app.repository,
                                    onPlayLive = onLaunchPlayer
                                )
                            }

                            TvNavTab.SOURCES -> Box(modifier = Modifier.fillMaxSize().padding(top = 80.dp)) {
                                SourcesScreen(
                                    repository = app.repository,
                                    initialSource = sourcesInitialSource,
                                    initialCatalogId = sourcesInitialCatalog,
                                    onOpenDetail = ::handleOpenItem
                                )
                            }

                            TvNavTab.SEARCH -> Box(modifier = Modifier.fillMaxSize().padding(top = 80.dp)) {
                                SearchScreen(
                                    repository = app.repository,
                                    initialQuery = searchInitialQuery,
                                    onOpenDetail = ::handleOpenItem
                                )
                            }

                            TvNavTab.LIBRARY -> Box(modifier = Modifier.fillMaxSize().padding(top = 80.dp)) {
                                LibraryScreen(
                                    storage = app.storage,
                                    onOpenDetail = ::handleOpenItem,
                                    onQuickPlay = ::handleQuickPlay
                                )
                            }

                            TvNavTab.SETTINGS -> Box(modifier = Modifier.fillMaxSize().padding(top = 80.dp)) {
                                SettingsScreen(
                                    storage = app.storage
                                )
                            }
                        }
                    }

                    // Floating Apple TV Frosted-Glass Top Pill Navigation Bar
                    AnimatedVisibility(
                        visible = showTopNav,
                        enter = fadeIn(tween(200)) + slideInVertically(tween(220)) { -it / 2 },
                        exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { -it / 2 },
                        modifier = Modifier.align(Alignment.TopCenter)
                    ) {
                        AppleTvTopNavBar(
                            currentTab = currentTab,
                            focusRequesters = navFocusRequesters,
                            onNavFocusChanged = { topNavHasFocus = it },
                            onSelectTab = { tab ->
                                if (tab != TvNavTab.SEARCH) searchInitialQuery = ""
                                currentTab = tab
                                if (tab == TvNavTab.HOME) homeAtTop = true
                            }
                        )
                    }
                }
            }
        }

        // Clean Netflix/Apple TV quick-play loading veil
        AnimatedVisibility(
            visible = isQuickLoading,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground.copy(alpha = 0.78f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(38.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Đang chuẩn bị phát...",
                        color = CinemaTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Subtle bottom-center exit confirmation toast
        AnimatedVisibility(
            visible = exitToastVisible,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(TopNavCapsuleShape)
                    .background(CinemaGlassStrong)
                    .border(1.dp, CinemaGlassRim, TopNavCapsuleShape)
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Nhấn Back lần nữa để thoát BMKF TV",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AppleTvTopNavBar(
    currentTab: TvNavTab,
    focusRequesters: Map<TvNavTab, FocusRequester>,
    onNavFocusChanged: (Boolean) -> Unit,
    onSelectTab: (TvNavTab) -> Unit
) {
    var clock by remember { mutableStateOf(formatTvClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            clock = formatTvClock()
            delay(15_000L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(TopBarFadeScrim)
            .padding(horizontal = 42.dp, vertical = 14.dp)
    ) {
        // Left: Crisp Minimal Brand Wordmark (Apple TV+ style)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.align(Alignment.CenterStart)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(CinemaAccent)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "BMKF",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.2.sp
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "TV",
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }

        // Center: Signature Apple TV Floating Frosted-Glass Pill Capsule
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.Center)
                .clip(TopNavCapsuleShape)
                .background(CinemaGlass)
                .border(1.dp, CinemaGlassRim, TopNavCapsuleShape)
                .onFocusChanged { onNavFocusChanged(it.hasFocus) }
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            TvNavTab.entries.forEach { tab ->
                TopNavPillItem(
                    tab = tab,
                    selected = tab == currentTab,
                    focusRequester = focusRequesters[tab],
                    onClick = { onSelectTab(tab) }
                )
            }
        }

        // Right: Quiet Ambient Clock
        Text(
            text = clock,
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

@Composable
private fun TopNavPillItem(
    tab: TvNavTab,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium),
        label = "navPillScale"
    )

    val bg = when {
        focused -> Color.White
        selected -> Color.White.copy(alpha = 0.16f)
        else -> Color.Transparent
    }
    val fg = when {
        focused -> CinemaBackground
        selected -> Color.White
        else -> CinemaTextSecondary.copy(alpha = 0.78f)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(TopNavCapsuleShape)
            .background(bg)
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 13.dp, vertical = 7.dp)
    ) {
        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = fg,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = tab.label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

private fun formatTvClock(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
