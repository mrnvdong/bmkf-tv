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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.daily.TizenTubeSuggestRepository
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
import com.bmkf.tv.player.ChannelDialOsd
import com.bmkf.tv.player.RemoteNumberKeypad
import com.bmkf.tv.ui.components.AppleTvOtaUpdateModal
import com.bmkf.tv.ui.components.AppleTvTopNavBar
import com.bmkf.tv.ui.components.FamilyDailyDetailDialog
import com.bmkf.tv.ui.components.VoiceCommandOverlay
import com.bmkf.tv.ui.components.WeatherForecastDialog
import com.bmkf.tv.ui.components.XsmbLotteryDialog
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
import kotlinx.coroutines.CancellationException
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
    xsmbOpenTick: Int = 0,
    weatherOpenTick: Int = 0,
    familyGlanceOpenTick: Int = 0,
    onSearchOpenChanged: (Boolean) -> Unit = {},
    onModalOverlayOpenChanged: (Boolean) -> Unit = {},
    onRegisterKeyHandler: (((KeyEvent) -> Boolean)?) -> Unit = {},
    onRequestAudioPermission: ((() -> Unit) -> Unit) = { it() },
    onExitApp: () -> Unit = {},
    onLaunchPlayer: (PlayerLaunchPayload) -> Unit,
    onLaunchLiveTv: (LiveChannel) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by app.storage.settings.collectAsState()
    val otaPhase by app.updateManager.phase.collectAsState()
    val otaRelease by app.updateManager.availableRelease.collectAsState()
    val otaDialogVisible by app.updateManager.dialogVisible.collectAsState()
    val preferredRemoteUrl by app.preferredRemoteUrl.collectAsState()
    val networkKind by app.networkKind.collectAsState()
    val wifiReconnecting by app.wifiReconnecting.collectAsState()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val visibleLiveChannels = remember(allChannels, settings.showAllVmttvChannels, settings.hideAdultContent) {
        app.liveTvRepository.visibleChannels(settings.showAllVmttvChannels)
    }

    var currentTab by remember { mutableStateOf(TvNavTab.HOME) }
    var activeDetailMovie by remember { mutableStateOf<MovieItem?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchInitialQuery by remember { mutableStateOf("") }
    var familyGlanceModalOpen by remember { mutableStateOf(false) }
    var xsmbModalOpen by remember { mutableStateOf(false) }
    var weatherModalOpen by remember { mutableStateOf(false) }
    var modalReturnPillTarget by remember { mutableStateOf<String?>(null) }
    var restoreHomePillTarget by remember { mutableStateOf<String?>(null) }
    var homeScreenResetTick by remember { mutableIntStateOf(0) }
    var restoreTabFocusPending by remember { mutableStateOf(false) }
    var sportSearchQuery by remember { mutableStateOf<String?>(null) }
    var isQuickLoading by remember { mutableStateOf(false) }
    var quickPlayJob by remember { mutableStateOf<Job?>(null) }
    var quickPlayGen by remember { mutableIntStateOf(0) }
    var activeKickoffBanner by remember { mutableStateOf<SportReminderEntry?>(null) }
    var dialBuffer by remember { mutableStateOf("") }
    var dialToast by remember { mutableStateOf<String?>(null) }
    val consumedKeyDownCodes = remember { HashSet<Int>() }

    var voiceState by remember { mutableStateOf(VoiceUiState(lanBridgeUrl = preferredRemoteUrl)) }
    // Isolated float state for 20fps RMS callbacks -> ZERO root-shell recompositions while speaking!
    var voiceRmsLevel by remember { mutableFloatStateOf(0f) }
    var voiceSessionId by remember { mutableIntStateOf(0) }
    var autoExecuteJob by remember { mutableStateOf<Job?>(null) }
    val latestPreferredRemoteUrl by rememberUpdatedState(preferredRemoteUrl)

    LaunchedEffect(preferredRemoteUrl) {
        voiceState = voiceState.copy(lanBridgeUrl = preferredRemoteUrl)
    }

    LaunchedEffect(searchOpen) {
        onSearchOpenChanged(searchOpen)
    }

    LaunchedEffect(familyGlanceModalOpen, xsmbModalOpen, weatherModalOpen, voiceState.visible, otaDialogVisible) {
        onModalOverlayOpenChanged(
            familyGlanceModalOpen || xsmbModalOpen || weatherModalOpen || voiceState.visible || otaDialogVisible
        )
    }

    LaunchedEffect(otaDialogVisible) {
        if (otaDialogVisible) {
            familyGlanceModalOpen = false
            xsmbModalOpen = false
            weatherModalOpen = false
            modalReturnPillTarget = null
        }
    }

    LaunchedEffect(xsmbOpenTick) {
        if (xsmbOpenTick > 0) {
            activeDetailMovie = null
            searchOpen = false
            familyGlanceModalOpen = false
            weatherModalOpen = false
            modalReturnPillTarget = null
            xsmbModalOpen = true
        }
    }

    LaunchedEffect(weatherOpenTick) {
        if (weatherOpenTick > 0) {
            activeDetailMovie = null
            searchOpen = false
            familyGlanceModalOpen = false
            xsmbModalOpen = false
            modalReturnPillTarget = null
            weatherModalOpen = true
        }
    }

    LaunchedEffect(familyGlanceOpenTick) {
        if (familyGlanceOpenTick > 0) {
            activeDetailMovie = null
            searchOpen = false
            xsmbModalOpen = false
            weatherModalOpen = false
            modalReturnPillTarget = null
            familyGlanceModalOpen = true
        }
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

        try {
            app.repository.streamUnifiedHome(forceRefresh = force).collect { snapshot ->
                latestSnapshot = snapshot
                val now = System.currentTimeMillis()
                if (lastApplyMs == 0L || now - lastApplyMs >= 380L) {
                    homeSections = snapshot
                    homeIsLoading = false
                    lastApplyMs = now
                }
            }
            if (latestSnapshot.isNotEmpty()) {
                homeSections = latestSnapshot
                homeIsLoading = false
            } else if (homeSections.isEmpty()) {
                homeIsLoading = false
                homeErrorMessage = "Không thể kết nối máy chủ nội dung. Vui lòng kiểm tra mạng Wi-Fi."
            }
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            homeIsLoading = false
            if (homeSections.isEmpty()) {
                homeErrorMessage = err.message ?: "Không tải được trang chủ."
            }
        }
    }

    LaunchedEffect(activeDetailMovie, searchOpen, familyGlanceModalOpen, xsmbModalOpen, weatherModalOpen, restoreTabFocusPending) {
        if (activeDetailMovie == null && !searchOpen && !familyGlanceModalOpen && !xsmbModalOpen && !weatherModalOpen && restoreTabFocusPending) {
            restoreTabFocusPending = false
            withFrameNanos { }
            for (waitMs in longArrayOf(0L, 60L, 160L, 300L)) {
                if (waitMs > 0L) delay(waitMs)
                if (runCatching { contentFocusRequester.requestFocus() }.isSuccess) break
            }
        }
    }

    fun closeAllLivingRoomModals(dismissNonMandatoryOta: Boolean = false) {
        familyGlanceModalOpen = false
        xsmbModalOpen = false
        weatherModalOpen = false
        modalReturnPillTarget = null
        if (dismissNonMandatoryOta && otaDialogVisible) {
            app.updateManager.dismissDialog()
        }
    }

    fun dismissLivingRoomModalAndRestoreFocus() {
        val returnPill = modalReturnPillTarget
        familyGlanceModalOpen = false
        xsmbModalOpen = false
        weatherModalOpen = false
        modalReturnPillTarget = null
        if (returnPill != null && currentTab == TvNavTab.HOME && activeDetailMovie == null && !searchOpen) {
            restoreHomePillTarget = returnPill
        } else {
            restoreTabFocusPending = true
        }
    }

    fun cancelQuickPlay() {
        quickPlayGen++
        quickPlayJob?.cancel()
        quickPlayJob = null
        isQuickLoading = false
    }

    fun launchLiveChannelClean(channel: LiveChannel) {
        cancelQuickPlay()
        closeAllLivingRoomModals()
        dialBuffer = ""
        consumedKeyDownCodes.clear()
        onLaunchLiveTv(channel)
    }

    val latestVisibleChannels by rememberUpdatedState(visibleLiveChannels)
    val digitShortcutBlocked = searchOpen || currentTab == TvNavTab.SETTINGS || activeDetailMovie != null || isQuickLoading ||
        voiceState.visible || otaDialogVisible || familyGlanceModalOpen || xsmbModalOpen || weatherModalOpen
    val latestDigitShortcutBlocked by rememberUpdatedState(digitShortcutBlocked)

    fun commitDial(raw: String) {
        if (raw.isEmpty()) return
        dialBuffer = ""
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val channelsNow = latestVisibleChannels
        if (channelsNow.isEmpty()) {
            dialToast = "Đang tải danh sách kênh..."
            return
        }
        if (raw == "0") {
            val target = app.liveTvRepository.defaultStartChannel()
            if (target != null) {
                launchLiveChannelClean(target)
            } else {
                dialToast = "Đang tải danh sách kênh..."
            }
            return
        }
        val num = raw.toIntOrNull()
        if (num != null && num > 0) {
            val match = RemoteNumberKeypad.resolveChannelNumber(num, channelsNow)
            if (match != null) {
                launchLiveChannelClean(match)
            } else {
                dialToast = "Không có kênh số $num"
            }
        }
    }

    LaunchedEffect(dialBuffer) {
        if (dialBuffer.isNotEmpty()) {
            val snapshot = dialBuffer
            delay(RemoteNumberKeypad.commitDelayMs(snapshot))
            if (dialBuffer == snapshot) {
                commitDial(snapshot)
            }
        }
    }

    LaunchedEffect(dialToast) {
        if (dialToast != null) {
            delay(2_600L)
            dialToast = null
        }
    }

    LaunchedEffect(digitShortcutBlocked) {
        if (digitShortcutBlocked && dialBuffer.isNotEmpty()) {
            dialBuffer = ""
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                dialBuffer = ""
                consumedKeyDownCodes.clear()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            consumedKeyDownCodes.clear()
            onRegisterKeyHandler(null)
        }
    }

    LaunchedEffect(Unit) {
        onRegisterKeyHandler { event ->
            val code = event.keyCode
            if (event.action == KeyEvent.ACTION_UP) {
                return@onRegisterKeyHandler consumedKeyDownCodes.remove(code)
            }
            if (event.action != KeyEvent.ACTION_DOWN) return@onRegisterKeyHandler false
            if (event.repeatCount > 0 && code in consumedKeyDownCodes) {
                return@onRegisterKeyHandler true
            }
            if (latestDigitShortcutBlocked) return@onRegisterKeyHandler false

            val digit = RemoteNumberKeypad.extractDigit(code)
            if (digit != null) {
                if (event.repeatCount == 0) {
                    dialBuffer = RemoteNumberKeypad.appendDigit(dialBuffer, digit)
                }
                consumedKeyDownCodes.add(code)
                return@onRegisterKeyHandler true
            }

            if (dialBuffer.isNotEmpty()) {
                if (RemoteNumberKeypad.isCommitKey(code)) {
                    if (event.repeatCount == 0) commitDial(dialBuffer)
                    consumedKeyDownCodes.add(code)
                    return@onRegisterKeyHandler true
                }
                if (RemoteNumberKeypad.isCancelKey(code)) {
                    if (event.repeatCount == 0) dialBuffer = ""
                    consumedKeyDownCodes.add(code)
                    return@onRegisterKeyHandler true
                }
            }

            if (RemoteNumberKeypad.isLiveTvShortcutKey(code) || RemoteNumberKeypad.isLastChannelKey(code)) {
                if (event.repeatCount == 0) {
                    dialBuffer = ""
                    app.liveTvRepository.defaultStartChannel()?.let { launchLiveChannelClean(it) }
                }
                consumedKeyDownCodes.add(code)
                return@onRegisterKeyHandler true
            }

            if (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                val channelsNow = latestVisibleChannels
                if (event.repeatCount == 0 && channelsNow.isNotEmpty()) {
                    dialBuffer = ""
                    val delta = if (code == KeyEvent.KEYCODE_CHANNEL_UP) +1 else -1
                    val curIdx = channelsNow.indexOfFirst { it.id == app.storage.lastChannelId.value }
                    val target = if (curIdx >= 0) {
                        channelsNow[(curIdx + delta + channelsNow.size) % channelsNow.size]
                    } else {
                        channelsNow.first()
                    }
                    launchLiveChannelClean(target)
                } else if (event.repeatCount == 0) {
                    dialBuffer = ""
                    dialToast = "Đang tải danh sách kênh..."
                }
                consumedKeyDownCodes.add(code)
                return@onRegisterKeyHandler true
            }

            false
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

    fun dismissVoice(recognizer: TvVoiceRecognizer? = null, restoreFocus: Boolean = true) {
        voiceSessionId++
        autoExecuteJob?.cancel()
        autoExecuteJob = null
        recognizer?.stopListening()
        val wasVisible = voiceState.visible
        voiceState = VoiceUiState(visible = false, lanBridgeUrl = latestPreferredRemoteUrl)
        if (restoreFocus && wasVisible && activeDetailMovie == null && !searchOpen &&
            !familyGlanceModalOpen && !xsmbModalOpen && !weatherModalOpen
        ) {
            restoreTabFocusPending = true
        }
    }

    fun goHome(recognizer: TvVoiceRecognizer? = null) {
        cancelQuickPlay()
        dismissVoice(recognizer, restoreFocus = false)
        closeAllLivingRoomModals(dismissNonMandatoryOta = true)
        activeDetailMovie = null
        searchOpen = false
        sportSearchQuery = null
        currentTab = TvNavTab.HOME
        homeScreenResetTick++
        scope.launch { runCatching { homeListState.scrollToItem(0) } }
        restoreTabFocusPending = true
    }

    fun launchExternalPackage(packageName: String): Boolean {
        val launched = runCatching {
            val launchIntent = context.packageManager.getLeanbackLaunchIntentForPackage(packageName)
                ?: context.packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                context.startActivity(launchIntent)
                true
            } else {
                false
            }
        }.getOrDefault(false)
        if (!launched) {
            dialToast = "Chưa cài ứng dụng này trên TV"
        }
        return launched
    }

    fun executeIntent(intent: VoiceIntent, recognizer: TvVoiceRecognizer? = null) {
        dismissVoice(recognizer, restoreFocus = false)
        when (intent) {
            is VoiceIntent.OpenChannel -> launchLiveChannelClean(intent.channel)
            is VoiceIntent.OpenChannelNumber -> {
                val showAll = app.storage.settings.value.showAllVmttvChannels
                val match = app.liveTvRepository.visibleChannels(showAll).firstOrNull { it.number == intent.number }
                if (match != null) {
                    launchLiveChannelClean(match)
                } else {
                    closeAllLivingRoomModals()
                    currentTab = TvNavTab.LIVE_TV
                    restoreTabFocusPending = true
                }
            }
            VoiceIntent.OpenLiveTvHub -> {
                val defaultCh = app.liveTvRepository.defaultStartChannel()
                if (defaultCh != null) {
                    launchLiveChannelClean(defaultCh)
                } else {
                    closeAllLivingRoomModals()
                    currentTab = TvNavTab.LIVE_TV
                    restoreTabFocusPending = true
                }
            }
            is VoiceIntent.SearchMovies -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchInitialQuery = intent.query
                searchOpen = true
            }
            VoiceIntent.OpenMoviesHub -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchOpen = false
                currentTab = TvNavTab.MOVIES
                restoreTabFocusPending = true
            }
            is VoiceIntent.OpenSportMatch -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchOpen = false
                sportSearchQuery = intent.query
                currentTab = TvNavTab.SPORT_TV
                restoreTabFocusPending = true
            }
            VoiceIntent.OpenSportHub -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchOpen = false
                sportSearchQuery = null
                currentTab = TvNavTab.SPORT_TV
                restoreTabFocusPending = true
            }
            is VoiceIntent.LaunchApp -> {
                closeAllLivingRoomModals()
                launchExternalPackage(intent.packageName)
            }
            VoiceIntent.OpenLibrary -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchOpen = false
                currentTab = TvNavTab.LIBRARY
                restoreTabFocusPending = true
            }
            VoiceIntent.OpenSettings -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchOpen = false
                currentTab = TvNavTab.SETTINGS
                restoreTabFocusPending = true
            }
            VoiceIntent.OpenFamilyGlance -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchOpen = false
                familyGlanceModalOpen = true
            }
            VoiceIntent.OpenXsmbLottery -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchOpen = false
                xsmbModalOpen = true
            }
            VoiceIntent.OpenWeather -> {
                closeAllLivingRoomModals()
                activeDetailMovie = null
                searchOpen = false
                weatherModalOpen = true
            }
            VoiceIntent.CheckOtaUpdate -> {
                closeAllLivingRoomModals()
                app.updateManager.checkForUpdate(manual = true)
            }
            is VoiceIntent.ChannelStep -> {
                val showAll = app.storage.settings.value.showAllVmttvChannels
                val list = app.liveTvRepository.visibleChannels(showAll)
                if (list.isNotEmpty()) {
                    val lastId = app.storage.lastChannelId.value
                    val idx = list.indexOfFirst { it.id == lastId }.takeIf { it >= 0 } ?: 0
                    val next = list[(idx + intent.delta + list.size) % list.size]
                    launchLiveChannelClean(next)
                }
            }
            is VoiceIntent.VolumeStep -> adjustVolume(intent.delta)
            VoiceIntent.GoHome -> goHome(recognizer)
            is VoiceIntent.Unknown -> {
                if (intent.transcript.isNotBlank()) {
                    closeAllLivingRoomModals()
                    activeDetailMovie = null
                    searchInitialQuery = intent.transcript
                    searchOpen = true
                }
            }
        }
    }

    fun handleRecognizedTranscript(transcript: String, recognizer: TvVoiceRecognizer? = null) {
        // Read live channels StateFlow directly so cold-start recognizer never sees a stale empty list
        val parsed = VietnameseIntentParser.parse(
            rawTranscript = transcript,
            channels = app.liveTvRepository.allChannels.value,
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
            VoiceIntent.OpenXsmbLottery -> Triple("XỔ SỐ MIỀN BẮC", "Mở Kết quả Xổ Số Miền Bắc (XSMB)", "Bảng ĐB · G1–G7 & Đầu Lô Tô · Tự mở sau 0.8s")
            VoiceIntent.OpenWeather -> Triple("DỰ BÁO THỜI TIẾT", "Mở Dự báo Thời tiết 5 ngày", "Nhiệt độ · Mưa · Độ ẩm · Tự mở sau 0.8s")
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
    var activeListeningSession by remember { mutableIntStateOf(0) }
    val voiceRecognizer = remember(context) {
        TvVoiceRecognizer(
            context = context,
            onReady = {
                if (activeListeningSession == voiceSessionId && voiceState.visible) {
                    voiceState = voiceState.copy(
                        isListening = true,
                        errorText = null,
                        statusHint = "Nói “Mở VTV3”, “Tìm phim…”, “Xem bóng đá”, “Xổ số”"
                    )
                }
            },
            onRmsChanged = { level ->
                if (activeListeningSession == voiceSessionId && voiceState.visible) {
                    voiceRmsLevel = level
                }
            },
            onPartial = { partial ->
                if (activeListeningSession == voiceSessionId && voiceState.visible) {
                    voiceState = voiceState.copy(partialText = partial)
                }
            },
            onResult = { finalTranscript ->
                if (activeListeningSession == voiceSessionId && voiceState.visible) {
                    handleRecognizedTranscript(finalTranscript, voiceRecognizerRef)
                }
            },
            onError = { errMsg ->
                if (activeListeningSession == voiceSessionId && voiceState.visible) {
                    voiceRmsLevel = 0f
                    voiceState = voiceState.copy(isListening = false, errorText = errMsg, audioLevel = 0f)
                }
            }
        ).also { voiceRecognizerRef = it }
    }

    DisposableEffect(voiceRecognizer) {
        onDispose { voiceRecognizer.stopListening() }
    }

    fun openVoiceOverlay() {
        autoExecuteJob?.cancel()
        closeAllLivingRoomModals()
        val session = ++voiceSessionId
        activeListeningSession = session
        voiceState = VoiceUiState(
            visible = true,
            isListening = false,
            statusHint = "Đang khởi động micro…",
            lanBridgeUrl = latestPreferredRemoteUrl
        )
        onRequestAudioPermission {
            if (activeListeningSession == voiceSessionId && voiceState.visible) {
                voiceRecognizer.startListening()
            }
        }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            app.incomingVoiceCommands.collect { transcript ->
                closeAllLivingRoomModals()
                handleRecognizedTranscript(transcript, voiceRecognizer)
            }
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

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            app.incomingRemoteKeys.collect { key ->
                when (key) {
                    "TAB_HOME" -> goHome(voiceRecognizer)
                    "TAB_LIVE_TV" -> {
                        dismissVoice(voiceRecognizer, restoreFocus = false)
                        closeAllLivingRoomModals()
                        activeDetailMovie = null
                        searchOpen = false
                        currentTab = TvNavTab.LIVE_TV
                        restoreTabFocusPending = true
                    }
                    "TAB_MOVIES" -> {
                        dismissVoice(voiceRecognizer, restoreFocus = false)
                        closeAllLivingRoomModals()
                        activeDetailMovie = null
                        searchOpen = false
                        currentTab = TvNavTab.MOVIES
                        restoreTabFocusPending = true
                    }
                    "TAB_SPORT" -> {
                        dismissVoice(voiceRecognizer, restoreFocus = false)
                        closeAllLivingRoomModals()
                        activeDetailMovie = null
                        searchOpen = false
                        sportSearchQuery = null
                        currentTab = TvNavTab.SPORT_TV
                        restoreTabFocusPending = true
                    }
                    "TAB_LIBRARY" -> {
                        dismissVoice(voiceRecognizer, restoreFocus = false)
                        closeAllLivingRoomModals()
                        activeDetailMovie = null
                        searchOpen = false
                        currentTab = TvNavTab.LIBRARY
                        restoreTabFocusPending = true
                    }
                    "TAB_APPS", "TAB_SETTINGS" -> {
                        dismissVoice(voiceRecognizer, restoreFocus = false)
                        closeAllLivingRoomModals()
                        activeDetailMovie = null
                        searchOpen = false
                        currentTab = TvNavTab.SETTINGS
                        restoreTabFocusPending = true
                    }
                }
            }
        }
    }

    LaunchedEffect(voiceTriggerTick) {
        if (voiceTriggerTick > 0) openVoiceOverlay()
    }

    LaunchedEffect(homeResetTick) {
        if (homeResetTick > 0) goHome(voiceRecognizer)
    }

    LaunchedEffect(exitToastVisible) {
        if (exitToastVisible) {
            delay(2300L)
            exitToastVisible = false
        }
    }

    fun scrollCurrentTabToTop() {
        scope.launch {
            runCatching {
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
    }

    // Authentic tvOS 18 Back hierarchy:
    // Modals/QuickPlay -> dismiss; Detail -> close Detail; Search -> close Search; Content -> return to Top Capsule Bar;
    // Top Bar (non-Home) -> return to Home; Top Bar (Home) -> double-Back exits cleanly.
    BackHandler(enabled = true) {
        when {
            isQuickLoading -> cancelQuickPlay()
            voiceState.visible -> dismissVoice(voiceRecognizer)
            otaDialogVisible -> {
                app.updateManager.dismissDialog()
                restoreTabFocusPending = true
            }
            xsmbModalOpen || weatherModalOpen || familyGlanceModalOpen -> {
                dismissLivingRoomModalAndRestoreFocus()
            }
            activeDetailMovie != null -> {
                activeDetailMovie = null
                restoreTabFocusPending = true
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
        val myGen = ++quickPlayGen
        quickPlayJob?.cancel()
        quickPlayJob = scope.launch {
            isQuickLoading = true
            val detail = try {
                app.repository.getMovieDetail(movie)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            if (myGen != quickPlayGen) return@launch
            isQuickLoading = false
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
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

                closeAllLivingRoomModals()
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

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            app.incomingCastCommands.collect { cmd ->
                dismissVoice(voiceRecognizer, restoreFocus = false)
                closeAllLivingRoomModals()
                when (cmd.type) {
                    "channel" -> {
                        val ch = app.liveTvRepository.findById(cmd.id)
                            ?: app.liveTvRepository.visibleChannels().firstOrNull {
                                it.id.equals(cmd.id, true) || it.name.equals(cmd.title, true)
                            }
                        if (ch != null) launchLiveChannelClean(ch)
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
                            homeResetSignal = homeScreenResetTick,
                            restorePillTarget = restoreHomePillTarget,
                            onConsumedRestorePill = { restoreHomePillTarget = null },
                            onRetry = { homeReloadTick++ },
                            onOpenDetail = ::handleOpenItem,
                            onQuickPlay = ::handleQuickPlay,
                            onPlayLiveChannel = ::launchLiveChannelClean,
                            onSwitchToSportTab = {
                                sportSearchQuery = null
                                currentTab = TvNavTab.SPORT_TV
                                restoreTabFocusPending = true
                            },
                            onLaunchExternalApp = { pkg -> launchExternalPackage(pkg) },
                            onOpenFamilyGlance = {
                                modalReturnPillTarget = "family"
                                familyGlanceModalOpen = true
                            },
                            onOpenWeather = {
                                modalReturnPillTarget = "weather"
                                weatherModalOpen = true
                            },
                            onOpenXsmbLottery = {
                                modalReturnPillTarget = "xsmb"
                                xsmbModalOpen = true
                            },
                            onPlayTizenTubeVideo = { video ->
                                val ok = TizenTubeSuggestRepository.openVideoInTizenTube(context, video.videoId)
                                if (!ok) {
                                    dialToast = "Chưa cài TizenTube hoặc YouTube trên TV"
                                }
                            }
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
            FamilyDailyDetailDialog(
                repository = app.familyDailyRepository,
                onOpenWeather = {
                    familyGlanceModalOpen = false
                    weatherModalOpen = true
                },
                onOpenXsmb = {
                    familyGlanceModalOpen = false
                    xsmbModalOpen = true
                },
                onDismiss = {
                    dismissLivingRoomModalAndRestoreFocus()
                }
            )
        }

        // Vietnam 5-Day Weather Forecast Living-Room Board
        if (weatherModalOpen && !otaDialogVisible) {
            WeatherForecastDialog(
                repository = app.weatherRepository,
                onDismiss = {
                    dismissLivingRoomModalAndRestoreFocus()
                }
            )
        }

        // Northern Vietnam Lottery (XSMB) Living-Room Board
        if (xsmbModalOpen && !otaDialogVisible) {
            XsmbLotteryDialog(
                repository = app.xsmbRepository,
                onDismiss = {
                    dismissLivingRoomModalAndRestoreFocus()
                }
            )
        }

        // Elderly-friendly Global Numeric Keypad OSD (1..10 = VTV1..VTV10, 0 = recall)
        if (dialBuffer.isNotEmpty() || dialToast != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 68.dp, end = 36.dp)
                    .zIndex(22f),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (dialBuffer.isNotEmpty()) {
                    val isZero = dialBuffer == "0"
                    val previewCh = if (isZero) {
                        null
                    } else {
                        dialBuffer.toIntOrNull()?.let { n ->
                            RemoteNumberKeypad.resolveChannelNumber(n, visibleLiveChannels)
                        }
                    }
                    val lastChName = app.liveTvRepository.defaultStartChannel()?.name ?: "VTV1 HD"
                    ChannelDialOsd(
                        digitBuffer = dialBuffer,
                        matchedChannel = previewCh,
                        isRecallZero = isZero,
                        recallLabel = "Mở $lastChName"
                    )
                }
                if (dialToast != null) {
                    Box(
                        modifier = Modifier
                            .clip(OverlayPillShape)
                            .background(CinemaGlassStrong)
                            .border(0.75.dp, CinemaGlassRim, OverlayPillShape)
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = dialToast.orEmpty(),
                            color = CinemaTextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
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
