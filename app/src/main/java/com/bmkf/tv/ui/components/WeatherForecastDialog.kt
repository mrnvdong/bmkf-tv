package com.bmkf.tv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import com.bmkf.tv.data.daily.WeatherDailyItem
import com.bmkf.tv.data.daily.WeatherForecastRepository
import com.bmkf.tv.data.daily.WeatherIconKind
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

private val WeatherPillShape = RoundedCornerShape(16.dp)
private val WeatherModalShape = RoundedCornerShape(22.dp)
private val WeatherCardShape = RoundedCornerShape(15.dp)
private val WeatherBtnShape = RoundedCornerShape(12.dp)

private val WeatherPillBg = Color(0xFF0F1826)
private val WeatherPillBorder = Color(0x5538BDF8)
private val WeatherModalBg = Color(0xFF0B111C)
private val WeatherSkyAccent = Color(0xFF38BDF8)
private val WeatherRainBlue = Color(0xFF60A5FA)
private val WeatherDayCardBg = Color(0xFF131B2B)
private val WeatherTodayCardBg = Color(0xFF18253A)
private val WeatherTabular = TextStyle(fontFeatureSettings = "tnum")

private fun iconForWeatherCode(code: Int): Pair<ImageVector, Color> = when (WeatherForecastRepository.iconKindFor(code)) {
    WeatherIconKind.SUNNY -> Icons.Rounded.WbSunny to CinemaGold
    WeatherIconKind.PARTLY_CLOUDY -> Icons.Rounded.WbCloudy to Color(0xFFFDE68A)
    WeatherIconKind.CLOUDY -> Icons.Rounded.Cloud to Color(0xFFCBD5E1)
    WeatherIconKind.FOG -> Icons.Rounded.Cloud to Color(0xFF94A3B8)
    WeatherIconKind.RAIN -> Icons.Rounded.WaterDrop to WeatherRainBlue
    WeatherIconKind.STORM -> Icons.Rounded.Thunderstorm to CinemaGold
}

/**
 * Compact 48dp Weather Quick Pill placed on the Home Living-Room Bar between Family Daily & XSMB.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WeatherHomeGlancePill(
    repository: WeatherForecastRepository,
    upFocusRequesterProvider: () -> FocusRequester,
    leftFocusRequester: FocusRequester,
    rightFocusRequester: FocusRequester,
    pillFocusRequester: FocusRequester,
    onFocused: () -> Unit = {},
    onOpenWeather: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by repository.state.collectAsState()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val (iconVec, iconTint) = iconForWeatherCode(state.snapshot.weatherCode)

    Row(
        modifier = modifier
            .height(48.dp)
            .focusRequester(pillFocusRequester)
            .focusProperties {
                up = upFocusRequesterProvider()
                left = leftFocusRequester
                right = rightFocusRequester
            }
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clip(WeatherPillShape)
            .background(if (focused) CinemaSurfaceFocused else WeatherPillBg)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else WeatherPillBorder,
                shape = WeatherPillShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onOpenWeather
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = iconVec,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = state.homePillLabel,
                color = WeatherSkyAccent,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = state.homePillValue,
                style = WeatherTabular,
                color = Color.White,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "▸",
            color = if (focused) Color.White else WeatherSkyAccent,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

/**
 * Full-Screen Non-Scrolling 3-Meter Vietnam 5-Day Weather Forecast Board.
 * Rendered as an in-Activity overlay (single Window) so physical HOME/Voice/Phone Remote work natively.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WeatherForecastDialog(
    repository: WeatherForecastRepository,
    onDismiss: () -> Unit
) {
    val state by repository.state.collectAsState()
    var dialogHasFocus by remember { mutableStateOf(false) }

    val prevCityReq = remember { FocusRequester() }
    val nextCityReq = remember { FocusRequester() }
    val refreshReq = remember { FocusRequester() }
    val closeReq = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        repository.triggerRefresh(force = false)
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        for (waitMs in longArrayOf(0L, 50L, 140L, 280L, 480L)) {
            if (dialogHasFocus) break
            if (waitMs > 0L) delay(waitMs)
            runCatching { closeReq.requestFocus() }
        }
    }

    val snap = state.snapshot
    val (heroIcon, heroTint) = iconForWeatherCode(snap.weatherCode)

    BackHandler(enabled = true, onBack = onDismiss)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(24f)
            .background(Color(0xF505070C))
            .focusGroup()
            .padding(horizontal = 22.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(WeatherModalShape)
                    .background(WeatherModalBg)
                    .border(1.dp, CinemaGlassRim, WeatherModalShape)
                    .onFocusChanged { dialogHasFocus = it.hasFocus }
                    .padding(horizontal = 20.dp, vertical = 15.dp)
            ) {
                // 1. Header Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = heroIcon,
                            contentDescription = null,
                            tint = heroTint,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "DỰ BÁO THỜI TIẾT  ·  ${snap.cityName.uppercase()}",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.2).sp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CinemaSurface)
                            .border(1.dp, WeatherPillBorder, RoundedCornerShape(50))
                            .padding(horizontal = 15.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "Dự báo 5 ngày tới · Giờ Việt Nam",
                            color = WeatherSkyAccent,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // 2. Main 2-Column Body (36% Current Weather Hero | 64% 5-Day Forecast Cards)
                if (!snap.hasData) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(WeatherCardShape)
                            .background(CinemaSurface)
                            .border(1.dp, CinemaBorderSubtle, WeatherCardShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = state.errorHint
                                ?: if (state.isRefreshing) "Đang tải dự báo thời tiết ${snap.cityName}..." else "Bấm Cập nhật để tải dự báo thời tiết.",
                            color = CinemaTextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Left 36%: Current conditions
                        Column(
                            modifier = Modifier
                                .weight(0.36f)
                                .fillMaxHeight()
                                .clip(WeatherCardShape)
                                .background(CinemaSurface)
                                .border(1.dp, WeatherPillBorder, WeatherCardShape)
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "HIỆN TẠI · ${snap.cityName.uppercase()}",
                                    color = WeatherSkyAccent,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.5.sp
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Text(
                                        text = "${snap.tempC}°",
                                        style = WeatherTabular,
                                        color = Color.White,
                                        fontSize = 62.sp,
                                        lineHeight = 64.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Icon(
                                        imageVector = heroIcon,
                                        contentDescription = null,
                                        tint = heroTint,
                                        modifier = Modifier.size(48.dp)
                                    )
                                }
                                Text(
                                    text = WeatherForecastRepository.longConditionVi(snap.weatherCode),
                                    color = Color.White,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                val today = snap.daily.firstOrNull()
                                if (today != null) {
                                    Text(
                                        text = "Thấp nhất ${today.minTempC}°C  ·  Cao nhất ${today.maxTempC}°C",
                                        style = WeatherTabular,
                                        color = CinemaGold,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                WeatherMetricRow("Cảm giác thực", "${snap.feelsLikeC}°C")
                                WeatherMetricRow("Độ ẩm không khí", "${snap.humidityPct}%")
                                WeatherMetricRow("Tốc độ gió", "${snap.windKmh} km/h")
                                snap.daily.firstOrNull()?.let { today ->
                                    WeatherMetricRow("Khả năng mưa hôm nay", "${today.rainChancePct}%")
                                }
                            }
                        }

                        // Right 64%: 5-Day Forecast Columns
                        Column(
                            modifier = Modifier
                                .weight(0.64f)
                                .fillMaxHeight()
                                .clip(WeatherCardShape)
                                .background(CinemaSurface)
                                .border(1.dp, CinemaBorderSubtle, WeatherCardShape)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "DỰ BÁO 5 NGÀY TỚI",
                                color = WeatherSkyAccent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.5.sp
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                snap.daily.take(5).forEachIndexed { idx, day ->
                                    WeatherDayColumnCard(
                                        day = day,
                                        isToday = idx == 0,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // 3. Footer Bar (City Switcher + Refresh + Close — all always focusable!)
                val updatedStr = remember(snap.updatedEpochMs) {
                    WeatherForecastRepository.formatUpdatedTime(snap.updatedEpochMs)
                }
                val footerText = when {
                    state.errorHint != null -> state.errorHint.orEmpty()
                    updatedStr.isNotBlank() -> "Nguồn: Open-Meteo · Cập nhật $updatedStr · 10 tỉnh/thành Việt Nam"
                    else -> "Nguồn: Open-Meteo · Dự báo thời tiết Việt Nam"
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = footerText,
                        color = if (state.errorHint != null) CinemaGold else CinemaTextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    WeatherActionButton(
                        label = "◀ Đổi tỉnh",
                        isPrimary = false,
                        focusRequester = prevCityReq,
                        leftRequester = prevCityReq,
                        rightRequester = nextCityReq,
                        onClick = { repository.triggerStepCity(-1) }
                    )

                    WeatherActionButton(
                        label = "Đổi tỉnh ▶",
                        isPrimary = false,
                        focusRequester = nextCityReq,
                        leftRequester = prevCityReq,
                        rightRequester = refreshReq,
                        onClick = { repository.triggerStepCity(+1) }
                    )

                    WeatherActionButton(
                        label = if (state.isRefreshing) "Đang tải…" else "Cập nhật",
                        isPrimary = false,
                        focusRequester = refreshReq,
                        leftRequester = nextCityReq,
                        rightRequester = closeReq,
                        onClick = { repository.triggerRefresh(force = true) }
                    )

                    WeatherActionButton(
                        label = "Đóng",
                        isPrimary = true,
                        focusRequester = closeReq,
                        leftRequester = refreshReq,
                        rightRequester = closeReq,
                        onClick = onDismiss
                    )
                }
            }
        }
}

@Composable
private fun WeatherMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(WeatherDayCardBg)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = CinemaTextSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        Text(text = value, style = WeatherTabular, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun WeatherDayColumnCard(
    day: WeatherDailyItem,
    isToday: Boolean,
    modifier: Modifier = Modifier
) {
    val (iconVec, iconTint) = iconForWeatherCode(day.weatherCode)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(if (isToday) WeatherTodayCardBg else WeatherDayCardBg)
            .border(
                width = if (isToday) 1.25.dp else 0.75.dp,
                color = if (isToday) WeatherPillBorder else CinemaBorderSubtle,
                shape = RoundedCornerShape(13.dp)
            )
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = day.dayLabel,
                color = if (isToday) WeatherSkyAccent else Color.White,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
            Text(
                text = day.dateShort,
                style = WeatherTabular,
                color = CinemaTextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
        }

        Icon(
            imageVector = iconVec,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(34.dp)
        )

        Text(
            text = WeatherForecastRepository.shortConditionVi(day.weatherCode),
            color = CinemaTextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${day.maxTempC}°/${day.minTempC}°",
                style = WeatherTabular,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Mưa ${day.rainChancePct}%",
                style = WeatherTabular,
                color = if (day.rainChancePct >= 50) WeatherRainBlue else CinemaTextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WeatherActionButton(
    label: String,
    isPrimary: Boolean,
    focusRequester: FocusRequester,
    leftRequester: FocusRequester,
    rightRequester: FocusRequester,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    val bg = when {
        focused -> Color.White
        isPrimary -> Color(0xFF1F2A44)
        else -> CinemaSurface
    }
    val fg = if (focused) Color(0xFF0A0D14) else Color.White

    Box(
        modifier = Modifier
            .height(38.dp)
            .focusRequester(focusRequester)
            .focusProperties {
                left = leftRequester
                right = rightRequester
                up = focusRequester
                down = focusRequester
            }
            .clip(WeatherBtnShape)
            .background(bg)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = WeatherBtnShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
