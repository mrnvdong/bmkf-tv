package com.bmkf.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bmkf.tv.data.model.VoiceUiState
import com.bmkf.tv.data.voice.QrCodeGenerator
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.CinemaVoiceBlue
import kotlinx.coroutines.delay

private val WAVE_WEIGHTS = floatArrayOf(0.45f, 0.9f, 1.0f, 0.75f, 0.5f)
private val SiriWaveColors = listOf(
    Color(0xFF7DD3FC),
    Color(0xFF38BDF8),
    Color(0xFF0A84FF),
    Color(0xFF38BDF8),
    Color(0xFF7DD3FC)
)

/**
 * Siri-style Floating Vietnamese Voice Dock:
 * - Preserves dimmed context behind scrim (`nonFocusableTap` so D-Pad focus stays inside Voice buttons).
 * - Uses pure Draw-phase `Canvas` for `VoiceWaveBars` reading `audioLevelProvider()` -> ZERO layout thrash
 *   and ZERO 20fps root recompositions!
 */
@Composable
fun VoiceCommandOverlay(
    state: VoiceUiState,
    audioLevelProvider: () -> Float = { state.audioLevel },
    onRetryListen: () -> Unit,
    onExecuteMatchedNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val primaryFocusRequester = remember { FocusRequester() }
    val qrBitmap = remember(state.lanBridgeUrl) {
        state.lanBridgeUrl?.let { QrCodeGenerator.generate(it, sizePx = 160) }
    }

    if (!state.visible) return

    LaunchedEffect(state.matchedIntent != null) {
        delay(50L)
        runCatching { primaryFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC07080C))
                .nonFocusableTap { onDismiss() }
                .padding(horizontal = 40.dp, vertical = 26.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                AnimatedVisibility(
                    visible = state.matchedIntent != null,
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .clip(RoundedCornerShape(22.dp))
                            .background(CinemaGlassStrong)
                            .border(0.75.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                            .nonFocusableTap { }
                            .padding(horizontal = 22.dp, vertical = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (state.matchedBadge.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(CinemaVoiceBlue.copy(alpha = 0.22f))
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = state.matchedBadge,
                                                color = CinemaVoiceBlue,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Text(
                                        text = state.matchedTitle,
                                        color = CinemaTextPrimary,
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (state.matchedSubtitle.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = state.matchedSubtitle,
                                        color = CinemaTextSecondary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(Modifier.width(14.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppleGlassButton(
                                    text = "Mở ngay",
                                    icon = Icons.Rounded.Check,
                                    emphasized = true,
                                    onClick = onExecuteMatchedNow,
                                    modifier = Modifier.focusRequester(primaryFocusRequester)
                                )
                                AppleGlassButton(
                                    text = "Hủy",
                                    icon = Icons.Rounded.Close,
                                    onClick = onDismiss
                                )
                            }
                        }

                        if (state.autoExecuteCountdownMs > 0L) {
                            Spacer(Modifier.height(10.dp))
                            val progress = remember(state.matchedIntent, state.autoExecuteCountdownMs) {
                                Animatable(0f)
                            }
                            LaunchedEffect(state.matchedIntent, state.autoExecuteCountdownMs) {
                                progress.snapTo(0f)
                                progress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(
                                        durationMillis = state.autoExecuteCountdownMs.toInt().coerceAtLeast(100),
                                        easing = LinearEasing
                                    )
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progress.value)
                                        .fillMaxHeight()
                                        .background(Color.White)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .clip(RoundedCornerShape(26.dp))
                        .background(CinemaGlassStrong)
                        .border(0.75.dp, CinemaGlassRim, RoundedCornerShape(26.dp))
                        .nonFocusableTap { }
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.isListening) CinemaVoiceBlue
                                else Color(0xFF222736)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(25.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        val headline = when {
                            state.finalText.isNotBlank() -> "“${state.finalText}”"
                            state.partialText.isNotBlank() -> "“${state.partialText}…”"
                            state.isListening -> "Đang nghe lệnh tiếng Việt…"
                            else -> "Ra lệnh Giọng nói BMKF TV"
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = headline,
                                color = CinemaTextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (state.isListening) {
                                VoiceWaveBars(levelProvider = audioLevelProvider)
                            }
                        }

                        Spacer(Modifier.height(5.dp))

                        if (state.errorText != null) {
                            Text(
                                text = state.errorText,
                                color = CinemaLiveRed,
                                fontSize = 12.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = state.statusHint,
                                color = CinemaTextSecondary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.matchedIntent == null) {
                                AppleGlassButton(
                                    text = if (state.isListening) "Nghe lại" else "Nói ngay",
                                    icon = Icons.Rounded.Refresh,
                                    emphasized = true,
                                    onClick = onRetryListen,
                                    modifier = Modifier.focusRequester(primaryFocusRequester)
                                )
                                AppleGlassButton(
                                    text = "Đóng [BACK]",
                                    icon = Icons.Rounded.Close,
                                    onClick = onDismiss
                                )
                            } else {
                                Text(
                                    text = "Gợi ý: “Mở VTV3” · “Tìm phim hành động” · “Xem bóng đá” · “Mở Thư viện”",
                                    color = CinemaTextMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    if (qrBitmap != null && !state.lanBridgeUrl.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(74.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White)
                                    .padding(4.dp)
                            ) {
                                Image(
                                    bitmap = qrBitmap,
                                    contentDescription = "QR Mic điện thoại",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Column(modifier = Modifier.width(188.dp)) {
                                val isHttpsBridge = state.lanBridgeUrl.startsWith("https://", ignoreCase = true)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PhoneIphone,
                                        contentDescription = null,
                                        tint = CinemaLiveGreen,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (isHttpsBridge) "Remote HTTPS" else "Mic Wi-Fi LAN",
                                        color = CinemaTextPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = if (isHttpsBridge) {
                                        "Quét bằng iPhone/Android: nói Mic + bấm D-Pad"
                                    } else {
                                        "Quét QR để gõ lệnh & điều khiển TV nội bộ"
                                    },
                                    color = CinemaTextSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp
                                )
                                Spacer(Modifier.height(3.dp))
                                val shortDisplayUrl = remember(state.lanBridgeUrl) {
                                    state.lanBridgeUrl
                                        .removePrefix("https://")
                                        .removePrefix("http://")
                                        .substringBefore('?')
                                }
                                Text(
                                    text = shortDisplayUrl,
                                    color = CinemaVoiceBlue,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceWaveBars(levelProvider: () -> Float) {
    Canvas(modifier = Modifier.size(width = 27.dp, height = 20.dp)) {
        val level = levelProvider().coerceIn(0f, 1f)
        val barWidthPx = 3.dp.toPx()
        val gapPx = 3.dp.toPx()
        val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        WAVE_WEIGHTS.forEachIndexed { idx, w ->
            val barHeightPx = (6f + 14f * (0.25f + level * 0.75f) * w).dp.toPx()
            val x = idx * (barWidthPx + gapPx)
            val y = (size.height - barHeightPx) / 2f
            drawRoundRect(
                color = SiriWaveColors.getOrElse(idx) { CinemaVoiceBlue },
                topLeft = Offset(x, y),
                size = Size(barWidthPx, barHeightPx),
                cornerRadius = radius
            )
        }
    }
}
