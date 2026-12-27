package com.bmkf.tv.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Rolling-History Linear-PCM16 Audio Delay Engine (0 .. 180,000 ms / 3 minutes) built for
 * 2 GB RAM Android 9 TV boxes (192 MB Java Dalvik heap limit).
 *
 * Key engineering invariants:
 *  - **Zero Java Heap pressure:** History tape lives inside lazily allocated, pooled native
 *    [ByteBuffer.allocateDirect] slabs (~1.44 MB per 15s slab @ 24 kHz stereo, max 13 slabs =
 *    ~18.7 MB native RAM for a full 195s tape -> **180s usable delay + 15s wrap headroom**).
 *    Slabs are REUSED across flushes/channel switches (no Android 9 DirectByteBuffer Cleaner leak!).
 *  - **Zero ADPCM distortion:** Uses linear 16-bit PCM with 2:1 box-filter decimation for
 *    44.1/48 kHz streams (22.05/24 kHz true stereo = 12 kHz broadcast bandwidth, immune to
 *    commentator shout / referee whistle slope-overload!) and 2x linear interpolation on read.
 *    At `delay == 0`, output passes through 100% untouched native 48 kHz PCM while quietly recording
 *    rolling history in the background.
 *  - **Instant History Rewind:** Because the tape records continuously while companion audio plays,
 *    jumping from `0s` -> `+45s` after listening for 50s rewinds inside already-recorded history
 *    in **15 ms with crossfade** — ZERO 45-second wait!
 *  - **Thread-safe & Wrap-safe:** Uses monotonic `Int64` frame counters (`globalWrittenStoredFrames`),
 *    strict 1-slab writer-vs-reader safety margin, and applies `setTargetDelayMs()` atomically
 *    on the audio thread with 15 ms anti-click crossfading.
 */
class PcmDelayRingBuffer(
    private val maxDelayMs: Int = MAX_AUDIO_DELAY_MS
) {
    private var sampleRate: Int = 48_000
    private var channelCount: Int = 2
    private var bytesPerFrame: Int = 4
    private var decimation: Int = 2
    private var storedSampleRate: Int = 24_000
    private var inputAlignmentBytes: Int = 8

    // Slab pool geometry (exact integer stored frames per slab — never splits a frame across slabs)
    private var framesPerSlab: Int = 24_000 * SLAB_DURATION_SEC
    private var slabByteSize: Int = framesPerSlab * 4
    private var maxSlabs: Int = MAX_TOTAL_SLABS
    private var usableHistoryFrames: Long = (MAX_TOTAL_SLABS - HEADROOM_SLABS).toLong() * framesPerSlab
    private var totalRingCapacityFrames: Long = MAX_TOTAL_SLABS.toLong() * framesPerSlab
    private var slabs: Array<ByteBuffer?> = arrayOfNulls(MAX_TOTAL_SLABS)

    @Volatile
    private var requestedDelayMs: Int = 0
    @Volatile
    private var effectiveDelayMs: Int = 0
    @Volatile
    private var targetDelayStoredFrames: Long = 0L

    // Audio-thread owned timeline state (monotonic Int64 stored-frame counters)
    @Volatile
    private var globalWrittenStoredFrames: Long = 0L
    private var appliedDelayStoredFrames: Long = 0L
    private var wasEmittingSilence: Boolean = false
    private var lastFrameSamples: ShortArray = ShortArray(2)
    private var prevUpsampleFrame: ShortArray = ShortArray(2)
    private var hasPrevUpsampleFrame: Boolean = false

    // Scratch buffers (audio thread only)
    private var carryOver: ByteArray = ByteArray(32)
    private var carryOverLen: Int = 0
    private var mergedScratch: ByteArray = ByteArray(0)
    private var storedWriteScratch: ByteArray = ByteArray(0)
    private var storedReadScratch: ByteArray = ByteArray(0)
    private var crossfadeReadScratch: ByteArray = ByteArray(0)
    private var crossfadeOutScratch: ByteArray = ByteArray(0)

    val currentSampleRate: Int get() = sampleRate
    val currentChannelCount: Int get() = channelCount
    val currentTargetDelayMs: Int get() = effectiveDelayMs

    val maxSupportedDelayMs: Int
        get() {
            if (storedSampleRate <= 0) return maxDelayMs
            val capMs = ((usableHistoryFrames * 1000L) / storedSampleRate.toLong()).toInt()
            return capMs.coerceIn(0, maxDelayMs)
        }

    /**
     * Effective buffered delay currently available in the history tape toward [currentTargetDelayMs].
     * When `targetDelay == 0`, returns 0 (pass-through). When `targetDelay > 0`, returns
     * `min(recordedHistoryMs, targetDelayMs)` so priming countdown UI stays 100% accurate.
     */
    val currentBufferedMs: Int
        get() {
            val target = effectiveDelayMs
            if (target <= 0 || storedSampleRate <= 0) return 0
            val availMs = currentHistoryMs
            return min(availMs, target)
        }

    /**
     * Total contiguous rolling history currently captured on tape (up to [maxSupportedDelayMs]).
     */
    val currentHistoryMs: Int
        get() {
            if (storedSampleRate <= 0) return 0
            val availFrames = min(globalWrittenStoredFrames, usableHistoryFrames)
            return ((availFrames * 1000L) / storedSampleRate.toLong()).toInt()
        }

    /**
     * True once delayed audio can emerge immediately (either delay == 0 or rolling tape already
     * contains >= targetDelayMs of recorded audio).
     */
    val isPrimed: Boolean
        get() {
            val target = targetDelayStoredFrames
            return target <= 0L || globalWrittenStoredFrames >= target
        }

    fun configure(sampleRate: Int, channelCount: Int) {
        val safeRate = sampleRate.coerceIn(8_000, 192_000)
        val safeCh = channelCount.coerceIn(1, 8)
        val formatChanged = safeRate != this.sampleRate || safeCh != this.channelCount

        this.sampleRate = safeRate
        this.channelCount = safeCh
        this.bytesPerFrame = safeCh * 2
        this.decimation = when {
            safeRate > 56_000 -> 4
            safeRate > 24_000 -> 2
            else -> 1
        }
        this.storedSampleRate = (safeRate / decimation).coerceAtLeast(8_000)
        this.inputAlignmentBytes = bytesPerFrame * decimation

        // Compute slab geometry respecting strict native RAM hard cap (~19.5 MB max)
        val perSlabFrames = storedSampleRate * SLAB_DURATION_SEC
        val perSlabBytes = perSlabFrames * bytesPerFrame
        val maxAffordableSlabs = (MAX_DIRECT_POOL_BYTES / perSlabBytes.coerceAtLeast(1))
            .coerceIn(HEADROOM_SLABS + 1, MAX_TOTAL_SLABS)

        val geometryChanged = formatChanged ||
            perSlabFrames != this.framesPerSlab ||
            perSlabBytes != this.slabByteSize ||
            maxAffordableSlabs != this.maxSlabs

        this.framesPerSlab = perSlabFrames
        this.slabByteSize = perSlabBytes
        this.maxSlabs = maxAffordableSlabs
        this.totalRingCapacityFrames = maxAffordableSlabs.toLong() * perSlabFrames.toLong()
        this.usableHistoryFrames = (maxAffordableSlabs - HEADROOM_SLABS).toLong() * perSlabFrames.toLong()

        if (lastFrameSamples.size != safeCh) {
            lastFrameSamples = ShortArray(safeCh)
        }
        if (prevUpsampleFrame.size != safeCh) {
            prevUpsampleFrame = ShortArray(safeCh)
        }
        if (carryOver.size < inputAlignmentBytes) {
            carryOver = ByteArray(inputAlignmentBytes)
        }

        if (geometryChanged) {
            // Only drop/resize slab pool when byte geometry actually changes
            if (slabs.size != maxAffordableSlabs || slabs.any { it != null && it.capacity() != perSlabBytes }) {
                slabs = arrayOfNulls(maxAffordableSlabs)
            }
            resetCursorsOnly()
        }
        recomputeTargetFrames()
    }

    fun setTargetDelayMs(delayMs: Int) {
        val clamped = delayMs.coerceIn(0, maxDelayMs)
        if (clamped == requestedDelayMs) return
        requestedDelayMs = clamped
        recomputeTargetFrames()
    }

    /**
     * Resets stream playback cursors while REUSING already-allocated native direct slabs
     * (prevents Android 9 DirectByteBuffer Cleaner GC thrashing on channel switches!).
     */
    fun clear() {
        resetCursorsOnly()
    }

    /**
     * Releases all native direct slabs when the player/activity is permanently torn down.
     */
    fun release() {
        resetCursorsOnly()
        slabs.fill(null)
        mergedScratch = ByteArray(0)
        storedWriteScratch = ByteArray(0)
        storedReadScratch = ByteArray(0)
        crossfadeReadScratch = ByteArray(0)
        crossfadeOutScratch = ByteArray(0)
    }

    /**
     * Processes [length] PCM16 bytes from [input] into [output] (offset 0), preserving any
     * non-aligned tail bytes in [carryOver] for the next call.
     * Returns exact number of aligned bytes written into [output].
     */
    fun process(input: ByteArray, length: Int, output: ByteArray): Int {
        val safeInLen = min(length, input.size).coerceAtLeast(0)
        if (safeInLen == 0) return 0

        val totalAvail = carryOverLen + safeInLen
        val alignedLen = alignDown(min(totalAvail, output.size), inputAlignmentBytes)
        if (alignedLen <= 0) {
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

        val inFrames = alignedLen / bytesPerFrame
        val storedFramesThisChunk = inFrames / decimation
        if (storedFramesThisChunk <= 0) return 0

        // 1. Always append decimated linear PCM into our rolling direct-memory history tape
        val writeStartFrame = globalWrittenStoredFrames
        appendDecimatedToHistory(srcBuf, storedFramesThisChunk)
        val writeEndFrame = writeStartFrame + storedFramesThisChunk
        globalWrittenStoredFrames = writeEndFrame

        // 2. Snapshot target delay atomically on audio thread
        val desiredDelay = targetDelayStoredFrames.coerceIn(0L, usableHistoryFrames)
        val prevApplied = appliedDelayStoredFrames

        // Case A: Delay == 0 -> emit untouched native-rate input directly!
        if (desiredDelay == 0L) {
            System.arraycopy(srcBuf, 0, output, 0, alignedLen)
            if (wasEmittingSilence) {
                applyFadeIn(output, 0, alignedLen)
                wasEmittingSilence = false
            } else if (prevApplied > 0L) {
                // Smoothly crossfade out of previous delayed audio into live 0ms audio
                val fadeBytes = min(fadeWindowBytes(), alignedLen)
                val oldChunk = renderCrossfadeTailFromHistory(
                    writeStartFrame = writeStartFrame,
                    writeEndFrame = writeEndFrame,
                    oldDelayFrames = prevApplied,
                    fadeBytes = fadeBytes
                )
                if (oldChunk != null) {
                    applyCrossfade(oldChunk, output, fadeBytes)
                }
            }
            appliedDelayStoredFrames = 0L
            hasPrevUpsampleFrame = false
            captureLastFrame(output, alignedLen)
            return alignedLen
        }

        // Case B: History tape hasn't accumulated `desiredDelay` yet -> emit clean silence while priming
        val readStart = writeStartFrame - desiredDelay
        if (readStart < 0L) {
            val readyFramesInChunk = (writeEndFrame - desiredDelay).coerceAtLeast(0L).toInt()
                .coerceAtMost(storedFramesThisChunk)
            if (readyFramesInChunk <= 0) {
                output.fill(0, 0, alignedLen)
                if (!wasEmittingSilence) {
                    writeDecayFromLastFrame(output, alignedLen)
                    wasEmittingSilence = true
                }
                lastFrameSamples.fill(0)
                appliedDelayStoredFrames = desiredDelay
                hasPrevUpsampleFrame = false
                return alignedLen
            }

            // Transition chunk: partial silence followed by first primed delayed samples
            val readyOutBytes = readyFramesInChunk * decimation * bytesPerFrame
            val silenceBytes = (alignedLen - readyOutBytes).coerceAtLeast(0)
            if (silenceBytes > 0) {
                output.fill(0, 0, silenceBytes)
                if (!wasEmittingSilence) {
                    writeDecayFromLastFrame(output, silenceBytes)
                }
            }
            hasPrevUpsampleFrame = false
            readAndUpsampleFromHistory(
                startStoredFrame = 0L,
                storedFrames = readyFramesInChunk,
                dst = output,
                dstOffset = silenceBytes
            )
            applyFadeIn(output, silenceBytes, readyOutBytes)
            wasEmittingSilence = false
            appliedDelayStoredFrames = desiredDelay
            captureLastFrame(output, alignedLen)
            return alignedLen
        }

        // Case C: Fully primed! Read exact delayed frames from history tape (instant rewind!)
        val jumpedDelay = prevApplied != desiredDelay
        var oldCrossfadeBuf: ByteArray? = null
        val fadeBytes = if (jumpedDelay && !wasEmittingSilence) min(fadeWindowBytes(), alignedLen) else 0
        if (fadeBytes > 0) {
            oldCrossfadeBuf = if (prevApplied == 0L) {
                if (crossfadeOutScratch.size < fadeBytes) {
                    crossfadeOutScratch = ByteArray(fadeBytes)
                }
                System.arraycopy(srcBuf, 0, crossfadeOutScratch, 0, fadeBytes)
                crossfadeOutScratch
            } else {
                renderCrossfadeTailFromHistory(
                    writeStartFrame = writeStartFrame,
                    writeEndFrame = writeEndFrame,
                    oldDelayFrames = prevApplied,
                    fadeBytes = fadeBytes
                )
            }
        }

        if (jumpedDelay) {
            hasPrevUpsampleFrame = false
        }
        readAndUpsampleFromHistory(
            startStoredFrame = readStart,
            storedFrames = storedFramesThisChunk,
            dst = output,
            dstOffset = 0
        )

        if (wasEmittingSilence) {
            applyFadeIn(output, 0, alignedLen)
            wasEmittingSilence = false
        } else if (oldCrossfadeBuf != null && fadeBytes > 0) {
            applyCrossfade(oldCrossfadeBuf, output, fadeBytes)
        }

        appliedDelayStoredFrames = desiredDelay
        captureLastFrame(output, alignedLen)
        return alignedLen
    }

    private fun resetCursorsOnly() {
        globalWrittenStoredFrames = 0L
        appliedDelayStoredFrames = 0L
        carryOverLen = 0
        wasEmittingSilence = false
        lastFrameSamples.fill(0)
        prevUpsampleFrame.fill(0)
        hasPrevUpsampleFrame = false
    }

    private fun recomputeTargetFrames() {
        effectiveDelayMs = requestedDelayMs.coerceIn(0, maxSupportedDelayMs)
        val rawFrames = (effectiveDelayMs.toLong() * storedSampleRate.toLong()) / 1000L
        targetDelayStoredFrames = rawFrames.coerceIn(0L, usableHistoryFrames)
    }

    private fun getOrAllocSlab(slabIdx: Int): ByteBuffer {
        val existing = slabs[slabIdx]
        if (existing != null) return existing
        val created = ByteBuffer.allocateDirect(slabByteSize).order(ByteOrder.LITTLE_ENDIAN)
        slabs[slabIdx] = created
        return created
    }

    private fun appendDecimatedToHistory(srcPcm: ByteArray, storedFrames: Int) {
        val storedBytes = storedFrames * bytesPerFrame
        val packed: ByteArray
        if (decimation == 1) {
            packed = srcPcm
        } else {
            if (storedWriteScratch.size < storedBytes) {
                storedWriteScratch = ByteArray(storedBytes)
            }
            val dec = decimation
            val ch = channelCount
            val bpf = bytesPerFrame
            var dstPos = 0
            for (sf in 0 until storedFrames) {
                val groupBase = sf * dec * bpf
                for (c in 0 until ch) {
                    var sum = 0
                    val chOff = c * 2
                    for (k in 0 until dec) {
                        sum += readShortLe(srcPcm, groupBase + k * bpf + chOff).toInt()
                    }
                    val avg = (sum / dec).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    writeShortLe(storedWriteScratch, dstPos, avg)
                    dstPos += 2
                }
            }
            packed = storedWriteScratch
        }

        var remaining = storedFrames
        var srcByteOffset = 0
        var frameCursor = globalWrittenStoredFrames
        while (remaining > 0) {
            val ringFrame = (frameCursor % totalRingCapacityFrames).toInt()
            val slabIdx = ringFrame / framesPerSlab
            val frameInSlab = ringFrame % framesPerSlab
            val framesHere = min(remaining, framesPerSlab - frameInSlab)
            val bytesHere = framesHere * bytesPerFrame
            val slab = getOrAllocSlab(slabIdx)
            slab.position(frameInSlab * bytesPerFrame)
            slab.put(packed, srcByteOffset, bytesHere)
            srcByteOffset += bytesHere
            frameCursor += framesHere
            remaining -= framesHere
        }
    }

    private fun readStoredFramesFromHistory(startStoredFrame: Long, storedFrames: Int, dst: ByteArray) {
        var remaining = storedFrames
        var dstByteOffset = 0
        var frameCursor = startStoredFrame
        // Keep a 2-second write-wrap guard inside the 15s headroom slab so exact 180s delay
        // (`readStart = writeEnd - chunk - 180s`) STILL has ~13 full seconds of valid readable margin!
        val writeWrapGuardFrames = (storedSampleRate * 2L).coerceAtMost(framesPerSlab.toLong() / 2L)
        val oldestReadable = max(0L, globalWrittenStoredFrames - totalRingCapacityFrames + writeWrapGuardFrames)
        while (remaining > 0) {
            if (frameCursor < oldestReadable || frameCursor >= globalWrittenStoredFrames) {
                val bytesZero = remaining * bytesPerFrame
                dst.fill(0, dstByteOffset, dstByteOffset + bytesZero)
                return
            }
            val ringFrame = (frameCursor % totalRingCapacityFrames).toInt()
            val slabIdx = ringFrame / framesPerSlab
            val frameInSlab = ringFrame % framesPerSlab
            val framesHere = min(remaining, framesPerSlab - frameInSlab)
            val bytesHere = framesHere * bytesPerFrame
            val slab = slabs[slabIdx]
            if (slab == null) {
                dst.fill(0, dstByteOffset, dstByteOffset + bytesHere)
            } else {
                slab.position(frameInSlab * bytesPerFrame)
                slab.get(dst, dstByteOffset, bytesHere)
            }
            dstByteOffset += bytesHere
            frameCursor += framesHere
            remaining -= framesHere
        }
    }

    private fun readAndUpsampleFromHistory(
        startStoredFrame: Long,
        storedFrames: Int,
        dst: ByteArray,
        dstOffset: Int
    ) {
        if (storedFrames <= 0) return
        val storedBytes = storedFrames * bytesPerFrame
        if (decimation == 1) {
            if (dstOffset == 0) {
                readStoredFramesFromHistory(startStoredFrame, storedFrames, dst)
            } else {
                if (storedReadScratch.size < storedBytes) storedReadScratch = ByteArray(storedBytes)
                readStoredFramesFromHistory(startStoredFrame, storedFrames, storedReadScratch)
                System.arraycopy(storedReadScratch, 0, dst, dstOffset, storedBytes)
            }
            return
        }

        if (storedReadScratch.size < storedBytes) {
            storedReadScratch = ByteArray(storedBytes)
        }
        readStoredFramesFromHistory(startStoredFrame, storedFrames, storedReadScratch)

        val dec = decimation
        val ch = channelCount
        val bpf = bytesPerFrame
        var outPos = dstOffset

        for (sf in 0 until storedFrames) {
            val curBase = sf * bpf
            for (k in 0 until dec) {
                // Linear interpolation between previous stored frame and current stored frame
                val fracNum = k + 1
                for (c in 0 until ch) {
                    val curSample = readShortLe(storedReadScratch, curBase + c * 2).toInt()
                    val prevSample = if (hasPrevUpsampleFrame) prevUpsampleFrame[c].toInt() else curSample
                    val interp = prevSample + ((curSample - prevSample) * fracNum) / dec
                    writeShortLe(
                        dst,
                        outPos,
                        interp.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    )
                    outPos += 2
                }
            }
            for (c in 0 until ch) {
                prevUpsampleFrame[c] = readShortLe(storedReadScratch, curBase + c * 2)
            }
            hasPrevUpsampleFrame = true
        }
    }

    private fun renderCrossfadeTailFromHistory(
        writeStartFrame: Long,
        writeEndFrame: Long,
        oldDelayFrames: Long,
        fadeBytes: Int
    ): ByteArray? {
        val alignedFadeBytes = alignDown(fadeBytes, inputAlignmentBytes)
        if (alignedFadeBytes <= 0) return null
        val oldStart = writeStartFrame - oldDelayFrames
        val fadeStoredFrames = (alignedFadeBytes / bytesPerFrame) / decimation
        val writeWrapGuardFrames = (storedSampleRate * 2L).coerceAtMost(framesPerSlab.toLong() / 2L)
        val oldestReadable = max(0L, writeEndFrame - totalRingCapacityFrames + writeWrapGuardFrames)
        if (oldStart < oldestReadable || oldStart + fadeStoredFrames > writeEndFrame) {
            return null
        }
        val storedBytes = fadeStoredFrames * bytesPerFrame
        if (crossfadeReadScratch.size < storedBytes) {
            crossfadeReadScratch = ByteArray(storedBytes)
        }
        if (crossfadeOutScratch.size < alignedFadeBytes) {
            crossfadeOutScratch = ByteArray(alignedFadeBytes)
        }
        readStoredFramesFromHistory(oldStart, fadeStoredFrames, crossfadeReadScratch)

        if (decimation == 1) {
            System.arraycopy(crossfadeReadScratch, 0, crossfadeOutScratch, 0, alignedFadeBytes)
        } else {
            val dec = decimation
            val ch = channelCount
            val bpf = bytesPerFrame
            var outPos = 0
            for (sf in 0 until fadeStoredFrames) {
                val curBase = sf * bpf
                val nextBase = min(sf + 1, fadeStoredFrames - 1) * bpf
                for (k in 0 until dec) {
                    for (c in 0 until ch) {
                        val s0 = readShortLe(crossfadeReadScratch, curBase + c * 2).toInt()
                        val s1 = readShortLe(crossfadeReadScratch, nextBase + c * 2).toInt()
                        val v = s0 + ((s1 - s0) * k) / dec
                        writeShortLe(
                            crossfadeOutScratch,
                            outPos,
                            v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        )
                        outPos += 2
                    }
                }
            }
        }
        return crossfadeOutScratch
    }

    private fun fadeWindowBytes(): Int {
        val frames = ((sampleRate.toLong() * FADE_MS) / 1000L).toInt().coerceAtLeast(1)
        return alignUp(frames * bytesPerFrame, inputAlignmentBytes)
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
                writeShortLe(
                    buf,
                    idx,
                    (sample * gain).roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                )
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
        val safeBytes = min(fadeBytes, min(fadeOutBuf.size, targetInOut.size))
        val frames = safeBytes / bytesPerFrame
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
        const val MAX_AUDIO_DELAY_MS = 180_000
        private const val SLAB_DURATION_SEC = 15
        private const val HEADROOM_SLABS = 1
        // 13 slabs * 15s = 195s tape -> 180s usable delay + 15s safety wrap headroom (~18.7 MB direct RAM)
        private const val MAX_TOTAL_SLABS = 13
        private const val MAX_DIRECT_POOL_BYTES = 20_000_000
        private const val FADE_MS = 15L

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

    val historyMs: Int
        get() = synchronized(lock) { ringBuffer.currentHistoryMs }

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

        val outputBuffer = replaceOutputBuffer(remaining + 64)
        synchronized(lock) {
            if (inScratch.size < remaining) {
                inScratch = ByteArray(remaining)
            }
            val neededOut = remaining + 64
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
