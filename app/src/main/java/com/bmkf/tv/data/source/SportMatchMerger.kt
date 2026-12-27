package com.bmkf.tv.data.source

import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.network.MovieSpeedRegistry
import java.text.Normalizer
import java.util.Calendar
import java.util.TimeZone

/**
 * Smart 5-Broadcaster Live Sport Match Merger & Kickoff Timestamp Parser.
 * Deduplicates identical matches across Gà Vàng, Sút Bóng, Xôi Chè (SportzX), Cola TV, and Xôi Lạc
 * into a single unified [MovieItem] containing all broadcasters as 1-click switchable [EpisodeServer]s.
 */
object SportMatchMerger {

    const val MERGED_ID_PREFIX = "merged::"
    private const val MEMBER_DELIMITER = "|||"

    private val LEADING_BRACKET_TAG_REGEX = Regex("""^\s*(?:\[[^\]]+]\s*|\([^)]+\)\s*)+""")
    private val TRAILING_SCORE_PAREN_REGEX = Regex("""[\(\[]\s*\d{1,3}\s*[-:–]\s*\d{1,3}\s*[\)\]]""")
    private val INLINE_SCORE_REGEX = Regex("""\b\d{1,2}\s*[-:]\s*\d{1,2}\b""")
    private val VS_SPLIT_REGEX = Regex(
        """\s+(?:vs\.?|v\.s\.?|v|–|—|-)\s+|\s+vs\.?\s*""",
        RegexOption.IGNORE_CASE
    )
    private val DATE_TIME_REGEX_1 = Regex("""(\d{1,2}):(\d{2})\s+(\d{1,2})/(\d{1,2})""")
    private val DATE_TIME_REGEX_2 = Regex("""(\d{1,2})/(\d{1,2})\s+(\d{1,2}):(\d{2})""")
    private val TIME_ONLY_REGEX = Regex("""\b(\d{1,2}):(\d{2})\b""")
    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9\s]""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    private val NOISE_CLUB_TOKENS = setOf(
        "fc", "cf", "sc", "afc", "ac", "fk", "sk", "bk", "cd", "ud", "sd", "rc", "rcd",
        "club", "clb", "athletic", "atletico", "deportivo", "sporting", "real"
    )

    // Common nickname/abbreviation harmonization across Vietnamese BLV providers
    private val TEAM_ALIASES = mapOf(
        "mu" to "manchesterunited",
        "manutd" to "manchesterunited",
        "manunited" to "manchesterunited",
        "mancity" to "manchestercity",
        "mc" to "manchestercity",
        "psg" to "parissaintgermain",
        "parissg" to "parissaintgermain",
        "spurs" to "tottenham",
        "tottenhamhotspur" to "tottenham",
        "wolves" to "wolverhampton",
        "wolverhamptonwanderers" to "wolverhampton",
        "newcastleunited" to "newcastle",
        "westhamunited" to "westham",
        "leicestercity" to "leicester",
        "nottmforest" to "nottinghamforest",
        "nottingham" to "nottinghamforest",
        "brightonhovealbion" to "brighton",
        "brightonandhovealbion" to "brighton",
        "ipswichtown" to "ipswich",
        "leedsunited" to "leeds",
        "sheffieldunited" to "sheffieldutd",
        "intermilan" to "inter",
        "internazionale" to "inter",
        "acmilan" to "milan",
        "asroma" to "roma",
        "sscnapoli" to "napoli",
        "juve" to "juventus",
        "bayernmunich" to "bayern",
        "bayernmunchen" to "bayern",
        "borussiadortmund" to "dortmund",
        "bvb" to "dortmund",
        "bayerleverkusen" to "leverkusen",
        "bayer04leverkusen" to "leverkusen",
        "rbleipzig" to "leipzig",
        "barca" to "barcelona",
        "atleticomadrid" to "atletico",
        "atlmadrid" to "atletico",
        "realsociedad" to "sociedad",
        "realbetis" to "betis",
        "athleticbilbao" to "bilbao",
        "athleticclub" to "bilbao"
    )

    private val LEADING_LEAGUE_PREFIX_REGEX = Regex(
        """^\s*(?:Premier League|La Liga|Serie A|Bundesliga|Ligue 1|Champions League|UEFA Champions League|Europa League|Conference League|FA Cup|Carabao Cup|EFL Cup|MLS|Saudi Pro League|V-League|World Cup|Euro)\s*[:\-–|]\s*""",
        RegexOption.IGNORE_CASE
    )

    fun isMergedMatchId(id: String): Boolean = id.startsWith(MERGED_ID_PREFIX)

    fun decodeMemberIds(mergedId: String): List<String> {
        if (!isMergedMatchId(mergedId)) return listOf(mergedId)
        return mergedId.removePrefix(MERGED_ID_PREFIX)
            .split(MEMBER_DELIMITER)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun encodeMergedId(memberIds: List<String>): String {
        val clean = memberIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return if (clean.size <= 1) {
            clean.firstOrNull().orEmpty()
        } else {
            MERGED_ID_PREFIX + clean.joinToString(MEMBER_DELIMITER)
        }
    }

    fun providerShortKeyForId(itemId: String): String = when {
        GaVangClient.isGaVangId(itemId) -> "gv"
        SutBongClient.isSutBongId(itemId) -> "sb"
        SportXzClient.isSportXzId(itemId) -> "sx"
        XoiCheClient.isXoiCheId(itemId) -> "xc"
        ColaTvClient.isColaTvId(itemId) -> "cl"
        XoiLacClient.isXoiLacId(itemId) -> "xl"
        else -> "other"
    }

    fun providerDisplayNameForId(itemId: String): String = when {
        GaVangClient.isGaVangId(itemId) -> "Gà Vàng BLV"
        SutBongClient.isSutBongId(itemId) -> "Sút Bóng HD"
        SportXzClient.isSportXzId(itemId) -> "SportXZ Quốc tế HD"
        XoiCheClient.isXoiCheId(itemId) -> "Xôi Chè · SportzX"
        ColaTvClient.isColaTvId(itemId) -> "Cola TV BLV"
        XoiLacClient.isXoiLacId(itemId) -> "Xôi Lạc BLV"
        else -> "Trực tiếp"
    }

    fun providerCompactName(shortKey: String): String = when (shortKey) {
        "gv" -> "Gà Vàng"
        "sb" -> "Sút Bóng"
        "sx" -> "SportXZ"
        "xc" -> "Xôi Chè"
        "cl" -> "ColaTV"
        "xl" -> "Xôi Lạc"
        else -> "Live"
    }

    fun normalizeTeamToken(rawTeam: String): String {
        val noScore = rawTeam
            .let { LEADING_BRACKET_TAG_REGEX.replace(it, " ") }
            .let { TRAILING_SCORE_PAREN_REGEX.replace(it, " ") }
            .let { INLINE_SCORE_REGEX.replace(it, " ") }
        val ascii = Normalizer.normalize(noScore.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .lowercase()
        val cleaned = NON_ALNUM_REGEX.replace(ascii, " ")
            .let { MULTI_SPACE_REGEX.replace(it, " ").trim() }
        if (cleaned.isEmpty()) return ""

        val tokens = cleaned.split(' ').filter { tok ->
            tok.isNotBlank() && !tok.all(Char::isDigit)
        }
        if (tokens.isEmpty()) return ""
        // Keep youth/women markers ("u23", "u21", "u19", "w", "nu", "women") intact; drop generic "fc"/"clb" if > 1 token
        val filtered = if (tokens.size > 1) {
            tokens.filterNot { it in NOISE_CLUB_TOKENS }.ifEmpty { tokens }
        } else {
            tokens
        }
        val joined = filtered.joinToString("")
        return TEAM_ALIASES[joined] ?: joined
    }

    fun sanitizeMatchDisplayTitle(rawTitle: String): String {
        return rawTitle
            .let { LEADING_BRACKET_TAG_REGEX.replace(it, "") }
            .let { LEADING_LEAGUE_PREFIX_REGEX.replace(it, "") }
            .let { TRAILING_SCORE_PAREN_REGEX.replace(it, "") }
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .ifBlank { rawTitle.trim() }
    }

    /**
     * Fuzzy 2-team equivalence check between international SportXZ titles (e.g. "Nottingham Forest vs Tottenham Hotspur")
     * and Vietnamese BLV titles (e.g. "Nottm Forest - Tottenham").
     * Requires BOTH teams to match (exact or >=4-char prefix/substring) so unrelated matches NEVER collide.
     */
    fun matchesTeamPairFuzzy(teamPairA: String, teamPairB: String): Boolean {
        if (!teamPairA.contains('|') || !teamPairB.contains('|')) return false
        if (teamPairA == teamPairB) return true
        val (a1, a2) = teamPairA.split('|', limit = 2)
        val (b1, b2) = teamPairB.split('|', limit = 2)
        fun teamClose(x: String, y: String): Boolean {
            if (x.isEmpty() || y.isEmpty()) return false
            if (x == y) return true
            val minLen = minOf(x.length, y.length)
            return minLen >= 4 && (x.contains(y) || y.contains(x))
        }
        return (teamClose(a1, b1) && teamClose(a2, b2)) ||
            (teamClose(a1, b2) && teamClose(a2, b1))
    }

    fun canonicalMatchSignature(
        title: String,
        kickoffHint: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val cleanTitle = sanitizeMatchDisplayTitle(title)
        val parts = VS_SPLIT_REGEX.split(cleanTitle, limit = 2)
        val teamPairKey = if (parts.size == 2) {
            val a = normalizeTeamToken(parts[0])
            val b = normalizeTeamToken(parts[1])
            if (a.isNotEmpty() && b.isNotEmpty()) {
                listOf(a, b).sorted().joinToString("|")
            } else {
                normalizeTeamToken(title)
            }
        } else {
            normalizeTeamToken(title)
        }
        val kickoffMs = parseKickoffEpochMs(kickoffHint, nowMs)
        // Group into 6-hour buckets when date/time is known so rematch days never collide,
        // while +-15 min schedule drift across providers still merges cleanly.
        val dayBucket = if (kickoffMs > 0L) {
            // Round to local calendar day (Asia/Ho_Chi_Minh UTC+7)
            val vnAdjusted = kickoffMs + 7L * 3600_000L
            (vnAdjusted / (18L * 3600_000L)).toString()
        } else {
            "live"
        }
        return "$teamPairKey@$dayBucket"
    }

    /**
     * Parses Vietnamese BLV kickoff strings ("21:00 16/12", "16/12 21:00", "21:30") into epoch ms.
     * Returns 0L if already LIVE or unparseable.
     */
    fun parseKickoffEpochMs(
        rawText: String,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val text = rawText.trim()
        if (text.isEmpty()) return 0L
        if (text.contains("LIVE", ignoreCase = true) ||
            text.contains("Hiệp", ignoreCase = true) ||
            text.contains("HT", ignoreCase = true) ||
            text.contains("'")
        ) {
            return 0L
        }

        val tz = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        val nowCal = Calendar.getInstance(tz).apply { timeInMillis = nowMs }

        fun buildEpoch(hour: Int, minute: Int, day: Int?, month1Based: Int?): Long {
            if (hour !in 0..23 || minute !in 0..59) return 0L
            val cal = Calendar.getInstance(tz).apply {
                timeInMillis = nowMs
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
            }
            if (day != null && month1Based != null && day in 1..31 && month1Based in 1..12) {
                cal.set(Calendar.MONTH, month1Based - 1)
                cal.set(Calendar.DAY_OF_MONTH, day)
                // Handle Dec -> Jan year rollover
                val diffDays = (cal.timeInMillis - nowMs) / (24L * 3600_000L)
                if (diffDays < -180L) cal.add(Calendar.YEAR, 1)
                if (diffDays > 180L) cal.add(Calendar.YEAR, -1)
            } else {
                // Time-only: if more than 3 hours in the past today, assume tomorrow early morning (e.g. 02:00 Champions League)
                if (cal.timeInMillis < nowMs - 3L * 3600_000L) {
                    cal.add(Calendar.DAY_OF_MONTH, 1)
                }
            }
            return cal.timeInMillis
        }

        DATE_TIME_REGEX_1.find(text)?.let { m ->
            return buildEpoch(
                hour = m.groupValues[1].toIntOrNull() ?: return 0L,
                minute = m.groupValues[2].toIntOrNull() ?: return 0L,
                day = m.groupValues[3].toIntOrNull(),
                month1Based = m.groupValues[4].toIntOrNull()
            )
        }
        DATE_TIME_REGEX_2.find(text)?.let { m ->
            return buildEpoch(
                hour = m.groupValues[3].toIntOrNull() ?: return 0L,
                minute = m.groupValues[4].toIntOrNull() ?: return 0L,
                day = m.groupValues[1].toIntOrNull(),
                month1Based = m.groupValues[2].toIntOrNull()
            )
        }
        TIME_ONLY_REGEX.find(text)?.let { m ->
            return buildEpoch(
                hour = m.groupValues[1].toIntOrNull() ?: return 0L,
                minute = m.groupValues[2].toIntOrNull() ?: return 0L,
                day = nowCal.get(Calendar.DAY_OF_MONTH),
                month1Based = nowCal.get(Calendar.MONTH) + 1
            )
        }
        return 0L
    }

    fun isItemLive(item: MovieItem): Boolean {
        val q = item.quality
        val ep = item.episodeCurrent
        return q.contains("LIVE", ignoreCase = true) ||
            ep.contains("LIVE", ignoreCase = true) ||
            ep.contains("Hiệp", ignoreCase = true) ||
            ep.contains("'")
    }

    /**
     * Merges match lists from up to 5 broadcasters (already ordered by Note 8 speed priority)
     * into unified [MovieItem] cards. Live matches bubble to the top, followed by upcoming matches sorted by kickoff.
     */
    fun mergeAcrossBroadcasters(
        providerLists: List<Pair<String, List<MovieItem>>>,
        nowMs: Long = System.currentTimeMillis()
    ): List<MovieItem> {
        val speedOrder = MovieSpeedRegistry.sortSportShortKeys(
            providerLists.map { it.first }.distinct()
        ).withIndex().associate { it.value to it.index }

        data class MemberMatch(val providerKey: String, val item: MovieItem)
        val buckets = LinkedHashMap<String, MutableList<MemberMatch>>()

        // First pass: index matches by team-pair (ignoring dayBucket mismatch when one provider says "LIVE" and another says "21:00")
        val teamPairToCanonicalBucket = HashMap<String, String>()

        for ((providerKey, list) in providerLists) {
            for (item in list) {
                val fullSig = canonicalMatchSignature(
                    title = item.title,
                    kickoffHint = item.episodeCurrent.ifBlank { item.originTitle },
                    nowMs = nowMs
                )
                val teamPairOnly = fullSig.substringBefore('@')
                val resolvedBucketKey = if (teamPairOnly.contains('|')) {
                    teamPairToCanonicalBucket.getOrPut(teamPairOnly) { fullSig }
                } else {
                    fullSig
                }
                val group = buckets.getOrPut(resolvedBucketKey) { mutableListOf() }
                // Keep at most 1 best entry per broadcaster inside a match card
                if (group.none { it.providerKey == providerKey }) {
                    group += MemberMatch(providerKey, item)
                }
            }
        }

        data class MergedSortable(
            val movie: MovieItem,
            val isLive: Boolean,
            val providerCount: Int,
            val kickoffMs: Long
        )

        val mergedList = buckets.values.map { rawMembers ->
            val members = rawMembers.sortedBy { speedOrder[it.providerKey] ?: 99 }
            val primary = members.first().item
            val anyLive = members.any { isItemLive(it.item) }
            val bestHomeLogo = members.firstNotNullOfOrNull { it.item.posterUrl.takeIf(String::isNotBlank) }.orEmpty()
            val bestAwayLogo = members.firstNotNullOfOrNull {
                it.item.backdropUrl.takeIf { b -> b.isNotBlank() && b != bestHomeLogo }
            } ?: members.firstNotNullOfOrNull { it.item.backdropUrl.takeIf(String::isNotBlank) }.orEmpty()
            val bestKickoff = members.firstNotNullOfOrNull {
                it.item.episodeCurrent.takeIf { ep -> ep.isNotBlank() && !ep.equals("LIVE", true) }
            } ?: primary.episodeCurrent
            val bestLiveScore = if (anyLive) {
                members.firstNotNullOfOrNull { m ->
                    TRAILING_SCORE_PAREN_REGEX.find(m.item.title)?.value?.trim()
                }
            } else null
            val cleanBaseTitle = sanitizeMatchDisplayTitle(primary.title)
            val mergedDisplayTitle = if (bestLiveScore != null) {
                "$cleanBaseTitle $bestLiveScore"
            } else {
                cleanBaseTitle
            }

            val providerNames = members.map { providerCompactName(it.providerKey) }
            val count = members.size
            val mergedId = encodeMergedId(members.map { it.item.id })
            val qualityBadge = when {
                anyLive && count > 1 -> "LIVE · $count ĐÀI"
                anyLive -> "LIVE"
                count > 1 && bestKickoff.isNotBlank() -> "$bestKickoff · $count ĐÀI"
                count > 1 -> "$count ĐÀI BLV"
                else -> primary.quality.ifBlank { bestKickoff }
            }
            val blvSummary = if (count > 1) {
                "$count đài: ${providerNames.joinToString(" · ")}"
            } else {
                providerDisplayNameForId(primary.id)
            }
            val compactOrigin = listOfNotNull(
                blvSummary,
                primary.originTitle.takeIf { it.isNotBlank() }
            ).joinToString(" · ")

            val kickoffEpoch = if (anyLive) {
                0L
            } else {
                parseKickoffEpochMs(bestKickoff.ifBlank { primary.originTitle }, nowMs)
            }

            MergedSortable(
                movie = primary.copy(
                    id = mergedId,
                    title = mergedDisplayTitle,
                    originTitle = compactOrigin,
                    posterUrl = bestHomeLogo,
                    backdropUrl = bestAwayLogo.ifBlank { bestHomeLogo },
                    quality = qualityBadge,
                    episodeCurrent = qualityBadge,
                    lang = blvSummary,
                    description = "$mergedDisplayTitle — $blvSummary"
                ),
                isLive = anyLive,
                providerCount = count,
                kickoffMs = kickoffEpoch
            )
        }

        return mergedList.sortedWith(
            compareByDescending<MergedSortable> { it.isLive }
                .thenBy { if (it.isLive) 0L else if (it.kickoffMs > 0L) it.kickoffMs else Long.MAX_VALUE / 2 }
                .thenByDescending { it.providerCount }
        ).map { it.movie }
    }

    fun buildMergedMovieDetail(mergedId: String, fallbackTitle: String = ""): MovieDetail {
        val memberIds = decodeMemberIds(mergedId)
        val orderedMemberIds = memberIds.sortedBy { id ->
            val key = providerShortKeyForId(id)
            MovieSpeedRegistry.sortSportShortKeys(listOf("gv", "sb", "sx", "xc", "cl", "xl"))
                .indexOf(key)
                .let { if (it < 0) 99 else it }
        }
        val cleanTitle = fallbackTitle.ifBlank {
            orderedMemberIds.firstOrNull()
                ?.substringAfter("::")
                ?.trim('/')
                ?.substringAfterLast('/')
                ?.replace('-', ' ')
                .orEmpty()
                .ifBlank { "Trực tiếp Thể thao" }
        }
        val servers = orderedMemberIds.map { memberId ->
            val serverLabel = providerDisplayNameForId(memberId)
            EpisodeServer(
                serverName = serverLabel,
                episodes = listOf(
                    EpisodeItem(
                        id = memberId,
                        name = "Trực tiếp ($serverLabel)",
                        serverName = serverLabel,
                        k20VideoId = memberId
                    )
                )
            )
        }
        return MovieDetail(
            item = MovieItem(
                source = SourceId.SPORT_TV,
                id = mergedId,
                title = cleanTitle,
                quality = if (servers.size > 1) "LIVE · ${servers.size} ĐÀI" else "LIVE",
                lang = servers.joinToString(" · ") { it.serverName },
                mediaType = MediaType.TV
            ),
            servers = servers
        )
    }
}
