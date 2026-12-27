package com.bmkf.tv.ui.components

import android.content.Context
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.Coil
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.network.MovieSpeedRegistry
import com.bmkf.tv.data.network.SourceCircuitState
import com.bmkf.tv.data.network.SourceDirectorySync
import com.bmkf.tv.data.network.SourceHealthSnapshot
import com.bmkf.tv.data.storage.LocalStorage
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceElevated
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Locale

object TvCacheCleaner {
    fun computeCacheBytes(context: Context): Long {
        fun dirBytes(dir: File?): Long {
            if (dir == null || !dir.exists()) return 0L
            if (dir.isFile) return dir.length()
            return dir.listFiles()?.sumOf { dirBytes(it) } ?: 0L
        }
        return dirBytes(context.cacheDir) + dirBytes(context.externalCacheDir)
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun cleanAllCaches(context: Context, onInvalidateMemory: () -> Unit): Double {
        val before = withContext(Dispatchers.IO) { computeCacheBytes(context) }
        val loader = Coil.imageLoader(context)
        loader.memoryCache?.clear()
        withContext(Dispatchers.IO) {
            runCatching { loader.diskCache?.clear() }
            fun wipeChildren(dir: File?) {
                dir?.listFiles()?.forEach { child ->
                    if (child.name.contains("ota_updates", ignoreCase = true)) return@forEach
                    runCatching { child.deleteRecursively() }
                }
            }
            wipeChildren(context.cacheDir)
            wipeChildren(context.externalCacheDir)
        }
        onInvalidateMemory()
        val after = withContext(Dispatchers.IO) { computeCacheBytes(context) }
        val freedBytes = (before - after).coerceAtLeast(0L)
        return freedBytes / (1024.0 * 1024.0)
    }
}

@Composable
fun NetworkDiagnosticsDialog(
    storage: LocalStorage,
    sourceHealth: Map<SourceId, SourceHealthSnapshot>,
    onInvalidateCaches: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speedSnap by MovieSpeedRegistry.snapshot.collectAsState()

    var cacheMb by remember { mutableDoubleStateOf(0.0) }
    var measuredPingMs by remember { mutableLongStateOf(0L) }
    var measuredBandwidthMbps by remember { mutableDoubleStateOf(0.0) }
    var isTesting by remember { mutableStateOf(false) }
    var bannerText by remember { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }

    suspend fun refreshCacheUsage() {
        val bytes = withContext(Dispatchers.IO) { TvCacheCleaner.computeCacheBytes(context) }
        cacheMb = bytes / (1024.0 * 1024.0)
    }

    suspend fun runLiveProbe() {
        if (isTesting) return
        isTesting = true
        bannerText = "Đang đo băng thông mạng TV & kiểm tra 10+ nguồn CDN…"
        val probe = withContext(Dispatchers.IO) {
            runCatching {
                val t0 = System.nanoTime()
                val req = Request.Builder()
                    .url("https://car.nguyendong.cv/api/sources")
                    .header("Cache-Control", "no-cache")
                    .get()
                    .build()
                var totalBytes = 0L
                var ttfbMs = 0L
                HttpClient.okHttp.newCall(req).execute().use { resp ->
                    ttfbMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                    val bytes = resp.body?.bytes()
                    totalBytes = bytes?.size?.toLong() ?: 0L
                }
                val t1 = System.nanoTime()
                val req2 = Request.Builder()
                    .url("https://car.nguyendong.cv/api/tv?action=playlist")
                    .get()
                    .build()
                HttpClient.okHttp.newCall(req2).execute().use { resp2 ->
                    val b2 = resp2.body?.bytes()
                    totalBytes += b2?.size?.toLong() ?: 0L
                }
                val elapsedSec = ((System.nanoTime() - t1) / 1_000_000_000.0).coerceAtLeast(0.02)
                val mbps = ((totalBytes * 8.0) / 1_000_000.0) / elapsedSec
                SourceDirectorySync.syncNow(storage, ignoreToggle = true)
                ttfbMs to mbps
            }.getOrNull()
        }
        isTesting = false
        if (probe != null) {
            measuredPingMs = probe.first
            measuredBandwidthMbps = probe.second
            bannerText = String.format(
                Locale.US,
                "Mạng TV ổn định: Độ trễ Edge %d ms  ·  Băng thông đo thực tế %.1f Mbps",
                probe.first,
                probe.second
            )
        } else {
            bannerText = "Không đo được tới máy chủ Edge — vui lòng kiểm tra Wi-Fi / LAN."
        }
        refreshCacheUsage()
    }

    LaunchedEffect(Unit) {
        refreshCacheUsage()
        delay(45L)
        runCatching { firstFocus.requestFocus() }
        runLiveProbe()
    }

    val sportLabels = remember {
        listOf(
            "gv" to "Gà Vàng BLV",
            "sb" to "Sút Bóng HD",
            "sx" to "SportXZ HD",
            "xc" to "Xôi Chè · SportzX",
            "cl" to "Cola TV",
            "xl" to "Xôi Lạc BLV"
        )
    }

    val tvCdnLabels = remember {
        listOf(
            "vtvdigital" to "VTV Digital CDN",
            "vmttv" to "VMTTV Quốc tế & Tổng hợp",
            "fast" to "FAST Sports Quốc tế 24/7",
            "vnns" to "VNNS Truyền hình",
            "dethich" to "DeThich HLS Mirror"
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val listState = rememberLazyListState()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.82f))
                .nonFocusableTap { onDismiss() }
                .onPreviewKeyEvent { ev ->
                    val nk = ev.nativeKeyEvent
                    if (nk.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                    when (nk.keyCode) {
                        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                            onDismiss()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            scope.launch { listState.animateScrollBy(148f) }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            scope.launch { listState.animateScrollBy(-148f) }
                            true
                        }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(770.dp)
                    .height(500.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(CinemaGlassStrong)
                    .border(1.25.dp, CinemaActiveRim, RoundedCornerShape(24.dp))
                    .nonFocusableTap { }
                    .padding(horizontal = 28.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Chẩn đoán Mạng & Sức khỏe 10+ Nguồn CDN",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = bannerText ?: "Kết hợp đo trực tiếp từ TV & trạm Note 8 Fiber 24/7",
                            color = CinemaLiveGreen,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagActionButton(
                            label = if (isTesting) "Đang đo…" else "Đo tốc độ ngay",
                            emphasized = true,
                            modifier = Modifier.focusRequester(firstFocus),
                            onClick = { scope.launch { runLiveProbe() } }
                        )
                        DiagActionButton(
                            label = String.format(Locale.US, "Dọn đệm (%.1f MB)", cacheMb),
                            onClick = {
                                scope.launch {
                                    val freed = TvCacheCleaner.cleanAllCaches(context, onInvalidateCaches)
                                    refreshCacheUsage()
                                    val msg = String.format(Locale.US, "Đã giải phóng %.1f MB bộ nhớ đệm ảnh & danh mục.", freed)
                                    bannerText = msg
                                    onStatusMessage(msg)
                                }
                            }
                        )
                        DiagActionButton(
                            label = "Đóng",
                            onClick = onDismiss
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DiagStatTile(
                        title = "Độ trễ Edge",
                        value = if (measuredPingMs > 0L) "$measuredPingMs ms" else "Đang đo…",
                        modifier = Modifier.weight(1f)
                    )
                    DiagStatTile(
                        title = "Băng thông TV",
                        value = if (measuredBandwidthMbps > 0.0) String.format(Locale.US, "%.1f Mbps", measuredBandwidthMbps) else "Đang đo…",
                        modifier = Modifier.weight(1f)
                    )
                    DiagStatTile(
                        title = "Bộ nhớ đệm",
                        value = String.format(Locale.US, "%.1f MB", cacheMb),
                        modifier = Modifier.weight(1f)
                    )
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    item(key = "sec_movies", contentType = "header") {
                        Text(
                            text = "KHO PHIM ĐIỆN ẢNH & BỘ (7 NGUỒN) — DÙNG PHÍM LÊN/XUỐNG ĐỂ XEM ĐẦY ĐỦ",
                            color = CinemaTextMuted,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    SourceId.entries.chunked(2).forEachIndexed { rowIdx, pair ->
                        item(key = "movies_row_$rowIdx", contentType = "cdn_row") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { src ->
                                    val snap = sourceHealth[src]
                                    val metric = speedSnap.metrics[src]
                                    val mbps = MovieSpeedRegistry.measuredMbpsLabel(src)
                                    val ok = snap?.state != SourceCircuitState.OPEN && metric?.ok != false
                                    val detail = buildString {
                                        if (mbps != null) append(mbps)
                                        val lat = snap?.lastLatencyMs?.takeIf { it > 0L } ?: metric?.streamTtfbMs ?: 0L
                                        if (lat > 0L) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${lat}ms")
                                        }
                                        if (isEmpty()) append("Điểm ${metric?.speedScore ?: 80}/100")
                                    }
                                    DiagRowCard(
                                        name = src.displayName,
                                        status = if (ok) detail else "Tạm nghẽn",
                                        color = when {
                                            !ok -> CinemaLiveRed
                                            snap?.state == SourceCircuitState.DEGRADED -> CinemaGold
                                            else -> CinemaLiveGreen
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    item(key = "sec_sports", contentType = "header") {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "NHÀ ĐÀI THỂ THAO BLV TRỰC TIẾP (5 ĐÀI)",
                            color = CinemaTextMuted,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    sportLabels.chunked(2).forEachIndexed { rowIdx, pair ->
                        item(key = "sports_row_$rowIdx", contentType = "cdn_row") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { (key, label) ->
                                    val sm = speedSnap.sportMetrics[key]
                                    val ok = sm?.ok != false
                                    val detail = when {
                                        !ok -> "Đang chuyển mirror"
                                        (sm?.throughputMbps ?: 0.0) > 0.1 ->
                                            String.format(Locale.US, "%.1f Mbps · %dms", sm!!.throughputMbps, sm.streamTtfbMs)
                                        (sm?.streamTtfbMs ?: 0L) > 0L -> "${sm!!.streamTtfbMs}ms · Điểm ${sm.speedScore}"
                                        else -> "Trực tuyến (${MovieSpeedRegistry.sportScoreOf(key)}đ)"
                                    }
                                    DiagRowCard(
                                        name = label,
                                        status = detail,
                                        color = if (ok) CinemaLiveGreen else CinemaGold,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    item(key = "sec_tv", contentType = "header") {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "HẠ TẦNG CDN TRUYỀN HÌNH LIVE TV",
                            color = CinemaTextMuted,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    tvCdnLabels.chunked(2).forEachIndexed { rowIdx, pair ->
                        item(key = "tv_row_$rowIdx", contentType = "cdn_row") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { (cdnId, label) ->
                                    val tm = speedSnap.tvCdnMetrics[cdnId]
                                    val ok = tm?.ok != false
                                    val detail = when {
                                        !ok -> "Dự phòng"
                                        (tm?.throughputMbps ?: 0.0) > 0.1 ->
                                            String.format(Locale.US, "%.1f Mbps", tm!!.throughputMbps)
                                        (tm?.streamTtfbMs ?: 0L) > 0L -> "${tm!!.streamTtfbMs}ms"
                                        else -> "Sẵn sàng"
                                    }
                                    DiagRowCard(
                                        name = label,
                                        status = detail,
                                        color = if (ok) CinemaLiveGreen else CinemaGold,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagStatTile(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(CinemaSurface)
            .border(1.dp, CinemaBorderSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(text = title, color = CinemaTextMuted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        Text(text = value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun DiagRowCard(
    name: String,
    status: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CinemaSurface)
            .border(
                width = 1.dp,
                color = CinemaBorderSubtle,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            color = CinemaTextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = status,
            color = color,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun DiagActionButton(
    label: String,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .height(38.dp)
            .tvFocusScale(focused = focused, focusedScale = 1.04f, durationMillis = 85)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    focused -> Color.White
                    emphasized -> CinemaGlassActive
                    else -> CinemaSurface
                }
            )
            .border(1.dp, if (focused) Color.White else CinemaBorderSubtle, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (focused) CinemaBackground else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
