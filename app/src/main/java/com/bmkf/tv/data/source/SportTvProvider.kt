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
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.network.StreamSpeedTester
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Unified SPORT TV provider combining ALL 6 live sports engines:
 * 1. **Gà Vàng TV** (`gavang69.com`) — Vietnamese BLV Football & NBA Basketball (Tencent/Alibaba CDN HLS + FLV)
 * 2. **Xôi Chè TV** (`xoiche.live`) — Vietnamese BLV Football & Multi-Sport REST API (HLS + FLV)
 * 3. **Cola TV** (`colatv111.live`) — Vietnamese BLV + Official HD Broadcast Football & Basketball (Multi-CDN HLS + FLV)
 * 4. **Xôi Lạc TV** (`xoilacz.ca`) — Vietnamese BLV Football & Multi-Sport (HTTP-FLV / HLS)
 * 5. **HighFly Sports** (`sports.highfly.dev/.../manifest.json`) — Direct FHD 1080P live sports HLS streams
 * 6. **Nuvio Live Sports** (`nuviosports.xyz/.../collections.json` + `manifest.json`) — Live matches, 24/7 TV & Replays
 *
 * Includes automatic proxy-unwrapping to Direct CDN, filtering of donate/tip/unavailable placeholders,
 * and parallel real-time speed benchmarking via [StreamSpeedTester] so non-lagging servers always play first.
 */
class SportTvProvider(
    private val configUrlProvider: () -> String,
    private val highFlyUrlProvider: () -> String = { "" },
    private val xoiLacUrlProvider: () -> String = { "" },
    private val gaVangUrlProvider: () -> String = { "" },
    private val xoiCheUrlProvider: () -> String = { "" },
    private val colaTvUrlProvider: () -> String = { "" },
    private val colaTvApiUrlProvider: () -> String = { "" },
    private val sutBongUrlProvider: () -> String = { "" },
    private val sutBongApiUrlProvider: () -> String = { "" },
    private val sportXzUrlProvider: () -> String = { "" }
) : MovieSourceProvider {

    override val sourceId: SourceId = SourceId.SPORT_TV

    private val xoiLacClient = XoiLacClient(entryUrlProvider = xoiLacUrlProvider)
    private val gaVangClient = GaVangClient(entryUrlProvider = gaVangUrlProvider)
    private val xoiCheClient = XoiCheClient(entryUrlProvider = xoiCheUrlProvider)
    private val colaTvClient = ColaTvClient(
        entryUrlProvider = colaTvUrlProvider,
        apiUrlProvider = colaTvApiUrlProvider
    )
    private val sutBongClient = SutBongClient(
        entryUrlProvider = sutBongUrlProvider,
        apiUrlProvider = sutBongApiUrlProvider
    )
    private val sportXzClient = SportXzClient(entryUrlProvider = sportXzUrlProvider)
    private var cachedConfigKey: String? = null
    private var cachedTabs: List<CatalogTab>? = null

    fun baseUrl(): String {
        val raw = configUrlProvider().trim()
        return raw
            .removeSuffix("/collections.json")
            .removeSuffix("/manifest.json")
            .trimEnd('/')
    }

    fun highFlyBaseUrl(): String {
        val raw = highFlyUrlProvider().trim()
        return raw
            .removeSuffix("/manifest.json")
            .trimEnd('/')
    }

    override suspend fun getCatalogTabs(): List<CatalogTab> = coroutineScope {
        val nuvioUrl = configUrlProvider().trim()
        val hfUrl = highFlyUrlProvider().trim()
        val xlUrl = xoiLacUrlProvider().trim()
        val gvUrl = gaVangUrlProvider().trim()
        val xcUrl = xoiCheUrlProvider().trim()
        val clUrl = colaTvUrlProvider().trim()
        val sbUrl = sutBongUrlProvider().trim()
        val sxUrl = sportXzUrlProvider().trim()
        val orderedBlvKeys = MovieSpeedRegistry.sortSportShortKeys(listOf("gv", "sb", "sx", "xc", "cl", "xl"))
        val key = "$nuvioUrl|$hfUrl|$xlUrl|$gvUrl|$xcUrl|$clUrl|$sbUrl|$sxUrl|${orderedBlvKeys.joinToString(",")}"
        if (cachedConfigKey == key && !cachedTabs.isNullOrEmpty()) {
            return@coroutineScope cachedTabs!!
        }

        val nuvioBase = baseUrl()
        val hfBase = highFlyBaseUrl()

        val hfManifestDeferred = async {
            if (hfBase.isNotBlank()) runCatching { HttpClient.getString("$hfBase/manifest.json") }.getOrNull() else null
        }
        val nuvioManifestDeferred = async {
            if (nuvioBase.isNotBlank()) runCatching { HttpClient.getString("$nuvioBase/manifest.json") }.getOrNull() else null
        }
        val nuvioCollectionsDeferred = async {
            if (nuvioBase.isNotBlank()) {
                val colUrl = if (nuvioUrl.endsWith("/collections.json")) nuvioUrl else "$nuvioBase/collections.json"
                runCatching { HttpClient.getString(colUrl) }.getOrNull()
            } else null
        }

        val hfTabs = hfManifestDeferred.await()?.let(::parseHighFlyManifestTabs).orEmpty()
        val manifestTabs = nuvioManifestDeferred.await()?.let(::parseManifestTabs).orEmpty()
        val collectionTabs = nuvioCollectionsDeferred.await()?.let(::parseCollectionsTabs).orEmpty()

        val merged = LinkedHashMap<String, CatalogTab>()

        // Unified Smart 6-Broadcaster Merged Match Catalog (1 match card = all VN BLV + SportXZ HD servers in 1 click!)
        val activeBroadcasterCount = listOf(gvUrl, sbUrl, sxUrl, xcUrl, clUrl, xlUrl).count { it.isNotBlank() }
        if (activeBroadcasterCount >= 2) {
            merged["all|merged"] = CatalogTab("all|merged", "Gộp $activeBroadcasterCount Đài · Tất cả trận", MediaType.TV)
            merged["all|live"] = CatalogTab("all|live", "Gộp $activeBroadcasterCount Đài · Đang đấu", MediaType.TV)
        }

        // Order all 6 Live Sport providers dynamically by Note 8 live speed score!
        for (shortKey in orderedBlvKeys) {
            when (shortKey) {
                "gv" -> if (gvUrl.isNotBlank()) {
                    merged["gv|football"] = CatalogTab("gv|football", "Gà Vàng · Bóng đá", MediaType.TV)
                    merged["gv|live"] = CatalogTab("gv|live", "Gà Vàng · Đang đấu", MediaType.TV)
                    merged["gv|basketball"] = CatalogTab("gv|basketball", "Gà Vàng · Bóng rổ NBA", MediaType.TV)
                }
                "sb" -> if (sbUrl.isNotBlank()) {
                    merged["sb|football"] = CatalogTab("sb|football", "Sút Bóng · Bóng đá", MediaType.TV)
                    merged["sb|live"] = CatalogTab("sb|live", "Sút Bóng · Đang đấu", MediaType.TV)
                }
                "sx" -> if (sxUrl.isNotBlank()) {
                    merged["sx|all"] = CatalogTab("sx|all", "SportXZ · Trực tiếp", MediaType.TV)
                    merged["sx|live"] = CatalogTab("sx|live", "SportXZ · Đang đấu", MediaType.TV)
                    merged["sx|channels"] = CatalogTab("sx|channels", "SportXZ · 40+ Kênh Quốc tế", MediaType.TV)
                }
                "xc" -> if (xcUrl.isNotBlank()) {
                    merged["xc|all"] = CatalogTab("xc|all", "Xôi Chè · Trực tiếp & Lịch", MediaType.TV)
                    merged["xc|live"] = CatalogTab("xc|live", "Xôi Chè · Đang đấu", MediaType.TV)
                }
                "cl" -> if (clUrl.isNotBlank()) {
                    merged["cl|football"] = CatalogTab("cl|football", "Cola TV · Bóng đá", MediaType.TV)
                    merged["cl|live"] = CatalogTab("cl|live", "Cola TV · Đang đấu", MediaType.TV)
                    merged["cl|basketball"] = CatalogTab("cl|basketball", "Cola TV · Bóng rổ", MediaType.TV)
                }
                "xl" -> if (xlUrl.isNotBlank()) {
                    merged["xl|football"] = CatalogTab("xl|football", "Xôi Lạc · Bóng đá", MediaType.TV)
                    merged["xl|live"] = CatalogTab("xl|live", "Xôi Lạc · Đang đấu", MediaType.TV)
                    merged["xl|other"] = CatalogTab("xl|other", "Xôi Lạc · Môn khác", MediaType.TV)
                }
            }
        }

        // 6. Official Free Global FAST & FTA 24/7 Sports + Official Match Highlights
        FreeGlobalSportsCatalog.catalogTabs().forEach { tab ->
            merged[tab.id] = tab
        }

        // 7. HighFly FHD Live Sports tabs
        hfTabs.forEach { tab -> merged[tab.id] = tab }

        // 2. Priority Nuvio Live Sports tabs
        val priorityOrder = listOf(
            "tv|nuvio_sports_live",
            "tv|nuvio_sports_football",
            "tv|nuvio_sports_mma",
            "tv|nuvio_sports_networks",
            "tv|nuvio_sports_upcoming"
        )
        priorityOrder.forEach { k ->
            manifestTabs.firstOrNull { it.id == k }?.let { merged[it.id] = it }
        }
        manifestTabs.forEach { tab ->
            if (!merged.containsKey(tab.id)) merged[tab.id] = tab
        }
        collectionTabs.forEach { tab ->
            if (!merged.containsKey(tab.id)) merged[tab.id] = tab
        }

        val finalTabs = merged.values.toList().ifEmpty { defaultFallbackTabs() }
        cachedConfigKey = key
        cachedTabs = finalTabs
        finalTabs
    }

    override suspend fun getHomeSections(): List<HomeSection> = coroutineScope {
        val gvDeferred = async {
            if (gaVangUrlProvider().isNotBlank()) {
                runCatching { gaVangClient.fetchMatches("football") }.getOrDefault(emptyList())
            } else emptyList()
        }
        val clDeferred = async {
            if (colaTvUrlProvider().isNotBlank()) {
                runCatching { colaTvClient.fetchMatches("football") }.getOrDefault(emptyList())
            } else emptyList()
        }
        val xcDeferred = async {
            if (xoiCheUrlProvider().isNotBlank()) {
                runCatching { xoiCheClient.fetchMatches("all") }.getOrDefault(emptyList())
            } else emptyList()
        }
        val sbDeferred = async {
            if (sutBongUrlProvider().isNotBlank()) {
                runCatching { sutBongClient.fetchMatches("football") }.getOrDefault(emptyList())
            } else emptyList()
        }
        val xlDeferred = async {
            if (xoiLacUrlProvider().isNotBlank()) {
                runCatching { xoiLacClient.fetchMatches("football") }.getOrDefault(emptyList())
            } else emptyList()
        }
        val sxFootballDeferred = async {
            if (sportXzUrlProvider().isNotBlank()) {
                runCatching { sportXzClient.fetchMatches("football") }.getOrDefault(emptyList())
            } else emptyList()
        }
        val sxAllDeferred = async {
            if (sportXzUrlProvider().isNotBlank()) {
                runCatching { sportXzClient.fetchMatches("all") }.getOrDefault(emptyList())
            } else emptyList()
        }

        val gvList = gvDeferred.await()
        val sbList = sbDeferred.await()
        val clList = clDeferred.await()
        val xcList = xcDeferred.await()
        val xlList = xlDeferred.await()
        val sxFootballList = sxFootballDeferred.await()
        val sxAllList = sxAllDeferred.await()

        val mergedAcross6 = SportMatchMerger.mergeAcrossBroadcasters(
            listOf(
                "gv" to gvList,
                "sb" to sbList,
                "sx" to sxFootballList,
                "xc" to xcList,
                "cl" to clList,
                "xl" to xlList
            )
        )

        val blvSectionsByKey = mapOf(
            "gv" to HomeSection("sport_gv_live", "Gà Vàng · Bóng đá BLV Việt", SourceId.SPORT_TV, "gv|football", gvList),
            "sb" to HomeSection("sport_sb_live", "Sút Bóng · Bóng đá BLV Việt", SourceId.SPORT_TV, "sb|football", sbList),
            "sx" to HomeSection("sport_sx_live", "SportXZ · Quốc tế HD & TNT/beIN/Sky", SourceId.SPORT_TV, "sx|all", sxAllList),
            "cl" to HomeSection("sport_cl_live", "Cola TV · Bóng đá BLV Việt", SourceId.SPORT_TV, "cl|football", clList),
            "xc" to HomeSection("sport_xc_live", "Xôi Chè · Bóng đá BLV Việt", SourceId.SPORT_TV, "xc|all", xcList),
            "xl" to HomeSection("sport_xl_live", "Xôi Lạc · Bóng đá BLV Việt", SourceId.SPORT_TV, "xl|football", xlList)
        )
        val orderedBlvSections = MovieSpeedRegistry.sortSportShortKeys(listOf("gv", "sb", "sx", "cl", "xc", "xl"))
            .mapNotNull { blvSectionsByKey[it] }

        val topMergedSection = if (mergedAcross6.isNotEmpty()) {
            listOf(
                HomeSection(
                    id = "sport_merged_all",
                    title = "Trực tiếp Thể thao · Gộp 6 Đài BLV & Quốc tế (Đổi đài 1 chạm)",
                    source = SourceId.SPORT_TV,
                    catalogId = "all|merged",
                    movies = mergedAcross6.take(24)
                )
            )
        } else emptyList()

        (topMergedSection + orderedBlvSections + HomeSection(
            "sport_fast_global",
            "Thể thao Quốc tế 24/7 · FAST Miễn phí",
            SourceId.SPORT_TV,
            FreeGlobalSportsCatalog.TAB_FAST_ALL,
            FreeGlobalSportsCatalog.getFastSportItems(FreeGlobalSportsCatalog.TAB_FAST_ALL).take(14)
        )).filter { it.movies.isNotEmpty() }
    }

    override suspend fun getCatalog(
        catalogId: String,
        page: Int,
        genre: String?
    ): PagedMovies {
        if (FreeGlobalSportsCatalog.isFastCatalogTab(catalogId)) {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            return PagedMovies(
                items = FreeGlobalSportsCatalog.getFastSportItems(catalogId),
                page = 1,
                hasMore = false
            )
        }

        if (FreeGlobalSportsCatalog.isHighlightsCatalogTab(catalogId)) {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            return PagedMovies(
                items = FreeGlobalSportsCatalog.fetchHighlights(bypassCache = false),
                page = 1,
                hasMore = false
            )
        }

        if (catalogId == "all|merged" || catalogId == "all|live") {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            val liveOnly = catalogId == "all|live"
            val filter = if (liveOnly) "live" else "football"
            val mergedItems = coroutineScope {
                val gvD = async {
                    if (gaVangUrlProvider().isNotBlank()) {
                        runCatching { gaVangClient.fetchMatches(filter) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                val sbD = async {
                    if (sutBongUrlProvider().isNotBlank()) {
                        runCatching { sutBongClient.fetchMatches(filter) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                val xcD = async {
                    if (xoiCheUrlProvider().isNotBlank()) {
                        runCatching { xoiCheClient.fetchMatches(if (liveOnly) "live" else "all") }.getOrDefault(emptyList())
                    } else emptyList()
                }
                val clD = async {
                    if (colaTvUrlProvider().isNotBlank()) {
                        runCatching { colaTvClient.fetchMatches(filter) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                val xlD = async {
                    if (xoiLacUrlProvider().isNotBlank()) {
                        runCatching { xoiLacClient.fetchMatches(filter) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                val sxD = async {
                    if (sportXzUrlProvider().isNotBlank()) {
                        runCatching { sportXzClient.fetchMatches(filter) }.getOrDefault(emptyList())
                    } else emptyList()
                }
                SportMatchMerger.mergeAcrossBroadcasters(
                    listOf(
                        "gv" to gvD.await(),
                        "sb" to sbD.await(),
                        "sx" to sxD.await(),
                        "xc" to xcD.await(),
                        "cl" to clD.await(),
                        "xl" to xlD.await()
                    )
                )
            }
            val finalItems = if (liveOnly) {
                mergedItems.filter { SportMatchMerger.isItemLive(it) }.ifEmpty { mergedItems }
            } else {
                mergedItems
            }
            return PagedMovies(items = finalItems, page = 1, hasMore = false)
        }

        if (catalogId.startsWith("gv|")) {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            val filter = catalogId.removePrefix("gv|")
            val items = gaVangClient.fetchMatches(filter, bypassCache = false)
            return PagedMovies(items = items, page = 1, hasMore = false)
        }

        if (catalogId.startsWith("xc|")) {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            val filter = catalogId.removePrefix("xc|")
            val items = xoiCheClient.fetchMatches(filter, bypassCache = false)
            return PagedMovies(items = items, page = 1, hasMore = false)
        }

        if (catalogId.startsWith("cl|")) {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            val filter = catalogId.removePrefix("cl|")
            val items = colaTvClient.fetchMatches(filter, bypassCache = false)
            return PagedMovies(items = items, page = 1, hasMore = false)
        }

        if (catalogId.startsWith("sb|")) {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            val filter = catalogId.removePrefix("sb|")
            val items = sutBongClient.fetchMatches(filter, bypassCache = false)
            return PagedMovies(items = items, page = 1, hasMore = false)
        }

        if (catalogId.startsWith("sx|")) {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            val filter = catalogId.removePrefix("sx|")
            val items = sportXzClient.fetchMatches(filter, bypassCache = false)
            return PagedMovies(items = items, page = 1, hasMore = false)
        }

        if (catalogId.startsWith("xl|")) {
            if (page > 1) return PagedMovies(emptyList(), page, false)
            val filter = catalogId.removePrefix("xl|")
            val items = xoiLacClient.fetchMatches(filter, bypassCache = false)
            return PagedMovies(items = items, page = 1, hasMore = false)
        }

        val isHighFly = catalogId.startsWith("hf|")
        val (type, id) = splitCatalogKey(catalogId)
        val skip = (page - 1) * PAGE_SIZE
        val extraParts = mutableListOf<String>()
        if (!genre.isNullOrBlank()) {
            extraParts += "genre=${encodePathSegment(genre)}"
        }
        if (skip > 0) {
            extraParts += "skip=$skip"
        }
        val suffix = if (extraParts.isNotEmpty()) "/${extraParts.joinToString("&")}" else ""
        val targetBase = if (isHighFly) highFlyBaseUrl() else baseUrl()
        if (targetBase.isBlank()) return PagedMovies(emptyList(), page, false)

        val url = "$targetBase/catalog/$type/$id$suffix.json"
        val raw = HttpClient.getString(url)
        val items = parseCatalogMetas(raw, isHighFly = isHighFly)
        return PagedMovies(items = items, page = page, hasMore = items.size >= 25)
    }

    override suspend fun getGenres(): List<GenreItem> = DEFAULT_SPORT_GENRES

    override suspend fun search(query: String, page: Int): List<MovieItem> = coroutineScope {
        if (page > 1) return@coroutineScope emptyList()
        val encoded = encodePathSegment(query.trim())

        val gvTask = if (gaVangUrlProvider().isNotBlank()) {
            listOf(async { runCatching { gaVangClient.searchMatches(query) }.getOrDefault(emptyList()) })
        } else emptyList()

        val xcTask = if (xoiCheUrlProvider().isNotBlank()) {
            listOf(async { runCatching { xoiCheClient.searchMatches(query) }.getOrDefault(emptyList()) })
        } else emptyList()

        val clTask = if (colaTvUrlProvider().isNotBlank()) {
            listOf(async { runCatching { colaTvClient.searchMatches(query) }.getOrDefault(emptyList()) })
        } else emptyList()

        val sbTask = if (sutBongUrlProvider().isNotBlank()) {
            listOf(async { runCatching { sutBongClient.searchMatches(query) }.getOrDefault(emptyList()) })
        } else emptyList()

        val xlTask = if (xoiLacUrlProvider().isNotBlank()) {
            listOf(async { runCatching { xoiLacClient.searchMatches(query) }.getOrDefault(emptyList()) })
        } else emptyList()

        val sxTask = if (sportXzUrlProvider().isNotBlank()) {
            listOf(async { runCatching { sportXzClient.searchMatches(query) }.getOrDefault(emptyList()) })
        } else emptyList()

        val hfTasks = if (highFlyBaseUrl().isNotBlank()) {
            listOf("sports_live", "sports_today", "sports_football").map { catId ->
                async {
                    runCatching {
                        val raw = HttpClient.getString("${highFlyBaseUrl()}/catalog/sport/$catId/search=$encoded.json")
                        parseCatalogMetas(raw, isHighFly = true)
                    }.getOrDefault(emptyList())
                }
            }
        } else emptyList()

        val nuvioBase = baseUrl()
        val nuvioTasks = if (nuvioBase.isNotBlank()) {
            listOf(
                "nuvio_sports_live",
                "nuvio_sports_networks",
                "nuvio_sports_football",
                "nuvio_sports_mma"
            ).map { catId ->
                async {
                    runCatching {
                        val raw = HttpClient.getString("$nuvioBase/catalog/tv/$catId/search=$encoded.json")
                        parseCatalogMetas(raw, isHighFly = false)
                    }.getOrDefault(emptyList())
                }
            }
        } else emptyList()

        val fastResults = FreeGlobalSportsCatalog.searchFastChannels(query)
        val highlightTask = listOf(
            async { runCatching { FreeGlobalSportsCatalog.searchHighlights(query) }.getOrDefault(emptyList()) }
        )

        val gvItems = gvTask.awaitAll().flatten()
        val sbItems = sbTask.awaitAll().flatten()
        val xcItems = xcTask.awaitAll().flatten()
        val clItems = clTask.awaitAll().flatten()
        val xlItems = xlTask.awaitAll().flatten()
        val sxAllItems = sxTask.awaitAll().flatten()
        val sxBouquets = sxAllItems.filter { it.id.startsWith("sx::bouquet:") }
        val sxMatches = sxAllItems.filterNot { it.id.startsWith("sx::bouquet:") }
        val mergedBlvMatches = SportMatchMerger.mergeAcrossBroadcasters(
            listOf(
                "gv" to gvItems,
                "sb" to sbItems,
                "sx" to sxMatches,
                "xc" to xcItems,
                "cl" to clItems,
                "xl" to xlItems
            )
        )

        (listOf(fastResults, sxBouquets, mergedBlvMatches) + (highlightTask + hfTasks + nuvioTasks).awaitAll())
            .flatten()
            .distinctBy { it.id }
    }

    override suspend fun getMovieDetail(id: String, mediaType: MediaType): MovieDetail {
        if (SportMatchMerger.isMergedMatchId(id)) {
            return SportMatchMerger.buildMergedMovieDetail(id)
        }
        if (FreeGlobalSportsCatalog.isFastItemId(id)) {
            FreeGlobalSportsCatalog.getFastChannelDetail(id)?.let { return it }
        }
        if (FreeGlobalSportsCatalog.isHighlightItemId(id)) {
            FreeGlobalSportsCatalog.getHighlightDetail(id)?.let { return it }
        }
        if (GaVangClient.isGaVangId(id)) {
            val cleanTitle = id.removePrefix(GaVangClient.GV_ID_PREFIX)
                .trim('/').substringAfterLast('/').replace('-', ' ')
            return MovieDetail(
                item = MovieItem(
                    source = SourceId.SPORT_TV,
                    id = id,
                    title = cleanTitle,
                    quality = "LIVE",
                    mediaType = MediaType.TV
                ),
                servers = listOf(defaultLiveServer(id))
            )
        }

        if (SutBongClient.isSutBongId(id)) {
            val cleanTitle = id.removePrefix(SutBongClient.SB_ID_PREFIX)
                .trim('/').substringAfterLast('/').replace('-', ' ')
            return MovieDetail(
                item = MovieItem(
                    source = SourceId.SPORT_TV,
                    id = id,
                    title = cleanTitle,
                    quality = "LIVE",
                    mediaType = MediaType.TV
                ),
                servers = listOf(defaultLiveServer(id))
            )
        }

        if (SportXzClient.isSportXzId(id)) {
            val cleanTitle = id.removePrefix(SportXzClient.SX_ID_PREFIX)
                .removePrefix("bouquet:")
                .removePrefix("event:")
                .replace('-', ' ')
                .ifBlank { "SportXZ HD" }
            return MovieDetail(
                item = MovieItem(
                    source = SourceId.SPORT_TV,
                    id = id,
                    title = cleanTitle,
                    quality = "LIVE HD",
                    mediaType = MediaType.TV
                ),
                servers = listOf(defaultLiveServer(id))
            )
        }

        if (XoiCheClient.isXoiCheId(id)) {
            val cleanTitle = id.removePrefix(XoiCheClient.XC_ID_PREFIX)
                .trim('/').replace('-', ' ')
            return MovieDetail(
                item = MovieItem(
                    source = SourceId.SPORT_TV,
                    id = id,
                    title = cleanTitle,
                    quality = "LIVE",
                    mediaType = MediaType.TV
                ),
                servers = listOf(defaultLiveServer(id))
            )
        }

        if (ColaTvClient.isColaTvId(id)) {
            val cleanTitle = id.removePrefix(ColaTvClient.CL_ID_PREFIX)
                .trim('/').replace('-', ' ')
            return MovieDetail(
                item = MovieItem(
                    source = SourceId.SPORT_TV,
                    id = id,
                    title = cleanTitle,
                    quality = "LIVE",
                    mediaType = MediaType.TV
                ),
                servers = listOf(defaultLiveServer(id))
            )
        }

        if (XoiLacClient.isXoiLacId(id)) {
            val cleanTitle = id.removePrefix(XoiLacClient.XL_ID_PREFIX)
                .trim('/').substringAfterLast('/').replace('-', ' ')
            return MovieDetail(
                item = MovieItem(
                    source = SourceId.SPORT_TV,
                    id = id,
                    title = cleanTitle,
                    quality = "LIVE",
                    mediaType = MediaType.TV
                ),
                servers = listOf(defaultLiveServer(id))
            )
        }

        val isHighFly = isHighFlyItemId(id)
        val rawId = stripHighFlyPrefix(id)
        val encodedId = encodePathSegment(rawId)
        val metaUrl = if (isHighFly) {
            "${highFlyBaseUrl()}/meta/sport/$encodedId.json"
        } else {
            "${baseUrl()}/meta/tv/$encodedId.json"
        }
        val metaRaw = runCatching { HttpClient.getString(metaUrl) }.getOrNull()
        if (!metaRaw.isNullOrBlank()) {
            return parseMetaDetail(metaRaw, id, isHighFly)
        }

        val item = MovieItem(
            source = SourceId.SPORT_TV,
            id = id,
            title = rawId,
            quality = if (isHighFly) "FHD LIVE" else "LIVE",
            mediaType = MediaType.TV
        )
        return MovieDetail(
            item = item,
            servers = listOf(defaultLiveServer(id))
        )
    }

    override suspend fun resolveStream(episode: EpisodeItem, detail: MovieDetail): List<StreamSource> {
        val videoId = episode.k20VideoId.ifBlank { detail.item.id }
        if (FreeGlobalSportsCatalog.isFastItemId(videoId)) {
            val fastStreams = FreeGlobalSportsCatalog.resolveFastChannelStreams(videoId)
            return StreamSpeedTester.rankFastestStreams(fastStreams)
        }
        if (FreeGlobalSportsCatalog.isHighlightItemId(videoId)) {
            return FreeGlobalSportsCatalog.resolveHighlightStreams(videoId)
        }
        if (GaVangClient.isGaVangId(videoId)) {
            val gvStreams = gaVangClient.resolveMatchStreams(videoId)
            return StreamSpeedTester.rankFastestStreams(gvStreams)
        }
        if (SutBongClient.isSutBongId(videoId)) {
            val sbStreams = sutBongClient.resolveMatchStreams(videoId)
            return StreamSpeedTester.rankFastestStreams(sbStreams)
        }
        if (SportXzClient.isSportXzId(videoId)) {
            val sxStreams = sportXzClient.resolveMatchStreams(videoId)
            return StreamSpeedTester.rankFastestStreams(sxStreams)
        }
        if (XoiCheClient.isXoiCheId(videoId)) {
            val xcStreams = xoiCheClient.resolveMatchStreams(videoId)
            return StreamSpeedTester.rankFastestStreams(xcStreams)
        }
        if (ColaTvClient.isColaTvId(videoId)) {
            val clStreams = colaTvClient.resolveMatchStreams(videoId)
            return StreamSpeedTester.rankFastestStreams(clStreams)
        }
        if (XoiLacClient.isXoiLacId(videoId)) {
            val xlStreams = xoiLacClient.resolveMatchStreams(videoId)
            return StreamSpeedTester.rankFastestStreams(xlStreams)
        }

        val isHighFly = isHighFlyItemId(videoId)
        val rawId = stripHighFlyPrefix(videoId)
        val encodedId = encodePathSegment(rawId)

        val streamUrl = if (isHighFly) {
            "${highFlyBaseUrl()}/stream/sport/$encodedId.json"
        } else {
            "${baseUrl()}/stream/tv/$encodedId.json"
        }
        val raw = HttpClient.getString(streamUrl)
        val parsed = parseStreamsResponse(raw)
        // Benchmark candidate direct servers in parallel from the TV's actual network so fastest server plays first
        return StreamSpeedTester.rankFastestStreams(parsed)
    }

    /**
     * Loads Vietnamese BLV broadcasters (`Gà Vàng`, `Xôi Lạc`, `Xôi Chè`, `Sút Bóng`, `Cola TV`)
     * in parallel and builds a [com.bmkf.tv.player.CrossBroadcasterAudioCatalog] with both fuzzy
     * same-match auto-matches AND the full live football BLV directory (for 24/7 SportXZ channels!).
     */
    suspend fun fetchCrossBroadcasterAudioCatalog(
        movie: MovieItem,
        existingServers: List<EpisodeServer>,
        currentVideoBroadcasterKey: String
    ): com.bmkf.tv.player.CrossBroadcasterAudioCatalog = coroutineScope {
        val targetSig = SportMatchMerger.canonicalMatchSignature(
            title = movie.title,
            kickoffHint = movie.episodeCurrent.ifBlank { movie.originTitle }
        )
        val targetTeamPair = targetSig.substringBefore('@')
        val hasTargetTeams = targetTeamPair.contains('|')
        val targetKickoffMs = SportMatchMerger.parseKickoffEpochMs(
            movie.episodeCurrent.ifBlank { movie.originTitle }
        )
        val targetIsReplay = movie.quality.contains("REPLAY", ignoreCase = true) ||
            movie.title.contains("REPLAY", ignoreCase = true) ||
            movie.title.contains("HIGHLIGHT", ignoreCase = true)

        val existingKeys = existingServers.mapNotNull { srv ->
            val firstId = srv.episodes.firstOrNull()?.k20VideoId.orEmpty()
                .ifBlank { srv.episodes.firstOrNull()?.id.orEmpty() }
            SportMatchMerger.providerShortKeyForId(firstId).takeIf { it != "other" }
        }.toHashSet()

        val vnBroadcasters = listOf(
            "gv" to suspend {
                if (gaVangUrlProvider().isNotBlank()) gaVangClient.fetchMatches("football") else emptyList()
            },
            "xl" to suspend {
                if (xoiLacUrlProvider().isNotBlank()) xoiLacClient.fetchMatches("football") else emptyList()
            },
            "xc" to suspend {
                if (xoiCheUrlProvider().isNotBlank()) xoiCheClient.fetchMatches("all") else emptyList()
            },
            "sb" to suspend {
                if (sutBongUrlProvider().isNotBlank()) sutBongClient.fetchMatches("football") else emptyList()
            },
            "cl" to suspend {
                if (colaTvUrlProvider().isNotBlank()) colaTvClient.fetchMatches("football") else emptyList()
            }
        )

        val fetchedByBroadcaster = vnBroadcasters.map { (key, loader) ->
            async {
                val list = kotlinx.coroutines.withTimeoutOrNull(6_500L) {
                    runCatching { loader() }.getOrDefault(emptyList())
                }.orEmpty()
                key to list
            }
        }.awaitAll()

        val speedOrder = MovieSpeedRegistry.sortSportShortKeys(listOf("gv", "xl", "xc", "sb", "cl", "sx"))
            .withIndex().associate { it.value to it.index }

        val exactMatches = mutableListOf<com.bmkf.tv.player.CompanionAudioOption>()
        val exactMatchIds = hashSetOf<String>()
        val directoryEntries = mutableListOf<Triple<Boolean, Int, com.bmkf.tv.player.CompanionAudioOption>>()

        for ((bKey, list) in fetchedByBroadcaster.sortedBy { (k, _) -> speedOrder[k] ?: 99 }) {
            val compactName = SportMatchMerger.providerCompactName(bKey)
            val displayBroadcaster = SportMatchMerger.providerDisplayNameForId(list.firstOrNull()?.id.orEmpty())
                .takeIf { it != "Trực tiếp" } ?: compactName

            if (hasTargetTeams && bKey != currentVideoBroadcasterKey && bKey !in existingKeys) {
                val candidates = list.filter { cand ->
                    val candIsReplay = cand.quality.contains("REPLAY", ignoreCase = true) ||
                        cand.title.contains("REPLAY", ignoreCase = true) ||
                        cand.title.contains("HIGHLIGHT", ignoreCase = true)
                    if (candIsReplay != targetIsReplay) return@filter false
                    val sig = SportMatchMerger.canonicalMatchSignature(
                        title = cand.title,
                        kickoffHint = cand.episodeCurrent.ifBlank { cand.originTitle }
                    )
                    if (!SportMatchMerger.matchesTeamPairFuzzy(targetTeamPair, sig.substringBefore('@'))) {
                        return@filter false
                    }
                    if (targetKickoffMs > 0L) {
                        val candKickoffMs = SportMatchMerger.parseKickoffEpochMs(
                            cand.episodeCurrent.ifBlank { cand.originTitle }
                        )
                        if (candKickoffMs > 0L && kotlin.math.abs(candKickoffMs - targetKickoffMs) > 2L * 3_600_000L) {
                            return@filter false
                        }
                    }
                    true
                }
                val bestHit = candidates.minByOrNull { cand ->
                    val liveBonus = if (SportMatchMerger.isItemLive(cand)) 0L else 10_000_000_000L
                    val candK = SportMatchMerger.parseKickoffEpochMs(cand.episodeCurrent.ifBlank { cand.originTitle })
                    val diff = if (targetKickoffMs > 0L && candK > 0L) kotlin.math.abs(candK - targetKickoffMs) else 0L
                    liveBonus + diff
                }
                if (bestHit != null) {
                    val isLiveHit = SportMatchMerger.isItemLive(bestHit)
                    exactMatchIds.add(bestHit.id)
                    exactMatches += com.bmkf.tv.player.CompanionAudioOption(
                        id = "exact_${bKey}_${bestHit.id}",
                        broadcasterKey = bKey,
                        broadcasterLabel = compactName,
                        blvLabel = displayBroadcaster,
                        displayTitle = "★ Tiếng $displayBroadcaster — ${SportMatchMerger.sanitizeMatchDisplayTitle(bestHit.title)}",
                        subtitle = if (isLiveHit) {
                            "Trùng trận · ĐANG ĐẤU · ghép tiếng BLV từ $compactName"
                        } else {
                            "Trùng trận · ghép tiếng BLV từ $compactName (${bestHit.episodeCurrent.ifBlank { bestHit.quality }})"
                        },
                        episodeItem = EpisodeItem(
                            id = bestHit.id,
                            name = bestHit.title.ifBlank { displayBroadcaster },
                            slug = bestHit.id,
                            serverName = displayBroadcaster,
                            k20VideoId = bestHit.id
                        ),
                        isExactMatch = true,
                        isLive = isLiveHit
                    )
                }
            }

            if (bKey != currentVideoBroadcasterKey) {
                val sortedItems = list
                    .filterNot { it.id in exactMatchIds }
                    .sortedWith(
                        compareByDescending<MovieItem> { SportMatchMerger.isItemLive(it) }
                            .thenBy {
                                val k = SportMatchMerger.parseKickoffEpochMs(it.episodeCurrent.ifBlank { it.originTitle })
                                if (k > 0L) k else Long.MAX_VALUE / 2
                            }
                    )
                    .take(18)

                sortedItems.forEach { cand ->
                    val isLiveCand = SportMatchMerger.isItemLive(cand)
                    val cleanTitle = SportMatchMerger.sanitizeMatchDisplayTitle(cand.title)
                    val timeHint = cand.episodeCurrent.ifBlank { cand.quality }.trim()
                    val opt = com.bmkf.tv.player.CompanionAudioOption(
                        id = "dir_${bKey}_${cand.id}",
                        broadcasterKey = bKey,
                        broadcasterLabel = compactName,
                        blvLabel = "$compactName · $cleanTitle",
                        displayTitle = "$compactName · $cleanTitle",
                        subtitle = buildString {
                            if (isLiveCand) append("🔴 ĐANG ĐẤU · ")
                            else if (timeHint.isNotBlank()) append("$timeHint · ")
                            append("Lấy tiếng BLV từ $displayBroadcaster")
                        },
                        episodeItem = EpisodeItem(
                            id = cand.id,
                            name = cleanTitle.ifBlank { displayBroadcaster },
                            slug = cand.id,
                            serverName = displayBroadcaster,
                            k20VideoId = cand.id
                        ),
                        isExactMatch = false,
                        isLive = isLiveCand
                    )
                    directoryEntries += Triple(isLiveCand, speedOrder[bKey] ?: 99, opt)
                }
            }
        }

        val sortedDirectory = directoryEntries
            .sortedWith(compareByDescending<Triple<Boolean, Int, *>> { it.first }.thenBy { it.second })
            .map { it.third }

        com.bmkf.tv.player.CrossBroadcasterAudioCatalog(
            exactMatches = exactMatches,
            liveDirectory = sortedDirectory
        )
    }

    internal fun parseHighFlyManifestTabs(raw: String): List<CatalogTab> {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val catalogs = root["catalogs"] as? JsonArray ?: return emptyList()
        return catalogs.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: "sport"
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val rawName = obj["name"]?.jsonPrimitive?.contentOrNull ?: id
            val friendlyName = when (id) {
                "sports_live" -> "HighFly · Trực tiếp FHD"
                "sports_today" -> "HighFly · Hôm nay"
                "sports_football" -> "HighFly · Bóng đá"
                else -> "HighFly · $rawName"
            }
            CatalogTab(
                id = "hf|$type|$id",
                title = friendlyName,
                mediaType = MediaType.TV
            )
        }
    }

    internal fun parseManifestTabs(raw: String): List<CatalogTab> {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val catalogs = root["catalogs"] as? JsonArray ?: return emptyList()
        return catalogs.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: "tv"
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val rawName = obj["name"]?.jsonPrimitive?.contentOrNull ?: id
            val friendlyName = when (id) {
                "nuvio_sports_live" -> "Nuvio · Trực tiếp"
                "nuvio_sports_networks" -> "Kênh TV 24/7"
                "nuvio_sports_football" -> "Bóng đá"
                "nuvio_sports_mma" -> "MMA / UFC"
                "nuvio_sports_upcoming" -> "Sắp diễn ra"
                "nuvio_sports_replays" -> "Xem lại tất cả"
                "nuvio_sports_replays_football_today" -> "Bóng đá hôm nay"
                else -> rawName
            }
            val genres = mutableListOf<GenreItem>()
            (obj["extra"] as? JsonArray)?.forEach { extraElem ->
                val eObj = extraElem as? JsonObject ?: return@forEach
                if (eObj["name"]?.jsonPrimitive?.contentOrNull == "genre") {
                    (eObj["options"] as? JsonArray)?.forEach { opt ->
                        val g = opt.jsonPrimitive.contentOrNull.orEmpty()
                        if (g.isNotBlank()) genres += GenreItem(slug = g, name = translateSportGenre(g))
                    }
                }
            }
            CatalogTab(
                id = "$type|$id",
                title = friendlyName,
                mediaType = MediaType.TV,
                genres = genres
            )
        }
    }

    internal fun parseCollectionsTabs(raw: String): List<CatalogTab> {
        val arr = HttpClient.json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        val tabs = mutableListOf<CatalogTab>()
        arr.forEach { colElem ->
            val colObj = colElem as? JsonObject ?: return@forEach
            val folders = colObj["folders"] as? JsonArray ?: return@forEach
            folders.forEach { folderElem ->
                val folderObj = folderElem as? JsonObject ?: return@forEach
                val folderTitle = folderObj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val sources = folderObj["catalogSources"] as? JsonArray ?: return@forEach
                sources.forEach { srcElem ->
                    val sObj = srcElem as? JsonObject ?: return@forEach
                    val catId = sObj["catalogId"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                    val type = sObj["type"]?.jsonPrimitive?.contentOrNull ?: "tv"
                    val catName = sObj["catalogName"]?.jsonPrimitive?.contentOrNull ?: catId
                    val keep = catId.endsWith("_today") ||
                        catId.endsWith("_premier_league") ||
                        catId.endsWith("_ucl") ||
                        catId.endsWith("_f1") ||
                        catId.endsWith("_nba") ||
                        catId.endsWith("_atp") ||
                        catId.endsWith("_nfl") ||
                        catId.endsWith("_nhl") ||
                        catId.endsWith("_mlb")
                    if (keep) {
                        val title = if (folderTitle.isNotBlank() && !catName.contains(folderTitle, ignoreCase = true)) {
                            "$folderTitle • $catName"
                        } else {
                            catName
                        }
                        tabs += CatalogTab(
                            id = "$type|$catId",
                            title = title,
                            mediaType = MediaType.TV
                        )
                    }
                }
            }
        }
        return tabs
    }

    internal fun parseCatalogMetas(raw: String, isHighFly: Boolean = false): List<MovieItem> {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val metas = root["metas"] as? JsonArray ?: return emptyList()
        return metas.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawId = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val storedId = if (isHighFly) "$HF_ID_PREFIX$rawId" else rawId
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: rawId
            val poster = obj["poster"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val bg = obj["background"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val desc = HttpClient.stripHtml(obj["description"]?.jsonPrimitive?.contentOrNull)
            val releaseInfo = obj["releaseInfo"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val genres = (obj["genres"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                .orEmpty()
            val badge = when {
                isHighFly && (releaseInfo.equals("LIVE", true) || desc.contains("LIVE NOW", true)) -> "FHD LIVE"
                isHighFly -> "HIGHFLY"
                name.contains("LIVE", ignoreCase = true) -> "LIVE"
                genres.any { it.equals("NETWORKS", true) } -> "24/7 TV"
                name.contains("⏪") || name.contains("REPLAY", ignoreCase = true) -> "REPLAY"
                else -> genres.firstOrNull().orEmpty().ifBlank { "SPORT" }
            }

            MovieItem(
                source = SourceId.SPORT_TV,
                id = storedId,
                title = name,
                originTitle = genres.take(2).joinToString(" • "),
                posterUrl = poster.ifBlank { bg },
                backdropUrl = bg.ifBlank { poster },
                quality = badge,
                episodeCurrent = releaseInfo,
                mediaType = MediaType.TV,
                description = desc
            )
        }
    }

    internal fun parseMetaDetail(raw: String, fallbackId: String, isHighFly: Boolean = false): MovieDetail {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val meta = root["meta"] as? JsonObject ?: root
        val rawId = meta["id"]?.jsonPrimitive?.contentOrNull ?: stripHighFlyPrefix(fallbackId)
        val storedId = if (isHighFly) "$HF_ID_PREFIX$rawId" else rawId
        val name = meta["name"]?.jsonPrimitive?.contentOrNull ?: rawId
        val poster = meta["poster"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val bg = meta["background"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val desc = HttpClient.stripHtml(meta["description"]?.jsonPrimitive?.contentOrNull)
        val genres = (meta["genres"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()

        val item = MovieItem(
            source = SourceId.SPORT_TV,
            id = storedId,
            title = name,
            originTitle = genres.take(2).joinToString(" • "),
            posterUrl = poster.ifBlank { bg },
            backdropUrl = bg.ifBlank { poster },
            quality = if (isHighFly) "FHD LIVE" else if (name.contains("LIVE", true)) "LIVE" else "SPORT TV",
            mediaType = MediaType.TV,
            description = desc
        )

        return MovieDetail(
            item = item,
            description = desc,
            genres = genres,
            status = if (name.contains("LIVE", true) || isHighFly) "Đang phát trực tiếp" else "Sport TV",
            servers = listOf(defaultLiveServer(storedId))
        )
    }

    internal fun parseStreamsResponse(raw: String): List<StreamSource> {
        val root = HttpClient.json.parseToJsonElement(raw).jsonObject
        val streams = root["streams"] as? JsonArray ?: return emptyList()

        data class ScoredStream(val score: Int, val source: StreamSource)

        val parsed = mutableListOf<ScoredStream>()

        streams.forEach { elem ->
            val obj = elem as? JsonObject ?: return@forEach
            val name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val externalUrl = obj["externalUrl"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val ytId = obj["ytId"]?.jsonPrimitive?.contentOrNull.orEmpty()

            // Filter out donation promos, HighFly external-player tips, and unavailable placeholders
            if (isNonPlayablePlaceholder(name, url, externalUrl)) {
                return@forEach
            }

            val resolvedWebUrl = externalUrl.ifBlank {
                if (ytId.isNotBlank()) "https://www.youtube.com/watch?v=$ytId" else ""
            }
            val targetUrl = url.ifBlank { resolvedWebUrl }
            if (targetUrl.isBlank()) return@forEach

            val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                .replace("\n", " • ")
                .trim()
            val shortChannel = title.substringBefore("\uD83D\uDCFA Quality").trim().take(64)
            val res = obj["resolution"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val score = obj["score"]?.jsonPrimitive?.intOrNull ?: 50
            val isDirect = url.isNotBlank()

            val headers = mutableMapOf<String, String>()
            val reqHeaders = obj["behaviorHints"]?.jsonObject
                ?.get("proxyHeaders")?.jsonObject
                ?.get("request") as? JsonObject
            reqHeaders?.forEach { (k, v) ->
                v.jsonPrimitive.contentOrNull?.let { headers[k] = it }
            }

            // Unwrap overloaded `nuviosports.xyz/api/manifest.m3u8?url=...` proxy URLs to Direct CDN
            val unwrappedOrigin = if (isDirect) unwrapNuvioProxyUrl(targetUrl) else null

            if (unwrappedOrigin != null) {
                val directLabel = if (shortChannel.isNotBlank()) "$shortChannel (CDN)" else "CDN Trực tiếp"
                parsed += ScoredStream(
                    score = 20_000 + score,
                    source = StreamSource(
                        name = directLabel,
                        url = unwrappedOrigin,
                        isHls = unwrappedOrigin.contains(".m3u8", ignoreCase = true),
                        isWebViewFallback = false,
                        headers = headers,
                        qualityLabel = res
                    )
                )
                val proxyLabel = if (shortChannel.isNotBlank()) "$shortChannel (Proxy dự phòng)" else "Proxy dự phòng"
                parsed += ScoredStream(
                    score = 2_000 + score,
                    source = StreamSource(
                        name = proxyLabel,
                        url = targetUrl,
                        isHls = targetUrl.contains(".m3u8", ignoreCase = true),
                        isWebViewFallback = false,
                        headers = headers,
                        qualityLabel = res
                    )
                )
            } else {
                val displayName = buildString {
                    append(name.ifBlank { if (isDirect) "Direct Stream" else "Web Stream" })
                    if (shortChannel.isNotBlank()) append(" — ").append(shortChannel)
                }
                val isHls = isDirect && targetUrl.contains(".m3u8", ignoreCase = true)
                parsed += ScoredStream(
                    score = (if (isDirect) 15_000 else 0) + score,
                    source = StreamSource(
                        name = displayName,
                        url = targetUrl,
                        isHls = isHls,
                        isWebViewFallback = !isDirect,
                        headers = headers,
                        qualityLabel = res
                    )
                )
            }
        }

        return parsed
            .sortedByDescending { it.score }
            .map { it.source }
            .distinctBy { it.url to it.isWebViewFallback }
    }

    internal fun unwrapNuvioProxyUrl(url: String): String? {
        if (!url.contains("nuviosports.xyz/api/manifest.m3u8", ignoreCase = true)) return null
        val query = url.substringAfter('?', "")
        if (query.isBlank()) return null
        val urlParam = query.split('&')
            .firstOrNull { it.startsWith("url=") }
            ?.substringAfter("url=")
            ?: return null
        val decoded = runCatching { URLDecoder.decode(urlParam, "UTF-8") }.getOrNull().orEmpty()
        return decoded.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun isNonPlayablePlaceholder(name: String, url: String, externalUrl: String): Boolean {
        val lowerName = name.lowercase()
        val lowerUrl = url.lowercase()
        val lowerExt = externalUrl.lowercase()
        return lowerExt.contains("/donate") ||
            lowerUrl.contains("/donate") ||
            lowerName.contains("support us") ||
            lowerUrl.endsWith("/health") ||
            lowerName.startsWith("tip:") ||
            lowerName.contains("streams unavailable") ||
            lowerUrl == "https://www.google.com" ||
            lowerUrl == "http://www.google.com"
    }

    private fun isHighFlyItemId(id: String): Boolean {
        return id.startsWith(HF_ID_PREFIX) ||
            id.startsWith("leaf:") ||
            id.startsWith("streamed:") ||
            id.startsWith("recap:")
    }

    private fun stripHighFlyPrefix(id: String): String = id.removePrefix(HF_ID_PREFIX)

    private fun defaultLiveServer(id: String): EpisodeServer = EpisodeServer(
        serverName = "Sport TV Trực tiếp",
        season = 1,
        episodes = listOf(
            EpisodeItem(
                id = id,
                name = "Xem trực tiếp",
                season = 1,
                episodeNumber = 1,
                serverName = "Sport TV",
                k20VideoId = id
            )
        )
    )

    private fun splitCatalogKey(key: String): Pair<String, String> {
        val normalized = key.removePrefix("hf|")
        val parts = normalized.split("|", limit = 2)
        return if (parts.size == 2) parts[0] to parts[1] else "tv" to normalized
    }

    private fun encodePathSegment(raw: String): String {
        return URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
    }

    private fun translateSportGenre(raw: String): String = when (raw.lowercase()) {
        "football" -> "Bóng đá"
        "basketball" -> "Bóng rổ"
        "motorsport" -> "Đua xe / F1"
        "tennis" -> "Quần vợt"
        "mma" -> "MMA / UFC"
        "baseball" -> "Bóng chày"
        "hockey" -> "Khúc côn cầu"
        "rugby" -> "Bóng bầu dục"
        "american football" -> "NFL"
        "cricket" -> "Cricket"
        "golf" -> "Golf"
        "darts" -> "Phi tiêu"
        "other" -> "Khác"
        else -> raw
    }

    private fun defaultFallbackTabs(): List<CatalogTab> =
        FreeGlobalSportsCatalog.catalogTabs() + listOf(
            CatalogTab("hf|sport|sports_live", "HighFly · Trực tiếp FHD", MediaType.TV),
            CatalogTab("hf|sport|sports_today", "HighFly · Hôm nay", MediaType.TV),
            CatalogTab("hf|sport|sports_football", "HighFly · Bóng đá", MediaType.TV),
            CatalogTab("tv|nuvio_sports_live", "Nuvio · Trực tiếp", MediaType.TV, DEFAULT_SPORT_GENRES),
            CatalogTab("tv|nuvio_sports_football", "Bóng đá", MediaType.TV),
            CatalogTab("tv|nuvio_sports_mma", "MMA / UFC", MediaType.TV),
            CatalogTab("tv|nuvio_sports_networks", "Kênh TV 24/7", MediaType.TV)
        )

    companion object {
        private const val HF_ID_PREFIX = "hf::"
        private const val PAGE_SIZE = 25

        private val DEFAULT_SPORT_GENRES = listOf(
            GenreItem("Football", "Bóng đá"),
            GenreItem("MMA", "MMA / UFC"),
            GenreItem("Basketball", "Bóng rổ"),
            GenreItem("Tennis", "Quần vợt"),
            GenreItem("Motorsport", "Đua xe / F1"),
            GenreItem("Baseball", "Bóng chày"),
            GenreItem("Hockey", "Khúc côn cầu"),
            GenreItem("Rugby", "Bóng bầu dục"),
            GenreItem("American Football", "NFL"),
            GenreItem("Golf", "Golf")
        )
    }
}
