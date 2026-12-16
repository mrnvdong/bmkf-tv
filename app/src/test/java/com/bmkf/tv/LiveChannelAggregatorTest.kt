package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.livetv.LiveChannelAggregator
import com.bmkf.tv.data.livetv.VmtTvParser

class LiveChannelAggregatorTest {

    @Test
    fun canonicalizesAndMergesMirrorsWithOfficialCdnFirst() {
        val vmttv = VmtTvParser.parse(
            """
            #EXTM3U url-tvg="https://lichphatsong.io.vn/epg.xml"
            #EXTINF:-1 tvg-id="vtv3hd" tvg-logo="https://img/vtv3.png" group-title="VTV",VTV3
            https://vmttv.dpdns.org/tv360/?id=vtv3
            #EXTINF:-1 tvg-id="dead360" group-title="Thể Thao",360 C3 Châu Âu
            https://vmttv.dpdns.org/tv360/?id=360-c3
            """.trimIndent(),
            sourceLabel = "vmttv"
        ).channels

        val extra = VmtTvParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="VTV",VTV3 (1080p)
            https://dethich.pw/vtv3/index.m3u8|User-Agent=CustomAgent&Referer=https://dethich.pw/
            #EXTINF:-1 group-title="HTV",HTV Sports (720p)
            https://dethich.pw/htvthethao/index.m3u8
            """.trimIndent(),
            sourceLabel = "iptv-org"
        ).channels

        val merged = LiveChannelAggregator.mergeSources(
            primaryVmttvChannels = vmttv,
            supplementalLists = listOf(extra),
            includeSeeds = true
        )

        val vtv3 = merged.first { it.id == "vtv3" }
        assertEquals("vtv3hd", vtv3.tvgId)
        assertTrue(vtv3.mirrors.size >= 3)
        // Official vtvdigital.vn must outrank flaky vmttv.dpdns.org!
        assertTrue(vtv3.streamUrl.contains("vtvdigital.vn"))
        assertTrue(vtv3.mirrors.last().url.contains("vmttv.dpdns.org"))
        assertFalse(vtv3.isDuplicateContent)

        // Pipe header parsed cleanly on supplemental mirror
        val dethichMirror = vtv3.mirrors.first { it.url.contains("dethich.pw") }
        assertTrue(dethichMirror.priority < 25)

        // HTV Sports canonicalizes into htvthethao seamlessly
        val htvSport = merged.first { it.id == "htvthethao" }
        assertEquals(VmtTvParser.GROUP_HTV, htvSport.curatedGroup)

        // Single-mirror flaky non-DRM vmttv.dpdns.org channel is hidden in clean mode
        val dead360 = merged.first { it.name == "360 C3 Châu Âu" }
        assertTrue(dead360.isDuplicateContent)
    }

    @Test
    fun parsesKodiPipeHeadersAndManifestTypeTypo() {
        val parsed = VmtTvParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Thể Thao",TV360 Test
            #KODIPROP:inpustream.adaptive.manifest_type=mpd
            https://proxy.example.com/tv360?id=1|User-Agent=Dalvik%2F2.1.0&Referer=https%3A%2F%2Ftv360.vn%2F
            #EXTINF:-1 group-title="SCTV",SCTV Broken Multicast
            http://192.168.1.1:4022/udp/225.1.1.1:30120
            """.trimIndent(),
            sourceLabel = "test"
        )
        assertEquals(1, parsed.channels.size)
        val ch = parsed.channels[0]
        assertTrue(ch.isDash)
        assertEquals("https://proxy.example.com/tv360?id=1", ch.streamUrl)
        assertEquals("Dalvik/2.1.0", ch.userAgent)
        assertEquals("https://tv360.vn/", ch.referrer)
    }

    @Test
    fun keepsVtv6SeparateFromVtv10AndReroutesLegacyVtvDigitalVtv6UrlToVtv10() {
        val khanh71 = VmtTvParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="VTV",VTV6
            https://vtvgolive-sctvdrm.vtvdigital.vn/manifest/vtv6/master.m3u8
            """.trimIndent(),
            sourceLabel = "khanh71"
        ).channels

        val merged = LiveChannelAggregator.mergeSources(
            primaryVmttvChannels = emptyList(),
            supplementalLists = listOf(khanh71),
            includeSeeds = true
        )

        val vtv6 = merged.first { it.id == "vtv6" }
        val vtv10 = merged.first { it.id == "vtv10" }

        assertEquals(6, vtv6.number)
        assertTrue(vtv6.mirrors.none { it.url.contains("vtvdigital.vn/manifest/vtv6") })
        assertTrue(vtv6.streamUrl.contains("dethich.pw/vtv6"))
        assertTrue(vtv10.streamUrl.contains("vtvdigital.vn/manifest/vtv6"))
        assertTrue(vtv10.mirrors.any { it.url.contains("dethich.pw/vtv10") })
    }

    @Test
    fun poolsClearKeyAcrossDuplicateMirrorsAndKeepsPlainHlsTv360PlusVisible() {
        val source1 = VmtTvParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Thể Thao",TV360+1
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100
            https://example.com/tv360/mpd.php?id=1&cdn=1
            #EXTINF:-1 group-title="Thể Thao",TV360+9
            https://vmttv.dpdns.org/tv360/?id=tv360-9
            """.trimIndent(),
            sourceLabel = "vmttv"
        ).channels

        val source2 = VmtTvParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Thể Thao",TV360+1
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=11223344556677889900aabbccddeeff:0011223344556677889900aabbccddee
            https://example.com/tv360/mpd.php?id=1&cdn=2
            """.trimIndent(),
            sourceLabel = "backup"
        ).channels

        val merged = LiveChannelAggregator.mergeSources(
            primaryVmttvChannels = source1,
            supplementalLists = listOf(source2),
            includeSeeds = false
        )

        val ch1 = merged.first { it.id == "tv360+1" }
        assertEquals(2, ch1.mirrors.size)
        assertTrue(ch1.clearKey!!.extraKeys.containsKey("00112233445566778899aabbccddeeff"))
        assertTrue(ch1.clearKey!!.extraKeys.containsKey("11223344556677889900aabbccddeeff"))

        val ch9 = merged.first { it.id == "tv360+9" }
        assertFalse(ch9.isDuplicateContent)
    }

    @Test
    fun seedsOfficialGlobalFastSportsChannelsWithoutDisturbingNationalNumbers() {
        val merged = LiveChannelAggregator.mergeSources(
            primaryVmttvChannels = emptyList(),
            supplementalLists = emptyList(),
            includeSeeds = true
        )
        val vtv1 = merged.first { it.id == "vtv1" }
        val vtv6 = merged.first { it.id == "vtv6" }
        assertEquals(1, vtv1.number)
        assertEquals(6, vtv6.number)

        val globalFast = merged.filter { it.curatedGroup == VmtTvParser.GROUP_GLOBAL_SPORTS }
        assertEquals(28, globalFast.size)
        val fifa = globalFast.first { it.id == "fast_fifaplus" }
        assertTrue(fifa.logoUrl.startsWith("https://"))
        assertTrue(fifa.mirrors.size >= 2)
        val redBull = globalFast.first { it.id == "fast_redbull_tv" }
        assertEquals(4, redBull.mirrors.size)
        // Ensure zero raw IP streams exist in the official FAST/FTA sports catalog
        val rawIpRegex = Regex("""^https?://\d+\.\d+\.\d+\.\d+""")
        assertTrue(globalFast.all { ch -> ch.mirrors.none { rawIpRegex.containsMatchIn(it.url) } })
    }

    @Test
    fun preservesInternationalAndAsianGroupsAheadOfLocalAndBlocksDisguisedMulticastHijackers() {
        val intlIdx = VmtTvParser.CURATED_GROUP_ORDER.indexOf(VmtTvParser.GROUP_INTERNATIONAL)
        val asianIdx = VmtTvParser.CURATED_GROUP_ORDER.indexOf(VmtTvParser.GROUP_ASIAN)
        val localIdx = VmtTvParser.CURATED_GROUP_ORDER.indexOf(VmtTvParser.GROUP_LOCAL)
        assertTrue(intlIdx in 1 until localIdx)
        assertTrue(asianIdx in (intlIdx + 1) until localIdx)

        val vmttv = VmtTvParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Quốc Tế",ABC Australia
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=11111111111111111111111111111111:22222222222222222222222222222222
            https://s935.cdn.mytvnet.vn/pkg20/live_dzones/aplus.smil/manifest.mpd
            #EXTINF:-1 group-title="Quốc Tế",HBO
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=33333333333333333333333333333333:44444444444444444444444444444444
            https://s2129134.cdn.mytvnet.vn/pkg20/live_dzones/hbo.smil/manifest.mpd
            #EXTINF:-1 group-title="📦| In The Box",Hollywood Classics
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=55555555555555555555555555555555:66666666666666666666666666666666
            https://livevlisctcdnw.seenow.vn/Live_DASHDRM1/HC/manifest.mpd
            #EXTINF:-1 group-title="Quốc Tế",Asian Food Network
            https://freem3u.xyz/api/live/play.m3u8?vid=215
            #EXTINF:-1 group-title="Quốc Tế",Da Vinci HD
            https://vmttv.dpdns.org/tv360/?id=davinci-hd
            #EXTINF:-1 group-title="🇹🇭| Thái Lan",MONOMAX SPORT
            http://3bb.engatetv.com:25461/hstn/line/14
            #EXTINF:-1 group-title="🇨🇳| Trung Quốc",CCTV10
            http://74.91.26.218:82/live/cctv10hd.m3u8
            #EXTINF:-1 group-title="🇨🇳| Trung Quốc",CCTV5+
            https://cdn.qd.je/163189/cctv5p
            #EXTINF:-1 group-title="🇨🇳| Trung Quốc",CCTV5
            https://cdn.qd.je/163189/cctv5
            """.trimIndent(),
            sourceLabel = "vmttv"
        ).channels

        val pollutedSupp = VmtTvParser.parse(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Movies",HBO HD
            http://khaitv.giize.com:8090/225.1.4.90:30120?pkt_size=1316&buffer_size=409600
            #EXTINF:-1 group-title="Movies",Hollywood Classics
            https://toiyeuvietnam.dpdns.org/Start/VMT678_HW
            #EXTINF:-1 group-title="Cooking",Asian Food Network Vietnam
            https://freem3u.xyz/api/live/play.m3u8?vid=215
            """.trimIndent(),
            sourceLabel = "thung65-free"
        ).channels

        assertTrue(pollutedSupp.none { it.streamUrl.contains("khaitv.giize.com") || it.streamUrl.contains("toiyeuvietnam.dpdns.org") })

        val merged = LiveChannelAggregator.mergeSources(
            primaryVmttvChannels = vmttv,
            supplementalLists = listOf(pollutedSupp),
            includeSeeds = true
        )

        val intl = merged.filter { it.curatedGroup == VmtTvParser.GROUP_INTERNATIONAL }
        val asian = merged.filter { it.curatedGroup == VmtTvParser.GROUP_ASIAN }

        assertEquals("hbo", intl.first().id)
        assertTrue(intl.first().streamUrl.contains("cdn.mytvnet.vn"))
        assertTrue(intl.indexOfFirst { it.id == "abcaustralia" } > 0)

        val hw = intl.first { it.id == "hollywoodclassics" }
        assertTrue(hw.streamUrl.contains("seenow.vn"))

        assertEquals(1, merged.count { it.name.contains("Asian Food", ignoreCase = true) })
        assertTrue(intl.any { it.id == "davinci" && !it.isDuplicateContent })

        assertTrue(asian.any { it.name == "MONOMAX SPORT" })
        val c5 = asian.indexOfFirst { it.id == "cctv5" }
        val c5p = asian.indexOfFirst { it.id == "cctv5+" }
        val c10 = asian.indexOfFirst { it.id == "cctv10" }
        assertTrue(c5 in 0 until c5p && c5p < c10)
    }
}
