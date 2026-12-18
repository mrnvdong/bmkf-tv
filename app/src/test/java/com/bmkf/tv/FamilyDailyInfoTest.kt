package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.daily.FamilyDailyInfoRepository
import com.bmkf.tv.data.daily.VietnameseLunarCalendar
import com.bmkf.tv.data.model.HomeFuelPreference
import com.bmkf.tv.data.model.HomeGoldPreference
import com.bmkf.tv.data.model.VoiceIntent
import com.bmkf.tv.data.voice.VietnameseIntentParser

class FamilyDailyInfoTest {

    @Test
    fun `lunar calendar accurately computes Tet 2024 2025 2026 and 2025 leap month 6`() {
        // Tết Giáp Thìn: 2024-02-10 -> Mùng 1 tháng 1 năm 2024 Âm lịch
        val tet2024 = VietnameseLunarCalendar.summarizeSolarDate(10, 2, 2024)
        assertEquals(1, tet2024.lunar.day)
        assertEquals(1, tet2024.lunar.month)
        assertEquals(2024, tet2024.lunar.year)
        assertFalse(tet2024.lunar.isLeapMonth)
        assertEquals("Giáp Thìn", tet2024.yearCanChi)
        assertEquals("Thứ Bảy", tet2024.weekdayVi)
        assertEquals(0, tet2024.daysToNextRamOrMung1)

        // Tết Ất Tỵ: 2025-01-29 -> Mùng 1 tháng 1 năm 2025 Âm lịch
        val tet2025 = VietnameseLunarCalendar.summarizeSolarDate(29, 1, 2025)
        assertEquals(1, tet2025.lunar.day)
        assertEquals(1, tet2025.lunar.month)
        assertEquals(2025, tet2025.lunar.year)
        assertEquals("Ất Tỵ", tet2025.yearCanChi)

        // Năm 2025 nhuận tháng 6 Âm lịch: 2025-07-25 -> Mùng 1 tháng 6 nhuận năm Ất Tỵ
        val leap2025 = VietnameseLunarCalendar.summarizeSolarDate(25, 7, 2025)
        assertEquals(1, leap2025.lunar.day)
        assertEquals(6, leap2025.lunar.month)
        assertTrue(leap2025.lunar.isLeapMonth)
        assertTrue(leap2025.homeStripValue.contains("+"))

        // Tết Bính Ngọ: 2026-02-17 -> Mùng 1 tháng 1 năm 2026 Âm lịch; hôm trước 2026-02-16 là 29 tháng Chạp (Tất Niên!)
        val giaoThua29 = VietnameseLunarCalendar.summarizeSolarDate(16, 2, 2026)
        assertEquals(29, giaoThua29.lunar.day)
        assertEquals(12, giaoThua29.lunar.month)
        assertTrue(giaoThua29.holidayOrMilestoneVi.contains("Giao Thừa"))

        val tet2026 = VietnameseLunarCalendar.summarizeSolarDate(17, 2, 2026)
        assertEquals(1, tet2026.lunar.day)
        assertEquals(1, tet2026.lunar.month)
        assertEquals(2026, tet2026.lunar.year)
        assertEquals("Bính Ngọ", tet2026.yearCanChi)
        assertTrue(tet2026.holidayOrMilestoneVi.contains("Tết Nguyên Đán"))

        // Ca khó nổi tiếng của lịch Hồ Ngọc Đức: năm Quý Sửu 2033 nhuận tháng 11 Âm lịch (2033-12-22 -> 01/11 nhuận)
        val leap2033 = VietnameseLunarCalendar.summarizeSolarDate(22, 12, 2033)
        assertEquals(1, leap2033.lunar.day)
        assertEquals(11, leap2033.lunar.month)
        assertTrue(leap2033.lunar.isLeapMonth)
        assertEquals("Quý Sửu", leap2033.yearCanChi)
    }

    @Test
    fun `lunar calendar computes accurate Ram countdown and auspicious hours for Dec 2026`() {
        // 2026-12-18 (Thứ Sáu) -> 10/11/2026 Âm lịch (năm Bính Ngọ), còn 5 ngày tới Rằm 15/11 (23/12 DL)
        val dec18 = VietnameseLunarCalendar.summarizeSolarDate(18, 12, 2026)
        assertEquals("Thứ Sáu", dec18.weekdayVi)
        assertEquals(10, dec18.lunar.day)
        assertEquals(11, dec18.lunar.month)
        assertEquals(2026, dec18.lunar.year)
        assertEquals("Bính Ngọ", dec18.yearCanChi)
        assertEquals(5, dec18.daysToNextRamOrMung1)
        assertTrue(dec18.holidayOrMilestoneVi.contains("Rằm tháng 11"))
        assertEquals(6, dec18.auspiciousHoursVi.split(" · ").size)

        // 2026-12-22 -> 14/11 Âm lịch -> "Mai Rằm" shown right on Home Glance Strip!
        val dec22 = VietnameseLunarCalendar.summarizeSolarDate(22, 12, 2026)
        assertEquals(14, dec22.lunar.day)
        assertEquals(1, dec22.daysToNextRamOrMung1)
        assertEquals("Mai Rằm", dec22.nextMilestoneShortVi)
        assertTrue(dec22.homeStripValue.contains("Mai Rằm"))
    }

    @Test
    fun `gold parsers parse vang today json and webgia sjc html accurately into VND per luong`() {
        val sampleJson = """
            {
              "success": true,
              "prices": {
                "SJL1L10": { "name": "SJC 9999", "buy": 134000000, "sell": 136000000, "change_sell": 500000 },
                "SJ9999": { "name": "Nhẫn SJC", "buy": 131500000, "sell": 133800000, "change_sell": -200000 },
                "XAUUSD": { "name": "Vàng Thế Giới", "buy": 3325.4, "sell": 3327.0, "change_sell": 14.5 }
              }
            }
        """.trimIndent()

        val parsedJson = FamilyDailyInfoRepository.parseVangTodayJson(sampleJson)
        assertNotNull(parsedJson)
        assertEquals(2, parsedJson!!.quotes.size)
        val sjc = FamilyDailyInfoRepository.selectHomeGold(parsedJson.quotes, HomeGoldPreference.SJC)
        val ring = FamilyDailyInfoRepository.selectHomeGold(parsedJson.quotes, HomeGoldPreference.RING_9999)
        assertNotNull(sjc)
        assertNotNull(ring)
        assertEquals(136_000_000L, sjc!!.sellPerLuongVnd)
        assertEquals("136,0", FamilyDailyInfoRepository.formatTrieuPerLuong(sjc.sellPerLuongVnd))
        assertEquals("13,60", FamilyDailyInfoRepository.formatTrieuPerChi(sjc.sellPerLuongVnd))
        assertEquals("▲ Tăng 500.000 đ/lượng", FamilyDailyInfoRepository.formatGoldDeltaVi(sjc.changeSellPerLuongVnd))
        assertEquals(133_800_000L, ring!!.sellPerLuongVnd)
        assertEquals("133,8", FamilyDailyInfoRepository.formatTrieuPerLuong(ring.sellPerLuongVnd))
        assertEquals(3327.0, parsedJson.worldUsd!!, 0.01)

        // Fallback HTML (webgia.com reports đồng/chỉ -> normalized x10 to đồng/lượng)
        val sampleHtml = """
            <table>
              <tr><td>TP.HCM</td><td>Vàng SJC 1L, 10L, 1KG</td><td>13.400.000</td><td>13.600.000</td></tr>
              <tr><td>Vàng nhẫn SJC 99,99% 1 chỉ, 2 chỉ, 5 chỉ</td><td>13.150.000</td><td>13.380.000</td></tr>
            </table>
        """.trimIndent()
        val parsedHtml = FamilyDailyInfoRepository.parseWebGiaSjcHtml(sampleHtml)
        assertNotNull(parsedHtml)
        assertEquals(2, parsedHtml!!.quotes.size)
        assertEquals(136_000_000L, parsedHtml.quotes.first { it.code == "SJC" }.sellPerLuongVnd)
        assertEquals(133_800_000L, parsedHtml.quotes.first { it.code == "RING_9999" }.sellPerLuongVnd)
    }

    @Test
    fun `vietcombank xml and petrolimex html parsers extract clean VND values`() {
        val vcbXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <ExrateList>
              <DateTime>12/18/2026 10:00:00 AM</DateTime>
              <Exrate CurrencyCode="USD" CurrencyName="US DOLLAR" Buy="25,820.00" Transfer="25,850.00" Sell="26,230.00" />
              <Exrate CurrencyCode="EUR" CurrencyName="EURO" Buy="29,400.00" Transfer="29,690.00" Sell="30,950.00" />
            </ExrateList>
        """.trimIndent()

        val fx = FamilyDailyInfoRepository.parseVietcombankXml(vcbXml)
        assertNotNull(fx)
        val usd = fx!!.quotes.first { it.code == "USD" }
        assertEquals(25_820L, usd.buyCashVnd)
        assertEquals(25_850L, usd.buyTransferVnd)
        assertEquals(26_230L, usd.sellVnd)
        assertEquals("26.230", FamilyDailyInfoRepository.formatDotVnd(usd.sellVnd))

        val petrolimexHtml = """
            <table>
              <tr><th>Sản phẩm</th><th>Vùng 1</th><th>Vùng 2</th></tr>
              <tr><th>Xăng E10 RON 95 mức 5</th><td>20.340</td><td>20.740</td></tr>
              <tr><th>Xăng E10 RON 95 mức 3</th><td>18.040</td><td>18.400</td></tr>
              <tr><th>Xăng E5 RON 92 mức 2</th><td>17.340</td><td>17.680</td></tr>
              <tr><th>Dầu DO 0,001S mức 5</th><td>24.280</td><td>24.760</td></tr>
              <tr><th>Dầu DO 0,05S mức 2</th><td>22.180</td><td>22.620</td></tr>
            </table>
        """.trimIndent()

        val fuel = FamilyDailyInfoRepository.parseWebGiaPetrolimexHtml(petrolimexHtml)
        assertNotNull(fuel)
        assertEquals(5, fuel!!.quotes.size)
        val ron95 = FamilyDailyInfoRepository.selectHomeFuel(fuel.quotes, HomeFuelPreference.RON95)
        val e5 = FamilyDailyInfoRepository.selectHomeFuel(fuel.quotes, HomeFuelPreference.E5_RON92)
        val diesel = FamilyDailyInfoRepository.selectHomeFuel(fuel.quotes, HomeFuelPreference.DIESEL)
        // Must prioritize standard mass-market RON 95-III (18.040) and DO 0.05S (22.180) over Mức 5!
        assertEquals(18_040L, ron95!!.zone1Vnd)
        assertEquals(17_340L, e5!!.zone1Vnd)
        assertEquals(22_180L, diesel!!.zone1Vnd)
    }

    @Test
    fun `official petrolimex cms json topi delta and anti-freeze consensus prevent frozen fuel prices`() {
        val officialPlxJson = """
            {
              "Objects": [
                {"Title":"Xăng E10 RON 95-V","Alias":"e10-ron-95-v","Status":"Published","Zone1Price":20340,"Zone2Price":20740,"LastModified":"2026-12-17T07:50:08.947Z"},
                {"Title":"Xăng E10 RON 95-III","Alias":"e10-ron-95-iii","Status":"Published","Zone1Price":18040,"Zone2Price":18400,"LastModified":"2026-12-17T07:50:28.048Z"},
                {"Title":"Xăng E5 RON 92-II","Alias":"e5-ron-92-ii","Status":"Published","Zone1Price":17340,"Zone2Price":17680,"LastModified":"2026-12-17T07:50:48.774Z"},
                {"Title":"DO 0,001S-V","Alias":"do-0001s-v","Status":"Published","Zone1Price":24280,"Zone2Price":24760,"LastModified":"2026-12-17T07:51:14.374Z"},
                {"Title":"DO 0,05S-II","Alias":"do-005s-ii","Status":"Published","Zone1Price":22180,"Zone2Price":22620,"LastModified":"2026-12-17T07:51:39.337Z"}
              ]
            }
        """.trimIndent()

        val plx = FamilyDailyInfoRepository.parsePetrolimexOfficialJson(officialPlxJson)
        assertNotNull(plx)
        assertEquals(5, plx!!.quotes.size)
        assertTrue(plx.effectiveEpochMs > 0L)
        assertEquals("Kỳ điều hành 17/12", FamilyDailyInfoRepository.formatFuelCycleDateVi(plx.effectiveEpochMs))

        val topiHtml = """
            <table>
              <tr><th>Sản phẩm</th><th>Vùng 1 (VNĐ/Lít)</th><th>Vùng 2 (VNĐ/Lít)</th></tr>
              <tr><td>Xăng E10 RON 95-V</td><td>20.340 đ</td><td>20.740 đ</td></tr>
              <tr><td>Xăng E10 RON 95-III</td><td>18.040 đ</td><td>18.400 đ</td></tr>
              <tr><td>Xăng E5 RON 92-II</td><td>17.340 đ</td><td>17.680 đ</td></tr>
              <tr><td>DO 0,05S-II</td><td>22.180 đ</td><td>22.620 đ</td></tr>
            </table>
            <table>
              <tr><th>Mặt hàng</th><th>VNĐ/Lít</th><th>Điều chỉnh (tăng/giảm)</th></tr>
              <tr><td>Xăng E10 RON 95-III</td><td>18.040 đ</td><td>-690 đ</td></tr>
              <tr><td>Xăng E5 RON 92-II</td><td>17.340 đ</td><td>-580 đ</td></tr>
              <tr><td>DO 0,05S-II</td><td>22.180 đ</td><td>-1.620 đ</td></tr>
            </table>
        """.trimIndent()
        val topi = FamilyDailyInfoRepository.parseTopiFuelHtml(topiHtml)
        assertNotNull(topi)

        // Scenario A: Webgia scraper froze at old higher price (20.500 đ), while Official Petrolimex HQ updated yesterday (18.040 đ)
        val frozenWebgia = FamilyDailyInfoRepository.parseWebGiaPetrolimexHtml(
            "<table><tr><td>Xăng E10 RON 95 mức 3</td><td>20.500</td><td>20.900</td></tr></table>"
        )
        val nowDec18 = plx.effectiveEpochMs + 24L * 3600_000L
        val winnerA = FamilyDailyInfoRepository.arbitrateFuelCandidates(plx, topi, frozenWebgia, nowDec18)
        assertNotNull(winnerA)
        val ron95A = FamilyDailyInfoRepository.selectHomeFuel(winnerA!!.quotes, HomeFuelPreference.RON95)!!
        assertEquals(18_040L, ron95A.zone1Vnd)
        assertEquals(-690L, ron95A.changeZone1Vnd)
        assertEquals("▼ -690 đ", FamilyDailyInfoRepository.formatFuelDeltaVi(ron95A.changeZone1Vnd))

        // Scenario B: Official CMS entity hypothetically froze 25 days ago at 20.500 đ, while BOTH Topi & Webgia agree on dropped 18.040 đ!
        val stalePlx = frozenWebgia!!.copy(effectiveEpochMs = nowDec18 - 25L * 86_400_000L)
        val freshWebgia = FamilyDailyInfoRepository.parseWebGiaPetrolimexHtml(
            "<table><tr><td>Xăng E10 RON 95 mức 3</td><td>18.040</td><td>18.400</td></tr></table>"
        )
        val winnerB = FamilyDailyInfoRepository.arbitrateFuelCandidates(stalePlx, topi, freshWebgia, nowDec18)
        assertEquals(18_040L, FamilyDailyInfoRepository.selectHomeFuel(winnerB!!.quotes, HomeFuelPreference.RON95)!!.zone1Vnd)

        // Scenario C: Thursday 15:01 cutoff forces immediate refresh even if last fetched 3 minutes earlier at 14:58!
        val thu1458 = plx.effectiveEpochMs // 2026-12-17 14:51:39 ICT (Thursday!)
        val thu1502 = thu1458 + 11 * 60_000L // 15:02:39 ICT
        assertTrue(
            FamilyDailyInfoRepository.isFuelRefreshDue(
                nowMs = thu1502,
                lastUpdatedMs = thu1458,
                effectiveEpochMs = thu1458 - 7L * 86_400_000L,
                hasQuotes = true,
                force = false
            )
        )

        // Scenario D: Local delta memory computes -690 đ automatically when Petrolimex drops from 18.730 -> 18.040 before aggregators update
        val oldQuotes = listOf(ron95A.copy(zone1Vnd = 18_730L, changeZone1Vnd = 0L))
        val newRawQuotes = listOf(ron95A.copy(zone1Vnd = 18_040L, changeZone1Vnd = 0L))
        val (deltaEnriched, _) = FamilyDailyInfoRepository.applyLocalFuelDeltaMemory(newRawQuotes, oldQuotes, emptyMap())
        assertEquals(-690L, deltaEnriched.first().changeZone1Vnd)
    }

    @Test
    fun `voice parser recognizes Vietnamese lunar gold usd and fuel queries without hijacking movie search`() {
        assertEquals(VoiceIntent.OpenFamilyGlance, VietnameseIntentParser.parse("hôm nay lịch âm mùng mấy", emptyList()))
        assertEquals(VoiceIntent.OpenFamilyGlance, VietnameseIntentParser.parse("giá vàng hôm nay bao nhiêu", emptyList()))
        assertEquals(VoiceIntent.OpenFamilyGlance, VietnameseIntentParser.parse("xem tỷ giá đô la Mỹ", emptyList()))
        assertEquals(VoiceIntent.OpenFamilyGlance, VietnameseIntentParser.parse("usd hôm nay", emptyList()))
        assertEquals(VoiceIntent.OpenFamilyGlance, VietnameseIntentParser.parse("giá xăng dầu hôm nay", emptyList()))

        // Explicit or implicit movie queries & false-positive substrings must NOT trigger Family Glance
        val movieSearch = VietnameseIntentParser.parse("tìm phim giá vàng đẫm máu", emptyList())
        assertTrue(movieSearch is VoiceIntent.SearchMovies)
        assertFalse(VietnameseIntentParser.parse("phim giá vàng", emptyList()) is VoiceIntent.OpenFamilyGlance)
        assertFalse(VietnameseIntentParser.parse("chúc mừng may mắn", emptyList()) is VoiceIntent.OpenFamilyGlance)
        assertFalse(VietnameseIntentParser.parse("giá đầu tư", emptyList()) is VoiceIntent.OpenFamilyGlance)
    }
}
