package com.bmkf.tv.data.livetv

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import com.bmkf.tv.data.model.ClearKeySpec
import com.bmkf.tv.data.network.SafeRegex
import java.io.ByteArrayOutputStream

/**
 * Pure-Kotlin W3C ClearKey Multi-Key JWK generator, RFC 23001-7 Common PSSH v1 builder,
 * and Media3 DrmSessionManager factory.
 *
 * Handles:
 * - Single & multi-key `KID:KEY` hex maps (supporting dual CDN pools like TV360 cdn=1 & cdn=2)
 * - Raw W3C JWK JSON (`{"keys":[{"kty":"oct","kid":"...","k":"..."}]}`)
 * - Common PSSH v1 binary generation (`1077efec-c0b2-4d02-ace3-3c1e52e2fb4b`) so Android 9
 *   Media3 + AOSP `drm@1.1 clearkey` HAL decrypt Widevine-tagged DASH MPDs cleanly.
 */
object ClearKeyDrmHelper {

    private const val BASE64_URL_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private const val BASE64_STD_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    // ISO/IEC 23001-7 Common SystemID: 1077efec-c0b2-4d02-ace3-3c1e52e2fb4b
    private val COMMON_PSSH_SYSTEM_ID_BYTES = byteArrayOf(
        0x10, 0x77, 0xef.toByte(), 0xec.toByte(),
        0xc0.toByte(), 0xb2.toByte(), 0x4d, 0x02,
        0xac.toByte(), 0xe3.toByte(), 0x3c, 0x1e,
        0x52, 0xe2.toByte(), 0xfb.toByte(), 0x4b
    )

    private val JWK_PAIR_REGEX = Regex(
        """"kid"\s*:\s*"([^"]+)"[^}]*?"k"\s*:\s*"([^"]+)"|"k"\s*:\s*"([^"]+)"[^}]*?"kid"\s*:\s*"([^"]+)""""
    )

    fun extractAllKeyPairsHex(spec: ClearKeySpec): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        if (spec.keyIdHex.length == 32 && spec.keyHex.length == 32) {
            map[spec.keyIdHex.lowercase()] = spec.keyHex.lowercase()
        }
        spec.extraKeys.forEach { (k, v) ->
            val ck = k.trim().replace("-", "").lowercase()
            val cv = v.trim().replace("-", "").lowercase()
            if (ck.length == 32 && cv.length == 32) map[ck] = cv
        }
        if (spec.rawJwkJson.isNotBlank()) {
            SafeRegex.forEachMatch(JWK_PAIR_REGEX, spec.rawJwkJson) { m ->
                val kidB64 = SafeRegex.group(m, 1).ifBlank { SafeRegex.group(m, 4) }
                val keyB64 = SafeRegex.group(m, 2).ifBlank { SafeRegex.group(m, 3) }
                val kidHex = base64UrlToHex(kidB64)
                val keyHex = base64UrlToHex(keyB64)
                if (kidHex != null && keyHex != null && kidHex.length == 32 && keyHex.length == 32) {
                    map.putIfAbsent(kidHex, keyHex)
                }
            }
        }
        return map
    }

    fun matchesAnyKid(spec: ClearKeySpec, mpdKids: Collection<String>): Boolean {
        if (mpdKids.isEmpty()) return true
        val available = extractAllKeyPairsHex(spec).keys
        if (available.isEmpty()) return spec.rawJwkJson.isNotBlank()
        return mpdKids.any { rawKid ->
            val normalized = rawKid.trim().replace("-", "").lowercase()
            normalized in available
        }
    }

    fun buildJwkJson(spec: ClearKeySpec): String? {
        if (!spec.isValid) return null
        val pairs = extractAllKeyPairsHex(spec)
        if (pairs.isEmpty()) {
            return spec.rawJwkJson.takeIf { it.isNotBlank() }
        }
        val entries = pairs.entries.mapNotNull { (kidHex, keyHex) ->
            val kidB64 = hexToBase64Url(kidHex) ?: return@mapNotNull null
            val keyB64 = hexToBase64Url(keyHex) ?: return@mapNotNull null
            """{"kty":"oct","kid":"$kidB64","k":"$keyB64"}"""
        }
        if (entries.isEmpty()) return null
        return """{"keys":[${entries.joinToString(",")}],"type":"temporary"}"""
    }

    /**
     * Builds an ISO/IEC 23001-7 Version 1 Common PSSH binary atom (`1077efec-c0b2-4d02-ace3-3c1e52e2fb4b`)
     * containing the raw 16-byte Key IDs required by Android 9 AOSP `clearkey` HAL.
     */
    fun buildCommonPsshV1Bytes(kidHexes: Collection<String>): ByteArray? {
        val validKidBytes = kidHexes
            .map { it.trim().replace("-", "").lowercase() }
            .distinct()
            .mapNotNull { hexToBytes(it)?.takeIf { b -> b.size == 16 } }
        if (validKidBytes.isEmpty()) return null

        val boxSize = 36 + 16 * validKidBytes.size
        val out = ByteArrayOutputStream(boxSize)
        writeInt32BE(out, boxSize)
        out.write(byteArrayOf('p'.code.toByte(), 's'.code.toByte(), 's'.code.toByte(), 'h'.code.toByte()))
        // Version = 1, flags = 0
        out.write(1)
        out.write(0)
        out.write(0)
        out.write(0)
        // Common SystemID UUID (16 bytes)
        out.write(COMMON_PSSH_SYSTEM_ID_BYTES)
        // KID count (4 bytes)
        writeInt32BE(out, validKidBytes.size)
        // KIDs (16 bytes each)
        validKidBytes.forEach { out.write(it) }
        // Data size = 0 (4 bytes)
        writeInt32BE(out, 0)
        return out.toByteArray()
    }

    fun buildCommonPsshV1Base64(kidHexes: Collection<String>): String? {
        val bytes = buildCommonPsshV1Bytes(kidHexes) ?: return null
        return encodeBase64Standard(bytes)
    }

    internal fun hexToBase64Url(hex: String): String? {
        val bytes = hexToBytes(hex) ?: return null
        return encodeBase64UrlNoPadding(bytes)
    }

    internal fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.trim().replace("-", "").lowercase()
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        val bytes = ByteArray(clean.length / 2)
        for (i in bytes.indices) {
            val hi = clean[i * 2].digitToIntOrNull(16) ?: return null
            val lo = clean[i * 2 + 1].digitToIntOrNull(16) ?: return null
            bytes[i] = ((hi shl 4) or lo).toByte()
        }
        return bytes
    }

    internal fun base64UrlToHex(b64: String): String? {
        val clean = b64.trim().replace('-', '+').replace('_', '/').trimEnd('=')
        if (clean.isEmpty()) return null
        val out = ByteArrayOutputStream((clean.length * 3) / 4)
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val v = BASE64_STD_ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        val bytes = out.toByteArray()
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val iv = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[iv shr 4])
            sb.append("0123456789abcdef"[iv and 0x0F])
        }
        return sb.toString()
    }

    internal fun encodeBase64UrlNoPadding(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(BASE64_URL_ALPHABET[(triple shr 18) and 0x3F])
            out.append(BASE64_URL_ALPHABET[(triple shr 12) and 0x3F])
            if (hasB1) out.append(BASE64_URL_ALPHABET[(triple shr 6) and 0x3F])
            if (hasB2) out.append(BASE64_URL_ALPHABET[triple and 0x3F])
            i += 3
        }
        return out.toString()
    }

    internal fun encodeBase64Standard(bytes: ByteArray): String {
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(BASE64_STD_ALPHABET[(triple shr 18) and 0x3F])
            out.append(BASE64_STD_ALPHABET[(triple shr 12) and 0x3F])
            out.append(if (hasB1) BASE64_STD_ALPHABET[(triple shr 6) and 0x3F] else '=')
            out.append(if (hasB2) BASE64_STD_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    private fun writeInt32BE(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    @OptIn(UnstableApi::class)
    fun buildDrmSessionManager(spec: ClearKeySpec?): DrmSessionManager? {
        if (spec == null || !spec.isValid) return null
        val jwk = buildJwkJson(spec) ?: return null
        val callback = LocalMediaDrmCallback(jwk.toByteArray(Charsets.UTF_8))
        return DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
            .setMultiSession(true)
            .setPlayClearSamplesWithoutKeys(true)
            .build(callback)
    }
}
