package com.bmkf.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.SourceId
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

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
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * Studio Apple TV+ Capsule Action Button:
 * - Pure solid white (#FFFFFF) belongs STRICTLY to D-Pad focus.
 * - Scale read purely inside `graphicsLayer` (Draw phase only -> ZERO recomposition per animation frame!).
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
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "tvBtnScale"
    )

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
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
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
                fontSize = 13.5.sp,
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
 * 2. Selected (unfocused) -> Elevated Slate (`#28324A`) + `1.25dp` Luminous Rim + White Text + Crisp Dot
 * 3. Unselected (unfocused) -> Smoked Translucent Obsidian + Soft Secondary Text
 * Never confuses active tab selection with D-Pad cursor position!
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
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "chipScale"
    )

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
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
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
            fontSize = 13.sp,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
            .padding(top = 74.dp, start = 36.dp, end = 36.dp, bottom = 24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.padding(top = 56.dp),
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
            Text(title, color = CinemaTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, color = CinemaTextMuted, fontSize = 13.5.sp)
        }
    }
}
