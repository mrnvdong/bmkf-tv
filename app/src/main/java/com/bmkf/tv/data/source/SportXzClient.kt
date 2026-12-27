package com.bmkf.tv.data.source

import com.bmkf.tv.data.model.ClearKeySpec
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.StreamSource
import com.bmkf.tv.data.network.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Live Sports & 24/7 International HD Channel Bouquet client for SportXZ (`https://sportxz.fun/`).
 *
 * Combines 3 unencrypted JSON endpoints:
 * 1. `/api/events` (fallback `sportxz.bond` + GitHub mirror) — Live & upcoming Football + major UFC/Boxing/F1 matches
 *    with 1080p60 MPEG-DASH ClearKey (`.mpd`) and Direct HLS (`.m3u8`) streams.
 * 2. `/api/sky-sports` — Live UK/Premier League scores and official club badges.
 * 3. `/api/channels` — 15 24/7 International Sports Channel Bouquets (43 HD channels: TNT Sports, beIN Sports,
 *    La Liga TV, Premier Sports, FOX Sports, Setanta, TSN, ESPN, NBC, CBS, StarzPlay, etc.).
 *
 * Strictly zero `Regex.findAll()` for Android 9 TV (`VINATV 4K`) safety.
 */
class SportXzClient(
    private val entryUrlProvider: () -> String
) {
    data class ParsedEntry(
        val key: String,
        val title: String,
        val league: String,
        val category: String,
        val isFootball: Boolean,
        val isBouquet: Boolean,
        val isLive: Boolean,
        val isHot: Boolean,
        val kickoffVn: String,
        val startEpochMs: Long,
        val scoreText: String,
        val serverPreview: List<String>,
        val homeLogoUrl: String,
        val awayLogoUrl: String,
        val streams: List<StreamSource>
    ) {
        fun toMovieItem(): MovieItem {
            val badge = when {
                isBouquet -> "24/7 HD"
                isLive -> "LIVE"
                isHot && kickoffVn.isNotBlank() -> kickoffVn
                isHot -> "HOT"
                else -> kickoffVn.ifBlank { category.ifBlank { "SportXZ" } }
            }
            val displayTitle = when {
                !isBouquet && isLive && scoreText.isNotBlank() -> "$title ($scoreText)"
                else -> title
            }
            val previewText = serverPreview.take(3).joinToString(" · ")
            val timeOrLive = when {
                isBouquet -> "24/7 Quốc tế HD"
                isLive -> "LIVE HD"
                else -> kickoffVn
            }
            val meta = listOf(league, timeOrLive, previewText)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" • ")

            return MovieItem(
                source = SourceId.SPORT_TV,
                id = "$SX_ID_PREFIX$key",
                title = displayTitle,
                originTitle = meta,
                posterUrl = homeLogoUrl,
                backdropUrl = awayLogoUrl.ifBlank { homeLogoUrl },
                quality = badge,
                episodeCurrent = if (isBouquet) "LIVE 24/7" else kickoffVn.ifBlank { if (isLive) "LIVE" else "" },
                mediaType = MediaType.TV,
                description = "$displayTitle — $meta (SportXZ Quốc tế HD)"
            )
        }
    }

    internal data class SkyScoreInfo(
        val homeScore: Int?,
        val awayScore: Int?,
        val isLive: Boolean,
        val homeBadge: String,
        val awayBadge: String
    )

    @Volatile
    private var cachedTimestampMs: Long = 0L

    @Volatile
    private var cachedEntries: List<ParsedEntry> = emptyList()

    private fun primaryOrigin(): String {
        return entryUrlProvider().trim().ifBlank { DEFAULT_ORIGIN }.trimEnd('/')
    }

    private fun candidateOrigins(): List<String> {
        val p = primaryOrigin()
        return listOf(p, DEFAULT_ORIGIN, BACKUP_ORIGIN)
            .map { it.trim().trimEnd('/') }
            .filter { it.startsWith("https://") || it.startsWith("http://") }
            .distinct()
    }

    suspend fun fetchMatches(
        filter: String,
        bypassCache: Boolean = false
    ): List<MovieItem> {
        val all = loadAllEntries(bypassCache)
        val filtered = when (filter.lowercase(Locale.US)) {
            "football" -> all.filter { !it.isBouquet && it.isFootball }
            "live" -> {
                val liveMatches = all.filter { !it.isBouquet && it.isLive }
                liveMatches.ifEmpty { all.filter { !it.isBouquet && it.isFootball } }
            }
            "channels" -> all.filter { it.isBouquet }
            else -> all
        }
        return filtered.map { it.toMovieItem() }
    }

    suspend fun searchMatches(query: String): List<MovieItem> {
        val clean = query.trim().lowercase(Locale.US)
        if (clean.length < 2) return emptyList()
        val all = loadAllEntries(bypassCache = false)
        return all.filter { entry ->
            entry.title.lowercase(Locale.US).contains(clean) ||
                entry.league.lowercase(Locale.US).contains(clean) ||
                entry.serverPreview.any { s -> s.lowercase(Locale.US).contains(clean) }
        }.map { it.toMovieItem() }
    }

    suspend fun resolveMatchStreams(storedId: String): List<StreamSource> {
        val key = storedId.removePrefix(SX_ID_PREFIX).trim()
        if (key.isEmpty()) return emptyList()
        val list = loadAllEntries(bypassCache = cachedEntries.none { it.key == key })
        return list.firstOrNull { it.key == key }?.streams.orEmpty()
    }

    private suspend fun fetchFirstValidJson(urls: List<String>, refererOrigin: String): Pair<String, String>? {
        val headers = mapOf(
            "Accept" to "application/json",
            "Referer" to "$refererOrigin/",
            "Origin" to refererOrigin
        )
        for (u in urls) {
            val body = runCatching { HttpClient.getString(u, headers = headers) }.getOrNull()
            if (!body.isNullOrBlank()) {
                val trimmed = body.trimStart()
                if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                    val resolvedOrigin = if (u.contains("githubusercontent.com")) {
                        refererOrigin
                    } else {
                        u.substringBefore("/api/").trimEnd('/').ifBlank { refererOrigin }
                    }
                    return body to resolvedOrigin
                }
            }
        }
        return null
    }

    private suspend fun loadAllEntries(bypassCache: Boolean): List<ParsedEntry> = coroutineScope {
        val now = System.currentTimeMillis()
        if (!bypassCache && cachedEntries.isNotEmpty() && now - cachedTimestampMs < CACHE_TTL_MS) {
            return@coroutineScope cachedEntries
        }

        val origins = candidateOrigins()
        val refOrigin = origins.firstOrNull() ?: DEFAULT_ORIGIN
        val eventUrls = origins.map { "$it/api/events" } + GITHUB_EVENTS_FALLBACK
        val channelUrls = origins.map { "$it/api/channels" }
        val skyUrls = origins.map { "$it/api/sky-sports" }

        val eventsDeferred = async { fetchFirstValidJson(eventUrls, refOrigin) }
        val channelsDeferred = async { fetchFirstValidJson(channelUrls, refOrigin) }
        val skyDeferred = async { fetchFirstValidJson(skyUrls, refOrigin) }

        val eventsPair = eventsDeferred.await()
        val channelsPair = channelsDeferred.await()
        val skyPair = skyDeferred.await()

        val activeOrigin = eventsPair?.second ?: channelsPair?.second ?: refOrigin

        val parsed = withContext(Dispatchers.Default) {
            val skyMap = skyPair?.first?.let { parseSkySportsScores(it, activeOrigin) }.orEmpty()
            val matchEntries = eventsPair?.first?.let {
                parseEventsJson(it, activeOrigin, skyMap, now)
            }.orEmpty()
            val bouquetEntries = channelsPair?.first?.let {
                parseChannelsJson(it, activeOrigin)
            }.orEmpty()
            matchEntries + bouquetEntries
        }

        if (parsed.isNotEmpty()) {
            cachedEntries = parsed
            cachedTimestampMs = System.currentTimeMillis()
        }
        parsed
    }

    companion object {
        const val SX_ID_PREFIX = "sx::"
        const val DEFAULT_ORIGIN = "https://sportxz.fun"
        const val BACKUP_ORIGIN = "https://sportxz.bond"
        private const val GITHUB_EVENTS_FALLBACK =
            "https://raw.githubusercontent.com/Roshavarma/cfy/main/api/events.json"
        private const val CACHE_TTL_MS = 35_000L

        fun isSportXzId(id: String): Boolean = id.startsWith(SX_ID_PREFIX)

        internal fun normalizeLogoUrl(raw: String?, baseOrigin: String): String {
            val trimmed = raw?.trim().orEmpty()
            if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) return ""
            if (trimmed.contains("e0.365dm.com/football/badges/", ignoreCase = true)) {
                val idPart = trimmed.substringAfterLast('/')
                    .substringBefore('?')
                    .removeSuffix(".png")
                if (idPart.isNotEmpty() && idPart.all(Char::isDigit)) {
                    return "${baseOrigin.trimEnd('/')}/api/badge?id=$idPart"
                }
            }
            return trimmed
        }

        internal fun parseSlashUtcTime(raw: String?): Pair<String, Long> {
            val clean = raw?.trim().orEmpty()
            if (clean.isEmpty()) return "" to 0L
            val parsedDate: Date = runCatching {
                SimpleDateFormat("yyyy/MM/dd HH:mm:ss Z", Locale.US).parse(clean)
            }.getOrNull() ?: return "" to 0L
            val vnFmt = SimpleDateFormat("HH:mm dd/MM", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
            }
            return vnFmt.format(parsedDate) to parsedDate.time
        }

        internal fun parsePipeStreamLink(
            rawLink: String?,
            defaultOrigin: String
        ): Pair<String, Map<String, String>>? {
            val raw = rawLink?.trim().orEmpty()
            if (raw.isEmpty()) return null
            val pipeIdx = raw.indexOf('|')
            val url = (if (pipeIdx >= 0) raw.substring(0, pipeIdx) else raw).trim()
            if (!url.startsWith("https://") && !url.startsWith("http://")) return null

            val headers = LinkedHashMap<String, String>()
            headers["User-Agent"] = HttpClient.DEFAULT_USER_AGENT
            var hasReferer = false

            if (pipeIdx >= 0 && pipeIdx + 1 < raw.length) {
                val headerStr = raw.substring(pipeIdx + 1).trim()
                for (part in headerStr.split('&')) {
                    val eqIdx = part.indexOf('=')
                    if (eqIdx <= 0) continue
                    val k = part.substring(0, eqIdx).trim().lowercase(Locale.US)
                    val rawVal = part.substring(eqIdx + 1).trim()
                    val v = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal).trim()
                    if (v.isEmpty()) continue
                    when (k) {
                        "user-agent", "useragent", "ua" -> headers["User-Agent"] = v
                        "referer", "referrer" -> {
                            headers["Referer"] = v
                            hasReferer = true
                        }
                        "origin" -> headers["Origin"] = v
                    }
                }
            }
            if (!hasReferer) {
                headers["Referer"] = "${defaultOrigin.trimEnd('/')}/"
            }
            return url to headers
        }

        internal fun parseClearKeyHexPair(rawApi: String?): ClearKeySpec? {
            val clean = rawApi?.trim().orEmpty()
            val colonIdx = clean.indexOf(':')
            if (colonIdx <= 0 || colonIdx + 1 >= clean.length) return null
            val kid = clean.substring(0, colonIdx).trim().lowercase(Locale.US)
            val key = clean.substring(colonIdx + 1).trim().lowercase(Locale.US)
            val isValidHex = { s: String ->
                s.length == 32 && s.all { it in '0'..'9' || it in 'a'..'f' }
            }
            if (!isValidHex(kid) || !isValidHex(key)) return null
            return ClearKeySpec(keyIdHex = kid, keyHex = key)
        }

        private fun slugify(raw: String): String {
            val sb = StringBuilder(raw.length)
            var prevDash = false
            for (ch in raw.lowercase(Locale.US)) {
                if (ch in 'a'..'z' || ch in '0'..'9') {
                    sb.append(ch)
                    prevDash = false
                } else if (!prevDash && sb.isNotEmpty()) {
                    sb.append('-')
                    prevDash = true
                }
            }
            return sb.toString().trim('-')
        }

        private fun normalizeTeamKey(raw: String): String {
            return SportMatchMerger.normalizeTeamToken(raw)
        }

        private fun unwrapEventsArray(root: JsonElement): JsonArray? {
            return when (root) {
                is JsonArray -> root
                is JsonObject -> {
                    when (val ev = root["events"]) {
                        is JsonArray -> ev
                        is JsonObject -> ev["events"] as? JsonArray
                        else -> null
                    }
                }
                else -> null
            }
        }

        private fun parseSkySportsScores(rawJson: String, baseOrigin: String): Map<String, SkyScoreInfo> {
            val arr = runCatching { HttpClient.json.parseToJsonElement(rawJson) as? JsonArray }.getOrNull()
                ?: return emptyMap()
            val out = HashMap<String, SkyScoreInfo>()
            for (el in arr) {
                val obj = el as? JsonObject ?: continue
                val match = (obj["match"] as? JsonObject) ?: obj
                val teams = match["teams"] as? JsonObject ?: continue
                val home = teams["home"] as? JsonObject ?: continue
                val away = teams["away"] as? JsonObject ?: continue
                val hNameObj = home["name"] as? JsonObject
                val aNameObj = away["name"] as? JsonObject
                val hName = hNameObj?.get("full")?.jsonPrimitive?.contentOrNull
                    ?: hNameObj?.get("short")?.jsonPrimitive?.contentOrNull.orEmpty()
                val aName = aNameObj?.get("full")?.jsonPrimitive?.contentOrNull
                    ?: aNameObj?.get("short")?.jsonPrimitive?.contentOrNull.orEmpty()
                val hk = normalizeTeamKey(hName)
                val ak = normalizeTeamKey(aName)
                if (hk.isEmpty() || ak.isEmpty()) continue

                val hScore = (home["score"] as? JsonObject)?.get("current")?.jsonPrimitive?.intOrNull
                val aScore = (away["score"] as? JsonObject)?.get("current")?.jsonPrimitive?.intOrNull
                val inPlay = match["isInPlay"]?.jsonPrimitive?.booleanOrNull == true
                val hBadge = normalizeLogoUrl(home["badge"]?.jsonPrimitive?.contentOrNull, baseOrigin)
                val aBadge = normalizeLogoUrl(away["badge"]?.jsonPrimitive?.contentOrNull, baseOrigin)
                out["$hk|$ak"] = SkyScoreInfo(hScore, aScore, inPlay, hBadge, aBadge)
            }
            return out
        }

        private data class RankedStream(val rank: Int, val source: StreamSource)

        private fun buildStreamSource(
            rawTitle: String?,
            rawLink: String?,
            rawApi: String?,
            rawType: Int?,
            fallbackName: String,
            baseOrigin: String
        ): RankedStream? {
            val (url, headers) = parsePipeStreamLink(rawLink, baseOrigin) ?: return null
            val isDash = rawType == 7 || url.contains(".mpd", ignoreCase = true)
            val isDirectM3u8 = !isDash && url.contains(".m3u8", ignoreCase = true)
            val isDynamicHls = !isDash && !isDirectM3u8 && (
                rawType == 0 ||
                    url.contains("/playlist/", ignoreCase = true) ||
                    url.contains("/load-playlist", ignoreCase = true)
                )
            if (!isDash && !isDirectM3u8 && !isDynamicHls) return null

            val clearKey = parseClearKeyHexPair(rawApi)
            val cleanTitle = rawTitle?.trim()
                ?.removeSuffix("- AQ")
                ?.trim()
                .orEmpty()
                .ifBlank { fallbackName }
            val tag = if (isDash) "DASH HD" else "HLS"
            val label = if (cleanTitle.contains("DASH", true) || cleanTitle.contains("HLS", true)) {
                "SportXZ · $cleanTitle"
            } else {
                "SportXZ · $cleanTitle ($tag)"
            }

            // Rank 24/7 direct HLS and official CloudFront DASH ahead of kickoff-activated /load-playlist URLs
            val rank = when {
                isDirectM3u8 && url.startsWith("https://") -> 0
                isDash && (clearKey != null || !url.contains("cenc", ignoreCase = true)) -> 1
                isDirectM3u8 -> 2
                isDash -> 3
                else -> 4
            }

            return RankedStream(
                rank = rank,
                source = StreamSource(
                    name = label,
                    url = url,
                    isHls = !isDash,
                    isDash = isDash,
                    headers = headers,
                    clearKey = clearKey,
                    qualityLabel = if (isDash) "1080p DASH" else "HD HLS"
                )
            )
        }

        internal fun parseEventsJson(
            rawJson: String,
            baseOrigin: String = DEFAULT_ORIGIN,
            skyScores: Map<String, SkyScoreInfo> = emptyMap(),
            nowMs: Long = System.currentTimeMillis()
        ): List<ParsedEntry> {
            val root = runCatching { HttpClient.json.parseToJsonElement(rawJson) }.getOrNull()
                ?: return emptyList()
            val events = unwrapEventsArray(root) ?: return emptyList()
            val results = ArrayList<ParsedEntry>(events.size)

            for (el in events) {
                val obj = el as? JsonObject ?: continue
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (id.isEmpty()) continue
                val info = (obj["eventInfo"] as? JsonObject) ?: JsonObject(emptyMap())

                val cat = (obj["cat"]?.jsonPrimitive?.contentOrNull
                    ?: info["eventCat"]?.jsonPrimitive?.contentOrNull
                    ?: "").trim()
                val catLower = cat.lowercase(Locale.US)
                val isFootball = (catLower.contains("football") && !catLower.contains("american")) ||
                    catLower.contains("soccer")

                val statusLower = info["Status"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.US).orEmpty()
                val (kickoffVn, startMs) = parseSlashUtcTime(info["startTime"]?.jsonPrimitive?.contentOrNull)
                val (_, endMs) = parseSlashUtcTime(info["endTime"]?.jsonPrimitive?.contentOrNull)

                val inWindow = startMs > 0L &&
                    nowMs >= startMs - 5 * 60_000L &&
                    (if (endMs > 0L) nowMs <= endMs + 20 * 60_000L else nowMs <= startMs + 3 * 3600_000L)
                val isLive = statusLower == "live" || inWindow
                val isHot = info["isHot"]?.jsonPrimitive?.contentOrNull?.trim() == "1"

                if (!isFootball && !isLive && !isHot) continue
                if (endMs > 0L && nowMs > endMs + 45 * 60_000L && statusLower != "live") continue

                var teamA = info["teamA"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                var teamB = info["teamB"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val rawTitle = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if ((teamA.isEmpty() || teamB.isEmpty()) && rawTitle.contains(" vs ", ignoreCase = true)) {
                    val idx = rawTitle.lowercase(Locale.US).indexOf(" vs ")
                    if (idx > 0) {
                        if (teamA.isEmpty()) teamA = rawTitle.substring(0, idx).trim()
                        if (teamB.isEmpty()) teamB = rawTitle.substring(idx + 4).trim()
                    }
                }
                val matchTitle = when {
                    teamA.isNotEmpty() && teamB.isNotEmpty() -> "$teamA vs $teamB"
                    rawTitle.isNotEmpty() -> rawTitle
                    else -> continue
                }

                val channelsArr = obj["channels_data"] as? JsonArray
                val ranked = ArrayList<RankedStream>()
                val previewNames = ArrayList<String>(3)
                channelsArr?.forEachIndexed { idx, chEl ->
                    val ch = chEl as? JsonObject ?: return@forEachIndexed
                    val rawChTitle = ch["title"]?.jsonPrimitive?.contentOrNull
                    val built = buildStreamSource(
                        rawTitle = rawChTitle,
                        rawLink = ch["link"]?.jsonPrimitive?.contentOrNull,
                        rawApi = ch["api"]?.jsonPrimitive?.contentOrNull,
                        rawType = ch["type"]?.jsonPrimitive?.intOrNull,
                        fallbackName = "Server #${idx + 1}",
                        baseOrigin = baseOrigin
                    )
                    if (built != null) {
                        ranked += built
                        val shortSrv = rawChTitle?.trim()?.removeSuffix("- AQ")?.trim().orEmpty()
                        if (shortSrv.isNotEmpty() && previewNames.size < 3 && shortSrv !in previewNames) {
                            previewNames += shortSrv
                        }
                    }
                }
                val streams = ranked
                    .sortedBy { it.rank }
                    .map { it.source }
                    .distinctBy { it.url }

                val skyKey = "${normalizeTeamKey(teamA)}|${normalizeTeamKey(teamB)}"
                val sky = skyScores[skyKey]
                val scoreText = if ((isLive || sky?.isLive == true) && sky?.homeScore != null && sky.awayScore != null) {
                    "${sky.homeScore}-${sky.awayScore}"
                } else ""

                val homeLogo = normalizeLogoUrl(info["teamAFlag"]?.jsonPrimitive?.contentOrNull, baseOrigin)
                    .ifBlank { sky?.homeBadge.orEmpty() }
                    .ifBlank { normalizeLogoUrl(obj["image"]?.jsonPrimitive?.contentOrNull, baseOrigin) }
                val awayLogo = normalizeLogoUrl(info["teamBFlag"]?.jsonPrimitive?.contentOrNull, baseOrigin)
                    .ifBlank { sky?.awayBadge.orEmpty() }

                val eventName = info["eventName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val league = when {
                    !isFootball && cat.isNotEmpty() && eventName.isNotEmpty() && !eventName.contains(cat, true) ->
                        "$cat · $eventName"
                    eventName.isNotEmpty() -> eventName
                    cat.isNotEmpty() -> cat
                    else -> "SportXZ HD"
                }

                results += ParsedEntry(
                    key = "event:$id",
                    title = matchTitle,
                    league = league,
                    category = cat,
                    isFootball = isFootball,
                    isBouquet = false,
                    isLive = isLive || sky?.isLive == true,
                    isHot = isHot,
                    kickoffVn = kickoffVn,
                    startEpochMs = startMs,
                    scoreText = scoreText,
                    serverPreview = previewNames,
                    homeLogoUrl = homeLogo,
                    awayLogoUrl = awayLogo,
                    streams = streams
                )
            }

            return results.sortedWith(
                compareByDescending<ParsedEntry> { it.isLive }
                    .thenByDescending { it.isHot }
                    .thenBy { if (it.startEpochMs > 0L) it.startEpochMs else Long.MAX_VALUE }
            )
        }

        internal fun parseChannelsJson(
            rawJson: String,
            baseOrigin: String = DEFAULT_ORIGIN
        ): List<ParsedEntry> {
            val arr = runCatching { HttpClient.json.parseToJsonElement(rawJson) as? JsonArray }.getOrNull()
                ?: return emptyList()
            val results = ArrayList<ParsedEntry>(arr.size)

            for (el in arr) {
                val group = el as? JsonObject ?: continue
                val groupName = group["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val slug = slugify(groupName)
                if (groupName.isEmpty() || slug.isEmpty()) continue
                val logo = normalizeLogoUrl(group["logo"]?.jsonPrimitive?.contentOrNull, baseOrigin)
                val channels = group["channels"] as? JsonArray ?: continue

                val ranked = ArrayList<RankedStream>(channels.size)
                val names = ArrayList<String>(4)
                channels.forEachIndexed { idx, cEl ->
                    val wrapper = cEl as? JsonObject ?: return@forEachIndexed
                    val data = (wrapper["data"] as? JsonObject) ?: wrapper
                    val chName = data["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        .ifBlank { "$groupName ${idx + 1}" }
                    val url = data["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val k1 = data["k1"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val k2 = data["k2"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val ckStr = if (k1.isNotEmpty() && k2.isNotEmpty()) "$k1:$k2" else null
                    val typeGuess = if (url.contains(".mpd", ignoreCase = true)) 7 else 0
                    val built = buildStreamSource(
                        rawTitle = chName,
                        rawLink = url,
                        rawApi = ckStr,
                        rawType = typeGuess,
                        fallbackName = chName,
                        baseOrigin = baseOrigin
                    )
                    if (built != null) {
                        ranked += built
                        if (names.size < 4) names += chName
                    }
                }
                val streams = ranked.sortedBy { it.rank }.map { it.source }.distinctBy { it.url }
                if (streams.isEmpty()) continue

                results += ParsedEntry(
                    key = "bouquet:$slug",
                    title = "$groupName (${streams.size} kênh HD)",
                    league = "Thể thao Quốc tế 24/7",
                    category = "24/7 Sports",
                    isFootball = true,
                    isBouquet = true,
                    isLive = true,
                    isHot = groupName.contains("TNT", true) ||
                        groupName.contains("BEIN", true) ||
                        groupName.contains("La Liga", true) ||
                        groupName.contains("Premier", true) ||
                        groupName.contains("FOX", true) ||
                        groupName.contains("ESPN", true),
                    kickoffVn = "LIVE 24/7",
                    startEpochMs = 0L,
                    scoreText = "",
                    serverPreview = names,
                    homeLogoUrl = logo,
                    awayLogoUrl = logo,
                    streams = streams
                )
            }
            return results
        }
    }
}
