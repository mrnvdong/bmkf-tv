package com.bmkf.tv.data.source

import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.DEFAULT_NGUONC_API_URL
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/**
 * Dual-engine provider for [SourceId.K20]:
 * 1. **NguonC REST API Mode** (`https://phim.nguonc.com/api`, default):
 *    Serves 33,800+ movies/series across 5 catalogs and 18 genres, and pairs with [MovieRepository]
 *    for automatic Direct-HLS cross-upgrading via KKPhim/VSMOV.
 * 2. **Custom Stremio Addon Mode**:
 *    Automatically activates if the user enters a custom Stremio `https://.../manifest.json` URL in Settings.
 */
class K20StremioProvider(
    private val manifestUrlProvider: () -> String
) : MovieSourceProvider {

    override val sourceId: SourceId = SourceId.K20

    internal data class StremioCatalogDef(
        val type: String,
        val id: String,
        val name: String,
        val genres: List<GenreItem>,
        val supportsSearch: Boolean
    )

    private var cachedManifestUrl: String? = null
    private var cachedCatalogDefs: List<StremioCatalogDef>? = null

    fun isNguonCMode(): Boolean {
        val raw = manifestUrlProvider().trim().lowercase()
        if (raw.isBlank()) return true
        if (raw.contains("phim.nguonc.com")) return true
        if (raw.contains("sc.k-20.xyz")) return true
        return !raw.endsWith("/manifest.json")
    }

    private fun nguonCApiBase(): String {
        val raw = manifestUrlProvider().trim()
        return if (raw.contains("phim.nguonc.com", ignoreCase = true)) {
            raw.trimEnd('/').let { if (it.endsWith("/api")) it else "$it/api" }
        } else {
            DEFAULT_NGUONC_API_URL
        }
    }

    fun baseUrl(): String {
        if (isNguonCMode()) return ""
        val manifest = manifestUrlProvider().trim()
        return manifest.removeSuffix("/manifest.json").trimEnd('/')
    }

    private suspend fun ensureManifest(): List<StremioCatalogDef> {
        val url = manifestUrlProvider().trim()
        if (cachedManifestUrl == url && !cachedCatalogDefs.isNullOrEmpty()) {
            return cachedCatalogDefs!!
        }
        val raw = HttpClient.getString(url)
        val parsed = parseManifestCatalogs(raw)
        cachedManifestUrl = url
        cachedCatalogDefs = parsed
        return parsed
    }

    override suspend fun getCatalogTabs(): List<CatalogTab> {
        if (isNguonCMode()) {
            return listOf(
                CatalogTab("phim-moi-cap-nhat", "Mới cập nhật", MediaType.MOVIE, NGUONC_GENRES),
                CatalogTab("phim-bo", "Phim bộ", MediaType.SERIES, NGUONC_GENRES),
                CatalogTab("phim-le", "Phim lẻ", MediaType.MOVIE, NGUONC_GENRES),
                CatalogTab("hoat-hinh", "Hoạt hình", MediaType.SERIES, NGUONC_GENRES),
                CatalogTab("tv-shows", "TV Shows", MediaType.SERIES, NGUONC_GENRES)
            )
        }
        val defs = runCatching { ensureManifest() }.getOrDefault(defaultFallbackDefs())
        return defs.map { def ->
            CatalogTab(
                id = "${def.type}|${def.id}",
                title = def.name,
                mediaType = parseMediaType(def.type),
                genres = def.genres
            )
        }
    }

    override suspend fun getHomeSections(): List<HomeSection> = coroutineScope {
        if (isNguonCMode()) {
            val newest = async { runCatching { getCatalog("phim-moi-cap-nhat", 1).items }.getOrDefault(emptyList()) }
            val series = async { runCatching { getCatalog("phim-bo", 1).items }.getOrDefault(emptyList()) }
            return@coroutineScope listOf(
                HomeSection("nc_newest", "NguonC • Mới cập nhật", SourceId.K20, "phim-moi-cap-nhat", newest.await()),
                HomeSection("nc_series", "NguonC • Phim bộ tuyển chọn", SourceId.K20, "phim-bo", series.await())
            ).filter { it.movies.isNotEmpty() }
        }

        val defs = runCatching { ensureManifest() }.getOrDefault(defaultFallbackDefs())
        val featuredIds = listOf("nguonc-movie", "vsmov-4k")
        val chosen = featuredIds.mapNotNull { id -> defs.firstOrNull { it.id == id } }
            .ifEmpty { defs.take(2) }

        chosen.map { def ->
            async {
                val movies = runCatching {
                    getCatalog("${def.type}|${def.id}", page = 1).items
                }.getOrDefault(emptyList())
                HomeSection(
                    id = "k20_${def.id}",
                    title = "Addon • ${def.name}",
                    source = SourceId.K20,
                    catalogId = "${def.type}|${def.id}",
                    movies = movies
                )
            }
        }.awaitAll().filter { it.movies.isNotEmpty() }
    }

    override suspend fun getCatalog(
        catalogId: String,
        page: Int,
        genre: String?
    ): PagedMovies = coroutineScope {
        if (isNguonCMode()) {
            // NguonC returns 10 items per API page; fetch 2 consecutive API pages in parallel = 20 items per TV grid page
            val apiPage1 = (page - 1) * 2 + 1
            val apiPage2 = apiPage1 + 1
            fun buildNguonCUrl(p: Int): String = when {
                !genre.isNullOrBlank() -> "${nguonCApiBase()}/films/the-loai/$genre?page=$p"
                catalogId == "phim-moi-cap-nhat" || catalogId.endsWith("nguonc-movie") ->
                    "${nguonCApiBase()}/films/phim-moi-cap-nhat?page=$p"
                catalogId.endsWith("nguonc-series") ->
                    "${nguonCApiBase()}/films/danh-sach/phim-bo?page=$p"
                else -> "${nguonCApiBase()}/films/danh-sach/$catalogId?page=$p"
            }
            val p1Deferred = async { parseNguonCListResponse(HttpClient.getString(buildNguonCUrl(apiPage1)), apiPage1) }
            val p2Deferred = async {
                runCatching { parseNguonCListResponse(HttpClient.getString(buildNguonCUrl(apiPage2)), apiPage2) }
                    .getOrNull()
            }
            val p1 = p1Deferred.await()
            val p2 = p2Deferred.await()
            val merged = (p1.items + p2?.items.orEmpty()).distinctBy { it.id }
            return@coroutineScope PagedMovies(
                items = merged,
                page = page,
                hasMore = p2?.hasMore ?: p1.hasMore
            )
        }

        val (type, id) = splitCatalogKey(catalogId)
        val skip = (page - 1) * PAGE_SIZE
        val extraParts = mutableListOf<String>()
        if (!genre.isNullOrBlank()) {
            extraParts += "genre=${encodePathSegment(genre)}"
        }
        if (skip > 0) {
            extraParts += "skip=$skip"
        }
        val extraSuffix = if (extraParts.isNotEmpty()) "/${extraParts.joinToString("&")}" else ""
        val url = "${baseUrl()}/catalog/$type/$id$extraSuffix.json"
        val raw = HttpClient.getString(url)
        val items = parseCatalogMetas(raw, parseMediaType(type))
        PagedMovies(items = items, page = page, hasMore = items.size >= 15)
    }

    override suspend fun getGenres(): List<GenreItem> {
        if (isNguonCMode()) return NGUONC_GENRES
        val defs = runCatching { ensureManifest() }.getOrDefault(emptyList())
        return defs.firstOrNull { it.genres.isNotEmpty() }?.genres.orEmpty()
    }

    override suspend fun search(query: String, page: Int): List<MovieItem> = coroutineScope {
        if (isNguonCMode()) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val raw = HttpClient.getString("${nguonCApiBase()}/films/search?keyword=$encoded&page=$page")
            return@coroutineScope parseNguonCListResponse(raw, page).items
        }
        if (page > 1) return@coroutineScope emptyList()
        val defs = runCatching { ensureManifest() }.getOrDefault(defaultFallbackDefs())
        val searchable = defs.filter { it.supportsSearch }.take(6)
        val encodedQuery = encodePathSegment(query.trim())

        val allResults = searchable.map { def ->
            async {
                runCatching {
                    val url = "${baseUrl()}/catalog/${def.type}/${def.id}/search=$encodedQuery.json"
                    val raw = HttpClient.getString(url)
                    parseCatalogMetas(raw, parseMediaType(def.type))
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()

        allResults.distinctBy { it.id }
    }

    override suspend fun getMovieDetail(id: String, mediaType: MediaType): MovieDetail {
        if (isNguonCMode()) {
            val slug = stripLegacyPrefix(id)
            val raw = HttpClient.getString("${nguonCApiBase()}/film/$slug")
            return parseNguonCDetailResponse(raw, slug)
        }
        val stremioType = toStremioType(mediaType)
        val encodedId = encodePathSegment(id)
        val url = "${baseUrl()}/meta/$stremioType/$encodedId.json"
        val raw = HttpClient.getString(url)
        return parseMetaDetail(raw, id, mediaType)
    }

    override suspend fun resolveStream(episode: EpisodeItem, detail: MovieDetail): List<StreamSource> {
        if (isNguonCMode() || episode.streamUrl.isNotBlank() || episode.embedUrl.isNotBlank()) {
            val referer = when {
                episode.embedUrl.contains("streamvsmov.com", ignoreCase = true) -> "https://vsmov.com/"
                else -> "https://phim.nguonc.com/"
            }
            return StreamResolver.resolveDirectOrEmbed(
                label = episode.serverName.ifBlank { "NguonC" },
                streamUrl = episode.streamUrl,
                embedUrl = episode.embedUrl,
                defaultHeaders = mapOf(
                    "User-Agent" to HttpClient.DEFAULT_USER_AGENT,
                    "Referer" to referer
                ),
                k20BaseUrl = baseUrl()
            )
        }
        val stremioType = toStremioType(detail.item.mediaType)
        val videoId = episode.k20VideoId.ifBlank { detail.item.id }
        val encodedId = encodePathSegment(videoId)
        val url = "${baseUrl()}/stream/$stremioType/$encodedId.json"
        val raw = HttpClient.getString(url)
        return parseStreamsResponse(raw)
    }

    internal fun parseNguonCListResponse(raw: String, page: Int): PagedMovies {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val itemsArr = root["items"] as? JsonArray ?: JsonArray(emptyList())
        val items = itemsArr.mapNotNull { elem ->
            (elem as? JsonObject)?.let(::parseNguonCMovieItem)
        }
        val paginate = root["paginate"] as? JsonObject
        val currentPage = paginate?.get("current_page")?.jsonPrimitive?.intOrNull ?: page
        val totalPage = paginate?.get("total_page")?.jsonPrimitive?.intOrNull ?: 1
        return PagedMovies(
            items = items,
            page = currentPage,
            hasMore = currentPage < totalPage && items.isNotEmpty()
        )
    }

    internal fun parseNguonCDetailResponse(raw: String, fallbackSlug: String): MovieDetail {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val movieObj = root["movie"] as? JsonObject ?: root
        val baseItem = parseNguonCMovieItem(movieObj)
            ?: MovieItem(source = SourceId.K20, id = fallbackSlug, title = fallbackSlug)

        val genres = mutableListOf<String>()
        val countries = mutableListOf<String>()
        var yearFromCategory = ""
        var isSeriesFromCategory = false

        (movieObj["category"] as? JsonObject)?.values?.forEach { groupElem ->
            val gObj = groupElem as? JsonObject ?: return@forEach
            val groupName = gObj["group"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            val listNames = (gObj["list"] as? JsonArray)?.mapNotNull {
                (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()
            }.orEmpty()
            when {
                groupName.contains("Thể loại", ignoreCase = true) -> genres += listNames
                groupName.contains("Quốc gia", ignoreCase = true) -> countries += listNames
                groupName.contains("Năm", ignoreCase = true) -> yearFromCategory = listNames.firstOrNull().orEmpty()
                groupName.contains("Định dạng", ignoreCase = true) -> {
                    if (listNames.any { it.contains("Phim bộ", ignoreCase = true) || it.contains("TV", ignoreCase = true) }) {
                        isSeriesFromCategory = true
                    }
                }
            }
        }

        val directors = movieObj["director"]?.jsonPrimitive?.contentOrNull
            ?.split(",")?.map { it.trim() }
            ?.filter { it.isNotBlank() && !it.equals("Đang cập nhật", true) }
            .orEmpty()
        val cast = movieObj["casts"]?.jsonPrimitive?.contentOrNull
            ?.split(",")?.map { it.trim() }
            ?.filter { it.isNotBlank() && !it.equals("Đang cập nhật", true) }
            .orEmpty()

        val servers = (movieObj["episodes"] as? JsonArray)?.mapNotNull { srvElem ->
            val srvObj = srvElem as? JsonObject ?: return@mapNotNull null
            val srvName = srvObj["server_name"]?.jsonPrimitive?.contentOrNull
                ?.replace(Regex("\\s+"), " ")?.trim().orEmpty().ifBlank { "NguonC" }
            val epItems = srvObj["items"] as? JsonArray ?: return@mapNotNull null
            val eps = epItems.mapIndexedNotNull { idx, epElem ->
                val epObj = epElem as? JsonObject ?: return@mapNotNull null
                val rawName = epObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                val displayName = when {
                    rawName.isBlank() -> "Tập ${idx + 1}"
                    rawName.all(Char::isDigit) -> "Tập $rawName"
                    else -> rawName
                }
                val epSlug = epObj["slug"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val m3u8 = epObj["m3u8"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val embed = epObj["embed"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (m3u8.isBlank() && embed.isBlank()) return@mapNotNull null
                EpisodeItem(
                    id = "nc_${srvName}_${epSlug.ifBlank { idx.toString() }}",
                    name = displayName,
                    slug = epSlug,
                    season = 1,
                    episodeNumber = extractEpisodeNumber(rawName, idx + 1),
                    serverName = srvName,
                    streamUrl = m3u8,
                    embedUrl = embed
                )
            }
            if (eps.isEmpty()) null else EpisodeServer(serverName = srvName, season = 1, episodes = eps)
        }.orEmpty()

        val totalEpsInt = movieObj["total_episodes"]?.jsonPrimitive?.intOrNull ?: 1
        val finalMediaType = if (isSeriesFromCategory || totalEpsInt > 1 || servers.any { it.episodes.size > 1 }) {
            MediaType.SERIES
        } else {
            baseItem.mediaType
        }
        val finalItem = baseItem.copy(
            year = baseItem.year.ifBlank { yearFromCategory },
            mediaType = finalMediaType
        )
        val imdbId = (movieObj["imdb"] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
        val tmdbId = (movieObj["tmdb"] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()

        return MovieDetail(
            item = finalItem,
            description = HttpClient.stripHtml(movieObj["description"]?.jsonPrimitive?.contentOrNull),
            runtime = movieObj["time"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            status = movieObj["current_episode"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            episodeTotal = movieObj["total_episodes"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            genres = genres.distinct(),
            countries = countries.distinct(),
            directors = directors,
            cast = cast,
            servers = servers,
            imdbId = imdbId,
            tmdbId = tmdbId
        )
    }

    private fun parseNguonCMovieItem(obj: JsonObject): MovieItem? {
        val slug = obj["slug"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { slug }
        val origin = obj["original_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val thumb = obj["thumb_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val poster = obj["poster_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val year = obj["year"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val quality = obj["quality"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val lang = obj["language"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val currentEp = obj["current_episode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val totalEps = obj["total_episodes"]?.jsonPrimitive?.intOrNull ?: 1
        val isSeries = totalEps > 1 ||
            currentEp.contains("Tập", ignoreCase = true) ||
            currentEp.contains("/", ignoreCase = true)

        return MovieItem(
            source = SourceId.K20,
            id = slug,
            title = name,
            originTitle = origin,
            posterUrl = thumb.ifBlank { poster },
            backdropUrl = poster.ifBlank { thumb },
            year = year,
            quality = quality.ifBlank { "HD" },
            lang = lang,
            episodeCurrent = currentEp,
            mediaType = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
            description = HttpClient.stripHtml(obj["description"]?.jsonPrimitive?.contentOrNull),
            isAdult = AdultContentFilter.detectFromJson(obj)
        )
    }

    internal fun stripLegacyPrefix(rawId: String): String {
        return rawId
            .removePrefix("nguonc:")
            .removePrefix("kkphim:")
            .removePrefix("vsmov:")
            .removePrefix("stp:")
            .removePrefix("clbpx:")
            .substringBefore(':')
            .trim()
    }

    internal fun parseManifestCatalogs(raw: String): List<StremioCatalogDef> {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val catalogs = root["catalogs"] as? JsonArray ?: return emptyList()
        return catalogs.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: id
            val extras = obj["extra"] as? JsonArray
            var supportsSearch = false
            val genres = mutableListOf<GenreItem>()
            extras?.forEach { extraElem ->
                val eObj = extraElem as? JsonObject ?: return@forEach
                val eName = eObj["name"]?.jsonPrimitive?.contentOrNull
                if (eName == "search") supportsSearch = true
                if (eName == "genre") {
                    (eObj["options"] as? JsonArray)?.forEach { opt ->
                        val label = opt.jsonPrimitive.contentOrNull.orEmpty()
                        if (label.isNotBlank()) {
                            genres += GenreItem(slug = label, name = label)
                        }
                    }
                }
            }
            StremioCatalogDef(type, id, name, genres, supportsSearch)
        }
    }

    internal fun parseCatalogMetas(raw: String, fallbackType: MediaType): List<MovieItem> {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val metas = root["metas"] as? JsonArray ?: return emptyList()
        return metas.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: id
            val poster = obj["poster"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val bg = obj["background"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull
            val desc = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val year = obj["releaseInfo"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val badge = id.substringBefore(':', "").uppercase()

            MovieItem(
                source = SourceId.K20,
                id = id,
                title = name,
                posterUrl = poster.ifBlank { bg },
                backdropUrl = bg.ifBlank { poster },
                year = year,
                quality = badge,
                episodeCurrent = desc.takeIf { it.length <= 42 }.orEmpty(),
                mediaType = typeStr?.let(::parseMediaType) ?: fallbackType,
                description = desc,
                isAdult = AdultContentFilter.detectFromJson(obj)
            )
        }
    }

    internal fun parseMetaDetail(raw: String, fallbackId: String, fallbackType: MediaType): MovieDetail {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val meta = root["meta"] as? JsonObject ?: root
        val id = meta["id"]?.jsonPrimitive?.contentOrNull ?: fallbackId
        val name = meta["name"]?.jsonPrimitive?.contentOrNull ?: id
        val poster = meta["poster"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val bg = meta["background"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val mediaType = meta["type"]?.jsonPrimitive?.contentOrNull?.let(::parseMediaType) ?: fallbackType
        val desc = HttpClient.stripHtml(meta["description"]?.jsonPrimitive?.contentOrNull)
        val year = meta["releaseInfo"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val runtime = meta["runtime"]?.jsonPrimitive?.contentOrNull.orEmpty()

        val cast = (meta["cast"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val directors = (meta["director"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val genres = (meta["genres"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()

        val videos = meta["videos"] as? JsonArray
        val servers = if (!videos.isNullOrEmpty()) {
            val bySeason = LinkedHashMap<Int, MutableList<EpisodeItem>>()
            videos.forEachIndexed { idx, vElem ->
                val vObj = vElem as? JsonObject ?: return@forEachIndexed
                val vidId = vObj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEachIndexed
                val rawTitle = vObj["title"]?.jsonPrimitive?.contentOrNull
                    ?: vObj["name"]?.jsonPrimitive?.contentOrNull
                    ?: "${idx + 1}"
                val season = vObj["season"]?.jsonPrimitive?.intOrNull ?: 1
                val epNum = vObj["episode"]?.jsonPrimitive?.intOrNull ?: (idx + 1)
                val displayName = if (rawTitle.all(Char::isDigit)) "Tập $rawTitle" else rawTitle

                bySeason.getOrPut(season) { mutableListOf() } += EpisodeItem(
                    id = vidId,
                    name = displayName,
                    season = season,
                    episodeNumber = epNum,
                    serverName = if (season > 1) "K20 • Phần $season" else "K20 Addon",
                    k20VideoId = vidId
                )
            }
            bySeason.entries.sortedBy { it.key }.map { (season, eps) ->
                EpisodeServer(
                    serverName = if (bySeason.size > 1) "Phần $season (K20)" else "Danh sách tập (K20)",
                    season = season,
                    episodes = eps.sortedBy { it.episodeNumber }
                )
            }
        } else {
            val label = if (mediaType == MediaType.TV) "Trực tiếp" else "Full"
            listOf(
                EpisodeServer(
                    serverName = "K20 Addon",
                    season = 1,
                    episodes = listOf(
                        EpisodeItem(
                            id = id,
                            name = label,
                            season = 1,
                            episodeNumber = 1,
                            serverName = "K20 Addon",
                            k20VideoId = id
                        )
                    )
                )
            )
        }

        val item = MovieItem(
            source = SourceId.K20,
            id = id,
            title = name,
            posterUrl = poster.ifBlank { bg },
            backdropUrl = bg.ifBlank { poster },
            year = year,
            quality = id.substringBefore(':', "K20").uppercase(),
            mediaType = mediaType,
            description = desc
        )

        return MovieDetail(
            item = item,
            description = desc,
            runtime = runtime,
            genres = genres,
            directors = directors,
            cast = cast,
            servers = servers
        )
    }

    internal fun parseStreamsResponse(raw: String): List<StreamSource> {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val streams = root["streams"] as? JsonArray ?: return emptyList()
        return streams.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val externalUrl = obj["externalUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (url.isBlank() && externalUrl.isBlank()) return@mapNotNull null

            val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                .replace("\n", " • ")
            val displayName = listOf(name, title).filter { it.isNotBlank() }.joinToString(" — ").ifBlank { "K20 Stream" }

            val headers = mutableMapOf<String, String>()
            val reqHeaders = obj["behaviorHints"]?.jsonObject
                ?.get("proxyHeaders")?.jsonObject
                ?.get("request") as? JsonObject
            reqHeaders?.forEach { (k, v) ->
                v.jsonPrimitive.contentOrNull?.let { headers[k] = it }
            }

            val subtitles = (obj["subtitles"] as? JsonArray)?.mapNotNull { sElem ->
                val sObj = sElem as? JsonObject ?: return@mapNotNull null
                val sUrl = sObj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (sUrl.isBlank()) return@mapNotNull null
                val lang = sObj["lang"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                val label = when (lang) {
                    "vie", "vi" -> "Tiếng Việt"
                    "eng", "en" -> "English"
                    else -> lang.uppercase().ifBlank { "Phụ đề" }
                }
                SubtitleTrack(
                    url = sUrl,
                    language = if (lang == "vie") "vi" else if (lang == "eng") "en" else lang.ifBlank { "vi" },
                    label = label
                )
            }.orEmpty().sortedBy { if (it.language == "vi") 0 else 1 }

            val targetUrl = url.ifBlank { externalUrl }
            val isWebOnly = url.isBlank() && externalUrl.isNotBlank()

            StreamSource(
                name = displayName,
                url = targetUrl,
                isHls = !isWebOnly && targetUrl.contains(".m3u8", ignoreCase = true),
                isWebViewFallback = isWebOnly,
                headers = headers,
                subtitles = subtitles
            )
        }
    }

    private fun splitCatalogKey(key: String): Pair<String, String> {
        val parts = key.split("|", limit = 2)
        return if (parts.size == 2) parts[0] to parts[1] else "movie" to key
    }

    private fun parseMediaType(raw: String): MediaType = when (raw.lowercase()) {
        "series" -> MediaType.SERIES
        "tv", "channel" -> MediaType.TV
        else -> MediaType.MOVIE
    }

    private fun toStremioType(mediaType: MediaType): String = when (mediaType) {
        MediaType.SERIES -> "series"
        MediaType.TV -> "tv"
        MediaType.MOVIE -> "movie"
    }

    private fun encodePathSegment(raw: String): String {
        return URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
    }

    private fun defaultFallbackDefs(): List<StremioCatalogDef> = listOf(
        StremioCatalogDef("movie", "nguonc-movie", "NguonC • Phim Lẻ", emptyList(), true),
        StremioCatalogDef("series", "nguonc-series", "NguonC • Phim Bộ", emptyList(), true),
        StremioCatalogDef("movie", "stp-movie", "STP • Phim Lẻ", emptyList(), true),
        StremioCatalogDef("series", "stp-series", "STP • Phim Bộ", emptyList(), true),
        StremioCatalogDef("movie", "clbpx-movie", "CLBPX • Phim Lẻ", emptyList(), true),
        StremioCatalogDef("movie", "vsmov-4k", "VSMOV • Phim 4K", emptyList(), true),
        StremioCatalogDef("tv", "sports-live", "K20 • Thể Thao Trực Tiếp", emptyList(), false)
    )

    companion object {
        private const val PAGE_SIZE = 20

        internal val NGUONC_GENRES = listOf(
            GenreItem("hanh-dong", "Hành Động"),
            GenreItem("tinh-cam", "Tình Cảm"),
            GenreItem("hai-huoc", "Hài Hước"),
            GenreItem("co-trang", "Cổ Trang"),
            GenreItem("tam-ly", "Tâm Lý"),
            GenreItem("hinh-su", "Hình Sự"),
            GenreItem("chien-tranh", "Chiến Tranh"),
            GenreItem("the-thao", "Thể Thao"),
            GenreItem("vo-thuat", "Võ Thuật"),
            GenreItem("vien-tuong", "Viễn Tưởng"),
            GenreItem("phieu-luu", "Phiêu Lưu"),
            GenreItem("khoa-hoc", "Khoa Học"),
            GenreItem("kinh-di", "Kinh Dị"),
            GenreItem("am-nhac", "Âm Nhạc"),
            GenreItem("than-thoai", "Thần Thoại"),
            GenreItem("tai-lieu", "Tài Liệu"),
            GenreItem("gia-dinh", "Gia Đình"),
            GenreItem("chinh-kich", "Chính Kịch")
        )
    }
}
