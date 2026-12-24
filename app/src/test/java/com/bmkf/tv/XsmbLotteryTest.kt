package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.daily.XsmbLotteryRepository
import com.bmkf.tv.data.livetv.LiveChannelAggregator
import com.bmkf.tv.data.model.VoiceIntent
import com.bmkf.tv.data.voice.VietnameseIntentParser

class XsmbLotteryTest {

    @Test
    fun parsesXsktRssXmlWithAll27PrizesAndLotoHeadTable() {
        val sampleXskt = """
            <?xml version="1.0" encoding="utf-8"?><rss version="2.0">
            <channel>
            <item>
            <title>KẾT QUẢ XỔ SỐ MIỀN BẮC NGÀY 23/12 (Thứ Tư)</title>
            <description>
            ĐB: 85622
            1: 82876
            2: 08845 - 35881
            3: 53644 - 12154 - 88199 - 96725 - 74913 - 83178
            4: 3052 - 9575 - 6502 - 2955
            5: 3406 - 3633 - 1301 - 5796 - 6261 - 6850
            6: 493 - 497 - 557
            7: 54 - 08 - 38 - 35</description>
            </item>
            </channel>
            </rss>
        """.trimIndent()

        val days = XsmbLotteryRepository.parseRssXml(sampleXskt)
        assertEquals(1, days.size)
        val d = days[0]
        assertEquals("23/12", d.dateLabel)
        assertEquals("Thứ Tư", d.weekdayLabel)
        assertEquals("85622", d.special)
        assertEquals("22", d.specialLastTwo)
        assertEquals("82876", d.first)
        assertEquals(2, d.second.size)
        assertEquals(6, d.third.size)
        assertEquals(4, d.fourth.size)
        assertEquals(6, d.fifth.size)
        assertEquals(3, d.sixth.size)
        assertEquals(4, d.seventh.size)
        assertEquals(27, d.allPrizes.size)

        val heads = d.lotoByHead()
        assertEquals(10, heads.size)
        assertEquals(27, heads.sumOf { it.second.size })
        val head2 = heads.first { it.first == 2 }.second
        assertTrue("Head 2 must contain special tail 22", "22" in head2)
        assertTrue("Head 2 must contain 25", "25" in head2)
    }

    @Test
    fun parsesXosodaiphatRssXmlFallbackCleanly() {
        val sampleDaiPhat = """
            <?xml version="1.0" encoding="UTF-8"?><rss version="2.0"><channel>
            <item><title>KẾT QUẢ XỔ SỐ MIỀN BẮC NGÀY  22/12/2026 (Thứ 3)</title><description>
                DB: 47422
                G.1: 24804
                G.2: 61070 - 91823
                G.3: 64088 - 00866 - 73845 - 02347 - 82837 - 19346
                G.4: 8814 - 1573 - 4181 - 9156
                G.5: 7121 - 9082 - 4677 - 7833 - 4332 - 1598
                G.6: 714 - 238 - 701
                G.7: 93 - 38 - 52 - 46
            </description></item>
            </channel></rss>
        """.trimIndent()

        val days = XsmbLotteryRepository.parseRssXml(sampleDaiPhat)
        assertEquals(1, days.size)
        assertEquals("22/12/2026", days[0].dateLabel)
        assertEquals("Thứ Ba", days[0].weekdayLabel)
        assertEquals("47422", days[0].special)
        assertEquals(27, days[0].allPrizes.size)
    }

    @Test
    fun parsesVoiceCommandsForVtv3AndXsmbLotteryWithMovieGuard() {
        val seeds = LiveChannelAggregator.buildSeedChannels()

        val vtv3Intent = VietnameseIntentParser.parse("bật vtv3", seeds)
        assertTrue("Expected OpenChannel for 'bật vtv3', got $vtv3Intent", vtv3Intent is VoiceIntent.OpenChannel)
        assertEquals("vtv3", (vtv3Intent as VoiceIntent.OpenChannel).channel.id)

        val vtv3Phonetic = VietnameseIntentParser.parse("bật vê tê vê 3", seeds)
        assertTrue(vtv3Phonetic is VoiceIntent.OpenChannel)
        assertEquals("vtv3", (vtv3Phonetic as VoiceIntent.OpenChannel).channel.id)

        assertEquals(VoiceIntent.OpenXsmbLottery, VietnameseIntentParser.parse("xem kết quả xổ số miền bắc", seeds))
        assertEquals(VoiceIntent.OpenXsmbLottery, VietnameseIntentParser.parse("mở xổ số hôm nay", seeds))
        assertEquals(VoiceIntent.OpenXsmbLottery, VietnameseIntentParser.parse("xsmb", seeds))
        assertEquals(VoiceIntent.OpenXsmbLottery, VietnameseIntentParser.parse("đề hôm nay về bao nhiêu", seeds))

        val movieIntent = VietnameseIntentParser.parse("tìm phim xổ số", seeds)
        assertTrue("Movie guard must route 'tìm phim xổ số' to SearchMovies", movieIntent is VoiceIntent.SearchMovies)

        // Regression guards: must NOT false-trigger XSMB on unrelated phrases
        val nonLottery1 = VietnameseIntentParser.parse("để về nhà", seeds)
        assertTrue("'để về nhà' must NOT open XSMB", nonLottery1 !is VoiceIntent.OpenXsmbLottery)
        val nonLottery2 = VietnameseIntentParser.parse("thời tiết miền bắc hôm nay", seeds)
        assertTrue("'thời tiết miền bắc hôm nay' must NOT open XSMB", nonLottery2 !is VoiceIntent.OpenXsmbLottery)
    }
}
