package com.bmkf.tv.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.BuildConfig
import com.bmkf.tv.data.model.AiDubbingMode
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.VideoUpscaleMode
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.network.SourceCircuitState
import com.bmkf.tv.data.network.SourceDirectorySync
import com.bmkf.tv.data.source.AdultContentFilter
import com.bmkf.tv.data.update.OtaPhase
import com.bmkf.tv.ui.components.CloudWatchSyncDialog
import com.bmkf.tv.ui.components.NetworkDiagnosticsDialog
import com.bmkf.tv.ui.components.ParentalPinDialog
import com.bmkf.tv.ui.components.ParentalPinMode
import com.bmkf.tv.ui.components.SourceBadge
import com.bmkf.tv.ui.components.TvCacheCleaner
import com.bmkf.tv.ui.components.TvConfirmDialog
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.components.tvFocusScale
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.TvTypography
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val SettingsRailShape = RoundedCornerShape(16.dp)
private val SettingsRailItemShape = RoundedCornerShape(10.dp)
private val SettingsHeaderShape = RoundedCornerShape(13.dp)
private val SettingsRowShape = RoundedCornerShape(14.dp)
private val SettingsValuePillShape = RoundedCornerShape(50)
private val SettingsRailBg = Color(0xFF0E111A)
private val SettingsHeaderBg = Color(0xFF10141F)

private val UNIFIED_SUBTITLE_SCALES = listOf(
    0.85f to "Nhỏ (85%)",
    1.0f to "Chuẩn (100%)",
    1.25f to "Lớn (125%)",
    1.5f to "Rất lớn (150%)"
)

private enum class TvSettingsGroup(
    val title: String,
    val description: String
) {
    PLAYBACK(
        "Phát hình & Âm thanh",
        "Nâng nét Video AI 1080p/2K, khung hình, tăng rõ lời thoại DSP và khởi chạy nhanh"
    ),
    SUBTITLE(
        "Phụ đề & AI Dịch",
        "Phụ đề Tiếng Việt mặc định, AI tự dịch khi thiếu Sub Việt và kích thước chữ"
    ),
    SOURCES(
        "Nguồn phát & Mạng CDN",
        "Đo tốc độ 10+ nguồn CDN từ trạm Note 8 24/7, tự chuyển server khi nghẽn & quản lý 7 nguồn"
    ),
    FAMILY(
        "Gia đình & Khóa 18+",
        "Thanh Lịch Âm · Giá Vàng · USD · Xăng Dầu trên Trang chủ và bảo vệ Khóa 18+ bằng PIN 4 số"
    ),
    SYNC_REMOTE(
        "Đồng bộ & Điều khiển QR",
        "Mã 6 số đồng bộ đa thiết bị (TV ↔ CarHub VF5) và quét QR điều khiển / bắn link từ điện thoại"
    ),
    SYSTEM_OTA(
        "Hệ thống & Cập nhật OTA",
        "Cập nhật tự động từ xa OTA, dọn bộ nhớ đệm ảnh & danh mục và khôi phục gốc an toàn"
    )
}

private data class TvSettingItemSpec(
    val key: String,
    val title: String,
    val subtitle: String,
    val valueLabel: String,
    val isHighlighted: Boolean?,
    val sourceBadge: SourceId? = null,
    val onActivate: () -> Unit
)

/**
 * Unified 2-Column tvOS 18 Settings Screen (`BMKF TV` × `BMK TV Home`):
 * - Fixed 236dp Left Category Rail (6 clear functional groups, 170ms focus dwell, BACK from right pane returns to rail).
 * - Spacious ~660dp Right Pane with crisp 15sp titles + 2-line 12.5sp Vietnamese subtitles (ZERO truncated descriptions!).
 */
@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    app: BmkfTvApp,
    gridState: LazyGridState,
    contentFocusRequester: FocusRequester,
    onOpenVoice: (() -> Unit)? = null,
    onOpenFamilyGlance: (() -> Unit)? = null,
    onInvalidateCaches: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storage = app.storage
    val settings by storage.settings.collectAsState()
    val allChannels by app.liveTvRepository.allChannels.collectAsState()
    val speedSnap by MovieSpeedRegistry.snapshot.collectAsState()
    val sourceHealth by app.repository.sourceHealth.collectAsState()
    val lanUrl by app.lanBridgeUrl.collectAsState()
    val cloudConnected by app.cloudRemoteConnected.collectAsState()
    val otaPhase by app.updateManager.phase.collectAsState()
    val otaRelease by app.updateManager.availableRelease.collectAsState()

    var selectedCategoryIdx by remember { mutableIntStateOf(0) }
    val safeCatIdx = selectedCategoryIdx.coerceIn(0, TvSettingsGroup.entries.lastIndex)
    val activeCategory = TvSettingsGroup.entries[safeCatIdx]
    val paneListStates = remember { List(TvSettingsGroup.entries.size) { LazyListState() } }
    val activeListState = paneListStates[safeCatIdx]

    var rightPaneHasFocus by remember { mutableStateOf(false) }
    var isSyncingDomains by remember { mutableStateOf(false) }
    var showDiagnosticsModal by remember { mutableStateOf(false) }
    var showCloudWatchSyncModal by remember { mutableStateOf(false) }
    var confirmResetDefaults by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var activePinModalMode by remember { mutableStateOf<ParentalPinMode?>(null) }

    val rightPaneFocusRequester = remember { FocusRequester() }

    LaunchedEffect(statusBanner) {
        if (statusBanner != null) {
            delay(3600L)
            statusBanner = null
        }
    }

    BackHandler(enabled = rightPaneHasFocus) {
        runCatching { contentFocusRequester.requestFocus() }
    }

    val subtitleScaleLabel = remember(settings.subtitleTextScale) {
        UNIFIED_SUBTITLE_SCALES.minByOrNull { abs(it.first - settings.subtitleTextScale) }?.second ?: "Chuẩn (100%)"
    }
    val healthySourceCount = remember(sourceHealth) {
        SourceId.entries.count { sourceHealth[it]?.state != SourceCircuitState.OPEN }
    }
    val lastSyncStr = remember(settings.lastSourceSyncEpochMs) {
        if (settings.lastSourceSyncEpochMs > 0L) {
            SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(Date(settings.lastSourceSyncEpochMs))
        } else "Chưa đồng bộ"
    }

    val rowsForCategory: List<TvSettingItemSpec> = when (activeCategory) {
        TvSettingsGroup.PLAYBACK -> listOf(
            TvSettingItemSpec(
                key = "video_upscale",
                title = "Làm nét hình ảnh Video & Thể thao",
                subtitle = "Tăng độ sắc nét cho phim HD, kênh truyền hình và bóng đá trực tiếp.",
                valueLabel = settings.defaultUpscaleMode.label,
                isHighlighted = settings.defaultUpscaleMode != VideoUpscaleMode.OFF,
                onActivate = {
                    storage.updateSettings { it.copy(defaultUpscaleMode = it.defaultUpscaleMode.next()) }
                }
            ),
            TvSettingItemSpec(
                key = "video_scale",
                title = "Tỉ lệ khung hình mặc định",
                subtitle = "Chế độ khung hình khi mở video (Tự động, Gốc, Đầy 16:9 hoặc Phóng đầy màn).",
                valueLabel = settings.defaultScaleMode.label,
                isHighlighted = null,
                onActivate = {
                    storage.updateSettings { it.copy(defaultScaleMode = it.defaultScaleMode.next()) }
                }
            ),
            TvSettingItemSpec(
                key = "dialogue_boost",
                title = "Tăng rõ lời thoại ban đêm",
                subtitle = "Giúp nghe rõ giọng nhân vật khi mở âm lượng nhỏ hoặc nhạc nền quá lớn.",
                valueLabel = settings.defaultDialogueBoostMode.pillLabel,
                isHighlighted = settings.defaultDialogueBoostMode.targetGainMb > 0,
                onActivate = {
                    storage.updateSettings { it.copy(defaultDialogueBoostMode = it.defaultDialogueBoostMode.next()) }
                }
            ),
            TvSettingItemSpec(
                key = "safe_color",
                title = "Chống sai màu tím / xanh Dolby Vision",
                subtitle = "Tự động chuyển sang luồng HDR10/SDR chuẩn trên đầu TV không hỗ trợ DV Profile 5.",
                valueLabel = if (settings.safeColorMode) "Đang bật" else "Đã tắt",
                isHighlighted = settings.safeColorMode,
                onActivate = {
                    storage.updateSettings { it.copy(safeColorMode = !it.safeColorMode) }
                }
            ),
            TvSettingItemSpec(
                key = "auto_play_next",
                title = "Tự phát tập tiếp theo",
                subtitle = "Đếm ngược 5 giây cuối tập và tự chuyển sang tập kế tiếp khi xem phim bộ dài tập.",
                valueLabel = if (settings.autoPlayNext) "Đang bật" else "Đã tắt",
                isHighlighted = settings.autoPlayNext,
                onActivate = {
                    storage.updateSettings { it.copy(autoPlayNext = !it.autoPlayNext) }
                }
            ),
            TvSettingItemSpec(
                key = "auto_start_livetv",
                title = "Tự mở Truyền hình khi khởi động ứng dụng",
                subtitle = "Vào thẳng kênh Truyền hình đang xem gần nhất ngay khi mở BMKF TV (tiện cho ông bà).",
                valueLabel = if (settings.autoStartLiveTv) "Đang bật" else "Đã tắt",
                isHighlighted = settings.autoStartLiveTv,
                onActivate = {
                    storage.updateSettings { it.copy(autoStartLiveTv = !it.autoStartLiveTv) }
                }
            )
        )

        TvSettingsGroup.SUBTITLE -> listOf(
            TvSettingItemSpec(
                key = "sub_default",
                title = "Bật phụ đề Tiếng Việt mặc định",
                subtitle = "Tự động hiển thị phụ đề Tiếng Việt (.vtt / .srt) ngay khi mở phim mà không cần nạp lại video.",
                valueLabel = if (settings.subtitleEnabled) "Đang bật" else "Đã tắt",
                isHighlighted = settings.subtitleEnabled,
                onActivate = {
                    storage.updateSettings { it.copy(subtitleEnabled = !it.subtitleEnabled) }
                }
            ),
            TvSettingItemSpec(
                key = "ai_vietsub",
                title = "AI tự dịch khi thiếu Phụ đề Việt",
                subtitle = "Tự tìm phụ đề Anh/Trung/Hàn và dịch cuốn chiếu sang Tiếng Việt mượt mà ngay khi đang phát.",
                valueLabel = if (settings.aiAutoTranslateSubtitles) "Đang bật" else "Đã tắt",
                isHighlighted = settings.aiAutoTranslateSubtitles,
                onActivate = {
                    storage.updateSettings { it.copy(aiAutoTranslateSubtitles = !it.aiAutoTranslateSubtitles) }
                }
            ),
            TvSettingItemSpec(
                key = "ai_dubbing_mode",
                title = "Thuyết minh AI tự động cho Phim",
                subtitle = "Tự đọc lời thoại Tiếng Việt qua Note 8 Dubbing LAN (giọng Nam, Nữ hoặc 2 giọng phân vai) + dự phòng TTS.",
                valueLabel = settings.defaultAiDubbingMode.label,
                isHighlighted = settings.defaultAiDubbingMode != AiDubbingMode.OFF,
                onActivate = {
                    storage.updateSettings { it.copy(defaultAiDubbingMode = it.defaultAiDubbingMode.next()) }
                }
            ),
            TvSettingItemSpec(
                key = "ai_dubbing_duck",
                title = "Âm lượng phim gốc khi thuyết minh",
                subtitle = "Độ hạ tiếng nền gốc mỗi khi giọng đọc thuyết minh vang lên (tự tăng lại mượt sau khi ngắt câu).",
                valueLabel = settings.aiDubbingDuckLevel.label,
                isHighlighted = null,
                onActivate = {
                    storage.updateSettings { it.copy(aiDubbingDuckLevel = it.aiDubbingDuckLevel.next()) }
                }
            ),
            TvSettingItemSpec(
                key = "sub_scale",
                title = "Kích thước chữ phụ đề trên TV",
                subtitle = "Nhấn OK hoặc phím Phải để chuyển cỡ chữ phụ đề phù hợp khoảng cách ngồi xem 3 mét.",
                valueLabel = subtitleScaleLabel,
                isHighlighted = null,
                onActivate = {
                    val curIdx = UNIFIED_SUBTITLE_SCALES.indexOfFirst {
                        abs(it.first - settings.subtitleTextScale) < 0.06f
                    }.takeIf { it >= 0 } ?: 1
                    val nextScale = UNIFIED_SUBTITLE_SCALES[(curIdx + 1) % UNIFIED_SUBTITLE_SCALES.size].first
                    storage.updateSettings { it.copy(subtitleTextScale = nextScale) }
                }
            )
        )

        TvSettingsGroup.SOURCES -> buildList {
            add(
                TvSettingItemSpec(
                    key = "network_diag",
                    title = "Chẩn đoán Mạng & 10+ Nguồn CDN ($healthySourceCount/${SourceId.entries.size} khỏe)",
                    subtitle = "Đo băng thông Mbps trực tiếp từ TV, kiểm tra 7 nguồn phim, 5 đài BLV và hạ tầng Truyền hình.",
                    valueLabel = "Mở bảng đo",
                    isHighlighted = true,
                    onActivate = { showDiagnosticsModal = true }
                )
            )
            add(
                TvSettingItemSpec(
                    key = "sync_domains_now",
                    title = "Đồng bộ danh bạ tên miền ngay",
                    subtitle = "Cập nhật gần nhất: $lastSyncStr · Làm mới địa chỉ máy chủ Phim, Truyền hình & Thể thao.",
                    valueLabel = if (isSyncingDomains) "Đang đồng bộ…" else "Đồng bộ ngay",
                    isHighlighted = null,
                    onActivate = {
                        if (!isSyncingDomains) {
                            isSyncingDomains = true
                            statusBanner = "Đang đồng bộ danh bạ nguồn phát & danh sách lọc 18+…"
                            scope.launch {
                                val res = runCatching { SourceDirectorySync.syncNow(storage, ignoreToggle = true) }.getOrNull()
                                val latest = storage.settings.value
                                runCatching {
                                    AdultContentFilter.syncRemoteAdultSlugs(latest.kkPhimBaseUrl, latest.k20ManifestUrl)
                                }
                                app.repository.resetSourceHealth()
                                onInvalidateCaches()
                                isSyncingDomains = false
                                statusBanner = if (res != null) {
                                    "Đã cập nhật ${res.healthyCount}/${res.totalCount} nguồn khỏe mạnh!"
                                } else {
                                    "Đã làm mới bộ đếm sức khỏe toàn bộ nguồn."
                                }
                            }
                        }
                    }
                )
            )
            add(
                TvSettingItemSpec(
                    key = "auto_switch_lag",
                    title = "Tự chuyển Server khi mạng nghẽn",
                    subtitle = "Tự nhảy sang máy chủ nhanh kế tiếp (giữ nguyên đúng phút đang xem) nếu video xoay quá 8 giây.",
                    valueLabel = if (settings.autoSwitchOnLag) "Đang bật" else "Đã tắt",
                    isHighlighted = settings.autoSwitchOnLag,
                    onActivate = {
                        storage.updateSettings { it.copy(autoSwitchOnLag = !it.autoSwitchOnLag) }
                    }
                )
            )
            add(
                TvSettingItemSpec(
                    key = "auto_sync_domains",
                    title = "Tự cập nhật tên miền mới 24/7",
                    subtitle = "Tự động đồng bộ ngầm tên miền mới mỗi 15 phút mà người dùng không bao giờ phải chỉnh tay.",
                    valueLabel = if (settings.autoSyncSourceDomains) "Đang bật" else "Đã tắt",
                    isHighlighted = settings.autoSyncSourceDomains,
                    onActivate = {
                        storage.updateSettings { it.copy(autoSyncSourceDomains = !it.autoSyncSourceDomains) }
                    }
                )
            )
            val curatedCount = allChannels.count { !it.isDuplicateContent }
            add(
                TvSettingItemSpec(
                    key = "vmttv_dedup",
                    title = "Chế độ danh sách kênh Truyền hình",
                    subtitle = "Lọc gọn $curatedCount kênh chính thống gộp sẵn luồng dự phòng, hoặc hiện toàn bộ ${allChannels.size} mục thô.",
                    valueLabel = if (settings.showAllVmttvChannels) "Hiện đủ ${allChannels.size}" else "Lọc gọn chuẩn",
                    isHighlighted = !settings.showAllVmttvChannels,
                    onActivate = {
                        storage.updateSettings { it.copy(showAllVmttvChannels = !it.showAllVmttvChannels) }
                    }
                )
            )
            SourceId.entries.forEach { source ->
                val enabled = source in settings.enabledSources
                val mbps = MovieSpeedRegistry.measuredMbpsLabel(source)
                add(
                    TvSettingItemSpec(
                        key = "src_${source.name}",
                        title = if (mbps != null) "${source.displayName}  ·  $mbps" else source.displayName,
                        subtitle = source.description,
                        valueLabel = if (enabled) "Đang bật" else "Đã tắt",
                        isHighlighted = enabled,
                        sourceBadge = source,
                        onActivate = {
                            storage.updateSettings { current ->
                                val next = current.enabledSources.toMutableSet()
                                if (enabled && next.size > 1) next.remove(source) else next.add(source)
                                current.copy(enabledSources = next)
                            }
                            onInvalidateCaches()
                        }
                    )
                )
            }
        }

        TvSettingsGroup.FAMILY -> {
            val hasPin = settings.parentalPinHash.isNotEmpty()
            listOf(
                TvSettingItemSpec(
                    key = "open_family_daily_now",
                    title = "Xem Bảng Lịch Âm · Giá Vàng · USD · Xăng Dầu",
                    subtitle = "Mở ngay bảng chữ lớn xem Lịch Âm dương, đếm ngược Rằm/Mùng 1, Vàng SJC, USD Vietcombank & Xăng dầu.",
                    valueLabel = "Mở bảng",
                    isHighlighted = true,
                    onActivate = { onOpenFamilyGlance?.invoke() }
                ),
                TvSettingItemSpec(
                    key = "show_family_glance",
                    title = "Hiện Thanh Tiện Ích Gia Đình trên Trang chủ",
                    subtitle = "Hiển thị nhanh Lịch Âm, Giá Vàng, Tỷ giá USD và Giá Xăng ngay dưới khung Tiêu điểm Trang chủ.",
                    valueLabel = if (settings.showFamilyGlanceBar) "Đang bật" else "Đã tắt",
                    isHighlighted = settings.showFamilyGlanceBar,
                    onActivate = {
                        storage.updateSettings { it.copy(showFamilyGlanceBar = !it.showFamilyGlanceBar) }
                    }
                ),
                TvSettingItemSpec(
                    key = "pref_gold_home",
                    title = "Loại Vàng hiển thị ngoài Trang chủ",
                    subtitle = "Chọn loại vàng ưu tiên trên thanh Trang chủ (trong bảng chi tiết vẫn hiển thị đủ SJC và Nhẫn 9999).",
                    valueLabel = settings.preferredGoldHomeType.label,
                    isHighlighted = null,
                    onActivate = {
                        storage.updateSettings { it.copy(preferredGoldHomeType = it.preferredGoldHomeType.next()) }
                    }
                ),
                TvSettingItemSpec(
                    key = "pref_fuel_home",
                    title = "Loại Xăng / Dầu hiển thị ngoài Trang chủ",
                    subtitle = "Chọn mặt hàng nhiên liệu Petrolimex hiển thị nhanh ngoài Trang chủ.",
                    valueLabel = settings.preferredFuelHomeType.label,
                    isHighlighted = null,
                    onActivate = {
                        storage.updateSettings { it.copy(preferredFuelHomeType = it.preferredFuelHomeType.next()) }
                    }
                ),
                TvSettingItemSpec(
                    key = "family_lock",
                    title = "Chế độ Gia đình · Ẩn nội dung 18+",
                    subtitle = when {
                        settings.hideAdultContent && hasPin ->
                            "Đang ẩn phim & kênh 18+ đa tầng và khóa bằng PIN 4 số · Nhấn OK nhập mã PIN nếu muốn mở tạm."
                        settings.hideAdultContent ->
                            "Đang ẩn phim & kênh 18+ đa tầng · Nhấn OK đặt mã PIN 4 số phụ huynh trước khi mở."
                        else ->
                            "Đang mở tạm 18+ cho phiên này (tự động khóa lại khi tắt app) · Nhấn OK để khóa lại ngay."
                    },
                    valueLabel = if (settings.hideAdultContent) "Đang khóa" else "Đang mở",
                    isHighlighted = settings.hideAdultContent,
                    onActivate = {
                        if (!settings.hideAdultContent) {
                            storage.updateSettings { it.copy(hideAdultContent = true) }
                            onInvalidateCaches()
                            statusBanner = "Đã bật lại Chế độ Gia đình và ẩn toàn bộ nội dung 18+."
                        } else if (hasPin) {
                            activePinModalMode = ParentalPinMode.UNLOCK_ADULT
                        } else {
                            activePinModalMode = ParentalPinMode.SETUP_AND_UNLOCK
                        }
                    }
                ),
                TvSettingItemSpec(
                    key = "parental_pin",
                    title = if (hasPin) "Đổi mật khẩu Khóa Trẻ Em (PIN 4 số)" else "Đặt mật khẩu Khóa Trẻ Em (PIN 4 số)",
                    subtitle = if (hasPin) {
                        "Mật khẩu 4 số đang bảo vệ cài đặt 18+ (vẫn giữ an toàn kể cả khi khôi phục gốc)."
                    } else {
                        "Tạo mật khẩu 4 chữ số để ngăn trẻ em tự tắt bộ lọc Gia đình."
                    },
                    valueLabel = if (hasPin) "Đổi mã PIN" else "Đặt mã PIN",
                    isHighlighted = if (hasPin) true else null,
                    onActivate = {
                        activePinModalMode = if (hasPin) ParentalPinMode.CHANGE_PIN else ParentalPinMode.SETUP_ONLY
                    }
                )
            )
        }

        TvSettingsGroup.SYNC_REMOTE -> {
            val hasCode = settings.watchSyncCode.isNotBlank()
            listOf(
                TvSettingItemSpec(
                    key = "cloud_watch_sync",
                    title = "Đồng bộ Đám mây Đa Thiết Bị (Mã 6 số)",
                    subtitle = if (hasCode) {
                        "Đang gắn mã ${settings.watchSyncCode} · Đồng bộ phút xem dở, phim lưu & kênh TV giữa các TV và CarHub VF5."
                    } else {
                        "Dùng chung 1 mã 6 số giữa BMKF TV, BMK TV Home và màn hình xe CarHub VF5 để xem tiếp đúng giây."
                    },
                    valueLabel = if (hasCode) "Mã ${settings.watchSyncCode}" else "Thiết lập",
                    isHighlighted = if (hasCode) true else null,
                    onActivate = { showCloudWatchSyncModal = true }
                ),
                TvSettingItemSpec(
                    key = "qr_remote_bridge",
                    title = "Điều khiển Giọng nói, Gõ phím & Bắn Link qua QR",
                    subtitle = when {
                        !settings.lanVoiceBridgeEnabled -> "Đang tắt cầu nối điện thoại (chỉ dùng Micro trên điều khiển TV)."
                        cloudConnected -> "Sẵn sàng quét QR bằng iPhone/Android để nói tiếng Việt, gõ tìm kiếm & bắn link .M3U8."
                        else -> "Đang mở cầu nối mạng nội bộ Wi-Fi (${lanUrl ?: "cổng 8788"})."
                    },
                    valueLabel = if (settings.lanVoiceBridgeEnabled) "Đang bật" else "Đã tắt",
                    isHighlighted = settings.lanVoiceBridgeEnabled,
                    onActivate = {
                        val next = !settings.lanVoiceBridgeEnabled
                        storage.updateSettings { it.copy(lanVoiceBridgeEnabled = next) }
                        app.syncLanVoiceBridgeState(next)
                    }
                ),
                TvSettingItemSpec(
                    key = "open_voice_qr_now",
                    title = "Mở bảng Giọng nói & Mã QR Điện thoại",
                    subtitle = "Hiển thị ngay mã QR trên màn hình để kết nối iPhone / Android hoặc ra lệnh bằng giọng nói.",
                    valueLabel = "Mở ngay",
                    isHighlighted = null,
                    onActivate = { onOpenVoice?.invoke() }
                )
            )
        }

        TvSettingsGroup.SYSTEM_OTA -> listOf(
            TvSettingItemSpec(
                key = "check_ota_now",
                title = "Kiểm tra & Cập nhật phiên bản mới (OTA)",
                subtitle = "Phiên bản hiện tại: BMKF TV v${BuildConfig.VERSION_NAME} (mã ${BuildConfig.VERSION_CODE}) · Quét máy chủ OTA toàn cầu.",
                valueLabel = when {
                    otaPhase is OtaPhase.Checking -> "Đang quét…"
                    otaRelease != null -> "Tải v${otaRelease?.versionName}"
                    else -> "Kiểm tra ngay"
                },
                isHighlighted = if (otaRelease != null) true else null,
                onActivate = {
                    val rel = otaRelease
                    if (rel != null) {
                        app.updateManager.startDownloadAndAutoInstall(rel)
                    } else {
                        statusBanner = null
                        app.updateManager.checkForUpdate(manual = true)
                    }
                }
            ),
            TvSettingItemSpec(
                key = "auto_ota",
                title = "Tự động cập nhật từ xa khi mở ứng dụng",
                subtitle = "Tự động kiểm tra, tải sẵn và thông báo bản nâng cấp BMKF TV mới nhất cho bạn bè & gia đình.",
                valueLabel = if (settings.autoUpdateApp) "Đang bật" else "Đã tắt",
                isHighlighted = settings.autoUpdateApp,
                onActivate = {
                    storage.updateSettings { it.copy(autoUpdateApp = !it.autoUpdateApp, skippedUpdateVersionCode = 0) }
                }
            ),
            TvSettingItemSpec(
                key = "clean_cache",
                title = "Dọn bộ nhớ đệm ảnh & danh mục",
                subtitle = "Giải phóng RAM & bộ nhớ lưu trữ tạm trên đầu TV mà không làm mất lịch sử xem hay phim đã lưu.",
                valueLabel = "Dọn ngay",
                isHighlighted = null,
                onActivate = {
                    scope.launch {
                        val freedMb = TvCacheCleaner.cleanAllCaches(context, onInvalidateCaches)
                        statusBanner = String.format(
                            Locale.US,
                            "Đã giải phóng %.1f MB bộ nhớ đệm ảnh & danh mục trên TV.",
                            freedMb
                        )
                    }
                }
            ),
            TvSettingItemSpec(
                key = "reset_defaults",
                title = "Khôi phục cấu hình nguồn phát mặc định",
                subtitle = "Đặt lại tên miền & cài đặt trình phát về mặc định (giữ nguyên mã PIN Khóa Trẻ Em & phim đã lưu).",
                valueLabel = "Đặt lại",
                isHighlighted = false,
                onActivate = { confirmResetDefaults = true }
            )
        )
    }

    val effectiveBanner = statusBanner ?: when (val p = otaPhase) {
        is OtaPhase.UpToDate ->
            "Bạn đang sử dụng bản mới nhất BMKF TV v${p.versionName} (mã ${p.versionCode})."
        is OtaPhase.Failed -> p.message
        else -> null
    }

    val listSpec = rememberGentleBringIntoViewSpec(topMargin = 14.dp, bottomMargin = 20.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(start = 26.dp, end = 26.dp, top = 56.dp, bottom = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(236.dp)
                    .fillMaxHeight()
                    .clip(SettingsRailShape)
                    .background(SettingsRailBg)
                    .border(0.75.dp, CinemaGlassRim, SettingsRailShape)
                    .padding(horizontal = 10.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Cài đặt hệ thống",
                        color = Color.White,
                        fontSize = 17.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                    Spacer(Modifier.height(4.dp))

                    TvSettingsGroup.entries.forEachIndexed { idx, cat ->
                        val interaction = remember { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        val selected = idx == safeCatIdx

                        LaunchedEffect(focused, idx, safeCatIdx) {
                            if (focused && idx != safeCatIdx) {
                                delay(170L)
                                selectedCategoryIdx = idx
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .then(if (selected) Modifier.focusRequester(contentFocusRequester) else Modifier)
                                .focusProperties { right = rightPaneFocusRequester }
                                .clip(SettingsRailItemShape)
                                .background(
                                    when {
                                        focused -> Color.White
                                        selected -> CinemaGlassActive
                                        else -> Color.Transparent
                                    }
                                )
                                .border(
                                    width = if (selected && !focused) 1.dp else 0.dp,
                                    color = if (selected && !focused) CinemaActiveRim else Color.Transparent,
                                    shape = SettingsRailItemShape
                                )
                                .clickable(interactionSource = interaction, indication = null) {
                                    selectedCategoryIdx = idx
                                    scope.launch {
                                        delay(40L)
                                        runCatching { rightPaneFocusRequester.requestFocus() }
                                    }
                                }
                                .padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selected && !focused) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(15.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White)
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = cat.title,
                                color = when {
                                    focused -> CinemaBackground
                                    selected -> Color.White
                                    else -> CinemaTextSecondary
                                },
                                fontSize = TvTypography.CardTitle,
                                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(
                        text = "BMKF TV v${BuildConfig.VERSION_NAME}",
                        color = CinemaTextSecondary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$healthySourceCount/${SourceId.entries.size} nguồn CDN sẵn sàng",
                        color = CinemaLiveGreen,
                        fontSize = 12.sp
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SettingsHeaderShape)
                        .background(SettingsHeaderBg)
                        .border(0.75.dp, CinemaGlassRim, SettingsHeaderShape)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeCategory.title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = if (rightPaneHasFocus) "OK / → Thay đổi  ·  ← / BACK Đổi mục" else "OK / → Vào tùy chỉnh",
                            color = CinemaTextMuted,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = effectiveBanner ?: activeCategory.description,
                        color = when {
                            effectiveBanner != null && otaPhase is OtaPhase.Failed && statusBanner == null -> CinemaLiveRed
                            effectiveBanner != null -> CinemaLiveGreen
                            else -> CinemaTextSecondary
                        },
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(10.dp))

                CompositionLocalProvider(LocalBringIntoViewSpec provides listSpec) {
                    LazyColumn(
                        state = activeListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(rightPaneFocusRequester)
                            .focusGroup()
                            .onFocusChanged { rightPaneHasFocus = it.hasFocus },
                        contentPadding = PaddingValues(top = 2.dp, bottom = 20.dp, start = 2.dp, end = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        itemsIndexed(
                            items = rowsForCategory,
                            key = { _, item -> "${activeCategory.name}_${item.key}" },
                            contentType = { _, _ -> "tvos_setting_row" }
                        ) { _, spec ->
                            TvosTwoLineSettingRow(
                                spec = spec,
                                railFocusRequester = contentFocusRequester
                            )
                        }
                    }
                }
            }
        }

        if (confirmResetDefaults) {
            TvConfirmDialog(
                title = "Khôi phục cấu hình gốc?",
                message = "Các tùy chỉnh trình phát và tên miền nguồn sẽ về mặc định. Mã PIN Khóa Trẻ Em, phim đã lưu và mã đồng bộ gia đình vẫn được giữ nguyên.",
                confirmLabel = "Khôi phục gốc",
                destructive = true,
                onConfirm = {
                    confirmResetDefaults = false
                    storage.resetSettings()
                    app.repository.resetSourceHealth()
                    onInvalidateCaches()
                    statusBanner = "Đã khôi phục cấu hình nguồn phát mặc định (Khóa Trẻ Em vẫn giữ an toàn)."
                },
                onDismiss = { confirmResetDefaults = false }
            )
        }

        activePinModalMode?.let { pinMode ->
            ParentalPinDialog(
                mode = pinMode,
                currentPinHash = settings.parentalPinHash,
                onPinUnlocked = {
                    activePinModalMode = null
                    storage.updateSettings { it.copy(hideAdultContent = false) }
                    onInvalidateCaches()
                    statusBanner = "Đã mở khóa nội dung 18+ cho phiên xem hiện tại (tự khóa lại khi tắt app)."
                },
                onPinUpdated = { newHash, unlockAfterSetup ->
                    activePinModalMode = null
                    storage.updateSettings {
                        it.copy(
                            parentalPinHash = newHash,
                            hideAdultContent = !unlockAfterSetup
                        )
                    }
                    onInvalidateCaches()
                    statusBanner = if (unlockAfterSetup) {
                        "Đã lưu mã PIN Khóa Trẻ Em và mở khóa nội dung 18+ cho phiên hiện tại."
                    } else {
                        "Đã lưu mã PIN Khóa Trẻ Em (4 số). Cài đặt 18+ đã được khóa an toàn."
                    }
                },
                onDismiss = { activePinModalMode = null }
            )
        }

        if (showCloudWatchSyncModal) {
            CloudWatchSyncDialog(
                storage = storage,
                appLabel = "BMKF TV",
                onSyncedSummary = { msg -> statusBanner = msg },
                onDismiss = { showCloudWatchSyncModal = false }
            )
        }

        if (showDiagnosticsModal) {
            NetworkDiagnosticsDialog(
                storage = storage,
                sourceHealth = sourceHealth,
                onInvalidateCaches = onInvalidateCaches,
                onStatusMessage = { msg -> statusBanner = msg },
                onDismiss = { showDiagnosticsModal = false }
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvosTwoLineSettingRow(
    spec: TvSettingItemSpec,
    railFocusRequester: FocusRequester
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    val pillBg = when {
        focused -> Color.White
        else -> Color.White.copy(alpha = 0.07f)
    }
    val pillText = when {
        focused -> CinemaBackground
        spec.isHighlighted == false -> CinemaTextMuted
        else -> CinemaTextPrimary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties { left = railFocusRequester }
            .onPreviewKeyEvent { ev ->
                val nk = ev.nativeKeyEvent
                if (nk.action == KeyEvent.ACTION_DOWN && nk.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && nk.repeatCount == 0) {
                    spec.onActivate()
                    true
                } else false
            }
            .tvFocusScale(focused = focused, focusedScale = 1.015f, durationMillis = 85)
            .clip(SettingsRowShape)
            .background(if (focused) CinemaSurfaceFocused else CinemaSurface)
            .border(
                width = if (focused) 2.25.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = SettingsRowShape
            )
            .clickable(interactionSource = interaction, indication = null, onClick = spec.onActivate)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (spec.sourceBadge != null) {
                    SourceBadge(source = spec.sourceBadge, compact = true)
                }
                Text(
                    text = spec.title,
                    color = if (focused) Color.White else CinemaTextPrimary,
                    fontSize = TvTypography.SettingTitle,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = spec.subtitle,
                color = if (focused) CinemaTextSecondary else CinemaTextMuted,
                fontSize = TvTypography.SettingSubtitle,
                lineHeight = 16.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .clip(SettingsValuePillShape)
                .background(pillBg)
                .padding(horizontal = 13.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "${spec.valueLabel}  ▸",
                color = pillText,
                fontSize = 12.5.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}
