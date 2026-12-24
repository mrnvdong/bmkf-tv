package com.bmkf.tv.data.livetv

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import com.bmkf.tv.data.model.ClearKeySpec
import com.bmkf.tv.data.network.SafeRegex
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Custom Media3 `DashManifestParser` that enables native ClearKey decryption on DASH MPDs
 * (such as TV360+, SCTV15/17/22, Box Movie 1) that only declare Widevine/PlayReady
 * `<ContentProtection>` tags + `cenc:default_KID` without a ClearKey/Common-PSSH tag.
 *
 * Without this injection, Media3's `DefaultDrmSessionManager(C.CLEARKEY_UUID)` throws
 * `MissingSchemeDataException` (`ERROR_CODE_DRM_SCHEME_UNSUPPORTED`) before ever calling
 * `LocalMediaDrmCallback`.
 */
@OptIn(UnstableApi::class)
class ClearKeyDashManifestParser(
    private val clearKeySpec: ClearKeySpec
) : DashManifestParser() {

    override fun parse(uri: Uri, inputStream: InputStream): DashManifest {
        val rawBytes = inputStream.use { it.readBytes() }
        val xmlBytes = if (rawBytes.size >= 2 && rawBytes[0] == 0x1F.toByte() && rawBytes[1] == 0x8B.toByte()) {
            runCatching { GZIPInputStream(ByteArrayInputStream(rawBytes)).use { it.readBytes() } }
                .getOrDefault(rawBytes)
        } else {
            rawBytes
        }
        val rawXml = xmlBytes.toString(Charsets.UTF_8)
        val patchedXml = injectClearKeyProtection(rawXml, clearKeySpec)
        return super.parse(uri, ByteArrayInputStream(patchedXml.toByteArray(Charsets.UTF_8)))
    }

    companion object {
        private val DEFAULT_KID_REGEX = Regex("""default_KID\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
        private val WIDEVINE_OR_PR_BLOCK_REGEX = Regex(
            """<ContentProtection\b[^>]*?(?:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed|9a04f079-9840-4286-ab92-e65be0885f95)[^>]*?(?:/>|(?<!/)>.*?</ContentProtection>)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val MP4_PROTECTION_REGEX = Regex(
            """<ContentProtection\b[^>]*?urn:mpeg:dash:mp4protection:2011[^>]*?(?:/>|(?<!/)>.*?</ContentProtection>)""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        fun extractDefaultKids(mpdXml: String): List<String> {
            val out = LinkedHashSet<String>()
            SafeRegex.forEachMatch(DEFAULT_KID_REGEX, mpdXml) { m ->
                val kid = SafeRegex.group(m, 1).trim().replace("-", "").lowercase()
                if (kid.length == 32) out += kid
            }
            return out.toList()
        }

        /**
         * Strips unavailable Widevine/PlayReady `<ContentProtection>` elements and injects a valid
         * ISO/IEC 23001-7 Common PSSH v1 (`urn:uuid:1077efec-c0b2-4d02-ace3-3c1e52e2fb4b`) block
         * right alongside `urn:mpeg:dash:mp4protection:2011`.
         */
        fun injectClearKeyProtection(mpdXml: String, spec: ClearKeySpec): String {
            if (!spec.isValid) return mpdXml
            val mpdKids = extractDefaultKids(mpdXml)
            val specKids = ClearKeyDrmHelper.extractAllKeyPairsHex(spec).keys
            val allKids = (mpdKids + specKids).distinct()
            val psshBase64 = ClearKeyDrmHelper.buildCommonPsshV1Base64(allKids) ?: return mpdXml

            val injectedTag =
                """<ContentProtection schemeIdUri="urn:uuid:1077efec-c0b2-4d02-ace3-3c1e52e2fb4b" value="cenc"><cenc:pssh xmlns:cenc="urn:mpeg:cenc:2013">$psshBase64</cenc:pssh></ContentProtection>"""

            // Remove Widevine / PlayReady blocks so Media3 negotiates strictly with our ClearKey session
            var patched = WIDEVINE_OR_PR_BLOCK_REGEX.replace(mpdXml, "")

            if (patched.contains("1077efec-c0b2-4d02-ace3-3c1e52e2fb4b", ignoreCase = true)) {
                return patched
            }

            if (MP4_PROTECTION_REGEX.containsMatchIn(patched)) {
                patched = MP4_PROTECTION_REGEX.replace(patched) { match ->
                    "${match.value}$injectedTag"
                }
            } else {
                // Fallback: inject right inside each AdaptationSet if mp4protection tag is absent
                patched = patched.replace(
                    Regex("""(<AdaptationSet\b[^>]*>)""", RegexOption.IGNORE_CASE),
                    "$1$injectedTag"
                )
            }
            return patched
        }
    }
}
