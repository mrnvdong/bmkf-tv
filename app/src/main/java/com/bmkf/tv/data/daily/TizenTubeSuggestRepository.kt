package com.bmkf.tv.data.daily

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.storage.LocalStorage
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
@Serializable
data class TizenTubeVideoItem(
    val videoId: String,
    val title: String,
    val channelName: String,
    val durationText: String = "",
    val categoryTag: String = "YouTube"
) {
    val thumbnailUrl: String
        get() = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    val watchUrl: String
        get() = "https://www.youtube.com/watch?v=$videoId"
}

@Immutable
@Serializable
data class TizenTubeSuggestSnapshot(
    val videos: List<TizenTubeVideoItem> = emptyList(),
    val updatedEpochMs: Long = 0L
)

/**
 * Brings fresh Vietnamese YouTube Suggested Videos directly onto BMKF TV Launcher
 * and deep-links every card 1-click straight into ad-free TizenTube Cobalt (`io.gh.reisxd.tizentube.cobalt`).
 *
 * - Primary: Public YouTube InnerTube `youtubei/v1/search` (`hl=vi`, `gl=VN`, 0 API key) across balanced
 *   Vietnamese family topics (Thời sự VTV24 · Highlight Bóng đá · Nhạc Bolero/Trữ tình).
 * - Fallback: Official YouTube Atom XML feed (`youtube.com/feeds/videos.xml`, VTV24).
 * - Zero `Regex.findAll()`, bounded response reads, cached in `LocalStorage` for instant 0ms cold boot.
 */
class TizenTubeSuggestRepository(
    private val storage: LocalStorage
) {
    private val refreshMutex = Mutex()
    private val _videos = MutableStateFlow(loadPersistedSnapshot().videos)
    val videos: StateFlow<List<TizenTubeVideoItem>> = _videos.asStateFlow()

    @Volatile
    private var lastUpdatedMs: Long = loadPersistedSnapshot().updatedEpochMs
    private val periodicStarted = AtomicBoolean(false)

    fun startPeriodicRefresh(scope: CoroutineScope, initialDelayMs: Long = 8_500L) {
        if (!periodicStarted.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            delay(initialDelayMs)
            runCatching { refreshIfStale(force = false) }
            while (isActive) {
                delay(2L * 60L * 60_000L)
                runCatching { refreshIfStale(force = false) }
            }
        }
    }

    suspend fun refreshIfStale(force: Boolean = false) = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val ageMs = System.currentTimeMillis() - lastUpdatedMs
            if (!force && _videos.value.size >= 6 && ageMs < TTL_MS) {
                return@withLock
            }

            // Sequential queries cut peak RAM by 3x on 1.8 GB Android TV boxes while still finishing in ~1s
            val pools = ArrayList<List<TizenTubeVideoItem>>(SUGGEST_QUERIES.size)
            for ((query, tag) in SUGGEST_QUERIES) {
                pools += runCatching { fetchInnerTubeSearch(query, tag) }.getOrDefault(emptyList())
            }

            var merged = interleaveUnique(pools, maxTotal = MAX_HOME_VIDEOS)
            if (merged.size < 4) {
                val rssFallback = runCatching { fetchAtomFeedFallback() }.getOrDefault(emptyList())
                merged = interleaveUnique(listOf(merged, rssFallback), maxTotal = MAX_HOME_VIDEOS)
            }

            if (merged.isNotEmpty()) {
                val now = System.currentTimeMillis()
                lastUpdatedMs = now
                _videos.value = merged
                savePersistedSnapshot(TizenTubeSuggestSnapshot(videos = merged, updatedEpochMs = now))
            }
        }
    }

    private fun fetchInnerTubeSearch(query: String, categoryTag: String): List<TizenTubeVideoItem> {
        val escapedQuery = query.replace("\\", "\\\\").replace("\"", "\\\"")
        val payload = """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20250401.01.00","hl":"vi","gl":"VN"}},"query":"$escapedQuery"}"""
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
            .header("Origin", "https://www.youtube.com")
            .header("Accept-Language", "vi-VN,vi;q=0.9")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        HttpClient.okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val text = readBoundedUtf8(resp.body?.byteStream(), MAX_SEARCH_BYTES) ?: return emptyList()
            return parseInnerTubeSearchJson(text, categoryTag, maxPerQuery = 6)
        }
    }

    private fun fetchAtomFeedFallback(): List<TizenTubeVideoItem> {
        val req = Request.Builder()
            .url("https://www.youtube.com/feeds/videos.xml?channel_id=UCabsTV34JwALXKGMqHpvUiA")
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
            .build()
        HttpClient.okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val xml = readBoundedUtf8(resp.body?.byteStream(), MAX_RSS_BYTES) ?: return emptyList()
            return parseYouTubeAtomXml(xml, categoryTag = "VTV24", maxItems = 10)
        }
    }

    private fun readBoundedUtf8(stream: java.io.InputStream?, maxBytes: Int): String? {
        if (stream == null) return null
        val out = ByteArrayOutputStream(minOf(32 * 1024, maxBytes))
        val chunk = ByteArray(16 * 1024)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(chunk.size, maxBytes - total)
            val r = stream.read(chunk, 0, toRead)
            if (r <= 0) break
            out.write(chunk, 0, r)
            total += r
        }
        return if (total > 0) out.toString(Charsets.UTF_8.name()) else null
    }

    private fun loadPersistedSnapshot(): TizenTubeSuggestSnapshot {
        val raw = storage.loadTizenTubeSuggestCacheJson() ?: return TizenTubeSuggestSnapshot()
        return runCatching { HttpClient.json.decodeFromString<TizenTubeSuggestSnapshot>(raw) }
            .getOrDefault(TizenTubeSuggestSnapshot())
    }

    private fun savePersistedSnapshot(snapshot: TizenTubeSuggestSnapshot) {
        runCatching {
            storage.saveTizenTubeSuggestCacheJson(HttpClient.json.encodeToString(snapshot))
        }
    }

    companion object {
        const val TIZENTUBE_PACKAGE = "io.gh.reisxd.tizentube.cobalt"
        const val YOUTUBE_TV_PACKAGE = "com.google.android.youtube.tv"
        private const val YOUTUBE_MOBILE_PACKAGE = "com.google.android.youtube"
        private const val TTL_MS = 90L * 60_000L
        private const val MAX_HOME_VIDEOS = 16
        private const val MAX_SEARCH_BYTES = 1280 * 1024
        private const val MAX_RSS_BYTES = 64 * 1024
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val SUGGEST_QUERIES = listOf(
            "thời sự vtv24 hôm nay" to "Thời sự",
            "highlight bóng đá mới nhất" to "Bóng đá",
            "nhạc trữ tình bolero hay nhất" to "Âm nhạc"
        )

        fun isValidVideoId(id: String): Boolean =
            id.length == 11 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }

        /**
         * Launches the selected YouTube video directly in ad-free TizenTube Cobalt (`io.gh.reisxd.tizentube.cobalt`),
         * falling back to YouTube TV / YouTube app if TizenTube is absent.
         */
        fun openVideoInTizenTube(context: Context, videoId: String): Boolean {
            if (!isValidVideoId(videoId)) return false
            val uri = Uri.parse("https://www.youtube.com/watch?v=$videoId")
            for (pkg in listOf(TIZENTUBE_PACKAGE, YOUTUBE_TV_PACKAGE, YOUTUBE_MOBILE_PACKAGE)) {
                val targeted = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launched = runCatching {
                    context.startActivity(targeted)
                    true
                }.getOrDefault(false)
                if (launched) return true
            }
            return runCatching {
                val fallback = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (fallback.resolveActivity(context.packageManager) != null) {
                    context.startActivity(fallback)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
        }

        fun interleaveUnique(pools: List<List<TizenTubeVideoItem>>, maxTotal: Int): List<TizenTubeVideoItem> {
            val out = ArrayList<TizenTubeVideoItem>(maxTotal)
            val seen = HashSet<String>()
            var idx = 0
            while (out.size < maxTotal) {
                var addedAny = false
                for (pool in pools) {
                    if (idx < pool.size && out.size < maxTotal) {
                        val item = pool[idx]
                        if (seen.add(item.videoId)) {
                            out += item
                        }
                        addedAny = true
                    }
                }
                if (!addedAny) break
                idx++
            }
            return out
        }

        fun parseInnerTubeSearchJson(
            rawJson: String,
            categoryTag: String,
            maxPerQuery: Int = 6
        ): List<TizenTubeVideoItem> {
            val root = runCatching { HttpClient.json.parseToJsonElement(rawJson) }.getOrNull()
                ?: return emptyList()
            val out = ArrayList<TizenTubeVideoItem>(maxPerQuery)
            val seen = HashSet<String>()

            fun extractRunsText(el: JsonElement?): String {
                val obj = el as? JsonObject ?: return ""
                obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { if (it.isNotBlank()) return it }
                val runs = obj["runs"] as? JsonArray ?: return ""
                return buildString {
                    for (r in runs) {
                        (r as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull?.let { append(it) }
                    }
                }.trim()
            }

            fun walk(el: JsonElement, depth: Int) {
                if (out.size >= maxPerQuery || depth > 28) return
                when (el) {
                    is JsonObject -> {
                        val vr = el["videoRenderer"] as? JsonObject
                        if (vr != null) {
                            val vid = vr["videoId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            val title = extractRunsText(vr["title"])
                            val channel = extractRunsText(vr["ownerText"]).ifBlank {
                                extractRunsText(vr["longBylineText"])
                            }
                            val duration = extractRunsText(vr["lengthText"])
                            if (isValidVideoId(vid) && title.isNotBlank() && seen.add(vid)) {
                                out += TizenTubeVideoItem(
                                    videoId = vid,
                                    title = title,
                                    channelName = channel.ifBlank { "YouTube" },
                                    durationText = duration,
                                    categoryTag = categoryTag
                                )
                            }
                        } else {
                            for (v in el.values) {
                                walk(v, depth + 1)
                                if (out.size >= maxPerQuery) return
                            }
                        }
                    }
                    is JsonArray -> {
                        for (item in el) {
                            walk(item, depth + 1)
                            if (out.size >= maxPerQuery) return
                        }
                    }
                    else -> Unit
                }
            }

            walk(root, 0)
            return out
        }

        fun parseYouTubeAtomXml(
            xml: String,
            categoryTag: String = "YouTube",
            maxItems: Int = 10
        ): List<TizenTubeVideoItem> {
            val out = ArrayList<TizenTubeVideoItem>(maxItems)
            val seen = HashSet<String>()
            var pos = 0
            while (pos < xml.length && out.size < maxItems) {
                val start = xml.indexOf("<entry>", pos)
                if (start < 0) break
                val end = xml.indexOf("</entry>", start)
                if (end < 0) break
                val block = xml.substring(start, end + 8)
                pos = end + 8

                val vid = tagValue(block, "yt:videoId")
                val title = tagValue(block, "title")
                val author = tagValue(block, "name").ifBlank { categoryTag }
                if (isValidVideoId(vid) && title.isNotBlank() && seen.add(vid)) {
                    out += TizenTubeVideoItem(
                        videoId = vid,
                        title = title,
                        channelName = author,
                        durationText = "",
                        categoryTag = categoryTag
                    )
                }
            }
            return out
        }

        private fun tagValue(block: String, tag: String): String {
            val open = "<$tag>"
            val close = "</$tag>"
            val s = block.indexOf(open)
            if (s < 0) return ""
            val e = block.indexOf(close, s + open.length)
            if (e < 0) return ""
            return block.substring(s + open.length, e)
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&")
                .trim()
        }
    }
}
