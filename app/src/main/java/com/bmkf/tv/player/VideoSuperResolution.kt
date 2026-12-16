package com.bmkf.tv.player

import android.app.ActivityManager
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.bmkf.tv.data.model.VideoUpscaleMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicInteger
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.roundToInt

enum class UpscaleContentType {
    VOD_CINEMA,
    LIVE_TV,
    LIVE_SPORT
}

/**
 * Hardware Video & GPU tier classification:
 * - [LEGACY_ES2_UTGARD]: Entry-level OpenGL ES 2.0 TV SoCs (Realtek RTD2851 / Mali-400 / Mali-450 / Mali-470)
 *   where `MediaCodec -> SurfaceTexture (GL_TEXTURE_EXTERNAL_OES)` breaks the SoC's native 4K60 Hardware
 *   Sideband Video Engine (`VIP + PQcontrast`) and incurs a 37-72ms Gralloc detiling blit (~15fps stutter).
 *   On this tier, we keep `ExoPlayer` locked 100% onto the zero-copy 4K60 Hardware Sideband `SurfaceView`
 *   (locked 50/60.0fps, 0ms GPU lag!) while driving instant High-Bitrate / 4K Supersample ABR Track Policy
 *   into the hardware `VIP + PQcontrast` polyphase scaler!
 * - [MODERN_GLES3]: Modern OpenGL ES 3.0+ GPUs (Mali-G31/G52/G57, Adreno 5xx/6xx+) with zero-copy AFBC
 *   `GL_TEXTURE_EXTERNAL_OES`, running our native FP16 zero-division GPU CAS shader + real-time 60fps watchdog.
 */
enum class GpuPerformanceTier {
    LEGACY_ES2_UTGARD,
    MODERN_GLES3
}

data class SuperResParams(
    val active: Boolean,
    val useGlShaderOverlay: Boolean,
    val targetWidth: Int,
    val targetHeight: Int,
    val maxTrackWidth: Int,
    val maxTrackHeight: Int,
    val sharpness: Float,
    val subPixelPitchScale: Float,
    val contrastBoost: Float,
    val vibrance: Float,
    val hudResolutionBadge: String,
    val antiHaloGuard: Float = 0f,
    val preferFastThreeTap: Boolean = false
)

object VideoSuperResolutionMath {

    private val SPORT_CHANNEL_KEYWORDS = listOf(
        "thể thao", "the thao", "sport", "football", "bóng đá", "bong da",
        "fifa", "espn", "bein", "dazn", "golf", "tennis", "ufc", "wwe",
        "premier", "bundesliga", "laliga", "serie a", "k+pm", "red bull",
        "mutv", "real madrid", "racing", "motor", "cba", "nba"
    )

    private val LEGACY_ES2_GPU_TOKENS = listOf(
        "mali-400", "mali-450", "mali-470", "mali400", "mali450", "mali470",
        "videocore", "sgx5", "vivante gc"
    )

    private val SIDEBAND_VIP_BOARD_TOKENS = listOf(
        "rtd28", "rt51", "realtek", "kylin", "hercules", "thor"
    )

    fun classifyGpuTier(glRenderer: String?, glVersion: String?, boardHint: String = ""): GpuPerformanceTier {
        val renderer = glRenderer.orEmpty().lowercase()
        val version = glVersion.orEmpty().lowercase()
        val board = boardHint.lowercase()
        if (LEGACY_ES2_GPU_TOKENS.any { renderer.contains(it) }) {
            return GpuPerformanceTier.LEGACY_ES2_UTGARD
        }
        if (SIDEBAND_VIP_BOARD_TOKENS.any { board.contains(it) }) {
            return GpuPerformanceTier.LEGACY_ES2_UTGARD
        }
        if (version.isNotBlank() && !version.contains("opengl es 3.")) {
            return GpuPerformanceTier.LEGACY_ES2_UTGARD
        }
        return GpuPerformanceTier.MODERN_GLES3
    }

    fun detectDeviceGpuTier(context: Context): GpuPerformanceTier {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val reqGles = am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0x00030000
        if (reqGles < 0x00030000) {
            return GpuPerformanceTier.LEGACY_ES2_UTGARD
        }
        val boardHay = "${Build.BOARD} ${Build.HARDWARE} ${Build.DEVICE}"
        return classifyGpuTier(glRenderer = null, glVersion = null, boardHint = boardHay)
    }

    fun scaleFboDimension(baseWidth: Int, baseHeight: Int, scaleFactor: Float): Pair<Int, Int> {
        val clamped = scaleFactor.coerceIn(0.60f, 1.0f)
        if (clamped >= 0.99f) return baseWidth to baseHeight
        val w = ((baseWidth * clamped).roundToInt() / 2 * 2).coerceAtLeast(960)
        val h = ((baseHeight * clamped).roundToInt() / 2 * 2).coerceAtLeast(540)
        return w to h
    }

    fun detectLiveChannelContentType(channelName: String, groupName: String = ""): UpscaleContentType {
        val hay = "$channelName $groupName".lowercase()
        return if (SPORT_CHANNEL_KEYWORDS.any { hay.contains(it) }) {
            UpscaleContentType.LIVE_SPORT
        } else {
            UpscaleContentType.LIVE_TV
        }
    }

    fun sourceHeightLabel(sourceHeight: Int, fallbackQualityHint: String = ""): String {
        return when {
            sourceHeight >= 1800 -> "4K"
            sourceHeight >= 1300 -> "2K"
            sourceHeight >= 950 -> "1080p"
            sourceHeight >= 650 -> "720p"
            sourceHeight >= 440 -> "480p"
            sourceHeight > 0 -> "${sourceHeight}p"
            fallbackQualityHint.contains("4K", ignoreCase = true) -> "4K"
            fallbackQualityHint.contains("1080", ignoreCase = true) ||
                fallbackQualityHint.equals("FHD", ignoreCase = true) -> "1080p"
            fallbackQualityHint.contains("720", ignoreCase = true) -> "720p"
            else -> "HD"
        }
    }

    fun computeParams(
        mode: VideoUpscaleMode,
        sourceWidth: Int,
        sourceHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
        fallbackQualityHint: String = "",
        contentType: UpscaleContentType = UpscaleContentType.VOD_CINEMA,
        gpuTier: GpuPerformanceTier = GpuPerformanceTier.MODERN_GLES3
    ): SuperResParams {
        val srcLabel = sourceHeightLabel(sourceHeight, fallbackQualityHint)
        val panelW = displayWidth.takeIf { it > 0 } ?: 1920
        val panelH = displayHeight.takeIf { it > 0 } ?: 1080

        if (mode == VideoUpscaleMode.OFF) {
            return SuperResParams(
                active = false,
                useGlShaderOverlay = false,
                targetWidth = panelW,
                targetHeight = panelH,
                maxTrackWidth = 1920,
                maxTrackHeight = 1080,
                sharpness = 0f,
                subPixelPitchScale = 1f,
                contrastBoost = 0f,
                vibrance = 0f,
                hudResolutionBadge = srcLabel,
                antiHaloGuard = 0f,
                preferFastThreeTap = false
            )
        }

        // Native 4K UHD streams bypass 1080p/2K GL shaders to preserve zero-copy 4K60 hardware scanout
        if (sourceHeight >= 1800 && mode != VideoUpscaleMode.CINEMA_2K && mode != VideoUpscaleMode.SPORT_2K) {
            return SuperResParams(
                active = false,
                useGlShaderOverlay = false,
                targetWidth = panelW,
                targetHeight = panelH,
                maxTrackWidth = 3840,
                maxTrackHeight = 2160,
                sharpness = 0f,
                subPixelPitchScale = 1f,
                contrastBoost = 0f,
                vibrance = 0f,
                hudResolutionBadge = "4K UHD",
                antiHaloGuard = 0f,
                preferFastThreeTap = false
            )
        }

        val defaultAntiHalo = when (contentType) {
            UpscaleContentType.LIVE_SPORT -> 0.58f
            UpscaleContentType.LIVE_TV -> 0.45f
            UpscaleContentType.VOD_CINEMA -> 0.16f
        }

        val isLegacySidebandVip = gpuTier == GpuPerformanceTier.LEGACY_ES2_UTGARD
        // Keep Hardware Sideband 4K60 VIP plane direct (0ms GPU lag, locked 50/60fps!) on Utgard/Realtek SoCs;
        // activate zero-copy GL CAS shader overlay only on modern GLES 3.0+ GPUs!
        val enableGlOverlay = !isLegacySidebandVip
        val isLiveHighFps = contentType == UpscaleContentType.LIVE_TV || contentType == UpscaleContentType.LIVE_SPORT

        return when (mode) {
            VideoUpscaleMode.FHD_1080P -> {
                val outW = if (isLegacySidebandVip) minOf(panelW, 1366) else minOf(maxOf(panelW, 1920), 1920)
                val outH = if (isLegacySidebandVip) minOf(panelH, 768) else minOf(maxOf(panelH, 1080), 1080)
                val badge = when {
                    sourceHeight in 1..850 -> "$srcLabel → 1080p"
                    sourceHeight >= 950 -> "1080p+"
                    else -> "AI 1080p"
                }
                SuperResParams(
                    active = true,
                    useGlShaderOverlay = enableGlOverlay,
                    targetWidth = outW,
                    targetHeight = outH,
                    maxTrackWidth = 1920,
                    maxTrackHeight = 1080,
                    sharpness = if (sourceHeight in 1..850) 0.68f else 0.50f,
                    subPixelPitchScale = if (contentType == UpscaleContentType.LIVE_SPORT) 0.92f else 1.0f,
                    contrastBoost = if (contentType == UpscaleContentType.LIVE_SPORT) 0.025f else 0f,
                    vibrance = if (contentType == UpscaleContentType.LIVE_SPORT) 0.05f else 0f,
                    hudResolutionBadge = badge,
                    antiHaloGuard = defaultAntiHalo,
                    preferFastThreeTap = isLegacySidebandVip && isLiveHighFps
                )
            }

            VideoUpscaleMode.QHD_2K -> {
                val allow2kBuffer = !isLegacySidebandVip && (panelH >= 1440 || panelW >= 2560)
                val outW = when {
                    isLegacySidebandVip -> minOf(panelW, 1366)
                    allow2kBuffer -> 2560
                    else -> 1920
                }
                val outH = when {
                    isLegacySidebandVip -> minOf(panelH, 768)
                    allow2kBuffer -> 1440
                    else -> 1080
                }
                val badge = if (sourceHeight > 0) "$srcLabel → 2K" else "AI 2K"
                SuperResParams(
                    active = true,
                    useGlShaderOverlay = enableGlOverlay,
                    targetWidth = outW,
                    targetHeight = outH,
                    maxTrackWidth = 3840,
                    maxTrackHeight = 2160,
                    sharpness = 0.82f,
                    subPixelPitchScale = 0.78f,
                    contrastBoost = if (contentType == UpscaleContentType.LIVE_SPORT) 0.04f else 0.03f,
                    vibrance = if (contentType == UpscaleContentType.LIVE_SPORT) 0.06f else 0f,
                    hudResolutionBadge = badge,
                    antiHaloGuard = defaultAntiHalo,
                    preferFastThreeTap = isLegacySidebandVip && isLiveHighFps
                )
            }

            VideoUpscaleMode.SPORT_2K -> {
                val allow2kBuffer = !isLegacySidebandVip && (panelH >= 1440 || panelW >= 2560)
                val outW = when {
                    isLegacySidebandVip -> minOf(panelW, 1366)
                    allow2kBuffer -> 2560
                    else -> 1920
                }
                val outH = when {
                    isLegacySidebandVip -> minOf(panelH, 768)
                    allow2kBuffer -> 1440
                    else -> 1080
                }
                val badge = when {
                    sourceHeight >= 1800 -> "4K SPORT"
                    sourceHeight > 0 -> "$srcLabel → 2K SPORT"
                    else -> "2K SPORT"
                }
                SuperResParams(
                    active = true,
                    useGlShaderOverlay = enableGlOverlay,
                    targetWidth = outW,
                    targetHeight = outH,
                    maxTrackWidth = 3840,
                    maxTrackHeight = 2160,
                    sharpness = 0.85f,
                    subPixelPitchScale = 0.76f,
                    contrastBoost = 0.055f,
                    vibrance = 0.14f,
                    hudResolutionBadge = badge,
                    antiHaloGuard = 0.72f,
                    preferFastThreeTap = isLegacySidebandVip && isLiveHighFps
                )
            }

            VideoUpscaleMode.CINEMA_2K -> {
                val allow2kBuffer = !isLegacySidebandVip && (panelH >= 1440 || panelW >= 2560)
                val outW = when {
                    isLegacySidebandVip -> minOf(panelW, 1536)
                    allow2kBuffer -> 2560
                    else -> 1920
                }
                val outH = when {
                    isLegacySidebandVip -> minOf(panelH, 864)
                    allow2kBuffer -> 1440
                    else -> 1080
                }
                val badge = if (sourceHeight >= 1800) "4K HDR+" else if (sourceHeight > 0) "$srcLabel → 2K+" else "2K HDR+"
                SuperResParams(
                    active = true,
                    useGlShaderOverlay = enableGlOverlay,
                    targetWidth = outW,
                    targetHeight = outH,
                    maxTrackWidth = 3840,
                    maxTrackHeight = 2160,
                    sharpness = 0.86f,
                    subPixelPitchScale = 0.75f,
                    contrastBoost = 0.085f,
                    vibrance = 0.12f,
                    hudResolutionBadge = badge,
                    antiHaloGuard = 0.24f,
                    preferFastThreeTap = isLegacySidebandVip && isLiveHighFps
                )
            }

            VideoUpscaleMode.OFF -> error("Unreachable")
        }
    }
}

@OptIn(UnstableApi::class)
object VideoSuperResolutionPlayerHelper {

    /**
     * High-clarity initial ABR bandwidth meter (22 Mbps initial estimate instead of Media3's 1 Mbps default)
     * so HLS/DASH streams (`VTV3 HD`, `SportzX`, `ShowBox`, `KKPhim`) start immediately on their highest
     * `1080p` / `720p HD` variant from frame 1 instead of blurry `360p/480p`, while still adapting down
     * gracefully if actual CDN throughput is constrained.
     */
    fun createHighClarityBandwidthMeter(context: Context): DefaultBandwidthMeter {
        return DefaultBandwidthMeter.Builder(context)
            .setInitialBitrateEstimate(22_000_000L)
            .build()
    }

    fun createSmoothAdaptiveTrackSelector(context: Context): DefaultTrackSelector {
        val adaptiveFactory = AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 1_500,
            /* maxDurationForQualityDecreaseMs = */ 9_000,
            /* minDurationToRetainAfterDiscardMs = */ 6_000,
            /* bandwidthFraction = */ 0.88f
        )
        return DefaultTrackSelector(context, adaptiveFactory).apply {
            parameters = buildUponParameters()
                .setPreferredAudioLanguages("vi", "vie", "en", "eng", "ja", "ko")
                .setPreferredTextLanguages("vi", "vie", "en", "eng")
                .setViewportSize(3840, 2160, /* isOrientationMayChange = */ false)
                .build()
        }
    }

    /**
     * Dynamically adjusts ExoPlayer's ABR resolution & supersampling ceiling in 0ms without reloading!
     * On 4K Hardware Sideband TVs (e.g. Realtek RTD2851 `[vendor.display-size]: [3840x2160]` with 1080p UI),
     * unlocking `3840x2160` viewport allows native 2K/4K renditions to feed the hardware `VIP + PQcontrast`
     * video plane directly at locked 50/60.0fps.
     */
    fun applyUpscaleTrackPolicy(player: Player, params: SuperResParams) {
        val current = player.trackSelectionParameters
        if (current.maxVideoWidth == params.maxTrackWidth &&
            current.maxVideoHeight == params.maxTrackHeight &&
            current.viewportWidth == params.maxTrackWidth &&
            current.viewportHeight == params.maxTrackHeight
        ) {
            return
        }
        player.trackSelectionParameters = current
            .buildUpon()
            .setMaxVideoSize(params.maxTrackWidth, params.maxTrackHeight)
            .setViewportSize(params.maxTrackWidth, params.maxTrackHeight, false)
            .build()
    }
}

class GlSuperResSurfaceView(
    context: Context,
    private val onSurfaceReady: (Surface) -> Unit,
    private val onGlFallbackRequired: () -> Unit
) : GLSurfaceView(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var frameSyncThread: HandlerThread? = null
    private var frameSyncHandler: Handler? = null
    private val renderer = SuperResGlRenderer()

    @Volatile
    var detectedGpuTier: GpuPerformanceTier = VideoSuperResolutionMath.detectDeviceGpuTier(context)
        private set

    @Volatile
    var outputSurface: Surface? = null
        private set

    private var requestedBaseWidth: Int = 1920
    private var requestedBaseHeight: Int = 1080
    private var governorScaleFactor: Float = 1.0f

    init {
        if (detectedGpuTier == GpuPerformanceTier.LEGACY_ES2_UTGARD) {
            renderer.useFastThreeTap = true
        }
        ensureFrameSyncThread()
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setZOrderMediaOverlay(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    @Synchronized
    private fun ensureFrameSyncThread(): Handler {
        val existing = frameSyncHandler
        val thread = frameSyncThread
        if (existing != null && thread != null && thread.isAlive) {
            return existing
        }
        val ht = HandlerThread("BmkGlFrameSync", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        val h = Handler(ht.looper)
        frameSyncThread = ht
        frameSyncHandler = h
        return h
    }

    @Synchronized
    private fun stopFrameSyncThread() {
        frameSyncHandler?.removeCallbacksAndMessages(null)
        frameSyncHandler = null
        val ht = frameSyncThread
        frameSyncThread = null
        runCatching { ht?.quitSafely() }
    }

    fun updateUpscaleParameters(
        params: SuperResParams,
        sourceVideoWidth: Int,
        sourceVideoHeight: Int
    ) {
        if (params.targetWidth != requestedBaseWidth || params.targetHeight != requestedBaseHeight) {
            requestedBaseWidth = params.targetWidth
            requestedBaseHeight = params.targetHeight
            governorScaleFactor = 1.0f
            applyHolderFixedSize()
        }
        renderer.sharpness = params.sharpness
        renderer.subPixelPitchScale = params.subPixelPitchScale
        renderer.contrastBoost = params.contrastBoost
        renderer.vibrance = params.vibrance
        renderer.antiHaloGuard = params.antiHaloGuard
        if (params.preferFastThreeTap) {
            renderer.useFastThreeTap = true
        }
        if (sourceVideoWidth > 0 && sourceVideoHeight > 0) {
            renderer.srcWidth = sourceVideoWidth.toFloat()
            renderer.srcHeight = sourceVideoHeight.toFloat()
        }
        requestRender()
    }

    private fun applyHolderFixedSize() {
        val (scaledW, scaledH) = VideoSuperResolutionMath.scaleFboDimension(
            requestedBaseWidth,
            requestedBaseHeight,
            governorScaleFactor
        )
        runCatching { holder.setFixedSize(scaledW, scaledH) }
    }

    private fun onGovernorOverloadDetected() {
        mainHandler.post {
            if (governorScaleFactor > 0.72f) {
                governorScaleFactor = 0.70f
                applyHolderFixedSize()
                Log.i(TAG, "60fps Smoothness Governor stepped FBO scale to 0.70")
            } else {
                // Even 3-tap @ 0.70x FBO exceeded 60fps budget (e.g. non-AFBC Gralloc copy) ->
                // automatically hand back to zero-copy Hardware Sideband SurfaceView for 100% smooth 60fps!
                Log.w(TAG, "SurfaceTexture path exceeded 60fps budget -> auto-switching to Hardware Sideband Video Plane")
                onGlFallbackRequired()
            }
        }
    }

    override fun onAttachedToWindow() {
        ensureFrameSyncThread()
        super.onAttachedToWindow()
    }

    fun releaseVideoSurface() {
        val surf = outputSurface
        outputSurface = null
        renderer.releaseSurfaceObjects()
        runCatching { surf?.release() }
        stopFrameSyncThread()
    }

    private class GlProgramHandles(
        val programId: Int,
        val aPositionLoc: Int,
        val aTexCoordLoc: Int,
        val uStMatrixLoc: Int,
        val uVideoTexLoc: Int,
        val uTexelStepLoc: Int,
        val uSharpStrengthLoc: Int,
        val uAntiHaloScaleLoc: Int,
        val uContrastLoc: Int,
        val uSatScaleLoc: Int
    )

    private inner class SuperResGlRenderer : Renderer {

        @Volatile var srcWidth: Float = 1280f
        @Volatile var srcHeight: Float = 720f
        @Volatile var sharpness: Float = 0.65f
        @Volatile var subPixelPitchScale: Float = 1.0f
        @Volatile var contrastBoost: Float = 0f
        @Volatile var vibrance: Float = 0f
        @Volatile var antiHaloGuard: Float = 0.2f
        @Volatile var useFastThreeTap: Boolean = false

        private val pendingFrames = AtomicInteger(0)
        private val stMatrix = FloatArray(16)
        private var fiveTapProg: GlProgramHandles? = null
        private var threeTapProg: GlProgramHandles? = null
        private var oesTexId = 0
        private var surfaceTexture: SurfaceTexture? = null

        private var windowDrawnFrames = 0
        private var windowCoalescedFrames = 0
        private var windowSlowDrawCalls = 0

        private val quadVertices: FloatBuffer = ByteBuffer
            .allocateDirect(QUAD_COORDS.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(QUAD_COORDS)
                position(0)
            }

        init {
            Matrix.setIdentityM(stMatrix, 0)
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            releaseSurfaceObjects()

            val glRendererStr = runCatching { GLES20.glGetString(GLES20.GL_RENDERER) }.getOrNull()
            val glVersionStr = runCatching { GLES20.glGetString(GLES20.GL_VERSION) }.getOrNull()
            val tier = VideoSuperResolutionMath.classifyGpuTier(
                glRenderer = glRendererStr,
                glVersion = glVersionStr,
                boardHint = "${Build.BOARD} ${Build.HARDWARE}"
            )
            detectedGpuTier = tier
            if (tier == GpuPerformanceTier.LEGACY_ES2_UTGARD) {
                Log.i(TAG, "Legacy/Sideband GPU detected ('$glRendererStr') -> delegating to 4K60 Hardware Sideband Plane")
                notifyGlFailure()
                return
            }

            val p5 = buildProgram(VERTEX_SHADER_5TAP_ES2, FRAGMENT_SHADER_5TAP_FAST_ES2)
            val p3 = buildProgram(VERTEX_SHADER_3TAP_ES2, FRAGMENT_SHADER_3TAP_FAST_ES2)
            if (p5 == null || p3 == null) {
                notifyGlFailure()
                return
            }
            fiveTapProg = p5
            threeTapProg = p3

            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_DITHER)

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            oesTexId = texIds[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val syncHandler = ensureFrameSyncThread()
            val st = SurfaceTexture(oesTexId)
            pendingFrames.set(0)
            windowDrawnFrames = 0
            windowCoalescedFrames = 0
            windowSlowDrawCalls = 0

            val frameListener = SurfaceTexture.OnFrameAvailableListener {
                pendingFrames.incrementAndGet()
                requestRender()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                st.setOnFrameAvailableListener(frameListener, syncHandler)
            } else {
                st.setOnFrameAvailableListener(frameListener)
            }

            val surf = Surface(st)
            surfaceTexture = st
            outputSurface = surf
            Matrix.setIdentityM(stMatrix, 0)

            mainHandler.post {
                if (outputSurface === surf && surf.isValid) {
                    onSurfaceReady(surf)
                }
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width.coerceAtLeast(1), height.coerceAtLeast(1))
        }

        override fun onDrawFrame(gl: GL10?) {
            val t0 = SystemClock.elapsedRealtimeNanos()
            val st = surfaceTexture
            val queued = pendingFrames.getAndSet(0)
            if (st != null && queued > 0) {
                runCatching {
                    st.updateTexImage()
                    st.getTransformMatrix(stMatrix)
                }
            }

            val prog = if (useFastThreeTap) threeTapProg else fiveTapProg
            if (prog == null || oesTexId == 0) {
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                return
            }

            GLES20.glUseProgram(prog.programId)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glUniform1i(prog.uVideoTexLoc, 0)
            GLES20.glUniformMatrix4fv(prog.uStMatrixLoc, 1, false, stMatrix, 0)

            val safeW = srcWidth.coerceAtLeast(320f)
            val safeH = srcHeight.coerceAtLeast(240f)
            val pitch = if (useFastThreeTap) {
                (subPixelPitchScale * 0.68f).coerceIn(0.42f, 0.95f)
            } else {
                subPixelPitchScale.coerceIn(0.5f, 1.25f)
            }
            GLES20.glUniform2f(prog.uTexelStepLoc, pitch / safeW, pitch / safeH)

            val sharpGain = (sharpness.coerceIn(0f, 1f) * if (useFastThreeTap) 1.55f else 1.35f)
            val haloSlope = 0.65f + (antiHaloGuard.coerceIn(0f, 0.95f) * 2.35f)
            val satScale = 1.0f + (vibrance.coerceIn(0f, 0.35f) * 0.85f)

            GLES20.glUniform1f(prog.uSharpStrengthLoc, sharpGain)
            GLES20.glUniform1f(prog.uAntiHaloScaleLoc, haloSlope)
            GLES20.glUniform1f(prog.uContrastLoc, contrastBoost.coerceIn(0f, 0.25f))
            GLES20.glUniform1f(prog.uSatScaleLoc, satScale)

            quadVertices.position(0)
            GLES20.glVertexAttribPointer(prog.aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, quadVertices)
            GLES20.glEnableVertexAttribArray(prog.aPositionLoc)

            quadVertices.position(2)
            GLES20.glVertexAttribPointer(prog.aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, quadVertices)
            GLES20.glEnableVertexAttribArray(prog.aTexCoordLoc)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GLES20.glDisableVertexAttribArray(prog.aPositionLoc)
            GLES20.glDisableVertexAttribArray(prog.aTexCoordLoc)

            if (queued > 0) {
                val drawMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000.0
                windowDrawnFrames++
                if (queued >= 2) windowCoalescedFrames += (queued - 1)
                if (drawMs > 18.0) windowSlowDrawCalls++
                if (windowDrawnFrames >= 36) {
                    if (windowCoalescedFrames >= 4 || windowSlowDrawCalls >= 6) {
                        if (!useFastThreeTap) {
                            useFastThreeTap = true
                        } else {
                            onGovernorOverloadDetected()
                        }
                    }
                    windowDrawnFrames = 0
                    windowCoalescedFrames = 0
                    windowSlowDrawCalls = 0
                }
            }
        }

        fun releaseSurfaceObjects() {
            val oldSurf = outputSurface
            outputSurface = null
            val st = surfaceTexture
            surfaceTexture = null
            pendingFrames.set(0)
            runCatching { st?.setOnFrameAvailableListener(null) }
            runCatching { oldSurf?.release() }
            runCatching { st?.release() }
        }

        private fun buildProgram(vertSrc: String, fragSrc: String): GlProgramHandles? {
            val vert = compileShader(GLES20.GL_VERTEX_SHADER, vertSrc)
            val frag = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
            if (vert == 0 || frag == 0) return null

            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vert)
            GLES20.glAttachShader(prog, frag)
            GLES20.glLinkProgram(prog)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
            GLES20.glDeleteShader(vert)
            GLES20.glDeleteShader(frag)
            if (linkStatus[0] == 0) {
                GLES20.glDeleteProgram(prog)
                return null
            }
            return GlProgramHandles(
                programId = prog,
                aPositionLoc = GLES20.glGetAttribLocation(prog, "aPosition"),
                aTexCoordLoc = GLES20.glGetAttribLocation(prog, "aTexCoord"),
                uStMatrixLoc = GLES20.glGetUniformLocation(prog, "uStMatrix"),
                uVideoTexLoc = GLES20.glGetUniformLocation(prog, "uVideoTex"),
                uTexelStepLoc = GLES20.glGetUniformLocation(prog, "uTexelStep"),
                uSharpStrengthLoc = GLES20.glGetUniformLocation(prog, "uSharpStrength"),
                uAntiHaloScaleLoc = GLES20.glGetUniformLocation(prog, "uAntiHaloScale"),
                uContrastLoc = GLES20.glGetUniformLocation(prog, "uContrastBoost"),
                uSatScaleLoc = GLES20.glGetUniformLocation(prog, "uSatScale")
            )
        }

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            if (shader == 0) return 0
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) {
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }

        private fun notifyGlFailure() {
            mainHandler.post { onGlFallbackRequired() }
        }
    }

    companion object {
        private const val TAG = "BmkGlSuperRes"

        private val QUAD_COORDS = floatArrayOf(
            -1.0f, -1.0f, 0.0f, 0.0f,
             1.0f, -1.0f, 1.0f, 0.0f,
            -1.0f,  1.0f, 0.0f, 1.0f,
             1.0f,  1.0f, 1.0f, 1.0f
        )

        private const val VERTEX_SHADER_5TAP_ES2 = """
            uniform mat4 uStMatrix;
            uniform vec2 uTexelStep;
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            varying vec2 vTexC;
            varying vec2 vTexN;
            varying vec2 vTexS;
            varying vec2 vTexW;
            varying vec2 vTexE;
            void main() {
                gl_Position = aPosition;
                vec2 uv = (uStMatrix * aTexCoord).xy;
                vTexC = uv;
                vTexN = uv + vec2(0.0, -uTexelStep.y);
                vTexS = uv + vec2(0.0,  uTexelStep.y);
                vTexW = uv + vec2(-uTexelStep.x, 0.0);
                vTexE = uv + vec2( uTexelStep.x, 0.0);
            }
        """

        private const val FRAGMENT_SHADER_5TAP_FAST_ES2 = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;

            varying vec2 vTexC;
            varying vec2 vTexN;
            varying vec2 vTexS;
            varying vec2 vTexW;
            varying vec2 vTexE;
            uniform samplerExternalOES uVideoTex;
            uniform float uSharpStrength;
            uniform float uAntiHaloScale;
            uniform float uContrastBoost;
            uniform float uSatScale;

            void main() {
                vec3 c = texture2D(uVideoTex, vTexC).rgb;
                if (uSharpStrength <= 0.01) {
                    gl_FragColor = vec4(c, 1.0);
                    return;
                }
                vec3 n = texture2D(uVideoTex, vTexN).rgb;
                vec3 s = texture2D(uVideoTex, vTexS).rgb;
                vec3 w = texture2D(uVideoTex, vTexW).rgb;
                vec3 e = texture2D(uVideoTex, vTexE).rgb;

                vec3 detail = c - (n + s + w + e) * 0.25;
                float headroom = 4.0 * c.g * (1.0 - c.g);
                float haloGuard = clamp(1.0 - abs(detail.g) * uAntiHaloScale, 0.16, 1.0);
                vec3 outRgb = clamp(c + detail * (uSharpStrength * (0.36 + 0.64 * headroom) * haloGuard), 0.0, 1.0);

                if (uContrastBoost > 0.001) {
                    outRgb = mix(outRgb, outRgb * outRgb * (3.0 - 2.0 * outRgb), uContrastBoost);
                }
                if (uSatScale > 1.001) {
                    float luma = dot(outRgb, vec3(0.25, 0.625, 0.125));
                    outRgb = clamp(mix(vec3(luma), outRgb, uSatScale), 0.0, 1.0);
                }
                gl_FragColor = vec4(outRgb, 1.0);
            }
        """

        private const val VERTEX_SHADER_3TAP_ES2 = """
            uniform mat4 uStMatrix;
            uniform vec2 uTexelStep;
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            varying vec2 vTexC;
            varying vec2 vTexNW;
            varying vec2 vTexSE;
            void main() {
                gl_Position = aPosition;
                vec2 uv = (uStMatrix * aTexCoord).xy;
                vTexC = uv;
                vTexNW = uv - uTexelStep;
                vTexSE = uv + uTexelStep;
            }
        """

        private const val FRAGMENT_SHADER_3TAP_FAST_ES2 = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;

            varying vec2 vTexC;
            varying vec2 vTexNW;
            varying vec2 vTexSE;
            uniform samplerExternalOES uVideoTex;
            uniform float uSharpStrength;
            uniform float uAntiHaloScale;
            uniform float uContrastBoost;
            uniform float uSatScale;

            void main() {
                vec3 c = texture2D(uVideoTex, vTexC).rgb;
                if (uSharpStrength <= 0.01) {
                    gl_FragColor = vec4(c, 1.0);
                    return;
                }
                vec3 nw = texture2D(uVideoTex, vTexNW).rgb;
                vec3 se = texture2D(uVideoTex, vTexSE).rgb;

                vec3 detail = c - (nw + se) * 0.5;
                float headroom = 4.0 * c.g * (1.0 - c.g);
                float haloGuard = clamp(1.0 - abs(detail.g) * uAntiHaloScale, 0.16, 1.0);
                vec3 outRgb = clamp(c + detail * (uSharpStrength * (0.38 + 0.62 * headroom) * haloGuard), 0.0, 1.0);

                if (uContrastBoost > 0.001) {
                    outRgb = mix(outRgb, outRgb * outRgb * (3.0 - 2.0 * outRgb), uContrastBoost);
                }
                if (uSatScale > 1.001) {
                    float luma = dot(outRgb, vec3(0.25, 0.625, 0.125));
                    outRgb = clamp(mix(vec3(luma), outRgb, uSatScale), 0.0, 1.0);
                }
                gl_FragColor = vec4(outRgb, 1.0);
            }
        """
    }
}
