package com.bmkf.tv.data.repository

import com.bmkf.tv.data.model.CatalogTab
import com.bmkf.tv.data.model.EpisodeItem
import com.bmkf.tv.data.model.GenreItem
import com.bmkf.tv.data.model.HomeSection
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieDetail
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.PagedMovies
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.StreamSource
import com.bmkf.tv.data.source.CoBePhimProvider
import com.bmkf.tv.data.source.K20StremioProvider
import com.bmkf.tv.data.source.KhoPhimProvider
import com.bmkf.tv.data.source.KkPhimProvider
import com.bmkf.tv.data.source.MovieSourceProvider
import com.bmkf.tv.data.source.ShowBoxProvider
import com.bmkf.tv.data.source.SportTvProvider
import com.bmkf.tv.data.source.VsMovProvider
import com.bmkf.tv.data.storage.LocalStorage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer
import kotlin.math.abs

class MovieRepository(
    val storage: LocalStorage
) {
    private data class CacheEntry<T>(val value: T, val timestampMs: Long)

    private val k20Provider = K20StremioProvider(
        manifestUrlProvider = { storage.settings.value.k20ManifestUrl }
    )

    private val kkPhimProvider = KkPhimProvider(
        baseUrlProvider = { storage.settings.value.kkPhimBaseUrl },
        k20BaseUrlProvider = { k20Provider.baseUrl() }
    )

    private val vsMovProvider = VsMovProvider(
        baseUrlProvider = { storage.settings.value.vsMovBaseUrl },
        k20BaseUrlProvider = { k20Provider.baseUrl() }
    )

    private val coBePhimProvider = CoBePhimProvider(
        apiBaseUrlProvider = { storage.settings.value.coBeApiBaseUrl },
        webBaseUrlProvider = { storage.settings.value.coBeWebBaseUrl },
        k20BaseUrlProvider = { k20Provider.baseUrl() }
    )

    private val showBoxProvider = ShowBoxProvider(
        manifestUrlProvider = { storage.settings.value.showBoxManifestUrl },
        k20BaseUrlProvider = { k20Provider.baseUrl() }
    )

    private val khoPhimProvider = KhoPhimProvider(
        apiBaseUrlProvider = { storage.settings.value.khoPhimApiBaseUrl },
        apiKeyProvider = { storage.settings.value.khoPhimApiKey },
        webBaseUrlProvider = { storage.settings.value.khoPhimWebBaseUrl }
    )

    private val sportTvProvider = SportTvProvider(
        configUrlProvider = { storage.settings.value.sportTvUrl },
        highFlyUrlProvider = { storage.settings.value.highFlySportUrl },
        xoiLacUrlProvider = { storage.settings.value.xoiLacUrl },
        gaVangUrlProvider = { storage.settings.value.gaVangUrl },
        xoiCheUrlProvider = { storage.settings.value.xoiCheUrl },
        colaTvUrlProvider = { storage.settings.value.colaTvUrl }
    )

    private val providers: Map<SourceId, MovieSourceProvider> = mapOf(
        SourceId.KKPHIM to kkPhimProvider,
        SourceId.VSMOV to vsMovProvider,
        SourceId.COBEPHIM to coBePhimProvider,
        SourceId.K20 to k20Provider,
        SourceId.SHOWBOX to showBoxProvider,
        SourceId.KHOPHIM to khoPhimProvider,
        SourceId.SPORT_TV to sportTvProvider
    )

    // Bounded LRU TTL caches to make tab navigation instant while keeping RAM tiny
    private var cachedHomeKey: String? = null
    private var cachedHome: CacheEntry<List<HomeSection>>? = null
    private val tabsCache = LinkedHashMap<SourceId, CacheEntry<List<CatalogTab>>>(8, 0.75f, true)
    private val catalogCache = LinkedHashMap<String, CacheEntry<PagedMovies>>(24, 0.75f, true)
    private val detailCache = LinkedHashMap<String, CacheEntry<MovieDetail>>(24, 0.75f, true)

    fun provider(sourceId: SourceId): MovieSourceProvider = providers.getValue(sourceId)

    fun trimCaches() {
        synchronized(this) {
            catalogCache.clear()
            detailCache.clear()
        }
    }

    fun getCachedHomeIfValid(): List<HomeSection>? {
        val key = homeCacheKey()
        val entry = cachedHome ?: return null
        return if (cachedHomeKey == key && !isExpired(entry.timestampMs)) entry.value else null
    }

    /**
     * Progressively streams Home sections as each source finishes, avoiding a long blank spinner
     * AND avoiding CPU spikes from waiting on 17 simultaneous responses.
     * Each row is capped to 14 posters to minimize memory & layout work on TV.
     */
    fun streamUnifiedHome(forceRefresh: Boolean = false): Flow<List<HomeSection>> = channelFlow {
        val key = homeCacheKey()
        if (!forceRefresh) {
            getCachedHomeIfValid()?.let {
                send(it)
                return@channelFlow
            }
        }

        val enabled = storage.settings.value.enabledSources
        val ordered = listOf(
            SourceId.COBEPHIM,
            SourceId.KKPHIM,
            SourceId.KHOPHIM,
            SourceId.VSMOV,
            SourceId.K20,
            SourceId.SHOWBOX,
            SourceId.SPORT_TV
        ).filter { it in enabled }

        val collectedBySource = LinkedHashMap<SourceId, List<HomeSection>>()
        val lock = Any()

        coroutineScope {
            ordered.forEach { source ->
                launch {
                    val fetched = runCatching {
                        provider(source).getHomeSections()
                            .take(MAX_SECTIONS_PER_SOURCE_ON_HOME)
                            .map { sec -> sec.copy(movies = sec.movies.take(MAX_MOVIES_PER_HOME_ROW)) }
                    }.getOrDefault(emptyList())

                    if (fetched.isNotEmpty()) {
                        val snapshot = synchronized(lock) {
                            collectedBySource[source] = fetched
                            buildCuratedHome(collectedBySource)
                        }
                        if (snapshot.isNotEmpty()) {
                            send(snapshot)
                        }
                    }
                }
            }
        }

        val finalList = synchronized(lock) { buildCuratedHome(collectedBySource) }
        if (finalList.isNotEmpty()) {
            cachedHomeKey = key
            cachedHome = CacheEntry(finalList, System.currentTimeMillis())
        }
        send(finalList)
    }

    /**
     * Progressive Netflix/Apple TV category streaming:
     * - Emits matching cached Home movies INSTANTLY (0ms) when browsing "Tất cả" on page 1
     * - Streams merged results progressively as soon as the fastest provider responds (~0.4s)
     *   instead of blocking 7 seconds on `awaitAll` waiting for the slowest server!
     */
    fun streamUnifiedBrowse(
        mediaType: MediaType,
        filterSlug: String? = null,
        page: Int = 1
    ): Flow<PagedMovies> = channelFlow {
        val enabled = storage.settings.value.enabledSources

        // Instant seed from cached Home when viewing page 1 "Tất cả"
        if (page == 1 && filterSlug == null) {
            val seeded = getCachedHomeIfValid()
                .orEmpty()
                .filter { it.source != SourceId.SPORT_TV }
                .flatMap { it.movies }
                .filter { it.mediaType == mediaType }
                .let { list -> interleaveMoviesDeduplicated(listOf(list), maxTotal = 24) }
            if (seeded.size >= 6) {
                send(PagedMovies(items = seeded, page = 1, hasMore = true))
            }
        }

        val calls: List<Pair<SourceId, suspend () -> PagedMovies>> = when {
            filterSlug == "4k" -> buildList {
                if (SourceId.SHOWBOX in enabled) {
                    val cat = if (mediaType == MediaType.SERIES) "series|top" else "movie|top"
                    add(SourceId.SHOWBOX to { getCatalog(SourceId.SHOWBOX, cat, page) })
                }
            }
            filterSlug == "han-quoc" || filterSlug == "trung-quoc" -> buildList {
                if (SourceId.KHOPHIM in enabled) {
                    add(SourceId.KHOPHIM to { getCatalog(SourceId.KHOPHIM, filterSlug, page) })
                }
                if (SourceId.KKPHIM in enabled) {
                    val cat = if (mediaType == MediaType.SERIES) "phim-bo" else "phim-le"
                    add(SourceId.KKPHIM to { getCatalog(SourceId.KKPHIM, cat, page, genre = null) })
                }
            }
            filterSlug == "hoat-hinh" -> buildList {
                if (SourceId.KKPHIM in enabled) add(SourceId.KKPHIM to { getCatalog(SourceId.KKPHIM, "hoat-hinh", page) })
                if (SourceId.K20 in enabled) add(SourceId.K20 to { getCatalog(SourceId.K20, "hoat-hinh", page) })
                if (SourceId.KHOPHIM in enabled) add(SourceId.KHOPHIM to { getCatalog(SourceId.KHOPHIM, "hoat-hinh", page) })
            }
            else -> {
                val cat = if (mediaType == MediaType.SERIES) "phim-bo" else "phim-le"
                buildList {
                    if (SourceId.KKPHIM in enabled) add(SourceId.KKPHIM to { getCatalog(SourceId.KKPHIM, cat, page, genre = filterSlug) })
                    if (SourceId.COBEPHIM in enabled) add(SourceId.COBEPHIM to { getCatalog(SourceId.COBEPHIM, cat, page, genre = filterSlug) })
                    if (SourceId.K20 in enabled) add(SourceId.K20 to { getCatalog(SourceId.K20, cat, page, genre = filterSlug) })
                    if (filterSlug == null) {
                        if (SourceId.VSMOV in enabled && mediaType == MediaType.MOVIE) {
                            add(SourceId.VSMOV to { getCatalog(SourceId.VSMOV, "phim-le", page) })
                        }
                        if (SourceId.KHOPHIM in enabled) {
                            add(SourceId.KHOPHIM to { getCatalog(SourceId.KHOPHIM, cat, page) })
                        }
                    }
                }
            }
        }

        val collected = LinkedHashMap<SourceId, PagedMovies>()
        val lock = Any()
        val orderedSources = calls.map { it.first }

        coroutineScope {
            calls.forEach { (src, loader) ->
                launch {
                    val paged = withTimeoutOrNull(3_800L) {
                        runCatching { loader() }.getOrNull()
                    }
                    if (paged != null && paged.items.isNotEmpty()) {
                        val snapshot = synchronized(lock) {
                            collected[src] = paged
                            val lists = orderedSources.mapNotNull { collected[it]?.items }
                            PagedMovies(
                                items = interleaveMoviesDeduplicated(lists, maxTotal = 36),
                                page = page,
                                hasMore = collected.values.any { it.hasMore }
                            )
                        }
                        send(snapshot)
                    }
                }
            }
        }

        val finalPaged = synchronized(lock) {
            val lists = orderedSources.mapNotNull { collected[it]?.items }
            PagedMovies(
                items = interleaveMoviesDeduplicated(lists, maxTotal = 36),
                page = page,
                hasMore = collected.values.any { it.hasMore }
            )
        }
        send(finalPaged)
    }

    suspend fun getUnifiedBrowse(
        mediaType: MediaType,
        filterSlug: String? = null,
        page: Int = 1
    ): PagedMovies {
        var latest = PagedMovies(emptyList(), page, false)
        streamUnifiedBrowse(mediaType, filterSlug, page).collect { latest = it }
        return latest
    }

    /**
     * Unified search returning ONE deduplicated movie grid plus live sports matches cleanly separated below.
     */
    suspend fun searchUnified(query: String): Pair<List<MovieItem>, List<MovieItem>> {
        val bySource = searchAll(query, filterSource = null)
        val movieOrder = listOf(
            SourceId.COBEPHIM,
            SourceId.KKPHIM,
            SourceId.VSMOV,
            SourceId.K20,
            SourceId.KHOPHIM,
            SourceId.SHOWBOX
        )
        val movieLists = movieOrder.mapNotNull { bySource[it]?.takeIf { list -> list.isNotEmpty() } }
        val mergedMovies = interleaveMoviesDeduplicated(movieLists, maxTotal = 40)
        val sportMatches = bySource[SourceId.SPORT_TV].orEmpty()
        return mergedMovies to sportMatches
    }

    suspend fun getCatalogTabs(sourceId: SourceId): List<CatalogTab> {
        synchronized(this) {
            val cached = tabsCache[sourceId]
            if (cached != null && !isExpired(cached.timestampMs)) return cached.value
        }
        val tabs = provider(sourceId).getCatalogTabs()
        synchronized(this) {
            tabsCache[sourceId] = CacheEntry(tabs, System.currentTimeMillis())
        }
        return tabs
    }

    suspend fun getCatalog(
        sourceId: SourceId,
        catalogId: String,
        page: Int = 1,
        genre: String? = null,
        bypassCache: Boolean = false
    ): PagedMovies {
        val key = "${sourceId.name}|$catalogId|$page|${genre.orEmpty()}"
        val ttl = if (sourceId == SourceId.SPORT_TV) SPORT_CACHE_TTL_MS else CACHE_TTL_MS
        if (!bypassCache) {
            synchronized(this) {
                val cached = catalogCache[key]
                if (cached != null && !isExpired(cached.timestampMs, ttl)) return cached.value
            }
        }
        val paged = provider(sourceId).getCatalog(catalogId, page, genre)
        synchronized(this) {
            if (catalogCache.size >= MAX_CATALOG_CACHE) {
                catalogCache.entries.firstOrNull()?.let { catalogCache.remove(it.key) }
            }
            catalogCache[key] = CacheEntry(paged, System.currentTimeMillis())
        }
        return paged
    }

    suspend fun getGenres(sourceId: SourceId): List<GenreItem> {
        return provider(sourceId).getGenres()
    }

    suspend fun searchAll(
        query: String,
        filterSource: SourceId? = null
    ): Map<SourceId, List<MovieItem>> = coroutineScope {
        val targets = if (filterSource != null) {
            listOf(filterSource)
        } else {
            listOf(
                SourceId.KKPHIM,
                SourceId.KHOPHIM,
                SourceId.VSMOV,
                SourceId.COBEPHIM,
                SourceId.K20,
                SourceId.SHOWBOX,
                SourceId.SPORT_TV
            ).filter { it in storage.settings.value.enabledSources }
        }

        targets.map { source ->
            async {
                source to runCatching {
                    provider(source).search(query, 1).take(MAX_SEARCH_PER_SOURCE)
                }.getOrDefault(emptyList())
            }
        }.awaitAll().toMap()
    }

    suspend fun getMovieDetail(movie: MovieItem): MovieDetail = coroutineScope {
        val key = movie.uniqueKey
        synchronized(this@MovieRepository) {
            val cached = detailCache[key]
            if (cached != null && !isExpired(cached.timestampMs)) return@coroutineScope cached.value
        }

        val rawDetail = when {
            // Rescue legacy K20 saved Favorites / Watch History IDs (`kkphim:<slug>`, `vsmov:<slug>`) seamlessly
            movie.source == SourceId.K20 && movie.id.startsWith("kkphim:") -> {
                val slug = movie.id.removePrefix("kkphim:").substringBefore(':')
                val kk = kkPhimProvider.getMovieDetail(slug, movie.mediaType)
                kk.copy(item = kk.item.copy(source = SourceId.K20, id = movie.id))
            }
            movie.source == SourceId.K20 && movie.id.startsWith("vsmov:") -> {
                val slug = movie.id.removePrefix("vsmov:").substringBefore(':')
                val vs = vsMovProvider.getMovieDetail(slug, movie.mediaType)
                vs.copy(item = vs.item.copy(source = SourceId.K20, id = movie.id))
            }
            movie.source == SourceId.K20 && k20Provider.isNguonCMode() -> {
                val cleanSlug = k20Provider.stripLegacyPrefix(movie.id)
                val ncDeferred = async { k20Provider.getMovieDetail(cleanSlug, movie.mediaType) }
                val kkDeferred = async {
                    withTimeoutOrNull(2_500L) {
                        runCatching { kkPhimProvider.getMovieDetail(cleanSlug, movie.mediaType) }.getOrNull()
                    }
                }
                val vsDeferred = async {
                    withTimeoutOrNull(2_500L) {
                        runCatching { vsMovProvider.getMovieDetail(cleanSlug, movie.mediaType) }.getOrNull()
                    }
                }
                val nc = ncDeferred.await()
                val kk = kkDeferred.await()?.takeIf { isSameMovieForCrossUpgrade(nc, it) }
                val vs = vsDeferred.await()?.takeIf { isSameMovieForCrossUpgrade(nc, it) }

                val directServers = buildList {
                    kk?.servers?.forEach { srv ->
                        val prefix = if (srv.serverName.contains("KKPhim", true)) srv.serverName else "KKPhim HLS • ${srv.serverName}"
                        add(srv.copy(serverName = prefix))
                    }
                    vs?.servers?.forEach { srv ->
                        val prefix = if (srv.serverName.contains("VSMOV", true)) srv.serverName else "VSMOV HLS • ${srv.serverName}"
                        add(srv.copy(serverName = prefix))
                    }
                }
                val enrichedImdb = nc.imdbId
                    .ifBlank { kk?.imdbId.orEmpty() }
                    .ifBlank { vs?.imdbId.orEmpty() }
                val enrichedTmdb = nc.tmdbId
                    .ifBlank { kk?.tmdbId.orEmpty() }
                    .ifBlank { vs?.tmdbId.orEmpty() }

                nc.copy(
                    item = nc.item.copy(id = movie.id),
                    servers = directServers + nc.servers,
                    imdbId = enrichedImdb,
                    tmdbId = enrichedTmdb
                )
            }
            else -> provider(movie.source).getMovieDetail(movie.id, movie.mediaType)
        }

        // Attach explicit ShowBox 4K & ShowBox 1080P servers on KKPhim/VSMOV/CoBePhim/NguonC movies with IMDb ID
        val detail = if (movie.source != SourceId.SHOWBOX &&
            movie.source != SourceId.SPORT_TV &&
            SourceId.SHOWBOX in storage.settings.value.enabledSources &&
            rawDetail.imdbId.startsWith("tt")
        ) {
            val showBoxServers = showBoxProvider.buildCrossSourceServers(rawDetail)
            rawDetail.copy(servers = rawDetail.servers + showBoxServers)
        } else {
            rawDetail
        }

        synchronized(this@MovieRepository) {
            if (detailCache.size >= MAX_DETAIL_CACHE) {
                detailCache.entries.firstOrNull()?.let { detailCache.remove(it.key) }
            }
            detailCache[key] = CacheEntry(detail, System.currentTimeMillis())
        }
        detail
    }

    suspend fun resolveStreams(episode: EpisodeItem, detail: MovieDetail): List<StreamSource> {
        // Direct routing when user picks ShowBox 4K or ShowBox 1080P server on ANY source
        if (episode.slug == ShowBoxProvider.TIER_4K || episode.slug == ShowBoxProvider.TIER_1080P) {
            val stremioType = if (episode.k20VideoId.contains(":")) "series" else "movie"
            val videoId = episode.k20VideoId.ifBlank { detail.imdbId.ifBlank { detail.item.id } }
            return showBoxProvider.resolveForTier(
                stremioType = stremioType,
                videoId = videoId,
                preferredTier = episode.slug,
                allowK20Fallback = detail.item.source == SourceId.SHOWBOX
            )
        }
        return provider(detail.item.source).resolveStream(episode, detail)
    }

    /**
     * Curates raw provider home sections into clean, content-first Netflix/Apple TV shelves:
     * - Merges & deduplicates redundant "Mới cập nhật" / "Phim lẻ" / "Phim bộ" shelves across providers
     * - Strips technical scraper prefixes ("CoBePhim •", "KKPhim •", etc.)
     * - Guarantees Sport TV NEVER hijacks the Movie Hero and ALWAYS sits strictly at the bottom shelf
     */
    internal fun buildCuratedHome(
        bySource: Map<SourceId, List<HomeSection>>
    ): List<HomeSection> {
        val movieSourcesPresent = bySource.keys.any { it != SourceId.SPORT_TV }
        if (!movieSourcesPresent) return emptyList()

        val coBe = bySource[SourceId.COBEPHIM].orEmpty()
        val kk = bySource[SourceId.KKPHIM].orEmpty()
        val kho = bySource[SourceId.KHOPHIM].orEmpty()
        val vs = bySource[SourceId.VSMOV].orEmpty()
        val k20 = bySource[SourceId.K20].orEmpty()
        val showBox = bySource[SourceId.SHOWBOX].orEmpty()
        val sport = bySource[SourceId.SPORT_TV].orEmpty()

        val result = mutableListOf<HomeSection>()
        val usedKeys = HashSet<String>()

        fun addShelf(id: String, title: String, source: SourceId, catalogId: String?, pools: List<List<MovieItem>>, maxItems: Int = 18) {
            val merged = interleaveMoviesDeduplicated(pools, maxTotal = maxItems, excludeNormTitles = usedKeys)
            if (merged.isNotEmpty()) {
                merged.forEach { usedKeys.add(dedupKeyForMovie(it)) }
                result += HomeSection(
                    id = id,
                    title = title,
                    source = source,
                    catalogId = catalogId,
                    movies = merged
                )
            }
        }

        // 1. Thịnh hành hôm nay (CoBePhim Hot + KhoPhim Hot — richest ratings & backdrops for Netflix Hero!)
        addShelf(
            id = "curated_trending",
            title = "Thịnh hành hôm nay",
            source = SourceId.COBEPHIM,
            catalogId = "hot",
            pools = listOfNotNull(
                coBe.firstOrNull { it.id == "cb_hot" }?.movies ?: coBe.firstOrNull()?.movies,
                kho.firstOrNull { it.id == "kp_hot" }?.movies
            )
        )

        // 2. Mới cập nhật (unified across KKPhim, VSMOV, NguonC, KhoPhim — 1 crisp shelf instead of 4!)
        addShelf(
            id = "curated_newest",
            title = "Mới cập nhật",
            source = SourceId.KKPHIM,
            catalogId = "phim-moi-cap-nhat",
            pools = listOfNotNull(
                kk.firstOrNull { it.id == "kk_newest" }?.movies ?: kk.firstOrNull()?.movies,
                vs.firstOrNull { it.id == "vs_newest" }?.movies ?: vs.firstOrNull()?.movies,
                k20.firstOrNull { it.id == "nc_newest" }?.movies ?: k20.firstOrNull()?.movies,
                kho.firstOrNull { it.id == "kp_newest" }?.movies ?: kho.firstOrNull()?.movies
            )
        )

        // 3. Phim bộ đang hot (CoBePhim Weekly + NguonC Series)
        addShelf(
            id = "curated_series",
            title = "Phim bộ đáng xem",
            source = SourceId.K20,
            catalogId = "phim-bo",
            pools = listOfNotNull(
                coBe.firstOrNull { it.id == "cb_weekly" }?.movies,
                k20.firstOrNull { it.id == "nc_series" }?.movies
            )
        )

        // 4. Phim lẻ đặc sắc (KKPhim + KhoPhim + VSMOV movies)
        addShelf(
            id = "curated_movies",
            title = "Phim lẻ chọn lọc",
            source = SourceId.KKPHIM,
            catalogId = "phim-le",
            pools = listOfNotNull(
                kk.firstOrNull { it.id == "kk_movies" }?.movies,
                kho.firstOrNull { it.id == "kp_movies" }?.movies,
                vs.firstOrNull { it.id == "vs_movies" }?.movies
            )
        )

        // 5. Chiếu rạp 4K Quốc tế (ShowBox 4K/1080p)
        addShelf(
            id = "curated_4k",
            title = "Chiếu rạp Quốc tế 4K",
            source = SourceId.SHOWBOX,
            catalogId = "movie|top",
            pools = showBox.map { it.movies }
        )

        // 6. Sport TV ALWAYS pushed strictly to the VERY BOTTOM shelf of Home!
        if (sport.isNotEmpty()) {
            val mergedSport = interleaveMoviesDeduplicated(sport.map { it.movies }, maxTotal = 16)
            if (mergedSport.isNotEmpty()) {
                result += HomeSection(
                    id = "curated_sport_bottom",
                    title = "Thể thao trực tiếp",
                    source = SourceId.SPORT_TV,
                    catalogId = "gv|football",
                    movies = mergedSport
                )
            }
        }

        return result
    }

    private fun dedupKeyForMovie(movie: MovieItem): String {
        val normTitle = normalizeCompareText(movie.title)
        return if (normTitle.length >= 2) normTitle else movie.uniqueKey
    }

    internal fun interleaveMoviesDeduplicated(
        lists: List<List<MovieItem>>,
        maxTotal: Int = 24,
        excludeNormTitles: Set<String> = emptySet()
    ): List<MovieItem> {
        if (lists.isEmpty()) return emptyList()
        val seen = HashSet<String>(excludeNormTitles)
        val result = ArrayList<MovieItem>(maxTotal.coerceAtMost(48))
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in lists) {
                if (i < list.size) {
                    val m = list[i]
                    val key = dedupKeyForMovie(m)
                    if (seen.add(key)) {
                        result += m
                        if (result.size >= maxTotal) return result
                    }
                }
            }
        }
        return result
    }

    private fun homeCacheKey(): String {
        val s = storage.settings.value
        return "${s.enabledSources.joinToString(",")}|${s.k20ManifestUrl}|${s.showBoxManifestUrl}|${s.khoPhimApiBaseUrl}|${s.khoPhimApiKey}|${s.khoPhimWebBaseUrl}|${s.sportTvUrl}|${s.highFlySportUrl}|${s.xoiLacUrl}|${s.gaVangUrl}|${s.xoiCheUrl}|${s.colaTvUrl}|${s.kkPhimBaseUrl}|${s.vsMovBaseUrl}|${s.coBeApiBaseUrl}|${s.coBeWebBaseUrl}"
    }

    internal fun isSameMovieForCrossUpgrade(primary: MovieDetail, candidate: MovieDetail): Boolean {
        if (candidate.servers.isEmpty()) return false
        if (primary.imdbId.isNotBlank() && candidate.imdbId.isNotBlank()) {
            return primary.imdbId.equals(candidate.imdbId, ignoreCase = true)
        }
        val y1 = primary.item.year.toIntOrNull()
        val y2 = candidate.item.year.toIntOrNull()
        if (y1 != null && y2 != null && abs(y1 - y2) > 1) return false

        val pTitle = normalizeCompareText(primary.item.title)
        val pOrigin = normalizeCompareText(primary.item.originTitle)
        val cTitle = normalizeCompareText(candidate.item.title)
        val cOrigin = normalizeCompareText(candidate.item.originTitle)

        fun matches(a: String, b: String): Boolean =
            a.length >= 2 && b.length >= 2 && (a == b || a.contains(b) || b.contains(a))

        return matches(pTitle, cTitle) ||
            matches(pOrigin, cOrigin) ||
            matches(pTitle, cOrigin) ||
            matches(pOrigin, cTitle)
    }

    private fun normalizeCompareText(raw: String): String {
        if (raw.isBlank()) return ""
        return Normalizer.normalize(raw.lowercase(), Normalizer.Form.NFD)
            .replace(DIACRITICS_COMPARE_REGEX, "")
            .replace('đ', 'd')
            .replace(NON_ALNUM_REGEX, "")
    }

    private fun isExpired(timestampMs: Long, ttlMs: Long = CACHE_TTL_MS): Boolean {
        return System.currentTimeMillis() - timestampMs > ttlMs
    }

    companion object {
        private val DIACRITICS_COMPARE_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
        private const val SPORT_CACHE_TTL_MS = 30 * 1000L
        private const val MAX_SECTIONS_PER_SOURCE_ON_HOME = 2
        private const val MAX_MOVIES_PER_HOME_ROW = 14
        private const val MAX_SEARCH_PER_SOURCE = 18
        private const val MAX_CATALOG_CACHE = 20
        private const val MAX_DETAIL_CACHE = 20
    }
}
