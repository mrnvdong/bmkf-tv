package com.bmkf.tv.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.runtime.Immutable
import androidx.media3.common.util.UnstableApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

@Immutable
data class MatchClockOcrUiState(
    val isScanning: Boolean = false,
    val stageLabel: String = "",
    val lastResultSummary: String? = null,
    val isError: Boolean = false
)

/**
 * Hardened 1-tap Scoreboard Match-Clock Auto-Sync ("Quét đồng hồ khớp tiếng OCR"):
 *  - Works on BOTH standard GPU-composited TVs (`PixelCopy`) AND Hardware Sideband TV boxes
 *    (Realtek RTD2851 VINATV 4K, where `PixelCopy` returns all-black `[0,0,0]` -> automatic
 *    sequential software stream probe with live-offset reconciliation, max 1 SW decoder at a time!).
 *  - Supports up to 180s (3 minutes) audio delay with instant rolling-history rewind!
 *  - Smart Lock-On OCR scans Top-Left/Right/Center + Bottom fallback on Frame #1, then locks onto
 *    the winning scoreboard region for Frames #2–3 (~4x faster on Android 9 TV CPUs).
 *  - Always notifies via `onToast` on every terminal outcome and logs breadcrumbs under `MatchClockOcr`.
 */
@UnstableApi
class MatchClockOcrSyncController(
    private val companionAudioController: CompanionAudioController,
    private val surfaceViewProvider: () -> SurfaceView?,
    private val onToast: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(MatchClockOcrUiState())
    val state: StateFlow<MatchClockOcrUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var scanToken: Long = 0L

    private data class LockedRegionHint(
        val useBottomStrip: Boolean,
        val regionIndex: Int,
        val invert: Boolean
    )

    fun startClockSyncScan() {
        val blockedReason = companionAudioController.checkClockSyncPreconditions()
        if (blockedReason != null) {
            Log.w(LOG_TAG, "Scan blocked: $blockedReason")
            _state.value = MatchClockOcrUiState(
                isScanning = false,
                lastResultSummary = blockedReason,
                isError = true
            )
            onToast(blockedReason)
            return
        }

        val previousJob = scanJob
        val myToken = ++scanToken
        val boundGen = companionAudioController.currentGenerationId
        val initialOffsetSnapshot = companionAudioController.state.value.offsetMs
        val initialDiscontinuity = companionAudioController.currentDiscontinuityCount

        _state.value = MatchClockOcrUiState(
            isScanning = true,
            stageLabel = "Đang chuẩn bị quét đồng hồ trận đấu…"
        )
        onToast("Đang quét đồng hồ MM:SS trên 2 nguồn (mất ~10–15 giây)…")
        Log.i(LOG_TAG, "=== START OCR SCAN token=$myToken gen=$boundGen initOffset=${initialOffsetSnapshot}ms ===")

        scanJob = scope.launch {
            previousJob?.cancelAndJoin()
            if (myToken != scanToken) return@launch

            var videoStrips: List<CompanionCapturedStrip> = emptyList()
            var audioStrips: List<CompanionCapturedStrip> = emptyList()
            var recognizer: TextRecognizer? = null
            val pendingMlKitTasks = AtomicInteger(0)
            val deferCloseRecognizer = AtomicBoolean(false)
            var finalUiState: MatchClockOcrUiState? = null

            fun isScanStillValid(): Boolean {
                if (myToken != scanToken) return false
                if (boundGen != companionAudioController.currentGenerationId) return false
                val compState = companionAudioController.state.value
                if (!compState.isActive) return false
                if (compState.offsetMs != initialOffsetSnapshot) return false
                if (companionAudioController.currentDiscontinuityCount != initialDiscontinuity) return false
                return true
            }

            try {
                val scanResult = withTimeoutOrNull(TOTAL_SCAN_DEADLINE_MS) {
                    // Phase 1: Capture Video A scoreboard strips (fast PixelCopy probe first,
                    // automatic SW stream probe fallback on Realtek / Sideband TV boxes!)
                    if (myToken == scanToken) {
                        _state.value = MatchClockOcrUiState(
                            isScanning = true,
                            stageLabel = "Bước 1/3: Đang đọc đồng hồ luồng HÌNH…"
                        )
                    }

                    val pixelCopyResult = tryCaptureVideoViaPixelCopy(
                        isStillValid = ::isScanStillValid,
                        onProgress = { idx ->
                            if (myToken == scanToken) {
                                _state.value = MatchClockOcrUiState(
                                    isScanning = true,
                                    stageLabel = "Bước 1/3: Đang chụp luồng HÌNH ($idx/$CAPTURE_FRAME_COUNT)…"
                                )
                            }
                        }
                    )

                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    videoStrips = if (pixelCopyResult.size >= 2) {
                        Log.i(LOG_TAG, "Phase 1 PixelCopy OK: ${pixelCopyResult.size} strips")
                        pixelCopyResult
                    } else {
                        pixelCopyResult.forEach { it.recycleAll() }
                        Log.i(LOG_TAG, "Phase 1 PixelCopy black/unavailable -> switching to Sideband SW probe")
                        if (myToken == scanToken) {
                            _state.value = MatchClockOcrUiState(
                                isScanning = true,
                                stageLabel = "Bước 1/3: Quét luồng HÌNH (chế độ TV 4K Sideband)…"
                            )
                        }
                        companionAudioController.captureMainVideoSoftwareSnapshots(
                            expectedGeneration = boundGen,
                            targetCount = CAPTURE_FRAME_COUNT,
                            spacingMs = FRAME_SPACING_MS,
                            timeoutMs = 10_500L
                        )
                    }

                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"
                    if (videoStrips.size < 2) {
                        return@withTimeoutOrNull "err:Không đọc được hình từ luồng Video A (luồng chặn 2 kết nối hoặc DRM) — chỉnh tay bằng +10s / ◀ ▶"
                    }

                    // Phase 2: Capture Companion B scoreboard strips via standby SW-only decoder
                    // (strictly sequential after Video A SW probe has torn down -> max 1 SW decoder!)
                    if (myToken == scanToken) {
                        _state.value = MatchClockOcrUiState(
                            isScanning = true,
                            stageLabel = "Bước 2/3: Đang đọc đồng hồ luồng TIẾNG BLV…"
                        )
                    }
                    audioStrips = companionAudioController.captureSoftwareVideoSnapshots(
                        expectedGeneration = boundGen,
                        targetCount = CAPTURE_FRAME_COUNT,
                        spacingMs = FRAME_SPACING_MS,
                        timeoutMs = 10_500L
                    )
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    if (audioStrips.size < 2) {
                        return@withTimeoutOrNull "err:Luồng tiếng BLV không có khung hình đồng hồ hoặc giải mã chậm — chỉnh nhanh +10s / ◀ ▶"
                    }

                    // Brief breather so SW codec finishes releasing native memory before ML Kit runs
                    delay(120L)
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    // Phase 3: Fast Smart Lock-On ML Kit OCR
                    if (myToken == scanToken) {
                        _state.value = MatchClockOcrUiState(
                            isScanning = true,
                            stageLabel = "Bước 3/3: Đang nhận diện số đồng hồ MM:SS (OCR)…"
                        )
                    }

                    val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    recognizer = rec

                    val videoFramesOcr = withContext(Dispatchers.Default) {
                        var lockHint: LockedRegionHint? = null
                        videoStrips.mapIndexed { idx, strip ->
                            val (tokens, foundHint) = recognizeStripSmart(
                                recognizer = rec,
                                strip = strip,
                                hint = lockHint,
                                pendingTasks = pendingMlKitTasks,
                                deferClose = deferCloseRecognizer
                            )
                            if (foundHint != null && lockHint == null) {
                                lockHint = foundHint
                            }
                            Log.i(
                                LOG_TAG,
                                "Video frame[$idx] shift=${strip.timelineOffsetMs}ms tokens=${tokens.joinToString(" | ") { it.text }.take(120)}"
                            )
                            FrameOcrTokens(
                                captureWallMs = strip.captureWallMs,
                                tokens = tokens,
                                pcmDelayAtCaptureMs = strip.timelineOffsetMs
                            )
                        }
                    }
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    val audioFramesOcr = withContext(Dispatchers.Default) {
                        var lockHint: LockedRegionHint? = null
                        audioStrips.mapIndexed { idx, strip ->
                            val (tokens, foundHint) = recognizeStripSmart(
                                recognizer = rec,
                                strip = strip,
                                hint = lockHint,
                                pendingTasks = pendingMlKitTasks,
                                deferClose = deferCloseRecognizer
                            )
                            if (foundHint != null && lockHint == null) {
                                lockHint = foundHint
                            }
                            Log.i(
                                LOG_TAG,
                                "Audio frame[$idx] pcmDelay=${strip.timelineOffsetMs}ms tokens=${tokens.joinToString(" | ") { it.text }.take(120)}"
                            )
                            FrameOcrTokens(
                                captureWallMs = strip.captureWallMs,
                                tokens = tokens,
                                pcmDelayAtCaptureMs = strip.timelineOffsetMs
                            )
                        }
                    }
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    // Phase 4: Validate ticking clocks on BOTH sides and apply cumulative S_new (up to 180s!)
                    val evalWallMs = SystemClock.elapsedRealtime()
                    val videoTrack = MatchClockParser.validateTickingClock(
                        frames = videoFramesOcr,
                        evalWallMs = evalWallMs,
                        outputLatencyCompensationMs = 0L
                    )
                    val audioTrack = MatchClockParser.validateTickingClock(
                        frames = audioFramesOcr,
                        evalWallMs = evalWallMs,
                        outputLatencyCompensationMs = MatchClockParser.NOMINAL_AUDIO_OUTPUT_LATENCY_MS
                    )

                    Log.i(
                        LOG_TAG,
                        "Validated tracks -> video=${videoTrack?.let { "${MatchClockParser.formatMatchClock(it.clockAtEvalMs)} (${it.lastRawText})" } ?: "NONE"}, " +
                            "audio=${audioTrack?.let { "${MatchClockParser.formatMatchClock(it.clockAtEvalMs)} (${it.lastRawText})" } ?: "NONE"}"
                    )

                    if (videoTrack == null && audioTrack == null) {
                        return@withTimeoutOrNull "err:Không thấy đồng hồ MM:SS đang chạy ở cả 2 nguồn (có thể nghỉ giữa hiệp / phát lại)"
                    }
                    if (videoTrack == null) {
                        return@withTimeoutOrNull "err:Không đọc được đồng hồ MM:SS trên luồng HÌNH (đang ẩn bảng tỷ số / quảng cáo)"
                    }
                    if (audioTrack == null) {
                        return@withTimeoutOrNull "err:Không đọc được đồng hồ MM:SS trên luồng TIẾNG BLV (bị che logo hoặc không hiện giây)"
                    }

                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    val decision = MatchClockParser.computeSyncDecision(
                        videoClockAtEvalMs = videoTrack.clockAtEvalMs,
                        audioSpeakerClockAtEvalMs = audioTrack.clockAtEvalMs,
                        currentOffsetMs = initialOffsetSnapshot,
                        maxAudioDelayMs = companionAudioController.maxSupportedAudioDelayMs,
                        isVideoSeekable = companionAudioController.isMainVideoSeekable
                    )

                    val approxVideo = videoStrips.any { it.isApproximateProbe }
                    when (decision) {
                        is MatchClockSyncDecision.AlreadySynced -> {
                            val vStr = MatchClockParser.formatMatchClock(decision.videoClockMs)
                            val aStr = MatchClockParser.formatMatchClock(decision.audioClockMs)
                            "ok:Đã khớp sẵn! Hình $vStr · Tiếng $aStr (lệch < 0.8s)"
                        }

                        is MatchClockSyncDecision.ApplyOffset -> {
                            val hadEnoughHistory = decision.newOffsetMs <= 0L ||
                                companionAudioController.recordedHistoryMs >= decision.newOffsetMs
                            companionAudioController.setOffsetMs(decision.newOffsetMs)
                            val vStr = MatchClockParser.formatMatchClock(decision.videoClockMs)
                            val aStr = MatchClockParser.formatMatchClock(decision.audioClockMs)
                            val offsetLabel = LiveSyncMath.formatOffsetLabel(decision.newOffsetMs)
                            val extra = when {
                                decision.cappedWarning != null -> " · ${decision.cappedWarning}"
                                !hadEnoughHistory -> " · đang nạp đệm lịch sử (giữ tiếng gốc)"
                                approxVideo -> " · khớp tức thì! Bấm ◀ ▶ tinh chỉnh ±1s nếu cần"
                                else -> " · khớp tức thì! Bấm ◀ ▶ chỉnh tinh"
                            }
                            Log.i(LOG_TAG, "APPLIED sync offset=${decision.newOffsetMs}ms (V=$vStr A=$aStr approx=$approxVideo instant=$hadEnoughHistory)")
                            "ok:Khớp đồng hồ: Hình $vStr · Tiếng $aStr → $offsetLabel$extra"
                        }

                        is MatchClockSyncDecision.OutOfRange -> {
                            val vStr = MatchClockParser.formatMatchClock(decision.videoClockMs)
                            val aStr = MatchClockParser.formatMatchClock(decision.audioClockMs)
                            val diffSec = abs(decision.rawNewOffsetMs) / 1000L
                            "err:Lệch quá 3 phút (${diffSec}s: Hình $vStr · Tiếng $aStr) — kiểm tra đúng trận/hiệp rồi thử lại"
                        }
                    }
                }

                finalUiState = when {
                    scanResult == null -> {
                        val msg = "Quá thời gian quét đồng hồ (30s) — thử lại hoặc chỉnh nhanh +10s / ◀ ▶"
                        Log.w(LOG_TAG, "OCR scan timed out at ${TOTAL_SCAN_DEADLINE_MS}ms")
                        onToast(msg)
                        MatchClockOcrUiState(isScanning = false, lastResultSummary = msg, isError = true)
                    }
                    scanResult == "aborted_state" -> {
                        val msg = "Đã dừng quét do luồng phát hoặc độ lệch vừa thay đổi"
                        Log.w(LOG_TAG, "OCR scan aborted due to state change")
                        onToast(msg)
                        MatchClockOcrUiState(isScanning = false, lastResultSummary = msg, isError = false)
                    }
                    scanResult.startsWith("ok:") -> {
                        val msg = scanResult.removePrefix("ok:")
                        onToast(msg)
                        MatchClockOcrUiState(isScanning = false, lastResultSummary = msg, isError = false)
                    }
                    else -> {
                        val msg = scanResult.removePrefix("err:")
                        Log.w(LOG_TAG, "OCR scan error: $msg")
                        onToast(msg)
                        MatchClockOcrUiState(isScanning = false, lastResultSummary = msg, isError = true)
                    }
                }
            } catch (ce: CancellationException) {
                finalUiState = MatchClockOcrUiState(
                    isScanning = false,
                    stageLabel = "",
                    lastResultSummary = "Đã hủy quét đồng hồ",
                    isError = false
                )
                throw ce
            } catch (t: Throwable) {
                val msg = "Lỗi quét đồng hồ OCR: ${t.message?.take(48) ?: t.javaClass.simpleName}"
                Log.e(LOG_TAG, msg, t)
                onToast(msg)
                finalUiState = MatchClockOcrUiState(isScanning = false, lastResultSummary = msg, isError = true)
            } finally {
                val rec = recognizer
                if (rec != null) {
                    if (pendingMlKitTasks.get() == 0) {
                        runCatching { rec.close() }
                    } else {
                        deferCloseRecognizer.set(true)
                        if (pendingMlKitTasks.get() == 0) {
                            runCatching { rec.close() }
                        }
                    }
                }
                videoStrips.forEach { it.recycleAll() }
                audioStrips.forEach { it.recycleAll() }
                if (myToken == scanToken) {
                    _state.value = finalUiState ?: MatchClockOcrUiState(isScanning = false)
                    if (scanJob?.isCompleted == true || scanJob?.isCancelled == true) {
                        scanJob = null
                    }
                }
            }
        }
    }

    fun cancelScanIfActive(): Boolean {
        val active = scanJob?.isActive == true || _state.value.isScanning
        if (!active) return false
        scanToken++
        scanJob?.cancel()
        _state.value = MatchClockOcrUiState(
            isScanning = false,
            stageLabel = "",
            lastResultSummary = "Đã hủy quét đồng hồ",
            isError = false
        )
        return true
    }

    fun release() {
        scanToken++
        scanJob?.cancel()
        scanJob = null
        scope.cancel()
    }

    /**
     * Quickly probes PixelCopy (up to 2 attempts spaced 320ms so a single genuine black cut doesn't
     * trigger unnecessary fallback). On Realtek sideband TV boxes, both probes return `[0,0,0]`
     * in ~350ms and immediately fall back to the software stream probe!
     */
    private suspend fun tryCaptureVideoViaPixelCopy(
        isStillValid: () -> Boolean,
        onProgress: (Int) -> Unit
    ): List<CompanionCapturedStrip> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return emptyList()
        val results = mutableListOf<CompanionCapturedStrip>()

        // Quick 2-shot probe to verify PixelCopy produces non-black pixels on this TV box
        var firstStrip: CompanionCapturedStrip? = null
        for (attempt in 1..2) {
            if (!isStillValid()) return emptyList()
            val sv = surfaceViewProvider() ?: return emptyList()
            if (!sv.holder.surface.isValid) return emptyList()
            firstStrip = captureSurfaceStrips(sv)
            if (firstStrip != null) break
            if (attempt == 1) delay(320L)
        }
        if (firstStrip == null) return emptyList()

        results += firstStrip
        onProgress(1)
        for (i in 2..CAPTURE_FRAME_COUNT) {
            delay(FRAME_SPACING_MS)
            if (!isStillValid()) {
                results.forEach { it.recycleAll() }
                return emptyList()
            }
            onProgress(i)
            val sv = surfaceViewProvider() ?: break
            if (!sv.holder.surface.isValid) break
            val next = captureSurfaceStrips(sv)
            if (next != null) {
                results += next
            }
        }
        return results
    }

    private suspend fun captureSurfaceStrips(surfaceView: SurfaceView): CompanionCapturedStrip? {
        val frameRect = surfaceView.holder.surfaceFrame
        val sw = frameRect.width().takeIf { it > 0 } ?: surfaceView.width
        val sh = frameRect.height().takeIf { it > 0 } ?: surfaceView.height
        if (sw < 120 || sh < 120) return null

        val topCropH = (sh * 0.28f).toInt().coerceIn(64, sh)
        val topBmp = pixelCopyRect(surfaceView, Rect(0, 0, sw, topCropH), sw, topCropH) ?: return null
        val botStart = (sh * 0.74f).toInt().coerceIn(0, (sh - 64).coerceAtLeast(0))
        val botH = (sh - botStart).coerceIn(64, sh)
        val botBmp = pixelCopyRect(surfaceView, Rect(0, botStart, sw, sh), sw, botH)
        return CompanionCapturedStrip(
            topStrip = topBmp,
            bottomStrip = botBmp,
            captureWallMs = SystemClock.elapsedRealtime(),
            timelineOffsetMs = 0L,
            isApproximateProbe = false
        )
    }

    private suspend fun pixelCopyRect(
        surfaceView: SurfaceView,
        srcRect: Rect,
        srcW: Int,
        srcH: Int
    ): Bitmap? {
        val outW = srcW.coerceAtMost(960)
        val outH = ((srcH.toLong() * outW.toLong()) / srcW.toLong()).toInt().coerceAtLeast(32)
        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val deferred = CompletableDeferred<Int>()
        val abandoned = AtomicBoolean(false)

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PixelCopy.request(
                    surfaceView,
                    srcRect,
                    bmp,
                    { result ->
                        if (abandoned.get()) {
                            runCatching { bmp.recycle() }
                        } else {
                            deferred.complete(result)
                        }
                    },
                    mainHandler
                )
            } else {
                bmp.recycle()
                return null
            }
            val copyResult = withTimeoutOrNull(1_400L) { deferred.await() }
            if (copyResult == null) {
                abandoned.set(true)
                null
            } else if (copyResult != PixelCopy.SUCCESS || isMostlyBlack(bmp)) {
                bmp.recycle()
                null
            } else {
                bmp
            }
        } catch (ce: CancellationException) {
            abandoned.set(true)
            throw ce
        } catch (_: Throwable) {
            abandoned.set(true)
            null
        }
    }

    private fun isMostlyBlack(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 12).coerceAtLeast(1)
        var nonBlack = 0
        var total = 0
        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                total++
                val px = bmp.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                if (r > 20 || g > 20 || b > 20) nonBlack++
            }
        }
        return total == 0 || nonBlack < total / 40
    }

    /**
     * Smart Lock-On OCR:
     *  - If [hint] is present (from Frame #1), tries that EXACT region + polarity first (~1 ML Kit call!).
     *  - Otherwise scans top-left, top-right, top-center, and bottom-left/right (if top found no clock).
     */
    private suspend fun recognizeStripSmart(
        recognizer: TextRecognizer,
        strip: CompanionCapturedStrip,
        hint: LockedRegionHint?,
        pendingTasks: AtomicInteger,
        deferClose: AtomicBoolean
    ): Pair<List<OcrTokenBox>, LockedRegionHint?> {
        if (hint != null) {
            val targetBmp = if (hint.useBottomStrip) strip.bottomStrip else strip.topStrip
            if (targetBmp != null) {
                val fastTokens = scanSingleRegion(
                    recognizer = recognizer,
                    fullStrip = targetBmp,
                    regionIndex = hint.regionIndex,
                    invert = hint.invert,
                    yBandOffset = if (hint.useBottomStrip) 0.5f else 0.0f,
                    pendingTasks = pendingTasks,
                    deferClose = deferClose
                )
                if (hasAnyClockLikeToken(fastTokens)) {
                    return fastTokens to hint
                }
            }
        }

        val allTokens = mutableListOf<OcrTokenBox>()
        var singleClockRegionHint: LockedRegionHint? = null
        var distinctClockRegions = 0

        // Scan ALL 3 top regions (left, right, center) on normal pass so a static channel wall clock
        // (e.g. `21:45` in top-left) never prevents finding the real ticking match clock in top-center/right!
        val topScanOrder = intArrayOf(0, 2, 1)
        val regionFoundNormal = BooleanArray(3)
        for (rIdx in topScanOrder) {
            val pass1 = scanSingleRegion(recognizer, strip.topStrip, rIdx, invert = false, yBandOffset = 0.0f, pendingTasks, deferClose)
            allTokens += pass1
            if (hasStrictClockToken(pass1)) {
                regionFoundNormal[rIdx] = true
                distinctClockRegions++
                singleClockRegionHint = LockedRegionHint(useBottomStrip = false, regionIndex = rIdx, invert = false)
            }
        }
        // Only run inverted contrast pass if NO region on top strip yielded a strict colon clock on normal pass
        if (distinctClockRegions == 0) {
            for (rIdx in topScanOrder) {
                val pass2 = scanSingleRegion(recognizer, strip.topStrip, rIdx, invert = true, yBandOffset = 0.0f, pendingTasks, deferClose)
                allTokens += pass2
                if (hasStrictClockToken(pass2)) {
                    distinctClockRegions++
                    singleClockRegionHint = LockedRegionHint(useBottomStrip = false, regionIndex = rIdx, invert = true)
                }
            }
        }

        // Fallback: scan BOTTOM strip (ESPN / FOX / TNT bottom-left & bottom-right scorebugs) if top had 0 strict clocks
        val bot = strip.bottomStrip
        if (distinctClockRegions == 0 && bot != null) {
            for (rIdx in intArrayOf(0, 2)) {
                val pass1 = scanSingleRegion(recognizer, bot, rIdx, invert = false, yBandOffset = 0.5f, pendingTasks, deferClose)
                allTokens += pass1
                if (hasStrictClockToken(pass1)) {
                    distinctClockRegions++
                    singleClockRegionHint = LockedRegionHint(useBottomStrip = true, regionIndex = rIdx, invert = false)
                } else {
                    val pass2 = scanSingleRegion(recognizer, bot, rIdx, invert = true, yBandOffset = 0.5f, pendingTasks, deferClose)
                    allTokens += pass2
                    if (hasStrictClockToken(pass2)) {
                        distinctClockRegions++
                        singleClockRegionHint = LockedRegionHint(useBottomStrip = true, regionIndex = rIdx, invert = true)
                    }
                }
            }
        }

        // Only lock fast-path region hint if exactly 1 unambiguous strict-colon clock region was found!
        return allTokens to (if (distinctClockRegions == 1) singleClockRegionHint else null)
    }

    private fun hasStrictClockToken(tokens: List<OcrTokenBox>): Boolean {
        return tokens.any { MatchClockParser.parseClockMs(it.text) != null }
    }

    private fun hasAnyClockLikeToken(tokens: List<OcrTokenBox>): Boolean {
        if (tokens.isEmpty()) return false
        return MatchClockParser.extractFrameCandidates(FrameOcrTokens(0L, tokens, 0L)).isNotEmpty()
    }

    private suspend fun scanSingleRegion(
        recognizer: TextRecognizer,
        fullStrip: Bitmap,
        regionIndex: Int,
        invert: Boolean,
        yBandOffset: Float,
        pendingTasks: AtomicInteger,
        deferClose: AtomicBoolean
    ): List<OcrTokenBox> {
        val w = fullStrip.width
        val h = fullStrip.height
        if (w < 64 || h < 24) return emptyList()

        val regionW = (w * 0.46f).toInt().coerceIn(32, w)
        val xStart = when (regionIndex) {
            0 -> 0
            1 -> ((w - regionW) / 2).coerceIn(0, (w - regionW).coerceAtLeast(0))
            else -> (w - regionW).coerceAtLeast(0)
        }
        val xNormOffset = xStart.toFloat() / w.toFloat()
        val spanNorm = regionW.toFloat() / w.toFloat()

        val crop = Bitmap.createBitmap(fullStrip, xStart, 0, regionW, h)
        return try {
            val boosted = upscaleAndBoostContrast(crop, invert = invert)
            runMlKitTaskOwningBitmap(recognizer, boosted, xNormOffset, spanNorm, yBandOffset, pendingTasks, deferClose)
        } finally {
            crop.recycle()
        }
    }

    private suspend fun runMlKitTaskOwningBitmap(
        recognizer: TextRecognizer,
        bmp: Bitmap,
        xNormOffset: Float,
        xNormSpan: Float,
        yBandOffset: Float,
        pendingTasks: AtomicInteger,
        deferClose: AtomicBoolean
    ): List<OcrTokenBox> {
        val deferred = CompletableDeferred<Text?>()
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        pendingTasks.incrementAndGet()
        val input = InputImage.fromBitmap(bmp, 0)
        recognizer.process(input)
            .addOnSuccessListener { deferred.complete(it) }
            .addOnFailureListener { deferred.complete(null) }
            .addOnCompleteListener {
                runCatching { bmp.recycle() }
                if (pendingTasks.decrementAndGet() == 0 && deferClose.get()) {
                    runCatching { recognizer.close() }
                }
            }

        val result = withTimeoutOrNull(2_400L) { deferred.await() } ?: return emptyList()
        val tokens = mutableListOf<OcrTokenBox>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox
                val cx = if (box != null) xNormOffset + ((box.exactCenterX() / bw) * xNormSpan) else xNormOffset + xNormSpan / 2f
                val cy = yBandOffset + (if (box != null) (box.exactCenterY() / bh) * 0.5f else 0.25f)
                val hn = if (box != null) (box.height() / bh) else 0.1f
                tokens += OcrTokenBox(
                    text = line.text,
                    centerXNorm = cx,
                    centerYNorm = cy,
                    heightNorm = hn
                )
            }
        }
        return tokens
    }

    private fun upscaleAndBoostContrast(src: Bitmap, invert: Boolean): Bitmap {
        val scale = if (src.width < 520) 2 else 1
        val outW = (src.width * scale).coerceAtMost(1024)
        val outH = (src.height * scale).coerceAtMost(420)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val contrast = 1.65f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val cm = if (!invert) {
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        } else {
            ColorMatrix(
                floatArrayOf(
                    -contrast, 0f, 0f, 0f, 255f - translate,
                    0f, -contrast, 0f, 0f, 255f - translate,
                    0f, 0f, -contrast, 0f, 255f - translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, null, Rect(0, 0, outW, outH), paint)
        return out
    }

    companion object {
        private const val LOG_TAG = "MatchClockOcr"
        private const val CAPTURE_FRAME_COUNT = 3
        private const val FRAME_SPACING_MS = 1_350L
        private const val TOTAL_SCAN_DEADLINE_MS = 30_000L
    }
}
