package com.bmkf.tv.ui.components

import android.view.KeyEvent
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bmkf.tv.data.security.ParentalPinManager
import com.bmkf.tv.data.security.PinVerifyResult
import com.bmkf.tv.ui.theme.CinemaActiveRim
import com.bmkf.tv.ui.theme.CinemaBackground
import com.bmkf.tv.ui.theme.CinemaBorderSubtle
import com.bmkf.tv.ui.theme.CinemaGlassActive
import com.bmkf.tv.ui.theme.CinemaGlassStrong
import com.bmkf.tv.ui.theme.CinemaGold
import com.bmkf.tv.ui.theme.CinemaLiveGreen
import com.bmkf.tv.ui.theme.CinemaLiveRed
import com.bmkf.tv.ui.theme.CinemaSurface
import com.bmkf.tv.ui.theme.CinemaTextMuted
import com.bmkf.tv.ui.theme.CinemaTextPrimary
import com.bmkf.tv.ui.theme.CinemaTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class ParentalPinMode {
    /** Verify existing 4-digit PIN to turn OFF `hideAdultContent`. */
    UNLOCK_ADULT,
    /** First-time 4-digit PIN setup + immediately turn OFF `hideAdultContent`. */
    SETUP_AND_UNLOCK,
    /** First-time 4-digit PIN setup while keeping `hideAdultContent = true`. */
    SETUP_ONLY,
    /** Verify existing PIN -> enter new 4-digit PIN -> confirm new 4-digit PIN. */
    CHANGE_PIN
}

private enum class PinWizardStep {
    VERIFY_CURRENT,
    ENTER_NEW,
    CONFIRM_NEW
}

private val PinSheetShape = RoundedCornerShape(20.dp)
private val PinSlotShape = RoundedCornerShape(12.dp)
private val PinKeyShape = RoundedCornerShape(12.dp)
private val PinBadgeShape = RoundedCornerShape(6.dp)

@Composable
fun ParentalPinDialog(
    mode: ParentalPinMode,
    currentPinHash: String,
    onPinUnlocked: () -> Unit,
    onPinUpdated: (newPinHash: String, unlockAdultAfterSetup: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val firstKeyFocusRequester = remember { FocusRequester() }
    val backdropInteraction = remember { MutableInteractionSource() }

    var step by remember(mode) {
        mutableStateOf(
            when (mode) {
                ParentalPinMode.UNLOCK_ADULT,
                ParentalPinMode.CHANGE_PIN -> PinWizardStep.VERIFY_CURRENT
                ParentalPinMode.SETUP_AND_UNLOCK,
                ParentalPinMode.SETUP_ONLY -> PinWizardStep.ENTER_NEW
            }
        )
    }
    var digits by remember(mode) { mutableStateOf("") }
    var draftNewPin by remember(mode) { mutableStateOf("") }
    var errorMessage by remember(mode) { mutableStateOf<String?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var lockoutSeconds by remember {
        mutableIntStateOf(ParentalPinManager.defaultTracker.remainingLockoutSeconds())
    }

    LaunchedEffect(Unit) {
        delay(45L)
        runCatching { firstKeyFocusRequester.requestFocus() }
    }

    LaunchedEffect(lockoutSeconds > 0) {
        while (lockoutSeconds > 0) {
            delay(500L)
            lockoutSeconds = ParentalPinManager.defaultTracker.remainingLockoutSeconds()
        }
    }

    fun handleCompletePin(completedPin: String) {
        when (step) {
            PinWizardStep.VERIFY_CURRENT -> {
                when (val res = ParentalPinManager.defaultTracker.attemptVerify(completedPin, currentPinHash)) {
                    is PinVerifyResult.Success -> {
                        errorMessage = null
                        if (mode == ParentalPinMode.UNLOCK_ADULT) {
                            onPinUnlocked()
                        } else {
                            digits = ""
                            step = PinWizardStep.ENTER_NEW
                        }
                    }
                    is PinVerifyResult.WrongPin -> {
                        digits = ""
                        errorMessage = "Mã PIN không đúng (còn ${res.remainingAttempts} lần thử)"
                    }
                    is PinVerifyResult.LockedOut -> {
                        digits = ""
                        lockoutSeconds = res.remainingSeconds
                        errorMessage = null
                    }
                }
            }

            PinWizardStep.ENTER_NEW -> {
                draftNewPin = completedPin
                digits = ""
                errorMessage = null
                step = PinWizardStep.CONFIRM_NEW
            }

            PinWizardStep.CONFIRM_NEW -> {
                if (completedPin == draftNewPin) {
                    val hashed = ParentalPinManager.hashPin(completedPin)
                    onPinUpdated(hashed, mode == ParentalPinMode.SETUP_AND_UNLOCK)
                } else {
                    digits = ""
                    draftNewPin = ""
                    step = PinWizardStep.ENTER_NEW
                    errorMessage = "Mã xác nhận không khớp. Vui lòng nhập lại mã PIN mới."
                }
            }
        }
    }

    fun appendDigit(ch: Char) {
        if (isSubmitting || lockoutSeconds > 0 || digits.length >= ParentalPinManager.PIN_LENGTH) return
        errorMessage = null
        val updated = digits + ch
        digits = updated
        if (updated.length == ParentalPinManager.PIN_LENGTH) {
            isSubmitting = true
            scope.launch {
                delay(85L)
                handleCompletePin(updated)
                isSubmitting = false
            }
        }
    }

    fun deleteLastDigit() {
        if (isSubmitting || digits.isEmpty()) return
        errorMessage = null
        digits = digits.dropLast(1)
    }

    val (titleText, subtitleText) = when (step) {
        PinWizardStep.VERIFY_CURRENT -> if (mode == ParentalPinMode.UNLOCK_ADULT) {
            "Mở khóa Nội dung 18+" to "Nhập mã PIN Khóa Trẻ Em (4 số) để tắt bộ lọc gia đình"
        } else {
            "Xác thực mã PIN hiện tại" to "Nhập mã PIN 4 số đang dùng trước khi đổi mật khẩu mới"
        }
        PinWizardStep.ENTER_NEW -> when (mode) {
            ParentalPinMode.SETUP_AND_UNLOCK ->
                "Tạo mã PIN Khóa Trẻ Em" to "Đặt mật khẩu 4 số cho phụ huynh trước khi mở khóa 18+"
            ParentalPinMode.SETUP_ONLY ->
                "Đặt mật khẩu Khóa Trẻ Em" to "Tạo mã PIN 4 chữ số để ngăn trẻ em tự mở nội dung 18+"
            else ->
                "Nhập mã PIN mới (4 số)" to "Chọn mật khẩu 4 chữ số mới cho Khóa Trẻ Em"
        }
        PinWizardStep.CONFIRM_NEW ->
            "Xác nhận lại mã PIN" to "Nhập lại đúng 4 chữ số vừa chọn để lưu mật khẩu"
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
                .background(CinemaBackground.copy(alpha = 0.86f))
                .clickable(interactionSource = backdropInteraction, indication = null) { onDismiss() }
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                    when (val code = native.keyCode) {
                        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                            appendDigit(('0'.code + (code - KeyEvent.KEYCODE_0)).toChar())
                            true
                        }
                        in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> {
                            appendDigit(('0'.code + (code - KeyEvent.KEYCODE_NUMPAD_0)).toChar())
                            true
                        }
                        KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_CLEAR -> {
                            deleteLastDigit()
                            true
                        }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .clip(PinSheetShape)
                    .background(CinemaGlassStrong)
                    .border(1.25.dp, CinemaActiveRim, PinSheetShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* Consume clicks inside sheet */ }
                    .padding(horizontal = 26.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(PinBadgeShape)
                        .background(CinemaGlassActive)
                        .border(1.dp, CinemaActiveRim, PinBadgeShape)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "KHÓA TRẺ EM · PIN 4 SỐ",
                        color = CinemaLiveGreen,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                }

                Text(
                    text = titleText,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = subtitleText,
                    color = CinemaTextSecondary,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                // 4 Masked Passcode Indicator Slots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    for (idx in 0 until ParentalPinManager.PIN_LENGTH) {
                        val isFilled = idx < digits.length
                        val isActiveSlot = idx == digits.length && lockoutSeconds == 0
                        Box(
                            modifier = Modifier
                                .size(width = 50.dp, height = 48.dp)
                                .clip(PinSlotShape)
                                .background(if (isFilled) CinemaGlassActive else CinemaSurface)
                                .border(
                                    width = if (isActiveSlot || isFilled) 1.5.dp else 1.dp,
                                    color = when {
                                        errorMessage != null -> CinemaLiveRed
                                        isFilled || isActiveSlot -> CinemaActiveRim
                                        else -> CinemaBorderSubtle
                                    },
                                    shape = PinSlotShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isFilled) {
                                Text(
                                    text = "●",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }

                // Live Error / Brute-Force Cooldown Feedback Line
                val feedbackText = when {
                    lockoutSeconds > 0 ->
                        "Nhập sai quá 5 lần · Tạm khóa trong ${lockoutSeconds}s"
                    errorMessage != null -> errorMessage
                    else -> "Dùng phím điều hướng hoặc phím số trên Remote để nhập"
                }
                val feedbackColor = when {
                    lockoutSeconds > 0 -> CinemaGold
                    errorMessage != null -> CinemaLiveRed
                    else -> CinemaTextMuted
                }
                Text(
                    text = feedbackText.orEmpty(),
                    color = feedbackColor,
                    fontSize = 11.5.sp,
                    fontWeight = if (errorMessage != null || lockoutSeconds > 0) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // 3x4 tvOS Passcode Keypad Grid
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val rows = listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9"),
                        listOf("Xóa", "0", "Hủy")
                    )
                    rows.forEachIndexed { rIdx, rowKeys ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            rowKeys.forEachIndexed { cIdx, keyLabel ->
                                val isDigit = keyLabel.length == 1 && keyLabel[0].isDigit()
                                val keyMod = if (rIdx == 0 && cIdx == 0) {
                                    Modifier.weight(1f).focusRequester(firstKeyFocusRequester)
                                } else {
                                    Modifier.weight(1f)
                                }
                                PinKeypadButton(
                                    label = keyLabel,
                                    isAction = !isDigit,
                                    enabled = if (keyLabel == "Hủy") true else lockoutSeconds == 0,
                                    modifier = keyMod,
                                    onClick = {
                                        when (keyLabel) {
                                            "Xóa" -> deleteLastDigit()
                                            "Hủy" -> onDismiss()
                                            else -> appendDigit(keyLabel[0])
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinKeypadButton(
    label: String,
    isAction: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.04f else 1.0f,
        animationSpec = tween(durationMillis = 85),
        label = "pinKeyScale"
    )

    val bg = when {
        focused -> Color.White
        isAction -> CinemaGlassActive
        else -> CinemaSurface
    }
    val textColor = when {
        focused -> CinemaBackground
        !enabled -> CinemaTextMuted.copy(alpha = 0.45f)
        isAction -> CinemaTextSecondary
        else -> CinemaTextPrimary
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(44.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(PinKeyShape)
            .background(bg)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else CinemaBorderSubtle,
                shape = PinKeyShape
            )
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = if (isAction) 13.5.sp else 17.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}
