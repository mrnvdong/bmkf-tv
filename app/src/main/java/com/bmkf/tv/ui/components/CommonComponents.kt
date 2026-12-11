package com.bmkf.tv.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import com.bmkf.tv.ui.theme.CinemaAccent
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

private val BadgeShape = RoundedCornerShape(6.dp)
private val PillShape = RoundedCornerShape(50)
private val SkeletonHeroShape = RoundedCornerShape(18.dp)
private val SkeletonCardShape = RoundedCornerShape(12.dp)

/**
 * Refined, understated source tag used in section headings & detail views (no neon clutter on posters).
 */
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
            .border(1.dp, accent.copy(alpha = 0.42f), BadgeShape)
            .padding(horizontal = if (compact) 7.dp else 10.dp, vertical = 3.dp)
    ) {
        Text(
            text = if (compact) source.shortLabel else source.displayName,
            color = accent.copy(alpha = 0.95f),
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            maxLines = 1
        )
    }
}

/**
 * Apple TV + Netflix signature pill CTA button.
 * - Primary unfocused: warm luminous soft white (`#E8ECF2`) or Crimson; focused: Pure `#FFFFFF` with crisp 1.06x spring lift!
 * - Secondary unfocused: frosted translucent glass; focused: Pure `#FFFFFF` with crisp dark text (classic tvOS focus flip!).
 * - Zero duplicate `.focusable()` — `.clickable(interactionSource)` handles focus & OK cleanly in 1 layer.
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
        targetValue = if (focused) 1.06f else 1.0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium),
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
    val contentColor = when {
        focused -> CinemaBackground
        else -> Color.White
    }
    val borderColor = when {
        focused -> Color.White
        primary -> Color.White.copy(alpha = 0.36f)
        else -> CinemaGlassRim
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                shadowElevation = if (focused) 16f else 0f
                this.shape = shape
                clip = false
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
                horizontal = if (isIconOnly) 11.dp else 22.dp,
                vertical = if (isIconOnly) 11.dp else 11.dp
            )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = label.ifBlank { "Action" },
                tint = contentColor,
                modifier = Modifier.size(if (isIconOnly) 20.dp else 19.dp)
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
 * Apple TV frosted glass filter pill.
 * Focused state is unmistakably pure white with dark ink; selected unfocused uses subtle tonal fill
 * (zero competing bright borders so D-pad cursor location is obvious from 3 meters away).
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
        targetValue = if (focused) 1.06f else 1.0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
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
        selected -> Color.White.copy(alpha = 0.24f)
        else -> Color.White.copy(alpha = 0.10f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(PillShape)
            .background(bg)
            .border(width = if (focused) 2.dp else 1.dp, color = borderColor, shape = PillShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 8.dp)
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
 * Apple TV cinematic skeleton loader (soft pulsing cinema cards instead of a bare centered spinner).
 */
@Composable
fun HomeSkeletonLoading(modifier: Modifier = Modifier) {
    val pulseTransition = rememberInfiniteTransition(label = "skeletonPulse")
    val alpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    val shimmerColor = CinemaSurface.copy(alpha = alpha)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CinemaBackground),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // Full-bleed edge-to-edge Hero placeholder fading smoothly into obsidian canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .background(shimmerColor)
        )
        // Shelf title + full-width 16:9 editorial row placeholders (zero right-edge dead void)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 42.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(200.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(shimmerColor)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                repeat(4) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(126.dp)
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
                strokeWidth = 3.dp,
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
