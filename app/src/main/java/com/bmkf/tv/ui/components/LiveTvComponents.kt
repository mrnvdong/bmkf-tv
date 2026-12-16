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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.model.EpgProgram
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary

private val EtchedBadgeShape = RoundedCornerShape(4.dp)
private val ChannelCardShape = RoundedCornerShape(14.dp)
private val ProgressRailShape = RoundedCornerShape(50)
private val CapsuleShape = RoundedCornerShape(50)

private val HeroHorizontalScrim = Brush.horizontalGradient(
    0.0f to Color(0xEC07080C),
    0.45f to Color(0x9E07080C),
    1.0f to Color(0x2807080C)
)

private val HeroBottomScrim = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.45f to Color(0x6607080C),
    1.0f to CinemaBackground
)

private val ChannelStudioGradient = Brush.linearGradient(
    listOf(Color(0xFF181C28), Color(0xFF10131C))
)

private val ChannelStudioFocusedGradient = Brush.linearGradient(
    listOf(Color(0xFF23293A), Color(0xFF171B27))
)

@Composable
fun AppleTvFormatBadge(
    text: String,
    isLive: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (isLive) {
        Box(
            modifier = modifier
                .clip(EtchedBadgeShape)
                .background(CinemaLiveRed)
                .padding(horizontal = 6.dp, vertical = 1.5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp
            )
        }
    } else {
        Box(
            modifier = modifier
                .clip(EtchedBadgeShape)
                .border(1.dp, Color.White.copy(alpha = 0.42f), EtchedBadgeShape)
                .padding(horizontal = 5.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text.uppercase(),
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp
            )
        }
    }
}

@Composable
fun AppleTvHeroBackdrop(
    imageUrl: String?,
    fallbackTint: Color = Color(0xFF131B2A),
    dimmed: Boolean = false,
    modifier: Modifier = Modifier
) {
    val scrollDimAlpha by animateFloatAsState(
        targetValue = if (dimmed) 0.88f else 0f,
        animationSpec = tween(220),
        label = "heroScrollDim"
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(fallbackTint, CinemaBackground),
                    radius = 1300f
                )
            )
    ) {
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberBackdropRequest(imageUrl),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(modifier = Modifier.fillMaxSize().background(HeroHorizontalScrim))
        Box(modifier = Modifier.fillMaxSize().background(HeroBottomScrim))
        if (scrollDimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CinemaBackground.copy(alpha = scrollDimAlpha))
            )
        }
    }
}

@Composable
fun ChannelLogoBadge(
    channel: LiveChannel,
    modifier: Modifier = Modifier,
    transparentContainer: Boolean = false
) {
    val badgeBg = remember(channel.curatedGroup) {
        when (channel.curatedGroup) {
            VmtTvParser.GROUP_VTV -> Color(0xFF7F1D1D)
            VmtTvParser.GROUP_HTV -> Color(0xFF1E3A8A)
            VmtTvParser.GROUP_VTVCAB -> Color(0xFF115E59)
            VmtTvParser.GROUP_SCTV -> Color(0xFF92400E)
            VmtTvParser.GROUP_TV360_SPORT -> Color(0xFF9F1239)
            else -> Color(0xFF1E293B)
        }
    }
    val shortCode = remember(channel.name) {
        channel.name
            .replace("HD", "", ignoreCase = true)
            .replace("FHD", "", ignoreCase = true)
            .trim()
            .take(6)
            .uppercase()
    }
    var logoLoaded by remember(channel.logoUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (transparentContainer && logoLoaded) Color.Transparent
                else badgeBg.copy(alpha = if (logoLoaded) 0.25f else 0.75f)
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!logoLoaded) {
            Text(
                text = shortCode,
                color = Color.White,
                fontSize = if (shortCode.length <= 4) 12.sp else 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Clip
            )
        }
        if (channel.logoUrl.isNotBlank()) {
            AsyncImage(
                model = rememberChannelLogoRequest(channel.logoUrl),
                contentDescription = channel.name,
                contentScale = ContentScale.Fit,
                onSuccess = { logoLoaded = true },
                onError = { logoLoaded = false },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            )
        }
    }
}

@Composable
fun AppleTvChannelCard(
    channel: LiveChannel,
    nowProgram: EpgProgram?,
    isFavorite: Boolean = false,
    isRecent: Boolean = false,
    cardWidth: Dp? = 204.dp,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(110),
        label = "appleChannelScale"
    )

    Column(
        modifier = modifier
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
            .zIndex(if (focused) 3f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(ChannelCardShape)
                .background(if (focused) ChannelStudioFocusedGradient else ChannelStudioGradient)
                .then(
                    if (focused) Modifier.border(2.5.dp, Color.White, ChannelCardShape)
                    else Modifier
                )
        ) {
            Text(
                text = channel.number.toString().padStart(2, '0'),
                color = if (focused) Color.White.copy(alpha = 0.85f) else CinemaTextMuted.copy(alpha = 0.75f),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(horizontal = 11.dp, vertical = 9.dp)
            )

            if (isFavorite) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = CinemaGold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(13.dp)
                )
            } else if (isRecent) {
                Text(
                    text = "Vừa xem",
                    color = CinemaTextMuted.copy(alpha = 0.78f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                )
            }

            ChannelLogoBadge(
                channel = channel,
                transparentContainer = true,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(width = 114.dp, height = 56.dp)
            )

            if (nowProgram != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .height(3.dp)
                        .clip(ProgressRailShape)
                        .background(Color.White.copy(alpha = 0.20f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(nowProgram.progressFraction().coerceIn(0.06f, 1f))
                            .fillMaxHeight()
                            .clip(ProgressRailShape)
                            .background(Color.White)
                    )
                }
            }
        }

        Spacer(Modifier.height(7.dp))

        Text(
            text = channel.name,
            color = if (focused) Color.White else CinemaTextPrimary.copy(alpha = 0.92f),
            fontSize = 13.5.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = nowProgram?.title ?: channel.curatedGroup,
            color = if (focused) Color.White.copy(alpha = 0.75f) else CinemaTextMuted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AppleGlassButton(
    text: String,
    icon: ImageVector? = null,
    emphasized: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(110),
        label = "glassBtnScale"
    )

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CapsuleShape)
            .background(
                when {
                    focused -> Color.White
                    emphasized -> Color(0xC2262C3E)
                    else -> CinemaGlassPill
                }
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) CinemaBackground else Color.White,
                modifier = Modifier.size(17.dp)
            )
        }
        Text(
            text = text,
            color = if (focused) CinemaBackground else CinemaTextPrimary,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
