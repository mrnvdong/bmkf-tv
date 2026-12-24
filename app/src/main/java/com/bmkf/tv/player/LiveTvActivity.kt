package com.bmkf.tv.player

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.core.content.ContextCompat
import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.MainActivity
import com.bmkf.tv.data.livetv.ClearKeyDashManifestParser
import com.bmkf.tv.data.livetv.ClearKeyDrmHelper
import com.bmkf.tv.data.livetv.LiveStreamResolver
import com.bmkf.tv.data.livetv.MirrorRaceResult
import com.bmkf.tv.data.livetv.ResolvedLiveStream
import com.bmkf.tv.data.livetv.ResolvedStreamType
import com.bmkf.tv.data.model.DialogueBoostMode
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.LiveStreamMirror
import com.bmkf.tv.data.model.VideoUpscaleMode
import com.bmkf.tv.data.model.VoiceIntent
import com.bmkf.tv.data.model.VoiceUiState
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.voice.TvVoiceRecognizer
import com.bmkf.tv.data.voice.VietnameseIntentParser
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.ChannelLogoBadge
import com.bmkf.tv.ui.components.VoiceCommandOverlay
import com.bmkf.tv.ui.components.tvClickableWithMenu
import com.bmkf.tv.ui.components.tvFocusScale
import com.bmkf.tv.ui.theme.BmkfTvTheme
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlass
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BottomEpgScrim = Brush.verticalGradient(
    listOf(
        Color.Transparent,
        Color(0x6E07080C),
        Color(0xE807080C)
    )
)

/**
 * Fullscreen Live TV Player hosting native Media3 PlayerView (SurfaceView)
 * beneath an Apple TV tvOS 18 Floating Glass Channel Drawer & EPG Bar.
 *
 * Hardened v2 Playback Pipeline:
 * - Pre-tune `LiveStreamResolver` follows all redirects, verifies HTTP 200, sniffs `#EXTM3U`/`<MPD>`
 *   magic bytes (eliminates `UnrecognizedInputFormatException` on extensionless URLs!), and rejects
 *   broken SigmaDRM / Widevine-only streams in < 400ms before handing off to ExoPlayer.
 * - Uses `HttpClient.liveTvOkHttp` (Android 9 legacy-CA TLS resilient).
 * - Automatic multi-mirror failover across up to 6 verified mirrors per channel + `[►]` manual mirror switch!
 */
@OptIn(UnstableApi::class)
class LiveTvActivity : AppCompatActivity() {

    private lateinit var playerView: PlayerView
    private var glSuperResView: GlSuperResSurfaceView? = null
    private var activeGlSurface: Surface? = null
    private var activeGlBoundPlayer: ExoPlayer? = null
    private var glHardwareUnsupported: Boolean = false
    private var hostGpuTier: GpuPerformanceTier = GpuPerformanceTier.MODERN_GLES3
    private var activeUpscaleMode: VideoUpscaleMode = VideoUpscaleMode.FHD_1080P
    private var activeVideoSize: VideoSize = VideoSize.UNKNOWN
    private var activeContentType: UpscaleContentType = UpscaleContentType.LIVE_TV
    private var activeFallbackQuality: String = "HD"
    private var activeChannelBypassGl: Boolean = false
    private var exoPlayer: ExoPlayer? = null
    private var keyHandler: ((KeyEvent) -> Boolean)? = null
    @Volatile
    private var isActivityForeground: Boolean = false
    private val stopSignal = mutableIntStateOf(0)
    private val isInPipMode = mutableStateOf(false)
    private val dialogueBoostController = DialogueBoostController()
    private val externalChannelId = mutableStateOf<String?>(null)
    private val externalChannelTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val app = application as BmkfTvApp
        val initialChannelId = intent.getStringExtra(EXTRA_CHANNEL_ID)
        val openDrawerInitially = intent.getBooleanExtra(EXTRA_OPEN_DRAWER, false)
        val settings = app.storage.settings.value
        val safeColor = settings.safeColorMode
        val deviceSupportsDv = VideoColorGuard.deviceSupportsDolbyVision(this)
        activeUpscaleMode = settings.defaultUpscaleMode
        dialogueBoostController.setBoostMode(settings.defaultDialogueBoostMode, C.AUDIO_SESSION_ID_UNSET)
        hostGpuTier = VideoSuperResolutionMath.detectDeviceGpuTier(this)

        val player = buildLiveExoPlayer(blockDolbyVision = safeColor && !deviceSupportsDv)
        exoPlayer = player

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(AndroidColor.BLACK)
            useController = false
            keepScreenOn = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
            this.player = player
        }

        if (hostGpuTier == GpuPerformanceTier.MODERN_GLES3) {
            val superResView = GlSuperResSurfaceView(
                context = this,
                onSurfaceReady = {
                    exoPlayer?.let { p -> syncLiveVideoUpscaleOutput(p) }
                },
                onGlFallbackRequired = {
                    glHardwareUnsupported = true
                    exoPlayer?.let { p -> syncLiveVideoUpscaleOutput(p) }
                }
            ).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                visibility = View.GONE
            }
            glSuperResView = superResView
            val contentFrame = playerView.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
            if (contentFrame != null) {
                val videoIdx = playerView.videoSurfaceView?.let { contentFrame.indexOfChild(it) } ?: -1
                if (videoIdx >= 0) {
                    contentFrame.addView(superResView, videoIdx + 1)
                } else {
                    contentFrame.addView(superResView)
                }
            } else {
                playerView.addView(superResView)
            }
        }
        syncLiveVideoUpscaleOutput(player)

        val hudComposeView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                BmkfTvTheme {
                    LiveTvHudScreen(
                        app = app,
                        player = player,
                        initialChannelId = initialChannelId,
                        openDrawerInitially = openDrawerInitially,
                        stopSignal = stopSignal.intValue,
                        isInPipMode = isInPipMode.value,
                        dialogueBoostController = dialogueBoostController,
                        onEnterPip = ::enterLiveTvPip,
                        externalChannelId = externalChannelId.value,
                        externalChannelTick = externalChannelTick.intValue,
                        onPlayResolved = { resolved -> playResolvedStream(player, resolved) },
                        onStopPlayback = { player.stop() },
                        onCycleAspect = { cycleLiveAspectRatio() },
                        onSyncUpscale = { mode, vSize, channel, bypassGl ->
                            activeUpscaleMode = mode
                            activeVideoSize = vSize
                            activeChannelBypassGl = bypassGl
                            if (channel != null) {
                                activeContentType = VideoSuperResolutionMath.detectLiveChannelContentType(
                                    channelName = channel.name,
                                    groupName = channel.curatedGroup
                                )
                                activeFallbackQuality = channel.qualityBadge.ifBlank { "HD" }
                            }
                            syncLiveVideoUpscaleOutput(player)
                        },
                        onPostToVideoView = { block -> playerView.post(block) },
                        onVolumeStep = { delta -> adjustSystemVolume(delta) },
                        onExitToHome = { finish() },
                        onRegisterKeyHandler = { handler -> keyHandler = handler }
                    )
                }
            }
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(AndroidColor.BLACK)
            addView(playerView)
            addView(hudComposeView)
        }
        setContentView(root)
    }

    private fun cycleLiveAspectRatio(): String {
        val nextMode = if (playerView.resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FILL) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT
        } else {
            AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
        playerView.resizeMode = nextMode
        val contentFrame = playerView.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
        if (contentFrame != null) {
            contentFrame.resizeMode = nextMode
            if (activeVideoSize.width > 0 && activeVideoSize.height > 0) {
                val sar = activeVideoSize.pixelWidthHeightRatio.takeIf { it.isFinite() && it in 0.5f..2.5f } ?: 1f
                contentFrame.setAspectRatio((activeVideoSize.width.toFloat() * sar) / activeVideoSize.height.toFloat())
            }
            contentFrame.requestLayout()
        }
        playerView.videoSurfaceView?.requestLayout()
        glSuperResView?.requestLayout()
        playerView.requestLayout()
        return if (nextMode == AspectRatioFrameLayout.RESIZE_MODE_FILL) "Đầy 16:9" else "Tỷ lệ gốc"
    }

    private fun syncLiveVideoUpscaleOutput(player: ExoPlayer): SuperResParams {
        val metrics = resources.displayMetrics
        val panelW = playerView.width.takeIf { it > 0 } ?: metrics.widthPixels
        val panelH = playerView.height.takeIf { it > 0 } ?: metrics.heightPixels
        val effectiveMode = if (glHardwareUnsupported || activeChannelBypassGl) {
            VideoUpscaleMode.OFF
        } else {
            activeUpscaleMode
        }

        val glView = glSuperResView
        val effectiveTier = if (glHardwareUnsupported) {
            GpuPerformanceTier.LEGACY_ES2_UTGARD
        } else {
            glView?.detectedGpuTier ?: hostGpuTier
        }
        val params = VideoSuperResolutionMath.computeParams(
            mode = if (activeChannelBypassGl) VideoUpscaleMode.OFF else activeUpscaleMode,
            sourceWidth = activeVideoSize.width,
            sourceHeight = activeVideoSize.height,
            displayWidth = panelW,
            displayHeight = panelH,
            fallbackQualityHint = activeFallbackQuality,
            contentType = activeContentType,
            gpuTier = effectiveTier
        )

        VideoSuperResolutionPlayerHelper.applyUpscaleTrackPolicy(player, params)

        val baseVideoSv = playerView.videoSurfaceView as? SurfaceView
        if (params.useGlShaderOverlay && glView != null) {
            if (glView.visibility != View.VISIBLE) {
                glView.visibility = View.VISIBLE
                runCatching { glView.onResume() }
            }
            glView.updateUpscaleParameters(params, activeVideoSize.width, activeVideoSize.height)
            val surf = glView.outputSurface
            if (surf != null && surf.isValid && (activeGlSurface !== surf || activeGlBoundPlayer !== player)) {
                baseVideoSv?.let { sv ->
                    runCatching { player.clearVideoSurfaceView(sv) }
                    if (sv.visibility != View.GONE) sv.visibility = View.GONE
                }
                runCatching { player.setVideoSurface(surf) }
                activeGlSurface = surf
                activeGlBoundPlayer = player
            }
        } else {
            if (activeGlSurface != null || baseVideoSv?.visibility == View.GONE) {
                activeGlSurface?.let { surf -> runCatching { player.clearVideoSurface(surf) } }
                activeGlSurface = null
                baseVideoSv?.let { sv ->
                    if (sv.visibility != View.VISIBLE) sv.visibility = View.VISIBLE
                    runCatching { player.setVideoSurfaceView(sv) }
                }
                activeGlBoundPlayer = player
            }
            if (glView != null && glView.visibility != View.GONE) {
                runCatching { glView.onPause() }
                glView.visibility = View.GONE
            }
        }
        return params
    }

    private fun buildLiveExoPlayer(blockDolbyVision: Boolean): ExoPlayer {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 6_000,
                /* maxBufferMs = */ 22_000,
                /* bufferForPlaybackMs = */ 1_200,
                /* bufferForPlaybackAfterRebufferMs = */ 2_400
            )
            .setTargetBufferBytes(20 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(
                VideoColorGuard.createCodecSelector(
                    preferSoftwareVideo = false,
                    deviceSupportsDv = !blockDolbyVision
                )
            )

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val trackSelector = VideoSuperResolutionPlayerHelper.createSmoothAdaptiveTrackSelector(this)
        val bandwidthMeter = VideoSuperResolutionPlayerHelper.createHighClarityBandwidthMeter(this)

        return ExoPlayer.Builder(this, renderersFactory)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .build().apply {
                playWhenReady = true
            }
    }

    private fun playResolvedStream(player: ExoPlayer, resolved: ResolvedLiveStream) {
        if (!isActivityForeground) return
        val headers = HashMap<String, String>(4)
        headers["User-Agent"] = resolved.userAgent
        if (resolved.referrer.isNotBlank()) {
            headers["Referer"] = resolved.referrer
        }

        val dataSourceFactory = OkHttpDataSource.Factory(HttpClient.liveTvOkHttp)
            .setUserAgent(resolved.userAgent)
            .setDefaultRequestProperties(headers)

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(Uri.parse(resolved.finalUrl))

        when (resolved.streamType) {
            ResolvedStreamType.HLS -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            ResolvedStreamType.DASH -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            ResolvedStreamType.PROGRESSIVE -> Unit
        }
        val mediaItem = mediaItemBuilder.build()

        val drmManager = ClearKeyDrmHelper.buildDrmSessionManager(resolved.mirror.clearKey)

        val mediaSource = when (resolved.streamType) {
            ResolvedStreamType.DASH -> {
                val factory = DashMediaSource.Factory(dataSourceFactory)
                val ckSpec = resolved.mirror.clearKey
                if (ckSpec != null && ckSpec.isValid) {
                    factory.setManifestParser(ClearKeyDashManifestParser(ckSpec))
                }
                if (drmManager != null) {
                    factory.setDrmSessionManagerProvider { drmManager }
                }
                factory.createMediaSource(mediaItem)
            }
            ResolvedStreamType.HLS -> {
                val factory = HlsMediaSource.Factory(dataSourceFactory)
                    .setAllowChunklessPreparation(true)
                if (drmManager != null) {
                    factory.setDrmSessionManagerProvider { drmManager }
                }
                factory.createMediaSource(mediaItem)
            }
            ResolvedStreamType.PROGRESSIVE -> {
                val factory = DefaultMediaSourceFactory(dataSourceFactory)
                if (drmManager != null) {
                    factory.setDrmSessionManagerProvider { drmManager }
                }
                factory.createMediaSource(mediaItem)
            }
        }

        Log.i(TAG, "Playing ${resolved.streamType} [${resolved.mirror.sourceLabel}] -> ${resolved.finalUrl}")
        syncLiveVideoUpscaleOutput(player)
        player.stop()
        player.setMediaSource(mediaSource)
        player.prepare()
        player.playWhenReady = true
    }

    private fun adjustSystemVolume(delta: Int) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        when {
            delta > 0 -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            delta < 0 -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            else -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = keyHandler?.invoke(event) ?: false
        return if (handled) true else super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val chId = intent.getStringExtra(EXTRA_CHANNEL_ID)
        if (!chId.isNullOrBlank()) {
            externalChannelId.value = chId
            externalChannelTick.intValue++
        }
    }

    override fun onStart() {
        super.onStart()
        isActivityForeground = true
        exoPlayer?.let { p ->
            if (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING) {
                p.playWhenReady = true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (glSuperResView?.visibility == View.VISIBLE) {
            runCatching { glSuperResView?.onResume() }
        }
        hideSystemBars()
    }

    override fun onStop() {
        isActivityForeground = false
        stopSignal.intValue++
        exoPlayer?.playWhenReady = false
        exoPlayer?.pause()
        if (glSuperResView?.visibility == View.VISIBLE) {
            runCatching { glSuperResView?.onPause() }
        }
        super.onStop()
    }

    private fun enterLiveTvPip(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        return runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }.getOrDefault(false)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode.value = isInPictureInPictureMode
        if (!isInPictureInPictureMode) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        dialogueBoostController.release()
        keyHandler = null
        activeGlSurface?.let { surf -> runCatching { exoPlayer?.clearVideoSurface(surf) } }
        activeGlSurface = null
        activeGlBoundPlayer = null
        glSuperResView?.releaseVideoSurface()
        glSuperResView = null
        playerView.player = null
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    companion object {
        private const val TAG = "BmkLiveTv"
        private const val EXTRA_CHANNEL_ID = "extra_channel_id"
        private const val EXTRA_OPEN_DRAWER = "extra_open_drawer"

        fun createIntent(
            context: Context,
            channelId: String? = null,
            openDrawer: Boolean = false
        ): Intent = Intent(context, LiveTvActivity::class.java).apply {
            if (!channelId.isNullOrBlank()) putExtra(EXTRA_CHANNEL_ID, channelId)
            putExtra(EXTRA_OPEN_DRAWER, openDrawer)
        }
    }
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LiveTvHudScreen(
    app: BmkfTvApp,
    player: ExoPlayer,
    initialChannelId: String?,
    openDrawerInitially: Boolean,
    stopSignal: Int,
    isInPipMode: Boolean,
    dialogueBoostController: DialogueBoostController,
    onEnterPip: () -> Boolean,
    externalChannelId: String?,
    externalChannelTick: Int,
    onPlayResolved: (ResolvedLiveStream) -> Unit,
    onStopPlayback: () -> Unit,
    onCycleAspect: () -> String,
    onSyncUpscale: (VideoUpscaleMode, VideoSize, LiveChannel?, Boolean) -> SuperResParams,
    onPostToVideoView: (() -> Unit) -> Unit,
    onVolumeStep: (Int) -> Unit,
    onExitToHome: () -> Unit,
    onRegisterKeyHandler: ((KeyEvent) -> Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val epgMap by app.liveTvRepository.epgByChannel.collectAsState()
    val settings by app.storage.settings.collectAsState()
    val favoriteIds by app.storage.favoriteChannelIds.collectAsState()

    val visibleChannels = remember(allChannels, settings.showAllVmttvChannels) {
        app.liveTvRepository.visibleChannels(settings.showAllVmttvChannels)
    }
    val groups = remember(visibleChannels, favoriteIds) {
        app.liveTvRepository.railGroups(settings.showAllVmttvChannels, favoriteIds)
    }

    var currentChannel by remember { mutableStateOf<LiveChannel?>(null) }
    var activeMirrors by remember { mutableStateOf<List<LiveStreamMirror>>(emptyList()) }
    var activeMirrorIdx by remember { mutableIntStateOf(0) }
    var activeResolvedType by remember { mutableStateOf<ResolvedStreamType?>(null) }
    var lastResolvedStream by remember { mutableStateOf<ResolvedLiveStream?>(null) }
    var tuningJob by remember { mutableStateOf<Job?>(null) }

    var upscaleMode by remember { mutableStateOf(settings.defaultUpscaleMode) }
    var dialogueBoostMode by remember { mutableStateOf(settings.defaultDialogueBoostMode) }
    val sleepSnapshot by SleepTimerCoordinator.state.collectAsState()
    var lastVideoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var channelBypassGl by remember { mutableStateOf(false) }
    var aspectShortLabel by remember { mutableStateOf("Đầy 16:9") }
    var liveQualityBadge by remember {
        mutableStateOf(
            VideoSuperResolutionMath.computeParams(
                mode = settings.defaultUpscaleMode,
                sourceWidth = 0,
                sourceHeight = 0,
                displayWidth = 1920,
                displayHeight = 1080,
                contentType = UpscaleContentType.LIVE_TV
            ).hudResolutionBadge
        )
    }

    var selectedGroupIndex by remember { mutableIntStateOf(0) }
    var drawerVisible by remember { mutableStateOf(openDrawerInitially) }
    var quickOptionsVisible by remember { mutableStateOf(false) }
    var focusedDrawerChannel by remember { mutableStateOf<LiveChannel?>(null) }
    var epgVisible by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var bufferingStatus by remember { mutableStateOf("Đang tải kênh...") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var digitBuffer by remember { mutableStateOf("") }
    var previousChannelId by remember { mutableStateOf<String?>(null) }
    val consumedKeyDownCodes = remember { HashSet<Int>() }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    var hudClockTick by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val liveContext = LocalContext.current
    val preferredRemoteUrl by app.preferredRemoteUrl.collectAsState()
    var liveVoiceState by remember { mutableStateOf(VoiceUiState(lanBridgeUrl = preferredRemoteUrl)) }
    var liveVoiceRms by remember { mutableFloatStateOf(0f) }
    var liveVoiceAutoJob by remember { mutableStateOf<Job?>(null) }
    var liveVoiceSessionSeq by remember { mutableIntStateOf(0) }
    var liveVoiceExecutionHandled by remember { mutableStateOf(false) }
    var savedVolumeBeforeVoice by remember { mutableFloatStateOf(1f) }
    var liveVoiceRecognizerRef by remember { mutableStateOf<TvVoiceRecognizer?>(null) }
    val latestAllChannels by rememberUpdatedState(allChannels)

    LaunchedEffect(preferredRemoteUrl) {
        liveVoiceState = liveVoiceState.copy(lanBridgeUrl = preferredRemoteUrl)
    }

    fun dismissLiveVoice(recognizer: TvVoiceRecognizer? = liveVoiceRecognizerRef) {
        liveVoiceSessionSeq++
        liveVoiceAutoJob?.cancel()
        liveVoiceAutoJob = null
        recognizer?.stopListening()
        liveVoiceRms = 0f
        if (liveVoiceState.visible) {
            liveVoiceState = VoiceUiState(visible = false, lanBridgeUrl = preferredRemoteUrl)
            runCatching { player.volume = savedVolumeBeforeVoice }
        }
    }

    val drawerFocusRequester = remember { FocusRequester() }
    val drawerGroupFocusRequester = remember { FocusRequester() }
    val quickBtnFocusRequester = remember { FocusRequester() }
    val firstQuickChipFocusRequester = remember { FocusRequester() }
    val channelListState = rememberLazyListState()

    fun refreshLiveUpscale(
        mode: VideoUpscaleMode = upscaleMode,
        size: VideoSize = lastVideoSize,
        ch: LiveChannel? = currentChannel,
        bypass: Boolean = channelBypassGl
    ): SuperResParams {
        val params = onSyncUpscale(mode, size, ch, bypass)
        liveQualityBadge = params.hudResolutionBadge
        return params
    }

    fun applyLiveUpscaleSelection(nextMode: VideoUpscaleMode, prefix: String = "Nâng nét AI") {
        upscaleMode = nextMode
        channelBypassGl = false
        val params = refreshLiveUpscale(mode = nextMode, bypass = false)
        app.storage.updateSettings { it.copy(defaultUpscaleMode = nextMode) }
        epgVisible = true
        hudInteractionTick++
        toastMessage = "$prefix: ${nextMode.label} (${params.hudResolutionBadge})"
    }

    fun cycleLiveUpscaleMode() {
        applyLiveUpscaleSelection(upscaleMode.next())
    }

    fun tuneFromMirrorIndex(channel: LiveChannel, mirrors: List<LiveStreamMirror>, startIndex: Int) {
        tuningJob?.cancel()
        tuningJob = scope.launch {
            isBuffering = true
            errorText = null
            activeMirrorIdx = startIndex
            bufferingStatus = if (mirrors.size > 1) {
                "Đang kết nối ${channel.name} (nguồn ${startIndex + 1}/${mirrors.size})..."
            } else {
                "Đang kết nối ${channel.name}..."
            }
            val result = LiveStreamResolver.resolveMirrors(
                mirrors = mirrors,
                startIndex = startIndex,
                onMirrorFailed = { idx, mirror, reason ->
                    app.liveTvRepository.markMirrorFailed(channel.id, mirror.url)
                    if (idx == startIndex && mirrors.size > startIndex + 1) {
                        bufferingStatus = "Nguồn ${idx + 1} lỗi ($reason) · Đang dò song song ${mirrors.size - idx - 1} gương..."
                    }
                }
            )
            when (result) {
                is MirrorRaceResult.Found -> {
                    activeMirrorIdx = result.mirrorIndex
                    activeResolvedType = result.stream.streamType
                    lastResolvedStream = result.stream
                    if (result.mirrorIndex != startIndex) {
                        toastMessage = "Đã tự chuyển sang nguồn ${result.mirrorIndex + 1}/${mirrors.size} (${result.stream.mirror.sourceLabel})"
                    }
                    onPlayResolved(result.stream)
                }
                is MirrorRaceResult.AllFailed -> {
                    onStopPlayback()
                    isBuffering = false
                    errorText = "Kênh ${channel.name} tạm gián đoạn (${result.lastReason}). Bấm ▲/▼ đổi kênh hoặc OK thử lại."
                    epgVisible = true
                }
            }
        }
    }

    fun selectAndPlay(channel: LiveChannel) {
        digitBuffer = ""
        val prevId = currentChannel?.id
        if (prevId != null && prevId != channel.id) {
            previousChannelId = prevId
        }
        currentChannel = channel
        val ordered = app.liveTvRepository.orderedMirrorsFor(channel)
        activeMirrors = ordered
        activeMirrorIdx = 0
        activeResolvedType = null
        lastResolvedStream = null
        lastVideoSize = VideoSize.UNKNOWN
        channelBypassGl = false
        refreshLiveUpscale(mode = upscaleMode, size = VideoSize.UNKNOWN, ch = channel, bypass = false)
        app.storage.saveLastChannelId(channel.id)
        app.updateRemoteNowPlaying("Live TV: ${channel.name}")
        epgVisible = true
        hudInteractionTick++
        tuneFromMirrorIndex(channel, ordered, startIndex = 0)
    }

    fun switchToNextMirrorManually() {
        val ch = currentChannel ?: return
        val mirrors = activeMirrors
        if (mirrors.size <= 1) {
            toastMessage = "Kênh này chỉ có 1 nguồn · Đang tải lại..."
            tuneFromMirrorIndex(ch, mirrors, 0)
            return
        }
        val nextIdx = (activeMirrorIdx + 1) % mirrors.size
        toastMessage = "Chuyển nguồn ${nextIdx + 1}/${mirrors.size} (${mirrors[nextIdx].sourceLabel})"
        tuneFromMirrorIndex(ch, mirrors, nextIdx)
    }

    fun zapRelative(delta: Int) {
        if (visibleChannels.isEmpty()) return
        val curIdx = visibleChannels.indexOfFirst { it.id == currentChannel?.id }.takeIf { it >= 0 } ?: 0
        val nextIdx = (curIdx + delta + visibleChannels.size) % visibleChannels.size
        selectAndPlay(visibleChannels[nextIdx])
    }

    LaunchedEffect(stopSignal) {
        if (stopSignal > 0) {
            dismissLiveVoice()
            digitBuffer = ""
            consumedKeyDownCodes.clear()
            tuningJob?.cancel()
            tuningJob = null
        }
    }

    LaunchedEffect(externalChannelTick) {
        if (externalChannelTick > 0 && !externalChannelId.isNullOrBlank()) {
            app.liveTvRepository.findById(externalChannelId)?.let { ch ->
                drawerVisible = false
                selectAndPlay(ch)
            }
        }
    }

    LaunchedEffect(Unit) {
        app.liveTvRepository.loadInitialIfNeeded()
    }

    LaunchedEffect(allChannels.isNotEmpty()) {
        if (allChannels.isNotEmpty() && currentChannel == null) {
            val target = app.liveTvRepository.findById(initialChannelId)
                ?: app.liveTvRepository.defaultStartChannel()
            if (target != null) {
                val gIdx = groups.indexOfFirst { g -> g.channels.any { it.id == target.id } }
                if (gIdx >= 0) selectedGroupIndex = gIdx
                selectAndPlay(target)
            }
        }
    }

    // Listen to ExoPlayer runtime video size, first frame & playback errors (with GL surface safety net + multi-mirror failover)
    LaunchedEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    lastVideoSize = videoSize
                    onPostToVideoView {
                        refreshLiveUpscale(size = videoSize)
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                onPostToVideoView {
                    refreshLiveUpscale(size = lastVideoSize)
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                dialogueBoostController.onAudioSessionIdChanged(audioSessionId)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    isBuffering = false
                    errorText = null
                    val ch = currentChannel
                    val activeMirror = activeMirrors.getOrNull(activeMirrorIdx)
                    if (ch != null && activeMirror != null) {
                        app.liveTvRepository.markMirrorHealthy(ch.id, activeMirror.url)
                    }
                } else if (playbackState == Player.STATE_BUFFERING) {
                    isBuffering = true
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val ch = currentChannel ?: return
                val replayTarget = lastResolvedStream
                if (!channelBypassGl &&
                    upscaleMode != VideoUpscaleMode.OFF &&
                    replayTarget != null &&
                    (error.errorCode in 4001..4005 || error.errorCode in 6000..6008)
                ) {
                    channelBypassGl = true
                    refreshLiveUpscale(bypass = true)
                    onPlayResolved(replayTarget)
                    return
                }
                val failedMirror = activeMirrors.getOrNull(activeMirrorIdx)
                if (failedMirror != null) {
                    app.liveTvRepository.markMirrorFailed(ch.id, failedMirror.url)
                }
                val nextIdx = activeMirrorIdx + 1
                if (nextIdx < activeMirrors.size) {
                    toastMessage = "Nguồn ${activeMirrorIdx + 1} gián đoạn · Tự chuyển nguồn ${nextIdx + 1}/${activeMirrors.size}"
                    tuneFromMirrorIndex(ch, activeMirrors, nextIdx)
                } else {
                    isBuffering = false
                    errorText = "Không phát được ${ch.name} (${error.errorCodeName}). Bấm ▲/▼ đổi kênh hoặc OK thử lại."
                    epgVisible = true
                }
            }
        }
        player.addListener(listener)
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            player.removeListener(listener)
        }
    }

    // 8-second continuous buffering stall watchdog: auto-hop to next mirror if a Live TV CDN freezes mid-stream
    LaunchedEffect(isBuffering, activeMirrorIdx, currentChannel?.id, errorText) {
        val ch = currentChannel
        if (isBuffering && ch != null && errorText == null && activeMirrors.size > 1) {
            delay(8_000L)
            if (isBuffering && tuningJob?.isActive != true && errorText == null) {
                val stalledMirror = activeMirrors.getOrNull(activeMirrorIdx)
                if (stalledMirror != null) {
                    app.liveTvRepository.markMirrorFailed(ch.id, stalledMirror.url)
                }
                val nextIdx = (activeMirrorIdx + 1) % activeMirrors.size
                toastMessage = "Nguồn ${activeMirrorIdx + 1} nghẽn sóng · Tự chuyển nguồn ${nextIdx + 1}/${activeMirrors.size} (${activeMirrors[nextIdx].sourceLabel})"
                tuneFromMirrorIndex(ch, activeMirrors, nextIdx)
            }
        }
    }

    // Live LAN/HTTPS Phone Remote D-Pad & Channel keys while watching TV
    LaunchedEffect(Unit) {
        app.incomingRemoteKeys.collect { key ->
            when (key) {
                "HOME" -> onExitToHome()
                "BACK" -> {
                    when {
                        drawerVisible && quickOptionsVisible -> quickOptionsVisible = false
                        drawerVisible -> drawerVisible = false
                        else -> onExitToHome()
                    }
                }
                "CH_UP" -> {
                    if (!drawerVisible) zapRelative(1)
                }
                "CH_DOWN" -> {
                    if (!drawerVisible) zapRelative(-1)
                }
                "UP" -> {
                    if (!drawerVisible) zapRelative(-1)
                }
                "DOWN" -> {
                    if (!drawerVisible) zapRelative(1)
                }
                "OK", "MENU", "LEFT" -> {
                    drawerVisible = !drawerVisible
                    epgVisible = true
                    hudInteractionTick++
                }
                "RIGHT" -> {
                    if (!drawerVisible) switchToNextMirrorManually()
                }
                "PLAY_PAUSE" -> {
                    if (player.isPlaying) player.pause() else player.play()
                    epgVisible = true
                    hudInteractionTick++
                }
            }
        }
    }

    // Live LAN Voice commands while watching TV
    LaunchedEffect(Unit) {
        app.incomingVoiceCommands.collect { transcript ->
            val intent = VietnameseIntentParser.parse(
                rawTranscript = transcript,
                channels = allChannels,
                installedApps = emptyList()
            )
            when (intent) {
                is VoiceIntent.OpenChannel -> {
                    toastMessage = "Giọng nói: Mở ${intent.channel.name}"
                    drawerVisible = false
                    selectAndPlay(intent.channel)
                }
                is VoiceIntent.OpenChannelNumber -> {
                    RemoteNumberKeypad.resolveChannelNumber(intent.number, visibleChannels)?.let { ch ->
                        toastMessage = "Giọng nói: Kênh ${ch.number} · ${ch.name}"
                        drawerVisible = false
                        selectAndPlay(ch)
                    }
                }
                VoiceIntent.OpenXsmbLottery -> {
                    liveContext.startActivity(MainActivity.createOpenXsmbIntent(liveContext))
                    onExitToHome()
                }
                VoiceIntent.OpenWeather -> {
                    liveContext.startActivity(MainActivity.createOpenWeatherIntent(liveContext))
                    onExitToHome()
                }
                VoiceIntent.OpenFamilyGlance -> {
                    liveContext.startActivity(MainActivity.createOpenFamilyDailyIntent(liveContext))
                    onExitToHome()
                }
                is VoiceIntent.ChannelStep -> zapRelative(intent.delta)
                is VoiceIntent.VolumeStep -> onVolumeStep(intent.delta)
                VoiceIntent.GoHome -> onExitToHome()
                else -> {
                    val lower = transcript.lowercase()
                    when {
                        lower.contains("tắt nâng nét") || lower.contains("tat nang net") ->
                            applyLiveUpscaleSelection(VideoUpscaleMode.OFF, "Giọng nói")
                        lower.contains("thể thao") && (lower.contains("nét") || lower.contains("2k")) ->
                            applyLiveUpscaleSelection(VideoUpscaleMode.SPORT_2K, "Giọng nói")
                        lower.contains("2k") || lower.contains("siêu nét") || lower.contains("sieu net") ->
                            applyLiveUpscaleSelection(VideoUpscaleMode.QHD_2K, "Giọng nói")
                        lower.contains("1080") || lower.contains("nâng nét") || lower.contains("nang net") ->
                            applyLiveUpscaleSelection(VideoUpscaleMode.FHD_1080P, "Giọng nói")
                    }
                }
            }
        }
    }

    LaunchedEffect(hudInteractionTick, drawerVisible, errorText) {
        if (epgVisible && !drawerVisible && errorText == null) {
            delay(4_500L)
            epgVisible = false
        }
    }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2_800L)
            toastMessage = null
        }
    }

    val latestVisibleChannels by rememberUpdatedState(visibleChannels)

    fun executeLiveVoiceIntent(intent: VoiceIntent, rawTranscript: String = "") {
        if (liveVoiceExecutionHandled) return
        liveVoiceExecutionHandled = true
        dismissLiveVoice()
        when (intent) {
            is VoiceIntent.OpenChannel -> {
                toastMessage = "Giọng nói: Mở ${intent.channel.name}"
                drawerVisible = false
                selectAndPlay(intent.channel)
            }
            is VoiceIntent.OpenChannelNumber -> {
                val match = RemoteNumberKeypad.resolveChannelNumber(intent.number, latestVisibleChannels)
                if (match != null) {
                    toastMessage = "Giọng nói: Kênh ${match.number} · ${match.name}"
                    drawerVisible = false
                    selectAndPlay(match)
                } else {
                    toastMessage = "Không có kênh số ${intent.number}"
                }
            }
            is VoiceIntent.ChannelStep -> zapRelative(intent.delta)
            is VoiceIntent.VolumeStep -> onVolumeStep(intent.delta)
            VoiceIntent.GoHome -> onExitToHome()
            VoiceIntent.OpenXsmbLottery -> {
                onStopPlayback()
                liveContext.startActivity(MainActivity.createOpenXsmbIntent(liveContext))
                onExitToHome()
            }
            VoiceIntent.OpenWeather -> {
                onStopPlayback()
                liveContext.startActivity(MainActivity.createOpenWeatherIntent(liveContext))
                onExitToHome()
            }
            VoiceIntent.OpenFamilyGlance -> {
                onStopPlayback()
                liveContext.startActivity(MainActivity.createOpenFamilyDailyIntent(liveContext))
                onExitToHome()
            }
            is VoiceIntent.LaunchApp -> {
                onStopPlayback()
                runCatching {
                    val launchIntent = liveContext.packageManager.getLeanbackLaunchIntentForPackage(intent.packageName)
                        ?: liveContext.packageManager.getLaunchIntentForPackage(intent.packageName)
                    if (launchIntent != null) liveContext.startActivity(launchIntent)
                }
                onExitToHome()
            }
            else -> {
                val lower = rawTranscript.lowercase()
                when {
                    lower.contains("tắt nâng nét") || lower.contains("tat nang net") ->
                        applyLiveUpscaleSelection(VideoUpscaleMode.OFF, "Giọng nói")
                    lower.contains("thể thao") && (lower.contains("nét") || lower.contains("2k")) ->
                        applyLiveUpscaleSelection(VideoUpscaleMode.SPORT_2K, "Giọng nói")
                    lower.contains("2k") || lower.contains("siêu nét") || lower.contains("sieu net") ->
                        applyLiveUpscaleSelection(VideoUpscaleMode.QHD_2K, "Giọng nói")
                    lower.contains("1080") || lower.contains("nâng nét") || lower.contains("nang net") ->
                        applyLiveUpscaleSelection(VideoUpscaleMode.FHD_1080P, "Giọng nói")
                    else -> {
                        toastMessage = "Chưa hỗ trợ lệnh “$rawTranscript” khi đang xem TV"
                    }
                }
            }
        }
    }

    fun handleLiveVoiceTranscript(transcript: String, sessionSeq: Int) {
        if (sessionSeq != liveVoiceSessionSeq || !liveVoiceState.visible) return
        val parsed = VietnameseIntentParser.parse(
            rawTranscript = transcript,
            channels = latestAllChannels,
            installedApps = emptyList()
        )
        val (badge, title) = when (parsed) {
            is VoiceIntent.OpenChannel -> "TRUYỀN HÌNH" to "Mở kênh ${parsed.channel.name}"
            is VoiceIntent.OpenChannelNumber -> "TRUYỀN HÌNH" to "Mở kênh số ${parsed.number}"
            VoiceIntent.OpenXsmbLottery -> "XỔ SỐ MIỀN BẮC" to "Mở Kết quả Xổ Số Miền Bắc"
            VoiceIntent.OpenWeather -> "THỜI TIẾT" to "Mở Dự báo Thời tiết 5 ngày"
            VoiceIntent.OpenFamilyGlance -> "TIỆN ÍCH GIA ĐÌNH" to "Mở Lịch Âm · Giá Vàng · Xăng Dầu"
            is VoiceIntent.ChannelStep -> "ĐIỀU KHIỂN" to if (parsed.delta > 0) "Chuyển kênh tiếp theo" else "Quay lại kênh trước"
            is VoiceIntent.VolumeStep -> "ÂM LƯỢNG" to when {
                parsed.delta > 0 -> "Tăng âm lượng"
                parsed.delta < 0 -> "Giảm âm lượng"
                else -> "Tắt / Bật tiếng"
            }
            VoiceIntent.GoHome -> "TRANG CHỦ" to "Về màn hình chính BMK TV"
            is VoiceIntent.LaunchApp -> "ỨNG DỤNG" to "Mở ${parsed.label}"
            else -> "GIỌNG NÓI" to transcript
        }
        liveVoiceState = liveVoiceState.copy(
            visible = true,
            isListening = false,
            finalText = transcript,
            errorText = null,
            matchedIntent = parsed,
            matchedBadge = badge,
            matchedTitle = title,
            matchedSubtitle = "Tự thực thi ngay (hoặc bấm OK)"
        )
        liveVoiceAutoJob?.cancel()
        liveVoiceAutoJob = scope.launch {
            delay(550L)
            if (sessionSeq == liveVoiceSessionSeq) {
                executeLiveVoiceIntent(parsed, transcript)
            }
        }
    }

    var activeRecognizerSeq by remember { mutableIntStateOf(0) }
    val liveVoiceRecognizer = remember(liveContext) {
        TvVoiceRecognizer(
            context = liveContext,
            onReady = {
                if (activeRecognizerSeq == liveVoiceSessionSeq && liveVoiceState.visible) {
                    liveVoiceState = liveVoiceState.copy(
                        isListening = true,
                        errorText = null,
                        statusHint = "Nói “Bật VTV3”, “Xổ số miền Bắc”, “Kênh tiếp”…"
                    )
                }
            },
            onRmsChanged = { lvl ->
                if (activeRecognizerSeq == liveVoiceSessionSeq && liveVoiceState.visible) {
                    liveVoiceRms = lvl
                }
            },
            onPartial = { p ->
                if (activeRecognizerSeq == liveVoiceSessionSeq && liveVoiceState.visible) {
                    liveVoiceState = liveVoiceState.copy(partialText = p)
                }
            },
            onResult = { txt -> handleLiveVoiceTranscript(txt, activeRecognizerSeq) },
            onError = { err ->
                if (activeRecognizerSeq == liveVoiceSessionSeq && liveVoiceState.visible) {
                    liveVoiceRms = 0f
                    runCatching { player.volume = savedVolumeBeforeVoice }
                    liveVoiceState = liveVoiceState.copy(
                        isListening = false,
                        errorText = err,
                        audioLevel = 0f
                    )
                }
            }
        ).also { liveVoiceRecognizerRef = it }
    }

    DisposableEffect(liveVoiceRecognizer) {
        onDispose {
            liveVoiceSessionSeq++
            liveVoiceAutoJob?.cancel()
            liveVoiceRecognizer.stopListening()
            runCatching { player.volume = savedVolumeBeforeVoice }
        }
    }

    fun openLiveVoiceOverlay() {
        digitBuffer = ""
        drawerVisible = false
        liveVoiceAutoJob?.cancel()
        liveVoiceExecutionHandled = false
        val hasAudioPerm = ContextCompat.checkSelfPermission(
            liveContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!liveVoiceState.visible) {
            savedVolumeBeforeVoice = runCatching { player.volume }.getOrDefault(1f)
        }
        val nextSeq = liveVoiceSessionSeq + 1
        liveVoiceSessionSeq = nextSeq
        activeRecognizerSeq = nextSeq
        if (!hasAudioPerm) {
            liveVoiceState = VoiceUiState(
                visible = true,
                isListening = false,
                errorText = "Chưa cấp quyền Micro (RECORD_AUDIO). Hãy cấp quyền trên màn hình chính hoặc dùng Mic điện thoại qua mã QR!",
                lanBridgeUrl = preferredRemoteUrl
            )
            return
        }
        runCatching { player.volume = 0f }
        liveVoiceState = VoiceUiState(
            visible = true,
            isListening = true,
            lanBridgeUrl = preferredRemoteUrl
        )
        liveVoiceRecognizer.startListening()
    }

    fun recallPreviousChannel() {
        digitBuffer = ""
        val prev = previousChannelId?.let { pid -> latestVisibleChannels.firstOrNull { it.id == pid } }
        if (prev != null) {
            drawerVisible = false
            selectAndPlay(prev)
        } else {
            toastMessage = "Chưa có kênh vừa xem trước đó"
        }
    }

    fun commitLiveDigitBuffer(raw: String) {
        if (raw.isEmpty()) return
        digitBuffer = ""
        if (raw == "0") {
            recallPreviousChannel()
            return
        }
        val channelsNow = latestVisibleChannels
        if (channelsNow.isEmpty()) {
            toastMessage = "Đang tải danh sách kênh..."
            return
        }
        val num = raw.toIntOrNull()
        if (num != null && num > 0) {
            val match = RemoteNumberKeypad.resolveChannelNumber(num, channelsNow)
            if (match != null) {
                drawerVisible = false
                selectAndPlay(match)
            } else {
                toastMessage = "Không có kênh số $num"
            }
        }
    }

    LaunchedEffect(digitBuffer) {
        if (digitBuffer.isNotEmpty()) {
            val snapshot = digitBuffer
            delay(RemoteNumberKeypad.commitDelayMs(snapshot))
            if (digitBuffer == snapshot) {
                commitLiveDigitBuffer(snapshot)
            }
        }
    }

    LaunchedEffect(currentChannel?.id) {
        currentChannel?.let { ch ->
            app.updateRemoteNowPlaying("TV: ${ch.name}")
        }
        dialogueBoostController.setBoostMode(dialogueBoostMode, player.audioSessionId)
    }

    // Non-UI countdown check: zero Compose recompositions while watching fullscreen TV!
    LaunchedEffect(sleepSnapshot.option, sleepSnapshot.deadlineEpochMs) {
        if (!sleepSnapshot.isActive) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            if (epgVisible || (drawerVisible && quickOptionsVisible)) {
                hudClockTick = now
            }
            if (SleepTimerCoordinator.consumeIfCountdownExpired(now)) {
                onStopPlayback()
                onExitToHome()
                break
            }
            delay(5_000L)
        }
    }

    // Only tick clock/EPG state when HUD or Drawer is actually visible on screen
    LaunchedEffect(epgVisible, drawerVisible) {
        if (!epgVisible && !drawerVisible) return@LaunchedEffect
        hudClockTick = System.currentTimeMillis()
        while (true) {
            delay(30_000L)
            hudClockTick = System.currentTimeMillis()
        }
    }

    val safeGroupIndex = selectedGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))

    LaunchedEffect(groups.size) {
        if (groups.isNotEmpty() && selectedGroupIndex != safeGroupIndex) {
            selectedGroupIndex = safeGroupIndex
        }
    }

    LaunchedEffect(drawerVisible) {
        if (!drawerVisible) {
            quickOptionsVisible = false
            focusedDrawerChannel = null
            return@LaunchedEffect
        }
        val playingId = currentChannel?.id
        if (playingId != null) {
            val primaryMatch = groups.indexOfFirst { g ->
                g.id != "rail_favorites" && g.channels.any { it.id == playingId }
            }
            val matchIdx = if (primaryMatch >= 0) {
                primaryMatch
            } else {
                groups.indexOfFirst { g -> g.channels.any { it.id == playingId } }
            }
            if (matchIdx >= 0) selectedGroupIndex = matchIdx
        }
        delay(75L)
        val resolvedIdx = selectedGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
        val curChannels = groups.getOrNull(resolvedIdx)?.channels.orEmpty()
        val activeIdx = curChannels.indexOfFirst { it.id == currentChannel?.id }.coerceAtLeast(0)
        runCatching { channelListState.scrollToItem((activeIdx - 2).coerceAtLeast(0)) }
        delay(35L)
        if (curChannels.isNotEmpty()) {
            runCatching { drawerFocusRequester.requestFocus() }
        } else {
            runCatching { drawerGroupFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(quickOptionsVisible) {
        if (drawerVisible && quickOptionsVisible) {
            delay(35L)
            runCatching { firstQuickChipFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(safeGroupIndex) {
        focusedDrawerChannel = null
        if (drawerVisible) {
            val curChannels = groups.getOrNull(safeGroupIndex)?.channels.orEmpty()
            val activeIdx = curChannels.indexOfFirst { it.id == currentChannel?.id }.coerceAtLeast(0)
            runCatching { channelListState.scrollToItem((activeIdx - 2).coerceAtLeast(0)) }
        }
    }

    fun toggleChannelFavoriteWithToast(target: LiveChannel?) {
        target?.let { ch ->
            val added = app.storage.toggleFavoriteChannel(ch.id)
            toastMessage = if (added) {
                "Đã thêm ${ch.name} vào Yêu thích ★"
            } else {
                "Đã bỏ ${ch.name} khỏi Yêu thích"
            }
        }
    }

    LaunchedEffect(drawerVisible, currentChannel, visibleChannels, activeMirrors, activeMirrorIdx, digitBuffer, previousChannelId, liveVoiceState.visible) {
        onRegisterKeyHandler { event ->
            val code = event.keyCode
            if (event.action == KeyEvent.ACTION_UP) {
                return@onRegisterKeyHandler consumedKeyDownCodes.remove(code)
            }
            if (event.action != KeyEvent.ACTION_DOWN) return@onRegisterKeyHandler false
            if (event.repeatCount > 0 && code in consumedKeyDownCodes) {
                return@onRegisterKeyHandler true
            }

            if (code == KeyEvent.KEYCODE_SEARCH ||
                code == KeyEvent.KEYCODE_VOICE_ASSIST ||
                code == KeyEvent.KEYCODE_ASSIST
            ) {
                if (event.repeatCount == 0) {
                    openLiveVoiceOverlay()
                }
                consumedKeyDownCodes.add(code)
                return@onRegisterKeyHandler true
            }

            if (liveVoiceState.visible) {
                if (RemoteNumberKeypad.isCancelKey(code)) {
                    if (event.repeatCount == 0) dismissLiveVoice()
                    consumedKeyDownCodes.add(code)
                    return@onRegisterKeyHandler true
                }
                if (RemoteNumberKeypad.isCommitKey(code)) {
                    if (event.repeatCount == 0) {
                        val matched = liveVoiceState.matchedIntent
                        if (matched != null) {
                            executeLiveVoiceIntent(matched, liveVoiceState.finalText)
                        } else if (!liveVoiceState.isListening) {
                            openLiveVoiceOverlay()
                        }
                    }
                    consumedKeyDownCodes.add(code)
                    return@onRegisterKeyHandler true
                }
                // Consume all stray D-pad / number keys while Voice overlay is active!
                consumedKeyDownCodes.add(code)
                return@onRegisterKeyHandler true
            }

            val digit = RemoteNumberKeypad.extractDigit(code)
            if (digit != null) {
                if (event.repeatCount == 0) {
                    digitBuffer = RemoteNumberKeypad.appendDigit(digitBuffer, digit)
                }
                consumedKeyDownCodes.add(code)
                return@onRegisterKeyHandler true
            }

            if (digitBuffer.isNotEmpty()) {
                if (RemoteNumberKeypad.isCommitKey(code)) {
                    if (event.repeatCount == 0) {
                        commitLiveDigitBuffer(digitBuffer)
                    }
                    consumedKeyDownCodes.add(code)
                    return@onRegisterKeyHandler true
                }
                if (RemoteNumberKeypad.isCancelKey(code)) {
                    if (event.repeatCount == 0) {
                        digitBuffer = ""
                    }
                    consumedKeyDownCodes.add(code)
                    return@onRegisterKeyHandler true
                }
            }

            if (RemoteNumberKeypad.isLastChannelKey(code)) {
                if (event.repeatCount == 0) {
                    recallPreviousChannel()
                }
                consumedKeyDownCodes.add(code)
                return@onRegisterKeyHandler true
            }

            when (code) {
                KeyEvent.KEYCODE_BACK -> {
                    when {
                        drawerVisible && quickOptionsVisible -> {
                            quickOptionsVisible = false
                            scope.launch {
                                delay(30L)
                                runCatching { quickBtnFocusRequester.requestFocus() }
                            }
                            true
                        }
                        drawerVisible -> {
                            drawerVisible = false
                            true
                        }
                        else -> {
                            onExitToHome()
                            true
                        }
                    }
                }
                KeyEvent.KEYCODE_CHANNEL_UP -> {
                    zapRelative(+1); true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    zapRelative(-1); true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (!drawerVisible) { zapRelative(-1); true } else false
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!drawerVisible) { zapRelative(+1); true } else false
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!drawerVisible) {
                        drawerVisible = true
                        epgVisible = true
                        true
                    } else false
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!drawerVisible) {
                        // Quick manual mirror switch when watching TV!
                        switchToNextMirrorManually()
                        epgVisible = true
                        hudInteractionTick++
                        true
                    } else false
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (!drawerVisible) {
                        if (errorText != null && currentChannel != null) {
                            selectAndPlay(currentChannel!!)
                        } else {
                            drawerVisible = true
                            epgVisible = true
                        }
                        true
                    } else false
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BOOKMARK -> {
                    val targetCh = if (drawerVisible) (focusedDrawerChannel ?: currentChannel) else currentChannel
                    toggleChannelFavoriteWithToast(targetCh)
                    true
                }
                KeyEvent.KEYCODE_INFO -> {
                    val modeLabel = onCycleAspect()
                    aspectShortLabel = modeLabel
                    toastMessage = "Khung hình: $modeLabel"
                    true
                }
                KeyEvent.KEYCODE_CAPTIONS,
                KeyEvent.KEYCODE_PROG_YELLOW,
                KeyEvent.KEYCODE_PROG_BLUE -> {
                    cycleLiveUpscaleMode()
                    true
                }
                else -> false
            }
        }
    }

    val activeGroup = groups.getOrNull(selectedGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0)))
    val activeNowNext = remember(currentChannel, epgMap, hudClockTick) {
        currentChannel?.let { app.liveTvRepository.nowNextFor(it, hudClockTick) }
    }
    val clockText = remember(hudClockTick) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(hudClockTick))
    }

    if (isInPipMode) {
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isBuffering) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(22.dp))
                    .background(CinemaGlassStrong)
                    .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(22.dp))
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = bufferingStatus,
                        color = CinemaTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        if (errorText != null && !drawerVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(22.dp))
                    .background(CinemaGlassStrong)
                    .border(0.75.dp, CinemaLiveRed.copy(alpha = 0.48f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 26.dp, vertical = 18.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = CinemaLiveRed,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = errorText.orEmpty(),
                        color = CinemaTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 24.dp, end = 36.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (digitBuffer.isNotEmpty()) {
                val isZero = digitBuffer == "0"
                val preview = if (isZero) {
                    null
                } else {
                    digitBuffer.toIntOrNull()?.let { n ->
                        RemoteNumberKeypad.resolveChannelNumber(n, visibleChannels)
                    }
                }
                val prevName = previousChannelId?.let { pid -> visibleChannels.firstOrNull { it.id == pid }?.name }
                ChannelDialOsd(
                    digitBuffer = digitBuffer,
                    matchedChannel = preview,
                    isRecallZero = isZero,
                    recallLabel = if (prevName != null) "Quay lại $prevName" else "Quay lại kênh vừa xem"
                )
            }

            if (toastMessage != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(CinemaGlassStrong)
                        .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(50))
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = toastMessage.orEmpty(),
                        color = CinemaTextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Authentic tvOS 18 Floating Live Broadcast Transport Card (auto-hides when 2-col Drawer is open!)
        AnimatedVisibility(
            visible = epgVisible && !drawerVisible && currentChannel != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            val ch = currentChannel ?: return@AnimatedVisibility
            val isFav = ch.id in favoriteIds
            val mirrorCount = activeMirrors.size.coerceAtLeast(1)
            val mirrorLabel = activeMirrors.getOrNull(activeMirrorIdx)?.sourceLabel ?: "chính thức"
            val protoTag = when (activeResolvedType) {
                ResolvedStreamType.HLS -> "HLS"
                ResolvedStreamType.DASH -> if (activeMirrors.getOrNull(activeMirrorIdx)?.clearKey != null) "DRM" else "DASH"
                ResolvedStreamType.PROGRESSIVE -> "HD"
                null -> ch.qualityBadge.ifBlank { "HD" }
            }
            val primaryQualityBadge = liveQualityBadge.ifBlank { protoTag }
            val thirdBadge = sleepSnapshot.remainingBadge(hudClockTick)
                ?: dialogueBoostMode.takeIf { it != DialogueBoostMode.OFF }?.shortBadge

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BottomEpgScrim)
                    .padding(start = 44.dp, end = 44.dp, top = 28.dp, bottom = 26.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(CinemaGlassStrong)
                        .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(24.dp))
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    ChannelLogoBadge(
                        channel = ch,
                        transparentContainer = true,
                        modifier = Modifier.size(width = 64.dp, height = 44.dp)
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AppleTvFormatBadge(text = "LIVE", isLive = true)
                            Text(
                                text = "${ch.number.toString().padStart(2, '0')} · ${ch.name}",
                                color = Color.White,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.2).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            AppleTvFormatBadge(text = primaryQualityBadge)
                            if (thirdBadge != null) {
                                AppleTvFormatBadge(text = thirdBadge)
                            }
                            if (isFav) {
                                Icon(Icons.Rounded.Star, "Yêu thích", tint = CinemaGold, modifier = Modifier.size(16.dp))
                            }
                        }

                        Spacer(Modifier.height(5.dp))

                        val nowProg = activeNowNext?.now
                        val nextProg = activeNowNext?.next
                        val sourceSummary = "$protoTag · Nguồn ${activeMirrorIdx + 1}/$mirrorCount ($mirrorLabel)"
                        if (nowProg != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = nowProg.title,
                                    color = CinemaTextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Text(
                                    text = "${nowProg.formatTimeRange()}  ·  $sourceSummary",
                                    color = CinemaTextMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(7.dp))
                            val epgProgress = nowProg.progressFraction(hudClockTick).coerceIn(0.05f, 1f)
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth(0.78f)
                                    .height(3.5.dp)
                            ) {
                                val r = CornerRadius(size.height / 2f, size.height / 2f)
                                drawRoundRect(color = Color.White.copy(alpha = 0.20f), cornerRadius = r)
                                drawRoundRect(
                                    color = Color.White,
                                    size = Size(width = size.width * epgProgress, height = size.height),
                                    cornerRadius = r
                                )
                            }
                            if (nextProg != null) {
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = "Tiếp theo ${nextProg.formatStartTime()}  ·  ${nextProg.title}",
                                    color = CinemaTextSecondary.copy(alpha = 0.88f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Text(
                                text = "${ch.curatedGroup}  ·  $sourceSummary",
                                color = CinemaTextSecondary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = clockText,
                            color = Color.White.copy(alpha = 0.90f),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = "◀ Danh sách kênh  ·  ▶ Đổi nguồn  ·  ▲▼ Chuyển",
                            color = CinemaTextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // Solid-Obsidian 2-Column TV Channel Guide (9-Group Rail + EPG Channel List, 0 blur, deterministic D-pad)
        AnimatedVisibility(
            visible = drawerVisible,
            enter = fadeIn() + slideInHorizontally { -it },
            exit = fadeOut() + slideOutHorizontally { -it },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 20.dp, top = 16.dp, bottom = 16.dp)
                .width(604.dp)
                .fillMaxHeight()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xF70B0E16))
                    .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(22.dp))
                    .padding(vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Kênh Truyền hình",
                            color = CinemaTextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp
                        )
                        val activeCount = activeGroup?.channels?.size ?: 0
                        Text(
                            text = "${activeGroup?.title ?: "Tất cả"} ($activeCount kênh)  ·  Tổng ${visibleChannels.size}",
                            color = CinemaTextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val listChannelsNow = activeGroup?.channels.orEmpty()
                    val drawerBodyTarget = if (listChannelsNow.isNotEmpty()) drawerFocusRequester else drawerGroupFocusRequester
                    val quickBtnInteraction = remember { MutableInteractionSource() }
                    val quickBtnFocused by quickBtnInteraction.collectIsFocusedAsState()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .focusRequester(quickBtnFocusRequester)
                            .focusProperties {
                                down = if (quickOptionsVisible) firstQuickChipFocusRequester else drawerBodyTarget
                            }
                            .tvFocusScale(focused = quickBtnFocused, focusedScale = 1.04f)
                            .clip(RoundedCornerShape(50))
                            .background(
                                when {
                                    quickBtnFocused -> Color.White
                                    quickOptionsVisible -> CinemaGlassActive
                                    else -> CinemaGlassPill
                                }
                            )
                            .border(
                                width = 0.75.dp,
                                color = if (quickOptionsVisible && !quickBtnFocused) CinemaActiveRim else Color.Transparent,
                                shape = RoundedCornerShape(50)
                            )
                            .clickable(interactionSource = quickBtnInteraction, indication = null) {
                                quickOptionsVisible = !quickOptionsVisible
                            }
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = if (quickBtnFocused) CinemaBackground else CinemaTextPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (quickOptionsVisible) "Ẩn tùy chọn" else "Tùy chọn phát",
                            color = if (quickBtnFocused) CinemaBackground else CinemaTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Expandable 2x3 Non-Lazy Quick-Control Grid (0 horizontal offscreen drift, 6-button remote friendly!)
                AnimatedVisibility(visible = quickOptionsVisible) {
                    val sleepLabel = sleepSnapshot.remainingBadge(hudClockTick)?.let {
                        it.lowercase().replaceFirstChar(Char::uppercase)
                    } ?: "Hẹn ngủ: Tắt"
                    val aiActive = upscaleMode != VideoUpscaleMode.OFF && !channelBypassGl
                    val boostActive = dialogueBoostMode != DialogueBoostMode.OFF

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LiveQuickControlPill(
                                label = upscaleMode.pillLabel,
                                active = aiActive,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(firstQuickChipFocusRequester)
                                    .focusProperties { up = quickBtnFocusRequester },
                                onClick = { cycleLiveUpscaleMode() }
                            )
                            LiveQuickControlPill(
                                label = aspectShortLabel,
                                active = false,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusProperties { up = quickBtnFocusRequester },
                                onClick = {
                                    val label = onCycleAspect()
                                    aspectShortLabel = label
                                    epgVisible = true
                                    hudInteractionTick++
                                    toastMessage = "Khung hình: $label"
                                }
                            )
                            LiveQuickControlPill(
                                label = dialogueBoostMode.pillLabel,
                                active = boostActive,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusProperties { up = quickBtnFocusRequester },
                                onClick = {
                                    val next = dialogueBoostMode.next()
                                    dialogueBoostMode = next
                                    dialogueBoostController.setBoostMode(next, player.audioSessionId)
                                    app.storage.updateSettings { it.copy(defaultDialogueBoostMode = next) }
                                    epgVisible = true
                                    hudInteractionTick++
                                    toastMessage = "Âm thoại DSP: ${next.label}"
                                }
                            )
                        }
                        val row2DownTarget = if ((activeGroup?.channels?.isNotEmpty()) == true) {
                            drawerFocusRequester
                        } else {
                            drawerGroupFocusRequester
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LiveQuickControlPill(
                                label = sleepLabel,
                                active = sleepSnapshot.isActive,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusProperties { down = row2DownTarget },
                                onClick = {
                                    val next = sleepSnapshot.option.next(includeEndOfEpisode = false)
                                    SleepTimerCoordinator.select(next)
                                    hudClockTick = System.currentTimeMillis()
                                    epgVisible = true
                                    hudInteractionTick++
                                    toastMessage = if (next == SleepTimerOption.OFF) {
                                        "Đã tắt Hẹn giờ ngủ"
                                    } else {
                                        "Hẹn giờ ngủ: ${next.label}"
                                    }
                                }
                            )
                            LiveQuickControlPill(
                                label = "Nguồn ${activeMirrorIdx + 1}/${activeMirrors.size.coerceAtLeast(1)}",
                                active = activeMirrors.size > 1,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusProperties { down = row2DownTarget },
                                onClick = {
                                    switchToNextMirrorManually()
                                    epgVisible = true
                                    hudInteractionTick++
                                }
                            )
                            LiveQuickControlPill(
                                label = "PiP · Thu nhỏ",
                                active = false,
                                modifier = Modifier
                                    .weight(1f)
                                    .focusProperties { down = row2DownTarget },
                                onClick = {
                                    if (!onEnterPip()) {
                                        toastMessage = "Thiết bị này không bật chế độ PiP trên ROM TV"
                                    }
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(CinemaBorderSubtle)
                )

                val listChannels = activeGroup?.channels.orEmpty()
                val topDrawerTarget = if (quickOptionsVisible) firstQuickChipFocusRequester else quickBtnFocusRequester

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                ) {
                    // Left Column: Fixed Non-Lazy 176dp 9-Group Rail (always composed -> zero unattached FocusRequester!)
                    Column(
                        modifier = Modifier
                            .width(176.dp)
                            .fillMaxHeight()
                            .padding(start = 10.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        groups.forEachIndexed { idx, group ->
                            val interaction = remember { MutableInteractionSource() }
                            val focused by interaction.collectIsFocusedAsState()
                            val selected = idx == safeGroupIndex

                            LaunchedEffect(focused, idx, safeGroupIndex) {
                                if (focused && idx != safeGroupIndex) {
                                    delay(150L)
                                    selectedGroupIndex = idx
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(35.dp)
                                    .then(if (selected) Modifier.focusRequester(drawerGroupFocusRequester) else Modifier)
                                    .focusProperties {
                                        if (idx == 0) {
                                            up = topDrawerTarget
                                        }
                                        if (listChannels.isNotEmpty()) {
                                            right = drawerFocusRequester
                                        }
                                    }
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        when {
                                            focused -> Color.White
                                            selected -> CinemaGlassActive
                                            else -> Color.Transparent
                                        }
                                    )
                                    .border(
                                        width = if (selected && !focused) 1.dp else 0.dp,
                                        color = if (selected && !focused) CinemaActiveRim else Color.Transparent,
                                        shape = RoundedCornerShape(9.dp)
                                    )
                                    .clickable(interactionSource = interaction, indication = null) {
                                        selectedGroupIndex = idx
                                        scope.launch {
                                            delay(40L)
                                            runCatching { drawerFocusRequester.requestFocus() }
                                        }
                                    }
                                    .padding(horizontal = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = group.title,
                                    color = when {
                                        focused -> CinemaBackground
                                        selected -> Color.White
                                        else -> CinemaTextSecondary
                                    },
                                    fontSize = 13.5.sp,
                                    fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = group.channels.size.toString(),
                                    color = when {
                                        focused -> CinemaBackground.copy(alpha = 0.72f)
                                        selected -> Color.White.copy(alpha = 0.85f)
                                        else -> CinemaTextMuted
                                    },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(CinemaBorderSubtle)
                    )

                    // Right Column: Single-column EPG Channel List (focusGroup container -> always attached!)
                    LazyColumn(
                        state = channelListState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .focusRequester(drawerFocusRequester)
                            .focusGroup(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(listChannels, key = { _, item -> item.id }) { chIdx, ch ->
                            val interaction = remember { MutableInteractionSource() }
                            val focused by interaction.collectIsFocusedAsState()
                            val isPlaying = ch.id == currentChannel?.id
                            val isFav = ch.id in favoriteIds
                            val nowProg = remember(ch.tvgId, epgMap, hudClockTick) {
                                app.liveTvRepository.nowNextFor(ch, hudClockTick).now
                            }

                            LaunchedEffect(focused, ch.id) {
                                if (focused) {
                                    focusedDrawerChannel = ch
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusProperties {
                                        if (chIdx == 0) {
                                            up = topDrawerTarget
                                        }
                                        if (groups.isNotEmpty()) {
                                            left = drawerGroupFocusRequester
                                        }
                                    }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        when {
                                            focused -> Color.White
                                            isPlaying -> CinemaGlassActive
                                            else -> Color.Transparent
                                        }
                                    )
                                    .tvClickableWithMenu(
                                        interactionSource = interaction,
                                        onClick = {
                                            selectAndPlay(ch)
                                            drawerVisible = false
                                        },
                                        onMenuOrLongClick = {
                                            toggleChannelFavoriteWithToast(ch)
                                        }
                                    )
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    Text(
                                        text = ch.number.toString().padStart(2, '0'),
                                        color = if (focused) CinemaBackground.copy(alpha = 0.68f) else CinemaTextMuted,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.width(24.dp)
                                    )

                                    ChannelLogoBadge(
                                        channel = ch,
                                        transparentContainer = true,
                                        modifier = Modifier.size(width = 42.dp, height = 28.dp)
                                    )

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ch.name,
                                            color = if (focused) CinemaBackground else CinemaTextPrimary,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = nowProg?.title ?: ch.curatedGroup,
                                            color = if (focused) CinemaBackground.copy(alpha = 0.72f) else CinemaTextSecondary,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (isFav) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = null,
                                            tint = if (focused) Color(0xFFB45309) else CinemaGold,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    } else if (isPlaying) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Đang phát",
                                            tint = if (focused) CinemaBackground else Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                if (nowProg != null) {
                                    Spacer(Modifier.height(5.dp))
                                    val frac = nowProg.progressFraction(hudClockTick).coerceIn(0.05f, 1f)
                                    val trackCol = if (focused) CinemaBackground.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.14f)
                                    val barCol = if (focused) CinemaBackground else Color.White.copy(alpha = 0.72f)
                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(2.dp)
                                    ) {
                                        drawRect(color = trackCol)
                                        drawRect(color = barCol, size = Size(width = size.width * frac, height = size.height))
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "◀ Đổi nhóm  ·  OK Xem kênh  ·  Giữ OK / MENU Yêu thích  ·  BACK Đóng",
                        color = CinemaTextMuted,
                        fontSize = 12.sp
                    )
                    val targetStarred = (focusedDrawerChannel ?: currentChannel)?.id in favoriteIds
                    Icon(
                        imageVector = if (targetStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        tint = if (targetStarred) CinemaGold else CinemaTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        VoiceCommandOverlay(
            state = liveVoiceState,
            audioLevelProvider = { liveVoiceRms },
            onRetryListen = { openLiveVoiceOverlay() },
            onExecuteMatchedNow = {
                liveVoiceState.matchedIntent?.let { executeLiveVoiceIntent(it, liveVoiceState.finalText) }
            },
            onDismiss = { dismissLiveVoice() }
        )
    }
}

@Composable
private fun LiveQuickControlPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(34.dp)
            .tvFocusScale(focused = focused, focusedScale = 1.03f)
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    focused -> Color.White
                    active -> CinemaGlassActive
                    else -> CinemaGlassPill
                }
            )
            .border(
                width = 0.75.dp,
                color = if (active && !focused) Color.White.copy(alpha = 0.28f) else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp)
    ) {
        Text(
            text = label,
            color = when {
                focused -> CinemaBackground
                active -> CinemaTextPrimary
                else -> CinemaTextSecondary
            },
            fontSize = 12.sp,
            fontWeight = if (focused || active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
