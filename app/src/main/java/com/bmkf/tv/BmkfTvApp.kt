package com.bmkf.tv

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.bmkf.tv.data.daily.FamilyDailyInfoRepository
import com.bmkf.tv.data.daily.TizenTubeSuggestRepository
import com.bmkf.tv.data.daily.WeatherForecastRepository
import com.bmkf.tv.data.daily.XsmbLotteryRepository
import com.bmkf.tv.data.livetv.LiveTvRepository
import com.bmkf.tv.data.model.RemoteCastCommand
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.SourceDirectorySync
import com.bmkf.tv.data.repository.MovieRepository
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.data.storage.LocalStorage
import com.bmkf.tv.data.sync.CloudWatchSyncManager
import com.bmkf.tv.data.update.AppUpdateManager
import com.bmkf.tv.data.voice.CloudTvRemoteClient
import com.bmkf.tv.data.voice.LanVoiceBridgeServer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TvNetworkKind {
    ETHERNET,
    WIFI,
    OTHER,
    OFFLINE
}

class BmkfTvApp : Application(), ImageLoaderFactory {

    lateinit var storage: LocalStorage
        private set

    lateinit var repository: MovieRepository
        private set

    lateinit var liveTvRepository: LiveTvRepository
        private set

    lateinit var updateManager: AppUpdateManager
        private set

    lateinit var familyDailyRepository: FamilyDailyInfoRepository
        private set

    lateinit var xsmbRepository: XsmbLotteryRepository
        private set

    lateinit var weatherRepository: WeatherForecastRepository
        private set

    lateinit var tizenTubeRepository: TizenTubeSuggestRepository
        private set

    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, err ->
            Log.w(TAG, "Uncaught background error", err)
        }
    )

    private val _incomingVoiceCommands = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val incomingVoiceCommands: SharedFlow<String> = _incomingVoiceCommands.asSharedFlow()

    private val _incomingRemoteKeys = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val incomingRemoteKeys: SharedFlow<String> = _incomingRemoteKeys.asSharedFlow()

    private val _incomingCastCommands = MutableSharedFlow<RemoteCastCommand>(extraBufferCapacity = 8)
    val incomingCastCommands: SharedFlow<RemoteCastCommand> = _incomingCastCommands.asSharedFlow()

    @Volatile
    private var currentNowPlayingLabel: String = "BMKF TV"

    private val _lanBridgeUrl = MutableStateFlow<String?>(null)
    val lanBridgeUrl: StateFlow<String?> = _lanBridgeUrl.asStateFlow()

    private val _cloudRemoteUrl = MutableStateFlow<String?>(null)
    val cloudRemoteUrl: StateFlow<String?> = _cloudRemoteUrl.asStateFlow()

    private val _cloudRemoteConnected = MutableStateFlow(false)
    val cloudRemoteConnected: StateFlow<Boolean> = _cloudRemoteConnected.asStateFlow()

    private val _preferredRemoteUrl = MutableStateFlow<String?>(null)
    val preferredRemoteUrl: StateFlow<String?> = _preferredRemoteUrl.asStateFlow()

    private val _networkKind = MutableStateFlow(TvNetworkKind.OFFLINE)
    val networkKind: StateFlow<TvNetworkKind> = _networkKind.asStateFlow()

    private val _wifiReconnecting = MutableStateFlow(false)
    val wifiReconnecting: StateFlow<Boolean> = _wifiReconnecting.asStateFlow()

    private var lanBridgeServer: LanVoiceBridgeServer? = null
    private var cloudRemoteClient: CloudTvRemoteClient? = null
    private var cloudObserveJob: Job? = null
    private val wifiLock = Any()
    private var wifiHealJob: Job? = null
    private var wifiHealAttempts = 0
    private var hadOnlineNetwork = false
    private val appStartElapsedMs: Long = SystemClock.elapsedRealtime()

    @Volatile
    var hasAutoStartedLiveTv: Boolean = false

    override fun onCreate() {
        super.onCreate()
        AdultContentFilter.initialize(this)
        storage = LocalStorage(this)
        CloudWatchSyncManager.attachAutoSync(storage, "BMKF TV")
        repository = MovieRepository(storage)
        liveTvRepository = LiveTvRepository(this, storage)
        updateManager = AppUpdateManager(this, storage)
        familyDailyRepository = FamilyDailyInfoRepository(storage)
        xsmbRepository = XsmbLotteryRepository(storage)
        weatherRepository = WeatherForecastRepository(storage)
        tizenTubeRepository = TizenTubeSuggestRepository(storage)

        liveTvRepository.startPeriodicEpgRefresh(appScope)
        // Persisted Lunar/Gold/USD/Fuel/XSMB/Weather/TizenTube already render synchronously at t=0ms;
        // defer live network refreshes so first-frame Compose draw never fights HTTP/HTML parsing.
        familyDailyRepository.startPeriodicRefresh(appScope, initialDelayMs = STARTUP_DAILY_INFO_DELAY_MS)
        xsmbRepository.startPeriodicRefresh(appScope, initialDelayMs = STARTUP_DAILY_INFO_DELAY_MS + 1_200L)
        weatherRepository.startPeriodicRefresh(appScope, initialDelayMs = STARTUP_DAILY_INFO_DELAY_MS + 2_000L)
        tizenTubeRepository.startPeriodicRefresh(appScope, initialDelayMs = STARTUP_DAILY_INFO_DELAY_MS + 2_800L)
        observeNetworkConnectivity()

        // t = 0ms: instant local disk warm-up ONLY (zero network stampede on Android 9 2 GB TV)
        appScope.launch {
            runCatching { liveTvRepository.loadCachedOnly() }
        }

        // Staggered cold-start background pipeline tuned for 4-core ARMv7 / 2 GB Android 9 TV
        appScope.launch {
            // Wave 1 (t = 2.5s): Remote source directory sync + adult-slug sync + stale playlist refresh
            delay(STARTUP_SYNC_DELAY_MS)
            val firstSync = runCatching { SourceDirectorySync.syncNow(storage) }.getOrNull()
            val afterSync = storage.settings.value
            runCatching { AdultContentFilter.syncRemoteAdultSlugs(afterSync.kkPhimBaseUrl, afterSync.k20ManifestUrl) }
            if (firstSync != null && firstSync.changedFields.contains("vmttvUrl")) {
                runCatching { liveTvRepository.refreshPlaylist(force = true) }
            } else {
                runCatching { liveTvRepository.refreshNetworkIfStale(includeEpg = false) }
            }

            // Wave 2 (t = 6.0s): Cloud watch sync + silent OTA check
            delay(STARTUP_OTA_EXTRA_DELAY_MS)
            val afterWave1 = storage.settings.value
            if (afterWave1.watchSyncCode.length >= 4) {
                runCatching { CloudWatchSyncManager.syncNow(storage, "BMKF TV") }
            }
            runCatching { updateManager.checkForUpdate(manual = false) }

            // Wave 3 (t = 12.0s): Low-priority 10 MB XMLTV EPG parse
            delay(STARTUP_EPG_EXTRA_DELAY_MS)
            runCatching { liveTvRepository.refreshEpgIfStale() }

            // Steady-state 15-minute maintenance cadence
            while (isActive) {
                delay(15L * 60L * 1000L)
                val res = runCatching { SourceDirectorySync.syncNow(storage) }.getOrNull()
                if (res != null && res.changedFields.contains("vmttvUrl")) {
                    runCatching { liveTvRepository.refreshPlaylist(force = true) }
                }
                val latest = storage.settings.value
                runCatching { AdultContentFilter.syncRemoteAdultSlugs(latest.kkPhimBaseUrl, latest.k20ManifestUrl) }
                if (latest.watchSyncCode.length >= 4) {
                    runCatching { CloudWatchSyncManager.syncNow(storage, "BMKF TV") }
                }
                runCatching { updateManager.checkForUpdate(manual = false) }
            }
        }

        syncLanVoiceBridgeState(storage.settings.value.lanVoiceBridgeEnabled)
    }

    private fun observeNetworkConnectivity() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        publishNetworkState()
        val initialWasOnline = _networkKind.value != TvNetworkKind.OFFLINE
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                private var sawInitialOnlineCallback = false

                override fun onAvailable(network: Network) {
                    val wasOffline = _networkKind.value == TvNetworkKind.OFFLINE
                    publishNetworkState()
                    cloudRemoteClient?.reconnectIfNeeded()
                    if (initialWasOnline && !sawInitialOnlineCallback) {
                        sawInitialOnlineCallback = true
                        return
                    }
                    sawInitialOnlineCallback = true
                    if (wasOffline || SystemClock.elapsedRealtime() - appStartElapsedMs >= STARTUP_DAILY_INFO_DELAY_MS) {
                        appScope.launch {
                            runCatching { familyDailyRepository.refreshIfStale(force = false) }
                            runCatching { xsmbRepository.refreshIfStale(force = false) }
                            runCatching { weatherRepository.refreshIfStale(force = false) }
                            runCatching { tizenTubeRepository.refreshIfStale(force = false) }
                        }
                    }
                }

                override fun onLost(network: Network) {
                    publishNetworkState()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    publishNetworkState()
                }
            })
        }
    }

    private fun publishNetworkState() {
        val kind = networkKindFromManager()
        _networkKind.value = kind
        refreshRemoteAddresses()
        synchronized(wifiLock) {
            if (kind == TvNetworkKind.OFFLINE) {
                val wifiEnabled = runCatching {
                    (getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true
                }.getOrDefault(false)
                if (hadOnlineNetwork || wifiEnabled) scheduleWifiHealLocked()
            } else {
                hadOnlineNetwork = true
                wifiHealAttempts = 0
                wifiHealJob?.cancel()
                wifiHealJob = null
                _wifiReconnecting.value = false
            }
        }
    }

    private fun scheduleWifiHealLocked() {
        if (wifiHealJob?.isActive == true) return
        wifiHealJob = appScope.launch {
            delay(WIFI_HEAL_INITIAL_DELAY_MS)
            val wm = getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return@launch
            while (_networkKind.value == TvNetworkKind.OFFLINE) {
                val attempt = synchronized(wifiLock) {
                    if (wifiHealAttempts >= WIFI_HEAL_MAX_ATTEMPTS) return@synchronized -1
                    wifiHealAttempts += 1
                    wifiHealAttempts
                }
                if (attempt < 0) break
                _wifiReconnecting.value = true
                val healed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching { wm.reconnect() }.getOrDefault(false)
                } else {
                    runCatching {
                        @Suppress("DEPRECATION")
                        wm.setWifiEnabled(false)
                    }
                    delay(WIFI_TOGGLE_GAP_MS)
                    runCatching {
                        @Suppress("DEPRECATION")
                        wm.setWifiEnabled(true)
                    }.getOrDefault(false)
                }
                if (!healed) Log.w(TAG, "Wi-Fi watchdog: heal call failed")
                delay(WIFI_HEAL_RETRY_DELAY_MS)
            }
            _wifiReconnecting.value = false
        }
    }

    @Suppress("DEPRECATION")
    private fun networkKindFromManager(): TvNetworkKind {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return TvNetworkKind.OFFLINE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val active = cm.activeNetwork ?: return TvNetworkKind.OFFLINE
            val caps = cm.getNetworkCapabilities(active) ?: return TvNetworkKind.OFFLINE
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return TvNetworkKind.OFFLINE
            return when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> TvNetworkKind.ETHERNET
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> TvNetworkKind.WIFI
                else -> TvNetworkKind.OTHER
            }
        }
        val info = cm.activeNetworkInfo ?: return TvNetworkKind.OFFLINE
        if (!info.isConnected) return TvNetworkKind.OFFLINE
        return when (info.type) {
            ConnectivityManager.TYPE_ETHERNET -> TvNetworkKind.ETHERNET
            ConnectivityManager.TYPE_WIFI -> TvNetworkKind.WIFI
            else -> TvNetworkKind.OTHER
        }
    }

    private fun refreshRemoteAddresses() {
        val lan = lanBridgeServer?.currentUrl()
        _lanBridgeUrl.value = lan
        val cloudUrl = _cloudRemoteUrl.value
        _preferredRemoteUrl.value = if (_cloudRemoteConnected.value && !cloudUrl.isNullOrBlank()) {
            cloudUrl
        } else {
            cloudUrl ?: lan
        }
    }

    private fun handleIncomingRemoteKey(key: String) {
        val normalized = key.trim().uppercase()
        when (normalized) {
            "VOL_UP" -> adjustSystemVolume(1)
            "VOL_DOWN" -> adjustSystemVolume(-1)
            "MUTE" -> adjustSystemVolume(0)
            else -> _incomingRemoteKeys.tryEmit(normalized)
        }
    }

    private fun adjustSystemVolume(delta: Int) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        when {
            delta > 0 -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            delta < 0 -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            else -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
        }
    }

    fun updateRemoteNowPlaying(label: String) {
        currentNowPlayingLabel = label
        cloudRemoteClient?.updateNowPlaying(label)
    }

    private fun buildPhoneCoPilotStatusJson(): String {
        val favIds = storage.favoriteChannelIds.value.toSet()
        val allCh = liveTvRepository.visibleChannels()
        val quickChannels = (allCh.filter { it.id in favIds } + allCh).distinctBy { it.id }.take(12)
        val cw = storage.history.value.take(10)
        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("appName", JsonPrimitive("BMKF TV"))
            put("nowPlaying", JsonPrimitive(currentNowPlayingLabel))
            put("popularChannels", buildJsonArray {
                quickChannels.forEach { ch ->
                    add(buildJsonObject {
                        put("id", JsonPrimitive(ch.id))
                        put("title", JsonPrimitive(ch.name))
                        put("poster", JsonPrimitive(ch.logoUrl))
                    })
                }
            })
            put("continueWatching", buildJsonArray {
                cw.forEach { h ->
                    val min = (h.positionMs / 60_000L).coerceAtLeast(0L)
                    add(buildJsonObject {
                        put("source", JsonPrimitive(h.movie.source.name))
                        put("id", JsonPrimitive(h.movie.id))
                        put("title", JsonPrimitive(h.movie.title))
                        put("poster", JsonPrimitive(h.movie.posterUrl))
                        put("subtitle", JsonPrimitive("${h.episodeName} · Đang xem phút $min"))
                    })
                }
            })
        }.toString()
    }

    private suspend fun buildPhoneCoPilotSearchJson(query: String): String {
        val clean = query.trim()
        val qLower = clean.lowercase()
        val matchingChannels = liveTvRepository.visibleChannels()
            .filter { ch ->
                ch.name.lowercase().contains(qLower) ||
                    ch.id.lowercase().contains(qLower) ||
                    ch.curatedGroup.lowercase().contains(qLower)
            }
            .take(10)
        val (movies, sports) = repository.searchUnified(clean)
        return buildJsonObject {
            put("ok", JsonPrimitive(true))
            put("channels", buildJsonArray {
                matchingChannels.forEach { ch ->
                    add(buildJsonObject {
                        put("id", JsonPrimitive(ch.id))
                        put("title", JsonPrimitive(ch.name))
                        put("subtitle", JsonPrimitive("${ch.curatedGroup} · ${ch.qualityBadge}"))
                        put("poster", JsonPrimitive(ch.logoUrl))
                    })
                }
            })
            put("sports", buildJsonArray {
                sports.take(12).forEach { sp ->
                    add(buildJsonObject {
                        put("source", JsonPrimitive(sp.source.name))
                        put("id", JsonPrimitive(sp.id))
                        put("title", JsonPrimitive(sp.title))
                        put("subtitle", JsonPrimitive(listOf(sp.quality, sp.lang, sp.originTitle).filter { it.isNotBlank() }.joinToString(" · ")))
                        put("poster", JsonPrimitive(sp.posterUrl))
                    })
                }
            })
            put("movies", buildJsonArray {
                movies.take(18).forEach { mv ->
                    add(buildJsonObject {
                        put("source", JsonPrimitive(mv.source.name))
                        put("id", JsonPrimitive(mv.id))
                        put("title", JsonPrimitive(mv.title))
                        put("subtitle", JsonPrimitive(listOf(mv.source.displayName, mv.year, mv.quality, mv.episodeCurrent).filter { it.isNotBlank() }.joinToString(" · ")))
                        put("poster", JsonPrimitive(mv.posterUrl))
                    })
                }
            })
        }.toString()
    }

    fun syncLanVoiceBridgeState(enabled: Boolean) {
        if (enabled) {
            if (lanBridgeServer == null) {
                val server = LanVoiceBridgeServer(
                    onCommandReceived = { transcript ->
                        _incomingVoiceCommands.tryEmit(transcript)
                    },
                    onKeyReceived = { key ->
                        handleIncomingRemoteKey(key)
                    },
                    onCastReceived = { castCmd ->
                        _incomingCastCommands.tryEmit(castCmd)
                    },
                    onStatusRequested = {
                        buildPhoneCoPilotStatusJson()
                    },
                    onSearchRequested = { q ->
                        buildPhoneCoPilotSearchJson(q)
                    }
                )
                lanBridgeServer = server
                _lanBridgeUrl.value = server.start()
            } else {
                _lanBridgeUrl.value = lanBridgeServer?.currentUrl()
            }

            if (cloudRemoteClient == null) {
                val (room, token) = storage.getOrCreateTvRemoteCredentials()
                val client = CloudTvRemoteClient(
                    roomId = room,
                    token = token,
                    deviceName = "BMKF TV",
                    onVoiceCommand = { transcript ->
                        _incomingVoiceCommands.tryEmit(transcript)
                    },
                    onRemoteKey = { key ->
                        handleIncomingRemoteKey(key)
                    },
                    onCastCommand = { castCmd ->
                        _incomingCastCommands.tryEmit(castCmd)
                    }
                )
                cloudRemoteClient = client
                _cloudRemoteUrl.value = client.webRemoteUrl
                cloudObserveJob?.cancel()
                cloudObserveJob = appScope.launch {
                    client.connected.collect { online ->
                        _cloudRemoteConnected.value = online
                        refreshRemoteAddresses()
                    }
                }
                client.start()
            }
            refreshRemoteAddresses()
        } else {
            lanBridgeServer?.stop()
            lanBridgeServer = null
            _lanBridgeUrl.value = null

            cloudObserveJob?.cancel()
            cloudObserveJob = null
            cloudRemoteClient?.stop()
            cloudRemoteClient = null
            _cloudRemoteConnected.value = false
            _cloudRemoteUrl.value = null
            _preferredRemoteUrl.value = null
        }
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(HttpClient.imageOkHttp)
            .bitmapConfig(Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false)
            .respectCacheHeaders(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.14)
                    .strongReferencesEnabled(true)
                    .weakReferencesEnabled(false)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("poster_cache"))
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .build()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Coil.imageLoader(this).memoryCache?.clear()
            repository.trimCaches()
            liveTvRepository.trimCaches()
        }
    }

    private companion object {
        const val TAG = "BmkfTvApp"
        const val STARTUP_SYNC_DELAY_MS = 2_500L
        const val STARTUP_DAILY_INFO_DELAY_MS = 5_500L
        const val STARTUP_OTA_EXTRA_DELAY_MS = 3_500L
        const val STARTUP_EPG_EXTRA_DELAY_MS = 6_000L
        const val WIFI_HEAL_INITIAL_DELAY_MS = 45_000L
        const val WIFI_HEAL_RETRY_DELAY_MS = 15_000L
        const val WIFI_HEAL_MAX_ATTEMPTS = 3
        const val WIFI_TOGGLE_GAP_MS = 1_500L
    }
}
