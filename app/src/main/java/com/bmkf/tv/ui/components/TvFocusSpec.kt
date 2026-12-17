package com.bmkf.tv.ui.components

import android.view.KeyEvent
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Mali-470 MP (OpenGL ES 2.0) Zero-Recomposition Focus Scale:
 * Reads `scaleState.value` strictly inside the draw-phase `graphicsLayer {}` lambda (CompositingStrategy.Auto,
 * zero offscreen FBO allocation, zero Composition/Layout passes during the 95ms transition, and stable modifier
 * chain identity so D-pad focus inside LazyGrids never flickers).
 */
@Composable
fun Modifier.tvFocusScale(
    focused: Boolean,
    focusedScale: Float = 1.045f,
    durationMillis: Int = 95
): Modifier {
    if (focusedScale == 1.0f) return this
    val scaleState = animateFloatAsState(
        targetValue = if (focused) focusedScale else 1.0f,
        animationSpec = tween(durationMillis = durationMillis),
        label = "tvFocusScale"
    )
    return this.graphicsLayer {
        val s = scaleState.value
        scaleX = s
        scaleY = s
    }
}

/**
 * Consumes pointer/touch taps on modal backdrops and dialog sheets WITHOUT creating a focusable D-Pad target
 * and WITHOUT restarting the pointer gesture coroutine across parent recompositions.
 */
fun Modifier.nonFocusableTap(onTap: () -> Unit = {}): Modifier = composed {
    val currentOnTap by rememberUpdatedState(onTap)
    this.pointerInput(Unit) {
        detectTapGestures { currentOnTap() }
    }
}

/**
 * Unified TV Click + Context Menu (Long-Press OK/ENTER or Remote MENU/INFO/BOOKMARK key):
 * Reliably detects Long-Press DPAD_CENTER/ENTER (`repeatCount >= 1`) on Android 9 TV IR/BLE remotes
 * without accidentally firing `onClick` on `ACTION_UP`.
 */
@Composable
fun Modifier.tvClickableWithMenu(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onMenuOrLongClick: (() -> Unit)? = null
): Modifier {
    if (onMenuOrLongClick == null) {
        return this.clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
    }
    var suppressNextCenterUp by remember { mutableStateOf(false) }
    return this
        .onPreviewKeyEvent { ev ->
            if (!enabled) return@onPreviewKeyEvent false
            val nk = ev.nativeKeyEvent
            when (nk.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_BOOKMARK,
                KeyEvent.KEYCODE_INFO -> {
                    if (nk.action == KeyEvent.ACTION_DOWN && nk.repeatCount == 0) {
                        onMenuOrLongClick()
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (nk.action == KeyEvent.ACTION_DOWN && nk.repeatCount >= 1) {
                        if (!suppressNextCenterUp) {
                            suppressNextCenterUp = true
                            onMenuOrLongClick()
                        }
                        true
                    } else if (nk.action == KeyEvent.ACTION_UP && suppressNextCenterUp) {
                        suppressNextCenterUp = false
                        true
                    } else {
                        if (nk.action == KeyEvent.ACTION_DOWN && nk.repeatCount == 0) {
                            suppressNextCenterUp = false
                        }
                        false
                    }
                }
                else -> false
            }
        }
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
}

/**
 * Deterministic Netflix TV BringIntoViewSpec:
 * Pins focused rows / cards smoothly to a fixed leading offset (e.g. 6dp top for vertical shelves,
 * 0dp left for horizontal shelves) instead of Android TV's default 30% center-pivot that jumps
 * erratically and clips top headers.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberNetflixBringIntoViewSpec(
    leadingOffset: Dp = 6.dp
): BringIntoViewSpec {
    val offsetPx = with(LocalDensity.current) { leadingOffset.toPx() }
    return remember(offsetPx) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 105)

            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                val target = offsetPx
                return offset - target
            }
        }
    }
}

/**
 * Gentle BringIntoViewSpec for Detail & Grid screens:
 * Only scrolls when a focused item actually nears/leaves viewport bounds — NEVER pulls item 0
 * off the top edge when initial focus lands on primary CTA buttons!
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberGentleBringIntoViewSpec(
    topMargin: Dp = 24.dp,
    bottomMargin: Dp = 36.dp
): BringIntoViewSpec {
    val density = LocalDensity.current
    val topPx = with(density) { topMargin.toPx() }
    val bottomPx = with(density) { bottomMargin.toPx() }
    return remember(topPx, bottomPx) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 105)

            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                val trailingEdge = offset + size
                return when {
                    offset < topPx -> offset - topPx
                    trailingEdge > containerSize - bottomPx -> trailingEdge - (containerSize - bottomPx)
                    else -> 0f
                }
            }
        }
    }
}
