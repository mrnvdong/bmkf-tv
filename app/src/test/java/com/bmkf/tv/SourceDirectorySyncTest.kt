package com.bmkf.tv

import com.bmkf.tv.data.model.AppSettings
import com.bmkf.tv.data.model.DEFAULT_COLATV_URL
import com.bmkf.tv.data.model.DEFAULT_GAVANG_URL
import com.bmkf.tv.data.model.DEFAULT_XOILAC_URL
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.network.SourceDirectorySync
import com.bmkf.tv.data.storage.LocalStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceDirectorySyncTest {

    @Test
    fun `applyRegistryJson updates default and legacy domains without touching custom Stremio manifest`() {
        val initial = AppSettings(
            coBeWebBaseUrl = "https://cobephim.club",
            k20ManifestUrl = "https://custom.stremio.example/manifest.json",
            xoiLacUrl = "https://xoilacz.ca",
            gaVangUrl = "https://gavang69.com/",
            colaTvUrl = "https://colatv111.live/"
        )

        val payload = """
            {
              "version": 1,
              "healthyCount": 9,
              "totalCount": 10,
              "sources": {
                "kkphim": { "healthy": true, "url": "https://phimapi.net", "apiUrl": "https://phimapi.net" },
                "vsmov": { "healthy": true, "url": "https://vsmov.com/api", "apiUrl": "https://vsmov.com/api" },
                "cobephim": { "healthy": true, "url": "https://cobephim.live", "webUrl": "https://cobephim.live", "apiUrl": "https://newapi.darkbytes.xyz/api/v1" },
                "nguonc": { "healthy": true, "url": "https://phim.nguonc.com/api", "apiUrl": "https://phim.nguonc.com/api" },
                "khophim": { "healthy": false, "url": "https://dead.khophim.example", "webUrl": "https://dead.khophim.example", "apiUrl": "https://kp.streamhub.solutions/publisher" },
                "xoilac": { "healthy": true, "url": "https://xoilaczzs.mobi" },
                "gavang": { "healthy": true, "url": "https://gavangtv2026b.com" },
                "xoiche": { "healthy": true, "url": "https://xoiche.live" },
                "cola": { "healthy": true, "url": "https://colatvwsk.cc", "webUrl": "https://colatvwsk.cc", "apiUrl": "https://api.cltvlv.net" },
                "sutbong": { "healthy": true, "url": "https://sutbongtv.tv", "webUrl": "https://sutbongtv.live", "apiUrl": "https://biz.vnres.co/api/live/livingRoom" },
                "sportxz": { "healthy": true, "url": "https://sportxz.bond", "webUrl": "https://sportxz.bond", "apiUrl": "https://sportxz.bond" }
              }
            }
        """.trimIndent()

        val applied = SourceDirectorySync.applyRegistryJson(initial, payload, nowMs = 9999L)
        assertNotNull(applied)
        val res = applied!!
        assertEquals(9, res.healthyCount)
        assertEquals(10, res.totalCount)

        val next = res.updatedSettings
        assertEquals("https://phimapi.net", next.kkPhimBaseUrl)
        assertEquals("https://cobephim.live", next.coBeWebBaseUrl)
        assertEquals("https://newapi.darkbytes.xyz/api/v1", next.coBeApiBaseUrl)
        // Custom user Stremio manifest must never be overwritten!
        assertEquals("https://custom.stremio.example/manifest.json", next.k20ManifestUrl)
        // Unhealthy khophim entry must not overwrite working local URL
        assertEquals(initial.khoPhimWebBaseUrl, next.khoPhimWebBaseUrl)
        // Legacy dead sports URLs upgraded cleanly
        assertEquals("https://xoilaczzs.mobi", next.xoiLacUrl)
        assertEquals("https://gavangtv2026b.com", next.gaVangUrl)
        assertEquals("https://colatvwsk.cc", next.colaTvUrl)
        assertEquals("https://api.cltvlv.net", next.colaTvApiUrl)
        assertEquals("https://sutbongtv.live", next.sutBongUrl)
        assertEquals("https://biz.vnres.co/api/live/livingRoom", next.sutBongApiUrl)
        assertEquals("https://sportxz.bond", next.sportXzUrl)
        assertEquals(9999L, next.lastSourceSyncEpochMs)
        assertTrue(res.changedFields.contains("kkPhimBaseUrl"))
        assertTrue(res.changedFields.contains("colaTvUrl"))
        assertTrue(res.changedFields.contains("colaTvApiUrl"))
        assertTrue(res.changedFields.contains("sutBongUrl"))
        assertTrue(res.changedFields.contains("sportXzUrl"))
    }

    @Test
    fun `migrateSettings v12 replaces dead colatv111 xoilacz and gavang69 defaults`() {
        val old = AppSettings(
            schemaVersion = 9,
            xoiLacUrl = "https://xoilacz.ca",
            gaVangUrl = "https://gavang69.com/",
            colaTvUrl = "https://colatv111.live/"
        )
        val migrated = LocalStorage.migrateSettings(old, savedVersion = 9)
        assertEquals(13, migrated.schemaVersion)
        assertEquals(DEFAULT_XOILAC_URL, migrated.xoiLacUrl)
        assertEquals(DEFAULT_GAVANG_URL, migrated.gaVangUrl)
        assertEquals(DEFAULT_COLATV_URL, migrated.colaTvUrl)
    }

    @Test
    fun `Note 8 movieSpeed telemetry syncs into MovieSpeedRegistry and ranks Direct HLS above slow VSMov and WebView NguonC`() {
        MovieSpeedRegistry.resetForTests()
        // Before Note 8 measurement arrives, no fake Mbps string is emitted
        assertNull(MovieSpeedRegistry.measuredMbpsLabel(SourceId.KKPHIM))

        val payload = """
            {
              "version": 1,
              "healthyCount": 10,
              "totalCount": 10,
              "sources": {
                "kkphim": { "healthy": true, "url": "https://phimapi.com", "apiUrl": "https://phimapi.com" }
              },
              "movieSpeed": {
                "version": 1,
                "measuredBy": "note8-vn",
                "wanMode": "wifi",
                "updatedAt": 1797395000000,
                "ranking": ["showbox", "kkphim", "cobephim", "vsmov", "nguonc"],
                "metrics": {
                  "kkphim": { "ok": true, "apiLatencyMs": 280, "streamTtfbMs": 202, "throughputMbps": 8.33, "speedScore": 94, "tier": "fast" },
                  "cobephim": { "ok": true, "apiLatencyMs": 390, "streamTtfbMs": 214, "throughputMbps": 8.30, "speedScore": 93, "tier": "fast" },
                  "showbox": { "ok": true, "apiLatencyMs": 410, "streamTtfbMs": 277, "throughputMbps": 8.48, "speedScore": 94, "tier": "fast" },
                  "vsmov": { "ok": true, "apiLatencyMs": 620, "streamTtfbMs": 890, "throughputMbps": 1.35, "speedScore": 38, "tier": "slow" },
                  "nguonc": { "ok": true, "apiLatencyMs": 350, "streamTtfbMs": 410, "throughputMbps": 2.90, "speedScore": 54, "tier": "slow" }
                }
              }
            }
        """.trimIndent()

        SourceDirectorySync.applyRegistryJson(AppSettings(), payload, nowMs = 12345L)
        assertEquals("8.3 Mbps", MovieSpeedRegistry.measuredMbpsLabel(SourceId.KKPHIM))
        assertEquals("8.5 Mbps", MovieSpeedRegistry.measuredMbpsLabel(SourceId.SHOWBOX))

        val unsorted = listOf(
            EpisodeServer(
                serverName = "NguonC HLS • Vietsub",
                episodes = listOf(EpisodeItem(id = "nc1", name = "Full", embedUrl = "https://embed13.streamc.xyz/embed.php?hash=abc"))
            ),
            EpisodeServer(
                serverName = "VSMOV HLS • Vietsub",
                episodes = listOf(EpisodeItem(id = "vs1", name = "Full", embedUrl = "https://v8.streamvsmov.com/video/12345"))
            ),
            EpisodeServer(
                serverName = "ShowBox 4K",
                episodes = listOf(EpisodeItem(id = "sb1", name = "Full", slug = com.bmkf.tv.data.source.ShowBoxProvider.TIER_4K))
            ),
            EpisodeServer(
                serverName = "CoBePhim HLS • Vietsub",
                episodes = listOf(EpisodeItem(id = "cb1", name = "Full", coBeEpisodeId = 777L, k20VideoId = "cobephim:dune-2"))
            ),
            EpisodeServer(
                serverName = "KKPhim HLS • Vietsub",
                episodes = listOf(EpisodeItem(id = "kk1", name = "Full", streamUrl = "https://a.kvp1202.com/dune2/index.m3u8"))
            )
        )

        // When opening a Vietnamese movie (e.g. from VSMOV), fast Vietsub Direct HLS (KKPhim, CoBePhim) rank #1 & #2,
        // ShowBox 4K ranks #3, slow VSMOV ranks #4, and WebView-only NguonC ranks last (#5)!
        val sortedForVi = MovieSpeedRegistry.sortEpisodeServers(unsorted, primarySource = SourceId.VSMOV)
        assertEquals("KKPhim HLS • Vietsub", sortedForVi[0].serverName)
        assertEquals("CoBePhim HLS • Vietsub", sortedForVi[1].serverName)
        assertEquals("ShowBox 4K", sortedForVi[2].serverName)
        assertEquals("VSMOV HLS • Vietsub", sortedForVi[3].serverName)
        assertEquals("NguonC HLS • Vietsub", sortedForVi[4].serverName)

        // Runtime stall penalty on KKPhim automatically promotes CoBePhim above KKPhim
        MovieSpeedRegistry.recordPlaybackStallOrError(SourceId.KKPHIM)
        val afterStall = MovieSpeedRegistry.sortEpisodeServers(unsorted, primarySource = SourceId.VSMOV)
        assertEquals("CoBePhim HLS • Vietsub", afterStall[0].serverName)
    }

    @Test
    fun `Note 8 sportSpeed and tvSpeed rerank Live Sport providers, demote offline TV CDNs, and heal vmttvUrl`() {
        MovieSpeedRegistry.resetForTests()
        val payload = """
            {
              "version": 1,
              "healthyCount": 10,
              "totalCount": 10,
              "sources": {
                "kkphim": { "healthy": true, "url": "https://phimapi.com", "apiUrl": "https://phimapi.com" }
              },
              "sportSpeed": {
                "version": 1,
                "measuredBy": "note8-vn",
                "updatedAt": 1797396000000,
                "metrics": {
                  "gavang": { "ok": false, "streamTtfbMs": 5000, "throughputMbps": 0.0, "speedScore": 0 },
                  "cola": { "ok": true, "streamTtfbMs": 165, "throughputMbps": 15.2, "speedScore": 96 },
                  "sutbong": { "ok": true, "streamTtfbMs": 220, "throughputMbps": 11.4, "speedScore": 91 },
                  "xoiche": { "ok": true, "streamTtfbMs": 310, "throughputMbps": 7.5, "speedScore": 82 },
                  "xoilac": { "ok": true, "streamTtfbMs": 620, "throughputMbps": 3.2, "speedScore": 58 }
                }
              },
              "tvSpeed": {
                "version": 1,
                "measuredBy": "note8-vn",
                "updatedAt": 1797396000000,
                "resolvedVmttvUrl": "https://mirror.vmttv.example/playlist.m3u",
                "cdnMetrics": {
                  "vtvdigital": { "ok": false, "streamTtfbMs": 5000, "throughputMbps": 0.0, "speedScore": 0 },
                  "freem3u": { "ok": true, "streamTtfbMs": 155, "throughputMbps": 16.8, "speedScore": 97 },
                  "dethich": { "ok": true, "streamTtfbMs": 210, "throughputMbps": 12.0, "speedScore": 92 }
                }
              }
            }
        """.trimIndent()

        val applied = SourceDirectorySync.applyRegistryJson(AppSettings(), payload, nowMs = 54321L)
        assertNotNull(applied)
        assertEquals("https://mirror.vmttv.example/playlist.m3u", applied!!.updatedSettings.vmttvUrl)
        assertTrue(applied.changedFields.contains("vmttvUrl"))

        // Custom user M3U URL must never be overwritten by resolvedVmttvUrl
        val customApplied = SourceDirectorySync.applyRegistryJson(
            AppSettings(vmttvUrl = "https://my-private-iptv.example/custom.m3u"),
            payload,
            nowMs = 54321L
        )
        assertEquals("https://my-private-iptv.example/custom.m3u", customApplied!!.updatedSettings.vmttvUrl)

        // Sport tabs re-rank Cola TV #1, SutBong #2, and push offline GaVang to the end
        val orderedSport = MovieSpeedRegistry.sortSportShortKeys(listOf("gv", "sb", "xc", "cl", "xl"))
        assertEquals("cl", orderedSport[0])
        assertEquals("sb", orderedSport[1])
        assertEquals("gv", orderedSport.last())
        assertEquals("15.2 Mbps", MovieSpeedRegistry.measuredMbpsLabel(SourceId.SPORT_TV))

        // Live TV mirror rank demotes offline vtvdigital (56) below healthy freem3u (11) while keeping ClearKey MPD >= 60
        val vtvRank = MovieSpeedRegistry.dynamicTvMirrorRank(
            "https://vtvgolive-sctvdrm.vtvdigital.vn/manifest/vtv1/master.m3u8",
            basePriority = 10
        )
        val freeRank = MovieSpeedRegistry.dynamicTvMirrorRank(
            "https://freem3u.xyz/api/live/play.m3u8?vid=2",
            basePriority = 16
        )
        val mpdRank = MovieSpeedRegistry.dynamicTvMirrorRank(
            "https://vmttv.dpdns.org/vtv1/manifest.mpd",
            basePriority = 78,
            hasClearKey = true
        )
        assertTrue("Expected freem3u ($freeRank) < vtvdigital ($vtvRank) < mpd ($mpdRank)", freeRank < vtvRank && vtvRank < mpdRank)
    }
}
