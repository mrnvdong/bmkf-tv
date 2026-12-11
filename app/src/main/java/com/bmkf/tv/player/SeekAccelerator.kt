package com.bmkf.tv.player

import java.util.Locale

/**
 * Netflix / Apple TV adaptive remote seek accelerator.
 * Rapid consecutive D-pad left/right presses smoothly step up from ±10s -> ±30s -> ±60s.
 */
class SeekAccelerator(
    private val burstWindowMs: Long = 1_200L
) {
    private var lastDir: Int = 0
    private var lastTapMs: Long = 0L
    private var streak: Int = 0

    fun nextDeltaMs(direction: Int, nowMs: Long = System.currentTimeMillis()): Long {
        val dir = if (direction >= 0) 1 else -1
        if (dir == lastDir && nowMs - lastTapMs <= burstWindowMs) {
            streak += 1
        } else {
            lastDir = dir
            streak = 1
        }
        lastTapMs = nowMs

        val stepSeconds = when {
            streak >= 6 -> 60L
            streak >= 3 -> 30L
            else -> 10L
        }
        return dir * stepSeconds * 1_000L
    }

    fun reset() {
        lastDir = 0
        lastTapMs = 0L
        streak = 0
    }

    companion object {
        fun formatRemaining(posMs: Long, durMs: Long): String {
            if (durMs <= 0L) return "LIVE"
            val remSec = ((durMs - posMs).coerceAtLeast(0L)) / 1000L
            val hours = remSec / 3600L
            val mins = (remSec % 3600L) / 60L
            val secs = remSec % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "-%d:%02d:%02d", hours, mins, secs)
            } else {
                String.format(Locale.US, "-%02d:%02d", mins, secs)
            }
        }
    }
}
