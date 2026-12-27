package com.bmkf.tv.player

import java.util.Locale
import kotlin.math.abs

/**
 * Pure-Kotlin Football Scoreboard Match Clock (`MM:SS`) Parser, 3-Frame Ticking Validator,
 * and Signed Sync-Offset Calculator.
 *
 * Strictly zero `Regex.findAll()` (Android 9 TV SafeRegex compliant).
 */
data class ClockObservation(
    val clockMs: Long,
    val captureWallMs: Long,
    val centerXNorm: Float,
    val centerYNorm: Float,
    val heightNorm: Float,
    val rawText: String
)

data class FrameOcrTokens(
    val captureWallMs: Long,
    val tokens: List<OcrTokenBox>,
    val pcmDelayAtCaptureMs: Long = 0L
)

data class OcrTokenBox(
    val text: String,
    val centerXNorm: Float,
    val centerYNorm: Float,
    val heightNorm: Float
)

data class ValidatedClockTrack(
    val clockAtEvalMs: Long,
    val evalWallMs: Long,
    val sampleCount: Int,
    val lastRawText: String
)

sealed interface MatchClockSyncDecision {
    data class AlreadySynced(
        val videoClockMs: Long,
        val audioClockMs: Long,
        val residualMs: Long
    ) : MatchClockSyncDecision

    data class ApplyOffset(
        val videoClockMs: Long,
        val audioClockMs: Long,
        val residualMs: Long,
        val newOffsetMs: Long,
        val cappedWarning: String? = null
    ) : MatchClockSyncDecision

    data class OutOfRange(
        val videoClockMs: Long,
        val audioClockMs: Long,
        val rawNewOffsetMs: Long
    ) : MatchClockSyncDecision
}

object MatchClockParser {

    // Strict colon separator (`MM:SS`, optional `+MM:SS` stoppage time) so decimal odds (`1.85`)
    // and calendar dates (`28.12`) never masquerade as match clocks on single-frame parses.
    // Always scanned via single-pass `.find(input, startIndex)` — NEVER `Regex.findAll()`.
    private val CLOCK_MM_SS_REGEX = Regex(
        """(?<![0-9:])(\d{1,3})\s*:\s*([0-5]\d)(?:\s*\+\s*(\d{1,2})\s*:\s*([0-5]\d))?(?![0-9:])"""
    )
    // Fallback separator (`MM.SS` or `MM SS`) used ONLY inside multi-frame ticking validation when
    // blurry low-bitrate scorebugs drop the thin colon pixels; static odds (`1.85`) or dates (`28.12`)
    // are STILL 100% rejected by the strict +1s/s live-ticking slope check!
    private val CLOCK_LOOSE_FALLBACK_REGEX = Regex(
        """(?<![0-9:.,])(\d{2,3})[.\s]([0-5]\d)(?![0-9:.,])"""
    )
    private val STANDALONE_STOPPAGE_REGEX = Regex(
        """^\s*\+\s*(\d{1,2})\s*:\s*([0-5]\d)\s*$"""
    )
    private val REPLAY_KEYWORD_REGEX = Regex(
        """(?i)(?:\bREPLAY\b|\bHIGHLIGHT\b|\bHALFTIME\b|\bHALF\s*TIME\b|\bFULL\s*TIME\b|PHÁT\s*LẠI|PHAT\s*LAI|QUAY\s*CHẬM|QUAY\s*CHAM|NGHỈ\s*GIỮA\s*HIỆP|NGHI\s*GIUA\s*HIEP|HẾT\s*HIỆP|HET\s*HIEP)"""
    )

    private const val MAX_MATCH_MINUTES = 125
    private const val MAX_STOPPAGE_MINUTES = 25
    private const val MAX_BBOX_CENTER_DRIFT = 0.055f
    private const val MIN_HEIGHT_RATIO = 0.55f
    private const val MAX_HEIGHT_RATIO = 1.80f
    private const val MAX_SLOPE_ERROR_MS = 950L
    private const val FLOOR_CENTER_BIAS_MS = 500L
    const val ALREADY_SYNCED_THRESHOLD_MS = 750L
    const val NOMINAL_AUDIO_OUTPUT_LATENCY_MS = 150L

    /**
     * Parses a match clock string containing `MM:SS` (and optional `+MM:SS` stoppage time) into ms.
     * Explicitly rejects minute-only strings (`45+2`, `67'`), decimals (`15.20`), and invalid values.
     */
    fun parseClockMs(rawText: String): Long? {
        val cleaned = normalizeOcrDigits(rawText)
        if (cleaned.isEmpty()) return null
        val m = CLOCK_MM_SS_REGEX.find(cleaned) ?: return null
        val baseMin = m.groupValues[1].toIntOrNull() ?: return null
        val baseSec = m.groupValues[2].toIntOrNull() ?: return null
        if (baseMin !in 0..MAX_MATCH_MINUTES || baseSec !in 0..59) return null

        var totalSec = baseMin * 60L + baseSec
        val addMinStr = m.groupValues.getOrNull(3).orEmpty()
        val addSecStr = m.groupValues.getOrNull(4).orEmpty()
        if (addMinStr.isNotEmpty() && addSecStr.isNotEmpty()) {
            val addMin = addMinStr.toIntOrNull() ?: return null
            val addSec = addSecStr.toIntOrNull() ?: return null
            if (addMin !in 0..MAX_STOPPAGE_MINUTES || addSec !in 0..59) return null
            totalSec += addMin * 60L + addSec
        }
        return totalSec * 1_000L
    }

    /**
     * Extracts all valid `MM:SS` clock candidates from OCR tokens in a single scoreboard strip.
     * Merges adjacent `+MM:SS` stoppage-time tokens on the same horizontal row if OCR split them.
     * Rejects the entire frame if English or Vietnamese REPLAY/HALFTIME banners are detected.
     */
    fun extractFrameCandidates(frame: FrameOcrTokens): List<ClockObservation> {
        val combinedText = frame.tokens.joinToString(" ") { it.text }
        if (REPLAY_KEYWORD_REGEX.containsMatchIn(combinedText)) {
            return emptyList()
        }

        // Pre-index standalone stoppage tokens (`+02:15`) so we merge them onto adjacent `45:00`/`90:00`
        val stoppageTokens = frame.tokens.mapNotNull { tok ->
            val norm = normalizeOcrDigits(tok.text)
            val sm = STANDALONE_STOPPAGE_REGEX.find(norm) ?: return@mapNotNull null
            val m = sm.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val s = sm.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            if (m !in 0..MAX_STOPPAGE_MINUTES || s !in 0..59) return@mapNotNull null
            tok to ((m * 60L + s) * 1_000L)
        }

        val out = mutableListOf<ClockObservation>()
        for (tok in frame.tokens) {
            val normalized = normalizeOcrDigits(tok.text)
            if (normalized.isEmpty()) continue
            if (STANDALONE_STOPPAGE_REGEX.containsMatchIn(normalized)) continue

            var searchIdx = 0
            while (searchIdx < normalized.length) {
                val m = CLOCK_MM_SS_REGEX.find(normalized, searchIdx) ?: break
                searchIdx = m.range.last + 1
                var parsed = parseClockMs(m.value) ?: continue
                var label = m.value.trim()

                // If OCR split `45:00` and `+02:15` into two neighbor boxes on the same row, sum them!
                val isBaseBoundary = parsed == 45 * 60_000L || parsed == 90 * 60_000L || parsed == 105 * 60_000L || parsed == 120 * 60_000L
                if (isBaseBoundary && !label.contains('+')) {
                    val neighborStop = stoppageTokens.firstOrNull { (stTok, _) ->
                        abs(stTok.centerYNorm - tok.centerYNorm) <= 0.12f &&
                            abs(stTok.centerXNorm - tok.centerXNorm) <= 0.18f
                    }
                    if (neighborStop != null) {
                        parsed += neighborStop.second
                        label = "$label ${neighborStop.first.text.trim()}"
                    }
                }

                val adjustedClock = parsed - frame.pcmDelayAtCaptureMs
                out += ClockObservation(
                    clockMs = adjustedClock,
                    captureWallMs = frame.captureWallMs,
                    centerXNorm = tok.centerXNorm,
                    centerYNorm = tok.centerYNorm,
                    heightNorm = tok.heightNorm,
                    rawText = label
                )
            }
        }
        // Fallback for blurry scorebugs where thin colon pixels dropped into `.` or space (`15.20`, `15 20`).
        // Safe because `validateTickingClock` STILL enforces strict +1s/s progression at same bbox!
        if (out.isEmpty()) {
            for (tok in frame.tokens) {
                val normalized = normalizeOcrDigits(tok.text)
                if (normalized.isEmpty()) continue
                var searchIdx = 0
                while (searchIdx < normalized.length) {
                    val m = CLOCK_LOOSE_FALLBACK_REGEX.find(normalized, searchIdx) ?: break
                    searchIdx = m.range.last + 1
                    val baseMin = m.groupValues[1].toIntOrNull() ?: continue
                    val baseSec = m.groupValues[2].toIntOrNull() ?: continue
                    if (baseMin !in 0..MAX_MATCH_MINUTES || baseSec !in 0..59) continue
                    val parsed = (baseMin * 60L + baseSec) * 1_000L
                    out += ClockObservation(
                        clockMs = parsed - frame.pcmDelayAtCaptureMs,
                        captureWallMs = frame.captureWallMs,
                        centerXNorm = tok.centerXNorm,
                        centerYNorm = tok.centerYNorm,
                        heightNorm = tok.heightNorm,
                        rawText = m.value.trim()
                    )
                }
            }
        }
        return out
    }

    /**
     * Validates a sequence of 2–3 captured frames spaced ~1.7s apart by clustering candidates
     * with matching scoreboard bounding boxes AND verifying live ticking progression:
     *   - Strictly positive progression (`C_last > C_first`) -> rejects frozen halftime (`45:00`),
     *     wall clock (`21:45`), scores, and countdowns.
     *   - Slope matches wall-clock delta within `<= 950ms` per pair.
     *   - Projects floor-centered samples onto `evalWallMs` using true median (average for 2 samples).
     */
    fun validateTickingClock(
        frames: List<FrameOcrTokens>,
        evalWallMs: Long,
        outputLatencyCompensationMs: Long = 0L
    ): ValidatedClockTrack? {
        if (frames.size < 2) return null
        val sortedFrames = frames.sortedBy { it.captureWallMs }
        val perFrameCandidates = sortedFrames.map { extractFrameCandidates(it) }

        var bestTrack: ValidatedClockTrack? = null
        var bestScore = Int.MIN_VALUE

        val seedIndices = if (perFrameCandidates.size >= 3) listOf(0, 1) else listOf(0)
        for (seedFrameIdx in seedIndices) {
            for (seed in perFrameCandidates[seedFrameIdx]) {
                val cluster = mutableListOf(seed)
                for (fIdx in (seedFrameIdx + 1) until perFrameCandidates.size) {
                    val match = perFrameCandidates[fIdx]
                        .filter { cand -> isSameBoundingBox(seed, cand) }
                        .minByOrNull { cand ->
                            val expectedClock = seed.clockMs + (cand.captureWallMs - seed.captureWallMs)
                            abs(cand.clockMs - expectedClock)
                        }
                    if (match != null) {
                        cluster += match
                    }
                }
                if (cluster.size < 2) continue
                if (!isValidLiveTickingCluster(cluster)) continue

                val projected = cluster.map { obs ->
                    obs.clockMs + FLOOR_CENTER_BIAS_MS + (evalWallMs - obs.captureWallMs) - outputLatencyCompensationMs
                }.sorted()
                val medianClock = if (projected.size % 2 == 1) {
                    projected[projected.size / 2]
                } else {
                    (projected[projected.size / 2 - 1] + projected[projected.size / 2]) / 2L
                }

                val totalSlopeErr = cluster.zipWithNext().sumOf { (a, b) ->
                    abs((b.clockMs - a.clockMs) - (b.captureWallMs - a.captureWallMs))
                }
                val score = cluster.size * 10_000 - totalSlopeErr.toInt()
                if (score > bestScore) {
                    bestScore = score
                    bestTrack = ValidatedClockTrack(
                        clockAtEvalMs = medianClock,
                        evalWallMs = evalWallMs,
                        sampleCount = cluster.size,
                        lastRawText = cluster.last().rawText
                    )
                }
            }
        }
        return bestTrack
    }

    /**
     * Computes cumulative signed offset `S_new = S_current + (C_audio_speaker - C_video_display)`.
     * Clamps `finalOffset` cleanly to real hardware limits (both PCM cap and non-seekable FLV 15s hold cap)
     * so `offsetMs` stays consistent with actual applied delay on subsequent re-scans!
     */
    fun computeSyncDecision(
        videoClockAtEvalMs: Long,
        audioSpeakerClockAtEvalMs: Long,
        currentOffsetMs: Long,
        maxAudioDelayMs: Long = LiveSyncMath.MAX_OFFSET_MS,
        isVideoSeekable: Boolean = true
    ): MatchClockSyncDecision {
        val residualMs = audioSpeakerClockAtEvalMs - videoClockAtEvalMs
        if (abs(residualMs) < ALREADY_SYNCED_THRESHOLD_MS) {
            return MatchClockSyncDecision.AlreadySynced(
                videoClockMs = videoClockAtEvalMs,
                audioClockMs = audioSpeakerClockAtEvalMs,
                residualMs = residualMs
            )
        }

        val rawNewOffset = currentOffsetMs + residualMs
        if (abs(rawNewOffset) > LiveSyncMath.MAX_OFFSET_MS) {
            return MatchClockSyncDecision.OutOfRange(
                videoClockMs = videoClockAtEvalMs,
                audioClockMs = audioSpeakerClockAtEvalMs,
                rawNewOffsetMs = rawNewOffset
            )
        }

        val roundedOffset = ((rawNewOffset + if (rawNewOffset >= 0) 125L else -125L) / 250L) * 250L
        var finalOffset = LiveSyncMath.clampOffset(roundedOffset)
        var cappedNote: String? = null

        if (finalOffset > maxAudioDelayMs) {
            finalOffset = maxAudioDelayMs
            cappedNote = "Giới hạn bộ đệm âm thanh tối đa ${maxAudioDelayMs / 1000}s"
        } else if (finalOffset < -LiveSyncMath.MAX_SINGLE_HOLD_MS && !isVideoSeekable) {
            val remainSec = (abs(finalOffset) - LiveSyncMath.MAX_SINGLE_HOLD_MS) / 1000.0
            // Cap applied offset to match actual FLV pause-hold ceiling so next scan accumulates accurately!
            finalOffset = -LiveSyncMath.MAX_SINGLE_HOLD_MS
            cappedNote = String.format(
                Locale.US,
                "Giữ hình FLV tối đa ${LiveSyncMath.MAX_SINGLE_HOLD_MS / 1000}s/lần (còn lệch ~%.1fs, bấm quét lại sau khi ổn định)",
                remainSec
            )
        }

        return MatchClockSyncDecision.ApplyOffset(
            videoClockMs = videoClockAtEvalMs,
            audioClockMs = audioSpeakerClockAtEvalMs,
            residualMs = residualMs,
            newOffsetMs = finalOffset,
            cappedWarning = cappedNote
        )
    }

    fun formatMatchClock(clockMs: Long): String {
        val totalSec = (clockMs / 1_000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return String.format(Locale.US, "%02d:%02d", min, sec)
    }

    private fun isSameBoundingBox(a: ClockObservation, b: ClockObservation): Boolean {
        if (abs(a.centerXNorm - b.centerXNorm) > MAX_BBOX_CENTER_DRIFT) return false
        if (abs(a.centerYNorm - b.centerYNorm) > MAX_BBOX_CENTER_DRIFT) return false
        if (a.heightNorm > 0f && b.heightNorm > 0f) {
            val ratio = b.heightNorm / a.heightNorm
            if (ratio < MIN_HEIGHT_RATIO || ratio > MAX_HEIGHT_RATIO) return false
        }
        return true
    }

    private fun isValidLiveTickingCluster(cluster: List<ClockObservation>): Boolean {
        val first = cluster.first()
        val last = cluster.last()
        val totalWallDelta = last.captureWallMs - first.captureWallMs
        val totalClockDelta = last.clockMs - first.clockMs
        if (totalWallDelta < 1_000L || totalClockDelta <= 0L) return false
        if (abs(totalClockDelta - totalWallDelta) > MAX_SLOPE_ERROR_MS) return false

        for ((a, b) in cluster.zipWithNext()) {
            val wallDt = b.captureWallMs - a.captureWallMs
            val clockDt = b.clockMs - a.clockMs
            if (wallDt < 500L) return false
            if (clockDt < 0L) return false
            if (abs(clockDt - wallDt) > MAX_SLOPE_ERROR_MS) return false
        }
        return true
    }

    internal fun normalizeOcrDigits(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        val sb = StringBuilder(s.length)
        for (i in s.indices) {
            val c = s[i]
            val prevDigit = i > 0 && (s[i - 1].isDigit() || s[i - 1] in ":;")
            val nextDigit = i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] in ":;")
            val nearDigit = prevDigit || nextDigit
            sb.append(
                when {
                    c == ';' && nearDigit -> ':'
                    (c == 'O' || c == 'o') && nearDigit -> '0'
                    (c == 'I' || c == 'l' || c == '|') && nearDigit -> '1'
                    else -> c
                }
            )
        }
        return sb.toString()
    }
}
