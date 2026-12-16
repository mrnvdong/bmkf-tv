package com.bmkf.tv.player

import androidx.media3.common.Player
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.MediaType
import kotlin.math.abs

data class ServerSwitchResolution(
    val targetEpisodeIndex: Int,
    val resumePositionMs: Long
)

/**
 * Airtight playback position state machine that guarantees switching streams, servers,
 * or decoders (manual OR auto-failover after a freeze/error at minute 30) NEVER resets
 * the viewer back to 00:00!
 */
class PlayerResumeGuard(initialResumeMs: Long = 0L) {

    private var confirmedPositionMs: Long = initialResumeMs.coerceAtLeast(0L)
    private var pendingSeekMs: Long = initialResumeMs.coerceAtLeast(0L)

    fun currentConfirmedMs(): Long = confirmedPositionMs

    fun currentPendingSeekMs(): Long = pendingSeekMs

    /**
     * Called periodically while ExoPlayer is in `STATE_READY`.
     * Refuses to overwrite [confirmedPositionMs] with `00:00` while an unfulfilled [pendingSeekMs]
     * is still waiting to land on a newly prepared HLS/DASH stream.
     */
    fun onReadyPositionTick(currentPosMs: Long, durationMs: Long) {
        if (currentPosMs < MIN_VALID_RESUME_MS) return
        if (durationMs > 0L && currentPosMs > durationMs + 5_000L) return
        if (pendingSeekMs > MIN_VALID_RESUME_MS && currentPosMs + SEEK_LANDING_TOLERANCE_MS < pendingSeekMs) {
            return
        }
        confirmedPositionMs = currentPosMs
    }

    fun onUserSeek(targetPosMs: Long) {
        val clean = targetPosMs.coerceAtLeast(0L)
        confirmedPositionMs = clean
        if (pendingSeekMs > 0L) {
            pendingSeekMs = clean
        }
    }

    /**
     * Captures and locks in the best known playback position right before stopping/switching
     * stream, server, or decoder — immune to `exoPlayer.currentPosition` returning `0L` after
     * an error, stall, or `exoPlayer.stop()`.
     */
    fun captureForSourceSwitch(
        livePlayerPosMs: Long,
        playbackState: Int,
        isLiveStream: Boolean
    ): Long {
        if (isLiveStream) {
            pendingSeekMs = 0L
            return 0L
        }
        val usableLivePos = if (
            (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) &&
            livePlayerPosMs >= MIN_VALID_RESUME_MS
        ) {
            livePlayerPosMs
        } else {
            0L
        }
        val best = maxOf(confirmedPositionMs, pendingSeekMs, usableLivePos)
        confirmedPositionMs = best
        pendingSeekMs = best
        return best
    }

    /**
     * Verified inside `onPlaybackStateChanged(Player.STATE_READY)`:
     * Some HLS servers ignore pre-prepare `seekTo`/`setMediaSource(src, startPos)` until the media
     * playlist window loads on `STATE_READY`. If `actualPosMs` landed at `00:00` instead of
     * [pendingSeekMs], returns the exact target timestamp to enforce via `exoPlayer.seekTo(target)`.
     */
    fun consumePostReadySeekIfNeeded(actualPosMs: Long, durationMs: Long): Long? {
        val target = pendingSeekMs
        if (target <= MIN_VALID_RESUME_MS) {
            pendingSeekMs = 0L
            if (actualPosMs >= MIN_VALID_RESUME_MS) confirmedPositionMs = actualPosMs
            return null
        }

        val effectiveTarget = if (durationMs > 8_000L && target >= durationMs - 2_000L) {
            (durationMs - 5_000L).coerceAtLeast(0L)
        } else {
            target
        }

        pendingSeekMs = 0L
        confirmedPositionMs = effectiveTarget

        return if (abs(actualPosMs - effectiveTarget) > SEEK_LANDING_TOLERANCE_MS) {
            effectiveTarget
        } else {
            null
        }
    }

    /**
     * Safe timestamp for `LocalStorage.saveWatchProgress(...)`: NEVER overwrites minute-30
     * watch history with `00:00` while a broken/reloading stream is resetting!
     */
    fun safePositionToPersist(livePlayerPosMs: Long, playbackState: Int): Long {
        if (pendingSeekMs > MIN_VALID_RESUME_MS) {
            return maxOf(pendingSeekMs, confirmedPositionMs)
        }
        if (playbackState == Player.STATE_READY && livePlayerPosMs >= MIN_VALID_RESUME_MS) {
            confirmedPositionMs = livePlayerPosMs
            return livePlayerPosMs
        }
        return maxOf(confirmedPositionMs, livePlayerPosMs.coerceAtLeast(0L))
    }

    /**
     * Resets position ONLY when the viewer switches to a genuinely different episode.
     */
    fun onEpisodeChanged(initialResumeMs: Long = 0L) {
        val clean = initialResumeMs.coerceAtLeast(0L)
        confirmedPositionMs = clean
        pendingSeekMs = clean
    }

    /**
     * Resolves target episode index AND preserves playback timestamp when hopping across
     * servers (`KKPhim` <-> `CoBePhim` <-> `KhoPhim` <-> `VSMov` <-> `NguonC` <-> `Quốc tế 4K`).
     */
    fun resolveServerSwitch(
        mediaType: MediaType,
        currentEpisode: EpisodeItem?,
        currentEpisodeIndex: Int,
        currentServerEpisodes: List<EpisodeItem>,
        targetServerEpisodes: List<EpisodeItem>,
        livePlayerPosMs: Long,
        playbackState: Int,
        isLiveStream: Boolean
    ): ServerSwitchResolution {
        val resumeMs = captureForSourceSwitch(livePlayerPosMs, playbackState, isLiveStream)
        if (targetServerEpisodes.isEmpty()) {
            return ServerSwitchResolution(0, resumeMs)
        }

        val directMatch = currentEpisode?.findMatchingIndexIn(targetServerEpisodes) ?: -1
        if (directMatch >= 0) {
            return ServerSwitchResolution(directMatch, resumeMs)
        }

        // Single-movie servers (Phim lẻ) or 1-to-1 episode lists always represent the same movie!
        if (mediaType == MediaType.MOVIE ||
            (currentServerEpisodes.size == 1 && targetServerEpisodes.size == 1)
        ) {
            return ServerSwitchResolution(0, resumeMs)
        }

        // Series fallback by same 0-based episode index slot
        if (currentEpisodeIndex in targetServerEpisodes.indices) {
            return ServerSwitchResolution(currentEpisodeIndex, resumeMs)
        }

        // Only if target server doesn't even have that episode number yet, clamp index & start episode at 0
        onEpisodeChanged(0L)
        return ServerSwitchResolution(targetServerEpisodes.lastIndex.coerceAtLeast(0), 0L)
    }

    companion object {
        const val MIN_VALID_RESUME_MS = 1_500L
        const val SEEK_LANDING_TOLERANCE_MS = 5_000L
    }
}
