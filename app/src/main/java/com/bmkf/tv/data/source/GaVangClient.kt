package com.bmkf.tv.data.source

import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.StreamSource
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.SafeRegex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Client for Gà Vàng TV (`https://gavang69.com/` -> auto-follows 301/302 redirects to active mirror).
 * Extracts live & upcoming Vietnamese-commentary football + basketball (NBA) matches and resolves
 * direct ad-free Tencent/Alibaba CDN HLS (`.m3u8`) and HTTP-FLV (`.flv`) streams for ExoPlayer.
 */
class GaVangClient(
    private val entryUrlProvider: () -> String
) {
    data class ParsedMatch(
        val path: String,
        val title: String,
        val league: String,
        val kickoffTime: String,
        val statusText: String,
        val sport: String,
        val isLive: Boolean,
        val isFeatured: Boolean,
        val isHot: Boolean,
        val streamerCount: Int,
        val logoUrl: String,
        val awayLogoUrl: String = ""
    ) {
        fun toMovieItem(): MovieItem {
            val badge = when {
                isLive -> "LIVE"
                isFeatured || isHot -> "HOT"
                else -> kickoffTime.ifBlank { sportLabel(sport) }
            }
            val blvLabel = if (streamerCount > 0) "$streamerCount BLV" else ""
            val timeOrStatus = if (isLive && statusText.isNotBlank()) statusText else kickoffTime
            val meta = listOf(league, timeOrStatus, blvLabel)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" • ")

            return MovieItem(
                source = SourceId.SPORT_TV,
                id = "$GV_ID_PREFIX$path",
                title = title,
                originTitle = meta,
                posterUrl = logoUrl,
                backdropUrl = awayLogoUrl.ifBlank { logoUrl },
                quality = badge,
                episodeCurrent = timeOrStatus,
                mediaType = MediaType.TV,
                description = "$title — $meta (Gà Vàng TV BLV Tiếng Việt)"
            )
        }
    }

    @Volatile
    private var lastResolvedOrigin: String? = null

    @Volatile
    private var cachedTimestampMs: Long = 0L
    @Volatile
    private var cachedMatches: List<ParsedMatch> = emptyList()

    suspend fun fetchMatches(
        filter: String,
        bypassCache: Boolean = false
    ): List<MovieItem> {
        val all = loadAllMatches(bypassCache)
        val filtered = when (filter) {
            "live" -> all.filter { it.isLive }.ifEmpty { all.filter { it.sport == "football" }.take(30) }
            "football" -> all.filter { it.sport == "football" }
            "basketball" -> all.filter { it.sport == "basketball" }
            else -> all
        }
        return filtered.map { it.toMovieItem() }
    }

    suspend fun searchMatches(query: String): List<MovieItem> {
        val clean = query.trim().lowercase()
        if (clean.length < 2) return emptyList()
        val all = loadAllMatches(bypassCache = false)
        return all.filter {
            it.title.lowercase().contains(clean) || it.league.lowercase().contains(clean)
        }.map { it.toMovieItem() }
    }

    suspend fun resolveMatchStreams(storedId: String): List<StreamSource> {
        val matchPath = storedId.removePrefix(GV_ID_PREFIX)
        val origin = lastResolvedOrigin ?: resolveActiveOrigin()
        val watchUrl = if (matchPath.startsWith("http://") || matchPath.startsWith("https://")) {
            matchPath
        } else {
            "${origin.trimEnd('/')}/${matchPath.trimStart('/')}"
        }

        val (finalWatchUrl, watchHtml) = fetchWithFinalUrl(watchUrl)
        val activeOrigin = extractOrigin(finalWatchUrl) ?: origin
        lastResolvedOrigin = activeOrigin

        // Gà Vàng v2 Runtime Streams API (`window.baRuntimeStreams` -> `/v2/match-streams`)
        val runtimeCfg = withContext(Dispatchers.Default) { extractRuntimeConfigJson(watchHtml) }
        if (!runtimeCfg.isNullOrBlank()) {
            val runtimeStreams = runCatching {
                fetchAndExpandRuntimeStreams(runtimeCfg, activeOrigin)
            }.getOrDefault(emptyList())
            if (runtimeStreams.isNotEmpty()) return runtimeStreams
        }

        return withContext(Dispatchers.Default) { parseWatchPageStreams(watchHtml, activeOrigin) }
    }

    private suspend fun fetchAndExpandRuntimeStreams(
        cfgRawJson: String,
        activeOrigin: String
    ): List<StreamSource> {
        val cfg = HttpClient.json.parseToJsonElement(cfgRawJson).jsonObject
        val apiBase = cfg["api"]?.jsonPrimitive?.contentOrNull?.trim()?.trimEnd('/').orEmpty()
        val matchUuid = cfg["match"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (apiBase.isBlank() || matchUuid.isBlank()) return emptyList()

        val sport = cfg["sport"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "football" }
        val brand = cfg["b"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifBlank { runCatching { URI(activeOrigin).host.orEmpty() }.getOrDefault("gavango.com") }

        val apiUrl = "$apiBase/v2/match-streams?match=${URLEncoder.encode(matchUuid, "UTF-8")}" +
            "&sport=${URLEncoder.encode(sport, "UTF-8")}&b=${URLEncoder.encode(brand, "UTF-8")}"
        val apiHeaders = mapOf(
            "User-Agent" to HttpClient.DEFAULT_USER_AGENT,
            "Referer" to "${activeOrigin.trimEnd('/')}/",
            "Origin" to activeOrigin.trimEnd('/')
        )
        val apiJson = HttpClient.getString(apiUrl, headers = apiHeaders)
        return expandRuntimeStreams(cfgRawJson, apiJson, activeOrigin)
    }

    internal fun extractRuntimeConfigJson(watchHtml: String): String? {
        return SafeRegex.findFirstGroup(RUNTIME_CFG_REGEX, watchHtml, 1)?.trim()
    }

    internal fun expandRuntimeStreams(
        cfgRawJson: String,
        apiRawJson: String,
        activeOrigin: String
    ): List<StreamSource> {
        val cfg = runCatching { HttpClient.json.parseToJsonElement(cfgRawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val apiRoot = runCatching { HttpClient.json.parseToJsonElement(apiRawJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val sources = apiRoot["sources"] as? JsonArray ?: return emptyList()
        if (sources.isEmpty()) return emptyList()

        data class RuntimeHost(
            val provider: String,
            val host: String,
            val path: String,
            val renditionSuffix: String,
            val weight: Int
        )

        val hosts = (cfg["hosts"] as? JsonArray)?.mapNotNull { elem ->
            val hObj = elem as? JsonObject ?: return@mapNotNull null
            val host = hObj["host"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (host.isBlank()) return@mapNotNull null
            RuntimeHost(
                provider = hObj["provider"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                host = host,
                path = hObj["path"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "/live" },
                renditionSuffix = hObj["renditionSuffix"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                weight = hObj["weight"]?.jsonPrimitive?.intOrNull ?: 1
            )
        }?.sortedByDescending { it.weight }.orEmpty()

        val playerOrigin = cfg["player"]?.jsonPrimitive?.contentOrNull?.trim()?.trimEnd('/')
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: activeOrigin.trimEnd('/')
        val streamHeaders = mapOf(
            "User-Agent" to HttpClient.DEFAULT_USER_AGENT,
            "Referer" to "$playerOrigin/",
            "Origin" to playerOrigin
        )

        val hlsOut = mutableListOf<StreamSource>()
        val flvOut = mutableListOf<StreamSource>()

        fun formatProvider(raw: String): String = when (raw.lowercase()) {
            "alibaba" -> " • Alibaba"
            "tencent" -> " • Tencent"
            "" -> ""
            else -> " • ${raw.replaceFirstChar { it.uppercase() }}"
        }

        sources.forEachIndexed { idx, sElem ->
            val sObj = sElem as? JsonObject ?: return@forEachIndexed
            val rawName = sObj["name"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotBlank() } ?: "Server ${idx + 1}"
            val kind = sObj["kind"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val prefix = if (kind == "video") "Gà Vàng HD • $rawName" else "Gà Vàng • BLV $rawName"

            val directHls = sObj["hls"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val directFlv = sObj["flv"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

            if (directHls.startsWith("http") || directFlv.startsWith("http")) {
                val matchedHost = hosts.firstOrNull { h ->
                    directHls.contains(h.host, true) || directFlv.contains(h.host, true)
                }
                val cdnSuffix = formatProvider(matchedHost?.provider.orEmpty())
                if (directHls.startsWith("http")) {
                    hlsOut += StreamSource(
                        name = "$prefix (HLS$cdnSuffix)",
                        url = directHls,
                        isHls = true,
                        isWebViewFallback = false,
                        headers = streamHeaders
                    )
                }
                if (directFlv.startsWith("http")) {
                    flvOut += StreamSource(
                        name = "$prefix (FLV$cdnSuffix)",
                        url = directFlv,
                        isHls = false,
                        isWebViewFallback = false,
                        headers = streamHeaders
                    )
                }
            } else {
                val streamId = sObj["streamId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (streamId.isNotBlank()) {
                    val suffix = sObj["suffix"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    hosts.forEach { row ->
                        val effectiveSuffix = suffix.ifBlank { row.renditionSuffix }
                        val baseStream = "https://${row.host}${row.path}/$streamId$effectiveSuffix"
                        val cdnSuffix = formatProvider(row.provider)
                        hlsOut += StreamSource(
                            name = "$prefix (HLS$cdnSuffix)",
                            url = "$baseStream.m3u8",
                            isHls = true,
                            isWebViewFallback = false,
                            headers = streamHeaders
                        )
                        flvOut += StreamSource(
                            name = "$prefix (FLV$cdnSuffix)",
                            url = "$baseStream.flv",
                            isHls = false,
                            isWebViewFallback = false,
                            headers = streamHeaders
                        )
                    }
                }
            }
        }

        return (hlsOut + flvOut).distinctBy { it.url }
    }

    private suspend fun loadAllMatches(bypassCache: Boolean): List<ParsedMatch> {
        val now = System.currentTimeMillis()
        if (!bypassCache && cachedMatches.isNotEmpty() && now - cachedTimestampMs < MATCH_CACHE_TTL_MS) {
            return cachedMatches
        }

        val entry = entryUrlProvider().trim().ifBlank { "https://gavang69.com/" }
        val (finalUrl, html) = fetchWithFinalUrl(entry)
        extractOrigin(finalUrl)?.let { lastResolvedOrigin = it }

        val parsed = withContext(Dispatchers.Default) { parseHomepageMatches(html) }
        if (parsed.isNotEmpty()) {
            cachedMatches = parsed
            cachedTimestampMs = System.currentTimeMillis()
        }
        return parsed
    }

    private suspend fun resolveActiveOrigin(): String {
        val entry = entryUrlProvider().trim().ifBlank { "https://gavang69.com/" }
        return runCatching {
            val (finalUrl, _) = fetchWithFinalUrl(entry)
            extractOrigin(finalUrl) ?: entry.trimEnd('/')
        }.getOrDefault(entry.trimEnd('/'))
    }

    private suspend fun fetchWithFinalUrl(url: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
            .get()
            .build()
        HttpClient.okHttp.newCall(req).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            val body = resp.body?.string().orEmpty()
            finalUrl to body
        }
    }

    internal fun parseHomepageMatches(html: String): List<ParsedMatch> {
        val cardStarts = SafeRegex.findDivStartIndicesByClassToken(
            html = html,
            classToken = "match-card",
            requireWordBoundary = true
        )
        val rawMap = LinkedHashMap<String, ParsedMatch>()

        for (i in cardStarts.indices) {
            val start = cardStarts[i]
            val end = if (i + 1 < cardStarts.size) {
                cardStarts[i + 1]
            } else {
                (start + 7000).coerceAtMost(html.length)
            }
            val block = html.substring(start, end.coerceAtMost(start + 7000))

            val rawHref = SafeRegex.findFirstGroup(HREF_REGEX, block, 1)?.trim() ?: continue
            val normalizedPath = normalizeMatchPath(rawHref)
            if (normalizedPath.isBlank()) continue
            if (rawMap.containsKey(normalizedPath)) continue

            val sport = when {
                normalizedPath.startsWith("/basketball/") -> "basketball"
                SafeRegex.findFirstGroup(DATA_SPORT_REGEX, block, 1).equals("basketball", ignoreCase = true) -> "basketball"
                else -> "football"
            }

            val headerChunk = block.take(360)
            val hasLiveClass = headerChunk.contains("bals-live-match")
            val livePillHidden = SafeRegex.containsMatch(LIVE_PILL_HIDDEN_REGEX, block)
            val isLive = hasLiveClass && !livePillHidden

            val accent = SafeRegex.findFirstGroup(DATA_ACCENT_REGEX, block, 1)?.lowercase().orEmpty()
            val isFeatured = accent == "featured"
            val isHot = accent == "hot"

            val streamerIdsAttr = SafeRegex.findFirstGroup(DATA_STREAMER_IDS_REGEX, block, 1).orEmpty()
            val streamerCount = SafeRegex.countMatches(STREAMER_HEX_ID_REGEX, streamerIdsAttr)

            val homeName = SafeRegex.findFirstGroup(HOME_NAME_REGEX, block, 1)?.let(::cleanHtmlText).orEmpty()
            val awayName = SafeRegex.findFirstGroup(AWAY_NAME_REGEX, block, 1)?.let(::cleanHtmlText).orEmpty()
            val dataTitle = SafeRegex.findFirstGroup(DATA_TITLE_REGEX, block, 1)?.let(::cleanHtmlText).orEmpty()

            val displayTitle = when {
                homeName.isNotBlank() && awayName.isNotBlank() -> "$homeName vs $awayName"
                dataTitle.isNotBlank() -> dataTitle.substringBefore(" lúc ").trim()
                else -> normalizedPath.trim('/').substringAfterLast('/').replace('-', ' ')
            }

            val league = SafeRegex.findFirstGroup(LEAGUE_NAME_REGEX, block, 1)?.let(::cleanHtmlText).orEmpty()

            val kickoffTime = extractKickoffTime(block, dataTitle)
            val statusName = SafeRegex.findFirstGroup(STATUS_NAME_REGEX, block, 1)?.let(::cleanHtmlText).orEmpty()
            val elapsed = SafeRegex.findFirstGroup(ELAPSED_TIME_REGEX, block, 1)?.let(::cleanHtmlText).orEmpty()
            val statusText = when {
                !isLive || statusName.equals("NS", ignoreCase = true) -> ""
                statusName.isNotBlank() && elapsed.isNotBlank() && elapsed != "-" -> "$statusName $elapsed"
                statusName.isNotBlank() -> statusName
                else -> ""
            }

            val teamLogos = ArrayList<String>(2)
            SafeRegex.forEachMatch(TEAM_LOGO_REGEX, block) { m ->
                val url = SafeRegex.group(m, 1)
                if (url.isNotEmpty() && url !in teamLogos) teamLogos += url
            }
            val logoUrl = teamLogos.getOrNull(0)
                ?: SafeRegex.findFirstGroup(COMP_LOGO_REGEX, block, 1)
                ?: ""
            val awayLogoUrl = teamLogos.getOrNull(1).orEmpty()

            rawMap[normalizedPath] = ParsedMatch(
                path = normalizedPath,
                title = displayTitle,
                league = league,
                kickoffTime = kickoffTime,
                statusText = statusText,
                sport = sport,
                isLive = isLive,
                isFeatured = isFeatured,
                isHot = isHot,
                streamerCount = streamerCount,
                logoUrl = logoUrl,
                awayLogoUrl = awayLogoUrl
            )
        }

        val all = rawMap.values.toList()
        // Only show matches that have BLV livestreams (matches with 0 streamers only have 2D livescore trackers).
        // Keep full list as a safety fallback if HTML ever omits data-streamer-ids altogether.
        val playable = all.filter { it.streamerCount > 0 }.ifEmpty { all }

        return playable.sortedWith(
            compareByDescending<ParsedMatch> { it.isLive }
                .thenByDescending { it.isFeatured }
                .thenByDescending { it.isHot }
                .thenByDescending { it.streamerCount }
        )
    }

    internal fun parseWatchPageStreams(watchHtml: String, activeOrigin: String): List<StreamSource> {
        val hlsStreams = mutableListOf<StreamSource>()
        val flvStreams = mutableListOf<StreamSource>()
        val baseHeaders = mapOf(
            "User-Agent" to HttpClient.DEFAULT_USER_AGENT,
            "Referer" to "${activeOrigin.trimEnd('/')}/",
            "Origin" to activeOrigin.trimEnd('/')
        )

        SafeRegex.forEachMatchIndexed(COMMENTATOR_CARD_REGEX, watchHtml) { idx, match ->
            val tag = SafeRegex.group(match, 0)
            val blvName = SafeRegex.findFirstGroup(ATTR_STREAM_NAME, tag, 1)
                ?.let(::cleanHtmlText)
                ?.takeIf { it.isNotBlank() }
                ?: "Server ${idx + 1}"
            val cdnRaw = SafeRegex.findFirstGroup(ATTR_CDN, tag, 1)?.trim().orEmpty()
            val cdnLabel = when (cdnRaw.lowercase()) {
                "tencent" -> "Tencent"
                "alibaba" -> "Alibaba"
                "" -> ""
                else -> cdnRaw.replaceFirstChar { it.uppercase() }
            }
            val suffix = if (cdnLabel.isNotBlank()) " • $cdnLabel" else ""

            val hlsUrl = SafeRegex.findFirstGroup(ATTR_STREAM_URL, tag, 1)?.trim().orEmpty()
            if (hlsUrl.startsWith("http://") || hlsUrl.startsWith("https://")) {
                hlsStreams += StreamSource(
                    name = "Gà Vàng • BLV $blvName (HLS$suffix)",
                    url = hlsUrl,
                    isHls = true,
                    isWebViewFallback = false,
                    headers = baseHeaders
                )
            }

            val flvUrl = SafeRegex.findFirstGroup(ATTR_STREAM_URL_FLV, tag, 1)?.trim().orEmpty()
            if (flvUrl.startsWith("http://") || flvUrl.startsWith("https://")) {
                flvStreams += StreamSource(
                    name = "Gà Vàng • BLV $blvName (FLV$suffix)",
                    url = flvUrl,
                    isHls = false,
                    isWebViewFallback = false,
                    headers = baseHeaders
                )
            }
        }

        // Put all HLS streams first, then FLV alternatives (StreamSpeedTester benchmarks both in parallel!)
        val primary = (hlsStreams + flvStreams).distinctBy { it.url }
        if (primary.isNotEmpty()) return primary

        // Fallback 1: URL-encoded hls= / flv= inside playyyz iframe URLs
        val fallback = mutableListOf<StreamSource>()
        SafeRegex.forEachMatchIndexed(ENCODED_MEDIA_PARAM_REGEX, watchHtml) { idx, m ->
            val proto = SafeRegex.group(m, 1).lowercase()
            val decoded = runCatching { URLDecoder.decode(SafeRegex.group(m, 2), "UTF-8") }.getOrNull().orEmpty()
            if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
                val isHls = proto == "hls" || decoded.contains(".m3u8", ignoreCase = true)
                fallback += StreamSource(
                    name = "Gà Vàng ${if (isHls) "HLS" else "FLV"} #${idx + 1}",
                    url = decoded,
                    isHls = isHls,
                    isWebViewFallback = false,
                    headers = baseHeaders
                )
            }
        }
        if (fallback.isNotEmpty()) return fallback.distinctBy { it.url }

        // Fallback 2: any raw .m3u8 or .flv URL directly embedded in HTML
        SafeRegex.forEachMatchIndexed(RAW_MEDIA_URL_REGEX, watchHtml) { idx, m ->
            val u = SafeRegex.group(m, 0).replace("\\/", "/")
            if (!u.contains("tvc-", ignoreCase = true) && !u.contains("ads", ignoreCase = true)) {
                val isHls = u.contains(".m3u8", ignoreCase = true)
                fallback += StreamSource(
                    name = "Gà Vàng Direct #${idx + 1}",
                    url = u,
                    isHls = isHls,
                    isWebViewFallback = false,
                    headers = baseHeaders
                )
            }
        }
        return fallback.distinctBy { it.url }
    }

    private fun extractKickoffTime(block: String, dataTitle: String): String {
        val timeGroups = SafeRegex.findFirstGroups(MATCH_TIME_BLOCK_REGEX, block, 1, 2)
        if (timeGroups != null) {
            val hm = timeGroups[0].trim()
            val dm = timeGroups[1].trim()
            if (hm.isNotBlank() && dm.isNotBlank()) return "$hm • $dm"
            if (hm.isNotBlank()) return hm
        }
        val titleTime = SafeRegex.findFirstGroup(TITLE_TIME_REGEX, dataTitle, 1)?.trim()
        return titleTime.orEmpty()
    }

    private fun normalizeMatchPath(href: String): String {
        val path = if (href.startsWith("http://") || href.startsWith("https://")) {
            runCatching { URI(href).path.orEmpty() }.getOrDefault("")
        } else {
            href
        }
        return if (path.startsWith("/truc-tiep/") || path.startsWith("/basketball/")) path else ""
    }

    private fun extractOrigin(url: String): String? {
        return runCatching {
            val uri = URI(url)
            if (uri.scheme != null && uri.host != null) "${uri.scheme}://${uri.host}" else null
        }.getOrNull()
    }

    private fun cleanHtmlText(raw: String): String {
        return HttpClient.stripHtml(raw)
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .trim()
    }

    companion object {
        const val GV_ID_PREFIX = "gv::"
        private const val MATCH_CACHE_TTL_MS = 30 * 1000L

        private val HREF_REGEX = Regex("""href="((?:https?://[^"]+)?/(?:truc-tiep|basketball)/[^"]+)"""")
        private val DATA_SPORT_REGEX = Regex("""data-sport="([^"]+)"""")
        private val DATA_ACCENT_REGEX = Regex("""data-accent="([^"]+)"""")
        private val DATA_STREAMER_IDS_REGEX = Regex("""data-streamer-ids="([^"]*)"""")
        private val STREAMER_HEX_ID_REGEX = Regex("""[0-9a-fA-F]{20,}""")
        private val DATA_TITLE_REGEX = Regex("""data-title="([^"]+)"""")
        private val LIVE_PILL_HIDDEN_REGEX = Regex("""bals-live-pill[^>]*style="[^"]*display\s*:\s*none""")

        private val LEAGUE_NAME_REGEX = Regex("""bals-competition-name[^>]*>([^<]+)<""")
        private val HOME_NAME_REGEX = Regex("""bals-home-team-name[^>]*>([\s\S]*?)</div>""")
        private val AWAY_NAME_REGEX = Regex("""bals-away-team-name[^>]*>([\s\S]*?)</div>""")
        private val STATUS_NAME_REGEX = Regex("""bals-status-name[^>]*>([^<]+)<""")
        private val ELAPSED_TIME_REGEX = Regex("""bals-elapsed-time[^>]*>([^<]+)<""")
        private val MATCH_TIME_BLOCK_REGEX = Regex(
            """bals-match-time[^>]*>[\s\S]*?<span>\s*([0-9]{1,2}:[0-9]{2})\s*</span>[\s\S]*?<span>\s*([0-9]{1,2}/[0-9]{1,2})\s*</span>"""
        )
        private val TITLE_TIME_REGEX = Regex("""lúc\s+([0-9]{1,2}:[0-9]{2})""")
        private val TEAM_LOGO_REGEX = Regex("""(https?://static\.sportsfeed\.pro/[^\s"'<>]+)""")
        private val COMP_LOGO_REGEX = Regex("""(https?://img\.thesports\.com/[^\s"'<>]+)""")

        private val COMMENTATOR_CARD_REGEX = Regex("""<div[^>]+class="[^"]*\bcommentator-card\b[^"]*"[^>]*>""")
        private val RUNTIME_CFG_REGEX = Regex("""\bcfg\s*=\s*(\{"api"\s*:[\s\S]*?\})\s*,\s*own\s*=""")
        private val ATTR_STREAM_URL = Regex("""data-stream-url="([^"]+)"""")
        private val ATTR_STREAM_URL_FLV = Regex("""data-stream-url-flv="([^"]+)"""")
        private val ATTR_STREAM_NAME = Regex("""data-stream-name="([^"]+)"""")
        private val ATTR_CDN = Regex("""data-cdn="([^"]+)"""")
        private val ENCODED_MEDIA_PARAM_REGEX = Regex("""(hls|flv)=(https?%3A%2F%2F[^&"'<>\\]+)""", RegexOption.IGNORE_CASE)
        private val RAW_MEDIA_URL_REGEX = Regex("""https?://[^\s"'<>\\]+\.(?:m3u8|flv)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)

        fun isGaVangId(id: String): Boolean = id.startsWith(GV_ID_PREFIX)

        private fun sportLabel(sport: String): String = when (sport.lowercase()) {
            "basketball" -> "Bóng rổ"
            else -> "Bóng đá"
        }
    }
}
