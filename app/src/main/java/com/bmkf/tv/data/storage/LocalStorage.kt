package com.bmkf.tv.data.storage

import android.content.Context
import android.content.SharedPreferences
import com.bmkf.tv.data.model.AppSettings
import com.bmkf.tv.data.model.DEFAULT_COBE_WEB_URL
import com.bmkf.tv.data.model.DEFAULT_COLATV_API_URL
import com.bmkf.tv.data.model.DEFAULT_COLATV_URL
import com.bmkf.tv.data.model.DEFAULT_EPG_URL
import com.bmkf.tv.data.model.DEFAULT_GAVANG_URL
import com.bmkf.tv.data.model.DEFAULT_HIGHFLY_SPORT_URL
import com.bmkf.tv.data.model.DEFAULT_KHOPHIM_API_BASE
import com.bmkf.tv.data.model.DEFAULT_KHOPHIM_WEB_BASE
import com.bmkf.tv.data.model.DEFAULT_NGUONC_API_URL
import com.bmkf.tv.data.model.DEFAULT_SHOWBOX_MANIFEST_URL
import com.bmkf.tv.data.model.DEFAULT_SPORT_TV_URL
import com.bmkf.tv.data.model.DEFAULT_SPORTXZ_URL
import com.bmkf.tv.data.model.DEFAULT_SUTBONG_API_URL
import com.bmkf.tv.data.model.DEFAULT_SUTBONG_URL
import com.bmkf.tv.data.model.DEFAULT_VMTTV_URL
import com.bmkf.tv.data.model.DEFAULT_XOICHE_URL
import com.bmkf.tv.data.model.DEFAULT_XOILAC_URL
import com.bmkf.tv.data.model.MovieItem
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.SportReminderEntry
import com.bmkf.tv.data.model.WatchHistoryEntry
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.source.AdultContentFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.security.SecureRandom

@OptIn(ExperimentalCoroutinesApi::class)
class LocalStorage(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Strictly serialized FIFO background persistence so rapid progress saves never race or jank UI
    private val stateLock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _favorites = MutableStateFlow(loadFavorites())
    val favorites: StateFlow<List<MovieItem>> = _favorites.asStateFlow()

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<WatchHistoryEntry>> = _history.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _favoriteChannelIds = MutableStateFlow(loadFavoriteChannelIds())
    val favoriteChannelIds: StateFlow<List<String>> = _favoriteChannelIds.asStateFlow()

    private val _lastChannelId = MutableStateFlow(prefs.getString(KEY_LAST_CHANNEL_ID, null))
    val lastChannelId: StateFlow<String?> = _lastChannelId.asStateFlow()

    private val _recentChannelIds = MutableStateFlow(loadRecentChannelIds())
    val recentChannelIds: StateFlow<List<String>> = _recentChannelIds.asStateFlow()

    private val _recentSearches = MutableStateFlow(loadRecentSearches())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private val _sportReminders = MutableStateFlow(loadSportReminders())
    val sportReminders: StateFlow<List<SportReminderEntry>> = _sportReminders.asStateFlow()

    @Volatile
    var onLocalWatchDataMutated: ((WatchMutationKind, List<String>) -> Unit)? = null

    enum class WatchMutationKind {
        HISTORY_UPSERT,
        HISTORY_REMOVE,
        MOVIE_FAVORITES_REPLACE,
        TV_FAVORITES_REPLACE
    }

    fun isFavorite(movie: MovieItem): Boolean {
        return _favorites.value.any { it.uniqueKey == movie.uniqueKey }
    }

    fun toggleFavorite(movie: MovieItem): Boolean {
        val (added, snapshot) = synchronized(stateLock) {
            val current = _favorites.value.toMutableList()
            val idx = current.indexOfFirst { it.uniqueKey == movie.uniqueKey }
            val wasAdded = if (idx >= 0) {
                current.removeAt(idx)
                false
            } else {
                current.add(0, movie)
                true
            }
            val next = current.toList()
            _favorites.value = next
            wasAdded to next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_FAVORITES, HttpClient.json.encodeToString(snapshot)).apply()
        }
        onLocalWatchDataMutated?.invoke(WatchMutationKind.MOVIE_FAVORITES_REPLACE, emptyList())
        return added
    }

    fun isFavoriteChannel(channelId: String): Boolean = channelId in _favoriteChannelIds.value

    fun toggleFavoriteChannel(channelId: String): Boolean {
        val (added, snapshot) = synchronized(stateLock) {
            val current = _favoriteChannelIds.value.toMutableList()
            val wasAdded = if (channelId in current) {
                current.remove(channelId)
                false
            } else {
                current.add(0, channelId)
                true
            }
            val next = current.toList()
            _favoriteChannelIds.value = next
            wasAdded to next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_FAV_CHANNELS, HttpClient.json.encodeToString(snapshot)).apply()
        }
        onLocalWatchDataMutated?.invoke(WatchMutationKind.TV_FAVORITES_REPLACE, emptyList())
        return added
    }

    fun saveLastChannelId(channelId: String) {
        val clean = channelId.trim()
        if (clean.isEmpty()) return
        val updatedRecent = synchronized(stateLock) {
            _lastChannelId.value = clean
            val next = (listOf(clean) + _recentChannelIds.value.filterNot { it == clean })
                .take(MAX_RECENT_CHANNELS)
            _recentChannelIds.value = next
            next
        }
        ioScope.launch {
            prefs.edit()
                .putString(KEY_LAST_CHANNEL_ID, clean)
                .putString(KEY_RECENT_CHANNELS, HttpClient.json.encodeToString(updatedRecent))
                .apply()
        }
    }

    fun getOrCreateTvRemoteCredentials(): Pair<String, String> = synchronized(stateLock) {
        val existingRoom = prefs.getString(KEY_REMOTE_ROOM, null)?.trim().orEmpty()
        val existingToken = prefs.getString(KEY_REMOTE_TOKEN, null)?.trim().orEmpty()
        if (existingRoom.length >= 6 && existingToken.length >= 16) {
            return existingRoom to existingToken
        }
        val room = "bmkf-" + randomHex(4)
        val token = randomHex(12)
        prefs.edit()
            .putString(KEY_REMOTE_ROOM, room)
            .putString(KEY_REMOTE_TOKEN, token)
            .apply()
        room to token
    }

    fun rotateTvRemoteCredentials(): Pair<String, String> = synchronized(stateLock) {
        val room = "bmkf-" + randomHex(4)
        val token = randomHex(12)
        prefs.edit()
            .putString(KEY_REMOTE_ROOM, room)
            .putString(KEY_REMOTE_TOKEN, token)
            .apply()
        room to token
    }

    fun loadRawDailyMarketCache(): String? = synchronized(stateLock) {
        prefs.getString(KEY_DAILY_MARKET_CACHE, null)?.takeIf { it.isNotBlank() }
    }

    fun saveRawDailyMarketCache(rawJson: String) {
        ioScope.launch {
            prefs.edit().putString(KEY_DAILY_MARKET_CACHE, rawJson).apply()
        }
    }

    fun loadXsmbCacheJson(): String? = synchronized(stateLock) {
        prefs.getString(KEY_XSMB_CACHE, null)?.takeIf { it.isNotBlank() }
    }

    fun saveXsmbCacheJson(rawJson: String) {
        ioScope.launch {
            prefs.edit().putString(KEY_XSMB_CACHE, rawJson).apply()
        }
    }

    fun loadWeatherCacheJson(): String? = synchronized(stateLock) {
        prefs.getString(KEY_WEATHER_CACHE, null)?.takeIf { it.isNotBlank() }
    }

    fun saveWeatherCacheJson(rawJson: String) {
        ioScope.launch {
            prefs.edit().putString(KEY_WEATHER_CACHE, rawJson).apply()
        }
    }

    fun loadWeatherCityId(): String? = synchronized(stateLock) {
        prefs.getString(KEY_WEATHER_CITY_ID, null)?.takeIf { it.isNotBlank() }
    }

    fun saveWeatherCityId(cityId: String) {
        synchronized(stateLock) {
            prefs.edit().putString(KEY_WEATHER_CITY_ID, cityId).apply()
        }
    }

    fun loadTizenTubeSuggestCacheJson(): String? = synchronized(stateLock) {
        prefs.getString(KEY_TIZENTUBE_SUGGEST_CACHE, null)?.takeIf { it.isNotBlank() }
    }

    fun saveTizenTubeSuggestCacheJson(rawJson: String) {
        ioScope.launch {
            prefs.edit().putString(KEY_TIZENTUBE_SUGGEST_CACHE, rawJson).apply()
        }
    }

    fun saveWatchProgress(entry: WatchHistoryEntry) {
        val trimmed = synchronized(stateLock) {
            val current = _history.value.toMutableList()
            current.removeAll { it.movie.uniqueKey == entry.movie.uniqueKey }
            current.add(0, entry.copy(updatedAt = System.currentTimeMillis()))
            val next = current.take(MAX_HISTORY)
            _history.value = next
            next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_HISTORY, HttpClient.json.encodeToString(trimmed)).apply()
        }
        onLocalWatchDataMutated?.invoke(WatchMutationKind.HISTORY_UPSERT, emptyList())
    }

    fun getWatchProgress(movieKey: String): WatchHistoryEntry? {
        return _history.value.firstOrNull { it.movie.uniqueKey == movieKey }
    }

    fun removeFromHistory(movieKey: String) {
        val updated = synchronized(stateLock) {
            val next = _history.value.filterNot { it.movie.uniqueKey == movieKey }
            _history.value = next
            next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_HISTORY, HttpClient.json.encodeToString(updated)).apply()
        }
        onLocalWatchDataMutated?.invoke(WatchMutationKind.HISTORY_REMOVE, listOf(movieKey))
    }

    fun applyCloudWatchSync(
        mergedHistory: List<WatchHistoryEntry>,
        mergedMovieFavorites: List<MovieItem>,
        mergedTvFavorites: List<String>,
        syncedAtMs: Long = System.currentTimeMillis()
    ) {
        val (histSnap, favSnap, tvSnap, settingsSnap) = synchronized(stateLock) {
            val h = mergedHistory.take(MAX_HISTORY)
            val f = mergedMovieFavorites.take(80)
            val t = mergedTvFavorites.distinct().take(120)
            _history.value = h
            _favorites.value = f
            _favoriteChannelIds.value = t
            val s = _settings.value.copy(lastWatchSyncEpochMs = syncedAtMs)
            _settings.value = s
            Quad(h, f, t, s)
        }
        ioScope.launch {
            prefs.edit()
                .putString(KEY_HISTORY, HttpClient.json.encodeToString(histSnap))
                .putString(KEY_FAVORITES, HttpClient.json.encodeToString(favSnap))
                .putString(KEY_FAV_CHANNELS, HttpClient.json.encodeToString(tvSnap))
                .putString(KEY_SETTINGS, HttpClient.json.encodeToString(settingsSnap))
                .apply()
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    fun isSportReminderScheduled(matchKey: String): Boolean =
        _sportReminders.value.any { it.matchKey == matchKey }

    fun toggleSportReminder(entry: SportReminderEntry): Boolean {
        val (added, snapshot) = synchronized(stateLock) {
            val now = System.currentTimeMillis()
            val current = _sportReminders.value
                .filter { it.kickoffEpochMs <= 0L || it.kickoffEpochMs > now - 3L * 3600_000L }
                .toMutableList()
            val idx = current.indexOfFirst { it.matchKey == entry.matchKey }
            val wasAdded = if (idx >= 0) {
                current.removeAt(idx)
                false
            } else {
                current.add(0, entry)
                true
            }
            val next = current.take(24)
            _sportReminders.value = next
            wasAdded to next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_SPORT_REMINDERS, HttpClient.json.encodeToString(snapshot)).apply()
        }
        return added
    }

    fun markSportReminderNotified(matchKey: String) {
        val snapshot = synchronized(stateLock) {
            val next = _sportReminders.value.map {
                if (it.matchKey == matchKey) it.copy(notified = true) else it
            }
            _sportReminders.value = next
            next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_SPORT_REMINDERS, HttpClient.json.encodeToString(snapshot)).apply()
        }
    }

    fun removeSportReminder(matchKey: String) {
        val snapshot = synchronized(stateLock) {
            val next = _sportReminders.value.filterNot { it.matchKey == matchKey }
            _sportReminders.value = next
            next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_SPORT_REMINDERS, HttpClient.json.encodeToString(snapshot)).apply()
        }
    }

    fun clearSportReminders() {
        synchronized(stateLock) {
            _sportReminders.value = emptyList()
        }
        ioScope.launch {
            prefs.edit().remove(KEY_SPORT_REMINDERS).apply()
        }
    }

    fun addRecentSearch(rawQuery: String) {
        val clean = rawQuery.trim().replace(Regex("\\s+"), " ")
        if (clean.length < 2) return
        if (AdultContentFilter.isExplicitAdultSearchQuery(clean) || AdultContentFilter.isAdultText(clean)) {
            return
        }
        val snapshot = synchronized(stateLock) {
            val next = (listOf(clean) + _recentSearches.value.filterNot { it.equals(clean, ignoreCase = true) })
                .take(MAX_RECENT_SEARCHES)
            _recentSearches.value = next
            next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_RECENT_SEARCHES, HttpClient.json.encodeToString(snapshot)).apply()
        }
    }

    fun removeRecentSearch(query: String) {
        val snapshot = synchronized(stateLock) {
            val next = _recentSearches.value.filterNot { it.equals(query.trim(), ignoreCase = true) }
            _recentSearches.value = next
            next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_RECENT_SEARCHES, HttpClient.json.encodeToString(snapshot)).apply()
        }
    }

    fun clearRecentSearches() {
        synchronized(stateLock) {
            _recentSearches.value = emptyList()
        }
        ioScope.launch {
            prefs.edit().remove(KEY_RECENT_SEARCHES).apply()
        }
    }

    fun clearHistory() {
        synchronized(stateLock) {
            _history.value = emptyList()
        }
        ioScope.launch {
            prefs.edit().remove(KEY_HISTORY).apply()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = synchronized(stateLock) {
            val next = transform(_settings.value)
            _settings.value = next
            next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_SETTINGS, HttpClient.json.encodeToString(updated)).apply()
        }
    }

    fun resetSettings() {
        val updated = synchronized(stateLock) {
            val current = _settings.value
            // Preserve Parental Lock PIN & enforce hideAdultContent = true so children cannot bypass via Reset!
            val next = buildSafeResetSettings(current)
            _settings.value = next
            next
        }
        ioScope.launch {
            prefs.edit().putString(KEY_SETTINGS, HttpClient.json.encodeToString(updated)).apply()
        }
    }

    private fun loadFavorites(): List<MovieItem> {
        val raw = prefs.getString(KEY_FAVORITES, null) ?: return emptyList()
        return runCatching { HttpClient.json.decodeFromString<List<MovieItem>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadHistory(): List<WatchHistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching { HttpClient.json.decodeFromString<List<WatchHistoryEntry>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadFavoriteChannelIds(): List<String> {
        val raw = prefs.getString(KEY_FAV_CHANNELS, null) ?: return emptyList()
        return runCatching { HttpClient.json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadRecentChannelIds(): List<String> {
        val raw = prefs.getString(KEY_RECENT_CHANNELS, null)
        if (!raw.isNullOrBlank()) {
            val decoded = runCatching { HttpClient.json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
            if (decoded.isNotEmpty()) return decoded.take(MAX_RECENT_CHANNELS)
        }
        val last = prefs.getString(KEY_LAST_CHANNEL_ID, null)?.takeIf { it.isNotBlank() }
        return if (last != null) listOf(last) else emptyList()
    }

    private fun loadSportReminders(): List<SportReminderEntry> {
        val raw = prefs.getString(KEY_SPORT_REMINDERS, null) ?: return emptyList()
        val now = System.currentTimeMillis()
        return runCatching { HttpClient.json.decodeFromString<List<SportReminderEntry>>(raw) }
            .getOrDefault(emptyList())
            .filter { it.kickoffEpochMs <= 0L || it.kickoffEpochMs > now - 3L * 3600_000L }
    }

    private fun loadRecentSearches(): List<String> {
        val raw = prefs.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
        return runCatching { HttpClient.json.decodeFromString<List<String>>(raw) }
            .getOrDefault(emptyList())
            .take(MAX_RECENT_SEARCHES)
    }

    private fun randomHex(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        SecureRandom().nextBytes(bytes)
        val sb = StringBuilder(byteCount * 2)
        for (b in bytes) {
            sb.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    private fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        val decoded = runCatching { HttpClient.json.decodeFromString<AppSettings>(raw) }
            .getOrDefault(AppSettings())
        // Migrate older saved settings so newly added sources (ShowBox in v2, Sport TV in v3) enable automatically
        val savedVersion = if (raw.contains("schemaVersion")) decoded.schemaVersion else 1
        val migrated = enforceColdBootFamilyLock(migrateSettings(decoded, savedVersion))
        if (migrated != decoded) {
            ioScope.launch {
                prefs.edit().putString(KEY_SETTINGS, HttpClient.json.encodeToString(migrated)).apply()
            }
        }
        return migrated
    }

    companion object {
        private const val PREFS_NAME = "bmkf_tv_storage"
        private const val KEY_FAVORITES = "favorites_v1"
        private const val KEY_HISTORY = "history_v1"
        private const val KEY_SETTINGS = "settings_v1"
        private const val KEY_FAV_CHANNELS = "fav_channels_v1"
        private const val KEY_LAST_CHANNEL_ID = "last_channel_id_v1"
        private const val KEY_RECENT_CHANNELS = "recent_channels_v1"
        private const val KEY_RECENT_SEARCHES = "recent_searches_v1"
        private const val KEY_REMOTE_ROOM = "tv_remote_room_v1"
        private const val KEY_REMOTE_TOKEN = "tv_remote_token_v1"
        private const val KEY_SPORT_REMINDERS = "sport_reminders_v1"
        private const val KEY_DAILY_MARKET_CACHE = "daily_market_quotes_v1"
        private const val KEY_XSMB_CACHE = "xsmb_lottery_cache_v1"
        private const val KEY_WEATHER_CACHE = "weather_forecast_cache_v1"
        private const val KEY_WEATHER_CITY_ID = "weather_city_id_v1"
        private const val KEY_TIZENTUBE_SUGGEST_CACHE = "tizentube_suggest_cache_v1"
        private const val MAX_HISTORY = 40
        private const val MAX_RECENT_CHANNELS = 8
        private const val MAX_RECENT_SEARCHES = 8
        private const val CURRENT_SCHEMA_VERSION = 13

        internal fun enforceColdBootFamilyLock(settings: AppSettings): AppSettings {
            // Always re-lock 18+ content on cold app startup so an evening unlock is never left open for kids next day
            return if (!settings.hideAdultContent) {
                settings.copy(hideAdultContent = true)
            } else {
                settings
            }
        }

        internal fun buildSafeResetSettings(current: AppSettings): AppSettings {
            return AppSettings(
                hideAdultContent = true,
                parentalPinHash = current.parentalPinHash,
                watchSyncCode = current.watchSyncCode,
                lastWatchSyncEpochMs = current.lastWatchSyncEpochMs,
                showFamilyGlanceBar = current.showFamilyGlanceBar,
                preferredGoldHomeType = current.preferredGoldHomeType,
                preferredFuelHomeType = current.preferredFuelHomeType
            )
        }

        internal fun migrateSettings(decoded: AppSettings, savedVersion: Int): AppSettings {
            val coBeNeedsUpgrade = decoded.coBeWebBaseUrl.isBlank() ||
                decoded.coBeWebBaseUrl.contains("cobephim.wiki", ignoreCase = true) ||
                decoded.coBeWebBaseUrl.contains("cobephim.club", ignoreCase = true)
            val k20NeedsUpgrade = decoded.k20ManifestUrl.isBlank() ||
                decoded.k20ManifestUrl.contains("sc.k-20.xyz", ignoreCase = true)
            val xlNeedsUpgrade = decoded.xoiLacUrl.isBlank() ||
                decoded.xoiLacUrl.contains("xoilacz.ca", ignoreCase = true)
            val gvNeedsUpgrade = decoded.gaVangUrl.isBlank() ||
                decoded.gaVangUrl.contains("gavang69.com", ignoreCase = true)
            val clNeedsUpgrade = decoded.colaTvUrl.isBlank() ||
                decoded.colaTvUrl.contains("colatv111.live", ignoreCase = true)

            if (savedVersion >= CURRENT_SCHEMA_VERSION &&
                !coBeNeedsUpgrade &&
                !k20NeedsUpgrade &&
                !xlNeedsUpgrade &&
                !gvNeedsUpgrade &&
                !clNeedsUpgrade
            ) {
                return decoded
            }

            var nextSources = decoded.enabledSources
            if (savedVersion < 2) nextSources = nextSources + SourceId.SHOWBOX
            if (savedVersion < 3) nextSources = nextSources + SourceId.SPORT_TV
            if (savedVersion < 8) nextSources = nextSources + SourceId.KHOPHIM

            return decoded.copy(
                schemaVersion = CURRENT_SCHEMA_VERSION,
                enabledSources = nextSources,
                vmttvUrl = decoded.vmttvUrl.ifBlank { DEFAULT_VMTTV_URL },
                epgUrl = decoded.epgUrl.ifBlank { DEFAULT_EPG_URL },
                coBeWebBaseUrl = if (coBeNeedsUpgrade) DEFAULT_COBE_WEB_URL else decoded.coBeWebBaseUrl,
                k20ManifestUrl = if (k20NeedsUpgrade) DEFAULT_NGUONC_API_URL else decoded.k20ManifestUrl,
                showBoxManifestUrl = decoded.showBoxManifestUrl.ifBlank { DEFAULT_SHOWBOX_MANIFEST_URL },
                khoPhimApiBaseUrl = decoded.khoPhimApiBaseUrl.ifBlank { DEFAULT_KHOPHIM_API_BASE },
                khoPhimWebBaseUrl = decoded.khoPhimWebBaseUrl.ifBlank { DEFAULT_KHOPHIM_WEB_BASE },
                sportTvUrl = decoded.sportTvUrl.ifBlank { DEFAULT_SPORT_TV_URL },
                highFlySportUrl = decoded.highFlySportUrl.ifBlank { DEFAULT_HIGHFLY_SPORT_URL },
                xoiLacUrl = if (xlNeedsUpgrade) DEFAULT_XOILAC_URL else decoded.xoiLacUrl,
                gaVangUrl = if (gvNeedsUpgrade) DEFAULT_GAVANG_URL else decoded.gaVangUrl,
                xoiCheUrl = decoded.xoiCheUrl.ifBlank { DEFAULT_XOICHE_URL },
                colaTvUrl = if (clNeedsUpgrade) DEFAULT_COLATV_URL else decoded.colaTvUrl,
                colaTvApiUrl = decoded.colaTvApiUrl.ifBlank { DEFAULT_COLATV_API_URL },
                sutBongUrl = decoded.sutBongUrl.ifBlank { DEFAULT_SUTBONG_URL },
                sutBongApiUrl = decoded.sutBongApiUrl.ifBlank { DEFAULT_SUTBONG_API_URL },
                sportXzUrl = decoded.sportXzUrl.ifBlank { DEFAULT_SPORTXZ_URL }
            )
        }
    }
}
