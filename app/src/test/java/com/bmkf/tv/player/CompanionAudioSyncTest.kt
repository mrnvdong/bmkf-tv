package com.bmkf.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CompanionAudioSyncTest {

    @Test
    fun `pcm delay ring buffer passes through cleanly at 0ms delay`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 48_000, channelCount = 2)
        ring.setTargetDelayMs(0)

        val input = makeRampPcm(frames = 480, startValue = 1000)
        val output = ByteArray(input.size)
        val written = ring.process(input, input.size, output)

        assertEquals(input.size, written)
        assertTrue(input.contentEquals(output))
        assertEquals(0, ring.currentBufferedMs)
    }

    @Test
    fun `pcm delay ring buffer holds exact target delay and emits delayed audio`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 10_000, channelCount = 1) // 20 bytes/ms -> easy exact math
        ring.setTargetDelayMs(100) // 2000 bytes = 1000 frames

        val chunkA = makeConstantPcm(frames = 1000, value = 12_000) // 100ms of signal
        val chunkB = makeConstantPcm(frames = 1000, value = 24_000) // next 100ms
        val out1 = ByteArray(chunkA.size)
        val out2 = ByteArray(chunkB.size)

        // Chunk 1 should output silence while filling the 100ms delay ring
        ring.process(chunkA, chunkA.size, out1)
        assertEquals(100, ring.currentBufferedMs)
        assertEquals(0, peakSample(out1))

        // Chunk 2 should output chunkA (after 15ms fade-in ramp, steady samples equal 12_000)
        ring.process(chunkB, chunkB.size, out2)
        assertEquals(100, ring.currentBufferedMs)
        val steadySample = readSample(out2, frameIndex = 500)
        assertEquals(12_000, steadySample.toInt())
    }

    @Test
    fun `pcm delay ring buffer reduces delay cleanly without throwing or desyncing`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 10_000, channelCount = 1)
        ring.setTargetDelayMs(200)

        val chunk = makeConstantPcm(frames = 1000, value = 10_000)
        val out = ByteArray(chunk.size)
        repeat(3) { ring.process(chunk, chunk.size, out) }
        assertEquals(200, ring.currentBufferedMs)

        // Drop target back to 50ms -> ring trims oldest 150ms immediately with crossfade
        ring.setTargetDelayMs(50)
        ring.process(chunk, chunk.size, out)
        assertEquals(50, ring.currentBufferedMs)
        assertTrue(peakSample(out) > 8_000)

        // Drop target to 0ms -> fully drains
        ring.setTargetDelayMs(0)
        ring.process(chunk, chunk.size, out)
        assertEquals(0, ring.currentBufferedMs)
        assertTrue(ring.isPrimed)
    }

    @Test
    fun `pcm ring tracks priming gate and clamps extreme 96khz 4ch formats safely`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 96_000, channelCount = 4) // 768 KB/s -> exceeds 6.5 MB for 25s
        ring.setTargetDelayMs(25_000)

        // Effective target must clamp safely below 25s to obey the 6.5MB TV RAM hard cap
        assertTrue(ring.maxSupportedDelayMs in 5_000..9_000)
        assertEquals(ring.maxSupportedDelayMs, ring.currentTargetDelayMs)
        assertTrue(!ring.isPrimed)

        val smallChunk = ByteArray(960 * 8) // 10ms of 96kHz 4ch
        val out = ByteArray(smallChunk.size)
        ring.process(smallChunk, smallChunk.size, out)
        assertTrue(ring.currentBufferedMs <= ring.maxSupportedDelayMs)
    }

    @Test
    fun `pcm ring preserves partial frame carry over across odd chunk sizes`() {
        val ring = PcmDelayRingBuffer()
        ring.configure(sampleRate = 48_000, channelCount = 2) // 4 bytes/frame
        ring.setTargetDelayMs(0)

        val full = makeRampPcm(frames = 4, startValue = 500) // 16 bytes
        val part1 = full.copyOfRange(0, 5)  // 1 frame + 1 stray byte
        val part2 = full.copyOfRange(5, 16) // remaining 11 bytes -> 3 frames total

        val out1 = ByteArray(16)
        val out2 = ByteArray(16)
        val w1 = ring.process(part1, part1.size, out1)
        val w2 = ring.process(part2, part2.size, out2)

        assertEquals(4, w1)
        assertEquals(12, w2)
        val reconstructed = out1.copyOfRange(0, w1) + out2.copyOfRange(0, w2)
        assertTrue(full.contentEquals(reconstructed))
    }

    @Test
    fun `swap inverts sync offset sign cleanly`() {
        assertEquals(-4_000L, LiveSyncMath.invertOffsetForSwap(4_000L))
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
    fun `sign convention keeps one side zero at all times`() {
        assertEquals(3_500L, LiveSyncMath.audioDelayForOffset(3_500L))
        assertEquals(0L, LiveSyncMath.videoDelayForOffset(3_500L))

        assertEquals(0L, LiveSyncMath.audioDelayForOffset(-4_000L))
        assertEquals(4_000L, LiveSyncMath.videoDelayForOffset(-4_000L))

        assertEquals(25_000L, LiveSyncMath.audioDelayForOffset(99_000L))
        assertEquals(25_000L, LiveSyncMath.videoDelayForOffset(-99_000L))
    }

    @Test
    fun `volume arbiter never mutes main video before companion is playing`() {
        // Resolving / Buffering -> original video stays 100% audible!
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

        // Playing -> main drops to ambientMixRatio (0%), companion at 100%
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

        // Degraded (rebuffer > 8s) -> fail-safe restores main video audio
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
        memory.put("gv", "xl", 4_500L, nowMs = 10_000L)
        assertEquals(4_500L, memory.get("gv", "xl", nowMs = 10_500L))
        assertNull(memory.get("gv", "xl", nowMs = 11_500L))
    }

    private fun makeRampPcm(frames: Int, startValue: Int): ByteArray {
        val buf = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val v = (startValue + i).toShort()
            buf.putShort(v)
            buf.putShort(v)
        }
        return buf.array()
    }

    private fun makeConstantPcm(frames: Int, value: Short): ByteArray {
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

    private fun peakSample(pcm: ByteArray): Int {
        var peak = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt() shl 8
            val v = kotlin.math.abs((hi or lo).toShort().toInt())
            if (v > peak) peak = v
            i += 2
        }
        return peak
    }
}
