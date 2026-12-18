package com.bmkf.tv.ui.navigation

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.SportReminderEntry
import com.bmkf.tv.data.model.VoiceIntent
import com.bmkf.tv.data.model.VoiceUiState
import com.bmkf.tv.data.voice.TvVoiceRecognizer
import com.bmkf.tv.data.voice.VietnameseIntentParser
import com.bmkf.tv.ui.components.AppleTvOtaUpdateModal
import com.bmkf.tv.ui.components.AppleTvTopNavBar
import com.bmkf.tv.ui.components.VoiceCommandOverlay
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
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Unified 1-to-5 Tab Order matching BMK TV Home (`Trang chủ · Truyền hình · Phim · Thể thao · Thư viện`)!
enum class TvNavTab(val label: String) {
    HOME("Trang chủ"),
    LIVE_TV("Truyền hình"),
    MOVIES("Phim"),
    SPORT_TV("Thể thao"),
    LIBRARY("Thư viện"),
    SETTINGS("Cài đặt")
}

private val OverlayPillShape = RoundedCornerShape(50)

@Composable
fun BmkfTvRoot(
    app: BmkfTvApp,
    searchShortcutTick: Int = 0,
    voiceTriggerTick: Int = 0,
    homeResetTick: Int = 0,
    onSearchOpenChanged: (Boolean) -> Unit = {},
    onRequestAudioPermission: ((() -> Unit) -> Unit) = { it() },
    onExitApp: () -> Unit = {},
    onLaunchPlayer: (PlayerLaunchPayload) -> Unit,
    onLaunchLiveTv: (LiveChannel) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by app.storage.settings.collectAsState()
    val otaPhase by app.updateManager.phase.collectAsState()
    val otaRelease by app.updateManager.availableRelease.collectAsState()
    val otaDialogVisible by app.updateManager.dialogVisible.collectAsState()
    val preferredRemoteUrl by app.preferredRemoteUrl.collectAsState()
    val networkKind by app.networkKind.collectAsState()
    val wifiReconnecting by app.wifiReconnecting.collectAsState()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()

    var currentTab by remember { mutableStateOf(TvNavTab.HOME) }
    var activeDetailMovie by remember { mutableStateOf<MovieItem?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchInitialQuery by remember { mutableStateOf("") }
    var familyGlanceModalOpen by remember { mutableStateOf(false) }
    var restoreFocusAfterFamilyModal by remember { mutableStateOf(false) }
    var sportSearchQuery by remember { mutableStateOf<String?>(null) }
    var isQuickLoading by remember { mutableStateOf(false) }
    var activeKickoffBanner by remember { mutableStateOf<SportReminderEntry?>(null) }

    var voiceState by remember { mutableStateOf(VoiceUiState(lanBridgeUrl = preferredRemoteUrl)) }
    // Isolated float state for 20fps RMS callbacks -> ZERO root-shell recompositions while speaking!
    var voiceRmsLevel by remember { mutableFloatStateOf(0f) }
    var autoExecuteJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(preferredRemoteUrl) {
        voiceState = voiceState.copy(lanBridgeUrl = preferredRemoteUrl)
    }

    LaunchedEffect(searchOpen) {
        onSearchOpenChanged(searchOpen)
    }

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

    fun adjustVolume(delta: Int) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        when {
            delta > 0 -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            delta < 0 -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            else -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
        }
    }

    fun dismissVoice(recognizer: TvVoiceRecognizer? = null) {
        autoExecuteJob?.cancel()
        autoExecuteJob = null
        recognizer?.stopListening()
        voiceState = VoiceUiState(visible = false, lanBridgeUrl = preferredRemoteUrl)
    }

    fun executeIntent(intent: VoiceIntent, recognizer: TvVoiceRecognizer? = null) {
        dismissVoice(recognizer)
        when (intent) {
            is VoiceIntent.OpenChannel -> onLaunchLiveTv(intent.channel)
            is VoiceIntent.OpenChannelNumber -> {
                val match = app.liveTvRepository.visibleChannels().firstOrNull { it.number == intent.number }
                if (match != null) onLaunchLiveTv(match) else currentTab = TvNavTab.LIVE_TV
            }
            VoiceIntent.OpenLiveTvHub -> {
                val defaultCh = app.liveTvRepository.defaultStartChannel()
                if (defaultCh != null) onLaunchLiveTv(defaultCh) else currentTab = TvNavTab.LIVE_TV
            }
            is VoiceIntent.SearchMovies -> {
                activeDetailMovie = null
                searchInitialQuery = intent.query
                searchOpen = true
            }
            VoiceIntent.OpenMoviesHub -> {
                activeDetailMovie = null
                searchOpen = false
                currentTab = TvNavTab.MOVIES
            }
            is VoiceIntent.OpenSportMatch -> {
                activeDetailMovie = null
                searchOpen = false
                sportSearchQuery = intent.query
                currentTab = TvNavTab.SPORT_TV
            }
            VoiceIntent.OpenSportHub -> {
                activeDetailMovie = null
                searchOpen = false
                sportSearchQuery = null
                currentTab = TvNavTab.SPORT_TV
            }
            is VoiceIntent.LaunchApp -> {
                runCatching {
                    val launchIntent = context.packageManager.getLeanbackLaunchIntentForPackage(intent.packageName)
                        ?: context.packageManager.getLaunchIntentForPackage(intent.packageName)
                    if (launchIntent != null) context.startActivity(launchIntent)
                }
            }
            VoiceIntent.OpenLibrary -> {
                activeDetailMovie = null
                searchOpen = false
                currentTab = TvNavTab.LIBRARY
            }
            VoiceIntent.OpenSettings -> {
                activeDetailMovie = null
                searchOpen = false
                currentTab = TvNavTab.SETTINGS
            }
            VoiceIntent.OpenFamilyGlance -> {
                activeDetailMovie = null
                searchOpen = false
                restoreFocusAfterFamilyModal = true
                familyGlanceModalOpen = true
            }
            VoiceIntent.CheckOtaUpdate -> {
                app.updateManager.checkForUpdate(manual = true)
            }
            is VoiceIntent.ChannelStep -> {
                val list = app.liveTvRepository.visibleChannels()
                if (list.isNotEmpty()) {
                    val lastId = app.storage.lastChannelId.value
                    val idx = list.indexOfFirst { it.id == lastId }.takeIf { it >= 0 } ?: 0
                    val next = list[(idx + intent.delta + list.size) % list.size]
                    onLaunchLiveTv(next)
                }
            }
            is VoiceIntent.VolumeStep -> adjustVolume(intent.delta)
            VoiceIntent.GoHome -> {
                activeDetailMovie = null
                searchOpen = false
                sportSearchQuery = null
                currentTab = TvNavTab.HOME
            }
            is VoiceIntent.Unknown -> {
                if (intent.transcript.isNotBlank()) {
                    searchInitialQuery = intent.transcript
                    searchOpen = true
                }
            }
        }
    }

    fun handleRecognizedTranscript(transcript: String, recognizer: TvVoiceRecognizer? = null) {
        val parsed = VietnameseIntentParser.parse(
            rawTranscript = transcript,
            channels = allChannels,
            installedApps = emptyList()
        )
        val (badge, title, subtitle) = when (parsed) {
            is VoiceIntent.OpenChannel -> {
                val now = app.liveTvRepository.nowNextFor(parsed.channel).now
                val sub = now?.let { "${it.title} · Tự mở sau 0.8s" } ?: "${parsed.channel.curatedGroup} · Tự mở sau 0.8s"
                Triple("TRUYỀN HÌNH", "Mở kênh ${parsed.channel.name}", sub)
            }
            is VoiceIntent.OpenChannelNumber -> Triple("TRUYỀN HÌNH", "Mở kênh số ${parsed.number}", "Tự mở sau 0.8s")
            VoiceIntent.OpenLiveTvHub -> Triple("TRUYỀN HÌNH", "Mở Truyền hình Trực tiếp", "Phát ngay kênh gần nhất")
            is VoiceIntent.SearchMovies -> Triple("KHO PHIM", "Tìm phim “${parsed.query}”", "Truy vấn đồng thời 6 nguồn HD / 4K")
            VoiceIntent.OpenMoviesHub -> Triple("KHO PHIM", "Mở Kho Phim HD / 4K", "Tự mở sau 0.8s")
            is VoiceIntent.OpenSportMatch -> Triple("SPORT TV", "Tìm trận “${parsed.query}”", "5 nguồn BLV tiếng Việt")
            VoiceIntent.OpenSportHub -> Triple("SPORT TV", "Mở Thể thao & Bóng đá Trực tiếp", "5 nguồn BLV tiếng Việt")
            is VoiceIntent.LaunchApp -> Triple("ỨNG DỤNG", "Mở ${parsed.label}", "Tự khởi chạy sau 0.8s")
            VoiceIntent.OpenLibrary -> Triple("THƯ VIỆN", "Mở Thư viện Cá nhân", "Tiếp tục xem · Phim đã lưu · Kênh yêu thích")
            VoiceIntent.OpenSettings -> Triple("CÀI ĐẶT", "Mở Cài đặt BMKF TV", "Tự mở sau 0.8s")
            VoiceIntent.OpenFamilyGlance -> Triple("TIỆN ÍCH GIA ĐÌNH", "Mở Lịch Âm · Giá Vàng · USD · Xăng Dầu", "Bảng chữ lớn dễ đọc · Tự mở sau 0.8s")
            VoiceIntent.CheckOtaUpdate -> Triple("CẬP NHẬT OTA", "Kiểm tra bản cập nhật mới", "Quét máy chủ OTA toàn cầu")
            is VoiceIntent.ChannelStep -> Triple("ĐIỀU KHIỂN", if (parsed.delta > 0) "Chuyển kênh tiếp theo" else "Quay lại kênh trước", "Thực thi ngay")
            is VoiceIntent.VolumeStep -> Triple("ÂM LƯỢNG", if (parsed.delta > 0) "Tăng âm lượng" else if (parsed.delta < 0) "Giảm âm lượng" else "Tắt / Bật tiếng", "Thực thi ngay")
            VoiceIntent.GoHome -> Triple("TRANG CHỦ", "Về Trang chủ BMKF TV", "Thực thi ngay")
            is VoiceIntent.Unknown -> Triple("TÌM KIẾM", "Tìm “${parsed.transcript}”", "Nhấn OK để tìm")
        }

        voiceState = voiceState.copy(
            visible = true,
            isListening = false,
            finalText = transcript,
            errorText = null,
            matchedIntent = parsed,
            matchedBadge = badge,
            matchedTitle = title,
            matchedSubtitle = subtitle,
            autoExecuteCountdownMs = 800L
        )
        autoExecuteJob?.cancel()
        autoExecuteJob = scope.launch {
            delay(800L)
            executeIntent(parsed, recognizer)
        }
    }

    var voiceRecognizerRef by remember { mutableStateOf<TvVoiceRecognizer?>(null) }
    val voiceRecognizer = remember(context) {
        TvVoiceRecognizer(
            context = context,
            onReady = {
                voiceState = voiceState.copy(
                    isListening = true,
                    errorText = null,
                    statusHint = "Nói “Mở VTV3”, “Tìm phim…”, “Xem bóng đá”, “Mở Thư viện”"
                )
            },
            onRmsChanged = { level -> voiceRmsLevel = level },
            onPartial = { partial -> voiceState = voiceState.copy(partialText = partial) },
            onResult = { finalTranscript -> handleRecognizedTranscript(finalTranscript, voiceRecognizerRef) },
            onError = { errMsg ->
                voiceRmsLevel = 0f
                voiceState = voiceState.copy(isListening = false, errorText = errMsg, audioLevel = 0f)
            }
        ).also { voiceRecognizerRef = it }
    }

    DisposableEffect(voiceRecognizer) {
        onDispose { voiceRecognizer.stopListening() }
    }

    fun openVoiceOverlay() {
        autoExecuteJob?.cancel()
        voiceState = VoiceUiState(
            visible = true,
            isListening = true,
            lanBridgeUrl = preferredRemoteUrl
        )
        onRequestAudioPermission {
            voiceRecognizer.startListening()
        }
    }

    LaunchedEffect(Unit) {
        app.incomingVoiceCommands.collect { transcript ->
            handleRecognizedTranscript(transcript, voiceRecognizer)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val now = System.currentTimeMillis()
            val due = app.storage.sportReminders.value.firstOrNull { r ->
                !r.notified &&
                    r.kickoffEpochMs > 0L &&
                    now >= r.kickoffEpochMs - 5L * 60_000L &&
                    now <= r.kickoffEpochMs + 45L * 60_000L
            }
            if (due != null) {
                app.storage.markSportReminderNotified(due.matchKey)
                activeKickoffBanner = due
            }
            delay(20_000L)
        }
    }

    LaunchedEffect(activeKickoffBanner?.matchKey) {
        if (activeKickoffBanner != null) {
            delay(14_000L)
            activeKickoffBanner = null
        }
    }

    LaunchedEffect(Unit) {
        app.incomingRemoteKeys.collect { key ->
            when (key) {
                "TAB_HOME" -> {
                    dismissVoice(voiceRecognizer)
                    activeDetailMovie = null
                    searchOpen = false
                    sportSearchQuery = null
                    currentTab = TvNavTab.HOME
                }
                "TAB_LIVE_TV" -> {
                    dismissVoice(voiceRecognizer)
                    activeDetailMovie = null
                    searchOpen = false
                    currentTab = TvNavTab.LIVE_TV
                }
                "TAB_MOVIES" -> {
                    dismissVoice(voiceRecognizer)
                    activeDetailMovie = null
                    searchOpen = false
                    currentTab = TvNavTab.MOVIES
                }
                "TAB_SPORT" -> {
                    dismissVoice(voiceRecognizer)
                    activeDetailMovie = null
                    searchOpen = false
                    sportSearchQuery = null
                    currentTab = TvNavTab.SPORT_TV
                }
                "TAB_LIBRARY" -> {
                    dismissVoice(voiceRecognizer)
                    activeDetailMovie = null
                    searchOpen = false
                    currentTab = TvNavTab.LIBRARY
                }
                "TAB_APPS", "TAB_SETTINGS" -> {
                    dismissVoice(voiceRecognizer)
                    activeDetailMovie = null
                    searchOpen = false
                    currentTab = TvNavTab.SETTINGS
                }
            }
        }
    }

    LaunchedEffect(voiceTriggerTick) {
        if (voiceTriggerTick > 0) openVoiceOverlay()
    }

    LaunchedEffect(homeResetTick) {
        if (homeResetTick > 0) {
            dismissVoice(voiceRecognizer)
            activeDetailMovie = null
            searchOpen = false
            sportSearchQuery = null
            currentTab = TvNavTab.HOME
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
            voiceState.visible -> dismissVoice(voiceRecognizer)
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

    LaunchedEffect(Unit) {
        app.incomingCastCommands.collect { cmd ->
            dismissVoice(voiceRecognizer)
            when (cmd.type) {
                "channel" -> {
                    val ch = app.liveTvRepository.findById(cmd.id)
                        ?: app.liveTvRepository.visibleChannels().firstOrNull {
                            it.id.equals(cmd.id, true) || it.name.equals(cmd.title, true)
                        }
                    if (ch != null) onLaunchLiveTv(ch)
                }
                "url" -> {
                    val cleanTitle = cmd.title.ifBlank { "Luồng phát từ Điện thoại" }
                    val ep = EpisodeItem(
                        id = "cast_direct_${System.currentTimeMillis()}",
                        name = cleanTitle,
                        serverName = "Điện thoại Cast",
                        streamUrl = cmd.url
                    )
                    val mv = MovieItem(
                        source = SourceId.KKPHIM,
                        id = ep.id,
                        title = cleanTitle,
                        quality = "CAST",
                        mediaType = MediaType.MOVIE
                    )
                    onLaunchPlayer(
                        PlayerLaunchPayload(
                            movie = mv,
                            servers = listOf(EpisodeServer(serverName = "Điện thoại Cast", episodes = listOf(ep)))
                        )
                    )
                }
                "movie", "sport" -> {
                    val src = runCatching { SourceId.valueOf(cmd.source.uppercase()) }
                        .getOrDefault(if (cmd.type == "sport") SourceId.SPORT_TV else SourceId.KKPHIM)
                    handleQuickPlay(
                        MovieItem(
                            source = src,
                            id = cmd.id,
                            title = cmd.title.ifBlank { cmd.id },
                            posterUrl = cmd.posterUrl,
                            mediaType = if (src == SourceId.SPORT_TV) MediaType.TV else MediaType.MOVIE
                        )
                    )
                }
            }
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
                    onOpenVoice = ::openVoiceOverlay,
                    onPlayChannel = onLaunchLiveTv,
                    onPlaySport = ::handleQuickPlay,
                    onOpenMovieDetail = ::handleOpenItem
                )
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(contentFocusRequester)
                        .focusGroup()
                ) {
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
                            onPlayLiveChannel = onLaunchLiveTv,
                            onOpenFamilyGlance = { familyGlanceModalOpen = true }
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
                            initialSearchQuery = sportSearchQuery,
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
                            onOpenVoice = ::openVoiceOverlay,
                            onOpenFamilyGlance = { familyGlanceModalOpen = true },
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
                        networkKind = networkKind,
                        wifiReconnecting = wifiReconnecting,
                        navFocusRequesters = navFocusRequesters,
                        contentFocusRequester = contentFocusRequester,
                        onSelectTab = { tab ->
                            sportSearchQuery = null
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
                        onOpenVoice = ::openVoiceOverlay,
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

        // Kickoff Reminder Apple TV+ Corner Notification Banner
        AnimatedVisibility(
            visible = activeKickoffBanner != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 68.dp, end = 36.dp)
                .zIndex(18f)
        ) {
            val due = activeKickoffBanner
            if (due != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(CinemaGlassStrong)
                        .border(1.dp, CinemaLiveGreen, RoundedCornerShape(18.dp))
                        .clickable {
                            activeKickoffBanner = null
                            handleQuickPlay(
                                MovieItem(
                                    source = SourceId.SPORT_TV,
                                    id = due.matchId,
                                    title = due.title,
                                    posterUrl = due.posterUrl,
                                    backdropUrl = due.backdropUrl,
                                    mediaType = MediaType.TV
                                )
                            )
                        }
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Column {
                        Text(
                            text = "SẮP BÓNG LĂN  ·  ${due.kickoffText}",
                            color = CinemaLiveGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = due.title,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Vào tab Thể Thao hoặc chọn để xem trực tiếp",
                            color = CinemaTextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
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
        // Siri-style Floating Vietnamese Voice Overlay + QR Phone-Mic Bridge
        Box(modifier = Modifier.fillMaxSize().zIndex(20f)) {
            VoiceCommandOverlay(
                state = voiceState,
                audioLevelProvider = { voiceRmsLevel },
                onRetryListen = { openVoiceOverlay() },
                onExecuteMatchedNow = {
                    voiceState.matchedIntent?.let { executeIntent(it, voiceRecognizer) }
                },
                onDismiss = { dismissVoice(voiceRecognizer) }
            )
        }

        // Family Daily Info Living-Room Board (Lunar Calendar · Gold · USD · Petrolimex Fuel)
        if (familyGlanceModalOpen && !otaDialogVisible) {
            com.bmkf.tv.ui.components.FamilyDailyDetailDialog(
                repository = app.familyDailyRepository,
                onDismiss = {
                    val shouldRestore = restoreFocusAfterFamilyModal
                    restoreFocusAfterFamilyModal = false
                    familyGlanceModalOpen = false
                    if (shouldRestore) {
                        scope.launch {
                            delay(80L)
                            runCatching { contentFocusRequester.requestFocus() }
                        }
                    }
                }
            )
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
