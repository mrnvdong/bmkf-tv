package com.bmkf.tv

import com.bmkf.tv.data.source.SportMatchMerger
import com.bmkf.tv.data.source.SportXzClient
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportXzClientTest {

    @Test
    fun `parses nested SportXZ events JSON slash timestamps pipe headers and ClearKey pairs`() {
        val sampleEvents = """
            {
              "last_updated": "2026-12-27T14:00:00Z",
              "events": {
                "events": [
                  {
                    "id": 16168,
                    "title": "Arsenal vs Chelsea",
                    "cat": "Football",
                    "eventInfo": {
                      "teamA": "Arsenal",
                      "teamB": "Chelsea",
                      "teamAFlag": "https://e0.365dm.com/football/badges/96/114.png",
                      "teamBFlag": "https://img.sofascore.com/api/v1/team/38/image",
                      "eventName": "Premier League",
                      "isHot": "1",
                      "Status": "Live",
                      "startTime": "2026/12/27 14:00:00 +0000",
                      "endTime": "2026/12/27 16:20:00 +0000"
                    },
                    "channels_data": [
                      {
                        "title": "SKY SPORT PL - AQ",
                        "link": "https://otte.cache.aiv-cdn.net/dub-nitro/live/clients/dash/enc/skypl/out/v1/cenc.mpd",
                        "type": 7,
                        "api": "1106fb025da5b31657618344099c6c14:788284538616a73b56214e90196a6e0f"
                      },
                      {
                        "title": "SKY SPORTS EPL",
                        "link": "https://bl.rutube.ru/route/sky/index.m3u8|user-agent=CustomUA&Referer=https://embed.example/",
                        "type": 0,
                        "api": ""
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val entries = SportXzClient.parseEventsJson(sampleEvents, "https://sportxz.fun")
        assertEquals(1, entries.size)
        val e = entries.first()
        assertEquals("event:16168", e.key)
        assertEquals("Arsenal vs Chelsea", e.title)
        assertEquals("21:00 27/12", e.kickoffVn)
        assertTrue(e.isLive)
        // Hotlink-protected e0.365dm.com badge rewritten to SportXZ proxy badge endpoint
        assertEquals("https://sportxz.fun/api/badge?id=114", e.homeLogoUrl)
        assertEquals(2, e.streams.size)

        // Direct HTTPS HLS ordered #1, ClearKey DASH #2 with parsed 32-char hex ClearKeySpec
        val hls = e.streams.first { it.isHls }
        assertEquals("https://bl.rutube.ru/route/sky/index.m3u8", hls.url)
        assertEquals("CustomUA", hls.headers["User-Agent"])
        assertEquals("https://embed.example/", hls.headers["Referer"])

        val dash = e.streams.first { it.isDash }
        assertNotNull(dash.clearKey)
        assertTrue(dash.clearKey!!.isValid)
        assertEquals("1106fb025da5b31657618344099c6c14", dash.clearKey!!.keyIdHex)
        assertEquals("788284538616a73b56214e90196a6e0f", dash.clearKey!!.keyHex)
    }

    @Test
    fun `parses SportXZ 24-7 international channel bouquets and merges SportXZ fixtures with VN BLV broadcasters`() {
        val sampleChannels = """
            [
              {
                "name": "TNT Sports",
                "logo": "https://cdn.example/tnt.png",
                "channels": [
                  {
                    "data": {
                      "name": "TNT SPORTS 1",
                      "url": "https://otte.cache.aiv-cdn.net/tnt1/cenc.mpd",
                      "k1": "aaaa1111bbbb2222cccc3333dddd4444",
                      "k2": "5555eeee6666ffff7777aaaa8888bbbb"
                    }
                  }
                ]
              }
            ]
        """.trimIndent()

        val bouquets = SportXzClient.parseChannelsJson(sampleChannels, "https://sportxz.fun")
        assertEquals(1, bouquets.size)
        assertEquals("bouquet:tnt-sports", bouquets.first().key)
        assertEquals("aaaa1111bbbb2222cccc3333dddd4444", bouquets.first().streams.first().clearKey?.keyIdHex)

        // Verify SportMatchMerger merges sx:: fixtures seamlessly with Gà Vàng BLV
        val gvItem = MovieItem(
            source = SourceId.SPORT_TV,
            id = "gv::/truc-tiep/arsenal-vs-chelsea",
            title = "CLB Arsenal vs Chelsea FC",
            quality = "LIVE",
            episodeCurrent = "LIVE",
            mediaType = MediaType.TV
        )
        val sxItem = MovieItem(
            source = SourceId.SPORT_TV,
            id = "sx::event:16168",
            title = "Arsenal vs Chelsea",
            quality = "LIVE",
            episodeCurrent = "21:00 27/12",
            mediaType = MediaType.TV
        )
        val merged = SportMatchMerger.mergeAcrossBroadcasters(
            listOf("gv" to listOf(gvItem), "sx" to listOf(sxItem))
        )
        assertEquals(1, merged.size)
        assertEquals("LIVE · 2 ĐÀI", merged.first().quality)
        val detail = SportMatchMerger.buildMergedMovieDetail(merged.first().id, merged.first().title)
        assertEquals(2, detail.servers.size)
        assertTrue(detail.servers.any { it.serverName.contains("SportXZ") })
    }
}
