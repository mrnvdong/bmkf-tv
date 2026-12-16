package com.bmkf.tv.data.source

import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.GenreItem
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PagedMovies
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.StreamSource
import com.bmkf.tv.data.model.SubtitleTrack
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.StreamResolver
import com.bmkf.tv.player.VideoColorGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Multi-Engine International Direct-Stream VOD Provider (Zero Torrent, Zero Debrid):
 *
 * Combines Cinemeta IMDb catalogs with 5 parallel direct HTTP / HLS / MPEG-DASH stream addons:
 * 1. **NoTorrent** (`addon.notorrent2.workers.dev`) — Instant 1080p/720p HLS & MP4 (`VidPlay`, `VidSrc`, `Braflix`).
 * 2. **MovieBox** (`v2.stravo.site` + `hyper.stravo.site`) — Direct MP4 & H.265 MPEG-DASH with signed CDN headers.
 * 3. **4KHDHub** (`hdhub.thevolecitor.qzz.io`) — Direct Cloudflare R2 4K UHD (2160p SDR/HDR) & 1080p MKV/MP4.
 * 4. **CNCVerse** (`cncverse.dpdns.org`) — Direct Cloudflare R2 & Worker 4K/1080p WEB-DL MKV streams.
 * 5. **ShowBox Custom** (user's `showBoxManifestUrl`, whenever configured & returning streams).
 *
 * Pre-verifies candidate stream URLs via parallel byte-range probes (`Range: bytes=0-511`) to resolve
 * final CDN redirect URLs, detect exact HLS (`#EXTM3U`) vs DASH (`<MPD`) vs MP4/MKV formats, drop dead
 * 403/404 links & HTML download wrappers before ExoPlayer touches them, and attaches Vietnamese/English
 * subtitles from OpenSubtitles v3 + Stravo II.
 */
class ShowBoxProvider(
    private val manifestUrlProvider: () -> String,
    private val k20BaseUrlProvider: () -> String
) : MovieSourceProvider {

    override val sourceId: SourceId = SourceId.SHOWBOX

    internal data class AddonEndpoint(
        val id: String,
        val label: String,
        val baseUrl: String
    )

    fun addonBaseUrl(): String {
        val manifest = manifestUrlProvider().trim()
        return manifest.removeSuffix("/manifest.json").trimEnd('/')
    }

    internal fun activeAddonEndpoints(): List<AddonEndpoint> {
        val list = mutableListOf<AddonEndpoint>()
        val customShowBox = addonBaseUrl()
        if (customShowBox.startsWith("http://") || customShowBox.startsWith("https://")) {
            list += AddonEndpoint(ENGINE_SHOWBOX, "ShowBox", customShowBox)
        }
        list += BUILTIN_DIRECT_ADDONS
        return list.distinctBy { it.baseUrl.lowercase() }
    }

    override suspend fun getCatalogTabs(): List<CatalogTab> {
        val genres = getGenres()
        return listOf(
            CatalogTab("movie|top", "Phim lẻ Phổ biến", MediaType.MOVIE, genres),
            CatalogTab("series|top", "Phim bộ Phổ biến", MediaType.SERIES, genres),
            CatalogTab("movie|imdbRating", "Top IMDb Phim lẻ", MediaType.MOVIE, genres),
            CatalogTab("series|imdbRating", "Top IMDb Phim bộ", MediaType.SERIES, genres)
        )
    }

    override suspend fun getHomeSections(): List<HomeSection> = coroutineScope {
        val popMovies = async {
            runCatching { getCatalog("movie|top", 1).items }.getOrDefault(emptyList())
        }
        val popSeries = async {
            runCatching { getCatalog("series|top", 1).items }.getOrDefault(emptyList())
        }
        listOf(
            HomeSection("sb_movies", "Quốc tế • Phim lẻ 4K / 1080p", SourceId.SHOWBOX, "movie|top", popMovies.await()),
            HomeSection("sb_series", "Quốc tế • Series 4K / 1080p", SourceId.SHOWBOX, "series|top", popSeries.await())
        ).filter { it.movies.isNotEmpty() }
    }

    override suspend fun getCatalog(
        catalogId: String,
        page: Int,
        genre: String?
    ): PagedMovies {
        val parts = catalogId.split("|", limit = 2)
        val type = parts.getOrNull(0) ?: "movie"
        val id = parts.getOrNull(1) ?: "top"
        val skip = (page - 1) * PAGE_SIZE

        val extraParts = mutableListOf<String>()
        if (!genre.isNullOrBlank()) {
            extraParts += "genre=${encodePathSegment(genre)}"
        }
        if (skip > 0) {
            extraParts += "skip=$skip"
        }
        val extraSuffix = if (extraParts.isNotEmpty()) "/${extraParts.joinToString("&")}" else ""
        val url = "$CINEMETA_BASE/catalog/$type/$id$extraSuffix.json"
        val raw = HttpClient.getString(url)
        val items = parseCinemetaMetas(raw, parseMediaType(type))
        return PagedMovies(items = items, page = page, hasMore = items.size >= 15)
    }

    override suspend fun getGenres(): List<GenreItem> = CINEMETA_GENRES

    override suspend fun search(query: String, page: Int): List<MovieItem> = coroutineScope {
        if (page > 1) return@coroutineScope emptyList()
        val encoded = encodePathSegment(query.trim())
        val movieDeferred = async {
            runCatching {
                val raw = HttpClient.getString("$CINEMETA_BASE/catalog/movie/top/search=$encoded.json")
                parseCinemetaMetas(raw, MediaType.MOVIE)
            }.getOrDefault(emptyList())
        }
        val seriesDeferred = async {
            runCatching {
                val raw = HttpClient.getString("$CINEMETA_BASE/catalog/series/top/search=$encoded.json")
                parseCinemetaMetas(raw, MediaType.SERIES)
            }.getOrDefault(emptyList())
        }
        (movieDeferred.await() + seriesDeferred.await()).distinctBy { it.id }
    }

    override suspend fun getMovieDetail(id: String, mediaType: MediaType): MovieDetail {
        val stremioType = if (mediaType == MediaType.SERIES) "series" else "movie"
        val encodedId = encodePathSegment(id)
        val raw = HttpClient.getString("$CINEMETA_BASE/meta/$stremioType/$encodedId.json")
        return parseCinemetaDetail(raw, id, mediaType)
    }

    override suspend fun resolveStream(episode: EpisodeItem, detail: MovieDetail): List<StreamSource> {
        val stremioType = if (detail.item.mediaType == MediaType.SERIES) "series" else "movie"
        val videoId = episode.k20VideoId.ifBlank { detail.imdbId.ifBlank { detail.item.id } }
        return resolveForTier(
            stremioType = stremioType,
            videoId = videoId,
            preferredTier = episode.slug,
            allowK20Fallback = detail.item.source == SourceId.SHOWBOX
        )
    }

    suspend fun resolveForTier(
        stremioType: String,
        videoId: String,
        preferredTier: String,
        allowK20Fallback: Boolean = false
    ): List<StreamSource> = coroutineScope {
        val encodedId = encodePathSegment(videoId)
        val endpoints = activeAddonEndpoints()

        val addonDeferreds = endpoints.map { ep ->
            async(Dispatchers.IO) {
                withTimeoutOrNull(PER_ADDON_FETCH_TIMEOUT_MS) {
                    runCatching {
                        val raw = HttpClient.getString("${ep.baseUrl}/stream/$stremioType/$encodedId.json")
                        parseShowBoxStreamsResponse(raw, sourcePrefix = ep.label)
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }

        val openSubsDeferred = async(Dispatchers.IO) {
            withTimeoutOrNull(3_800L) {
                runCatching { fetchOpenSubtitles(stremioType, videoId) }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val stravoSubsDeferred = async(Dispatchers.IO) {
            withTimeoutOrNull(3_500L) {
                runCatching { fetchStravoSubtitles(stremioType, videoId) }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val mergedRaw = addonDeferreds.awaitAll().flatten()
            .distinctBy { it.url }
        val subs = mergeSubtitles(openSubsDeferred.await(), stravoSubsDeferred.await())

        val ordered = orderStreamsByTier(mergedRaw, preferredTier)
        val verified = verifyAndEnrichStreams(ordered)

        val finalStreams = verified.map { stream ->
            if (subs.isEmpty()) {
                stream
            } else if (stream.subtitles.isEmpty()) {
                stream.copy(subtitles = subs)
            } else {
                stream.copy(subtitles = mergeSubtitles(stream.subtitles, subs))
            }
        }

        if (finalStreams.isNotEmpty() || !allowK20Fallback || !StreamResolver.canUseCustomK20StreamcProxy(k20BaseUrlProvider())) {
            finalStreams
        } else {
            runCatching {
                val k20Url = "${k20BaseUrlProvider().trimEnd('/')}/stream/$stremioType/$encodedId.json"
                parseShowBoxStreamsResponse(HttpClient.getString(k20Url), sourcePrefix = "K20 Backup")
            }.getOrDefault(emptyList())
        }
    }

    /**
     * Builds explicit selectable International Direct-Stream servers for any movie/series
     * from KKPhim / VSMOV / CoBePhim / NguonC / KhoPhim that has a valid IMDb ID (`tt...`).
     */
    fun buildCrossSourceServers(detail: MovieDetail): List<EpisodeServer> {
        val imdbId = detail.imdbId.trim()
        if (!imdbId.startsWith("tt")) return emptyList()

        val firstServerEps = detail.servers.firstOrNull()?.episodes.orEmpty()
        val isSeries = detail.item.mediaType == MediaType.SERIES || firstServerEps.size > 1

        fun makeEpisodes(tier: String, serverLabel: String, epLabel: String): List<EpisodeItem> {
            return if (!isSeries) {
                listOf(
                    EpisodeItem(
                        id = "${tier}_$imdbId",
                        name = epLabel,
                        slug = tier,
                        season = 1,
                        episodeNumber = 1,
                        serverName = serverLabel,
                        k20VideoId = imdbId
                    )
                )
            } else {
                val count = firstServerEps.size.coerceAtLeast(1)
                (1..count).map { epNum ->
                    val refEp = firstServerEps.getOrNull(epNum - 1)
                    val season = (refEp?.season ?: 1).coerceAtLeast(1)
                    val actualEpNum = (refEp?.episodeNumber ?: epNum).coerceAtLeast(1)
                    val vidId = "$imdbId:$season:$actualEpNum"
                    EpisodeItem(
                        id = "${tier}_$vidId",
                        name = refEp?.name ?: "Tập $actualEpNum",
                        slug = tier,
                        season = season,
                        episodeNumber = actualEpNum,
                        serverName = serverLabel,
                        k20VideoId = vidId
                    )
                }
            }
        }

        return if (isSeries) {
            listOf(
                EpisodeServer("Quốc tế 1080p", 1, makeEpisodes(TIER_1080P, "Quốc tế 1080p", "Full (1080P)")),
                EpisodeServer("Quốc tế 4K", 1, makeEpisodes(TIER_4K, "Quốc tế 4K", "Full (4K)"))
            )
        } else {
            listOf(
                EpisodeServer("Quốc tế 1080p", 1, makeEpisodes(TIER_1080P, "Quốc tế 1080p", "Full (1080P)")),
                EpisodeServer("Quốc tế 4K", 1, makeEpisodes(TIER_4K, "Quốc tế 4K", "Full (4K)")),
                EpisodeServer("NoTorrent HLS", 1, makeEpisodes(TIER_NOTORRENT, "NoTorrent HLS", "Full (HLS)")),
                EpisodeServer("MovieBox Direct", 1, makeEpisodes(TIER_MOVIEBOX, "MovieBox Direct", "Full (MP4)")),
                EpisodeServer("4KHDHub R2", 1, makeEpisodes(TIER_HDHUB, "4KHDHub R2", "Full (UHD)"))
            )
        }
    }

    internal fun orderStreamsByTier(
        streams: List<StreamSource>,
        preferredTier: String
    ): List<StreamSource> {
        if (streams.isEmpty()) return emptyList()

        val is4kStream: (StreamSource) -> Boolean = { s ->
            s.qualityLabel.contains("4k", ignoreCase = true) ||
                s.qualityLabel.contains("2160", ignoreCase = true) ||
                s.name.contains("2160p", ignoreCase = true) ||
                s.name.contains("• 4K", ignoreCase = true) ||
                s.name.contains(" 4K", ignoreCase = true)
        }

        fun sortBucket(bucket: List<StreamSource>): List<StreamSource> {
            // Preserve VideoColorGuard SDR/HDR10-before-DolbyVision priority while deprioritizing
            // foreign-only dubs (Latino/Portuguese) and ultra-heavy >35GB BluRay Remuxes.
            val preRanked = bucket.sortedWith(
                compareBy<StreamSource> { isForeignOnlyDub(it.name) }
                    .thenBy { isUltraHeavyRemux(it.name) }
                    .thenByDescending { streamQualityRank(it) }
            )
            return VideoColorGuard.sortStreamsForColorSafety(preRanked, deviceSupportsDv = false)
        }

        val safe4k = sortBucket(streams.filter(is4kStream))
        val safe1080 = sortBucket(streams.filterNot(is4kStream))

        fun preferEnginePrefix(prefix: String, basePool: List<StreamSource>): List<StreamSource> {
            val matched = basePool.filter { it.name.startsWith(prefix, ignoreCase = true) }
            val others = basePool.filterNot { it.name.startsWith(prefix, ignoreCase = true) }
            return matched + others
        }

        return when (preferredTier) {
            TIER_4K -> safe4k + safe1080
            TIER_NOTORRENT -> preferEnginePrefix("NoTorrent", safe1080 + safe4k)
            TIER_MOVIEBOX -> preferEnginePrefix("MovieBox", safe1080 + safe4k)
            TIER_HDHUB -> {
                val hdhubFirst = (safe4k + safe1080).partition {
                    it.name.startsWith("4KHDHub", ignoreCase = true) ||
                        it.name.startsWith("CNCVerse", ignoreCase = true)
                }
                hdhubFirst.first + hdhubFirst.second
            }
            TIER_1080P -> safe1080 + safe4k
            else -> safe1080 + safe4k
        }
    }

    /**
     * Fast parallel byte-range preflight (`Range: bytes=0-511`) on the top candidate streams:
     * 1. Follows HTTP redirects (e.g. `notorrent2.workers.dev/redirect?p=...` -> final CDN URL) so
     *    relative HLS segment/variant playlists resolve against the real media CDN.
     * 2. Detects exact `#EXTM3U` (`isHls = true`), `<MPD` (`isDash = true`), or MP4/MKV/TS binary format.
     * 3. Filters out dead 403/404/429 URLs, HTML wrapper pages (`text/html`), and tiny (<8 MB) promo clips.
     */
    private suspend fun verifyAndEnrichStreams(candidates: List<StreamSource>): List<StreamSource> = coroutineScope {
        if (candidates.isEmpty()) return@coroutineScope emptyList()

        val headSlice = candidates.take(MAX_PREFLIGHT_PROBES)
        val tailSlice = candidates.drop(MAX_PREFLIGHT_PROBES)

        val probeResults = headSlice.map { src ->
            async(Dispatchers.IO) {
                withTimeoutOrNull(PREFLIGHT_TIMEOUT_MS) {
                    probeStreamFormat(src)
                }
            }
        }.awaitAll()

        val verified = probeResults.filterNotNull()
        if (verified.isNotEmpty()) {
            // Put verified live streams first, followed by unprobed backup tail
            verified + tailSlice
        } else {
            // Network restricted Range probe across all hosts: fall back gracefully to raw candidates
            candidates
        }
    }

    private suspend fun probeStreamFormat(source: StreamSource): StreamSource? = withContext(Dispatchers.IO) {
        try {
            val reqBuilder = Request.Builder()
                .url(source.url)
                .header("User-Agent", source.headers["User-Agent"] ?: HttpClient.DEFAULT_USER_AGENT)
                .header("Range", "bytes=0-511")
            source.headers.forEach { (k, v) ->
                if (!k.equals("Range", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            preflightClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    return@withContext null
                }
                val finalUrl = resp.request.url.toString()
                if (isBlockedNonVideoUrl(finalUrl)) {
                    return@withContext null
                }
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html")) {
                    return@withContext null
                }

                val sample = resp.body?.byteStream()?.use { ins ->
                    val buf = ByteArray(512)
                    var readTotal = 0
                    while (readTotal < buf.size) {
                        val n = ins.read(buf, readTotal, buf.size - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    buf.copyOf(readTotal)
                } ?: ByteArray(0)

                if (sample.isEmpty()) return@withContext null
                val headAscii = String(sample, 0, minOf(sample.size, 320), Charsets.UTF_8)
                val trimmedAscii = headAscii.trimStart()

                if (trimmedAscii.startsWith("<!DOCTYPE", ignoreCase = true) ||
                    trimmedAscii.startsWith("<html", ignoreCase = true)
                ) {
                    return@withContext null
                }

                val detectedHls = trimmedAscii.startsWith("#EXTM3U") ||
                    ct.contains("mpegurl") ||
                    finalUrl.contains(".m3u8", ignoreCase = true)
                val detectedDash = !detectedHls && (
                    trimmedAscii.contains("<MPD", ignoreCase = true) ||
                        ct.contains("dash+xml") ||
                        finalUrl.contains(".mpd", ignoreCase = true)
                    )

                // Drop tiny (<8 MB) fake promo/sign-in MP4 clips when Content-Range / Content-Length is known
                if (!detectedHls && !detectedDash) {
                    val totalBytes = parseTotalBytesFromHeaders(
                        resp.header("Content-Range"),
                        resp.header("Content-Length"),
                        resp.code
                    )
                    if (totalBytes in 1 until MIN_VALID_BINARY_VIDEO_BYTES) {
                        return@withContext null
                    }
                }

                source.copy(
                    url = finalUrl,
                    isHls = detectedHls,
                    isDash = detectedDash
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchOpenSubtitles(stremioType: String, videoId: String): List<SubtitleTrack> {
        val encodedId = encodePathSegment(videoId)
        val raw = HttpClient.getString("$OPENSUBTITLES_BASE/subtitles/$stremioType/$encodedId.json")
        return parseOpenSubtitlesResponse(raw)
    }

    private suspend fun fetchStravoSubtitles(stremioType: String, videoId: String): List<SubtitleTrack> {
        val encodedId = encodePathSegment(videoId)
        val raw = HttpClient.getString("$STRAVO_V2_BASE/subtitles/$stremioType/$encodedId.json")
        return parseOpenSubtitlesResponse(raw)
    }

    internal fun parseShowBoxStreamsResponse(
        raw: String,
        sourcePrefix: String = "ShowBox"
    ): List<StreamSource> {
        val root = runCatching { HttpClient.json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return emptyList()
        val streams = root["streams"] as? JsonArray ?: return emptyList()

        return streams.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null

            val rawName = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val rawTitle = (
                obj["title"]?.jsonPrimitive?.contentOrNull
                    ?: obj["description"]?.jsonPrimitive?.contentOrNull
                ).orEmpty()
                .replace("\u00A0", " ")
                .replace("\n", " • ")
                .trim()

            if (isBlockedStreamCandidate(url, rawName, rawTitle)) {
                return@mapNotNull null
            }

            val hintsObj = obj["behaviorHints"] as? JsonObject
            val explicitQuality = obj["quality"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val detectedQuality = explicitQuality.ifBlank {
                inferQualityFromText("$rawName $rawTitle $url")
            }

            val explicitSize = obj["size"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val videoSizeBytes = hintsObj?.get("videoSize")?.jsonPrimitive?.longOrNull ?: 0L
            val sizeLabel = explicitSize.ifBlank {
                extractSizeFromText(rawTitle).ifBlank {
                    formatBytesCompact(videoSizeBytes)
                }
            }

            val cleanProvider = normalizeProviderLabel(rawName, sourcePrefix)
            val cleanSummary = extractCleanDetailSnippet(rawName, rawTitle)

            val dvTag = when {
                VideoColorGuard.isPureDolbyVisionRisk(rawTitle) || VideoColorGuard.isPureDolbyVisionRisk(url) -> " [DV]"
                VideoColorGuard.isDolbyVisionTitle(rawTitle) || VideoColorGuard.isDolbyVisionTitle(url) -> " [DV+HDR]"
                rawTitle.contains("HDR", ignoreCase = true) -> " [HDR]"
                else -> ""
            }

            val isDash = url.contains(".mpd", ignoreCase = true) ||
                rawTitle.contains("[DASH]", ignoreCase = true)
            val isHls = !isDash && (
                url.contains(".m3u8", ignoreCase = true) ||
                    rawTitle.contains("[HLS]", ignoreCase = true)
                )

            val displayLabel = buildString {
                append(cleanProvider)
                if (detectedQuality.isNotBlank() && !cleanProvider.contains(detectedQuality, ignoreCase = true)) {
                    append(" • ").append(detectedQuality)
                }
                append(dvTag)
                if (sizeLabel.isNotBlank()) append(" (").append(sizeLabel).append(")")
                if (cleanSummary.isNotBlank()) {
                    append(" — ").append(cleanSummary.take(48))
                }
            }

            val headers = mutableMapOf<String, String>()
            val reqHeaders = hintsObj
                ?.get("proxyHeaders")?.jsonObject
                ?.get("request") as? JsonObject
            reqHeaders?.forEach { (k, v) ->
                v.jsonPrimitive.contentOrNull?.let { headers[k] = it }
            }

            val bundledSubs = (obj["subtitles"] as? JsonArray)?.mapNotNull { sElem ->
                val sObj = sElem as? JsonObject ?: return@mapNotNull null
                val sUrl = sObj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (sUrl.isBlank()) return@mapNotNull null
                val lang = sObj["lang"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                SubtitleTrack(
                    url = sUrl,
                    language = normalizeLang(lang),
                    label = langLabel(lang),
                    mimeType = if (sUrl.contains(".vtt", ignoreCase = true)) "text/vtt" else "application/x-subrip"
                )
            }.orEmpty()

            StreamSource(
                name = displayLabel,
                url = url,
                isHls = isHls,
                isDash = isDash,
                isWebViewFallback = false,
                headers = headers,
                subtitles = bundledSubs,
                qualityLabel = detectedQuality
            )
        }
    }

    internal fun parseOpenSubtitlesResponse(raw: String): List<SubtitleTrack> {
        val root = runCatching { HttpClient.json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return emptyList()
        val arr = root["subtitles"] as? JsonArray ?: return emptyList()
        val picked = mutableListOf<SubtitleTrack>()
        val otherFallback = mutableListOf<SubtitleTrack>()
        var viCount = 0
        var enCount = 0

        for (elem in arr) {
            val obj = elem as? JsonObject ?: continue
            val lang = obj["lang"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
            val url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (url.isBlank()) continue
            val mime = if (url.contains(".vtt", ignoreCase = true)) "text/vtt" else "application/x-subrip"

            when {
                lang == "vie" || lang == "vi" || lang.contains("viet") -> if (viCount < 4) {
                    viCount++
                    picked += SubtitleTrack(
                        url = url,
                        language = "vi",
                        label = "Tiếng Việt #$viCount",
                        mimeType = mime
                    )
                }
                lang == "eng" || lang == "en" || lang.contains("english") -> if (enCount < 3) {
                    enCount++
                    picked += SubtitleTrack(
                        url = url,
                        language = "en",
                        label = "English #$enCount",
                        mimeType = mime
                    )
                }
                otherFallback.size < 2 && lang.isNotBlank() -> {
                    otherFallback += SubtitleTrack(
                        url = url,
                        language = normalizeLang(lang),
                        label = "${langLabel(lang)} #${otherFallback.size + 1}",
                        mimeType = mime
                    )
                }
            }
            if (viCount >= 4 && enCount >= 3) break
        }

        val combined = if (picked.isNotEmpty()) picked else otherFallback
        return combined.sortedBy { if (it.language == "vi") 0 else 1 }
    }

    private fun mergeSubtitles(primary: List<SubtitleTrack>, secondary: List<SubtitleTrack>): List<SubtitleTrack> {
        if (primary.isEmpty()) return secondary
        if (secondary.isEmpty()) return primary
        return (primary + secondary)
            .distinctBy { it.url }
            .sortedBy { if (it.language == "vi") 0 else 1 }
    }

    internal fun parseCinemetaMetas(raw: String, fallbackType: MediaType): List<MovieItem> {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val metas = root["metas"] as? JsonArray ?: return emptyList()
        return metas.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull
                ?: obj["imdb_id"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            if (!id.startsWith("tt")) return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: id
            val poster = obj["poster"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val bg = obj["background"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val year = obj["releaseInfo"]?.jsonPrimitive?.contentOrNull
                ?: obj["year"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val rating = obj["imdbRating"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull
            val desc = HttpClient.stripHtml(obj["description"]?.jsonPrimitive?.contentOrNull)

            MovieItem(
                source = SourceId.SHOWBOX,
                id = id,
                title = name,
                originTitle = name,
                posterUrl = poster.ifBlank { bg },
                backdropUrl = bg.ifBlank { poster },
                year = year,
                quality = "4K/1080P",
                rating = rating,
                mediaType = typeStr?.let(::parseMediaType) ?: fallbackType,
                description = desc,
                isAdult = AdultContentFilter.detectFromJson(obj)
            )
        }
    }

    internal fun parseCinemetaDetail(raw: String, fallbackId: String, fallbackType: MediaType): MovieDetail {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val meta = root["meta"] as? JsonObject ?: root
        val id = meta["id"]?.jsonPrimitive?.contentOrNull
            ?: meta["imdb_id"]?.jsonPrimitive?.contentOrNull
            ?: fallbackId
        val name = meta["name"]?.jsonPrimitive?.contentOrNull ?: id
        val poster = meta["poster"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val bg = meta["background"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val mediaType = meta["type"]?.jsonPrimitive?.contentOrNull?.let(::parseMediaType) ?: fallbackType
        val desc = HttpClient.stripHtml(meta["description"]?.jsonPrimitive?.contentOrNull)
        val year = meta["releaseInfo"]?.jsonPrimitive?.contentOrNull
            ?: meta["year"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val runtime = meta["runtime"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val rating = meta["imdbRating"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val cast = (meta["cast"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val directors = (meta["director"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val genres = ((meta["genres"] as? JsonArray) ?: (meta["genre"] as? JsonArray))
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val countries = meta["country"]?.jsonPrimitive?.contentOrNull
            ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()

        val videos = meta["videos"] as? JsonArray
        val servers = if (!videos.isNullOrEmpty()) {
            data class RawEp(val id: String, val name: String, val season: Int, val epNum: Int)

            val bySeason = LinkedHashMap<Int, MutableList<RawEp>>()
            videos.forEachIndexed { idx, vElem ->
                val vObj = vElem as? JsonObject ?: return@forEachIndexed
                val vidId = vObj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEachIndexed
                val season = vObj["season"]?.jsonPrimitive?.intOrNull ?: 1
                val epNum = vObj["episode"]?.jsonPrimitive?.intOrNull
                    ?: vObj["number"]?.jsonPrimitive?.intOrNull
                    ?: (idx + 1)
                val title = vObj["name"]?.jsonPrimitive?.contentOrNull
                    ?: vObj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val displayName = if (title.isNotBlank()) "Tập $epNum: $title" else "Tập $epNum"
                bySeason.getOrPut(season) { mutableListOf() } += RawEp(vidId, displayName, season, epNum)
            }

            // Place Season 1, 2, ... first (Specials Season 0 last), splitting EACH into 4K & 1080P multi-engine pools!
            val sortedSeasons = bySeason.entries
                .sortedWith(compareBy({ if (it.key <= 0) 1 else 0 }, { it.key }))

            val resultServers = mutableListOf<EpisodeServer>()
            sortedSeasons.forEach { (season, rawEps) ->
                val sortedEps = rawEps.sortedBy { it.epNum }
                val seasonPrefix = if (season <= 0) "Đặc biệt" else "Phần $season"

                val label4k = "ShowBox 4K • $seasonPrefix"
                val label1080 = "ShowBox 1080P • $seasonPrefix"

                resultServers += EpisodeServer(
                    serverName = label4k,
                    season = season,
                    episodes = sortedEps.map { ep ->
                        EpisodeItem(
                            id = "${TIER_4K}_${ep.id}",
                            name = ep.name,
                            slug = TIER_4K,
                            season = ep.season,
                            episodeNumber = ep.epNum,
                            serverName = label4k,
                            k20VideoId = ep.id
                        )
                    }
                )
                resultServers += EpisodeServer(
                    serverName = label1080,
                    season = season,
                    episodes = sortedEps.map { ep ->
                        EpisodeItem(
                            id = "${TIER_1080P}_${ep.id}",
                            name = ep.name,
                            slug = TIER_1080P,
                            season = ep.season,
                            episodeNumber = ep.epNum,
                            serverName = label1080,
                            k20VideoId = ep.id
                        )
                    }
                )
            }
            resultServers
        } else {
            // Standalone movie: expose Multi-Source 1080P, 4K UHD, and dedicated NoTorrent / MovieBox / 4KHDHub servers!
            fun movieServer(serverName: String, tier: String, epName: String) = EpisodeServer(
                serverName = serverName,
                season = 1,
                episodes = listOf(
                    EpisodeItem(
                        id = "${tier}_$id",
                        name = epName,
                        slug = tier,
                        season = 1,
                        episodeNumber = 1,
                        serverName = serverName,
                        k20VideoId = id
                    )
                )
            )
            listOf(
                movieServer("Quốc tế 1080p", TIER_1080P, "Full (1080P)"),
                movieServer("Quốc tế 4K", TIER_4K, "Full (4K)"),
                movieServer("NoTorrent HLS", TIER_NOTORRENT, "Full (HLS)"),
                movieServer("MovieBox Direct", TIER_MOVIEBOX, "Full (MP4)"),
                movieServer("4KHDHub R2", TIER_HDHUB, "Full (UHD)")
            )
        }

        val item = MovieItem(
            source = SourceId.SHOWBOX,
            id = id,
            title = name,
            originTitle = name,
            posterUrl = poster.ifBlank { bg },
            backdropUrl = bg.ifBlank { poster },
            year = year,
            quality = "4K/1080P",
            rating = rating,
            mediaType = mediaType,
            description = desc
        )

        return MovieDetail(
            item = item,
            description = desc,
            runtime = runtime,
            status = meta["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            genres = genres,
            countries = countries,
            directors = directors,
            cast = cast,
            servers = servers,
            imdbId = id
        )
    }

    private fun parseMediaType(raw: String): MediaType = when (raw.lowercase()) {
        "series" -> MediaType.SERIES
        "tv" -> MediaType.TV
        else -> MediaType.MOVIE
    }

    private fun normalizeLang(raw: String): String = when (raw.lowercase()) {
        "vie", "vi" -> "vi"
        "eng", "en" -> "en"
        else -> raw.ifBlank { "vi" }
    }

    private fun langLabel(raw: String): String = when (raw.lowercase()) {
        "vie", "vi" -> "Tiếng Việt"
        "eng", "en" -> "English"
        else -> raw.uppercase().ifBlank { "Phụ đề" }
    }

    private fun encodePathSegment(raw: String): String {
        return URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
    }

    companion object {
        const val TIER_4K = "showbox_4k"
        const val TIER_1080P = "showbox_1080p"
        const val TIER_NOTORRENT = "showbox_notorrent"
        const val TIER_MOVIEBOX = "showbox_moviebox"
        const val TIER_HDHUB = "showbox_hdhub"

        private const val ENGINE_SHOWBOX = "showbox"
        private const val ENGINE_NOTORRENT = "notorrent"
        private const val ENGINE_MOVIEBOX_V2 = "moviebox_v2"
        private const val ENGINE_MOVIEBOX_HYPER = "moviebox_hyper"
        private const val ENGINE_HDHUB = "hdhub"
        private const val ENGINE_CNCVERSE = "cncverse"

        private const val CINEMETA_BASE = "https://v3-cinemeta.strem.io"
        private const val OPENSUBTITLES_BASE = "https://opensubtitles-v3.strem.io"
        private const val STRAVO_V2_BASE = "https://v2.stravo.site/local"
        private const val PAGE_SIZE = 20
        private const val PER_ADDON_FETCH_TIMEOUT_MS = 5_500L
        private const val PREFLIGHT_TIMEOUT_MS = 2_800L
        private const val MAX_PREFLIGHT_PROBES = 10
        private const val MIN_VALID_BINARY_VIDEO_BYTES = 8L * 1024L * 1024L

        internal val BUILTIN_DIRECT_ADDONS = listOf(
            AddonEndpoint(
                id = ENGINE_NOTORRENT,
                label = "NoTorrent",
                baseUrl = "https://addon.notorrent2.workers.dev"
            ),
            AddonEndpoint(
                id = ENGINE_MOVIEBOX_V2,
                label = "MovieBox",
                baseUrl = "https://v2.stravo.site/local"
            ),
            AddonEndpoint(
                id = ENGINE_HDHUB,
                label = "4KHDHub",
                baseUrl = "https://hdhub.thevolecitor.qzz.io/eyJ0b3Jib3giOiJ1bnNldCIsInF1YWxpdGllcyI6IjIxNjBwLDEwODBwLDcyMHAiLCJzb3J0IjoiZGVzYyJ9"
            ),
            AddonEndpoint(
                id = ENGINE_MOVIEBOX_HYPER,
                label = "MovieBox",
                baseUrl = "https://hyper.stravo.site/local"
            ),
            AddonEndpoint(
                id = ENGINE_CNCVERSE,
                label = "CNCVerse",
                baseUrl = "https://cncverse.dpdns.org/u/p_0w1h8kl2m1r1eu"
            )
        )

        private val preflightClient: OkHttpClient by lazy {
            HttpClient.okHttp.newBuilder()
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        private val QUALITY_TOKEN_REGEX = Regex("""\b(2160p|4k|1080p|720p|480p)\b""", RegexOption.IGNORE_CASE)
        private val SIZE_TOKEN_REGEX = Regex("""\b(\d+(?:\.\d+)?\s*(?:GB|MB))\b""", RegexOption.IGNORE_CASE)
        private val GB_SIZE_REGEX = Regex("""\((\d+(?:\.\d+)?)\s*GB\)""", RegexOption.IGNORE_CASE)
        private val STRIP_SYMBOLS_REGEX = Regex("""[^\p{L}\p{N}\s\.\-•:|/\[\]\(\)\+&_']""")
        private val MULTI_SPACE_REGEX = Regex("""\s+""")

        fun isAddonTierSlug(slug: String): Boolean {
            return slug == TIER_4K ||
                slug == TIER_1080P ||
                slug == TIER_NOTORRENT ||
                slug == TIER_MOVIEBOX ||
                slug == TIER_HDHUB
        }

        internal fun stripNonTypographySymbols(raw: String): String {
            return STRIP_SYMBOLS_REGEX.replace(raw, " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()
        }

        internal fun isBlockedNonVideoUrl(url: String): Boolean {
            val lower = url.lowercase()
            return lower.contains("hubdrive.") ||
                lower.contains("hubcloud.") ||
                lower.contains("gdflix.") ||
                lower.contains("cryptonewz.") ||
                lower.contains("/dl.php?") ||
                lower.endsWith("/configure") ||
                lower.contains("/signin.mp4") ||
                lower.contains("/ablauf-none.mp4")
        }

        internal fun isBlockedStreamCandidate(url: String, rawName: String, rawTitle: String): Boolean {
            if (isBlockedNonVideoUrl(url)) return true
            val combined = "$rawName $rawTitle".lowercase()
            return combined.contains("download only") ||
                combined.contains("you must sign in") ||
                combined.contains("stop working on") ||
                combined.contains("open configure") ||
                combined.contains("dublado")
        }

        private fun isForeignOnlyDub(label: String): Boolean {
            val lower = label.lowercase()
            return lower.contains("audio latino") ||
                lower.contains("spanish") ||
                lower.contains("francais") ||
                lower.contains("italiano")
        }

        private fun isUltraHeavyRemux(label: String): Boolean {
            if (label.contains("REMUX", ignoreCase = true)) return true
            val gb = GB_SIZE_REGEX.find(label)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: return false
            return gb > 28.0
        }

        private fun streamQualityRank(stream: StreamSource): Int {
            val q = "${stream.qualityLabel} ${stream.name}".lowercase()
            val resScore = when {
                q.contains("2160") || q.contains("4k") -> 40
                q.contains("1080") -> 35
                q.contains("720") -> 25
                q.contains("480") -> 15
                else -> 20
            }
            val protoBonus = when {
                stream.isHls -> 8
                stream.isDash -> 5
                else -> 4
            }
            return resScore + protoBonus
        }

        private fun inferQualityFromText(text: String): String {
            val hit = QUALITY_TOKEN_REGEX.find(text)?.value?.uppercase() ?: return ""
            return if (hit == "2160P") "4K" else hit
        }

        private fun extractSizeFromText(text: String): String {
            return SIZE_TOKEN_REGEX.find(text)?.groupValues?.getOrNull(1)?.uppercase()?.replace(MULTI_SPACE_REGEX, " ").orEmpty()
        }

        private fun formatBytesCompact(bytes: Long): String {
            if (bytes <= 0L) return ""
            val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
            return if (gb >= 1.0) {
                String.format(Locale.US, "%.2f GB", gb)
            } else {
                val mb = bytes.toDouble() / (1024.0 * 1024.0)
                String.format(Locale.US, "%.0f MB", mb)
            }
        }

        private fun normalizeProviderLabel(rawName: String, fallbackPrefix: String): String {
            val clean = stripNonTypographySymbols(rawName)
            val lower = clean.lowercase()
            return when {
                clean.isBlank() || lower == "none" || lower == "null" -> fallbackPrefix
                lower.contains("notorrent") || lower.contains("mpv player") || lower.contains("vlc player") || lower.contains("mvp player") -> "NoTorrent"
                lower.contains("cncverse") -> "CNCVerse"
                lower.contains("4khdhub") || lower.contains("hdhub") -> "4KHDHub"
                lower.contains("stravo") || lower.contains("hyper") || lower.contains("moviebox") -> "MovieBox"
                lower.contains("showbox") -> "ShowBox"
                else -> clean.take(22)
            }
        }

        private fun extractCleanDetailSnippet(rawName: String, rawTitle: String): String {
            val clean = stripNonTypographySymbols(rawTitle)
                .replace(Regex("""\[(?:FREE TRIAL|NEW FREE|FREE|FSLv2|FSL)]""", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("""-\s*Notorrent\b""", RegexOption.IGNORE_CASE), " ")
                .replace(SIZE_TOKEN_REGEX, " ")
                .replace("[]", " ")
                .replace(MULTI_SPACE_REGEX, " ")
                .trim(' ', '•', '-', '|')
            if (clean.isNotBlank()) {
                val firstPart = clean.substringBefore("•").trim(' ', '-', '|')
                if (firstPart.length >= 3) return firstPart
                return clean
            }
            return stripNonTypographySymbols(rawName)
        }

        private fun parseTotalBytesFromHeaders(contentRange: String?, contentLength: String?, statusCode: Int): Long {
            if (!contentRange.isNullOrBlank() && contentRange.contains('/')) {
                val totalStr = contentRange.substringAfterLast('/').trim()
                totalStr.toLongOrNull()?.let { return it }
            }
            if (statusCode == 200 && !contentLength.isNullOrBlank()) {
                contentLength.trim().toLongOrNull()?.let { return it }
            }
            return -1L
        }

        private val CINEMETA_GENRES = listOf(
            GenreItem("Action", "Hành Động"),
            GenreItem("Adventure", "Phiêu Lưu"),
            GenreItem("Animation", "Hoạt Hình"),
            GenreItem("Comedy", "Hài Hước"),
            GenreItem("Crime", "Hình Sự"),
            GenreItem("Drama", "Chính Kịch"),
            GenreItem("Fantasy", "Giả Tưởng"),
            GenreItem("Horror", "Kinh Dị"),
            GenreItem("Mystery", "Bí Ẩn"),
            GenreItem("Romance", "Lãng Mạn"),
            GenreItem("Sci-Fi", "Khoa Học Viễn Tưởng"),
            GenreItem("Thriller", "Giật Gân"),
            GenreItem("Documentary", "Tài Liệu"),
            GenreItem("Family", "Gia Đình")
        )
    }
}
