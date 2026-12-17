package com.bmkf.tv.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bmkf.tv.data.storage.LocalStorage
import com.bmkf.tv.data.sync.CloudWatchSyncManager
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CloudWatchSyncDialog(
    storage: LocalStorage,
    appLabel: String,
    onSyncedSummary: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by storage.settings.collectAsState()
    val isSyncing by CloudWatchSyncManager.isSyncing.collectAsState()

    var codeInput by remember { mutableStateOf(settings.watchSyncCode) }
    var replaceOnFirstDigit by remember { mutableStateOf(settings.watchSyncCode.isNotBlank()) }
    var feedbackText by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    val primaryFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(50L)
        runCatching { primaryFocus.requestFocus() }
    }

    fun handleDigitInput(digit: String) {
        isError = false
        if (replaceOnFirstDigit) {
            codeInput = digit
            replaceOnFirstDigit = false
        } else if (codeInput.length < 8) {
            codeInput += digit
        }
    }

    fun handleDeleteDigit() {
        isError = false
        if (replaceOnFirstDigit) {
            codeInput = ""
            replaceOnFirstDigit = false
        } else if (codeInput.isNotEmpty()) {
            codeInput = codeInput.dropLast(1)
        }
    }

    fun triggerSync(targetCode: String) {
        val clean = CloudWatchSyncManager.normalizeCode(targetCode)
        if (clean.length < 4) {
            isError = true
            feedbackText = "Hãy nhập đủ 4–8 chữ số (khuyên dùng 6 số, dùng chung được với mã VF5)."
            return
        }
        if (isSyncing) return
        isError = false
        feedbackText = "Đang đồng bộ đám mây với mã $clean…"
        scope.launch {
            val res = CloudWatchSyncManager.syncNow(
                storage = storage,
                appLabel = appLabel,
                codeOverride = clean
            )
            res.onSuccess { summary ->
                codeInput = summary.code
                replaceOnFirstDigit = true
                isError = false
                val msg = "Đồng bộ mã ${summary.code} thành công: ${summary.historyCount} phim xem dở · ${summary.movieFavoritesCount} phim lưu · ${summary.tvFavoritesCount} kênh TV."
                feedbackText = msg
                onSyncedSummary(msg)
            }.onFailure { err ->
                isError = true
                feedbackText = err.message ?: "Không thể đồng bộ lúc này."
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.80f))
                .nonFocusableTap { onDismiss() }
                .onPreviewKeyEvent { ev ->
                    val nk = ev.nativeKeyEvent
                    if (nk.action == KeyEvent.ACTION_DOWN) {
                        when (nk.keyCode) {
                            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                                handleDigitInput((nk.keyCode - KeyEvent.KEYCODE_0).toString())
                                true
                            }
                            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> {
                                handleDigitInput((nk.keyCode - KeyEvent.KEYCODE_NUMPAD_0).toString())
                                true
                            }
                            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_CLEAR -> {
                                handleDeleteDigit()
                                true
                            }
                            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                                onDismiss()
                                true
                            }
                            else -> false
                        }
                    } else false
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(590.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(CinemaGlassStrong)
                    .border(1.25.dp, CinemaActiveRim, RoundedCornerShape(24.dp))
                    .nonFocusableTap { }
                    .padding(horizontal = 30.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Text(
                    text = "Đồng bộ Đám mây Đa Thiết Bị",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Dùng chung 1 mã 6 chữ số giữa BMKF TV, BMK TV Home (phòng khách / phòng ngủ) và màn hình xe CarHub VF5 để tiếp tục xem đúng giây đang dở.",
                    color = CinemaTextSecondary,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (replaceOnFirstDigit && codeInput.isNotBlank()) CinemaGlassActive else CinemaSurface)
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                        .padding(vertical = 12.dp, horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "MÃ GIA ĐÌNH",
                        color = CinemaTextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = codeInput.ifBlank { "• • • • • •" }.chunked(1).joinToString(" "),
                        color = if (codeInput.isNotBlank()) Color.White else CinemaTextMuted,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp
                    )
                    Text(
                        text = if (settings.watchSyncCode.isNotBlank()) "Đang gắn: ${settings.watchSyncCode}" else "Chưa gắn mã",
                        color = if (settings.watchSyncCode.isNotBlank()) CinemaLiveGreen else CinemaTextMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("1", "2", "3", "4", "5", "6").forEachIndexed { idx, d ->
                            WatchSyncKeyButton(
                                label = d,
                                modifier = if (idx == 0) Modifier.focusRequester(primaryFocus) else Modifier,
                                onClick = { handleDigitInput(d) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("7", "8", "9", "0").forEach { d ->
                            WatchSyncKeyButton(
                                label = d,
                                onClick = { handleDigitInput(d) }
                            )
                        }
                        WatchSyncKeyButton(
                            label = if (replaceOnFirstDigit && codeInput.isNotBlank()) "⌫ Đổi mã" else "⌫ Xóa",
                            width = 140.dp,
                            onClick = { handleDeleteDigit() }
                        )
                    }
                }

                feedbackText?.let { msg ->
                    Text(
                        text = msg,
                        color = if (isError) CinemaLiveRed else CinemaLiveGreen,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WatchSyncActionPill(
                        label = if (isSyncing) "Đang đồng bộ…" else "Lưu & Đồng bộ",
                        emphasized = true,
                        modifier = Modifier.weight(1.15f),
                        onClick = { triggerSync(codeInput) }
                    )
                    WatchSyncActionPill(
                        label = "Tạo mã 6 số",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val generated = CloudWatchSyncManager.generateSixDigitCode()
                            codeInput = generated
                            replaceOnFirstDigit = true
                            triggerSync(generated)
                        }
                    )
                    if (settings.watchSyncCode.isNotBlank()) {
                        WatchSyncActionPill(
                            label = "Ngắt mã",
                            modifier = Modifier.weight(0.8f),
                            onClick = {
                                storage.updateSettings { it.copy(watchSyncCode = "", lastWatchSyncEpochMs = 0L) }
                                codeInput = ""
                                replaceOnFirstDigit = false
                                isError = false
                                feedbackText = "Đã ngắt liên kết mã đồng bộ trên TV này."
                                onSyncedSummary("Đã tắt đồng bộ đám mây trên thiết bị này.")
                            }
                        )
                    }
                    WatchSyncActionPill(
                        label = "Đóng",
                        modifier = Modifier.weight(0.7f),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchSyncKeyButton(
    label: String,
    width: androidx.compose.ui.unit.Dp = 66.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .width(width)
            .height(44.dp)
            .tvFocusScale(focused = focused, focusedScale = 1.04f, durationMillis = 85)
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color.White else CinemaSurface)
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (focused) CinemaBackground else CinemaTextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun WatchSyncActionPill(
    label: String,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .height(44.dp)
            .tvFocusScale(focused = focused, focusedScale = 1.04f, durationMillis = 85)
            .clip(RoundedCornerShape(13.dp))
            .background(
                when {
                    focused -> Color.White
                    emphasized -> CinemaGlassActive
                    else -> CinemaSurface
                }
            )
            .border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = RoundedCornerShape(13.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (focused) CinemaBackground else Color.White,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
