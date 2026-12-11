package com.bmkf.tv

import com.bmkf.tv.player.SeekAccelerator
import org.junit.Assert.assertEquals
import org.junit.Test

class SeekAcceleratorTest {

    @Test
    fun rapidSameDirectionTaps_accelerateFrom10sTo30sTo60s() {
        val acc = SeekAccelerator(burstWindowMs = 1_200L)
        assertEquals(10_000L, acc.nextDeltaMs(+1, 1000L))
        assertEquals(10_000L, acc.nextDeltaMs(+1, 1400L))
        assertEquals(30_000L, acc.nextDeltaMs(+1, 1800L))
        assertEquals(30_000L, acc.nextDeltaMs(+1, 2200L))
        assertEquals(30_000L, acc.nextDeltaMs(+1, 2600L))
        assertEquals(60_000L, acc.nextDeltaMs(+1, 3000L))
        assertEquals(60_000L, acc.nextDeltaMs(+1, 3500L))
    }

    @Test
    fun directionChangeOrPause_resetsStepTo10s() {
        val acc = SeekAccelerator(burstWindowMs = 1_200L)
        acc.nextDeltaMs(+1, 1000L)
        acc.nextDeltaMs(+1, 1300L)
        assertEquals(30_000L, acc.nextDeltaMs(+1, 1600L))
        // Direction reversal resets immediately
        assertEquals(-10_000L, acc.nextDeltaMs(-1, 1900L))
        // Idle gap > burstWindowMs resets immediately
        assertEquals(-10_000L, acc.nextDeltaMs(-1, 4000L))
    }

    @Test
    fun formatRemaining_formatsHoursMinutesAndLiveCleanly() {
        assertEquals("LIVE", SeekAccelerator.formatRemaining(5_000L, 0L))
        assertEquals("-05:00", SeekAccelerator.formatRemaining(60_000L, 360_000L))
        assertEquals("-1:05:30", SeekAccelerator.formatRemaining(0L, 3_930_000L))
    }
}
