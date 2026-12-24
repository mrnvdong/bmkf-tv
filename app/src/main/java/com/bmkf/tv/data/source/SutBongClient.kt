package com.bmkf.tv.data.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.StreamSource
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.SafeRegex
import java.net.URI
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Client for Sút Bóng TV (`https://sutbongtv.tv` + `https://biz.vnres.co/api/live/livingRoom`).
 * Loads all active Vietnamese BLV HLS streams (`pull.niues.live`) in a single lightweight JSON call.
 */
class SutBongClient(
    private val entryUrlProvider: () -> String,
    private val apiUrlProvider: () -> String = { DEFAULT_LIVING_API }
) {
    data class BlvRoom(
        val uid: String,
        val name: String
    )

    data class ParsedMatch(
        val path: String,
        val title: String,
        val league: String,
        val kickoffTime: String,
        val kickoffEpochSec: Long,
        val isLive: Boolean,
        val isHot: Boolean,
        val scoreText: String,
        val matchMinute: String,
        val homeLogo: String,
        val awayLogo: String,
        val blvs: List<BlvRoom>,
        val streams: List<StreamSource>
    ) {
        fun toMovieItem(): MovieItem {
            val badge = when {
                isLive -> "LIVE"
                isHot -> "HOT"
                else -> kickoffTime.ifBlank { "Bóng đá" }
            }
            val displayTitle = if (isLive && scoreText.isNotBlank()) "$title ($scoreText)" else title
            val blvText = blvs.map { it.name }.filter { it.isNotBlank() }.distinct().take(2).joinToString(", ")
            val timeOrMin = if (isLive && matchMinute.isNotBlank()) matchMinute else kickoffTime
            val meta = listOf(league, timeOrMin, blvText)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" • ")

            return MovieItem(
                source = SourceId.SPORT_TV,
                id = "$SB_ID_PREFIX$path",
                title = displayTitle,
                originTitle = meta,
                posterUrl = homeLogo.ifBlank { awayLogo },
                backdropUrl = awayLogo.ifBlank { homeLogo },
                quality = badge,
                episodeCurrent = timeOrMin,
                mediaType = MediaType.TV,
                description = "$title — $meta (Sút Bóng TV BLV Tiếng Việt)"
            )
        }
    }

    @Volatile
    private var cachedTimestampMs: Long = 0L
    @Volatile
    private var cachedMatches: List<ParsedMatch> = emptyList()

    private fun resolveOrigin(): String {
        val raw = entryUrlProvider().trim().ifBlank { DEFAULT_WEB_URL }
        return runCatching {
            val u = URI(raw)
            "${u.scheme ?: "https"}://${u.host}"
        }.getOrDefault(DEFAULT_WEB_URL).trimEnd('/')
    }

    private fun resolveApiUrl(): String {
        return apiUrlProvider().trim().ifBlank { DEFAULT_LIVING_API }
    }

    suspend fun fetchMatches(
        filter: String,
        bypassCache: Boolean = false
    ): List<MovieItem> {
        val all = loadAllMatches(bypassCache)
        val filtered = when (filter) {
            "live" -> all.filter { it.isLive }.ifEmpty { all }
            else -> all
        }
        return filtered.map { it.toMovieItem() }
    }

    suspend fun searchMatches(query: String): List<MovieItem> {
        val clean = query.trim().lowercase()
        if (clean.length < 2) return emptyList()
        return loadAllMatches(bypassCache = false)
            .filter {
                it.title.lowercase().contains(clean) ||
                    it.league.lowercase().contains(clean) ||
                    it.blvs.any { b -> b.name.lowercase().contains(clean) }
            }
            .map { it.toMovieItem() }
    }

    suspend fun resolveMatchStreams(itemId: String): List<StreamSource> {
        val path = itemId.removePrefix(SB_ID_PREFIX).trim()
        val all = loadAllMatches(bypassCache = true)
        val matched = all.firstOrNull { it.path == path }
        if (matched != null && matched.streams.isNotEmpty()) {
            return matched.streams
        }
        val origin = resolveOrigin()
        val referer = "$origin/"
        val rooms = runCatching { fetchLivingRooms(referer) }.getOrDefault(emptyMap())
        val watchHtml = runCatching {
            HttpClient.getString("$origin$path", mapOf("Referer" to referer))
        }.getOrNull().orEmpty()
        val blvs = parseBlvs(watchHtml, onlyPath = path).ifEmpty { matched?.blvs.orEmpty() }
        return buildStreamsFromRooms(blvs, rooms, referer)
    }

    private suspend fun loadAllMatches(bypassCache: Boolean): List<ParsedMatch> = coroutineScope {
        val now = System.currentTimeMillis()
        if (!bypassCache && cachedMatches.isNotEmpty() && now - cachedTimestampMs < CACHE_TTL_MS) {
            return@coroutineScope cachedMatches
        }

        val origin = resolveOrigin()
        val referer = "$origin/"
        val htmlDeferred = async {
            runCatching {
                HttpClient.getString(referer, mapOf("Accept" to "text/html"))
            }.getOrNull().orEmpty()
        }
        val roomsDeferred = async {
            runCatching { fetchLivingRooms(referer) }.getOrDefault(emptyMap())
        }

        val html = htmlDeferred.await()
        val rooms = roomsDeferred.await()
        if (html.isBlank()) return@coroutineScope cachedMatches

        val parsed = withContext(Dispatchers.Default) { parseHomepageMatches(html, rooms, origin) }
        if (parsed.isNotEmpty()) {
            cachedMatches = parsed
            cachedTimestampMs = now
        }
        parsed
    }

    private suspend fun fetchLivingRooms(referer: String): Map<String, String> {
        val raw = HttpClient.getString(
            resolveApiUrl(),
            mapOf("Referer" to referer, "Accept" to "application/json")
        )
        return parseLivingRoomsJson(raw)
    }

    internal fun parseLivingRoomsJson(raw: String): Map<String, String> {
        val root = runCatching { HttpClient.json.parseToJsonElement(raw) }.getOrNull() ?: return emptyMap()
        val arr = when (root) {
            is JsonArray -> root
            is JsonObject -> root["data"] as? JsonArray
            else -> null
        } ?: return emptyMap()

        val out = LinkedHashMap<String, String>(arr.size)
        arr.forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            val uid = (obj["id"] ?: obj["uid"] ?: obj["roomId"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val rawStream = obj["stream"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!DIGITS_ONLY.matches(uid) || rawStream.isBlank()) return@forEach
            val url = normalizeStreamUrl(rawStream)
            if ((url.startsWith("https://") || url.startsWith("http://")) && M3U8_SUFFIX.containsMatchIn(url)) {
                out.putIfAbsent(uid, url)
            }
        }
        return out
    }

    internal fun parseHomepageMatches(
        html: String,
        rooms: Map<String, String>,
        origin: String = DEFAULT_WEB_URL,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): List<ParsedMatch> {
        val referer = "${origin.trimEnd('/')}/"
        val starts = SafeRegex.findDivStartIndicesByClassToken(
            html = html,
            classToken = "match-item",
            requireWordBoundary = true
        )
        if (starts.isEmpty()) return emptyList()

        val seen = HashSet<String>()
        val out = ArrayList<ParsedMatch>(starts.size)

        for (i in starts.indices) {
            val start = starts[i]
            val end = if (i + 1 < starts.size) minOf(starts[i + 1], start + 24_000) else minOf(html.length, start + 24_000)
            val block = html.substring(start, end)
            val openEnd = block.indexOf('>')
            val openTag = if (openEnd > 0) block.substring(0, openEnd + 1) else block.take(800)

            val sportId = SPORT_ID_REGEX.find(openTag)?.groupValues?.getOrNull(1) ?: "1"
            if (sportId != "1") continue

            val hrefRaw = HREF_MATCH_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val path = runCatching { URI(referer).resolve(decodeEntities(hrefRaw)).path }.getOrNull().orEmpty()
            if (!path.startsWith("/truc-tiep/") || !seen.add(path)) continue

            val isLive = IS_LIVE_REGEX.containsMatchIn(openTag)
            val isHot = HOT_MATCH_REGEX.containsMatchIn(openTag)

            val homeTeam = decodeEntities(HOME_NAME_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty()).trim()
            val awayTeam = decodeEntities(AWAY_NAME_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty()).trim()
            if (homeTeam.isBlank() || awayTeam.isBlank()) continue

            val homeLogo = cleanLogoUrl(HOME_LOGO_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty())
            val awayLogo = cleanLogoUrl(AWAY_LOGO_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty())
            val league = decodeEntities(COMP_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty())
                .trim()
                .ifBlank { "Bóng đá" }
            val kickoffRaw = decodeEntities(TIME_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty()).trim()
            val (kickoffLabel, kickoffTs) = parseVnDayMonthToEpoch(kickoffRaw)

            var scoreText = ""
            var matchMinute = ""
            if (isLive) {
                val hs = HOME_SCORE_REGEX.find(block)?.groupValues?.getOrNull(1)
                val aws = AWAY_SCORE_REGEX.find(block)?.groupValues?.getOrNull(1)
                if (hs != null && aws != null) scoreText = "$hs-$aws"
                val statusText = decodeEntities(STATUS_TEXT_REGEX.find(openTag)?.groupValues?.getOrNull(1).orEmpty()).trim()
                val timeText = decodeEntities(LIVE_TIME_REGEX.find(block)?.groupValues?.getOrNull(1).orEmpty()).trim()
                matchMinute = listOf(statusText, timeText.takeIf { it != statusText }.orEmpty())
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .ifBlank { "Đang đấu" }
            }

            val blvs = parseBlvs(block)
            val eligible = isLive || isWithinWindow(kickoffTs, nowSec)
            val streams = if (eligible) buildStreamsFromRooms(blvs, rooms, referer) else emptyList()

            out += ParsedMatch(
                path = path,
                title = "$homeTeam vs $awayTeam",
                league = league,
                kickoffTime = kickoffLabel,
                kickoffEpochSec = kickoffTs,
                isLive = isLive,
                isHot = isHot,
                scoreText = scoreText,
                matchMinute = matchMinute,
                homeLogo = homeLogo,
                awayLogo = awayLogo,
                blvs = blvs,
                streams = streams
            )
        }

        return out.sortedWith(
            compareByDescending<ParsedMatch> { it.isLive }
                .thenByDescending { it.streams.isNotEmpty() }
                .thenByDescending { it.isHot }
        )
    }

    internal fun normalizeStreamUrl(raw: String): String {
        return raw.trim()
            .replace("\\/", "/")
            .replace(SCSTREAM_HOST_REGEX, "https://pull.niues.live/")
            .replace(FLV_EXT_REGEX, ".m3u8")
    }

    private fun parseBlvs(html: String, onlyPath: String? = null): List<BlvRoom> {
        val parts = html.split("blv-item-scl").drop(1)
        if (parts.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<BlvRoom>(parts.size)
        for (part in parts) {
            val seg = part.take(1500)
            val m = BLV_HREF_REGEX.find(seg) ?: continue
            val href = decodeEntities(m.groupValues[1])
            val uid = m.groupValues[2]
            if (onlyPath != null) {
                val p = runCatching { URI(DEFAULT_WEB_URL).resolve(href).path }.getOrNull()
                if (p != onlyPath) continue
            }
            if (!seen.add(uid)) continue
            val name = decodeEntities(
                SPAN_TEXT_REGEX.find(seg)?.groupValues?.getOrNull(1)
                    ?: ALT_ATTR_REGEX.find(seg)?.groupValues?.getOrNull(1)
                    ?: ""
            ).trim()
            out += BlvRoom(uid = uid, name = name)
        }
        return out
    }

    private fun buildStreamsFromRooms(
        blvs: List<BlvRoom>,
        rooms: Map<String, String>,
        referer: String
    ): List<StreamSource> {
        val headers = mapOf(
            "User-Agent" to HttpClient.DEFAULT_USER_AGENT,
            "Referer" to referer,
            "Origin" to referer.trimEnd('/')
        )
        val out = ArrayList<StreamSource>()
        blvs.forEachIndexed { idx, blv ->
            val url = rooms[blv.uid] ?: return@forEachIndexed
            val cleanName = blv.name.ifBlank { "BLV ${idx + 1}" }
            val label = if (cleanName.startsWith("BLV", true)) {
                "Sút Bóng • $cleanName (HLS)"
            } else {
                "Sút Bóng • BLV $cleanName (HLS)"
            }
            out += StreamSource(
                name = label,
                url = url,
                isHls = true,
                isWebViewFallback = false,
                headers = headers
            )
        }
        return out.distinctBy { it.url }
    }

    private fun isWithinWindow(kickoffTs: Long, nowSec: Long): Boolean {
        if (kickoffTs <= 0L) return false
        return kickoffTs >= nowSec - WINDOW_AFTER_SEC && kickoffTs <= nowSec + WINDOW_BEFORE_SEC
    }

    private fun parseVnDayMonthToEpoch(raw: String): Pair<String, Long> {
        val m = DAY_MONTH_REGEX.find(raw) ?: return raw to 0L
        val hh = m.groupValues[1].toIntOrNull() ?: return raw to 0L
        val mm = m.groupValues[2].toIntOrNull() ?: return raw to 0L
        val dd = m.groupValues[3].toIntOrNull() ?: return raw to 0L
        val mo = m.groupValues[4].toIntOrNull() ?: return raw to 0L
        val label = String.format(Locale.US, "%02d:%02d • %02d/%02d", hh, mm, dd, mo)
        if (hh > 23 || mm > 59 || dd !in 1..31 || mo !in 1..12) return label to 0L

        val vnCal = Calendar.getInstance(TimeZone.getTimeZone("GMT+07:00"))
        var year = vnCal.get(Calendar.YEAR)
        val curMonth = vnCal.get(Calendar.MONTH) + 1
        if (curMonth == 12 && mo == 1) year += 1
        else if (curMonth == 1 && mo == 12) year -= 1

        val target = Calendar.getInstance(TimeZone.getTimeZone("GMT+07:00")).apply {
            clear()
            set(year, mo - 1, dd, hh, mm, 0)
        }
        return label to (target.timeInMillis / 1000L)
    }

    private fun cleanLogoUrl(raw: String): String {
        val clean = decodeEntities(raw).trim()
        return if (clean.startsWith("http://") || clean.startsWith("https://")) clean else ""
    }

    private fun decodeEntities(raw: String): String {
        return HttpClient.stripHtml(raw)
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&apos;", "'")
            .trim()
    }

    companion object {
        const val SB_ID_PREFIX = "sb::"
        const val DEFAULT_WEB_URL = "https://sutbongtv.tv"
        const val DEFAULT_LIVING_API = "https://biz.vnres.co/api/live/livingRoom"
        private const val CACHE_TTL_MS = 30_000L
        private const val WINDOW_BEFORE_SEC = 10L * 60L
        private const val WINDOW_AFTER_SEC = 3L * 3600L + 1800L

        private val DIGITS_ONLY = Regex("^\\d+$")
        private val M3U8_SUFFIX = Regex("\\.m3u8(\\?|#|$)", RegexOption.IGNORE_CASE)
        private val SCSTREAM_HOST_REGEX = Regex("^https://pull\\d+\\.scstream\\.net/", RegexOption.IGNORE_CASE)
        private val FLV_EXT_REGEX = Regex("\\.flv(?=[?#]|$)", RegexOption.IGNORE_CASE)
        private val SPORT_ID_REGEX = Regex("""\bsport-id="(\d+)"""")
        private val HREF_MATCH_REGEX = Regex("""href="((?:https?://[^"]+)?/truc-tiep/[^"]+)"""")
        private val IS_LIVE_REGEX = Regex("""\bis-live="1"""")
        private val HOT_MATCH_REGEX = Regex("""\bhot-match\b""")
        private val HOME_NAME_REGEX = Regex("""name-home[\s\S]*?<span[^>]*>([\s\S]*?)</span>""")
        private val AWAY_NAME_REGEX = Regex("""name-away[\s\S]*?<span[^>]*>([\s\S]*?)</span>""")
        private val HOME_LOGO_REGEX = Regex("""logo-home[\s\S]*?<img[^>]*?\ssrc="([^"]+)"""")
        private val AWAY_LOGO_REGEX = Regex("""logo-away[\s\S]*?<img[^>]*?\ssrc="([^"]+)"""")
        private val COMP_REGEX = Regex("""match-item__comp[^>]*>([\s\S]*?)</div>""")
        private val TIME_REGEX = Regex("""match-item__time[^>]*>[\s\S]*?<span[^>]*>([\s\S]*?)</span>""")
        private val HOME_SCORE_REGEX = Regex("""class="home-score[^"]*"[^>]*>\s*(\d+)\s*<""")
        private val AWAY_SCORE_REGEX = Regex("""class="away-score[^"]*"[^>]*>\s*(\d+)\s*<""")
        private val STATUS_TEXT_REGEX = Regex("""\bdata-status-text="([^"]*)"""")
        private val LIVE_TIME_REGEX = Regex("""class="time-text"[^>]*>([\s\S]*?)</span>""")
        private val BLV_HREF_REGEX = Regex("""href="([^"]*[?&]blv=(\d+)[^"]*)"""")
        private val SPAN_TEXT_REGEX = Regex("""<span[^>]*>([\s\S]*?)</span>""")
        private val ALT_ATTR_REGEX = Regex("""\balt="([^"]*)"""")
        private val DAY_MONTH_REGEX = Regex("""(\d{1,2}):(\d{2})\s+(\d{1,2})/(\d{1,2})""")

        fun isSutBongId(id: String): Boolean = id.startsWith(SB_ID_PREFIX)
    }
}
