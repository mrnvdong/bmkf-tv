package com.bmkf.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.bmkf.tv.data.livetv.ClearKeyDashManifestParser
import com.bmkf.tv.data.livetv.ClearKeyDrmHelper
import com.bmkf.tv.data.model.ClearKeySpec
import java.nio.ByteBuffer

class ClearKeyDrmHelperTest {

    @Test
    fun encodesHexClearKeyPairToValidUnpaddedBase64UrlJwk() {
        val spec = ClearKeySpec(
            keyIdHex = "00112233445566778899aabbccddeeff",
            keyHex = "ffeeddccbbaa99887766554433221100"
        )
        val jwk = ClearKeyDrmHelper.buildJwkJson(spec)
        assertNotNull(jwk)
        assertEquals(
            """{"keys":[{"kty":"oct","kid":"ABEiM0RVZneImaq7zN3u_w","k":"_-7dzLuqmYh3ZlVEMyIRAA"}],"type":"temporary"}""",
            jwk
        )
        assertTrue(!jwk!!.contains("="))
    }

    @Test
    fun rejectsMalformedHexClearKey() {
        val bad = ClearKeySpec(keyIdHex = "1234", keyHex = "abcd")
        assertNull(ClearKeyDrmHelper.buildJwkJson(bad))
    }

    @Test
    fun mergesMultiKeySpecsAndMatchesMpdKids() {
        val specA = ClearKeySpec(
            keyIdHex = "00112233445566778899aabbccddeeff",
            keyHex = "ffeeddccbbaa99887766554433221100"
        )
        val specB = ClearKeySpec(
            keyIdHex = "11223344556677889900aabbccddeeff",
            keyHex = "0011223344556677889900aabbccddee"
        )
        val merged = specA.mergedWith(specB)
        val jwk = ClearKeyDrmHelper.buildJwkJson(merged)
        assertNotNull(jwk)
        assertTrue(ClearKeyDrmHelper.matchesAnyKid(merged, listOf("11223344-5566-7788-9900-aabbccddeeff")))
        assertFalse(ClearKeyDrmHelper.matchesAnyKid(merged, listOf("deadbeef-dead-beef-dead-beefdeadbeef")))
    }

    @Test
    fun buildsValidIso23001CommonPsshV1Atom() {
        val pssh = ClearKeyDrmHelper.buildCommonPsshV1Bytes(
            listOf("00112233-4455-6677-8899-aabbccddeeff", "11223344556677889900aabbccddeeff")
        )
        assertNotNull(pssh)
        // Exact ISO/IEC 23001-7 v1 size: 4(size)+4(pssh)+4(v1+flags)+16(uuid)+4(kidCount)+16*2(kids)+4(dataSize=0) = 68
        assertEquals(68, pssh!!.size)
        val bb = ByteBuffer.wrap(pssh)
        assertEquals(68, bb.int)
        assertEquals('p'.code.toByte(), bb.get())
        assertEquals('s'.code.toByte(), bb.get())
        assertEquals('s'.code.toByte(), bb.get())
        assertEquals('h'.code.toByte(), bb.get())
        assertEquals(1, bb.get().toInt()) // version 1
        bb.get(); bb.get(); bb.get() // flags
        assertEquals(0x10.toByte(), bb.get()) // Common PSSH UUID byte 0
        assertEquals(0x77.toByte(), bb.get()) // byte 1
        bb.position(28)
        assertEquals(2, bb.int) // kidCount = 2
        bb.position(64)
        assertEquals(0, bb.int) // dataSize = 0
    }

    @Test
    fun injectsCommonPsshIntoWidevineTaggedMpdWithoutBreakingSelfClosingTags() {
        val sampleMpd = """
            <MPD>
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <ContentProtection schemeIdUri="urn:mpeg:dash:mp4protection:2011" value="cenc" cenc:default_KID="00112233-4455-6677-8899-aabbccddeeff"/>
                  <ContentProtection schemeIdUri="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"><cenc:pssh>WVDATA</cenc:pssh></ContentProtection>
                  <ContentProtection schemeIdUri="urn:uuid:9a04f079-9840-4286-ab92-e65be0885f95"/>
                  <SegmentTemplate media="seg.m4s"/>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val spec = ClearKeySpec(
            keyIdHex = "00112233445566778899aabbccddeeff",
            keyHex = "ffeeddccbbaa99887766554433221100"
        )
        val patched = ClearKeyDashManifestParser.injectClearKeyProtection(sampleMpd, spec)

        assertTrue(patched.contains("urn:mpeg:dash:mp4protection:2011"))
        assertTrue(patched.contains("urn:uuid:1077efec-c0b2-4d02-ace3-3c1e52e2fb4b"))
        assertTrue(patched.contains("<cenc:pssh xmlns:cenc=\"urn:mpeg:cenc:2013\">"))
        assertTrue(patched.contains("<SegmentTemplate media=\"seg.m4s\"/>"))
        assertFalse(patched.contains("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"))
        assertFalse(patched.contains("9a04f079-9840-4286-ab92-e65be0885f95"))
    }
}
