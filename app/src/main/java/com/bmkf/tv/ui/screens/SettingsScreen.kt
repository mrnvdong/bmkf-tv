package com.bmkf.tv.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.Coil
import com.bmkf.tv.BmkfTvApp
import com.bmkf.tv.BuildConfig
import com.bmkf.tv.data.model.AppSettings
import com.bmkf.tv.data.model.SourceId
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
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvCacheCleaner
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SETTINGS_COLUMNS = 2
private val BentoCardShape = RoundedCornerShape(14.dp)
private val BentoValuePillShape = RoundedCornerShape(50)

private val SUBTITLE_SCALES = listOf(
    0.85f to "Nhỏ",
    1.0f to "Chuẩn",
    1.25f to "Lớn",
    1.5f to "Rất lớn"
)

@OptIn(ExperimentalFoundationApi::class, coil.annotation.ExperimentalCoilApi::class)
@Composable
fun SettingsScreen(
    app: BmkfTvApp,
    gridState: LazyGridState,
    contentFocusRequester: FocusRequester,
    onOpenVoice: (() -> Unit)? = null,
    onInvalidateCaches: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storage = app.storage
    val settings by storage.settings.collectAsState()
    val speedSnap by MovieSpeedRegistry.snapshot.collectAsState()
    val sourceHealth by app.repository.sourceHealth.collectAsState()
    val lanUrl by app.lanBridgeUrl.collectAsState()
    val cloudConnected by app.cloudRemoteConnected.collectAsState()
    val otaPhase by app.updateManager.phase.collectAsState()
    val otaRelease by app.updateManager.availableRelease.collectAsState()

    var isSyncing by remember { mutableStateOf(false) }
    var showSourceDiagnostics by remember { mutableStateOf(false) }
    var showDiagnosticsModal by remember { mutableStateOf(false) }
    var showCloudWatchSyncModal by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var activePinModalMode by remember { mutableStateOf<ParentalPinMode?>(null) }

    val gridSpec = rememberGentleBringIntoViewSpec(topMargin = 56.dp, bottomMargin = 32.dp)

    val subtitleLabel = remember(settings.subtitleTextScale) {
        SUBTITLE_SCALES.minByOrNull { kotlin.math.abs(it.first - settings.subtitleTextScale) }?.second ?: "Chuẩn"
    }

    val lastSyncText = remember(settings.lastSourceSyncEpochMs) {
        if (settings.lastSourceSyncEpochMs > 0L) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(settings.lastSourceSyncEpochMs))
        } else null
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides gridSpec) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(SETTINGS_COLUMNS),
            state = gridState,
            contentPadding = PaddingValues(top = 64.dp, start = 36.dp, end = 36.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaBackground)
        ) {
            // 1. Studio Header + Quick Actions + Live Note 8 Bandwidth Telemetry Strip
            item(span = { GridItemSpan(SETTINGS_COLUMNS) }, key = "settings_header") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Cài đặt  ·  BMKF TV v${BuildConfig.VERSION_NAME}",
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.4).sp
                            )
                            Text(
                                text = buildString {
                                    append("Đo băng thông tự động 24/7  ·  Đồng bộ tên miền thông minh")
                                    if (lastSyncText != null) append("  ·  Cập nhật lúc $lastSyncText")
                                },
                                color = CinemaTextMuted,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (onOpenVoice != null) {
                                TvActionButton(
                                    label = "Mic & QR",
                                    icon = Icons.Rounded.Mic,
                                    primary = false,
                                    onClick = onOpenVoice
                                )
                            }
                            TvActionButton(
                                label = when {
                                    otaPhase is OtaPhase.Checking -> "Đang kiểm tra…"
                                    otaRelease != null -> "Cập nhật v${otaRelease?.versionName}"
                                    else -> "Cập nhật bản mới"
                                },
                                icon = Icons.Rounded.SystemUpdateAlt,
                                primary = otaRelease != null,
                                onClick = {
                                    val rel = otaRelease
                                    if (rel != null) {
                                        app.updateManager.startDownloadAndAutoInstall(rel)
                                    } else {
                                        statusBanner = null
                                        app.updateManager.checkForUpdate(manual = true)
                                    }
                                }
                            )
                            TvActionButton(
                                label = if (isSyncing) "Đang đồng bộ…" else "Đồng bộ nguồn",
                                icon = Icons.Rounded.Sync,
                                primary = true,
                                onClick = {
                                    if (isSyncing) return@TvActionButton
                                    scope.launch {
                                        isSyncing = true
                                        val res = runCatching {
                                            SourceDirectorySync.syncNow(storage, ignoreToggle = true)
                                        }.getOrNull()
                                        val latest = storage.settings.value
                                        runCatching {
                                            AdultContentFilter.syncRemoteAdultSlugs(
                                                latest.kkPhimBaseUrl,
                                                latest.k20ManifestUrl
                                            )
                                        }
                                        app.repository.resetSourceHealth()
                                        onInvalidateCaches()
                                        isSyncing = false
                                        statusBanner = if (res != null) {
                                            "Đã đồng bộ ${res.healthyCount}/${res.totalCount} nguồn hoạt động tốt & làm mới danh sách kênh."
                                        } else {
                                            "Đã kiểm tra và làm mới bộ đệm nguồn phát."
                                        }
                                    }
                                }
                            )
                            TvActionButton(
                                label = "Dọn bộ đệm",
                                icon = Icons.Rounded.CleaningServices,
                                primary = false,
                                onClick = {
                                    scope.launch {
                                        val freedMb = TvCacheCleaner.cleanAllCaches(context, onInvalidateCaches)
                                        statusBanner = String.format(
                                            Locale.US,
                                            "Đã giải phóng %.1f MB bộ nhớ đệm ảnh & danh mục trên TV.",
                                            freedMb
                                        )
                                    }
                                }
                            )
                        }
                    }

                    val effectiveBanner = statusBanner ?: when (val p = otaPhase) {
                        is OtaPhase.UpToDate ->
                            "Bạn đang sử dụng bản mới nhất BMKF TV v${p.versionName} (mã ${p.versionCode})."
                        is OtaPhase.Failed ->
                            p.message
                        else -> null
                    }
                    effectiveBanner?.let { msg ->
                        Text(
                            text = msg,
                            color = if (otaPhase is OtaPhase.Failed && statusBanner == null) Color(0xFFFF6B6B) else CinemaLiveGreen,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Live Note 8 Speed Telemetry Strip (factual measured Mbps only)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(SourceId.entries, key = { "telemetry_${it.name}" }) { source ->
                            val enabled = source in settings.enabledSources
                            val metric = speedSnap.metrics[source]
                            val mbps = remember(speedSnap, source) { MovieSpeedRegistry.measuredMbpsLabel(source) }
                            val statusColor = when {
                                !enabled -> CinemaTextMuted
                                metric != null && !metric.ok -> CinemaGold
                                mbps != null -> CinemaLiveGreen
                                else -> CinemaTextSecondary
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .clip(BentoValuePillShape)
                                    .background(CinemaSurface)
                                    .border(1.dp, CinemaBorderSubtle, BentoValuePillShape)
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                SourceBadge(source = source, compact = true)
                                Text(
                                    text = when {
                                        !enabled -> "Tắt"
                                        metric != null && !metric.ok -> "Chậm"
                                        mbps != null -> mbps
                                        else -> "Sẵn sàng"
                                    },
                                    color = statusColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // 2. Section 1: Family Lock, Playback & Visual Quality (10 cards = 5 balanced rows)
            item(span = { GridItemSpan(SETTINGS_COLUMNS) }, key = "heading_playback") {
                BentoSectionHeading("Khóa Trẻ Em  ·  Trình phát & Phụ đề")
            }

            item(key = "opt_family_safe") {
                val hasPin = settings.parentalPinHash.isNotEmpty()
                SettingBentoCard(
                    title = "Chế độ Gia đình (Ẩn 18+)",
                    subtitle = when {
                        settings.hideAdultContent && hasPin ->
                            "Đang khóa bằng PIN 4 số · Nhấn OK nhập mật khẩu để mở"
                        settings.hideAdultContent ->
                            "Đang ẩn phim 18+ đa tầng · Nhấn OK đặt mã PIN phụ huynh"
                        else ->
                            "Đang mở 18+ · Nhấn OK khóa lại ngay (Tự khóa khi bật lại TV)"
                    },
                    valueLabel = if (settings.hideAdultContent) "Đang khóa" else "Đang mở",
                    isToggleOn = settings.hideAdultContent,
                    modifier = Modifier.focusRequester(contentFocusRequester),
                    onClick = {
                        if (!settings.hideAdultContent) {
                            // Instant 1-click re-lock without requiring PIN!
                            storage.updateSettings { it.copy(hideAdultContent = true) }
                            onInvalidateCaches()
                            statusBanner = "Đã bật lại Chế độ Gia đình và ẩn toàn bộ nội dung 18+."
                        } else if (hasPin) {
                            activePinModalMode = ParentalPinMode.UNLOCK_ADULT
                        } else {
                            activePinModalMode = ParentalPinMode.SETUP_AND_UNLOCK
                        }
                    }
                )
            }

            item(key = "opt_parental_pin") {
                val hasPin = settings.parentalPinHash.isNotEmpty()
                SettingBentoCard(
                    title = "Mật khẩu Khóa Trẻ Em (18+)",
                    subtitle = if (hasPin) {
                        "Đã bảo vệ bằng mã PIN 4 số · Nhấn OK để đổi mật khẩu"
                    } else {
                        "Chưa đặt mã · Nhấn OK tạo PIN 4 số chống trẻ em tự mở"
                    },
                    valueLabel = if (hasPin) "Đổi PIN" else "Đặt PIN",
                    isToggleOn = if (hasPin) true else null,
                    onClick = {
                        activePinModalMode = if (hasPin) {
                            ParentalPinMode.CHANGE_PIN
                        } else {
                            ParentalPinMode.SETUP_ONLY
                        }
                    }
                )
            }

            item(key = "opt_auto_switch_lag") {
                SettingBentoCard(
                    title = "Tự chuyển Server khi nghẽn",
                    subtitle = "Tự đổi sang luồng có Mbps cao hơn khi mạng đứng hình",
                    valueLabel = if (settings.autoSwitchOnLag) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.autoSwitchOnLag,
                    onClick = {
                        storage.updateSettings { it.copy(autoSwitchOnLag = !it.autoSwitchOnLag) }
                    }
                )
            }

            item(key = "opt_autoplay_next") {
                SettingBentoCard(
                    title = "Tự phát tập tiếp theo",
                    subtitle = "Đếm ngược 5 giây và tự chuyển tập kế tiếp khi hết tập",
                    valueLabel = if (settings.autoPlayNext) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.autoPlayNext,
                    onClick = {
                        storage.updateSettings { it.copy(autoPlayNext = !it.autoPlayNext) }
                    }
                )
            }

            item(key = "opt_subtitle_default") {
                SettingBentoCard(
                    title = "Phụ đề Tiếng Việt mặc định",
                    subtitle = "Tự nạp phụ đề Việt (.vtt / .srt) khi khởi chạy phim",
                    valueLabel = if (settings.subtitleEnabled) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.subtitleEnabled,
                    onClick = {
                        storage.updateSettings { it.copy(subtitleEnabled = !it.subtitleEnabled) }
                    }
                )
            }

            item(key = "opt_ai_auto_vietsub") {
                SettingBentoCard(
                    title = "AI tự dịch khi thiếu Sub Việt",
                    subtitle = "Tự tìm & dịch phụ đề nước ngoài sang Tiếng Việt bằng AI",
                    valueLabel = if (settings.aiAutoTranslateSubtitles) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.aiAutoTranslateSubtitles,
                    onClick = {
                        storage.updateSettings {
                            it.copy(aiAutoTranslateSubtitles = !it.aiAutoTranslateSubtitles)
                        }
                    }
                )
            }

            item(key = "opt_subtitle_scale") {
                SettingBentoCard(
                    title = "Cỡ chữ phụ đề",
                    subtitle = "Nhấn OK để chuyển kích thước chữ hiển thị trên TV",
                    valueLabel = subtitleLabel,
                    isToggleOn = null,
                    onClick = {
                        val curIdx = SUBTITLE_SCALES.indexOfFirst {
                            kotlin.math.abs(it.first - settings.subtitleTextScale) < 0.05f
                        }.takeIf { it >= 0 } ?: 1
                        val nextScale = SUBTITLE_SCALES[(curIdx + 1) % SUBTITLE_SCALES.size].first
                        storage.updateSettings { it.copy(subtitleTextScale = nextScale) }
                    }
                )
            }

            item(key = "opt_video_upscale") {
                SettingBentoCard(
                    title = "Nâng nét Video AI (Upscale)",
                    subtitle = "Áp dụng cho Phim, Truyền hình (Live TV) & Thể thao trực tiếp (720p → 1080p / 2K GPU CAS)",
                    valueLabel = settings.defaultUpscaleMode.label,
                    isToggleOn = settings.defaultUpscaleMode != com.bmkf.tv.data.model.VideoUpscaleMode.OFF,
                    onClick = {
                        storage.updateSettings { it.copy(defaultUpscaleMode = it.defaultUpscaleMode.next()) }
                    }
                )
            }

            item(key = "opt_video_scale") {
                SettingBentoCard(
                    title = "Tỉ lệ khung hình mặc định",
                    subtitle = "Chế độ khung hình khi mở trình phát ExoPlayer",
                    valueLabel = settings.defaultScaleMode.label,
                    isToggleOn = null,
                    onClick = {
                        storage.updateSettings { it.copy(defaultScaleMode = it.defaultScaleMode.next()) }
                    }
                )
            }

            item(key = "opt_safe_color") {
                SettingBentoCard(
                    title = "Chống sai màu Dolby Vision",
                    subtitle = "Tránh ám tím/xanh lá trên TV không giải mã DV Profile 5",
                    valueLabel = if (settings.safeColorMode) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.safeColorMode,
                    onClick = {
                        storage.updateSettings { it.copy(safeColorMode = !it.safeColorMode) }
                    }
                )
            }

            item(key = "opt_autostart_tv") {
                SettingBentoCard(
                    title = "Tự mở Truyền hình khi khởi động",
                    subtitle = "Vào thẳng kênh TV xem gần nhất khi bật BMKF TV (tiện cho ông bà)",
                    valueLabel = if (settings.autoStartLiveTv) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.autoStartLiveTv,
                    onClick = {
                        storage.updateSettings { it.copy(autoStartLiveTv = !it.autoStartLiveTv) }
                    }
                )
            }

            // 3. Section 2: OTA Update, Live TV & Multi-Source Content Providers
            item(span = { GridItemSpan(SETTINGS_COLUMNS) }, key = "heading_sources") {
                BentoSectionHeading(
                    "Cập nhật Tự động · Truyền hình & Nguồn nội dung (${settings.enabledSources.size}/${SourceId.entries.size} đang bật)"
                )
            }

            item(key = "opt_auto_update_ota") {
                SettingBentoCard(
                    title = "Tự động cập nhật từ xa (OTA)",
                    subtitle = "Tự quét, tải sẵn & cài bản BMKF TV mới nhất khi bật ứng dụng",
                    valueLabel = if (settings.autoUpdateApp) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.autoUpdateApp,
                    onClick = {
                        storage.updateSettings {
                            it.copy(
                                autoUpdateApp = !it.autoUpdateApp,
                                skippedUpdateVersionCode = 0
                            )
                        }
                    }
                )
            }

            item(key = "opt_auto_sync_domains") {
                SettingBentoCard(
                    title = "Tự cập nhật tên miền 24/7",
                    subtitle = "Đồng bộ tên miền Phim · Thể thao · Truyền hình mỗi 15 phút",
                    valueLabel = if (settings.autoSyncSourceDomains) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.autoSyncSourceDomains,
                    onClick = {
                        storage.updateSettings { it.copy(autoSyncSourceDomains = !it.autoSyncSourceDomains) }
                    }
                )
            }

            item(key = "opt_voice_qr_remote") {
                SettingBentoCard(
                    title = "Co-Pilot Chọn Phim & Bắn Link (QR)",
                    subtitle = when {
                        !settings.lanVoiceBridgeEnabled -> "Chỉ dùng Micro trên điều khiển Bluetooth TV"
                        cloudConnected -> "Quét QR chọn phim, bắn link .M3U8 & điều khiển giọng nói"
                        else -> "Chọn phim & bắn link qua Wi-Fi (${lanUrl ?: "cổng 8788"})"
                    },
                    valueLabel = if (settings.lanVoiceBridgeEnabled) "Đang bật" else "Đã tắt",
                    isToggleOn = settings.lanVoiceBridgeEnabled,
                    onClick = {
                        val next = !settings.lanVoiceBridgeEnabled
                        storage.updateSettings { it.copy(lanVoiceBridgeEnabled = next) }
                        app.syncLanVoiceBridgeState(next)
                    }
                )
            }

            item(key = "opt_cloud_watch_sync") {
                val hasCode = settings.watchSyncCode.isNotBlank()
                SettingBentoCard(
                    title = "Đồng bộ Đám mây Đa Thiết Bị (6 số)",
                    subtitle = if (hasCode) {
                        "Đang đồng bộ xem tiếp & yêu thích qua mã ${settings.watchSyncCode} (TV ↔ CarHub VF5)"
                    } else {
                        "Đồng bộ phút xem dở & kênh yêu thích giữa các TV và màn xe CarHub VF5"
                    },
                    valueLabel = if (hasCode) "Mã ${settings.watchSyncCode}" else "Thiết lập",
                    isToggleOn = if (hasCode) true else null,
                    onClick = { showCloudWatchSyncModal = true }
                )
            }

            item(key = "opt_default_dialogue_boost") {
                val boost = settings.defaultDialogueBoostMode
                SettingBentoCard(
                    title = "Tăng rõ lời thoại Ban đêm (DSP)",
                    subtitle = "Nâng dải âm giọng nói bằng chip âm thanh phần cứng (0% tải CPU)",
                    valueLabel = boost.pillLabel,
                    isToggleOn = boost.targetGainMb > 0,
                    onClick = {
                        storage.updateSettings { it.copy(defaultDialogueBoostMode = boost.next()) }
                    }
                )
            }

            item(key = "opt_source_diagnostics") {
                val healthyCount = remember(sourceHealth) {
                    SourceId.entries.count { sourceHealth[it]?.state != SourceCircuitState.OPEN }
                }
                SettingBentoCard(
                    title = "Chẩn đoán Mạng & 10+ Nguồn CDN ($healthyCount/${SourceId.entries.size})",
                    subtitle = "Đo tốc độ Mbps trực tiếp trên TV, kiểm tra 5 đài BLV & dọn bộ nhớ đệm 1 chạm",
                    valueLabel = "Mở bảng đo",
                    isToggleOn = true,
                    onClick = { showDiagnosticsModal = true }
                )
            }

            if (showSourceDiagnostics) {
                item(span = { GridItemSpan(SETTINGS_COLUMNS) }, key = "source_diagnostics_strip") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SourceId.entries, key = { "diag_${it.name}" }) { srcId ->
                            val snap = sourceHealth[srcId]
                            val speedMetric = speedSnap.metrics[srcId]
                            val measuredMbps = MovieSpeedRegistry.measuredMbpsLabel(srcId)
                            val accentColor = when {
                                snap?.state == SourceCircuitState.OPEN || speedMetric?.ok == false -> CinemaLiveRed
                                snap?.state == SourceCircuitState.DEGRADED || speedMetric?.tier == "slow" -> CinemaGold
                                else -> CinemaLiveGreen
                            }
                            val statusNote = when {
                                snap?.state == SourceCircuitState.OPEN -> "Tạm né"
                                speedMetric?.isMeasured == true && !speedMetric.ok -> "Lỗi CDN"
                                measuredMbps != null && (snap?.lastLatencyMs ?: 0L) > 0L -> "$measuredMbps · ${snap!!.lastLatencyMs}ms"
                                measuredMbps != null && (speedMetric?.streamTtfbMs ?: 0L) > 0L -> "$measuredMbps · ${speedMetric!!.streamTtfbMs}ms"
                                measuredMbps != null -> measuredMbps
                                snap == null -> "Sẵn sàng"
                                snap.state == SourceCircuitState.DEGRADED -> "Chậm (${snap.consecutiveFailures})"
                                snap.lastLatencyMs > 0L -> "${snap.lastLatencyMs}ms"
                                else -> "Khỏe"
                            }
                            Row(
                                modifier = Modifier
                                    .clip(BentoValuePillShape)
                                    .background(CinemaSurface)
                                    .border(1.dp, CinemaBorderSubtle, BentoValuePillShape)
                                    .padding(horizontal = 13.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                SourceBadge(source = srcId, compact = true)
                                Text(
                                    text = statusNote,
                                    color = accentColor,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            item(key = "opt_vmttv_dedup") {
                SettingBentoCard(
                    title = "Danh sách kênh Truyền hình",
                    subtitle = "Lọc gọn kênh trùng để gộp đa luồng hoặc hiện toàn bộ",
                    valueLabel = if (settings.showAllVmttvChannels) "Hiện tất cả" else "Lọc gọn chuẩn",
                    isToggleOn = !settings.showAllVmttvChannels,
                    onClick = {
                        storage.updateSettings { it.copy(showAllVmttvChannels = !it.showAllVmttvChannels) }
                    }
                )
            }

            items(SourceId.entries, key = { "source_card_${it.name}" }) { source ->
                val enabled = source in settings.enabledSources
                val mbps = remember(speedSnap, source) { MovieSpeedRegistry.measuredMbpsLabel(source) }
                SettingBentoCard(
                    title = if (mbps != null) "${source.displayName}  ·  $mbps" else source.displayName,
                    subtitle = source.description,
                    valueLabel = if (enabled) "Đang bật" else "Đã tắt",
                    isToggleOn = enabled,
                    leadingBadge = { SourceBadge(source = source, compact = true) },
                    onClick = {
                        storage.updateSettings { current ->
                            val next = current.enabledSources.toMutableSet()
                            if (enabled && next.size > 1) {
                                next.remove(source)
                            } else {
                                next.add(source)
                            }
                            current.copy(enabledSources = next)
                        }
                        onInvalidateCaches()
                    }
                )
            }

            item(span = { GridItemSpan(SETTINGS_COLUMNS) }, key = "opt_reset_defaults") {
                SettingBentoCard(
                    title = "Khôi phục cấu hình gốc",
                    subtitle = "Đặt lại nguồn phát & tên miền chuẩn (vẫn giữ nguyên mã PIN Khóa Trẻ Em & phim đã lưu)",
                    valueLabel = "Đặt lại",
                    isToggleOn = null,
                    onClick = {
                        storage.resetSettings()
                        app.repository.resetSourceHealth()
                        onInvalidateCaches()
                        statusBanner = "Đã khôi phục nguồn phát mặc định (Khóa Trẻ Em vẫn được giữ an toàn)."
                    }
                )
            }
        }
    }

    activePinModalMode?.let { pinMode ->
        ParentalPinDialog(
            mode = pinMode,
            currentPinHash = settings.parentalPinHash,
            onPinUnlocked = {
                activePinModalMode = null
                storage.updateSettings { it.copy(hideAdultContent = false) }
                onInvalidateCaches()
                statusBanner = "Đã mở khóa nội dung 18+ cho phiên xem hiện tại (tự khóa lại khi tắt TV)."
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

@Composable
private fun BentoSectionHeading(title: String) {
    Text(
        text = title,
        color = CinemaTextSecondary,
        fontSize = 14.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.1).sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

/**
 * 60fps Apple TV Bento Setting Card:
 * - Focused state uses elevated dark slate (`CinemaSurfaceFocused`) + crisp `2.25.dp` Pure White border
 *   and pure Draw-phase `1.025f` scale — NEVER a blinding 760dp full-white rectangle!
 */
@Composable
private fun SettingBentoCard(
    title: String,
    subtitle: String,
    valueLabel: String,
    isToggleOn: Boolean?,
    modifier: Modifier = Modifier,
    leadingBadge: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.02f else 1.0f,
        animationSpec = tween(durationMillis = 90),
        label = "bentoScale"
    )

    val pillBg = when {
        focused && (isToggleOn != false) -> Color.White
        isToggleOn == true -> CinemaGlassActive
        isToggleOn == null -> CinemaGlassActive
        else -> CinemaGlassPill
    }
    val pillText = when {
        focused && (isToggleOn != false) -> CinemaBackground
        isToggleOn == false -> CinemaTextMuted
        else -> Color.White
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(BentoCardShape)
            .background(if (focused) CinemaSurfaceFocused else CinemaSurface)
            .border(
                width = if (focused) 2.25.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = BentoCardShape
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (leadingBadge != null) {
                    leadingBadge()
                }
                Text(
                    text = title,
                    color = if (focused) Color.White else CinemaTextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = subtitle,
                color = if (focused) CinemaTextSecondary else CinemaTextMuted,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(12.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(BentoValuePillShape)
                .background(pillBg)
                .border(
                    width = 1.dp,
                    color = if (isToggleOn == false) CinemaGlassRim else CinemaActiveRim,
                    shape = BentoValuePillShape
                )
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text(
                text = valueLabel,
                color = pillText,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
