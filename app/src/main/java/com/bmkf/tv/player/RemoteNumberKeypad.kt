package com.bmkf.tv.player

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bmkf.tv.data.model.LiveChannel
import com.bmkf.tv.ui.components.ChannelLogoBadge
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaTextSecondary

/**
 * Unified TV remote numeric keypad helpers shared across BMKF TV (`MainActivity`)
 * and fullscreen Live TV (`LiveTvActivity`).
 *
 * Designed for physical TV box remotes (FPT Play 650 IR/BT, Android TV HID/Numpad):
 * - Accepts both top-row `KEYCODE_0..KEYCODE_9` and `KEYCODE_NUMPAD_0..KEYCODE_NUMPAD_9`
 * - Commits 1-2 digits after 1.25s (3 digits after 450ms) OR immediately on OK / ENTER
 * - Single `0` recalls the previous channel (in Live TV) or opens the last watched channel (on Home)
 * - Supports `KEYCODE_LAST_CHANNEL` and `KEYCODE_TV`
 */
object RemoteNumberKeypad {

    const val MAX_DIGITS = 3
    const val AUTO_COMMIT_DELAY_MS = 1_250L
    const val FULL_DIGITS_COMMIT_DELAY_MS = 450L

    fun extractDigit(keyCode: Int): Int? = when (keyCode) {
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
        else -> null
    }

    fun isCommitKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

    fun isCancelKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE

    fun isLastChannelKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_LAST_CHANNEL

    fun isLiveTvShortcutKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_TV

    fun appendDigit(current: String, digit: Int): String {
        if (digit !in 0..9) return current
        if (current == "0") {
            return if (digit == 0) "0" else digit.toString()
        }
        if (current.length >= MAX_DIGITS) return current
        return current + digit.toString()
    }

    fun commitDelayMs(buffer: String): Long =
        if (buffer.length >= MAX_DIGITS) FULL_DIGITS_COMMIT_DELAY_MS else AUTO_COMMIT_DELAY_MS

    /**
     * Resolves a dialed channel number cleanly against visible channels.
     * Guarantees `1..10` strictly map 1:1 to `VTV1..VTV10` (never silently opening the wrong channel).
     */
    fun resolveChannelNumber(number: Int, visibleChannels: List<LiveChannel>): LiveChannel? {
        if (number <= 0 || visibleChannels.isEmpty()) return null
        if (number in 1..10) {
            val expectedId = "vtv$number"
            return visibleChannels.firstOrNull { it.id == expectedId }
        }
        return visibleChannels.firstOrNull { it.number == number }
    }
}

private val DialOsdShape = RoundedCornerShape(20.dp)

/**
 * Large, high-contrast 3m-readable TV Channel Dial OSD tuned for elderly viewers.
 */
@Composable
fun ChannelDialOsd(
    digitBuffer: String,
    matchedChannel: LiveChannel?,
    isRecallZero: Boolean,
    recallLabel: String,
    modifier: Modifier = Modifier
) {
    if (digitBuffer.isEmpty()) return
    val num = digitBuffer.toIntOrNull()
    val hasValidTarget = isRecallZero || matchedChannel != null
    val borderColor = when {
        isRecallZero -> CinemaLiveGreen.copy(alpha = 0.85f)
        matchedChannel != null -> Color.White.copy(alpha = 0.85f)
        else -> CinemaLiveRed.copy(alpha = 0.72f)
    }

    Row(
        modifier = modifier
            .widthIn(max = 460.dp)
            .clip(DialOsdShape)
            .background(CinemaGlassStrong)
            .border(1.5.dp, borderColor, DialOsdShape)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = if (isRecallZero) "0" else digitBuffer.padStart(2, '0'),
            color = Color.White,
            fontSize = 40.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.sp
        )

        if (matchedChannel != null && !isRecallZero) {
            ChannelLogoBadge(
                channel = matchedChannel,
                transparentContainer = true,
                modifier = Modifier.size(width = 56.dp, height = 38.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = when {
                    isRecallZero -> recallLabel
                    matchedChannel != null -> matchedChannel.name
                    else -> "Không có kênh số ${num ?: digitBuffer}"
                },
                color = if (hasValidTarget) Color.White else CinemaLiveRed,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = when {
                    isRecallZero -> "Bấm OK để chuyển ngay"
                    matchedChannel != null -> "Tự chuyển kênh · Bấm OK để mở ngay"
                    else -> "Bấm 1–10 cho VTV1–VTV10 hoặc số kênh"
                },
                color = CinemaTextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
