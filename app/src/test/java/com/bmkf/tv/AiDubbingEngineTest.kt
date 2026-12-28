package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.model.AiDubbingDuckLevel
import com.bmkf.tv.data.model.AiDubbingMode
import com.bmkf.tv.data.subtitle.AiDubbingEngine
import com.bmkf.tv.data.subtitle.CinemaStemChapter
import com.bmkf.tv.data.subtitle.CinemaStemManifest
import com.bmkf.tv.data.subtitle.DubSegment
import com.bmkf.tv.data.subtitle.JitGatewayState
import com.bmkf.tv.data.subtitle.JitProtocolParser
import com.bmkf.tv.data.subtitle.PcmWavPadder
import com.bmkf.tv.data.subtitle.TimedSubtitleCue
import com.bmkf.tv.data.subtitle.TimingDebtLedger
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AiDubbingEngineTest {

    @Test
    fun cleanTextForSpeech_stripsHtmlAssSdhUrlsAndNormalizesEllipsis() {
        val raw = "<i>{\\an8}[tiếng súng nổ]</i> - Chúng ta... phải đi ngay 100%! https://subscene.com"
        val cleaned = AiDubbingEngine.cleanTextForSpeech(raw)
        assertEquals("Chúng ta, phải đi ngay 100 phần trăm!", cleaned)
    }

    @Test
    fun conservativeFilter_skipsCreditsAndPureSdhWhilePreservingShortExclamations() {
        assertTrue(AiDubbingEngine.isSkippableCreditOrNoise("Dịch bởi Subteam PhimHay"))
        assertTrue(AiDubbingEngine.isSkippableCreditOrNoise("♪ Nhạc mở đầu ♪"))
        assertTrue(AiDubbingEngine.isSkippableCreditOrNoise("[tiếng cửa mở mạnh]"))
        assertEquals("", AiDubbingEngine.cleanTextForSpeech("... --- !!! [♪]"))

        // Short dramatic exclamations MUST NEVER be dropped!
        assertFalse(AiDubbingEngine.isSkippableCreditOrNoise("Không!"))
        assertFalse(AiDubbingEngine.isSkippableCreditOrNoise("Chạy đi!"))
        assertEquals("Không!", AiDubbingEngine.cleanTextForSpeech("Không!"))
        assertEquals("Chạy đi!", AiDubbingEngine.cleanTextForSpeech("Chạy đi!"))
    }

    @Test
    fun scriptCompiler_mergesNonTerminalAdjacentCuesAndSplitsOnSentenceOrSpeakerBoundary() {
        val cues = listOf(
            TimedSubtitleCue(0, 1_000L, 2_400L, "", "Dịch bởi Subteam ABC"), // credit -> skipped
            TimedSubtitleCue(1, 3_000L, 4_600L, "", "Tôi không nghĩ là chúng ta"),
            TimedSubtitleCue(2, 4_900L, 6_500L, "", "nên quay lại đó vào lúc này."), // merges with cue #1 (gap 300ms, no terminal punct!)
            TimedSubtitleCue(3, 6_800L, 8_200L, "", "Nguy hiểm lắm!"), // new sentence after `.` -> stays separate
            TimedSubtitleCue(4, 10_000L, 12_000L, "", "- Đi thôi!\n- Chờ em với!") // dash dialogue
        )
        val compiled = AiDubbingEngine.compileUtterances(cues, AiDubbingMode.DUAL_AUTO, playbackSpeed = 1.0f)

        // Expected: [merged 1+2], [cue 3], [cue 4 line A], [cue 4 line B] = 4 segments!
        assertEquals(4, compiled.size)
        assertEquals("Tôi không nghĩ là chúng ta nên quay lại đó vào lúc này.", compiled[0].text)
        assertEquals(1, compiled[0].cueIndex)
        assertEquals(2, compiled[0].lastCueIndex)
        assertEquals(3_000L, compiled[0].startMs)
        assertEquals(6_500L, compiled[0].endMs)
        assertEquals(300L, compiled[0].availableGapAfterMs)

        assertEquals("Nguy hiểm lắm!", compiled[1].text)
        assertTrue(compiled[1].isShortExclamation)
        assertEquals(1_800L, compiled[1].availableGapAfterMs)
    }

    @Test
    fun computeSmartRatePct_strictlyCapsAt12PercentNaturalCinemaSpeed() {
        val shortRate = AiDubbingEngine.computeSmartRatePct("Đi thôi!", 3_000L, 1.0f)
        assertEquals(0, shortRate)

        val longSentence = "Chúng ta không còn nhiều thời gian nữa, cả đội phải lập tức rút lui khỏi khu vực nguy hiểm này ngay lập tức."
        val tightRate = AiDubbingEngine.computeSmartRatePct(longSentence, 2_200L, 1.0f)
        assertEquals(AiDubbingEngine.MAX_NATURAL_RATE_PCT, tightRate) // strictly <= +12% (1.12x), NEVER 1.35x rap!

        // Post-cue gap borrowing (up to 700ms) keeps moderate line at natural 0% speed
        val withGap = AiDubbingEngine.computeSmartRatePct("Chúng ta cần phải đi ngay bây giờ", 1_600L, 1.0f, availableGapAfterMs = 700L)
        assertTrue("Expected <= 5% when borrowing 700ms quiet gap, got $withGap", withGap <= 5)
    }

    @Test
    fun timingDebtLedger_tracksOverrunPaysBackInSilenceAndProtectsExclamations() {
        val ledger = TimingDebtLedger()
        assertEquals(0L, ledger.currentDebtMs)
        assertEquals(0, ledger.debtRateBoostPct())

        // Sentence overran by 650ms -> gentle +4% boost
        ledger.onUtteranceFinished(expectedEndMs = 5_000L, actualFinishPosMs = 5_650L)
        assertEquals(650L, ledger.currentDebtMs)
        assertEquals(4, ledger.debtRateBoostPct())

        // Subsequent 1000ms quiet gap pays off the entire debt cleanly!
        ledger.onQuietGapElapsed(1_000L)
        assertEquals(0L, ledger.currentDebtMs)
        assertEquals(0, ledger.debtRateBoostPct())

        // Short exclamation gets extra grace (2.6s) before being skipped unstarted
        val shortSeg = DubSegment("k1", 1, 0, 10_000L, 11_200L, "Không!", "male", 0, isShortExclamation = true)
        assertFalse(ledger.shouldDropUnstartedSegment(shortSeg, currentPosMs = 12_200L))
        assertTrue(ledger.shouldDropUnstartedSegment(shortSeg, currentPosMs = 12_900L))
    }

    @Test
    fun pcmWavPadder_parsesRiffWithExtraChunkAndAddsExact60msLeadAnd40msTail() {
        // Build a valid 24kHz mono 16-bit WAV containing an extra LIST chunk + 100ms (2400 frames) constant signal
        val sampleRate = 24_000
        val coreFrames = 2_400
        val pcm = ByteBuffer.allocate(coreFrames * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(coreFrames) { pcm.putShort(12_000) }
        val pcmData = pcm.array()

        val listBody = ByteArray(10) { 0x41 } // 10-byte dummy LIST chunk before data
        val totalChunkSize = 4 + (8 + 16) + (8 + listBody.size) + (8 + pcmData.size)
        val wavBuf = ByteBuffer.allocate(8 + totalChunkSize).order(ByteOrder.LITTLE_ENDIAN)
        wavBuf.put("RIFF".toByteArray(Charsets.US_ASCII))
        wavBuf.putInt(totalChunkSize)
        wavBuf.put("WAVE".toByteArray(Charsets.US_ASCII))
        wavBuf.put("fmt ".toByteArray(Charsets.US_ASCII))
        wavBuf.putInt(16)
        wavBuf.putShort(1) // PCM
        wavBuf.putShort(1) // mono
        wavBuf.putInt(sampleRate)
        wavBuf.putInt(sampleRate * 2)
        wavBuf.putShort(2)
        wavBuf.putShort(16)
        wavBuf.put("LIST".toByteArray(Charsets.US_ASCII))
        wavBuf.putInt(listBody.size)
        wavBuf.put(listBody)
        wavBuf.put("data".toByteArray(Charsets.US_ASCII))
        wavBuf.putInt(pcmData.size)
        wavBuf.put(pcmData)

        val parsed = PcmWavPadder.parseWav(wavBuf.array())
        assertNotNull(parsed)
        assertEquals(24_000, parsed!!.sampleRate)
        assertEquals(1, parsed.channelCount)
        assertEquals(pcmData.size, parsed.pcmBytes.size)

        val padded = PcmWavPadder.padAndShapePcm16(parsed, leadSilenceMs = 60, tailSilenceMs = 40, fadeMs = 8)
        val expectedLeadBytes = (24_000 * 60 / 1000) * 2 // 1440 frames * 2 = 2880 bytes
        val expectedTailBytes = (24_000 * 40 / 1000) * 2 // 960 frames * 2 = 1920 bytes
        assertEquals(expectedLeadBytes + pcmData.size + expectedTailBytes, padded.size)

        // First 60ms MUST be pure silence (HDMI sink anti-swallow lead-in!)
        var maxLead = 0
        for (i in 0 until expectedLeadBytes step 2) {
            val s = ((padded[i].toInt() and 0xFF) or (padded[i + 1].toInt() shl 8)).toShort().toInt()
            if (kotlin.math.abs(s) > maxLead) maxLead = kotlin.math.abs(s)
        }
        assertEquals(0, maxLead)

        // Middle of audio MUST preserve steady 12_000 amplitude
        val midIdx = expectedLeadBytes + (coreFrames / 2) * 2
        val midSample = ((padded[midIdx].toInt() and 0xFF) or (padded[midIdx + 1].toInt() shl 8)).toShort().toInt()
        assertEquals(12_000, midSample)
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
    fun voiceGenderClassification_identifiesGoogleVietnameseMaleAndFemaleVoices() {
        assertEquals("male", AiDubbingEngine.classifyVietnameseVoiceGender("vi-vn-x-vid-local"))
        assertEquals("male", AiDubbingEngine.classifyVietnameseVoiceGender("vi-vn-x-vif-network"))
        assertEquals("female", AiDubbingEngine.classifyVietnameseVoiceGender("vi-vn-x-gft-network"))
        assertEquals("female", AiDubbingEngine.classifyVietnameseVoiceGender("vi-vn-x-vie-local"))
    }

    @Test
    fun duckingTargetAndRamp_usesCrisp80msAttack350msHoldAnd280msSwell() {
        val floor = AiDubbingDuckLevel.CINEMA.duckVolume
        assertEquals(floor, AiDubbingEngine.computeDuckTargetVolume(true, 0L, 1_000L, floor), 0.001f)
        assertEquals(floor, AiDubbingEngine.computeDuckTargetVolume(false, 1_000L, 1_300L, floor), 0.001f)
        assertEquals(1.0f, AiDubbingEngine.computeDuckTargetVolume(false, 1_000L, 1_500L, floor), 0.001f)

        val ducked = AiDubbingEngine.stepVolumeRamp(1.0f, floor, 60L)
        assertTrue("Expected fast 80ms duck-down <= 0.35, got $ducked", ducked <= 0.35f && ducked >= floor)

        val swelled = AiDubbingEngine.stepVolumeRamp(floor, 1.0f, 90L)
        assertTrue("Expected smooth 280ms swell-back above floor, got $swelled", swelled > floor && swelled < 0.70f)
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
    fun cinemaStemManifest_binarySearchAndChapterSelectionHandleBoundariesCleanly() {
        val manifest = CinemaStemManifest(
            imdbId = "tt15239678",
            episode = 1,
            voice = "male",
            voiceLabel = "★ Thuyết Minh Rạp (Binh · VieNeu 48kHz)",
            chapterDurationSec = 300,
            qcScorePct = 98.5f,
            chapters = listOf(
                CinemaStemChapter(0, 0L, 300_000L, "https://car.nguyendong.cv/ch0"),
                CinemaStemChapter(1, 300_000L, 300_000L, "https://car.nguyendong.cv/ch1")
            ),
            speechWindows = longArrayOf(3_840L, 11_300L, 52_310L, 56_850L)
        )
        // 90ms lead anticipation triggers duck-down right BEFORE syllable #1
        assertFalse(manifest.isSpeakingAt(3_700L))
        assertTrue(manifest.isSpeakingAt(3_760L))
        assertTrue(manifest.isSpeakingAt(7_500L))
        assertFalse(manifest.isSpeakingAt(11_400L))
        assertTrue(manifest.isSpeakingAt(52_250L))
        assertFalse(manifest.isSpeakingAt(90_000L))

        assertEquals(0, manifest.chapterForPosition(0L)?.index)
        assertEquals(0, manifest.chapterForPosition(299_999L)?.index)
        assertEquals(1, manifest.chapterForPosition(300_000L)?.index)
    }

    @Test
    fun deriveJitGatewayUrl_allowsOnlyRfc1918AndMapsPort8791To8792() {
        assertEquals("http://192.168.1.33:8792", AiDubbingEngine.deriveJitGatewayUrl("http://192.168.1.33:8791"))
        assertEquals("http://192.168.1.33:8792", AiDubbingEngine.deriveJitGatewayUrl("http://192.168.1.33:8791/"))
        assertEquals("http://10.0.0.5:8792", AiDubbingEngine.deriveJitGatewayUrl("http://10.0.0.5:8791"))
        assertEquals("http://172.16.4.2:8792", AiDubbingEngine.deriveJitGatewayUrl("http://172.16.4.2:8791"))
        assertEquals("http://127.0.0.1:8792", AiDubbingEngine.deriveJitGatewayUrl("http://127.0.0.1:8791"))
        // External / HTTPS / arbitrary ports rejected for LAN security
        assertEquals("", AiDubbingEngine.deriveJitGatewayUrl("https://evil.example.com:8791"))
        assertEquals("", AiDubbingEngine.deriveJitGatewayUrl("http://8.8.8.8:8791"))
        assertEquals("", AiDubbingEngine.deriveJitGatewayUrl("http://192.168.1.33:9999"))
    }

    @Test
    fun jitProtocolParser_handlesWarmWakingAndErrorPayloadsCleanly() {
        val warm = JitProtocolParser.parseWarmResponse(
            200,
            """{"ok":true,"status":"warm","warm":true,"voices":{"male":"Thiện Minh","female":"Trúc Ly"}}"""
        )
        assertEquals(JitGatewayState.WARM, warm.state)
        assertEquals("Thiện Minh", warm.maleVoice)
        assertEquals("Trúc Ly", warm.femaleVoice)

        val waking = JitProtocolParser.parseWarmResponse(
            202,
            """{"ok":true,"status":"waking","warm":false,"etaSec":48}"""
        )
        assertEquals(JitGatewayState.WAKING, waking.state)
        assertEquals(48, waking.etaSec)

        val err = JitProtocolParser.parseWarmResponse(
            200,
            """{"ok":true,"status":"error","lastError":"colab_exec_failed"}"""
        )
        assertEquals(JitGatewayState.ERROR, err.state)
        assertEquals("colab_exec_failed", err.error)
    }
}
