package com.bmkf.tv.data.daily

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.Request
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.storage.LocalStorage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

@Immutable
@Serializable
data class VietnamCity(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double
)

@Immutable
@Serializable
data class WeatherDailyItem(
    val isoDate: String,
    val dayLabel: String,
    val dateShort: String,
    val weatherCode: Int,
    val minTempC: Int,
    val maxTempC: Int,
    val rainChancePct: Int
)

@Immutable
@Serializable
data class WeatherSnapshot(
    val cityId: String = "hanoi",
    val cityName: String = "Hà Nội",
    val tempC: Int = 0,
    val feelsLikeC: Int = 0,
    val humidityPct: Int = 0,
    val windKmh: Int = 0,
    val weatherCode: Int = 0,
    val daily: List<WeatherDailyItem> = emptyList(),
    val updatedEpochMs: Long = 0L
) {
    val hasData: Boolean
        get() = updatedEpochMs > 0L && daily.isNotEmpty()
}

@Immutable
data class WeatherUiState(
    val snapshot: WeatherSnapshot = WeatherSnapshot(),
    val isRefreshing: Boolean = false,
    val errorHint: String? = null
) {
    val homePillLabel: String
        get() = "THỜI TIẾT · ${snapshot.cityName.uppercase(Locale.ROOT)}"

    val homePillValue: String
        get() = if (snapshot.hasData) {
            "${snapshot.tempC}°C · ${WeatherForecastRepository.shortConditionVi(snapshot.weatherCode)}"
        } else {
            "Đang cập nhật"
        }
}

enum class WeatherIconKind {
    SUNNY,
    PARTLY_CLOUDY,
    CLOUDY,
    FOG,
    RAIN,
    STORM
}

/**
 * Zero-API-key Vietnam 5-Day Weather Forecast Repository powered by Open-Meteo (`Asia/Ho_Chi_Minh`).
 * - Bounded 32 KB response read, zero `Regex.findAll()`, runs strictly on `Dispatchers.IO`.
 * - Caches last verified forecast + user-selected Vietnamese city in `LocalStorage` for 0ms cold boot.
 */
class WeatherForecastRepository(
    private val storage: LocalStorage
) {
    private val refreshMutex = Mutex()
    private val _state = MutableStateFlow(WeatherUiState(snapshot = loadPersistedSnapshot()))
    val state: StateFlow<WeatherUiState> = _state.asStateFlow()

    private val periodicStarted = AtomicBoolean(false)
    @Volatile
    private var backgroundScope: CoroutineScope? = null

    fun currentCity(): VietnamCity {
        val savedId = storage.loadWeatherCityId() ?: _state.value.snapshot.cityId
        return CITIES.firstOrNull { it.id == savedId } ?: CITIES.first()
    }

    fun startPeriodicRefresh(scope: CoroutineScope, initialDelayMs: Long = 7_500L) {
        backgroundScope = scope
        if (!periodicStarted.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            delay(initialDelayMs)
            runCatching { refreshIfStale(force = false) }
            while (isActive) {
                delay(45 * 60_000L)
                runCatching { refreshIfStale(force = false) }
            }
        }
    }

    /** Fires a refresh on the app-lifetime scope so closing the Weather dialog never leaves isRefreshing stuck. */
    fun triggerRefresh(force: Boolean = true) {
        if (_state.value.isRefreshing) return
        val scope = backgroundScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch(Dispatchers.IO) {
            runCatching { refreshIfStale(force = force) }
        }
    }

    /** Switches city on the app-lifetime scope; ignored while a fetch is already in flight to prevent queued clicks. */
    fun triggerStepCity(delta: Int) {
        if (_state.value.isRefreshing) return
        val scope = backgroundScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch(Dispatchers.IO) {
            runCatching { stepCityAndRefresh(delta) }
        }
    }

    suspend fun selectCityAndRefresh(city: VietnamCity) {
        refreshIfStale(force = true, overrideCity = city, persistCityOnSuccess = true)
    }

    suspend fun stepCityAndRefresh(delta: Int) {
        val cur = currentCity()
        val idx = CITIES.indexOfFirst { it.id == cur.id }.takeIf { it >= 0 } ?: 0
        val next = CITIES[(idx + delta + CITIES.size) % CITIES.size]
        selectCityAndRefresh(next)
    }

    suspend fun refreshIfStale(
        force: Boolean = false,
        overrideCity: VietnamCity? = null,
        persistCityOnSuccess: Boolean = false
    ) = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val city = overrideCity ?: currentCity()
            val cur = _state.value
            val ageMs = System.currentTimeMillis() - cur.snapshot.updatedEpochMs
            if (!force && cur.snapshot.hasData && cur.snapshot.cityId == city.id && ageMs < TTL_MS) {
                return@withLock
            }
            _state.value = cur.copy(isRefreshing = true, errorHint = null)

            try {
                val url = buildForecastUrl(city)
                val body = runCatching { fetchBounded(url, MAX_RESPONSE_BYTES) }.getOrNull()
                val parsed = body?.let { parseOpenMeteoJson(it, city, System.currentTimeMillis()) }

                if (parsed != null) {
                    if (persistCityOnSuccess || overrideCity != null) {
                        storage.saveWeatherCityId(city.id)
                    }
                    savePersistedSnapshot(parsed)
                    _state.value = WeatherUiState(snapshot = parsed, isRefreshing = false, errorHint = null)
                } else {
                    val hint = if (cur.snapshot.hasData) {
                        "Tạm chưa tải được ${city.name} (đang giữ dự báo gần nhất)."
                    } else {
                        "Chưa tải được thời tiết — kiểm tra mạng rồi bấm Cập nhật."
                    }
                    _state.value = cur.copy(isRefreshing = false, errorHint = hint)
                }
            } finally {
                if (_state.value.isRefreshing) {
                    _state.value = _state.value.copy(isRefreshing = false)
                }
            }
        }
    }

    private fun fetchBounded(url: String, maxBytes: Int): String? {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        HttpClient.okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val stream = resp.body?.byteStream() ?: return null
            val buf = ByteArray(maxBytes)
            var total = 0
            while (total < maxBytes) {
                val r = stream.read(buf, total, maxBytes - total)
                if (r <= 0) break
                total += r
            }
            return String(buf, 0, total, Charsets.UTF_8)
        }
    }

    private fun loadPersistedSnapshot(): WeatherSnapshot {
        val raw = storage.loadWeatherCacheJson() ?: return WeatherSnapshot()
        return runCatching { HttpClient.json.decodeFromString<WeatherSnapshot>(raw) }
            .getOrDefault(WeatherSnapshot())
    }

    private fun savePersistedSnapshot(snapshot: WeatherSnapshot) {
        runCatching {
            storage.saveWeatherCacheJson(HttpClient.json.encodeToString(snapshot))
        }
    }

    companion object {
        private val VN_TZ: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        private const val TTL_MS = 30L * 60_000L
        private const val MAX_RESPONSE_BYTES = 32 * 1024

        val CITIES: List<VietnamCity> = listOf(
            VietnamCity("hanoi", "Hà Nội", 21.0285, 105.8542),
            VietnamCity("hcm", "TP.HCM", 10.8231, 106.6297),
            VietnamCity("danang", "Đà Nẵng", 16.0544, 108.2022),
            VietnamCity("haiphong", "Hải Phòng", 20.8449, 106.6881),
            VietnamCity("nghean", "Nghệ An", 18.6796, 105.6813),
            VietnamCity("thanhhoa", "Thanh Hóa", 19.8067, 105.7852),
            VietnamCity("hue", "Huế", 16.4637, 107.5909),
            VietnamCity("nhatrang", "Nha Trang", 12.2388, 109.1967),
            VietnamCity("dalat", "Đà Lạt", 11.9404, 108.4583),
            VietnamCity("cantho", "Cần Thơ", 10.0452, 105.7469)
        )

        fun buildForecastUrl(city: VietnamCity): String =
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=${city.lat}&longitude=${city.lon}" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&timezone=Asia%2FHo_Chi_Minh&forecast_days=5"

        fun iconKindFor(code: Int): WeatherIconKind = when (code) {
            0 -> WeatherIconKind.SUNNY
            1, 2 -> WeatherIconKind.PARTLY_CLOUDY
            3 -> WeatherIconKind.CLOUDY
            45, 48 -> WeatherIconKind.FOG
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> WeatherIconKind.RAIN
            95, 96, 99 -> WeatherIconKind.STORM
            else -> WeatherIconKind.CLOUDY
        }

        fun shortConditionVi(code: Int): String = when (code) {
            0 -> "Nắng đẹp"
            1 -> "Nắng nhẹ"
            2 -> "Ít mây"
            3 -> "Nhiều mây"
            45, 48 -> "Sương mù"
            51, 53, 55, 56, 57 -> "Mưa phùn"
            61 -> "Mưa nhẹ"
            63 -> "Mưa vừa"
            65, 66, 67 -> "Mưa to"
            80, 81 -> "Mưa rào"
            82 -> "Mưa lớn"
            95, 96, 99 -> "Mưa dông"
            else -> "Có mây"
        }

        fun longConditionVi(code: Int): String = when (code) {
            0 -> "Trời quang, nắng đẹp"
            1 -> "Ít mây, nắng nhẹ"
            2 -> "Có mây rải rác"
            3 -> "Trời nhiều mây"
            45, 48 -> "Có sương mù"
            51, 53, 55 -> "Mưa phùn nhẹ"
            61 -> "Mưa nhẹ rải rác"
            63 -> "Trời mưa vừa"
            65 -> "Trời mưa to"
            80, 81 -> "Có mưa rào"
            82 -> "Mưa rào lớn"
            95, 96, 99 -> "Có mưa dông"
            else -> "Trời nhiều mây"
        }

        fun formatUpdatedTime(epochMs: Long): String {
            if (epochMs <= 0L) return ""
            val fmt = SimpleDateFormat("HH:mm dd/MM", Locale.US)
            fmt.timeZone = VN_TZ
            return fmt.format(Date(epochMs))
        }

        fun parseOpenMeteoJson(
            rawJson: String,
            city: VietnamCity,
            nowEpochMs: Long
        ): WeatherSnapshot? = runCatching {
            val root = HttpClient.json.parseToJsonElement(rawJson) as? JsonObject ?: return@runCatching null
            val current = root["current"] as? JsonObject ?: return@runCatching null
            val daily = root["daily"] as? JsonObject ?: return@runCatching null

            val temp = (current["temperature_2m"] as? JsonPrimitive)?.doubleOrNull?.roundToInt()
                ?: return@runCatching null
            val feels = (current["apparent_temperature"] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: temp
            val hum = (current["relative_humidity_2m"] as? JsonPrimitive)?.intOrNull ?: 0
            val wind = (current["wind_speed_10m"] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: 0
            val wCode = (current["weather_code"] as? JsonPrimitive)?.intOrNull ?: 3

            val times = (daily["time"] as? JsonArray).orEmpty()
            val codes = (daily["weather_code"] as? JsonArray).orEmpty()
            val maxs = (daily["temperature_2m_max"] as? JsonArray).orEmpty()
            val mins = (daily["temperature_2m_min"] as? JsonArray).orEmpty()
            val rains = (daily["precipitation_probability_max"] as? JsonArray).orEmpty()

            val count = minOf(times.size, codes.size, maxs.size, mins.size, 5)
            if (count <= 0) return@runCatching null

            val days = ArrayList<WeatherDailyItem>(count)
            for (i in 0 until count) {
                val iso = (times[i] as? JsonPrimitive)?.content ?: continue
                val (dayLbl, shortDate) = formatDailyLabels(iso, i)
                days += WeatherDailyItem(
                    isoDate = iso,
                    dayLabel = dayLbl,
                    dateShort = shortDate,
                    weatherCode = (codes[i] as? JsonPrimitive)?.intOrNull ?: 3,
                    minTempC = (mins[i] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: temp,
                    maxTempC = (maxs[i] as? JsonPrimitive)?.doubleOrNull?.roundToInt() ?: temp,
                    rainChancePct = (rains.getOrNull(i) as? JsonPrimitive)?.intOrNull ?: 0
                )
            }
            if (days.isEmpty()) return@runCatching null

            WeatherSnapshot(
                cityId = city.id,
                cityName = city.name,
                tempC = temp,
                feelsLikeC = feels,
                humidityPct = hum.coerceIn(0, 100),
                windKmh = wind.coerceAtLeast(0),
                weatherCode = wCode,
                daily = days,
                updatedEpochMs = nowEpochMs
            )
        }.getOrNull()

        private fun formatDailyLabels(isoDate: String, index: Int): Pair<String, String> {
            val parts = isoDate.split('-')
            val shortDate = if (parts.size == 3) "${parts[2]}/${parts[1]}" else isoDate
            val dayLbl = when (index) {
                0 -> "Hôm nay"
                1 -> "Ngày mai"
                else -> {
                    val cal = Calendar.getInstance(VN_TZ)
                    if (parts.size == 3) {
                        val y = parts[0].toIntOrNull()
                        val m = parts[1].toIntOrNull()
                        val d = parts[2].toIntOrNull()
                        if (y != null && m != null && d != null) {
                            cal.set(y, m - 1, d, 12, 0, 0)
                            when (cal.get(Calendar.DAY_OF_WEEK)) {
                                Calendar.SUNDAY -> "Chủ Nhật"
                                Calendar.MONDAY -> "Thứ Hai"
                                Calendar.TUESDAY -> "Thứ Ba"
                                Calendar.WEDNESDAY -> "Thứ Tư"
                                Calendar.THURSDAY -> "Thứ Năm"
                                Calendar.FRIDAY -> "Thứ Sáu"
                                Calendar.SATURDAY -> "Thứ Bảy"
                                else -> shortDate
                            }
                        } else shortDate
                    } else shortDate
                }
            }
            return dayLbl to shortDate
        }
    }
}
