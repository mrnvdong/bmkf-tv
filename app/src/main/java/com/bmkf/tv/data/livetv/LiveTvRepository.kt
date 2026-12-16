package com.bmkf.tv.data.livetv

import android.content.Context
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
    private val mergedCacheFile = File(appContext.cacheDir, "merged_live_channels_v6.json")
    private val legacyMergedCacheFile = File(appContext.cacheDir, "merged_live_channels_v5.json")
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
    private val epgRefreshing = AtomicBoolean(false)
    private val periodicEpgStarted = AtomicBoolean(false)
    private val initMutex = Mutex()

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

    suspend fun loadInitialIfNeeded(forceRefresh: Boolean = false) = initMutex.withLock {
        if (!forceRefresh && initialLoaded.get()) return@withLock

        // 1. Instant warm-load from merged JSON cache (<40ms)
        if (mergedCacheFile.exists()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val raw = mergedCacheFile.readText(Charsets.UTF_8)
                    val decoded = HttpClient.json.decodeFromString<List<LiveChannel>>(raw)
                    if (decoded.size > 70) {
                        _allChannels.value = decoded
                        initialLoaded.set(true)
                    }
                }
                loadCachedEpgIfFresh()
            }
        }

        val cacheAgeMs = System.currentTimeMillis() - mergedCacheFile.lastModified()
        if (forceRefresh || !mergedCacheFile.exists() || cacheAgeMs > PLAYLIST_TTL_MS || !initialLoaded.get()) {
            refreshPlaylist(forceRefresh)
            if (_allChannels.value.isNotEmpty()) {
                initialLoaded.set(true)
            }
        }
        val epgAgeMs = System.currentTimeMillis() - epgCacheFile.lastModified()
        if (forceRefresh || _epgByChannel.value.isEmpty() || epgAgeMs > EPG_TTL_MS) {
            refreshEpg(forceRefresh)
        }
    }

    suspend fun refreshPlaylist(force: Boolean = true) {
        if (!playlistRefreshing.compareAndSet(false, true)) return
        try {
            if (_allChannels.value.size <= 70) _isLoading.value = true
            _errorMessage.value = null
            if (force) failedMirrorUrls.clear()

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
                    XmlTvEpgParser.parseStream(stream, wantedIds)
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
            if (decoded.isNotEmpty()) _epgByChannel.value = decoded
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
    }
}
