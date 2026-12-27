package com.bmkf.tv.data.subtitle

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.bmkf.tv.data.model.AiDubbingDuckLevel
import com.bmkf.tv.data.model.AiDubbingMode
import com.bmkf.tv.data.model.DEFAULT_DUB_RELAY_URL
import com.bmkf.tv.data.network.HttpClient
import java.io.File
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class AiDubbingStatus(
    val mode: AiDubbingMode = AiDubbingMode.OFF,
    val engineLabel: String = "",
    val isSpeaking: Boolean = false,
    val relayOnline: Boolean = false,
    val prefetchedCount: Int = 0,
    val activeCueIndex: Int = -1
)

@Immutable
data class DubSegment(
    val key: String,
    val cueIndex: Int,
    val subIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val voice: String,
    val ratePct: Int
)

/**
 * Pure JVM-testable cinema dubbing heuristics, smart time-fit, dual-voice assignment,
 * stale-cue skip guard, and smooth audio ducking ramp math.
 * Zero Android dependencies & zero Kotlin `Regex.findAll()` calls (Android 9 safe).
 */
object AiDubbingEngine {
    private val HTML_OR_ASS_TAG_RE = Regex("<[^>]+>|\\{\\\\[^}]+\\}")
    private val SDH_BRACKET_RE = Regex("\\[[^\\]]{1,42}\\]|\\([^)]{1,42}\\)")
    private val EXPLICIT_MALE_TAG_RE = Regex("^\\s*\\[(?:M|NAM|MALE)\\]\\s*:?\\s*", RegexOption.IGNORE_CASE)
    private val EXPLICIT_FEMALE_TAG_RE = Regex("^\\s*\\[(?:F|NU|NỮ|FEMALE)\\]\\s*:?\\s*", RegexOption.IGNORE_CASE)
    private val URL_RE = Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE)
    private val MULTISPACE_RE = Regex("\\s+")
    private val LEADING_DASH_RE = Regex("^\\s*[-–—•]+\\s*")
    private val SPEAKABLE_CHAR_RE = Regex("[\\p{L}\\p{N}]")

    private val FEMALE_SELF_CLUES = listOf(
        "em yêu anh", "em nhớ anh", "em xin anh", "em không muốn", "chị bảo", "chị ấy không",
        "mẹ bảo", "mẹ yêu con", "mẹ xin", "cô bảo", "con gái của", "vợ anh", "em là vợ",
        "anh ơi", "chồng ơi", "cô ấy nói", "chị ơi"
    )
    private val MALE_SELF_CLUES = listOf(
        "anh yêu em", "anh nhớ em", "anh xin lỗi em", "anh sẽ bảo vệ", "anh là chồng",
        "bố bảo", "cha bảo", "ông bảo", "chú bảo", "thằng kia", "đại ca", "sếp ơi",
        "vợ ơi", "em yêu", "cô em", "anh trai", "tôi là đàn ông"
    )

    fun cleanTextForSpeech(raw: String): String {
        if (raw.isBlank()) return ""
        var s = HTML_OR_ASS_TAG_RE.replace(raw, " ")
        s = URL_RE.replace(s, " ")
        val withoutSdh = SDH_BRACKET_RE.replace(s, " ")
        s = if (SPEAKABLE_CHAR_RE.containsMatchIn(withoutSdh)) withoutSdh else s
        s = s.replace("\u200B", "").replace("\uFEFF", "")
        s = LEADING_DASH_RE.replace(s, "")
        s = MULTISPACE_RE.replace(s, " ").trim()
        if (!SPEAKABLE_CHAR_RE.containsMatchIn(s)) return ""
        return if (s.length > 320) s.substring(0, 320).substringBeforeLast(' ').ifBlank { s.substring(0, 320) } else s
    }

    /**
     * Fast deterministic 64-bit FNV-1a hex digest (zero JCA/MessageDigest allocation overhead)
     * so segment cache keys are content-addressed and NEVER collide across episodes or movies.
     */
    fun computeSegmentKey(text: String, voice: String, ratePct: Int): String {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325UL
        val prime = 0x100000001b3L
        val payload = "$voice|$ratePct|$text"
        for (i in payload.indices) {
            h = (h xor payload[i].code.toLong()) * prime
        }
        return "${voice}_${ratePct}_${java.lang.Long.toUnsignedString(h, 16)}"
    }

    /**
     * Computes target speaking speed adjustment (+0% .. +35% in 5% cache-friendly steps)
     * so Vietnamese narration completes cleanly inside the cue's time window without drifting.
     */
    fun computeSmartRatePct(text: String, windowMs: Long, playbackSpeed: Float = 1.0f): Int {
        val clean = cleanTextForSpeech(text)
        if (clean.isEmpty()) return 0
        val words = clean.split(' ').count { it.isNotEmpty() }
        // Vietnamese spoken cadence baseline: ~225ms/word + 220ms onset/tail breathing
        val estMs = words * 225.0 + 220.0
        val clampedSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
        val effectiveWindow = (windowMs.coerceAtLeast(700L) / clampedSpeed)
        val rawSpeed = (estMs / effectiveWindow).coerceIn(1.0, 1.38)
        val pct = (((rawSpeed - 1.0) * 100.0) / 5.0).roundToInt() * 5
        return pct.coerceIn(0, 35)
    }

    fun inferVoiceForLine(rawLine: String, fallbackVoice: String): String {
        if (EXPLICIT_MALE_TAG_RE.containsMatchIn(rawLine)) return "male"
        if (EXPLICIT_FEMALE_TAG_RE.containsMatchIn(rawLine)) return "female"
        val low = cleanTextForSpeech(rawLine).lowercase(Locale.ROOT)
        if (low.isEmpty()) return fallbackVoice
        val femaleHit = FEMALE_SELF_CLUES.any { low.contains(it) }
        val maleHit = MALE_SELF_CLUES.any { low.contains(it) }
        return when {
            femaleHit && !maleHit -> "female"
            maleHit && !femaleHit -> "male"
            else -> fallbackVoice
        }
    }

    fun splitAndAssignVoices(
        cue: TimedSubtitleCue,
        mode: AiDubbingMode,
        previousVoice: String = "male",
        playbackSpeed: Float = 1.0f
    ): List<DubSegment> {
        if (mode == AiDubbingMode.OFF) return emptyList()
        val rawText = cue.viText.ifBlank { return emptyList() }
        val durationMs = (cue.endMs - cue.startMs).coerceAtLeast(800L)

        // Two-speaker dash dialogue detection (e.g. "- Anh đi đâu?\n- Em đi chợ.")
        val rawLines = rawText.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val hasDialogueSplit = mode == AiDubbingMode.DUAL_AUTO &&
            rawLines.size >= 2 &&
            rawLines.count { LEADING_DASH_RE.containsMatchIn(it) } >= 1

        if (!hasDialogueSplit) {
            val cleaned = cleanTextForSpeech(
                EXPLICIT_FEMALE_TAG_RE.replace(EXPLICIT_MALE_TAG_RE.replace(rawText, ""), "")
            )
            if (cleaned.isEmpty()) return emptyList()
            val voice = when (mode) {
                AiDubbingMode.MALE -> "male"
                AiDubbingMode.FEMALE -> "female"
                AiDubbingMode.DUAL_AUTO -> inferVoiceForLine(rawText, previousVoice)
                AiDubbingMode.OFF -> "male"
            }
            val rate = computeSmartRatePct(cleaned, durationMs, playbackSpeed)
            return listOf(
                DubSegment(
                    key = computeSegmentKey(cleaned, voice, rate),
                    cueIndex = cue.index,
                    subIndex = 0,
                    startMs = cue.startMs,
                    endMs = cue.endMs,
                    text = cleaned,
                    voice = voice,
                    ratePct = rate
                )
            )
        }

        val cleanedLines = rawLines.mapNotNull { ln ->
            val stripped = cleanTextForSpeech(
                EXPLICIT_FEMALE_TAG_RE.replace(EXPLICIT_MALE_TAG_RE.replace(ln, ""), "")
            )
            if (stripped.isEmpty()) null else ln to stripped
        }
        if (cleanedLines.isEmpty()) return emptyList()

        val totalChars = cleanedLines.sumOf { it.second.length }.coerceAtLeast(1)
        val out = ArrayList<DubSegment>(cleanedLines.size)
        var cursorMs = cue.startMs
        var curVoice = previousVoice

        cleanedLines.forEachIndexed { idx, (origLn, spoken) ->
            val shareMs = ((durationMs * spoken.length.toDouble()) / totalChars).roundToInt().toLong().coerceAtLeast(500L)
            val segEnd = if (idx == cleanedLines.lastIndex) cue.endMs else (cursorMs + shareMs).coerceAtMost(cue.endMs)
            val inferred = inferVoiceForLine(origLn, if (idx == 0) curVoice else flipVoice(curVoice))
            val voice = if (idx > 0 && inferred == curVoice) flipVoice(curVoice) else inferred
            curVoice = voice
            val rate = computeSmartRatePct(spoken, (segEnd - cursorMs).coerceAtLeast(650L), playbackSpeed)
            out.add(
                DubSegment(
                    key = computeSegmentKey(spoken, voice, rate),
                    cueIndex = cue.index,
                    subIndex = idx,
                    startMs = cursorMs,
                    endMs = segEnd,
                    text = spoken,
                    voice = voice,
                    ratePct = rate
                )
            )
            cursorMs = segEnd
        }
        return out
    }

    fun flipVoice(voice: String): String = if (voice == "female") "male" else "female"

    fun shouldSkipStaleCue(startMs: Long, endMs: Long, currentPosMs: Long): Boolean {
        val lateBy = currentPosMs - startMs
        if (lateBy <= 1_650L) return false
        return currentPosMs >= endMs - 300L || lateBy > 3_200L
    }

    fun computeDuckTargetVolume(
        isSpeaking: Boolean,
        lastSpeechEndedMs: Long,
        nowMs: Long,
        duckFloor: Float,
        holdMs: Long = 450L
    ): Float {
        val floor = duckFloor.coerceIn(0.10f, 0.85f)
        if (isSpeaking) return floor
        if (lastSpeechEndedMs > 0L && (nowMs - lastSpeechEndedMs) in 0L..holdMs) return floor
        return 1.0f
    }

    fun stepVolumeRamp(currentVol: Float, targetVol: Float, dtMs: Long): Float {
        val clampedDt = dtMs.coerceIn(10L, 400L).toFloat()
        if (abs(currentVol - targetVol) < 0.01f) return targetVol
        return if (targetVol < currentVol) {
            // Fast 140ms duck-down so narrator voice cuts through cleanly
            val step = (clampedDt / 140f).coerceAtMost(1f)
            (currentVol - step).coerceAtLeast(targetVol)
        } else {
            // Smooth 360ms cinema swell-back so soundtrack feels natural
            val step = (clampedDt / 360f).coerceAtMost(1f)
            (currentVol + step).coerceAtMost(targetVol)
        }
    }
}

/**
 * Lightweight, Android 9 / 1.8 GB RAM-safe AI Movie Dubbing Controller.
 * - Uses 1 single audio-only MediaPlayer (NEVER opens a 2nd ExoPlayer or video decoder).
 * - Prefetches +45s ahead from Note 8 LAN Neural Dubbing Relay (192.168.1.33:8791) with 6 MB disk LRU cap.
 * - Seamlessly falls back to on-TV Android TextToSpeech (vi-VN) whenever outside Home LAN.
 */
class AiDubbingController(
    context: Context,
    cacheRootDir: File,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val audioCacheDir = File(cacheRootDir, "ai_dub_audio").apply { mkdirs() }
    private val dubHttpClient = HttpClient.okHttp.newBuilder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(9000, TimeUnit.MILLISECONDS)
        .writeTimeout(4000, TimeUnit.MILLISECONDS)
        .build()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val _status = MutableStateFlow(AiDubbingStatus())
    val status: StateFlow<AiDubbingStatus> = _status.asStateFlow()

    @Volatile
    private var mode: AiDubbingMode = AiDubbingMode.OFF

    @Volatile
    private var duckLevel: AiDubbingDuckLevel = AiDubbingDuckLevel.CINEMA

    @Volatile
    private var relayBaseUrl: String = DEFAULT_DUB_RELAY_URL

    @Volatile
    private var relayAvailable: Boolean = false

    @Volatile
    private var lastRelayProbeMs: Long = 0L

    @Volatile
    private var isSpeakingNow: Boolean = false

    @Volatile
    private var speechStartedEpochMs: Long = 0L

    @Volatile
    private var speechMaxDurationMs: Long = 10_000L

    @Volatile
    private var lastSpeechEndedEpochMs: Long = 0L

    @Volatile
    private var isPlaybackActive: Boolean = false

    @Volatile
    private var latestShiftedPosMs: Long = 0L

    @Volatile
    private var lastHandledCueIndex: Int = -1

    @Volatile
    private var lastHandledCueStartMs: Long = 0L

    private var currentDuckVolume: Float = 1.0f
    private var lastTickEpochMs: Long = 0L
    private var lastPlaybackPosMs: Long = -1L
    private var lastVoiceUsed: String = "male"
    private var lastSpokenKey: String = ""
    private var lastSpokenEmbeddedText: String = ""

    private val mediaPlayerLock = Any()
    private var mediaPlayer: MediaPlayer? = null
    private var androidTts: TextToSpeech? = null

    @Volatile
    private var androidTtsReady: Boolean = false

    private val cachedFiles: MutableMap<String, File> = Collections.synchronizedMap(
        object : LinkedHashMap<String, File>(24, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, File>?): Boolean {
                val remove = size > 24
                if (remove) {
                    runCatching { eldest?.value?.delete() }
                }
                return remove
            }
        }
    )

    private val inflightKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private var prefetchJob: Job? = null
    private var probeJob: Job? = null
    private var lastPrefetchEpochMs: Long = 0L
    private val pendingSubQueue = ArrayDeque<DubSegment>()

    fun configure(
        nextMode: AiDubbingMode,
        nextDuckLevel: AiDubbingDuckLevel = duckLevel,
        nextRelayUrl: String = relayBaseUrl,
        onRestoreVolume: (() -> Unit)? = null
    ) {
        val cleanedUrl = nextRelayUrl.trim().trimEnd('/').ifBlank { DEFAULT_DUB_RELAY_URL }
        val urlChanged = cleanedUrl != relayBaseUrl
        relayBaseUrl = cleanedUrl
        duckLevel = nextDuckLevel

        if (nextMode == AiDubbingMode.OFF) {
            mode = AiDubbingMode.OFF
            stopActiveSpeech(clearQueue = true)
            prefetchJob?.cancel()
            currentDuckVolume = 1.0f
            onRestoreVolume?.invoke()
            _status.value = AiDubbingStatus(mode = AiDubbingMode.OFF)
            return
        }

        val modeChanged = nextMode != mode
        mode = nextMode
        if (modeChanged) {
            stopActiveSpeech(clearQueue = true)
            lastHandledCueIndex = -1
            lastSpokenKey = ""
            lastSpokenEmbeddedText = ""
        }
        ensureAndroidTtsInitialized()
        if (urlChanged || System.currentTimeMillis() - lastRelayProbeMs > 45_000L) {
            probeRelayHealthAsync()
        }
        publishStatus()
    }

    private fun ensureAndroidTtsInitialized() {
        if (androidTts != null) return
        runCatching {
            androidTts = TextToSpeech(appContext) { initStatus ->
                if (initStatus == TextToSpeech.SUCCESS) {
                    val tts = androidTts ?: return@TextToSpeech
                    val viLocale = Locale("vi", "VN")
                    val res = tts.setLanguage(viLocale)
                    androidTtsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            isSpeakingNow = true
                            publishStatus()
                        }

                        override fun onDone(utteranceId: String?) {
                            isSpeakingNow = false
                            lastSpeechEndedEpochMs = System.currentTimeMillis()
                            scope.launch(Dispatchers.Main) { playNextQueuedSegmentIfAny() }
                            publishStatus()
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            isSpeakingNow = false
                            lastSpeechEndedEpochMs = System.currentTimeMillis()
                            scope.launch(Dispatchers.Main) { playNextQueuedSegmentIfAny() }
                            publishStatus()
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            isSpeakingNow = false
                            lastSpeechEndedEpochMs = System.currentTimeMillis()
                            scope.launch(Dispatchers.Main) { playNextQueuedSegmentIfAny() }
                            publishStatus()
                        }
                    })
                    publishStatus()
                }
            }
        }
    }

    private fun probeRelayHealthAsync() {
        if (probeJob?.isActive == true) return
        lastRelayProbeMs = System.currentTimeMillis()
        probeJob = scope.launch(Dispatchers.IO) {
            val ok = runCatching {
                val req = Request.Builder()
                    .url("$relayBaseUrl/health")
                    .get()
                    .build()
                dubHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val raw = readBoundedUtf8(resp.body, maxBytes = 16 * 1024) ?: return@use false
                    val obj = HttpClient.json.parseToJsonElement(raw).jsonObject
                    obj["ok"]?.jsonPrimitive?.booleanOrNull == true &&
                        obj["service"]?.jsonPrimitive?.contentOrNull == "bmk-dub-relay"
                }
            }.getOrDefault(false)
            relayAvailable = ok
            publishStatus()
        }
    }

    private fun readBoundedBytes(body: okhttp3.ResponseBody?, maxBytes: Int): ByteArray? {
        if (body == null) return null
        val contentLen = body.contentLength()
        if (contentLen > maxBytes) return null
        val src = body.source()
        if (src.request(maxBytes.toLong() + 1L)) {
            // Response strictly exceeds maxBytes ceiling -> reject to prevent OOM on 1.8 GB TV
            return null
        }
        return src.readByteArray()
    }

    private fun readBoundedUtf8(body: okhttp3.ResponseBody?, maxBytes: Int): String? {
        val bytes = readBoundedBytes(body, maxBytes) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    fun onSeekOrEpisodeReset(onRestoreVolume: () -> Unit) {
        stopActiveSpeech(clearQueue = true)
        prefetchJob?.cancel()
        lastHandledCueIndex = -1
        lastHandledCueStartMs = 0L
        lastSpokenKey = ""
        lastSpokenEmbeddedText = ""
        lastPlaybackPosMs = -1L
        lastPrefetchEpochMs = 0L
        currentDuckVolume = 1.0f
        onRestoreVolume()
        publishStatus()
    }

    fun onPlaybackTick(
        rawPositionMs: Long,
        subtitleOffsetMs: Long,
        isPlaying: Boolean,
        playbackSpeed: Float,
        aiController: AiSubtitleController,
        onApplyPlayerVolume: (Float) -> Unit
    ) {
        val activeMode = mode
        if (activeMode == AiDubbingMode.OFF) {
            isPlaybackActive = false
            if (currentDuckVolume < 0.99f) {
                currentDuckVolume = 1.0f
                onApplyPlayerVolume(1.0f)
            }
            return
        }

        val nowMs = System.currentTimeMillis()
        val dtMs = if (lastTickEpochMs > 0L) (nowMs - lastTickEpochMs).coerceIn(20L, 300L) else 80L
        lastTickEpochMs = nowMs

        // Safety watchdog: never allow exoPlayer.volume to stay stuck ducked if MediaPlayer/TTS stalls
        if (isSpeakingNow && speechStartedEpochMs > 0L && (nowMs - speechStartedEpochMs) > speechMaxDurationMs) {
            stopActiveSpeech(clearQueue = true)
        }

        val shiftedPosMs = (rawPositionMs - subtitleOffsetMs).coerceAtLeast(0L)
        latestShiftedPosMs = shiftedPosMs
        isPlaybackActive = isPlaying

        if (!isPlaying) {
            if (isSpeakingNow) {
                stopActiveSpeech(clearQueue = true)
                // If paused right at the start of a cue, allow re-speaking cleanly upon resume
                if (lastHandledCueIndex >= 0 && (shiftedPosMs - lastHandledCueStartMs) in 0L..1_400L) {
                    lastHandledCueIndex = -1
                    lastSpokenKey = ""
                }
            }
            val nextVol = AiDubbingEngine.stepVolumeRamp(currentDuckVolume, 1.0f, dtMs)
            if (abs(nextVol - currentDuckVolume) >= 0.008f) {
                currentDuckVolume = nextVol
                onApplyPlayerVolume(nextVol)
            }
            return
        }

        // Detect manual seek jumps (> 2.2s jump backward or forward) -> flush immediately
        if (lastPlaybackPosMs >= 0L && abs(shiftedPosMs - lastPlaybackPosMs) > 2_200L) {
            stopActiveSpeech(clearQueue = true)
            lastHandledCueIndex = -1
            lastHandledCueStartMs = 0L
            lastSpokenKey = ""
            lastSpokenEmbeddedText = ""
            lastPrefetchEpochMs = 0L
        }
        lastPlaybackPosMs = shiftedPosMs

        // Smooth audio ducking ramp (140ms down, 450ms anti-pump hold, 360ms cinema swell-back)
        val targetVol = AiDubbingEngine.computeDuckTargetVolume(
            isSpeaking = isSpeakingNow,
            lastSpeechEndedMs = lastSpeechEndedEpochMs,
            nowMs = nowMs,
            duckFloor = duckLevel.duckVolume
        )
        val steppedVol = AiDubbingEngine.stepVolumeRamp(currentDuckVolume, targetVol, dtMs)
        if (abs(steppedVol - currentDuckVolume) >= 0.008f) {
            currentDuckVolume = steppedVol
            onApplyPlayerVolume(steppedVol)
        }

        // Periodic LAN relay health check every 60s
        if (nowMs - lastRelayProbeMs > 60_000L) {
            probeRelayHealthAsync()
        }

        // Prefetch +45s ahead every 2.2s when Note 8 LAN relay is reachable
        if (relayAvailable && (nowMs - lastPrefetchEpochMs > 2_200L) && aiController.hasLoadedExternalCues()) {
            lastPrefetchEpochMs = nowMs
            scheduleLookaheadPrefetch(shiftedPosMs, playbackSpeed, activeMode, aiController)
        }

        // Trigger active cue speech (checked by cueIndex FIRST -> 0 regex per tick & 0 DUAL_AUTO re-trigger!)
        val cue = aiController.getActiveCueAt(shiftedPosMs)
        if (cue != null && cue.viText.isNotBlank()) {
            if (cue.index == lastHandledCueIndex) return
            if (AiDubbingEngine.shouldSkipStaleCue(cue.startMs, cue.endMs, shiftedPosMs)) {
                lastHandledCueIndex = cue.index
                lastHandledCueStartMs = cue.startMs
                return
            }
            val segments = AiDubbingEngine.splitAndAssignVoices(cue, activeMode, lastVoiceUsed, playbackSpeed)
            if (segments.isEmpty()) {
                lastHandledCueIndex = cue.index
                lastHandledCueStartMs = cue.startMs
                return
            }
            val primary = segments.first()
            lastHandledCueIndex = cue.index
            lastHandledCueStartMs = cue.startMs
            lastSpokenKey = primary.key
            lastVoiceUsed = segments.last().voice
            synchronized(pendingSubQueue) {
                pendingSubQueue.clear()
                for (i in 1 until segments.size) {
                    pendingSubQueue.addLast(segments[i])
                }
            }
            speakSegment(primary)
        } else if (!aiController.hasLoadedExternalCues()) {
            // Fallback for live embedded subtitle tracks
            val emb = aiController.getLatestEmbeddedViText()
            val cleaned = AiDubbingEngine.cleanTextForSpeech(emb)
            if (cleaned.isNotEmpty() && cleaned != lastSpokenEmbeddedText) {
                lastSpokenEmbeddedText = cleaned
                val voice = when (activeMode) {
                    AiDubbingMode.FEMALE -> "female"
                    AiDubbingMode.MALE -> "male"
                    AiDubbingMode.DUAL_AUTO -> AiDubbingEngine.inferVoiceForLine(emb, lastVoiceUsed)
                    AiDubbingMode.OFF -> "male"
                }
                lastVoiceUsed = voice
                val rate = AiDubbingEngine.computeSmartRatePct(cleaned, 3_500L, playbackSpeed)
                val seg = DubSegment(
                    key = AiDubbingEngine.computeSegmentKey(cleaned, voice, rate),
                    cueIndex = -1,
                    subIndex = 0,
                    startMs = shiftedPosMs,
                    endMs = shiftedPosMs + 3_500L,
                    text = cleaned,
                    voice = voice,
                    ratePct = rate
                )
                speakSegment(seg)
            }
        }
    }

    private fun scheduleLookaheadPrefetch(
        positionMs: Long,
        playbackSpeed: Float,
        activeMode: AiDubbingMode,
        aiController: AiSubtitleController
    ) {
        if (prefetchJob?.isActive == true) return
        val upcomingCues = aiController.getUpcomingVietnameseCues(positionMs, lookaheadMs = 45_000L, maxCount = 6)
        if (upcomingCues.isEmpty()) return

        var simVoice = lastVoiceUsed
        val toFetch = ArrayList<DubSegment>(8)
        for (cue in upcomingCues) {
            val segs = AiDubbingEngine.splitAndAssignVoices(cue, activeMode, simVoice, playbackSpeed)
            if (segs.isNotEmpty()) simVoice = segs.last().voice
            for (seg in segs) {
                if (cachedFiles[seg.key]?.isFile == true) continue
                if (inflightKeys.contains(seg.key)) continue
                toFetch.add(seg)
                if (toFetch.size >= 6) break
            }
            if (toFetch.size >= 6) break
        }
        if (toFetch.isEmpty()) return

        toFetch.forEach { inflightKeys.add(it.key) }
        prefetchJob = scope.launch(Dispatchers.IO) {
            try {
                val payload = buildJsonObject {
                    put("items", buildJsonArray {
                        for (seg in toFetch) {
                            add(buildJsonObject {
                                put("id", seg.key)
                                put("text", seg.text)
                                put("voice", seg.voice)
                                put("rate", "+${seg.ratePct}%")
                            })
                        }
                    })
                }.toString()

                val req = Request.Builder()
                    .url("$relayBaseUrl/tts-batch")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()

                dubHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        relayAvailable = false
                        return@use
                    }
                    val raw = readBoundedUtf8(resp.body, maxBytes = 2 * 1024 * 1024) ?: return@use
                    val root = HttpClient.json.parseToJsonElement(raw).jsonObject
                    val results: JsonArray = root["results"]?.jsonArray ?: return@use
                    for (el in results) {
                        if (!isActive) break
                        val obj: JsonObject = el.jsonObject
                        val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull == true
                        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
                        val b64 = obj["audioBase64"]?.jsonPrimitive?.contentOrNull ?: continue
                        if (!ok || b64.isEmpty() || b64.length > 350_000) continue
                        val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: continue
                        if (bytes.size !in 257..262_144) continue
                        val safeName = AiSubtitleEngine.sha256Hex(id).take(24) + ".mp3"
                        val outFile = File(audioCacheDir, safeName)
                        val tmp = File(audioCacheDir, ".$safeName.tmp")
                        runCatching {
                            tmp.writeBytes(bytes)
                            if (!tmp.renameTo(outFile)) {
                                outFile.writeBytes(bytes)
                                tmp.delete()
                            }
                            cachedFiles[id] = outFile
                        }
                    }
                    trimDiskCacheIfNeeded()
                    publishStatus()
                }
            } catch (_: Throwable) {
                // Transient LAN drop -> fallback TTS takes over transparently
            } finally {
                toFetch.forEach { inflightKeys.remove(it.key) }
            }
        }
    }

    private fun isSegmentPlayableNow(seg: DubSegment): Boolean {
        if (mode == AiDubbingMode.OFF || !isPlaybackActive) return false
        val stillMatching = if (seg.cueIndex < 0) {
            lastSpokenEmbeddedText == seg.text
        } else {
            lastHandledCueIndex == seg.cueIndex
        }
        if (!stillMatching) return false
        return !AiDubbingEngine.shouldSkipStaleCue(seg.startMs, seg.endMs, latestShiftedPosMs)
    }

    private fun speakSegment(seg: DubSegment) {
        if (!isSegmentPlayableNow(seg)) return
        val cached = cachedFiles[seg.key]?.takeIf { it.isFile && it.length() > 256L }
        if (cached != null) {
            playMp3File(cached, seg)
            return
        }

        // If batch prefetch is currently downloading this exact cue from Note 8, wait briefly before TTS fallback
        if (relayAvailable && inflightKeys.contains(seg.key)) {
            scope.launch(Dispatchers.IO) {
                var readyFile: File? = null
                for (attempt in 0 until 7) {
                    delay(80L)
                    if (!isSegmentPlayableNow(seg)) return@launch
                    val f = cachedFiles[seg.key]?.takeIf { it.isFile && it.length() > 256L }
                    if (f != null) {
                        readyFile = f
                        break
                    }
                    if (!inflightKeys.contains(seg.key)) break
                }
                if (!isSegmentPlayableNow(seg)) return@launch
                withContext(Dispatchers.Main) {
                    if (!isSegmentPlayableNow(seg)) return@withContext
                    val f = readyFile
                    if (f != null) {
                        playMp3File(f, seg)
                    } else {
                        speakWithAndroidTts(seg)
                    }
                }
            }
            return
        }

        // If Note 8 LAN relay is online, try fast single-shot fetch, else instant Android TTS
        if (relayAvailable && !inflightKeys.contains(seg.key)) {
            inflightKeys.add(seg.key)
            scope.launch(Dispatchers.IO) {
                var playedFromRelay = false
                try {
                    val body = buildJsonObject {
                        put("text", seg.text)
                        put("voice", seg.voice)
                        put("rate", "+${seg.ratePct}%")
                    }.toString()
                    val req = Request.Builder()
                        .url("$relayBaseUrl/tts")
                        .post(body.toRequestBody(jsonMediaType))
                        .build()
                    dubHttpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val bytes = readBoundedBytes(resp.body, maxBytes = 262_144)
                            if (bytes != null && bytes.size > 256) {
                                val safeName = AiSubtitleEngine.sha256Hex(seg.key).take(24) + ".mp3"
                                val outFile = File(audioCacheDir, safeName)
                                val tmp = File(audioCacheDir, ".$safeName.tmp")
                                tmp.writeBytes(bytes)
                                if (!tmp.renameTo(outFile)) {
                                    outFile.writeBytes(bytes)
                                    tmp.delete()
                                }
                                cachedFiles[seg.key] = outFile
                                trimDiskCacheIfNeeded()
                                if (isSegmentPlayableNow(seg)) {
                                    withContext(Dispatchers.Main) {
                                        if (isSegmentPlayableNow(seg)) {
                                            playMp3File(outFile, seg)
                                        }
                                    }
                                    playedFromRelay = true
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                    // Fall through to Android TTS immediately
                } finally {
                    inflightKeys.remove(seg.key)
                }
                if (!playedFromRelay && isSegmentPlayableNow(seg)) {
                    withContext(Dispatchers.Main) {
                        if (isSegmentPlayableNow(seg)) {
                            speakWithAndroidTts(seg)
                        }
                    }
                }
            }
            return
        }

        speakWithAndroidTts(seg)
    }

    private fun playMp3File(file: File, seg: DubSegment) {
        synchronized(mediaPlayerLock) {
            runCatching { androidTts?.stop() }
            releaseMediaPlayerLocked()
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                mp.setDataSource(file.absolutePath)
                mp.setVolume(1.0f, 1.0f)
                mp.setOnPreparedListener { prepared ->
                    synchronized(mediaPlayerLock) {
                        if (mediaPlayer === prepared && isPlaybackActive && mode != AiDubbingMode.OFF) {
                            runCatching {
                                prepared.start()
                                isSpeakingNow = true
                                speechStartedEpochMs = System.currentTimeMillis()
                                speechMaxDurationMs = ((seg.endMs - seg.startMs).coerceIn(2_500L, 12_000L) + 4_500L)
                                publishStatus(activeCueIndex = seg.cueIndex)
                            }.onFailure {
                                isSpeakingNow = false
                                publishStatus()
                            }
                        } else {
                            runCatching { prepared.release() }
                        }
                    }
                }
                mp.setOnCompletionListener {
                    isSpeakingNow = false
                    speechStartedEpochMs = 0L
                    lastSpeechEndedEpochMs = System.currentTimeMillis()
                    scope.launch(Dispatchers.Main) { playNextQueuedSegmentIfAny() }
                    publishStatus()
                }
                mp.setOnErrorListener { _, _, _ ->
                    isSpeakingNow = false
                    speechStartedEpochMs = 0L
                    lastSpeechEndedEpochMs = System.currentTimeMillis()
                    scope.launch(Dispatchers.Main) { playNextQueuedSegmentIfAny() }
                    publishStatus()
                    true
                }
                mediaPlayer = mp
                // Non-blocking async prepare -> ZERO Main-thread I/O stall on Android 9 TV
                mp.prepareAsync()
            } catch (_: Throwable) {
                runCatching { mp.release() }
                if (mediaPlayer === mp) mediaPlayer = null
                isSpeakingNow = false
                speechStartedEpochMs = 0L
                publishStatus()
            }
        }
    }

    private fun speakWithAndroidTts(seg: DubSegment) {
        if (!isSegmentPlayableNow(seg)) return
        val tts = androidTts
        if (tts == null || !androidTtsReady) return
        synchronized(mediaPlayerLock) {
            releaseMediaPlayerLocked()
        }
        runCatching {
            tts.setSpeechRate((1.0f + seg.ratePct / 100f).coerceIn(0.85f, 1.40f))
            tts.setPitch(if (seg.voice == "male") 0.86f else 1.08f)
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            val rc = tts.speak(seg.text, TextToSpeech.QUEUE_FLUSH, params, seg.key)
            if (rc == TextToSpeech.SUCCESS) {
                isSpeakingNow = true
                speechStartedEpochMs = System.currentTimeMillis()
                speechMaxDurationMs = ((seg.endMs - seg.startMs).coerceIn(2_500L, 12_000L) + 4_500L)
                publishStatus(activeCueIndex = seg.cueIndex)
            } else {
                isSpeakingNow = false
                speechStartedEpochMs = 0L
            }
        }
    }

    private fun playNextQueuedSegmentIfAny() {
        if (mode == AiDubbingMode.OFF || !isPlaybackActive) return
        val next = synchronized(pendingSubQueue) {
            if (pendingSubQueue.isEmpty()) null else pendingSubQueue.removeFirst()
        } ?: return
        if (!isSegmentPlayableNow(next)) return
        speakSegment(next)
    }

    private fun stopActiveSpeech(clearQueue: Boolean) {
        if (clearQueue) {
            synchronized(pendingSubQueue) { pendingSubQueue.clear() }
        }
        synchronized(mediaPlayerLock) {
            releaseMediaPlayerLocked()
        }
        runCatching { androidTts?.stop() }
        if (isSpeakingNow) {
            isSpeakingNow = false
            speechStartedEpochMs = 0L
            lastSpeechEndedEpochMs = System.currentTimeMillis()
        }
    }

    private fun releaseMediaPlayerLocked() {
        mediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        }
        mediaPlayer = null
    }

    private fun trimDiskCacheIfNeeded() {
        val files = audioCacheDir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        val maxBytes = 6L * 1024L * 1024L // Strict 6 MB ceiling for 1.8-2 GB TVs
        if (total <= maxBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes * 3 / 4) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun publishStatus(activeCueIndex: Int = _status.value.activeCueIndex) {
        val m = mode
        val engine = when {
            m == AiDubbingMode.OFF -> ""
            relayAvailable -> "Note 8 Dubbing LAN"
            androidTtsReady -> "Google TTS TV"
            else -> "Đang kết nối giọng đọc…"
        }
        _status.value = AiDubbingStatus(
            mode = m,
            engineLabel = engine,
            isSpeaking = isSpeakingNow,
            relayOnline = relayAvailable,
            prefetchedCount = cachedFiles.size,
            activeCueIndex = activeCueIndex
        )
    }

    fun release(onRestoreVolume: (() -> Unit)? = null) {
        mode = AiDubbingMode.OFF
        isPlaybackActive = false
        prefetchJob?.cancel()
        probeJob?.cancel()
        stopActiveSpeech(clearQueue = true)
        runCatching {
            androidTts?.shutdown()
            androidTts = null
            androidTtsReady = false
        }
        cachedFiles.clear()
        val dirToClean = audioCacheDir
        Thread({
            runCatching { dirToClean.listFiles()?.forEach { it.delete() } }
        }, "ai-dub-cleanup").apply {
            isDaemon = true
            start()
        }
        currentDuckVolume = 1.0f
        onRestoreVolume?.invoke()
        _status.value = AiDubbingStatus(mode = AiDubbingMode.OFF)
    }
}
