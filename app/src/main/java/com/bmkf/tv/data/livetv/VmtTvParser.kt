package com.bmkf.tv.data.livetv

import com.bmkf.tv.data.model.ClearKeySpec
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.LiveStreamMirror
import com.bmkf.tv.data.model.ParsedVmtPlaylist
import com.bmkf.tv.data.network.SafeRegex
import java.net.URLDecoder
import java.text.Normalizer

/**
 * Multi-source single-pass M3U8/DASH playlist parser.
 * Supports:
 * - `#EXTM3U url-tvg="..."` header extraction
 * - `#EXTINF` attributes (`tvg-id`, `tvg-logo`, `group-title`)
 * - `#EXTVLCOPT:http-user-agent=...`, `http-referrer=...` AND Kodi pipe headers `url|User-Agent=...&Referer=...`
 * - `#KODIPROP:inputstream.adaptive.license_type=clearkey`, `license_key=KID:KEY` (or JSON JWK),
 *   and `manifest_type=mpd` (including common `inpustream` typo found in `vmttv`)
 * - Drops ISP-only multicast (`udp://`, `rtp://`, `/udp/`, `/rtp/`) & malformed URLs
 * - Smart canonical naming, curated grouping, and CDN reliability tiering
 */
object VmtTvParser {

    private val ATTR_REGEX = Regex("""([a-zA-Z0-9_-]+)\s*=\s*"([^"]*)"""")
    private val HEX_PAIR_REGEX = Regex("""^\s*([0-9a-fA-F]{32})\s*:\s*([0-9a-fA-F]{32})\s*$""")
    private val HEX_PAIR_IN_TEXT_REGEX = Regex("""([0-9a-fA-F]{32})\s*:\s*([0-9a-fA-F]{32})""")
    private val JSON_HEX_MAP_REGEX = Regex(""""([0-9a-fA-F]{32})"\s*:\s*"([0-9a-fA-F]{32})"""")
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9+]+")
    private val PAREN_TAG_REGEX = Regex("""\s*[\(\[][^\)\]]*[\)\]]""")
    private val QUALITY_WORD_REGEX = Regex("""\b(?:hd|fhd|uhd|sd|4k|1080p|720p|576p|480p|60fps|50fps|30fps|25fps|backup|du\s*phong|link\s*\d+|sv\s*\d+)\b""", RegexOption.IGNORE_CASE)
    private val DISGUISED_MULTICAST_OR_DEAD_PROXY_REGEX = Regex(
        """/(?:udp|rtp)/|/(?:22[4-9]|23\d)(?:\.\d{1,3}){3}:\d+|pkt_size=1316|khaitv\.giize\.com|toiyeuvietnam\.dpdns\.org""",
        RegexOption.IGNORE_CASE
    )

    const val GROUP_FAVORITES = "Yêu thích"
    const val GROUP_VTV = "VTV"
    const val GROUP_HTV = "HTV & HTVC"
    const val GROUP_VTVCAB = "VTVcab"
    const val GROUP_SCTV = "SCTV"
    const val GROUP_TV360_SPORT = "TV360 & Thể Thao"
    const val GROUP_GLOBAL_SPORTS = "Thể Thao Quốc Tế (FAST)"
    const val GROUP_INTERNATIONAL = "Quốc Tế"
    const val GROUP_ASIAN = "Hàn · Trung · Châu Á"
    const val GROUP_ENTERTAINMENT = "Giải trí & TVB"
    const val GROUP_LOCAL = "Địa phương"
    const val GROUP_RADIO = "Radio"
    const val GROUP_EXTRA = "Phim & Sự kiện (vmttv)"

    val CURATED_GROUP_ORDER = listOf(
        GROUP_FAVORITES,
        GROUP_VTV,
        GROUP_HTV,
        GROUP_VTVCAB,
        GROUP_SCTV,
        GROUP_TV360_SPORT,
        GROUP_GLOBAL_SPORTS,
        GROUP_INTERNATIONAL,
        GROUP_ASIAN,
        GROUP_ENTERTAINMENT,
        GROUP_LOCAL,
        GROUP_RADIO,
        GROUP_EXTRA
    )

    fun parse(rawContent: String, sourceLabel: String = "vmttv"): ParsedVmtPlaylist {
        var epgUrl: String? = null
        val channels = ArrayList<LiveChannel>(540)

        var pendingName = ""
        var pendingGroup = ""
        var pendingTvgId = ""
        var pendingLogo = ""
        var pendingUa = ""
        var pendingReferrer = ""
        var pendingLicenseType = ""
        var pendingLicenseKey = ""
        var pendingManifestType = ""
        var hasExtInf = false

        val seenIdCounts = HashMap<String, Int>(540)

        fun resetPending() {
            pendingName = ""
            pendingGroup = ""
            pendingTvgId = ""
            pendingLogo = ""
            pendingUa = ""
            pendingReferrer = ""
            pendingLicenseType = ""
            pendingLicenseKey = ""
            pendingManifestType = ""
            hasExtInf = false
        }

        rawContent.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach

            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val attrs = parseAttributes(line)
                    epgUrl = attrs["url-tvg"]?.takeIf { it.startsWith("http", ignoreCase = true) }
                        ?: attrs["x-tvg-url"]?.takeIf { it.startsWith("http", ignoreCase = true) }
                        ?: epgUrl
                }

                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    resetPending()
                    val commaIdx = findTitleCommaIndex(line)
                    val metaPart = if (commaIdx >= 0) line.substring(0, commaIdx) else line
                    val titlePart = if (commaIdx >= 0) line.substring(commaIdx + 1).trim() else ""
                    val attrs = parseAttributes(metaPart)
                    pendingTvgId = attrs["tvg-id"].orEmpty().trim()
                    pendingLogo = attrs["tvg-logo"].orEmpty().trim()
                    pendingGroup = attrs["group-title"].orEmpty().trim()
                    pendingName = titlePart.ifBlank { attrs["tvg-name"].orEmpty().trim() }
                    hasExtInf = true
                }

                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':', "").trim()
                    when {
                        opt.startsWith("http-user-agent=", ignoreCase = true) -> {
                            pendingUa = opt.substringAfter('=').trim()
                        }
                        opt.startsWith("http-referrer=", ignoreCase = true) -> {
                            pendingReferrer = opt.substringAfter('=').trim()
                        }
                        opt.startsWith("http-referer=", ignoreCase = true) -> {
                            pendingReferrer = opt.substringAfter('=').trim()
                        }
                    }
                }

                line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                    val prop = line.substringAfter(':', "").trim()
                    when {
                        prop.contains("license_type=", ignoreCase = true) -> {
                            pendingLicenseType = prop.substringAfter('=').trim()
                        }
                        prop.contains("license_key=", ignoreCase = true) -> {
                            pendingLicenseKey = prop.substringAfter('=').trim()
                        }
                        prop.contains("manifest_type=", ignoreCase = true) -> {
                            pendingManifestType = prop.substringAfter('=').trim().lowercase()
                        }
                    }
                }

                line.startsWith("#") -> Unit

                line.startsWith("http://", ignoreCase = true) ||
                    line.startsWith("https://", ignoreCase = true) -> {
                    if (hasExtInf) {
                        var streamUrl = line
                        var ua = pendingUa
                        var ref = pendingReferrer

                        // Parse Kodi pipe header syntax: https://.../index.m3u8|User-Agent=...&Referer=...
                        val pipeIdx = streamUrl.indexOf('|')
                        if (pipeIdx > 0) {
                            val headerPart = streamUrl.substring(pipeIdx + 1)
                            streamUrl = streamUrl.substring(0, pipeIdx).trim()
                            headerPart.split('&').forEach { pair ->
                                val eq = pair.indexOf('=')
                                if (eq > 0) {
                                    val k = pair.substring(0, eq).trim().lowercase()
                                    val v = runCatching {
                                        URLDecoder.decode(pair.substring(eq + 1).trim(), "UTF-8")
                                    }.getOrDefault(pair.substring(eq + 1).trim())
                                    if (k == "user-agent" && ua.isBlank()) ua = v
                                    if ((k == "referer" || k == "referrer") && ref.isBlank()) ref = v
                                }
                            }
                        }

                        // Skip multicast ISP proxies (/udp/, /rtp/, disguised udpxy 224-239.x.x.x:port),
                        // known dead proxy hijackers (khaitv.giize.com, toiyeuvietnam.dpdns.org), & malformed URLs
                        val isUnplayableUrl = DISGUISED_MULTICAST_OR_DEAD_PROXY_REGEX.containsMatchIn(streamUrl) ||
                            streamUrl.any { it.isWhitespace() }

                        if (!isUnplayableUrl) {
                            val name = pendingName.ifBlank { "Kênh ${channels.size + 1}" }
                            val clearKey = buildClearKeySpec(pendingLicenseType, pendingLicenseKey)
                            val isDash = streamUrl.contains(".mpd", ignoreCase = true) ||
                                pendingManifestType == "mpd" ||
                                pendingManifestType == "dash" ||
                                clearKey != null
                            val isDuplicate = detectDuplicateContent(pendingGroup, name, streamUrl)
                            val curatedGroup = classifyCuratedGroup(pendingGroup, name, isDuplicate)
                            val isRadio = curatedGroup == GROUP_RADIO

                            val baseKey = (pendingTvgId.ifBlank { normalizeKey(name) }).lowercase()
                            val occurrence = (seenIdCounts[baseKey] ?: 0) + 1
                            seenIdCounts[baseKey] = occurrence
                            val stableId = if (occurrence == 1) baseKey else "${baseKey}_$occurrence"

                            val mirror = LiveStreamMirror(
                                url = streamUrl,
                                sourceLabel = sourceLabel,
                                userAgent = ua,
                                referrer = ref,
                                clearKey = clearKey,
                                isDash = isDash,
                                priority = computeMirrorPriority(streamUrl, clearKey, sourceLabel)
                            )

                            channels += LiveChannel(
                                id = stableId,
                                number = channels.size + 1,
                                name = name,
                                groupTitle = pendingGroup.ifBlank { curatedGroup },
                                curatedGroup = curatedGroup,
                                tvgId = pendingTvgId,
                                logoUrl = pendingLogo,
                                streamUrl = streamUrl,
                                userAgent = ua,
                                referrer = ref,
                                clearKey = clearKey,
                                isDash = isDash,
                                isRadio = isRadio,
                                isDuplicateContent = isDuplicate,
                                mirrors = listOf(mirror)
                            )
                        }
                    }
                    resetPending()
                }
            }
        }

        val sorted = channels.sortedWith(
            compareBy<LiveChannel> { CURATED_GROUP_ORDER.indexOf(it.curatedGroup).let { idx -> if (idx >= 0) idx else 99 } }
                .thenBy { it.number }
        ).mapIndexed { index, ch -> ch.copy(number = index + 1) }

        return ParsedVmtPlaylist(
            epgUrl = epgUrl,
            channels = sorted
        )
    }

    /**
     * Ranks CDN reliability from live Vietnam ISP telemetry (lower number = higher priority):
     * - Tier 1 (10-24): Direct official VN broadcast CDNs (vtvdigital, vieon, freem3u/tv360, dethich, vnns, sctvonline)
     * - Tier 2 (30-45): Fast validated community relays (HaNoiIPTV, 125hvt, iptv-org, adeel-vn, khanh71)
     * - Tier 3 (65-90): ClearKey DRM streams & flaky rate-limited proxies (`vmttv.dpdns.org`)
     */
    internal fun computeMirrorPriority(url: String, clearKey: ClearKeySpec?, sourceLabel: String): Int {
        val u = url.lowercase()
        return when {
            u.contains("vtvdigital.vn") -> 10
            u.contains("vieon.vn") || u.contains("dethich.pw") -> 14
            u.contains("freem3u.xyz") -> 16
            u.contains("vnns.net") || u.contains("sctvonline.vn") || u.contains("vtvcab.vn") || u.contains("thvli.vn") -> 18
            u.contains("tv.vietanhtv.top") -> 22
            u.contains("hanoiiptv.short.gy") -> 28
            u.contains("125hvt.ddns.net") -> 30
            u.contains("vmttv.dpdns.org") -> if (clearKey != null) 78 else 88
            u.contains("vtvprime.vn") -> if (clearKey != null) 62 else 72
            clearKey != null -> 65
            sourceLabel in setOf("iptv-org", "adeel-vn", "khanh71", "seed") -> 35
            else -> 45
        }
    }

    /**
     * Canonicalizes channel names across heterogeneous VN playlists so "VTV3", "VTV3 HD",
     * "VTV3 (1080p)", and "VTV 3 - Đài THVN" merge cleanly into one multi-mirror channel.
     */
    fun canonicalChannelKey(rawName: String): String {
        val stripped = PAREN_TAG_REGEX.replace(rawName, " ")
            .replace(Regex("""\s*-\s*Báo và PTTH.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\|\s*VĨNH LONG.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*-\s*Vie\s*Channel.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*-\s*TODAY\s*TV.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^VTVcab\s*\d+\s*-\s*""", RegexOption.IGNORE_CASE), "")
            .replace(QUALITY_WORD_REGEX, " ")
            .trim()

        val norm = normalizeKey(stripped)
        return when {
            norm == "vtv5tn" || norm == "vtv5taynguyen" -> "vtv5taynguyen"
            norm == "vtv5tnb" || norm == "vtv5taynambo" -> "vtv5taynambo"
            norm == "vtv6" -> "vtv6"
            norm == "vtvcantho" || norm == "vtv10" -> "vtv10"
            norm == "htvsports" || norm == "htvthethao" -> "htvthethao"
            norm == "htvkey" || norm == "htv4" -> "htv4"
            norm == "htvcfamily" || norm == "htvcgiadinh" -> "htvcgiadinh"
            norm == "htvcdulich" || norm == "htvcdulichcuocsong" -> "htvcdulich"
            norm == "vinhlongtv1" || norm == "vinhlong1" || norm == "thvl1" -> "thvl1"
            norm == "vinhlongtv2" || norm == "vinhlong2" || norm == "thvl2" -> "thvl2"
            norm == "vinhlongtv3" || norm == "vinhlong3" || norm == "thvl3" -> "thvl3"
            norm == "vinhlongtv4" || norm == "vinhlong4" || norm == "thvl4" -> "thvl4"
            norm == "vinhlongtv5" || norm == "vinhlong5" || norm == "thvl5" -> "thvl5"
            norm == "hanoitv1" || norm == "hanoi1" || norm == "hanoitv" -> "hanoi1"
            norm == "hanoitv2" || norm == "hanoi2" -> "hanoi2"
            norm == "onechannel" || norm == "one" -> "onechannel"
            norm == "onsportsplus" || norm == "onsports+" -> "onsports+"
            norm == "asianfoodnetworkvietnam" -> "asianfoodnetwork"
            norm == "outdoorchannelvietnam" -> "outdoorchannel"
            norm == "hbovietnam" -> "hbo"
            norm == "cinemaxvietnam" -> "cinemax"
            norm == "axnvietnam" -> "axn"
            norm == "warnertvvietnam" -> "warnertv"
            norm == "cartoonnetworkvietnam" -> "cartoonnetwork"
            norm == "discoveryvietnam" || norm == "discoverychannelvietnam" -> "discovery"
            norm == "animalplanetvietnam" -> "animalplanet"
            norm == "davincivietnam" -> "davinci"
            norm == "dreamworksvietnam" -> "dreamworks"
            norm == "kixvietnam" -> "kix"
            norm == "tlcvietnam" -> "tlc"
            norm == "hgtvvietnam" -> "hgtv"
            else -> norm
        }
    }

    private fun parseAttributes(segment: String): Map<String, String> {
        val map = HashMap<String, String>(6)
        SafeRegex.forEachMatch(ATTR_REGEX, segment) { match ->
            map[SafeRegex.group(match, 1).lowercase()] = SafeRegex.group(match, 2)
        }
        return map
    }

    private fun findTitleCommaIndex(extInfLine: String): Int {
        var inQuotes = false
        for (i in extInfLine.indices) {
            val c = extInfLine[i]
            if (c == '"') inQuotes = !inQuotes
            else if (c == ',' && !inQuotes) return i
        }
        return extInfLine.lastIndexOf(',')
    }

    internal fun buildClearKeySpec(licenseType: String, licenseKey: String): ClearKeySpec? {
        if (licenseKey.isBlank()) return null
        val typeLower = licenseType.lowercase()
        if (typeLower.isNotBlank() && !typeLower.contains("clearkey")) return null

        val trimmed = licenseKey.trim()
        if (trimmed.startsWith("{") && trimmed.contains("\"keys\"")) {
            return ClearKeySpec(rawJwkJson = trimmed)
        }
        val hexMatch = HEX_PAIR_REGEX.matchEntire(trimmed)
        if (hexMatch != null) {
            return ClearKeySpec(
                keyIdHex = hexMatch.groupValues[1].lowercase(),
                keyHex = hexMatch.groupValues[2].lowercase()
            )
        }
        // Support Kodi JSON map {"<kidHex>":"<keyHex>", ...} or comma/semicolon-separated KID:KEY pairs
        val pairs = LinkedHashMap<String, String>()
        if (trimmed.startsWith("{")) {
            SafeRegex.forEachMatch(JSON_HEX_MAP_REGEX, trimmed) { m ->
                pairs[SafeRegex.group(m, 1).lowercase()] = SafeRegex.group(m, 2).lowercase()
            }
        } else if (trimmed.contains(",") || trimmed.contains(";")) {
            SafeRegex.forEachMatch(HEX_PAIR_IN_TEXT_REGEX, trimmed) { m ->
                pairs[SafeRegex.group(m, 1).lowercase()] = SafeRegex.group(m, 2).lowercase()
            }
        }
        val first = pairs.entries.firstOrNull()
        if (first != null) {
            return ClearKeySpec(
                keyIdHex = first.key,
                keyHex = first.value,
                extraKeys = pairs
            )
        }
        return null
    }

    internal fun detectDuplicateContent(groupTitle: String, name: String, streamUrl: String): Boolean {
        val g = normalizeKey(groupTitle)
        val u = streamUrl.lowercase()
        if (u.contains("kkphimplayer") || u.contains("phimapi")) return true
        if (g.contains("liveevents")) return true
        if (g.contains("colatv") || g.contains("gavang") || g.contains("xoiche") || g.contains("khandai")) return true
        return false
    }

    internal fun classifyCuratedGroup(groupTitle: String, name: String, isDuplicate: Boolean): String {
        if (isDuplicate) return GROUP_EXTRA
        val g = normalizeKey(groupTitle)
        val n = normalizeKey(name)
        return when {
            g == "radio" || g.contains("radio") || g.contains("vov") -> GROUP_RADIO
            n.startsWith("vtv") && !n.startsWith("vtvcab") && !n.startsWith("vtvprime") -> GROUP_VTV
            g == "vtv" || (g.contains("vtv") && !g.contains("vtvcab") && !g.contains("vtvprime")) -> GROUP_VTV
            n.startsWith("htv") || g.contains("htvc") || g == "htv" || g.startsWith("htv") -> GROUP_HTV
            n.startsWith("sctv") || g.contains("sctv") -> GROUP_SCTV
            n.startsWith("vtvcab") || n.startsWith("onsport") || n.startsWith("onfoot") ||
                n.startsWith("ongolf") || n.startsWith("oncine") || n.startsWith("onmovie") ||
                n.startsWith("onphim") || n.startsWith("onechannel") || n.startsWith("onbibi") ||
                n.startsWith("onkids") || n.startsWith("onlife") || n.startsWith("onmusic") ||
                n.startsWith("oninfo") || n.startsWith("ono2") || g.contains("vtvcab") -> GROUP_VTVCAB
            g.contains("hanquoc") || g.contains("trungquoc") || g.contains("thailan") ||
                g == "korea" || g == "china" || g == "thailand" ||
                (n.startsWith("cctv") && n.length > 4 && n[4].isDigit()) -> GROUP_ASIAN
            g.contains("quocte") || g.contains("inthebox") ||
                g.contains("nhat") || g.contains("anh") || g.contains("israel") -> GROUP_INTERNATIONAL
            g.contains("thethao") || g.contains("tv360") || g.contains("vtvprime") ||
                g.contains("sport") || n.startsWith("tv360") || n.startsWith("360") -> GROUP_TV360_SPORT
            n.startsWith("thvl") || n.startsWith("vinhlong") || n.startsWith("hanoi") ||
                n == "antv" || n == "qpvn" || g.contains("diaphuong") || g.contains("tinh") || g.contains("thietyeu") -> GROUP_LOCAL
            g.contains("giaitri") || g.contains("tvb") || g.contains("phim") -> GROUP_ENTERTAINMENT
            g in setOf("cooking", "outdoor", "documentary", "movies", "kids", "animation", "business", "lifestyle") -> GROUP_INTERNATIONAL
            else -> GROUP_LOCAL
        }
    }

    fun normalizeKey(raw: String): String {
        if (raw.isBlank()) return ""
        return Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
            .replace('đ', 'd')
            .replace(NON_ALNUM_REGEX, "")
    }
}
