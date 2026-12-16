package com.bmkf.tv.data.sync

import android.os.Build
import com.bmkf.tv.data.model.MediaType
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.WatchHistoryEntry
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.storage.LocalStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

data class WatchSyncSummary(
    val code: String,
    val historyCount: Int,
    val movieFavoritesCount: Int,
    val tvFavoritesCount: Int,
    val lastDevice: String? = null,
    val updatedAt: String? = null
)

/**
 * 6-Digit Family Cloud Watch-Sync Engine (`BMK TV Home <-> BMKF TV <-> CarHub VF5`).
 * Synchronizes "Tiếp tục xem" (exact timestamp/episode), "Phim đã lưu", and "Kênh yêu thích"
 * via `https://car.nguyendong.cv/api/watch-sync` (`sync:{CODE}` in Cloudflare KV).
 */
object CloudWatchSyncManager {

    private const val PRIMARY_ENDPOINT = "https://car.nguyendong.cv/api/watch-sync"
    private const val FALLBACK_ENDPOINT = "https://carhub-vf5.pages.dev/api/watch-sync"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _lastStatusText = MutableStateFlow<String?>(null)
    val lastStatusText: StateFlow<String?> = _lastStatusText.asStateFlow()

    private var debounceJob: Job? = null
    private val pendingRemovedKeys = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var pendingReplaceMovieFavs: Boolean = false
    @Volatile
    private var pendingReplaceTvFavs: Boolean = false

    fun generateSixDigitCode(): String {
        val n = 100_000 + SecureRandom().nextInt(900_000)
        return n.toString()
    }

    fun normalizeCode(raw: String): String {
        return raw.uppercase()
            .replace(Regex("^(?:VF5|BMKF|BMK)[-_\\s]?"), "")
            .replace(Regex("[^A-Z0-9]"), "")
            .take(8)
    }

    fun sourceIdToCloudKey(sourceId: SourceId): String = when (sourceId) {
        SourceId.KKPHIM -> "kkphim"
        SourceId.VSMOV -> "vsmov"
        SourceId.COBEPHIM -> "cobephim"
        SourceId.K20 -> "nguonc"
        SourceId.SHOWBOX -> "showbox"
        SourceId.KHOPHIM -> "khophim"
        SourceId.SPORT_TV -> "sport_tv"
    }

    fun cloudKeyToSourceId(raw: String): SourceId = when (raw.trim().lowercase()) {
        "vsmov" -> SourceId.VSMOV
        "cobephim" -> SourceId.COBEPHIM
        "nguonc", "k20" -> SourceId.K20
        "showbox" -> SourceId.SHOWBOX
        "khophim" -> SourceId.KHOPHIM
        "sport_tv" -> SourceId.SPORT_TV
        else -> SourceId.KKPHIM
    }

    fun attachAutoSync(storage: LocalStorage, appLabel: String) {
        storage.onLocalWatchDataMutated = { kind, removedKeys ->
            val code = normalizeCode(storage.settings.value.watchSyncCode)
            if (code.length >= 4) {
                when (kind) {
                    LocalStorage.WatchMutationKind.HISTORY_REMOVE -> {
                        removedKeys.forEach { key ->
                            val parts = key.split(":", limit = 2)
                            if (parts.size == 2) {
                                val src = runCatching { SourceId.valueOf(parts[0]) }.getOrNull()
                                val cloudSrc = if (src != null) sourceIdToCloudKey(src) else parts[0].lowercase()
                                pendingRemovedKeys.add("$cloudSrc:${parts[1]}")
                            }
                        }
                    }
                    LocalStorage.WatchMutationKind.MOVIE_FAVORITES_REPLACE -> {
                        pendingReplaceMovieFavs = true
                    }
                    LocalStorage.WatchMutationKind.TV_FAVORITES_REPLACE -> {
                        pendingReplaceTvFavs = true
                    }
                    LocalStorage.WatchMutationKind.HISTORY_UPSERT -> Unit
                }
                scheduleDebouncedSync(storage, appLabel)
            }
        }
    }

    private fun scheduleDebouncedSync(storage: LocalStorage, appLabel: String) {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(3_800L)
            val removed = pendingRemovedKeys.toList()
            val repMovies = pendingReplaceMovieFavs
            val repTv = pendingReplaceTvFavs
            pendingRemovedKeys.clear()
            pendingReplaceMovieFavs = false
            pendingReplaceTvFavs = false
            syncNow(
                storage = storage,
                appLabel = appLabel,
                replaceMovieFavorites = repMovies,
                replaceTvFavorites = repTv,
                removedHistoryKeys = removed
            )
        }
    }

    suspend fun syncNow(
        storage: LocalStorage,
        appLabel: String,
        codeOverride: String? = null,
        replaceMovieFavorites: Boolean = false,
        replaceTvFavorites: Boolean = false,
        removedHistoryKeys: List<String> = emptyList()
    ): Result<WatchSyncSummary> = withContext(Dispatchers.IO) {
        val code = normalizeCode(codeOverride ?: storage.settings.value.watchSyncCode)
        if (code.length < 4) {
            return@withContext Result.failure(IllegalArgumentException("Mã đồng bộ cần từ 4–8 ký tự."))
        }

        _isSyncing.value = true
        try {
            val deviceLabel = "$appLabel (${Build.MODEL.take(24)})"
            val payloadJson = buildSyncPayloadJson(
                code = code,
                deviceName = deviceLabel,
                history = storage.history.value,
                movieFavorites = storage.favorites.value,
                tvFavorites = storage.favoriteChannelIds.value,
                replaceMovieFavorites = replaceMovieFavorites,
                replaceTvFavorites = replaceTvFavorites,
                removedHistoryKeys = removedHistoryKeys
            )

            val rawResponse = postWithFallback(payloadJson)
            val root = HttpClient.json.parseToJsonElement(rawResponse).jsonObject
            val ok = root["ok"]?.jsonPrimitive?.contentOrNull == "true" ||
                root["success"]?.jsonPrimitive?.contentOrNull == "true"
            if (!ok) {
                val err = root["error"]?.jsonPrimitive?.contentOrNull ?: "Máy chủ từ chối mã đồng bộ."
                _lastStatusText.value = err
                return@withContext Result.failure(IllegalStateException(err))
            }

            val mergedHistory = parseCloudHistory(root["movieHistory"] as? JsonArray)
            val mergedFavs = parseCloudMovies(root["movieFavorites"] as? JsonArray)
            val mergedTv = (root["tvFavorites"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                .orEmpty()

            if (codeOverride != null && normalizeCode(storage.settings.value.watchSyncCode) != code) {
                storage.updateSettings { it.copy(watchSyncCode = code) }
            }
            storage.applyCloudWatchSync(
                mergedHistory = mergedHistory,
                mergedMovieFavorites = mergedFavs,
                mergedTvFavorites = mergedTv,
                syncedAtMs = System.currentTimeMillis()
            )

            val summary = WatchSyncSummary(
                code = code,
                historyCount = mergedHistory.size,
                movieFavoritesCount = mergedFavs.size,
                tvFavoritesCount = mergedTv.size,
                lastDevice = root["lastDevice"]?.jsonPrimitive?.contentOrNull,
                updatedAt = root["updatedAt"]?.jsonPrimitive?.contentOrNull
            )
            _lastStatusText.value =
                "Đã đồng bộ mã $code (${summary.historyCount} phim xem dở · ${summary.movieFavoritesCount} phim lưu · ${summary.tvFavoritesCount} kênh)"
            Result.success(summary)
        } catch (t: Throwable) {
            _lastStatusText.value = "Lỗi kết nối đám mây: ${t.message ?: "kiểm tra mạng"}"
            Result.failure(t)
        } finally {
            _isSyncing.value = false
        }
    }

    internal fun buildSyncPayloadJson(
        code: String,
        deviceName: String,
        history: List<WatchHistoryEntry>,
        movieFavorites: List<MovieItem>,
        tvFavorites: List<String>,
        replaceMovieFavorites: Boolean = false,
        replaceTvFavorites: Boolean = false,
        removedHistoryKeys: List<String> = emptyList()
    ): String {
        val obj = buildJsonObject {
            put("code", JsonPrimitive(code))
            put("deviceName", JsonPrimitive(deviceName))
            put("replaceMovieFavorites", JsonPrimitive(replaceMovieFavorites))
            put("replaceTvFavorites", JsonPrimitive(replaceTvFavorites))
            if (removedHistoryKeys.isNotEmpty()) {
                put("removedHistoryKeys", buildJsonArray {
                    removedHistoryKeys.forEach { add(JsonPrimitive(it)) }
                })
            }
            put("movieHistory", buildJsonArray {
                history.take(40).forEach { h ->
                    add(buildJsonObject {
                        put("source", JsonPrimitive(sourceIdToCloudKey(h.movie.source)))
                        put("slug", JsonPrimitive(h.movie.id))
                        put("name", JsonPrimitive(h.movie.title))
                        put("originName", JsonPrimitive(h.movie.originTitle))
                        put("posterUrl", JsonPrimitive(h.movie.posterUrl))
                        put("thumbUrl", JsonPrimitive(h.movie.backdropUrl))
                        put("year", JsonPrimitive(h.movie.year.take(4).toIntOrNull() ?: 0))
                        put("quality", JsonPrimitive(h.movie.quality))
                        put("lang", JsonPrimitive(h.movie.lang))
                        put("serverName", JsonPrimitive(h.serverName))
                        put("episodeSlug", JsonPrimitive(h.episodeId))
                        put("episodeName", JsonPrimitive(h.episodeName))
                        put("positionMs", JsonPrimitive(h.positionMs))
                        put("durationMs", JsonPrimitive(h.durationMs))
                        put("updatedAt", JsonPrimitive(h.updatedAt))
                    })
                }
            })
            put("movieFavorites", buildJsonArray {
                movieFavorites.take(80).forEach { m ->
                    add(buildJsonObject {
                        put("id", JsonPrimitive(m.id))
                        put("slug", JsonPrimitive(m.id))
                        put("source", JsonPrimitive(sourceIdToCloudKey(m.source)))
                        put("name", JsonPrimitive(m.title))
                        put("originName", JsonPrimitive(m.originTitle))
                        put("type", JsonPrimitive(
                            when (m.mediaType) {
                                MediaType.SERIES -> "series"
                                MediaType.TV -> "tv"
                                MediaType.MOVIE -> "single"
                            }
                        ))
                        put("posterUrl", JsonPrimitive(m.posterUrl))
                        put("thumbUrl", JsonPrimitive(m.backdropUrl))
                        put("year", JsonPrimitive(m.year.take(4).toIntOrNull() ?: 0))
                        put("quality", JsonPrimitive(m.quality))
                        put("lang", JsonPrimitive(m.lang))
                        put("episodeCurrent", JsonPrimitive(m.episodeCurrent))
                    })
                }
            })
            put("tvFavorites", buildJsonArray {
                tvFavorites.distinct().take(120).forEach { chId ->
                    add(JsonPrimitive(chId))
                }
            })
        }
        return obj.toString()
    }

    internal fun parseCloudHistory(arr: JsonArray?): List<WatchHistoryEntry> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val slug = obj["slug"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (slug.isEmpty()) return@mapNotNull null
            val source = cloudKeyToSourceId(obj["source"]?.jsonPrimitive?.contentOrNull.orEmpty())
            val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { slug }
            val originName = obj["originName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val poster = obj["posterUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val thumb = obj["thumbUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val yearInt = obj["year"]?.jsonPrimitive?.intOrNull ?: 0
            val quality = obj["quality"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val lang = obj["lang"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val epId = obj["episodeSlug"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "full" }
            val epName = obj["episodeName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "Full" }
            val srvName = obj["serverName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { source.displayName }
            val currentSec = obj["currentTime"]?.jsonPrimitive?.longOrNull ?: 0L
            val durSec = obj["duration"]?.jsonPrimitive?.longOrNull ?: 0L
            val updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
            val looksSeries = !epName.equals("Full", true) && !epId.equals("full", true)

            WatchHistoryEntry(
                movie = MovieItem(
                    source = source,
                    id = slug,
                    title = title,
                    originTitle = originName,
                    posterUrl = poster,
                    backdropUrl = thumb.ifBlank { poster },
                    year = if (yearInt > 1900) yearInt.toString() else "",
                    quality = quality,
                    lang = lang,
                    mediaType = if (looksSeries) MediaType.SERIES else MediaType.MOVIE
                ),
                episodeId = epId,
                episodeName = epName,
                serverName = srvName,
                positionMs = (currentSec * 1000L).coerceAtLeast(0L),
                durationMs = (durSec * 1000L).coerceAtLeast(0L),
                updatedAt = updatedAt
            )
        }
    }

    internal fun parseCloudMovies(arr: JsonArray?): List<MovieItem> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val slug = obj["slug"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf(String::isNotEmpty)
                ?: obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (slug.isEmpty()) return@mapNotNull null
            val source = cloudKeyToSourceId(obj["source"]?.jsonPrimitive?.contentOrNull.orEmpty())
            val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { slug }
            val typeStr = obj["type"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
            val yearInt = obj["year"]?.jsonPrimitive?.intOrNull ?: 0
            val poster = obj["posterUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val thumb = obj["thumbUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            MovieItem(
                source = source,
                id = slug,
                title = title,
                originTitle = obj["originName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                posterUrl = poster,
                backdropUrl = thumb.ifBlank { poster },
                year = if (yearInt > 1900) yearInt.toString() else "",
                quality = obj["quality"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                lang = obj["lang"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                episodeCurrent = obj["episodeCurrent"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                mediaType = when (typeStr) {
                    "series" -> MediaType.SERIES
                    "tv" -> MediaType.TV
                    else -> MediaType.MOVIE
                }
            )
        }
    }

    private fun postWithFallback(jsonBody: String): String {
        val primaryErr = runCatching { executePost(PRIMARY_ENDPOINT, jsonBody) }
        if (primaryErr.isSuccess) return primaryErr.getOrThrow()
        return executePost(FALLBACK_ENDPOINT, jsonBody)
    }

    private fun executePost(url: String, jsonBody: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", HttpClient.DEFAULT_USER_AGENT)
            .header("Accept", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA))
            .build()
        HttpClient.okHttp.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful && text.isBlank()) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            return text
        }
    }
}
