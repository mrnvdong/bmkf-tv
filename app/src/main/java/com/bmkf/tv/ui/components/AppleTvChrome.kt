package com.bmkf.tv.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.bmkf.tv.TvNetworkKind
import com.bmkf.tv.data.livetv.VmtTvParser
import com.bmkf.tv.data.model.EpgProgram
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.ui.navigation.TvNavTab
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaGlass
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassPill
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurfaceElevated
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.TvTypography
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CapsuleShape = RoundedCornerShape(50)
private val ChannelCardShape = RoundedCornerShape(13.dp)
private val EtchedBadgeShape = RoundedCornerShape(4.dp)
private val ProgressRailShape = RoundedCornerShape(50)

private val TopNavVignette = Brush.verticalGradient(
    0.0f to Color(0xB807080C),
    0.65f to Color(0x4507080C),
    1.0f to Color.Transparent
)
private val TopScrolledFeather = Brush.verticalGradient(
    0.0f to Color(0xF007080C),
    0.60f to Color(0x8807080C),
    1.0f to Color.Transparent
)
private val StageHorizontalScrim = Brush.horizontalGradient(
    0.0f to Color(0xF207080C),
    0.46f to Color(0xBD07080C),
    0.78f to Color(0x3607080C),
    1.0f to Color(0x1407080C)
)
private val StageVerticalScrim = Brush.verticalGradient(
    0.0f to Color(0x2A07080C),
    0.48f to Color(0x1A07080C),
    0.82f to Color(0xE207080C),
    1.0f to CinemaBackground
)
private val ChannelStudioGradient = Brush.linearGradient(
    listOf(Color(0xFF1A1E2B), Color(0xFF10131C))
)
private val ChannelStudioFocusedGradient = Brush.linearGradient(
    listOf(Color(0xFF23293A), Color(0xFF151925))
)

/**
 * Authentic Apple TV+ tvOS 18 Floating Top Capsule Navigation Bar:
 * - Centered frosted-glass capsule (`Search · Trang chủ · Truyền hình · Phim · Thể thao · Thư viện · Cài đặt · Mic`).
 * - Gates `canFocus = !shouldRetract` when scrolled down so D-Pad UP never enters an invisible focus trap,
 *   while showing a sleek compact breadcrumb strip (`Tab hiện tại · [BACK] Mục chính · Mạng & Giờ`).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AppleTvTopNavBar(
    currentTab: TvNavTab,
    isScrolled: Boolean,
    networkKind: TvNetworkKind = TvNetworkKind.WIFI,
    wifiReconnecting: Boolean = false,
    navFocusRequesters: Map<TvNavTab, FocusRequester>,
    contentFocusRequester: FocusRequester? = null,
    onSelectTab: (TvNavTab) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenVoice: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val internalRequesters = remember { TvNavTab.entries.associateWith { FocusRequester() } }
    val activeTabRequester = navFocusRequesters[currentTab] ?: internalRequesters.getValue(currentTab)
    var navHasFocus by remember { mutableStateOf(false) }

    val shouldRetract = isScrolled && !navHasFocus
    val barAlpha by animateFloatAsState(
        targetValue = if (shouldRetract) 0f else 1f,
        animationSpec = tween(160),
        label = "tvosNavAlpha"
    )
    val barTranslationY by animateFloatAsState(
        targetValue = if (shouldRetract) -52f else 0f,
        animationSpec = tween(160),
        label = "tvosNavTranslateY"
    )

    Box(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isScrolled) 40.dp else 56.dp)
                .background(if (isScrolled) TopScrolledFeather else TopNavVignette)
        )

        AnimatedVisibility(
            visible = shouldRetract,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(100)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 36.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(CapsuleShape)
                    .background(CinemaGlassStrong)
                    .border(0.75.dp, CinemaGlassRim, CapsuleShape)
                    .padding(horizontal = 13.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = currentTab.label,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "·  BACK lên mục chính",
                    color = CinemaTextMuted,
                    fontSize = 11.5.sp
                )
                TopNavNetworkIcon(networkKind = networkKind, wifiReconnecting = wifiReconnecting)
                TopNavClock(compact = true)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .focusProperties { canFocus = !shouldRetract }
                .graphicsLayer {
                    alpha = barAlpha
                    translationY = barTranslationY
                }
                .onFocusChanged { navHasFocus = it.hasFocus }
                .padding(horizontal = 36.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .focusRestorer { activeTabRequester }
                    .clip(CapsuleShape)
                    .background(CinemaGlass)
                    .border(0.75.dp, CinemaGlassRim, CapsuleShape)
                    .padding(horizontal = 5.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TopNavIconPill(
                    icon = Icons.Rounded.Search,
                    contentDescription = "Tìm kiếm",
                    retracted = shouldRetract,
                    downFocusRequester = if (!shouldRetract) contentFocusRequester else null,
                    onClick = onOpenSearch
                )
                TvNavTab.entries.forEach { tab ->
                    val tabReq = navFocusRequesters[tab] ?: internalRequesters.getValue(tab)
                    TopNavPillItem(
                        label = tab.label,
                        selected = tab == currentTab,
                        retracted = shouldRetract,
                        downFocusRequester = if (!shouldRetract) contentFocusRequester else null,
                        modifier = Modifier.focusRequester(tabReq),
                        onClick = { onSelectTab(tab) }
                    )
                }
                if (onOpenVoice != null) {
                    TopNavIconPill(
                        icon = Icons.Rounded.Mic,
                        contentDescription = "Ra lệnh giọng nói",
                        retracted = shouldRetract,
                        downFocusRequester = if (!shouldRetract) contentFocusRequester else null,
                        onClick = onOpenVoice
                    )
                }
            }

            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                TopNavNetworkIcon(networkKind = networkKind, wifiReconnecting = wifiReconnecting)
                TopNavClock()
            }
        }
    }
}

@Composable
private fun TopNavNetworkIcon(networkKind: TvNetworkKind, wifiReconnecting: Boolean) {
    val (icon, tint, desc) = when {
        wifiReconnecting && networkKind == TvNetworkKind.OFFLINE ->
            Triple(Icons.Rounded.Wifi, CinemaGold.copy(alpha = 0.9f), "Đang kết nối lại Wi-Fi…")
        networkKind == TvNetworkKind.ETHERNET ->
            Triple(Icons.Rounded.SettingsEthernet, Color.White.copy(alpha = 0.76f), "Mạng dây LAN")
        networkKind == TvNetworkKind.WIFI || networkKind == TvNetworkKind.OTHER ->
            Triple(Icons.Rounded.Wifi, Color.White.copy(alpha = 0.76f), "Wi-Fi đã kết nối")
        else ->
            Triple(Icons.Rounded.WifiOff, CinemaLiveRed.copy(alpha = 0.92f), "Mất kết nối mạng")
    }
    Icon(
        imageVector = icon,
        contentDescription = desc,
        tint = tint,
        modifier = Modifier.size(15.dp)
    )
}

@Composable
private fun TopNavClock(compact: Boolean = false) {
    var clockMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000L)
            clockMillis = System.currentTimeMillis()
        }
    }
    val clockText = remember(clockMillis) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(clockMillis))
    }
    Text(
        text = clockText,
        color = Color.White.copy(alpha = 0.82f),
        fontSize = if (compact) 12.sp else 13.5.sp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun TopNavPillItem(
    label: String,
    selected: Boolean,
    retracted: Boolean = false,
    downFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    Box(
        modifier = modifier
            .focusProperties {
                canFocus = !retracted
                if (!retracted && downFocusRequester != null) {
                    down = downFocusRequester
                }
            }
            .tvFocusScale(focused = focused, focusedScale = 1.04f)
            .clip(CapsuleShape)
            .background(
                when {
                    focused -> Color.White
                    selected -> CinemaGlassActive
                    else -> Color.Transparent
                }
            )
            .clickable(interactionSource = interaction, indication = null) {
                if (!retracted) onClick()
            }
            .padding(horizontal = 15.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = when {
                focused -> CinemaBackground
                selected -> Color.White
                else -> CinemaTextSecondary.copy(alpha = 0.88f)
            },
            fontSize = TvTypography.PillLabel,
            fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun TopNavIconPill(
    icon: ImageVector,
    contentDescription: String,
    retracted: Boolean = false,
    downFocusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    Box(
        modifier = Modifier
            .size(32.dp)
            .focusProperties {
                canFocus = !retracted
                if (!retracted && downFocusRequester != null) {
                    down = downFocusRequester
                }
            }
            .tvFocusScale(focused = focused, focusedScale = 1.08f)
            .clip(CircleShape)
            .background(if (focused) Color.White else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null) {
                if (!retracted) onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) CinemaBackground else CinemaTextSecondary.copy(alpha = 0.88f),
            modifier = Modifier.size(16.dp)
        )
    }
}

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
                fontSize = TvTypography.BadgeLabel,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp
            )
        }
    } else {
        Box(
            modifier = modifier
                .clip(EtchedBadgeShape)
                .border(1.dp, Color.White.copy(alpha = 0.44f), EtchedBadgeShape)
                .padding(horizontal = 5.5.dp, vertical = 1.5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text.uppercase(),
                color = Color.White.copy(alpha = 0.88f),
                fontSize = TvTypography.BadgeLabel,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp
            )
        }
    }
}

@Composable
fun AppleTvHeroBackdrop(
    imageUrl: String?,
    fallbackTint: Color = Color(0xFF162033),
    @DrawableRes fallbackDrawableRes: Int? = null,
    dimmed: Boolean = false,
    stageHeight: Dp = 316.dp,
    modifier: Modifier = Modifier
) {
    if (dimmed) return

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(stageHeight)
            .background(
                Brush.verticalGradient(
                    listOf(fallbackTint, CinemaBackground)
                )
            )
            .drawWithContent {
                drawContent()
                drawRect(StageHorizontalScrim)
                drawRect(StageVerticalScrim)
            }
    ) {
        if (imageUrl.isNullOrBlank() && fallbackDrawableRes != null) {
            Image(
                painter = painterResource(id = fallbackDrawableRes),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberBackdropRequest(imageUrl),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

internal fun extractSmartChannelCallsign(rawName: String): String {
    val clean = rawName
        .replace(Regex("""\b(?:FHD|UHD|HD|SD|1080p|720p)\b""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\([^)]*\)"""), "")
        .trim()
    val lower = clean.lowercase()
    return when {
        lower.contains("tây nguyên") -> "VTV5 TN"
        lower.contains("tây nam bộ") -> "VTV5 TNB"
        lower.startsWith("vtv10") || lower.contains("cần thơ") -> "VTV10"
        lower.contains("htv thể thao") || lower.contains("htv sports") -> "HTV TT"
        lower.contains("htvc gia đình") -> "HTVC GĐ"
        lower.contains("on sports+") -> "ON SP+"
        lower.contains("on sports news") -> "ON NEWS"
        lower.contains("on sports") -> "ON SP"
        lower.contains("on football") -> "ON FB"
        lower.contains("on golf") -> "ON GOLF"
        lower.contains("on phim việt") -> "ON PV"
        lower.contains("on movies") -> "ON MOV"
        lower.contains("on cine") -> "ON CINE"
        lower.contains("cartoon network") -> "CN"
        lower.contains("hollywood classics") -> "HWC"
        lower.contains("box movie") -> "BOX M1"
        lower.contains("box hits") -> "BOX HIT"
        lower.contains("cinema world") -> "CWORLD"
        lower.contains("bbc world") -> "BBC WN"
        lower.contains("bbc earth") -> "BBC E"
        lower.contains("discovery asia") -> "DISC A"
        lower.contains("discovery") -> "DISC"
        lower.contains("animal planet") -> "ANIMAL"
        lower.contains("national geographic") || lower.contains("nat geo") -> "NATGEO"
        lower.contains("al jazeera") -> "AJE"
        lower.contains("france 24") -> "FR 24"
        lower.contains("nhk world") -> "NHK W"
        lower.contains("kbs world") -> "KBS W"
        else -> {
            val head = clean.split(Regex("""\s*[-–:|•]\s*""")).firstOrNull().orEmpty().trim()
            if (head.length <= 7) head.uppercase()
            else {
                val words = head.split(Regex("\\s+")).filter { it.isNotBlank() }
                if (words.size >= 2 && words[0].length <= 4) {
                    "${words[0]} ${words.drop(1).joinToString("") { it.take(1) }}".take(7).uppercase()
                } else {
                    head.take(7).uppercase()
                }
            }
        }
    }
}

@Composable
fun ChannelLogoBadge(
    channel: LiveChannel,
    modifier: Modifier = Modifier,
    transparentContainer: Boolean = false
) {
    val accentDot = remember(channel.curatedGroup) {
        when (channel.curatedGroup) {
            VmtTvParser.GROUP_VTV -> Color(0xFFEF4444)
            VmtTvParser.GROUP_HTV -> Color(0xFF3B82F6)
            VmtTvParser.GROUP_VTVCAB -> Color(0xFF14B8A6)
            VmtTvParser.GROUP_SCTV -> Color(0xFFF59E0B)
            VmtTvParser.GROUP_TV360_SPORT, VmtTvParser.GROUP_GLOBAL_SPORTS -> Color(0xFF22C55E)
            VmtTvParser.GROUP_INTERNATIONAL -> Color(0xFFA855F7)
            VmtTvParser.GROUP_ASIAN -> Color(0xFFEC4899)
            else -> Color(0xFF64748B)
        }
    }
    val callsign = remember(channel.name) { extractSmartChannelCallsign(channel.name) }
    var logoLoaded by remember(channel.logoUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    transparentContainer && logoLoaded -> Color.Transparent
                    transparentContainer -> Color.White.copy(alpha = 0.06f)
                    else -> CinemaSurfaceElevated
                }
            )
            .then(
                if (!logoLoaded) Modifier.border(1.dp, accentDot.copy(alpha = 0.34f), RoundedCornerShape(10.dp))
                else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!logoLoaded) {
            Text(
                text = callsign,
                color = Color.White,
                fontSize = if (callsign.length <= 5) 13.5.sp else 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                modifier = Modifier.padding(horizontal = 8.dp)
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
                    .padding(5.dp)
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
    onMenuOrLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    Column(
        modifier = modifier
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
            .zIndex(if (focused) 3f else 0f)
            .tvFocusScale(focused = focused, focusedScale = 1.05f)
            .onFocusChanged { if (it.isFocused) onFocused?.invoke() }
            .tvClickableWithMenu(
                interactionSource = interaction,
                onClick = onClick,
                onMenuOrLongClick = onMenuOrLongClick
            )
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
                color = if (focused) Color.White.copy(alpha = 0.88f) else CinemaTextMuted.copy(alpha = 0.80f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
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
                        .size(13.5.dp)
                )
            } else if (isRecent) {
                Text(
                    text = "Vừa xem",
                    color = CinemaTextMuted.copy(alpha = 0.84f),
                    fontSize = 11.sp,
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

        Spacer(Modifier.height(6.dp))

        Text(
            text = channel.name,
            color = if (focused) Color.White else CinemaTextPrimary.copy(alpha = 0.94f),
            fontSize = TvTypography.CardTitle,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = nowProgram?.title ?: channel.curatedGroup,
            color = if (focused) CinemaTextSecondary else CinemaTextMuted,
            fontSize = TvTypography.CardSubtitle,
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

    Row(
        modifier = modifier
            .tvFocusScale(focused = focused, focusedScale = 1.045f)
            .clip(CapsuleShape)
            .background(
                when {
                    focused -> Color.White
                    emphasized -> CinemaGlassActive
                    else -> CinemaGlassPill
                }
            )
            .border(
                width = 1.dp,
                color = when {
                    focused -> Color.White
                    emphasized -> CinemaActiveRim
                    else -> CinemaGlassRim
                },
                shape = CapsuleShape
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) CinemaBackground else Color.White,
                modifier = Modifier.size(16.5.dp)
            )
        }
        Text(
            text = text,
            color = if (focused) CinemaBackground else CinemaTextPrimary,
            fontSize = TvTypography.PillLabel,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun SectionHeaderRow(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = CinemaTextPrimary,
            fontSize = TvTypography.SectionTitle,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                color = CinemaTextMuted.copy(alpha = 0.86f),
                fontSize = TvTypography.CardSubtitle,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private val RightEdgePillFade = Brush.horizontalGradient(
    listOf(Color.Transparent, CinemaBackground.copy(alpha = 0.85f), CinemaBackground)
)

@Composable
fun HorizontalPillRowFade(
    canFadeRight: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier.fillMaxWidth()) {
        content()
        if (canFadeRight) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(36.dp)
                    .height(38.dp)
                    .background(RightEdgePillFade)
            )
        }
    }
}
