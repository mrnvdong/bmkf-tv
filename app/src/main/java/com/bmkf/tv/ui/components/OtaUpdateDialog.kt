package com.bmkf.tv.ui.components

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bmkf.tv.BuildConfig
import com.bmkf.tv.data.update.OtaPhase
import com.bmkf.tv.data.update.RemoteReleaseInfo
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import java.util.Locale

private val OtaSheetShape = RoundedCornerShape(22.dp)
private val OtaProgressShape = RoundedCornerShape(50)

/**
 * Focus-trapping tvOS Remote OTA Auto-Update Modal:
 * - Uses real `Dialog` window so D-Pad focus NEVER escapes to underlying tabs/cards.
 * - Never orphans focus during mandatory `Downloading` (keeps a focusable live status button).
 * - Always allows dismissing on `OtaPhase.Failed` even when mandatory so dead network never bricks TV.
 */
@Composable
fun AppleTvOtaUpdateModal(
    release: RemoteReleaseInfo,
    phase: OtaPhase,
    onInstallOrRetry: () -> Unit,
    onDismissLater: () -> Unit,
    onSkipVersion: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isMandatory = release.isMandatoryFor(BuildConfig.VERSION_CODE)
    var stalledEscapeReady by remember(release.versionCode) { mutableStateOf(false) }
    val canDismiss = !isMandatory || phase is OtaPhase.Failed || stalledEscapeReady
    val primaryFocusRequester = remember { FocusRequester() }
    val notesScroll = rememberScrollState()

    LaunchedEffect(isMandatory, phase::class) {
        if (isMandatory && phase !is OtaPhase.ReadyToInstall && phase !is OtaPhase.Failed) {
            delay(30_000L)
            stalledEscapeReady = true
        }
    }

    LaunchedEffect(release.versionCode, phase::class) {
        delay(45L)
        runCatching { primaryFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = { if (canDismiss) onDismissLater() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = canDismiss,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(CinemaBackground.copy(alpha = 0.86f))
                .nonFocusableTap { /* Trap stray touch taps without stealing D-Pad focus */ },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(540.dp)
                    .clip(OtaSheetShape)
                    .background(CinemaGlassStrong)
                    .border(1.25.dp, CinemaActiveRim, OtaSheetShape)
                    .nonFocusableTap { }
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppleTvFormatBadge(
                        text = if (isMandatory) "BẮT BUỘC" else "CẬP NHẬT TỰ ĐỘNG",
                        isLive = isMandatory
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}  →  v${release.versionName} (${release.formattedSizeMb()})",
                        color = CinemaTextSecondary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = "Đã có phiên bản BMKF TV v${release.versionName}",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.3).sp
                )

                val notes = release.releaseNotes.ifBlank {
                    "Nâng cấp giao diện tvOS 60fps mượt nhẹ, nguồn Phim 4K, Truyền hình Quốc Tế và Thể thao trực tiếp ổn định hơn."
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 112.dp)
                        .verticalScroll(notesScroll)
                ) {
                    Text(
                        text = notes,
                        color = CinemaTextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CinemaSurface)
                        .border(1.dp, CinemaBorderSubtle, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (phase) {
                        is OtaPhase.Downloading -> {
                            val dlMb = String.format(Locale.US, "%.1f", phase.downloadedBytes / (1024.0 * 1024.0))
                            val totMb = String.format(Locale.US, "%.1f", phase.totalBytes / (1024.0 * 1024.0))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Đang tự động tải bản cập nhật…",
                                    color = CinemaTextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${phase.percent}% ($dlMb / $totMb MB)",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(OtaProgressShape)
                                    .background(Color.White.copy(alpha = 0.20f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth((phase.percent / 100f).coerceIn(0.04f, 1f))
                                        .fillMaxHeight()
                                        .background(Color.White)
                                )
                            }
                        }

                        is OtaPhase.ReadyToInstall -> {
                            Text(
                                text = if (phase.needsUnknownSourcesPermission) {
                                    "Đã tải xong 100%. Nhấn OK để bật quyền cập nhật cho BMKF TV (chỉ cần bật 1 lần đầu), nhấn Back sẽ tự cài ngay."
                                } else {
                                    "Đã tải xong & xác thực chữ ký SHA-256 an toàn. Nhấn OK để cài đặt ngay (giữ nguyên toàn bộ dữ liệu & kênh đã lưu)."
                                },
                                color = CinemaLiveGreen,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        is OtaPhase.Failed -> {
                            Text(
                                text = phase.message,
                                color = Color(0xFFFF6B6B),
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        else -> {
                            Text(
                                text = "Đang chuẩn bị kết nối máy chủ cập nhật tốc độ cao…",
                                color = CinemaTextMuted,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when (phase) {
                        is OtaPhase.Downloading -> {
                            if (!isMandatory || stalledEscapeReady) {
                                AppleGlassButton(
                                    text = "Tải chạy ngầm",
                                    emphasized = true,
                                    modifier = Modifier.focusRequester(primaryFocusRequester),
                                    onClick = onDismissLater
                                )
                            } else {
                                AppleGlassButton(
                                    text = "Đang tải bắt buộc (${phase.percent}%)…",
                                    emphasized = true,
                                    modifier = Modifier.focusRequester(primaryFocusRequester),
                                    onClick = { }
                                )
                            }
                        }

                        is OtaPhase.ReadyToInstall -> {
                            AppleGlassButton(
                                text = if (phase.needsUnknownSourcesPermission) "Cho phép & Cài đặt" else "Cài đặt ngay",
                                icon = Icons.Rounded.SystemUpdateAlt,
                                emphasized = true,
                                modifier = Modifier.focusRequester(primaryFocusRequester),
                                onClick = onInstallOrRetry
                            )
                            if (!isMandatory) {
                                AppleGlassButton(
                                    text = "Để sau",
                                    onClick = onDismissLater
                                )
                            }
                        }

                        is OtaPhase.Failed -> {
                            AppleGlassButton(
                                text = "Thử tải lại",
                                icon = Icons.Rounded.Refresh,
                                emphasized = true,
                                modifier = Modifier.focusRequester(primaryFocusRequester),
                                onClick = onInstallOrRetry
                            )
                            AppleGlassButton(
                                text = "Để sau",
                                onClick = onDismissLater
                            )
                        }

                        else -> {
                            AppleGlassButton(
                                text = "Cập nhật ngay",
                                icon = Icons.Rounded.SystemUpdateAlt,
                                emphasized = true,
                                modifier = Modifier.focusRequester(primaryFocusRequester),
                                onClick = onInstallOrRetry
                            )
                            if (!isMandatory) {
                                AppleGlassButton(
                                    text = "Để sau",
                                    onClick = onDismissLater
                                )
                                AppleGlassButton(
                                    text = "Bỏ qua bản này",
                                    onClick = onSkipVersion
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
