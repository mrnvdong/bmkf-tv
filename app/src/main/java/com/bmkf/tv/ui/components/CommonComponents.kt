package com.bmkf.tv.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

private val BadgeShape = RoundedCornerShape(6.dp)
private val PillShape = RoundedCornerShape(8.dp)
private val ChipShape = RoundedCornerShape(50)
private val SkeletonCardShape = RoundedCornerShape(10.dp)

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
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.36f), BadgeShape)
            .padding(horizontal = if (compact) 7.dp else 10.dp, vertical = 3.dp)
    ) {
        Text(
            text = if (compact) source.shortLabel else source.displayName,
            color = accent.copy(alpha = 0.95f),
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * Snappy, zero-lag Netflix TV / Apple TV+ action button.
 * Pure solid white (#FFFFFF) belongs STRICTLY to the currently focused element (instant 3m visibility).
 * Single focus node (zero duplicate `.focusable()`, zero expensive `shadowElevation` render passes).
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
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "tvBtnScale"
    )

    val isIconOnly = label.isEmpty()
    val shape = if (isIconOnly) CircleShape else PillShape

    val bg = when {
        focused -> Color.White
        primary && accentColor != Color.White -> accentColor.copy(alpha = 0.85f)
        primary -> Color.White.copy(alpha = 0.22f)
        else -> CinemaGlassPill
    }
    val contentColor = if (focused) CinemaBackground else Color.White
    val borderColor = when {
        focused -> Color.White
        primary -> Color.White.copy(alpha = 0.34f)
        else -> CinemaGlassRim
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bg)
            .border(width = if (focused) 2.dp else 1.dp, color = borderColor, shape = shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(
                horizontal = if (isIconOnly) 11.dp else 20.dp,
                vertical = 10.dp
            )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label.ifBlank { "Action" },
                tint = contentColor,
                modifier = Modifier.size(19.dp)
            )
            if (label.isNotEmpty()) {
                Spacer(Modifier.width(7.dp))
            }
        }
        if (label.isNotEmpty()) {
            Text(
                text = label,
                color = contentColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Crisp Netflix/Apple TV filter chip — snappy 100ms focus, single pure-white focus cue.
 */
@Composable
fun TvFilterChip(
    label: String,
    selected: Boolean,
    accentColor: Color = Color.White,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "chipScale"
    )

    val bg = when {
        focused -> Color.White
        selected -> if (accentColor == Color.White) Color.White.copy(alpha = 0.22f) else accentColor.copy(alpha = 0.24f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    val textColor = when {
        focused -> CinemaBackground
        selected -> Color.White
        else -> CinemaTextSecondary
    }
    val borderColor = when {
        focused -> Color.White
        selected -> Color.White.copy(alpha = 0.28f)
        else -> Color.White.copy(alpha = 0.09f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(ChipShape)
            .background(bg)
            .border(width = if (focused) 2.dp else 1.dp, color = borderColor, shape = ChipShape)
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
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Clean Netflix-layout Home skeleton: top 16:9 right billboard shimmer + 6 vertical poster placeholders.
 */
@Composable
fun HomeSkeletonLoading(modifier: Modifier = Modifier) {
    val pulseTransition = rememberInfiniteTransition(label = "skeletonPulse")
    val alpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    val shimmerColor = CinemaSurface.copy(alpha = alpha)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CinemaBackground)
    ) {
        // Upper 16:9 billboard skeleton
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(276.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .height(276.dp)
                    .aspectRatio(16f / 9f)
                    .background(shimmerColor)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.width(120.dp).height(14.dp).clip(RoundedCornerShape(4.dp)).background(shimmerColor))
                Box(Modifier.width(300.dp).height(30.dp).clip(RoundedCornerShape(6.dp)).background(shimmerColor))
                Box(Modifier.width(220.dp).height(16.dp).clip(RoundedCornerShape(4.dp)).background(shimmerColor))
                Box(Modifier.width(320.dp).height(36.dp).clip(RoundedCornerShape(6.dp)).background(shimmerColor))
            }
        }

        Spacer(Modifier.height(10.dp))

        // Lower poster shelf skeleton
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.width(170.dp).height(18.dp).clip(RoundedCornerShape(5.dp)).background(shimmerColor))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                repeat(6) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(2f / 3f)
                            .clip(SkeletonCardShape)
                            .background(shimmerColor)
                    )
                }
            }
        }
    }
}

@Composable
fun LoadingState(
    message: String = "Đang tải dữ liệu phim...",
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
                strokeWidth = 3.5.dp,
                modifier = Modifier.size(38.dp)
            )
            Spacer(Modifier.height(14.dp))
            Text(message, color = CinemaTextMuted, fontSize = 14.sp)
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
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.height(18.dp))
            TvActionButton(label = "Thử lại", primary = true, onClick = onRetry)
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    subtitle: String,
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
            Text(title, color = CinemaTextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(subtitle, color = CinemaTextMuted, fontSize = 14.sp)
        }
    }
}
