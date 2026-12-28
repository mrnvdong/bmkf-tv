package com.bmkf.tv.data.subtitle

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class CinemaStemChapter(
    val index: Int,
    val startMs: Long,
    val durationMs: Long,
    val url: String,
    val fallbackUrl: String = ""
)

@Immutable
data class CinemaStemManifest(
    val imdbId: String,
    val episode: Int,
    val voice: String,
    val voiceLabel: String,
    val chapterDurationSec: Int,
    val qcScorePct: Float,
    val chapters: List<CinemaStemChapter>,
    val speechWindows: LongArray
) {
    /**
     * Zero-allocation O(log N) binary search over flattened `[start0, end0, ...]` narrator windows.
     * Uses [leadAnticipationMs] (90ms) so the 80ms cinema duck-down finishes RIGHT before syllable #1!
     */
    fun isSpeakingAt(posMs: Long, leadAnticipationMs: Long = 90L): Boolean {
        val count = speechWindows.size / 2
        if (count == 0) return false
        val probe = posMs + leadAnticipationMs
        var lo = 0
        var hi = count - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val s = speechWindows[mid * 2]
            val e = speechWindows[mid * 2 + 1]
            when {
                probe < s -> hi = mid - 1
                posMs > e -> lo = mid + 1
                else -> return true
            }
        }
        return false
    }

    fun chapterForPosition(posMs: Long): CinemaStemChapter? {
        if (chapters.isEmpty()) return null
        val chLenMs = chapterDurationSec.coerceAtLeast(30).toLong() * 1_000L
        val idx = (posMs.coerceAtLeast(0L) / chLenMs).toInt()
        return chapters.firstOrNull { it.index == idx } ?: chapters.getOrNull(idx)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CinemaStemManifest) return false
        return imdbId == other.imdbId && episode == other.episode && voice == other.voice && chapters == other.chapters
    }

    override fun hashCode(): Int = (imdbId.hashCode() * 31 + episode) * 31 + voice.hashCode()
}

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
    val ratePct: Int,
    val lastCueIndex: Int = cueIndex,
    val availableGapAfterMs: Long = 0L,
    val isShortExclamation: Boolean = false
)

/**
 * Pure-Kotlin PCM16 WAV parser + 60ms HDMI anti-swallow padder & 8ms anti-click fader.
 * Eliminates the classic Android TV HDMI/ARC bug where the first 40–60ms consonant is clipped!
 */
data class ParsedWavPcm(
    val sampleRate: Int,
    val channelCount: Int,
    val bitsPerSample: Int,
    val pcmBytes: ByteArray
)

object PcmWavPadder {
    const val DEFAULT_LEAD_SILENCE_MS = 60
    const val DEFAULT_TAIL_SILENCE_MS = 40
    const val DEFAULT_FADE_MS = 8

    fun parseWav(bytes: ByteArray): ParsedWavPcm? {
        if (bytes.size < 44) return null
        if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() ||
            bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) return null
        if (bytes[8] != 'W'.code.toByte() || bytes[9] != 'A'.code.toByte() ||
            bytes[10] != 'V'.code.toByte() || bytes[11] != 'E'.code.toByte()
        ) return null

        var pos = 12L
        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0
        val totalLen = bytes.size.toLong()

        while (pos + 8L <= totalLen) {
            val posInt = pos.toInt()
            val id = String(bytes, posInt, 4, Charsets.US_ASCII)
            val chunkSize = readUint32Le(bytes, posInt + 4)
            val chunkDataStart = pos + 8L
            if (chunkDataStart > totalLen) break
            val safeChunkSize = min(chunkSize, totalLen - chunkDataStart)

            when (id) {
                "fmt " -> {
                    if (safeChunkSize >= 16L) {
                        val s = chunkDataStart.toInt()
                        audioFormat = readUint16Le(bytes, s)
                        channels = readUint16Le(bytes, s + 2)
                        sampleRate = readUint32Le(bytes, s + 4).toInt()
                        bitsPerSample = readUint16Le(bytes, s + 14)
                    }
                }
                "data" -> {
                    dataOffset = chunkDataStart.toInt()
                    dataSize = safeChunkSize.toInt()
                }
            }
            if (audioFormat != 0 && dataOffset >= 0) break
            val paddedSize = chunkSize + (chunkSize and 1L)
            if (paddedSize <= 0L && chunkSize > 0L) break
            pos = chunkDataStart + paddedSize
        }

        val isPcm = audioFormat == 1 || audioFormat == 0xFFFE
        if (!isPcm || bitsPerSample != 16 || sampleRate !in 8_000..96_000 || channels !in 1..2) {
            return null
        }
        if (dataOffset < 0 || dataSize < channels * 2) return null
        val frameBytes = channels * 2
        val alignedSize = (dataSize / frameBytes) * frameBytes
        if (alignedSize <= 0) return null
        return ParsedWavPcm(
            sampleRate = sampleRate,
            channelCount = channels,
            bitsPerSample = bitsPerSample,
            pcmBytes = bytes.copyOfRange(dataOffset, dataOffset + alignedSize)
        )
    }

    /**
     * Trims excessive (>160ms) silent head/tail inside TTS WAV output, applies 8ms fade-in/out,
     * and wraps with exact [leadSilenceMs] (60ms) + [tailSilenceMs] (40ms) so HDMI sinks NEVER
     * swallow the first syllable or cut off the final consonant!
     */
    fun padAndShapePcm16(
        wav: ParsedWavPcm,
        leadSilenceMs: Int = DEFAULT_LEAD_SILENCE_MS,
        tailSilenceMs: Int = DEFAULT_TAIL_SILENCE_MS,
        fadeMs: Int = DEFAULT_FADE_MS
    ): ByteArray {
        val frameBytes = wav.channelCount * 2
        val totalFrames = wav.pcmBytes.size / frameBytes
        if (totalFrames <= 0) return ByteArray(0)

        // Trim dead silence > 25ms at edges while preserving natural 25ms vocal breath
        val breathFrames = ((wav.sampleRate * 25L) / 1000L).toInt()
        var firstNonSilent = 0
        while (firstNonSilent < totalFrames && framePeak(wav.pcmBytes, firstNonSilent, wav.channelCount) < 120) {
            firstNonSilent++
        }
        var lastNonSilent = totalFrames - 1
        while (lastNonSilent > firstNonSilent && framePeak(wav.pcmBytes, lastNonSilent, wav.channelCount) < 100) {
            lastNonSilent--
        }

        val trimStart = if (firstNonSilent >= totalFrames) 0 else (firstNonSilent - breathFrames).coerceAtLeast(0)
        val trimEnd = if (firstNonSilent >= totalFrames) totalFrames else (lastNonSilent + 1 + breathFrames).coerceAtMost(totalFrames)
        val coreFrames = (trimEnd - trimStart).coerceAtLeast(1)
        val coreBytes = coreFrames * frameBytes

        val leadFrames = ((wav.sampleRate.toLong() * leadSilenceMs.coerceAtLeast(0)) / 1000L).toInt()
        val tailFrames = ((wav.sampleRate.toLong() * tailSilenceMs.coerceAtLeast(0)) / 1000L).toInt()
        val leadBytes = leadFrames * frameBytes
        val tailBytes = tailFrames * frameBytes

        val out = ByteArray(leadBytes + coreBytes + tailBytes)
        System.arraycopy(wav.pcmBytes, trimStart * frameBytes, out, leadBytes, coreBytes)

        val fadeFrames = min(((wav.sampleRate.toLong() * fadeMs) / 1000L).toInt(), coreFrames / 2)
        if (fadeFrames > 1) {
            // Smooth 8ms linear fade-in
            for (f in 0 until fadeFrames) {
                val gain = f.toFloat() / fadeFrames.toFloat()
                val base = leadBytes + f * frameBytes
                for (c in 0 until wav.channelCount) {
                    val idx = base + c * 2
                    val s = readInt16Le(out, idx)
                    writeInt16Le(out, idx, (s * gain).roundToInt().coerceIn(-32768, 32767))
                }
            }
            // Smooth 8ms linear fade-out
            for (f in 0 until fadeFrames) {
                val gain = 1f - (f.toFloat() / fadeFrames.toFloat())
                val base = leadBytes + (coreFrames - fadeFrames + f) * frameBytes
                for (c in 0 until wav.channelCount) {
                    val idx = base + c * 2
                    val s = readInt16Le(out, idx)
                    writeInt16Le(out, idx, (s * gain).roundToInt().coerceIn(-32768, 32767))
                }
            }
        }
        return out
    }

    private fun framePeak(pcm: ByteArray, frameIdx: Int, channels: Int): Int {
        val base = frameIdx * channels * 2
        var peak = 0
        for (c in 0 until channels) {
            val v = abs(readInt16Le(pcm, base + c * 2))
            if (v > peak) peak = v
        }
        return peak
    }

    private fun readUint16Le(buf: ByteArray, idx: Int): Int =
        (buf[idx].toInt() and 0xFF) or ((buf[idx + 1].toInt() and 0xFF) shl 8)

    private fun readInt16Le(buf: ByteArray, idx: Int): Int =
        ((buf[idx].toInt() and 0xFF) or (buf[idx + 1].toInt() shl 8)).toShort().toInt()

    private fun writeInt16Le(buf: ByteArray, idx: Int, value: Int) {
        buf[idx] = (value and 0xFF).toByte()
        buf[idx + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun readUint32Le(buf: ByteArray, idx: Int): Long =
        (buf[idx].toLong() and 0xFFL) or
            ((buf[idx + 1].toLong() and 0xFFL) shl 8) or
            ((buf[idx + 2].toLong() and 0xFFL) shl 16) or
            ((buf[idx + 3].toLong() and 0xFFL) shl 24)
}

/**
 * Thread-safe Timing Debt Ledger (BMKF Cinema Voice Engine v2):
 * Guarantees **0% mid-word cut-offs** by allowing active sentences to finish cleanly while tracking
 * accumulated lag (`debtMs`), paying debt back across subsequent quiet gaps, and capping speaking
 * speed strictly at `1.12x` (`+12%`). Only unstarted severely stale cues (> 1.8s past end) are skipped.
 */
class TimingDebtLedger {
    @Volatile
    var currentDebtMs: Long = 0L
        private set

    @Synchronized
    fun reset() {
        currentDebtMs = 0L
    }

    @Synchronized
    fun onUtteranceFinished(expectedEndMs: Long, actualFinishPosMs: Long) {
        val overrun = actualFinishPosMs - expectedEndMs
        currentDebtMs = if (overrun > 0L) {
            min(overrun, MAX_TRACKED_DEBT_MS)
        } else {
            (currentDebtMs + overrun).coerceAtLeast(0L)
        }
    }

    @Synchronized
    fun onQuietGapElapsed(gapMs: Long) {
        if (gapMs <= 0L) return
        currentDebtMs = (currentDebtMs - gapMs).coerceAtLeast(0L)
    }

    @Synchronized
    fun debtRateBoostPct(): Int = when {
        currentDebtMs >= 900L -> 7
        currentDebtMs >= 400L -> 4
        else -> 0
    }

    @Synchronized
    fun shouldDropUnstartedSegment(seg: DubSegment, currentPosMs: Long): Boolean {
        val lateBy = currentPosMs - seg.startMs
        if (lateBy <= 1_400L) return false
        val maxGrace = if (seg.isShortExclamation) SHORT_EXCLAMATION_GRACE_MS else MAX_UNSTARTED_STALE_MS
        if (currentPosMs >= seg.endMs + 450L && lateBy > maxGrace) return true
        return lateBy > maxGrace + 1_400L
    }

    companion object {
        const val MAX_TRACKED_DEBT_MS = 2_400L
        const val MAX_UNSTARTED_STALE_MS = 1_800L
        const val SHORT_EXCLAMATION_GRACE_MS = 2_600L
    }
}

/**
 * Pure JVM-testable BMKF Cinema Voice Engine v2:
 *  - Deterministic Script Compiler (cross-cue sentence merging across < 750ms non-terminal SRT splits!)
 *  - Conservative credit/noise filter (never deletes short dramatic exclamations like "Không!", "Chạy đi!")
 *  - Natural cinema rate ceiling (`0%..+12%`, NEVER `1.35x` chipmunk rap!) with up to `700ms` safe gap borrowing
 *  - Smooth cinema ducking ramp (`80ms` fast down / `350ms` hold / `280ms` smooth swell-back)
 *  - Zero Android dependencies & zero Kotlin `Regex.findAll()` calls (Android 9 safe).
 */
object AiDubbingEngine {
    const val MAX_NATURAL_RATE_PCT = 12
    const val MAX_GAP_BORROW_MS = 700L
    const val MAX_MERGE_GAP_MS = 750L
    const val MAX_MERGED_CHARS = 220
    const val MAX_MERGED_SPAN_MS = 10_500L

    private val HTML_OR_ASS_TAG_RE = Regex("<[^>]+>|\\{\\\\[^}]+\\}")
    private val SDH_BRACKET_RE = Regex("\\[[^\\]]{1,42}\\]|\\([^)]{1,42}\\)")
    private val EXPLICIT_MALE_TAG_RE = Regex("^\\s*\\[(?:M|NAM|MALE)\\]\\s*:?\\s*", RegexOption.IGNORE_CASE)
    private val EXPLICIT_FEMALE_TAG_RE = Regex("^\\s*\\[(?:F|NU|NỮ|FEMALE)\\]\\s*:?\\s*", RegexOption.IGNORE_CASE)
    private val URL_RE = Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE)
    private val ELLIPSIS_RE = Regex("\\.{2,}|…+")
    private val DECORATIVE_RE = Regex("[*_#~♪♫★☆•]+")
    private val MULTISPACE_RE = Regex("\\s+")
    private val LEADING_DASH_RE = Regex("^\\s*[-–—•]+\\s*")
    private val SPEAKABLE_CHAR_RE = Regex("[\\p{L}\\p{N}]")
    private val TERMINAL_PUNCT_RE = Regex("""[.!?…]["”'»)]*\s*$""")

    private val HIGH_CONFIDENCE_CREDIT_MARKERS = listOf(
        "dịch bởi", "biên dịch:", "subteam", "subtitles by", "synced and corrected",
        "sync by", "phụ đề việt bởi", "phụ đề bởi", "vietsub bởi", "facebook.com/",
        "subscene", "opensubtitles", "motchill", "phimmoi", "rophim", "kkphim", "nguonc"
    )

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

    /**
     * Conservative credit/promo/music-only filter: ONLY returns true on high-confidence non-dialogue
     * metadata so dramatic short exclamations ("Không!", "Chạy đi!") are NEVER discarded.
     */
    fun isSkippableCreditOrNoise(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return true
        // Pure music-note lyric lines wrapped in ♪ ... ♪ with no spoken dialogue outside
        if ((trimmed.startsWith("♪") || trimmed.startsWith("♫")) &&
            (trimmed.endsWith("♪") || trimmed.endsWith("♫"))
        ) {
            return true
        }
        val noTags = HTML_OR_ASS_TAG_RE.replace(trimmed, " ")
        // Strip URLs before checking credit markers so real dialogue with an appended watermark URL
        // ("Chúng ta phải đi ngay! https://subscene.com") is NEVER accidentally discarded!
        val noUrls = URL_RE.replace(noTags, " ")
        if (!SPEAKABLE_CHAR_RE.containsMatchIn(noUrls)) return true
        val low = noUrls.lowercase(Locale.ROOT)
        if (HIGH_CONFIDENCE_CREDIT_MARKERS.any { low.contains(it) }) return true
        // Pure SDH sound effect cue like "[tiếng súng nổ]" or "(tiếng cửa mở)" with no words outside brackets
        val withoutSdh = SDH_BRACKET_RE.replace(low, " ")
        if (!SPEAKABLE_CHAR_RE.containsMatchIn(withoutSdh) && SDH_BRACKET_RE.containsMatchIn(low)) {
            return true
        }
        return false
    }

    fun cleanTextForSpeech(raw: String): String {
        if (raw.isBlank()) return ""
        if (isSkippableCreditOrNoise(raw)) return ""
        var s = HTML_OR_ASS_TAG_RE.replace(raw, " ")
        s = URL_RE.replace(s, " ")
        val withoutSdh = SDH_BRACKET_RE.replace(s, " ")
        s = if (SPEAKABLE_CHAR_RE.containsMatchIn(withoutSdh)) withoutSdh else s
        s = s.replace("\u200B", "").replace("\uFEFF", "")
        s = s.replace("%", " phần trăm")
        s = ELLIPSIS_RE.replace(s, ", ")
        s = DECORATIVE_RE.replace(s, " ")
        s = LEADING_DASH_RE.replace(s, "")
        s = MULTISPACE_RE.replace(s, " ").trim()
        // Strip leading/trailing orphan commas left over from "..."
        s = s.trimStart(',', ';', ' ').trimEnd()
        if (!SPEAKABLE_CHAR_RE.containsMatchIn(s)) return ""
        return if (s.length > 320) s.substring(0, 320).substringBeforeLast(' ').ifBlank { s.substring(0, 320) } else s
    }

    fun computeSegmentKey(text: String, voice: String, ratePct: Int): String {
        var h = -0x340d631b7bdddcdbL
        val prime = 0x100000001b3L
        val payload = "v2|$voice|$ratePct|$text"
        for (i in payload.indices) {
            h = (h xor payload[i].code.toLong()) * prime
        }
        return "${voice}_${ratePct}_${java.lang.Long.toUnsignedString(h, 16)}"
    }

    /**
     * Natural cinema rate fitting: strictly capped at `0% .. +12%` (`1.00x .. 1.12x` relative to
     * video speed) so narration NEVER sounds like robotic 1.35x rap! Safely borrows up to 700ms
     * of verified post-cue silence when calculating fit.
     */
    fun computeSmartRatePct(
        text: String,
        windowMs: Long,
        playbackSpeed: Float = 1.0f,
        availableGapAfterMs: Long = 0L,
        debtBoostPct: Int = 0
    ): Int {
        val clean = cleanTextForSpeech(text)
        if (clean.isEmpty()) return 0
        val words = clean.split(' ').count { it.isNotEmpty() }
        // Natural Vietnamese cinema cadence: ~195ms/syllable + 160ms natural breath
        val estMs = words * 195.0 + 160.0
        val clampedSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
        val safeBorrowMs = availableGapAfterMs.coerceIn(0L, MAX_GAP_BORROW_MS)
        val effectiveWindow = ((windowMs.coerceAtLeast(800L) + safeBorrowMs) / clampedSpeed)
        val ratio = estMs / effectiveWindow
        val basePct = when {
            ratio <= 1.02 -> 0
            ratio <= 1.08 -> 5
            ratio <= 1.15 -> 8
            else -> MAX_NATURAL_RATE_PCT
        }
        return (basePct + debtBoostPct.coerceIn(0, 8)).coerceIn(0, MAX_NATURAL_RATE_PCT)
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

    /**
     * Deterministic Cinema Script Compiler:
     * Merges fragmented SRT cues separated by `< 750ms` when the preceding cue did NOT end with
     * terminal sentence punctuation (`.`, `!`, `?`, `…`) and no speaker change occurred.
     * Eliminates broken mid-sentence intonation and prevents back-to-back cue truncation!
     */
    fun compileUtterances(
        cues: List<TimedSubtitleCue>,
        mode: AiDubbingMode,
        playbackSpeed: Float = 1.0f
    ): List<DubSegment> {
        if (mode == AiDubbingMode.OFF || cues.isEmpty()) return emptyList()

        // Step 1: Filter to speakable Vietnamese cues and merge fragmented sentence fragments
        data class MergedCue(
            val firstIndex: Int,
            val lastIndex: Int,
            val startMs: Long,
            val endMs: Long,
            val rawText: String
        )

        val merged = ArrayList<MergedCue>(cues.size)
        for (cue in cues) {
            val vi = cue.viText.trim()
            if (vi.isEmpty() || isSkippableCreditOrNoise(vi)) continue

            val prev = merged.lastOrNull()
            if (prev != null && canMergeCues(prev.rawText, prev.startMs, prev.endMs, vi, cue.startMs, cue.endMs)) {
                merged[merged.lastIndex] = prev.copy(
                    lastIndex = cue.index,
                    endMs = maxOf(prev.endMs, cue.endMs),
                    rawText = "${prev.rawText.trimEnd()} ${vi.trimStart()}"
                )
            } else {
                merged.add(
                    MergedCue(
                        firstIndex = cue.index,
                        lastIndex = cue.index,
                        startMs = cue.startMs,
                        endMs = maxOf(cue.endMs, cue.startMs + 700L),
                        rawText = vi
                    )
                )
            }
        }

        // Step 2: Convert merged utterances into voice-assigned DubSegments with post-cue gap metadata
        val out = ArrayList<DubSegment>(merged.size)
        var curVoice = when (mode) {
            AiDubbingMode.FEMALE -> "female"
            else -> "male"
        }

        for (i in merged.indices) {
            val m = merged[i]
            val nextStart = merged.getOrNull(i + 1)?.startMs ?: (m.endMs + 5_000L)
            val gapAfterMs = (nextStart - m.endMs).coerceAtLeast(0L)
            val syntheticCue = TimedSubtitleCue(
                index = m.firstIndex,
                startMs = m.startMs,
                endMs = m.endMs,
                sourceText = "",
                viText = m.rawText
            )
            val segs = splitAndAssignVoices(
                cue = syntheticCue,
                mode = mode,
                previousVoice = curVoice,
                playbackSpeed = playbackSpeed,
                lastCueIndex = m.lastIndex,
                availableGapAfterMs = gapAfterMs
            )
            if (segs.isNotEmpty()) {
                curVoice = segs.last().voice
                out.addAll(segs)
            }
        }
        return out
    }

    private fun canMergeCues(
        prevRaw: String,
        prevStartMs: Long,
        prevEndMs: Long,
        nextRaw: String,
        nextStartMs: Long,
        nextEndMs: Long
    ): Boolean {
        val gapMs = nextStartMs - prevEndMs
        if (gapMs !in -250L..MAX_MERGE_GAP_MS) return false
        if ((nextEndMs - prevStartMs) > MAX_MERGED_SPAN_MS) return false
        if ((prevRaw.length + nextRaw.length + 1) > MAX_MERGED_CHARS) return false
        // Do not merge if previous cue ended a complete sentence
        if (TERMINAL_PUNCT_RE.containsMatchIn(prevRaw)) return false
        // Do not merge across dialogue turns or explicit speaker tags
        if (prevRaw.contains('\n') && LEADING_DASH_RE.containsMatchIn(prevRaw.substringAfterLast('\n'))) return false
        if (LEADING_DASH_RE.containsMatchIn(nextRaw)) return false
        if (EXPLICIT_MALE_TAG_RE.containsMatchIn(nextRaw) || EXPLICIT_FEMALE_TAG_RE.containsMatchIn(nextRaw)) return false
        return true
    }

    fun splitAndAssignVoices(
        cue: TimedSubtitleCue,
        mode: AiDubbingMode,
        previousVoice: String = "male",
        playbackSpeed: Float = 1.0f,
        lastCueIndex: Int = cue.index,
        availableGapAfterMs: Long = 0L
    ): List<DubSegment> {
        if (mode == AiDubbingMode.OFF) return emptyList()
        val rawText = cue.viText.ifBlank { return emptyList() }
        if (isSkippableCreditOrNoise(rawText)) return emptyList()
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
            val rate = computeSmartRatePct(cleaned, durationMs, playbackSpeed, availableGapAfterMs)
            val wordCount = cleaned.split(' ').count { it.isNotEmpty() }
            return listOf(
                DubSegment(
                    key = computeSegmentKey(cleaned, voice, rate),
                    cueIndex = cue.index,
                    subIndex = 0,
                    startMs = cue.startMs,
                    endMs = cue.endMs,
                    text = cleaned,
                    voice = voice,
                    ratePct = rate,
                    lastCueIndex = lastCueIndex,
                    availableGapAfterMs = availableGapAfterMs,
                    isShortExclamation = wordCount <= 4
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
            val shareMs = ((durationMs * spoken.length.toDouble()) / totalChars).roundToInt().toLong().coerceAtLeast(550L)
            val segEnd = if (idx == cleanedLines.lastIndex) cue.endMs else (cursorMs + shareMs).coerceAtMost(cue.endMs)
            val segGap = if (idx == cleanedLines.lastIndex) availableGapAfterMs else 0L
            val inferred = inferVoiceForLine(origLn, if (idx == 0) curVoice else flipVoice(curVoice))
            val voice = if (idx > 0 && inferred == curVoice) flipVoice(curVoice) else inferred
            curVoice = voice
            val rate = computeSmartRatePct(spoken, (segEnd - cursorMs).coerceAtLeast(650L), playbackSpeed, segGap)
            val wordCount = spoken.split(' ').count { it.isNotEmpty() }
            out.add(
                DubSegment(
                    key = computeSegmentKey(spoken, voice, rate),
                    cueIndex = cue.index,
                    subIndex = idx,
                    startMs = cursorMs,
                    endMs = segEnd,
                    text = spoken,
                    voice = voice,
                    ratePct = rate,
                    lastCueIndex = lastCueIndex,
                    availableGapAfterMs = segGap,
                    isShortExclamation = wordCount <= 4
                )
            )
            cursorMs = segEnd
        }
        return out
    }

    fun flipVoice(voice: String): String = if (voice == "female") "male" else "female"

    fun shouldSkipStaleCue(startMs: Long, endMs: Long, currentPosMs: Long): Boolean {
        val lateBy = currentPosMs - startMs
        if (lateBy <= 1_800L) return false
        return currentPosMs >= endMs + 200L || lateBy > 3_400L
    }

    fun computeDuckTargetVolume(
        isSpeaking: Boolean,
        lastSpeechEndedMs: Long,
        nowMs: Long,
        duckFloor: Float,
        holdMs: Long = 350L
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
            // Crisp 80ms duck-down synced with 60ms AudioTrack lead-in silence
            val step = (clampedDt / 80f).coerceAtMost(1f)
            (currentVol - step).coerceAtLeast(targetVol)
        } else {
            // Smooth 280ms cinema swell-back so movie soundtrack breathes naturally
            val step = (clampedDt / 280f).coerceAtMost(1f)
            (currentVol + step).coerceAtMost(targetVol)
        }
    }

    /**
     * Ranks Android Google Vietnamese `Voice` descriptors into preferred native Male & Female lists
     * before live WAV probing (never guesses offline viability without actually synthesizing 1 test WAV).
     */
    fun classifyVietnameseVoiceGender(voiceName: String): String {
        val low = voiceName.lowercase(Locale.ROOT)
        return when {
            low.contains("-vid-") || low.contains("-vif-") || low.contains("male") || low.contains("nam") -> "male"
            low.contains("-gft-") || low.contains("-vie-") || low.contains("-vic-") || low.contains("female") || low.contains("nu") -> "female"
            else -> "neutral"
        }
    }

    /**
     * Derives the Note 8 Realtime Colab T4 JIT gateway URL (`:8792`) from the LAN relay URL (`:8791`).
     * Enforces RFC1918 / loopback hosts only so movie dialogue is never sent to arbitrary external URLs.
     */
    fun deriveJitGatewayUrl(relayBaseUrl: String): String {
        val raw = relayBaseUrl.trim().trimEnd('/')
        if (!raw.startsWith("http://")) return ""
        val afterScheme = raw.removePrefix("http://")
        val hostPort = afterScheme.substringBefore('/')
        val host = hostPort.substringBefore(':').lowercase(Locale.ROOT)
        if (!isPrivateLanHost(host)) return ""
        val port = hostPort.substringAfter(':', "")
        return if (port == "8791" || port.isEmpty()) {
            "http://$host:8792"
        } else if (port == "8792") {
            "http://$host:8792"
        } else {
            ""
        }
    }

    private fun isPrivateLanHost(host: String): Boolean {
        if (host == "localhost" || host == "127.0.0.1") return true
        val parts = host.split('.')
        if (parts.size != 4) return false
        val a = parts[0].toIntOrNull() ?: return false
        val b = parts[1].toIntOrNull() ?: return false
        val c = parts[2].toIntOrNull() ?: return false
        val d = parts[3].toIntOrNull() ?: return false
        if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
        return a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || a == 127
    }
}

enum class JitGatewayState {
    UNKNOWN,
    COLD,
    WAKING,
    WARM,
    UNREACHABLE,
    ERROR
}

data class JitWarmInfo(
    val state: JitGatewayState,
    val etaSec: Int = 90,
    val maleVoice: String = "Thiện Minh",
    val femaleVoice: String = "Trúc Ly",
    val error: String = ""
)

object JitProtocolParser {
    fun parseWarmResponse(httpCode: Int, rawJson: String): JitWarmInfo {
        return runCatching {
            val obj = HttpClient.json.parseToJsonElement(rawJson).jsonObject
            val st = obj["status"]?.jsonPrimitive?.contentOrNull?.lowercase(Locale.ROOT).orEmpty()
            val warm = obj["warm"]?.jsonPrimitive?.booleanOrNull == true || st == "warm"
            val voicesObj = obj["voices"] as? JsonObject
            val male = voicesObj?.get("male")?.jsonPrimitive?.contentOrNull?.ifBlank { "Thiện Minh" } ?: "Thiện Minh"
            val female = voicesObj?.get("female")?.jsonPrimitive?.contentOrNull?.ifBlank { "Trúc Ly" } ?: "Trúc Ly"
            val eta = obj["etaSec"]?.jsonPrimitive?.intOrNull ?: 85
            val err = obj["lastError"]?.jsonPrimitive?.contentOrNull
                ?: obj["error"]?.jsonPrimitive?.contentOrNull.orEmpty()
            when {
                warm && httpCode in 200..299 -> JitWarmInfo(JitGatewayState.WARM, 0, male, female)
                st == "waking" || httpCode == 202 -> JitWarmInfo(JitGatewayState.WAKING, eta.coerceIn(5, 180), male, female)
                st == "error" -> JitWarmInfo(JitGatewayState.ERROR, 0, male, female, err)
                st == "cold" -> JitWarmInfo(JitGatewayState.COLD, eta.coerceIn(10, 180), male, female)
                else -> JitWarmInfo(JitGatewayState.UNKNOWN, 0, male, female, err)
            }
        }.getOrElse {
            if (httpCode == 202) JitWarmInfo(JitGatewayState.WAKING, 80)
            else JitWarmInfo(JitGatewayState.ERROR, 0, error = "parse_error")
        }
    }
}

/**
 * BMKF Cinema Voice Engine v2 Controller (Scalable to 10,000+ TVs at $0 server cost):
 *  - **Primary (100% On-Device, $0 Server):** Live-probed native `com.google.android.tts` Vietnamese
 *    Male & Female voices -> lookahead pre-rendered WAV -> `PcmWavPadder` (60ms HDMI anti-swallow
 *    silence + 8ms anti-click fade + 40ms tail) -> single persistent `AudioTrack` PCM16 stream!
 *  - **Zero Mid-Word Cut-Offs:** Cross-cue Script Compiler merges fragmented SRT lines into complete
 *    sentences; non-preemptive FIFO playback actor + `TimingDebtLedger` lets every active sentence
 *    finish cleanly (`max 1.12x` speed ceiling — zero 1.35x robotic rap!).
 *  - **Automatic Fallback:** Seamless fallback to Note 8 LAN `dub_relay v1.2.0` (for bare AOSP boxes
 *    without Google TTS) or direct `TextToSpeech.speak()` if WAV synthesis is unavailable.
 */
class AiDubbingController(
    context: Context,
    cacheRootDir: File,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val audioCacheDir = File(cacheRootDir, "ai_dub_v2").apply { mkdirs() }
    private val dubHttpClient = HttpClient.okHttp.newBuilder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(9000, TimeUnit.MILLISECONDS)
        .writeTimeout(4000, TimeUnit.MILLISECONDS)
        .build()
    private val jitBatchHttpClient = HttpClient.okHttp.newBuilder()
        .connectTimeout(1800, TimeUnit.MILLISECONDS)
        .readTimeout(24000, TimeUnit.MILLISECONDS)
        .writeTimeout(4000, TimeUnit.MILLISECONDS)
        .build()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val _status = MutableStateFlow(AiDubbingStatus())
    val status: StateFlow<AiDubbingStatus> = _status.asStateFlow()

    @Volatile private var mode: AiDubbingMode = AiDubbingMode.OFF
    @Volatile private var duckLevel: AiDubbingDuckLevel = AiDubbingDuckLevel.CINEMA
    @Volatile private var relayBaseUrl: String = DEFAULT_DUB_RELAY_URL
    @Volatile private var jitBaseUrl: String = AiDubbingEngine.deriveJitGatewayUrl(DEFAULT_DUB_RELAY_URL)
    @Volatile private var relayAvailable: Boolean = false
    @Volatile private var lastRelayProbeMs: Long = 0L

    // Tier-0 Realtime Colab T4 JIT state (`VieNeu-TTS v3 Turbo` 48kHz behind Note 8 `:8792`)
    @Volatile private var jitState: JitGatewayState = JitGatewayState.UNKNOWN
    @Volatile private var jitEtaSec: Int = 90
    @Volatile private var jitMaleVoiceLabel: String = "Thiện Minh"
    @Volatile private var jitFemaleVoiceLabel: String = "Trúc Ly"
    @Volatile private var jitWakeStartedMs: Long = 0L
    @Volatile private var jitErrorCount: Int = 0
    @Volatile private var jitLastPollMs: Long = 0L
    @Volatile private var tier2ProbeInFlight: Boolean = false
    private var jitProbeJob: Job? = null
    private var jitPrefetchJob: Job? = null
    private val jitOpusFiles: MutableMap<String, File> = Collections.synchronizedMap(
        object : LinkedHashMap<String, File>(36, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, File>?): Boolean {
                val remove = size > 36
                if (remove) runCatching { eldest?.value?.delete() }
                return remove
            }
        }
    )

    @Volatile private var isSpeakingNow: Boolean = false
    @Volatile private var speechStartedEpochMs: Long = 0L
    @Volatile private var speechMaxDurationMs: Long = 14_000L
    @Volatile private var lastSpeechEndedEpochMs: Long = 0L
    @Volatile private var isPlaybackActive: Boolean = false
    @Volatile private var latestShiftedPosMs: Long = 0L
    @Volatile private var currentPlaybackSpeed: Float = 1.0f

    // Compiled script cache & non-preemptive cursor
    private var compiledSegments: List<DubSegment> = emptyList()
    private var compiledSourceSig: Long = 0L
    private var nextEnqueueIdx: Int = 0
    private var lastEnqueuedEndMs: Long = 0L
    private val debtLedger = TimingDebtLedger()
    private val playbackGeneration = AtomicLong(0L)

    private var currentDuckVolume: Float = 1.0f
    private var lastTickEpochMs: Long = 0L
    private var lastPlaybackPosMs: Long = -1L
    private var lastVoiceUsed: String = "male"
    private var lastSpokenEmbeddedText: String = ""
    private var lastPrefetchEpochMs: Long = 0L

    // Google TTS + Live-Probed Native Voice State
    private var androidTts: TextToSpeech? = null
    private val ttsSynthMutex = Mutex()
    private val synthWaiters = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    @Volatile private var androidTtsReady: Boolean = false
    @Volatile private var wavPipelineVerified: Boolean = false
    @Volatile private var verifiedMaleVoice: Voice? = null
    @Volatile private var verifiedFemaleVoice: Voice? = null
    @Volatile private var ttsEngineDescription: String = ""

    // Single persistent AudioTrack (PCM16 60ms-padded cinema output) + fallback MediaPlayer (LAN relay MP3)
    private val audioTrackLock = Any()
    private var audioTrack: AudioTrack? = null
    private var audioTrackSampleRate: Int = 0
    private var audioTrackChannels: Int = 0
    private val cancelActiveAudio = AtomicBoolean(false)

    private val mediaPlayerLock = Any()
    private var mediaPlayer: MediaPlayer? = null
    @Volatile private var activePlaybackDone: CompletableDeferred<Unit>? = null

    // Tier-2 Cinema Stem ("★ Thuyết Minh Rạp 48kHz Opus" from Cloudflare Edge / R2)
    @Volatile private var boundImdbId: String = ""
    @Volatile private var boundEpisodeNumber: Int = 1
    @Volatile private var activeCinemaManifest: CinemaStemManifest? = null
    @Volatile private var cinemaChapterIndexLoaded: Int = -1
    @Volatile private var cinemaMediaPlayerPrepared: Boolean = false
    @Volatile private var cinemaChapterLoadingIdx: Int = -1
    private var cinemaMediaPlayer: MediaPlayer? = null
    private val cinemaPlayerLock = Any()
    private var cinemaProbeJob: Job? = null
    private var cinemaChapterJob: Job? = null
    private var cinemaPrefetchJob: Job? = null
    private var lastCinemaSeekCorrectionMs: Long = 0L
    private var lastCinemaSpeedApplied: Float = 1.0f
    @Volatile private var cinemaChapterRetryAfterMs: Long = 0L
    @Volatile private var cinemaChapterConsecutiveFails: Int = 0
    private val cinemaChapterCache: MutableMap<String, File> = Collections.synchronizedMap(
        object : LinkedHashMap<String, File>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, File>?): Boolean {
                val remove = size > 3
                if (remove) runCatching { eldest?.value?.delete() }
                return remove
            }
        }
    )

    private val wavCacheFiles: MutableMap<String, File> = Collections.synchronizedMap(
        object : LinkedHashMap<String, File>(28, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, File>?): Boolean {
                val remove = size > 28
                if (remove) {
                    runCatching { eldest?.value?.delete() }
                }
                return remove
            }
        }
    )
    private val relayMp3Files: MutableMap<String, File> = Collections.synchronizedMap(
        object : LinkedHashMap<String, File>(20, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, File>?): Boolean {
                val remove = size > 20
                if (remove) {
                    runCatching { eldest?.value?.delete() }
                }
                return remove
            }
        }
    )
    private val inflightKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())

    private var speechQueueChannel = Channel<Pair<Long, DubSegment>>(capacity = 16)
    private var playbackActorJob: Job? = null
    private var prefetchJob: Job? = null
    private var probeJob: Job? = null
    private var voiceProbeJob: Job? = null

    fun configure(
        nextMode: AiDubbingMode,
        nextDuckLevel: AiDubbingDuckLevel = duckLevel,
        nextRelayUrl: String = relayBaseUrl,
        imdbId: String = boundImdbId,
        episodeNumber: Int = boundEpisodeNumber,
        onRestoreVolume: (() -> Unit)? = null
    ) {
        val cleanedUrl = nextRelayUrl.trim().trimEnd('/').ifBlank { DEFAULT_DUB_RELAY_URL }
        val cleanImdb = imdbId.trim().lowercase(Locale.ROOT)
        val cleanEp = episodeNumber.coerceAtLeast(1)
        val urlChanged = cleanedUrl != relayBaseUrl
        val mediaChanged = cleanImdb != boundImdbId || cleanEp != boundEpisodeNumber
        relayBaseUrl = cleanedUrl
        jitBaseUrl = AiDubbingEngine.deriveJitGatewayUrl(cleanedUrl)
        duckLevel = nextDuckLevel
        boundImdbId = cleanImdb
        boundEpisodeNumber = cleanEp

        if (nextMode == AiDubbingMode.OFF) {
            mode = AiDubbingMode.OFF
            stopActiveSpeech(clearQueue = true)
            stopCinemaStemPlayer(clearManifest = true)
            jitProbeJob?.cancel()
            jitPrefetchJob?.cancel()
            prefetchJob?.cancel()
            compiledSegments = emptyList()
            compiledSourceSig = 0L
            currentDuckVolume = 1.0f
            onRestoreVolume?.invoke()
            _status.value = AiDubbingStatus(mode = AiDubbingMode.OFF)
            return
        }

        val modeChanged = nextMode != mode
        mode = nextMode
        if (modeChanged || mediaChanged) {
            stopActiveSpeech(clearQueue = true)
            stopCinemaStemPlayer(clearManifest = true)
            jitPrefetchJob?.cancel()
            compiledSegments = emptyList()
            compiledSourceSig = 0L
            nextEnqueueIdx = 0
            lastSpokenEmbeddedText = ""
            debtLedger.reset()
        }
        if (urlChanged) {
            jitState = JitGatewayState.UNKNOWN
            jitErrorCount = 0
            jitWakeStartedMs = 0L
        }
        ensurePlaybackActorRunning()
        ensureAndroidTtsInitialized()
        if (urlChanged || System.currentTimeMillis() - lastRelayProbeMs > 60_000L) {
            probeRelayHealthAsync()
        }
        if (cleanImdb.startsWith("tt") && (activeCinemaManifest == null || modeChanged || mediaChanged)) {
            probeTier2CinemaStemAsync(cleanImdb, cleanEp, nextMode)
        } else if (activeCinemaManifest == null && jitBaseUrl.isNotEmpty() &&
            (jitState == JitGatewayState.UNKNOWN || jitState == JitGatewayState.COLD || urlChanged)
        ) {
            probeOrWarmJitGatewayAsync(forceWarm = true)
        }
        publishStatus()
    }

    private fun probeTier2CinemaStemAsync(imdbId: String, ep: Int, activeMode: AiDubbingMode) {
        cinemaProbeJob?.cancel()
        tier2ProbeInFlight = true
        val voice = if (activeMode == AiDubbingMode.FEMALE) "female" else "male"
        cinemaProbeJob = scope.launch(Dispatchers.IO) {
            try {
                val urls = listOf(
                    "$CINEMA_DUB_PRIMARY_BASE?imdb=$imdbId&ep=$ep&voice=$voice",
                    "$CINEMA_DUB_FALLBACK_BASE?imdb=$imdbId&ep=$ep&voice=$voice"
                )
                var manifest: CinemaStemManifest? = null
                for (u in urls) {
                    manifest = runCatching { fetchCinemaManifest(u) }.getOrNull()
                    if (manifest != null) break
                }
                if (mode == AiDubbingMode.OFF || boundImdbId != imdbId || boundEpisodeNumber != ep) return@launch
                if (manifest != null && manifest.chapters.isNotEmpty()) {
                    Log.i(LOG_TAG, "Tier-2 Cinema Stem ACTIVE: ${manifest.voiceLabel} (${manifest.chapters.size} chapters, QC=${manifest.qcScorePct}%)")
                    activeCinemaManifest = manifest
                    jitProbeJob?.cancel()
                    jitPrefetchJob?.cancel()
                    // Stop Tier-1 on-device TTS cleanly so Tier-2 studio stem takes exclusive audio output!
                    stopActiveSpeech(clearQueue = true)
                    publishStatus()
                } else if (jitBaseUrl.isNotEmpty() && activeCinemaManifest == null) {
                    // No pre-rendered Tier-2 stem for this movie -> auto-wake Colab T4 Realtime JIT!
                    probeOrWarmJitGatewayAsync(forceWarm = true)
                }
            } finally {
                tier2ProbeInFlight = false
            }
        }
    }

    private fun probeOrWarmJitGatewayAsync(forceWarm: Boolean) {
        val base = jitBaseUrl
        if (base.isEmpty() || activeCinemaManifest != null || mode == AiDubbingMode.OFF) return
        if (jitProbeJob?.isActive == true) return
        jitLastPollMs = System.currentTimeMillis()
        jitProbeJob = scope.launch(Dispatchers.IO) {
            val endpoint = if (forceWarm) "$base/warm" else "$base/health"
            val req = if (forceWarm) {
                Request.Builder().url(endpoint).post("".toRequestBody(jsonMediaType)).build()
            } else {
                Request.Builder().url(endpoint).get().build()
            }
            val parsed = runCatching {
                dubHttpClient.newCall(req).execute().use { resp ->
                    val raw = readBoundedUtf8(resp.body, maxBytes = 32 * 1024).orEmpty()
                    JitProtocolParser.parseWarmResponse(resp.code, raw)
                }
            }.getOrNull()
            if (mode == AiDubbingMode.OFF || activeCinemaManifest != null) return@launch
            if (parsed == null) {
                // Unreachable (e.g., outside Home LAN or gateway down) -> fall back silently to Tier-1
                if (jitState != JitGatewayState.WARM) {
                    jitState = JitGatewayState.UNREACHABLE
                    jitWakeStartedMs = 0L
                    publishStatus()
                }
                return@launch
            }
            jitMaleVoiceLabel = parsed.maleVoice
            jitFemaleVoiceLabel = parsed.femaleVoice
            when (parsed.state) {
                JitGatewayState.WARM -> {
                    val wasNotWarm = jitState != JitGatewayState.WARM
                    jitState = JitGatewayState.WARM
                    jitEtaSec = 0
                    jitWakeStartedMs = 0L
                    jitErrorCount = 0
                    if (wasNotWarm) {
                        Log.i(LOG_TAG, "Tier-0 Realtime GPU JIT WARM -> ${parsed.maleVoice}/${parsed.femaleVoice} 48kHz!")
                        stopActiveSpeech(clearQueue = true)
                        realignCursorToPosition(latestShiftedPosMs)
                    }
                }
                JitGatewayState.WAKING -> {
                    if (jitWakeStartedMs == 0L) jitWakeStartedMs = System.currentTimeMillis()
                    val elapsedSec = ((System.currentTimeMillis() - jitWakeStartedMs) / 1000L).toInt()
                    if (elapsedSec > JIT_WAKE_TIMEOUT_SEC) {
                        Log.w(LOG_TAG, "JIT wake exceeded ${JIT_WAKE_TIMEOUT_SEC}s -> falling back cleanly to Tier-1")
                        jitState = JitGatewayState.ERROR
                    } else {
                        jitState = JitGatewayState.WAKING
                        jitEtaSec = parsed.etaSec
                    }
                }
                JitGatewayState.ERROR -> {
                    jitErrorCount++
                    Log.w(LOG_TAG, "JIT gateway error #$jitErrorCount: ${parsed.error}")
                    jitState = if (jitErrorCount >= 2) JitGatewayState.ERROR else JitGatewayState.COLD
                    jitWakeStartedMs = 0L
                }
                JitGatewayState.COLD -> {
                    jitState = JitGatewayState.COLD
                    jitEtaSec = parsed.etaSec
                }
                else -> Unit
            }
            publishStatus()
        }
    }

    private fun fetchCinemaManifest(url: String): CinemaStemManifest? {
        val req = Request.Builder().url(url).get().build()
        dubHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = readBoundedUtf8(resp.body, maxBytes = 512 * 1024) ?: return null
            val obj = HttpClient.json.parseToJsonElement(raw).jsonObject
            if (obj["available"]?.jsonPrimitive?.booleanOrNull != true) return null
            val imdb = obj["imdbId"]?.jsonPrimitive?.contentOrNull ?: return null
            val ep = obj["episode"]?.jsonPrimitive?.intOrNull ?: 1
            val voice = obj["voice"]?.jsonPrimitive?.contentOrNull ?: "male"
            val label = obj["voiceLabel"]?.jsonPrimitive?.contentOrNull?.ifBlank { "★ Thuyết Minh Rạp (48kHz)" }
                ?: "★ Thuyết Minh Rạp (48kHz)"
            val chSec = obj["chapterDurationSec"]?.jsonPrimitive?.intOrNull ?: 300
            val qc = obj["qcScorePct"]?.jsonPrimitive?.floatOrNull ?: 99f
            val chArr = obj["chapters"]?.jsonArray ?: return null
            val chapters = chArr.mapNotNull { el ->
                val c = el.jsonObject
                val idx = c["index"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val start = c["startMs"]?.jsonPrimitive?.longOrNull ?: (idx.toLong() * chSec * 1_000L)
                val dur = c["durationMs"]?.jsonPrimitive?.longOrNull ?: (chSec * 1_000L)
                val chUrl = c["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val fbUrl = c["fallbackUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
                CinemaStemChapter(idx, start, dur, chUrl, fbUrl)
            }
            if (chapters.isEmpty()) return null
            val winArr = obj["speechWindows"]?.jsonArray
            val flatWins = if (winArr != null && winArr.isNotEmpty()) {
                LongArray(winArr.size * 2).also { arr ->
                    for (i in winArr.indices) {
                        val pair = winArr[i].jsonArray
                        arr[i * 2] = pair.getOrNull(0)?.jsonPrimitive?.longOrNull ?: 0L
                        arr[i * 2 + 1] = pair.getOrNull(1)?.jsonPrimitive?.longOrNull ?: 0L
                    }
                }
            } else LongArray(0)
            return CinemaStemManifest(imdb, ep, voice, label, chSec, qc, chapters, flatWins)
        }
    }

    private fun tickTier2CinemaStem(
        manifest: CinemaStemManifest,
        shiftedPosMs: Long,
        isPlaying: Boolean,
        playbackSpeed: Float,
        nowMs: Long,
        dtMs: Long,
        onApplyPlayerVolume: (Float) -> Unit
    ) {
        val targetCh = manifest.chapterForPosition(shiftedPosMs)
        val speakingWindow = isPlaying && manifest.isSpeakingAt(shiftedPosMs)
        if (speakingWindow) {
            isSpeakingNow = true
            speechStartedEpochMs = nowMs
        } else if (isSpeakingNow) {
            isSpeakingNow = false
            lastSpeechEndedEpochMs = nowMs
        }

        val targetVol = if (!isPlaying) {
            1.0f
        } else {
            AiDubbingEngine.computeDuckTargetVolume(
                isSpeaking = speakingWindow,
                lastSpeechEndedMs = lastSpeechEndedEpochMs,
                nowMs = nowMs,
                duckFloor = duckLevel.duckVolume
            )
        }
        val steppedVol = AiDubbingEngine.stepVolumeRamp(currentDuckVolume, targetVol, dtMs)
        if (abs(steppedVol - currentDuckVolume) >= 0.008f) {
            currentDuckVolume = steppedVol
            onApplyPlayerVolume(steppedVol)
        }

        if (targetCh == null) {
            pauseCinemaPlayerOnly()
            return
        }

        val targetLocalMs = (shiftedPosMs - targetCh.startMs).coerceIn(0L, targetCh.durationMs)

        // Prefetch next 5-minute chapter when within 60 seconds of chapter boundary -> gapless transition!
        val remainInChMs = (targetCh.startMs + targetCh.durationMs) - shiftedPosMs
        if (remainInChMs in 1L..60_000L) {
            val nextCh = manifest.chapters.firstOrNull { it.index == targetCh.index + 1 }
            if (nextCh != null) prefetchCinemaChapterAsync(manifest, nextCh)
        }

        if (cinemaChapterIndexLoaded != targetCh.index) {
            if (cinemaChapterLoadingIdx != targetCh.index && nowMs >= cinemaChapterRetryAfterMs) {
                loadAndPlayCinemaChapter(manifest, targetCh, targetLocalMs, isPlaying, playbackSpeed)
            } else if (nowMs < cinemaChapterRetryAfterMs && currentDuckVolume < 0.99f) {
                onApplyPlayerVolume(1.0f)
                currentDuckVolume = 1.0f
            }
            return
        }

        synchronized(cinemaPlayerLock) {
            val mp = cinemaMediaPlayer ?: return
            if (!cinemaMediaPlayerPrepared) return
            if (!isPlaying) {
                if (runCatching { mp.isPlaying }.getOrDefault(false)) {
                    runCatching { mp.pause() }
                }
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && abs(playbackSpeed - lastCinemaSpeedApplied) > 0.03f) {
                runCatching {
                    mp.playbackParams = mp.playbackParams.setSpeed(playbackSpeed.coerceIn(0.5f, 2.0f))
                    lastCinemaSpeedApplied = playbackSpeed
                }
            }
            val mpDur = runCatching { mp.duration.toLong() }.getOrDefault(targetCh.durationMs)
            val nearChapterEnd = mpDur > 1_000L && targetLocalMs >= (mpDur - 650L)
            if (!runCatching { mp.isPlaying }.getOrDefault(false)) {
                if (!nearChapterEnd && (nowMs - lastCinemaSeekCorrectionMs) > 600L) {
                    runCatching {
                        mp.seekTo(targetLocalMs.toInt())
                        mp.start()
                        lastCinemaSeekCorrectionMs = nowMs
                    }
                }
                return
            }
            val mpPos = runCatching { mp.currentPosition.toLong() }.getOrDefault(targetLocalMs)
            if (abs(mpPos - targetLocalMs) > 280L && (nowMs - lastCinemaSeekCorrectionMs) > 1_200L) {
                runCatching { mp.seekTo(targetLocalMs.toInt()) }
                lastCinemaSeekCorrectionMs = nowMs
            }
        }
    }

    private fun cinemaCacheKey(manifest: CinemaStemManifest, ch: CinemaStemChapter): String =
        "${manifest.imdbId}_ep${manifest.episode}_${manifest.voice}_ch${ch.index}"

    private fun downloadCinemaChapterFile(manifest: CinemaStemManifest, ch: CinemaStemChapter): File? {
        val key = cinemaCacheKey(manifest, ch)
        cinemaChapterCache[key]?.takeIf { it.isFile && it.length() > 1_024L }?.let { return it }
        val outFile = File(audioCacheDir, "cinema_$key.ogg")
        if (outFile.isFile && outFile.length() > 1_024L) {
            cinemaChapterCache[key] = outFile
            return outFile
        }
        val urls = listOf(ch.url, ch.fallbackUrl).filter { it.isNotBlank() }
        for (u in urls) {
            val bytes = runCatching {
                val req = Request.Builder().url(u).get().build()
                dubHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else readBoundedBytes(resp.body, maxBytes = 8 * 1024 * 1024)
                }
            }.getOrNull()
            if (bytes != null && bytes.size > 1_024) {
                val tmp = File(audioCacheDir, ".tmp_cinema_${System.nanoTime()}.ogg")
                runCatching {
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(outFile)) {
                        outFile.writeBytes(bytes)
                        tmp.delete()
                    }
                    cinemaChapterCache[key] = outFile
                    return outFile
                }
            }
        }
        return null
    }

    private fun prefetchCinemaChapterAsync(manifest: CinemaStemManifest, ch: CinemaStemChapter) {
        val key = cinemaCacheKey(manifest, ch)
        if (cinemaChapterCache[key]?.isFile == true) return
        if (cinemaPrefetchJob?.isActive == true) return
        cinemaPrefetchJob = scope.launch(Dispatchers.IO) {
            downloadCinemaChapterFile(manifest, ch)
        }
    }

    private fun loadAndPlayCinemaChapter(
        manifest: CinemaStemManifest,
        ch: CinemaStemChapter,
        initialSeekMs: Long,
        shouldPlay: Boolean,
        playbackSpeed: Float
    ) {
        cinemaChapterLoadingIdx = ch.index
        cinemaChapterJob?.cancel()
        cinemaChapterJob = scope.launch(Dispatchers.IO) {
            val file = downloadCinemaChapterFile(manifest, ch)
            if (file == null || activeCinemaManifest !== manifest || mode == AiDubbingMode.OFF) {
                if (file == null && activeCinemaManifest === manifest) {
                    cinemaChapterConsecutiveFails++
                    cinemaChapterRetryAfterMs = System.currentTimeMillis() + 8_000L
                    Log.w(LOG_TAG, "Tier-2 chapter #${ch.index} fetch failed (count=$cinemaChapterConsecutiveFails)")
                    if (cinemaChapterConsecutiveFails >= 3) {
                        // Graceful fallback to Tier-1 on-device dubbing if edge is unreachable
                        Log.w(LOG_TAG, "Tier-2 failed 3x -> falling back cleanly to Tier-1 on-device dubbing")
                        stopCinemaStemPlayer(clearManifest = true)
                        publishStatus()
                    }
                }
                if (cinemaChapterLoadingIdx == ch.index) cinemaChapterLoadingIdx = -1
                return@launch
            }
            cinemaChapterConsecutiveFails = 0
            cinemaChapterRetryAfterMs = 0L
            withContext(Dispatchers.Main) {
                if (activeCinemaManifest !== manifest || mode == AiDubbingMode.OFF) {
                    cinemaChapterLoadingIdx = -1
                    return@withContext
                }
                synchronized(cinemaPlayerLock) {
                    releaseCinemaPlayerLocked()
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
                            synchronized(cinemaPlayerLock) {
                                if (cinemaMediaPlayer !== prepared || activeCinemaManifest !== manifest || mode == AiDubbingMode.OFF) {
                                    runCatching { prepared.release() }
                                    return@setOnPreparedListener
                                }
                                cinemaMediaPlayerPrepared = true
                                cinemaChapterIndexLoaded = ch.index
                                cinemaChapterLoadingIdx = -1
                                val liveTarget = (latestShiftedPosMs - ch.startMs).coerceIn(0L, ch.durationMs)
                                runCatching { prepared.seekTo(liveTarget.toInt()) }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && abs(playbackSpeed - 1.0f) > 0.03f) {
                                    runCatching {
                                        prepared.playbackParams = prepared.playbackParams.setSpeed(playbackSpeed.coerceIn(0.5f, 2.0f))
                                        lastCinemaSpeedApplied = playbackSpeed
                                    }
                                }
                                if (shouldPlay && isPlaybackActive) {
                                    runCatching { prepared.start() }
                                }
                                lastCinemaSeekCorrectionMs = System.currentTimeMillis()
                                publishStatus()
                            }
                        }
                        mp.setOnErrorListener { _, _, _ ->
                            synchronized(cinemaPlayerLock) {
                                cinemaMediaPlayerPrepared = false
                                cinemaChapterIndexLoaded = -1
                                cinemaChapterLoadingIdx = -1
                            }
                            true
                        }
                        cinemaMediaPlayer = mp
                        mp.prepareAsync()
                    } catch (_: Throwable) {
                        runCatching { mp.release() }
                        cinemaMediaPlayer = null
                        cinemaChapterLoadingIdx = -1
                    }
                }
            }
        }
    }

    private fun pauseCinemaPlayerOnly() {
        synchronized(cinemaPlayerLock) {
            cinemaMediaPlayer?.let { mp ->
                if (cinemaMediaPlayerPrepared && runCatching { mp.isPlaying }.getOrDefault(false)) {
                    runCatching { mp.pause() }
                }
            }
        }
    }

    private fun stopCinemaStemPlayer(clearManifest: Boolean) {
        if (clearManifest) {
            cinemaProbeJob?.cancel()
            cinemaChapterConsecutiveFails = 0
            cinemaChapterRetryAfterMs = 0L
        }
        cinemaChapterJob?.cancel()
        cinemaPrefetchJob?.cancel()
        synchronized(cinemaPlayerLock) {
            releaseCinemaPlayerLocked()
        }
        cinemaChapterIndexLoaded = -1
        cinemaChapterLoadingIdx = -1
        cinemaMediaPlayerPrepared = false
        if (clearManifest) {
            activeCinemaManifest = null
        }
    }

    private fun releaseCinemaPlayerLocked() {
        cinemaMediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.reset()
                mp.release()
            }
        }
        cinemaMediaPlayer = null
        cinemaMediaPlayerPrepared = false
    }

    private fun ensurePlaybackActorRunning() {
        if (playbackActorJob?.isActive == true) return
        playbackActorJob = scope.launch(Dispatchers.IO) {
            for ((gen, seg) in speechQueueChannel) {
                if (!isActive) break
                if (gen != playbackGeneration.get() || mode == AiDubbingMode.OFF || !isPlaybackActive) {
                    continue
                }
                if (debtLedger.shouldDropUnstartedSegment(seg, latestShiftedPosMs)) {
                    Log.i(LOG_TAG, "Skipping severely stale unstarted cue #${seg.cueIndex} (late=${latestShiftedPosMs - seg.startMs}ms)")
                    continue
                }
                playSegmentBlockingOnActor(gen, seg)
            }
        }
    }

    private fun ensureAndroidTtsInitialized() {
        if (androidTts != null) return
        initTtsEngine(preferredPackage = GOOGLE_TTS_PACKAGE)
    }

    private fun initTtsEngine(preferredPackage: String?) {
        runCatching {
            val listener = TextToSpeech.OnInitListener { initStatus ->
                if (initStatus == TextToSpeech.SUCCESS) {
                    val tts = androidTts ?: return@OnInitListener
                    val viLocale = Locale("vi", "VN")
                    val res = tts.setLanguage(viLocale)
                    val ok = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
                    androidTtsReady = ok
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            if (utteranceId != null && !utteranceId.startsWith(SYNTH_PREFIX)) {
                                isSpeakingNow = true
                                publishStatus()
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            if (utteranceId != null && utteranceId.startsWith(SYNTH_PREFIX)) {
                                synthWaiters.remove(utteranceId)?.complete(true)
                            } else {
                                isSpeakingNow = false
                                lastSpeechEndedEpochMs = System.currentTimeMillis()
                                publishStatus()
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (utteranceId != null && utteranceId.startsWith(SYNTH_PREFIX)) {
                                synthWaiters.remove(utteranceId)?.complete(false)
                            } else {
                                isSpeakingNow = false
                                lastSpeechEndedEpochMs = System.currentTimeMillis()
                                publishStatus()
                            }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            if (utteranceId != null && utteranceId.startsWith(SYNTH_PREFIX)) {
                                synthWaiters.remove(utteranceId)?.complete(false)
                            } else {
                                isSpeakingNow = false
                                lastSpeechEndedEpochMs = System.currentTimeMillis()
                                publishStatus()
                            }
                        }
                    })
                    if (ok) {
                        probeVietnameseVoicesLive(tts)
                    } else if (preferredPackage != null) {
                        // Retry with default system TTS if Google TTS lacked vi-VN data
                        runCatching { tts.shutdown() }
                        androidTts = null
                        initTtsEngine(preferredPackage = null)
                        return@OnInitListener
                    }
                    publishStatus()
                } else if (preferredPackage != null) {
                    runCatching { androidTts?.shutdown() }
                    androidTts = null
                    initTtsEngine(preferredPackage = null)
                }
            }
            androidTts = if (preferredPackage != null) {
                TextToSpeech(appContext, listener, preferredPackage)
            } else {
                TextToSpeech(appContext, listener)
            }
        }
    }

    /**
     * Live Voice Prober (Muse architecture rule):
     * Never trusts `tts.voices` blindly — actually synthesizes `"Xin chào."` into a real WAV file,
     * validates the RIFF/WAVE PCM header + synthesis latency, and locks in verified native Vietnamese
     * Male & Female voices (avoiding ugly pitch-shifted fakes whenever a native voice exists!).
     */
    private fun probeVietnameseVoicesLive(tts: TextToSpeech) {
        if (voiceProbeJob?.isActive == true) return
        voiceProbeJob = scope.launch(Dispatchers.IO) {
            val allVoices = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    tts.voices?.filter { v ->
                        v.locale?.language.equals("vi", ignoreCase = true) &&
                            !v.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                    }.orEmpty()
                } else emptyList()
            }.getOrDefault(emptyList())

            val sorted = allVoices.sortedWith(
                compareBy<Voice> { if (it.isNetworkConnectionRequired) 1 else 0 }
                    .thenByDescending { it.quality }
                    .thenBy { it.latency }
            )
            val maleCandidates = sorted.filter { AiDubbingEngine.classifyVietnameseVoiceGender(it.name) == "male" }
            val femaleCandidates = sorted.filter { AiDubbingEngine.classifyVietnameseVoiceGender(it.name) == "female" }
            val fallbackCandidates = sorted.filter { AiDubbingEngine.classifyVietnameseVoiceGender(it.name) == "neutral" }

            Log.i(
                LOG_TAG,
                "Probing ${sorted.size} VI voices (male=${maleCandidates.size}, female=${femaleCandidates.size})"
            )

            suspend fun probeFirstWorking(candidates: List<Voice>): Voice? {
                for (v in candidates.take(3)) {
                    val tmpFile = File(audioCacheDir, ".probe_${v.name.hashCode()}.wav")
                    val ok = synthesizeWavFileLocked(
                        tts = tts,
                        text = "Xin chào.",
                        voiceObj = v,
                        speechRate = 1.0f,
                        pitch = 1.0f,
                        outFile = tmpFile,
                        timeoutMs = 2_400L
                    )
                    val validWav = ok && tmpFile.isFile && tmpFile.length() > 3_500L &&
                        runCatching { PcmWavPadder.parseWav(tmpFile.readBytes()) != null }.getOrDefault(false)
                    runCatching { tmpFile.delete() }
                    if (validWav) {
                        Log.i(LOG_TAG, "Verified native VI voice: ${v.name} (net=${v.isNetworkConnectionRequired}, q=${v.quality})")
                        return v
                    }
                }
                return null
            }

            val vMale = probeFirstWorking(maleCandidates)
            val vFemale = probeFirstWorking(femaleCandidates) ?: probeFirstWorking(fallbackCandidates)
            verifiedMaleVoice = vMale
            verifiedFemaleVoice = vFemale

            // Verify WAV synthesis even when device has only default engine voice
            if (vMale != null || vFemale != null) {
                wavPipelineVerified = true
                val isNet = (vMale ?: vFemale)?.isNetworkConnectionRequired == true
                ttsEngineDescription = if (isNet) "Google Neural VI (60ms PCM)" else "Google Local VI (60ms PCM)"
            } else {
                val defaultProbe = File(audioCacheDir, ".probe_default.wav")
                val ok = synthesizeWavFileLocked(
                    tts = tts,
                    text = "Xin chào.",
                    voiceObj = null,
                    speechRate = 1.0f,
                    pitch = 1.0f,
                    outFile = defaultProbe,
                    timeoutMs = 2_400L
                )
                val valid = ok && defaultProbe.isFile && defaultProbe.length() > 3_500L &&
                    runCatching { PcmWavPadder.parseWav(defaultProbe.readBytes()) != null }.getOrDefault(false)
                runCatching { defaultProbe.delete() }
                wavPipelineVerified = valid
                ttsEngineDescription = if (valid) "Google TTS VI (60ms PCM)" else "Android TTS VI"
            }
            publishStatus()
        }
    }

    private suspend fun synthesizeWavFileLocked(
        tts: TextToSpeech,
        text: String,
        voiceObj: Voice?,
        speechRate: Float,
        pitch: Float,
        outFile: File,
        timeoutMs: Long = 3_800L
    ): Boolean = ttsSynthMutex.withLock {
        val uttId = "${SYNTH_PREFIX}${System.nanoTime()}"
        val waiter = CompletableDeferred<Boolean>()
        synthWaiters[uttId] = waiter
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && voiceObj != null) {
                runCatching { tts.voice = voiceObj }
            }
            runCatching { tts.setSpeechRate(speechRate.coerceIn(0.85f, 1.80f)) }
            runCatching { tts.setPitch(pitch.coerceIn(0.88f, 1.12f)) }

            val params = Bundle()
            val rc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                tts.synthesizeToFile(text, params, outFile, uttId)
            } else {
                TextToSpeech.ERROR
            }
            if (rc != TextToSpeech.SUCCESS) {
                synthWaiters.remove(uttId)
                return@withLock false
            }
            val finished = withTimeoutOrNull(timeoutMs) { waiter.await() }
            if (finished == null) {
                // Timed out -> stop stuck engine synthesis BEFORE releasing mutex so next call never collides!
                runCatching { tts.stop() }
                return@withLock false
            }
            finished == true
        } catch (_: Throwable) {
            false
        } finally {
            synthWaiters.remove(uttId)
        }
    }

    private fun resolveVoiceAndPitch(requestedGender: String): Pair<Voice?, Float> {
        return if (requestedGender == "male") {
            val nativeMale = verifiedMaleVoice
            if (nativeMale != null) {
                nativeMale to 1.0f // Real native Vietnamese male voice -> ZERO pitch distortion!
            } else {
                // Gentle -1.0 semitone warmth if device only has 1 female voice (never harsh 0.86f!)
                verifiedFemaleVoice to 0.93f
            }
        } else {
            val nativeFemale = verifiedFemaleVoice
            if (nativeFemale != null) {
                nativeFemale to 1.0f
            } else {
                verifiedMaleVoice to 1.04f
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
        if (src.request(maxBytes.toLong() + 1L)) return null
        return src.readByteArray()
    }

    private fun readBoundedUtf8(body: okhttp3.ResponseBody?, maxBytes: Int): String? {
        val bytes = readBoundedBytes(body, maxBytes) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    fun onSeekOrEpisodeReset(onRestoreVolume: () -> Unit) {
        stopActiveSpeech(clearQueue = true)
        stopCinemaStemPlayer(clearManifest = false)
        jitPrefetchJob?.cancel()
        prefetchJob?.cancel()
        compiledSegments = emptyList()
        compiledSourceSig = 0L
        nextEnqueueIdx = 0
        lastEnqueuedEndMs = 0L
        lastSpokenEmbeddedText = ""
        lastPlaybackPosMs = -1L
        lastPrefetchEpochMs = 0L
        debtLedger.reset()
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
        val dtMs = if (lastTickEpochMs > 0L) (nowMs - lastTickEpochMs).coerceIn(20L, 300L) else 65L
        lastTickEpochMs = nowMs
        currentPlaybackSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)

        // Safety watchdog: never allow movie volume to remain stuck ducked if audio stalls
        if (isSpeakingNow && speechStartedEpochMs > 0L && (nowMs - speechStartedEpochMs) > speechMaxDurationMs) {
            stopActiveSpeech(clearQueue = true)
        }

        val shiftedPosMs = (rawPositionMs - subtitleOffsetMs).coerceAtLeast(0L)
        latestShiftedPosMs = shiftedPosMs
        isPlaybackActive = isPlaying

        // Tier-2 ★ Thuyết Minh Rạp 48kHz Opus Stem takes priority when available for this movie!
        val cinemaManifest = activeCinemaManifest
        if (cinemaManifest != null) {
            tickTier2CinemaStem(
                manifest = cinemaManifest,
                shiftedPosMs = shiftedPosMs,
                isPlaying = isPlaying,
                playbackSpeed = currentPlaybackSpeed,
                nowMs = nowMs,
                dtMs = dtMs,
                onApplyPlayerVolume = onApplyPlayerVolume
            )
            return
        }

        if (!isPlaying) {
            if (isSpeakingNow) {
                stopActiveSpeech(clearQueue = true)
                realignCursorToPosition(shiftedPosMs)
            }
            val nextVol = AiDubbingEngine.stepVolumeRamp(currentDuckVolume, 1.0f, dtMs)
            if (abs(nextVol - currentDuckVolume) >= 0.008f) {
                currentDuckVolume = nextVol
                onApplyPlayerVolume(nextVol)
            }
            return
        }

        // Detect manual seek jumps (> 2.2s jump backward or forward) -> flush & re-align cleanly
        if (lastPlaybackPosMs >= 0L && abs(shiftedPosMs - lastPlaybackPosMs) > 2_200L) {
            stopActiveSpeech(clearQueue = true)
            debtLedger.reset()
            lastSpokenEmbeddedText = ""
            lastPrefetchEpochMs = 0L
            realignCursorToPosition(shiftedPosMs)
        }
        lastPlaybackPosMs = shiftedPosMs

        // Smooth cinema ducking ramp (80ms down / 350ms hold / 280ms smooth swell-back)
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

        if (nowMs - lastRelayProbeMs > 60_000L) {
            probeRelayHealthAsync()
        }
        if (jitBaseUrl.isNotEmpty()) {
            when (jitState) {
                JitGatewayState.WAKING -> {
                    if (nowMs - jitLastPollMs > 4_500L) probeOrWarmJitGatewayAsync(forceWarm = true)
                    // Anti-Mood-Drop UX: keep original movie audio + subtitles playing cleanly while
                    // Colab T4 wakes — NEVER flash robotic Google TTS and swap voices mid-movie!
                    if (currentDuckVolume < 0.99f) {
                        currentDuckVolume = 1.0f
                        onApplyPlayerVolume(1.0f)
                    }
                    return
                }
                JitGatewayState.UNKNOWN -> {
                    if (!tier2ProbeInFlight && nowMs - jitLastPollMs > 8_000L) probeOrWarmJitGatewayAsync(forceWarm = true)
                }
                JitGatewayState.UNREACHABLE, JitGatewayState.ERROR -> {
                    // Retry silently every 90s in case user returns to LAN or Colab recovers
                    if (!tier2ProbeInFlight && nowMs - jitLastPollMs > 90_000L) probeOrWarmJitGatewayAsync(forceWarm = false)
                }
                JitGatewayState.COLD -> {
                    if (!tier2ProbeInFlight && nowMs - jitLastPollMs > 12_000L) probeOrWarmJitGatewayAsync(forceWarm = true)
                }
                JitGatewayState.WARM -> Unit
            }
        }

        if (aiController.hasLoadedExternalCues()) {
            ensureScriptCompiled(aiController, activeMode, shiftedPosMs)

            // Lookahead pre-synthesis (+22s ahead, 4 utterances) into local WAV / LAN cache
            if (nowMs - lastPrefetchEpochMs > 1_600L && compiledSegments.isNotEmpty()) {
                lastPrefetchEpochMs = nowMs
                scheduleLookaheadPrefetch(shiftedPosMs)
            }

            // Non-preemptive FIFO scheduling: pre-trigger 80ms early so 60ms PCM pad aligns with first word!
            while (nextEnqueueIdx < compiledSegments.size) {
                val seg = compiledSegments[nextEnqueueIdx]
                if (seg.startMs > shiftedPosMs + PRE_TRIGGER_MS) break
                if (debtLedger.shouldDropUnstartedSegment(seg, shiftedPosMs)) {
                    nextEnqueueIdx++
                    continue
                }
                val boostedRate = (seg.ratePct + debtLedger.debtRateBoostPct())
                    .coerceIn(0, AiDubbingEngine.MAX_NATURAL_RATE_PCT)
                val readySeg = if (boostedRate != seg.ratePct) {
                    seg.copy(
                        ratePct = boostedRate,
                        key = AiDubbingEngine.computeSegmentKey(seg.text, seg.voice, boostedRate)
                    )
                } else seg
                // Only advance cursor if queue accepted segment (prevents silent drop if channel full!)
                if (!speechQueueChannel.trySend(playbackGeneration.get() to readySeg).isSuccess) {
                    break
                }
                nextEnqueueIdx++
                if (lastEnqueuedEndMs > 0L && seg.startMs > lastEnqueuedEndMs) {
                    debtLedger.onQuietGapElapsed(seg.startMs - lastEnqueuedEndMs)
                }
                lastEnqueuedEndMs = seg.endMs
            }
        } else {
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
                val rate = AiDubbingEngine.computeSmartRatePct(cleaned, 3_500L, currentPlaybackSpeed)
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
                speechQueueChannel.trySend(playbackGeneration.get() to seg)
            }
        }
    }

    private fun ensureScriptCompiled(
        aiController: AiSubtitleController,
        activeMode: AiDubbingMode,
        currentPosMs: Long
    ) {
        val snapshot = aiController.getCuesSnapshot()
        if (snapshot.isEmpty()) return
        // Fast O(N) content+timing+speed signature so any translation/timing/speed edit recompiles cleanly
        var viCount = 0L
        val speedBucket = (currentPlaybackSpeed * 10f).roundToInt().toLong()
        var hashAcc = snapshot.size.toLong() * 31L + activeMode.ordinal.toLong() * 17L + speedBucket
        for (c in snapshot) {
            if (c.viText.isNotBlank()) {
                viCount++
                hashAcc = hashAcc * 131L + c.index.toLong() + (c.startMs xor c.endMs) + c.viText.hashCode().toLong()
            }
        }
        val sig = (viCount shl 32) xor hashAcc
        if (sig == compiledSourceSig && compiledSegments.isNotEmpty()) return

        compiledSourceSig = sig
        val prevCursorEnd = compiledSegments.getOrNull(nextEnqueueIdx - 1)?.endMs ?: currentPosMs
        compiledSegments = AiDubbingEngine.compileUtterances(
            cues = snapshot.asList(),
            mode = activeMode,
            playbackSpeed = currentPlaybackSpeed
        )
        realignCursorToPosition(if (nextEnqueueIdx == 0) currentPosMs else maxOf(currentPosMs, prevCursorEnd))
    }

    private fun realignCursorToPosition(positionMs: Long) {
        var idx = 0
        while (idx < compiledSegments.size && compiledSegments[idx].endMs < positionMs - 250L) {
            idx++
        }
        nextEnqueueIdx = idx
    }

    private fun scheduleLookaheadPrefetch(positionMs: Long) {
        // Tier-0 Realtime Colab T4 JIT batch prefetch (+28s ahead, up to 10 Opus 48kHz clips!)
        if (jitState == JitGatewayState.WARM && jitBaseUrl.isNotEmpty()) {
            if (jitPrefetchJob?.isActive == true) return
            val startIdx = nextEnqueueIdx.coerceIn(0, compiledSegments.size)
            val endBound = positionMs + 28_000L
            val toFetch = ArrayList<DubSegment>(10)
            var idx = startIdx
            while (idx < compiledSegments.size && toFetch.size < 10) {
                val seg = compiledSegments[idx++]
                if (seg.startMs > endBound) break
                val jitKey = "jit_${seg.key}"
                if (jitOpusFiles[seg.key]?.isFile == true || inflightKeys.contains(jitKey)) continue
                toFetch.add(seg)
            }
            if (toFetch.isNotEmpty()) {
                val tracked = toFetch.map { "jit_${it.key}" }
                tracked.forEach { inflightKeys.add(it) }
                jitPrefetchJob = scope.launch(Dispatchers.IO) {
                    try {
                        fetchJitBatch(toFetch)
                    } finally {
                        tracked.forEach { inflightKeys.remove(it) }
                    }
                }
            }
            return
        }

        if (prefetchJob?.isActive == true) return
        val startIdx = nextEnqueueIdx.coerceIn(0, compiledSegments.size)
        val endBound = positionMs + 24_000L
        val toPrepare = ArrayList<DubSegment>(4)
        var i = startIdx
        while (i < compiledSegments.size && toPrepare.size < 4) {
            val seg = compiledSegments[i++]
            if (seg.startMs > endBound) break
            val (voiceObj, pitch) = resolveVoiceAndPitch(seg.voice)
            val wavKey = localWavCacheKey(seg, voiceObj, pitch)
            if (wavCacheFiles[wavKey]?.isFile == true || relayMp3Files[seg.key]?.isFile == true) continue
            if (inflightKeys.contains(wavKey)) continue
            toPrepare.add(seg)
        }
        if (toPrepare.isEmpty()) return

        val trackedKeys = toPrepare.map { seg ->
            val (v, p) = resolveVoiceAndPitch(seg.voice)
            localWavCacheKey(seg, v, p)
        }
        trackedKeys.forEach { inflightKeys.add(it) }
        prefetchJob = scope.launch(Dispatchers.IO) {
            try {
                val tts = androidTts
                if (androidTtsReady && wavPipelineVerified && tts != null) {
                    // Primary Tier 1 ($0 server, 10,000+ TVs): pre-render native Google TTS WAVs locally!
                    for (seg in toPrepare) {
                        if (!isActive || mode == AiDubbingMode.OFF) break
                        ensureLocalTtsWav(tts, seg)
                    }
                    trimDiskCacheIfNeeded()
                    publishStatus()
                } else if (relayAvailable) {
                    // Fallback for bare AOSP boxes without Google VN TTS: batch-fetch from Note 8 LAN relay
                    prefetchFromLanRelay(toPrepare)
                }
            } finally {
                trackedKeys.forEach { inflightKeys.remove(it) }
            }
        }
    }

    private fun fetchJitBatch(toFetch: List<DubSegment>): Boolean {
        val base = jitBaseUrl
        if (base.isEmpty() || toFetch.isEmpty()) return false
        return runCatching {
            val payload = buildJsonObject {
                put("items", buildJsonArray {
                    for (seg in toFetch) {
                        add(buildJsonObject {
                            put("id", seg.key)
                            put("text", seg.text)
                            put("voice", seg.voice)
                        })
                    }
                })
            }.toString()
            val req = Request.Builder()
                .url("$base/dub-jit")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
            jitBatchHttpClient.newCall(req).execute().use { resp ->
                if (resp.code == 202) {
                    jitState = JitGatewayState.WAKING
                    if (jitWakeStartedMs == 0L) jitWakeStartedMs = System.currentTimeMillis()
                    publishStatus()
                    return@use false
                }
                if (!resp.isSuccessful) return@use false
                val raw = readBoundedUtf8(resp.body, maxBytes = 4 * 1024 * 1024) ?: return@use false
                val root = HttpClient.json.parseToJsonElement(raw).jsonObject
                val results: JsonArray = root["results"]?.jsonArray ?: return@use false
                var saved = 0
                for (el in results) {
                    val obj: JsonObject = el.jsonObject
                    val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull == true
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
                    val b64 = obj["audioBase64"]?.jsonPrimitive?.contentOrNull ?: continue
                    if (!ok || b64.isEmpty() || b64.length > 400_000) continue
                    val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: continue
                    if (bytes.size !in 65..290_000) continue
                    val safeName = "jit_" + AiSubtitleEngine.sha256Hex(id).take(24) + ".ogg"
                    val outFile = File(audioCacheDir, safeName)
                    val tmp = File(audioCacheDir, ".$safeName.tmp")
                    runCatching {
                        tmp.writeBytes(bytes)
                        if (!tmp.renameTo(outFile)) {
                            outFile.writeBytes(bytes)
                            tmp.delete()
                        }
                        jitOpusFiles[id] = outFile
                        saved++
                    }
                }
                if (saved > 0) {
                    trimDiskCacheIfNeeded()
                    publishStatus()
                }
                saved > 0
            }
        }.getOrDefault(false)
    }

    private fun localWavCacheKey(seg: DubSegment, voiceObj: Voice?, pitch: Float): String {
        val speedBucket = (currentPlaybackSpeed * 10f).roundToInt()
        val voiceTag = voiceObj?.name ?: "default"
        val pitchBucket = (pitch * 100f).roundToInt()
        return "${seg.key}_s${speedBucket}_p${pitchBucket}_${voiceTag.hashCode()}"
    }

    private suspend fun ensureLocalTtsWav(tts: TextToSpeech, seg: DubSegment): File? {
        val (voiceObj, pitch) = resolveVoiceAndPitch(seg.voice)
        val cacheKey = localWavCacheKey(seg, voiceObj, pitch)
        wavCacheFiles[cacheKey]?.takeIf { it.isFile && it.length() > 1_024L }?.let { return it }
        val safeName = AiSubtitleEngine.sha256Hex(cacheKey).take(24) + ".wav"
        val outFile = File(audioCacheDir, safeName)
        val tmpFile = File(audioCacheDir, ".tmp_${System.nanoTime()}_$safeName")
        val rate = (currentPlaybackSpeed * (1.0f + seg.ratePct / 100f)).coerceIn(0.85f, 1.80f)
        val ok = synthesizeWavFileLocked(
            tts = tts,
            text = seg.text,
            voiceObj = voiceObj,
            speechRate = rate,
            pitch = pitch,
            outFile = tmpFile,
            timeoutMs = 4_000L
        )
        if (ok && tmpFile.isFile && tmpFile.length() > 1_024L) {
            if (!tmpFile.renameTo(outFile)) {
                runCatching { outFile.writeBytes(tmpFile.readBytes()) }
                runCatching { tmpFile.delete() }
            }
            wavCacheFiles[cacheKey] = outFile
            return outFile
        }
        runCatching { tmpFile.delete() }
        return null
    }

    private suspend fun prefetchFromLanRelay(toFetch: List<DubSegment>) {
        runCatching {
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
                        relayMp3Files[id] = outFile
                    }
                }
                trimDiskCacheIfNeeded()
                publishStatus()
            }
        }
    }

    /**
     * Executes on the single serialized playback actor coroutine (`Dispatchers.IO`).
     * Never preempts itself mid-sentence — completes every word cleanly unless user explicitly
     * pauses, seeks, or turns dubbing OFF (`gen != playbackGeneration.get()`).
     */
    private suspend fun playSegmentBlockingOnActor(gen: Long, seg: DubSegment) {
        if (gen != playbackGeneration.get() || mode == AiDubbingMode.OFF || !isPlaybackActive) return
        cancelActiveAudio.set(false)

        // Path 0 (REALTIME GPU JIT — Colab Pro T4 VieNeu-TTS v3 Turbo 48kHz Opus via Note 8 :8792)
        if (jitState == JitGatewayState.WARM) {
            val cachedJit = jitOpusFiles[seg.key]?.takeIf { it.isFile && it.length() > 64L }
            val jitFile = cachedJit ?: run {
                fetchJitBatch(listOf(seg))
                jitOpusFiles[seg.key]?.takeIf { it.isFile && it.length() > 64L }
            }
            if (gen != playbackGeneration.get() || !isPlaybackActive) return
            if (jitFile != null) {
                playMp3Blocking(gen, jitFile, seg)
                return
            }
            // If gateway just transitioned back to WAKING, keep mood intact (skip flashing Google TTS)
            if (jitState == JitGatewayState.WAKING) return
        }

        // Path 1 (PRIMARY — $0 server, 10,000+ TVs): Verified Google TTS WAV -> 60ms padded AudioTrack PCM16
        val tts = androidTts
        if (androidTtsReady && wavPipelineVerified && tts != null) {
            val (voiceObj, pitch) = resolveVoiceAndPitch(seg.voice)
            val cacheKey = localWavCacheKey(seg, voiceObj, pitch)
            val wavFile = wavCacheFiles[cacheKey]?.takeIf { it.isFile && it.length() > 1_024L }
                ?: ensureLocalTtsWav(tts, seg)
            if (gen != playbackGeneration.get() || !isPlaybackActive) return
            if (wavFile != null) {
                val parsed = runCatching { PcmWavPadder.parseWav(wavFile.readBytes()) }.getOrNull()
                if (parsed != null) {
                    val paddedPcm = PcmWavPadder.padAndShapePcm16(parsed)
                    if (paddedPcm.isNotEmpty() &&
                        streamPcmToAudioTrackBlocking(gen, seg, parsed.sampleRate, parsed.channelCount, paddedPcm)
                    ) {
                        return
                    }
                }
            }
        }

        // Path 2 (FALLBACK for boxes lacking Google VN TTS): Note 8 LAN dub_relay v1.2.0 MP3
        if (relayAvailable) {
            val mp3File = relayMp3Files[seg.key]?.takeIf { it.isFile && it.length() > 256L }
                ?: fetchSingleRelayMp3(seg)
            if (gen != playbackGeneration.get() || !isPlaybackActive) return
            if (mp3File != null) {
                playMp3Blocking(gen, mp3File, seg)
                return
            }
        }

        // Path 3 (Last-resort fallback): Direct Android TextToSpeech.speak (non-preemptive!)
        if (androidTtsReady && tts != null && gen == playbackGeneration.get() && isPlaybackActive) {
            speakDirectTtsBlocking(gen, tts, seg)
        }
    }

    private suspend fun streamPcmToAudioTrackBlocking(
        gen: Long,
        seg: DubSegment,
        sampleRate: Int,
        channelCount: Int,
        pcmBytes: ByteArray
    ): Boolean {
        val track = getOrCreateAudioTrack(sampleRate, channelCount) ?: return false
        val bytesPerSec = (sampleRate * channelCount * 2).coerceAtLeast(16_000)
        val estDurMs = (pcmBytes.size.toLong() * 1000L) / bytesPerSec.toLong()

        isSpeakingNow = true
        speechStartedEpochMs = System.currentTimeMillis()
        speechMaxDurationMs = estDurMs + 4_000L
        publishStatus(activeCueIndex = seg.cueIndex)

        var succeeded = false
        try {
            synchronized(audioTrackLock) {
                if (gen != playbackGeneration.get() || cancelActiveAudio.get() || audioTrack !== track) return false
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    track.play()
                }
            }
            // Write OUTSIDE audioTrackLock using WRITE_NON_BLOCKING on API 23+ so stopActiveSpeech()
            // can NEVER deadlock or ANR Main thread even if AudioFlinger/HDMI stalls!
            val chunkSize = (bytesPerSec / 16).coerceIn(2_048, 6_144) and 0x7FFFFFFC
            var offset = 0
            var stalledLoops = 0
            while (offset < pcmBytes.size) {
                if (gen != playbackGeneration.get() || cancelActiveAudio.get() || !isPlaybackActive) {
                    synchronized(audioTrackLock) {
                        if (audioTrack === track) runCatching { track.pause(); track.flush() }
                    }
                    return true
                }
                val toWrite = min(chunkSize, pcmBytes.size - offset)
                val written = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    runCatching { track.write(pcmBytes, offset, toWrite, AudioTrack.WRITE_NON_BLOCKING) }.getOrDefault(-1)
                } else {
                    runCatching { track.write(pcmBytes, offset, toWrite) }.getOrDefault(-1)
                }
                if (written < 0) return false
                if (written == 0) {
                    stalledLoops++
                    if (stalledLoops > 200) return false // > 2s AudioFlinger stall -> abort cleanly
                    delay(10L)
                } else {
                    stalledLoops = 0
                    offset += written
                }
            }
            if (gen == playbackGeneration.get() && !cancelActiveAudio.get()) {
                delay(45L)
                debtLedger.onUtteranceFinished(seg.endMs, latestShiftedPosMs)
            }
            succeeded = true
        } catch (_: Throwable) {
            synchronized(audioTrackLock) { releaseAudioTrackLocked() }
            succeeded = false
        } finally {
            isSpeakingNow = false
            speechStartedEpochMs = 0L
            lastSpeechEndedEpochMs = System.currentTimeMillis()
            publishStatus(activeCueIndex = seg.cueIndex)
        }
        return succeeded
    }

    private fun getOrCreateAudioTrack(sampleRate: Int, channelCount: Int): AudioTrack? {
        synchronized(audioTrackLock) {
            val existing = audioTrack
            if (existing != null &&
                existing.state == AudioTrack.STATE_INITIALIZED &&
                audioTrackSampleRate == sampleRate &&
                audioTrackChannels == channelCount
            ) {
                return existing
            }
            releaseAudioTrackLocked()
            val chMask = if (channelCount == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT)
                .coerceAtLeast(8_192)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val fmt = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(chMask)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
            val created = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: return null
            if (created.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { created.release() }
                return null
            }
            audioTrack = created
            audioTrackSampleRate = sampleRate
            audioTrackChannels = channelCount
            return created
        }
    }

    private fun releaseAudioTrackLocked() {
        audioTrack?.let { t ->
            runCatching {
                if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.pause()
                t.flush()
                t.release()
            }
        }
        audioTrack = null
        audioTrackSampleRate = 0
        audioTrackChannels = 0
    }

    private fun fetchSingleRelayMp3(seg: DubSegment): File? = runCatching {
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
            if (!resp.isSuccessful) return@use null
            val bytes = readBoundedBytes(resp.body, maxBytes = 262_144) ?: return@use null
            if (bytes.size <= 256) return@use null
            val safeName = AiSubtitleEngine.sha256Hex(seg.key).take(24) + ".mp3"
            val outFile = File(audioCacheDir, safeName)
            val tmp = File(audioCacheDir, ".$safeName.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(outFile)) {
                outFile.writeBytes(bytes)
                tmp.delete()
            }
            relayMp3Files[seg.key] = outFile
            trimDiskCacheIfNeeded()
            outFile
        }
    }.getOrNull()

    private suspend fun playMp3Blocking(gen: Long, file: File, seg: DubSegment) {
        val done = CompletableDeferred<Unit>()
        activePlaybackDone = done
        withContext(Dispatchers.Main) {
            if (gen != playbackGeneration.get() || !isPlaybackActive) {
                done.complete(Unit)
                return@withContext
            }
            synchronized(mediaPlayerLock) {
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
                            if (mediaPlayer === prepared && gen == playbackGeneration.get() && isPlaybackActive) {
                                runCatching {
                                    prepared.start()
                                    isSpeakingNow = true
                                    speechStartedEpochMs = System.currentTimeMillis()
                                    speechMaxDurationMs = (prepared.duration.toLong().coerceIn(1_500L, 14_000L) + 3_500L)
                                    publishStatus(activeCueIndex = seg.cueIndex)
                                }.onFailure { done.complete(Unit) }
                            } else {
                                runCatching { prepared.release() }
                                done.complete(Unit)
                            }
                        }
                    }
                    mp.setOnCompletionListener {
                        debtLedger.onUtteranceFinished(seg.endMs, latestShiftedPosMs)
                        done.complete(Unit)
                    }
                    mp.setOnErrorListener { _, _, _ ->
                        done.complete(Unit)
                        true
                    }
                    mediaPlayer = mp
                    mp.prepareAsync()
                } catch (_: Throwable) {
                    runCatching { mp.release() }
                    if (mediaPlayer === mp) mediaPlayer = null
                    done.complete(Unit)
                }
            }
        }
        try {
            withTimeoutOrNull(14_000L) { done.await() }
        } finally {
            if (activePlaybackDone === done) activePlaybackDone = null
            isSpeakingNow = false
            speechStartedEpochMs = 0L
            lastSpeechEndedEpochMs = System.currentTimeMillis()
            publishStatus(activeCueIndex = seg.cueIndex)
        }
    }

    private suspend fun speakDirectTtsBlocking(gen: Long, tts: TextToSpeech, seg: DubSegment) = ttsSynthMutex.withLock {
        if (gen != playbackGeneration.get() || !isPlaybackActive) return@withLock
        val done = CompletableDeferred<Boolean>()
        val uttId = "${SYNTH_PREFIX}direct_${System.nanoTime()}"
        synthWaiters[uttId] = done
        try {
            val (voiceObj, pitch) = resolveVoiceAndPitch(seg.voice)
            val rate = (currentPlaybackSpeed * (1.0f + seg.ratePct / 100f)).coerceIn(0.85f, 1.80f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && voiceObj != null) {
                runCatching { tts.voice = voiceObj }
            }
            tts.setSpeechRate(rate)
            tts.setPitch(pitch)
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
            isSpeakingNow = true
            speechStartedEpochMs = System.currentTimeMillis()
            speechMaxDurationMs = 12_000L
            publishStatus(activeCueIndex = seg.cueIndex)
            val rc = tts.speak(seg.text, TextToSpeech.QUEUE_ADD, params, uttId)
            if (rc == TextToSpeech.SUCCESS && gen == playbackGeneration.get()) {
                val ok = withTimeoutOrNull(12_000L) { done.await() }
                if (ok == null) runCatching { tts.stop() }
                else if (gen == playbackGeneration.get()) debtLedger.onUtteranceFinished(seg.endMs, latestShiftedPosMs)
            }
        } finally {
            synthWaiters.remove(uttId)
            isSpeakingNow = false
            speechStartedEpochMs = 0L
            lastSpeechEndedEpochMs = System.currentTimeMillis()
            publishStatus(activeCueIndex = seg.cueIndex)
        }
    }

    private fun stopActiveSpeech(clearQueue: Boolean) {
        playbackGeneration.incrementAndGet()
        cancelActiveAudio.set(true)
        if (clearQueue) {
            while (speechQueueChannel.tryReceive().isSuccess) {
                // Drain queued items cleanly
            }
        }
        // Wake up any awaiting MP3 / direct TTS actor immediately (0ms instead of waiting 12-14s timeout!)
        activePlaybackDone?.complete(Unit)
        activePlaybackDone = null
        for ((id, waiter) in synthWaiters) {
            if (id.startsWith("${SYNTH_PREFIX}direct_")) {
                synthWaiters.remove(id)?.complete(false)
            }
        }
        synchronized(audioTrackLock) {
            audioTrack?.let { t ->
                runCatching {
                    if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.pause()
                    t.flush()
                }
            }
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
        val files = audioCacheDir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") } ?: return
        var total = files.sumOf { it.length() }
        val maxBytes = 8L * 1024L * 1024L // Strict 8 MB ceiling for 2 GB TVs (holds 36 JIT Opus + stems)
        if (total <= maxBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes * 3 / 4) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    private fun publishStatus(activeCueIndex: Int = _status.value.activeCueIndex) {
        val m = mode
        val cinema = activeCinemaManifest
        val jitVoiceName = if (m == AiDubbingMode.FEMALE) jitFemaleVoiceLabel else jitMaleVoiceLabel
        val engine = when {
            m == AiDubbingMode.OFF -> ""
            cinema != null -> cinema.voiceLabel
            jitState == JitGatewayState.WARM -> "★ Rạp Realtime ($jitVoiceName · 48kHz)"
            jitState == JitGatewayState.WAKING -> "Đang đánh thức giọng Rạp 48kHz (~${jitEtaSec}s)…"
            androidTtsReady && wavPipelineVerified -> ttsEngineDescription.ifBlank { "Google TTS VI (60ms PCM)" }
            relayAvailable -> "Note 8 Dubbing LAN"
            androidTtsReady -> "Google TTS TV"
            else -> "Đang dò giọng đọc Tiếng Việt…"
        }
        _status.value = AiDubbingStatus(
            mode = m,
            engineLabel = engine,
            isSpeaking = isSpeakingNow,
            relayOnline = relayAvailable || cinema != null || jitState == JitGatewayState.WARM,
            prefetchedCount = wavCacheFiles.size + relayMp3Files.size + jitOpusFiles.size + cinemaChapterCache.size,
            activeCueIndex = activeCueIndex
        )
    }

    fun release(onRestoreVolume: (() -> Unit)? = null) {
        mode = AiDubbingMode.OFF
        isPlaybackActive = false
        prefetchJob?.cancel()
        jitProbeJob?.cancel()
        jitPrefetchJob?.cancel()
        probeJob?.cancel()
        voiceProbeJob?.cancel()
        playbackActorJob?.cancel()
        stopActiveSpeech(clearQueue = true)
        stopCinemaStemPlayer(clearManifest = true)
        cinemaChapterCache.clear()
        jitOpusFiles.clear()
        synchronized(audioTrackLock) {
            releaseAudioTrackLocked()
        }
        runCatching {
            androidTts?.shutdown()
            androidTts = null
            androidTtsReady = false
            wavPipelineVerified = false
            verifiedMaleVoice = null
            verifiedFemaleVoice = null
        }
        wavCacheFiles.clear()
        relayMp3Files.clear()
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

    companion object {
        private const val LOG_TAG = "AiDubbingV2"
        private const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
        private const val SYNTH_PREFIX = "bmk_synth_"
        private const val PRE_TRIGGER_MS = 80L
        private const val CINEMA_DUB_PRIMARY_BASE = "https://car.nguyendong.cv/api/cinema-dub"
        private const val CINEMA_DUB_FALLBACK_BASE = "https://carhub-vf5.pages.dev/api/cinema-dub"
        private const val JIT_WAKE_TIMEOUT_SEC = 220
    }
}
