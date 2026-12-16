package com.bmkf.tv

import androidx.media3.common.Player
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.VideoUpscaleMode
import com.bmkf.tv.player.GpuPerformanceTier
import com.bmkf.tv.player.PlayerResumeGuard
import com.bmkf.tv.player.UpscaleContentType
import com.bmkf.tv.player.VideoSuperResolutionMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerUpgradesTest {

    @Test
    fun `resume guard preserves minute 30 across server switch, error 0ms reset, and stubborn HLS 00_00 startup`() {
        val guard = PlayerResumeGuard(initialResumeMs = 0L)
        val minute30 = 30L * 60_000L + 14_000L // 30:14 (1,814,000 ms)

        // Viewer watches steadily up to minute 30:14
        guard.onReadyPositionTick(currentPosMs = minute30, durationMs = 7_200_000L)
        assertEquals(minute30, guard.currentConfirmedMs())

        // Stream freezes/errors at minute 30:14, ExoPlayer stops and reports currentPosition = 0L!
        val showBoxEps = listOf(EpisodeItem(id = "sb_1", name = "Quốc tế 4K • Multi-Server", slug = "showbox_4k"))
        val kkPhimEps = listOf(EpisodeItem(id = "kk_full", name = "Chính thức", slug = "chinh-thuc"))

        val switchRes = guard.resolveServerSwitch(
            mediaType = MediaType.MOVIE,
            currentEpisode = showBoxEps[0],
            currentEpisodeIndex = 0,
            currentServerEpisodes = showBoxEps,
            targetServerEpisodes = kkPhimEps,
            livePlayerPosMs = 0L, // ExoPlayer already reset to 0L after stop()/error!
            playbackState = Player.STATE_IDLE,
            isLiveStream = false
        )
        assertEquals(0, switchRes.targetEpisodeIndex)
        assertEquals(minute30, switchRes.resumePositionMs)

        // While the new server is loading at 00:00, persistProgress MUST NOT clobber minute 30 with 0L!
        assertEquals(minute30, guard.safePositionToPersist(livePlayerPosMs = 0L, playbackState = Player.STATE_BUFFERING))

        // Stubborn HLS playlist starts STATE_READY at 420ms (ignored pre-prepare seek):
        // consumePostReadySeekIfNeeded MUST return minute 30 to enforce seekTo(minute30)!
        val enforceSeek = guard.consumePostReadySeekIfNeeded(actualPosMs = 420L, durationMs = 7_200_000L)
        assertEquals(minute30, enforceSeek)

        // Next STATE_READY after seek lands at minute 30 -> no duplicate seek needed
        assertNull(guard.consumePostReadySeekIfNeeded(actualPosMs = minute30 + 200L, durationMs = 7_200_000L))

        // Switching to a DIFFERENT episode (Episode 2) resets position cleanly to 00:00
        guard.onEpisodeChanged(0L)
        assertEquals(0L, guard.currentConfirmedMs())
        assertEquals(0L, guard.currentPendingSeekMs())
    }

    @Test
    fun `super resolution math upscales 720p to 1080p, 1080p to 2K CAS, caps 2GB-RAM 1080p FBO, and bypasses native 4K`() {
        // 1. 720p -> 1080p FHD on 1920x1080 TV
        val fhdFrom720 = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.FHD_1080P,
            sourceWidth = 1280,
            sourceHeight = 720,
            displayWidth = 1920,
            displayHeight = 1080
        )
        assertTrue(fhdFrom720.active)
        assertEquals(1920, fhdFrom720.targetWidth)
        assertEquals(1080, fhdFrom720.targetHeight)
        assertEquals("720p → 1080p", fhdFrom720.hudResolutionBadge)
        assertTrue(fhdFrom720.sharpness >= 0.6f)

        // 2. 1080p -> 2K CAS on 1080p TV (caps FBO to 1920x1080 to save VRAM while running sub-pixel CAS)
        val qhdOn1080Panel = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.QHD_2K,
            sourceWidth = 1920,
            sourceHeight = 1080,
            displayWidth = 1920,
            displayHeight = 1080
        )
        assertTrue(qhdOn1080Panel.active)
        assertEquals(1920, qhdOn1080Panel.targetWidth)
        assertEquals("1080p → 2K", qhdOn1080Panel.hudResolutionBadge)
        assertTrue(qhdOn1080Panel.subPixelPitchScale < 0.85f)

        // 3. 1080p -> 2K CAS on 4K TV panel (allocates full 2560x1440 2K QHD FBO!)
        val qhdOn4kPanel = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.QHD_2K,
            sourceWidth = 1920,
            sourceHeight = 1080,
            displayWidth = 3840,
            displayHeight = 2160
        )
        assertTrue(qhdOn4kPanel.active)
        assertEquals(2560, qhdOn4kPanel.targetWidth)
        assertEquals(1440, qhdOn4kPanel.targetHeight)

        // 4. Native 4K UHD stream automatically bypasses 1080p/2K shader for zero-copy HWC speed
        val native4k = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.FHD_1080P,
            sourceWidth = 3840,
            sourceHeight = 2160,
            displayWidth = 3840,
            displayHeight = 2160
        )
        assertFalse(native4k.active)
        assertEquals("4K UHD", native4k.hudResolutionBadge)
    }

    @Test
    fun `live tv and live sport AI upscaling engages sport anti-halo guard, pitch clarity, and channel detection`() {
        assertEquals(
            UpscaleContentType.LIVE_SPORT,
            VideoSuperResolutionMath.detectLiveChannelContentType("VTVcab ON Football HD", "Thể thao")
        )
        assertEquals(
            UpscaleContentType.LIVE_SPORT,
            VideoSuperResolutionMath.detectLiveChannelContentType("beIN SPORTS XTRA", "FAST Quốc tế")
        )
        assertEquals(
            UpscaleContentType.LIVE_TV,
            VideoSuperResolutionMath.detectLiveChannelContentType("VTV1 HD", "VTV")
        )

        val vodFhd = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.FHD_1080P,
            sourceWidth = 1280,
            sourceHeight = 720,
            displayWidth = 1920,
            displayHeight = 1080,
            contentType = UpscaleContentType.VOD_CINEMA
        )
        val liveTvFhd = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.FHD_1080P,
            sourceWidth = 1280,
            sourceHeight = 720,
            displayWidth = 1920,
            displayHeight = 1080,
            contentType = UpscaleContentType.LIVE_TV
        )
        val liveSport2k = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.SPORT_2K,
            sourceWidth = 1280,
            sourceHeight = 720,
            displayWidth = 1920,
            displayHeight = 1080,
            contentType = UpscaleContentType.LIVE_SPORT
        )

        assertTrue(liveTvFhd.active)
        assertEquals("720p → 1080p", liveTvFhd.hudResolutionBadge)
        assertTrue(liveTvFhd.antiHaloGuard > vodFhd.antiHaloGuard)

        assertTrue(liveSport2k.active)
        assertEquals("720p → 2K SPORT", liveSport2k.hudResolutionBadge)
        assertTrue(liveSport2k.antiHaloGuard >= 0.70f)
        assertTrue(liveSport2k.vibrance >= 0.12f)
        assertTrue(liveSport2k.sharpness >= 0.84f)

        // Verify all 5 modes cycle cleanly in 0ms UI pill order
        assertEquals(VideoUpscaleMode.FHD_1080P, VideoUpscaleMode.OFF.next())
        assertEquals(VideoUpscaleMode.QHD_2K, VideoUpscaleMode.FHD_1080P.next())
        assertEquals(VideoUpscaleMode.SPORT_2K, VideoUpscaleMode.QHD_2K.next())
        assertEquals(VideoUpscaleMode.CINEMA_2K, VideoUpscaleMode.SPORT_2K.next())
        assertEquals(VideoUpscaleMode.OFF, VideoUpscaleMode.CINEMA_2K.next())
    }

    @Test
    fun `Mali-470 Realtek Sideband VIP tier preserves zero-copy 4K60 hardware plane while GLES3 enables GL shader`() {
        assertEquals(
            GpuPerformanceTier.LEGACY_ES2_UTGARD,
            VideoSuperResolutionMath.classifyGpuTier("Mali-470 MP", "OpenGL ES 2.0 13a3c4d", "rt51 rtd285o")
        )
        assertEquals(
            GpuPerformanceTier.MODERN_GLES3,
            VideoSuperResolutionMath.classifyGpuTier("Mali-G52 MC2", "OpenGL ES 3.2 v1.r32p1", "amlogic")
        )

        val mali470LiveSport = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.SPORT_2K,
            sourceWidth = 1280,
            sourceHeight = 720,
            displayWidth = 1920,
            displayHeight = 1080,
            contentType = UpscaleContentType.LIVE_SPORT,
            gpuTier = GpuPerformanceTier.LEGACY_ES2_UTGARD
        )
        assertTrue(mali470LiveSport.active)
        assertFalse(mali470LiveSport.useGlShaderOverlay)
        assertEquals(3840, mali470LiveSport.maxTrackWidth)
        assertEquals(2160, mali470LiveSport.maxTrackHeight)
        assertEquals("720p → 2K SPORT", mali470LiveSport.hudResolutionBadge)

        val gles3LiveSport = VideoSuperResolutionMath.computeParams(
            mode = VideoUpscaleMode.SPORT_2K,
            sourceWidth = 1280,
            sourceHeight = 720,
            displayWidth = 1920,
            displayHeight = 1080,
            contentType = UpscaleContentType.LIVE_SPORT,
            gpuTier = GpuPerformanceTier.MODERN_GLES3
        )
        assertTrue(gles3LiveSport.active)
        assertTrue(gles3LiveSport.useGlShaderOverlay)
        assertEquals(3840, gles3LiveSport.maxTrackWidth)

        val (scaledW, scaledH) = VideoSuperResolutionMath.scaleFboDimension(1366, 768, 0.84f)
        assertEquals(0, scaledW % 2)
        assertEquals(0, scaledH % 2)
        assertTrue(scaledW in 960..1366)
    }
}
