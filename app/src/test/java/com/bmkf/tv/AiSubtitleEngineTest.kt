package com.bmkf.tv

import com.bmkf.tv.data.model.SubtitleTrack
import com.bmkf.tv.data.subtitle.AiSubtitleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSubtitleEngineTest {

    @Test
    fun parseSubtitleContentHandlesSrtWebVttTagsAndWatermarkFiltering() {
        val sampleSrt = "\uFEFF" + """
            1
            00:00:01,500 --> 00:00:04,200
            {\an8}<i>Paul, listen to me carefully.</i>

            2
            00:00:05,000 --> 00:00:08,800
            We must cross the desert before sunrise.
            <b>Stilgar</b> is waiting!

            3
            00:00:10,000 --> 00:00:14,000
            Downloaded from OpenSubtitles.org
        """.trimIndent()

        val srtCues = AiSubtitleEngine.parseSubtitleContent(sampleSrt)
        // Watermark cue #3 is stripped automatically
        assertEquals(2, srtCues.size)
        assertEquals(1_500L, srtCues[0].startMs)
        assertEquals(4_200L, srtCues[0].endMs)
        assertEquals("Paul, listen to me carefully.", srtCues[0].sourceText)
        assertEquals("We must cross the desert before sunrise.\nStilgar is waiting!", srtCues[1].sourceText)

        // Binary lookup verification
        val cueArr = srtCues.toTypedArray()
        assertNull(AiSubtitleEngine.findCueAt(cueArr, 900L))
        assertEquals("Paul, listen to me carefully.", AiSubtitleEngine.findCueAt(cueArr, 2_500L)?.sourceText)
        assertNull(AiSubtitleEngine.findCueAt(cueArr, 4_500L))
        assertNotNull(AiSubtitleEngine.findCueAt(cueArr, 6_000L))

        val sampleVtt = """
            WEBVTT
            Kind: captions
            Language: en

            NOTE This is a comment block

            01:15.250 --> 01:18.900 align:middle line:90%
            Hello &amp; welcome back!
        """.trimIndent()

        val vttCues = AiSubtitleEngine.parseSubtitleContent(sampleVtt)
        assertEquals(1, vttCues.size)
        assertEquals(75_250L, vttCues[0].startMs)
        assertEquals(78_900L, vttCues[0].endMs)
        assertEquals("Hello & welcome back!", vttCues[0].sourceText)
    }

    @Test
    fun selectNextSeekAwareBatchPrioritizesViewerPositionAndBackfillsEarlierCues() {
        val rawSrt = (0 until 10).joinToString("\n\n") { idx ->
            val startSec = idx * 10
            val endSec = startSec + 8
            "${idx + 1}\n00:00:${startSec.toString().padStart(2, '0')},000 --> 00:00:${endSec.toString().padStart(2, '0')},000\nLine $idx"
        }
        val cues = AiSubtitleEngine.parseSubtitleContent(rawSrt).toTypedArray()
        val flags = BooleanArray(cues.size)

        // Viewer seeked to 52s (Cue #5 is 50s..58s, lookbehind 44s includes Cue #4: 40s..48s)
        val firstBatch = AiSubtitleEngine.selectNextSeekAwareBatch(
            cues = cues,
            translatedFlags = flags,
            viewerPositionMs = 52_000L,
            maxBatchSize = 3
        )
        assertEquals(listOf(4, 5, 6), firstBatch)
        firstBatch.forEach { flags[it] = true }

        // Next batch continues forward from 7..9
        val secondBatch = AiSubtitleEngine.selectNextSeekAwareBatch(
            cues = cues,
            translatedFlags = flags,
            viewerPositionMs = 55_000L,
            maxBatchSize = 4
        )
        assertEquals(listOf(7, 8, 9), secondBatch)
        secondBatch.forEach { flags[it] = true }

        // Everything ahead is done -> backfills cues 0..3 from beginning!
        val backfillBatch = AiSubtitleEngine.selectNextSeekAwareBatch(
            cues = cues,
            translatedFlags = flags,
            viewerPositionMs = 55_000L,
            maxBatchSize = 5
        )
        assertEquals(listOf(0, 1, 2, 3), backfillBatch)
    }

    @Test
    fun parseEdgeAndGtxResponsesAndDetectDubbedOrVietnameseTracks() {
        val edgeJson = """
            {"ok":true,"engine":"@cf/aisingapore/gemma-sea-lion-v4-27b-it","cached":false,"lines":[{"i":4,"t":"Xin chào"},{"i":5,"t":"Chạy mau!\nĐừng quay lại."}]}
        """.trimIndent()
        val parsed = AiSubtitleEngine.parseEdgeAiResponse(edgeJson)
        assertNotNull(parsed)
        assertEquals("Xin chào", parsed!!.translations[4])
        assertEquals("Chạy mau!\nĐừng quay lại.", parsed.translations[5])

        assertTrue(AiSubtitleEngine.looksAlreadyVietnamese("Chúng ta phải vượt qua sa mạc"))
        assertFalse(AiSubtitleEngine.looksAlreadyVietnamese("We must cross the desert"))

        assertTrue(AiSubtitleEngine.isVietnameseDubbedContext("Thuyết minh", "VIP #1 (Thuyết Minh)", "HLS"))
        assertFalse(AiSubtitleEngine.isVietnameseDubbedContext("Vietsub", "Phụ đề #1", "NoTorrent • 4K"))

        val tracks = listOf(
            SubtitleTrack(url = "https://subs.test/es.srt", language = "es", label = "Español"),
            SubtitleTrack(url = "https://subs.test/en.srt", language = "en", label = "English #1")
        )
        assertFalse(AiSubtitleEngine.hasHumanVietnameseTrack(tracks))
        assertEquals("en", AiSubtitleEngine.pickBestForeignTrackForAi(tracks)?.language)
    }
}
