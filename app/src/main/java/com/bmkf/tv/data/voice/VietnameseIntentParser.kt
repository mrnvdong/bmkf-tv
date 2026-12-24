package com.bmkf.tv.data.voice

import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.model.InstalledTvApp
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.data.model.VoiceIntent
import java.text.Normalizer

/**
 * Ultra-fast (< 5ms), 100% local deterministic Vietnamese voice intent parser.
 * Zero LLM latency, zero API quota cost, handles common Vietnamese ASR phonetic spellings
 * ("vê tê vê 3" -> "vtv3", "hát tê vê 7" -> "htv7", "du túp" -> YouTube, "cam nhà" -> BMKCam).
 */
object VietnameseIntentParser {

    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_SPACE = Regex("\\s+")
    private val CHANNEL_NUM_REGEX = Regex("""(?:kenh|chuyen\s+kenh|mo\s+kenh|bat\s+kenh|so)\s*(\d{1,3})\b""")
    private val PURE_NUMBER_REGEX = Regex("""^\d{1,3}$""")
    private val TV360_SUFFIX_REGEX = Regex("""\btv360\s+([a-z0-9]+(?:\s+[a-z]+)?)\b""")
    private val MOVIE_GUARD_REGEX = Regex("""\b(phim|tap|bo|trailer)\b""")
    private val FAMILY_DAILY_REGEX = Regex(
        """\b(""" +
            """lich\s+am|am\s+lich|ngay\s+am|hom\s+nay\s+mung\s+may|mung\s+may\s+am|hom\s+nay\s+ram|ngay\s+ram|ram\s+thang|""" +
            """gia\s+vang|vang\s+sjc|vang\s+nhan|vang\s+9999|vang\s+hom\s+nay|""" +
            """gia\s+usd|ty\s+gia|do\s+la\s+my|dong\s+do\s+la|gia\s+do\s+la|usd\s+hom\s+nay|""" +
            """gia\s+xang|xang\s+dau|xang\s+ron|dau\s+diesel|gia\s+dau\s+(?:diesel|hoa|hom\s+nay)|xang\s+hom\s+nay|""" +
            """tien\s+ich\s+gia\s+dinh""" +
            """)\b"""
    )

    private val XSMB_LOTTERY_REGEX = Regex(
        """\b(""" +
            """xo\s+so|so\s+xo|xsmb|kqxs|ket\s+qua\s+xo\s+so|ket\s+qua\s+so\s+xo|""" +
            """lo\s+to\s+mien\s+bac|de\s+hom\s+nay|so\s+de\s+hom\s+nay|""" +
            """de\s+ve\s+(?:con\s+gi|bao\s+nhieu|so\s+may|may)|""" +
            """giai\s+dac\s+biet|quay\s+thuong\s+xo\s+so""" +
            """)\b"""
    )

    private val WEATHER_REGEX = Regex(
        """\b(""" +
            """thoi\s+tiet|du\s+bao\s+thoi\s+tiet|nhiet\s+do|""" +
            """troi\s+co\s+mua|hom\s+nay\s+co\s+mua|ngay\s+mai\s+co\s+mua|""" +
            """co\s+mua\s+khong|bao\s+nhieu\s+do""" +
            """)\b"""
    )

    private val WEATHER_MEDIA_GUARD_REGEX = Regex("""\b(phim|tap|bo|trailer|bai\s+hat|nhac|ca\s+khuc|mv|video|karaoke)\b""")

    private fun isWeatherQuery(normalized: String): Boolean {
        if (WEATHER_MEDIA_GUARD_REGEX.containsMatchIn(normalized)) return false
        return WEATHER_REGEX.containsMatchIn(normalized)
    }

    private fun isXsmbLotteryQuery(normalized: String): Boolean {
        if (MOVIE_GUARD_REGEX.containsMatchIn(normalized)) return false
        return XSMB_LOTTERY_REGEX.containsMatchIn(normalized)
    }

    private fun isFamilyDailyQuery(normalized: String): Boolean {
        if (MOVIE_GUARD_REGEX.containsMatchIn(normalized)) return false
        return FAMILY_DAILY_REGEX.containsMatchIn(normalized)
    }

    private val WORD_TO_DIGIT = listOf(
        "muoi bon" to "14",
        "muoi ba" to "13",
        "muoi hai" to "12",
        "muoi mot" to "11",
        "muoi" to "10",
        "chin" to "9",
        "tam" to "8",
        "bay" to "7",
        "sau" to "6",
        "nam" to "5",
        "bon" to "4",
        "tu" to "4",
        "ba" to "3",
        "hai" to "2",
        "mot" to "1"
    )

    fun parse(
        rawTranscript: String,
        channels: List<LiveChannel>,
        installedApps: List<InstalledTvApp> = emptyList()
    ): VoiceIntent {
        val original = rawTranscript.trim()
        if (original.isEmpty()) return VoiceIntent.Unknown("")

        val normalized = normalizeVoiceText(original)

        // 1. System / Playback direct commands
        if (normalized in setOf("ve trang chu", "trang chu", "man hinh chinh", "ve home", "mo trang chu", "home")) {
            return VoiceIntent.GoHome
        }
        if (normalized.contains("kenh tiep") || normalized.contains("kenh sau") || normalized == "chuyen kenh" || normalized == "kenh ke tiep") {
            return VoiceIntent.ChannelStep(+1)
        }
        if (normalized.contains("kenh truoc") || normalized.contains("kenh cu") || normalized.contains("quay lai kenh")) {
            return VoiceIntent.ChannelStep(-1)
        }
        if (normalized.contains("tang am") || normalized.contains("am luong to") || normalized == "to len" || normalized == "mo to len") {
            return VoiceIntent.VolumeStep(+1)
        }
        if (normalized.contains("giam am") || normalized.contains("am luong nho") || normalized == "nho xuong" || normalized == "nho lai") {
            return VoiceIntent.VolumeStep(-1)
        }
        if (normalized.contains("tat tieng") || normalized.contains("im lang") || normalized == "mute") {
            return VoiceIntent.VolumeStep(0)
        }
        if (normalized in setOf(
                "mo thu vien", "thu vien", "tu phim", "phim da luu",
                "phim yeu thich", "danh sach yeu thich", "tiep tuc xem", "lich su xem"
            )
        ) {
            return VoiceIntent.OpenLibrary
        }
        if (normalized in setOf(
                "kiem tra cap nhat", "cap nhat phan mem", "cap nhat ung dung", "cap nhat ota", "update app"
            )
        ) {
            return VoiceIntent.CheckOtaUpdate
        }
        if (normalized in setOf("cai dat ung dung", "cai dat bmk", "mo cai dat bmk")) {
            return VoiceIntent.OpenSettings
        }
        if (isWeatherQuery(normalized)) {
            return VoiceIntent.OpenWeather
        }
        if (isXsmbLotteryQuery(normalized)) {
            return VoiceIntent.OpenXsmbLottery
        }
        if (isFamilyDailyQuery(normalized)) {
            return VoiceIntent.OpenFamilyGlance
        }

        // 2. Explicit Movie hub commands ("mở phim", "mở kho phim", "phim hay"...).
        //    Checked BEFORE installed-app shortcuts so a preinstalled "Phim4K"-style app
        //    cannot hijack the exact hub commands.
        if (normalized in setOf("mo phim", "mo kho phim", "kho phim", "xem phim", "phim hay", "phim moi")) {
            return VoiceIntent.OpenMoviesHub
        }

        // 3. Installed App shortcuts (YouTube/TizenTube, BMKCam, Settings, VLC...)
        findMatchingApp(normalized, installedApps)?.let { app ->
            return VoiceIntent.LaunchApp(app.packageName, friendlyAppName(app))
        }
        if (normalized in setOf("settings", "mo settings", "mo cai dat", "vao cai dat")) {
            return VoiceIntent.OpenSettings
        }

        // 4. Movie search queries ("tìm phim ...", "xem phim ...")
        val moviePrefixes = listOf(
            "tim phim ", "xem phim ", "mo phim ", "bat phim ", "phim "
        )
        for (prefix in moviePrefixes) {
            if (normalized.startsWith(prefix)) {
                val query = extractOriginalSuffix(original, prefix.trim().split(" ").size)
                if (query.isNotBlank()) {
                    // Guard: "xem phim" + channel name like "Box Movie 1" is rare; prefer movie search
                    return VoiceIntent.SearchMovies(query)
                }
            }
        }

        // 5. Sport TV intent ("xem bóng đá", "mở thể thao", "trận Arsenal")
        if (normalized in setOf(
                "xem bong da", "mo bong da", "bong da", "bong da truc tiep",
                "mo the thao", "xem the thao", "the thao", "sport tv", "sport", "co tran nao dang da khong"
            )
        ) {
            return VoiceIntent.OpenSportHub
        }
        val sportPrefixes = listOf("xem tran ", "tran ", "bong da ", "truc tiep ", "xem bong da ")
        for (prefix in sportPrefixes) {
            if (normalized.startsWith(prefix)) {
                val query = extractOriginalSuffix(original, prefix.trim().split(" ").size)
                if (query.isNotBlank()) {
                    return VoiceIntent.OpenSportMatch(query)
                }
            }
        }

        // 6. Generic Live TV Hub command
        if (normalized in setOf("mo tivi", "xem tivi", "mo tv", "xem tv", "truyen hinh", "mo truyen hinh", "xem truyen hinh")) {
            return VoiceIntent.OpenLiveTvHub
        }

        // 7. Direct Channel Match by name (handles "Mở VTV3", "Bật HTV7", "Vê tê vê 1", "TV360+1")
        val cleanedChannelQuery = stripChannelVerbs(normalized)
        if (cleanedChannelQuery.isNotBlank()) {
            val matchedChannel = findBestChannelMatch(cleanedChannelQuery, channels)
            if (matchedChannel != null) {
                return VoiceIntent.OpenChannel(matchedChannel.first, matchedChannel.second)
            }
        }

        // 8. Channel number ("kênh 5", "số 12", "15")
        val numMatch = CHANNEL_NUM_REGEX.find(normalized)
        if (numMatch != null) {
            val num = numMatch.groupValues[1].toIntOrNull()
            if (num != null && num > 0) {
                val exactByNum = channels.firstOrNull { it.number == num }
                return if (exactByNum != null) {
                    VoiceIntent.OpenChannel(exactByNum, 0.92f)
                } else {
                    VoiceIntent.OpenChannelNumber(num)
                }
            }
        }
        if (PURE_NUMBER_REGEX.matches(normalized)) {
            val num = normalized.toIntOrNull()
            if (num != null && num > 0) {
                val exactByNum = channels.firstOrNull { it.number == num }
                return if (exactByNum != null) {
                    VoiceIntent.OpenChannel(exactByNum, 0.9f)
                } else {
                    VoiceIntent.OpenChannelNumber(num)
                }
            }
        }

        // 9. Explicit general search ("tìm kiếm ...", "tìm ...") -> Movie search
        for (prefix in listOf("tim kiem ", "tim ")) {
            if (normalized.startsWith(prefix)) {
                val query = extractOriginalSuffix(original, prefix.trim().split(" ").size)
                if (query.isNotBlank()) return VoiceIntent.SearchMovies(query)
            }
        }

        // 10. Fallback: if multi-word phrase looks like a movie title, search movies directly
        if (original.length >= 2) {
            return VoiceIntent.SearchMovies(original)
        }

        return VoiceIntent.Unknown(original)
    }

    internal fun normalizeVoiceText(raw: String): String {
        var s = Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .replace('đ', 'd')
            .replace(Regex("[^a-z0-9+\\s]"), " ")
            .replace(MULTI_SPACE, " ")
            .trim()

        // Normalize Vietnamese ASR phonetic spellings for TV channels & apps
        val replacements = listOf(
            "ve te ve cap" to "vtvcab",
            "vtv cap" to "vtvcab",
            "ve te ve" to "vtv",
            "hat te ve xe" to "htvc",
            "hat te ve" to "htv",
            "so ce te ve" to "sctv",
            "et ce te ve" to "sctv",
            "te ve 360" to "tv360",
            "tv ba tram sau muoi" to "tv360",
            "te ve be" to "tvb",
            "ka cong" to "k+",
            "ca cong" to "k+",
            "du tup" to "youtube",
            "iu tup" to "youtube",
            "you tube" to "youtube",
            "be mo ca cam" to "bmkcam",
            "camera nha" to "bmkcam",
            "xem camera" to "bmkcam",
            "mo camera" to "bmkcam",
            "xem cam" to "bmkcam",
            "mo cam" to "bmkcam",
            "cai dat" to "settings"
        )
        for ((from, to) in replacements) {
            s = s.replace(from, to)
        }

        // Spoken TV360 suffix "tv360 1" / "tv360 một" -> "tv360+1" so the spoken channel
        // name matches the real "TV360+1" channel key exactly.
        s = TV360_SUFFIX_REGEX.replace(s) { m ->
            val token = m.groupValues[1]
            val firstWord = token.substringBefore(' ')
            val digits = WORD_TO_DIGIT.firstOrNull { it.first == token }?.second
                ?: WORD_TO_DIGIT.firstOrNull { it.first == firstWord }?.second
                ?: token.toIntOrNull()?.toString()
            if (digits != null) "tv360+$digits" else m.value
        }

        // Convert spoken channel digits right after known channel prefixes (e.g. "vtv ba" -> "vtv 3")
        val channelPrefixRegex = Regex("""\b(vtv|htv|htvc|sctv|vtvcab|kenh|so)\s+([a-z]+(?:\s+[a-z]+)?)\b""")
        s = channelPrefixRegex.replace(s) { m ->
            val prefix = m.groupValues[1]
            var tail = m.groupValues[2]
            for ((word, digit) in WORD_TO_DIGIT) {
                if (tail == word) {
                    tail = digit
                    break
                }
                if (tail.startsWith("$word ")) {
                    tail = digit + tail.removePrefix(word)
                    break
                }
            }
            "$prefix $tail"
        }

        return s.replace(MULTI_SPACE, " ").trim()
    }

    private fun stripChannelVerbs(normalized: String): String {
        var s = normalized
        val prefixes = listOf(
            "mo kenh truyen hinh ", "bat kenh truyen hinh ", "xem kenh truyen hinh ",
            "mo kenh ", "bat kenh ", "xem kenh ", "chuyen kenh ", "chuyen sang kenh ", "chuyen sang ",
            "mo dai ", "xem dai ", "mo ", "bat ", "xem ", "kenh "
        )
        for (p in prefixes) {
            if (s.startsWith(p)) {
                s = s.removePrefix(p).trim()
                break
            }
        }
        return s
    }

    internal fun findBestChannelMatch(
        query: String,
        channels: List<LiveChannel>
    ): Pair<LiveChannel, Float>? {
        if (channels.isEmpty()) return null
        val compactQuery = VmtTvParser.normalizeKey(query)
        if (compactQuery.length < 2) return null

        val compactQueryNoHd = compactQuery.removeSuffix("hd").removeSuffix("fhd")
        var bestChannel: LiveChannel? = null
        var bestScore = 0f

        for (ch in channels) {
            val chKey = VmtTvParser.normalizeKey(ch.name)
            val chKeyNoHd = chKey.removeSuffix("hd").removeSuffix("fhd")
            val tvgKey = VmtTvParser.normalizeKey(ch.tvgId)
            val tvgNoHd = tvgKey.removeSuffix("hd").removeSuffix("fhd")

            var score = when {
                chKey == compactQuery || tvgKey == compactQuery -> 1.0f
                compactQueryNoHd.length >= 3 && (chKeyNoHd == compactQueryNoHd || tvgNoHd == compactQueryNoHd) -> 0.96f
                compactQuery.length >= 3 && (chKey.startsWith(compactQuery) || tvgKey.startsWith(compactQuery)) -> {
                    // Guard against "vtv1" accidentally matching "vtv10"
                    val nextChar = chKey.getOrNull(compactQuery.length)
                    if (nextChar != null && nextChar.isDigit()) 0.0f else 0.90f
                }
                compactQueryNoHd.length >= 4 && chKey.contains(compactQueryNoHd) -> 0.80f
                else -> 0f
            }

            if (score > 0f) {
                // Slight preference for non-duplicate HD TV channels
                if (!ch.isDuplicateContent) score += 0.04f
                if (ch.name.contains("HD", ignoreCase = true)) score += 0.02f
                if (score > bestScore) {
                    bestScore = score
                    bestChannel = ch
                }
            }
        }

        val winner = bestChannel ?: return null
        return if (bestScore >= 0.80f) winner to bestScore.coerceAtMost(1.0f) else null
    }

    private fun findMatchingApp(normalized: String, apps: List<InstalledTvApp>): InstalledTvApp? {
        val wantYoutube = normalized.contains("youtube") || normalized.contains("tizentube")
        if (wantYoutube) {
            return apps.firstOrNull { it.packageName.contains("tizentube", true) }
                ?: apps.firstOrNull { it.packageName.contains("youtube", true) }
        }
        if (normalized.contains("bmkcam") || normalized.contains("camera")) {
            return apps.firstOrNull { it.packageName.contains("bmkcam", true) }
        }
        if (normalized == "settings" || normalized == "mo settings") {
            return apps.firstOrNull { it.packageName.contains("settings", true) }
        }

        val prefixes = listOf("mo ung dung ", "mo app ", "chay ", "mo ")
        for (p in prefixes) {
            if (normalized.startsWith(p)) {
                val target = normalized.removePrefix(p).trim()
                if (target.length >= 2) {
                    val normTarget = VmtTvParser.normalizeKey(target)
                    val matched = apps.firstOrNull { app ->
                        val appKey = VmtTvParser.normalizeKey(app.label)
                        appKey == normTarget || (normTarget.length >= 3 && appKey.contains(normTarget))
                    }
                    if (matched != null) return matched
                }
            }
        }
        return null
    }

    private fun friendlyAppName(app: InstalledTvApp): String = when {
        app.packageName.contains("tizentube", true) -> "YouTube (TizenTube)"
        app.packageName.contains("bmkcam", true) -> "Camera Nhà (BMKCam)"
        else -> app.label
    }

    private fun extractOriginalSuffix(original: String, wordsToDrop: Int): String {
        val tokens = original.trim().split(MULTI_SPACE)
        return if (tokens.size > wordsToDrop) {
            tokens.drop(wordsToDrop).joinToString(" ").trim()
        } else {
            ""
        }
    }
}
