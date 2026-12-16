package com.bmkf.tv.player

import android.media.audiofx.LoudnessEnhancer
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import com.bmkf.tv.data.model.DialogueBoostMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hardware DSP Dialogue Clarity & Night Mode wrapper backed by Android AudioFX [LoudnessEnhancer].
 * Runs inside the SoC/HAL audio mixer with 0% CPU decode overhead and safe audioSessionId re-binding.
 */
class DialogueBoostController(initialMode: DialogueBoostMode = DialogueBoostMode.OFF) {

    @Volatile
    var mode: DialogueBoostMode = initialMode
        private set

    private var boundSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var enhancer: LoudnessEnhancer? = null

    fun setBoostMode(nextMode: DialogueBoostMode, currentAudioSessionId: Int) {
        mode = nextMode
        bindOrUpdate(currentAudioSessionId)
    }

    fun onAudioSessionIdChanged(audioSessionId: Int) {
        bindOrUpdate(audioSessionId)
    }

    private fun bindOrUpdate(audioSessionId: Int) {
        if (mode == DialogueBoostMode.OFF) {
            runCatching { enhancer?.enabled = false }
            return
        }
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) {
            return
        }
        if (enhancer == null || boundSessionId != audioSessionId) {
            releaseEnhancerOnly()
            enhancer = runCatching { LoudnessEnhancer(audioSessionId) }.getOrNull()
            boundSessionId = if (enhancer != null) audioSessionId else C.AUDIO_SESSION_ID_UNSET
        }
        runCatching {
            enhancer?.setTargetGain(mode.targetGainMb)
            enhancer?.enabled = true
        }
    }

    private fun releaseEnhancerOnly() {
        runCatching {
            enhancer?.enabled = false
            enhancer?.release()
        }
        enhancer = null
        boundSessionId = C.AUDIO_SESSION_ID_UNSET
    }

    fun release() {
        releaseEnhancerOnly()
    }
}

@Immutable
enum class SleepTimerOption(
    val label: String,
    val pillLabel: String,
    val durationMinutes: Int,
    val stopAtEndOfEpisode: Boolean = false
) {
    OFF("Tắt", "Hẹn ngủ: Tắt", 0),
    MIN_30("30 phút", "Ngủ: 30p", 30),
    MIN_60("60 phút", "Ngủ: 60p", 60),
    MIN_90("90 phút", "Ngủ: 90p", 90),
    END_OF_EPISODE("Hết tập này", "Ngủ: Hết tập", 0, stopAtEndOfEpisode = true);

    fun next(includeEndOfEpisode: Boolean = true): SleepTimerOption {
        val pool = if (includeEndOfEpisode) entries else entries.filterNot { it.stopAtEndOfEpisode }
        val idx = pool.indexOf(this)
        return if (idx < 0) pool.first() else pool[(idx + 1) % pool.size]
    }
}

@Immutable
data class SleepTimerSnapshot(
    val option: SleepTimerOption = SleepTimerOption.OFF,
    val deadlineEpochMs: Long = 0L
) {
    val isActive: Boolean
        get() = option != SleepTimerOption.OFF

    fun remainingBadge(nowMs: Long = System.currentTimeMillis()): String? {
        return when {
            option == SleepTimerOption.OFF -> null
            option.stopAtEndOfEpisode -> "NGỦ: HẾT TẬP"
            deadlineEpochMs <= nowMs -> "NGỦ: 0P"
            else -> {
                val remMin = ((deadlineEpochMs - nowMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                "NGỦ ${remMin}P"
            }
        }
    }
}

object SleepTimerCoordinator {
    private val _state = MutableStateFlow(SleepTimerSnapshot())
    val state: StateFlow<SleepTimerSnapshot> = _state.asStateFlow()

    fun select(option: SleepTimerOption, nowMs: Long = System.currentTimeMillis()) {
        _state.value = when {
            option == SleepTimerOption.OFF -> SleepTimerSnapshot(SleepTimerOption.OFF, 0L)
            option.stopAtEndOfEpisode -> SleepTimerSnapshot(option, 0L)
            else -> SleepTimerSnapshot(option, nowMs + option.durationMinutes * 60_000L)
        }
    }

    /**
     * Checks whether a timed sleep countdown has reached zero; if so, resets to OFF and returns true.
     */
    fun consumeIfCountdownExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        val cur = _state.value
        if (cur.option == SleepTimerOption.OFF || cur.option.stopAtEndOfEpisode) return false
        if (cur.deadlineEpochMs in 1..nowMs) {
            _state.value = SleepTimerSnapshot()
            return true
        }
        return false
    }

    /**
     * Consumes an active "Hết tập này" sleep timer when playback finishes an episode/movie.
     */
    fun consumeIfEndOfEpisodeActive(): Boolean {
        val cur = _state.value
        if (cur.option.stopAtEndOfEpisode) {
            _state.value = SleepTimerSnapshot()
            return true
        }
        return false
    }
}
