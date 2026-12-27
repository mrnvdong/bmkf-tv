package com.bmkf.tv.data.repository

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
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.data.source.CoBePhimProvider
import com.bmkf.tv.data.source.K20StremioProvider
import com.bmkf.tv.data.source.KhoPhimProvider
import com.bmkf.tv.data.source.KkPhimProvider
import com.bmkf.tv.data.source.MovieSourceProvider
import com.bmkf.tv.data.source.ShowBoxProvider
import com.bmkf.tv.data.source.SportTvProvider
import com.bmkf.tv.data.source.VsMovProvider
import com.bmkf.tv.data.storage.LocalStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.network.SourceCircuitBreaker
import com.bmkf.tv.data.network.SourceHealthSnapshot
import com.bmkf.tv.data.network.StreamResolver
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
        colaTvUrlProvider = { storage.settings.value.colaTvUrl },
        colaTvApiUrlProvider = { storage.settings.value.colaTvApiUrl },
        sutBongUrlProvider = { storage.settings.value.sutBongUrl },
        sutBongApiUrlProvider = { storage.settings.value.sutBongApiUrl },
        sportXzUrlProvider = { storage.settings.value.sportXzUrl }
    )

    val circuitBreaker = SourceCircuitBreaker()
    val sourceHealth: StateFlow<Map<SourceId, SourceHealthSnapshot>> = circuitBreaker.healthFlow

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

    suspend fun fetchCrossBroadcasterAudioCatalog(
        movie: MovieItem,
        existingServers: List<EpisodeServer>,
        currentVideoBroadcasterKey: String
    ): com.bmkf.tv.player.CrossBroadcasterAudioCatalog {
        if (movie.source != SourceId.SPORT_TV) {
            return com.bmkf.tv.player.CrossBroadcasterAudioCatalog()
        }
        return runCatching {
            sportTvProvider.fetchCrossBroadcasterAudioCatalog(
                movie = movie,
                existingServers = existingServers,
                currentVideoBroadcasterKey = currentVideoBroadcasterKey
            )
        }.getOrDefault(com.bmkf.tv.player.CrossBroadcasterAudioCatalog())
    }

    fun trimCaches() {
        synchronized(this) {
            cachedHomeKey = null
            cachedHome = null
            catalogCache.clear()
            detailCache.clear()
        }
    }

    fun resetSourceHealth() {
        circuitBreaker.resetAll()
    }

    private fun hideAdult(): Boolean = storage.settings.value.hideAdultContent

    private fun filterAdultMovies(items: List<MovieItem>): List<MovieItem> {
        return if (hideAdult()) items.filterNot(AdultContentFilter::isAdultMovie) else items
    }

    private fun filterAdultGenres(genres: List<GenreItem>): List<GenreItem> {
        return if (hideAdult()) genres.filterNot(AdultContentFilter::isAdultGenre) else genres
    }

    private suspend fun <T> executeWithCircuitBreaker(
        sourceId: SourceId,
        defaultValue: T,
        isEmptyResult: (T) -> Boolean = { false },
        block: suspend () -> T
    ): T {
        if (!circuitBreaker.canAttempt(sourceId)) return defaultValue
        val t0 = System.currentTimeMillis()
        return try {
            val res = block()
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            if (isEmptyResult(res)) {
                circuitBreaker.recordFailure(sourceId, "Dữ liệu trống")
            } else {
                circuitBreaker.recordSuccess(sourceId, elapsed)
            }
            res
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            circuitBreaker.recordFailure(sourceId, t.message ?: t.javaClass.simpleName)
            defaultValue
        }
    }

    fun getCachedHomeIfValid(): List<HomeSection>? {
        val key = homeCacheKey()
        val rawSections = synchronized(this) {
            val entry = cachedHome ?: return null
            if (cachedHomeKey == key && !isExpired(entry.timestampMs)) entry.value else null
        } ?: return null
        if (!hideAdult()) return rawSections
        return rawSections.mapNotNull { sec ->
            val clean = filterAdultMovies(sec.movies)
            if (clean.isEmpty()) null else sec.copy(movies = clean)
        }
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
        val ordered = MovieSpeedRegistry.sortMovieSources(
            listOf(
                SourceId.COBEPHIM,
                SourceId.KKPHIM,
                SourceId.KHOPHIM,
                SourceId.VSMOV,
                SourceId.K20,
                SourceId.SHOWBOX,
                SourceId.SPORT_TV
            ).filter { it in enabled }
        )

        val collectedBySource = LinkedHashMap<SourceId, List<HomeSection>>()
        val lock = Any()
        val fetchSemaphore = Semaphore(MAX_CONCURRENT_HOME_FETCHES)

        coroutineScope {
            ordered.forEach { source ->
                launch {
                    val fetched = fetchSemaphore.withPermit {
                        executeWithCircuitBreaker(
                            sourceId = source,
                            defaultValue = emptyList(),
                            isEmptyResult = { it.isEmpty() }
                        ) {
                            provider(source).getHomeSections()
                                .take(MAX_SECTIONS_PER_SOURCE_ON_HOME)
                                .mapNotNull { sec ->
                                    val clean = filterAdultMovies(sec.movies).take(MAX_MOVIES_PER_HOME_ROW)
                                    if (clean.isEmpty()) null else sec.copy(movies = clean)
                                }
                        }
                    }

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
            synchronized(this@MovieRepository) {
                cachedHomeKey = key
                cachedHome = CacheEntry(finalList, System.currentTimeMillis())
            }
        }
        send(finalList)
    }.flowOn(Dispatchers.IO)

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
                val candidateCalls = LinkedHashMap<SourceId, suspend () -> PagedMovies>()
                if (SourceId.KKPHIM in enabled) candidateCalls[SourceId.KKPHIM] = { getCatalog(SourceId.KKPHIM, cat, page, genre = filterSlug) }
                if (SourceId.COBEPHIM in enabled) candidateCalls[SourceId.COBEPHIM] = { getCatalog(SourceId.COBEPHIM, cat, page, genre = filterSlug) }
                if (SourceId.K20 in enabled) candidateCalls[SourceId.K20] = { getCatalog(SourceId.K20, cat, page, genre = filterSlug) }
                if (filterSlug == null) {
                    if (SourceId.VSMOV in enabled && mediaType == MediaType.MOVIE) {
                        candidateCalls[SourceId.VSMOV] = { getCatalog(SourceId.VSMOV, "phim-le", page) }
                    }
                    if (SourceId.KHOPHIM in enabled) {
                        candidateCalls[SourceId.KHOPHIM] = { getCatalog(SourceId.KHOPHIM, cat, page) }
                    }
                }
                MovieSpeedRegistry.sortMovieSources(candidateCalls.keys).mapNotNull { src ->
                    candidateCalls[src]?.let { src to it }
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
                        executeWithCircuitBreaker(
                            sourceId = src,
                            defaultValue = null,
                            isEmptyResult = { it == null || it.items.isEmpty() }
                        ) { loader() }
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
    }.flowOn(Dispatchers.IO)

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
    suspend fun searchUnified(query: String): Pair<List<MovieItem>, List<MovieItem>> = withContext(Dispatchers.IO) {
        val bySource = searchAll(query, filterSource = null)
        val movieOrder = MovieSpeedRegistry.sortMovieSources(
            listOf(
                SourceId.KKPHIM,
                SourceId.COBEPHIM,
                SourceId.SHOWBOX,
                SourceId.KHOPHIM,
                SourceId.VSMOV,
                SourceId.K20
            )
        )
        val movieLists = movieOrder.mapNotNull { bySource[it]?.takeIf { list -> list.isNotEmpty() } }
        val mergedMovies = interleaveMoviesDeduplicated(movieLists, maxTotal = 40)
        val sportMatches = bySource[SourceId.SPORT_TV].orEmpty()
        mergedMovies to sportMatches
    }

    suspend fun getCatalogTabs(sourceId: SourceId): List<CatalogTab> = withContext(Dispatchers.IO) {
        val rawTabs = synchronized(this@MovieRepository) {
            tabsCache[sourceId]?.takeIf { !isExpired(it.timestampMs) }?.value
        } ?: provider(sourceId).getCatalogTabs().also { fetched ->
            synchronized(this@MovieRepository) {
                tabsCache[sourceId] = CacheEntry(fetched, System.currentTimeMillis())
            }
        }
        if (hideAdult()) {
            rawTabs
                .filterNot { AdultContentFilter.isAdultGenreToken(it.id) || AdultContentFilter.isAdultGenreToken(it.title) }
                .map { tab -> tab.copy(genres = filterAdultGenres(tab.genres)) }
        } else {
            rawTabs
        }
    }

    suspend fun getCatalog(
        sourceId: SourceId,
        catalogId: String,
        page: Int = 1,
        genre: String? = null,
        bypassCache: Boolean = false
    ): PagedMovies = withContext(Dispatchers.IO) {
        val adultHidden = hideAdult()
        if (adultHidden && (
                AdultContentFilter.isAdultGenreToken(catalogId) ||
                    (!genre.isNullOrBlank() && AdultContentFilter.isAdultGenreToken(genre))
                )
        ) {
            return@withContext PagedMovies(emptyList(), page, false)
        }

        val key = "${sourceId.name}|$catalogId|$page|${genre.orEmpty()}|$adultHidden"
        val ttl = if (sourceId == SourceId.SPORT_TV) SPORT_CACHE_TTL_MS else CACHE_TTL_MS
        if (!bypassCache) {
            val cachedValue = synchronized(this@MovieRepository) {
                val cached = catalogCache[key]
                if (cached != null && !isExpired(cached.timestampMs, ttl)) cached.value else null
            }
            if (cachedValue != null) {
                return@withContext if (adultHidden) {
                    cachedValue.copy(items = filterAdultMovies(cachedValue.items))
                } else {
                    cachedValue
                }
            }
        }
        val rawPaged = provider(sourceId).getCatalog(catalogId, page, genre)
        val paged = rawPaged.copy(items = filterAdultMovies(rawPaged.items))
        synchronized(this@MovieRepository) {
            if (catalogCache.size >= MAX_CATALOG_CACHE) {
                catalogCache.entries.firstOrNull()?.let { catalogCache.remove(it.key) }
            }
            catalogCache[key] = CacheEntry(paged, System.currentTimeMillis())
        }
        paged
    }

    suspend fun getGenres(sourceId: SourceId): List<GenreItem> = withContext(Dispatchers.IO) {
        filterAdultGenres(provider(sourceId).getGenres())
    }

    suspend fun searchAll(
        query: String,
        filterSource: SourceId? = null
    ): Map<SourceId, List<MovieItem>> = withContext(Dispatchers.IO) {
        val adultHidden = hideAdult()
        val blockedAdultQuery = adultHidden && AdultContentFilter.isExplicitAdultSearchQuery(query)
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
                if (blockedAdultQuery && source != SourceId.SPORT_TV) {
                    source to emptyList()
                } else {
                    source to executeWithCircuitBreaker(
                        sourceId = source,
                        defaultValue = emptyList(),
                        isEmptyResult = { false } // Empty search query match is not a source outage
                    ) {
                        filterAdultMovies(provider(source).search(query, 1)).take(MAX_SEARCH_PER_SOURCE)
                    }
                }
            }
        }.awaitAll().toMap()
    }

    suspend fun getMovieDetail(movie: MovieItem): MovieDetail = withContext(Dispatchers.IO) {
        val key = movie.uniqueKey
        if (hideAdult() && AdultContentFilter.isAdultMovie(movie)) {
            throw IllegalStateException("Nội dung 18+ đã được ẩn bởi Chế độ Gia đình (có thể thay đổi trong Cài đặt).")
        }
        synchronized(this@MovieRepository) {
            val cached = detailCache[key]
            if (cached != null && !isExpired(cached.timestampMs)) {
                if (hideAdult() && AdultContentFilter.isAdultDetail(cached.value)) {
                    throw IllegalStateException("Nội dung 18+ đã được ẩn bởi Chế độ Gia đình (có thể thay đổi trong Cài đặt).")
                }
                return@withContext cached.value
            }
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
            movie.source == SourceId.SHOWBOX -> {
                val sbDetail = showBoxProvider.getMovieDetail(movie.id, movie.mediaType)
                if (sbDetail.item.mediaType == MediaType.MOVIE) {
                    val viServers = findMatchingVietnameseMovieServers(sbDetail)
                    if (viServers.isNotEmpty()) {
                        sbDetail.copy(servers = sbDetail.servers + viServers)
                    } else {
                        sbDetail
                    }
                } else {
                    sbDetail
                }
            }
            else -> {
                val lookupId = if (movie.source == SourceId.K20 && k20Provider.isNguonCMode()) {
                    k20Provider.stripLegacyPrefix(movie.id)
                } else {
                    movie.id
                }
                val baseDetail = provider(movie.source).getMovieDetail(lookupId, movie.mediaType).let {
                    if (it.item.id != movie.id) it.copy(item = it.item.copy(id = movie.id)) else it
                }
                if (movie.source != SourceId.SPORT_TV) {
                    enrichWithFastPartnerDirectServers(baseDetail, slugHint = lookupId)
                } else {
                    baseDetail
                }
            }
        }

        // Attach explicit International 4K/1080P multi-engine servers on KKPhim/VSMOV/CoBePhim/NguonC movies with IMDb ID
        val withShowBox = if (movie.source != SourceId.SHOWBOX &&
            movie.source != SourceId.SPORT_TV &&
            SourceId.SHOWBOX in storage.settings.value.enabledSources &&
            rawDetail.imdbId.startsWith("tt")
        ) {
            val showBoxServers = showBoxProvider.buildCrossSourceServers(rawDetail)
            rawDetail.copy(servers = rawDetail.servers + showBoxServers)
        } else {
            rawDetail
        }

        // Rank all candidate servers by Note 8 live CDN speed score + native Direct HLS priority!
        val detail = if (movie.source != SourceId.SPORT_TV && withShowBox.servers.size > 1) {
            withShowBox.copy(
                servers = MovieSpeedRegistry.sortEpisodeServers(withShowBox.servers, movie.source)
            )
        } else {
            withShowBox
        }

        if (AdultContentFilter.isAdultDetail(detail) && hideAdult()) {
            throw IllegalStateException("Nội dung 18+ đã được ẩn bởi Chế độ Gia đình (có thể thay đổi trong Cài đặt).")
        }

        synchronized(this@MovieRepository) {
            if (detailCache.size >= MAX_DETAIL_CACHE) {
                detailCache.entries.firstOrNull()?.let { detailCache.remove(it.key) }
            }
            detailCache[key] = CacheEntry(detail, System.currentTimeMillis())
        }
        detail
    }

    /**
     * Cross-searches fast Direct HLS partner sources (KKPhim, CoBePhim, and VSMOV backup) by slug
     * AND title/originTitle + ±1 year so slow VSMOV / embed-only NguonC movies automatically get
     * fast 8+ Mbps Direct HLS servers promoted to position #1!
     */
    private suspend fun enrichWithFastPartnerDirectServers(
        primary: MovieDetail,
        slugHint: String
    ): MovieDetail = coroutineScope {
        val enabled = storage.settings.value.enabledSources
        val primarySrc = primary.item.source
        val looksLikeSlug = slugHint.isNotBlank() &&
            !slugHint.startsWith("tt") &&
            !slugHint.all(Char::isDigit) &&
            !slugHint.contains(' ')

        val searchQuery = primary.item.originTitle.trim()
            .takeIf { it.length >= 2 }
            ?: primary.item.title.trim()

        suspend fun lookupPartner(partnerId: SourceId, partnerProvider: MovieSourceProvider): MovieDetail? {
            if (partnerId == primarySrc || partnerId !in enabled || !circuitBreaker.canAttempt(partnerId)) {
                return null
            }
            return withTimeoutOrNull(2_200L) {
                if (looksLikeSlug) {
                    val bySlug = runCatching {
                        partnerProvider.getMovieDetail(slugHint, primary.item.mediaType)
                    }.getOrNull()
                    if (bySlug != null && isSameMovieForCrossUpgrade(primary, bySlug)) {
                        return@withTimeoutOrNull bySlug
                    }
                }
                if (searchQuery.length < 2) return@withTimeoutOrNull null
                val hit = runCatching {
                    partnerProvider.search(searchQuery, 1)
                        .firstOrNull { cand -> matchesPartnerMovieItem(primary.item, cand) }
                }.getOrNull() ?: runCatching {
                    val altTitle = primary.item.title.trim()
                    if (altTitle.length >= 2 && !altTitle.equals(searchQuery, ignoreCase = true)) {
                        partnerProvider.search(altTitle, 1)
                            .firstOrNull { cand -> matchesPartnerMovieItem(primary.item, cand) }
                    } else null
                }.getOrNull() ?: return@withTimeoutOrNull null

                runCatching {
                    partnerProvider.getMovieDetail(hit.id, primary.item.mediaType)
                }.getOrNull()?.takeIf { isSameMovieForCrossUpgrade(primary, it) }
            }
        }

        val kkDeferred = async { lookupPartner(SourceId.KKPHIM, kkPhimProvider) }
        val cbDeferred = async { lookupPartner(SourceId.COBEPHIM, coBePhimProvider) }
        val vsDeferred = async {
            // Only query VSMOV as fallback when opening embed-only NguonC or an empty source
            if (primarySrc == SourceId.K20 || primary.servers.isEmpty()) {
                lookupPartner(SourceId.VSMOV, vsMovProvider)
            } else {
                null
            }
        }

        val kk = kkDeferred.await()
        val cb = cbDeferred.await()
        val vs = vsDeferred.await()

        val partnerDetectedAdult = listOfNotNull(kk, cb, vs).any(AdultContentFilter::isAdultDetail)
        if (partnerDetectedAdult) {
            AdultContentFilter.markSlugAsAdult(primary.item.id)
        }

        val taggedPrimaryServers = primary.servers.map { srv ->
            tagServerWithSourceLabel(srv, primarySrc)
        }
        val partnerServers = buildList {
            kk?.servers?.forEach { srv ->
                add(tagServerWithSourceLabel(srv, SourceId.KKPHIM))
            }
            cb?.servers?.forEach { srv ->
                add(tagCoBePartnerServer(srv, cb.item.id))
            }
            vs?.servers?.forEach { srv ->
                add(tagServerWithSourceLabel(srv, SourceId.VSMOV))
            }
        }

        val enrichedImdb = primary.imdbId
            .ifBlank { kk?.imdbId.orEmpty() }
            .ifBlank { cb?.imdbId.orEmpty() }
            .ifBlank { vs?.imdbId.orEmpty() }
        val enrichedTmdb = primary.tmdbId
            .ifBlank { kk?.tmdbId.orEmpty() }
            .ifBlank { cb?.tmdbId.orEmpty() }
            .ifBlank { vs?.tmdbId.orEmpty() }

        primary.copy(
            item = if (partnerDetectedAdult) primary.item.copy(isAdult = true) else primary.item,
            servers = taggedPrimaryServers + partnerServers,
            imdbId = enrichedImdb,
            tmdbId = enrichedTmdb
        )
    }

    private fun tagServerWithSourceLabel(srv: EpisodeServer, src: SourceId): EpisodeServer {
        val tag = when (src) {
            SourceId.KKPHIM -> "KKPhim"
            SourceId.COBEPHIM -> "CoBePhim"
            SourceId.VSMOV -> "VSMOV"
            SourceId.KHOPHIM -> "KhoPhim"
            SourceId.K20 -> "NguonC"
            else -> return srv
        }
        val prefixedName = if (srv.serverName.contains(tag, ignoreCase = true)) {
            srv.serverName
        } else {
            "$tag HLS • ${srv.serverName}"
        }
        return srv.copy(
            serverName = prefixedName,
            episodes = srv.episodes.map { ep -> ep.copy(serverName = prefixedName) }
        )
    }

    private fun tagCoBePartnerServer(srv: EpisodeServer, coBeMovieSlug: String): EpisodeServer {
        val prefixedName = if (srv.serverName.contains("CoBePhim", ignoreCase = true)) {
            srv.serverName
        } else {
            "CoBePhim HLS • ${srv.serverName}"
        }
        return srv.copy(
            serverName = prefixedName,
            episodes = srv.episodes.map { ep ->
                ep.copy(
                    serverName = prefixedName,
                    k20VideoId = "cobephim:$coBeMovieSlug"
                )
            }
        )
    }

    private fun matchesPartnerMovieItem(target: MovieItem, cand: MovieItem): Boolean {
        if (target.mediaType != cand.mediaType && target.mediaType != MediaType.TV && cand.mediaType != MediaType.TV) {
            return false
        }
        val y1 = target.year.take(4).toIntOrNull()
        val y2 = cand.year.take(4).toIntOrNull()
        if (y1 != null && y2 != null && abs(y1 - y2) > 1) return false

        val tTitle = normalizeCompareText(target.title)
        val tOrigin = normalizeCompareText(target.originTitle)
        val cTitle = normalizeCompareText(cand.title)
        val cOrigin = normalizeCompareText(cand.originTitle)

        fun exactOrClose(a: String, b: String): Boolean =
            a.length >= 2 && b.length >= 2 && (a == b || (a.length >= 6 && b.length >= 6 && (a.contains(b) || b.contains(a))))

        return exactOrClose(tTitle, cTitle) ||
            exactOrClose(tOrigin, cOrigin) ||
            exactOrClose(tTitle, cOrigin) ||
            exactOrClose(tOrigin, cTitle)
    }

    private suspend fun findMatchingVietnameseMovieServers(
        sbDetail: MovieDetail
    ): List<EpisodeServer> = coroutineScope {
        val query = sbDetail.item.title.trim()
        if (query.length < 2) return@coroutineScope emptyList()
        val enabled = storage.settings.value.enabledSources
        val targetNorm = normalizeCompareText(query)
        val targetYear = sbDetail.item.year.take(4).toIntOrNull()

        fun matchesExactMovie(cand: MovieItem): Boolean {
            if (cand.mediaType == MediaType.SERIES) return false
            val cy = cand.year.take(4).toIntOrNull()
            if (targetYear != null && cy != null && abs(targetYear - cy) > 1) return false
            val cOrigin = normalizeCompareText(cand.originTitle)
            val cTitle = normalizeCompareText(cand.title)
            return (cOrigin.isNotBlank() && cOrigin == targetNorm) ||
                (cTitle.isNotBlank() && cTitle == targetNorm)
        }

        val kkDeferred = async {
            if (SourceId.KKPHIM !in enabled) return@async null
            withTimeoutOrNull(2_800L) {
                runCatching {
                    val hit = kkPhimProvider.search(query, 1).firstOrNull(::matchesExactMovie)
                        ?: return@runCatching null
                    kkPhimProvider.getMovieDetail(hit.id, MediaType.MOVIE)
                }.getOrNull()
            }
        }
        val cbDeferred = async {
            if (SourceId.COBEPHIM !in enabled) return@async null
            withTimeoutOrNull(2_800L) {
                runCatching {
                    val hit = coBePhimProvider.search(query, 1).firstOrNull(::matchesExactMovie)
                        ?: return@runCatching null
                    coBePhimProvider.getMovieDetail(hit.id, MediaType.MOVIE)
                }.getOrNull()
            }
        }
        val vsDeferred = async {
            if (SourceId.VSMOV !in enabled) return@async null
            withTimeoutOrNull(2_800L) {
                runCatching {
                    val hit = vsMovProvider.search(query, 1).firstOrNull(::matchesExactMovie)
                        ?: return@runCatching null
                    vsMovProvider.getMovieDetail(hit.id, MediaType.MOVIE)
                }.getOrNull()
            }
        }

        val kk = kkDeferred.await()
        val cb = cbDeferred.await()
        val vs = vsDeferred.await()
        buildList {
            kk?.servers?.forEach { srv -> add(tagServerWithSourceLabel(srv, SourceId.KKPHIM)) }
            cb?.servers?.forEach { srv -> add(tagCoBePartnerServer(srv, cb.item.id)) }
            vs?.servers?.forEach { srv -> add(tagServerWithSourceLabel(srv, SourceId.VSMOV)) }
        }
    }

    suspend fun resolveStreams(episode: EpisodeItem, detail: MovieDetail): List<StreamSource> = withContext(Dispatchers.IO) {
        // 0. Direct URL Cast from Phone Co-Pilot Web Remote (.m3u8 / .mp4 / .mkv / .mpd)
        if (episode.id.startsWith("cast_direct") && episode.streamUrl.isNotBlank()) {
            val url = episode.streamUrl.trim()
            val lower = url.lowercase()
            val isDash = lower.contains(".mpd")
            val isHls = !isDash && (lower.contains(".m3u8") || (!lower.contains(".mp4") && !lower.contains(".mkv") && !lower.contains(".webm")))
            return@withContext listOf(
                StreamSource(
                    name = episode.serverName.ifBlank { "Luồng từ Điện thoại" },
                    url = url,
                    isHls = isHls,
                    isDash = isDash
                )
            )
        }
        // 1. Direct routing when user picks any International 4K/1080P/NoTorrent/MovieBox/4KHDHub server on ANY source
        if (ShowBoxProvider.isAddonTierSlug(episode.slug)) {
            val stremioType = if (episode.k20VideoId.contains(":")) "series" else "movie"
            val videoId = episode.k20VideoId.ifBlank { detail.imdbId.ifBlank { detail.item.id } }
            return@withContext showBoxProvider.resolveForTier(
                stremioType = stremioType,
                videoId = videoId,
                preferredTier = episode.slug,
                allowK20Fallback = detail.item.source == SourceId.SHOWBOX
            )
        }
        // 2. Cross-bridged CoBePhim server on any source
        if (episode.coBeEpisodeId > 0L || episode.k20VideoId.startsWith("cobephim:")) {
            return@withContext coBePhimProvider.resolveStream(episode, detail)
        }
        // 3. Cross-bridged KKPhim or VSMOV server on another source
        if (episode.serverName.contains("KKPhim", ignoreCase = true) && detail.item.source != SourceId.KKPHIM) {
            return@withContext kkPhimProvider.resolveStream(episode, detail)
        }
        if ((episode.serverName.contains("VSMOV", ignoreCase = true) ||
                episode.embedUrl.contains("streamvsmov", ignoreCase = true)) &&
            detail.item.source != SourceId.VSMOV
        ) {
            return@withContext vsMovProvider.resolveStream(episode, detail)
        }
        provider(detail.item.source).resolveStream(episode, detail)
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

        // 2. Mới cập nhật (ordered dynamically by Note 8 CDN speed score so fastest sources win deduplication!)
        val newestCandidates = listOf(
            SourceId.KKPHIM to (kk.firstOrNull { it.id == "kk_newest" }?.movies ?: kk.firstOrNull()?.movies),
            SourceId.KHOPHIM to (kho.firstOrNull { it.id == "kp_newest" }?.movies ?: kho.firstOrNull()?.movies),
            SourceId.VSMOV to (vs.firstOrNull { it.id == "vs_newest" }?.movies ?: vs.firstOrNull()?.movies),
            SourceId.K20 to (k20.firstOrNull { it.id == "nc_newest" }?.movies ?: k20.firstOrNull()?.movies)
        ).sortedByDescending { (src, _) -> MovieSpeedRegistry.effectiveScoreOf(src) }
            .mapNotNull { it.second }

        addShelf(
            id = "curated_newest",
            title = "Mới cập nhật",
            source = SourceId.KKPHIM,
            catalogId = "phim-moi-cap-nhat",
            pools = newestCandidates
        )

        // 3. Phim bộ đang hot (CoBePhim Weekly + NguonC Series)
        val seriesCandidates = listOf(
            SourceId.COBEPHIM to coBe.firstOrNull { it.id == "cb_weekly" }?.movies,
            SourceId.K20 to k20.firstOrNull { it.id == "nc_series" }?.movies
        ).sortedByDescending { (src, _) -> MovieSpeedRegistry.effectiveScoreOf(src) }
            .mapNotNull { it.second }

        addShelf(
            id = "curated_series",
            title = "Phim bộ đáng xem",
            source = SourceId.K20,
            catalogId = "phim-bo",
            pools = seriesCandidates
        )

        // 4. Phim lẻ đặc sắc (ordered dynamically by Note 8 CDN speed score!)
        val movieCandidates = listOf(
            SourceId.KKPHIM to kk.firstOrNull { it.id == "kk_movies" }?.movies,
            SourceId.KHOPHIM to kho.firstOrNull { it.id == "kp_movies" }?.movies,
            SourceId.VSMOV to vs.firstOrNull { it.id == "vs_movies" }?.movies
        ).sortedByDescending { (src, _) -> MovieSpeedRegistry.effectiveScoreOf(src) }
            .mapNotNull { it.second }

        addShelf(
            id = "curated_movies",
            title = "Phim lẻ chọn lọc",
            source = SourceId.KKPHIM,
            catalogId = "phim-le",
            pools = movieCandidates
        )

        // 5. Chiếu rạp 4K Quốc tế (ShowBox 4K/1080p)
        addShelf(
            id = "curated_4k",
            title = "Chiếu rạp Quốc tế 4K",
            source = SourceId.SHOWBOX,
            catalogId = "movie|top",
            pools = showBox.map { it.movies }
        )

        // 6. Sport TV ALWAYS pushed strictly to the VERY BOTTOM shelf of Home (using pre-merged 5-BLV match cards)!
        if (sport.isNotEmpty()) {
            val preMerged = sport.firstOrNull { it.id == "sport_merged_all" }?.movies.orEmpty()
            val mergedSport = if (preMerged.isNotEmpty()) {
                preMerged.take(16)
            } else {
                interleaveMoviesDeduplicated(sport.map { it.movies }, maxTotal = 16)
            }
            if (mergedSport.isNotEmpty()) {
                result += HomeSection(
                    id = "curated_sport_bottom",
                    title = "Thể thao trực tiếp · Gộp 5 Đài BLV",
                    source = SourceId.SPORT_TV,
                    catalogId = "all|merged",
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
        return "${s.enabledSources.joinToString(",")}|adult=${s.hideAdultContent}|${s.k20ManifestUrl}|${s.showBoxManifestUrl}|${s.khoPhimApiBaseUrl}|${s.khoPhimApiKey}|${s.khoPhimWebBaseUrl}|${s.sportTvUrl}|${s.highFlySportUrl}|${s.xoiLacUrl}|${s.gaVangUrl}|${s.xoiCheUrl}|${s.colaTvUrl}|${s.colaTvApiUrl}|${s.sutBongUrl}|${s.sutBongApiUrl}|${s.sportXzUrl}|${s.kkPhimBaseUrl}|${s.vsMovBaseUrl}|${s.coBeApiBaseUrl}|${s.coBeWebBaseUrl}"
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
        private const val MAX_CONCURRENT_HOME_FETCHES = 3
        private const val MAX_SEARCH_PER_SOURCE = 18
        private const val MAX_CATALOG_CACHE = 20
        private const val MAX_DETAIL_CACHE = 20
    }
}
