package com.bmkf.tv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.network.SafeRegex
import com.bmkf.tv.data.source.GaVangClient
import com.bmkf.tv.data.source.SutBongClient
import com.bmkf.tv.data.source.XoiLacClient

class SafeRegexAndStabilityTest {

    @Test
    fun safeRegexMatchesGroupsCountsAndHandlesOptionalGroupsSafely() {
        val pattern = Regex("""item=(\d+)(?::([a-z]+))?""")
        val input = "item=10:alpha item=20 item=30:gamma"

        val parsed = mutableListOf<Triple<Int, String, String>>()
        SafeRegex.forEachMatchIndexed(pattern, input) { idx, m ->
            parsed += Triple(idx, SafeRegex.group(m, 1), SafeRegex.group(m, 2))
        }

        assertEquals(
            listOf(
                Triple(0, "10", "alpha"),
                Triple(1, "20", ""),
                Triple(2, "30", "gamma")
            ),
            parsed
        )
        assertEquals(3, SafeRegex.countMatches(pattern, input))
        assertEquals("10", SafeRegex.findFirstGroup(pattern, input, 1))
        assertEquals(listOf("10", "alpha"), SafeRegex.findFirstGroups(pattern, input, 1, 2))
        assertTrue(SafeRegex.containsMatch(pattern, input))
        assertFalse(SafeRegex.containsMatch(pattern, ""))
        assertNull(SafeRegex.findFirstGroup(pattern, "no matches here", 1))
        assertEquals(0, SafeRegex.countMatches(pattern, ""))
    }

    @Test
    fun safeRegexForEachSupportsEarlyNonLocalReturn() {
        val pattern = Regex("""\d+""")
        fun findFirstEven(text: String): Int? {
            SafeRegex.forEachMatch(pattern, text) { m ->
                val v = SafeRegex.group(m, 0).toInt()
                if (v % 2 == 0) return v
            }
            return null
        }

        assertEquals(42, findFirstEven("11 33 42 88"))
        assertNull(findFirstEven("1 3 5 7"))
    }

    @Test
    fun findDivStartIndicesByClassTokenRespectsHtmlTagAndClassBoundaries() {
        val html = buildString {
            append("""<div class="wrapper"><span class="match-card">not div</span></div>""")
            append("""<div class="outer" data-foo="match-card">wrong attr</div>""")
            append("""<div data-class="match-card">wrong attr prefix</div>""")
            append("""<divider class="match-card">wrong tag</divider>""")
            append("""<div class="match-card-wrapper">suffix</div>""")
            append("""<div class="match-item__comp">bem child</div>""")
            append("""<script>var x = "${"a".repeat(600)} match-card";</script>""")
            val valid1 = length
            append("""<div class="match-card relative bals-live-match">ok 1</div>""")
            val valid2 = length
            append("""<div id="c2" class="foo match-card bar match-card">ok 2 dedup</div>""")
            append("""<div class="grid-matches__item grid-matches__item-match x">xl</div>""")
            assertTrue(valid1 > 0 && valid2 > valid1)
        }

        val gvIndices = SafeRegex.findDivStartIndicesByClassToken(html, "match-card", requireWordBoundary = true)
        assertEquals(2, gvIndices.size)
        assertTrue(html.substring(gvIndices[0]).startsWith("""<div class="match-card relative"""))
        assertTrue(html.substring(gvIndices[1]).startsWith("""<div id="c2" class="foo match-card"""))

        val xlIndices = SafeRegex.findDivStartIndicesByClassToken(
            html,
            "grid-matches__item-match",
            requireWordBoundary = false
        )
        assertEquals(1, xlIndices.size)
        assertTrue(html.substring(xlIndices[0]).startsWith("""<div class="grid-matches__item grid-matches__item-match"""))

        val sbIndices = SafeRegex.findDivStartIndicesByClassToken(html, "match-item", requireWordBoundary = true)
        assertArrayEquals(IntArray(0), sbIndices)
    }

    @Test
    fun largeHtmlStressTestForGaVangXoiLacAndSutBongParsesAllCardsCleanly() {
        val filler = "<!-- " + "x".repeat(4_000) + " -->"
        val gvHtml = buildString(900_000) {
            repeat(120) { i ->
                append(filler)
                append(
                    """
                    <div class="match-card relative ${if (i == 0) "bals-live-match" else "bals-upcoming-match"}"
                         data-accent="${if (i < 3) "hot" else ""}"
                         data-streamer-ids="[&quot;69aa9525f5ec459ae275b4${String.format("%02x", i)}&quot;]">
                        <a href="https://gavango.com/truc-tiep/team-a-$i-vs-team-b-$i/" data-title="Team A $i vs Team B $i lúc 20:00"></a>
                        <span class="bals-competition-name">League $i</span>
                        <div class="bals-match-time"><span>20:00</span><span>20/12</span>
                            <span class="bals-live-pill"${if (i == 0) "" else """ style="display:none""""}>Live</span>
                        </div>
                        <div class="bals-home-team-name">Team A $i</div>
                        <div class="bals-away-team-name">Team B $i</div>
                        <img data-src="https://static.sportsfeed.pro/football/team/a$i.png" />
                        <img data-src="https://static.sportsfeed.pro/football/team/b$i.png" />
                    </div>
                    """.trimIndent()
                )
            }
        }
        val gvMatches = GaVangClient { "https://gavang69.com/" }.parseHomepageMatches(gvHtml)
        assertEquals(120, gvMatches.size)
        assertTrue(gvMatches.first().isLive)
        assertEquals("Team A 0 vs Team B 0", gvMatches.first().title)

        val xlHtml = buildString(600_000) {
            repeat(70) { i ->
                append(filler)
                append(
                    """
                    <div class="grid-matches__item grid-matches__item-match match-football-item"
                         data-hot="${if (i == 0) "1" else "0"}" data-status="${if (i == 0) "3" else "1"}" data-sport="football">
                        <a href="/truc-tiep/club-a-$i-vs-club-b-$i/" title="Club A $i vs Club B $i"></a>
                        <div class="grid-match__league"><span>Cup $i</span></div>
                        <div class="grid-match__date">21:00 - 20.12</div>
                        <div class="grid-match__team--home-name">Club A $i</div>
                        <div class="grid-match__team--away-name">Club B $i</div>
                    </div>
                    """.trimIndent()
                )
            }
        }
        val xlMatches = XoiLacClient { "https://xoilacz.ca" }.parseHomepageMatches(xlHtml)
        assertEquals(70, xlMatches.size)
        assertTrue(xlMatches.first().isLive)
        assertEquals("Club A 0 vs Club B 0", xlMatches.first().title)

        val sbHtml = """
            <div class="match-item hot-match" sport-id="1" is-live="1" data-status-text="Hiệp 1">
              <a href="/truc-tiep/vn-vs-thailand"></a>
              <div class="match-item__comp">AFF Cup</div>
              <div class="match-item__time"><span>20:00 20/12</span></div>
              <div class="name-home"><span>Vietnam</span></div>
              <div class="name-away"><span>Thailand</span></div>
              <span class="home-score">1</span><span class="away-score">0</span>
              <span class="time-text">32'</span>
            </div>
        """.trimIndent()
        val sbMatches = SutBongClient({ "https://sutbongtv.tv" }).parseHomepageMatches(sbHtml, emptyMap())
        assertEquals(1, sbMatches.size)
        assertEquals("Vietnam vs Thailand", sbMatches.first().title)
    }
}
