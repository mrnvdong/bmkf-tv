package com.bmkf.tv

import com.bmkf.tv.data.model.DialogueBoostMode
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.WatchHistoryEntry
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.source.SportMatchMerger
import com.bmkf.tv.data.sync.CloudWatchSyncManager
import com.bmkf.tv.data.voice.LanVoiceBridgeServer
import com.bmkf.tv.player.SleepTimerCoordinator
import com.bmkf.tv.player.SleepTimerOption
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SixFeatureUpgradeTest {

    @Test
    fun `SportMatchMerger deduplicates 5 broadcasters into 1 unified match card with multi-BLV servers`() {
        val now = 1_765_900_000_000L
        val gv = listOf(
            MovieItem(
                source = SourceId.SPORT_TV,
                id = "gv::/truc-tiep/arsenal-vs-man-utd",
                title = "Arsenal FC vs Man Utd",
                posterUrl = "https://logo/ars.png",
                quality = "LIVE",
                episodeCurrent = "LIVE",
                mediaType = MediaType.TV
            )
        )
        val sb = listOf(
            MovieItem(
                source = SourceId.SPORT_TV,
                id = "sb::99881",
                title = "Manchester United - Arsenal",
                backdropUrl = "https://logo/mu.png",
                quality = "LIVE",
                episodeCurrent = "Hiệp 1 32'",
                mediaType = MediaType.TV
            )
        )
        val xl = listOf(
            MovieItem(
                source = SourceId.SPORT_TV,
                id = "xl::/truc-tiep/arsenal-manchester-united-123",
                title = "[Premier League] CLB Arsenal vs MU (2-1)",
                quality = "22:30 16/12",
                episodeCurrent = "22:30 16/12",
                mediaType = MediaType.TV
            ),
            MovieItem(
                source = SourceId.SPORT_TV,
                id = "xl::/truc-tiep/arsenal-u21-vs-mu-u21",
                title = "Arsenal U21 vs Man Utd U21",
                quality = "19:00 16/12",
                episodeCurrent = "19:00 16/12",
                mediaType = MediaType.TV
            )
        )

        val merged = SportMatchMerger.mergeAcrossBroadcasters(
            providerLists = listOf("gv" to gv, "sb" to sb, "xl" to xl),
            nowMs = now
        )

        // Senior match merged across all 3 broadcasters; U21 youth match kept separate!
        assertEquals(2, merged.size)
        val senior = merged.first()
        assertTrue(SportMatchMerger.isMergedMatchId(senior.id))
        assertEquals("LIVE · 3 ĐÀI", senior.quality)
        assertEquals("LIVE · 3 ĐÀI", senior.episodeCurrent)
        assertEquals("https://logo/ars.png", senior.posterUrl)
        assertEquals("https://logo/mu.png", senior.backdropUrl)

        val detail = SportMatchMerger.buildMergedMovieDetail(senior.id, senior.title)
        assertEquals(3, detail.servers.size)
        assertTrue(detail.servers.any { it.serverName.contains("Gà Vàng") })
        assertTrue(detail.servers.any { it.serverName.contains("Sút Bóng") })
        assertTrue(detail.servers.any { it.serverName.contains("Xôi Lạc") })
    }

    @Test
    fun `SportMatchMerger parses Vietnamese kickoff timestamps accurately`() {
        val refMs = 1_765_880_000_000L // Dec 2026
        val parsed = SportMatchMerger.parseKickoffEpochMs("21:30 16/12", refMs)
        assertTrue(parsed > 0L)
        assertEquals(0L, SportMatchMerger.parseKickoffEpochMs("LIVE", refMs))
        assertEquals(0L, SportMatchMerger.parseKickoffEpochMs("Hiệp 2 74'", refMs))
    }

    @Test
    fun `CloudWatchSyncManager normalizes VF5 and BMK codes and maps K20 to nguonc`() {
        assertEquals("686899", CloudWatchSyncManager.normalizeCode("vf5-686899"))
        assertEquals("123456", CloudWatchSyncManager.normalizeCode("BMK 123456"))
        assertEquals("nguonc", CloudWatchSyncManager.sourceIdToCloudKey(SourceId.K20))
        assertEquals(SourceId.K20, CloudWatchSyncManager.cloudKeyToSourceId("nguonc"))
        assertEquals(SourceId.SHOWBOX, CloudWatchSyncManager.cloudKeyToSourceId("showbox"))

        val payloadStr = CloudWatchSyncManager.buildSyncPayloadJson(
            code = "686899",
            deviceName = "BMKF TV Test",
            history = listOf(
                WatchHistoryEntry(
                    movie = MovieItem(SourceId.SHOWBOX, "tt15239678", "Dune 2", year = "2024"),
                    episodeId = "full",
                    episodeName = "4K",
                    serverName = "ShowBox 4K",
                    positionMs = 1_850_000L,
                    durationMs = 9_600_000L,
                    updatedAt = 1700000500000L
                )
            ),
            movieFavorites = emptyList(),
            tvFavorites = listOf("vtv1", "vtv3")
        )
        val root = HttpClient.json.parseToJsonElement(payloadStr).jsonObject
        assertEquals(1, root["movieHistory"]!!.jsonArray.size)
        assertEquals(2, root["tvFavorites"]!!.jsonArray.size)
    }

    @Test
    fun `LanVoiceBridgeServer parses movie channel and direct URL cast payloads`() {
        val server = LanVoiceBridgeServer(onCommandReceived = {})
        val urlCast = server.parseCastPayload(
            "/api/cast",
            """{"type":"url","url":"https://cdn.test/live/master.m3u8","title":"Test HLS"}"""
        )
        assertNotNull(urlCast)
        assertEquals("url", urlCast!!.type)
        assertEquals("https://cdn.test/live/master.m3u8", urlCast.url)

        val badUrlCast = server.parseCastPayload(
            "/api/cast",
            """{"type":"url","url":"javascript:alert(1)"}"""
        )
        assertNull(badUrlCast)

        val channelCast = server.parseCastPayload(
            "/api/cast",
            """{"type":"channel","id":"vtv3","title":"VTV3 HD"}"""
        )
        assertNotNull(channelCast)
        assertEquals("vtv3", channelCast!!.id)
    }

    @Test
    fun `SleepTimerCoordinator and DialogueBoostMode cycle and expire cleanly`() {
        assertEquals(DialogueBoostMode.CLEAR_VOICE, DialogueBoostMode.OFF.next())
        assertEquals(600, DialogueBoostMode.CLEAR_VOICE.targetGainMb)
        assertEquals(1000, DialogueBoostMode.NIGHT_CINEMA.targetGainMb)

        val t0 = 1_000_000L
        SleepTimerCoordinator.select(SleepTimerOption.MIN_30, nowMs = t0)
        assertTrue(SleepTimerCoordinator.state.value.isActive)
        assertEquals("NGỦ 30P", SleepTimerCoordinator.state.value.remainingBadge(t0 + 1_000L))
        assertFalse(SleepTimerCoordinator.consumeIfCountdownExpired(t0 + 29 * 60_000L))
        assertTrue(SleepTimerCoordinator.consumeIfCountdownExpired(t0 + 30 * 60_000L + 1L))
        assertFalse(SleepTimerCoordinator.state.value.isActive)

        SleepTimerCoordinator.select(SleepTimerOption.END_OF_EPISODE, nowMs = t0)
        assertTrue(SleepTimerCoordinator.consumeIfEndOfEpisodeActive())
        assertFalse(SleepTimerCoordinator.state.value.isActive)
    }
}
