package com.bmkf.tv.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.util.TypedValue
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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.bmkf.tv.data.livetv.ClearKeyDashManifestParser
import com.bmkf.tv.data.livetv.ClearKeyDrmHelper
import com.bmkf.tv.data.source.SportMatchMerger
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.data.model.AiDubbingDuckLevel
import com.bmkf.tv.data.model.AiDubbingMode
import com.bmkf.tv.data.model.DialogueBoostMode
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.PlayerLaunchPayload
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.StreamSource
import com.bmkf.tv.data.model.VideoScaleMode
import com.bmkf.tv.data.model.VideoUpscaleMode
import com.bmkf.tv.data.model.WatchHistoryEntry
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.network.StreamSpeedTester
import com.bmkf.tv.data.subtitle.ActiveAiCaption
import com.bmkf.tv.data.subtitle.AiDubbingController
import com.bmkf.tv.data.subtitle.AiDubbingStatus
import com.bmkf.tv.data.subtitle.AiSubDisplayMode
import com.bmkf.tv.data.subtitle.AiSubtitleController
import com.bmkf.tv.data.subtitle.AiSubtitleEngine
import com.bmkf.tv.data.subtitle.AiSubtitleStatus
import com.bmkf.tv.data.subtitle.SubtitleDiscoveryOutcome
import com.bmkf.tv.ui.components.AppleTvFormatBadge
import com.bmkf.tv.ui.components.prettifyCardTitle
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
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TvosPlayerSheet {
    NONE,
    EPISODES,
    COMPANION_AUDIO,
    SUBTITLES,
    STREAMS,
    OPTIONS
}

private data class AudioTrackOption(
    val id: String,
    val label: String,
    val group: TrackGroup,
    val trackIndex: Int,
    val selected: Boolean
)

private data class EmbeddedTextTrackOption(
    val id: String,
    val label: String,
    val group: TrackGroup,
    val trackIndex: Int,
    val selected: Boolean
)

private val PLAYER_SUBTITLE_SCALES = listOf(
    0.85f to "Nhỏ (85%)",
    1.0f to "Chuẩn (100%)",
    1.25f to "Lớn (125%)",
    1.5f to "Rất lớn (150%)"
)

private fun extractEmbeddedTextTrackOptions(tracks: Tracks): List<EmbeddedTextTrackOption> {
    val result = mutableListOf<EmbeddedTextTrackOption>()
    tracks.groups.forEachIndexed { gIdx, group ->
        if (group.type != C.TRACK_TYPE_TEXT) return@forEachIndexed
        for (tIdx in 0 until group.length) {
            if (!group.isTrackSupported(tIdx)) continue
            val fmt = group.getTrackFormat(tIdx)
            val langRaw = fmt.language.orEmpty().trim().lowercase()
            val langName = when {
                langRaw.startsWith("vi") -> "Tiếng Việt (Nhúng)"
                langRaw.startsWith("en") -> "English (Nhúng)"
                langRaw.startsWith("zh") -> "Chinese (Nhúng)"
                langRaw.startsWith("ko") -> "Korean (Nhúng)"
                langRaw.startsWith("ja") -> "Japanese (Nhúng)"
                !fmt.label.isNullOrBlank() -> "${fmt.label!!.trim()} (Nhúng)"
                langRaw.isNotBlank() -> "${langRaw.uppercase()} (Nhúng)"
                else -> "Phụ đề nhúng #${result.size + 1}"
            }
            result += EmbeddedTextTrackOption(
                id = "txt_${gIdx}_$tIdx",
                label = langName,
                group = group.mediaTrackGroup,
                trackIndex = tIdx,
                selected = group.isTrackSelected(tIdx)
            )
        }
    }
    return result
}

private fun extractAudioTrackOptions(tracks: Tracks): List<AudioTrackOption> {
    val result = mutableListOf<AudioTrackOption>()
    tracks.groups.forEachIndexed { gIdx, group ->
        if (group.type != C.TRACK_TYPE_AUDIO) return@forEachIndexed
        for (tIdx in 0 until group.length) {
            if (!group.isTrackSupported(tIdx)) continue
            val fmt = group.getTrackFormat(tIdx)
            val langRaw = fmt.language.orEmpty().trim().lowercase()
            val langName = when {
                langRaw.startsWith("vi") -> "Tiếng Việt"
                langRaw.startsWith("en") -> "English"
                langRaw.startsWith("hi") -> "Hindi"
                langRaw.startsWith("ja") -> "Japanese"
                langRaw.startsWith("ko") -> "Korean"
                langRaw.startsWith("zh") -> "Chinese"
                langRaw.startsWith("es") -> "Español"
                langRaw.startsWith("fr") -> "Français"
                !fmt.label.isNullOrBlank() -> fmt.label!!.trim()
                langRaw.isNotBlank() -> langRaw.uppercase()
                else -> "Kênh âm thanh #${result.size + 1}"
            }
            val codecTag = when {
                fmt.sampleMimeType?.contains("eac3", true) == true -> "DDP"
                fmt.sampleMimeType?.contains("ac3", true) == true -> "AC3"
                fmt.sampleMimeType?.contains("dts", true) == true -> "DTS"
                fmt.sampleMimeType?.contains("aac", true) == true -> "AAC"
                fmt.sampleMimeType?.contains("opus", true) == true -> "Opus"
                else -> ""
            }
            val chTag = when {
                fmt.channelCount >= 8 -> "7.1"
                fmt.channelCount == 6 -> "5.1"
                fmt.channelCount == 2 -> "2.0"
                else -> ""
            }
            val meta = listOf(codecTag, chTag).filter { it.isNotBlank() }.joinToString(" ")
            val fullLabel = if (meta.isNotBlank()) "$langName • $meta" else langName
            result += AudioTrackOption(
                id = "${gIdx}_$tIdx",
                label = fullLabel,
                group = group.mediaTrackGroup,
                trackIndex = tIdx,
                selected = group.isTrackSelected(tIdx)
            )
        }
    }
    return result
}

private val PureWhite = androidx.compose.ui.graphics.Color.White
private val PureTransparent = androidx.compose.ui.graphics.Color.Transparent

private val TopCornerVignette = Brush.verticalGradient(
    listOf(
        CinemaBackground.copy(alpha = 0.52f),
        PureTransparent
    )
)
private val BottomHudScrim = Brush.verticalGradient(
    listOf(
        PureTransparent,
        CinemaBackground.copy(alpha = 0.62f),
        CinemaBackground.copy(alpha = 0.94f)
    )
)
private val SheetCardShape = RoundedCornerShape(14.dp)
private val PillControlShape = RoundedCornerShape(50)
private val ProgressBarShape = RoundedCornerShape(50)

private fun cleanPlayerServerName(raw: String): String {
    val trimmed = raw.trim()
    val srcMatch = Regex("""^(KKPhim|VSMOV|NguonC|CoBePhim|KhoPhim)\s*(?:HLS)?\s*[•\-:]\s*(.+)$""", RegexOption.IGNORE_CASE)
        .find(trimmed)
    val prefixTag = srcMatch?.groupValues?.getOrNull(1)?.let { tag ->
        when (tag.lowercase()) {
            "kkphim" -> "KKPhim"
            "vsmov" -> "VSMov"
            "cobephim" -> "CoBePhim"
            "khophim" -> "KhoPhim"
            "nguonc" -> "NguonC"
            else -> tag
        }
    }
    var s = srcMatch?.groupValues?.getOrNull(2)?.trim() ?: trimmed
    s = s.replace(Regex("""#\s*(?:Hà\s*Nội|Đà\s*Nẵng|Sài\s*Gòn|TP\.?\s*HCM|VIP)\s*""", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("""\s*\((?:KK|VS|NC|OP|CB|KP|SB|Vietsub\s*KK)\)\s*""", RegexOption.IGNORE_CASE), " ")
    s = s.replace(Regex("""[()]"""), " ")
    s = s.replace(Regex("""ShowBox\s+4K""", RegexOption.IGNORE_CASE), "Quốc tế 4K")
    s = s.replace(Regex("""ShowBox\s+1080P""", RegexOption.IGNORE_CASE), "Quốc tế 1080p")
    s = s.replace("1080P", "1080p")
    s = s.replace(Regex("""\s+"""), " ").trim(' ', '•', '-')
    val cleanCore = s.ifBlank { "Vietsub" }
    return if (prefixTag != null && !cleanCore.contains(prefixTag, ignoreCase = true)) {
        "$cleanCore · $prefixTag"
    } else {
        cleanCore
    }
}

/**
 * Fullscreen TV player hosting native Media3 PlayerView (SurfaceView) directly inside a native FrameLayout
 * behind a transparent ComposeView HUD.
 *
 * Includes:
 * - Native SurfaceView layout outside Compose AndroidView (eliminates Android 9 Realtek squishing bugs)
 * - VideoAspectController auto-fit for 16:9 TV screens
 * - VideoColorGuard protection against Dolby Vision Profile 5 purple/green tint on non-DV TVs
 *   plus 1-click Hardware (HW) / Software Color-Fix (SW) decoder toggle!
 */
@OptIn(UnstableApi::class)
class TvPlayerActivity : AppCompatActivity() {

    private var keyHandler: ((KeyEvent) -> Boolean)? = null
    private var progressSaver: (() -> Unit)? = null
    private lateinit var playerView: PlayerView
    private var glSuperResView: GlSuperResSurfaceView? = null
    private var activeGlSurface: Surface? = null
    private var activeGlBoundPlayer: ExoPlayer? = null
    private var glHardwareUnsupported: Boolean = false
    private var hostGpuTier: GpuPerformanceTier = GpuPerformanceTier.MODERN_GLES3
    private var activeUpscaleMode: VideoUpscaleMode = VideoUpscaleMode.OFF
    private var activeContentType: UpscaleContentType = UpscaleContentType.VOD_CINEMA
    private var activeVideoSize: VideoSize = VideoSize.UNKNOWN
    private var activeFallbackQuality: String = ""
    private var currentPlayer: ExoPlayer? = null
    private var retiredPlayer: ExoPlayer? = null
    private var deviceSupportsDv: Boolean = false
    @Volatile
    private var isActivityForeground: Boolean = false
    private val stopSignal = mutableIntStateOf(0)
    private val isInPipMode = mutableStateOf(false)
    private val dialogueBoostController = DialogueBoostController()
    private var companionAudioController: CompanionAudioController? = null
    private var matchClockOcrSyncController: MatchClockOcrSyncController? = null
    private val companionToastMessage = mutableStateOf<String?>(null)
    private val companionToastSeq = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val rawPayload = intent.getStringExtra(EXTRA_PAYLOAD)
        val payload = rawPayload?.let {
            runCatching { HttpClient.json.decodeFromString<PlayerLaunchPayload>(it) }.getOrNull()
        }
        if (payload == null) {
            finish()
            return
        }

        val app = application as BmkfTvApp
        val settings = app.storage.settings.value
        dialogueBoostController.setBoostMode(settings.defaultDialogueBoostMode, C.AUDIO_SESSION_ID_UNSET)
        deviceSupportsDv = VideoColorGuard.deviceSupportsDolbyVision(this)
        hostGpuTier = VideoSuperResolutionMath.detectDeviceGpuTier(this)
        activeUpscaleMode = settings.defaultUpscaleMode
        activeFallbackQuality = payload.movie.quality

        val isLiveSport = payload.movie.source == SourceId.SPORT_TV
        activeContentType = if (isLiveSport) UpscaleContentType.LIVE_SPORT else UpscaleContentType.VOD_CINEMA
        val initialPlayer = createExoPlayer(
            preferSoftwareVideo = false,
            blockDolbyVision = settings.safeColorMode && !deviceSupportsDv,
            isLiveSport = isLiveSport
        )
        currentPlayer = initialPlayer

        val companionCtrl = CompanionAudioController(
            appContext = applicationContext,
            dialogueBoostController = dialogueBoostController,
            onToast = { msg ->
                companionToastMessage.value = msg
                companionToastSeq.intValue++
            }
        )
        val initSrvName = payload.servers.getOrNull(payload.initialServerIndex)?.serverName.orEmpty()
        val initEpId = payload.servers.getOrNull(payload.initialServerIndex)
            ?.episodes?.getOrNull(payload.initialEpisodeIndex)?.k20VideoId.orEmpty()
            .ifBlank { payload.movie.id }
        companionCtrl.attachMainPlayer(
            player = initialPlayer,
            videoBroadcasterKey = SportMatchMerger.providerShortKeyForId(initEpId),
            videoBroadcasterLabel = cleanPlayerServerName(initSrvName).ifBlank {
                SportMatchMerger.providerDisplayNameForId(initEpId)
            }
        )
        companionAudioController = companionCtrl

        val ocrSyncCtrl = MatchClockOcrSyncController(
            companionAudioController = companionCtrl,
            surfaceViewProvider = {
                val gl = glSuperResView
                if (gl != null && gl.visibility == View.VISIBLE && gl.holder.surface.isValid) {
                    gl
                } else {
                    playerView.videoSurfaceView as? SurfaceView
                }
            },
            onToast = { msg ->
                companionToastMessage.value = msg
                companionToastSeq.intValue++
            }
        )
        matchClockOcrSyncController = ocrSyncCtrl

        // Layer 0: Native Media3 PlayerView (MATCH_PARENT, hardware SurfaceView + GPU Super-Resolution overlay)
        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
            useController = false
            keepScreenOn = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
            subtitleView?.apply {
                setStyle(
                    CaptionStyleCompat(
                        Color.WHITE,
                        0x80000000.toInt(),
                        Color.TRANSPARENT,
                        CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                        Color.BLACK,
                        null
                    )
                )
                setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * settings.subtitleTextScale)
                visibility = View.GONE
            }
            player = initialPlayer
        }

        if (hostGpuTier == GpuPerformanceTier.MODERN_GLES3) {
            val superResView = GlSuperResSurfaceView(
                context = this,
                onSurfaceReady = {
                    currentPlayer?.let { p ->
                        syncVideoUpscaleOutput(p, activeUpscaleMode, activeVideoSize, activeFallbackQuality)
                    }
                },
                onGlFallbackRequired = {
                    glHardwareUnsupported = true
                    currentPlayer?.let { p ->
                        syncVideoUpscaleOutput(p, activeUpscaleMode, activeVideoSize, activeFallbackQuality)
                    }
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
        syncVideoUpscaleOutput(initialPlayer, activeUpscaleMode, activeVideoSize, activeFallbackQuality)

        // Layer 1: Transparent ComposeView strictly for HUD & TV Remote drawers
        val hudComposeView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                BmkfTvTheme {
                    TvPlayerHudOverlay(
                        payload = payload,
                        app = app,
                        initialPlayer = initialPlayer,
                        playerView = playerView,
                        deviceSupportsDv = deviceSupportsDv,
                        stopSignal = stopSignal.intValue,
                        isInPipMode = isInPipMode.value,
                        dialogueBoostController = dialogueBoostController,
                        companionAudioController = companionCtrl,
                        matchClockOcrSyncController = ocrSyncCtrl,
                        companionToastMessage = companionToastMessage.value,
                        companionToastSeq = companionToastSeq.intValue,
                        onEnterPip = ::enterTvPictureInPicture,
                        isInForeground = { isActivityForeground },
                        onRebuildPlayer = { preferSw ->
                            val newPlayer = createExoPlayer(
                                preferSoftwareVideo = preferSw,
                                blockDolbyVision = settings.safeColorMode && !deviceSupportsDv,
                                isLiveSport = isLiveSport
                            )
                            val old = currentPlayer
                            old?.playWhenReady = false
                            old?.stop()
                            activeGlSurface?.let { s -> runCatching { old?.clearVideoSurface(s) } }
                            activeGlBoundPlayer = null
                            playerView.player = newPlayer
                            currentPlayer = newPlayer
                            companionAudioController?.attachMainPlayer(
                                player = newPlayer,
                                videoBroadcasterKey = SportMatchMerger.providerShortKeyForId(payload.movie.id),
                                videoBroadcasterLabel = cleanPlayerServerName(initSrvName)
                            )
                            syncVideoUpscaleOutput(newPlayer, activeUpscaleMode, activeVideoSize, activeFallbackQuality)
                            retiredPlayer?.release()
                            retiredPlayer = old
                            newPlayer
                        },
                        onReleaseRetiredPlayer = { bound ->
                            if (bound !== currentPlayer) {
                                runCatching { bound.release() }
                                if (retiredPlayer === bound) retiredPlayer = null
                            }
                        },
                        onApplyAspect = ::applyAspectToPlayerView,
                        onApplyUpscale = { player, mode, vSize ->
                            syncVideoUpscaleOutput(player, mode, vSize, activeFallbackQuality)
                        },
                        onRegisterKeyHandler = { keyHandler = it },
                        onRegisterProgressSaver = { progressSaver = it },
                        onOpenWebFallback = { url, referer, title ->
                            startActivity(WebViewPlayerActivity.createIntent(this@TvPlayerActivity, url, referer, title))
                            finish()
                        },
                        onExit = { finish() }
                    )
                }
            }
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(playerView)
            addView(hudComposeView)
        }
        setContentView(root)
    }

    private fun createExoPlayer(
        preferSoftwareVideo: Boolean,
        blockDolbyVision: Boolean,
        isLiveSport: Boolean = false
    ): ExoPlayer {
        // Netflix-grade quick startup & seek recovery while preserving smooth 2GB-RAM buffer stability
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (isLiveSport) 10_000 else 10_000,
                if (isLiveSport) 30_000 else 35_000,
                if (isLiveSport) 2_000 else 1_000,
                if (isLiveSport) 3_500 else 2_000
            )
            .setTargetBufferBytes(28 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        val codecSelector = VideoColorGuard.createCodecSelector(
            preferSoftwareVideo = preferSoftwareVideo,
            deviceSupportsDv = !blockDolbyVision
        )

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(codecSelector)

        val trackSelector = VideoSuperResolutionPlayerHelper.createSmoothAdaptiveTrackSelector(this)
        val bandwidthMeter = VideoSuperResolutionPlayerHelper.createHighClarityBandwidthMeter(this)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val builder = ExoPlayer.Builder(this, renderersFactory)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)

        if (isLiveSport) {
            // Gentle live speed clamping preserves user-tuned Split-Audio video delay instead of racing to live edge
            builder.setLivePlaybackSpeedControl(
                DefaultLivePlaybackSpeedControl.Builder()
                    .setFallbackMinPlaybackSpeed(0.985f)
                    .setFallbackMaxPlaybackSpeed(1.015f)
                    .build()
            )
        }

        return builder.build().apply {
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            playWhenReady = true
        }
    }

    private fun applyAspectToPlayerView(mode: VideoScaleMode, videoSize: VideoSize): ResolvedAspectConfig {
        val metrics = resources.displayMetrics
        val screenW = playerView.width.takeIf { it > 0 } ?: metrics.widthPixels
        val screenH = playerView.height.takeIf { it > 0 } ?: metrics.heightPixels

        val resolved = VideoAspectController.resolve(mode, videoSize, screenW, screenH)
        playerView.resizeMode = resolved.resizeMode

        val contentFrame = playerView.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
        if (contentFrame != null) {
            contentFrame.resizeMode = resolved.resizeMode
            val targetAspect = resolved.aspectRatioOverride ?: computeNaturalAspectRatio(videoSize)
            if (targetAspect != null && targetAspect > 0f) {
                contentFrame.setAspectRatio(targetAspect)
            }
            contentFrame.requestLayout()
        }

        playerView.videoSurfaceView?.requestLayout()
        glSuperResView?.requestLayout()
        playerView.requestLayout()
        return resolved
    }

    private fun syncVideoUpscaleOutput(
        player: ExoPlayer,
        mode: VideoUpscaleMode,
        videoSize: VideoSize,
        fallbackQualityHint: String
    ): SuperResParams {
        activeUpscaleMode = mode
        if (videoSize.width > 0 && videoSize.height > 0) {
            activeVideoSize = videoSize
        }
        val metrics = resources.displayMetrics
        val panelW = playerView.width.takeIf { it > 0 } ?: metrics.widthPixels
        val panelH = playerView.height.takeIf { it > 0 } ?: metrics.heightPixels
        val glView = glSuperResView
        val effectiveTier = if (glHardwareUnsupported) {
            GpuPerformanceTier.LEGACY_ES2_UTGARD
        } else {
            glView?.detectedGpuTier ?: hostGpuTier
        }

        val params = VideoSuperResolutionMath.computeParams(
            mode = mode,
            sourceWidth = activeVideoSize.width,
            sourceHeight = activeVideoSize.height,
            displayWidth = panelW,
            displayHeight = panelH,
            fallbackQualityHint = fallbackQualityHint,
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

    private fun computeNaturalAspectRatio(videoSize: VideoSize): Float? {
        if (videoSize.width <= 0 || videoSize.height <= 0) return null
        val sar = videoSize.pixelWidthHeightRatio.takeIf { it.isFinite() && it in 0.5f..2.5f } ?: 1f
        return (videoSize.width.toFloat() * sar) / videoSize.height.toFloat()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (keyHandler?.invoke(event) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        isActivityForeground = true
    }

    override fun onResume() {
        super.onResume()
        if (glSuperResView?.visibility == View.VISIBLE) {
            runCatching { glSuperResView?.onResume() }
        }
        companionAudioController?.onActivityResume()
        hideSystemBars()
    }

    override fun onStop() {
        isActivityForeground = false
        stopSignal.intValue++
        runCatching { progressSaver?.invoke() }
        matchClockOcrSyncController?.cancelScanIfActive()
        companionAudioController?.onActivityStop(isInPipMode.value)
        currentPlayer?.playWhenReady = false
        currentPlayer?.pause()
        if (glSuperResView?.visibility == View.VISIBLE) {
            runCatching { glSuperResView?.onPause() }
        }
        super.onStop()
    }

    private fun enterTvPictureInPicture(): Boolean {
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
        // Release OCR scanner & companion audio BEFORE primary player so codecs & AudioFocus unwind cleanly
        matchClockOcrSyncController?.release()
        matchClockOcrSyncController = null
        companionAudioController?.release()
        companionAudioController = null
        dialogueBoostController.release()
        progressSaver = null
        keyHandler = null
        activeGlSurface?.let { surf -> runCatching { currentPlayer?.clearVideoSurface(surf) } }
        activeGlSurface = null
        activeGlBoundPlayer = null
        glSuperResView?.releaseVideoSurface()
        glSuperResView = null
        playerView.player = null
        retiredPlayer?.release()
        retiredPlayer = null
        currentPlayer?.release()
        currentPlayer = null
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    companion object {
        private const val EXTRA_PAYLOAD = "extra_player_payload"

        fun createIntent(context: Context, payload: PlayerLaunchPayload): Intent {
            return Intent(context, TvPlayerActivity::class.java).apply {
                putExtra(EXTRA_PAYLOAD, HttpClient.json.encodeToString(payload))
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun TvPlayerHudOverlay(
    payload: PlayerLaunchPayload,
    app: BmkfTvApp,
    initialPlayer: ExoPlayer,
    playerView: PlayerView,
    deviceSupportsDv: Boolean,
    stopSignal: Int,
    isInPipMode: Boolean,
    dialogueBoostController: DialogueBoostController,
    companionAudioController: CompanionAudioController,
    matchClockOcrSyncController: MatchClockOcrSyncController,
    companionToastMessage: String?,
    companionToastSeq: Int,
    onEnterPip: () -> Boolean,
    isInForeground: () -> Boolean,
    onRebuildPlayer: (preferSoftwareVideo: Boolean) -> ExoPlayer,
    onReleaseRetiredPlayer: (ExoPlayer) -> Unit,
    onApplyAspect: (VideoScaleMode, VideoSize) -> ResolvedAspectConfig,
    onApplyUpscale: (ExoPlayer, VideoUpscaleMode, VideoSize) -> SuperResParams,
    onRegisterKeyHandler: ((KeyEvent) -> Boolean) -> Unit,
    onRegisterProgressSaver: (() -> Unit) -> Unit,
    onOpenWebFallback: (url: String, referer: String, title: String) -> Unit,
    onExit: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings = remember { app.storage.settings.value }
    val isLiveSport = payload.movie.source == SourceId.SPORT_TV
    var exoPlayer by remember { mutableStateOf(initialPlayer) }
    var preferSoftwareDecoder by remember { mutableStateOf(false) }

    var serverIndex by remember {
        mutableIntStateOf(payload.initialServerIndex.coerceIn(0, (payload.servers.size - 1).coerceAtLeast(0)))
    }
    var episodeIndex by remember { mutableIntStateOf(payload.initialEpisodeIndex.coerceAtLeast(0)) }

    val currentServer = payload.servers.getOrNull(serverIndex)
    val episodes = currentServer?.episodes.orEmpty()
    val currentEpisode: EpisodeItem? = episodes.getOrNull(episodeIndex) ?: episodes.firstOrNull()

    var streams by remember { mutableStateOf<List<StreamSource>>(emptyList()) }
    var activeStreamIndex by remember { mutableIntStateOf(0) }
    var laggedStreamIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var failedServerIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var rebufferTimestamps by remember { mutableStateOf<List<Long>>(emptyList()) }
    var isBenchmarking by remember { mutableStateOf(false) }
    var benchmarkJob by remember { mutableStateOf<Job?>(null) }
    var isResolving by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }

    var showControls by remember { mutableStateOf(true) }
    var showQuickScrubBar by remember { mutableStateOf(false) }
    var quickScrubTick by remember { mutableLongStateOf(0L) }
    var lastInteractionTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var activeSheet by remember { mutableStateOf(TvosPlayerSheet.NONE) }
    var lastNonNoneSheet by remember { mutableStateOf(TvosPlayerSheet.EPISODES) }
    var toastBadgeText by remember { mutableStateOf<String?>(null) }
    var clockText by remember { mutableStateOf("") }

    var subtitlesEnabled by remember { mutableStateOf(settings.subtitleEnabled) }
    var selectedSubtitleIdx by remember { mutableIntStateOf(0) }
    var selectedEmbeddedTextId by remember { mutableStateOf<String?>(null) }
    var useDirectExternalSubtitleOverlay by remember { mutableStateOf(false) }
    var subtitleOffsetMs by remember { mutableLongStateOf(0L) }
    var subtitleScale by remember { mutableFloatStateOf(settings.subtitleTextScale) }
    var aiDisplayMode by remember { mutableStateOf<AiSubDisplayMode?>(null) }
    var lastAutoSubSetupKey by remember { mutableStateOf("") }
    val aiController = remember { AiSubtitleController(app.cacheDir, scope) }
    val aiStatus by aiController.status.collectAsState()
    val dubbingController = remember { AiDubbingController(app, app.cacheDir, scope) }
    var aiDubbingMode by remember {
        mutableStateOf(if (!isLiveSport) settings.defaultAiDubbingMode else AiDubbingMode.OFF)
    }
    var aiDubbingDuckLevel by remember { mutableStateOf(settings.aiDubbingDuckLevel) }
    var aiDubbingManuallyChosen by remember { mutableStateOf(false) }
    var dubCueJob by remember { mutableStateOf<Job?>(null) }
    val dubStatus by dubbingController.status.collectAsState()
    val latestExoPlayer by rememberUpdatedState(exoPlayer)
    var audioTracks by remember { mutableStateOf<List<AudioTrackOption>>(emptyList()) }
    var embeddedTextTracks by remember { mutableStateOf<List<EmbeddedTextTrackOption>>(emptyList()) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var dialogueBoostMode by remember { mutableStateOf(settings.defaultDialogueBoostMode) }
    val sleepSnapshot by SleepTimerCoordinator.state.collectAsState()
    var sleepTickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val companionState by companionAudioController.state.collectAsState()
    val ocrSyncState by matchClockOcrSyncController.state.collectAsState()
    var crossAudioCatalog by remember { mutableStateOf(CrossBroadcasterAudioCatalog()) }
    var companionReloadSeq by remember { mutableIntStateOf(0) }
    var isSearchingSiblingAudio by remember { mutableStateOf(false) }
    var showCompanionSyncCapsule by remember { mutableStateOf(false) }
    var companionSyncCapsuleTick by remember { mutableLongStateOf(0L) }
    var lastSyncKeyMs by remember { mutableLongStateOf(0L) }
    var lastSyncKeyDir by remember { mutableIntStateOf(0) }
    var syncTapStreak by remember { mutableIntStateOf(0) }

    val currentVideoBroadcasterKey = remember(currentEpisode?.k20VideoId, currentEpisode?.id, payload.movie.id) {
        val rawId = currentEpisode?.k20VideoId.orEmpty().ifBlank { currentEpisode?.id.orEmpty() }.ifBlank { payload.movie.id }
        SportMatchMerger.providerShortKeyForId(rawId)
    }
    val currentVideoBroadcasterLabel = remember(currentServer?.serverName, currentEpisode?.k20VideoId, payload.movie.id) {
        val rawId = currentEpisode?.k20VideoId.orEmpty().ifBlank { currentEpisode?.id.orEmpty() }.ifBlank { payload.movie.id }
        val compact = SportMatchMerger.providerCompactName(SportMatchMerger.providerShortKeyForId(rawId))
        if (compact != "Live") compact
        else cleanPlayerServerName(currentServer?.serverName.orEmpty()).ifBlank { "Tiếng gốc" }
    }

    LaunchedEffect(companionToastSeq) {
        if (companionToastSeq > 0 && !companionToastMessage.isNullOrBlank()) {
            toastBadgeText = companionToastMessage
        }
    }

    LaunchedEffect(exoPlayer, currentVideoBroadcasterKey, currentVideoBroadcasterLabel) {
        companionAudioController.attachMainPlayer(
            player = exoPlayer,
            videoBroadcasterKey = currentVideoBroadcasterKey,
            videoBroadcasterLabel = currentVideoBroadcasterLabel
        )
        // If user switched video server onto the exact same broadcaster that companion audio is already playing,
        // avoid downloading the same broadcaster twice and seamlessly return to original audio!
        val activeOpt = companionAudioController.state.value.activeOption
        if (activeOpt != null &&
            activeOpt.directStream == null &&
            activeOpt.broadcasterKey != "other" &&
            activeOpt.broadcasterKey == currentVideoBroadcasterKey
        ) {
            companionAudioController.stopAndRestoreOriginal(
                toastMessage = "Hình & Tiếng cùng đài $currentVideoBroadcasterLabel — dùng tiếng gốc"
            )
        }
    }

    LaunchedEffect(isLiveSport, payload.movie.id, episodeIndex, currentVideoBroadcasterKey, companionReloadSeq) {
        if (!isLiveSport) return@LaunchedEffect
        isSearchingSiblingAudio = true
        crossAudioCatalog = app.repository.fetchCrossBroadcasterAudioCatalog(
            movie = payload.movie,
            existingServers = payload.servers,
            currentVideoBroadcasterKey = currentVideoBroadcasterKey
        )
        isSearchingSiblingAudio = false
    }

    LaunchedEffect(showCompanionSyncCapsule, companionSyncCapsuleTick, showControls, activeSheet) {
        if (showCompanionSyncCapsule && !showControls && activeSheet == TvosPlayerSheet.NONE) {
            delay(3_200L)
            showCompanionSyncCapsule = false
        }
    }

    val companionAudioOptions = remember(
        isLiveSport,
        payload.servers,
        crossAudioCatalog,
        serverIndex,
        episodeIndex,
        streams,
        activeStreamIndex,
        currentVideoBroadcasterKey,
        currentVideoBroadcasterLabel
    ) {
        if (!isLiveSport) return@remember emptyList<CompanionAudioOption>()
        buildList {
            add(
                CompanionAudioOption(
                    id = "orig_audio",
                    broadcasterKey = currentVideoBroadcasterKey,
                    broadcasterLabel = currentVideoBroadcasterLabel,
                    blvLabel = "Tiếng gốc",
                    displayTitle = "Tiếng gốc ($currentVideoBroadcasterLabel)",
                    subtitle = "Nghe âm thanh nguyên bản của luồng hình đang xem",
                    isOriginal = true
                )
            )
            val seenExactKeys = hashSetOf<String>()
            val seenEpisodeIds = hashSetOf<String>()

            // 1. Sibling broadcaster servers already merged in payload.servers (exact same match!)
            payload.servers.forEachIndexed { idx, srv ->
                if (idx == serverIndex) return@forEachIndexed
                val ep = srv.episodes.getOrNull(episodeIndex) ?: srv.episodes.firstOrNull() ?: return@forEachIndexed
                val rawId = ep.k20VideoId.ifBlank { ep.id }
                val bKey = SportMatchMerger.providerShortKeyForId(rawId)
                // Do not offer SportXZ audio when user is already watching SportXZ video
                if (bKey == currentVideoBroadcasterKey) return@forEachIndexed
                val bName = cleanPlayerServerName(srv.serverName).ifBlank {
                    SportMatchMerger.providerDisplayNameForId(rawId)
                }
                val dedupeKey = if (bKey != "other") bKey else bName.lowercase(Locale.US)
                if (seenExactKeys.add(dedupeKey)) {
                    seenEpisodeIds.add(rawId)
                    add(
                        CompanionAudioOption(
                            id = "srv_${idx}_${ep.id}",
                            broadcasterKey = bKey,
                            broadcasterLabel = SportMatchMerger.providerCompactName(bKey).takeIf { it != "Live" } ?: bName,
                            blvLabel = bName,
                            displayTitle = "★ Tiếng $bName",
                            subtitle = "Trùng trận · Giữ hình $currentVideoBroadcasterLabel · ghép tiếng BLV từ $bName",
                            episodeItem = ep,
                            sourceServerIndex = idx,
                            isExactMatch = true,
                            isLive = true
                        )
                    )
                }
            }

            // 2. Fuzzy auto-matched same-match Vietnamese BLV broadcasters (Gà Vàng, Xôi Lạc, Xôi Chè, Sút Bóng, Cola TV)
            crossAudioCatalog.exactMatches.forEach { opt ->
                val epId = opt.episodeItem?.k20VideoId.orEmpty()
                if (opt.broadcasterKey != currentVideoBroadcasterKey &&
                    seenExactKeys.add(opt.broadcasterKey) &&
                    (epId.isEmpty() || seenEpisodeIds.add(epId))
                ) {
                    add(opt)
                }
            }

            // 3. Full live & today's football directory across Gà Vàng, Xôi Lạc, Xôi Chè, Sút Bóng, Cola TV
            //    (Essential when watching SportXZ 24/7 channels like Sky Sports / TNT / beIN / La Liga TV or unmatched events!)
            crossAudioCatalog.liveDirectory.forEach { opt ->
                val epId = opt.episodeItem?.k20VideoId.orEmpty()
                if (opt.broadcasterKey != currentVideoBroadcasterKey &&
                    (epId.isEmpty() || seenEpisodeIds.add(epId))
                ) {
                    add(opt)
                }
            }

            // 4. Same-broadcaster alternate BLV rooms ONLY for Vietnamese BLV broadcasters (never pollute SportXZ!)
            if (currentVideoBroadcasterKey != "sx") {
                val seenUrls = hashSetOf<String>()
                streams.getOrNull(activeStreamIndex)?.url?.let { seenUrls.add(it) }
                streams.forEachIndexed { idx, st ->
                    if (idx == activeStreamIndex || st.isWebViewFallback || st.url.isBlank()) return@forEachIndexed
                    if (!seenUrls.add(st.url)) return@forEachIndexed
                    add(
                        CompanionAudioOption(
                            id = "alt_stream_${idx}_${st.url.hashCode()}",
                            broadcasterKey = currentVideoBroadcasterKey,
                            broadcasterLabel = "$currentVideoBroadcasterLabel · ${st.name.take(22)}",
                            blvLabel = st.name,
                            displayTitle = "BLV khác cùng đài ($currentVideoBroadcasterLabel): ${st.name}",
                            subtitle = "Giữ luồng hình hiện tại · đổi sang phòng BLV khác cùng đài",
                            directStream = st
                        )
                    )
                }
            }
        }
    }
    var scaleMode by remember { mutableStateOf(settings.defaultScaleMode) }
    var upscaleMode by remember { mutableStateOf(settings.defaultUpscaleMode) }
    var lastVideoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var aspectStatusBadge by remember { mutableStateOf(settings.defaultScaleMode.label) }
    val upscaleContentType = if (isLiveSport) UpscaleContentType.LIVE_SPORT else UpscaleContentType.VOD_CINEMA
    var superResBadge by remember {
        mutableStateOf(
            VideoSuperResolutionMath.computeParams(
                mode = settings.defaultUpscaleMode,
                sourceWidth = 0,
                sourceHeight = 0,
                displayWidth = 1920,
                displayHeight = 1080,
                fallbackQualityHint = payload.movie.quality,
                contentType = upscaleContentType
            ).hudResolutionBadge
        )
    }

    var nextEpisodeCountdown by remember { mutableIntStateOf(-1) }
    val resumeGuard = remember {
        val initialPos = if (!isLiveSport && payload.resumePositionMs > 0L) {
            payload.resumePositionMs
        } else if (!isLiveSport) {
            val saved = app.storage.getWatchProgress(payload.movie.uniqueKey)
            val initEp = payload.servers.getOrNull(payload.initialServerIndex)
                ?.episodes?.getOrNull(payload.initialEpisodeIndex)
            if (saved != null && initEp != null && saved.findMatchingEpisodeIndex(listOf(initEp)) == 0) {
                saved.positionMs
            } else {
                0L
            }
        } else {
            0L
        }
        PlayerResumeGuard(initialPos)
    }

    val seekAccelerator = remember { SeekAccelerator() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val upNextPlayFocusRequester = remember { FocusRequester() }

    LaunchedEffect(activeSheet) {
        if (activeSheet != TvosPlayerSheet.NONE) {
            lastNonNoneSheet = activeSheet
            showQuickScrubBar = false
        }
    }

    LaunchedEffect(showControls) {
        if (showControls) {
            showQuickScrubBar = false
            seekAccelerator.reset()
            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
            while (showControls) {
                clockText = fmt.format(Date())
                delay(15_000L)
            }
        }
    }

    LaunchedEffect(showQuickScrubBar, quickScrubTick, showControls, activeSheet) {
        if (showQuickScrubBar && !showControls && activeSheet == TvosPlayerSheet.NONE) {
            delay(2_600L)
            showQuickScrubBar = false
            seekAccelerator.reset()
        }
    }

    fun isLiveBroadcast(p: ExoPlayer = exoPlayer): Boolean =
        isLiveSport && (p.isCurrentMediaItemLive || p.isCurrentMediaItemDynamic || p.duration <= 0L)

    fun persistProgress(playerSnapshot: ExoPlayer = exoPlayer) {
        val ep = currentEpisode ?: return
        val dur = playerSnapshot.duration.coerceAtLeast(0L)
        // Ephemeral live sports channels (including rolling HLS DVR playlists) should not pollute "Tiếp tục xem"
        if (isLiveBroadcast(playerSnapshot)) return
        val pos = resumeGuard.safePositionToPersist(
            livePlayerPosMs = playerSnapshot.currentPosition,
            playbackState = playerSnapshot.playbackState
        )
        if (pos > 3_000L || (dur > 0L && pos > 0L)) {
            app.storage.saveWatchProgress(
                WatchHistoryEntry(
                    movie = payload.movie,
                    episodeId = ep.id,
                    episodeName = ep.name,
                    serverName = currentServer?.serverName ?: ep.serverName,
                    positionMs = pos,
                    durationMs = dur
                )
            )
        }
    }

    SideEffect {
        onRegisterProgressSaver { persistProgress(exoPlayer) }
    }

    fun applyCurrentAspect(mode: VideoScaleMode = scaleMode, size: VideoSize = lastVideoSize) {
        val resolved = onApplyAspect(mode, size)
        aspectStatusBadge = resolved.statusBadge
    }

    fun applyCurrentUpscale(
        mode: VideoUpscaleMode = upscaleMode,
        size: VideoSize = lastVideoSize,
        targetPlayer: ExoPlayer = exoPlayer
    ) {
        val params = onApplyUpscale(targetPlayer, mode, size)
        superResBadge = params.hudResolutionBadge
    }

    /**
     * Zero-reload subtitle switcher: toggles/loads external `.srt`/`.vtt` tracks in our 60fps
     * Compose overlay OR switches embedded MKV/HLS `C.TRACK_TYPE_TEXT` tracks via TrackSelector
     * WITHOUT ever calling `prepareStream` or dropping 1ms of video buffer!
     */
    fun applyZeroReloadSubtitleSelection(
        enabled: Boolean,
        externalTrackIdx: Int = selectedSubtitleIdx,
        embeddedOpt: EmbeddedTextTrackOption? = null,
        showToast: Boolean = false
    ) {
        aiDisplayMode = null
        subtitlesEnabled = enabled

        if (!enabled) {
            useDirectExternalSubtitleOverlay = false
            selectedEmbeddedTextId = null
            playerView.subtitleView?.visibility = View.GONE
            if (aiDubbingMode == AiDubbingMode.OFF) {
                aiController.reset()
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
            if (showToast) {
                toastBadgeText = if (aiDubbingMode != AiDubbingMode.OFF) {
                    "Đã ẩn chữ phụ đề · Vẫn giữ thuyết minh AI"
                } else {
                    "Đã tắt phụ đề"
                }
            }
            return
        }

        val currentSubs = streams.getOrNull(activeStreamIndex)?.subtitles.orEmpty()
        if (embeddedOpt == null && currentSubs.isNotEmpty()) {
            val safeIdx = externalTrackIdx.coerceIn(0, currentSubs.lastIndex)
            val chosen = currentSubs[safeIdx]
            selectedSubtitleIdx = safeIdx
            selectedEmbeddedTextId = null
            useDirectExternalSubtitleOverlay = true
            playerView.subtitleView?.visibility = View.GONE
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            aiController.loadDirectExternalTrack(chosen) { count ->
                if (showToast && count > 0) {
                    toastBadgeText = "Phụ đề: ${chosen.label}"
                }
            }
        } else {
            useDirectExternalSubtitleOverlay = false
            aiController.reset()
            selectedEmbeddedTextId = embeddedOpt?.id
            val builder = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            if (embeddedOpt != null) {
                builder.setOverrideForType(TrackSelectionOverride(embeddedOpt.group, embeddedOpt.trackIndex))
            }
            exoPlayer.trackSelectionParameters = builder.build()
            playerView.subtitleView?.visibility = View.VISIBLE
            if (showToast) {
                toastBadgeText = embeddedOpt?.let { "Phụ đề: ${it.label}" } ?: "Đã bật phụ đề tích hợp"
            }
        }
    }

    fun prepareStream(source: StreamSource, startPositionMs: Long, targetPlayer: ExoPlayer = exoPlayer) {
        if (source.isWebViewFallback) {
            val referer = source.headers["Referer"].orEmpty()
            val label = "${payload.movie.title} - ${currentEpisode?.name.orEmpty()}"
            onOpenWebFallback(source.url, referer, label)
            return
        }

        errorMessage = null
        isBuffering = true
        audioTracks = emptyList()
        embeddedTextTracks = emptyList()
        companionAudioController.setCurrentMainStreamSource(source)

        val mediaSource = SportMediaSourceFactory.build(
            source = source,
            isLiveSport = isLiveSport,
            liveTargetOffsetMs = 8_000L,
            liveMaxOffsetMs = 28_000L
        )
        // External subtitles are rendered via our zero-reload overlay; embedded text uses SubtitleView only when active
        val showNativeEmbeddedSubView = subtitlesEnabled && aiDisplayMode == null && source.subtitles.isEmpty()
        playerView.subtitleView?.visibility = if (showNativeEmbeddedSubView) View.VISIBLE else View.GONE

        if (!isLiveSport && startPositionMs > PlayerResumeGuard.MIN_VALID_RESUME_MS) {
            targetPlayer.setMediaSource(mediaSource, startPositionMs)
        } else {
            targetPlayer.setMediaSource(mediaSource)
        }
        targetPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
        targetPlayer.prepare()
        targetPlayer.playWhenReady = isInForeground()
        applyCurrentUpscale(upscaleMode, lastVideoSize, targetPlayer)
    }

    fun switchDecoderMode(useSoftware: Boolean) {
        val resume = resumeGuard.captureForSourceSwitch(
            livePlayerPosMs = exoPlayer.currentPosition,
            playbackState = exoPlayer.playbackState,
            isLiveStream = isLiveBroadcast()
        )
        persistProgress(exoPlayer)
        preferSoftwareDecoder = useSoftware
        val rebuilt = onRebuildPlayer(useSoftware)
        exoPlayer = rebuilt
        streams.getOrNull(activeStreamIndex)?.let { current ->
            prepareStream(current, resume, rebuilt)
        }
        toastBadgeText = if (useSoftware) {
            "Chế độ Fix màu (Giải mã SW)"
        } else {
            "Chế độ Phần cứng (HW — Nhẹ CPU)"
        }
    }

    fun trySwitchToNextEpisodeServer(reasonToast: String): Boolean {
        if (payload.servers.size <= 1) return false
        currentServer?.let { srv ->
            val degradedSrc = MovieSpeedRegistry.inferSourceFromServer(srv, payload.movie.source)
            MovieSpeedRegistry.recordPlaybackStallOrError(degradedSrc)
        }
        val nextFailed = failedServerIndices + serverIndex
        failedServerIndices = nextFailed

        val candidateServers = payload.servers.indices.filter { idx ->
            idx != serverIndex &&
                idx !in nextFailed &&
                payload.servers[idx].episodes.isNotEmpty()
        }
        if (candidateServers.isEmpty()) return false

        fun canMatchServer(srvIdx: Int): Boolean {
            val targetEps = payload.servers[srvIdx].episodes
            if ((currentEpisode?.findMatchingIndexIn(targetEps) ?: -1) >= 0) return true
            if (payload.movie.mediaType == com.bmkf.tv.data.model.MediaType.MOVIE) return targetEps.isNotEmpty()
            return (targetEps.size == 1 && episodes.size == 1) || episodeIndex in targetEps.indices
        }

        // Prefer Direct Native ExoPlayer servers over WebView-only fallback servers
        val chosenSrvIdx = candidateServers.firstOrNull { idx ->
            canMatchServer(idx) &&
                MovieSpeedRegistry.isDirectPlayableServer(payload.servers[idx], payload.movie.source)
        } ?: candidateServers.firstOrNull { idx ->
            canMatchServer(idx)
        } ?: return false

        val switchRes = resumeGuard.resolveServerSwitch(
            mediaType = payload.movie.mediaType,
            currentEpisode = currentEpisode,
            currentEpisodeIndex = episodeIndex,
            currentServerEpisodes = episodes,
            targetServerEpisodes = payload.servers[chosenSrvIdx].episodes,
            livePlayerPosMs = exoPlayer.currentPosition,
            playbackState = exoPlayer.playbackState,
            isLiveStream = isLiveBroadcast()
        )
        rebufferTimestamps = emptyList()
        episodeIndex = switchRes.targetEpisodeIndex
        serverIndex = chosenSrvIdx
        toastBadgeText = "$reasonToast → ${cleanPlayerServerName(payload.servers[chosenSrvIdx].serverName)}"
        return true
    }

    fun switchToNextHealthyServer(reasonToast: String): Boolean {
        val nextMarked = laggedStreamIndices + activeStreamIndex
        laggedStreamIndices = nextMarked
        val candidateIdx = streams.indices.firstOrNull { idx ->
            idx !in nextMarked &&
                !streams[idx].isWebViewFallback &&
                !streams[idx].name.startsWith("[Lỗi]") &&
                !streams[idx].name.startsWith("❌")
        } ?: streams.indices.firstOrNull { idx ->
            idx !in nextMarked && !streams[idx].isWebViewFallback
        }
        if (candidateIdx != null) {
            val resume = resumeGuard.captureForSourceSwitch(
                livePlayerPosMs = exoPlayer.currentPosition,
                playbackState = exoPlayer.playbackState,
                isLiveStream = isLiveBroadcast()
            )
            activeStreamIndex = candidateIdx
            rebufferTimestamps = emptyList()
            toastBadgeText = reasonToast
            prepareStream(streams[candidateIdx], resume)
            return true
        }
        return trySwitchToNextEpisodeServer(reasonToast)
    }

    fun rebenchmarkStreamsNow() {
        if (isBenchmarking || (streams.size <= 1 && payload.servers.size <= 1)) return
        benchmarkJob?.cancel()
        benchmarkJob = scope.launch {
            isBenchmarking = true
            val candidatePool = if (streams.count { !it.isWebViewFallback } > 1) {
                toastBadgeText = "Đang đo tốc độ ${streams.size} luồng..."
                streams
            } else {
                val targetServers = payload.servers.take(6)
                toastBadgeText = "Đang đo tốc độ ${targetServers.size} máy chủ..."
                val dummyDetail = MovieDetail(
                    item = payload.movie,
                    servers = payload.servers,
                    imdbId = payload.imdbId
                )
                val resolvedAcrossServers = targetServers.mapIndexed { sIdx, srv ->
                    async {
                        val ep = currentEpisode?.let { cur ->
                            val mIdx = cur.findMatchingIndexIn(srv.episodes)
                            if (mIdx >= 0) srv.episodes[mIdx]
                            else if (srv.episodes.size == 1 && episodes.size == 1) srv.episodes[0]
                            else null
                        } ?: srv.episodes.getOrNull(episodeIndex)
                        if (ep == null) return@async emptyList()
                        val srvLabel = cleanPlayerServerName(srv.serverName)
                        withTimeoutOrNull(4_500L) {
                            runCatching { app.repository.resolveStreams(ep, dummyDetail) }
                                .getOrDefault(emptyList())
                                .filter { !it.isWebViewFallback }
                                .map { st ->
                                    if (st.name.contains(srvLabel, ignoreCase = true)) st
                                    else st.copy(name = "$srvLabel • ${st.name}")
                                }
                        }.orEmpty()
                    }
                }.awaitAll().flatten().distinctBy { it.url }
                if (resolvedAcrossServers.size > 1) resolvedAcrossServers + streams.filter { it.isWebViewFallback } else streams
            }

            val ranked = runCatching { StreamSpeedTester.rankFastestStreams(candidatePool) }.getOrDefault(candidatePool)
            streams = ranked
            laggedStreamIndices = emptySet()
            rebufferTimestamps = emptyList()
            isBenchmarking = false
            if (!isInForeground()) return@launch
            val bestIdx = ranked.indexOfFirst { !it.isWebViewFallback }.takeIf { it >= 0 } ?: 0
            val resume = resumeGuard.captureForSourceSwitch(
                livePlayerPosMs = exoPlayer.currentPosition,
                playbackState = exoPlayer.playbackState,
                isLiveStream = isLiveBroadcast()
            )
            activeStreamIndex = bestIdx
            prepareStream(ranked[bestIdx], resume)
            toastBadgeText = "Đã chọn luồng nhanh nhất: ${ranked[bestIdx].qualityLabel.ifBlank { ranked[bestIdx].name.take(28) }}"
        }
    }

    LaunchedEffect(stopSignal) {
        if (stopSignal > 0) {
            benchmarkJob?.cancel()
            benchmarkJob = null
            dubCueJob?.cancel()
            dubCueJob = null
            isBenchmarking = false
            dubbingController.onSeekOrEpisodeReset {
                companionAudioController.onDubbingVolumeRequest(dubbingActive = false, requestedMainVolume = 1.0f)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            dubCueJob?.cancel()
            dubbingController.release {
                companionAudioController.onDubbingVolumeRequest(dubbingActive = false, requestedMainVolume = 1.0f)
            }
        }
    }

    LaunchedEffect(scaleMode) {
        applyCurrentAspect(scaleMode, lastVideoSize)
    }

    // Anti-lag stall watchdog: auto-switches stream OR jumps across payload.servers if stuck buffering >= 7-8s continuously
    LaunchedEffect(isBuffering, activeStreamIndex, serverIndex, isResolving, isBenchmarking, errorMessage) {
        val hasFailoverTargets = streams.size > 1 || payload.servers.size > 1
        if (settings.autoSwitchOnLag && isBuffering && !isResolving && !isBenchmarking && errorMessage == null && hasFailoverTargets) {
            val timeoutMs = if (isLiveSport) 7_000L else 8_000L
            delay(timeoutMs)
            if (isBuffering && !isResolving && !isBenchmarking) {
                switchToNextHealthyServer("Đứng hình (${timeoutMs / 1000}s)")
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val boundPlayer = exoPlayer
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    lastVideoSize = videoSize
                    playerView.post {
                        applyCurrentAspect(scaleMode, videoSize)
                        applyCurrentUpscale(upscaleMode, videoSize, boundPlayer)
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                if (lastVideoSize.width > 0 && lastVideoSize.height > 0) {
                    playerView.post {
                        applyCurrentAspect(scaleMode, lastVideoSize)
                        applyCurrentUpscale(upscaleMode, lastVideoSize, boundPlayer)
                    }
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                if (((subtitlesEnabled && aiDisplayMode != null) || aiDubbingMode != AiDubbingMode.OFF) && !aiController.hasLoadedExternalCues()) {
                    val combined = cueGroup.cues
                        .mapNotNull { it.text?.toString()?.trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString("\n")
                    aiController.onEmbeddedPlayerCue(
                        rawText = combined,
                        movieTitle = payload.movie.originTitle.ifBlank { payload.movie.title }
                    )
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                audioTracks = extractAudioTrackOptions(tracks)
                embeddedTextTracks = extractEmbeddedTextTrackOptions(tracks)
                // Runtime purple-tint guard: detect Dolby Vision Profile 5 on non-DV TVs and auto-switch stream!
                if (!settings.safeColorMode || deviceSupportsDv) return
                var hasPurpleRisk = false
                for (group in tracks.groups) {
                    if (group.type == C.TRACK_TYPE_VIDEO && group.isSelected) {
                        for (i in 0 until group.length) {
                            if (group.isTrackSelected(i) &&
                                VideoColorGuard.isPurpleRiskFormat(group.getTrackFormat(i), deviceSupportsDv)
                            ) {
                                hasPurpleRisk = true
                                break
                            }
                        }
                    }
                    if (hasPurpleRisk) break
                }

                if (hasPurpleRisk) {
                    val safeNextIdx = ((activeStreamIndex + 1) until streams.size).firstOrNull { idx ->
                        val s = streams[idx]
                        !VideoColorGuard.isPureDolbyVisionRisk(s.name) && !VideoColorGuard.isPureDolbyVisionRisk(s.url)
                    }
                    if (safeNextIdx != null) {
                        val resume = resumeGuard.captureForSourceSwitch(
                            livePlayerPosMs = boundPlayer.currentPosition,
                            playbackState = boundPlayer.playbackState,
                            isLiveStream = isLiveBroadcast(boundPlayer)
                        )
                        activeStreamIndex = safeNextIdx
                        toastBadgeText = "Phát hiện Dolby Vision (tím màu) → Đổi luồng màu chuẩn"
                        prepareStream(streams[safeNextIdx], resume)
                    } else if (!preferSoftwareDecoder) {
                        toastBadgeText = "Cảnh báo: Luồng Dolby Vision • Đang bật Fix màu"
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val nowBuffering = playbackState == Player.STATE_BUFFERING
                val hasFailoverTargets = streams.size > 1 || payload.servers.size > 1
                if (nowBuffering && !isBuffering && settings.autoSwitchOnLag && hasFailoverTargets && !isResolving && !isBenchmarking) {
                    val now = System.currentTimeMillis()
                    val recent = (rebufferTimestamps + now).filter { now - it <= 25_000L }
                    rebufferTimestamps = recent
                    if (recent.size >= 3) {
                        if (switchToNextHealthyServer("Máy chủ giật liên tục")) {
                            return
                        }
                    }
                }
                isBuffering = nowBuffering
                if (playbackState == Player.STATE_READY && !isLiveSport) {
                    resumeGuard.consumePostReadySeekIfNeeded(
                        actualPosMs = boundPlayer.currentPosition,
                        durationMs = boundPlayer.duration
                    )?.let { enforceMs ->
                        boundPlayer.seekTo(enforceMs)
                    }
                }
                if (playbackState == Player.STATE_ENDED) {
                    persistProgress()
                    if (SleepTimerCoordinator.consumeIfEndOfEpisodeActive()) {
                        boundPlayer.pause()
                        onExit()
                        return
                    }
                    val hasNext = episodeIndex + 1 < episodes.size
                    if (hasNext && settings.autoPlayNext) {
                        nextEpisodeCountdown = 5
                    } else {
                        showControls = true
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) persistProgress()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                companionAudioController.onMainPlayWhenReadyChanged(playWhenReady)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (!companionAudioController.state.value.isPlayingCompanionAudio) {
                    dialogueBoostController.onAudioSessionIdChanged(audioSessionId)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val resume = resumeGuard.captureForSourceSwitch(
                    livePlayerPosMs = boundPlayer.currentPosition,
                    playbackState = boundPlayer.playbackState,
                    isLiveStream = isLiveBroadcast(boundPlayer)
                )
                val nextNativeIdx = ((activeStreamIndex + 1) until streams.size).firstOrNull { idx ->
                    !streams[idx].isWebViewFallback
                }
                if (nextNativeIdx != null) {
                    activeStreamIndex = nextNativeIdx
                    prepareStream(streams[nextNativeIdx], resume)
                } else if (trySwitchToNextEpisodeServer("Luồng lỗi")) {
                    // Automatically hopped to next healthy EpisodeServer while preserving exact timestamp!
                } else if (upscaleMode != VideoUpscaleMode.OFF && error.errorCode in 4001..4005) {
                    // Surface/Codec compatibility fallback: disable GL upscaler before falling back to SW decoder
                    upscaleMode = VideoUpscaleMode.OFF
                    applyCurrentUpscale(VideoUpscaleMode.OFF, lastVideoSize, boundPlayer)
                    streams.getOrNull(activeStreamIndex)?.let { prepareStream(it, resume, boundPlayer) }
                } else if (!preferSoftwareDecoder && error.errorCode in 4001..4005) {
                    switchDecoderMode(useSoftware = true)
                } else {
                    val webFallbackIdx = ((activeStreamIndex + 1) until streams.size).firstOrNull { idx ->
                        streams[idx].isWebViewFallback
                    }
                    if (webFallbackIdx != null) {
                        activeStreamIndex = webFallbackIdx
                        prepareStream(streams[webFallbackIdx], 0L)
                    } else {
                        isBuffering = false
                        errorMessage = "Không thể phát luồng video (${error.errorCodeName}). Nhấn 'Nguồn' để đổi server."
                        showControls = true
                    }
                }
            }
        }
        boundPlayer.addListener(listener)
        dialogueBoostController.setBoostMode(dialogueBoostMode, boundPlayer.audioSessionId)
        app.updateRemoteNowPlaying(payload.movie.title)
        onDispose {
            aiController.reset()
            dubbingController.onSeekOrEpisodeReset {
                companionAudioController.onDubbingVolumeRequest(dubbingActive = false, requestedMainVolume = 1.0f)
            }
            runCatching { persistProgress(boundPlayer) }
            runCatching { boundPlayer.removeListener(listener) }
            onReleaseRetiredPlayer(boundPlayer)
        }
    }

    fun activateAiSubtitle(mode: AiSubDisplayMode, fromAutoCheck: Boolean) {
        val currentSrc = streams.getOrNull(activeStreamIndex) ?: return
        val wasDirectOverlay = useDirectExternalSubtitleOverlay
        subtitlesEnabled = true
        useDirectExternalSubtitleOverlay = false
        aiDisplayMode = mode
        playerView.subtitleView?.visibility = View.GONE

        if (!wasDirectOverlay && aiController.hasLoadedExternalCues()) {
            toastBadgeText = mode.label
            return
        }

        scope.launch {
            if (!fromAutoCheck) {
                toastBadgeText = "AI đang tìm & dịch phụ đề Tiếng Việt…"
            }
            val outcome = AiSubtitleEngine.discoverSubtitlesForMovie(
                movie = payload.movie,
                episode = currentEpisode,
                knownImdbId = payload.imdbId,
                existingTracks = currentSrc.subtitles
            )
            when (outcome) {
                is SubtitleDiscoveryOutcome.HumanVietsubFound -> {
                    if (outcome.allTracks.size > currentSrc.subtitles.size) {
                        streams = streams.mapIndexed { idx, st ->
                            if (idx == activeStreamIndex) st.copy(subtitles = outcome.allTracks) else st
                        }
                    }
                    if (fromAutoCheck) {
                        // Zero-reload attachment: loads the discovered Vietnamese .srt/.vtt directly in overlay!
                        val viTrack = outcome.allTracks[outcome.bestViIndex]
                        aiDisplayMode = null
                        selectedSubtitleIdx = outcome.bestViIndex
                        useDirectExternalSubtitleOverlay = true
                        aiController.loadDirectExternalTrack(viTrack) { count ->
                            if (count > 0) toastBadgeText = "Đã tự động gắn phụ đề Tiếng Việt"
                        }
                    } else {
                        val foreignOrVi = AiSubtitleEngine.pickBestForeignTrackForAi(outcome.allTracks)
                            ?: outcome.allTracks[outcome.bestViIndex]
                        aiController.startTranslatingTrack(
                            sourceTrack = foreignOrVi,
                            movieTitle = payload.movie.originTitle.ifBlank { payload.movie.title },
                            currentPositionMsProvider = { exoPlayer.currentPosition.coerceAtLeast(0L) },
                            onFirstBatchReady = {
                                toastBadgeText = "${mode.label} đã sẵn sàng"
                            }
                        )
                    }
                }

                is SubtitleDiscoveryOutcome.ForeignTrackReadyForAi -> {
                    if (outcome.allTracks.size > currentSrc.subtitles.size) {
                        streams = streams.mapIndexed { idx, st ->
                            if (idx == activeStreamIndex) st.copy(subtitles = outcome.allTracks) else st
                        }
                    }
                    if (fromAutoCheck) {
                        toastBadgeText = "Không có Sub Việt · AI đang dịch từ ${outcome.sourceTrack.label}…"
                    }
                    aiController.startTranslatingTrack(
                        sourceTrack = outcome.sourceTrack,
                        movieTitle = payload.movie.originTitle.ifBlank { payload.movie.title },
                        currentPositionMsProvider = { exoPlayer.currentPosition.coerceAtLeast(0L) },
                        onFirstBatchReady = {
                            toastBadgeText = "AI Phụ đề Việt đã sẵn sàng (${outcome.sourceTrack.language.uppercase()} → VI)"
                        }
                    )
                }

                SubtitleDiscoveryOutcome.NoneFound -> {
                    if (!fromAutoCheck) {
                        toastBadgeText = "Đã bật AI dịch trực tiếp phụ đề nhúng trong luồng video"
                    }
                }
            }
        }
    }

    fun ensureCuesLoadedForDubbing() {
        if (isLiveSport || isLiveBroadcast()) return
        val currentSrc = streams.getOrNull(activeStreamIndex) ?: return
        if (currentSrc.isWebViewFallback || aiController.hasLoadedExternalCues()) return
        val generationKey = "${serverIndex}_${episodeIndex}_${activeStreamIndex}_${currentSrc.url}"
        dubCueJob?.cancel()
        dubCueJob = scope.launch {
            val outcome = AiSubtitleEngine.discoverSubtitlesForMovie(
                movie = payload.movie,
                episode = currentEpisode,
                knownImdbId = payload.imdbId,
                existingTracks = currentSrc.subtitles
            )
            // Generation guard: discard result if episode/server/stream switched while discovering
            val liveSrc = streams.getOrNull(activeStreamIndex)
            val liveKey = "${serverIndex}_${episodeIndex}_${activeStreamIndex}_${liveSrc?.url.orEmpty()}"
            if (liveKey != generationKey || aiController.hasLoadedExternalCues()) return@launch

            when (outcome) {
                is SubtitleDiscoveryOutcome.HumanVietsubFound -> {
                    if (outcome.allTracks.size > currentSrc.subtitles.size) {
                        streams = streams.mapIndexed { idx, st ->
                            if (idx == activeStreamIndex) st.copy(subtitles = outcome.allTracks) else st
                        }
                    }
                    aiController.loadDirectExternalTrack(outcome.allTracks[outcome.bestViIndex])
                }

                is SubtitleDiscoveryOutcome.ForeignTrackReadyForAi -> {
                    if (outcome.allTracks.size > currentSrc.subtitles.size) {
                        streams = streams.mapIndexed { idx, st ->
                            if (idx == activeStreamIndex) st.copy(subtitles = outcome.allTracks) else st
                        }
                    }
                    aiController.startTranslatingTrack(
                        sourceTrack = outcome.sourceTrack,
                        movieTitle = payload.movie.originTitle.ifBlank { payload.movie.title },
                        currentPositionMsProvider = { latestExoPlayer.currentPosition.coerceAtLeast(0L) }
                    )
                }

                SubtitleDiscoveryOutcome.NoneFound -> {
                    latestExoPlayer.trackSelectionParameters = latestExoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .build()
                }
            }
        }
    }

    LaunchedEffect(aiDubbingMode, aiDubbingDuckLevel, isLiveSport, payload.imdbId, episodeIndex) {
        val effectiveMode = if (isLiveSport) AiDubbingMode.OFF else aiDubbingMode
        dubbingController.configure(
            nextMode = effectiveMode,
            nextDuckLevel = aiDubbingDuckLevel,
            nextRelayUrl = settings.dubRelayUrl,
            imdbId = payload.imdbId,
            episodeNumber = episodeIndex + 1,
            onRestoreVolume = {
                companionAudioController.onDubbingVolumeRequest(dubbingActive = false, requestedMainVolume = 1.0f)
            }
        )
        if (effectiveMode != AiDubbingMode.OFF && !isResolving) {
            ensureCuesLoadedForDubbing()
        }
    }

    LaunchedEffect(aiDubbingMode, exoPlayer, isPlaying, subtitleOffsetMs, playbackSpeed, isLiveSport) {
        if (aiDubbingMode == AiDubbingMode.OFF || isLiveSport) {
            companionAudioController.onDubbingVolumeRequest(dubbingActive = false, requestedMainVolume = 1.0f)
            return@LaunchedEffect
        }
        while (true) {
            if (isLiveBroadcast(exoPlayer)) {
                companionAudioController.onDubbingVolumeRequest(dubbingActive = false, requestedMainVolume = 1.0f)
                delay(500L)
                continue
            }
            val rawPos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
            dubbingController.onPlaybackTick(
                rawPositionMs = rawPos,
                subtitleOffsetMs = subtitleOffsetMs,
                isPlaying = isPlaying && !isBuffering,
                playbackSpeed = playbackSpeed,
                aiController = aiController,
                onApplyPlayerVolume = { vol ->
                    companionAudioController.onDubbingVolumeRequest(dubbingActive = true, requestedMainVolume = vol)
                }
            )
            delay(65L)
        }
    }

    // Automatic zero-reload Vietsub / AI Vietsub setup whenever a VOD stream starts
    LaunchedEffect(serverIndex, episodeIndex, activeStreamIndex, isResolving) {
        if (isResolving || isLiveSport) return@LaunchedEffect
        val src = streams.getOrNull(activeStreamIndex) ?: return@LaunchedEffect
        if (src.isWebViewFallback) return@LaunchedEffect
        val setupKey = "${serverIndex}_${episodeIndex}_${activeStreamIndex}_${src.url}"
        if (lastAutoSubSetupKey == setupKey) return@LaunchedEffect
        lastAutoSubSetupKey = setupKey

        aiController.reset()
        dubbingController.onSeekOrEpisodeReset {
            companionAudioController.onDubbingVolumeRequest(dubbingActive = false, requestedMainVolume = 1.0f)
        }
        aiDisplayMode = null
        useDirectExternalSubtitleOverlay = false

        val isDubbed = AiSubtitleEngine.isVietnameseDubbedContext(
            movieLang = payload.movie.lang,
            serverName = currentServer?.serverName.orEmpty(),
            streamName = src.name
        )
        if (isDubbed && aiDubbingMode != AiDubbingMode.OFF && !aiDubbingManuallyChosen) {
            aiDubbingMode = AiDubbingMode.OFF
            toastBadgeText = "Phim đã có Thuyết minh gốc — tạm tắt AI Thuyết minh"
        }

        if (!subtitlesEnabled) {
            applyZeroReloadSubtitleSelection(enabled = false)
            if (aiDubbingMode != AiDubbingMode.OFF) {
                ensureCuesLoadedForDubbing()
            }
            return@LaunchedEffect
        }
        if (AiSubtitleEngine.hasHumanVietnameseTrack(src.subtitles)) {
            val viIdx = src.subtitles.indexOfFirst {
                AiSubtitleEngine.isVietnameseLangCode(it.language) || it.label.contains("Tiếng Việt", ignoreCase = true)
            }.coerceAtLeast(0)
            applyZeroReloadSubtitleSelection(enabled = true, externalTrackIdx = viIdx)
            return@LaunchedEffect
        }

        if ((!isDubbed && settings.aiAutoTranslateSubtitles) || aiDubbingMode != AiDubbingMode.OFF) {
            activateAiSubtitle(AiSubDisplayMode.VI_ONLY, fromAutoCheck = true)
        } else if (src.subtitles.isNotEmpty()) {
            applyZeroReloadSubtitleSelection(enabled = true, externalTrackIdx = 0)
        } else {
            applyZeroReloadSubtitleSelection(enabled = true)
        }
    }

    LaunchedEffect(serverIndex, episodeIndex) {
        val ep = currentEpisode ?: return@LaunchedEffect
        dubCueJob?.cancel()
        aiDubbingManuallyChosen = false
        isResolving = true
        errorMessage = null
        nextEpisodeCountdown = -1
        selectedSubtitleIdx = 0
        laggedStreamIndices = emptySet()
        rebufferTimestamps = emptyList()
        lastVideoSize = VideoSize.UNKNOWN
        exoPlayer.stop()

        val dummyDetail = MovieDetail(
            item = payload.movie,
            servers = payload.servers,
            imdbId = payload.imdbId
        )
        val rawResolved = runCatching {
            app.repository.resolveStreams(ep, dummyDetail)
        }.getOrElse { emptyList() }

        val isShowBoxTiered = ep.slug == com.bmkf.tv.data.source.ShowBoxProvider.TIER_4K ||
            ep.slug == com.bmkf.tv.data.source.ShowBoxProvider.TIER_1080P
        val resolved = if (settings.safeColorMode && !isShowBoxTiered) {
            VideoColorGuard.sortStreamsForColorSafety(rawResolved, deviceSupportsDv)
        } else {
            rawResolved
        }

        streams = resolved
        isResolving = false

        if (resolved.isEmpty()) {
            if (trySwitchToNextEpisodeServer("Luồng không tồn tại")) {
                return@LaunchedEffect
            }
            errorMessage = "Không tìm thấy link phát cho ${ep.name}. Hãy thử chọn server khác."
            showControls = true
        } else {
            val firstNativeIdx = resolved.indexOfFirst { !it.isWebViewFallback }.takeIf { it >= 0 } ?: 0
            if (resolved[firstNativeIdx].isWebViewFallback && trySwitchToNextEpisodeServer("Ưu tiên máy chủ HLS")) {
                return@LaunchedEffect
            }
            activeStreamIndex = firstNativeIdx
            // Keep pendingSeekMs alive in resumeGuard until STATE_READY confirms the new stream landed at minute-30!
            val resume = resumeGuard.currentPendingSeekMs()
            prepareStream(resolved[firstNativeIdx], resume)
        }
    }

    // Track confirmed ready position every 900ms (zero UI recomposition) so server switches never lose minute-30
    LaunchedEffect(isPlaying, exoPlayer, isLiveSport) {
        while (isPlaying && !isLiveSport) {
            if (exoPlayer.playbackState == Player.STATE_READY) {
                resumeGuard.onReadyPositionTick(exoPlayer.currentPosition, exoPlayer.duration)
            }
            delay(900L)
        }
    }

    // Quiet background progress saver every 15s (zero Compose recomposition)
    LaunchedEffect(isPlaying, serverIndex, episodeIndex, exoPlayer) {
        while (isPlaying) {
            delay(15_000L)
            persistProgress()
        }
    }

    LaunchedEffect(showControls, lastInteractionTick, activeSheet, isPlaying) {
        if (showControls && activeSheet == TvosPlayerSheet.NONE && isPlaying && errorMessage == null) {
            delay(4500L)
            showControls = false
        }
    }

    LaunchedEffect(showControls, activeSheet) {
        if (showControls && activeSheet == TvosPlayerSheet.NONE) {
            delay(40L)
            runCatching { playPauseFocusRequester.requestFocus() }
        }
    }

    val isUpNextVisible = nextEpisodeCountdown >= 0 && episodeIndex + 1 < episodes.size
    LaunchedEffect(isUpNextVisible) {
        if (isUpNextVisible) {
            delay(80L)
            runCatching { upNextPlayFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(toastBadgeText) {
        if (toastBadgeText != null) {
            delay(1600L)
            toastBadgeText = null
        }
    }

    LaunchedEffect(nextEpisodeCountdown) {
        if (nextEpisodeCountdown > 0) {
            delay(1000L)
            nextEpisodeCountdown -= 1
        } else if (nextEpisodeCountdown == 0) {
            nextEpisodeCountdown = -1
            if (episodeIndex + 1 < episodes.size) {
                resumeGuard.onEpisodeChanged(0L)
                subtitleOffsetMs = 0L
                episodeIndex += 1
            }
        }
    }

    fun bumpInteraction() {
        lastInteractionTick = System.currentTimeMillis()
    }

    fun seekBy(deltaMs: Long, quickScrub: Boolean = false) {
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val maxTarget = if (dur > 0L) dur else Long.MAX_VALUE / 2
        val basePos = exoPlayer.currentPosition.takeIf { it > 0L } ?: resumeGuard.currentConfirmedMs()
        val target = (basePos + deltaMs).coerceIn(0L, maxTarget)
        resumeGuard.onUserSeek(target)
        dubbingController.onSeekOrEpisodeReset {
            companionAudioController.onDubbingVolumeRequest(dubbingActive = false, requestedMainVolume = 1.0f)
        }
        exoPlayer.seekTo(target)
        val sec = deltaMs / 1000L
        toastBadgeText = if (sec > 0) "+${sec}s" else "${sec}s"
        if (quickScrub && !showControls && activeSheet == TvosPlayerSheet.NONE) {
            showQuickScrubBar = true
            quickScrubTick = System.currentTimeMillis()
        }
        bumpInteraction()
    }

    DisposableEffect(showControls, showQuickScrubBar, activeSheet, isPlaying, episodes.size, payload.servers.size, episodeIndex, nextEpisodeCountdown, exoPlayer, companionState.isActive) {
        onRegisterKeyHandler { event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@onRegisterKeyHandler false
            bumpInteraction()

            when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    when {
                        matchClockOcrSyncController.cancelScanIfActive() -> {
                            true
                        }
                        activeSheet != TvosPlayerSheet.NONE -> {
                            activeSheet = TvosPlayerSheet.NONE
                            showControls = true
                            true
                        }
                        companionAudioController.cancelActiveVideoHoldIfAny() -> {
                            true
                        }
                        nextEpisodeCountdown >= 0 -> {
                            nextEpisodeCountdown = -1
                            true
                        }
                        showQuickScrubBar -> {
                            showQuickScrubBar = false
                            seekAccelerator.reset()
                            true
                        }
                        showCompanionSyncCapsule && !showControls -> {
                            showCompanionSyncCapsule = false
                            true
                        }
                        showControls && errorMessage == null -> {
                            showControls = false
                            true
                        }
                        else -> {
                            persistProgress()
                            onExit()
                            true
                        }
                    }
                }

                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                    showControls = true
                    true
                }

                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                    exoPlayer.play()
                    showControls = true
                    true
                }

                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    exoPlayer.pause()
                    showControls = true
                    true
                }

                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    seekBy(15_000L)
                    true
                }

                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    seekBy(-15_000L)
                    true
                }

                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (episodeIndex + 1 < episodes.size) {
                        persistProgress()
                        resumeGuard.onEpisodeChanged(0L)
                        subtitleOffsetMs = 0L
                        episodeIndex += 1
                    }
                    true
                }

                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (episodeIndex > 0) {
                        persistProgress()
                        resumeGuard.onEpisodeChanged(0L)
                        subtitleOffsetMs = 0L
                        episodeIndex -= 1
                    }
                    true
                }

                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (!showControls && activeSheet == TvosPlayerSheet.NONE) {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        showControls = true
                        true
                    } else {
                        false
                    }
                }

                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!showControls && activeSheet == TvosPlayerSheet.NONE) {
                        if (isLiveBroadcast() && companionState.isActive) {
                            val now = System.currentTimeMillis()
                            if (now - lastSyncKeyMs < 420L && lastSyncKeyDir == -1) {
                                syncTapStreak++
                            } else {
                                syncTapStreak = 0
                            }
                            lastSyncKeyMs = now
                            lastSyncKeyDir = -1
                            val step = LiveSyncMath.acceleratedStepMs(syncTapStreak)
                            companionAudioController.adjustOffsetBy(-step)
                            showCompanionSyncCapsule = true
                            companionSyncCapsuleTick = now
                        } else if (isLiveBroadcast()) {
                            showControls = true
                        } else {
                            seekBy(seekAccelerator.nextDeltaMs(-1), quickScrub = true)
                        }
                        true
                    } else {
                        false
                    }
                }

                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!showControls && activeSheet == TvosPlayerSheet.NONE) {
                        if (isLiveBroadcast() && companionState.isActive) {
                            val now = System.currentTimeMillis()
                            if (now - lastSyncKeyMs < 420L && lastSyncKeyDir == 1) {
                                syncTapStreak++
                            } else {
                                syncTapStreak = 0
                            }
                            lastSyncKeyMs = now
                            lastSyncKeyDir = 1
                            val step = LiveSyncMath.acceleratedStepMs(syncTapStreak)
                            companionAudioController.adjustOffsetBy(+step)
                            showCompanionSyncCapsule = true
                            companionSyncCapsuleTick = now
                        } else if (isLiveBroadcast()) {
                            toastBadgeText = "Đang phát trực tiếp · Nhấn Xuống để chọn BLV / Tiếng"
                        } else {
                            seekBy(seekAccelerator.nextDeltaMs(1), quickScrub = true)
                        }
                        true
                    } else {
                        false
                    }
                }

                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (!showControls && activeSheet == TvosPlayerSheet.NONE) {
                        showControls = true
                        true
                    } else {
                        false
                    }
                }

                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (!showControls && activeSheet == TvosPlayerSheet.NONE) {
                        showControls = true
                        true
                    } else if (showControls && activeSheet == TvosPlayerSheet.NONE) {
                        // Authentic tvOS Swipe-Down gesture opens the floating frosted-glass info/options sheet!
                        activeSheet = when {
                            isLiveSport && companionState.isActive -> TvosPlayerSheet.COMPANION_AUDIO
                            episodes.size > 1 || payload.servers.size > 1 -> TvosPlayerSheet.EPISODES
                            isLiveSport -> TvosPlayerSheet.COMPANION_AUDIO
                            !(isLiveBroadcast()) -> TvosPlayerSheet.SUBTITLES
                            else -> TvosPlayerSheet.STREAMS
                        }
                        true
                    } else {
                        false
                    }
                }

                else -> false
            }
        }
        onDispose { }
    }

    LaunchedEffect(sleepSnapshot.option, sleepSnapshot.deadlineEpochMs) {
        if (!sleepSnapshot.isActive) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            if (showControls || activeSheet != TvosPlayerSheet.NONE) {
                sleepTickMs = now
            }
            if (SleepTimerCoordinator.consumeIfCountdownExpired(now)) {
                persistProgress()
                exoPlayer.pause()
                onExit()
                break
            }
            delay(5_000L)
        }
    }

    if (isInPipMode) {
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val cleanMovieTitle = remember(payload.movie.title) { prettifyCardTitle(payload.movie.title) }
        val cleanEpisodeLabel = remember(currentEpisode?.name) {
            val raw = currentEpisode?.name.orEmpty().trim()
            if (raw.equals("Xem trực tiếp", ignoreCase = true)) "" else prettifyCardTitle(raw)
        }
        val displayPrimaryTitle = if (
            isLiveSport &&
            cleanEpisodeLabel.isNotBlank() &&
            !cleanEpisodeLabel.startsWith("Trực tiếp", ignoreCase = true)
        ) {
            cleanEpisodeLabel
        } else {
            cleanMovieTitle
        }
        val isPureLive = isLiveBroadcast()

        if (isResolving || isBuffering || isBenchmarking) {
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
                        color = PureWhite,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = when {
                            isBenchmarking -> "Đang đo tốc độ & chọn nguồn mượt nhất…"
                            isResolving && isLiveSport -> "Đang kết nối luồng trực tiếp…"
                            isResolving -> "Đang chuẩn bị nguồn phát…"
                            else -> "Đang tải video…"
                        },
                        color = CinemaTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Leaf 60fps External & AI Vietsub Cinema Overlay (0ms toggle, recomposes ONLY when active dialogue cue changes!)
        if (subtitlesEnabled && (aiDisplayMode != null || useDirectExternalSubtitleOverlay) && !isPureLive && activeSheet == TvosPlayerSheet.NONE) {
            AiSubtitleCaptionOverlay(
                exoPlayer = exoPlayer,
                aiController = aiController,
                displayMode = aiDisplayMode ?: AiSubDisplayMode.VI_ONLY,
                textScale = subtitleScale,
                offsetMs = subtitleOffsetMs,
                elevatedForHud = showControls || showQuickScrubBar || activeSheet != TvosPlayerSheet.NONE,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Floating Match-Clock OCR progress banner when scanning scoreboard clocks
        AnimatedVisibility(
            visible = ocrSyncState.isScanning && activeSheet == TvosPlayerSheet.NONE,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 110.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(CinemaGlassStrong)
                    .border(0.75.dp, CinemaGold.copy(alpha = 0.70f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                CircularProgressIndicator(
                    color = CinemaGold,
                    strokeWidth = 2.2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${ocrSyncState.stageLabel} · Nhấn BACK để hủy",
                    color = PureWhite,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Discreet floating Mini Sync Capsule when adjusting Split-Audio offset via D-pad ◀/▶ (or holding video / priming delay)
        val isPrimingAudioDelay = companionState.phase == CompanionPhase.BUFFERING && companionState.audioDelayMs > 0L
        AnimatedVisibility(
            visible = (showCompanionSyncCapsule || companionState.videoHoldRemainingSec > 0 || isPrimingAudioDelay) &&
                companionState.isActive &&
                !showControls &&
                activeSheet == TvosPlayerSheet.NONE,
            enter = fadeIn(tween(140)) + slideInVertically(tween(180)) { it / 3 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(180)) { it / 3 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 34.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(CinemaGlassStrong)
                    .border(0.75.dp, CinemaGold.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 22.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Hình: $currentVideoBroadcasterLabel  ·  Tiếng: ${companionState.activeOption?.broadcasterLabel.orEmpty()}  ·  ${companionState.syncLabel}",
                    color = PureWhite,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        companionState.videoHoldRemainingSec > 0 ->
                            "Đang giữ hình ${companionState.videoHoldRemainingSec}s để khớp tiếng · Nhấn BACK để hủy"
                        isPrimingAudioDelay && !companionState.statusNote.isNullOrBlank() ->
                            companionState.statusNote!!
                        companionState.passthroughUnsupported ->
                            "Cảnh báo: Luồng âm thanh passthrough không hỗ trợ chỉnh trễ PCM"
                        else ->
                            "◀ Tiếng sớm hơn  ·  Tiếng chậm hơn ▶  (bấm liên tục tăng tốc ±2s / ±5s / ±10s, tối đa 3 phút)"
                    },
                    color = CinemaGold,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Discreet floating tvOS status capsule above bottom transport bar
        AnimatedVisibility(
            visible = toastBadgeText != null,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (activeSheet != TvosPlayerSheet.NONE) 334.dp else 188.dp)
        ) {
            toastBadgeText?.let { badge ->
                Box(
                    modifier = Modifier
                        .clip(PillControlShape)
                        .background(CinemaGlassStrong)
                        .border(0.75.dp, CinemaGlassRim, PillControlShape)
                        .padding(horizontal = 20.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = badge,
                        color = PureWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 64.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(CinemaGlassStrong)
                    .border(0.75.dp, CinemaLiveRed.copy(alpha = 0.50f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 26.dp, vertical = 20.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Không thể phát luồng hiện tại", color = CinemaLiveRed, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(err, color = CinemaTextPrimary, fontSize = 13.5.sp)
                }
            }
        }

        // Minimalist tvOS white glass scrub rail during D-pad Left/Right fast-seek
        AnimatedVisibility(
            visible = showQuickScrubBar && !showControls && activeSheet == TvosPlayerSheet.NONE,
            enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 3 },
            exit = fadeOut(tween(240)) + slideOutVertically(tween(220)) { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BottomHudScrim)
                    .padding(horizontal = 48.dp, vertical = 26.dp)
            ) {
                Text(
                    text = listOfNotNull(
                        displayPrimaryTitle,
                        cleanEpisodeLabel.takeIf { it.isNotBlank() && !it.equals(displayPrimaryTitle, ignoreCase = true) }
                    ).joinToString("  ·  "),
                    color = CinemaTextSecondary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                PlayerProgressBar(exoPlayer = exoPlayer, isLiveSport = isLiveSport, activeScrub = true)
            }
        }

        // Apple TV+ Up Next Floating Card
        AnimatedVisibility(
            visible = isUpNextVisible,
            enter = fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 48.dp, vertical = 34.dp)
        ) {
            val nextEp = episodes.getOrNull(episodeIndex + 1)
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(CinemaGlassStrong)
                    .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(22.dp))
                    .padding(22.dp)
            ) {
                Text(
                    text = "Tiếp theo sau ${nextEpisodeCountdown} giây",
                    color = CinemaTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = nextEp?.name.orEmpty(),
                    color = PureWhite,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvosTransportPillButton(
                        label = "Phát ngay",
                        emphasized = true,
                        modifier = Modifier.focusRequester(upNextPlayFocusRequester),
                        onClick = {
                            nextEpisodeCountdown = -1
                            resumeGuard.onEpisodeChanged(0L)
                            subtitleOffsetMs = 0L
                            episodeIndex += 1
                        }
                    )
                    TvosTransportPillButton(
                        label = "Để sau",
                        onClick = { nextEpisodeCountdown = -1 }
                    )
                }
            }
        }

        // Authentic tvOS 18 AVPlayerViewController Hovering Bottom Transport Overlay
        AnimatedVisibility(
            visible = showControls && activeSheet == TvosPlayerSheet.NONE,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(260)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Discreet unboxed top-right clock (zero top-bar clutter over cinema frame!)
                if (clockText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .align(Alignment.TopCenter)
                            .background(TopCornerVignette)
                            .padding(horizontal = 48.dp, vertical = 18.dp)
                    ) {
                        Text(
                            text = clockText,
                            color = PureWhite.copy(alpha = 0.78f),
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.TopEnd)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(BottomHudScrim)
                        .padding(start = 48.dp, end = 48.dp, top = 34.dp, bottom = 22.dp)
                ) {
                    val cleanSrv = remember(currentServer?.serverName) {
                        cleanPlayerServerName(currentServer?.serverName.orEmpty())
                    }
                    val subtitleKicker = remember(cleanEpisodeLabel, displayPrimaryTitle, cleanSrv, isLiveSport) {
                        listOfNotNull(
                            cleanEpisodeLabel.takeIf { it.isNotBlank() && !it.equals(displayPrimaryTitle, ignoreCase = true) },
                            if (isLiveSport) payload.movie.source.displayName else cleanSrv.takeIf { it.isNotBlank() && !it.equals("Mặc định", true) }
                        ).joinToString("  ·  ")
                    }
                    val qualityTag = remember(superResBadge, lastVideoSize, payload.movie.quality, upscaleMode, upscaleContentType) {
                        if (superResBadge.isNotBlank()) {
                            superResBadge
                        } else {
                            VideoSuperResolutionMath.computeParams(
                                mode = upscaleMode,
                                sourceWidth = lastVideoSize.width,
                                sourceHeight = lastVideoSize.height,
                                displayWidth = 1920,
                                displayHeight = 1080,
                                fallbackQualityHint = payload.movie.quality,
                                contentType = upscaleContentType
                            ).hudResolutionBadge
                        }
                    }
                    val sleepBadge = sleepSnapshot.remainingBadge(sleepTickMs)
                    val dubBadge = aiDubbingMode.takeIf { it != AiDubbingMode.OFF && !isPureLive && !isLiveSport }?.shortBadge
                    val extraBadge = dubBadge
                        ?: dialogueBoostMode.takeIf { it != DialogueBoostMode.OFF }?.shortBadge
                        ?: playbackSpeed.takeIf { it != 1.0f && !isPureLive }?.let { "${it}x" }
                        ?: "SW".takeIf { preferSoftwareDecoder }

                    // Tier 1: Wide Cinema Title (~660dp+) + Max 3–4 Active Format Badges
                    if (subtitleKicker.isNotBlank()) {
                        Text(
                            text = subtitleKicker,
                            color = CinemaTextSecondary.copy(alpha = 0.88f),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = displayPrimaryTitle,
                            color = PureWhite,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isPureLive) {
                            AppleTvFormatBadge(text = "LIVE", isLive = true)
                        }
                        AppleTvFormatBadge(text = qualityTag)
                        if (isLiveSport && companionState.isActive) {
                            val audioTag = buildString {
                                append("BLV: ")
                                append(companionState.activeOption?.broadcasterLabel.orEmpty().take(12))
                                if (companionState.offsetMs != 0L) {
                                    append(" · ")
                                    append(LiveSyncMath.formatShortBadge(companionState.offsetMs))
                                }
                            }
                            AppleTvFormatBadge(text = audioTag)
                        }
                        if (dubBadge != null) {
                            AppleTvFormatBadge(text = dubBadge)
                        } else if (subtitlesEnabled && !isPureLive) {
                            AppleTvFormatBadge(text = if (aiDisplayMode != null) "AI VI" else "CC")
                        } else if (extraBadge != null) {
                            AppleTvFormatBadge(text = extraBadge)
                        }
                        if (sleepBadge != null) {
                            AppleTvFormatBadge(text = sleepBadge)
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Pure Draw-Phase Canvas Scrubber (0 layout thrash)
                    PlayerProgressBar(exoPlayer = exoPlayer, isLiveSport = isLiveSport, activeScrub = false)

                    Spacer(Modifier.height(10.dp))

                    // Tier 2: Focused Transport Stations (Left) & Unified 2-Col Sheet Triggers (Right)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (episodeIndex > 0) {
                                TvosTransportIconButton(
                                    icon = Icons.Default.SkipPrevious,
                                    contentDescription = if (isLiveSport) "Trận trước" else "Tập trước",
                                    onClick = {
                                        persistProgress()
                                        resumeGuard.onEpisodeChanged(0L)
                                        subtitleOffsetMs = 0L
                                        episodeIndex -= 1
                                    }
                                )
                            }
                            if (!isPureLive) {
                                TvosTransportIconButton(
                                    icon = Icons.Default.FastRewind,
                                    contentDescription = "Tua lùi 10s",
                                    onClick = { seekBy(-10_000L) }
                                )
                            }
                            TvosTransportIconButton(
                                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Tạm dừng" else "Phát",
                                primary = true,
                                modifier = Modifier.focusRequester(playPauseFocusRequester),
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                }
                            )
                            if (!isPureLive) {
                                TvosTransportIconButton(
                                    icon = Icons.Default.FastForward,
                                    contentDescription = "Tua tới 10s",
                                    onClick = { seekBy(10_000L) }
                                )
                            }
                            if (episodeIndex + 1 < episodes.size) {
                                TvosTransportIconButton(
                                    icon = Icons.Default.SkipNext,
                                    contentDescription = if (isLiveSport) "Trận sau" else "Tập sau",
                                    onClick = {
                                        persistProgress()
                                        resumeGuard.onEpisodeChanged(0L)
                                        subtitleOffsetMs = 0L
                                        episodeIndex += 1
                                    }
                                )
                            }
                            if (!isPureLive) {
                                TvosTransportPillButton(
                                    label = "+85s Mở đầu",
                                    onClick = { seekBy(85_000L) }
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (episodes.size > 1 || payload.servers.size > 1) {
                                TvosTransportPillButton(
                                    icon = Icons.AutoMirrored.Filled.List,
                                    label = when {
                                        episodes.size > 1 && isLiveSport -> "Trận (${episodes.size})"
                                        episodes.size > 1 -> "Tập (${episodes.size})"
                                        else -> "Máy chủ (${payload.servers.size})"
                                    },
                                    onClick = { activeSheet = TvosPlayerSheet.EPISODES }
                                )
                            }
                            if (!isPureLive) {
                                TvosTransportPillButton(
                                    icon = Icons.Default.ClosedCaption,
                                    label = when {
                                        aiDubbingMode != AiDubbingMode.OFF && !isLiveSport -> "Thuyết minh AI"
                                        !subtitlesEnabled -> "Phụ đề: Tắt"
                                        aiDisplayMode != null -> "Phụ đề · AI"
                                        else -> "Phụ đề"
                                    },
                                    onClick = { activeSheet = TvosPlayerSheet.SUBTITLES }
                                )
                            }
                            if (isLiveSport) {
                                TvosTransportPillButton(
                                    icon = Icons.Default.Headphones,
                                    label = if (companionState.isActive) {
                                        "Tiếng: ${companionState.activeOption?.broadcasterLabel.orEmpty().take(12)}"
                                    } else {
                                        "BLV / Tiếng"
                                    },
                                    emphasized = companionState.isActive,
                                    onClick = { activeSheet = TvosPlayerSheet.COMPANION_AUDIO }
                                )
                            }
                            TvosTransportPillButton(
                                icon = Icons.Default.Bolt,
                                label = "Nguồn (${maxOf(streams.size, payload.servers.size)})",
                                onClick = { activeSheet = TvosPlayerSheet.STREAMS }
                            )
                            TvosTransportPillButton(
                                icon = Icons.Default.Tune,
                                label = "Tùy chọn",
                                onClick = { activeSheet = TvosPlayerSheet.OPTIONS }
                            )
                        }
                    }
                }
            }
        }

        // Authentic tvOS 18 Floating Bottom Frosted-Glass Tabbed Sheet
        AnimatedVisibility(
            visible = activeSheet != TvosPlayerSheet.NONE,
            enter = slideInVertically(tween(210)) { it / 2 } + fadeIn(tween(170)),
            exit = slideOutVertically(tween(180)) { it / 2 } + fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 48.dp, end = 48.dp, bottom = 24.dp)
        ) {
            TvosPlayerBottomSheet(
                activeTab = if (activeSheet != TvosPlayerSheet.NONE) activeSheet else lastNonNoneSheet,
                isPureLive = isPureLive,
                isLiveSport = isLiveSport,
                payload = payload,
                serverIndex = serverIndex,
                episodeIndex = episodeIndex,
                streams = streams,
                activeStreamIndex = activeStreamIndex,
                subtitlesEnabled = subtitlesEnabled,
                selectedSubtitleIdx = selectedSubtitleIdx,
                selectedEmbeddedTextId = selectedEmbeddedTextId,
                embeddedTextTracks = embeddedTextTracks,
                subtitleOffsetMs = subtitleOffsetMs,
                subtitleScale = subtitleScale,
                aiDisplayMode = aiDisplayMode,
                aiStatus = aiStatus,
                aiDubbingMode = aiDubbingMode,
                aiDubbingDuckLevel = aiDubbingDuckLevel,
                dubStatus = dubStatus,
                companionState = companionState,
                ocrSyncState = ocrSyncState,
                companionAudioOptions = companionAudioOptions,
                isSearchingSiblingAudio = isSearchingSiblingAudio,
                audioTracks = audioTracks,
                playbackSpeed = playbackSpeed,
                scaleMode = scaleMode,
                upscaleMode = upscaleMode,
                dialogueBoostMode = dialogueBoostMode,
                sleepTimerOption = sleepSnapshot.option,
                preferSoftwareDecoder = preferSoftwareDecoder,
                onSelectTab = { activeSheet = it },
                onSelectAudioTrack = { opt ->
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setOverrideForType(TrackSelectionOverride(opt.group, opt.trackIndex))
                        .build()
                    toastBadgeText = "Âm thanh: ${opt.label}"
                },
                onSelectServer = { idx ->
                    val targetServer = payload.servers.getOrNull(idx)
                    val targetEps = targetServer?.episodes.orEmpty()
                    persistProgress()
                    if (idx != serverIndex && targetEps.isNotEmpty()) {
                        failedServerIndices = emptySet()
                        val switchRes = resumeGuard.resolveServerSwitch(
                            mediaType = payload.movie.mediaType,
                            currentEpisode = currentEpisode,
                            currentEpisodeIndex = episodeIndex,
                            currentServerEpisodes = episodes,
                            targetServerEpisodes = targetEps,
                            livePlayerPosMs = exoPlayer.currentPosition,
                            playbackState = exoPlayer.playbackState,
                            isLiveStream = isPureLive
                        )
                        episodeIndex = switchRes.targetEpisodeIndex
                        serverIndex = idx
                        val srvLabel = cleanPlayerServerName(targetServer?.serverName.orEmpty())
                        toastBadgeText = if (!isPureLive && switchRes.resumePositionMs > 2_000L) {
                            "Đổi sang $srvLabel · Tiếp tục tại ${formatTime(switchRes.resumePositionMs)}"
                        } else {
                            "Đã chuyển sang $srvLabel"
                        }
                    }
                },
                onSelectEpisode = { idx ->
                    if (idx != episodeIndex) {
                        persistProgress()
                        failedServerIndices = emptySet()
                        resumeGuard.onEpisodeChanged(0L)
                        subtitleOffsetMs = 0L
                        companionAudioController.onMatchChanged()
                        episodeIndex = idx
                    }
                    activeSheet = TvosPlayerSheet.NONE
                },
                onSelectStream = { idx ->
                    val resume = resumeGuard.captureForSourceSwitch(
                        livePlayerPosMs = exoPlayer.currentPosition,
                        playbackState = exoPlayer.playbackState,
                        isLiveStream = isPureLive
                    )
                    activeStreamIndex = idx
                    rebufferTimestamps = emptyList()
                    streams.getOrNull(idx)?.let { chosen ->
                        prepareStream(chosen, resume)
                        if (!isPureLive && resume > 2_000L) {
                            toastBadgeText = "Đổi nguồn · Tiếp tục tại ${formatTime(resume)}"
                        }
                    }
                    activeSheet = TvosPlayerSheet.NONE
                },
                onBenchmarkStreams = {
                    activeSheet = TvosPlayerSheet.NONE
                    rebenchmarkStreamsNow()
                },
                onToggleSubtitles = { enabled, subIdx ->
                    applyZeroReloadSubtitleSelection(
                        enabled = enabled,
                        externalTrackIdx = subIdx,
                        embeddedOpt = null,
                        showToast = true
                    )
                    activeSheet = TvosPlayerSheet.NONE
                },
                onSelectEmbeddedText = { embOpt ->
                    applyZeroReloadSubtitleSelection(
                        enabled = true,
                        embeddedOpt = embOpt,
                        showToast = true
                    )
                    activeSheet = TvosPlayerSheet.NONE
                },
                onSelectAiSubMode = { mode ->
                    activateAiSubtitle(mode, fromAutoCheck = false)
                    activeSheet = TvosPlayerSheet.NONE
                },
                onSelectAiDubbingMode = { nextDub ->
                    aiDubbingManuallyChosen = true
                    aiDubbingMode = nextDub
                    app.storage.updateSettings { it.copy(defaultAiDubbingMode = nextDub) }
                    if (nextDub == AiDubbingMode.OFF) {
                        toastBadgeText = "Đã tắt Thuyết minh AI"
                    } else {
                        ensureCuesLoadedForDubbing()
                        toastBadgeText = "Thuyết minh AI: ${nextDub.label}"
                    }
                },
                onSelectAiDubbingDuckLevel = { nextDuck ->
                    aiDubbingDuckLevel = nextDuck
                    app.storage.updateSettings { it.copy(aiDubbingDuckLevel = nextDuck) }
                    toastBadgeText = "Âm lượng phim gốc: ${nextDuck.label}"
                },
                onAdjustSubtitleOffset = { deltaMs, resetToZero ->
                    val next = if (resetToZero) 0L else (subtitleOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
                    subtitleOffsetMs = next
                    val sec = next / 1000.0
                    toastBadgeText = if (next == 0L) {
                        "Đồng bộ phụ đề: Chuẩn (0.0s)"
                    } else {
                        String.format(Locale.US, "Lệch phụ đề: %+.1fs", sec)
                    }
                },
                onSelectSubtitleScale = { nextScale, label ->
                    subtitleScale = nextScale
                    playerView.subtitleView?.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, 22f * nextScale)
                    app.storage.updateSettings { it.copy(subtitleTextScale = nextScale) }
                    toastBadgeText = "Cỡ chữ phụ đề: $label"
                },
                onSelectSpeed = { spd ->
                    playbackSpeed = spd
                    exoPlayer.playbackParameters = PlaybackParameters(spd)
                    toastBadgeText = "Tốc độ phát: ${spd}x"
                },
                onSelectScaleMode = { nextMode ->
                    scaleMode = nextMode
                    val resolved = onApplyAspect(nextMode, lastVideoSize)
                    aspectStatusBadge = resolved.statusBadge
                    toastBadgeText = "Khung hình: ${resolved.statusBadge}"
                },
                onSelectUpscaleMode = { nextUpscale ->
                    upscaleMode = nextUpscale
                    applyCurrentUpscale(nextUpscale, lastVideoSize, exoPlayer)
                    app.storage.updateSettings { it.copy(defaultUpscaleMode = nextUpscale) }
                    toastBadgeText = "Nâng nét Video: ${nextUpscale.label}"
                },
                onSelectDialogueBoostMode = { nextBoost ->
                    dialogueBoostMode = nextBoost
                    val activeAudioSession = if (companionState.isPlayingCompanionAudio) {
                        companionAudioController.currentAudioSessionId
                    } else {
                        exoPlayer.audioSessionId
                    }
                    dialogueBoostController.setBoostMode(nextBoost, activeAudioSession)
                    app.storage.updateSettings { it.copy(defaultDialogueBoostMode = nextBoost) }
                    toastBadgeText = "Âm thoại DSP: ${nextBoost.label}"
                },
                onSelectCompanionOption = { opt ->
                    val detailSnapshot = MovieDetail(
                        item = payload.movie,
                        servers = payload.servers,
                        imdbId = payload.imdbId
                    )
                    companionAudioController.selectOption(
                        option = opt,
                        repository = app.repository,
                        movieDetail = detailSnapshot
                    )
                },
                onCycleCompanionBlvStream = {
                    companionAudioController.cycleCandidateStream()
                },
                onRefreshCompanionCatalog = {
                    companionReloadSeq++
                    toastBadgeText = "Đang tải lại danh sách đài BLV (Gà Vàng, Xôi Lạc, Xôi Chè, Sút Bóng)…"
                },
                onTriggerClockOcrSync = {
                    if (ocrSyncState.isScanning) {
                        matchClockOcrSyncController.cancelScanIfActive()
                    } else {
                        matchClockOcrSyncController.startClockSyncScan()
                    }
                },
                onAdjustCompanionOffset = { deltaMs, resetToZero ->
                    if (resetToZero) {
                        companionAudioController.resetOffsetToZero()
                    } else {
                        companionAudioController.adjustOffsetBy(deltaMs)
                    }
                },
                onCycleCompanionAmbientMix = {
                    val next = companionAudioController.cycleAmbientMix()
                    toastBadgeText = "Pha tiếng sân gốc: ${LiveSyncMath.ambientMixLabel(next)}"
                },
                onSwapVideoAndAudioBroadcaster = {
                    val targetServerIdx = companionState.activeOption?.sourceServerIndex ?: -1
                    val oldServerIdx = serverIndex
                    val oldVideoServer = payload.servers.getOrNull(oldServerIdx)
                    val oldVideoEp = oldVideoServer?.episodes?.getOrNull(episodeIndex)
                        ?: oldVideoServer?.episodes?.firstOrNull()
                    if (targetServerIdx >= 0 && targetServerIdx != oldServerIdx && oldVideoEp != null) {
                        val oldKey = currentVideoBroadcasterKey
                        val oldLabel = currentVideoBroadcasterLabel
                        val swappedOffset = LiveSyncMath.invertOffsetForSwap(companionState.offsetMs)
                        serverIndex = targetServerIdx
                        val swappedAudioOpt = CompanionAudioOption(
                            id = "srv_${oldServerIdx}_${oldVideoEp.id}",
                            broadcasterKey = oldKey,
                            broadcasterLabel = oldLabel,
                            blvLabel = oldLabel,
                            displayTitle = "★ Tiếng $oldLabel",
                            subtitle = "Đã hoán đổi hình ↔ tiếng",
                            episodeItem = oldVideoEp,
                            sourceServerIndex = oldServerIdx,
                            isExactMatch = true,
                            isLive = true
                        )
                        val detailSnapshot = MovieDetail(
                            item = payload.movie,
                            servers = payload.servers,
                            imdbId = payload.imdbId
                        )
                        companionAudioController.selectOption(
                            option = swappedAudioOpt,
                            repository = app.repository,
                            movieDetail = detailSnapshot,
                            explicitInitialOffsetMs = swappedOffset
                        )
                        toastBadgeText = "Đã hoán đổi Hình ↔ Tiếng (${LiveSyncMath.formatShortBadge(swappedOffset)})"
                    } else {
                        toastBadgeText = "Hoán đổi hỗ trợ các đài trong danh sách gộp"
                    }
                },
                onSelectSleepTimer = { nextSleep ->
                    SleepTimerCoordinator.select(nextSleep)
                    toastBadgeText = if (nextSleep == SleepTimerOption.OFF) {
                        "Đã tắt Hẹn giờ ngủ"
                    } else {
                        "Hẹn giờ ngủ: ${nextSleep.label}"
                    }
                },
                onToggleDecoder = { useSw ->
                    if (useSw != preferSoftwareDecoder) {
                        switchDecoderMode(useSw)
                    }
                },
                onTriggerPip = {
                    if (!onEnterPip()) {
                        toastBadgeText = "Thiết bị này không bật chế độ PiP trên ROM TV"
                    }
                }
            )
        }
    }
}

@Composable
private fun PlayerProgressBar(
    exoPlayer: ExoPlayer,
    isLiveSport: Boolean,
    activeScrub: Boolean
) {
    var posMs by remember(exoPlayer) { mutableLongStateOf(exoPlayer.currentPosition.coerceAtLeast(0L)) }
    var durMs by remember(exoPlayer) { mutableLongStateOf(exoPlayer.duration.coerceAtLeast(0L)) }
    var bufMs by remember(exoPlayer) { mutableLongStateOf(exoPlayer.bufferedPosition.coerceAtLeast(0L)) }
    var dynamicLive by remember(exoPlayer) {
        mutableStateOf(exoPlayer.isCurrentMediaItemLive || exoPlayer.isCurrentMediaItemDynamic)
    }

    LaunchedEffect(exoPlayer, activeScrub) {
        val pollMs = if (activeScrub) 350L else 800L
        while (true) {
            posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durMs = exoPlayer.duration.coerceAtLeast(0L)
            bufMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            dynamicLive = exoPlayer.isCurrentMediaItemLive || exoPlayer.isCurrentMediaItemDynamic
            delay(pollMs)
        }
    }

    val isLive = isLiveSport && (dynamicLive || durMs <= 0L)
    val progress = when {
        isLive -> 1f
        durMs > 0L -> (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }
    val buffered = when {
        isLive -> 1f
        durMs > 0L -> (bufMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }
    val thumbSize = if (activeScrub) 14.dp else 11.dp
    val trackHeight = if (activeScrub) 6.5.dp else 5.dp
    val showThumb = isLive || durMs > 0L

    Column(modifier = Modifier.fillMaxWidth()) {
        // Pure Draw-Phase Canvas Scrubber: 0 Measure/Layout passes on playback ticks!
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(thumbSize)
        ) {
            val trackH = trackHeight.toPx()
            val trackTop = (size.height - trackH) / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)
            drawRoundRect(
                color = PureWhite.copy(alpha = 0.22f),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackH),
                cornerRadius = corner
            )
            if (buffered > 0f) {
                drawRoundRect(
                    color = PureWhite.copy(alpha = 0.40f),
                    topLeft = Offset(0f, trackTop),
                    size = Size(size.width * buffered, trackH),
                    cornerRadius = corner
                )
            }
            if (progress > 0f) {
                drawRoundRect(
                    color = PureWhite,
                    topLeft = Offset(0f, trackTop),
                    size = Size(size.width * progress, trackH),
                    cornerRadius = corner
                )
            }
            if (showThumb) {
                val radius = size.height / 2f
                val cx = (radius + (size.width - size.height).coerceAtLeast(0f) * progress)
                    .coerceIn(radius, (size.width - radius).coerceAtLeast(radius))
                drawCircle(
                    color = PureWhite,
                    radius = radius,
                    center = Offset(cx, size.height / 2f)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isLive) "Đang phát trực tiếp" else formatTime(posMs),
                color = PureWhite.copy(alpha = 0.90f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (!activeScrub) {
                Text(
                    text = if (isLiveSport) {
                        "▼ Nhấn Xuống để mở BLV / Tiếng, Nguồn phát & Hình ảnh"
                    } else {
                        "▼ Nhấn Xuống để mở Tập phim, Phụ đề & Hình ảnh"
                    },
                    color = CinemaTextMuted.copy(alpha = 0.82f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                text = when {
                    isLive -> "LIVE"
                    durMs > 0L -> SeekAccelerator.formatRemaining(posMs, durMs)
                    else -> "--:--"
                },
                color = CinemaTextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvosPlayerBottomSheet(
    activeTab: TvosPlayerSheet,
    isPureLive: Boolean,
    isLiveSport: Boolean,
    payload: PlayerLaunchPayload,
    serverIndex: Int,
    episodeIndex: Int,
    streams: List<StreamSource>,
    activeStreamIndex: Int,
    subtitlesEnabled: Boolean,
    selectedSubtitleIdx: Int,
    selectedEmbeddedTextId: String?,
    embeddedTextTracks: List<EmbeddedTextTrackOption>,
    subtitleOffsetMs: Long,
    subtitleScale: Float,
    aiDisplayMode: AiSubDisplayMode?,
    aiStatus: AiSubtitleStatus,
    aiDubbingMode: AiDubbingMode,
    aiDubbingDuckLevel: AiDubbingDuckLevel,
    dubStatus: AiDubbingStatus,
    companionState: CompanionAudioUiState,
    ocrSyncState: MatchClockOcrUiState,
    companionAudioOptions: List<CompanionAudioOption>,
    isSearchingSiblingAudio: Boolean,
    audioTracks: List<AudioTrackOption>,
    playbackSpeed: Float,
    scaleMode: VideoScaleMode,
    upscaleMode: VideoUpscaleMode,
    dialogueBoostMode: DialogueBoostMode,
    sleepTimerOption: SleepTimerOption,
    preferSoftwareDecoder: Boolean,
    onSelectTab: (TvosPlayerSheet) -> Unit,
    onSelectAudioTrack: (AudioTrackOption) -> Unit,
    onSelectServer: (Int) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onSelectStream: (Int) -> Unit,
    onBenchmarkStreams: () -> Unit,
    onToggleSubtitles: (Boolean, Int) -> Unit,
    onSelectEmbeddedText: (EmbeddedTextTrackOption?) -> Unit,
    onSelectAiSubMode: (AiSubDisplayMode) -> Unit,
    onSelectAiDubbingMode: (AiDubbingMode) -> Unit,
    onSelectAiDubbingDuckLevel: (AiDubbingDuckLevel) -> Unit,
    onAdjustSubtitleOffset: (deltaMs: Long, resetToZero: Boolean) -> Unit,
    onSelectSubtitleScale: (Float, String) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectScaleMode: (VideoScaleMode) -> Unit,
    onSelectUpscaleMode: (VideoUpscaleMode) -> Unit,
    onSelectDialogueBoostMode: (DialogueBoostMode) -> Unit,
    onSelectCompanionOption: (CompanionAudioOption) -> Unit,
    onCycleCompanionBlvStream: () -> Unit,
    onRefreshCompanionCatalog: () -> Unit,
    onTriggerClockOcrSync: () -> Unit,
    onAdjustCompanionOffset: (deltaMs: Long, resetToZero: Boolean) -> Unit,
    onCycleCompanionAmbientMix: () -> Unit,
    onSwapVideoAndAudioBroadcaster: () -> Unit,
    onSelectSleepTimer: (SleepTimerOption) -> Unit,
    onToggleDecoder: (Boolean) -> Unit,
    onTriggerPip: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val activeTabFocusRequester = remember { FocusRequester() }
    val rightPaneFocusRequester = remember { FocusRequester() }
    val firstRightFocus = remember { FocusRequester() }
    val episodeGridState = rememberLazyGridState()
    val companionListState = rememberLazyListState()
    val subtitleListState = rememberLazyListState()
    val streamListState = rememberLazyListState()
    val optionsListState = rememberLazyListState()
    val eps = payload.servers.getOrNull(serverIndex)?.episodes.orEmpty()

    val availableTabs = remember(episodesCountKey(payload, serverIndex), isPureLive, isLiveSport, streams.size, payload.servers.size, companionAudioOptions.size) {
        buildList {
            if ((payload.servers.getOrNull(serverIndex)?.episodes?.size ?: 0) > 1 || payload.servers.size > 1) {
                add(TvosPlayerSheet.EPISODES to if (isLiveSport) "Trận & Kênh" else "Tập & Máy chủ")
            }
            if (isLiveSport) {
                val otherCount = (companionAudioOptions.size - 1).coerceAtLeast(0)
                val tabTitle = if (otherCount > 0) "BLV / Tiếng ($otherCount)" else "BLV / Tiếng"
                add(TvosPlayerSheet.COMPANION_AUDIO to tabTitle)
            }
            if (!isPureLive) {
                add(TvosPlayerSheet.SUBTITLES to if (isLiveSport) "Phụ đề & AI Dịch" else "Phụ đề & Thuyết minh")
            }
            add(TvosPlayerSheet.STREAMS to "Nguồn phát (${maxOf(streams.size, payload.servers.size)})")
            add(TvosPlayerSheet.OPTIONS to "Hình ảnh & Âm thanh")
        }
    }
    val effectiveTab = remember(activeTab, availableTabs) {
        if (availableTabs.any { it.first == activeTab }) activeTab
        else availableTabs.firstOrNull()?.first ?: TvosPlayerSheet.OPTIONS
    }

    val episodeChunkSize = 48
    var selectedEpisodeChunk by remember(serverIndex, eps.size) {
        mutableIntStateOf((episodeIndex.coerceAtLeast(0)) / episodeChunkSize)
    }
    val totalEpisodeChunks = remember(eps.size) {
        ((eps.size + episodeChunkSize - 1) / episodeChunkSize).coerceAtLeast(1)
    }
    val safeEpisodeChunk = selectedEpisodeChunk.coerceIn(0, totalEpisodeChunks - 1)

    // Scroll active episode / subtitle into view BEFORE requesting focus so firstRightFocus is always composed!
    LaunchedEffect(effectiveTab, serverIndex, safeEpisodeChunk) {
        if (effectiveTab == TvosPlayerSheet.EPISODES && eps.isNotEmpty()) {
            val chunkStart = safeEpisodeChunk * episodeChunkSize
            val localActive = (episodeIndex - chunkStart).coerceAtLeast(0)
            if (episodeIndex in chunkStart until (chunkStart + episodeChunkSize)) {
                runCatching { episodeGridState.scrollToItem((localActive - 4).coerceAtLeast(0)) }
            } else {
                runCatching { episodeGridState.scrollToItem(0) }
            }
        } else if (effectiveTab == TvosPlayerSheet.COMPANION_AUDIO) {
            runCatching { companionListState.scrollToItem(0) }
        } else if (effectiveTab == TvosPlayerSheet.SUBTITLES) {
            runCatching { subtitleListState.scrollToItem(0) }
        }
    }

    // Request initial focus into the Right Pane ONLY once when the floating sheet opens (after scroll settles)!
    LaunchedEffect(Unit) {
        if (effectiveTab == TvosPlayerSheet.EPISODES && eps.isNotEmpty()) {
            val chunkStart = safeEpisodeChunk * episodeChunkSize
            val localActive = (episodeIndex - chunkStart).coerceAtLeast(0)
            runCatching { episodeGridState.scrollToItem((localActive - 4).coerceAtLeast(0)) }
        } else if (effectiveTab == TvosPlayerSheet.COMPANION_AUDIO) {
            runCatching { companionListState.scrollToItem(0) }
        } else if (effectiveTab == TvosPlayerSheet.SUBTITLES) {
            runCatching { subtitleListState.scrollToItem(0) }
        }
        delay(60L)
        val landed = runCatching { firstRightFocus.requestFocus() }.isSuccess
        if (!landed) {
            runCatching { activeTabFocusRequester.requestFocus() }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(296.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(CinemaGlassStrong)
            .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(24.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        // Left Column: Fixed 196dp Non-Lazy Vertical Tab Rail (0 unattached FocusRequester risk)
        Column(
            modifier = Modifier
                .width(196.dp)
                .fillMaxHeight()
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "TÙY CHỈNH PHÁT",
                    color = CinemaTextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
                availableTabs.forEach { (tab, title) ->
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    val selected = tab == effectiveTab

                    LaunchedEffect(focused, tab, effectiveTab) {
                        if (focused && tab != effectiveTab) {
                            delay(140L)
                            onSelectTab(tab)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .then(if (selected) Modifier.focusRequester(activeTabFocusRequester) else Modifier)
                            .focusProperties {
                                right = rightPaneFocusRequester
                            }
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    focused -> PureWhite
                                    selected -> CinemaGlassActive
                                    else -> PureTransparent
                                }
                            )
                            .border(
                                width = if (selected && !focused) 1.dp else 0.dp,
                                color = if (selected && !focused) CinemaActiveRim else PureTransparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable(interactionSource = interaction, indication = null) {
                                onSelectTab(tab)
                                scope.launch {
                                    delay(35L)
                                    val ok = runCatching { firstRightFocus.requestFocus() }.isSuccess
                                    if (!ok) runCatching { rightPaneFocusRequester.requestFocus() }
                                }
                            }
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            color = when {
                                focused -> CinemaBackground
                                selected -> PureWhite
                                else -> CinemaTextSecondary
                            },
                            fontSize = 13.5.sp,
                            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Text(
                text = "◀ Đổi mục  ·  OK / ▶ Chọn\nBACK Đóng bảng",
                color = CinemaTextMuted,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
            )
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(CinemaBorderSubtle)
        )

        // Right Column: Deterministic Pane (4-Col Episode Grid or Vertical Value/Choice List)
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 14.dp)
                .focusRequester(rightPaneFocusRequester)
                .focusGroup()
        ) {
            when (effectiveTab) {
                TvosPlayerSheet.EPISODES -> {
                    if (payload.servers.size > 1) {
                        val curSrvName = cleanPlayerServerName(
                            payload.servers.getOrNull(serverIndex)?.serverName.orEmpty()
                        )
                        TvosSheetValueRow(
                            title = "Máy chủ đang dùng (${serverIndex + 1}/${payload.servers.size})",
                            subtitle = "Nhấn OK hoặc ▶ để đổi máy chủ · Giữ nguyên phút đang xem",
                            valueLabel = curSrvName,
                            leftTarget = activeTabFocusRequester,
                            modifier = if (eps.isEmpty()) Modifier.focusRequester(firstRightFocus) else Modifier,
                            onCycle = {
                                onSelectServer((serverIndex + 1) % payload.servers.size)
                            }
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    if (totalEpisodeChunks > 1) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 8.dp)
                        ) {
                            itemsIndexed((0 until totalEpisodeChunks).toList()) { cIdx, _ ->
                                val startNum = cIdx * episodeChunkSize + 1
                                val endNum = minOf((cIdx + 1) * episodeChunkSize, eps.size)
                                TvosSheetOptionPill(
                                    label = "$startNum–$endNum",
                                    selected = cIdx == safeEpisodeChunk,
                                    modifier = if (cIdx == 0) {
                                        Modifier.focusProperties { left = activeTabFocusRequester }
                                    } else Modifier,
                                    onClick = { selectedEpisodeChunk = cIdx }
                                )
                            }
                        }
                    }

                    val safeEpIdx = episodeIndex.coerceIn(0, (eps.size - 1).coerceAtLeast(0))
                    val chunkStart = (safeEpisodeChunk * episodeChunkSize).coerceAtMost(eps.size)
                    val chunkEnd = minOf(chunkStart + episodeChunkSize, eps.size)
                    val visibleEps = if (chunkStart < chunkEnd) eps.subList(chunkStart, chunkEnd) else emptyList()
                    val activeInChunk = safeEpIdx in chunkStart until chunkEnd

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        state = episodeGridState,
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        gridItemsIndexed(visibleEps, key = { _, e -> e.id }) { localIdx, ep ->
                            val globalIdx = chunkStart + localIdx
                            val selected = globalIdx == safeEpIdx
                            val attachFirst = if (activeInChunk) selected else localIdx == 0
                            TvosSheetEpisodeCell(
                                title = prettifyCardTitle(ep.name),
                                selected = selected,
                                modifier = Modifier
                                    .then(if (attachFirst) Modifier.focusRequester(firstRightFocus) else Modifier)
                                    .then(
                                        if (localIdx % 4 == 0) {
                                            Modifier.focusProperties { left = activeTabFocusRequester }
                                        } else Modifier
                                    ),
                                onClick = { onSelectEpisode(globalIdx) }
                            )
                        }
                    }
                }

                TvosPlayerSheet.COMPANION_AUDIO -> {
                    var selectedBroadcasterFilter by remember { mutableStateOf("all") }
                    val otherOptions = remember(companionAudioOptions) {
                        companionAudioOptions.filterNot { it.isOriginal }
                    }
                    val countsByBroadcaster = remember(otherOptions) {
                        otherOptions.groupingBy { it.broadcasterKey }.eachCount()
                    }
                    val filterPills = remember(countsByBroadcaster, otherOptions.size) {
                        buildList {
                            add("all" to "Tất cả BLV (${otherOptions.size})")
                            listOf(
                                "gv" to "Gà Vàng",
                                "xl" to "Xôi Lạc",
                                "xc" to "Xôi Chè",
                                "sb" to "Sút Bóng",
                                "cl" to "Cola TV"
                            ).forEach { (k, label) ->
                                val c = countsByBroadcaster[k] ?: 0
                                if (c > 0) add(k to "$label ($c)")
                            }
                        }
                    }
                    val activeFilter = if (filterPills.any { it.first == selectedBroadcasterFilter }) {
                        selectedBroadcasterFilter
                    } else "all"

                    val visibleOptions = remember(companionAudioOptions, activeFilter) {
                        if (activeFilter == "all") {
                            companionAudioOptions
                        } else {
                            companionAudioOptions.filter { it.isOriginal || it.broadcasterKey == activeFilter }
                        }
                    }

                    LazyColumn(
                        state = companionListState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (companionState.isActive) {
                            item(key = "comp_sync_row") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(SheetCardShape)
                                        .background(CinemaSurface.copy(alpha = 0.72f))
                                        .border(0.75.dp, CinemaGold.copy(alpha = 0.45f), SheetCardShape)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                        Text(
                                            text = "Đồng bộ nhịp Hình ↔ Tiếng (${companionState.syncLabel})",
                                            color = PureWhite,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = companionState.statusNote
                                                ?: "Hỗ trợ lùi tiếng tới 3 phút (180s) · Ẩn bảng bấm ◀ / ▶ để chỉnh tinh ±0.5s",
                                            color = if (companionState.rebufferDriftWarning) CinemaGold else CinemaTextMuted,
                                            fontSize = 12.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        TvosSheetOptionPill(
                                            label = "-10s",
                                            selected = false,
                                            modifier = Modifier
                                                .focusRequester(firstRightFocus)
                                                .focusProperties { left = activeTabFocusRequester },
                                            onClick = { onAdjustCompanionOffset(-10_000L, false) }
                                        )
                                        TvosSheetOptionPill(
                                            label = "-1s",
                                            selected = false,
                                            onClick = { onAdjustCompanionOffset(-1_000L, false) }
                                        )
                                        TvosSheetOptionPill(
                                            label = LiveSyncMath.formatShortBadge(companionState.offsetMs),
                                            selected = companionState.offsetMs != 0L,
                                            onClick = { onAdjustCompanionOffset(0L, true) }
                                        )
                                        TvosSheetOptionPill(
                                            label = "+1s",
                                            selected = false,
                                            onClick = { onAdjustCompanionOffset(+1_000L, false) }
                                        )
                                        TvosSheetOptionPill(
                                            label = "+10s",
                                            selected = false,
                                            onClick = { onAdjustCompanionOffset(+10_000L, false) }
                                        )
                                    }
                                }
                            }
                            item(key = "comp_clock_ocr_sync") {
                                TvosSheetChoiceRow(
                                    title = if (ocrSyncState.isScanning) {
                                        ocrSyncState.stageLabel.ifBlank { "Đang quét đồng hồ trận đấu (OCR)…" }
                                    } else {
                                        "Tự khớp theo đồng hồ trận đấu (Quét OCR)"
                                    },
                                    subtitle = when {
                                        ocrSyncState.isScanning ->
                                            "Đọc 3 khung hình ở cả Hình & Tiếng để tự tính độ lệch giây · Nhấn OK/BACK để hủy"
                                        !ocrSyncState.lastResultSummary.isNullOrBlank() ->
                                            ocrSyncState.lastResultSummary!!
                                        else ->
                                            "Quét đồng hồ MM:SS trên 2 nguồn (hỗ trợ lệch tới 3 phút, VD: Hình 15:20 · Tiếng 16:05 → tự lùi tiếng 45s)"
                                    },
                                    selected = ocrSyncState.isScanning,
                                    leadingIcon = Icons.Default.Sync,
                                    leftTarget = activeTabFocusRequester,
                                    onClick = onTriggerClockOcrSync
                                )
                            }
                            if (companionState.candidateStreamCount > 1) {
                                item(key = "comp_cycle_blv_room") {
                                    TvosSheetValueRow(
                                        title = "Đổi phòng BLV / Link tiếng (${companionState.activeCandidateIndex + 1}/${companionState.candidateStreamCount})",
                                        subtitle = "Đổi BLV khác của ${companionState.activeOption?.broadcasterLabel.orEmpty()} mà không tải lại luồng hình",
                                        valueLabel = companionState.activeStreamName.ifBlank { "Link #${companionState.activeCandidateIndex + 1}" }.take(24),
                                        leftTarget = activeTabFocusRequester,
                                        onCycle = onCycleCompanionBlvStream
                                    )
                                }
                            }
                            item(key = "comp_ambient_mix") {
                                TvosSheetValueRow(
                                    title = "Pha âm thanh sân gốc",
                                    subtitle = "Nên giữ 0% để tránh vang tiếng; chỉ bật 15% khi tiếng gốc sạch không có BLV",
                                    valueLabel = LiveSyncMath.ambientMixLabel(companionState.ambientMixRatio),
                                    leftTarget = activeTabFocusRequester,
                                    onCycle = onCycleCompanionAmbientMix
                                )
                            }
                            if ((companionState.activeOption?.sourceServerIndex ?: -1) >= 0) {
                                item(key = "comp_swap") {
                                    TvosSheetChoiceRow(
                                        title = "Hoán đổi Hình ↔ Tiếng",
                                        subtitle = "Chuyển hình sang ${companionState.activeOption?.broadcasterLabel.orEmpty()} và lấy tiếng từ ${companionState.videoBroadcasterLabel}",
                                        selected = false,
                                        leadingIcon = Icons.Default.SwapHoriz,
                                        leftTarget = activeTabFocusRequester,
                                        onClick = onSwapVideoAndAudioBroadcaster
                                    )
                                }
                            }
                        }

                        // Broadcaster filter pills: pick directly from Gà Vàng / Xôi Lạc / Xôi Chè / Sút Bóng / Cola TV
                        item(key = "comp_broadcaster_filters") {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                itemsIndexed(filterPills, key = { _, p -> "flt_${p.first}" }) { pIdx, (key, label) ->
                                    TvosSheetOptionPill(
                                        label = label,
                                        selected = key == activeFilter,
                                        modifier = Modifier
                                            .then(
                                                if (!companionState.isActive && pIdx == 0) {
                                                    Modifier.focusRequester(firstRightFocus)
                                                } else Modifier
                                            )
                                            .then(
                                                if (pIdx == 0) {
                                                    Modifier.focusProperties { left = activeTabFocusRequester }
                                                } else Modifier
                                            ),
                                        onClick = { selectedBroadcasterFilter = key }
                                    )
                                }
                                item(key = "flt_refresh") {
                                    TvosSheetOptionPill(
                                        label = if (isSearchingSiblingAudio) "Đang tải…" else "↻ Tải lại",
                                        selected = false,
                                        onClick = { if (!isSearchingSiblingAudio) onRefreshCompanionCatalog() }
                                    )
                                }
                            }
                        }

                        itemsIndexed(visibleOptions, key = { _, opt -> opt.id }) { _, opt ->
                            val isSelected = if (opt.isOriginal) {
                                !companionState.isActive
                            } else {
                                companionState.activeOption?.id == opt.id
                            }
                            val subtitleText = when {
                                isSelected && !opt.isOriginal && companionState.phase == CompanionPhase.RESOLVING ->
                                    "Đang kết nối luồng âm thanh BLV…"
                                isSelected && !opt.isOriginal && companionState.phase == CompanionPhase.BUFFERING ->
                                    companionState.statusNote ?: "Đang đệm âm thanh · giữ tiếng gốc cho tới khi sẵn sàng"
                                isSelected && !opt.isOriginal && companionState.phase == CompanionPhase.DEGRADED ->
                                    "Luồng BLV đang lag · tạm phát tiếng gốc tự động"
                                isSelected && !opt.isOriginal ->
                                    "Đang phát (Audio-only, 0 video decoder) · ${companionState.syncLabel}"
                                else -> opt.subtitle
                            }
                            TvosSheetChoiceRow(
                                title = opt.displayTitle,
                                subtitle = subtitleText,
                                selected = isSelected,
                                leadingIcon = if (opt.isOriginal) null else Icons.Default.Headphones,
                                leftTarget = activeTabFocusRequester,
                                onClick = { onSelectCompanionOption(opt) }
                            )
                        }

                        if (isSearchingSiblingAudio) {
                            item(key = "comp_searching") {
                                Text(
                                    text = "Đang tải danh sách BLV Việt từ Gà Vàng, Xôi Lạc, Xôi Chè, Sút Bóng, Cola TV…",
                                    color = CinemaTextMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        } else if (otherOptions.isEmpty()) {
                            item(key = "comp_none_found") {
                                Text(
                                    text = "Chưa tải được trận nào từ Gà Vàng / Xôi Lạc / Xôi Chè / Sút Bóng. Bấm \"↻ Tải lại\" ở hàng trên để thử lại.",
                                    color = CinemaTextMuted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                TvosPlayerSheet.SUBTITLES -> {
                    val activeSubs = streams.getOrNull(activeStreamIndex)?.subtitles.orEmpty()
                    val aiProgressNote = when {
                        aiStatus.isDiscoveringOrLoading -> "Đang tìm & nạp phụ đề gốc…"
                        aiStatus.totalCues > 0 && aiStatus.translatedCues < aiStatus.totalCues ->
                            "Đang dịch AI ${aiStatus.progressPercent}% (${aiStatus.translatedCues}/${aiStatus.totalCues} câu)"
                        aiStatus.totalCues > 0 ->
                            "Đã sẵn sàng 100% (${aiStatus.totalCues} câu)"
                        else -> null
                    }
                    val offsetLabel = if (subtitleOffsetMs == 0L) {
                        "Chuẩn 0.0s"
                    } else {
                        String.format(Locale.US, "%+.1fs", subtitleOffsetMs / 1000.0)
                    }
                    val scaleIdx = PLAYER_SUBTITLE_SCALES.indexOfFirst {
                        kotlin.math.abs(it.first - subtitleScale) < 0.06f
                    }.takeIf { it >= 0 } ?: 1
                    val currentScaleLabel = PLAYER_SUBTITLE_SCALES[scaleIdx].second

                    val dubSubtitleDesc = when {
                        aiDubbingMode == AiDubbingMode.OFF ->
                            "Tự đọc thuyết minh Tiếng Việt + hạ tiếng phim gốc êm ái (nhấn OK đổi giọng)"
                        dubStatus.relayOnline ->
                            "${dubStatus.engineLabel} · Đã nạp sẵn ${dubStatus.prefetchedCount} câu đọc mượt"
                        dubStatus.engineLabel.isNotBlank() ->
                            "${dubStatus.engineLabel} · Đang tự động thuyết minh theo lời thoại phim"
                        else ->
                            "Đang chuẩn bị giọng đọc thuyết minh Tiếng Việt…"
                    }

                    LazyColumn(
                        state = subtitleListState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (!isLiveSport) {
                            item(key = "dub_mode_cycle") {
                                TvosSheetValueRow(
                                    title = "Thuyết minh AI tự động",
                                    subtitle = dubSubtitleDesc,
                                    valueLabel = aiDubbingMode.label,
                                    leftTarget = activeTabFocusRequester,
                                    modifier = Modifier.focusRequester(firstRightFocus),
                                    onCycle = { onSelectAiDubbingMode(aiDubbingMode.next()) }
                                )
                            }
                            if (aiDubbingMode != AiDubbingMode.OFF) {
                                item(key = "dub_duck_cycle") {
                                    TvosSheetValueRow(
                                        title = "Âm lượng phim gốc khi thuyết minh",
                                        subtitle = "Tự hạ nhẹ âm thanh gốc lúc giọng đọc vang lên và tăng lại êm ái",
                                        valueLabel = aiDubbingDuckLevel.label,
                                        leftTarget = activeTabFocusRequester,
                                        onCycle = { onSelectAiDubbingDuckLevel(aiDubbingDuckLevel.next()) }
                                    )
                                }
                            }
                        }
                        item(key = "sub_off") {
                            TvosSheetChoiceRow(
                                title = "Tắt phụ đề",
                                subtitle = if (aiDubbingMode != AiDubbingMode.OFF) {
                                    "Ẩn chữ trên màn hình nhưng vẫn giữ giọng thuyết minh AI"
                                } else {
                                    "Ẩn phụ đề tức thì (0ms, không tải lại video)"
                                },
                                selected = !subtitlesEnabled,
                                leftTarget = activeTabFocusRequester,
                                modifier = if (isLiveSport) Modifier.focusRequester(firstRightFocus) else Modifier,
                                onClick = { onToggleSubtitles(false, 0) }
                            )
                        }
                        item(key = "sub_ai_vi") {
                            val isSel = subtitlesEnabled && aiDisplayMode == AiSubDisplayMode.VI_ONLY
                            TvosSheetChoiceRow(
                                title = AiSubDisplayMode.VI_ONLY.label,
                                subtitle = if (isSel && aiProgressNote != null) aiProgressNote else AiSubDisplayMode.VI_ONLY.subtitle,
                                selected = isSel,
                                leftTarget = activeTabFocusRequester,
                                onClick = { onSelectAiSubMode(AiSubDisplayMode.VI_ONLY) }
                            )
                        }
                        item(key = "sub_ai_bilingual") {
                            val isSel = subtitlesEnabled && aiDisplayMode == AiSubDisplayMode.BILINGUAL
                            TvosSheetChoiceRow(
                                title = AiSubDisplayMode.BILINGUAL.label,
                                subtitle = if (isSel && aiProgressNote != null) aiProgressNote else AiSubDisplayMode.BILINGUAL.subtitle,
                                selected = isSel,
                                leftTarget = activeTabFocusRequester,
                                onClick = { onSelectAiSubMode(AiSubDisplayMode.BILINGUAL) }
                            )
                        }
                        if (activeSubs.isNotEmpty()) {
                            val safeSubIdx = selectedSubtitleIdx.coerceIn(0, activeSubs.lastIndex)
                            itemsIndexed(activeSubs, key = { idx, s -> "ext_${idx}_${s.url}" }) { idx, sub ->
                                val isSel = subtitlesEnabled && aiDisplayMode == null && selectedEmbeddedTextId == null && idx == safeSubIdx
                                TvosSheetChoiceRow(
                                    title = sub.label,
                                    subtitle = "${sub.language.uppercase()} · Nạp tức thì không tải lại video",
                                    selected = isSel,
                                    leftTarget = activeTabFocusRequester,
                                    onClick = { onToggleSubtitles(true, idx) }
                                )
                            }
                        }
                        if (embeddedTextTracks.isNotEmpty()) {
                            itemsIndexed(embeddedTextTracks, key = { _, t -> t.id }) { _, emb ->
                                val isSel = subtitlesEnabled && aiDisplayMode == null && (selectedEmbeddedTextId == emb.id || (activeSubs.isEmpty() && emb.selected))
                                TvosSheetChoiceRow(
                                    title = emb.label,
                                    subtitle = "Phụ đề nhúng sẵn trong luồng video",
                                    selected = isSel,
                                    leftTarget = activeTabFocusRequester,
                                    onClick = { onSelectEmbeddedText(emb) }
                                )
                            }
                        } else if (activeSubs.isEmpty()) {
                            item(key = "sub_embedded") {
                                val isSel = subtitlesEnabled && aiDisplayMode == null
                                TvosSheetChoiceRow(
                                    title = "Phụ đề tích hợp gốc",
                                    subtitle = "Hiển thị nguyên bản phụ đề trong luồng video",
                                    selected = isSel,
                                    leftTarget = activeTabFocusRequester,
                                    onClick = { onSelectEmbeddedText(null) }
                                )
                            }
                        }
                        item(key = "sub_scale_cycle") {
                            TvosSheetValueRow(
                                title = "Cỡ chữ phụ đề",
                                subtitle = "Nhấn OK hoặc ▶ để đổi cỡ chữ trực tiếp",
                                valueLabel = currentScaleLabel,
                                leftTarget = activeTabFocusRequester,
                                onCycle = {
                                    val next = PLAYER_SUBTITLE_SCALES[(scaleIdx + 1) % PLAYER_SUBTITLE_SCALES.size]
                                    onSelectSubtitleScale(next.first, next.second)
                                }
                            )
                        }
                        item(key = "sub_sync_offset") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(SheetCardShape)
                                    .background(CinemaSurface.copy(alpha = 0.65f))
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Đồng bộ thời gian phụ đề",
                                        color = PureWhite,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Chỉnh sớm / trễ 0.5 giây khi phụ đề lệch khẩu hình",
                                        color = CinemaTextMuted,
                                        fontSize = 12.sp
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TvosSheetOptionPill(
                                        label = "-0.5s",
                                        selected = false,
                                        modifier = Modifier.focusProperties { left = activeTabFocusRequester },
                                        onClick = { onAdjustSubtitleOffset(-500L, false) }
                                    )
                                    TvosSheetOptionPill(
                                        label = offsetLabel,
                                        selected = subtitleOffsetMs != 0L,
                                        onClick = { onAdjustSubtitleOffset(0L, true) }
                                    )
                                    TvosSheetOptionPill(
                                        label = "+0.5s",
                                        selected = false,
                                        onClick = { onAdjustSubtitleOffset(500L, false) }
                                    )
                                }
                            }
                        }
                    }
                }

                TvosPlayerSheet.STREAMS -> {
                    val hasBenchmark = streams.size > 1 || payload.servers.size > 1
                    LazyColumn(
                        state = streamListState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (hasBenchmark) {
                            item(key = "stream_benchmark") {
                                TvosSheetChoiceRow(
                                    title = "Đo tốc độ tự động & Chọn nguồn mượt nhất",
                                    subtitle = "Đo băng thông song song và chuyển ngay tại phút đang xem",
                                    selected = false,
                                    leadingIcon = Icons.Default.Bolt,
                                    leftTarget = activeTabFocusRequester,
                                    modifier = Modifier.focusRequester(firstRightFocus),
                                    onClick = onBenchmarkStreams
                                )
                            }
                        }
                        if (payload.servers.size > 1) {
                            itemsIndexed(payload.servers, key = { idx, s -> "srv_${idx}_${s.serverName}" }) { idx, srv ->
                                val isSel = idx == serverIndex
                                TvosSheetChoiceRow(
                                    title = "Máy chủ: ${cleanPlayerServerName(srv.serverName)}",
                                    subtitle = if (isSel) {
                                        "${srv.episodes.size} ${if (isLiveSport) "luồng" else "tập"} · Đang sử dụng"
                                    } else {
                                        "${srv.episodes.size} ${if (isLiveSport) "luồng" else "tập"} · Nhấn OK để chuyển & giữ nguyên phút đang xem"
                                    },
                                    selected = isSel,
                                    leftTarget = activeTabFocusRequester,
                                    onClick = { onSelectServer(idx) }
                                )
                            }
                        }
                        itemsIndexed(streams, key = { idx, s -> "str_${idx}_${s.url}" }) { idx, stream ->
                            val isSel = idx == activeStreamIndex
                            TvosSheetChoiceRow(
                                title = stream.name,
                                subtitle = when {
                                    stream.isWebViewFallback -> "Trình phát Web dự phòng"
                                    stream.isDash -> "Luồng MPEG-DASH · Giữ vị trí đang xem"
                                    stream.isHls -> "Luồng HLS Native · Giữ vị trí đang xem"
                                    else -> "Luồng trực tiếp MP4 / MKV"
                                },
                                selected = isSel,
                                leftTarget = activeTabFocusRequester,
                                modifier = if (!hasBenchmark && idx == 0) Modifier.focusRequester(firstRightFocus) else Modifier,
                                onClick = { onSelectStream(idx) }
                            )
                        }
                    }
                }

                TvosPlayerSheet.OPTIONS -> {
                    val speeds = remember { listOf(1.0f, 1.25f, 1.5f, 2.0f, 0.5f, 0.75f) }
                    val sleepOptions = remember(isPureLive) {
                        if (isPureLive) {
                            SleepTimerOption.entries.filterNot { it.stopAtEndOfEpisode }
                        } else {
                            SleepTimerOption.entries
                        }
                    }

                    LazyColumn(
                        state = optionsListState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        item(key = "opt_upscale") {
                            TvosSheetValueRow(
                                title = "Nâng nét Video AI",
                                subtitle = "Tăng độ sắc nét phần cứng GPU cho phim & thể thao ở 60fps",
                                valueLabel = upscaleMode.label,
                                leftTarget = activeTabFocusRequester,
                                modifier = Modifier.focusRequester(firstRightFocus),
                                onCycle = { onSelectUpscaleMode(upscaleMode.next()) }
                            )
                        }
                        item(key = "opt_aspect") {
                            val scaleEntries = VideoScaleMode.entries
                            val curScaleIdx = scaleEntries.indexOf(scaleMode).coerceAtLeast(0)
                            TvosSheetValueRow(
                                title = "Tỉ lệ khung hình",
                                subtitle = "Tự động vừa màn hình 16:9 hoặc phóng đầy viền đen",
                                valueLabel = scaleMode.label,
                                leftTarget = activeTabFocusRequester,
                                onCycle = {
                                    onSelectScaleMode(scaleEntries[(curScaleIdx + 1) % scaleEntries.size])
                                }
                            )
                        }
                        item(key = "opt_dialogue_boost") {
                            TvosSheetValueRow(
                                title = "Tăng rõ lời thoại DSP",
                                subtitle = "Nâng dải âm giọng nói khi nhạc nền hoặc tiếng sân vận động lớn",
                                valueLabel = dialogueBoostMode.label,
                                leftTarget = activeTabFocusRequester,
                                onCycle = { onSelectDialogueBoostMode(dialogueBoostMode.next()) }
                            )
                        }
                        if (audioTracks.size > 1) {
                            item(key = "opt_audio") {
                                val activeAudioIdx = audioTracks.indexOfFirst { it.selected }.coerceAtLeast(0)
                                val activeAudio = audioTracks[activeAudioIdx]
                                TvosSheetValueRow(
                                    title = "Kênh âm thanh (${audioTracks.size} luồng)",
                                    subtitle = "Đổi thuyết minh / âm thanh gốc trực tiếp",
                                    valueLabel = activeAudio.label,
                                    leftTarget = activeTabFocusRequester,
                                    onCycle = {
                                        onSelectAudioTrack(audioTracks[(activeAudioIdx + 1) % audioTracks.size])
                                    }
                                )
                            }
                        }
                        item(key = "opt_sleep_timer") {
                            val sIdx = sleepOptions.indexOf(sleepTimerOption).coerceAtLeast(0)
                            TvosSheetValueRow(
                                title = "Hẹn giờ ngủ TV",
                                subtitle = "Tự động lưu tiến độ và dừng phát khi hết giờ",
                                valueLabel = sleepTimerOption.label,
                                leftTarget = activeTabFocusRequester,
                                onCycle = {
                                    onSelectSleepTimer(sleepOptions[(sIdx + 1) % sleepOptions.size])
                                }
                            )
                        }
                        if (!isPureLive) {
                            item(key = "opt_speed") {
                                val spIdx = speeds.indexOfFirst { kotlin.math.abs(it - playbackSpeed) < 0.03f }.coerceAtLeast(0)
                                TvosSheetValueRow(
                                    title = "Tốc độ phát",
                                    subtitle = "Tăng hoặc giảm tốc độ xem phim",
                                    valueLabel = if (playbackSpeed == 1.0f) "1.0x (Chuẩn)" else "${playbackSpeed}x",
                                    leftTarget = activeTabFocusRequester,
                                    onCycle = {
                                        onSelectSpeed(speeds[(spIdx + 1) % speeds.size])
                                    }
                                )
                            }
                        }
                        item(key = "opt_decoder") {
                            TvosSheetValueRow(
                                title = "Giải mã màu Video",
                                subtitle = "Bật SW nếu gặp phim Dolby Vision bị ám tím/xanh trên TV",
                                valueLabel = if (preferSoftwareDecoder) "Chống tím Dolby (SW)" else "Phần cứng (HW · Mượt)",
                                leftTarget = activeTabFocusRequester,
                                onCycle = { onToggleDecoder(!preferSoftwareDecoder) }
                            )
                        }
                        item(key = "opt_pip") {
                            TvosSheetChoiceRow(
                                title = "Thu nhỏ góc màn hình (PiP)",
                                subtitle = "Tiếp tục xem trong cửa sổ nhỏ khi duyệt nội dung khác",
                                selected = false,
                                leadingIcon = Icons.Default.PictureInPictureAlt,
                                leftTarget = activeTabFocusRequester,
                                onClick = onTriggerPip
                            )
                        }
                    }
                }

                TvosPlayerSheet.NONE -> Unit
            }
        }
    }
}

private fun episodesCountKey(payload: PlayerLaunchPayload, serverIndex: Int): Int =
    payload.servers.getOrNull(serverIndex)?.episodes?.size ?: 0

@Composable
private fun TvosSheetEpisodeCell(
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val bg = when {
        focused -> PureWhite
        selected -> PureWhite.copy(alpha = 0.20f)
        else -> CinemaSurface.copy(alpha = 0.72f)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .tvFocusScale(focused = focused, focusedScale = 1.03f)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(
                width = if (selected && !focused) 1.dp else 0.dp,
                color = if (selected && !focused) CinemaActiveRim else PureTransparent,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = if (focused) CinemaBackground else PureWhite,
            fontSize = 13.5.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Đang phát",
                tint = if (focused) CinemaBackground else PureWhite,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvosSheetChoiceRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    leadingIcon: ImageVector? = null,
    leftTarget: FocusRequester,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val bg = when {
        focused -> PureWhite
        selected -> PureWhite.copy(alpha = 0.18f)
        else -> CinemaSurface.copy(alpha = 0.68f)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .focusProperties { left = leftTarget }
            .tvFocusScale(focused = focused, focusedScale = 1.015f)
            .clip(SheetCardShape)
            .background(bg)
            .border(
                width = if (selected && !focused) 1.dp else 0.dp,
                color = if (selected && !focused) CinemaActiveRim else PureTransparent,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (focused) CinemaBackground else CinemaGold,
                    modifier = Modifier.size(17.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = if (focused) CinemaBackground else PureWhite,
                    fontSize = 14.5.sp,
                    fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = if (focused) CinemaBackground.copy(alpha = 0.72f) else CinemaTextMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (selected) {
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Đang chọn",
                tint = if (focused) CinemaBackground else PureWhite,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvosSheetValueRow(
    title: String,
    subtitle: String,
    valueLabel: String,
    leftTarget: FocusRequester,
    modifier: Modifier = Modifier,
    onCycle: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .focusProperties { left = leftTarget }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown &&
                    ev.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
                    ev.nativeKeyEvent.repeatCount == 0
                ) {
                    onCycle()
                    true
                } else {
                    false
                }
            }
            .tvFocusScale(focused = focused, focusedScale = 1.015f)
            .clip(SheetCardShape)
            .background(if (focused) PureWhite else CinemaSurface.copy(alpha = 0.68f))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onCycle)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = title,
                color = if (focused) CinemaBackground else PureWhite,
                fontSize = 14.5.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = if (focused) CinemaBackground.copy(alpha = 0.72f) else CinemaTextMuted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .clip(PillControlShape)
                .background(if (focused) CinemaBackground.copy(alpha = 0.12f) else CinemaGlassActive)
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text(
                text = "$valueLabel  ▸",
                color = if (focused) CinemaBackground else PureWhite,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TvosSheetOptionPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .tvFocusScale(focused = focused, focusedScale = 1.04f)
            .clip(PillControlShape)
            .background(
                when {
                    focused -> PureWhite
                    selected -> CinemaGlassActive
                    else -> CinemaGlassPill
                }
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = if (focused) CinemaBackground else PureWhite,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = label,
            color = when {
                focused -> CinemaBackground
                selected -> PureWhite
                else -> CinemaTextSecondary
            },
            fontSize = 12.5.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun TvosTransportIconButton(
    icon: ImageVector,
    contentDescription: String,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val size = if (primary) 44.dp else 36.dp
    val bg = when {
        focused -> PureWhite
        primary -> PureWhite.copy(alpha = 0.24f)
        else -> CinemaGlassPill
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .tvFocusScale(focused = focused, focusedScale = 1.08f)
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) CinemaBackground else PureWhite,
            modifier = Modifier.size(if (primary) 24.dp else 19.dp)
        )
    }
}

@Composable
private fun TvosTransportPillButton(
    label: String,
    icon: ImageVector? = null,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val bg = when {
        focused -> PureWhite
        emphasized -> PureWhite.copy(alpha = 0.24f)
        else -> CinemaGlassPill
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
            .tvFocusScale(focused = focused, focusedScale = 1.05f)
            .clip(PillControlShape)
            .background(bg)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (focused) CinemaBackground else CinemaTextPrimary,
                modifier = Modifier.size(15.dp)
            )
        }
        Text(
            text = label,
            color = if (focused) CinemaBackground else CinemaTextPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private val AiCaptionBoxShape = RoundedCornerShape(8.dp)
private val AiCaptionBgColor = androidx.compose.ui.graphics.Color(0xBD07080C)

@Composable
private fun AiSubtitleCaptionOverlay(
    exoPlayer: ExoPlayer,
    aiController: AiSubtitleController,
    displayMode: AiSubDisplayMode,
    textScale: Float,
    offsetMs: Long,
    elevatedForHud: Boolean,
    modifier: Modifier = Modifier
) {
    var activeCaption by remember { mutableStateOf<ActiveAiCaption?>(null) }

    LaunchedEffect(exoPlayer, aiController, displayMode, offsetMs) {
        while (true) {
            val pos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
            val shiftedPos = (pos - offsetMs).coerceAtLeast(0L)
            val next = aiController.getCaptionAt(shiftedPos, displayMode)
            if (next != activeCaption) {
                activeCaption = next
            }
            delay(150L)
        }
    }

    val cap = activeCaption ?: return
    val clampedScale = textScale.coerceIn(0.8f, 1.6f)
    val primarySize = (20.5f * clampedScale).sp
    val primaryLineHeight = (27f * clampedScale).sp
    val secondarySize = (15f * clampedScale).sp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 72.dp,
                end = 72.dp,
                bottom = if (elevatedForHud) 184.dp else 32.dp
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .clip(AiCaptionBoxShape)
                .background(AiCaptionBgColor)
                .padding(horizontal = 16.dp, vertical = 7.dp)
        ) {
            Text(
                text = cap.primaryVi,
                color = if (cap.isTranslatingNow) CinemaTextSecondary else PureWhite,
                fontSize = primarySize,
                lineHeight = primaryLineHeight,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            if (cap.secondaryOriginal.isNotBlank()) {
                Text(
                    text = cap.secondaryOriginal,
                    color = CinemaTextSecondary.copy(alpha = 0.85f),
                    fontSize = secondarySize,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
