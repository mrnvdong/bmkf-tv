package com.bmkf.tv

import com.bmkf.tv.data.livetv.LiveTvRepository
import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvRailGroupsTest {

    private fun fakeChannel(id: String, group: String, num: Int = 1): LiveChannel = LiveChannel(
        id = id,
        number = num,
        name = id.uppercase(),
        groupTitle = group,
        curatedGroup = group,
        streamUrl = "https://cdn.example.com/$id.m3u8"
    )

    @Test
    fun buildRailGroups_capsAtNineGroupsAndPlacesVtvCabRightAfterVtv() {
        val channels = listOf(
            fakeChannel("vtv1", VmtTvParser.GROUP_VTV, 1),
            fakeChannel("htv7", VmtTvParser.GROUP_HTV, 2),
            fakeChannel("onsports", VmtTvParser.GROUP_VTVCAB, 3),
            fakeChannel("sctv1", VmtTvParser.GROUP_SCTV, 4),
            fakeChannel("tv360_1", VmtTvParser.GROUP_TV360_SPORT, 5),
            fakeChannel("fifa_fast", VmtTvParser.GROUP_GLOBAL_SPORTS, 6),
            fakeChannel("hbo", VmtTvParser.GROUP_INTERNATIONAL, 7),
            fakeChannel("cctv1", VmtTvParser.GROUP_ASIAN, 8),
            fakeChannel("tvb1", VmtTvParser.GROUP_ENTERTAINMENT, 9),
            fakeChannel("thvl1", VmtTvParser.GROUP_LOCAL, 10),
            fakeChannel("vov1", VmtTvParser.GROUP_RADIO, 11),
            fakeChannel("event1", VmtTvParser.GROUP_EXTRA, 12),
            fakeChannel("custom1", "Custom Unmapped", 13)
        )

        val groups = LiveTvRepository.buildRailGroups(
            visible = channels,
            favoriteIds = listOf("vtv1", "onsports")
        )

        assertTrue("Expected <= 9 rail groups, got ${groups.size}", groups.size <= 9)
        assertEquals(9, groups.size)

        val titles = groups.map { it.title }
        assertEquals(LiveTvRepository.RAIL_FAVORITES, titles[0])
        val vtvIdx = titles.indexOf(LiveTvRepository.RAIL_VTV)
        val vtvcabIdx = titles.indexOf(LiveTvRepository.RAIL_VTVCAB)
        assertEquals("VTVcab must sit immediately below VTV for 1-tap switching", vtvIdx + 1, vtvcabIdx)

        val sportGroup = groups.first { it.title == LiveTvRepository.RAIL_SPORT }
        assertEquals(setOf("tv360_1", "fifa_fast"), sportGroup.channels.map { it.id }.toSet())

        val intlGroup = groups.first { it.title == LiveTvRepository.RAIL_INTERNATIONAL }
        assertEquals(setOf("hbo", "cctv1", "tvb1"), intlGroup.channels.map { it.id }.toSet())

        val radioOther = groups.first { it.title == LiveTvRepository.RAIL_RADIO_OTHER }
        assertEquals(setOf("vov1", "event1", "custom1"), radioOther.channels.map { it.id }.toSet())
    }

    @Test
    fun buildRailGroups_deduplicatesChannelsInsideMergedGroupsAndOmitsEmptyFavorites() {
        val channels = listOf(
            fakeChannel("hbo", VmtTvParser.GROUP_INTERNATIONAL, 1),
            fakeChannel("hbo", VmtTvParser.GROUP_ASIAN, 2),
            fakeChannel("vtv1", VmtTvParser.GROUP_VTV, 3)
        )

        val groups = LiveTvRepository.buildRailGroups(visible = channels, favoriteIds = emptyList())
        assertEquals(2, groups.size)
        assertEquals(LiveTvRepository.RAIL_VTV, groups[0].title)
        assertEquals(1, groups[1].channels.size)
    }

    @Test
    fun canonicalChannelKey_mergesFpsVariantsIntoSingleMultiMirrorChannel() {
        assertEquals("onsports+", VmtTvParser.canonicalChannelKey("On Sports + 50fps"))
        assertEquals("onsports+", VmtTvParser.canonicalChannelKey("ON Sports+ HD"))
        assertEquals("onsports", VmtTvParser.canonicalChannelKey("On Sports 50fps"))
        assertEquals("onsports", VmtTvParser.canonicalChannelKey("ON Sports HD"))
        assertEquals("onsportsnews", VmtTvParser.canonicalChannelKey("On Sports News 50fps"))
        assertEquals("onsportsnews", VmtTvParser.canonicalChannelKey("ON Sports News HD"))
    }
}
