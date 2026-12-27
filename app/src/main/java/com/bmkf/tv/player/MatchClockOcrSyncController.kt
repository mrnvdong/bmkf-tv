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
 *  - Monotonic [scanToken] + serialized cancellation prevent overlapping scans or stuck `isScanning=true`.
 *  - Safe async native ownership: never recycles a [Bitmap] or closes [TextRecognizer] while `PixelCopy`
 *    or an ML Kit `Task` is still in flight; always rethrows [CancellationException].
 *  - Uses `holder.surfaceFrame` for `PixelCopy`, 3 overlapping top scoreboard crops (left/center/right),
 *    strict total deadline (16 s), and aborts without applying if user offset or playback state changed mid-scan.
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

    fun startClockSyncScan() {
        val blockedReason = companionAudioController.checkClockSyncPreconditions()
        if (blockedReason != null) {
            _state.value = MatchClockOcrUiState(
                isScanning = false,
                lastResultSummary = blockedReason,
                isError = true
            )
            onToast(blockedReason)
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            val msg = "Thiết bị Android < 7 không hỗ trợ chụp khung hình PixelCopy"
            _state.value = MatchClockOcrUiState(isScanning = false, lastResultSummary = msg, isError = true)
            onToast(msg)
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

        scanJob = scope.launch {
            // Serialize against any cancelling previous scan so SW video / ImageReader never overlap!
            previousJob?.cancelAndJoin()
            if (myToken != scanToken) return@launch

            val videoBitmaps = mutableListOf<Pair<Bitmap, Long>>()
            var audioStrips: List<CompanionCapturedStrip> = emptyList()
            var recognizer: TextRecognizer? = null
            val pendingMlKitTasks = AtomicInteger(0)
            val deferCloseRecognizer = AtomicBoolean(false)
            var finalUiState: MatchClockOcrUiState? = null

            fun isScanStillValid(): Boolean {
                if (myToken != scanToken) return false
                if (boundGen != companionAudioController.currentGenerationId) return false
                val compState = companionAudioController.state.value
                if (compState.phase != CompanionPhase.PLAYING) return false
                if (compState.offsetMs != initialOffsetSnapshot) return false
                if (companionAudioController.currentDiscontinuityCount != initialDiscontinuity) return false
                return true
            }

            try {
                val scanResult = withTimeoutOrNull(TOTAL_SCAN_DEADLINE_MS) {
                    // Phase 1: Capture 3 top-strip frames from Video A via PixelCopy (spaced 1.7s apart)
                    for (i in 1..CAPTURE_FRAME_COUNT) {
                        if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"
                        if (myToken == scanToken) {
                            _state.value = MatchClockOcrUiState(
                                isScanning = true,
                                stageLabel = "Đang đọc đồng hồ luồng HÌNH ($i/$CAPTURE_FRAME_COUNT)…"
                            )
                        }
                        val sv = surfaceViewProvider()
                        if (sv == null || !sv.holder.surface.isValid) {
                            return@withTimeoutOrNull "err:Không chụp được khung hình luồng video (Surface không hợp lệ)"
                        }
                        val cap = captureSurfaceTopStrip(sv)
                        if (cap != null) {
                            videoBitmaps += cap
                        }
                        if (i < CAPTURE_FRAME_COUNT) {
                            delay(FRAME_SPACING_MS)
                        }
                    }

                    if (videoBitmaps.size < 2) {
                        return@withTimeoutOrNull "err:Không chụp được khung hình video (luồng có bảo vệ DRM hoặc đang tải)"
                    }
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    // Phase 2: Capture 3 top-strip grayscale frames from Companion B via SW-only decoder
                    if (myToken == scanToken) {
                        _state.value = MatchClockOcrUiState(
                            isScanning = true,
                            stageLabel = "Đang đọc đồng hồ luồng TIẾNG BLV (3 khung)…"
                        )
                    }
                    audioStrips = companionAudioController.captureSoftwareVideoSnapshots(
                        expectedGeneration = boundGen,
                        targetCount = CAPTURE_FRAME_COUNT,
                        spacingMs = FRAME_SPACING_MS,
                        timeoutMs = 8_500L
                    )
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    if (audioStrips.size < 2) {
                        return@withTimeoutOrNull "err:Luồng tiếng BLV không có video đồng hồ hoặc giải mã chậm — hãy chỉnh tay ◀ ▶"
                    }

                    // Brief 120ms breather so SW codec releases native buffers before ML Kit allocates
                    delay(120L)
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    // Phase 3: Run bundled offline ML Kit OCR sequentially
                    if (myToken == scanToken) {
                        _state.value = MatchClockOcrUiState(
                            isScanning = true,
                            stageLabel = "Đang nhận diện số đồng hồ trận đấu (OCR)…"
                        )
                    }

                    val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    recognizer = rec

                    val videoFramesOcr = withContext(Dispatchers.Default) {
                        videoBitmaps.map { (bmp, ts) ->
                            val tokens = recognizeScoreboardTokens(rec, bmp, pendingMlKitTasks, deferCloseRecognizer)
                            FrameOcrTokens(captureWallMs = ts, tokens = tokens, pcmDelayAtCaptureMs = 0L)
                        }
                    }
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    val audioFramesOcr = withContext(Dispatchers.Default) {
                        audioStrips.map { strip ->
                            val tokens = recognizeScoreboardTokens(rec, strip.bitmap, pendingMlKitTasks, deferCloseRecognizer)
                            FrameOcrTokens(
                                captureWallMs = strip.captureWallMs,
                                tokens = tokens,
                                pcmDelayAtCaptureMs = strip.pcmDelayAtCaptureMs
                            )
                        }
                    }
                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    // Phase 4: Validate live ticking clocks on BOTH sides and apply cumulative S_new!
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

                    if (videoTrack == null && audioTrack == null) {
                        return@withTimeoutOrNull "err:Không thấy đồng hồ MM:SS đang chạy ở cả 2 nguồn (có thể nghỉ giữa hiệp / phát lại)"
                    }
                    if (videoTrack == null) {
                        return@withTimeoutOrNull "err:Không đọc được đồng hồ MM:SS trên luồng HÌNH (đang ẩn bảng tỷ số hoặc phát lại)"
                    }
                    if (audioTrack == null) {
                        return@withTimeoutOrNull "err:Không đọc được đồng hồ MM:SS trên luồng TIẾNG BLV (bị che logo hoặc chỉ hiện phút)"
                    }

                    if (!isScanStillValid()) return@withTimeoutOrNull "aborted_state"

                    val decision = MatchClockParser.computeSyncDecision(
                        videoClockAtEvalMs = videoTrack.clockAtEvalMs,
                        audioSpeakerClockAtEvalMs = audioTrack.clockAtEvalMs,
                        currentOffsetMs = initialOffsetSnapshot,
                        maxAudioDelayMs = companionAudioController.maxSupportedAudioDelayMs,
                        isVideoSeekable = companionAudioController.isMainVideoSeekable
                    )

                    when (decision) {
                        is MatchClockSyncDecision.AlreadySynced -> {
                            val vStr = MatchClockParser.formatMatchClock(decision.videoClockMs)
                            val aStr = MatchClockParser.formatMatchClock(decision.audioClockMs)
                            "ok:Đã khớp sẵn! Hình $vStr · Tiếng $aStr (lệch < 0.8s)"
                        }

                        is MatchClockSyncDecision.ApplyOffset -> {
                            companionAudioController.setOffsetMs(decision.newOffsetMs)
                            val vStr = MatchClockParser.formatMatchClock(decision.videoClockMs)
                            val aStr = MatchClockParser.formatMatchClock(decision.audioClockMs)
                            val offsetLabel = LiveSyncMath.formatOffsetLabel(decision.newOffsetMs)
                            val suffix = decision.cappedWarning?.let { " · $it" } ?: " · bấm ◀ ▶ chỉnh tinh"
                            "ok:Khớp đồng hồ: Hình $vStr · Tiếng $aStr → $offsetLabel$suffix"
                        }

                        is MatchClockSyncDecision.OutOfRange -> {
                            val vStr = MatchClockParser.formatMatchClock(decision.videoClockMs)
                            val aStr = MatchClockParser.formatMatchClock(decision.audioClockMs)
                            val diffSec = abs(decision.rawNewOffsetMs) / 1000L
                            "err:Lệch quá lớn (${diffSec}s: Hình $vStr · Tiếng $aStr) — kiểm tra đúng trận/hiệp rồi thử lại"
                        }
                    }
                }

                finalUiState = when {
                    scanResult == null -> MatchClockOcrUiState(
                        isScanning = false,
                        lastResultSummary = "Quá thời gian quét đồng hồ (16s) — hãy thử lại hoặc chỉnh tay ◀ ▶",
                        isError = true
                    )
                    scanResult == "aborted_state" -> MatchClockOcrUiState(
                        isScanning = false,
                        lastResultSummary = "Đã hủy quét do luồng phát hoặc độ lệch vừa thay đổi",
                        isError = false
                    )
                    scanResult.startsWith("ok:") -> {
                        val msg = scanResult.removePrefix("ok:")
                        onToast(msg)
                        MatchClockOcrUiState(isScanning = false, lastResultSummary = msg, isError = false)
                    }
                    else -> {
                        val msg = scanResult.removePrefix("err:")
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
                onToast(msg)
                finalUiState = MatchClockOcrUiState(isScanning = false, lastResultSummary = msg, isError = true)
            } finally {
                // Safe deferred close so an abandoned ML Kit Task never crashes native JNI!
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
                videoBitmaps.forEach { (b, _) -> runCatching { b.recycle() } }
                audioStrips.forEach { s -> runCatching { s.bitmap.recycle() } }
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

    private suspend fun captureSurfaceTopStrip(surfaceView: SurfaceView): Pair<Bitmap, Long>? {
        val frameRect = surfaceView.holder.surfaceFrame
        val sw = frameRect.width().takeIf { it > 0 } ?: surfaceView.width
        val sh = frameRect.height().takeIf { it > 0 } ?: surfaceView.height
        if (sw < 120 || sh < 120) return null
        val cropH = (sh * 0.28f).toInt().coerceIn(64, sh)
        val outW = sw.coerceAtMost(960)
        val outH = ((cropH.toLong() * outW.toLong()) / sw.toLong()).toInt().coerceAtLeast(32)
        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val srcRect = Rect(0, 0, sw, cropH)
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
            val copyResult = withTimeoutOrNull(1_600L) { deferred.await() }
            if (copyResult == null) {
                // PixelCopy still in flight -> hand ownership to callback instead of racing recycle()!
                abandoned.set(true)
                null
            } else if (copyResult != PixelCopy.SUCCESS || isMostlyBlack(bmp)) {
                bmp.recycle()
                null
            } else {
                bmp to SystemClock.elapsedRealtime()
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
     * Crops 3 overlapping top regions (left `0..46%`, center `27..73%`, right `54..100%`) so scorebugs
     * positioned at top-left, top-center, or top-right are NEVER sliced in half!
     */
    private suspend fun recognizeScoreboardTokens(
        recognizer: TextRecognizer,
        fullStrip: Bitmap,
        pendingTasks: AtomicInteger,
        deferClose: AtomicBoolean
    ): List<OcrTokenBox> {
        val w = fullStrip.width
        val h = fullStrip.height
        if (w < 64 || h < 24) return emptyList()

        val regionW = (w * 0.46f).toInt().coerceIn(32, w)
        val centerStart = ((w - regionW) / 2).coerceIn(0, (w - regionW).coerceAtLeast(0))
        val rightStart = (w - regionW).coerceAtLeast(0)
        val regions = listOf(
            Triple(0, regionW, 0.0f),
            Triple(centerStart, regionW, centerStart.toFloat() / w.toFloat()),
            Triple(rightStart, regionW, rightStart.toFloat() / w.toFloat())
        )
        val spanNorm = regionW.toFloat() / w.toFloat()

        val allTokens = mutableListOf<OcrTokenBox>()
        for ((xStart, rw, xNormOffset) in regions) {
            val crop = Bitmap.createBitmap(fullStrip, xStart, 0, rw, h)
            try {
                val pass1 = upscaleAndBoostContrast(crop, invert = false)
                val tokens1 = runMlKitTaskOwningBitmap(recognizer, pass1, xNormOffset, spanNorm, pendingTasks, deferClose)
                allTokens += tokens1
                val foundClock1 = tokens1.any { MatchClockParser.parseClockMs(it.text) != null }
                if (!foundClock1) {
                    val pass2 = upscaleAndBoostContrast(crop, invert = true)
                    val tokens2 = runMlKitTaskOwningBitmap(recognizer, pass2, xNormOffset, spanNorm, pendingTasks, deferClose)
                    allTokens += tokens2
                }
            } finally {
                crop.recycle()
            }
        }
        return allTokens
    }

    /**
     * Takes full ownership of [bmp] so it is NEVER recycled while ML Kit is still processing it!
     */
    private suspend fun runMlKitTaskOwningBitmap(
        recognizer: TextRecognizer,
        bmp: Bitmap,
        xNormOffset: Float,
        xNormSpan: Float,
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

        val result = withTimeoutOrNull(2_000L) { deferred.await() } ?: return emptyList()
        val tokens = mutableListOf<OcrTokenBox>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox
                val cx = if (box != null) xNormOffset + ((box.exactCenterX() / bw) * xNormSpan) else xNormOffset + xNormSpan / 2f
                val cy = if (box != null) (box.exactCenterY() / bh) else 0.5f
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
        private const val CAPTURE_FRAME_COUNT = 3
        private const val FRAME_SPACING_MS = 1_700L
        private const val TOTAL_SCAN_DEADLINE_MS = 16_000L
    }
}
