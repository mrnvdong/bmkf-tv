package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import com.bmkf.tv.data.livetv.XmlTvEpgParser
import java.io.ByteArrayInputStream

class XmlTvEpgParserTest {

    @Test
    fun streamsOnlyWantedChannelsWithinTimeWindow() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv generator-info-name="VNEPG 2.0">
              <programme start="20261214190000 +0700" stop="20261214200000 +0700" channel="vtv1hd">
                <title lang="vi">Thời sự 19h</title>
                <desc lang="vi">Bản tin thời sự tổng hợp trong nước và quốc tế.</desc>
              </programme>
              <programme start="20261214200000 +0700" stop="20261214210000 +0700" channel="vtv1hd">
                <title lang="vi">Phim truyện tối</title>
              </programme>
              <programme start="20261214190000 +0700" stop="20261214200000 +0700" channel="ignored_ch">
                <title lang="vi">Kênh không cần</title>
              </programme>
              <programme start="20261210100000 +0700" stop="20261210110000 +0700" channel="vtv1hd">
                <title lang="vi">Chương trình quá cũ</title>
              </programme>
            </tv>
        """.trimIndent()

        // 2026-12-14 19:30:00 +0700
        val nowMs = XmlTvEpgParser.parseXmlTvTimestamp("20261214193000 +0700")!!
        val map = XmlTvEpgParser.parseStream(
            inputStream = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
            wantedChannelIds = setOf("VTV1HD"),
            nowMs = nowMs
        )

        val vtv1List = map["vtv1hd"]
        assertNotNull(vtv1List)
        assertEquals(2, vtv1List!!.size)
        assertEquals("Thời sự 19h", vtv1List[0].title)
        assertEquals("Phim truyện tối", vtv1List[1].title)
        assertEquals(0.5f, vtv1List[0].progressFraction(nowMs), 0.01f)
        assertNull(map["ignored_ch"])
    }
}
