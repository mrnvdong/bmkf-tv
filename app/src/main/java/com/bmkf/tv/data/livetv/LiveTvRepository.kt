package com.bmkf.tv.data.livetv

import android.content.Context
import android.os.Process
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import com.bmkf.tv.data.model.ChannelNowNext
import com.bmkf.tv.data.model.DEFAULT_EPG_URL
import com.bmkf.tv.data.model.DEFAULT_VMTTV_URL
import com.bmkf.tv.data.model.EpgProgram
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.LiveChannelGroup
import com.bmkf.tv.data.model.LiveStreamMirror
import com.bmkf.tv.data.model.ParsedVmtPlaylist
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.data.storage.LocalStorage
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resumeWithException

class LiveTvRepository(
    context: Context,
    private val storage: LocalStorage
) {
    private val appContext = context.applicationContext
    private val mergedCacheFile = File(appContext.cacheDir, "merged_live_channels_v7.json")
    private val legacyMergedCacheFile = File(appContext.cacheDir, "merged_live_channels_v6.json")
    private val epgCacheFile = File(appContext.cacheDir, "vmttv_epg_window.json")

    // Instant cold-boot availability with official verified Tier-1 seed channels!
    private val _allChannels = MutableStateFlow(LiveChannelAggregator.buildSeedChannels())
    val allChannels: StateFlow<List<LiveChannel>> = _allChannels.asStateFlow()

    private val _epgByChannel = MutableStateFlow<Map<String, List<EpgProgram>>>(emptyMap())
    val epgByChannel: StateFlow<Map<String, List<EpgProgram>>> = _epgByChannel.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    // Session-level self-healing telemetry: remembers dead URLs and promotes proven working mirrors!
    private val failedMirrorUrls = ConcurrentHashMap.newKeySet<String>()
    private val preferredMirrorByChannel = ConcurrentHashMap<String, String>()

    private var detectedEpgUrl: String? = null
    @Volatile
    private var lastEpgLoadedAtMs: Long = 0L
    private val initialLoaded = AtomicBoolean(false)
    private val playlistRefreshing = AtomicBoolean(false)
    private val pendingForcedPlaylistRefresh = AtomicBoolean(false)
    private val epgRefreshing = AtomicBoolean(false)
    private val periodicEpgStarted = AtomicBoolean(false)
    private val diskCacheMutex = Mutex()

    /**
     * Keeps EPG schedule fresh during 24/7 Home Launcher uptime by refreshing every 4 hours.
     */
    fun startPeriodicEpgRefresh(scope: CoroutineScope) {
        if (!periodicEpgStarted.compareAndSet(false, true)) return
        scope.launch {
            while (isActive) {
                delay(EPG_PERIODIC_REFRESH_MS)
                runCatching { ensureEpgFresh() }
            }
        }
    }

    suspend fun ensureEpgFresh() {
        val now = System.currentTimeMillis()
        val last = maxOf(lastEpgLoadedAtMs, epgCacheFile.lastModified())
        if (_epgByChannel.value.isEmpty() || now - last >= EPG_PERIODIC_REFRESH_MS) {
            refreshEpg(force = true)
        }
    }

    suspend fun loadCachedOnly() = withContext(Dispatchers.IO) {
        diskCacheMutex.withLock {
            loadDiskCachesLocked()
        }
    }

    suspend fun refreshNetworkIfStale(
        includeEpg: Boolean = true,
        forceRefresh: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (!initialLoaded.get()) {
            diskCacheMutex.withLock {
                if (!initialLoaded.get()) loadDiskCachesLocked()
            }
        }
        val cacheAgeMs = System.currentTimeMillis() - mergedCacheFile.lastModified()
        if (forceRefresh || !mergedCacheFile.exists() || cacheAgeMs > PLAYLIST_TTL_MS || !initialLoaded.get()) {
            refreshPlaylist(forceRefresh)
            if (_allChannels.value.isNotEmpty()) {
                initialLoaded.set(true)
            }
        }
        if (includeEpg) {
            refreshEpgIfStale(forceRefresh = forceRefresh)
        }
    }

    suspend fun refreshEpgIfStale(forceRefresh: Boolean = false) = withContext(Dispatchers.IO) {
        val epgAgeMs = System.currentTimeMillis() - epgCacheFile.lastModified()
        if (forceRefresh || _epgByChannel.value.isEmpty() || epgAgeMs > EPG_TTL_MS) {
            refreshEpg(forceRefresh)
        }
    }

    suspend fun loadInitialIfNeeded(forceRefresh: Boolean = false) = withContext(Dispatchers.IO) {
        if (!forceRefresh && initialLoaded.get()) return@withContext
        diskCacheMutex.withLock {
            if (!forceRefresh && initialLoaded.get()) return@withContext
            loadDiskCachesLocked()
        }

        val cacheAgeMs = System.currentTimeMillis() - mergedCacheFile.lastModified()
        if (forceRefresh || !mergedCacheFile.exists() || cacheAgeMs > PLAYLIST_TTL_MS || !initialLoaded.get()) {
            refreshPlaylist(forceRefresh)
            if (_allChannels.value.isNotEmpty()) {
                initialLoaded.set(true)
            }
        }
        refreshEpgIfStale(forceRefresh = forceRefresh)
    }

    private fun loadDiskCachesLocked() {
        // 1. Instant warm-load from merged JSON cache (<40ms)
        if (mergedCacheFile.exists()) {
            runCatching {
                val raw = mergedCacheFile.readText(Charsets.UTF_8)
                val decoded = HttpClient.json.decodeFromString<List<LiveChannel>>(raw)
                if (decoded.size > 70) {
                    _allChannels.value = LiveChannelAggregator.assignCanonicalNumbers(decoded)
                    initialLoaded.set(true)
                }
            }
        }
        loadCachedEpgIfFresh()
    }

    suspend fun refreshPlaylist(force: Boolean = true) {
        if (!playlistRefreshing.compareAndSet(false, true)) {
            // Preserve forced refresh (e.g. updated vmttvUrl from SourceDirectorySync) instead of silently dropping it
            if (force) pendingForcedPlaylistRefresh.set(true)
            return
        }
        var currentForce = force
        try {
            while (true) {
                if (_allChannels.value.size <= 70) _isLoading.value = true
                _errorMessage.value = null
                if (currentForce) failedMirrorUrls.clear()

                val primaryUrl = storage.settings.value.vmttvUrl

                val (primaryParsed, supplementalParsed) = coroutineScope {
                    val primaryDef = async(Dispatchers.IO) {
                        val candidates = listOfNotNull(
                            primaryUrl.takeIf { it.isNotBlank() },
                            MovieSpeedRegistry.latestResolvedVmttvUrl(),
                            DEFAULT_VMTTV_URL
                        ).distinct()
                        var parsed: ParsedVmtPlaylist? = null
                        for (candidateUrl in candidates) {
                            parsed = withTimeoutOrNull(8_000L) {
                                runCatching {
                                    val raw = fetchPlaylistText(candidateUrl)
                                    VmtTvParser.parse(raw, sourceLabel = "vmttv").takeIf { it.channels.isNotEmpty() }
                                }.getOrNull()
                            }
                            if (parsed != null) break
                        }
                        parsed
                    }
                    val extraDefs = LiveChannelAggregator.SUPPLEMENTAL_SOURCES.map { src ->
                        async(Dispatchers.IO) {
                            withTimeoutOrNull(7_000L) {
                                runCatching {
                                    val raw = fetchPlaylistText(src.url)
                                    VmtTvParser.parse(raw, sourceLabel = src.id).channels
                                }.getOrDefault(emptyList())
                            }.orEmpty()
                        }
                    }
                    primaryDef.await() to extraDefs.awaitAll()
                }

                if (primaryParsed?.epgUrl != null) {
                    detectedEpgUrl = primaryParsed.epgUrl
                }

                val merged = withContext(Dispatchers.Default) {
                    LiveChannelAggregator.mergeSources(
                        primaryVmttvChannels = primaryParsed?.channels.orEmpty(),
                        supplementalLists = supplementalParsed,
                        includeSeeds = true
                    )
                }

                if (merged.isNotEmpty()) {
                    _allChannels.value = merged
                    withContext(Dispatchers.IO) {
                        runCatching {
                            legacyMergedCacheFile.delete()
                            mergedCacheFile.writeText(HttpClient.json.encodeToString(merged), Charsets.UTF_8)
                        }
                    }
                }

                if (!pendingForcedPlaylistRefresh.compareAndSet(true, false)) {
                    break
                }
                currentForce = true
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (_allChannels.value.isEmpty()) {
                _errorMessage.value = "Lỗi tải danh sách kênh: ${t.message.orEmpty()}"
            }
        } finally {
            _isLoading.value = false
            playlistRefreshing.set(false)
        }
        // Close race window if a forced refresh arrived between loop exit and CAS release
        if (pendingForcedPlaylistRefresh.compareAndSet(true, false)) {
            refreshPlaylist(force = true)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun fetchPlaylistText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
            .build()
        val response = suspendCancellableCoroutine<Response> { cont ->
            val call = HttpClient.liveTvOkHttp.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response) { _, _, _ -> runCatching { response.close() } }
                    } else {
                        runCatching { response.close() }
                    }
                }
            })
        }
        return withContext(Dispatchers.IO) {
            response.use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        }
    }

    suspend fun refreshEpg(force: Boolean = false) {
        val channels = _allChannels.value
        if (channels.isEmpty()) return
        if (!epgRefreshing.compareAndSet(false, true)) return
        try {
            val wantedIds = channels.mapNotNull { it.tvgId.takeIf(String::isNotBlank) }.toSet()
            if (wantedIds.isEmpty()) return

            val epgUrl = detectedEpgUrl
                ?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: storage.settings.value.epgUrl.ifBlank { DEFAULT_EPG_URL }

            val parsed = withContext(Dispatchers.IO) {
                val client = HttpClient.liveTvOkHttp.newBuilder()
                    .readTimeout(25, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder().url(epgUrl).get().build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext emptyMap()
                    val stream = resp.body?.byteStream() ?: return@withContext emptyMap()
                    val prevPriority = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
                    if (prevPriority != null) {
                        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                    }
                    try {
                        XmlTvEpgParser.parseStream(stream, wantedIds)
                    } finally {
                        if (prevPriority != null) {
                            runCatching { Process.setThreadPriority(prevPriority) }
                        }
                    }
                }
            }
            if (parsed.isNotEmpty()) {
                _epgByChannel.value = parsed
                lastEpgLoadedAtMs = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    runCatching {
                        epgCacheFile.writeText(HttpClient.json.encodeToString(parsed), Charsets.UTF_8)
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Optional enrichment
        } finally {
            epgRefreshing.set(false)
        }
    }

    private fun loadCachedEpgIfFresh() {
        if (!epgCacheFile.exists()) return
        val age = System.currentTimeMillis() - epgCacheFile.lastModified()
        if (age > EPG_TTL_MS * 2) return
        runCatching {
            val raw = epgCacheFile.readText(Charsets.UTF_8)
            val decoded = HttpClient.json.decodeFromString<Map<String, List<EpgProgram>>>(raw)
            if (decoded.isNotEmpty()) {
                _epgByChannel.value = decoded
                lastEpgLoadedAtMs = epgCacheFile.lastModified()
            }
        }
    }

    fun orderedMirrorsFor(channel: LiveChannel): List<LiveStreamMirror> {
        val base = channel.effectiveMirrors
        val preferredUrl = preferredMirrorByChannel[channel.id]
        return base.sortedWith(
            compareBy<LiveStreamMirror> { if (it.url == preferredUrl && it.url !in failedMirrorUrls) 0 else 1 }
                .thenBy { if (it.url in failedMirrorUrls) 1 else 0 }
                .thenBy { MovieSpeedRegistry.dynamicTvMirrorRank(it.url, it.priority, it.clearKey != null || it.isDash) }
        )
    }

    fun markMirrorFailed(channelId: String, mirrorUrl: String) {
        failedMirrorUrls.add(mirrorUrl)
        if (preferredMirrorByChannel[channelId] == mirrorUrl) {
            preferredMirrorByChannel.remove(channelId)
        }
    }

    fun markMirrorHealthy(channelId: String, mirrorUrl: String) {
        failedMirrorUrls.remove(mirrorUrl)
        preferredMirrorByChannel[channelId] = mirrorUrl
    }

    fun visibleChannels(showAll: Boolean = storage.settings.value.showAllVmttvChannels): List<LiveChannel> {
        val all = _allChannels.value
        val hideAdult = storage.settings.value.hideAdultContent
        return all.filter { ch ->
            (showAll || !ch.isDuplicateContent) && (!hideAdult || !AdultContentFilter.isAdultLiveChannel(ch))
        }
    }

    fun groupedChannels(
        showAll: Boolean = storage.settings.value.showAllVmttvChannels,
        favoriteIds: List<String> = storage.favoriteChannelIds.value
    ): List<LiveChannelGroup> {
        val visible = visibleChannels(showAll)
        if (visible.isEmpty()) return emptyList()

        val result = ArrayList<LiveChannelGroup>(12)
        val favList = favoriteIds.mapNotNull { id -> visible.firstOrNull { it.id == id } }
        if (favList.isNotEmpty()) {
            result += LiveChannelGroup(
                id = VmtTvParser.GROUP_FAVORITES,
                title = VmtTvParser.GROUP_FAVORITES,
                channels = favList
            )
        }

        val byGroup = visible.groupBy { it.curatedGroup }
        VmtTvParser.CURATED_GROUP_ORDER.forEach { groupName ->
            if (groupName == VmtTvParser.GROUP_FAVORITES) return@forEach
            val list = byGroup[groupName].orEmpty()
            if (list.isNotEmpty()) {
                result += LiveChannelGroup(
                    id = groupName,
                    title = groupName,
                    channels = list
                )
            }
        }

        byGroup.forEach { (groupName, list) ->
            if (groupName !in VmtTvParser.CURATED_GROUP_ORDER && list.isNotEmpty()) {
                result += LiveChannelGroup(id = groupName, title = groupName, channels = list)
            }
        }
        return result
    }

    /**
     * Compact 9-group TV Rail layout tuned for 10-foot D-pad navigation without vertical rail scrolling:
     * Yêu thích · VTV · VTVcab · HTV · SCTV · Thể thao · Quốc tế · Địa phương · Radio & Khác.
     */
    fun railGroups(
        showAll: Boolean = storage.settings.value.showAllVmttvChannels,
        favoriteIds: List<String> = storage.favoriteChannelIds.value
    ): List<LiveChannelGroup> = buildRailGroups(visibleChannels(showAll), favoriteIds)

    fun nowNextFor(channel: LiveChannel, nowMs: Long = System.currentTimeMillis()): ChannelNowNext {
        val key = channel.tvgId.trim().lowercase()
        if (key.isEmpty()) return ChannelNowNext()
        val programs = _epgByChannel.value[key] ?: return ChannelNowNext()
        val nowProg = programs.firstOrNull { nowMs in it.startEpochMs until it.endEpochMs }
        val nextProg = if (nowProg != null) {
            programs.firstOrNull { it.startEpochMs >= nowProg.endEpochMs }
        } else {
            programs.firstOrNull { it.startEpochMs > nowMs }
        }
        return ChannelNowNext(now = nowProg, next = nextProg)
    }

    fun findById(channelId: String?): LiveChannel? {
        if (channelId.isNullOrBlank()) return null
        return _allChannels.value.firstOrNull { it.id == channelId }
    }

    fun findByNumber(
        number: Int,
        showAll: Boolean = storage.settings.value.showAllVmttvChannels
    ): LiveChannel? =
        com.bmkf.tv.player.RemoteNumberKeypad.resolveChannelNumber(
            number = number,
            visibleChannels = visibleChannels(showAll)
        )

    fun defaultStartChannel(): LiveChannel? {
        val visible = visibleChannels()
        if (visible.isEmpty()) return null
        val last = findById(storage.lastChannelId.value)
        if (last != null) return last
        val firstFav = storage.favoriteChannelIds.value.firstOrNull()?.let(::findById)
        if (firstFav != null) return firstFav
        return visible.firstOrNull { it.id == "vtv1" } ?: visible.first()
    }

    fun trimCaches() {
        // Clear transient mirror failure set on memory pressure; keep core channel list & EPG window (< 2 MB)
        failedMirrorUrls.clear()
    }

    companion object {
        private const val PLAYLIST_TTL_MS = 30L * 60L * 1000L
        private const val EPG_TTL_MS = 2L * 60L * 60L * 1000L
        private const val EPG_PERIODIC_REFRESH_MS = 4L * 60L * 60L * 1000L

        const val RAIL_FAVORITES = "★ Yêu thích"
        const val RAIL_VTV = "VTV"
        const val RAIL_VTVCAB = "VTVcab"
        const val RAIL_HTV = "HTV"
        const val RAIL_SCTV = "SCTV"
        const val RAIL_SPORT = "Kênh Thể thao"
        const val RAIL_INTERNATIONAL = "Quốc tế"
        const val RAIL_LOCAL = "Địa phương"
        const val RAIL_RADIO_OTHER = "Radio & Khác"

        fun buildRailGroups(
            visible: List<LiveChannel>,
            favoriteIds: List<String>
        ): List<LiveChannelGroup> {
            if (visible.isEmpty()) return emptyList()
            val result = ArrayList<LiveChannelGroup>(9)

            val favList = favoriteIds
                .distinct()
                .mapNotNull { id -> visible.firstOrNull { it.id == id } }
            if (favList.isNotEmpty()) {
                result += LiveChannelGroup(
                    id = "rail_favorites",
                    title = RAIL_FAVORITES,
                    channels = favList
                )
            }

            val byGroup = visible.groupBy { it.curatedGroup }
            val consumedCurated = HashSet<String>()

            fun addMerged(id: String, title: String, vararg curatedNames: String) {
                val seenIds = HashSet<String>()
                val merged = ArrayList<LiveChannel>()
                curatedNames.forEach { name ->
                    consumedCurated += name
                    byGroup[name].orEmpty().forEach { ch ->
                        if (seenIds.add(ch.id)) merged += ch
                    }
                }
                if (merged.isNotEmpty()) {
                    result += LiveChannelGroup(id = id, title = title, channels = merged)
                }
            }

            addMerged("rail_vtv", RAIL_VTV, VmtTvParser.GROUP_VTV)
            addMerged("rail_vtvcab", RAIL_VTVCAB, VmtTvParser.GROUP_VTVCAB)
            addMerged("rail_htv", RAIL_HTV, VmtTvParser.GROUP_HTV)
            addMerged("rail_sctv", RAIL_SCTV, VmtTvParser.GROUP_SCTV)
            addMerged(
                "rail_sport",
                RAIL_SPORT,
                VmtTvParser.GROUP_TV360_SPORT,
                VmtTvParser.GROUP_GLOBAL_SPORTS
            )
            addMerged(
                "rail_intl",
                RAIL_INTERNATIONAL,
                VmtTvParser.GROUP_INTERNATIONAL,
                VmtTvParser.GROUP_ASIAN,
                VmtTvParser.GROUP_ENTERTAINMENT
            )
            addMerged("rail_local", RAIL_LOCAL, VmtTvParser.GROUP_LOCAL)

            val radioOtherSeen = HashSet<String>()
            val radioOther = ArrayList<LiveChannel>()
            listOf(VmtTvParser.GROUP_RADIO, VmtTvParser.GROUP_EXTRA).forEach { name ->
                consumedCurated += name
                byGroup[name].orEmpty().forEach { ch ->
                    if (radioOtherSeen.add(ch.id)) radioOther += ch
                }
            }
            byGroup.forEach { (groupName, list) ->
                if (groupName !in consumedCurated) {
                    list.forEach { ch ->
                        if (radioOtherSeen.add(ch.id)) radioOther += ch
                    }
                }
            }
            if (radioOther.isNotEmpty()) {
                result += LiveChannelGroup(
                    id = "rail_radio_other",
                    title = RAIL_RADIO_OTHER,
                    channels = radioOther
                )
            }
            return result
        }
    }
}
