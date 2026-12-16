package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.model.InstalledTvApp
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.VoiceIntent
import com.bmkf.tv.data.voice.VietnameseIntentParser

class VietnameseIntentParserTest {

    private val sampleChannels = listOf(
        LiveChannel(
            id = "vtv1hd", number = 1, name = "VTV1 HD", groupTitle = "VTV",
            curatedGroup = VmtTvParser.GROUP_VTV, tvgId = "vtv1hd", streamUrl = "https://a/1.m3u8"
        ),
        LiveChannel(
            id = "vtv3hd", number = 3, name = "VTV3 HD", groupTitle = "VTV",
            curatedGroup = VmtTvParser.GROUP_VTV, tvgId = "vtv3hd", streamUrl = "https://a/3.m3u8"
        ),
        LiveChannel(
            id = "htv7hd", number = 7, name = "HTV7 HD", groupTitle = "HTV",
            curatedGroup = VmtTvParser.GROUP_HTV, tvgId = "htv7hd", streamUrl = "https://a/7.m3u8"
        ),
        LiveChannel(
            id = "tv360_1", number = 12, name = "TV360+1", groupTitle = "Thể Thao",
            curatedGroup = VmtTvParser.GROUP_TV360_SPORT, tvgId = "tv360_1", streamUrl = "https://a/360.mpd", isDash = true
        )
    )

    private val sampleApps = listOf(
        InstalledTvApp("io.gh.reisxd.tizentube.cobalt", "TizenTube", true),
        InstalledTvApp("vn.nvdong.bmkcam.tv", "BMKCam TV", true),
        InstalledTvApp("org.videolan.vlc", "VLC", true)
    )

    @Test
    fun parsesPhoneticVietnameseChannelCommands() {
        val i1 = VietnameseIntentParser.parse("Mở kênh VTV3 HD", sampleChannels, sampleApps)
        assertTrue(i1 is VoiceIntent.OpenChannel)
        assertEquals("vtv3hd", (i1 as VoiceIntent.OpenChannel).channel.id)

        val i2 = VietnameseIntentParser.parse("Bật vê tê vê một", sampleChannels, sampleApps)
        assertTrue(i2 is VoiceIntent.OpenChannel)
        assertEquals("vtv1hd", (i2 as VoiceIntent.OpenChannel).channel.id)

        val i3 = VietnameseIntentParser.parse("Xem hát tê vê bảy", sampleChannels, sampleApps)
        assertTrue(i3 is VoiceIntent.OpenChannel)
        assertEquals("htv7hd", (i3 as VoiceIntent.OpenChannel).channel.id)

        val i4 = VietnameseIntentParser.parse("Chuyển kênh 12", sampleChannels, sampleApps)
        assertTrue(i4 is VoiceIntent.OpenChannel)
        assertEquals("tv360_1", (i4 as VoiceIntent.OpenChannel).channel.id)
    }

    @Test
    fun parsesMovieSportAppAndControlCommands() {
        val m1 = VietnameseIntentParser.parse("Tìm phim Đào Phở và Piano", sampleChannels, sampleApps)
        assertEquals(VoiceIntent.SearchMovies("Đào Phở và Piano"), m1)

        val s1 = VietnameseIntentParser.parse("Xem bóng đá", sampleChannels, sampleApps)
        assertEquals(VoiceIntent.OpenSportHub, s1)

        val s2 = VietnameseIntentParser.parse("Xem trận Arsenal", sampleChannels, sampleApps)
        assertEquals(VoiceIntent.OpenSportMatch("Arsenal"), s2)

        val a1 = VietnameseIntentParser.parse("Mở du túp", sampleChannels, sampleApps)
        assertTrue(a1 is VoiceIntent.LaunchApp)
        assertEquals("io.gh.reisxd.tizentube.cobalt", (a1 as VoiceIntent.LaunchApp).packageName)

        val a2 = VietnameseIntentParser.parse("Xem camera nhà", sampleChannels, sampleApps)
        assertTrue(a2 is VoiceIntent.LaunchApp)
        assertEquals("vn.nvdong.bmkcam.tv", (a2 as VoiceIntent.LaunchApp).packageName)

        assertEquals(VoiceIntent.ChannelStep(+1), VietnameseIntentParser.parse("Kênh tiếp theo", sampleChannels, sampleApps))
        assertEquals(VoiceIntent.VolumeStep(+1), VietnameseIntentParser.parse("Tăng âm lượng", sampleChannels, sampleApps))
        assertEquals(VoiceIntent.GoHome, VietnameseIntentParser.parse("Về trang chủ", sampleChannels, sampleApps))
    }
}
