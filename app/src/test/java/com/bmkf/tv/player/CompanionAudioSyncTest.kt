package com.bmkf.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class CompanionAudioSyncTest {

    @Test
    fun `pcm delay ring buffer passes through untouched at 0ms while recording rolling history`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 48_000, channelCount = 2)
        ring.setTargetDelayMs(0)

        val input = makeRampPcmStereo(frames = 480, startValue = 1000) // 10ms @ 48kHz stereo
        val output = ByteArray(input.size)
        val written = ring.process(input, input.size, output)

        assertEquals(input.size, written)
        assertTrue(input.contentEquals(output))
        assertEquals(0, ring.currentBufferedMs)
        assertEquals(10, ring.currentHistoryMs)
        assertEquals(180_000, ring.maxSupportedDelayMs)
    }

    @Test
    fun `pcm delay ring buffer supports instant rewind from already-recorded history with zero silence`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 10_000, channelCount = 1) // decimation=1, 20 bytes/ms
        ring.setTargetDelayMs(0)

        val chunkA = makeConstantPcmMono(frames = 1000, value = 11_000) // 0..100ms
        val chunkB = makeConstantPcmMono(frames = 1000, value = 22_000) // 100..200ms
        val chunkC = makeConstantPcmMono(frames = 1000, value = 5_000)  // 200..300ms
        val out = ByteArray(chunkA.size)

        // Listen for 200ms at delay=0ms -> rolling tape now holds [chunkA, chunkB]
        ring.process(chunkA, chunkA.size, out)
        ring.process(chunkB, chunkB.size, out)
        assertEquals(200, ring.currentHistoryMs)

        // User or OCR suddenly jumps delay to +200ms -> ALREADY PRIMED (instant rewind, zero wait!)
        ring.setTargetDelayMs(200)
        assertTrue(ring.isPrimed)
        ring.process(chunkC, chunkC.size, out)

        // After 15ms crossfade, steady output must be chunkA (11_000) immediately!
        val steadySample = readSample(out, frameIndex = 500)
        assertEquals(11_000, steadySample.toInt())
    }

    @Test
    fun `pcm delay ring buffer holds exact target delay when history not yet accumulated`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 10_000, channelCount = 1)
        ring.setTargetDelayMs(100) // 100ms target, 0ms recorded so far -> not primed yet
        assertFalse(ring.isPrimed)

        val chunkA = makeConstantPcmMono(frames = 1000, value = 12_000)
        val chunkB = makeConstantPcmMono(frames = 1000, value = 24_000)
        val out1 = ByteArray(chunkA.size)
        val out2 = ByteArray(chunkB.size)

        // Chunk 1 fills the 100ms delay -> outputs silence
        ring.process(chunkA, chunkA.size, out1)
        assertEquals(100, ring.currentBufferedMs)
        assertTrue(ring.isPrimed)
        assertEquals(0, peakSample(out1))

        // Chunk 2 outputs chunkA (steady samples == 12_000)
        ring.process(chunkB, chunkB.size, out2)
        assertEquals(100, ring.currentBufferedMs)
        assertEquals(12_000, readSample(out2, frameIndex = 500).toInt())
    }

    @Test
    fun `48khz stereo decimation and upsampling preserves signal cleanly across 45s+ delay`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 48_000, channelCount = 2)
        assertEquals(180_000, ring.maxSupportedDelayMs)
        ring.setTargetDelayMs(500) // 500ms delayed playback through 2:1 decimation + 2x linear upsample

        val chunk1 = makeConstantPcmStereo(frames = 24_000, value = 15_000) // 500ms
        val chunk2 = makeConstantPcmStereo(frames = 24_000, value = 25_000) // next 500ms
        val out1 = ByteArray(chunk1.size)
        val out2 = ByteArray(chunk2.size)

        ring.process(chunk1, chunk1.size, out1)
        assertTrue(ring.isPrimed)
        ring.process(chunk2, chunk2.size, out2)

        // Steady frame well past 15ms fade-in should match 15_000 closely
        val leftSample = readStereoSample(out2, frameIndex = 12_000, channel = 0).toInt()
        val rightSample = readStereoSample(out2, frameIndex = 12_000, channel = 1).toInt()
        assertTrue("Expected ~15000, got L=$leftSample", abs(leftSample - 15_000) <= 2)
        assertTrue("Expected ~15000, got R=$rightSample", abs(rightSample - 15_000) <= 2)
    }

    @Test
    fun `exact 180s delay boundary works cleanly across slab wrap-around with zero silence`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 8_000, channelCount = 1) // 16 KB/s -> fast full 200s wrap simulation
        assertEquals(180_000, ring.maxSupportedDelayMs)
        ring.setTargetDelayMs(180_000)

        // Feed 200 seconds of 1-second chunks (each tagged with amplitude = 1000 + sec*50)
        // This crosses ALL 13 slabs (195s capacity) and wraps circularly!
        val out = ByteArray(8_000 * 2)
        for (sec in 0 until 200) {
            val tag = (1_000 + sec * 50).toShort()
            val chunk = makeConstantPcmMono(frames = 8_000, value = tag)
            ring.process(chunk, chunk.size, out)
            if (sec >= 180) {
                // At sec=180..199 with 180s delay, steady output MUST equal chunk from (sec - 180)!
                val expectedTag = 1_000 + (sec - 180) * 50
                val got = readSample(out, frameIndex = 4_000).toInt()
                assertEquals("Wrap boundary mismatch at sec=$sec", expectedTag, got)
            }
        }
        assertTrue(ring.isPrimed)
        assertEquals(180_000, ring.currentBufferedMs)
    }

    @Test
    fun `pcm delay ring buffer clamps extreme 96khz 6ch formats within native RAM budget`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 96_000, channelCount = 6) // 24kHz stored * 12B/frame = 288 KB/s
        ring.setTargetDelayMs(180_000)

        // Must clamp safely within the 20MB direct slab pool without throwing OOM
        assertTrue(ring.maxSupportedDelayMs in 45_000..90_000)
        assertEquals(ring.maxSupportedDelayMs, ring.currentTargetDelayMs)
        assertFalse(ring.isPrimed)
    }

    @Test
    fun `pcm ring preserves partial frame carry over across odd chunk sizes`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 48_000, channelCount = 2) // 8-byte alignment (2 stereo frames = 1 stored frame)
        ring.setTargetDelayMs(0)

        val full = makeRampPcmStereo(frames = 4, startValue = 500) // 16 bytes
        val part1 = full.copyOfRange(0, 9)  // 8 bytes (1 aligned pair) + 1 stray byte
        val part2 = full.copyOfRange(9, 16) // remaining 7 bytes -> completes 2nd pair

        val out1 = ByteArray(16)
        val out2 = ByteArray(16)
        val w1 = ring.process(part1, part1.size, out1)
        val w2 = ring.process(part2, part2.size, out2)

        assertEquals(8, w1)
        assertEquals(8, w2)
        val reconstructed = out1.copyOfRange(0, w1) + out2.copyOfRange(0, w2)
        assertTrue(full.contentEquals(reconstructed))
    }

    @Test
    fun `sign convention supports up to 3 minutes and formats minute labels cleanly`() {
        assertEquals(45_000L, LiveSyncMath.audioDelayForOffset(45_000L))
        assertEquals(0L, LiveSyncMath.videoDelayForOffset(45_000L))

        assertEquals(0L, LiveSyncMath.audioDelayForOffset(-40_000L))
        assertEquals(40_000L, LiveSyncMath.videoDelayForOffset(-40_000L))

        assertEquals(180_000L, LiveSyncMath.audioDelayForOffset(250_000L))
        assertEquals(180_000L, LiveSyncMath.videoDelayForOffset(-250_000L))

        assertEquals("Tiếng lùi 45.0s", LiveSyncMath.formatShortBadge(45_000L))
        assertEquals("Tiếng lùi 1p15s", LiveSyncMath.formatShortBadge(75_000L))
        assertEquals("Tiếng chậm hơn 3p00s", LiveSyncMath.formatOffsetLabel(180_000L))

        assertEquals(500L, LiveSyncMath.acceleratedStepMs(0))
        assertEquals(2_000L, LiveSyncMath.acceleratedStepMs(4))
        assertEquals(5_000L, LiveSyncMath.acceleratedStepMs(10))
        assertEquals(10_000L, LiveSyncMath.acceleratedStepMs(16))
    }

    @Test
    fun `swap inverts sync offset sign cleanly`() {
        assertEquals(-45_000L, LiveSyncMath.invertOffsetForSwap(45_000L))
        assertEquals(3_500L, LiveSyncMath.invertOffsetForSwap(-3_500L))
        assertEquals(0L, LiveSyncMath.invertOffsetForSwap(0L))
    }

    @Test
    fun `fuzzy match pairs SportXZ international titles with Vietnamese BLV titles`() {
        val sxSig = com.bmkf.tv.data.source.SportMatchMerger
            .canonicalMatchSignature("Premier League: Nottingham Forest vs Tottenham Hotspur")
            .substringBefore('@')
        val gvSig = com.bmkf.tv.data.source.SportMatchMerger
            .canonicalMatchSignature("Nottm Forest - Tottenham")
            .substringBefore('@')
        assertTrue(com.bmkf.tv.data.source.SportMatchMerger.matchesTeamPairFuzzy(sxSig, gvSig))

        val unrelated = com.bmkf.tv.data.source.SportMatchMerger
            .canonicalMatchSignature("Arsenal vs Chelsea")
            .substringBefore('@')
        assertTrue(!com.bmkf.tv.data.source.SportMatchMerger.matchesTeamPairFuzzy(sxSig, unrelated))
    }

    @Test
    fun `volume arbiter never mutes main video before companion is playing`() {
        val buffering = VolumeArbiter.resolve(
            companionActive = true,
            companionAudible = false,
            companionDegraded = false,
            ambientMixRatio = 0f,
            dubbingActive = false,
            dubbingRequestedMainVolume = 1f
        )
        assertEquals(1.0f, buffering.mainVideoVolume, 0.001f)
        assertEquals(0.0f, buffering.companionAudioVolume, 0.001f)

        val playing = VolumeArbiter.resolve(
            companionActive = true,
            companionAudible = true,
            companionDegraded = false,
            ambientMixRatio = 0.15f,
            dubbingActive = false,
            dubbingRequestedMainVolume = 1f
        )
        assertEquals(0.15f, playing.mainVideoVolume, 0.001f)
        assertEquals(1.0f, playing.companionAudioVolume, 0.001f)

        val degraded = VolumeArbiter.resolve(
            companionActive = true,
            companionAudible = true,
            companionDegraded = true,
            ambientMixRatio = 0f,
            dubbingActive = false,
            dubbingRequestedMainVolume = 1f
        )
        assertEquals(1.0f, degraded.mainVideoVolume, 0.001f)
        assertEquals(0.0f, degraded.companionAudioVolume, 0.001f)
    }

    @Test
    fun `broadcaster pair offset memory persists within TTL and expires afterwards`() {
        val memory = BroadcasterPairOffsetMemory(ttlMs = 1_000L)
        memory.put("sx", "xl", 45_000L, nowMs = 10_000L)
        assertEquals(45_000L, memory.get("sx", "xl", nowMs = 10_500L))
        assertNull(memory.get("sx", "xl", nowMs = 11_500L))
    }

    private fun makeRampPcmStereo(frames: Int, startValue: Int): ByteArray {
        val buf = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val v = (startValue + i).toShort()
            buf.putShort(v)
            buf.putShort(v)
        }
        return buf.array()
    }

    private fun makeConstantPcmStereo(frames: Int, value: Short): ByteArray {
        val buf = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) {
            buf.putShort(value)
            buf.putShort(value)
        }
        return buf.array()
    }

    private fun makeConstantPcmMono(frames: Int, value: Short): ByteArray {
        val buf = ByteBuffer.allocate(frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames) { buf.putShort(value) }
        return buf.array()
    }

    private fun readSample(pcm: ByteArray, frameIndex: Int): Short {
        val idx = frameIndex * 2
        val lo = pcm[idx].toInt() and 0xFF
        val hi = pcm[idx + 1].toInt() shl 8
        return (hi or lo).toShort()
    }

    private fun readStereoSample(pcm: ByteArray, frameIndex: Int, channel: Int): Short {
        val idx = frameIndex * 4 + channel * 2
        val lo = pcm[idx].toInt() and 0xFF
        val hi = pcm[idx + 1].toInt() shl 8
        return (hi or lo).toShort()
    }

    private fun peakSample(pcm: ByteArray): Int {
        var peak = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt() shl 8
            val v = abs((hi or lo).toShort().toInt())
            if (v > peak) peak = v
            i += 2
        }
        return peak
    }
}
