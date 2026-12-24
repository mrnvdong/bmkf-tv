package com.bmkf.tv

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.livetv.LiveChannelAggregator
import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.player.RemoteNumberKeypad

class RemoteNumberKeypadTest {

    @Test
    fun extractsDigitsFromBothStandardAndNumpadKeycodes() {
        for (d in 0..9) {
            assertEquals(d, RemoteNumberKeypad.extractDigit(KeyEvent.KEYCODE_0 + d))
            assertEquals(d, RemoteNumberKeypad.extractDigit(KeyEvent.KEYCODE_NUMPAD_0 + d))
        }
        assertNull(RemoteNumberKeypad.extractDigit(KeyEvent.KEYCODE_DPAD_CENTER))
        assertNull(RemoteNumberKeypad.extractDigit(KeyEvent.KEYCODE_BACK))
        assertTrue(RemoteNumberKeypad.isCommitKey(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(RemoteNumberKeypad.isCommitKey(KeyEvent.KEYCODE_ENTER))
        assertTrue(RemoteNumberKeypad.isCommitKey(KeyEvent.KEYCODE_NUMPAD_ENTER))
        assertTrue(RemoteNumberKeypad.isCancelKey(KeyEvent.KEYCODE_BACK))
        assertTrue(RemoteNumberKeypad.isLastChannelKey(KeyEvent.KEYCODE_LAST_CHANNEL))
        assertTrue(RemoteNumberKeypad.isLiveTvShortcutKey(KeyEvent.KEYCODE_TV))
    }

    @Test
    fun buildSeedChannelsPinsVtv1ThroughVtv10ToNumbers1Through10() {
        val seeds = LiveChannelAggregator.buildSeedChannels()
        for (n in 1..10) {
            val ch = seeds.firstOrNull { it.id == "vtv$n" }
            assertEquals("vtv$n must be pinned to #$n on cold boot", n, ch?.number)
        }
        val tn = seeds.first { it.id == "vtv5taynguyen" }
        assertTrue("vtv5taynguyen must not hijack slot #6", tn.number >= 11)
        val uniqueNumbers = seeds.map { it.number }.toSet()
        assertEquals("all channel numbers must be unique", seeds.size, uniqueNumbers.size)
    }

    @Test
    fun assignCanonicalNumbersPreservesSlots1To10EvenWhenOneVtvMissing() {
        val partial = listOf(
            sampleChannel("htv7", "HTV7 HD", VmtTvParser.GROUP_HTV),
            sampleChannel("vtv3", "VTV3 HD", VmtTvParser.GROUP_VTV),
            sampleChannel("vtv1", "VTV1 HD", VmtTvParser.GROUP_VTV),
            sampleChannel("vtv10", "VTV10 HD", VmtTvParser.GROUP_VTV),
            sampleChannel("vtv2", "VTV2 HD", VmtTvParser.GROUP_VTV)
        )
        val numbered = LiveChannelAggregator.assignCanonicalNumbers(partial)
        assertEquals(1, numbered.first { it.id == "vtv1" }.number)
        assertEquals(2, numbered.first { it.id == "vtv2" }.number)
        assertEquals(3, numbered.first { it.id == "vtv3" }.number)
        assertEquals(10, numbered.first { it.id == "vtv10" }.number)
        assertEquals(11, numbered.first { it.id == "htv7" }.number)

        // Missing pinned channel #6 must return null (strict 1:1 — never silently open VTV10!)
        assertNull(RemoteNumberKeypad.resolveChannelNumber(6, numbered))
        assertEquals("vtv10", RemoteNumberKeypad.resolveChannelNumber(10, numbered)?.id)
        assertEquals("vtv1", RemoteNumberKeypad.resolveChannelNumber(1, numbered)?.id)
        assertEquals("vtv2", RemoteNumberKeypad.resolveChannelNumber(2, numbered)?.id)
        assertEquals("vtv3", RemoteNumberKeypad.resolveChannelNumber(3, numbered)?.id)
        assertEquals("htv7", RemoteNumberKeypad.resolveChannelNumber(11, numbered)?.id)
        assertNull(RemoteNumberKeypad.resolveChannelNumber(0, numbered))
        assertNull(RemoteNumberKeypad.resolveChannelNumber(999, numbered))
    }

    @Test
    fun appendDigitHandlesLeadingZeroAndCapsAtThreeDigits() {
        assertEquals("0", RemoteNumberKeypad.appendDigit("", 0))
        assertEquals("0", RemoteNumberKeypad.appendDigit("0", 0))
        assertEquals("1", RemoteNumberKeypad.appendDigit("0", 1))
        var buf = ""
        buf = RemoteNumberKeypad.appendDigit(buf, 1)
        assertEquals("1", buf)
        assertEquals(RemoteNumberKeypad.AUTO_COMMIT_DELAY_MS, RemoteNumberKeypad.commitDelayMs(buf))
        buf = RemoteNumberKeypad.appendDigit(buf, 0)
        assertEquals("10", buf)
        assertEquals(RemoteNumberKeypad.AUTO_COMMIT_DELAY_MS, RemoteNumberKeypad.commitDelayMs(buf))
        buf = RemoteNumberKeypad.appendDigit(buf, 5)
        assertEquals("105", buf)
        assertEquals(RemoteNumberKeypad.FULL_DIGITS_COMMIT_DELAY_MS, RemoteNumberKeypad.commitDelayMs(buf))
        buf = RemoteNumberKeypad.appendDigit(buf, 9)
        assertEquals("105", buf)
    }

    private fun sampleChannel(id: String, name: String, group: String) = LiveChannel(
        id = id,
        number = 0,
        name = name,
        groupTitle = group,
        curatedGroup = group,
        streamUrl = "https://example.com/$id.m3u8"
    )
}
