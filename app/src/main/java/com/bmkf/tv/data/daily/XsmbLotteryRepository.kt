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
import okhttp3.Request
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.storage.LocalStorage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
@Serializable
data class XsmbDayResult(
    val dateLabel: String,
    val weekdayLabel: String,
    val special: String,
    val first: String,
    val second: List<String>,
    val third: List<String>,
    val fourth: List<String>,
    val fifth: List<String>,
    val sixth: List<String>,
    val seventh: List<String>
) {
    val displayHeader: String
        get() = if (weekdayLabel.isNotBlank()) "$weekdayLabel · $dateLabel" else dateLabel

    val specialLastTwo: String
        get() = special.takeLast(2)

    val allPrizes: List<String>
        get() = buildList(27) {
            if (special.isNotBlank()) add(special)
            if (first.isNotBlank()) add(first)
            addAll(second)
            addAll(third)
            addAll(fourth)
            addAll(fifth)
            addAll(sixth)
            addAll(seventh)
        }

    /**
     * Traditional Vietnamese "Bảng Đầu Lô Tô (0 – 9)" computed cleanly from the 27 prize numbers:
     * groups all 2-digit endings by tens digit (0..9) in ascending order.
     */
    fun lotoByHead(): List<Pair<Int, List<String>>> {
        val buckets = Array(10) { ArrayList<String>(6) }
        for (raw in allPrizes) {
            val digits = raw.filter { it.isDigit() }
            if (digits.length >= 2) {
                val tail = digits.takeLast(2)
                val head = tail[0] - '0'
                if (head in 0..9) {
                    buckets[head].add(tail)
                }
            }
        }
        return (0..9).map { h -> h to buckets[h].sorted() }
    }
}

@Immutable
@Serializable
data class XsmbSnapshot(
    val days: List<XsmbDayResult> = emptyList(),
    val sourceLabel: String = "",
    val updatedEpochMs: Long = 0L
)

@Immutable
data class XsmbUiState(
    val days: List<XsmbDayResult> = emptyList(),
    val sourceLabel: String = "",
    val updatedEpochMs: Long = 0L,
    val isRefreshing: Boolean = false,
    val errorHint: String? = null,
    val homePillValue: String = "Xem KQ"
) {
    val latest: XsmbDayResult?
        get() = days.firstOrNull()
}

/**
 * Fault-isolated Northern Vietnam Lottery (XSMB) Repository:
 * - Primary: `xskt.com.vn/rss-feed/mien-bac-xsmb.rss` (~2 KB XML, 7 recent days)
 * - Fallback: `xosodaiphat.com/ket-qua-xo-so-mien-bac-xsmb.rss` (~2.5 KB XML, 7 recent days)
 * - Zero `Regex.findAll()` (Android 9/11 Native Heap safe), pure linear string parsing on `Dispatchers.IO`.
 * - Caches last verified snapshot in LocalStorage so Home glance & modal render in 0ms on cold boot.
 */
class XsmbLotteryRepository(
    private val storage: LocalStorage
) {
    private val refreshMutex = Mutex()
    private val _state = MutableStateFlow(buildUiState(loadPersistedSnapshot(), refreshing = false, errorHint = null))
    val state: StateFlow<XsmbUiState> = _state.asStateFlow()

    private val periodicStarted = AtomicBoolean(false)
    @Volatile
    private var backgroundScope: CoroutineScope? = null

    fun startPeriodicRefresh(scope: CoroutineScope, initialDelayMs: Long = 6_500L) {
        backgroundScope = scope
        if (!periodicStarted.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            delay(initialDelayMs)
            runCatching { refreshIfStale(force = false) }
            while (isActive) {
                delay(currentCadenceMs())
                runCatching { refreshIfStale(force = false) }
            }
        }
    }

    /** Fires a refresh on the app-lifetime scope so closing the XSMB dialog mid-fetch never strands isRefreshing=true. */
    fun triggerRefresh(force: Boolean = true) {
        if (_state.value.isRefreshing) return
        val scope = backgroundScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch(Dispatchers.IO) {
            runCatching { refreshIfStale(force = force) }
        }
    }

    suspend fun refreshIfStale(force: Boolean = false) = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val cur = _state.value
            val ageMs = System.currentTimeMillis() - cur.updatedEpochMs
            if (!force && cur.days.isNotEmpty() && ageMs < currentTtlMs()) {
                return@withLock
            }
            _state.value = cur.copy(isRefreshing = true, errorHint = null)

            try {
                var parsed: Pair<List<XsmbDayResult>, String>? = null
                for ((url, label) in SOURCES) {
                    val xml = runCatching { fetchText(url) }.getOrNull()
                    if (!xml.isNullOrBlank()) {
                        val days = parseRssXml(xml)
                        if (days.isNotEmpty()) {
                            parsed = days to label
                            break
                        }
                    }
                }

                if (parsed != null) {
                    val snap = XsmbSnapshot(
                        days = parsed.first,
                        sourceLabel = parsed.second,
                        updatedEpochMs = System.currentTimeMillis()
                    )
                    savePersistedSnapshot(snap)
                    _state.value = buildUiState(snap, refreshing = false, errorHint = null)
                } else {
                    val hint = if (cur.days.isEmpty()) {
                        "Chưa tải được kết quả XSMB — kiểm tra mạng rồi bấm Cập nhật."
                    } else {
                        "Tạm chưa cập nhật mới (đang giữ kết quả gần nhất)."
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

    private fun fetchText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 Chrome/124.0")
            .header("Accept", "application/rss+xml, application/xml, text/xml, */*")
            .build()
        HttpClient.okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val stream = resp.body?.byteStream() ?: return null
            val buf = ByteArray(MAX_RESPONSE_BYTES)
            var total = 0
            while (total < MAX_RESPONSE_BYTES) {
                val read = stream.read(buf, total, MAX_RESPONSE_BYTES - total)
                if (read <= 0) break
                total += read
            }
            return String(buf, 0, total, Charsets.UTF_8)
        }
    }

    private fun loadPersistedSnapshot(): XsmbSnapshot {
        val raw = storage.loadXsmbCacheJson() ?: return XsmbSnapshot()
        return runCatching { HttpClient.json.decodeFromString<XsmbSnapshot>(raw) }
            .getOrDefault(XsmbSnapshot())
    }

    private fun savePersistedSnapshot(snapshot: XsmbSnapshot) {
        runCatching {
            storage.saveXsmbCacheJson(HttpClient.json.encodeToString(snapshot))
        }
    }

    private fun buildUiState(
        snapshot: XsmbSnapshot,
        refreshing: Boolean,
        errorHint: String?
    ): XsmbUiState {
        val latest = snapshot.days.firstOrNull()
        val pill = if (latest != null && latest.special.isNotBlank()) {
            "ĐB ${latest.special}"
        } else {
            "Xem KQ"
        }
        return XsmbUiState(
            days = snapshot.days,
            sourceLabel = snapshot.sourceLabel,
            updatedEpochMs = snapshot.updatedEpochMs,
            isRefreshing = refreshing,
            errorHint = errorHint,
            homePillValue = pill
        )
    }

    private fun isVietnamDrawWindow(): Boolean {
        val cal = Calendar.getInstance(VN_TZ)
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        // XSMB draws daily at 18:15–18:35 VN time -> poll faster between 18:10 and 19:05
        return minutes in (18 * 60 + 10)..(19 * 60 + 5)
    }

    private fun currentTtlMs(): Long = if (isVietnamDrawWindow()) DRAW_WINDOW_TTL_MS else NORMAL_TTL_MS

    private fun currentCadenceMs(): Long {
        val cal = Calendar.getInstance(VN_TZ)
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return when {
            minutes in (18 * 60 + 10)..(19 * 60 + 5) -> 10 * 60_000L
            minutes in (17 * 60 + 25)..(18 * 60 + 9) -> ((18 * 60 + 16 - minutes).coerceAtLeast(2)) * 60_000L
            else -> 45 * 60_000L
        }
    }

    companion object {
        private val VN_TZ: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        private const val DRAW_WINDOW_TTL_MS = 10L * 60_000L
        private const val NORMAL_TTL_MS = 90L * 60_000L
        private const val MAX_DAYS = 7
        private const val MAX_RESPONSE_BYTES = 64 * 1024

        private val SOURCES = listOf(
            "https://xskt.com.vn/rss-feed/mien-bac-xsmb.rss" to "xskt.com.vn",
            "https://xosodaiphat.com/ket-qua-xo-so-mien-bac-xsmb.rss" to "xosodaiphat.com"
        )

        private val DATE_REGEX = Regex("""(\d{1,2}/\d{1,2}(?:/\d{2,4})?)""")
        private val WEEKDAY_PAREN_REGEX = Regex("""\(([^)]+)\)""")

        fun formatUpdatedTime(epochMs: Long): String {
            if (epochMs <= 0L) return ""
            val fmt = SimpleDateFormat("HH:mm dd/MM", Locale.US)
            fmt.timeZone = VN_TZ
            return fmt.format(Date(epochMs))
        }

        /**
         * Pure linear RSS `<item>` parser (zero `Regex.findAll()`) supporting both `xskt.com.vn`
         * (`ĐB: ...`, `1: ...`..`7: ...`) and `xosodaiphat.com` (`DB: ...`, `G.1: ...`..`G.7: ...`).
         */
        fun parseRssXml(xml: String): List<XsmbDayResult> {
            val out = ArrayList<XsmbDayResult>(MAX_DAYS)
            val seenDates = HashSet<String>()
            var pos = 0
            val len = xml.length
            while (pos < len && out.size < MAX_DAYS) {
                val itemStart = xml.indexOf("<item", pos, ignoreCase = true)
                if (itemStart < 0) break
                val itemEnd = xml.indexOf("</item>", itemStart, ignoreCase = true)
                if (itemEnd < 0) break
                val block = xml.substring(itemStart, itemEnd + 7)
                pos = itemEnd + 7

                val title = extractTagText(block, "title")
                val desc = extractTagText(block, "description")
                val parsed = parseItem(title, desc)
                if (parsed != null && seenDates.add(parsed.dateLabel)) {
                    out += parsed
                }
            }
            return out
        }

        private fun extractTagText(block: String, tag: String): String {
            val openIdx = block.indexOf("<$tag", ignoreCase = true)
            if (openIdx < 0) return ""
            val gtIdx = block.indexOf('>', openIdx)
            if (gtIdx < 0) return ""
            val closeIdx = block.indexOf("</$tag>", gtIdx + 1, ignoreCase = true)
            if (closeIdx < 0) return ""
            var raw = block.substring(gtIdx + 1, closeIdx).trim()
            if (raw.startsWith("<![CDATA[") && raw.endsWith("]]>")) {
                raw = raw.substring(9, raw.length - 3).trim()
            }
            return raw
                .replace("<br/>", "\n", ignoreCase = true)
                .replace("<br />", "\n", ignoreCase = true)
                .replace("<br>", "\n", ignoreCase = true)
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .trim()
        }

        private fun parseItem(title: String, description: String): XsmbDayResult? {
            if (description.isBlank()) return null
            val dateLabel = DATE_REGEX.find(title)?.groupValues?.get(1)?.trim().orEmpty()
                .ifBlank { "Gần nhất" }
            val rawWeekday = WEEKDAY_PAREN_REGEX.find(title)?.groupValues?.get(1)?.trim().orEmpty()
            val weekday = normalizeWeekday(rawWeekday)

            var special = ""
            var first = ""
            var second = emptyList<String>()
            var third = emptyList<String>()
            var fourth = emptyList<String>()
            var fifth = emptyList<String>()
            var sixth = emptyList<String>()
            var seventh = emptyList<String>()

            for (rawLine in description.lines()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                val colonIdx = line.indexOf(':')
                if (colonIdx <= 0) continue
                val keyRaw = line.substring(0, colonIdx).trim().uppercase(Locale.US)
                    .replace("Đ", "D")
                    .replace(".", "")
                    .replace(" ", "")
                val nums = extractNumbers(line.substring(colonIdx + 1))
                if (nums.isEmpty()) continue

                when (keyRaw) {
                    "DB", "GDB", "DACBIET" -> special = nums.first()
                    "1", "G1", "GI1" -> first = nums.first()
                    "2", "G2", "GI2" -> second = nums.take(2)
                    "3", "G3", "GI3" -> third = nums.take(6)
                    "4", "G4", "GI4" -> fourth = nums.take(4)
                    "5", "G5", "GI5" -> fifth = nums.take(6)
                    "6", "G6", "GI6" -> sixth = nums.take(3)
                    "7", "G7", "GI7" -> seventh = nums.take(4)
                }
            }

            if (special.length < 4 || first.length < 4 || seventh.size < 4) return null
            return XsmbDayResult(
                dateLabel = dateLabel,
                weekdayLabel = weekday,
                special = special,
                first = first,
                second = second,
                third = third,
                fourth = fourth,
                fifth = fifth,
                sixth = sixth,
                seventh = seventh
            )
        }

        private fun extractNumbers(raw: String): List<String> {
            val out = ArrayList<String>(6)
            val sb = StringBuilder(8)
            for (ch in raw) {
                if (ch.isDigit()) {
                    sb.append(ch)
                } else if (sb.isNotEmpty()) {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
            }
            if (sb.isNotEmpty()) out.add(sb.toString())
            return out
        }

        private fun normalizeWeekday(raw: String): String {
            val low = raw.trim().lowercase(Locale.US)
            return when {
                low.contains("chủ nhật") || low.contains("chu nhat") || low == "cn" -> "Chủ Nhật"
                low.contains("2") || low.contains("hai") -> "Thứ Hai"
                low.contains("3") || low.contains("ba") -> "Thứ Ba"
                low.contains("4") || low.contains("tư") || low.contains("tu") -> "Thứ Tư"
                low.contains("5") || low.contains("năm") || low.contains("nam") -> "Thứ Năm"
                low.contains("6") || low.contains("sáu") || low.contains("sau") -> "Thứ Sáu"
                low.contains("7") || low.contains("bảy") || low.contains("bay") -> "Thứ Bảy"
                else -> raw.trim()
            }
        }
    }
}
