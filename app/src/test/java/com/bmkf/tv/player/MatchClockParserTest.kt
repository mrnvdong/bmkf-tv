package com.bmkf.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchClockParserTest {

    @Test
    fun `parses standard MM SS and stoppage time while rejecting minute-only strings`() {
        assertEquals(920_000L, MatchClockParser.parseClockMs("15:20"))
        assertEquals(930_000L, MatchClockParser.parseClockMs("15:30"))
        assertEquals(2_835_000L, MatchClockParser.parseClockMs("45:00 +02:15")) // 47:15
        assertEquals(5_650_000L, MatchClockParser.parseClockMs("90:00+04:10"))  // 94:10
        assertEquals(920_000L, MatchClockParser.parseClockMs("15;2O"))          // common OCR glitch

        // Minute-only, decimal odds, or invalid clocks MUST be rejected
        assertNull(MatchClockParser.parseClockMs("45+2"))
        assertNull(MatchClockParser.parseClockMs("67'"))
        assertNull(MatchClockParser.parseClockMs("15.20"))
        assertNull(MatchClockParser.parseClockMs("15:65"))
        assertNull(MatchClockParser.parseClockMs("199:10"))
    }

    @Test
    fun `merges split stoppage token and rejects Vietnamese replay banner`() {
        val splitFrames = listOf(
            FrameOcrTokens(
                captureWallMs = 10_000L,
                tokens = listOf(
                    OcrTokenBox("45:00", 0.14f, 0.10f, 0.05f),
                    OcrTokenBox("+02:10", 0.22f, 0.10f, 0.05f)
                )
            ),
            FrameOcrTokens(
                captureWallMs = 11_700L,
                tokens = listOf(
                    OcrTokenBox("45:00", 0.14f, 0.10f, 0.05f),
                    OcrTokenBox("+02:12", 0.22f, 0.10f, 0.05f)
                )
            )
        )
        val merged = MatchClockParser.validateTickingClock(splitFrames, evalWallMs = 11_700L)
        assertNotNull(merged)
        assertTrue(merged!!.clockAtEvalMs in 2_831_500L..2_833_000L) // ~47:12

        val vnReplay = listOf(
            FrameOcrTokens(10_000L, listOf(OcrTokenBox("PHÁT LẠI", 0.80f, 0.08f, 0.05f), OcrTokenBox("15:20", 0.14f, 0.10f, 0.05f))),
            FrameOcrTokens(11_700L, listOf(OcrTokenBox("PHÁT LẠI", 0.80f, 0.08f, 0.05f), OcrTokenBox("15:22", 0.14f, 0.10f, 0.05f)))
        )
        assertNull(MatchClockParser.validateTickingClock(vnReplay, evalWallMs = 11_700L))
    }

    @Test
    fun `non-seekable FLV video hold caps finalOffset at -15s so next scan stays accurate`() {
        val flvCap = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 930_000L,
            audioSpeakerClockAtEvalMs = 910_000L, // -20s needed
            currentOffsetMs = 0L,
            isVideoSeekable = false
        )
        assertTrue(flvCap is MatchClockSyncDecision.ApplyOffset)
        val applied = flvCap as MatchClockSyncDecision.ApplyOffset
        assertEquals(-15_000L, applied.newOffsetMs)
        assertNotNull(applied.cappedWarning)
    }

    @Test
    fun `3-frame validator tracks ticking clock and rejects frozen halftime or wall clock`() {
        val frames = listOf(
            FrameOcrTokens(
                captureWallMs = 10_000L,
                tokens = listOf(
                    OcrTokenBox("21:45", 0.90f, 0.08f, 0.06f), // static wall clock (must reject!)
                    OcrTokenBox("15:20", 0.14f, 0.09f, 0.05f), // live ticking match clock
                    OcrTokenBox("2-1", 0.25f, 0.09f, 0.05f)
                )
            ),
            FrameOcrTokens(
                captureWallMs = 11_700L,
                tokens = listOf(
                    OcrTokenBox("21:45", 0.90f, 0.08f, 0.06f),
                    OcrTokenBox("15:22", 0.142f, 0.091f, 0.05f)
                )
            ),
            FrameOcrTokens(
                captureWallMs = 13_400L,
                tokens = listOf(
                    OcrTokenBox("21:45", 0.90f, 0.08f, 0.06f),
                    OcrTokenBox("15:23", 0.141f, 0.089f, 0.05f)
                )
            )
        )

        val track = MatchClockParser.validateTickingClock(frames, evalWallMs = 13_400L)
        assertNotNull(track)
        assertEquals(3, track!!.sampleCount)
        // Projected to t=13_400ms with +500ms floor center: ~923_900ms (15:23.9)
        assertTrue(track.clockAtEvalMs in 923_400L..924_400L)
    }

    @Test
    fun `rejects frozen halftime 45 00 and REPLAY banner frames`() {
        val halftimeFrames = listOf(
            FrameOcrTokens(10_000L, listOf(OcrTokenBox("45:00", 0.15f, 0.10f, 0.05f))),
            FrameOcrTokens(11_700L, listOf(OcrTokenBox("45:00", 0.15f, 0.10f, 0.05f))),
            FrameOcrTokens(13_400L, listOf(OcrTokenBox("45:00", 0.15f, 0.10f, 0.05f)))
        )
        assertNull(MatchClockParser.validateTickingClock(halftimeFrames, evalWallMs = 13_400L))

        val replayFrames = listOf(
            FrameOcrTokens(10_000L, listOf(OcrTokenBox("REPLAY", 0.80f, 0.08f, 0.05f), OcrTokenBox("15:20", 0.15f, 0.10f, 0.05f))),
            FrameOcrTokens(11_700L, listOf(OcrTokenBox("REPLAY", 0.80f, 0.08f, 0.05f), OcrTokenBox("15:22", 0.15f, 0.10f, 0.05f)))
        )
        assertNull(MatchClockParser.validateTickingClock(replayFrames, evalWallMs = 11_700L))
    }

    @Test
    fun `user exact scenario video 15 20 vs audio 15 30 delays audio by +10 seconds`() {
        val decision = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 920_000L,      // 15:20
            audioSpeakerClockAtEvalMs = 930_000L, // 15:30
            currentOffsetMs = 0L
        )
        assertTrue(decision is MatchClockSyncDecision.ApplyOffset)
        val apply = decision as MatchClockSyncDecision.ApplyOffset
        assertEquals(10_000L, apply.newOffsetMs)
        assertEquals(10_000L, LiveSyncMath.audioDelayForOffset(apply.newOffsetMs))
        assertEquals(0L, LiveSyncMath.videoDelayForOffset(apply.newOffsetMs))
    }

    @Test
    fun `cumulative re-sync adds residual onto existing offset instead of overwriting`() {
        // Already delaying audio by +5.0s, and audio is STILL 2.0s ahead (15:22 vs 15:20) -> must become +7.0s!
        val decision = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 920_000L,
            audioSpeakerClockAtEvalMs = 922_000L,
            currentOffsetMs = 5_000L
        )
        assertTrue(decision is MatchClockSyncDecision.ApplyOffset)
        assertEquals(7_000L, (decision as MatchClockSyncDecision.ApplyOffset).newOffsetMs)
    }

    @Test
    fun `video ahead of audio delays video with negative offset and rejects diffs over 25s`() {
        val reverse = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 925_000L,        // 15:25
            audioSpeakerClockAtEvalMs = 918_000L, // 15:18
            currentOffsetMs = 0L
        )
        assertTrue(reverse is MatchClockSyncDecision.ApplyOffset)
        assertEquals(-7_000L, (reverse as MatchClockSyncDecision.ApplyOffset).newOffsetMs)

        val tooFar = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 920_000L,
            audioSpeakerClockAtEvalMs = 965_000L, // 45s mismatch -> wrong half / wrong match
            currentOffsetMs = 0L
        )
        assertTrue(tooFar is MatchClockSyncDecision.OutOfRange)

        val synced = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 920_000L,
            audioSpeakerClockAtEvalMs = 920_400L, // 0.4s -> already synced!
            currentOffsetMs = 0L
        )
        assertTrue(synced is MatchClockSyncDecision.AlreadySynced)
    }
}
