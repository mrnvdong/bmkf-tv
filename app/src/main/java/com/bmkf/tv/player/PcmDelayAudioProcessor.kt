package com.bmkf.tv.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Sample-accurate circular PCM16 delay line (0..25,000 ms) designed for live TV football
 * Split-Audio sync. Works identically on HLS, MPEG-DASH, and non-seekable HTTP-FLV streams.
 *
 * Guarantees:
 *  - Lazily allocates ring buffer ONLY when targetDelayMs > 0 (0 B RAM when delay == 0).
 *  - Hard memory cap (~6.5 MB) with dynamic effective-delay clamping so unusual 96 kHz / 4-ch
 *    formats can NEVER break ring capacity invariants or corrupt buffered PCM.
 *  - Preserves unaligned partial-frame tail bytes across calls so odd chunk sizes never shift channels.
 *  - Exposes [isPrimed] so the controller keeps original video audio audible until delayed PCM
 *    actually begins emerging (zero initial silence gap!).
 */
class PcmDelayRingBuffer(
    private val maxDelayMs: Int = MAX_AUDIO_DELAY_MS
) {
    private var sampleRate: Int = 48_000
    private var channelCount: Int = 2
    private var bytesPerFrame: Int = 4
    private var requestedDelayMs: Int = 0
    private var effectiveDelayMs: Int = 0
    private var targetDelayBytes: Int = 0

    private var ring: ByteArray? = null
    private var readPos: Int = 0
    private var writePos: Int = 0
    private var bufferedBytes: Int = 0
    private var wasEmittingSilence: Boolean = false
    private var lastFrameSamples: ShortArray = ShortArray(2)
    private var crossfadeScratch: ByteArray = ByteArray(0)

    // Partial-frame carry-over buffer (at most bytesPerFrame - 1 bytes)
    private var carryOver: ByteArray = ByteArray(16)
    private var carryOverLen: Int = 0
    private var mergedScratch: ByteArray = ByteArray(0)

    val currentSampleRate: Int get() = sampleRate
    val currentChannelCount: Int get() = channelCount
    val currentTargetDelayMs: Int get() = effectiveDelayMs
    val maxSupportedDelayMs: Int
        get() {
            val bytesPerSec = sampleRate.toLong() * bytesPerFrame.toLong()
            if (bytesPerSec <= 0L) return maxDelayMs
            val usableCap = (MAX_RING_HARD_CAP_BYTES - RING_HEADROOM_BYTES).coerceAtLeast(bytesPerFrame)
            return ((usableCap.toLong() * 1000L) / bytesPerSec).toInt().coerceIn(0, maxDelayMs)
        }
    val currentBufferedMs: Int
        get() = if (sampleRate <= 0 || bytesPerFrame <= 0) 0
        else ((bufferedBytes.toLong() * 1000L) / (sampleRate.toLong() * bytesPerFrame)).toInt()

    /**
     * True once delayed audio is actually ready to emerge (no longer filling initial silence).
     */
    val isPrimed: Boolean
        get() = targetDelayBytes == 0 || bufferedBytes >= targetDelayBytes

    fun configure(sampleRate: Int, channelCount: Int) {
        val safeRate = sampleRate.coerceIn(8_000, 192_000)
        val safeCh = channelCount.coerceIn(1, 8)
        val formatChanged = safeRate != this.sampleRate || safeCh != this.channelCount
        this.sampleRate = safeRate
        this.channelCount = safeCh
        this.bytesPerFrame = safeCh * 2
        if (lastFrameSamples.size != safeCh) {
            lastFrameSamples = ShortArray(safeCh)
        }
        if (carryOver.size < bytesPerFrame) {
            carryOver = ByteArray(bytesPerFrame)
        }
        recomputeTargetBytes()
        if (formatChanged) {
            ring = null
            readPos = 0
            writePos = 0
            bufferedBytes = 0
            carryOverLen = 0
            wasEmittingSilence = false
            lastFrameSamples.fill(0)
        }
    }

    fun setTargetDelayMs(delayMs: Int) {
        val clamped = delayMs.coerceIn(0, maxDelayMs)
        if (clamped == requestedDelayMs) return
        requestedDelayMs = clamped
        recomputeTargetBytes()
    }

    fun clear() {
        readPos = 0
        writePos = 0
        bufferedBytes = 0
        carryOverLen = 0
        wasEmittingSilence = false
        lastFrameSamples.fill(0)
        if (targetDelayBytes == 0) {
            ring = null
        }
    }

    fun release() {
        ring = null
        crossfadeScratch = ByteArray(0)
        mergedScratch = ByteArray(0)
        readPos = 0
        writePos = 0
        bufferedBytes = 0
        carryOverLen = 0
        wasEmittingSilence = false
        lastFrameSamples.fill(0)
    }

    /**
     * Processes [length] PCM16 bytes from [input] into [output] (offset 0), preserving any
     * non-frame-aligned tail bytes in [carryOver] for the next call.
     * Returns exact number of frame-aligned bytes written into [output].
     */
    fun process(input: ByteArray, length: Int, output: ByteArray): Int {
        val safeInLen = min(length, input.size).coerceAtLeast(0)
        if (safeInLen == 0) return 0

        val totalAvail = carryOverLen + safeInLen
        val alignedLen = alignDown(min(totalAvail, output.size), bytesPerFrame)
        if (alignedLen <= 0) {
            // Still less than 1 full frame: stash in carryOver and wait for more bytes
            System.arraycopy(input, 0, carryOver, carryOverLen, safeInLen)
            carryOverLen += safeInLen
            return 0
        }

        val srcBuf: ByteArray
        if (carryOverLen > 0) {
            if (mergedScratch.size < alignedLen) {
                mergedScratch = ByteArray(alignedLen)
            }
            val takeFromCarry = min(carryOverLen, alignedLen)
            System.arraycopy(carryOver, 0, mergedScratch, 0, takeFromCarry)
            val takeFromInput = alignedLen - takeFromCarry
            if (takeFromInput > 0) {
                System.arraycopy(input, 0, mergedScratch, takeFromCarry, takeFromInput)
            }
            // Save remaining unaligned tail from input
            val newTailLen = safeInLen - takeFromInput
            if (newTailLen > 0) {
                System.arraycopy(input, takeFromInput, carryOver, 0, newTailLen)
            }
            carryOverLen = newTailLen
            srcBuf = mergedScratch
        } else {
            val tailLen = safeInLen - alignedLen
            if (tailLen > 0) {
                System.arraycopy(input, alignedLen, carryOver, 0, tailLen)
            }
            carryOverLen = tailLen
            srcBuf = input
        }

        // Zero-overhead pass-through when no delay is active and ring is already drained
        if (targetDelayBytes == 0 && bufferedBytes == 0) {
            System.arraycopy(srcBuf, 0, output, 0, alignedLen)
            if (wasEmittingSilence) {
                applyFadeIn(output, 0, alignedLen)
                wasEmittingSilence = false
            }
            captureLastFrame(output, alignedLen)
            return alignedLen
        }

        val buf = ensureRingCapacity(max(targetDelayBytes, bufferedBytes) + alignedLen * 2)

        // Clamp targetDelayBytes strictly below buf.size - alignedLen so invariant bufferedBytes <= buf.size always holds
        val safeTarget = min(targetDelayBytes, alignDown((buf.size - alignedLen).coerceAtLeast(0), bytesPerFrame))

        val freeSpace = buf.size - bufferedBytes
        if (alignedLen > freeSpace) {
            val drop = alignUp(alignedLen - freeSpace, bytesPerFrame).coerceAtMost(bufferedBytes)
            advanceRead(drop, buf.size)
        }

        writeToRing(buf, srcBuf, alignedLen)

        val desiredPop = bufferedBytes - safeTarget
        return when {
            desiredPop <= 0 -> {
                output.fill(0, 0, alignedLen)
                if (!wasEmittingSilence) {
                    writeDecayFromLastFrame(output, alignedLen)
                    wasEmittingSilence = true
                }
                lastFrameSamples.fill(0)
                alignedLen
            }

            desiredPop < alignedLen -> {
                val popBytes = alignDown(desiredPop, bytesPerFrame)
                val silenceBytes = alignedLen - popBytes
                if (silenceBytes > 0) {
                    output.fill(0, 0, silenceBytes)
                    if (!wasEmittingSilence) {
                        writeDecayFromLastFrame(output, silenceBytes)
                    }
                }
                if (popBytes > 0) {
                    readFromRing(buf, output, silenceBytes, popBytes)
                    applyFadeIn(output, silenceBytes, popBytes)
                    wasEmittingSilence = false
                    captureLastFrame(output, alignedLen)
                } else {
                    wasEmittingSilence = true
                    lastFrameSamples.fill(0)
                }
                alignedLen
            }

            desiredPop == alignedLen -> {
                readFromRing(buf, output, 0, alignedLen)
                if (wasEmittingSilence) {
                    applyFadeIn(output, 0, alignedLen)
                    wasEmittingSilence = false
                }
                captureLastFrame(output, alignedLen)
                alignedLen
            }

            else -> {
                val excess = alignDown(desiredPop - alignedLen, bytesPerFrame)
                val fadeBytes = min(fadeWindowBytes(), min(excess, alignedLen))
                if (fadeBytes > 0) {
                    if (crossfadeScratch.size < fadeBytes) {
                        crossfadeScratch = ByteArray(fadeBytes)
                    }
                    readFromRing(buf, crossfadeScratch, 0, fadeBytes)
                    val restDrop = excess - fadeBytes
                    if (restDrop > 0) advanceRead(restDrop, buf.size)
                } else if (excess > 0) {
                    advanceRead(excess, buf.size)
                }

                readFromRing(buf, output, 0, alignedLen)
                if (fadeBytes > 0) {
                    applyCrossfade(crossfadeScratch, output, fadeBytes)
                }
                wasEmittingSilence = false
                captureLastFrame(output, alignedLen)
                if (safeTarget == 0 && bufferedBytes == 0) {
                    ring = null
                    readPos = 0
                    writePos = 0
                }
                alignedLen
            }
        }
    }

    private fun recomputeTargetBytes() {
        effectiveDelayMs = requestedDelayMs.coerceIn(0, maxSupportedDelayMs)
        val rawBytes = ((effectiveDelayMs.toLong() * sampleRate.toLong()) / 1000L) * bytesPerFrame.toLong()
        targetDelayBytes = alignDown(rawBytes.coerceIn(0L, (MAX_RING_HARD_CAP_BYTES - RING_HEADROOM_BYTES).toLong()).toInt(), bytesPerFrame)
    }

    private fun ensureRingCapacity(minRequiredBytes: Int): ByteArray {
        val maxCapBytes = alignDown(MAX_RING_HARD_CAP_BYTES, bytesPerFrame)
        val needed = alignUp(minRequiredBytes, bytesPerFrame).coerceAtMost(maxCapBytes)
        val existing = ring
        if (existing != null && existing.size >= needed) {
            return existing
        }
        val targetCap = max(needed, min(maxCapBytes, max(needed * 2, sampleRate * bytesPerFrame * 6)))
            .let { alignDown(min(it, maxCapBytes), bytesPerFrame) }
            .coerceAtLeast(bytesPerFrame * 64)
        val grown = ByteArray(targetCap)
        if (existing != null && bufferedBytes > 0) {
            val copyLen = min(bufferedBytes, grown.size)
            val firstPart = min(copyLen, existing.size - readPos)
            System.arraycopy(existing, readPos, grown, 0, firstPart)
            if (copyLen > firstPart) {
                System.arraycopy(existing, 0, grown, firstPart, copyLen - firstPart)
            }
            readPos = 0
            writePos = copyLen % grown.size
            bufferedBytes = copyLen
        } else {
            readPos = 0
            writePos = 0
            bufferedBytes = 0
        }
        ring = grown
        return grown
    }

    private fun writeToRing(buf: ByteArray, src: ByteArray, len: Int) {
        val firstPart = min(len, buf.size - writePos)
        System.arraycopy(src, 0, buf, writePos, firstPart)
        if (len > firstPart) {
            System.arraycopy(src, firstPart, buf, 0, len - firstPart)
        }
        writePos = (writePos + len) % buf.size
        bufferedBytes += len
    }

    private fun readFromRing(buf: ByteArray, dst: ByteArray, dstOffset: Int, len: Int) {
        val firstPart = min(len, buf.size - readPos)
        System.arraycopy(buf, readPos, dst, dstOffset, firstPart)
        if (len > firstPart) {
            System.arraycopy(buf, 0, dst, dstOffset + firstPart, len - firstPart)
        }
        readPos = (readPos + len) % buf.size
        bufferedBytes -= len
    }

    private fun advanceRead(bytes: Int, capacity: Int) {
        readPos = (readPos + bytes) % capacity
        bufferedBytes = (bufferedBytes - bytes).coerceAtLeast(0)
    }

    private fun fadeWindowBytes(): Int {
        val frames = ((sampleRate.toLong() * FADE_MS) / 1000L).toInt().coerceAtLeast(1)
        return frames * bytesPerFrame
    }

    private fun applyFadeIn(buf: ByteArray, offset: Int, len: Int) {
        val fadeBytes = min(len, fadeWindowBytes())
        val frames = fadeBytes / bytesPerFrame
        if (frames <= 1) return
        for (f in 0 until frames) {
            val gain = f.toFloat() / frames.toFloat()
            val base = offset + f * bytesPerFrame
            for (c in 0 until channelCount) {
                val idx = base + c * 2
                val sample = readShortLe(buf, idx)
                writeShortLe(buf, idx, (sample * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            }
        }
    }

    private fun writeDecayFromLastFrame(buf: ByteArray, len: Int) {
        val fadeBytes = min(len, fadeWindowBytes())
        val frames = fadeBytes / bytesPerFrame
        if (frames <= 1) return
        for (f in 0 until frames) {
            val gain = 1f - (f.toFloat() / frames.toFloat())
            val base = f * bytesPerFrame
            for (c in 0 until channelCount) {
                val idx = base + c * 2
                val v = (lastFrameSamples[c] * gain).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                writeShortLe(buf, idx, v)
            }
        }
    }

    private fun applyCrossfade(fadeOutBuf: ByteArray, targetInOut: ByteArray, fadeBytes: Int) {
        val frames = fadeBytes / bytesPerFrame
        if (frames <= 1) return
        for (f in 0 until frames) {
            val t = f.toFloat() / frames.toFloat()
            val base = f * bytesPerFrame
            for (c in 0 until channelCount) {
                val idx = base + c * 2
                val oldS = readShortLe(fadeOutBuf, idx)
                val newS = readShortLe(targetInOut, idx)
                val mixed = (oldS * (1f - t) + newS * t).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                writeShortLe(targetInOut, idx, mixed)
            }
        }
    }

    private fun captureLastFrame(buf: ByteArray, len: Int) {
        if (len < bytesPerFrame) return
        val base = len - bytesPerFrame
        for (c in 0 until channelCount) {
            lastFrameSamples[c] = readShortLe(buf, base + c * 2)
        }
    }

    companion object {
        const val MAX_AUDIO_DELAY_MS = 25_000
        private const val FADE_MS = 15L
        private const val RING_HEADROOM_BYTES = 256 * 1024
        // Hard cap ~6.5 MB to protect 2 GB RAM Android 9 TV boxes even on unusual 96 kHz / 4ch streams
        private const val MAX_RING_HARD_CAP_BYTES = 6_500_000

        private fun alignDown(value: Int, alignment: Int): Int {
            if (alignment <= 1) return value.coerceAtLeast(0)
            return (value.coerceAtLeast(0) / alignment) * alignment
        }

        private fun alignUp(value: Int, alignment: Int): Int {
            if (alignment <= 1) return value.coerceAtLeast(0)
            return ((value.coerceAtLeast(0) + alignment - 1) / alignment) * alignment
        }

        private fun readShortLe(buf: ByteArray, index: Int): Short {
            val lo = buf[index].toInt() and 0xFF
            val hi = buf[index + 1].toInt() shl 8
            return (hi or lo).toShort()
        }

        private fun writeShortLe(buf: ByteArray, index: Int, value: Short) {
            val v = value.toInt()
            buf[index] = (v and 0xFF).toByte()
            buf[index + 1] = ((v ushr 8) and 0xFF).toByte()
        }
    }
}

/**
 * Media3 [BaseAudioProcessor] adapter wrapping [PcmDelayRingBuffer].
 * Compatible with both Media3 1.4.1 (BMKF TV) and Media3 1.11.1 (BMK TV Home).
 */
@UnstableApi
class PcmDelayAudioProcessor(
    private val onFormatOrFlushChanged: (() -> Unit)? = null
) : BaseAudioProcessor() {

    private val lock = Any()
    private val ringBuffer = PcmDelayRingBuffer()
    private var inScratch = ByteArray(0)
    private var outScratch = ByteArray(0)

    @Volatile
    var isFormatSupported: Boolean = true
        private set

    val isPrimed: Boolean
        get() = synchronized(lock) { ringBuffer.isPrimed }

    val bufferedMs: Int
        get() = synchronized(lock) { ringBuffer.currentBufferedMs }

    val maxSupportedDelayMs: Int
        get() = synchronized(lock) { ringBuffer.maxSupportedDelayMs }

    fun setDelayMs(delayMs: Int) {
        synchronized(lock) {
            ringBuffer.setTargetDelayMs(delayMs)
        }
    }

    fun getDelayMs(): Int = synchronized(lock) { ringBuffer.currentTargetDelayMs }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            isFormatSupported = false
            onFormatOrFlushChanged?.invoke()
            return AudioProcessor.AudioFormat.NOT_SET
        }
        isFormatSupported = true
        synchronized(lock) {
            ringBuffer.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        }
        onFormatOrFlushChanged?.invoke()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val outputBuffer = replaceOutputBuffer(remaining + 32)
        synchronized(lock) {
            if (inScratch.size < remaining) {
                inScratch = ByteArray(remaining)
            }
            val neededOut = remaining + 32
            if (outScratch.size < neededOut) {
                outScratch = ByteArray(neededOut)
            }
            inputBuffer.get(inScratch, 0, remaining)
            val written = ringBuffer.process(inScratch, remaining, outScratch)
            if (written > 0) {
                outputBuffer.put(outScratch, 0, written)
            }
        }
        outputBuffer.flip()
    }

    @Suppress("DEPRECATION")
    override fun onFlush() {
        synchronized(lock) {
            ringBuffer.clear()
        }
        onFormatOrFlushChanged?.invoke()
    }

    override fun onReset() {
        synchronized(lock) {
            ringBuffer.release()
            inScratch = ByteArray(0)
            outScratch = ByteArray(0)
        }
    }
}
