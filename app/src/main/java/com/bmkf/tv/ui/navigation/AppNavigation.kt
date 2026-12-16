package com.bmkf.tv.ui.navigation

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.components.AppleTvOtaUpdateModal
import com.bmkf.tv.ui.components.AppleTvTopNavBar
import com.bmkf.tv.ui.screens.BrowseCategoryScreen
import com.bmkf.tv.ui.screens.DetailScreen
import com.bmkf.tv.ui.screens.HomeScreen
import com.bmkf.tv.ui.screens.LibraryScreen
import com.bmkf.tv.ui.screens.LiveTvScreen
import com.bmkf.tv.ui.screens.SearchScreen
import com.bmkf.tv.ui.screens.SettingsScreen
import com.bmkf.tv.ui.screens.SportTvScreen
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class TvNavTab(val label: String) {
    HOME("Trang chủ"),
    MOVIES("Phim"),
    LIVE_TV("Truyền hình"),
    SPORT_TV("Thể thao"),
    LIBRARY("Thư viện"),
    SETTINGS("Cài đặt")
}

private val OverlayPillShape = RoundedCornerShape(50)

@Composable
fun BmkfTvRoot(
    app: BmkfTvApp,
    searchShortcutTick: Int = 0,
    onExitApp: () -> Unit = {},
    onLaunchPlayer: (PlayerLaunchPayload) -> Unit,
    onLaunchLiveTv: (LiveChannel) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val settings by app.storage.settings.collectAsState()
    val otaPhase by app.updateManager.phase.collectAsState()
    val otaRelease by app.updateManager.availableRelease.collectAsState()
    val otaDialogVisible by app.updateManager.dialogVisible.collectAsState()

    var currentTab by remember { mutableStateOf(TvNavTab.HOME) }
    var activeDetailMovie by remember { mutableStateOf<MovieItem?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchInitialQuery by remember { mutableStateOf("") }
    var isQuickLoading by remember { mutableStateOf(false) }

    var topNavHasFocus by remember { mutableStateOf(false) }
    var userNavigatedTopBar by remember { mutableStateOf(false) }
    var initialHomeFocused by remember { mutableStateOf(false) }
    var exitToastVisible by remember { mutableStateOf(false) }
    var lastBackPressMs by remember { mutableLongStateOf(0L) }

    // Hoisted scroll & filter state across all 6 Apple TV hubs (zero teardown, zero scroll loss!)
    val homeListState = rememberLazyListState()
    val moviesGridState = rememberLazyGridState()
    val liveTvGridState = rememberLazyGridState()
    val sportGridState = rememberLazyGridState()
    val libraryGridState = rememberLazyGridState()
    val settingsGridState = rememberLazyGridState()

    var moviesFilterIdx by remember { mutableIntStateOf(0) }
    var liveTvGroupIdx by remember { mutableIntStateOf(0) }
    var sportSelectedTabId by remember { mutableStateOf<String?>(null) }
    var libraryTabIdx by remember { mutableIntStateOf(0) }

    // Coalesced unified Home stream: renders first batch immediately, coalesces progressive updates (380ms)
    var homeSections by remember {
        mutableStateOf(app.repository.getCachedHomeIfValid().orEmpty())
    }
    var homeIsLoading by remember { mutableStateOf(homeSections.isEmpty()) }
    var homeErrorMessage by remember { mutableStateOf<String?>(null) }
    var homeReloadTick by remember { mutableIntStateOf(0) }

    val navFocusRequesters = remember { TvNavTab.entries.associateWith { FocusRequester() } }
    val contentFocusRequester = remember { FocusRequester() }

    val isCurrentTabScrolled by remember(
        currentTab,
        homeListState,
        moviesGridState,
        liveTvGridState,
        sportGridState,
        libraryGridState,
        settingsGridState
    ) {
        derivedStateOf {
            when (currentTab) {
                TvNavTab.HOME -> homeListState.firstVisibleItemIndex > 0 || homeListState.firstVisibleItemScrollOffset > 36
                TvNavTab.MOVIES -> moviesGridState.firstVisibleItemIndex > 0 || moviesGridState.firstVisibleItemScrollOffset > 36
                TvNavTab.LIVE_TV -> liveTvGridState.firstVisibleItemIndex > 0 || liveTvGridState.firstVisibleItemScrollOffset > 36
                TvNavTab.SPORT_TV -> sportGridState.firstVisibleItemIndex > 0 || sportGridState.firstVisibleItemScrollOffset > 36
                TvNavTab.LIBRARY -> libraryGridState.firstVisibleItemIndex > 0 || libraryGridState.firstVisibleItemScrollOffset > 36
                TvNavTab.SETTINGS -> settingsGridState.firstVisibleItemIndex > 0 || settingsGridState.firstVisibleItemScrollOffset > 36
            }
        }
    }

    val enabledSourcesKey = remember(settings.enabledSources) {
        settings.enabledSources.map { it.name }.sorted().joinToString(",")
    }

    LaunchedEffect(homeReloadTick, settings.hideAdultContent, enabledSourcesKey) {
        val force = homeReloadTick > 0
        if (!force) {
            app.repository.getCachedHomeIfValid()?.let { cached ->
                if (cached.isNotEmpty()) {
                    homeSections = cached
                    homeIsLoading = false
                    homeErrorMessage = null
                    return@LaunchedEffect
                }
            }
        }
        if (homeSections.isEmpty() || force) {
            homeIsLoading = true
        }
        homeErrorMessage = null
        var lastApplyMs = 0L
        var latestSnapshot: List<HomeSection> = emptyList()

        runCatching {
            app.repository.streamUnifiedHome(forceRefresh = force).collect { snapshot ->
                latestSnapshot = snapshot
                val now = System.currentTimeMillis()
                if (lastApplyMs == 0L || now - lastApplyMs >= 380L) {
                    homeSections = snapshot
                    homeIsLoading = false
                    lastApplyMs = now
                }
            }
        }.onSuccess {
            if (latestSnapshot.isNotEmpty()) {
                homeSections = latestSnapshot
                homeIsLoading = false
            } else if (homeSections.isEmpty()) {
                homeIsLoading = false
                homeErrorMessage = "Không thể kết nối máy chủ nội dung. Vui lòng kiểm tra mạng Wi-Fi."
            }
        }.onFailure { err ->
            homeIsLoading = false
            if (homeSections.isEmpty()) {
                homeErrorMessage = err.message ?: "Không tải được trang chủ."
            }
        }
    }

    // Focus primary Hero CTA once on cold start so D-Pad cursor lands on "Phát ngay" instead of TopNav Search icon
    LaunchedEffect(homeSections.isNotEmpty(), currentTab, activeDetailMovie, searchOpen, otaDialogVisible) {
        if (!initialHomeFocused &&
            currentTab == TvNavTab.HOME &&
            homeSections.isNotEmpty() &&
            activeDetailMovie == null &&
            !searchOpen &&
            !otaDialogVisible &&
            !userNavigatedTopBar
        ) {
            initialHomeFocused = true
            delay(50L)
            runCatching { contentFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(searchShortcutTick) {
        if (searchShortcutTick > 0) {
            activeDetailMovie = null
            searchOpen = true
        }
    }

    LaunchedEffect(exitToastVisible) {
        if (exitToastVisible) {
            delay(2300L)
            exitToastVisible = false
        }
    }

    fun scrollCurrentTabToTop() {
        scope.launch {
            when (currentTab) {
                TvNavTab.HOME -> homeListState.scrollToItem(0)
                TvNavTab.MOVIES -> moviesGridState.scrollToItem(0)
                TvNavTab.LIVE_TV -> liveTvGridState.scrollToItem(0)
                TvNavTab.SPORT_TV -> sportGridState.scrollToItem(0)
                TvNavTab.LIBRARY -> libraryGridState.scrollToItem(0)
                TvNavTab.SETTINGS -> settingsGridState.scrollToItem(0)
            }
        }
    }

    // Authentic tvOS 18 Back hierarchy:
    // Detail -> close Detail; Search -> close Search; Content -> return to Top Capsule Bar;
    // Top Bar (non-Home) -> return to Home; Top Bar (Home) -> double-Back exits cleanly.
    BackHandler(enabled = true) {
        when {
            activeDetailMovie != null -> {
                activeDetailMovie = null
                scope.launch {
                    delay(45L)
                    runCatching { contentFocusRequester.requestFocus() }
                }
            }
            searchOpen -> {
                searchOpen = false
                searchInitialQuery = ""
                scope.launch {
                    delay(45L)
                    runCatching { navFocusRequesters[currentTab]?.requestFocus() }
                }
            }
            !topNavHasFocus -> {
                if (isCurrentTabScrolled) {
                    scrollCurrentTabToTop()
                }
                scope.launch {
                    delay(35L)
                    runCatching { navFocusRequesters[currentTab]?.requestFocus() }
                }
            }
            currentTab != TvNavTab.HOME -> {
                currentTab = TvNavTab.HOME
                scope.launch {
                    delay(35L)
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
            } else if (movie.source != SourceId.SPORT_TV) {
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
        val detailMovie = activeDetailMovie
        when {
            detailMovie != null -> {
                DetailScreen(
                    movie = detailMovie,
                    repository = app.repository,
                    onBack = {
                        activeDetailMovie = null
                        scope.launch {
                            delay(45L)
                            runCatching { contentFocusRequester.requestFocus() }
                        }
                    },
                    onPlay = onLaunchPlayer,
                    onSearchOtherSources = { title ->
                        activeDetailMovie = null
                        searchInitialQuery = title
                        searchOpen = true
                    }
                )
            }

            searchOpen -> {
                SearchScreen(
                    app = app,
                    homeSections = homeSections,
                    initialQuery = searchInitialQuery,
                    onBack = {
                        searchOpen = false
                        searchInitialQuery = ""
                        scope.launch {
                            delay(45L)
                            runCatching { navFocusRequesters[currentTab]?.requestFocus() }
                        }
                    },
                    onPlayChannel = onLaunchLiveTv,
                    onPlaySport = ::handleQuickPlay,
                    onOpenMovieDetail = ::handleOpenItem
                )
            }

            else -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (currentTab) {
                        TvNavTab.HOME -> HomeScreen(
                            app = app,
                            sections = homeSections,
                            isLoading = homeIsLoading,
                            errorMessage = homeErrorMessage,
                            listState = homeListState,
                            contentFocusRequester = contentFocusRequester,
                            onRetry = { homeReloadTick++ },
                            onOpenDetail = ::handleOpenItem,
                            onQuickPlay = ::handleQuickPlay,
                            onPlayLiveChannel = onLaunchLiveTv
                        )

                        TvNavTab.MOVIES -> BrowseCategoryScreen(
                            repository = app.repository,
                            homeSections = homeSections,
                            gridState = moviesGridState,
                            selectedFilterIdx = moviesFilterIdx,
                            onSelectFilterIdx = { idx ->
                                moviesFilterIdx = idx
                                scope.launch { moviesGridState.scrollToItem(0) }
                            },
                            contentFocusRequester = contentFocusRequester,
                            onOpenDetail = ::handleOpenItem,
                            onQuickPlay = ::handleQuickPlay
                        )

                        TvNavTab.LIVE_TV -> LiveTvScreen(
                            app = app,
                            gridState = liveTvGridState,
                            selectedGroupIndex = liveTvGroupIdx,
                            onSelectGroupIndex = { idx ->
                                liveTvGroupIdx = idx
                                scope.launch { liveTvGridState.scrollToItem(0) }
                            },
                            contentFocusRequester = contentFocusRequester,
                            onPlayChannel = onLaunchLiveTv
                        )

                        TvNavTab.SPORT_TV -> SportTvScreen(
                            app = app,
                            gridState = sportGridState,
                            selectedTabId = sportSelectedTabId,
                            onSelectTabId = { id ->
                                sportSelectedTabId = id
                                scope.launch { sportGridState.scrollToItem(0) }
                            },
                            contentFocusRequester = contentFocusRequester,
                            onPlayLive = onLaunchPlayer,
                            onPlayLiveChannel = onLaunchLiveTv
                        )

                        TvNavTab.LIBRARY -> LibraryScreen(
                            app = app,
                            gridState = libraryGridState,
                            activeTab = libraryTabIdx,
                            onSelectTab = { idx ->
                                libraryTabIdx = idx
                                scope.launch { libraryGridState.scrollToItem(0) }
                            },
                            contentFocusRequester = contentFocusRequester,
                            onOpenDetail = ::handleOpenItem,
                            onQuickPlay = ::handleQuickPlay,
                            onPlayChannel = onLaunchLiveTv
                        )

                        TvNavTab.SETTINGS -> SettingsScreen(
                            app = app,
                            gridState = settingsGridState,
                            contentFocusRequester = contentFocusRequester,
                            onInvalidateCaches = {
                                app.repository.trimCaches()
                                homeReloadTick++
                                scope.launch { app.liveTvRepository.refreshPlaylist(force = true) }
                            }
                        )
                    }

                    AppleTvTopNavBar(
                        currentTab = currentTab,
                        isScrolled = isCurrentTabScrolled,
                        navFocusRequesters = navFocusRequesters,
                        contentFocusRequester = contentFocusRequester,
                        onSelectTab = { tab ->
                            if (currentTab == tab) {
                                scrollCurrentTabToTop()
                                scope.launch {
                                    delay(45L)
                                    runCatching { contentFocusRequester.requestFocus() }
                                }
                            } else {
                                currentTab = tab
                            }
                        },
                        onOpenSearch = {
                            searchInitialQuery = ""
                            searchOpen = true
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .zIndex(8f)
                            .onFocusChanged { topNavHasFocus = it.hasFocus }
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    userNavigatedTopBar = true
                                }
                                false
                            }
                    )
                }
            }
        }

        // Quick-play stream resolving overlay pill
        AnimatedVisibility(
            visible = isQuickLoading,
            enter = fadeIn(tween(110)),
            exit = fadeOut(tween(110)),
            modifier = Modifier.zIndex(12f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground.copy(alpha = 0.68f)),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .clip(OverlayPillShape)
                        .background(CinemaGlassStrong)
                        .border(1.dp, CinemaGlassRim, OverlayPillShape)
                        .padding(horizontal = 22.dp, vertical = 13.dp)
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Đang kết nối luồng tốc độ cao…",
                        color = CinemaTextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Discreet double-Back exit confirmation pill
        AnimatedVisibility(
            visible = exitToastVisible,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp)
                .zIndex(14f)
        ) {
            Box(
                modifier = Modifier
                    .clip(OverlayPillShape)
                    .background(CinemaGlassStrong)
                    .border(1.dp, CinemaGlassRim, OverlayPillShape)
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Nhấn Back thêm lần nữa để thoát BMKF TV",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        // Remote OTA Auto-Update Frosted Modal
        val activeOtaRelease = otaRelease
        if (otaDialogVisible && activeOtaRelease != null) {
            AppleTvOtaUpdateModal(
                release = activeOtaRelease,
                phase = otaPhase,
                onInstallOrRetry = { app.updateManager.installReadyUpdateNow() },
                onDismissLater = { app.updateManager.dismissDialog() },
                onSkipVersion = { app.updateManager.skipVersionForNow(activeOtaRelease.versionCode) },
                modifier = Modifier.zIndex(25f)
            )
        }
    }
}
