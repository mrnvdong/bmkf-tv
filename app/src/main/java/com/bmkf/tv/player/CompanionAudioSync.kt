package com.bmkf.tv.player

import androidx.compose.runtime.Immutable
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.StreamSource
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-Kotlin state contracts, sign convention, volume arbitration, and broadcaster-pair
 * offset memory for Live Sport Split Audio ("Hình Đài A + Tiếng BLV Đài B").
 *
 * Sign convention (`offsetMs` in `-180_000L..+180_000L`, up to 3 minutes):
 *  - `offsetMs > 0L` -> Audio (e.g. Xôi Lạc) is AHEAD of Video (e.g. SportXZ) -> delay AUDIO via rolling-history PCM ring buffer.
 *  - `offsetMs < 0L` -> Video (e.g. Gà Vàng) is AHEAD of Audio (e.g. Xôi Lạc) -> delay VIDEO via DVR seek or pause-hold.
 *  - `offsetMs == 0L` -> No artificial offset on either side.
 *
 * One side is ALWAYS 0 ms to avoid compounding latency or exhausting live DVR windows.
 */
@Immutable
data class CompanionAudioOption(
    val id: String,
    val broadcasterKey: String,
    val broadcasterLabel: String,
    val blvLabel: String,
    val displayTitle: String,
    val subtitle: String,
    val episodeItem: EpisodeItem? = null,
    val directStream: StreamSource? = null,
    val sourceServerIndex: Int = -1,
    val isOriginal: Boolean = false,
    val isExactMatch: Boolean = false,
    val isLive: Boolean = false
)

@Immutable
data class CrossBroadcasterAudioCatalog(
    val exactMatches: List<CompanionAudioOption> = emptyList(),
    val liveDirectory: List<CompanionAudioOption> = emptyList()
)

enum class CompanionPhase {
    IDLE,
    RESOLVING,
    BUFFERING,
    PLAYING,
    DEGRADED,
    FAILED
}

@Immutable
data class CompanionAudioUiState(
    val phase: CompanionPhase = CompanionPhase.IDLE,
    val activeOption: CompanionAudioOption? = null,
    val videoBroadcasterLabel: String = "",
    val offsetMs: Long = 0L,
    val appliedVideoDelayMs: Long = 0L,
    val ambientMixRatio: Float = 0f,
    val videoHoldRemainingSec: Int = 0,
    val rebufferDriftWarning: Boolean = false,
    val passthroughUnsupported: Boolean = false,
    val statusNote: String? = null,
    val activeStreamName: String = "",
    val activeCandidateIndex: Int = 0,
    val candidateStreamCount: Int = 0
) {
    val isActive: Boolean
        get() = activeOption != null && phase != CompanionPhase.IDLE && phase != CompanionPhase.FAILED

    val isPlayingCompanionAudio: Boolean
        get() = activeOption != null && phase == CompanionPhase.PLAYING

    val audioDelayMs: Long
        get() = LiveSyncMath.audioDelayForOffset(offsetMs)

    val videoDelayMs: Long
        get() = LiveSyncMath.videoDelayForOffset(offsetMs)

    val syncLabel: String
        get() = LiveSyncMath.formatOffsetLabel(offsetMs)
}

object LiveSyncMath {
    const val MIN_OFFSET_MS = -180_000L
    const val MAX_OFFSET_MS = 180_000L
    const val STEP_FINE_MS = 500L
    const val STEP_COARSE_MS = 2_000L
    const val STEP_FAST_MS = 5_000L
    const val STEP_TURBO_MS = 10_000L
    const val MAX_SINGLE_HOLD_MS = 30_000L
    const val DVR_SEEK_MARGIN_MS = 6_000L

    fun clampOffset(offsetMs: Long): Long = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

    fun audioDelayForOffset(offsetMs: Long): Long = clampOffset(offsetMs).coerceAtLeast(0L)

    fun videoDelayForOffset(offsetMs: Long): Long = (-clampOffset(offsetMs)).coerceAtLeast(0L)

    /**
     * Progressive D-pad step acceleration so users can fine-tune ±0.5s AND reach 45s..180s swiftly.
     */
    fun acceleratedStepMs(consecutiveRapidPresses: Int): Long = when {
        consecutiveRapidPresses >= 14 -> STEP_TURBO_MS
        consecutiveRapidPresses >= 8 -> STEP_FAST_MS
        consecutiveRapidPresses >= 3 -> STEP_COARSE_MS
        else -> STEP_FINE_MS
    }

    fun formatDurationCompact(absMs: Long): String {
        val secTotal = absMs / 1000.0
        if (secTotal < 60.0) {
            return String.format(Locale.US, "%.1fs", secTotal)
        }
        val wholeMin = (absMs / 60_000L).toInt()
        val remSec = (absMs % 60_000L) / 1000.0
        return if (abs(remSec - remSec.toInt()) < 0.05) {
            String.format(Locale.US, "%dp%02ds", wholeMin, remSec.toInt())
        } else {
            String.format(Locale.US, "%dp%04.1fs", wholeMin, remSec)
        }
    }

    fun formatOffsetLabel(offsetMs: Long): String {
        val clamped = clampOffset(offsetMs)
        if (clamped == 0L) return "Mặc định (0.0s)"
        val dur = formatDurationCompact(abs(clamped))
        return if (clamped > 0L) {
            "Tiếng chậm hơn $dur"
        } else {
            "Hình chậm hơn $dur"
        }
    }

    fun invertOffsetForSwap(currentOffsetMs: Long): Long = clampOffset(-currentOffsetMs)

    fun formatShortBadge(offsetMs: Long): String {
        val clamped = clampOffset(offsetMs)
        if (clamped == 0L) return "0.0s"
        val dur = formatDurationCompact(abs(clamped))
        return if (clamped > 0L) "Tiếng lùi $dur" else "Hình lùi $dur"
    }

    fun nextAmbientMixRatio(current: Float): Float = when {
        current < 0.05f -> 0.15f
        current < 0.22f -> 0.30f
        else -> 0.0f
    }

    fun ambientMixLabel(ratio: Float): String = when {
        ratio < 0.05f -> "Tắt (0%)"
        ratio < 0.22f -> "Nhẹ (15%)"
        else -> "Vừa (30%)"
    }
}

/**
 * Single volume authority so Split Audio, AI Movie Dubbing, and Default playback NEVER fight
 * over `mainPlayer.volume` (prevents AI Dubbing OFF effect from unmuting main video!).
 */
data class VolumeDecision(
    val mainVideoVolume: Float,
    val companionAudioVolume: Float
)

object VolumeArbiter {
    fun resolve(
        companionActive: Boolean,
        companionAudible: Boolean,
        companionDegraded: Boolean,
        ambientMixRatio: Float,
        dubbingActive: Boolean,
        dubbingRequestedMainVolume: Float
    ): VolumeDecision {
        // Priority 1: Live Sport Companion Audio (ONLY mute main video once companion is genuinely playing!)
        if (companionActive) {
            return if (companionAudible && !companionDegraded) {
                VolumeDecision(
                    mainVideoVolume = ambientMixRatio.coerceIn(0f, 0.35f),
                    companionAudioVolume = 1.0f
                )
            } else {
                // Fail-safe: keep original video audio audible while companion resolves or rebuffers
                VolumeDecision(
                    mainVideoVolume = 1.0f,
                    companionAudioVolume = 0.0f
                )
            }
        }
        // Priority 2: VOD AI Movie Dubbing ducking
        if (dubbingActive) {
            return VolumeDecision(
                mainVideoVolume = dubbingRequestedMainVolume.coerceIn(0f, 1f),
                companionAudioVolume = 0.0f
            )
        }
        // Priority 3: Standard playback
        return VolumeDecision(mainVideoVolume = 1.0f, companionAudioVolume = 0.0f)
    }
}

/**
 * Remembers user-tuned live offset per broadcaster pair (e.g. `gv->xl` = +4500 ms)
 * with a 3-hour TTL so CDN drift on another day never applies stale offsets.
 */
class BroadcasterPairOffsetMemory(
    private val ttlMs: Long = 3L * 60L * 60L * 1000L,
    private val maxEntries: Int = 24
) {
    private data class Entry(val offsetMs: Long, val savedAtMs: Long)

    private val entries = LinkedHashMap<String, Entry>(maxEntries, 0.75f, true)

    @Synchronized
    fun put(videoKey: String, audioKey: String, offsetMs: Long, nowMs: Long = System.currentTimeMillis()) {
        val pairKey = normalizePairKey(videoKey, audioKey) ?: return
        entries[pairKey] = Entry(LiveSyncMath.clampOffset(offsetMs), nowMs)
        while (entries.size > maxEntries) {
            val eldest = entries.entries.firstOrNull()?.key ?: break
            entries.remove(eldest)
        }
    }

    @Synchronized
    fun get(videoKey: String, audioKey: String, nowMs: Long = System.currentTimeMillis()): Long? {
        val pairKey = normalizePairKey(videoKey, audioKey) ?: return null
        val entry = entries[pairKey] ?: return null
        if (nowMs - entry.savedAtMs > ttlMs) {
            entries.remove(pairKey)
            return null
        }
        return entry.offsetMs
    }

    private fun normalizePairKey(videoKey: String, audioKey: String): String? {
        val v = videoKey.trim().lowercase(Locale.US)
        val a = audioKey.trim().lowercase(Locale.US)
        if (v.isEmpty() || a.isEmpty()) return null
        return "$v->$a"
    }
}
