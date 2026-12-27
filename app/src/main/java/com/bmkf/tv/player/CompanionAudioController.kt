package com.bmkf.tv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.bmkf.tv.data.livetv.ClearKeyDashManifestParser
import com.bmkf.tv.data.livetv.ClearKeyDrmHelper
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.StreamSource
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.repository.MovieRepository
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.min

/**
 * Shared MediaSource builder used by both the primary video player and the audio-only companion
 * player so headers (Referer/Origin/UA), TS-disguise stripping, and ClearKey MPEG-DASH DRM
 * stay 100% consistent.
 */
@UnstableApi
object SportMediaSourceFactory {
    fun build(
        source: StreamSource,
        isLiveSport: Boolean,
        liveTargetOffsetMs: Long = 8_000L,
        liveMaxOffsetMs: Long = 28_000L
    ): MediaSource {
        val okHttpFactory = OkHttpDataSource.Factory(HttpClient.okHttp).apply {
            val headers = HashMap<String, String>()
            headers["User-Agent"] = source.headers["User-Agent"] ?: HttpClient.DEFAULT_USER_AGENT
            source.headers.forEach { (k, v) -> headers[k] = v }
            setDefaultRequestProperties(headers)
        }
        val strippingFactory = TsDisguiseStrippingDataSource.Factory(okHttpFactory)
        val drmManager = ClearKeyDrmHelper.buildDrmSessionManager(source.clearKey)
        val mediaSourceFactory = DefaultMediaSourceFactory(strippingFactory).apply {
            if (drmManager != null) {
                setDrmSessionManagerProvider { drmManager }
            }
        }

        val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(source.url))
        val isDashStream = source.isDash || source.url.contains(".mpd", ignoreCase = true)
        if (isDashStream) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
        } else if (source.isHls || source.url.contains(".m3u8", ignoreCase = true)) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        if (isLiveSport) {
            mediaItemBuilder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(liveTargetOffsetMs.coerceIn(4_000L, 35_000L))
                    .setMinOffsetMs(3_500L)
                    .setMaxOffsetMs(liveMaxOffsetMs.coerceAtLeast(liveTargetOffsetMs + 8_000L))
                    .build()
            )
        }

        val mediaItem = mediaItemBuilder.build()
        return if (isDashStream && source.subtitles.isEmpty()) {
            DashMediaSource.Factory(okHttpFactory).apply {
                val ckSpec = source.clearKey
                if (ckSpec != null && ckSpec.isValid) {
                    setManifestParser(ClearKeyDashManifestParser(ckSpec))
                }
                if (drmManager != null) {
                    setDrmSessionManagerProvider { drmManager }
                }
            }.createMediaSource(mediaItem)
        } else {
            mediaSourceFactory.createMediaSource(mediaItem)
        }
    }
}

data class CompanionCapturedStrip(
    val topStrip: Bitmap,
    val bottomStrip: Bitmap? = null,
    val captureWallMs: Long,
    val timelineOffsetMs: Long = 0L,
    val isApproximateProbe: Boolean = false
) {
    fun recycleAll() {
        runCatching { topStrip.recycle() }
        runCatching { bottomStrip?.recycle() }
    }
}

/**
 * Software-only video renderer dedicated to brief scoreboard OCR snapshots.
 *
 * Critical fix for Android 9 TV boxes (Realtek RTD2851 / Amlogic S905X):
 * Standard [MediaCodecVideoRenderer] drops every 1080p software-decoded frame whose decode latency
 * exceeds 30ms past the audio clock, starving [ImageReader] of frames! This subclass disables
 * late-frame dropping whenever a snapshot frame is due (`needsFrameNow()`), then drops unneeded
 * intermediate frames between snapshots to keep CPU cool and audio underrun-free.
 */
@UnstableApi
internal class OcrSnapshotVideoRenderer(
    context: Context,
    eventHandler: Handler,
    videoRendererEventListener: VideoRendererEventListener
) : MediaCodecVideoRenderer(
    context,
    SoftwareOnlyVideoCodecSelector,
    /* allowedJoiningTimeMs = */ 3_000L,
    /* enableDecoderFallback = */ false,
    eventHandler,
    videoRendererEventListener,
    /* maxDroppedFramesToNotify = */ 15
) {
    @Volatile var captureActive: Boolean = false
    @Volatile var lastCapturedWallMs: Long = 0L
    @Volatile var captureSpacingMs: Long = 1_350L
    @Volatile private var lastForceAllowWallMs: Long = 0L

    private fun needsFrameNow(): Boolean {
        if (!captureActive) return false
        val now = SystemClock.elapsedRealtime()
        val last = lastCapturedWallMs
        val due = last == 0L || (now - last) >= (captureSpacingMs - 200L)
        if (!due) return false
        // Cap force-render bursts to at most 1 un-dropped window every 450ms so SW decode
        // can NEVER pin CPU for 10s if dark/black frames fail extraction!
        if (lastForceAllowWallMs != 0L && (now - lastForceAllowWallMs) in 120L..450L) {
            return false
        }
        if (lastForceAllowWallMs == 0L || (now - lastForceAllowWallMs) > 450L) {
            lastForceAllowWallMs = now
        }
        return true
    }

    override fun shouldDropOutputBuffer(
        earlyUs: Long,
        elapsedRealtimeUs: Long,
        isLastBuffer: Boolean
    ): Boolean {
        if (needsFrameNow()) return false
        return super.shouldDropOutputBuffer(earlyUs, elapsedRealtimeUs, isLastBuffer)
    }

    override fun shouldDropBuffersToKeyframe(
        earlyUs: Long,
        elapsedRealtimeUs: Long,
        isLastBuffer: Boolean
    ): Boolean {
        if (needsFrameNow()) return false
        return super.shouldDropBuffersToKeyframe(earlyUs, elapsedRealtimeUs, isLastBuffer)
    }
}

/**
 * Strict Google-software-only video codec selector used ONLY during scoreboard clock OCR snapshots.
 * Whitelists strictly `omx.google.*` and `c2.android.*` so vendor hardware decoders are NEVER touched.
 */
@UnstableApi
private object SoftwareOnlyVideoCodecSelector : MediaCodecSelector {
    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): MutableList<MediaCodecInfo> {
        if (requiresSecureDecoder) return mutableListOf()
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, false, false)
        return all.filter { info ->
            val n = info.name.lowercase()
            n.startsWith("omx.google.") || n.startsWith("c2.android.")
        }.toMutableList()
    }
}

/**
 * Companion [RenderersFactory] for Android 9 TV boxes (2 GB RAM):
 *  - Primary: single [MediaCodecAudioRenderer] wired to [PcmDelayAudioProcessor].
 *  - Standby: single software-only [OcrSnapshotVideoRenderer] (`enableDecoderFallback = false`)
 *    kept DISABLED (`C.TRACK_TYPE_VIDEO` disabled = 0 codec allocated, 0 MB RAM) during playback,
 *    and briefly enabled ONLY for ~4 s when user taps "Quét đồng hồ khớp tiếng (OCR)".
 */
@UnstableApi
private class CompanionRenderersFactory(
    private val context: Context,
    private val pcmDelayProcessor: PcmDelayAudioProcessor,
    private val onVideoRendererCreated: (OcrSnapshotVideoRenderer) -> Unit
) : RenderersFactory {
    @Suppress("DEPRECATION")
    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput
    ): Array<Renderer> {
        val audioSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(pcmDelayProcessor))
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(false)
            .build()
        val audioRenderer = MediaCodecAudioRenderer(
            context,
            MediaCodecSelector.DEFAULT,
            /* enableDecoderFallback = */ true,
            eventHandler,
            audioRendererEventListener,
            audioSink
        )
        val swVideoRenderer = OcrSnapshotVideoRenderer(
            context = context,
            eventHandler = eventHandler,
            videoRendererEventListener = videoRendererEventListener
        )
        onVideoRendererCreated(swVideoRenderer)
        return arrayOf(audioRenderer, swVideoRenderer)
    }
}

/**
 * Lightweight video-only software probe factory used ONLY on Hardware Sideband TV boxes
 * (e.g. Realtek RTD2851 VINATV 4K) where `PixelCopy` on `SurfaceView` returns all-black frames.
 * Zero audio renderer, zero AudioFocus, zero vendor hardware video decoders touched!
 */
@UnstableApi
private class ProbeVideoOnlyRenderersFactory(
    private val context: Context,
    private val onVideoRendererCreated: (OcrSnapshotVideoRenderer) -> Unit
) : RenderersFactory {
    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput
    ): Array<Renderer> {
        val swVideoRenderer = OcrSnapshotVideoRenderer(
            context = context,
            eventHandler = eventHandler,
            videoRendererEventListener = videoRendererEventListener
        )
        onVideoRendererCreated(swVideoRenderer)
        return arrayOf(swVideoRenderer)
    }
}

/**
 * Activity-scoped controller for Live Sport Split Audio ("Hình Đài A + Tiếng BLV Đài B").
 *
 * Hardened invariants (audited for Android 9 TV 2 GB RAM):
 *  - Single AudioFocus owner: main video player ALWAYS owns AudioFocus (`handleAudioFocus = true`);
 *    companion ALWAYS uses `handleAudioFocus = false` so companion buffering NEVER pauses/ducks main.
 *  - True per-stream generation isolation: companion player is recreated/listener-scoped per stream
 *    attempt with an immutable `boundGen` so stale callbacks from old streams can NEVER mutate new state.
 *  - PCM Priming Gate: main video stays 100% audible until `pcmDelayProcessor.isPrimed == true`
 *    (even when starting with a remembered `+4.5s` delay or after a mid-stream ad format change!).
 *  - Transactional video delay: coalesces rapid D-pad adjustments (450 ms debounce), tracks exact
 *    elapsed hold time on cancel, restores live edge on stop/fail/switch, and never overrides user pause.
 */
@UnstableApi
class CompanionAudioController(
    private val appContext: Context,
    private val dialogueBoostController: DialogueBoostController,
    private val onToast: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val offsetMemory = BroadcasterPairOffsetMemory()

    private val pcmDelayProcessor = PcmDelayAudioProcessor(
        onFormatOrFlushChanged = {
            scope.launch { onProcessorFormatOrFlushChanged() }
        }
    )

    private val _state = MutableStateFlow(CompanionAudioUiState())
    val state: StateFlow<CompanionAudioUiState> = _state.asStateFlow()

    val currentAudioSessionId: Int
        get() = companionPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET

    val currentGenerationId: Long
        get() = generationId

    val maxSupportedAudioDelayMs: Long
        get() = pcmDelayProcessor.maxSupportedDelayMs.toLong().coerceIn(0L, LiveSyncMath.MAX_OFFSET_MS)

    val recordedHistoryMs: Long
        get() = pcmDelayProcessor.historyMs.toLong()

    val isMainVideoSeekable: Boolean
        get() = runCatching { mainPlayer?.isCurrentMediaItemSeekable ?: false }.getOrDefault(false)

    private var mainPlayer: ExoPlayer? = null
    private var currentMainStreamSource: StreamSource? = null
    private var companionPlayer: ExoPlayer? = null
    private var companionTrackSelector: DefaultTrackSelector? = null
    private var companionSwVideoRenderer: OcrSnapshotVideoRenderer? = null
    private var companionListener: Player.Listener? = null

    private var generationId: Long = 0L
    private var currentVideoBroadcasterKey: String = ""
    private var currentVideoBroadcasterLabel: String = ""
    private var candidateStreams: List<StreamSource> = emptyList()
    private var candidateIndex: Int = 0
    private var retryCount: Int = 0
    private var hasEverPlayedInGeneration: Boolean = false
    private var pausedAtMs: Long = 0L
    private var userExplicitlyPausedMain: Boolean = false
    private var activeHoldStartMs: Long = 0L
    private var activeHoldBaseAppliedMs: Long = 0L
    @Volatile
    private var isCapturingOcrVideo: Boolean = false
    @Volatile
    private var ocrVideoCaptureFailed: Boolean = false
    @Volatile
    private var playbackDiscontinuityCount: Long = 0L

    val currentDiscontinuityCount: Long
        get() = playbackDiscontinuityCount

    private var resolveJob: Job? = null
    private var primingWaitJob: Job? = null
    private var bufferWatchdogJob: Job? = null
    private var degradedGiveUpJob: Job? = null
    private var recoveryHoldJob: Job? = null
    private var crossfadeJob: Job? = null
    private var videoDelayDebounceJob: Job? = null
    private var videoHoldJob: Job? = null
    private var videoCatchUpJob: Job? = null

    private val mediaAudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    fun attachMainPlayer(
        player: ExoPlayer,
        videoBroadcasterKey: String,
        videoBroadcasterLabel: String
    ) {
        mainPlayer = player
        currentVideoBroadcasterKey = videoBroadcasterKey
        currentVideoBroadcasterLabel = videoBroadcasterLabel
        _state.value = _state.value.copy(videoBroadcasterLabel = videoBroadcasterLabel)
        applyCurrentVolumeImmediate()
    }

    fun setCurrentMainStreamSource(source: StreamSource?) {
        currentMainStreamSource = source
    }

    /**
     * Activates a companion audio source (e.g. Xôi Lạc BLV while watching Gà Vàng video).
     * Pass [explicitInitialOffsetMs] when swapping Video ↔ Audio so the sign flips (`-oldOffset`).
     */
    fun selectOption(
        option: CompanionAudioOption,
        repository: MovieRepository,
        movieDetail: MovieDetail,
        explicitInitialOffsetMs: Long? = null
    ) {
        if (option.isOriginal) {
            stopAndRestoreOriginal(toastMessage = "Đã quay về tiếng gốc của luồng hình")
            return
        }

        val previousAppliedVideoDelay = _state.value.appliedVideoDelayMs
        val myGen = ++generationId
        cancelAllAsyncJobs()
        cancelVideoHoldAndCatchUp()
        releaseCompanionPlayerOnly()
        if (previousAppliedVideoDelay > 0L) {
            restoreMainVideoLiveEdge()
        }

        hasEverPlayedInGeneration = false
        retryCount = 0
        candidateIndex = 0
        candidateStreams = emptyList()

        val initialOffset = LiveSyncMath.clampOffset(
            explicitInitialOffsetMs
                ?: offsetMemory.get(currentVideoBroadcasterKey, option.broadcasterKey)
                ?: 0L
        )
        pcmDelayProcessor.setDelayMs(LiveSyncMath.audioDelayForOffset(initialOffset).toInt())

        _state.value = CompanionAudioUiState(
            phase = CompanionPhase.RESOLVING,
            activeOption = option,
            videoBroadcasterLabel = currentVideoBroadcasterLabel,
            offsetMs = initialOffset,
            appliedVideoDelayMs = 0L,
            ambientMixRatio = _state.value.ambientMixRatio,
            statusNote = "Đang kết nối tiếng ${option.broadcasterLabel}…"
        )
        applyCurrentVolumeImmediate()

        resolveJob = scope.launch {
            val resolved: List<StreamSource> = if (option.directStream != null) {
                listOf(option.directStream)
            } else if (option.episodeItem != null) {
                withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                    runCatching { repository.resolveStreams(option.episodeItem, movieDetail) }
                        .getOrDefault(emptyList())
                }.orEmpty()
            } else {
                emptyList()
            }

            if (myGen != generationId) return@launch

            val playable = resolved
                .filter { !it.isWebViewFallback && it.url.isNotBlank() }
                .sortedWith(
                    compareBy<StreamSource> {
                        when {
                            it.isDash || it.url.contains(".mpd", true) -> 0
                            it.isHls || it.url.contains(".m3u8", true) -> 1
                            else -> 2
                        }
                    }
                )

            if (playable.isEmpty()) {
                failCompanion("Không tìm thấy luồng âm thanh khả dụng từ ${option.broadcasterLabel}")
                return@launch
            }

            candidateStreams = playable
            candidateIndex = 0
            retryCount = 0
            _state.value = _state.value.copy(
                activeStreamName = playable[0].name,
                activeCandidateIndex = 0,
                candidateStreamCount = playable.size
            )
            startCompanionStream(myGen, playable[0])
        }
    }

    /**
     * Cycles to the next BLV room / audio link within the currently active companion broadcaster
     * (e.g. BLV Giàng A Phò -> BLV Batman on Xôi Lạc) without interrupting the primary video stream.
     */
    fun cycleCandidateStream() {
        val cur = _state.value
        if (!cur.isActive || candidateStreams.size <= 1) return
        val myGen = ++generationId
        val nextIdx = (candidateIndex + 1) % candidateStreams.size
        candidateIndex = nextIdx
        retryCount = 0
        val chosen = candidateStreams[nextIdx]
        _state.value = cur.copy(
            phase = CompanionPhase.BUFFERING,
            activeStreamName = chosen.name,
            activeCandidateIndex = nextIdx,
            candidateStreamCount = candidateStreams.size,
            statusNote = "Đang đổi phòng BLV: ${chosen.name}…"
        )
        startCompanionStream(myGen, chosen)
        onToast("Đổi tiếng BLV (${nextIdx + 1}/${candidateStreams.size}): ${chosen.name.take(28)}")
    }

    fun stopAndRestoreOriginal(toastMessage: String? = null) {
        val previousVideoDelay = _state.value.appliedVideoDelayMs
        generationId++
        cancelAllAsyncJobs()
        cancelVideoHoldAndCatchUp()
        hasEverPlayedInGeneration = false
        candidateStreams = emptyList()
        pcmDelayProcessor.setDelayMs(0)
        releaseCompanionPlayerOnly()

        if (previousVideoDelay > 0L) {
            restoreMainVideoLiveEdge()
        }

        _state.value = CompanionAudioUiState(
            phase = CompanionPhase.IDLE,
            activeOption = null,
            videoBroadcasterLabel = currentVideoBroadcasterLabel,
            offsetMs = 0L,
            appliedVideoDelayMs = 0L,
            ambientMixRatio = _state.value.ambientMixRatio
        )

        mainPlayer?.let { main ->
            runCatching { main.volume = 1.0f }
            runCatching { dialogueBoostController.onAudioSessionIdChanged(main.audioSessionId) }
        }

        if (!toastMessage.isNullOrBlank()) {
            onToast(toastMessage)
        }
    }

    fun adjustOffsetBy(deltaMs: Long) {
        val cur = _state.value
        if (!cur.isActive) return
        setOffsetMs(cur.offsetMs + deltaMs)
    }

    fun resetOffsetToZero() {
        val cur = _state.value
        if (!cur.isActive) return
        setOffsetMs(0L)
    }

    fun setOffsetMs(rawOffsetMs: Long) {
        val cur = _state.value
        if (!cur.isActive) return
        val maxAudioAllowed = pcmDelayProcessor.maxSupportedDelayMs.toLong()
            .coerceIn(0L, LiveSyncMath.MAX_OFFSET_MS)
        val clamped = LiveSyncMath.clampOffset(rawOffsetMs)
            .let { if (it > 0L) min(it, maxAudioAllowed) else it }
        val nextAudioDelay = LiveSyncMath.audioDelayForOffset(clamped)
        val nextVideoDelay = LiveSyncMath.videoDelayForOffset(clamped)

        // 1. Update Audio PCM delay ring instantaneously (works on HLS, DASH, and HTTP-FLV!)
        pcmDelayProcessor.setDelayMs(nextAudioDelay.toInt())

        // 2. Remember broadcaster pair offset for 3 hours
        cur.activeOption?.broadcasterKey?.let { audioKey ->
            offsetMemory.put(currentVideoBroadcasterKey, audioKey, clamped)
        }

        val cappedNote = if (rawOffsetMs > maxAudioAllowed && maxAudioAllowed < LiveSyncMath.MAX_OFFSET_MS) {
            "Giới hạn đệm tối đa ${maxAudioAllowed / 1000}s cho định dạng âm thanh này"
        } else null

        val needsAudioPriming = nextAudioDelay > 0L && !pcmDelayProcessor.isPrimed
        val nextPhase = if (needsAudioPriming && cur.phase == CompanionPhase.PLAYING) {
            CompanionPhase.BUFFERING
        } else {
            cur.phase
        }

        _state.value = cur.copy(
            phase = nextPhase,
            offsetMs = clamped,
            rebufferDriftWarning = false,
            passthroughUnsupported = nextAudioDelay > 0L && !pcmDelayProcessor.isFormatSupported,
            statusNote = cappedNote ?: if (needsAudioPriming) {
                val remainSec = (((nextAudioDelay - pcmDelayProcessor.historyMs).coerceAtLeast(0L) + 999L) / 1000L).toInt()
                "Đang ghi đệm lùi tiếng (còn ${remainSec}s) · tạm giữ tiếng gốc"
            } else {
                cur.statusNote
            }
        )

        // If user/OCR jumped audio delay beyond recorded history tape, temporarily keep original audio
        // audible with live countdown instead of outputting silence while priming!
        if (needsAudioPriming && companionPlayer?.playbackState == Player.STATE_READY) {
            applyCurrentVolumeImmediate()
            waitForPcmPrimedThenPromote(generationId, wasFirstStart = false, markDriftWarning = false)
        } else if (!needsAudioPriming && cur.phase == CompanionPhase.BUFFERING && companionPlayer?.playbackState == Player.STATE_READY) {
            promoteCompanionToPlaying(generationId, wasFirstStart = false, markDriftWarning = false)
        }

        // 3. Coalesce rapid D-pad taps before executing Video seek / pause-hold transaction!
        scheduleCoalescedVideoDelay(nextVideoDelay)
    }

    fun cycleAmbientMix(): Float {
        val cur = _state.value
        val next = LiveSyncMath.nextAmbientMixRatio(cur.ambientMixRatio)
        _state.value = cur.copy(ambientMixRatio = next)
        applyCurrentVolumeImmediate()
        return next
    }

    fun cancelActiveVideoHoldIfAny(): Boolean {
        if (videoHoldJob?.isActive != true) return false
        val elapsedHeld = if (activeHoldStartMs > 0L) {
            (System.currentTimeMillis() - activeHoldStartMs).coerceAtLeast(0L)
        } else 0L
        videoHoldJob?.cancel()
        videoHoldJob = null
        activeHoldStartMs = 0L

        val actualVideoDelay = LiveSyncMath.clampOffset(-(activeHoldBaseAppliedMs + elapsedHeld))
        val reconciledApplied = LiveSyncMath.videoDelayForOffset(actualVideoDelay)
        if (!userExplicitlyPausedMain) {
            runCatching { mainPlayer?.play() }
        }
        _state.value = _state.value.copy(
            offsetMs = actualVideoDelay,
            appliedVideoDelayMs = reconciledApplied,
            videoHoldRemainingSec = 0,
            statusNote = "Đã dừng giữ hình · ${LiveSyncMath.formatOffsetLabel(actualVideoDelay)}"
        )
        return true
    }

    /**
     * Driven by `Player.Listener.onPlayWhenReadyChanged` (NOT `isPlaying`), so transient main
     * video BUFFERING never stalls companion audio, while true user Pause / Focus-loss pauses both.
     */
    fun onMainPlayWhenReadyChanged(playWhenReady: Boolean) {
        if (videoHoldJob?.isActive == true && !playWhenReady) {
            // Intentional pause caused by our own video sync hold — keep companion running!
            return
        }
        userExplicitlyPausedMain = !playWhenReady
        val comp = companionPlayer ?: return
        if (!_state.value.isActive) return

        if (!playWhenReady) {
            pausedAtMs = System.currentTimeMillis()
            cancelVideoHoldAndCatchUp()
            runCatching { comp.playWhenReady = false }
        } else {
            val pausedDur = if (pausedAtMs > 0L) System.currentTimeMillis() - pausedAtMs else 0L
            pausedAtMs = 0L
            if (pausedDur > 30_000L && candidateStreams.isNotEmpty()) {
                val curStream = candidateStreams.getOrNull(candidateIndex)
                if (curStream != null) {
                    val myGen = generationId
                    _state.value = _state.value.copy(
                        rebufferDriftWarning = true,
                        statusNote = "Vừa nối lại sau tạm dừng dài · bấm ◀/▶ nếu lệch"
                    )
                    startCompanionStream(myGen, curStream)
                    return
                }
            }
            runCatching { comp.playWhenReady = true }
        }
    }

    fun onActivityStop(isInPipMode: Boolean) {
        if (isInPipMode) return
        cancelVideoHoldAndCatchUp()
        runCatching { companionPlayer?.playWhenReady = false }
    }

    fun onActivityResume() {
        val cur = _state.value
        if (cur.isActive && !userExplicitlyPausedMain && mainPlayer?.playWhenReady == true) {
            runCatching { companionPlayer?.playWhenReady = true }
        }
    }

    fun onMatchChanged() {
        currentMainStreamSource = null
        if (_state.value.activeOption != null) {
            stopAndRestoreOriginal(toastMessage = null)
        }
    }

    fun onDubbingVolumeRequest(dubbingActive: Boolean, requestedMainVolume: Float) {
        crossfadeJob?.cancel()
        val decision = resolveVolumeDecision(dubbingActive, requestedMainVolume)
        runCatching { mainPlayer?.volume = decision.mainVideoVolume }
        runCatching { companionPlayer?.volume = decision.companionAudioVolume }
    }

    /**
     * Checks preconditions (including companion video track + SW codec availability) before OCR scan.
     * Returns `null` if ready, or a clear Vietnamese reason if not ready.
     */
    fun checkClockSyncPreconditions(): String? {
        val cur = _state.value
        if (!cur.isActive) {
            return "Hãy chọn 1 đài BLV khác trước khi quét đồng hồ khớp tiếng"
        }
        if (cur.phase != CompanionPhase.PLAYING && cur.phase != CompanionPhase.BUFFERING) {
            return "Hãy đợi tiếng BLV phát ổn định rồi mới quét đồng hồ"
        }
        if (videoHoldJob?.isActive == true || videoCatchUpJob?.isActive == true) {
            return "Đang giữ/đẩy hình để đồng bộ, đợi xong rồi quét lại"
        }
        val main = mainPlayer
        if (main == null || !runCatching { main.isPlaying }.getOrDefault(false)) {
            return "Luồng hình đang tạm dừng hoặc đang tải"
        }
        val comp = companionPlayer
        if (comp == null || !runCatching { comp.playbackState == Player.STATE_READY }.getOrDefault(false)) {
            return "Luồng tiếng BLV đang kết nối hoặc đang tải lại"
        }
        // Preflight: verify companion stream actually has a non-DRM video track decodable by Google SW codec
        val videoMime = findDecodableVideoMime(comp)
            ?: return "Luồng tiếng BLV này không có hình đồng hồ hỗ trợ giải mã mềm — hãy chỉnh nhanh +10s / ◀ ▶"
        val swDecoders = runCatching {
            SoftwareOnlyVideoCodecSelector.getDecoderInfos(videoMime, false, false)
        }.getOrDefault(emptyList())
        if (swDecoders.isEmpty()) {
            return "Thiết bị không có bộ giải mã mềm cho $videoMime — hãy chỉnh nhanh +10s / ◀ ▶"
        }
        return null
    }

    private fun findDecodableVideoMime(player: ExoPlayer): String? {
        val tracks = runCatching { player.currentTracks }.getOrNull() ?: return null
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO) continue
            for (i in 0 until group.length) {
                val fmt = group.getTrackFormat(i)
                if (fmt.drmInitData != null) continue
                val mime = fmt.sampleMimeType ?: continue
                if (mime.startsWith("video/", ignoreCase = true)) {
                    return mime
                }
            }
        }
        return null
    }

    private fun estimateLiveEdgeLagMs(player: ExoPlayer): Long? {
        val liveOffset = runCatching { player.currentLiveOffset }.getOrDefault(C.TIME_UNSET)
        if (liveOffset != C.TIME_UNSET && liveOffset in 0L..600_000L) {
            return liveOffset
        }
        val isDynamic = runCatching { player.isCurrentMediaItemDynamic }.getOrDefault(false)
        val dur = runCatching { player.duration }.getOrDefault(C.TIME_UNSET)
        val pos = runCatching { player.currentPosition }.getOrDefault(C.TIME_UNSET)
        if (isDynamic && dur != C.TIME_UNSET && dur > 0L && pos != C.TIME_UNSET && pos >= 0L && dur >= pos) {
            val lag = dur - pos
            if (lag in 0L..600_000L) return lag
        }
        return null
    }

    private fun pickVideoDimensions(player: ExoPlayer): Pair<Int, Int> {
        val tracks = runCatching { player.currentTracks }.getOrNull()
        if (tracks != null) {
            var bestW = 0
            var bestH = 0
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_VIDEO) continue
                for (i in 0 until group.length) {
                    val fmt = group.getTrackFormat(i)
                    if (fmt.width > 0 && fmt.height > 0) {
                        if (bestW == 0 || (fmt.width <= 1280 && fmt.width > bestW)) {
                            bestW = fmt.width
                            bestH = fmt.height
                        }
                    }
                }
            }
            if (bestW > 0 && bestH > 0) {
                return bestW.coerceIn(320, 1280) to bestH.coerceIn(180, 720)
            }
        }
        return 1280 to 720
    }

    /**
     * Fallback video-A software snapshot capture for Hardware Sideband TV boxes (e.g. Realtek RTD2851
     * VINATV 4K) where `PixelCopy` on `SurfaceView` returns all-black `[0,0,0]`.
     *
     * Runs a temporary, video-only, strict-SW ExoPlayer (0 AudioTrack, 0 vendor HW decoder), reconciles
     * its live-edge lag against `mainPlayer`, and tears down completely BEFORE companion B capture starts.
     */
    suspend fun captureMainVideoSoftwareSnapshots(
        expectedGeneration: Long,
        targetCount: Int = 3,
        spacingMs: Long = 1_350L,
        timeoutMs: Long = 10_500L
    ): List<CompanionCapturedStrip> {
        val source = currentMainStreamSource ?: return emptyList()
        val main = mainPlayer ?: return emptyList()
        if (expectedGeneration != generationId) return emptyList()

        val handlerThread = HandlerThread("bmk-clock-ocr-main-probe").apply { start() }
        val captureHandler = Handler(handlerThread.looper)
        val (imgW, imgH) = pickVideoDimensions(main)
        val imageReader = ImageReader.newInstance(imgW, imgH, ImageFormat.YUV_420_888, 3)
        val readerLock = Any()
        var readerClosed = false
        val captured = ArrayList<CompanionCapturedStrip>(targetCount)
        val doneSignal = CompletableDeferred<Unit>()
        var lastCaptureWallMs = 0L
        var deliveredToCaller = false
        var probePlayer: ExoPlayer? = null
        val probeRendererRef = AtomicReference<OcrSnapshotVideoRenderer?>(null)
        val probeFailed = AtomicBoolean(false)

        Log.i(OCR_LOG_TAG, "Main SW probe start: ${imgW}x${imgH} (isHls=${source.isHls}, isDash=${source.isDash})")

        imageReader.setOnImageAvailableListener({ reader ->
            val img = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                synchronized(readerLock) {
                    if (readerClosed || doneSignal.isCompleted || probeFailed.get() || expectedGeneration != generationId) {
                        return@setOnImageAvailableListener
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (lastCaptureWallMs != 0L && now - lastCaptureWallMs < spacingMs - 140L) {
                        return@setOnImageAvailableListener
                    }
                    val strips = extractTopAndBottomStripsFromYuv(img)
                    if (strips == null) {
                        probeRendererRef.get()?.lastCapturedWallMs = now - (spacingMs / 2L)
                        return@setOnImageAvailableListener
                    }
                    lastCaptureWallMs = now
                    probeRendererRef.get()?.lastCapturedWallMs = now
                    captured += CompanionCapturedStrip(
                        topStrip = strips.first,
                        bottomStrip = strips.second,
                        captureWallMs = now,
                        timelineOffsetMs = 0L,
                        isApproximateProbe = false
                    )
                    if (captured.size >= targetCount) {
                        doneSignal.complete(Unit)
                    }
                }
            } finally {
                runCatching { img.close() }
            }
        }, captureHandler)

        return try {
            val started = withContext(Dispatchers.Main.immediate) {
                if (expectedGeneration != generationId || mainPlayer !== main) return@withContext false
                val factory = ProbeVideoOnlyRenderersFactory(appContext) { r ->
                    probeRendererRef.set(r)
                    r.captureSpacingMs = spacingMs
                    r.lastCapturedWallMs = 0L
                    r.captureActive = true
                }
                val selector = DefaultTrackSelector(appContext).apply {
                    setParameters(
                        buildUponParameters()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                            .setMaxVideoSize(1280, 720)
                            .setExceedVideoConstraintsIfNecessary(true)
                            .setExceedRendererCapabilitiesIfNecessary(false)
                            .build()
                    )
                }
                val loadControl = DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2_500, 6_000, 500, 1_000)
                    .setTargetBufferBytes(4 * 1024 * 1024)
                    .build()
                val probe = ExoPlayer.Builder(appContext, factory)
                    .setTrackSelector(selector)
                    .setLoadControl(loadControl)
                    .setAudioAttributes(mediaAudioAttributes, /* handleAudioFocus = */ false)
                    .build()
                probe.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(OCR_LOG_TAG, "Main SW probe error: ${error.errorCodeName}")
                        probeFailed.set(true)
                        doneSignal.complete(Unit)
                    }
                })
                probe.setVideoSurface(imageReader.surface)
                val mediaSource = SportMediaSourceFactory.build(
                    source = source,
                    isLiveSport = true,
                    liveTargetOffsetMs = 6_000L,
                    liveMaxOffsetMs = 20_000L
                )
                probe.setMediaSource(mediaSource)
                probe.prepare()
                probe.playWhenReady = true
                probePlayer = probe
                true
            }
            if (!started) return emptyList()

            withTimeoutOrNull(timeoutMs) { doneSignal.await() }

            // Reconcile timeline offset between probePlayer and mainPlayer right while probe is live!
            val (timelineShiftMs, isApprox) = withContext(Dispatchers.Main.immediate) {
                val p = probePlayer
                val m = mainPlayer
                if (p == null || m == null) {
                    0L to true
                } else {
                    val mainLag = estimateLiveEdgeLagMs(m)
                    val probeLag = estimateLiveEdgeLagMs(p)
                    if (mainLag != null && probeLag != null && abs(mainLag - probeLag) <= 180_000L) {
                        val shift = mainLag - probeLag
                        Log.i(OCR_LOG_TAG, "Main probe liveOffset reconcile: mainLag=${mainLag}ms, probeLag=${probeLag}ms -> shift=${shift}ms")
                        shift to false
                    } else {
                        val mainBuf = runCatching { m.totalBufferedDuration }.getOrDefault(0L)
                        val probeBuf = runCatching { p.totalBufferedDuration }.getOrDefault(0L)
                        val bufDiff = (mainBuf - probeBuf).coerceIn(-4_000L, 12_000L)
                        val appliedVid = _state.value.appliedVideoDelayMs
                        val approxShift = appliedVid + bufDiff
                        Log.i(OCR_LOG_TAG, "Main probe FLV approx reconcile: appliedVid=${appliedVid}ms, bufDiff=${bufDiff}ms -> shift=${approxShift}ms")
                        approxShift to true
                    }
                }
            }

            if (probeFailed.get() && synchronized(readerLock) { captured.size < 2 }) {
                return emptyList()
            }
            val result = synchronized(readerLock) {
                captured.map { s ->
                    s.copy(timelineOffsetMs = timelineShiftMs, isApproximateProbe = isApprox)
                }
            }
            Log.i(OCR_LOG_TAG, "Main SW probe captured ${result.size} frames (shift=${timelineShiftMs}ms, approx=$isApprox)")
            deliveredToCaller = true
            result
        } finally {
            probeRendererRef.get()?.captureActive = false
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main.immediate) {
                probePlayer?.let { p ->
                    runCatching { p.playWhenReady = false }
                    runCatching { p.stop() }
                    runCatching { p.clearVideoSurface(imageReader.surface) }
                    runCatching { p.setVideoSurface(null) }
                    runCatching { p.release() }
                }
                probePlayer = null
                probeRendererRef.set(null)
            }
            synchronized(readerLock) {
                readerClosed = true
                runCatching { imageReader.setOnImageAvailableListener(null, null) }
                runCatching { imageReader.close() }
                if (!deliveredToCaller) {
                    captured.forEach { it.recycleAll() }
                    captured.clear()
                }
            }
            runCatching { handlerThread.quitSafely() }
            // Give Android 9 OMX.google.h264.decoder brief teardown breather before next SW codec opens
            withContext(kotlinx.coroutines.NonCancellable) {
                delay(250L)
            }
        }
    }

    /**
     * Briefly enables the standby software-only [OcrSnapshotVideoRenderer] inside [companionPlayer]
     * to capture [targetCount] grayscale scoreboard strips spaced ~[spacingMs] apart, synchronized
     * to `companionPlayer`'s exact media timeline.
     *
     * Hardened invariants:
     *  - Protected by [isCapturingOcrVideo] so transient track-attach `STATE_BUFFERING` NEVER aborts
     *    the scan and an optional SW video error NEVER kills BLV audio!
     *  - Always drains `acquireLatestImage().close()` on every callback so `OMX.google` never hangs.
     *  - Respects `image.cropRect` and recycles undelivered bitmaps if cancelled mid-capture.
     */
    suspend fun captureSoftwareVideoSnapshots(
        expectedGeneration: Long,
        targetCount: Int = 3,
        spacingMs: Long = 1_350L,
        timeoutMs: Long = 10_500L
    ): List<CompanionCapturedStrip> {
        val comp = companionPlayer ?: return emptyList()
        val selector = companionTrackSelector ?: return emptyList()
        val swRenderer = companionSwVideoRenderer
        if (expectedGeneration != generationId) return emptyList()

        val handlerThread = HandlerThread("bmk-clock-ocr-capture").apply { start() }
        val captureHandler = Handler(handlerThread.looper)
        val (imgW, imgH) = pickVideoDimensions(comp)
        val imageReader = ImageReader.newInstance(imgW, imgH, ImageFormat.YUV_420_888, 3)
        val readerLock = Any()
        var readerClosed = false
        val captured = ArrayList<CompanionCapturedStrip>(targetCount)
        val doneSignal = CompletableDeferred<Unit>()
        var lastCaptureWallMs = 0L
        var deliveredToCaller = false

        isCapturingOcrVideo = true
        ocrVideoCaptureFailed = false
        swRenderer?.captureSpacingMs = spacingMs
        swRenderer?.lastCapturedWallMs = 0L
        swRenderer?.captureActive = true
        Log.i(OCR_LOG_TAG, "Companion SW capture start: ${imgW}x${imgH}, pcmDelay=${pcmDelayProcessor.getDelayMs()}ms")

        imageReader.setOnImageAvailableListener({ reader ->
            val img = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                synchronized(readerLock) {
                    if (readerClosed || doneSignal.isCompleted || ocrVideoCaptureFailed || expectedGeneration != generationId) {
                        return@setOnImageAvailableListener
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (lastCaptureWallMs != 0L && now - lastCaptureWallMs < spacingMs - 140L) {
                        return@setOnImageAvailableListener
                    }
                    val strips = extractTopAndBottomStripsFromYuv(img)
                    if (strips == null) {
                        swRenderer?.lastCapturedWallMs = now - (spacingMs / 2L)
                        return@setOnImageAvailableListener
                    }
                    lastCaptureWallMs = now
                    swRenderer?.lastCapturedWallMs = now
                    val delaySnapshot = pcmDelayProcessor.getDelayMs().toLong()
                    captured += CompanionCapturedStrip(
                        topStrip = strips.first,
                        bottomStrip = strips.second,
                        captureWallMs = now,
                        timelineOffsetMs = delaySnapshot,
                        isApproximateProbe = false
                    )
                    if (captured.size >= targetCount) {
                        doneSignal.complete(Unit)
                    }
                }
            } finally {
                runCatching { img.close() }
            }
        }, captureHandler)

        return try {
            val started = withContext(Dispatchers.Main.immediate) {
                if (expectedGeneration != generationId || companionPlayer !== comp) return@withContext false
                val hasLowRes = hasLowResVideoRendition(comp)
                comp.setVideoSurface(imageReader.surface)
                val builder = selector.buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                if (hasLowRes) {
                    builder
                        .setMaxVideoBitrate(1_200_000)
                        .setMaxVideoSize(960, 540)
                        .setExceedVideoConstraintsIfNecessary(false)
                        .setExceedRendererCapabilitiesIfNecessary(false)
                } else {
                    builder
                        .setMaxVideoSize(1280, 720)
                        .setExceedVideoConstraintsIfNecessary(true)
                        .setExceedRendererCapabilitiesIfNecessary(false)
                }
                selector.setParameters(builder.build())
                true
            }
            if (!started) return emptyList()

            withTimeoutOrNull(timeoutMs) { doneSignal.await() }
            if (ocrVideoCaptureFailed) return emptyList()
            val result = synchronized(readerLock) { captured.toList() }
            Log.i(OCR_LOG_TAG, "Companion SW capture done: ${result.size} frames")
            deliveredToCaller = true
            result
        } finally {
            swRenderer?.captureActive = false
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main.immediate) {
                if (companionPlayer === comp) {
                    runCatching {
                        selector.setParameters(
                            selector.buildUponParameters()
                                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                                .setMaxVideoBitrate(400_000)
                                .setMaxVideoSize(640, 360)
                                .setExceedVideoConstraintsIfNecessary(true)
                                .build()
                        )
                    }
                    runCatching { comp.clearVideoSurface(imageReader.surface) }
                    runCatching { comp.setVideoSurface(null) }
                }
            }
            // Keep isCapturingOcrVideo true briefly while track detach settles so STATE_BUFFERING ignores it
            isCapturingOcrVideo = false
            synchronized(readerLock) {
                readerClosed = true
                runCatching { imageReader.setOnImageAvailableListener(null, null) }
                runCatching { imageReader.close() }
                if (!deliveredToCaller) {
                    captured.forEach { it.recycleAll() }
                    captured.clear()
                }
            }
            runCatching { handlerThread.quitSafely() }
        }
    }

    private fun hasLowResVideoRendition(comp: ExoPlayer): Boolean {
        val tracks = runCatching { comp.currentTracks }.getOrNull() ?: return false
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO) continue
            for (i in 0 until group.length) {
                val fmt = group.getTrackFormat(i)
                if (fmt.width in 1..960 && fmt.height in 1..540) return true
            }
        }
        return false
    }

    private fun extractTopAndBottomStripsFromYuv(image: android.media.Image): Pair<Bitmap, Bitmap?>? {
        val crop = image.cropRect
        val left = crop.left.coerceIn(0, image.width)
        val top = crop.top.coerceIn(0, image.height)
        val cw = crop.width().coerceIn(0, image.width - left)
        val ch = crop.height().coerceIn(0, image.height - top)
        if (cw < 64 || ch < 64) return null
        val yPlane = image.planes.firstOrNull() ?: return null
        val yBuf = yPlane.buffer
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride
        val step = if (cw > 1100) 2 else 1

        val topH = (ch * 0.28f).toInt().coerceIn(32, ch)
        val topBmp = extractBandFromYPlane(yBuf, rowStride, pixelStride, left, top, cw, topH, step)
            ?: return null

        val botStart = (ch * 0.74f).toInt().coerceIn(0, (ch - 32).coerceAtLeast(0))
        val botH = (ch - botStart).coerceIn(32, ch)
        val botBmp = extractBandFromYPlane(yBuf, rowStride, pixelStride, left, top + botStart, cw, botH, step)
        return topBmp to botBmp
    }

    private fun extractBandFromYPlane(
        yBuf: java.nio.ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        left: Int,
        startY: Int,
        cw: Int,
        bandH: Int,
        step: Int
    ): Bitmap? {
        val outW = (cw + step - 1) / step
        val outH = (bandH + step - 1) / step
        if (outW < 32 || outH < 16) return null
        val pixels = IntArray(outW * outH)
        var nonBlackCount = 0
        var dstIdx = 0
        val bufLimit = yBuf.limit()
        for (row in 0 until bandH step step) {
            val rowBase = (startY + row) * rowStride + left * pixelStride
            for (col in 0 until cw step step) {
                val pos = rowBase + col * pixelStride
                val y = if (pos in 0 until bufLimit) (yBuf.get(pos).toInt() and 0xFF) else 0
                if (y > 24) nonBlackCount++
                pixels[dstIdx++] = (0xFF shl 24) or (y shl 16) or (y shl 8) or y
            }
        }
        if (nonBlackCount < pixels.size / 120) return null
        return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    fun release() {
        generationId++
        currentMainStreamSource = null
        cancelAllAsyncJobs()
        cancelVideoHoldAndCatchUp()
        releaseCompanionPlayerOnly()
        pcmDelayProcessor.setDelayMs(0)
        mainPlayer?.let { main ->
            runCatching { main.volume = 1.0f }
        }
        mainPlayer = null
        scope.cancel()
    }

    private fun onProcessorFormatOrFlushChanged() {
        val cur = _state.value
        if (!cur.isActive) return
        val unsupported = cur.audioDelayMs > 0L && !pcmDelayProcessor.isFormatSupported
        if (unsupported != cur.passthroughUnsupported) {
            _state.value = cur.copy(passthroughUnsupported = unsupported)
        }
        // If a mid-stream ad splice flushed the ring while playing with a >0.8s audio delay,
        // temporarily restore original audio until the ring re-primes instead of outputting silence!
        if (cur.phase == CompanionPhase.PLAYING && cur.audioDelayMs >= 800L && !pcmDelayProcessor.isPrimed) {
            val myGen = generationId
            _state.value = cur.copy(
                phase = CompanionPhase.BUFFERING,
                statusNote = "Đang đệm lại ${cur.audioDelayMs / 1000}s tiếng BLV · tạm giữ tiếng gốc"
            )
            applyCurrentVolumeImmediate()
            waitForPcmPrimedThenPromote(myGen, wasFirstStart = false, markDriftWarning = true)
        }
    }

    private fun startCompanionStream(myGen: Long, source: StreamSource) {
        if (myGen != generationId) return
        crossfadeJob?.cancel()
        primingWaitJob?.cancel()
        degradedGiveUpJob?.cancel()
        recoveryHoldJob?.cancel()

        // Always create a fresh ExoPlayer + generation-bound listener to eliminate cross-stream races!
        releaseCompanionPlayerOnly()
        val comp = createGenerationBoundCompanionPlayer(myGen)

        _state.value = _state.value.copy(
            phase = CompanionPhase.BUFFERING,
            statusNote = "Đang đệm tiếng ${_state.value.activeOption?.broadcasterLabel.orEmpty()}…"
        )
        applyCurrentVolumeImmediate()

        val mediaSource = SportMediaSourceFactory.build(
            source = source,
            isLiveSport = true,
            liveTargetOffsetMs = 6_000L,
            liveMaxOffsetMs = 20_000L
        )
        comp.volume = 0f
        comp.setMediaSource(mediaSource)
        comp.prepare()
        comp.playWhenReady = !userExplicitlyPausedMain
        scheduleBufferWatchdog(myGen)
    }

    private fun createGenerationBoundCompanionPlayer(boundGen: Long): ExoPlayer {
        companionSwVideoRenderer = null
        val renderersFactory = CompanionRenderersFactory(
            context = appContext,
            pcmDelayProcessor = pcmDelayProcessor,
            onVideoRendererCreated = { renderer -> companionSwVideoRenderer = renderer }
        )
        val trackSelector = DefaultTrackSelector(appContext).apply {
            setParameters(
                buildUponParameters()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setMaxVideoBitrate(400_000)
                    .setMaxVideoSize(640, 360)
                    .setAudioOffloadPreferences(
                        TrackSelectionParameters.AudioOffloadPreferences.Builder()
                            .setAudioOffloadMode(TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                            .build()
                    )
                    .build()
            )
        }
        companionTrackSelector = trackSelector
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(8_000, 16_000, 1_200, 2_500)
            .setTargetBufferBytes(8 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        val liveSpeedControl = DefaultLivePlaybackSpeedControl.Builder()
            .setFallbackMinPlaybackSpeed(0.985f)
            .setFallbackMaxPlaybackSpeed(1.015f)
            .build()

        // Single AudioFocus architecture: companion NEVER grabs AudioFocus (main video owns it).
        val player = ExoPlayer.Builder(appContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setLivePlaybackSpeedControl(liveSpeedControl)
            .setAudioAttributes(mediaAudioAttributes, /* handleAudioFocus = */ false)
            .build()

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (boundGen != generationId) return
                val cur = _state.value
                if (cur.activeOption == null) return

                when (playbackState) {
                    Player.STATE_READY -> {
                        bufferWatchdogJob?.cancel()
                        bufferWatchdogJob = null
                        degradedGiveUpJob?.cancel()
                        degradedGiveUpJob = null
                        val wasDegraded = cur.phase == CompanionPhase.DEGRADED
                        val wasFirstStart = !hasEverPlayedInGeneration

                        if (wasDegraded) {
                            recoveryHoldJob?.cancel()
                            recoveryHoldJob = scope.launch {
                                delay(1_000L)
                                if (boundGen != generationId || player.playbackState != Player.STATE_READY) return@launch
                                waitForPcmPrimedThenPromote(boundGen, wasFirstStart = false, markDriftWarning = true)
                            }
                        } else if (cur.phase != CompanionPhase.PLAYING) {
                            waitForPcmPrimedThenPromote(boundGen, wasFirstStart = wasFirstStart, markDriftWarning = !wasFirstStart)
                        }
                    }

                    Player.STATE_BUFFERING -> {
                        // Do NOT treat transient OCR video-track attach buffering as an audio discontinuity!
                        if (!isCapturingOcrVideo) {
                            playbackDiscontinuityCount++
                            recoveryHoldJob?.cancel()
                            if (cur.phase == CompanionPhase.PLAYING) {
                                scheduleBufferWatchdog(boundGen)
                            }
                        }
                    }

                    Player.STATE_ENDED -> {
                        tryNextCandidateOrFail(boundGen, "Luồng tiếng BLV vừa kết thúc")
                    }

                    Player.STATE_IDLE -> Unit
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (boundGen != generationId) return
                if (_state.value.isPlayingCompanionAudio && audioSessionId > 0) {
                    dialogueBoostController.onAudioSessionIdChanged(audioSessionId)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (boundGen != generationId) return
                // Error-guard during transient OCR video capture: NEVER let an optional SW video error kill BLV audio!
                if (isCapturingOcrVideo) {
                    ocrVideoCaptureFailed = true
                    isCapturingOcrVideo = false
                    runCatching {
                        companionTrackSelector?.let { sel ->
                            sel.setParameters(
                                sel.buildUponParameters()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                                    .build()
                            )
                        }
                        player.setVideoSurface(null)
                        player.prepare()
                        player.playWhenReady = !userExplicitlyPausedMain
                    }
                    return
                }
                tryNextCandidateOrFail(boundGen, error.errorCodeName)
            }
        }

        player.addListener(listener)
        companionListener = listener
        companionPlayer = player
        return player
    }

    /**
     * Waits until [pcmDelayProcessor.isPrimed] becomes true before muting original video audio,
     * eliminating any multi-second silence gap when starting with a remembered `+Ns` audio delay!
     */
    private fun waitForPcmPrimedThenPromote(
        boundGen: Long,
        wasFirstStart: Boolean,
        markDriftWarning: Boolean
    ) {
        primingWaitJob?.cancel()
        if (pcmDelayProcessor.isPrimed) {
            promoteCompanionToPlaying(boundGen, wasFirstStart, markDriftWarning)
            return
        }
        primingWaitJob = scope.launch {
            val targetDelayMs = pcmDelayProcessor.getDelayMs().toLong()
            val deadlineMs = System.currentTimeMillis() + targetDelayMs + 4_000L
            while (boundGen == generationId && !pcmDelayProcessor.isPrimed && System.currentTimeMillis() < deadlineMs) {
                val remainSec = (((targetDelayMs - pcmDelayProcessor.historyMs).coerceAtLeast(0L) + 999L) / 1000L).toInt()
                _state.value = _state.value.copy(
                    phase = CompanionPhase.BUFFERING,
                    statusNote = "Đang ghi đệm lùi tiếng (còn ${remainSec}s) · tạm giữ tiếng gốc"
                )
                delay(200L)
            }
            if (boundGen != generationId) return@launch
            if (companionPlayer?.playbackState == Player.STATE_READY) {
                promoteCompanionToPlaying(boundGen, wasFirstStart, markDriftWarning)
            }
        }
    }

    private fun promoteCompanionToPlaying(
        boundGen: Long,
        wasFirstStart: Boolean,
        markDriftWarning: Boolean
    ) {
        if (boundGen != generationId) return
        val comp = companionPlayer ?: return
        val cur = _state.value
        val opt = cur.activeOption ?: return
        hasEverPlayedInGeneration = true

        if (comp.audioSessionId > 0) {
            dialogueBoostController.onAudioSessionIdChanged(comp.audioSessionId)
        }

        val initialVideoDelay = LiveSyncMath.videoDelayForOffset(cur.offsetMs)
        _state.value = cur.copy(
            phase = CompanionPhase.PLAYING,
            rebufferDriftWarning = markDriftWarning,
            passthroughUnsupported = cur.audioDelayMs > 0L && !pcmDelayProcessor.isFormatSupported,
            statusNote = if (markDriftWarning) {
                "Tiếng ${opt.broadcasterLabel} vừa nối lại · bấm ◀/▶ nếu lệch nhịp"
            } else {
                "Đang nghe ${opt.broadcasterLabel}"
            }
        )

        crossfadeVolumes(
            targetMain = cur.ambientMixRatio.coerceIn(0f, 0.35f),
            targetCompanion = 1.0f
        )

        if (wasFirstStart) {
            val syncSuffix = if (cur.offsetMs != 0L) " · ${LiveSyncMath.formatShortBadge(cur.offsetMs)}" else ""
            onToast("Đã ghép tiếng ${opt.broadcasterLabel}$syncSuffix · Bấm ◀ ▶ để chỉnh khớp")
            if (initialVideoDelay > 0L && cur.appliedVideoDelayMs == 0L) {
                scheduleCoalescedVideoDelay(initialVideoDelay, immediate = true)
            }
        }
    }

    private fun scheduleBufferWatchdog(boundGen: Long) {
        bufferWatchdogJob?.cancel()
        bufferWatchdogJob = scope.launch {
            delay(BUFFER_DEGRADE_TIMEOUT_MS)
            if (boundGen != generationId) return@launch
            val comp = companionPlayer ?: return@launch
            if (comp.playbackState == Player.STATE_READY) return@launch

            val cur = _state.value
            if (!hasEverPlayedInGeneration) {
                tryNextCandidateOrFail(boundGen, "Hết thời gian kết nối tiếng BLV")
                return@launch
            }

            _state.value = cur.copy(
                phase = CompanionPhase.DEGRADED,
                statusNote = "Tiếng BLV đang tải lại · Tạm bật tiếng gốc"
            )
            crossfadeVolumes(targetMain = 1.0f, targetCompanion = 0.0f)
            onToast("Tiếng BLV lag — tạm khôi phục tiếng gốc")

            // Secondary give-up watchdog so DEGRADED can NEVER hang indefinitely
            degradedGiveUpJob?.cancel()
            degradedGiveUpJob = scope.launch {
                delay(DEGRADED_GIVE_UP_MS)
                if (boundGen != generationId) return@launch
                if (_state.value.phase == CompanionPhase.DEGRADED) {
                    tryNextCandidateOrFail(boundGen, "Tiếng BLV treo quá lâu")
                }
            }
        }
    }

    private fun tryNextCandidateOrFail(boundGen: Long, reason: String) {
        if (boundGen != generationId) return
        if (retryCount < MAX_RETRIES_PER_STREAM && candidateIndex < candidateStreams.size) {
            retryCount++
            val stream = candidateStreams[candidateIndex]
            scope.launch {
                delay(700L * retryCount)
                if (boundGen != generationId) return@launch
                startCompanionStream(boundGen, stream)
            }
            return
        }
        val nextIdx = candidateIndex + 1
        if (nextIdx < candidateStreams.size) {
            candidateIndex = nextIdx
            retryCount = 0
            _state.value = _state.value.copy(
                activeStreamName = candidateStreams[nextIdx].name,
                activeCandidateIndex = nextIdx,
                candidateStreamCount = candidateStreams.size
            )
            startCompanionStream(boundGen, candidateStreams[nextIdx])
            return
        }
        failCompanion("Tiếng ${_state.value.activeOption?.broadcasterLabel.orEmpty()} gặp sự cố ($reason) · Đã quay về tiếng gốc")
    }

    private fun failCompanion(message: String) {
        val previousVideoDelay = _state.value.appliedVideoDelayMs
        generationId++
        cancelAllAsyncJobs()
        cancelVideoHoldAndCatchUp()
        releaseCompanionPlayerOnly()
        pcmDelayProcessor.setDelayMs(0)
        if (previousVideoDelay > 0L) {
            restoreMainVideoLiveEdge()
        }
        _state.value = CompanionAudioUiState(
            phase = CompanionPhase.FAILED,
            activeOption = null,
            videoBroadcasterLabel = currentVideoBroadcasterLabel,
            offsetMs = 0L,
            appliedVideoDelayMs = 0L,
            ambientMixRatio = _state.value.ambientMixRatio,
            statusNote = message
        )
        mainPlayer?.let { main ->
            runCatching { main.volume = 1.0f }
            runCatching { dialogueBoostController.onAudioSessionIdChanged(main.audioSessionId) }
        }
        onToast(message)
    }

    private fun scheduleCoalescedVideoDelay(targetVideoDelayMs: Long, immediate: Boolean = false) {
        videoDelayDebounceJob?.cancel()
        val myGen = generationId
        videoDelayDebounceJob = scope.launch {
            if (!immediate) delay(VIDEO_DELAY_DEBOUNCE_MS)
            if (myGen != generationId) return@launch
            val appliedNow = _state.value.appliedVideoDelayMs
            val delta = targetVideoDelayMs - appliedNow
            if (delta != 0L) {
                applyVideoDelayDelta(myGen, delta, targetVideoDelayMs)
            }
        }
    }

    private fun applyVideoDelayDelta(boundGen: Long, deltaMs: Long, targetTotalVideoDelayMs: Long) {
        val main = mainPlayer ?: return
        if (userExplicitlyPausedMain) {
            // Respect user pause — do not force play or pretend catch-up happened while paused!
            return
        }
        cancelVideoHoldAndCatchUp()

        if (deltaMs > 0L) {
            val currentPos = runCatching { main.currentPosition }.getOrDefault(0L)
            val isSeekable = runCatching { main.isCurrentMediaItemSeekable }.getOrDefault(false)
            if (isSeekable && currentPos > deltaMs + LiveSyncMath.DVR_SEEK_MARGIN_MS) {
                runCatching { main.seekTo((currentPos - deltaMs).coerceAtLeast(0L)) }
                _state.value = _state.value.copy(
                    appliedVideoDelayMs = targetTotalVideoDelayMs,
                    statusNote = "Đã lùi hình · ${LiveSyncMath.formatOffsetLabel(_state.value.offsetMs)}"
                )
                return
            }

            // Fallback for HTTP-FLV / short HLS windows: bounded pause-hold tracking exact elapsed hold
            val holdMs = min(deltaMs, LiveSyncMath.MAX_SINGLE_HOLD_MS)
            val baseApplied = _state.value.appliedVideoDelayMs
            activeHoldBaseAppliedMs = baseApplied
            activeHoldStartMs = System.currentTimeMillis()
            videoHoldJob = scope.launch {
                runCatching { main.pause() }
                var remainingMs = holdMs
                while (remainingMs > 0L) {
                    if (boundGen != generationId) return@launch
                    val sec = ((remainingMs + 999L) / 1000L).toInt()
                    _state.value = _state.value.copy(
                        videoHoldRemainingSec = sec,
                        statusNote = "Đang giữ hình ${sec}s để khớp tiếng · BACK để hủy"
                    )
                    val step = min(250L, remainingMs)
                    delay(step)
                    remainingMs -= step
                }
                if (boundGen != generationId) return@launch
                activeHoldStartMs = 0L
                if (!userExplicitlyPausedMain) {
                    runCatching { main.play() }
                }
                val actualApplied = baseApplied + holdMs
                val reconciledOffset = if (holdMs < deltaMs) -actualApplied else _state.value.offsetMs
                _state.value = _state.value.copy(
                    offsetMs = reconciledOffset,
                    appliedVideoDelayMs = actualApplied,
                    videoHoldRemainingSec = 0,
                    statusNote = "Đã khớp · ${LiveSyncMath.formatOffsetLabel(reconciledOffset)}"
                )
            }
        } else {
            val advanceMs = abs(deltaMs)
            val currentPos = runCatching { main.currentPosition }.getOrDefault(0L)
            val dur = runCatching { main.duration }.getOrDefault(C.TIME_UNSET)
            val isSeekable = runCatching { main.isCurrentMediaItemSeekable }.getOrDefault(false)
            if (isSeekable && dur != C.TIME_UNSET && currentPos + advanceMs + 1_500L < dur) {
                runCatching { main.seekTo(currentPos + advanceMs) }
                _state.value = _state.value.copy(appliedVideoDelayMs = targetTotalVideoDelayMs)
                return
            }

            // Non-seekable FLV catch-up: gentle 1.20x speed-up only while main is actually playing
            val catchUpDurationMs = ((advanceMs * 5L).coerceIn(500L, 10_000L))
            videoCatchUpJob = scope.launch {
                runCatching { main.playbackParameters = PlaybackParameters(1.20f) }
                var elapsedPlayingMs = 0L
                val tick = 250L
                while (elapsedPlayingMs < catchUpDurationMs) {
                    if (boundGen != generationId) return@launch
                    delay(tick)
                    if (userExplicitlyPausedMain) break
                    if (runCatching { main.isPlaying }.getOrDefault(false)) {
                        elapsedPlayingMs += tick
                    }
                }
                if (boundGen != generationId) return@launch
                runCatching { main.playbackParameters = PlaybackParameters(1.0f) }
                val advancedActual = (elapsedPlayingMs / 5L).coerceAtMost(advanceMs)
                val newApplied = (_state.value.appliedVideoDelayMs - advancedActual).coerceAtLeast(0L)
                _state.value = _state.value.copy(appliedVideoDelayMs = newApplied)
            }
        }
    }

    private fun restoreMainVideoLiveEdge() {
        val main = mainPlayer ?: return
        runCatching { main.playbackParameters = PlaybackParameters(1.0f) }
        if (runCatching { main.isCurrentMediaItemDynamic }.getOrDefault(false)) {
            runCatching { main.seekToDefaultPosition() }
        }
    }

    private fun cancelVideoHoldAndCatchUp() {
        videoDelayDebounceJob?.cancel()
        videoDelayDebounceJob = null
        val wasHolding = videoHoldJob?.isActive == true
        videoHoldJob?.cancel()
        videoHoldJob = null
        activeHoldStartMs = 0L
        if (wasHolding && !userExplicitlyPausedMain) {
            runCatching { mainPlayer?.play() }
        }
        val wasCatchingUp = videoCatchUpJob?.isActive == true
        videoCatchUpJob?.cancel()
        videoCatchUpJob = null
        if (wasCatchingUp) {
            runCatching { mainPlayer?.playbackParameters = PlaybackParameters(1.0f) }
        }
        if (_state.value.videoHoldRemainingSec != 0) {
            _state.value = _state.value.copy(videoHoldRemainingSec = 0)
        }
    }

    private fun crossfadeVolumes(targetMain: Float, targetCompanion: Float) {
        crossfadeJob?.cancel()
        val main = mainPlayer
        val comp = companionPlayer
        val startMain = runCatching { main?.volume ?: targetMain }.getOrDefault(targetMain)
        val startComp = runCatching { comp?.volume ?: targetCompanion }.getOrDefault(targetCompanion)
        crossfadeJob = scope.launch {
            val steps = 8
            val stepDelay = CROSSFADE_MS / steps
            for (i in 1..steps) {
                val t = i.toFloat() / steps.toFloat()
                runCatching { main?.volume = startMain + (targetMain - startMain) * t }
                runCatching { comp?.volume = startComp + (targetCompanion - startComp) * t }
                delay(stepDelay)
            }
        }
    }

    private fun applyCurrentVolumeImmediate() {
        crossfadeJob?.cancel()
        val decision = resolveVolumeDecision(dubbingActive = false, requestedMainVolume = 1.0f)
        runCatching { mainPlayer?.volume = decision.mainVideoVolume }
        runCatching { companionPlayer?.volume = decision.companionAudioVolume }
    }

    private fun resolveVolumeDecision(dubbingActive: Boolean, requestedMainVolume: Float): VolumeDecision {
        val cur = _state.value
        return VolumeArbiter.resolve(
            companionActive = cur.isActive,
            companionAudible = cur.phase == CompanionPhase.PLAYING,
            companionDegraded = cur.phase == CompanionPhase.DEGRADED,
            ambientMixRatio = cur.ambientMixRatio,
            dubbingActive = dubbingActive,
            dubbingRequestedMainVolume = requestedMainVolume
        )
    }

    private fun cancelAllAsyncJobs() {
        resolveJob?.cancel()
        resolveJob = null
        primingWaitJob?.cancel()
        primingWaitJob = null
        bufferWatchdogJob?.cancel()
        bufferWatchdogJob = null
        degradedGiveUpJob?.cancel()
        degradedGiveUpJob = null
        recoveryHoldJob?.cancel()
        recoveryHoldJob = null
        crossfadeJob?.cancel()
        crossfadeJob = null
    }

    private fun releaseCompanionPlayerOnly() {
        companionPlayer?.let { comp ->
            companionListener?.let { l -> runCatching { comp.removeListener(l) } }
            runCatching { comp.playWhenReady = false }
            runCatching { comp.stop() }
            runCatching { comp.release() }
        }
        companionListener = null
        companionTrackSelector = null
        companionSwVideoRenderer = null
        companionPlayer = null
    }

    companion object {
        private const val OCR_LOG_TAG = "MatchClockOcr"
        private const val RESOLVE_TIMEOUT_MS = 8_000L
        private const val BUFFER_DEGRADE_TIMEOUT_MS = 8_000L
        private const val DEGRADED_GIVE_UP_MS = 18_000L
        private const val VIDEO_DELAY_DEBOUNCE_MS = 450L
        private const val CROSSFADE_MS = 280L
        private const val MAX_RETRIES_PER_STREAM = 2
    }
}
