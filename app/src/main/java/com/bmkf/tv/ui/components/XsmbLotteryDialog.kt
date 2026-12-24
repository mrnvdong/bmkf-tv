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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import com.bmkf.tv.data.daily.XsmbDayResult
import com.bmkf.tv.data.daily.XsmbLotteryRepository
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassRim
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaSurfaceFocused
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary

private val XsmbPillShape = RoundedCornerShape(16.dp)
private val XsmbModalShape = RoundedCornerShape(22.dp)
private val XsmbCardShape = RoundedCornerShape(15.dp)
private val XsmbBadgeShape = RoundedCornerShape(9.dp)
private val XsmbBtnShape = RoundedCornerShape(12.dp)

private val XsmbPillBg = Color(0xFF1A1416)
private val XsmbPillBorder = Color(0x55F5C518)
private val XsmbModalBg = Color(0xFF0C1019)
private val XsmbRowEvenBg = Color(0xFF121827)
private val XsmbRowOddBg = Color(0xFF171F31)
private val XsmbSpecialBg = Color(0x2AE50914)
private val XsmbSpecialBorder = Color(0x80F5C518)
private val XsmbSpecialRed = Color(0xFFFF5A5F)

private val XsmbTabularStyle = TextStyle(fontFeatureSettings = "tnum")

/**
 * Compact 48dp XSMB Quick Pill placed right beside the Home Family Daily Glance Strip
 * so parents can jump to Northern Vietnam Lottery results in 2 remote clicks (Down -> Right -> OK).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun XsmbHomeGlancePill(
    repository: XsmbLotteryRepository,
    upFocusRequesterProvider: () -> FocusRequester,
    leftFocusRequester: FocusRequester,
    pillFocusRequester: FocusRequester,
    onFocused: () -> Unit = {},
    onOpenXsmb: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by repository.state.collectAsState()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()

    Row(
        modifier = modifier
            .height(48.dp)
            .focusRequester(pillFocusRequester)
            .focusProperties {
                up = upFocusRequesterProvider()
                left = leftFocusRequester
                right = pillFocusRequester
            }
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clip(XsmbPillShape)
            .background(if (focused) CinemaSurfaceFocused else XsmbPillBg)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else XsmbPillBorder,
                shape = XsmbPillShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onOpenXsmb
            )
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "XỔ SỐ MIỀN BẮC",
                color = CinemaGold,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = state.homePillValue,
                style = XsmbTabularStyle,
                color = Color.White,
                fontSize = 15.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "▸",
            color = if (focused) Color.White else CinemaGold,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

/**
 * Full-screen Non-Scrolling 3-Meter Living-Room Northern Vietnam Lottery (XSMB) Board.
 * Rendered as an in-Activity overlay (single Window!) so physical Remote HOME, Voice, and Phone Remote
 * D-pad/OK/BACK keys ALWAYS work reliably without getting trapped behind a separate Dialog Window.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun XsmbLotteryDialog(
    repository: XsmbLotteryRepository,
    onDismiss: () -> Unit
) {
    val state by repository.state.collectAsState()
    var selectedDateLabel by remember { mutableStateOf<String?>(null) }
    var selectedDayIdx by remember { mutableIntStateOf(0) }
    var dialogHasFocus by remember { mutableStateOf(false) }

    val prevDayReq = remember { FocusRequester() }
    val nextDayReq = remember { FocusRequester() }
    val refreshReq = remember { FocusRequester() }
    val closeReq = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        repository.triggerRefresh(force = false)
    }

    // Preserve user's selected date across background refreshes instead of snapping back to day 0
    LaunchedEffect(state.days) {
        if (state.days.isEmpty()) {
            selectedDayIdx = 0
        } else {
            val anchored = selectedDateLabel?.let { lbl ->
                state.days.indexOfFirst { it.dateLabel == lbl }
            }?.takeIf { it >= 0 }
            selectedDayIdx = anchored ?: selectedDayIdx.coerceIn(0, state.days.lastIndex)
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        for (waitMs in longArrayOf(0L, 50L, 140L, 280L, 480L)) {
            if (dialogHasFocus) break
            if (waitMs > 0L) delay(waitMs)
            runCatching { closeReq.requestFocus() }
        }
    }

    val safeIdx = selectedDayIdx.coerceIn(0, (state.days.size - 1).coerceAtLeast(0))
    val activeDay = state.days.getOrNull(safeIdx)
    val canGoOlder = safeIdx + 1 < state.days.size
    val canGoNewer = safeIdx > 0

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
                    .clip(XsmbModalShape)
                    .background(XsmbModalBg)
                    .border(1.dp, CinemaGlassRim, XsmbModalShape)
                    .onFocusChanged { dialogHasFocus = it.hasFocus }
                    .padding(horizontal = 20.dp, vertical = 14.dp)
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
                        Box(
                            modifier = Modifier
                                .clip(XsmbBadgeShape)
                                .background(CinemaLiveRed)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "XSMB",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.6.sp
                            )
                        }
                        Text(
                            text = "KẾT QUẢ XỔ SỐ MIỀN BẮC",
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
                            .border(1.dp, XsmbPillBorder, RoundedCornerShape(50))
                            .padding(horizontal = 15.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = activeDay?.let {
                                val posTag = if (safeIdx == 0) "Mới nhất · " else ""
                                "$posTag${it.displayHeader}"
                            } ?: if (state.isRefreshing) "Đang tải kết quả…" else "Chưa có dữ liệu",
                            style = XsmbTabularStyle,
                            color = CinemaGold,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 2. Main 2-Column Non-Scrolling Body
                if (activeDay == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(XsmbCardShape)
                            .background(CinemaSurface)
                            .border(1.dp, CinemaBorderSubtle, XsmbCardShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = state.errorHint
                                ?: if (state.isRefreshing) "Đang tải kết quả Xổ Số Miền Bắc..." else "Chưa có dữ liệu. Bấm Cập nhật để tải lại.",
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
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        XsmbPrizeTableCard(
                            day = activeDay,
                            modifier = Modifier
                                .weight(0.66f)
                                .fillMaxHeight()
                        )
                        XsmbHeadLotoCard(
                            day = activeDay,
                            modifier = Modifier
                                .weight(0.34f)
                                .fillMaxHeight()
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 3. Footer Bar (Source/Hint + 4 D-Pad Trapped Buttons)
                val updatedStr = remember(state.updatedEpochMs) {
                    XsmbLotteryRepository.formatUpdatedTime(state.updatedEpochMs)
                }
                val footerText = when {
                    state.errorHint != null -> state.errorHint.orEmpty()
                    state.sourceLabel.isNotBlank() && updatedStr.isNotBlank() ->
                        "Nguồn: ${state.sourceLabel} · Cập nhật $updatedStr · Quay 18:15 hàng ngày"
                    else -> "Quay thưởng trực tiếp 18:15 hàng ngày"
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

                    XsmbActionButton(
                        label = "◀ Ngày trước",
                        enabled = canGoOlder,
                        isPrimary = false,
                        focusRequester = prevDayReq,
                        leftRequester = prevDayReq,
                        rightRequester = nextDayReq,
                        onClick = {
                            if (canGoOlder) {
                                val nextIdx = safeIdx + 1
                                selectedDayIdx = nextIdx
                                selectedDateLabel = state.days.getOrNull(nextIdx)?.dateLabel
                            }
                        }
                    )

                    XsmbActionButton(
                        label = "Ngày sau ▶",
                        enabled = canGoNewer,
                        isPrimary = false,
                        focusRequester = nextDayReq,
                        leftRequester = prevDayReq,
                        rightRequester = refreshReq,
                        onClick = {
                            if (canGoNewer) {
                                val nextIdx = (safeIdx - 1).coerceAtLeast(0)
                                selectedDayIdx = nextIdx
                                selectedDateLabel = state.days.getOrNull(nextIdx)?.dateLabel
                            }
                        }
                    )

                    XsmbActionButton(
                        label = if (state.isRefreshing) "Đang tải…" else "Cập nhật",
                        enabled = !state.isRefreshing,
                        isPrimary = false,
                        focusRequester = refreshReq,
                        leftRequester = nextDayReq,
                        rightRequester = closeReq,
                        onClick = {
                            if (!state.isRefreshing) {
                                repository.triggerRefresh(force = true)
                            }
                        }
                    )

                    XsmbActionButton(
                        label = "Đóng",
                        enabled = true,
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
private fun XsmbPrizeTableCard(
    day: XsmbDayResult,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(XsmbCardShape)
            .background(CinemaSurface)
            .border(1.dp, CinemaBorderSubtle, XsmbCardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Giải Đặc Biệt Highlight Banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1.45f)
                .clip(RoundedCornerShape(12.dp))
                .background(XsmbSpecialBg)
                .border(1.25.dp, XsmbSpecialBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "ĐB",
                color = CinemaGold,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.width(44.dp)
            )
            Text(
                text = day.special.toCharArray().joinToString(" "),
                style = XsmbTabularStyle,
                color = XsmbSpecialRed,
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .clip(XsmbBadgeShape)
                    .background(CinemaGold)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Đề ${day.specialLastTwo}",
                    style = XsmbTabularStyle,
                    color = Color(0xFF111318),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        XsmbPrizeRow("G1", listOf(day.first), isEven = false, fontSizeSp = 20, modifier = Modifier.weight(0.95f))
        XsmbPrizeRow("G2", day.second, isEven = true, fontSizeSp = 19, modifier = Modifier.weight(0.95f))
        XsmbTwoLinePrizeRow("G3", day.third, isEven = false, fontSizeSp = 16.5f, modifier = Modifier.weight(1.35f))
        XsmbPrizeRow("G4", day.fourth, isEven = true, fontSizeSp = 18, modifier = Modifier.weight(0.95f))
        XsmbTwoLinePrizeRow("G5", day.fifth, isEven = false, fontSizeSp = 16.5f, modifier = Modifier.weight(1.35f))
        XsmbPrizeRow("G6", day.sixth, isEven = true, fontSizeSp = 19, modifier = Modifier.weight(0.95f))
        XsmbPrizeRow("G7", day.seventh, isEven = false, fontSizeSp = 21, highlightColor = CinemaGold, modifier = Modifier.weight(1.0f))
    }
}

@Composable
private fun XsmbPrizeRow(
    label: String,
    numbers: List<String>,
    isEven: Boolean,
    fontSizeSp: Int,
    highlightColor: Color = Color.White,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(if (isEven) XsmbRowEvenBg else XsmbRowOddBg)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = CinemaTextSecondary,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.width(44.dp)
        )
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            numbers.forEach { n ->
                Text(
                    text = n,
                    style = XsmbTabularStyle,
                    color = highlightColor,
                    fontSize = fontSizeSp.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun XsmbTwoLinePrizeRow(
    label: String,
    numbers: List<String>,
    isEven: Boolean,
    fontSizeSp: Float,
    modifier: Modifier = Modifier
) {
    val firstRow = numbers.take(3)
    val secondRow = numbers.drop(3)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(if (isEven) XsmbRowEvenBg else XsmbRowOddBg)
            .padding(horizontal = 14.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = CinemaTextSecondary,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.width(44.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                firstRow.forEach { n ->
                    Text(
                        text = n,
                        style = XsmbTabularStyle,
                        color = Color.White,
                        fontSize = fontSizeSp.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
            if (secondRow.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    secondRow.forEach { n ->
                        Text(
                            text = n,
                            style = XsmbTabularStyle,
                            color = Color.White,
                            fontSize = fontSizeSp.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun XsmbHeadLotoCard(
    day: XsmbDayResult,
    modifier: Modifier = Modifier
) {
    val headRows = remember(day) { day.lotoByHead() }
    val dbTail = day.specialLastTwo

    Column(
        modifier = modifier
            .clip(XsmbCardShape)
            .background(CinemaSurface)
            .border(1.dp, CinemaBorderSubtle, XsmbCardShape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "BẢNG ĐẦU LÔ TÔ",
                color = CinemaGold,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )
            val prizeCount = day.allPrizes.size
            Text(
                text = if (prizeCount >= 27) "$prizeCount giải" else "Đang quay ($prizeCount/27)",
                color = if (prizeCount >= 27) CinemaTextSecondary else CinemaGold,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        headRows.forEach { (head, tails) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (head % 2 == 0) XsmbRowEvenBg else XsmbRowOddBg)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "$head",
                    style = XsmbTabularStyle,
                    color = CinemaGold,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.width(20.dp)
                )
                if (tails.isEmpty()) {
                    Text(
                        text = "—",
                        color = CinemaTextSecondary,
                        fontSize = 15.sp
                    )
                } else {
                    val baseFont = when {
                        tails.size >= 8 -> 13.sp
                        tails.size >= 6 -> 14.5.sp
                        else -> 16.sp
                    }
                    val dbFont = (baseFont.value + 1.2f).sp
                    val gap = if (tails.size >= 7) " " else "  "
                    val lineText = remember(tails, dbTail, baseFont) {
                        buildAnnotatedString {
                            tails.forEachIndexed { idx, t ->
                                if (idx > 0) append(gap)
                                if (t == dbTail) {
                                    withStyle(
                                        SpanStyle(
                                            color = XsmbSpecialRed,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = dbFont
                                        )
                                    ) {
                                        append(t)
                                    }
                                } else {
                                    withStyle(
                                        SpanStyle(
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = baseFont
                                        )
                                    ) {
                                        append(t)
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        text = lineText,
                        style = XsmbTabularStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun XsmbActionButton(
    label: String,
    enabled: Boolean,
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
    val fg = when {
        focused && !enabled -> Color(0xFF475569)
        focused -> Color(0xFF0A0D14)
        !enabled -> CinemaTextMuted.copy(alpha = 0.60f)
        else -> Color.White
    }

    // Keep ALL footer buttons focusable even when disabled so D-pad Left/Right never traps!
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
            .clip(XsmbBtnShape)
            .background(bg)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = XsmbBtnShape
            )
            .clickable(
                enabled = true,
                interactionSource = interaction,
                indication = null,
                onClick = { if (enabled) onClick() }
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
