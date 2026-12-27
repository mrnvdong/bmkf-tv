package com.bmkf.tv.data.network

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import com.bmkf.tv.data.model.EpisodeServer
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.source.ShowBoxProvider
import java.util.Locale

@Immutable
data class MovieSourceSpeedMetric(
    val sourceId: SourceId,
    val ok: Boolean = true,
    val apiLatencyMs: Long = 0L,
    val streamTtfbMs: Long = 0L,
    val throughputMbps: Double = 0.0,
    val speedScore: Int = 70,
    val tier: String = "good",
    val isMeasured: Boolean = false,
    val updatedAtMs: Long = 0L
)

@Immutable
data class SportProviderSpeedMetric(
    val key: String,
    val ok: Boolean = true,
    val streamTtfbMs: Long = 0L,
    val throughputMbps: Double = 0.0,
    val speedScore: Int = 82,
    val isMeasured: Boolean = false
)

@Immutable
data class TvCdnSpeedMetric(
    val cdnId: String,
    val ok: Boolean = true,
    val streamTtfbMs: Long = 0L,
    val throughputMbps: Double = 0.0,
    val speedScore: Int = 86,
    val isMeasured: Boolean = false
)

@Immutable
data class MovieSpeedSnapshot(
    val measuredBy: String = "default",
    val wanMode: String = "",
    val updatedAtMs: Long = 0L,
    val metrics: Map<SourceId, MovieSourceSpeedMetric> = emptyMap(),
    val sportMetrics: Map<String, SportProviderSpeedMetric> = emptyMap(),
    val tvCdnMetrics: Map<String, TvCdnSpeedMetric> = emptyMap(),
    val resolvedVmttvUrl: String? = null
)

/**
 * Live Movie CDN Speed Registry synchronized with Note 8 Homeserver's 24/7 residential
 * 384 KB middle-segment video benchmark (`https://car.nguyendong.cv/api/sources` -> `movieSpeed`)
 * plus real-time on-device ExoPlayer / StreamSpeedTester feedback on VINATV 4K.
 */
object MovieSpeedRegistry {

    private val DEFAULT_SCORES: Map<SourceId, Int> = mapOf(
        SourceId.KKPHIM to 92,
        SourceId.COBEPHIM to 88,
        SourceId.SHOWBOX to 86,
        SourceId.KHOPHIM to 82,
        SourceId.VSMOV to 60,
        SourceId.K20 to 54,
        SourceId.SPORT_TV to 88
    )

    private val DEFAULT_SPORT_SCORES: Map<String, Int> = mapOf(
        "gv" to 90,
        "sx" to 89,
        "sb" to 88,
        "cl" to 86,
        "xc" to 84,
        "xl" to 80,
        "fast" to 92
    )

    private val lock = Any()
    private val runtimePenalties = HashMap<SourceId, Int>()
    private val _snapshot = MutableStateFlow(buildDefaultSnapshot())
    val snapshot: StateFlow<MovieSpeedSnapshot> = _snapshot.asStateFlow()

    private fun buildDefaultSnapshot(): MovieSpeedSnapshot {
        val map = LinkedHashMap<SourceId, MovieSourceSpeedMetric>()
        DEFAULT_SCORES.forEach { (src, score) ->
            map[src] = MovieSourceSpeedMetric(
                sourceId = src,
                ok = true,
                speedScore = score,
                tier = if (score >= 80) "fast" else "good",
                isMeasured = false
            )
        }
        return MovieSpeedSnapshot(measuredBy = "default", metrics = map)
    }

    fun resetForTests() {
        synchronized(lock) {
            runtimePenalties.clear()
            _snapshot.value = buildDefaultSnapshot()
        }
    }

    /**
     * Parses `movieSpeed`, `sportSpeed`, and `tvSpeed` objects from `/api/sources` JSON without failing if absent.
     */
    fun updateFromSourcesRootJson(root: JsonObject): Boolean {
        val movieSpeed = root["movieSpeed"] as? JsonObject
        val sportSpeed = root["sportSpeed"] as? JsonObject
        val tvSpeed = root["tvSpeed"] as? JsonObject
        if (movieSpeed == null && sportSpeed == null && tvSpeed == null) return false

        val keyToSource = mapOf(
            "kkphim" to SourceId.KKPHIM,
            "cobephim" to SourceId.COBEPHIM,
            "showbox" to SourceId.SHOWBOX,
            "vsmov" to SourceId.VSMOV,
            "nguonc" to SourceId.K20,
            "khophim" to SourceId.KHOPHIM
        )
        val jsonToSportShort = mapOf(
            "gavang" to "gv",
            "sportxz" to "sx",
            "sutbong" to "sb",
            "xoiche" to "xc",
            "cola" to "cl",
            "xoilac" to "xl",
            "fast" to "fast"
        )

        synchronized(lock) {
            val prevSnap = _snapshot.value
            val nextMap = LinkedHashMap(prevSnap.metrics)
            val nextSportMap = LinkedHashMap(prevSnap.sportMetrics)
            val nextTvMap = LinkedHashMap(prevSnap.tvCdnMetrics)
            var nextResolvedVmttv = prevSnap.resolvedVmttvUrl
            var nextMeasuredBy = prevSnap.measuredBy
            var nextWanMode = prevSnap.wanMode
            var nextUpdatedAt = prevSnap.updatedAtMs
            var parsedAny = false

            val metricsObj = movieSpeed?.get("metrics") as? JsonObject
            if (movieSpeed != null && metricsObj != null) {
                val measuredBy = movieSpeed["measuredBy"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "default" }
                val wanMode = movieSpeed["wanMode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val updatedAt = movieSpeed["updatedAt"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                val isRealMeasurement = measuredBy != "default"
                keyToSource.forEach { (jsonKey, srcId) ->
                    val obj = metricsObj[jsonKey] as? JsonObject ?: return@forEach
                    val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: true
                    val apiLatency = obj["apiLatencyMs"]?.jsonPrimitive?.longOrNull ?: 0L
                    val ttfb = obj["streamTtfbMs"]?.jsonPrimitive?.longOrNull ?: 0L
                    val mbps = obj["throughputMbps"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val rawScore = obj["speedScore"]?.jsonPrimitive?.intOrNull
                        ?: DEFAULT_SCORES[srcId]
                        ?: 70
                    val score = if (ok) rawScore.coerceIn(5, 100) else rawScore.coerceIn(0, 25)
                    val tier = obj["tier"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank {
                        when {
                            !ok -> "down"
                            score >= 80 -> "fast"
                            score >= 55 -> "good"
                            else -> "slow"
                        }
                    }
                    nextMap[srcId] = MovieSourceSpeedMetric(
                        sourceId = srcId,
                        ok = ok,
                        apiLatencyMs = apiLatency.coerceAtLeast(0L),
                        streamTtfbMs = ttfb.coerceAtLeast(0L),
                        throughputMbps = mbps.coerceAtLeast(0.0),
                        speedScore = score,
                        tier = tier,
                        isMeasured = isRealMeasurement && (mbps > 0.0 || !ok),
                        updatedAtMs = updatedAt
                    )
                    parsedAny = true
                }
                if (isRealMeasurement) nextMeasuredBy = measuredBy
                if (wanMode.isNotBlank()) nextWanMode = wanMode
                nextUpdatedAt = maxOf(nextUpdatedAt, updatedAt)
            }

            val sportMetricsObj = sportSpeed?.get("metrics") as? JsonObject
            if (sportSpeed != null && sportMetricsObj != null) {
                val measuredBy = sportSpeed["measuredBy"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "default" }
                val isReal = measuredBy != "default"
                val updatedAt = sportSpeed["updatedAt"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                jsonToSportShort.forEach { (jsonKey, shortKey) ->
                    val obj = sportMetricsObj[jsonKey] as? JsonObject ?: return@forEach
                    val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: true
                    val ttfb = obj["streamTtfbMs"]?.jsonPrimitive?.longOrNull ?: 0L
                    val mbps = obj["throughputMbps"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val rawScore = obj["speedScore"]?.jsonPrimitive?.intOrNull
                        ?: DEFAULT_SPORT_SCORES[shortKey]
                        ?: 80
                    val score = if (ok) rawScore.coerceIn(1, 100) else 0
                    nextSportMap[shortKey] = SportProviderSpeedMetric(
                        key = shortKey,
                        ok = ok,
                        streamTtfbMs = ttfb.coerceAtLeast(0L),
                        throughputMbps = mbps.coerceAtLeast(0.0),
                        speedScore = score,
                        isMeasured = isReal
                    )
                    parsedAny = true
                }
                // Reflect best live BLV sport speed on SourceId.SPORT_TV for Settings diagnostics
                val bestLiveSport = nextSportMap.values
                    .filter { it.key != "fast" && it.ok }
                    .maxByOrNull { it.speedScore }
                if (bestLiveSport != null && isReal) {
                    nextMap[SourceId.SPORT_TV] = MovieSourceSpeedMetric(
                        sourceId = SourceId.SPORT_TV,
                        ok = true,
                        streamTtfbMs = bestLiveSport.streamTtfbMs,
                        throughputMbps = bestLiveSport.throughputMbps,
                        speedScore = bestLiveSport.speedScore,
                        tier = if (bestLiveSport.speedScore >= 78) "fast" else "good",
                        isMeasured = bestLiveSport.throughputMbps >= 0.2,
                        updatedAtMs = updatedAt
                    )
                }
                if (isReal) nextMeasuredBy = measuredBy
                nextUpdatedAt = maxOf(nextUpdatedAt, updatedAt)
            }

            if (tvSpeed != null) {
                val measuredBy = tvSpeed["measuredBy"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "default" }
                val isReal = measuredBy != "default"
                val updatedAt = tvSpeed["updatedAt"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
                val resolvedUrl = tvSpeed["resolvedVmttvUrl"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                if (resolvedUrl != null) {
                    nextResolvedVmttv = resolvedUrl
                    parsedAny = true
                }
                val cdnObj = tvSpeed["cdnMetrics"] as? JsonObject
                cdnObj?.entries?.forEach { (cdnId, el) ->
                    val obj = el as? JsonObject ?: return@forEach
                    val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: true
                    val ttfb = obj["streamTtfbMs"]?.jsonPrimitive?.longOrNull ?: 0L
                    val mbps = obj["throughputMbps"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val rawScore = obj["speedScore"]?.jsonPrimitive?.intOrNull ?: 80
                    nextTvMap[cdnId] = TvCdnSpeedMetric(
                        cdnId = cdnId,
                        ok = ok,
                        streamTtfbMs = ttfb.coerceAtLeast(0L),
                        throughputMbps = mbps.coerceAtLeast(0.0),
                        speedScore = if (ok) rawScore.coerceIn(1, 100) else 0,
                        isMeasured = isReal
                    )
                    parsedAny = true
                }
                if (isReal) nextMeasuredBy = measuredBy
                nextUpdatedAt = maxOf(nextUpdatedAt, updatedAt)
            }

            if (!parsedAny) return false
            // Fresh telemetry from Note 8 decays old transient runtime penalties
            runtimePenalties.clear()
            _snapshot.value = MovieSpeedSnapshot(
                measuredBy = nextMeasuredBy,
                wanMode = nextWanMode,
                updatedAtMs = nextUpdatedAt,
                metrics = nextMap,
                sportMetrics = nextSportMap,
                tvCdnMetrics = nextTvMap,
                resolvedVmttvUrl = nextResolvedVmttv
            )
            return true
        }
    }

    /**
     * Records an on-device TV throughput measurement (from StreamSpeedTester) so local TV conditions
     * immediately refine Note 8's score.
     */
    fun recordOnDeviceProbe(
        sourceId: SourceId,
        reachable: Boolean,
        throughputMbps: Double,
        latencyMs: Long
    ) {
        if (sourceId == SourceId.SPORT_TV) return
        synchronized(lock) {
            val prev = _snapshot.value.metrics[sourceId]
            val computedScore = if (!reachable) {
                12
            } else {
                val mbpsPoints = (throughputMbps * 9.5).toInt().coerceIn(10, 82)
                val ttfbBonus = when {
                    latencyMs in 1..260 -> 16
                    latencyMs in 261..500 -> 10
                    latencyMs in 501..900 -> 4
                    else -> 0
                }
                (mbpsPoints + ttfbBonus).coerceIn(15, 99)
            }
            val blended = if (prev != null && prev.isMeasured) {
                ((prev.speedScore * 0.4) + (computedScore * 0.6)).toInt().coerceIn(5, 99)
            } else {
                computedScore
            }
            val nextMap = LinkedHashMap(_snapshot.value.metrics)
            nextMap[sourceId] = MovieSourceSpeedMetric(
                sourceId = sourceId,
                ok = reachable,
                apiLatencyMs = prev?.apiLatencyMs ?: latencyMs,
                streamTtfbMs = latencyMs.coerceAtLeast(0L),
                throughputMbps = if (reachable) throughputMbps else 0.0,
                speedScore = blended,
                tier = when {
                    !reachable -> "down"
                    blended >= 80 -> "fast"
                    blended >= 55 -> "good"
                    else -> "slow"
                },
                isMeasured = true,
                updatedAtMs = System.currentTimeMillis()
            )
            if (reachable && throughputMbps >= 4.0) {
                runtimePenalties.remove(sourceId)
            }
            _snapshot.value = _snapshot.value.copy(metrics = nextMap)
        }
    }

    /**
     * Penalizes a source in the current TV session when ExoPlayer hits a buffering stall or dead stream.
     */
    fun recordPlaybackStallOrError(sourceId: SourceId) {
        if (sourceId == SourceId.SPORT_TV) return
        synchronized(lock) {
            val cur = runtimePenalties[sourceId] ?: 0
            runtimePenalties[sourceId] = (cur + 18).coerceAtMost(45)
        }
    }

    fun effectiveScoreOf(sourceId: SourceId): Int {
        synchronized(lock) {
            val base = _snapshot.value.metrics[sourceId]?.speedScore
                ?: DEFAULT_SCORES[sourceId]
                ?: 50
            val penalty = runtimePenalties[sourceId] ?: 0
            return (base - penalty).coerceIn(0, 100)
        }
    }

    fun metricOf(sourceId: SourceId): MovieSourceSpeedMetric? =
        _snapshot.value.metrics[sourceId]

    /**
     * Returns factual measured Mbps badge (e.g. "8.3 Mbps") ONLY when measured by Note 8 or TV.
     * Returns null when unmeasured so fake/estimated stats are never shown in UI.
     */
    fun measuredMbpsLabel(sourceId: SourceId): String? {
        val m = _snapshot.value.metrics[sourceId] ?: return null
        if (!m.isMeasured || !m.ok || m.throughputMbps < 0.2) return null
        return String.format(Locale.US, "%.1f Mbps", m.throughputMbps)
    }

    fun sortMovieSources(sources: Collection<SourceId>): List<SourceId> {
        val movies = sources.filter { it != SourceId.SPORT_TV }
            .sortedByDescending { effectiveScoreOf(it) }
        val sports = sources.filter { it == SourceId.SPORT_TV }
        return movies + sports
    }

    fun sportScoreOf(shortKey: String): Int {
        val m = _snapshot.value.sportMetrics[shortKey]
        if (m != null && m.isMeasured) {
            return if (m.ok) m.speedScore else 0
        }
        return DEFAULT_SPORT_SCORES[shortKey] ?: 75
    }

    fun sortSportShortKeys(keys: List<String>): List<String> =
        keys.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<String>> { (_, k) ->
                    val m = _snapshot.value.sportMetrics[k]
                    val okTier = if (m == null || !m.isMeasured || m.ok) 1_000 else 0
                    okTier + sportScoreOf(k)
                }.thenBy { it.index }
            )
            .map { it.value }

    fun identifyTvCdnId(url: String): String? {
        val u = url.lowercase()
        return when {
            u.contains("vtvdigital.vn") -> "vtvdigital"
            u.contains("dethich.pw") -> "dethich"
            u.contains("freem3u.xyz") -> "freem3u"
            u.contains("vnns.net") || u.contains("sctvonline.vn") || u.contains("vtvcab.vn") || u.contains("thvli.vn") -> "vnns"
            u.contains("vietanhtv.top") || u.contains("vieon.vn") -> "vietanhtv"
            u.contains("hanoiiptv.short.gy") -> "hanoiiptv"
            u.contains("125hvt.ddns.net") -> "hvt125"
            u.contains("amagi.tv") || u.contains("redbull.tv") || u.contains("dazn") || u.contains("wurl.tv") -> "fast"
            u.contains("vmttv.dpdns.org") -> "vmttv"
            else -> null
        }
    }

    fun dynamicTvMirrorRank(url: String, basePriority: Int, hasClearKey: Boolean = false): Int {
        val cdnId = identifyTvCdnId(url) ?: return basePriority
        val m = _snapshot.value.tvCdnMetrics[cdnId] ?: return basePriority
        if (!m.isMeasured) return basePriority
        if (hasClearKey) {
            return if (m.ok) basePriority else maxOf(basePriority, 92)
        }
        if (cdnId == "vmttv") {
            return if (m.ok) basePriority else 94
        }
        if (!m.ok) {
            return maxOf(basePriority, 74)
        }
        val dynamicRank = 8 + ((100 - m.speedScore) * 0.36).toInt() + (basePriority * 0.15).toInt()
        return dynamicRank.coerceIn(8, 52)
    }

    fun latestResolvedVmttvUrl(): String? = _snapshot.value.resolvedVmttvUrl

    fun inferSourceFromServer(server: EpisodeServer, fallbackSource: SourceId): SourceId {
        val name = server.serverName
        val first = server.episodes.firstOrNull()
        return when {
            first != null && ShowBoxProvider.isAddonTierSlug(first.slug) -> SourceId.SHOWBOX
            name.contains("ShowBox", ignoreCase = true) ||
                name.contains("Quốc tế 4K", ignoreCase = true) ||
                name.contains("Quốc tế 1080", ignoreCase = true) ||
                name.contains("NoTorrent", ignoreCase = true) ||
                name.contains("MovieBox", ignoreCase = true) ||
                name.contains("4KHDHub", ignoreCase = true) -> SourceId.SHOWBOX
            (first != null && (first.coBeEpisodeId > 0L || first.k20VideoId.startsWith("cobephim:"))) ||
                name.contains("CoBePhim", ignoreCase = true) -> SourceId.COBEPHIM
            name.contains("KKPhim", ignoreCase = true) ||
                first?.streamUrl?.contains("phimapi", ignoreCase = true) == true ||
                first?.streamUrl?.contains("kkphim", ignoreCase = true) == true ||
                first?.streamUrl?.contains("kvp", ignoreCase = true) == true -> SourceId.KKPHIM
            name.contains("VSMOV", ignoreCase = true) ||
                first?.embedUrl?.contains("streamvsmov", ignoreCase = true) == true ||
                first?.streamUrl?.contains("streamvsmov", ignoreCase = true) == true -> SourceId.VSMOV
            name.contains("KhoPhim", ignoreCase = true) ||
                first?.streamUrl?.contains("streamhub", ignoreCase = true) == true -> SourceId.KHOPHIM
            name.contains("NguonC", ignoreCase = true) ||
                first?.embedUrl?.contains("streamc.xyz", ignoreCase = true) == true -> SourceId.K20
            else -> fallbackSource
        }
    }

    fun isDirectPlayableServer(server: EpisodeServer, fallbackSource: SourceId): Boolean {
        val first = server.episodes.firstOrNull() ?: return false
        if (first.streamUrl.isNotBlank()) return true
        if (ShowBoxProvider.isAddonTierSlug(first.slug)) return true
        if (first.coBeEpisodeId > 0L || first.k20VideoId.startsWith("cobephim:")) return true
        if (first.embedUrl.contains("streamvsmov.com", ignoreCase = true)) return true
        val src = inferSourceFromServer(server, fallbackSource)
        if (src == SourceId.SHOWBOX) return true
        if (src == SourceId.KHOPHIM && fallbackSource == SourceId.KHOPHIM) return true
        return false
    }

    /**
     * Ranks all candidate servers of a movie so Server #0 ("Phát ngay") is ALWAYS the fastest
     * Direct Native ExoPlayer stream measured by Note 8 Homeserver, pushing slow Backblaze CDNs
     * and WebView-only embeds to backup slots at the end.
     */
    fun sortEpisodeServers(
        servers: List<EpisodeServer>,
        primarySource: SourceId
    ): List<EpisodeServer> {
        if (servers.size <= 1) return servers
        return servers.withIndex().sortedWith(
            compareByDescending<IndexedValue<EpisodeServer>> { (_, srv) ->
                val src = inferSourceFromServer(srv, primarySource)
                val directTier = if (isDirectPlayableServer(srv, primarySource)) 1_000 else 0
                val speed = effectiveScoreOf(src)
                val langAffinity = when {
                    primarySource == SourceId.SHOWBOX && src == SourceId.SHOWBOX -> 10
                    primarySource != SourceId.SHOWBOX && src != SourceId.SHOWBOX && speed >= 75 -> 8
                    else -> 0
                }
                directTier + speed + langAffinity
            }.thenBy { it.index }
        ).map { it.value }
    }
}
