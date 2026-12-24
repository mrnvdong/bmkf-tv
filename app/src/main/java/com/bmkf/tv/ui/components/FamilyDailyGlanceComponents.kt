package com.bmkf.tv.ui.components

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.bmkf.tv.data.daily.FamilyDailyInfoRepository
import com.bmkf.tv.data.daily.GoldQuoteItem
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import com.bmkf.tv.ui.theme.CinemaVoiceBlue
import java.util.Locale

private val GlanceStripShape = RoundedCornerShape(16.dp)
private val GlanceActionPillShape = RoundedCornerShape(50)
private val DetailModalShape = RoundedCornerShape(22.dp)
private val DetailCardShape = RoundedCornerShape(15.dp)
private val MilestoneBannerShape = RoundedCornerShape(10.dp)
private val ModalActionBtnShape = RoundedCornerShape(12.dp)

private val GlanceStripBg = Color(0xFF101522)
private val DetailModalBg = Color(0xFF0C1019)
private val MilestoneBannerBg = Color(0x24F5C518)
private val MilestoneBannerBorder = Color(0x59F5C518)
private val MilestoneBannerText = Color(0xFFFDE68A)

private val TabularValueStyle = TextStyle(
    fontFeatureSettings = "tnum"
)

/**
 * 48dp Single-Focus Living-Room Family Glance Strip positioned immediately below the 6-App Dock.
 *
 * Performance & 10-foot UX invariants (ARM Mali-470 MP, 960x540dp @ 3 meters):
 * - Leaf StateFlow collection: market price refreshes NEVER recompose LauncherHomeScreen or shelves.
 * - Single focus stop (no 4 horizontal stops); DPAD_UP restores exact last-focused Dock tile.
 * - Pure White 2.25dp focus border, zero Modifier.blur(), zero marquee/blinking animations.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FamilyDailyGlanceStrip(
    repository: FamilyDailyInfoRepository,
    upFocusRequesterProvider: () -> FocusRequester,
    stripFocusRequester: FocusRequester,
    rightFocusRequester: FocusRequester? = null,
    horizontalPadding: androidx.compose.ui.unit.Dp = 36.dp,
    compactForWeatherBar: Boolean = false,
    onFocused: () -> Unit = {},
    onOpenDetail: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by repository.state.collectAsState()

    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .height(48.dp)
            .focusRequester(stripFocusRequester)
            .focusProperties {
                up = upFocusRequesterProvider()
                left = stripFocusRequester
                right = rightFocusRequester ?: stripFocusRequester
            }
            .onFocusChanged { fs ->
                if (fs.isFocused) onFocused()
            }
            .clip(GlanceStripShape)
            .background(if (focused) CinemaSurfaceFocused else GlanceStripBg)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = GlanceStripShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onOpenDetail
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlanceMetricCell(
            label = state.lunar.homeStripLabel,
            labelColor = CinemaGold,
            value = state.lunar.homeStripValue,
            modifier = Modifier.weight(1.38f)
        )

        StripHairlineDivider()

        GlanceMetricCell(
            label = state.homeGoldLabel,
            labelColor = CinemaGold,
            value = state.homeGoldValue,
            modifier = Modifier.weight(1.18f)
        )

        if (!compactForWeatherBar) {
            StripHairlineDivider()

            GlanceMetricCell(
                label = state.homeUsdLabel,
                labelColor = CinemaVoiceBlue,
                value = state.homeUsdValue,
                modifier = Modifier.weight(0.76f)
            )
        }

        StripHairlineDivider()

        GlanceMetricCell(
            label = state.homeFuelLabel,
            labelColor = CinemaLiveGreen,
            value = state.homeFuelValue,
            modifier = Modifier.weight(if (compactForWeatherBar) 0.96f else 0.84f)
        )

        Spacer(Modifier.width(6.dp))

        Text(
            text = "▸",
            color = if (focused) Color.White else CinemaTextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
    }
}

@Composable
private fun GlanceMetricCell(
    label: String,
    labelColor: Color,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            color = labelColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.4.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = TabularValueStyle,
            color = CinemaTextPrimary,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StripHairlineDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .width(1.dp)
            .height(22.dp)
            .background(CinemaBorderSubtle)
    )
}

/**
 * Full-screen Non-Scrolling 2-Column Living-Room Board for 60+ Vietnamese Parents (3-meter viewing distance).
 * - Left 38%: Big Lunar Date, Solar Date, Can Chi (Year/Month/Day), Solar Term, Rằm/Mùng 1 countdown & Giờ Hoàng Đạo.
 * - Right 62%: 3 crisp cards — Gold (SJC + Nhẫn 9999 + World), Vietcombank FX (USD + EUR/JPY), Petrolimex Fuel.
 * - Focus strictly locked between [Làm mới giá] and [Đóng] so D-pad cursor can never get lost.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FamilyDailyDetailDialog(
    repository: FamilyDailyInfoRepository,
    onOpenWeather: (() -> Unit)? = null,
    onOpenXsmb: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val state by repository.state.collectAsState()
    val scope = rememberCoroutineScope()
    val weatherRequester = remember { FocusRequester() }
    val xsmbRequester = remember { FocusRequester() }
    val refreshRequester = remember { FocusRequester() }
    val closeRequester = remember { FocusRequester() }
    var dialogHasFocus by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repository.recomputeUiState()
        runCatching { repository.refreshIfStale(force = false) }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        for (waitMs in longArrayOf(0L, 50L, 140L, 280L, 480L)) {
            if (dialogHasFocus) break
            if (waitMs > 0L) delay(waitMs)
            runCatching { closeRequester.requestFocus() }
        }
    }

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
                    .clip(DetailModalShape)
                    .background(DetailModalBg)
                    .border(1.dp, CinemaGlassRim, DetailModalShape)
                    .onFocusChanged { dialogHasFocus = it.hasFocus }
                    .padding(horizontal = 20.dp, vertical = 15.dp)
            ) {
                // 1. Header Bar
                val lunar = state.lunar
                val solarHeader = remember(lunar.solarDay, lunar.solarMonth, lunar.solarYear, lunar.weekdayVi) {
                    "%s, %02d/%02d/%04d Dương lịch".format(
                        Locale.US,
                        lunar.weekdayVi,
                        lunar.solarDay,
                        lunar.solarMonth,
                        lunar.solarYear
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Tiện ích Gia đình  ·  Lịch Âm & Giá Thị trường",
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.3).sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(GlanceActionPillShape)
                            .background(CinemaSurface)
                            .border(1.dp, CinemaBorderSubtle, GlanceActionPillShape)
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = solarHeader,
                            style = TabularValueStyle,
                            color = CinemaTextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(Modifier.height(11.dp))

                // 2. Asymmetric 2-Column Non-Scrolling Body (38% Lunar Almanac | 62% 3 Market Cards)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Left 38% — Vietnamese Lunar Almanac Card
                    LunarAlmanacDetailCard(
                        state = state,
                        modifier = Modifier
                            .weight(0.38f)
                            .fillMaxHeight()
                    )

                    // Right 62% — 3 Stacked Market Cards (Gold | Vietcombank FX | Petrolimex Fuel)
                    Column(
                        modifier = Modifier
                            .weight(0.62f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GoldMarketDetailCard(
                            state = state,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1.06f)
                        )
                        CurrencyMarketDetailCard(
                            state = state,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.97f)
                        )
                        FuelMarketDetailCard(
                            state = state,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.97f)
                        )
                    }
                }

                Spacer(Modifier.height(11.dp))

                // 3. Footer Status Line + Strictly Trapped 2-Button D-Pad Action Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = state.updatedStatusLine,
                        color = if (state.lastErrorHint != null) CinemaGold else CinemaTextMuted,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (onOpenWeather != null) {
                        FamilyModalActionButton(
                            label = "Thời tiết",
                            isPrimary = false,
                            focusRequester = weatherRequester,
                            leftRequester = weatherRequester,
                            rightRequester = if (onOpenXsmb != null) xsmbRequester else refreshRequester,
                            onClick = onOpenWeather
                        )
                    }

                    if (onOpenXsmb != null) {
                        FamilyModalActionButton(
                            label = "Xổ Số MB",
                            isPrimary = false,
                            focusRequester = xsmbRequester,
                            leftRequester = if (onOpenWeather != null) weatherRequester else xsmbRequester,
                            rightRequester = refreshRequester,
                            onClick = onOpenXsmb
                        )
                    }

                    FamilyModalActionButton(
                        label = if (state.isRefreshing) "Đang cập nhật…" else "Làm mới giá",
                        isPrimary = false,
                        focusRequester = refreshRequester,
                        leftRequester = when {
                            onOpenXsmb != null -> xsmbRequester
                            onOpenWeather != null -> weatherRequester
                            else -> refreshRequester
                        },
                        rightRequester = closeRequester,
                        onClick = {
                            if (!state.isRefreshing) {
                                scope.launch {
                                    runCatching { repository.refreshIfStale(force = true) }
                                }
                            }
                        }
                    )

                    FamilyModalActionButton(
                        label = "Đóng",
                        isPrimary = true,
                        focusRequester = closeRequester,
                        leftRequester = refreshRequester,
                        rightRequester = closeRequester,
                        onClick = onDismiss
                    )
                }
            }
        }
}

@Composable
private fun LunarAlmanacDetailCard(
    state: com.bmkf.tv.data.daily.FamilyDailyUiState,
    modifier: Modifier = Modifier
) {
    val lunar = state.lunar
    val bigDigits = remember(lunar.lunar.day, lunar.lunar.month) {
        "%02d/%02d".format(Locale.US, lunar.lunar.day, lunar.lunar.month)
    }
    val monthTitle = remember(lunar.lunar.month, lunar.lunar.isLeapMonth, lunar.yearCanChi) {
        val leapTxt = if (lunar.lunar.isLeapMonth) " (Tháng nhuận)" else ""
        "Tháng ${lunar.lunar.month}$leapTxt · Năm ${lunar.yearCanChi}"
    }

    Column(
        modifier = modifier
            .clip(DetailCardShape)
            .background(CinemaSurface)
            .border(1.dp, CinemaBorderSubtle, DetailCardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "LỊCH ÂM VIỆT NAM",
                color = CinemaGold,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = bigDigits,
                    style = TabularValueStyle,
                    color = Color.White,
                    fontSize = 44.sp,
                    lineHeight = 46.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1.0).sp
                )
                Text(
                    text = "Âm lịch",
                    color = CinemaGold,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            Text(
                text = monthTitle,
                color = CinemaTextPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MilestoneBannerShape)
                    .background(MilestoneBannerBg)
                    .border(1.dp, MilestoneBannerBorder, MilestoneBannerShape)
                    .padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Text(
                    text = lunar.holidayOrMilestoneVi,
                    color = MilestoneBannerText,
                    fontSize = 13.sp,
                    lineHeight = 17.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(CinemaBorderSubtle)
            )
            AlmanacKeyValueRow(
                label = "Dương lịch",
                value = "${lunar.weekdayVi}, %02d/%02d/%04d".format(Locale.US, lunar.solarDay, lunar.solarMonth, lunar.solarYear)
            )
            AlmanacKeyValueRow(
                label = "Can chi ngày",
                value = "Ngày ${lunar.dayCanChi} · Tháng ${lunar.monthCanChi}"
            )
            AlmanacKeyValueRow(
                label = "Tiết khí",
                value = lunar.solarTermVi
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Giờ Hoàng Đạo hôm nay:",
                    color = CinemaTextSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = lunar.auspiciousHoursVi,
                    color = CinemaTextPrimary.copy(alpha = 0.92f),
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AlmanacKeyValueRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = CinemaTextMuted,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            color = CinemaTextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun GoldMarketDetailCard(
    state: com.bmkf.tv.data.daily.FamilyDailyUiState,
    modifier: Modifier = Modifier
) {
    val market = state.market
    val sjc: GoldQuoteItem? = market.goldQuotes.firstOrNull { it.code == "SJC" } ?: market.goldQuotes.firstOrNull()
    val ring: GoldQuoteItem? = market.goldQuotes.firstOrNull { it.code == "RING_9999" || it.code == "BTMC_9999" }

    val rightHeader = remember(market.worldGoldUsdPerOz) {
        val world = market.worldGoldUsdPerOz
        if (world != null && world > 500.0) {
            val formattedWorld = FamilyDailyInfoRepository.formatDotVnd(world.toLong())
            "SJC niêm yết  ·  Thế giới: $formattedWorld USD/oz"
        } else {
            "SJC niêm yết (triệu đồng / lượng)"
        }
    }

    Column(
        modifier = modifier
            .clip(DetailCardShape)
            .background(CinemaSurface)
            .border(1.dp, CinemaBorderSubtle, DetailCardShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "GIÁ VÀNG HÔM NAY",
                color = CinemaGold,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )
            Text(
                text = rightHeader,
                style = TabularValueStyle,
                color = CinemaTextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (sjc != null) {
            val buyTr = FamilyDailyInfoRepository.formatTrieuPerLuong(sjc.buyPerLuongVnd)
            val sellTr = FamilyDailyInfoRepository.formatTrieuPerLuong(sjc.sellPerLuongVnd)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = sjc.label,
                    color = Color.White,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Mua $buyTr",
                        style = TabularValueStyle,
                        color = CinemaTextSecondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Bán $sellTr tr/lượng",
                        style = TabularValueStyle,
                        color = CinemaGold,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val secondaryLeft = if (ring != null && ring.code != sjc.code) {
                    val rBuy = FamilyDailyInfoRepository.formatTrieuPerLuong(ring.buyPerLuongVnd)
                    val rSell = FamilyDailyInfoRepository.formatTrieuPerLuong(ring.sellPerLuongVnd)
                    "${ring.label}: Mua $rBuy · Bán $rSell tr/lượng"
                } else {
                    val perChi = FamilyDailyInfoRepository.formatTrieuPerChi(sjc.sellPerLuongVnd)
                    "Quy đổi lẻ 1 chỉ: ≈ $perChi tr/chỉ"
                }
                Text(
                    text = secondaryLeft,
                    style = TabularValueStyle,
                    color = CinemaTextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.width(10.dp))

                val deltaText = if (sjc.changeSellPerLuongVnd != 0L) {
                    FamilyDailyInfoRepository.formatGoldDeltaVi(sjc.changeSellPerLuongVnd)
                } else {
                    "≈ ${FamilyDailyInfoRepository.formatTrieuPerChi(sjc.sellPerLuongVnd)} tr/chỉ"
                }
                val deltaColor = when {
                    sjc.changeSellPerLuongVnd > 0L -> CinemaLiveGreen
                    sjc.changeSellPerLuongVnd < 0L -> CinemaLiveRed
                    else -> CinemaTextMuted
                }
                Text(
                    text = deltaText,
                    style = TabularValueStyle,
                    color = deltaColor,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        } else {
            WaitingMarketRow(text = if (state.isRefreshing) "Đang tải bảng giá Vàng SJC & Nhẫn 9999…" else "Chưa có dữ liệu giá Vàng · Nhấn Làm mới giá")
        }
    }
}

@Composable
private fun CurrencyMarketDetailCard(
    state: com.bmkf.tv.data.daily.FamilyDailyUiState,
    modifier: Modifier = Modifier
) {
    val market = state.market
    val usd = market.currencyQuotes.firstOrNull { it.code.equals("USD", ignoreCase = true) }

    Column(
        modifier = modifier
            .clip(DetailCardShape)
            .background(CinemaSurface)
            .border(1.dp, CinemaBorderSubtle, DetailCardShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TỶ GIÁ NGOẠI TỆ",
                color = CinemaVoiceBlue,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )
            Text(
                text = market.fxSourceLabel.ifBlank { "Vietcombank niêm yết" },
                color = CinemaTextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (usd != null && usd.sellVnd > 0L) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "1 Đô la Mỹ (USD)",
                    color = Color.White,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Text(
                    text = "Bán ra  ${FamilyDailyInfoRepository.formatDotVnd(usd.sellVnd)} đ",
                    style = TabularValueStyle,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            val subLine = buildString {
                if (usd.buyCashVnd > 0L) {
                    append("Mua tiền mặt: ${FamilyDailyInfoRepository.formatDotVnd(usd.buyCashVnd)} đ")
                }
                if (usd.buyTransferVnd > 0L) {
                    if (isNotEmpty()) append("   ·   ")
                    append("Mua chuyển khoản: ${FamilyDailyInfoRepository.formatDotVnd(usd.buyTransferVnd)} đ")
                }
            }

            Text(
                text = subLine,
                style = TabularValueStyle,
                color = CinemaTextSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            WaitingMarketRow(text = if (state.isRefreshing) "Đang tải tỷ giá USD Vietcombank…" else "Chưa có dữ liệu tỷ giá USD · Nhấn Làm mới giá")
        }
    }
}

@Composable
private fun FuelMarketDetailCard(
    state: com.bmkf.tv.data.daily.FamilyDailyUiState,
    modifier: Modifier = Modifier
) {
    val market = state.market
    val ron95Iii = market.fuelQuotes.firstOrNull { it.id == "RON95_III" }
    val ron95V = market.fuelQuotes.firstOrNull { it.id == "RON95_V" }
    val primaryRon95 = ron95Iii ?: ron95V ?: market.fuelQuotes.firstOrNull()
    val e5 = market.fuelQuotes.firstOrNull { it.id == "E5_RON92" }
    val diesel = market.fuelQuotes.firstOrNull { it.id == "DO_005S" }
        ?: market.fuelQuotes.firstOrNull { it.id == "DO_0001S" }

    val cycleBadge = remember(market.fuelEffectiveEpochMs, market.fuelUpdatedEpochMs, market.fuelSourceLabel) {
        val now = System.currentTimeMillis()
        val refTs = if (market.fuelEffectiveEpochMs > 0L) market.fuelEffectiveEpochMs else market.fuelUpdatedEpochMs
        val isStaleCache = refTs > 0L && (now - refTs) > 10L * 24 * 60 * 60_000L
        val cycleText = FamilyDailyInfoRepository.formatFuelCycleDateVi(market.fuelEffectiveEpochMs)
        val src = market.fuelSourceLabel.ifBlank { "Petrolimex" }
        when {
            isStaleCache -> "Lưu cũ (${cycleText.ifBlank { src }}) · Cần kết nối mạng" to true
            cycleText.isNotBlank() -> "$src HQ · $cycleText · Vùng 1 (đ/lít)" to false
            else -> "$src · Vùng 1 (đồng/lít)" to false
        }
    }

    Column(
        modifier = modifier
            .clip(DetailCardShape)
            .background(CinemaSurface)
            .border(1.dp, CinemaBorderSubtle, DetailCardShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "GIÁ XĂNG DẦU BÁN LẺ",
                color = CinemaLiveGreen,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )
            Text(
                text = cycleBadge.first,
                style = TabularValueStyle,
                color = if (cycleBadge.second) CinemaGold else CinemaTextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (primaryRon95 != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = primaryRon95.label,
                    color = Color.White,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (primaryRon95.changeZone1Vnd != 0L) {
                        val deltaStr = FamilyDailyInfoRepository.formatFuelDeltaVi(primaryRon95.changeZone1Vnd)
                        // Dropping fuel price (< 0) is favorable for households -> green; price hike (> 0) -> warm red
                        val deltaCol = if (primaryRon95.changeZone1Vnd < 0L) CinemaLiveGreen else CinemaLiveRed
                        Text(
                            text = deltaStr,
                            style = TabularValueStyle,
                            color = deltaCol,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "${FamilyDailyInfoRepository.formatDotVnd(primaryRon95.zone1Vnd)} đ/lít",
                        style = TabularValueStyle,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            fun compactDelta(delta: Long): String {
                if (delta == 0L) return ""
                val absStr = FamilyDailyInfoRepository.formatDotVnd(kotlin.math.abs(delta))
                return if (delta < 0L) " (▼$absStr)" else " (▲$absStr)"
            }

            val subFuel = buildString {
                if (ron95V != null && ron95Iii != null) {
                    append("95-V: ${FamilyDailyInfoRepository.formatDotVnd(ron95V.zone1Vnd)} đ")
                }
                if (e5 != null) {
                    if (isNotEmpty()) append("  ·  ")
                    append("E5: ${FamilyDailyInfoRepository.formatDotVnd(e5.zone1Vnd)} đ${compactDelta(e5.changeZone1Vnd)}")
                }
                if (diesel != null) {
                    if (isNotEmpty()) append("  ·  ")
                    append("Dầu DO: ${FamilyDailyInfoRepository.formatDotVnd(diesel.zone1Vnd)} đ${compactDelta(diesel.changeZone1Vnd)}")
                }
                if (isEmpty() && primaryRon95.zone2Vnd > 0L) {
                    append("Giá Vùng 2: ${FamilyDailyInfoRepository.formatDotVnd(primaryRon95.zone2Vnd)} đ/lít")
                }
            }

            Text(
                text = subFuel,
                style = TabularValueStyle,
                color = CinemaTextSecondary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            WaitingMarketRow(text = if (state.isRefreshing) "Đang tải bảng giá Xăng Dầu Petrolimex…" else "Chưa có dữ liệu giá Xăng Dầu · Nhấn Làm mới giá")
        }
    }
}

@Composable
private fun WaitingMarketRow(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = text,
            color = CinemaTextMuted,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FamilyModalActionButton(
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
        isPrimary -> CinemaSurfaceFocused
        else -> CinemaSurface
    }
    val fg = when {
        focused -> CinemaBackground
        else -> CinemaTextPrimary
    }
    val borderCol = if (focused) Color.White else CinemaGlassRim

    Box(
        modifier = Modifier
            .focusRequester(focusRequester)
            .focusProperties {
                left = leftRequester
                right = rightRequester
                up = focusRequester
                down = focusRequester
            }
            .onPreviewKeyEvent { ev ->
                val nk = ev.nativeKeyEvent
                if (nk.action == KeyEvent.ACTION_DOWN &&
                    (nk.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || nk.keyCode == KeyEvent.KEYCODE_ENTER) &&
                    nk.repeatCount == 0
                ) {
                    onClick()
                    true
                } else {
                    false
                }
            }
            .clip(ModalActionBtnShape)
            .background(bg)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = borderCol,
                shape = ModalActionBtnShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 20.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
