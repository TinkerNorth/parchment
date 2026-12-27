// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics

private const val ACTION_MOVE_EARLIER = "Move earlier"
private const val ACTION_MOVE_LATER = "Move later"
private const val ACTION_SWIPE_START = "Swipe start"
private const val ACTION_SWIPE_END = "Swipe end"
private const val MAX_CUSTOM_ACTIONS = 4

/**
 * Attaches opt-in drag-to-reorder, horizontal swipe actions, graphicsLayer offset translation,
 * and TalkBack custom accessibility actions to an item inside a native Parchment lazy layout.
 */
public fun Modifier.parchmentItemGestures(
    key: Long,
    index: Int,
    gestureState: ParchmentItemGestureState,
    config: ParchmentItemGestureConfig = ParchmentItemGestureConfig.None,
    callbacks: ParchmentItemGestureCallbacks = ParchmentItemGestureCallbacks.None,
): Modifier {
    val dragModifier =
        if (config.dragEnabled) {
            pointerInput(key, config, callbacks) {
                val autoScrollPx = config.autoScrollZone.toPx()
                detectDragGesturesAfterLongPress(
                    onDragStart = { gestureState.beginDrag(key) },
                    onDragEnd = { gestureState.endDrag(key) },
                    onDragCancel = { gestureState.endDrag(key) },
                    onDrag = { change, amount ->
                        change.consume()
                        gestureState.advanceDrag2D(key, amount.x, amount.y, autoScrollPx, callbacks.onMove)
                    },
                )
            }
        } else {
            this
        }
    val swipeActive = config.swipeStartEnabled || config.swipeEndEnabled
    val swipeModifier =
        if (swipeActive) {
            dragModifier.pointerInput(key, index, config, callbacks) {
                val thresholdPx = config.swipeThreshold.toPx()
                detectHorizontalDragGestures(
                    onDragEnd = { gestureState.finishSwipe(key, index, thresholdPx, callbacks) },
                    onDragCancel = { gestureState.finishSwipe(key, index, Float.MAX_VALUE, callbacks) },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        gestureState.updateSwipe(key, dragAmount, config.swipeStartEnabled, config.swipeEndEnabled)
                    },
                )
            }
        } else {
            dragModifier
        }
    val layerModifier =
        swipeModifier.graphicsLayer {
            val isDragging = gestureState.activeDragKey == key
            val isSwiping = gestureState.activeSwipeKey == key
            val dragX = if (isDragging && !gestureState.reducedMotion) gestureState.dragOffsetX else 0f
            val dragY = if (isDragging && !gestureState.reducedMotion) gestureState.dragOffsetY else 0f
            val swipeShift = if (isSwiping && !gestureState.reducedMotion) gestureState.swipeOffsetPx else 0f
            translationX = if (isDragging) dragX else swipeShift
            translationY = dragY
        }
    return layerModifier.semantics {
        val actions = buildGestureAccessibilityActions(key, index, gestureState, config, callbacks)
        if (actions.isNotEmpty()) {
            customActions = actions
        }
    }
}

internal fun buildGestureAccessibilityActions(
    key: Long,
    index: Int,
    gestureState: ParchmentItemGestureState,
    config: ParchmentItemGestureConfig,
    callbacks: ParchmentItemGestureCallbacks,
): List<CustomAccessibilityAction> {
    val actions = ArrayList<CustomAccessibilityAction>(MAX_CUSTOM_ACTIONS)
    val onMove = callbacks.onMove
    if (config.dragEnabled && onMove != null) {
        val stateCount = gestureState.state.totalItemsCount
        val totalCount = if (stateCount > 0) stateCount else gestureState.state.currentItemCount()
        if (index > 0) {
            actions.add(
                CustomAccessibilityAction(ACTION_MOVE_EARLIER) {
                    onMove(index, index - 1)
                    true
                },
            )
        }
        if (index + 1 < totalCount) {
            actions.add(
                CustomAccessibilityAction(ACTION_MOVE_LATER) {
                    onMove(index, index + 1)
                    true
                },
            )
        }
    }
    val onSwipeStart = callbacks.onSwipeStart
    if (config.swipeStartEnabled && onSwipeStart != null) {
        actions.add(
            CustomAccessibilityAction(ACTION_SWIPE_START) {
                onSwipeStart(index, key)
                true
            },
        )
    }
    val onSwipeEnd = callbacks.onSwipeEnd
    if (config.swipeEndEnabled && onSwipeEnd != null) {
        actions.add(
            CustomAccessibilityAction(ACTION_SWIPE_END) {
                onSwipeEnd(index, key)
                true
            },
        )
    }
    return actions
}
