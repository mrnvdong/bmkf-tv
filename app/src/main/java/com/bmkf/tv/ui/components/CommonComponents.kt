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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.TvRadius
import com.bmkf.tv.ui.theme.TvTypography
import kotlinx.coroutines.delay

private val BadgeShape = RoundedCornerShape(6.dp)
private val PillShape = RoundedCornerShape(50)
private val ChipShape = RoundedCornerShape(50)

@Composable
fun SourceBadge(
    source: SourceId,
    compact: Boolean = true,
    modifier: Modifier = Modifier
) {
    val accent = Color(source.accentHex)
    Box(
        modifier = modifier
            .clip(BadgeShape)
            .background(accent.copy(alpha = 0.16f))
            .border(1.dp, accent.copy(alpha = 0.40f), BadgeShape)
            .padding(horizontal = if (compact) 7.dp else 10.dp, vertical = 2.5.dp)
    ) {
        Text(
            text = if (compact) source.shortLabel else source.displayName,
            color = accent,
            fontSize = if (compact) 10.5.sp else 11.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * Studio Apple TV+ Capsule Action Button:
 * - Pure solid white (#FFFFFF) belongs STRICTLY to D-Pad focus.
 * - Uses conditional `tvFocusScale` -> zero offscreen hardware RenderNodes when idle!
 */
@Composable
fun TvActionButton(
    label: String,
    icon: ImageVector? = null,
    primary: Boolean = false,
    accentColor: Color = Color.White,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val isIconOnly = label.isEmpty()
    val shape = if (isIconOnly) CircleShape else PillShape

    val bg = when {
        focused -> Color.White
        primary && accentColor != Color.White -> accentColor.copy(alpha = 0.88f)
        primary -> CinemaGlassActive
        else -> CinemaGlassPill
    }
    val contentColor = if (focused) CinemaBackground else Color.White
    val borderColor = when {
        focused -> Color.White
        primary -> CinemaActiveRim
        else -> CinemaGlassRim
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .tvFocusScale(focused = focused, focusedScale = 1.045f)
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(
                horizontal = if (isIconOnly) 10.dp else 18.dp,
                vertical = if (isIconOnly) 10.dp else 9.5.dp
            )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label.ifEmpty { null },
                tint = contentColor,
                modifier = Modifier.size(17.dp)
            )
            if (!isIconOnly) Spacer(Modifier.width(7.dp))
        }
        if (!isIconOnly) {
            Text(
                text = label,
                color = contentColor,
                fontSize = TvTypography.PillLabel,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Unmistakable 3-State Apple TV Filter Capsule:
 * 1. Focused -> Solid Crisp White (`#FFFFFF`) + Dark Obsidian Ink (`#07080C`)
 * 2. Selected (unfocused) -> Elevated Slate (`#28324A`) + `1.25dp` Luminous Rim + White Text
 * 3. Unselected (unfocused) -> Smoked Translucent Obsidian + Soft Secondary Text
 */
@Composable
fun TvFilterChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val bg = when {
        focused -> Color.White
        selected -> CinemaGlassActive
        else -> CinemaGlassPill
    }
    val textColor = when {
        focused -> CinemaBackground
        selected -> Color.White
        else -> CinemaTextSecondary
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .tvFocusScale(focused = focused, focusedScale = 1.045f)
            .clip(ChipShape)
            .background(bg)
            .then(
                when {
                    focused -> Modifier.border(1.5.dp, Color.White, ChipShape)
                    selected -> Modifier.border(1.25.dp, CinemaActiveRim, ChipShape)
                    else -> Modifier
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 15.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = TvTypography.PillLabel,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Immutable
data class TvContextAction(
    val id: String,
    val label: String,
    val subtitle: String = "",
    val destructive: Boolean = false,
    val badge: String = ""
)

/**
 * Focus-trapping tvOS Quick Context Sheet (triggered by Long-Press OK / Remote MENU button).
 */
@Composable
fun TvContextActionDialog(
    title: String,
    subtitle: String = "",
    actions: List<TvContextAction>,
    onSelectAction: (TvContextAction) -> Unit,
    onDismiss: () -> Unit
) {
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(40L)
        runCatching { firstFocus.requestFocus() }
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
                .background(CinemaBackground.copy(alpha = 0.80f))
                .nonFocusableTap { onDismiss() }
                .onPreviewKeyEvent { ev ->
                    val nk = ev.nativeKeyEvent
                    if (nk.action == KeyEvent.ACTION_DOWN &&
                        (nk.keyCode == KeyEvent.KEYCODE_BACK || nk.keyCode == KeyEvent.KEYCODE_ESCAPE)
                    ) {
                        onDismiss()
                        true
                    } else false
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(460.dp)
                    .clip(RoundedCornerShape(TvRadius.Dialog))
                    .background(CinemaGlassStrong)
                    .border(1.25.dp, CinemaActiveRim, RoundedCornerShape(TvRadius.Dialog))
                    .nonFocusableTap { /* Consume inside sheet */ }
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = CinemaTextMuted,
                        fontSize = TvTypography.CardSubtitle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                actions.forEachIndexed { idx, action ->
                    androidx.compose.runtime.key(action.id) {
                        val interaction = remember { MutableInteractionSource() }
                        val focused by interaction.collectIsFocusedAsState()
                        val rowShape = RoundedCornerShape(TvRadius.Row)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier)
                                .tvFocusScale(focused = focused, focusedScale = 1.02f)
                                .clip(rowShape)
                                .background(if (focused) Color.White else CinemaSurface)
                                .border(
                                    width = if (focused) 1.5.dp else 1.dp,
                                    color = if (focused) Color.White else CinemaBorderSubtle,
                                    shape = rowShape
                                )
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                    onClick = { onSelectAction(action) }
                                )
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = action.label,
                                    color = when {
                                        focused && action.destructive -> CinemaLiveRed
                                        focused -> CinemaBackground
                                        action.destructive -> CinemaLiveRed
                                        else -> CinemaTextPrimary
                                    },
                                    fontSize = TvTypography.CardTitle,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (action.subtitle.isNotBlank()) {
                                    Text(
                                        text = action.subtitle,
                                        color = if (focused) CinemaBackground.copy(alpha = 0.72f) else CinemaTextMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (action.badge.isNotBlank()) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = action.badge,
                                    color = if (focused) CinemaBackground else CinemaTextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                val cancelInteraction = remember { MutableInteractionSource() }
                val cancelFocused by cancelInteraction.collectIsFocusedAsState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (actions.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier)
                        .clip(RoundedCornerShape(TvRadius.Row))
                        .background(if (cancelFocused) Color.White else CinemaGlassPill)
                        .border(1.dp, if (cancelFocused) Color.White else CinemaBorderSubtle, RoundedCornerShape(TvRadius.Row))
                        .clickable(interactionSource = cancelInteraction, indication = null, onClick = onDismiss)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Đóng",
                        color = if (cancelFocused) CinemaBackground else CinemaTextSecondary,
                        fontSize = TvTypography.PillLabel,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun TvConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    destructive: Boolean = true,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(40L)
        runCatching { cancelFocus.requestFocus() }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CinemaBackground.copy(alpha = 0.82f))
                .nonFocusableTap { onDismiss() },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(440.dp)
                    .clip(RoundedCornerShape(TvRadius.Dialog))
                    .background(CinemaGlassStrong)
                    .border(1.25.dp, CinemaActiveRim, RoundedCornerShape(TvRadius.Dialog))
                    .nonFocusableTap { }
                    .padding(horizontal = 26.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = message,
                    color = CinemaTextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 18.5.sp
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvActionButton(
                        label = "Hủy",
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(cancelFocus),
                        onClick = onDismiss
                    )
                    TvActionButton(
                        label = confirmLabel,
                        primary = true,
                        accentColor = if (destructive) CinemaLiveRed else Color.White,
                        modifier = Modifier.weight(1.1f),
                        onClick = onConfirm
                    )
                }
            }
        }
    }
}

/**
 * Zero-animation calm studio skeleton for instant 0-jank cold start on 2 GB TV boxes.
 */
@Composable
fun HomeSkeletonLoading() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaBackground)
            .padding(top = 64.dp, start = 36.dp, end = 36.dp, bottom = 24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.padding(top = 36.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.width(280.dp).height(28.dp).clip(RoundedCornerShape(8.dp)).background(CinemaSurface))
                Box(Modifier.width(190.dp).height(14.dp).clip(RoundedCornerShape(5.dp)).background(CinemaSurface))
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.width(116.dp).height(36.dp).clip(PillShape).background(CinemaSurface))
                    Box(Modifier.width(96.dp).height(36.dp).clip(PillShape).background(CinemaSurface))
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(160.dp).height(16.dp).clip(RoundedCornerShape(5.dp)).background(CinemaSurface))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    repeat(4) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CinemaSurface)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LoadingState(
    message: String = "Đang tải dữ liệu...",
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.16f),
                strokeWidth = 3.dp,
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.height(12.dp))
            Text(message, color = CinemaTextMuted, fontSize = 13.5.sp)
        }
    }
}

@Composable
fun ErrorRetryState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(36.dp)
        ) {
            Text(
                text = message,
                color = CinemaTextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(16.dp))
            TvActionButton(label = "Thử lại", primary = true, onClick = onRetry)
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    subtitle: String,
    fillMaxSize: Boolean = true,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = if (fillMaxSize) modifier.fillMaxSize() else modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Text(title, color = CinemaTextPrimary, fontSize = 17.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, color = CinemaTextMuted, fontSize = 13.5.sp)
        }
    }
}
