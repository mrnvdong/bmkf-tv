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

        // Single-frame strict parse still rejects minute-only, decimal odds, or invalid clocks
        assertNull(MatchClockParser.parseClockMs("45+2"))
        assertNull(MatchClockParser.parseClockMs("67'"))
        assertNull(MatchClockParser.parseClockMs("15.20"))
        assertNull(MatchClockParser.parseClockMs("15:65"))
        assertNull(MatchClockParser.parseClockMs("199:10"))
    }

    @Test
    fun `blurry colon fallback passes multi-frame ticking validation while rejecting static odds`() {
        val blurryTicking = listOf(
            FrameOcrTokens(10_000L, listOf(OcrTokenBox("15.20", 0.14f, 0.10f, 0.05f), OcrTokenBox("28.12", 0.85f, 0.10f, 0.05f))),
            FrameOcrTokens(11_400L, listOf(OcrTokenBox("15.21", 0.141f, 0.10f, 0.05f), OcrTokenBox("28.12", 0.85f, 0.10f, 0.05f))),
            FrameOcrTokens(12_800L, listOf(OcrTokenBox("15.23", 0.14f, 0.101f, 0.05f), OcrTokenBox("28.12", 0.85f, 0.10f, 0.05f)))
        )
        val track = MatchClockParser.validateTickingClock(blurryTicking, evalWallMs = 12_800L)
        assertNotNull(track)
        assertEquals(3, track!!.sampleCount)
        assertTrue(track.clockAtEvalMs in 922_800L..924_000L)

        // Static decimal odds / dates NEVER tick -> always rejected
        val staticOdds = listOf(
            FrameOcrTokens(10_000L, listOf(OcrTokenBox("1.85", 0.14f, 0.10f, 0.05f), OcrTokenBox("28.12", 0.85f, 0.10f, 0.05f))),
            FrameOcrTokens(11_500L, listOf(OcrTokenBox("1.85", 0.14f, 0.10f, 0.05f), OcrTokenBox("28.12", 0.85f, 0.10f, 0.05f)))
        )
        assertNull(MatchClockParser.validateTickingClock(staticOdds, evalWallMs = 11_500L))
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
    fun `non-seekable FLV video hold caps finalOffset at -30s so next scan stays accurate`() {
        val flvCap = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 950_000L,
            audioSpeakerClockAtEvalMs = 910_000L, // -40s needed
            currentOffsetMs = 0L,
            isVideoSeekable = false
        )
        assertTrue(flvCap is MatchClockSyncDecision.ApplyOffset)
        val applied = flvCap as MatchClockSyncDecision.ApplyOffset
        assertEquals(-30_000L, applied.newOffsetMs)
        assertNotNull(applied.cappedWarning)
    }

    @Test
    fun `3-frame validator tracks ticking clock and rejects frozen halftime or wall clock`() {
        val frames = listOf(
            FrameOcrTokens(
                captureWallMs = 10_000L,
                tokens = listOf(
                    OcrTokenBox("21:45", 0.90f, 0.08f, 0.06f), // static wall clock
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
    fun `handles real-world 45s and up to 180s audio lag while rejecting over 3 minutes`() {
        // User's exact observed case: video 15:20 vs BLV audio 16:05 (45s ahead) -> delay audio +45s!
        val lag45 = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 920_000L,
            audioSpeakerClockAtEvalMs = 965_000L,
            currentOffsetMs = 0L
        )
        assertTrue(lag45 is MatchClockSyncDecision.ApplyOffset)
        assertEquals(45_000L, (lag45 as MatchClockSyncDecision.ApplyOffset).newOffsetMs)

        // Up to 180s (3 full minutes) supported!
        val lag150 = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 900_000L,
            audioSpeakerClockAtEvalMs = 1_050_000L,
            currentOffsetMs = 0L
        )
        assertTrue(lag150 is MatchClockSyncDecision.ApplyOffset)
        assertEquals(150_000L, (lag150 as MatchClockSyncDecision.ApplyOffset).newOffsetMs)

        // Over 3 minutes (210s) -> OutOfRange (wrong match / wrong half)
        val tooFar = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 900_000L,
            audioSpeakerClockAtEvalMs = 1_110_000L,
            currentOffsetMs = 0L
        )
        assertTrue(tooFar is MatchClockSyncDecision.OutOfRange)

        val synced = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 920_000L,
            audioSpeakerClockAtEvalMs = 920_400L,
            currentOffsetMs = 0L
        )
        assertTrue(synced is MatchClockSyncDecision.AlreadySynced)
    }

    @Test
    fun `cumulative re-sync adds residual onto existing offset instead of overwriting`() {
        val decision = MatchClockParser.computeSyncDecision(
            videoClockAtEvalMs = 920_000L,
            audioSpeakerClockAtEvalMs = 922_000L,
            currentOffsetMs = 45_000L
        )
        assertTrue(decision is MatchClockSyncDecision.ApplyOffset)
        assertEquals(47_000L, (decision as MatchClockSyncDecision.ApplyOffset).newOffsetMs)
    }
}
