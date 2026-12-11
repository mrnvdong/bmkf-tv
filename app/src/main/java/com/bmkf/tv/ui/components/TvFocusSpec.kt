package com.bmkf.tv.ui.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Deterministic tvOS / Apple TV left-edge escape: pressing DPAD_LEFT on column-0 elements
 * immediately summons the floating frosted-glass Apple TV sidebar without relying on spatial focus search.
 */
fun Modifier.onLeftOpenMenu(onOpenMenu: () -> Unit): Modifier = this.onPreviewKeyEvent { ev ->
    if (ev.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN &&
        ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
    ) {
        onOpenMenu()
        true
    } else {
        false
    }
}

/**
 * Deterministic right-key close for the floating Apple TV sidebar.
 */
fun Modifier.onRightCloseMenu(onCloseMenu: () -> Unit): Modifier = this.onPreviewKeyEvent { ev ->
    if (ev.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN &&
        ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT
    ) {
        onCloseMenu()
        true
    } else {
        false
    }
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
            override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 150)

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
            override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 150)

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
