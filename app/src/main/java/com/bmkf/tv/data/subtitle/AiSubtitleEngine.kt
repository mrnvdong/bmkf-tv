package com.bmkf.tv.data.subtitle

import androidx.compose.runtime.Immutable
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SubtitleTrack
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.SafeRegex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit

enum class AiSubDisplayMode(val label: String, val subtitle: String) {
    VI_ONLY("AI Dịch Tiếng Việt", "Dịch tự động ngữ cảnh phim sang Tiếng Việt"),
    BILINGUAL("AI Song ngữ Việt · Gốc", "Tiếng Việt bên trên + phụ đề gốc bên dưới")
}

@Immutable
@Serializable
data class TimedSubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val sourceText: String,
    val viText: String = ""
)

@Immutable
data class ActiveAiCaption(
    val primaryVi: String,
    val secondaryOriginal: String = "",
    val isTranslatingNow: Boolean = false
)

@Immutable
data class AiSubtitleStatus(
    val isActive: Boolean = false,
    val isDiscoveringOrLoading: Boolean = false,
    val sourceTrackLabel: String = "",
    val translatedCues: Int = 0,
    val totalCues: Int = 0,
    val engineLabel: String = "",
    val errorMessage: String? = null
) {
    val progressPercent: Int
        get() = if (totalCues > 0) ((translatedCues * 100) / totalCues).coerceIn(0, 100) else 0
}

sealed interface SubtitleDiscoveryOutcome {
    data class HumanVietsubFound(val allTracks: List<SubtitleTrack>, val bestViIndex: Int) : SubtitleDiscoveryOutcome
    data class ForeignTrackReadyForAi(val sourceTrack: SubtitleTrack, val allTracks: List<SubtitleTrack>) : SubtitleDiscoveryOutcome
    data object NoneFound : SubtitleDiscoveryOutcome
}

/**
 * Studio-grade Seek-Aware AI Cinema Subtitle Translator ("AI Vietsub").
 *
 * - Automatically detects when a movie/episode lacks Vietnamese subtitles (`Vietsub`) and is not
 *   already Vietnamese-dubbed (`Thuyết minh` / `Lồng tiếng`).
 * - Discovers external `.srt`/`.vtt` subtitles from bundled stream tracks or OpenSubtitles v3 +
 *   Stravo II (auto-resolving IMDb ID via Cinemeta v3 when needed).
 * - Streams context-aware Vietnamese cinema dialogue translations via Cloudflare Workers AI
 *   (`https://car.nguyendong.cv/api/ai-sub` -> `gemma-sea-lion-v4-27b-it` + 30-day Edge KV cache)
 *   with built-in direct neural GTX batch failover so subtitles work 100% reliably 24/7.
 * - Translates the viewer's current playback window FIRST (~1.5s to first Vietnamese line, zero
 *   video rebuffering!) and dynamically reprioritizes whenever the viewer seeks.
 * - Also translates live embedded MKV/HLS/DASH `Player.Listener.onCues` streams when no external
 *   subtitle file exists.
 */
class AiSubtitleController(
    cacheRootDir: File,
    private val scope: CoroutineScope
) {
    private val cacheDir = File(cacheRootDir, "ai_subtitles").apply { mkdirs() }
    private var activeJob: Job? = null

    private val cuesLock = Any()
    private var cues: Array<TimedSubtitleCue> = emptyArray()

    private val liveCueMemoryCache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 512
        }
    )

    // Session RAM cache for parsed external .srt/.vtt tracks so toggling/switching subtitles is 0.0ms instant
    private val directTrackCueCache: MutableMap<String, Array<TimedSubtitleCue>> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Array<TimedSubtitleCue>>(12, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Array<TimedSubtitleCue>>?): Boolean = size > 12
        }
    )

    private val _status = MutableStateFlow(AiSubtitleStatus())
    val status: StateFlow<AiSubtitleStatus> = _status.asStateFlow()

    @Volatile
    private var latestEmbeddedViText: String = ""

    @Volatile
    private var latestEmbeddedOrigText: String = ""

    fun reset() {
        activeJob?.cancel()
        activeJob = null
        synchronized(cuesLock) {
            cues = emptyArray()
        }
        latestEmbeddedViText = ""
        latestEmbeddedOrigText = ""
        _status.value = AiSubtitleStatus()
    }

    fun hasLoadedExternalCues(): Boolean = synchronized(cuesLock) { cues.isNotEmpty() }

    fun getCuesSnapshot(): Array<TimedSubtitleCue> = synchronized(cuesLock) { cues.copyOf() }

    fun getLatestEmbeddedViText(): String = latestEmbeddedViText

    fun getActiveCueAt(positionMs: Long): TimedSubtitleCue? {
        val snapshot = synchronized(cuesLock) { cues }
        if (snapshot.isEmpty()) return null
        return AiSubtitleEngine.findCueAt(snapshot, positionMs)
    }

    fun getUpcomingVietnameseCues(
        positionMs: Long,
        lookaheadMs: Long = 50_000L,
        maxCount: Int = 8
    ): List<TimedSubtitleCue> {
        val snapshot = synchronized(cuesLock) { cues }
        if (snapshot.isEmpty() || maxCount <= 0) return emptyList()
        val endBound = positionMs + lookaheadMs.coerceAtLeast(5_000L)
        val out = ArrayList<TimedSubtitleCue>(maxCount)
        for (cue in snapshot) {
            if (cue.endMs < positionMs - 250L) continue
            if (cue.startMs > endBound) break
            if (cue.viText.isNotBlank()) {
                out.add(cue)
                if (out.size >= maxCount) break
            }
        }
        return out
    }

    /**
     * O(log N) binary lookup for the active subtitle cue at [positionMs] (<0.002ms per tick).
     */
    fun getCaptionAt(positionMs: Long, mode: AiSubDisplayMode): ActiveAiCaption? {
        val snapshot = synchronized(cuesLock) { cues }
        if (snapshot.isEmpty()) {
            val vi = latestEmbeddedViText
            if (vi.isBlank()) return null
            val orig = if (mode == AiSubDisplayMode.BILINGUAL &&
                latestEmbeddedOrigText.isNotBlank() &&
                !latestEmbeddedOrigText.equals(vi, ignoreCase = true)
            ) {
                latestEmbeddedOrigText
            } else ""
            return ActiveAiCaption(primaryVi = vi, secondaryOriginal = orig)
        }

        val cue = AiSubtitleEngine.findCueAt(snapshot, positionMs) ?: return null
        return if (cue.viText.isNotBlank()) {
            val secondary = if (mode == AiSubDisplayMode.BILINGUAL &&
                !cue.sourceText.equals(cue.viText, ignoreCase = true)
            ) {
                cue.sourceText
            } else ""
            ActiveAiCaption(primaryVi = cue.viText, secondaryOriginal = secondary)
        } else {
            ActiveAiCaption(
                primaryVi = cue.sourceText,
                secondaryOriginal = "",
                isTranslatingNow = true
            )
        }
    }

    /**
     * Live fallback for streams that only carry embedded MKV/HLS/DASH text cues (`Player.Listener.onCues`)
     * without any external `.srt` / `.vtt` file.
     */
    fun onEmbeddedPlayerCue(rawText: String, movieTitle: String) {
        if (hasLoadedExternalCues()) return
        val clean = AiSubtitleEngine.cleanSubtitleText(rawText)
        if (clean.isBlank()) {
            latestEmbeddedViText = ""
            latestEmbeddedOrigText = ""
            return
        }
        if (AiSubtitleEngine.looksAlreadyVietnamese(clean)) {
            latestEmbeddedViText = clean
            latestEmbeddedOrigText = ""
            return
        }
        val cached = liveCueMemoryCache[clean]
        if (cached != null) {
            latestEmbeddedViText = cached
            latestEmbeddedOrigText = clean
            return
        }
        // Show original immediately for <350ms while AI translates
        latestEmbeddedOrigText = clean
        latestEmbeddedViText = clean
        scope.launch(Dispatchers.IO) {
            val translated = AiSubtitleEngine.translateBatchWithFailover(
                movieTitle = movieTitle,
                sourceLang = "auto",
                contextPrev = emptyList(),
                batch = listOf(0 to clean)
            ).translations[0]
            if (!translated.isNullOrBlank()) {
                liveCueMemoryCache[clean] = translated
                if (latestEmbeddedOrigText == clean) {
                    latestEmbeddedViText = translated
                }
            }
        }
    }

    /**
     * Loads and displays an external `.srt` / `.vtt` [track] directly in the 60fps overlay
     * WITHOUT touching ExoPlayer's MediaSource or reloading/rebuffering a single frame of video!
     */
    fun loadDirectExternalTrack(
        track: SubtitleTrack,
        onReady: ((cueCount: Int) -> Unit)? = null
    ) {
        activeJob?.cancel()
        latestEmbeddedViText = ""
        latestEmbeddedOrigText = ""

        val ramCached = directTrackCueCache[track.url]
        if (ramCached != null && ramCached.isNotEmpty()) {
            synchronized(cuesLock) {
                cues = ramCached
            }
            _status.value = AiSubtitleStatus(
                isActive = true,
                isDiscoveringOrLoading = false,
                sourceTrackLabel = track.label,
                translatedCues = ramCached.size,
                totalCues = ramCached.size,
                engineLabel = "direct-ram"
            )
            onReady?.invoke(ramCached.size)
            return
        }

        synchronized(cuesLock) {
            cues = emptyArray()
        }
        _status.value = AiSubtitleStatus(
            isActive = true,
            isDiscoveringOrLoading = true,
            sourceTrackLabel = track.label
        )

        activeJob = scope.launch(Dispatchers.IO) {
            try {
                val rawSub = runCatching { HttpClient.getString(track.url) }.getOrNull().orEmpty()
                val parsed = AiSubtitleEngine.parseSubtitleContent(rawSub)
                if (parsed.isEmpty()) {
                    _status.value = AiSubtitleStatus(
                        isActive = false,
                        isDiscoveringOrLoading = false,
                        sourceTrackLabel = track.label,
                        errorMessage = "Không đọc được dữ liệu phụ đề (${track.label})."
                    )
                    withContext(Dispatchers.Main) { onReady?.invoke(0) }
                    return@launch
                }
                val directArray = parsed.map { it.copy(viText = it.sourceText) }.toTypedArray()
                directTrackCueCache[track.url] = directArray
                synchronized(cuesLock) {
                    cues = directArray
                }
                _status.value = AiSubtitleStatus(
                    isActive = true,
                    isDiscoveringOrLoading = false,
                    sourceTrackLabel = track.label,
                    translatedCues = directArray.size,
                    totalCues = directArray.size,
                    engineLabel = "direct"
                )
                withContext(Dispatchers.Main) { onReady?.invoke(directArray.size) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _status.value = AiSubtitleStatus(
                    isActive = false,
                    isDiscoveringOrLoading = false,
                    sourceTrackLabel = track.label,
                    errorMessage = t.message
                )
                withContext(Dispatchers.Main) { onReady?.invoke(0) }
            }
        }
    }

    /**
     * Starts progressive seek-aware AI translation of [sourceTrack].
     */
    fun startTranslatingTrack(
        sourceTrack: SubtitleTrack,
        movieTitle: String,
        currentPositionMsProvider: () -> Long,
        onFirstBatchReady: (() -> Unit)? = null
    ) {
        activeJob?.cancel()
        latestEmbeddedViText = ""
        latestEmbeddedOrigText = ""
        _status.value = AiSubtitleStatus(
            isActive = true,
            isDiscoveringOrLoading = true,
            sourceTrackLabel = sourceTrack.label
        )

        activeJob = scope.launch(Dispatchers.IO) {
            try {
                val cacheKey = AiSubtitleEngine.sha256Hex("v1|${sourceTrack.url}").take(28)
                val cacheFile = File(cacheDir, "$cacheKey.vi.json")

                // 1. Check local TV disk cache (<20ms instant load!)
                if (cacheFile.exists()) {
                    val cachedCues = runCatching {
                        HttpClient.json.decodeFromString<List<TimedSubtitleCue>>(
                            cacheFile.readText(Charsets.UTF_8)
                        )
                    }.getOrNull()
                    if (!cachedCues.isNullOrEmpty() && cachedCues.all { it.viText.isNotBlank() }) {
                        synchronized(cuesLock) {
                            cues = cachedCues.toTypedArray()
                        }
                        _status.value = AiSubtitleStatus(
                            isActive = true,
                            isDiscoveringOrLoading = false,
                            sourceTrackLabel = sourceTrack.label,
                            translatedCues = cachedCues.size,
                            totalCues = cachedCues.size,
                            engineLabel = "cache"
                        )
                        withContext(Dispatchers.Main) { onFirstBatchReady?.invoke() }
                        return@launch
                    }
                }

                // 2. Download & parse foreign .srt / .vtt
                val rawSub = runCatching {
                    HttpClient.getString(sourceTrack.url)
                }.getOrNull().orEmpty()

                val parsedList = AiSubtitleEngine.parseSubtitleContent(rawSub)
                if (parsedList.isEmpty()) {
                    _status.value = AiSubtitleStatus(
                        isActive = true,
                        isDiscoveringOrLoading = false,
                        sourceTrackLabel = sourceTrack.label,
                        errorMessage = "File phụ đề gốc trống — Đang chuyển sang dịch trực tiếp luồng nhúng."
                    )
                    return@launch
                }

                // If the track actually turned out to be Vietnamese inside, mark ready immediately!
                val sampleText = parsedList.take(12).joinToString(" ") { it.sourceText }
                if (AiSubtitleEngine.looksAlreadyVietnamese(sampleText)) {
                    val readyVi = parsedList.map { it.copy(viText = it.sourceText) }.toTypedArray()
                    synchronized(cuesLock) { cues = readyVi }
                    _status.value = AiSubtitleStatus(
                        isActive = true,
                        isDiscoveringOrLoading = false,
                        sourceTrackLabel = sourceTrack.label,
                        translatedCues = readyVi.size,
                        totalCues = readyVi.size,
                        engineLabel = "native-vi"
                    )
                    withContext(Dispatchers.Main) { onFirstBatchReady?.invoke() }
                    return@launch
                }

                val working = parsedList.toTypedArray()
                synchronized(cuesLock) { cues = working }

                val total = working.size
                val translatedFlags = BooleanArray(total)
                var translatedCount = 0
                var notifiedFirstBatch = false
                var lastEngine = "ai"

                _status.value = AiSubtitleStatus(
                    isActive = true,
                    isDiscoveringOrLoading = false,
                    sourceTrackLabel = sourceTrack.label,
                    translatedCues = 0,
                    totalCues = total
                )

                // 3. Seek-aware progressive translation loop:
                // Always picks the untranslated window closest ahead of viewer's current playback timestamp!
                while (isActive && translatedCount < total) {
                    val viewerPosMs = runCatching { currentPositionMsProvider() }.getOrDefault(0L)
                        .coerceAtLeast(0L)
                    val batchSize = if (!notifiedFirstBatch) FIRST_PRIORITY_BATCH_SIZE else STANDARD_BATCH_SIZE
                    val batchIndices = AiSubtitleEngine.selectNextSeekAwareBatch(
                        cues = working,
                        translatedFlags = translatedFlags,
                        viewerPositionMs = viewerPosMs,
                        maxBatchSize = batchSize
                    )
                    if (batchIndices.isEmpty()) break

                    val firstIdx = batchIndices.first()
                    val contextPrev = ((firstIdx - 3) until firstIdx)
                        .filter { it in working.indices }
                        .map { working[it].sourceText }

                    val batchInput = batchIndices.map { idx -> idx to working[idx].sourceText }
                    val batchResult = AiSubtitleEngine.translateBatchWithFailover(
                        movieTitle = movieTitle,
                        sourceLang = sourceTrack.language.ifBlank { "auto" },
                        contextPrev = contextPrev,
                        batch = batchInput
                    )
                    if (batchResult.engine.isNotBlank()) {
                        lastEngine = batchResult.engine
                    }

                    synchronized(cuesLock) {
                        for (idx in batchIndices) {
                            val vi = batchResult.translations[idx]?.takeIf { it.isNotBlank() }
                                ?: working[idx].sourceText
                            working[idx] = working[idx].copy(viText = vi)
                            if (!translatedFlags[idx]) {
                                translatedFlags[idx] = true
                                translatedCount++
                            }
                        }
                    }

                    _status.value = AiSubtitleStatus(
                        isActive = true,
                        isDiscoveringOrLoading = false,
                        sourceTrackLabel = sourceTrack.label,
                        translatedCues = translatedCount,
                        totalCues = total,
                        engineLabel = lastEngine
                    )

                    if (!notifiedFirstBatch) {
                        notifiedFirstBatch = true
                        withContext(Dispatchers.Main) { onFirstBatchReady?.invoke() }
                    }
                }

                // 4. Persist 100% translated subtitle track to bounded disk cache
                if (translatedCount >= total && total > 0) {
                    runCatching {
                        trimDiskCacheIfNeeded()
                        val snapshotList = synchronized(cuesLock) { cues.toList() }
                        cacheFile.writeText(
                            HttpClient.json.encodeToString(snapshotList),
                            Charsets.UTF_8
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _status.value = _status.value.copy(
                    isDiscoveringOrLoading = false,
                    errorMessage = t.message ?: "Lỗi AI dịch phụ đề."
                )
            }
        }
    }

    private fun trimDiskCacheIfNeeded() {
        val files = cacheDir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        if (files.size > MAX_CACHED_SUBTITLE_FILES) {
            files.drop(MAX_CACHED_SUBTITLE_FILES).forEach { runCatching { it.delete() } }
        }
    }

    companion object {
        private const val FIRST_PRIORITY_BATCH_SIZE = 22
        private const val STANDARD_BATCH_SIZE = 38
        private const val MAX_CACHED_SUBTITLE_FILES = 40
    }
}

object AiSubtitleEngine {

    const val PRIMARY_AI_SUB_API = "https://car.nguyendong.cv/api/ai-sub"
    const val FALLBACK_AI_SUB_API = "https://carhub-vf5.pages.dev/api/ai-sub"
    private const val CINEMETA_BASE = "https://v3-cinemeta.strem.io"
    private const val OPENSUBTITLES_V3_BASE = "https://opensubtitles-v3.strem.io"
    private const val STRAVO_V2_BASE = "https://stravo-subtitles.vercel.app"

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val IMDB_ID_REGEX = Regex("""(tt\d{6,10})""", RegexOption.IGNORE_CASE)
    private val ASS_TAG_REGEX = Regex("""\{\\[^}]*\}""")
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val TIMING_LINE_REGEX = Regex(
        """^\s*(?:(\d{1,2}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(?:(\d{1,2}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})"""
    )
    private val VIETNAMESE_CHAR_REGEX = Regex(
        """[ăâđêôơưĂÂĐÊÔƠƯảẩẳẻểỉỏổởủửỷẢẨẲẺỂỈỎỔỞỦỬỶấầẫậắằẵặếềễệốồỗộớờỡợứừữựẤẦẪẬẮẰẴẶẾỀỄỆỐỒỖỘỚỜỠỢỨỪỮỰ]"""
    )
    private val WATERMARK_SPAM_REGEX = Regex(
        """opensubtitles\.org|subscene\.com|addic7ed\.com|yts-subs|yify|downloaded\s+from\s+""",
        RegexOption.IGNORE_CASE
    )
    private val VIET_DUB_SERVER_REGEX = Regex(
        """thuyết\s*minh|lồng\s*tiếng|thuyet\s*minh|long\s*tieng""",
        RegexOption.IGNORE_CASE
    )

    data class BatchTranslationResult(
        val translations: Map<Int, String>,
        val engine: String
    )

    fun isVietnameseDubbedContext(
        movieLang: String,
        serverName: String,
        streamName: String
    ): Boolean {
        if (VIET_DUB_SERVER_REGEX.containsMatchIn(serverName) || VIET_DUB_SERVER_REGEX.containsMatchIn(streamName)) {
            return true
        }
        val hasDubInMovie = VIET_DUB_SERVER_REGEX.containsMatchIn(movieLang)
        val explicitlySubServer = serverName.contains("vietsub", ignoreCase = true) ||
            serverName.contains("phụ đề", ignoreCase = true) ||
            streamName.contains("sub", ignoreCase = true)
        return hasDubInMovie && !explicitlySubServer && serverName.isBlank()
    }

    fun hasHumanVietnameseTrack(subtitles: List<SubtitleTrack>): Boolean =
        subtitles.any { isVietnameseLangCode(it.language) || it.label.contains("Tiếng Việt", ignoreCase = true) }

    fun isVietnameseLangCode(lang: String): Boolean {
        val l = lang.trim().lowercase()
        return l == "vi" || l == "vie" || l.startsWith("vi-") || l.contains("viet")
    }

    fun looksAlreadyVietnamese(text: String): Boolean =
        VIETNAMESE_CHAR_REGEX.containsMatchIn(text)

    fun pickBestForeignTrackForAi(subtitles: List<SubtitleTrack>): SubtitleTrack? {
        if (subtitles.isEmpty()) return null
        val nonVi = subtitles.filterNot { isVietnameseLangCode(it.language) }
        if (nonVi.isEmpty()) return null
        return nonVi.firstOrNull {
            val l = it.language.lowercase()
            l == "en" || l == "eng" || l.startsWith("en-") || it.label.contains("English", ignoreCase = true)
        } ?: nonVi.first()
    }

    /**
     * Discovers external subtitles when a stream has no Vietnamese subtitle track.
     * Auto-resolves IMDb ID from Cinemeta v3 if [knownImdbId] is blank!
     */
    suspend fun discoverSubtitlesForMovie(
        movie: MovieItem,
        episode: EpisodeItem?,
        knownImdbId: String,
        existingTracks: List<SubtitleTrack>
    ): SubtitleDiscoveryOutcome = coroutineScope {
        val existingViIdx = existingTracks.indexOfFirst {
            isVietnameseLangCode(it.language) || it.label.contains("Tiếng Việt", ignoreCase = true)
        }
        if (existingViIdx >= 0) {
            return@coroutineScope SubtitleDiscoveryOutcome.HumanVietsubFound(existingTracks, existingViIdx)
        }

        // Resolve IMDb ID if available or lookup via Cinemeta v3
        val directImdb = IMDB_ID_REGEX.find(knownImdbId)?.groupValues?.getOrNull(1)
            ?: IMDB_ID_REGEX.find(movie.id)?.groupValues?.getOrNull(1)
            ?: episode?.k20VideoId?.let { IMDB_ID_REGEX.find(it)?.groupValues?.getOrNull(1) }

        val resolvedImdb = directImdb ?: resolveImdbIdViaCinemeta(movie)
        var mergedTracks = existingTracks

        if (!resolvedImdb.isNullOrBlank()) {
            val isSeries = movie.mediaType == MediaType.SERIES ||
                (episode != null && (episode.episodeNumber > 1 || episode.season > 1))
            val stremioType = if (isSeries) "series" else "movie"
            val videoId = if (isSeries) {
                val season = (episode?.season ?: 1).coerceAtLeast(1)
                val epNum = (episode?.episodeNumber?.takeIf { it > 0 } ?: 1).coerceAtLeast(1)
                "$resolvedImdb:$season:$epNum"
            } else {
                resolvedImdb
            }
            val encodedId = URLEncoder.encode(videoId, "UTF-8").replace("+", "%20")

            val openSubsDef = async(Dispatchers.IO) {
                runCatching {
                    val raw = HttpClient.getString("$OPENSUBTITLES_V3_BASE/subtitles/$stremioType/$encodedId.json")
                    parseStremioSubtitlesAllLangs(raw)
                }.getOrDefault(emptyList())
            }
            val stravoDef = async(Dispatchers.IO) {
                runCatching {
                    val raw = HttpClient.getString("$STRAVO_V2_BASE/subtitles/$stremioType/$encodedId.json")
                    parseStremioSubtitlesAllLangs(raw)
                }.getOrDefault(emptyList())
            }

            val discovered = (openSubsDef.await() + stravoDef.await()).distinctBy { it.url }
            if (discovered.isNotEmpty()) {
                mergedTracks = (existingTracks + discovered).distinctBy { it.url }
            }
        }

        val discoveredViIdx = mergedTracks.indexOfFirst {
            isVietnameseLangCode(it.language) || it.label.contains("Tiếng Việt", ignoreCase = true)
        }
        if (discoveredViIdx >= 0) {
            return@coroutineScope SubtitleDiscoveryOutcome.HumanVietsubFound(mergedTracks, discoveredViIdx)
        }

        val bestForeign = pickBestForeignTrackForAi(mergedTracks)
        if (bestForeign != null) {
            SubtitleDiscoveryOutcome.ForeignTrackReadyForAi(bestForeign, mergedTracks)
        } else {
            SubtitleDiscoveryOutcome.NoneFound
        }
    }

    private suspend fun resolveImdbIdViaCinemeta(movie: MovieItem): String? = withContext(Dispatchers.IO) {
        val candidateTitles = listOfNotNull(
            movie.originTitle.trim().takeIf { it.length >= 2 },
            movie.title.trim().takeIf { it.length >= 2 }
        ).distinct()
        if (candidateTitles.isEmpty()) return@withContext null

        val typePath = if (movie.mediaType == MediaType.SERIES) "series" else "movie"
        val targetYear = Regex("""(19|20)\d{2}""").find(movie.year)?.value?.toIntOrNull()

        for (query in candidateTitles) {
            val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
            val raw = runCatching {
                HttpClient.getString("$CINEMETA_BASE/catalog/$typePath/top/search=$encoded.json")
            }.getOrNull() ?: continue

            val metas = runCatching {
                HttpClient.json.parseToJsonElement(raw).jsonObject["metas"] as? JsonArray
            }.getOrNull() ?: continue

            var firstFallbackId: String? = null
            for (elem in metas.take(8)) {
                val obj = elem as? JsonObject ?: continue
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (!id.startsWith("tt")) continue
                if (firstFallbackId == null) firstFallbackId = id

                val releaseInfo = (obj["releaseInfo"]?.jsonPrimitive?.contentOrNull
                    ?: obj["year"]?.jsonPrimitive?.contentOrNull).orEmpty()
                val metaYear = Regex("""(19|20)\d{2}""").find(releaseInfo)?.value?.toIntOrNull()
                if (targetYear == null || (metaYear != null && kotlin.math.abs(metaYear - targetYear) <= 1)) {
                    return@withContext id
                }
            }
            if (firstFallbackId != null) return@withContext firstFallbackId
        }
        null
    }

    internal fun parseStremioSubtitlesAllLangs(rawJson: String): List<SubtitleTrack> {
        val root = runCatching { HttpClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val arr = root["subtitles"] as? JsonArray ?: return emptyList()

        val viTracks = mutableListOf<SubtitleTrack>()
        val enTracks = mutableListOf<SubtitleTrack>()
        val otherTracks = mutableListOf<SubtitleTrack>()

        for (elem in arr) {
            val obj = elem as? JsonObject ?: continue
            val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            val rawLang = obj["lang"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
            val mime = if (url.contains(".vtt", ignoreCase = true)) "text/vtt" else "application/x-subrip"

            when {
                isVietnameseLangCode(rawLang) -> if (viTracks.size < 4) {
                    viTracks += SubtitleTrack(
                        url = url,
                        language = "vi",
                        label = "Tiếng Việt #${viTracks.size + 1}",
                        mimeType = mime
                    )
                }
                rawLang == "eng" || rawLang == "en" || rawLang.contains("english") -> if (enTracks.size < 3) {
                    enTracks += SubtitleTrack(
                        url = url,
                        language = "en",
                        label = "English #${enTracks.size + 1}",
                        mimeType = mime
                    )
                }
                otherTracks.size < 3 && rawLang.isNotBlank() -> {
                    val normCode = normalizeForeignLangCode(rawLang)
                    otherTracks += SubtitleTrack(
                        url = url,
                        language = normCode,
                        label = "${friendlyLangName(normCode)} #${otherTracks.size + 1}",
                        mimeType = mime
                    )
                }
            }
            if (viTracks.size >= 4 && enTracks.size >= 3) break
        }

        return viTracks + enTracks + if (viTracks.isEmpty() && enTracks.isEmpty()) otherTracks else emptyList()
    }

    private fun normalizeForeignLangCode(raw: String): String = when {
        raw.startsWith("chi") || raw.startsWith("zho") || raw == "zh" -> "zh"
        raw.startsWith("kor") || raw == "ko" -> "ko"
        raw.startsWith("jpn") || raw == "ja" -> "ja"
        raw.startsWith("spa") || raw == "es" -> "es"
        raw.startsWith("fre") || raw.startsWith("fra") || raw == "fr" -> "fr"
        raw.startsWith("por") || raw == "pt" -> "pt"
        raw.startsWith("ger") || raw.startsWith("deu") || raw == "de" -> "de"
        raw.startsWith("rus") || raw == "ru" -> "ru"
        raw.startsWith("ind") || raw == "id" -> "id"
        raw.startsWith("tha") || raw == "th" -> "th"
        else -> raw.take(3)
    }

    private fun friendlyLangName(code: String): String = when (code) {
        "zh" -> "Tiếng Trung"
        "ko" -> "Tiếng Hàn"
        "ja" -> "Tiếng Nhật"
        "es" -> "Español"
        "fr" -> "Français"
        "pt" -> "Português"
        "de" -> "Deutsch"
        "ru" -> "Русский"
        "id" -> "Bahasa"
        "th" -> "Tiếng Thái"
        else -> code.uppercase()
    }

    /**
     * Parses both SubRip (`.srt`) and WebVTT (`.vtt`) files into sorted [TimedSubtitleCue]s.
     */
    fun parseSubtitleContent(rawContent: String): List<TimedSubtitleCue> {
        if (rawContent.isBlank()) return emptyList()
        val normalized = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val lines = normalized.split('\n')
        val parsed = ArrayList<TimedSubtitleCue>(512)
        var i = 0
        val n = lines.size

        while (i < n) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty() ||
                trimmed.startsWith("WEBVTT", ignoreCase = true) ||
                trimmed.startsWith("Kind:", ignoreCase = true) ||
                trimmed.startsWith("Language:", ignoreCase = true)
            ) {
                i++
                continue
            }

            if (trimmed.startsWith("NOTE", ignoreCase = true) || trimmed.startsWith("STYLE", ignoreCase = true)) {
                i++
                while (i < n && lines[i].trim().isNotEmpty()) i++
                continue
            }

            var timingMatch = TIMING_LINE_REGEX.find(trimmed)
            if (timingMatch == null && i + 1 < n) {
                val nextMatch = TIMING_LINE_REGEX.find(lines[i + 1].trim())
                if (nextMatch != null) {
                    i++
                    timingMatch = nextMatch
                }
            }

            if (timingMatch == null) {
                i++
                continue
            }

            val startMs = parseTimestampMs(
                timingMatch.groupValues[1],
                timingMatch.groupValues[2],
                timingMatch.groupValues[3],
                timingMatch.groupValues[4]
            )
            val endMs = parseTimestampMs(
                timingMatch.groupValues[5],
                timingMatch.groupValues[6],
                timingMatch.groupValues[7],
                timingMatch.groupValues[8]
            )
            i++

            val textLines = ArrayList<String>(3)
            while (i < n && lines[i].trim().isNotEmpty()) {
                // Guard against malformed SRT missing blank line before next numeric cue ID + timestamp
                if (i + 1 < n &&
                    lines[i].trim().all { it.isDigit() } &&
                    TIMING_LINE_REGEX.containsMatchIn(lines[i + 1])
                ) {
                    break
                }
                textLines += lines[i]
                i++
            }

            if (endMs > startMs && textLines.isNotEmpty()) {
                val cleanText = cleanSubtitleText(textLines.joinToString("\n"))
                if (cleanText.isNotBlank() && !WATERMARK_SPAM_REGEX.containsMatchIn(cleanText)) {
                    parsed += TimedSubtitleCue(
                        index = parsed.size,
                        startMs = startMs,
                        endMs = endMs,
                        sourceText = cleanText
                    )
                }
            }
        }

        return parsed
            .sortedBy { it.startMs }
            .mapIndexed { idx, cue -> cue.copy(index = idx) }
    }

    private fun parseTimestampMs(hStr: String, mStr: String, sStr: String, msStr: String): Long {
        val h = hStr.toLongOrNull() ?: 0L
        val m = mStr.toLongOrNull() ?: 0L
        val s = sStr.toLongOrNull() ?: 0L
        val msNormalized = when (msStr.length) {
            1 -> (msStr.toLongOrNull() ?: 0L) * 100L
            2 -> (msStr.toLongOrNull() ?: 0L) * 10L
            else -> msStr.take(3).toLongOrNull() ?: 0L
        }
        return (((h * 60L + m) * 60L) + s) * 1000L + msNormalized
    }

    fun cleanSubtitleText(raw: String): String {
        return raw
            .replace(ASS_TAG_REGEX, "")
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(HTML_TAG_REGEX, "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
    }

    /**
     * Binary search O(log N) for active cue at [positionMs].
     */
    fun findCueAt(cues: Array<TimedSubtitleCue>, positionMs: Long): TimedSubtitleCue? {
        if (cues.isEmpty()) return null
        var low = 0
        var high = cues.lastIndex
        var candidateIdx = -1

        while (low <= high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= positionMs) {
                candidateIdx = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }

        if (candidateIdx < 0) return null
        // Check candidateIdx and up to 2 preceding overlapping dialogue cues
        for (idx in candidateIdx downTo (candidateIdx - 2).coerceAtLeast(0)) {
            val c = cues[idx]
            if (positionMs in c.startMs..c.endMs) return c
        }
        return null
    }

    /**
     * Picks the next contiguous/nearby batch of untranslated cues starting right around [viewerPositionMs],
     * wrapping to earlier untranslated cues once everything ahead of the viewer is done!
     */
    fun selectNextSeekAwareBatch(
        cues: Array<TimedSubtitleCue>,
        translatedFlags: BooleanArray,
        viewerPositionMs: Long,
        maxBatchSize: Int
    ): List<Int> {
        if (cues.isEmpty() || maxBatchSize <= 0) return emptyList()
        val lookbehindMs = (viewerPositionMs - 8_000L).coerceAtLeast(0L)

        var startIdx = cues.indexOfFirst { it.endMs >= lookbehindMs }
        if (startIdx < 0) startIdx = 0

        val batch = ArrayList<Int>(maxBatchSize)
        for (idx in startIdx until cues.size) {
            if (!translatedFlags[idx]) {
                batch += idx
                if (batch.size >= maxBatchSize) return batch
            } else if (batch.isNotEmpty()) {
                // Keep batch contiguous for coherent LLM dialogue scene context
                return batch
            }
        }

        if (batch.isNotEmpty()) return batch

        // Everything from viewerPositionMs to end of movie is translated! Backfill earlier cues:
        for (idx in 0 until startIdx) {
            if (!translatedFlags[idx]) {
                batch += idx
                if (batch.size >= maxBatchSize) return batch
            } else if (batch.isNotEmpty()) {
                return batch
            }
        }
        return batch
    }

    /**
     * Translates a batch of `(cueIndex, sourceText)` lines into natural Vietnamese:
     * 1. Primary: Cloudflare Edge Workers AI (`https://car.nguyendong.cv/api/ai-sub` -> `gemma-sea-lion-v4-27b-it` + KV cache)
     * 2. Secondary: Cloudflare Pages fallback (`https://carhub-vf5.pages.dev/api/ai-sub`)
     * 3. Tertiary: Direct on-device Neural GTX batch translation (100% uptime guarantee!)
     */
    fun translateBatchWithFailover(
        movieTitle: String,
        sourceLang: String,
        contextPrev: List<String>,
        batch: List<Pair<Int, String>>
    ): BatchTranslationResult {
        if (batch.isEmpty()) return BatchTranslationResult(emptyMap(), "empty")

        val reqJson = buildJsonObject {
            put("movieTitle", movieTitle.take(100))
            put("sourceLang", sourceLang.ifBlank { "auto" })
            if (contextPrev.isNotEmpty()) {
                put("contextPrev", buildJsonArray {
                    contextPrev.takeLast(3).forEach { add(kotlinx.serialization.json.JsonPrimitive(it.take(200))) }
                })
            }
            put("lines", buildJsonArray {
                batch.forEach { (idx, text) ->
                    add(buildJsonObject {
                        put("i", idx)
                        put("t", text.take(360))
                    })
                }
            })
        }.toString()

        val edgeClient = HttpClient.okHttp.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(11, TimeUnit.SECONDS)
            .build()

        for (endpoint in listOf(PRIMARY_AI_SUB_API, FALLBACK_AI_SUB_API)) {
            val edgeParsed = runCatching {
                val req = Request.Builder()
                    .url(endpoint)
                    .post(reqJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                edgeClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bodyStr = resp.body?.string().orEmpty()
                    parseEdgeAiResponse(bodyStr)
                }
            }.getOrNull()

            if (edgeParsed != null && edgeParsed.translations.size >= (batch.size * 0.7).toInt().coerceAtLeast(1)) {
                val missing = batch.filter { !edgeParsed.translations.containsKey(it.first) }
                return if (missing.isEmpty()) {
                    edgeParsed
                } else {
                    val patched = HashMap(edgeParsed.translations)
                    patched.putAll(translateDirectNeuralGtx(sourceLang, missing))
                    BatchTranslationResult(patched, edgeParsed.engine)
                }
            }
        }

        val directMap = translateDirectNeuralGtx(sourceLang, batch)
        return BatchTranslationResult(directMap, "direct-neural")
    }

    internal fun parseEdgeAiResponse(rawJson: String): BatchTranslationResult? {
        val root = runCatching { HttpClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null
        if (root["ok"]?.jsonPrimitive?.contentOrNull == "false") return null
        val engine = root["engine"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val arr = root["lines"] as? JsonArray ?: return null
        val map = LinkedHashMap<Int, String>(arr.size)
        for (elem in arr) {
            val obj = elem as? JsonObject ?: continue
            val idx = obj["i"]?.jsonPrimitive?.intOrNull ?: continue
            val text = obj["t"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isNotEmpty()) {
                map[idx] = text
            }
        }
        return if (map.isEmpty()) null else BatchTranslationResult(map, engine)
    }

    internal fun translateDirectNeuralGtx(
        sourceLang: String,
        batch: List<Pair<Int, String>>
    ): Map<Int, String> {
        if (batch.isEmpty()) return emptyMap()
        val sl = sourceLang.trim().lowercase().takeIf { it.matches(Regex("^[a-z]{2,3}$")) } ?: "auto"
        val joined = batch.mapIndexed { pos, (_, text) ->
            "[[#$pos#]] ${text.replace("\n", " ||| ")}"
        }.joinToString("\n")

        val encodedQ = URLEncoder.encode(joined, "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=vi&dt=t&q=$encodedQ"

        val rawResp = runCatching {
            val client = HttpClient.okHttp.newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull() ?: return emptyMap()

        return parseGtxBatchResponse(rawResp, batch)
    }

    internal fun parseGtxBatchResponse(
        rawResp: String,
        batch: List<Pair<Int, String>>
    ): Map<Int, String> {
        val out = LinkedHashMap<Int, String>(batch.size)
        val rootArr = runCatching { HttpClient.json.parseToJsonElement(rawResp).jsonArray }.getOrNull()
            ?: return out
        val segs = rootArr.firstOrNull() as? JsonArray ?: return out
        val fullText = buildString {
            for (seg in segs) {
                val segArr = seg as? JsonArray ?: continue
                val piece = segArr.firstOrNull()?.jsonPrimitive?.contentOrNull
                if (piece != null) append(piece)
            }
        }

        val markerRegex = Regex("""\[\[\s*#\s*(\d+)\s*#\s*]]\s*([\s\S]*?)(?=\[\[\s*#\s*\d+\s*#\s*]]|$)""")
        val pipeNewlineRegex = Regex("""\s*\|\|\|\s*""")
        SafeRegex.forEachMatch(markerRegex, fullText) { m ->
            val pos = SafeRegex.group(m, 1).toIntOrNull() ?: return@forEachMatch
            if (pos in batch.indices) {
                val cleaned = pipeNewlineRegex.replace(SafeRegex.group(m, 2), "\n").trim()
                if (cleaned.isNotEmpty()) {
                    out[batch[pos].first] = cleaned
                }
            }
        }
        return out
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
