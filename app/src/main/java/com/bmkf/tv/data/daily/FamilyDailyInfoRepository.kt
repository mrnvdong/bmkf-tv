package com.bmkf.tv.data.daily

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import com.bmkf.tv.data.model.HomeFuelPreference
import com.bmkf.tv.data.model.HomeGoldPreference
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.SafeRegex
import com.bmkf.tv.data.storage.LocalStorage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

@Immutable
@Serializable
data class GoldQuoteItem(
    val code: String,
    val label: String,
    val shortHomeLabel: String,
    val buyPerLuongVnd: Long,
    val sellPerLuongVnd: Long,
    val changeSellPerLuongVnd: Long = 0L
)

@Immutable
@Serializable
data class CurrencyQuoteItem(
    val code: String,
    val label: String,
    val buyCashVnd: Long,
    val buyTransferVnd: Long,
    val sellVnd: Long
)

@Immutable
@Serializable
data class FuelQuoteItem(
    val id: String,
    val label: String,
    val shortHomeLabel: String,
    val zone1Vnd: Long,
    val zone2Vnd: Long,
    val changeZone1Vnd: Long = 0L
)

@Immutable
@Serializable
data class MarketQuotesSnapshot(
    val goldQuotes: List<GoldQuoteItem> = emptyList(),
    val worldGoldUsdPerOz: Double? = null,
    val worldGoldChangeUsd: Double? = null,
    val goldSourceLabel: String = "",
    val goldUpdatedEpochMs: Long = 0L,
    val currencyQuotes: List<CurrencyQuoteItem> = emptyList(),
    val fxSourceLabel: String = "",
    val fxUpdatedEpochMs: Long = 0L,
    val fuelQuotes: List<FuelQuoteItem> = emptyList(),
    val fuelSourceLabel: String = "",
    val fuelUpdatedEpochMs: Long = 0L,
    val fuelEffectiveEpochMs: Long = 0L,
    val previousFuelPrices: Map<String, Long> = emptyMap()
)

@Immutable
data class FamilyDailyUiState(
    val lunar: LunarDaySummary,
    val market: MarketQuotesSnapshot,
    val isRefreshing: Boolean = false,
    val lastErrorHint: String? = null,
    // Pre-formatted 10-foot flat strings for the 48dp Home Glance Strip (zero per-frame string churn!)
    val homeGoldLabel: String = "VÀNG SJC",
    val homeGoldValue: String = "Đang cập nhật",
    val homeUsdLabel: String = "USD",
    val homeUsdValue: String = "Đang cập nhật",
    val homeFuelLabel: String = "RON 95",
    val homeFuelValue: String = "Đang cập nhật",
    val updatedStatusLine: String = "Đang tải bảng giá mới nhất…"
)

/**
 * Fault-isolated Vietnamese Family Daily Info Repository:
 * - Lunar Calendar: 100% offline Ho Ngoc Duc astronomical engine (0ms, Asia/Ho_Chi_Minh).
 * - Gold (SJC & Nhẫn 9999 + World XAU/USD): vang.today JSON -> webgia.com/gia-vang/sjc -> 24h.com.vn fallback.
 * - USD & FX: Official Vietcombank XML -> 24h.com.vn -> open.er-api.com fallback.
 * - Fuel (Petrolimex RON 95, E5, Diesel): webgia.com/gia-xang-dau/petrolimex -> webgia.com/gia-xang-dau fallback.
 *
 * Strictly obeys zero-fake-data rule: never invents placeholder prices. Each pillar caches independently in
 * LocalStorage so temporary network drops preserve the last real verified price with its honest timestamp.
 */
class FamilyDailyInfoRepository(
    private val storage: LocalStorage
) {
    private val refreshMutex = Mutex()
    private val vnTz = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")

    @Volatile
    private var cachedMarket: MarketQuotesSnapshot = loadPersistedSnapshot()

    private val _state = MutableStateFlow(
        buildUiState(
            nowMs = System.currentTimeMillis(),
            market = cachedMarket,
            isRefreshing = false,
            errorHint = null
        )
    )
    val state: StateFlow<FamilyDailyUiState> = _state.asStateFlow()

    fun startPeriodicRefresh(scope: CoroutineScope, initialDelayMs: Long = 0L) {
        scope.launch {
            storage.settings.collect {
                recomputeUiState()
            }
        }
        scope.launch {
            if (initialDelayMs > 0L) delay(initialDelayMs)
            while (true) {
                runCatching { refreshIfStale(force = false) }
                delay(5 * 60_000L)
            }
        }
    }

    fun recomputeUiState(nowMs: Long = System.currentTimeMillis()) {
        val cur = _state.value
        _state.value = buildUiState(
            nowMs = nowMs,
            market = cachedMarket,
            isRefreshing = cur.isRefreshing,
            errorHint = cur.lastErrorHint
        )
    }

    suspend fun refreshIfStale(force: Boolean = false) {
        val now = System.currentTimeMillis()
        // Always keep Lunar Day fresh if midnight has passed in Asia/Ho_Chi_Minh
        val currentLunar = _state.value.lunar
        val todayLunar = VietnameseLunarCalendar.summarizeToday(now)
        if (todayLunar.lunar.julianDay != currentLunar.lunar.julianDay) {
            recomputeUiState(now)
        }

        val goldStale = force || now - cachedMarket.goldUpdatedEpochMs > MARKET_TTL_MS || cachedMarket.goldQuotes.isEmpty()
        val fxStale = force || now - cachedMarket.fxUpdatedEpochMs > MARKET_TTL_MS || cachedMarket.currencyQuotes.isEmpty()
        val fuelStale = isFuelRefreshDue(
            nowMs = now,
            lastUpdatedMs = cachedMarket.fuelUpdatedEpochMs,
            effectiveEpochMs = cachedMarket.fuelEffectiveEpochMs,
            hasQuotes = cachedMarket.fuelQuotes.isNotEmpty(),
            force = force
        )
        if (!goldStale && !fxStale && !fuelStale) return

        refreshMutex.withLock {
            _state.value = _state.value.copy(isRefreshing = true, lastErrorHint = null)
            val updated = withContext(Dispatchers.IO) {
                coroutineScope {
                    val goldDeferred = if (goldStale) async { fetchGoldWithFallback() } else null
                    val fxDeferred = if (fxStale) async { fetchFxWithFallback() } else null
                    val fuelDeferred = if (fuelStale) async { fetchFuelWithFallback() } else null

                    val goldRes = goldDeferred?.await()
                    val fxRes = fxDeferred?.await()
                    val fuelRes = fuelDeferred?.await()

                    val fetchTs = System.currentTimeMillis()
                    var next = cachedMarket
                    if (goldRes != null && goldRes.quotes.isNotEmpty()) {
                        next = next.copy(
                            goldQuotes = goldRes.quotes,
                            worldGoldUsdPerOz = goldRes.worldUsd ?: next.worldGoldUsdPerOz,
                            worldGoldChangeUsd = goldRes.worldChangeUsd ?: next.worldGoldChangeUsd,
                            goldSourceLabel = goldRes.sourceLabel,
                            goldUpdatedEpochMs = fetchTs
                        )
                    }
                    if (fxRes != null && fxRes.quotes.isNotEmpty()) {
                        next = next.copy(
                            currencyQuotes = fxRes.quotes,
                            fxSourceLabel = fxRes.sourceLabel,
                            fxUpdatedEpochMs = fetchTs
                        )
                    }
                    if (fuelRes != null && fuelRes.quotes.isNotEmpty()) {
                        val mergedFuel = applyLocalFuelDeltaMemory(
                            incoming = fuelRes.quotes,
                            existingQuotes = next.fuelQuotes,
                            existingPreviousMap = next.previousFuelPrices
                        )
                        next = next.copy(
                            fuelQuotes = mergedFuel.first,
                            fuelSourceLabel = fuelRes.sourceLabel,
                            fuelUpdatedEpochMs = fetchTs,
                            fuelEffectiveEpochMs = if (fuelRes.effectiveEpochMs > 0L) fuelRes.effectiveEpochMs else next.fuelEffectiveEpochMs,
                            previousFuelPrices = mergedFuel.second
                        )
                    }
                    next
                }
            }

            val anyMissing = updated.goldQuotes.isEmpty() || updated.currencyQuotes.isEmpty() || updated.fuelQuotes.isEmpty()
            val allFailedOnForce = force &&
                updated.goldUpdatedEpochMs == cachedMarket.goldUpdatedEpochMs &&
                updated.fxUpdatedEpochMs == cachedMarket.fxUpdatedEpochMs &&
                updated.fuelUpdatedEpochMs == cachedMarket.fuelUpdatedEpochMs

            cachedMarket = updated
            persistSnapshot(updated)

            _state.value = buildUiState(
                nowMs = System.currentTimeMillis(),
                market = updated,
                isRefreshing = false,
                errorHint = when {
                    allFailedOnForce -> "Không kết nối được máy chủ giá · Đang hiển thị số liệu lưu gần nhất."
                    anyMissing -> "Một số nguồn giá đang bận · Nhấn Làm mới giá để thử lại."
                    else -> null
                }
            )
        }
    }

    private fun buildUiState(
        nowMs: Long,
        market: MarketQuotesSnapshot,
        isRefreshing: Boolean,
        errorHint: String?
    ): FamilyDailyUiState {
        val settings = storage.settings.value
        val lunar = VietnameseLunarCalendar.summarizeToday(nowMs)

        val chosenGold = selectHomeGold(market.goldQuotes, settings.preferredGoldHomeType)
        val (goldLabel, goldValue) = if (chosenGold != null) {
            chosenGold.shortHomeLabel to "${formatTrieuPerLuong(chosenGold.sellPerLuongVnd)} tr/lượng"
        } else {
            "VÀNG SJC" to "Chờ mạng"
        }

        val usd = market.currencyQuotes.firstOrNull { it.code.equals("USD", ignoreCase = true) }
        val usdVal = if (usd != null && usd.sellVnd > 0L) {
            "${formatDotVnd(usd.sellVnd)} đ"
        } else {
            "Chờ mạng"
        }

        val chosenFuel = selectHomeFuel(market.fuelQuotes, settings.preferredFuelHomeType)
        val (fuelLabel, fuelValue) = if (chosenFuel != null) {
            chosenFuel.shortHomeLabel to "${formatDotVnd(chosenFuel.zone1Vnd)} đ"
        } else {
            "RON 95" to "Chờ mạng"
        }

        val newestTs = maxOf(market.goldUpdatedEpochMs, market.fxUpdatedEpochMs, market.fuelUpdatedEpochMs)
        val oldestTs = listOf(market.goldUpdatedEpochMs, market.fxUpdatedEpochMs, market.fuelUpdatedEpochMs)
            .filter { it > 0L }
            .minOrNull() ?: 0L
        val statusLine = when {
            errorHint != null && newestTs > 0L -> "$errorHint (Lưu lúc ${formatTimestampVi(newestTs, nowMs)})"
            errorHint != null -> errorHint
            newestTs > 0L && oldestTs > 0L && (newestTs - oldestTs) > 30 * 60_000L ->
                "Vàng ${formatTimestampVi(market.goldUpdatedEpochMs, nowMs)} · USD ${formatTimestampVi(market.fxUpdatedEpochMs, nowMs)} · Xăng ${formatTimestampVi(market.fuelUpdatedEpochMs, nowMs)}"
            newestTs > 0L -> "Cập nhật trực tiếp lúc ${formatTimestampVi(newestTs, nowMs)} (Vàng SJC · Vietcombank · Petrolimex)"
            isRefreshing -> "Đang tải giá Vàng, USD Vietcombank & Xăng Petrolimex…"
            else -> "Chưa có dữ liệu mạng · Kiểm tra Wi-Fi và nhấn Làm mới giá"
        }

        return FamilyDailyUiState(
            lunar = lunar,
            market = market,
            isRefreshing = isRefreshing,
            lastErrorHint = errorHint,
            homeGoldLabel = goldLabel,
            homeGoldValue = goldValue,
            homeUsdLabel = "USD",
            homeUsdValue = usdVal,
            homeFuelLabel = fuelLabel,
            homeFuelValue = fuelValue,
            updatedStatusLine = statusLine
        )
    }

    private fun loadPersistedSnapshot(): MarketQuotesSnapshot {
        val raw = storage.loadRawDailyMarketCache() ?: return MarketQuotesSnapshot()
        return runCatching {
            HttpClient.json.decodeFromString<MarketQuotesSnapshot>(raw)
        }.getOrDefault(MarketQuotesSnapshot())
    }

    private fun persistSnapshot(snapshot: MarketQuotesSnapshot) {
        runCatching {
            storage.saveRawDailyMarketCache(HttpClient.json.encodeToString(snapshot))
        }
    }

    internal data class GoldFetchResult(
        val quotes: List<GoldQuoteItem>,
        val worldUsd: Double? = null,
        val worldChangeUsd: Double? = null,
        val sourceLabel: String
    )

    internal data class FxFetchResult(
        val quotes: List<CurrencyQuoteItem>,
        val sourceLabel: String
    )

    internal data class FuelFetchResult(
        val quotes: List<FuelQuoteItem>,
        val sourceLabel: String,
        val effectiveEpochMs: Long = 0L
    )

    private fun fetchGoldWithFallback(): GoldFetchResult? {
        val cb = System.currentTimeMillis() / 60_000L
        httpGet("$VANG_TODAY_URL?_cb=$cb")?.let { body ->
            parseVangTodayJson(body)?.let { return it }
        }
        httpGet("$WEBGIA_SJC_URL?_cb=$cb")?.let { body ->
            parseWebGiaSjcHtml(body)?.let { return it }
        }
        httpGet("$HAI_TU_H_GOLD_URL?_cb=$cb")?.let { body ->
            parse24hGoldHtml(body)?.let { return it }
        }
        return null
    }

    private fun fetchFxWithFallback(): FxFetchResult? {
        val cb = System.currentTimeMillis() / 60_000L
        httpGet("$VCB_XML_URL?_cb=$cb")?.let { body ->
            parseVietcombankXml(body)?.let { return it }
        }
        httpGet("$HAI_TU_H_GOLD_URL?_cb=$cb")?.let { body ->
            parse24hUsdHtml(body)?.let { return it }
        }
        httpGet("$OPEN_ER_USD_URL?_cb=$cb")?.let { body ->
            parseOpenErUsdJson(body)?.let { return it }
        }
        return null
    }

    /**
     * Multi-source parallel consensus & anti-freeze Fuel fetcher:
     * 1. Queries Official First-Party Petrolimex HQ CMS JSON API (`portals.petrolimex.com.vn`, fallback `www.petrolimex.com.vn`),
     *    which returns exact integer Zone1/Zone2 prices AND official ISO-8601 `LastModified` timestamp of the adjustment cycle.
     * 2. Concurrently queries independent aggregators (`topi.vn` Petrolimex/PVOIL with +/- delta per liter, and `webgia.com`)
     *    so if ANY single source ever freezes on an old snapshot, `arbitrateFuelCandidates` detects staleness and picks the
     *    freshest verified price table while enriching items with per-liter +/- adjustment deltas.
     */
    private suspend fun fetchFuelWithFallback(): FuelFetchResult? = coroutineScope {
        val cb = System.currentTimeMillis() / 60_000L
        val plxDeferred = async {
            val raw = httpGet(
                url = "$PETROLIMEX_PORTALS_API_URL&_cb=$cb",
                referer = "https://www.petrolimex.com.vn/"
            ) ?: httpGet(
                url = "$PETROLIMEX_WWW_API_URL&_cb=$cb",
                referer = "https://www.petrolimex.com.vn/"
            )
            raw?.let(::parsePetrolimexOfficialJson)
        }
        val topiDeferred = async {
            httpGet("$TOPI_FUEL_URL?_cb=$cb")?.let(::parseTopiFuelHtml)
        }
        val webgiaDeferred = async {
            val raw = httpGet("$WEBGIA_PETROLIMEX_URL?_cb=$cb") ?: httpGet("$WEBGIA_FUEL_INDEX_URL?_cb=$cb")
            raw?.let(::parseWebGiaPetrolimexHtml)
        }

        arbitrateFuelCandidates(
            officialPlx = plxDeferred.await(),
            topi = topiDeferred.await(),
            webgia = webgiaDeferred.await(),
            nowMs = System.currentTimeMillis()
        )
    }

    private fun httpGet(url: String, referer: String? = null): String? = runCatching<String?> {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Accept", "application/json, application/xml, text/xml, text/html, */*")
            .header("Cache-Control", "no-cache, no-store, max-age=0")
            .header("Pragma", "no-cache")
        if (!referer.isNullOrBlank()) {
            reqBuilder.header("Referer", referer)
        }
        HttpClient.okHttp.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()?.takeIf { it.isNotBlank() }
        }
    }.getOrNull()

    companion object {
        private const val MARKET_TTL_MS = 25 * 60_000L
        private const val FUEL_NORMAL_TTL_MS = 30 * 60_000L
        private const val FUEL_ADJUSTMENT_WINDOW_TTL_MS = 10 * 60_000L
        private const val FUEL_FRESH_OFFICIAL_MAX_AGE_MS = 8L * 24 * 60 * 60_000L
        private const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 9; VINATV_4K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        private const val VANG_TODAY_URL = "https://www.vang.today/api/prices"
        private const val WEBGIA_SJC_URL = "https://webgia.com/gia-vang/sjc/"
        private const val HAI_TU_H_GOLD_URL = "https://www.24h.com.vn/gia-vang-hom-nay-c425.html"
        private const val VCB_XML_URL = "https://portal.vietcombank.com.vn/Usercontrols/TVPortal.TyGia/pXML.aspx"
        private const val OPEN_ER_USD_URL = "https://open.er-api.com/v6/latest/USD"

        // Official First-Party Petrolimex HQ CMS JSON API (continuous master retail price entity since 2015)
        private const val PETROLIMEX_X_REQUEST =
            "eyJGaWx0ZXJCeSI6eyJBbmQiOlt7IlN5c3RlbUlEIjp7IkVxdWFscyI6IjY3ODNkYzEyNzFmZjQ0OWU5NWI3NGE5NTIwOTY0MTY5In19LHsiUmVwb3NpdG9yeUlEIjp7IkVxdWFscyI6ImE5NTQ1MWUyM2I0NzRmZTU4ODZiZmI3Y2Y4NDNmNTNjIn19LHsiUmVwb3NpdG9yeUVudGl0eUlEIjp7IkVxdWFscyI6IjM4MDEzNzhmZTFlMDQ1YjFhZmExMGRlN2M1Nzc2MTI0In19LHsiU3RhdHVzIjp7IkVxdWFscyI6IlB1Ymxpc2hlZCJ9fV19LCJTb3J0QnkiOnsiTGFzdE1vZGlmaWVkIjoiRGVzY2VuZGluZyJ9LCJQYWdpbmF0aW9uIjp7IlRvdGFsUmVjb3JkcyI6LTEsIlRvdGFsUGFnZXMiOjAsIlBhZ2VTaXplIjowLCJQYWdlTnVtYmVyIjowfX0"
        private const val PETROLIMEX_PORTALS_API_URL =
            "https://portals.petrolimex.com.vn/~apis/portals/cms.item/search?x-request=$PETROLIMEX_X_REQUEST"
        private const val PETROLIMEX_WWW_API_URL =
            "https://www.petrolimex.com.vn/~apis/portals/cms.item/search?x-request=$PETROLIMEX_X_REQUEST"
        private const val TOPI_FUEL_URL = "https://topi.vn/gia-xang-dau-hom-nay.html"
        private const val WEBGIA_PETROLIMEX_URL = "https://webgia.com/gia-xang-dau/petrolimex/"
        private const val WEBGIA_FUEL_INDEX_URL = "https://webgia.com/gia-xang-dau/"

        private const val MIN_GOLD_PER_LUONG_VND = 30_000_000L
        private const val MAX_GOLD_PER_LUONG_VND = 500_000_000L
        private const val MIN_USD_VND = 15_000L
        private const val MAX_USD_VND = 50_000L
        private const val MIN_FUEL_VND = 8_000L
        private const val MAX_FUEL_VND = 80_000L

        private val HTML_TABLE_REGEX = Regex("""<table[^>]*>(.*?)</table>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val HTML_TR_REGEX = Regex("""<tr[^>]*>(.*?)</tr>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val HTML_TD_REGEX = Regex("""<td[^>]*>(.*?)</td>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val HTML_CELL_REGEX = Regex("""<(?:th|td)[^>]*>(.*?)</(?:th|td)>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        private val HTML_TAG_STRIP_REGEX = Regex("""<[^>]+>""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val GOLD_24H_REGEX = Regex(
            """<span[^>]*>\s*(SJC|BTMH|DOJI)\s*</span>\s*<span[^>]*>[^<]*<strong>\s*([0-9.,]+)\s*</strong>\s*</span>\s*<span[^>]*>[^<]*<strong>\s*([0-9.,]+)\s*</strong>""",
            RegexOption.IGNORE_CASE
        )
        private val USD_24H_REGEX = Regex(
            """<span[^>]*>\s*USD\s*</span>\s*<span[^>]*>[^<]*<strong>\s*([0-9.,]+)\s*</strong>\s*</span>\s*<span[^>]*>[^<]*<strong>\s*([0-9.,]+)\s*</strong>""",
            RegexOption.IGNORE_CASE
        )
        private val VCB_EXRATE_REGEX = Regex("""<Exrate\b([^>]+)/?>""", RegexOption.IGNORE_CASE)
        private val VCB_ATTR_CURRENCY_CODE = Regex("""\bCurrencyCode\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        private val VCB_ATTR_BUY = Regex("""\bBuy\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        private val VCB_ATTR_TRANSFER = Regex("""\bTransfer\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        private val VCB_ATTR_SELL = Regex("""\bSell\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        private val ISO_MILLIS_Z_REGEX = Regex("""\.\d+Z$""")
        private val CENTS_SUFFIX_REGEX = Regex(""",\d{1,2}(?!\d)""")

        internal fun selectHomeGold(quotes: List<GoldQuoteItem>, pref: HomeGoldPreference): GoldQuoteItem? {
            if (quotes.isEmpty()) return null
            return when (pref) {
                HomeGoldPreference.RING_9999 ->
                    quotes.firstOrNull { it.code == "RING_9999" || it.code == "BTMC_9999" } ?: quotes.first()
                HomeGoldPreference.SJC ->
                    quotes.firstOrNull { it.code == "SJC" } ?: quotes.first()
            }
        }

        internal fun selectHomeFuel(quotes: List<FuelQuoteItem>, pref: HomeFuelPreference): FuelQuoteItem? {
            if (quotes.isEmpty()) return null
            return when (pref) {
                HomeFuelPreference.E5_RON92 ->
                    quotes.firstOrNull { it.id == "E5_RON92" } ?: quotes.first()
                HomeFuelPreference.DIESEL ->
                    quotes.firstOrNull { it.id == "DO_005S" }
                        ?: quotes.firstOrNull { it.id == "DO_0001S" }
                        ?: quotes.first()
                HomeFuelPreference.RON95 ->
                    quotes.firstOrNull { it.id == "RON95_III" }
                        ?: quotes.firstOrNull { it.id == "RON95_V" }
                        ?: quotes.first()
            }
        }

        /**
         * Formats VND/lượng (e.g. 136_000_000L -> "136,0", 135_850_000L -> "135,85") matching VTV1 Thời Sự convention.
         */
        fun formatTrieuPerLuong(vndPerLuong: Long): String {
            val trieuTimes100 = (vndPerLuong.toDouble() / 10_000.0).roundToLong() // hundredths of a million
            val whole = trieuTimes100 / 100L
            val frac2 = abs(trieuTimes100 % 100L)
            return if (frac2 % 10L == 0L) {
                "$whole,${frac2 / 10L}"
            } else {
                "%d,%02d".format(Locale.US, whole, frac2)
            }
        }

        /**
         * Formats VND/chỉ (1 lượng = 10 chỉ, e.g. 136_000_000L/lượng -> "13,60 tr/chỉ").
         */
        fun formatTrieuPerChi(vndPerLuong: Long): String {
            val trieuChiTimes100 = (vndPerLuong.toDouble() / 100_000.0).roundToLong()
            val whole = trieuChiTimes100 / 100L
            val frac2 = abs(trieuChiTimes100 % 100L)
            return "%d,%02d".format(Locale.US, whole, frac2)
        }

        /**
         * Formats integer VND with Vietnamese dot thousands separator (e.g. 26230 -> "26.230").
         */
        fun formatDotVnd(amount: Long): String {
            val neg = amount < 0
            val digits = abs(amount).toString()
            val sb = StringBuilder()
            for (i in digits.indices) {
                if (i > 0 && (digits.length - i) % 3 == 0) sb.append('.')
                sb.append(digits[i])
            }
            return if (neg) "-$sb" else sb.toString()
        }

        fun formatGoldDeltaVi(deltaPerLuongVnd: Long): String {
            if (deltaPerLuongVnd == 0L) return "Đứng giá so với hôm qua"
            val absVal = abs(deltaPerLuongVnd)
            val amountStr = if (absVal >= 1_000_000L) {
                "${formatTrieuPerLuong(absVal)} tr/lượng"
            } else {
                "${formatDotVnd(absVal)} đ/lượng"
            }
            return if (deltaPerLuongVnd > 0L) "▲ Tăng $amountStr" else "▼ Giảm $amountStr"
        }

        internal fun parseVangTodayJson(rawJson: String): GoldFetchResult? = runCatching {
            val root = HttpClient.json.parseToJsonElement(rawJson).jsonObject
            if (root["success"]?.jsonPrimitive?.booleanOrNull == false) return null
            val prices = root["prices"]?.jsonObject ?: return null

            fun extractVndQuote(
                jsonKey: String,
                code: String,
                label: String,
                shortHome: String
            ): GoldQuoteItem? {
                val obj: JsonObject = prices[jsonKey]?.jsonObject ?: return null
                val buy = obj["buy"]?.jsonPrimitive?.longOrNull
                    ?: obj["buy"]?.jsonPrimitive?.doubleOrNull?.roundToLong()
                    ?: return null
                val sell = obj["sell"]?.jsonPrimitive?.longOrNull
                    ?: obj["sell"]?.jsonPrimitive?.doubleOrNull?.roundToLong()
                    ?: return null
                if (sell !in MIN_GOLD_PER_LUONG_VND..MAX_GOLD_PER_LUONG_VND) return null
                val changeSell = obj["change_sell"]?.jsonPrimitive?.longOrNull
                    ?: obj["change_sell"]?.jsonPrimitive?.doubleOrNull?.roundToLong()
                    ?: 0L
                return GoldQuoteItem(
                    code = code,
                    label = label,
                    shortHomeLabel = shortHome,
                    buyPerLuongVnd = buy,
                    sellPerLuongVnd = sell,
                    changeSellPerLuongVnd = changeSell
                )
            }

            val items = buildList {
                (extractVndQuote("SJL1L10", "SJC", "Vàng miếng SJC 9999", "SJC")
                    ?: extractVndQuote("VNGSJC", "SJC", "Vàng miếng SJC 9999", "SJC")
                    ?: extractVndQuote("BTSJC", "SJC", "Vàng miếng SJC", "SJC"))?.let(::add)

                extractVndQuote("SJ9999", "RING_9999", "Vàng nhẫn SJC 9999", "NHẪN 9999")?.let(::add)
                extractVndQuote("BT9999NTT", "BTMC_9999", "Nhẫn trơn Bảo Tín 9999", "NHẪN 9999")?.let(::add)
                (extractVndQuote("DOHNL", "DOJI", "Vàng DOJI", "DOJI")
                    ?: extractVndQuote("DOHCML", "DOJI", "Vàng DOJI", "DOJI"))?.let(::add)
                extractVndQuote("PQHN24NTT", "PNJ_24K", "Vàng nhẫn PNJ 24K", "PNJ 24K")?.let(::add)
            }
            if (items.isEmpty()) return null

            val xau = prices["XAUUSD"]?.jsonObject
            val worldUsd = xau?.get("sell")?.jsonPrimitive?.doubleOrNull
                ?: xau?.get("buy")?.jsonPrimitive?.doubleOrNull
            val worldChange = xau?.get("change_sell")?.jsonPrimitive?.doubleOrNull

            GoldFetchResult(
                quotes = items,
                worldUsd = worldUsd,
                worldChangeUsd = worldChange,
                sourceLabel = "SJC · Bảo Tín · DOJI"
            )
        }.getOrNull()

        internal fun parseWebGiaSjcHtml(html: String): GoldFetchResult? = runCatching {
            var sjcBar: GoldQuoteItem? = null
            var sjcRing: GoldQuoteItem? = null

            SafeRegex.forEachMatch(HTML_TR_REGEX, html) { m ->
                val cells = ArrayList<String>(4)
                SafeRegex.forEachMatch(HTML_TD_REGEX, SafeRegex.group(m, 1)) { c ->
                    cells += HTML_TAG_STRIP_REGEX.replace(SafeRegex.group(c, 1), "").trim()
                }
                if (cells.size < 3) return@forEachMatch
                val name = cells[cells.size - 3]
                val buyRaw = parseDigitsLong(cells[cells.size - 2]) ?: return@forEachMatch
                val sellRaw = parseDigitsLong(cells[cells.size - 1]) ?: return@forEachMatch
                // webgia SJC reports đồng/chỉ (e.g. 13.200.000 -> x10 = 132.000.000 đ/lượng)
                val buyPerLuong = normalizeToPerLuongVnd(buyRaw) ?: return@forEachMatch
                val sellPerLuong = normalizeToPerLuongVnd(sellRaw) ?: return@forEachMatch

                if (sjcBar == null && name.contains("SJC 1L", ignoreCase = true)) {
                    sjcBar = GoldQuoteItem("SJC", "Vàng miếng SJC 9999", "SJC", buyPerLuong, sellPerLuong)
                } else if (sjcRing == null && name.contains("nhẫn SJC", ignoreCase = true)) {
                    sjcRing = GoldQuoteItem("RING_9999", "Vàng nhẫn SJC 9999", "NHẪN 9999", buyPerLuong, sellPerLuong)
                }
            }
            val list = listOfNotNull(sjcBar, sjcRing)
            if (list.isEmpty()) null else GoldFetchResult(quotes = list, sourceLabel = "SJC")
        }.getOrNull()

        internal fun parse24hGoldHtml(html: String): GoldFetchResult? = runCatching {
            val list = mutableListOf<GoldQuoteItem>()
            SafeRegex.forEachMatch(GOLD_24H_REGEX, html) { m ->
                val brand = SafeRegex.group(m, 1).uppercase(Locale.US)
                val buyLuong = normalizeToPerLuongVnd(parseDigitsLong(SafeRegex.group(m, 2)) ?: return@forEachMatch)
                    ?: return@forEachMatch
                val sellLuong = normalizeToPerLuongVnd(parseDigitsLong(SafeRegex.group(m, 3)) ?: return@forEachMatch)
                    ?: return@forEachMatch
                when (brand) {
                    "SJC" -> if (list.none { it.code == "SJC" }) {
                        list += GoldQuoteItem("SJC", "Vàng miếng SJC 9999", "SJC", buyLuong, sellLuong)
                    }
                    "BTMH" -> if (list.none { it.code == "RING_9999" }) {
                        list += GoldQuoteItem("RING_9999", "Vàng Bảo Tín Minh Châu", "NHẪN 9999", buyLuong, sellLuong)
                    }
                }
            }
            if (list.isEmpty()) null else GoldFetchResult(quotes = list, sourceLabel = "SJC · Bảo Tín")
        }.getOrNull()

        internal fun parseVietcombankXml(xml: String): FxFetchResult? = runCatching {
            val wanted = linkedMapOf(
                "USD" to "Đô la Mỹ (USD)",
                "EUR" to "Euro (EUR)",
                "JPY" to "Yên Nhật (JPY)",
                "AUD" to "Đô la Úc (AUD)",
                "GBP" to "Bảng Anh (GBP)"
            )
            val found = mutableMapOf<String, CurrencyQuoteItem>()

            SafeRegex.forEachMatch(VCB_EXRATE_REGEX, xml) { m ->
                val attrs = SafeRegex.group(m, 1)
                val code = SafeRegex.findFirstGroup(VCB_ATTR_CURRENCY_CODE, attrs, 1)?.trim()?.uppercase(Locale.US)
                    ?: return@forEachMatch
                val label = wanted[code] ?: return@forEachMatch
                val buyCash = parseDecimalVnd(SafeRegex.findFirstGroup(VCB_ATTR_BUY, attrs, 1)?.trim()) ?: 0L
                val buyTransfer = parseDecimalVnd(SafeRegex.findFirstGroup(VCB_ATTR_TRANSFER, attrs, 1)?.trim()) ?: buyCash
                val sell = parseDecimalVnd(SafeRegex.findFirstGroup(VCB_ATTR_SELL, attrs, 1)?.trim()) ?: return@forEachMatch
                if (code == "USD" && sell !in MIN_USD_VND..MAX_USD_VND) return@forEachMatch
                found[code] = CurrencyQuoteItem(
                    code = code,
                    label = label,
                    buyCashVnd = buyCash,
                    buyTransferVnd = buyTransfer,
                    sellVnd = sell
                )
            }
            val ordered = wanted.keys.mapNotNull { found[it] }
            if (ordered.none { it.code == "USD" }) null else FxFetchResult(ordered, "Vietcombank")
        }.getOrNull()

        internal fun parse24hUsdHtml(html: String): FxFetchResult? = runCatching {
            val groups = SafeRegex.findFirstGroups(USD_24H_REGEX, html, 1, 2) ?: return null
            val buy = parseDigitsLong(groups[0]) ?: return null
            val sell = parseDigitsLong(groups[1]) ?: return null
            if (sell !in MIN_USD_VND..MAX_USD_VND) return null
            FxFetchResult(
                quotes = listOf(CurrencyQuoteItem("USD", "Đô la Mỹ (USD)", buy, buy, sell)),
                sourceLabel = "Vietcombank"
            )
        }.getOrNull()

        internal fun parseOpenErUsdJson(rawJson: String): FxFetchResult? = runCatching {
            val root = HttpClient.json.parseToJsonElement(rawJson).jsonObject
            val vnd = root["rates"]?.jsonObject?.get("VND")?.jsonPrimitive?.doubleOrNull?.roundToLong()
                ?: return null
            if (vnd !in MIN_USD_VND..MAX_USD_VND) return null
            FxFetchResult(
                quotes = listOf(CurrencyQuoteItem("USD", "Đô la Mỹ (Quốc tế)", vnd, vnd, vnd)),
                sourceLabel = "Tỷ giá Quốc tế"
            )
        }.getOrNull()

        fun formatFuelDeltaVi(deltaPerLiterVnd: Long): String {
            if (deltaPerLiterVnd == 0L) return ""
            val absStr = formatDotVnd(abs(deltaPerLiterVnd))
            return if (deltaPerLiterVnd > 0L) "▲ +$absStr đ" else "▼ -$absStr đ"
        }

        fun formatFuelCycleDateVi(effectiveEpochMs: Long): String {
            if (effectiveEpochMs <= 0L) return ""
            val tz = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
            val ddmm = SimpleDateFormat("dd/MM", Locale.US).apply { timeZone = tz }.format(Date(effectiveEpochMs))
            return "Kỳ điều hành $ddmm"
        }

        /**
         * Smart Vietnamese Fuel Refresh Policy (Liên Bộ Công Thương - Tài chính adjusts every Thursday at 15:00):
         * - Immediately triggers a fresh fetch once 15:01 VN time passes on Thursday (or any day when current cycle >= 7 days old)
         *   if the last fetch happened prior to 15:01 that day.
         * - Uses a 10-minute short TTL during Thursday 14:45..19:00 (or when effective date is >= 7 days old), and 30-minute TTL otherwise.
         */
        internal fun isFuelRefreshDue(
            nowMs: Long,
            lastUpdatedMs: Long,
            effectiveEpochMs: Long,
            hasQuotes: Boolean,
            force: Boolean
        ): Boolean {
            if (force || !hasQuotes || lastUpdatedMs <= 0L) return true
            val vnTz = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
            val calNow = Calendar.getInstance(vnTz).apply { timeInMillis = nowMs }
            val dayOfWeek = calNow.get(Calendar.DAY_OF_WEEK)
            val hour = calNow.get(Calendar.HOUR_OF_DAY)
            val minute = calNow.get(Calendar.MINUTE)
            val minuteOfDay = hour * 60 + minute

            val cycleDueForNewAdjustment = effectiveEpochMs > 0L && (nowMs - effectiveEpochMs) >= 7L * 24 * 60 * 60_000L
            val isAdjustmentDay = dayOfWeek == Calendar.THURSDAY ||
                (dayOfWeek == Calendar.FRIDAY && cycleDueForNewAdjustment)

            if (isAdjustmentDay) {
                val today1501 = (calNow.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, 15)
                    set(Calendar.MINUTE, 1)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                if (nowMs >= today1501 && lastUpdatedMs < today1501) {
                    return true
                }
            }

            val inHotWindow = (isAdjustmentDay && minuteOfDay in (14 * 60 + 45)..(19 * 60)) || cycleDueForNewAdjustment
            val ttl = if (inHotWindow) FUEL_ADJUSTMENT_WINDOW_TTL_MS else FUEL_NORMAL_TTL_MS
            return (nowMs - lastUpdatedMs) >= ttl
        }

        internal fun applyLocalFuelDeltaMemory(
            incoming: List<FuelQuoteItem>,
            existingQuotes: List<FuelQuoteItem>,
            existingPreviousMap: Map<String, Long>
        ): Pair<List<FuelQuoteItem>, Map<String, Long>> {
            val existingMap = existingQuotes.associate { it.id to it.zone1Vnd }
            val anyPriceChanged = existingMap.isNotEmpty() && incoming.any { item ->
                val old = existingMap[item.id]
                old != null && old != item.zone1Vnd
            }
            val prevBaseline = if (anyPriceChanged) existingMap else existingPreviousMap
            val enriched = incoming.map { item ->
                if (item.changeZone1Vnd != 0L) {
                    item
                } else {
                    val baseline = prevBaseline[item.id]
                    if (baseline != null && baseline > 0L && baseline != item.zone1Vnd) {
                        item.copy(changeZone1Vnd = item.zone1Vnd - baseline)
                    } else {
                        item
                    }
                }
            }
            return enriched to prevBaseline
        }

        internal fun parsePetrolimexOfficialJson(rawJson: String): FuelFetchResult? = runCatching {
            val root = HttpClient.json.parseToJsonElement(rawJson).jsonObject
            val objects: JsonArray = root["Objects"]?.jsonArray ?: return null
            val list = mutableListOf<FuelQuoteItem>()
            var newestModifiedMs = 0L

            for (elem in objects) {
                val obj = elem.jsonObject
                val status = obj["Status"]?.jsonPrimitive?.contentOrNull
                if (status != null && !status.equals("Published", ignoreCase = true)) continue
                val title = obj["Title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val alias = obj["Alias"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val z1 = obj["Zone1Price"]?.jsonPrimitive?.longOrNull
                    ?: obj["Zone1Price"]?.jsonPrimitive?.doubleOrNull?.roundToLong()
                    ?: continue
                val z2 = obj["Zone2Price"]?.jsonPrimitive?.longOrNull
                    ?: obj["Zone2Price"]?.jsonPrimitive?.doubleOrNull?.roundToLong()
                    ?: z1
                if (z1 !in MIN_FUEL_VND..MAX_FUEL_VND) continue

                val lastModRaw = obj["LastModified"]?.jsonPrimitive?.contentOrNull
                val modMs = parseIsoTimestampUtc(lastModRaw)
                if (modMs > newestModifiedMs) newestModifiedMs = modMs

                val mapped = classifyFuelProduct(rawName = title, z1 = z1, z2 = z2, alias = alias) ?: continue
                if (list.none { it.id == mapped.id }) {
                    list += mapped
                }
            }
            if (list.isEmpty()) null else FuelFetchResult(
                quotes = sortCanonicalFuelOrder(list),
                sourceLabel = "Petrolimex",
                effectiveEpochMs = newestModifiedMs
            )
        }.getOrNull()

        internal fun parseTopiFuelHtml(html: String): FuelFetchResult? = runCatching {
            val plxItems = mutableListOf<FuelQuoteItem>()
            val deltaByProductId = mutableMapOf<String, Pair<Long, Long>>() // id -> (price, signedDelta)
            var foundTable = false

            SafeRegex.forEachMatch(HTML_TABLE_REGEX, html) { tm ->
                foundTable = true
                val tableHtml = SafeRegex.group(tm, 1)
                val isDeltaTable = tableHtml.contains("Điều chỉnh", ignoreCase = true) ||
                    tableHtml.contains("tăng/giảm", ignoreCase = true)
                SafeRegex.forEachMatch(HTML_TR_REGEX, tableHtml) { m ->
                    val cells = ArrayList<String>(4)
                    SafeRegex.forEachMatch(HTML_CELL_REGEX, SafeRegex.group(m, 1)) { c ->
                        cells += WHITESPACE_REGEX.replace(
                            HTML_TAG_STRIP_REGEX.replace(SafeRegex.group(c, 1), ""),
                            " "
                        ).trim()
                    }
                    if (cells.size < 3) return@forEachMatch
                    val name = cells[0]
                    val col1 = parseDigitsLong(cells[1]) ?: return@forEachMatch
                    if (col1 !in MIN_FUEL_VND..MAX_FUEL_VND) return@forEachMatch

                    if (isDeltaTable) {
                        val delta = parseSignedVndDelta(cells[2])
                        val mapped = classifyFuelProduct(name, col1, col1) ?: return@forEachMatch
                        if (delta != null) {
                            deltaByProductId[mapped.id] = col1 to delta
                        }
                    } else {
                        val col2 = parseDigitsLong(cells[2]) ?: col1
                        val mapped = classifyFuelProduct(name, col1, col2) ?: return@forEachMatch
                        if (plxItems.none { it.id == mapped.id }) {
                            plxItems += mapped
                        }
                    }
                }
            }

            if (!foundTable) return null

            // If table 1 wasn't found, build from delta table directly
            if (plxItems.isEmpty() && deltaByProductId.isNotEmpty()) {
                for ((id, pair) in deltaByProductId) {
                    val fallback = classifyFuelProduct(id, pair.first, pair.first, alias = id)
                    if (fallback != null) plxItems += fallback.copy(changeZone1Vnd = pair.second)
                }
            }

            if (plxItems.isEmpty()) return null
            val enriched = plxItems.map { item ->
                val d = deltaByProductId[item.id]
                if (d != null && abs(d.first - item.zone1Vnd) <= 50L) {
                    item.copy(changeZone1Vnd = d.second)
                } else {
                    item
                }
            }
            FuelFetchResult(
                quotes = sortCanonicalFuelOrder(enriched),
                sourceLabel = "Petrolimex · PVOIL"
            )
        }.getOrNull()

        internal fun arbitrateFuelCandidates(
            officialPlx: FuelFetchResult?,
            topi: FuelFetchResult?,
            webgia: FuelFetchResult?,
            nowMs: Long
        ): FuelFetchResult? {
            fun ron95Price(res: FuelFetchResult?): Long? =
                res?.quotes?.firstOrNull { it.id == "RON95_III" }?.zone1Vnd
                    ?: res?.quotes?.firstOrNull { it.id == "RON95_V" }?.zone1Vnd

            fun enrichWithDeltas(primary: FuelFetchResult, donor: FuelFetchResult?): FuelFetchResult {
                if (donor == null) return primary
                val donorMap = donor.quotes.associateBy { it.id }
                val merged = primary.quotes.map { q ->
                    val d = donorMap[q.id]
                    if (q.changeZone1Vnd == 0L && d != null && d.changeZone1Vnd != 0L && abs(d.zone1Vnd - q.zone1Vnd) <= 50L) {
                        q.copy(changeZone1Vnd = d.changeZone1Vnd)
                    } else {
                        q
                    }
                }
                return primary.copy(quotes = merged)
            }

            val plxPrice = ron95Price(officialPlx)
            val topiPrice = ron95Price(topi)
            val webgiaPrice = ron95Price(webgia)

            if (officialPlx != null && plxPrice != null) {
                val plxIsFresh = officialPlx.effectiveEpochMs > 0L &&
                    (nowMs - officialPlx.effectiveEpochMs) in -3_600_000L..FUEL_FRESH_OFFICIAL_MAX_AGE_MS
                val plxMatchesAnyAggregator = (topiPrice != null && topiPrice == plxPrice) ||
                    (webgiaPrice != null && webgiaPrice == plxPrice)
                val aggregatorsAgreeOnDifferentPrice = topiPrice != null &&
                    webgiaPrice != null &&
                    topiPrice == webgiaPrice &&
                    topiPrice != plxPrice

                // Only override official Petrolimex CMS if its LastModified is stale (> 8 days) AND 2 independent aggregators agree on a new price!
                if (!plxIsFresh && !plxMatchesAnyAggregator && aggregatorsAgreeOnDifferentPrice) {
                    return enrichWithDeltas(topi!!, webgia)
                }
                return enrichWithDeltas(officialPlx, topi)
            }

            // Fallback when official Petrolimex CMS is unreachable:
            if (topi != null && webgia != null) {
                return enrichWithDeltas(topi, webgia)
            }
            return topi ?: webgia
        }

        internal fun parseWebGiaPetrolimexHtml(html: String): FuelFetchResult? = runCatching {
            val list = mutableListOf<FuelQuoteItem>()
            SafeRegex.forEachMatch(HTML_TR_REGEX, html) { m ->
                val cells = ArrayList<String>(4)
                SafeRegex.forEachMatch(HTML_CELL_REGEX, SafeRegex.group(m, 1)) { c ->
                    cells += WHITESPACE_REGEX.replace(
                        HTML_TAG_STRIP_REGEX.replace(SafeRegex.group(c, 1), ""),
                        " "
                    ).trim()
                }
                if (cells.size < 3) return@forEachMatch
                val name = cells[0]
                val z1 = parseDigitsLong(cells[1]) ?: return@forEachMatch
                val z2 = parseDigitsLong(cells[2]) ?: z1
                if (z1 !in MIN_FUEL_VND..MAX_FUEL_VND) return@forEachMatch

                val mapped = classifyFuelProduct(name, z1, z2) ?: return@forEachMatch
                if (list.none { it.id == mapped.id }) {
                    list += mapped
                }
            }
            if (list.isEmpty()) null else FuelFetchResult(sortCanonicalFuelOrder(list), "Petrolimex")
        }.getOrNull()

        private val FUEL_ORDER = mapOf(
            "RON95_III" to 0,
            "RON95_V" to 1,
            "E5_RON92" to 2,
            "DO_005S" to 3,
            "DO_0001S" to 4,
            "KEROSENE" to 5
        )

        private fun sortCanonicalFuelOrder(items: List<FuelQuoteItem>): List<FuelQuoteItem> =
            items.sortedBy { FUEL_ORDER[it.id] ?: 99 }

        private fun classifyFuelProduct(
            rawName: String,
            z1: Long,
            z2: Long,
            alias: String = ""
        ): FuelQuoteItem? {
            val lower = rawName.lowercase(Locale.ROOT)
            val aliasLower = alias.lowercase(Locale.ROOT)
            val isE10 = lower.contains("e10") || aliasLower.contains("e10")

            return when {
                aliasLower == "e10-ron-95-v" || aliasLower == "ron-95-v" || aliasLower == "ron95_v" ||
                    (lower.contains("ron 95") && (lower.contains("mức 5") || lower.contains("-v") || lower.contains("v "))) ->
                    FuelQuoteItem("RON95_V", if (isE10) "Xăng E10 RON 95-V" else "Xăng RON 95-V", if (isE10) "E10 95-V" else "RON 95-V", z1, z2)

                aliasLower == "e10-ron-95-iii" || aliasLower == "ron-95-iii" || aliasLower == "ron95_iii" ||
                    lower.contains("ron 95") ->
                    FuelQuoteItem("RON95_III", if (isE10) "Xăng E10 RON 95-III" else "Xăng RON 95-III", if (isE10) "E10 95-III" else "RON 95", z1, z2)

                aliasLower.contains("e5-ron-92") || aliasLower == "e5_ron92" ||
                    lower.contains("e5") || lower.contains("ron 92") ->
                    FuelQuoteItem("E5_RON92", "Xăng E5 RON 92", "XĂNG E5", z1, z2)

                aliasLower.contains("do-0001s") || aliasLower == "do_0001s" ||
                    ((lower.contains("do ") || lower.contains("do-") || lower.contains("diesel")) && (lower.contains("0,001") || lower.contains("0.001") || lower.contains("0001"))) ->
                    FuelQuoteItem("DO_0001S", "Dầu Diesel 0.001S-V", "DẦU DO", z1, z2)

                aliasLower.contains("do-005s") || aliasLower == "do_005s" ||
                    lower.contains("do ") || lower.contains("do-") || lower.contains("diesel") ->
                    FuelQuoteItem("DO_005S", "Dầu Diesel 0.05S", "DẦU DO", z1, z2)

                aliasLower.contains("dau-hoa") || aliasLower == "kerosene" ||
                    lower.contains("dầu hỏa") || lower.contains("dau hoa") ->
                    FuelQuoteItem("KEROSENE", "Dầu hỏa", "DẦU HỎA", z1, z2)

                else -> null
            }
        }

        private fun parseSignedVndDelta(raw: String): Long? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val sign = when {
                trimmed.contains("-") || trimmed.contains("▼") || trimmed.contains("giảm", ignoreCase = true) -> -1L
                trimmed.contains("+") || trimmed.contains("▲") || trimmed.contains("tăng", ignoreCase = true) -> 1L
                else -> 0L
            }
            if (sign == 0L && (trimmed == "0" || trimmed.contains("giữ nguyên", ignoreCase = true) || trimmed == "-")) {
                return 0L
            }
            val digits = trimmed.filter { it.isDigit() }
            val mag = digits.toLongOrNull() ?: return null
            if (mag > 25_000L) return null
            return if (sign < 0L) -mag else mag
        }

        private fun parseIsoTimestampUtc(raw: String?): Long {
            if (raw.isNullOrBlank()) return 0L
            // Handles "2026-12-17T07:52:21.056Z" or "2026-12-17T07:52:21Z" on Android API 24+
            val clean = raw.trim()
            val noMillis = ISO_MILLIS_Z_REGEX.replace(clean, "Z")
            val formats = arrayOf("yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ssX")
            for (pat in formats) {
                val parsed = runCatching {
                    SimpleDateFormat(pat, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }.parse(noMillis)?.time
                }.getOrNull()
                if (parsed != null && parsed > 0L) return parsed
            }
            return 0L
        }

        private fun parseDigitsLong(raw: String): Long? {
            val withoutCents = CENTS_SUFFIX_REGEX.replace(raw.trim(), "")
            val digits = withoutCents.filter { it.isDigit() }
            return digits.takeIf { it.isNotEmpty() }?.toLongOrNull()
        }

        private fun parseDecimalVnd(raw: String?): Long? {
            if (raw.isNullOrBlank() || raw == "-") return null
            // Vietcombank XML uses US format "25,820.00"
            val normalized = raw.trim().replace(",", "")
            return normalized.toDoubleOrNull()?.roundToLong()
        }

        private fun normalizeToPerLuongVnd(raw: Long): Long? {
            val candidate = when {
                raw in MIN_GOLD_PER_LUONG_VND..MAX_GOLD_PER_LUONG_VND -> raw
                // đồng/chỉ (e.g. 13_200_000) -> x10 = đồng/lượng
                raw in 3_000_000L..50_000_000L -> raw * 10L
                // nghìn/lượng (e.g. 132_000 on 24h.com.vn) -> x1000 = đồng/lượng
                raw in 30_000L..500_000L -> raw * 1_000L
                // nghìn/chỉ (e.g. 13_200) -> x10_000 = đồng/lượng
                raw in 3_000L..50_000L -> raw * 10_000L
                else -> return null
            }
            return candidate.takeIf { it in MIN_GOLD_PER_LUONG_VND..MAX_GOLD_PER_LUONG_VND }
        }
    }

    private fun formatTimestampVi(epochMs: Long, nowMs: Long): String {
        val calThen = Calendar.getInstance(vnTz).apply { timeInMillis = epochMs }
        val calNow = Calendar.getInstance(vnTz).apply { timeInMillis = nowMs }
        val hhmm = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = vnTz }.format(Date(epochMs))
        val sameDay = calThen.get(Calendar.YEAR) == calNow.get(Calendar.YEAR) &&
            calThen.get(Calendar.DAY_OF_YEAR) == calNow.get(Calendar.DAY_OF_YEAR)
        return if (sameDay) {
            "$hhmm hôm nay"
        } else {
            val ddmm = SimpleDateFormat("dd/MM", Locale.US).apply { timeZone = vnTz }.format(Date(epochMs))
            "$hhmm ngày $ddmm"
        }
    }
}
