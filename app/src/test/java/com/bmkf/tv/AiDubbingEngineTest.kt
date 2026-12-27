package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.model.AiDubbingDuckLevel
import com.bmkf.tv.data.model.AiDubbingMode
import com.bmkf.tv.data.subtitle.AiDubbingEngine
import com.bmkf.tv.data.subtitle.TimedSubtitleCue

class AiDubbingEngineTest {

    @Test
    fun cleanTextForSpeech_stripsHtmlAssSdhAndUrls() {
        val raw = "<i>{\\an8}[tiếng súng nổ]</i> - Chúng ta phải đi ngay! https://subscene.com"
        val cleaned = AiDubbingEngine.cleanTextForSpeech(raw)
        assertEquals("Chúng ta phải đi ngay!", cleaned)
    }

    @Test
    fun cleanTextForSpeech_returnsEmptyForPunctuationOnly() {
        assertEquals("", AiDubbingEngine.cleanTextForSpeech("... --- !!! [♪]"))
    }

    @Test
    fun computeSmartRatePct_acceleratesLongCueInTightWindowInFivePercentSteps() {
        val shortRate = AiDubbingEngine.computeSmartRatePct("Đi thôi!", 3_000L, 1.0f)
        assertEquals(0, shortRate)

        val longSentence = "Chúng ta không còn nhiều thời gian nữa, cả đội phải lập tức rút lui khỏi khu vực nguy hiểm này ngay."
        val tightRate = AiDubbingEngine.computeSmartRatePct(longSentence, 2_800L, 1.0f)
        assertTrue("Expected accelerated rate >= 20, got $tightRate", tightRate >= 20)
        assertTrue("Expected rate capped <= 35, got $tightRate", tightRate <= 35)
        assertEquals(0, tightRate % 5)
    }

    @Test
    fun splitAndAssignVoices_dualAutoSplitsDashDialogueAndAlternatesVoices() {
        val cue = TimedSubtitleCue(
            index = 12,
            startMs = 10_000L,
            endMs = 15_000L,
            sourceText = "- Where are you going?\n- I love you, wait for me!",
            viText = "- Anh đi đâu thế?\n- Em yêu anh, chờ em với!"
        )
        val segs = AiDubbingEngine.splitAndAssignVoices(
            cue = cue,
            mode = AiDubbingMode.DUAL_AUTO,
            previousVoice = "male",
            playbackSpeed = 1.0f
        )
        assertEquals(2, segs.size)
        assertEquals("male", segs[0].voice)
        assertEquals("female", segs[1].voice)
        assertEquals(10_000L, segs[0].startMs)
        assertEquals(15_000L, segs[1].endMs)
        assertTrue(segs[0].endMs <= segs[1].startMs)
    }

    @Test
    fun splitAndAssignVoices_honorsExplicitVoiceTagsAndFixedModes() {
        val taggedCue = TimedSubtitleCue(
            index = 3,
            startMs = 1_000L,
            endMs = 4_000L,
            sourceText = "[F] Watch out!",
            viText = "[F] Cẩn thận phía sau!"
        )
        val dualSegs = AiDubbingEngine.splitAndAssignVoices(taggedCue, AiDubbingMode.DUAL_AUTO, previousVoice = "male")
        assertEquals(1, dualSegs.size)
        assertEquals("female", dualSegs[0].voice)
        assertEquals("Cẩn thận phía sau!", dualSegs[0].text)

        val maleForced = AiDubbingEngine.splitAndAssignVoices(taggedCue, AiDubbingMode.MALE)
        assertEquals("male", maleForced[0].voice)

        val offSegs = AiDubbingEngine.splitAndAssignVoices(taggedCue, AiDubbingMode.OFF)
        assertTrue(offSegs.isEmpty())
    }

    @Test
    fun shouldSkipStaleCue_protectsAgainstLaggingNarration() {
        assertFalse(AiDubbingEngine.shouldSkipStaleCue(10_000L, 14_000L, 10_800L))
        assertTrue(AiDubbingEngine.shouldSkipStaleCue(10_000L, 14_000L, 13_800L))
        assertTrue(AiDubbingEngine.shouldSkipStaleCue(10_000L, 18_000L, 13_500L))
    }

    @Test
    fun duckingTargetAndRamp_holds450msAntiPumpAndSwellsSmoothly() {
        val floor = AiDubbingDuckLevel.CINEMA.duckVolume
        assertEquals(floor, AiDubbingEngine.computeDuckTargetVolume(true, 0L, 1_000L, floor), 0.001f)
        // Within 450ms hold after speech ended -> stays ducked to avoid pumping
        assertEquals(floor, AiDubbingEngine.computeDuckTargetVolume(false, 1_000L, 1_300L, floor), 0.001f)
        // After 450ms hold -> target swells back to 1.0f
        assertEquals(1.0f, AiDubbingEngine.computeDuckTargetVolume(false, 1_000L, 1_600L, floor), 0.001f)

        val ducked = AiDubbingEngine.stepVolumeRamp(1.0f, floor, 70L)
        assertTrue("Expected fast duck-down below 0.6, got $ducked", ducked < 0.6f && ducked >= floor)

        val swelled = AiDubbingEngine.stepVolumeRamp(floor, 1.0f, 90L)
        assertTrue("Expected smooth swell-back above floor, got $swelled", swelled > floor && swelled < 0.65f)
    }

    @Test
    fun dubbingEnumCycles_roundTripCleanly() {
        var mode = AiDubbingMode.OFF
        mode = mode.next()
        assertEquals(AiDubbingMode.MALE, mode)
        mode = mode.next()
        assertEquals(AiDubbingMode.FEMALE, mode)
        mode = mode.next()
        assertEquals(AiDubbingMode.DUAL_AUTO, mode)
        mode = mode.next()
        assertEquals(AiDubbingMode.OFF, mode)

        var duck = AiDubbingDuckLevel.CINEMA
        duck = duck.next()
        assertEquals(AiDubbingDuckLevel.BALANCED, duck)
        duck = duck.next()
        assertEquals(AiDubbingDuckLevel.LOW, duck)
        duck = duck.next()
        assertEquals(AiDubbingDuckLevel.CINEMA, duck)
    }

    @Test
    fun contentAddressedKeys_neverCollideAcrossEpisodesAndScaleLinearlyWithSpeed() {
        val ep1Cue0 = TimedSubtitleCue(0, 1_000L, 4_000L, "Hello world", "Xin chào thế giới")
        val ep2Cue0 = TimedSubtitleCue(0, 1_000L, 4_000L, "Goodbye friend", "Tạm biệt bạn hiền")
        val s1 = AiDubbingEngine.splitAndAssignVoices(ep1Cue0, AiDubbingMode.MALE).single()
        val s2 = AiDubbingEngine.splitAndAssignVoices(ep2Cue0, AiDubbingMode.MALE).single()
        assertFalse("Same cueIndex with different text must have distinct cache keys", s1.key == s2.key)

        val sameTextAgain = TimedSubtitleCue(99, 50_000L, 53_000L, "Hello world", "Xin chào thế giới")
        val s3 = AiDubbingEngine.splitAndAssignVoices(sameTextAgain, AiDubbingMode.MALE).single()
        assertEquals("Identical spoken text/voice/rate should reuse cached MP3 key", s1.key, s3.key)

        val rate1x = AiDubbingEngine.computeSmartRatePct("Hôm nay trời đẹp quá bạn ơi", 2_500L, 1.0f)
        val rate15x = AiDubbingEngine.computeSmartRatePct("Hôm nay trời đẹp quá bạn ơi", 2_500L, 1.5f)
        assertTrue("1.5x playback speed should accelerate rate ($rate1x -> $rate15x) cleanly", rate15x >= rate1x && rate15x <= 35)
    }
}
