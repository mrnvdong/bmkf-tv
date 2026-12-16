package com.bmkf.tv

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.livetv.LiveStreamResolver
import com.bmkf.tv.data.livetv.MirrorRaceResult
import com.bmkf.tv.data.livetv.ResolvedLiveStream
import com.bmkf.tv.data.livetv.ResolvedStreamType
import com.bmkf.tv.data.livetv.StreamResolveOutcome
import com.bmkf.tv.data.model.LiveStreamMirror

class LiveStreamResolverTest {

    @Test
    fun detectsUnsupportedSigmaDrmAndFairPlayInHls() {
        val sigmaM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXT-X-KEY:METHOD=AES-128,URI="https://license.sigmadrm.com/license/verify/sigma/123"
            seg0.ts
        """.trimIndent()
        assertNotNull(LiveStreamResolver.detectUnsupportedHlsDrm(sigmaM3u8))

        val cleanM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXT-X-TARGETDURATION:4
            seg0.ts
        """.trimIndent()
        assertNull(LiveStreamResolver.detectUnsupportedHlsDrm(cleanM3u8))
    }

    @Test
    fun detectsDashDrmWithoutClearKeyAndSniffsExtensionlessPayloads() {
        val encryptedMpd = "<MPD><Period><AdaptationSet><ContentProtection schemeIdUri=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"/></AdaptationSet></Period></MPD>"
        assertNotNull(LiveStreamResolver.detectUnsupportedDashDrm(encryptedMpd, hasClearKey = false))
        assertNull(LiveStreamResolver.detectUnsupportedDashDrm(encryptedMpd, hasClearKey = true))

        assertEquals(ResolvedStreamType.HLS, LiveStreamResolver.classifyHeadForTest("text/plain", "#EXTM3U\n#EXT-X-VERSION:3\n"))
        assertEquals(ResolvedStreamType.DASH, LiveStreamResolver.classifyHeadForTest("application/xml", "<?xml version=\"1.0\"?><MPD></MPD>"))
        assertNull(LiveStreamResolver.classifyHeadForTest("text/html", "<!DOCTYPE html><html>404</html>"))
    }

    @Test
    fun racesBackupMirrorsInParallelAndReturnsFastestWinner() = runBlocking {
        val m0 = LiveStreamMirror(url = "https://dead.example/0.m3u8", sourceLabel = "m0")
        val m1 = LiveStreamMirror(url = "https://slow.example/1.m3u8", sourceLabel = "m1")
        val m2 = LiveStreamMirror(url = "https://fast.example/2.m3u8", sourceLabel = "m2")

        val failedIndices = mutableListOf<Int>()
        val result = LiveStreamResolver.resolveMirrors(
            mirrors = listOf(m0, m1, m2),
            startIndex = 0,
            onMirrorFailed = { idx, _, _ -> failedIndices += idx },
            resolver = { mirror ->
                when (mirror.sourceLabel) {
                    "m0" -> StreamResolveOutcome.Unplayable("HTTP 440")
                    "m1" -> {
                        delay(2_500L)
                        StreamResolveOutcome.Unplayable("Slow timeout")
                    }
                    else -> {
                        delay(60L)
                        StreamResolveOutcome.Playable(
                            ResolvedLiveStream(mirror, mirror.url, ResolvedStreamType.HLS, "UA", "")
                        )
                    }
                }
            }
        )

        assertTrue(result is MirrorRaceResult.Found)
        val found = result as MirrorRaceResult.Found
        assertEquals(2, found.mirrorIndex)
        assertEquals("https://fast.example/2.m3u8", found.stream.finalUrl)
        assertTrue(0 in failedIndices)
    }
}
