package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.livetv.VmtTvParser

class VmtTvParserTest {

    @Test
    fun parsesEpgHeaderUserAgentClearKeyAndCuratedGroups() {
        val sampleM3u = """
            #EXTM3U url-tvg="https://lichphatsong.io.vn/epg.xml"
            #EXTINF:-1 tvg-id="vtv1hd" tvg-logo="https://example.com/vtv1.png" group-title="VTV",VTV1 HD
            #EXTVLCOPT:http-user-agent=Dalvik/2.1.0
            #EXTVLCOPT:http-referrer=https://vtvgo.vn/
            https://live.example.com/vtv1.m3u8
            #EXTINF:-1 tvg-id="tv360_1" tvg-logo="https://example.com/360.png" group-title="Thể Thao",TV360+1
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100
            https://cdn.example.com/tv360_1/manifest.mpd
            #EXTINF:-1 tvg-id="dup_movie" tvg-logo="https://example.com/m.png" group-title="LIVE EVENTS 🔴",Phim Lẻ Tĩnh
            https://kkphimplayer.com/movie/index.m3u8
            #EXTINF:-1 tvg-id="cola_1" tvg-logo="https://example.com/c.png" group-title="COLA TV SV1",Trận Bóng Đá 1
            https://colatv.example.com/live.m3u8
        """.trimIndent()

        val parsed = VmtTvParser.parse(sampleM3u)

        assertEquals("https://lichphatsong.io.vn/epg.xml", parsed.epgUrl)
        assertEquals(4, parsed.channels.size)

        val vtv1 = parsed.channels.first { it.name == "VTV1 HD" }
        assertEquals(VmtTvParser.GROUP_VTV, vtv1.curatedGroup)
        assertEquals("Dalvik/2.1.0", vtv1.userAgent)
        assertEquals("https://vtvgo.vn/", vtv1.referrer)
        assertFalse(vtv1.isDash)
        assertFalse(vtv1.isDuplicateContent)

        val tv360 = parsed.channels.first { it.name == "TV360+1" }
        assertEquals(VmtTvParser.GROUP_TV360_SPORT, tv360.curatedGroup)
        assertTrue(tv360.isDash)
        assertNotNull(tv360.clearKey)
        assertEquals("00112233445566778899aabbccddeeff", tv360.clearKey?.keyIdHex)
        assertEquals("ffeeddccbbaa99887766554433221100", tv360.clearKey?.keyHex)
        assertEquals("DRM", tv360.qualityBadge)

        val dupMovie = parsed.channels.first { it.name == "Phim Lẻ Tĩnh" }
        assertTrue(dupMovie.isDuplicateContent)

        val dupCola = parsed.channels.first { it.name == "Trận Bóng Đá 1" }
        assertTrue(dupCola.isDuplicateContent)
    }
}
