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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.model.VideoScaleMode
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.network.SourceDirectorySync
import com.bmkf.tv.data.storage.LocalStorage
import kotlinx.coroutines.launch
import com.bmkf.tv.ui.components.SourceBadge
import com.bmkf.tv.ui.components.TvActionButton
import com.bmkf.tv.ui.components.TvFilterChip
import com.bmkf.tv.ui.components.onLeftOpenMenu
import com.bmkf.tv.ui.components.rememberGentleBringIntoViewSpec
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary

@OptIn(ExperimentalFoundationApi::class, coil.annotation.ExperimentalCoilApi::class)
@Composable
fun SettingsScreen(
    storage: LocalStorage,
    contentFocusRequester: FocusRequester,
    onRequestOpenMenu: () -> Unit,
    onInvalidateCaches: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by storage.settings.collectAsState()
    val speedSnap by MovieSpeedRegistry.snapshot.collectAsState()

    var kkUrl by remember(settings.kkPhimBaseUrl) { mutableStateOf(settings.kkPhimBaseUrl) }
    var vsUrl by remember(settings.vsMovBaseUrl) { mutableStateOf(settings.vsMovBaseUrl) }
    var cbApiUrl by remember(settings.coBeApiBaseUrl) { mutableStateOf(settings.coBeApiBaseUrl) }
    var cbWebUrl by remember(settings.coBeWebBaseUrl) { mutableStateOf(settings.coBeWebBaseUrl) }
    var k20Url by remember(settings.k20ManifestUrl) { mutableStateOf(settings.k20ManifestUrl) }
    var showBoxUrl by remember(settings.showBoxManifestUrl) { mutableStateOf(settings.showBoxManifestUrl) }
    var khoPhimApiUrl by remember(settings.khoPhimApiBaseUrl) { mutableStateOf(settings.khoPhimApiBaseUrl) }
    var khoPhimApiKey by remember(settings.khoPhimApiKey) { mutableStateOf(settings.khoPhimApiKey) }
    var khoPhimWebUrl by remember(settings.khoPhimWebBaseUrl) { mutableStateOf(settings.khoPhimWebBaseUrl) }
    var sportTvUrl by remember(settings.sportTvUrl) { mutableStateOf(settings.sportTvUrl) }
    var highFlyUrl by remember(settings.highFlySportUrl) { mutableStateOf(settings.highFlySportUrl) }
    var xoiLacUrl by remember(settings.xoiLacUrl) { mutableStateOf(settings.xoiLacUrl) }
    var gaVangUrl by remember(settings.gaVangUrl) { mutableStateOf(settings.gaVangUrl) }
    var xoiCheUrl by remember(settings.xoiCheUrl) { mutableStateOf(settings.xoiCheUrl) }
    var colaTvUrl by remember(settings.colaTvUrl) { mutableStateOf(settings.colaTvUrl) }
    var sutBongUrl by remember(settings.sutBongUrl) { mutableStateOf(settings.sutBongUrl) }
    var vmttvUrl by remember(settings.vmttvUrl) { mutableStateOf(settings.vmttvUrl) }
    var showAdvancedUrls by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf<String?>(null) }

    val gentleSpec = rememberGentleBringIntoViewSpec(topMargin = 20.dp, bottomMargin = 32.dp)

    CompositionLocalProvider(LocalBringIntoViewSpec provides gentleSpec) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaBackground)
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(top = 22.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = "Cài đặt BMKF TV",
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Trình phát phim, phụ đề, bảo vệ màu sắc và nguồn tích hợp",
                                color = CinemaTextMuted,
                                fontSize = 12.sp
                            )
                        }
                        TvActionButton(
                            label = "Xóa cache ảnh",
                            icon = Icons.Rounded.CleaningServices,
                            primary = false,
                            modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                            onClick = {
                                val loader = Coil.imageLoader(context)
                                loader.memoryCache?.clear()
                                loader.diskCache?.clear()
                                savedBanner = "Đã giải phóng bộ nhớ đệm ảnh."
                            }
                        )
                    }
                    savedBanner?.let { msg ->
                        Spacer(Modifier.height(6.dp))
                        Text(msg, color = CinemaGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SectionHeading("Trình phát, Gia đình & Phụ đề")
                    Spacer(Modifier.height(2.dp))
                    SettingsToggleRow(
                        title = "Chế độ Gia đình · Ẩn phim & kênh 18+",
                        subtitle = "Chặn tự động 4 tầng phim nhạy cảm, mã JAV và kênh người lớn trên mọi nguồn",
                        checked = settings.hideAdultContent,
                        modifier = Modifier
                            .focusRequester(contentFocusRequester)
                            .onLeftOpenMenu(onRequestOpenMenu),
                        onToggle = {
                            storage.updateSettings { it.copy(hideAdultContent = !it.hideAdultContent) }
                            onInvalidateCaches()
                        }
                    )
                    SettingsToggleRow(
                        title = "Tự động chuyển tập tiếp theo",
                        subtitle = "Hiển thị thẻ đếm ngược 5 giây và tự phát tập kế tiếp khi hết phim",
                        checked = settings.autoPlayNext,
                        modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                        onToggle = { storage.updateSettings { it.copy(autoPlayNext = !it.autoPlayNext) } }
                    )
                    SettingsToggleRow(
                        title = "Bật phụ đề Tiếng Việt mặc định",
                        subtitle = "Tự tải phụ đề (.vtt/.srt) từ VSMOV, NguonC & ShowBox",
                        checked = settings.subtitleEnabled,
                        modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                        onToggle = { storage.updateSettings { it.copy(subtitleEnabled = !it.subtitleEnabled) } }
                    )
                    SettingsToggleRow(
                        title = "Chống tím màu (Tự tránh Dolby Vision)",
                        subtitle = "Bỏ qua luồng Dolby Vision Profile 5 trên TV không hỗ trợ DV",
                        checked = settings.safeColorMode,
                        modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                        onToggle = { storage.updateSettings { it.copy(safeColorMode = !it.safeColorMode) } }
                    )
                    SettingsToggleRow(
                        title = "Tự chuyển server khi giật / đứng hình",
                        subtitle = "Đo tốc độ song song và tự chuyển server mượt hơn nếu mạng nghẽn",
                        checked = settings.autoSwitchOnLag,
                        modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                        onToggle = { storage.updateSettings { it.copy(autoSwitchOnLag = !it.autoSwitchOnLag) } }
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp)
                    ) {
                        Text("Cỡ chữ phụ đề:", color = CinemaTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        listOf(0.85f to "Nhỏ", 1.0f to "Chuẩn", 1.25f to "Lớn", 1.5f to "Rất lớn").forEachIndexed { idx, (scale, label) ->
                            TvFilterChip(
                                label = label,
                                selected = settings.subtitleTextScale == scale,
                                modifier = if (idx == 0) Modifier.onLeftOpenMenu(onRequestOpenMenu) else Modifier,
                                onClick = { storage.updateSettings { it.copy(subtitleTextScale = scale) } }
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Text("Tỉ lệ khung hình:", color = CinemaTextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        VideoScaleMode.entries.forEachIndexed { idx, mode ->
                            TvFilterChip(
                                label = mode.label,
                                selected = settings.defaultScaleMode == mode,
                                modifier = if (idx == 0) Modifier.onLeftOpenMenu(onRequestOpenMenu) else Modifier,
                                onClick = { storage.updateSettings { it.copy(defaultScaleMode = mode) } }
                            )
                        }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SectionHeading("Nguồn phim & Thể thao (${settings.enabledSources.size}/${SourceId.entries.size} đang bật)")
                    Spacer(Modifier.height(2.dp))
                    SourceId.entries.forEach { source ->
                        val enabled = source in settings.enabledSources
                        val mbps = remember(speedSnap, source) { MovieSpeedRegistry.measuredMbpsLabel(source) }
                        SettingsToggleRow(
                            title = if (mbps != null) "${source.displayName}  ·  $mbps" else source.displayName,
                            subtitle = source.description,
                            badge = { SourceBadge(source = source, compact = true) },
                            checked = enabled,
                            modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                            onToggle = {
                                storage.updateSettings { current ->
                                    val next = current.enabledSources.toMutableSet()
                                    if (source in next && next.size > 1) next.remove(source) else next.add(source)
                                    current.copy(enabledSources = next)
                                }
                            }
                        )
                    }
                }
            }

            item {
                Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                    var isSyncingDomains by remember { mutableStateOf(false) }
                    SettingsToggleRow(
                        title = "Tự động cập nhật tên miền nguồn",
                        subtitle = "Tự đồng bộ tên miền mới từ CarHub Worker khi nhà đài Phim/Bóng đá đổi domain",
                        checked = settings.autoSyncSourceDomains,
                        modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                        onToggle = {
                            storage.updateSettings { it.copy(autoSyncSourceDomains = !it.autoSyncSourceDomains) }
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvActionButton(
                            label = if (isSyncingDomains) "Đang đồng bộ…" else "Đồng bộ tên miền ngay",
                            icon = Icons.Rounded.Sync,
                            primary = false,
                            modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                            onClick = {
                                if (isSyncingDomains) return@TvActionButton
                                isSyncingDomains = true
                                scope.launch {
                                    val res = runCatching {
                                        SourceDirectorySync.syncNow(storage, ignoreToggle = true)
                                    }.getOrNull()
                                    isSyncingDomains = false
                                    savedBanner = if (res != null) {
                                        if (res.changedFields.isNotEmpty()) {
                                            "Đã cập nhật ${res.changedFields.size} tên miền mới (${res.healthyCount}/${res.totalCount} nguồn XANH)."
                                        } else {
                                            "Mọi nguồn đã là tên miền mới nhất (${res.healthyCount}/${res.totalCount} XANH)."
                                        }
                                    } else {
                                        "Không thể kết nối máy chủ đồng bộ tên miền."
                                    }
                                }
                            }
                        )
                        TvActionButton(
                            label = if (showAdvancedUrls) "Ẩn cấu hình URL nâng cao" else "Cấu hình URL API nâng cao",
                            icon = if (showAdvancedUrls) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            primary = false,
                            modifier = Modifier.onLeftOpenMenu(onRequestOpenMenu),
                            onClick = { showAdvancedUrls = !showAdvancedUrls }
                        )
                        TvActionButton(
                            label = "Khôi phục mặc định",
                            icon = Icons.Rounded.RestartAlt,
                            primary = false,
                            onClick = {
                                storage.resetSettings()
                                savedBanner = "Đã khôi phục cấu hình mặc định."
                            }
                        )
                    }

                    if (showAdvancedUrls) {
                        Spacer(Modifier.height(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            EndpointTextField("KKPhim Base URL", kkUrl) { kkUrl = it }
                            EndpointTextField("VSMOV API URL", vsUrl) { vsUrl = it }
                            EndpointTextField("CoBePhim API URL", cbApiUrl) { cbApiUrl = it }
                            EndpointTextField("CoBePhim Web URL", cbWebUrl) { cbWebUrl = it }
                            EndpointTextField("NguonC API URL (hoặc Custom Stremio manifest.json)", k20Url) { k20Url = it }
                            EndpointTextField("ShowBox Stremio Manifest URL", showBoxUrl) { showBoxUrl = it }
                            EndpointTextField("KhoPhim Publisher API URL", khoPhimApiUrl) { khoPhimApiUrl = it }
                            EndpointTextField("KhoPhim API Key (để trống dùng bản Web)", khoPhimApiKey) { khoPhimApiKey = it }
                            EndpointTextField("KhoPhim Web URL", khoPhimWebUrl) { khoPhimWebUrl = it }
                            EndpointTextField("Sport TV URL (Nuvio collections.json)", sportTvUrl) { sportTvUrl = it }
                            EndpointTextField("Sport TV URL (HighFly manifest.json)", highFlyUrl) { highFlyUrl = it }
                            EndpointTextField("Sport TV URL (Xôi Lạc TV)", xoiLacUrl) { xoiLacUrl = it }
                            EndpointTextField("Sport TV URL (Gà Vàng TV)", gaVangUrl) { gaVangUrl = it }
                            EndpointTextField("Sport TV URL (Xôi Chè TV)", xoiCheUrl) { xoiCheUrl = it }
                            EndpointTextField("Sport TV URL (Cola TV)", colaTvUrl) { colaTvUrl = it }
                            EndpointTextField("Sport TV URL (Sút Bóng TV)", sutBongUrl) { sutBongUrl = it }
                            EndpointTextField("Live TV Playlist M3U (tinyurl.com/vmt47)", vmttvUrl) { vmttvUrl = it }
                        }
                        Spacer(Modifier.height(14.dp))
                        TvActionButton(
                            label = "Lưu cấu hình URL",
                            icon = Icons.Rounded.Save,
                            primary = true,
                            onClick = {
                                storage.updateSettings {
                                    it.copy(
                                        kkPhimBaseUrl = kkUrl.trim().ifBlank { it.kkPhimBaseUrl },
                                        vsMovBaseUrl = vsUrl.trim().ifBlank { it.vsMovBaseUrl },
                                        coBeApiBaseUrl = cbApiUrl.trim().ifBlank { it.coBeApiBaseUrl },
                                        coBeWebBaseUrl = cbWebUrl.trim().ifBlank { it.coBeWebBaseUrl },
                                        k20ManifestUrl = k20Url.trim().ifBlank { it.k20ManifestUrl },
                                        showBoxManifestUrl = showBoxUrl.trim().ifBlank { it.showBoxManifestUrl },
                                        khoPhimApiBaseUrl = khoPhimApiUrl.trim().ifBlank { it.khoPhimApiBaseUrl },
                                        khoPhimApiKey = khoPhimApiKey.trim(),
                                        khoPhimWebBaseUrl = khoPhimWebUrl.trim().ifBlank { it.khoPhimWebBaseUrl },
                                        sportTvUrl = sportTvUrl.trim().ifBlank { it.sportTvUrl },
                                        highFlySportUrl = highFlyUrl.trim().ifBlank { it.highFlySportUrl },
                                        xoiLacUrl = xoiLacUrl.trim().ifBlank { it.xoiLacUrl },
                                        gaVangUrl = gaVangUrl.trim().ifBlank { it.gaVangUrl },
                                        xoiCheUrl = xoiCheUrl.trim().ifBlank { it.xoiCheUrl },
                                        colaTvUrl = colaTvUrl.trim().ifBlank { it.colaTvUrl },
                                        sutBongUrl = sutBongUrl.trim().ifBlank { it.sutBongUrl },
                                        vmttvUrl = vmttvUrl.trim().ifBlank { it.vmttvUrl }
                                    )
                                }
                                onInvalidateCaches()
                                savedBanner = "Đã lưu cấu hình nguồn phim & truyền hình thành công!"
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.72f),
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    badge: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.015f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "settingRowScale"
    )
    val shape = RoundedCornerShape(10.dp)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(if (focused) Color.White else CinemaSurface)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.08f),
                shape = shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onToggle
            )
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                badge?.invoke()
                Text(
                    text = title,
                    color = if (focused) CinemaBackground else CinemaTextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = subtitle,
                color = if (focused) CinemaBackground.copy(alpha = 0.72f) else CinemaTextMuted,
                fontSize = 11.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.height(28.dp),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = CinemaLiveGreen,
                uncheckedThumbColor = CinemaTextMuted,
                uncheckedTrackColor = CinemaBorderSubtle
            )
        )
    }
}

@Composable
private fun EndpointTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = CinemaTextMuted) },
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = CinemaSurface,
            unfocusedContainerColor = CinemaSurface,
            focusedTextColor = CinemaTextPrimary,
            unfocusedTextColor = CinemaTextPrimary,
            focusedBorderColor = Color.White,
            unfocusedBorderColor = CinemaBorderSubtle,
            cursorColor = Color.White
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
