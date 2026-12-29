// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.interactions

import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.LassoSession
import mobi.parchment.compose.lazy.ParchmentDragRangeSelectNode
import mobi.parchment.compose.lazy.ParchmentHapticDetentType
import mobi.parchment.compose.lazy.ParchmentItemGestureNode
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.applyLassoSpan
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.resolveLassoItemAt

internal object GestureInteractions {
    fun applyDragLassoHit(
        node: ParchmentDragRangeSelectNode,
        session: LassoSession,
        position: Offset,
        invalidate: Boolean,
    ) {
        val hit = resolveLassoItemAt(node.state.layoutInfo, position.x, position.y)
        if (hit != null && applyLassoSpan(session, node.selectionState, node.orderedKeys(), hit.index)) {
            if (invalidate) node.invalidateSemantics()
            node.onSelectionChanged?.invoke(node.selectionState.count)
        }
    }

    fun handleItemGestureKeyEvent(
        node: ParchmentItemGestureNode,
        event: KeyEvent,
        layoutDirection: LayoutDirection,
        hostView: View?,
    ): Boolean {
        val cfg = node.config
        val anyEnabled = cfg.dragEnabled || cfg.swipeStartEnabled || cfg.swipeEndEnabled
        if (!anyEnabled || event.type != KeyEventType.KeyDown) return false
        val key = event.key
        val info = node.gestureState.state.layoutInfo
        val canDrag = cfg.dragEnabled && node.callbacks.onMove != null
        val isSwipeKey = key == Key.Delete || key == Key.Backspace || key == Key.ButtonX
        return when {
            key == Key.ButtonY && canDrag -> toggleItemDragMode(node, layoutDirection, hostView)
            node.gestureState.activeDragKey == node.itemKey ->
                handleActiveDragGestureKey(node, key, info, layoutDirection, hostView)
            event.isAltPressed -> handleAltGestureKey(node, key, info, layoutDirection, hostView)
            isSwipeKey -> invokeItemKeyboardSwipe(node, isStart = null, hostView = hostView)
            else -> false
        }
    }

    private fun toggleItemDragMode(
        node: ParchmentItemGestureNode,
        layoutDirection: LayoutDirection,
        hostView: View?,
    ): Boolean {
        if (node.gestureState.activeDragKey == node.itemKey) {
            node.gestureState.endDrag(node.itemKey)
        } else {
            node.gestureState.hapticHostView = hostView
            node.gestureState.beginDrag(node.itemKey, 0f, layoutDirection, node.callbacks.onMove)
        }
        if (hostView != null && hostView.isSoundEffectsEnabled) hostView.playSoundEffect(SoundEffectConstants.CLICK)
        return true
    }

    private fun handleActiveDragGestureKey(
        node: ParchmentItemGestureNode,
        key: Key,
        info: ParchmentLayoutInfo,
        layoutDirection: LayoutDirection,
        hostView: View?,
    ): Boolean {
        val isDrop =
            key == Key.DirectionCenter ||
                key == Key.Enter ||
                key == Key.NumPadEnter ||
                key == Key.Escape ||
                key == Key.ButtonA ||
                key == Key.ButtonB
        val delta = if (isDrop) 0 else resolveItemMoveDelta(key, info, layoutDirection)
        return when {
            isDrop -> {
                node.gestureState.endDrag(node.itemKey)
                if (hostView != null && hostView.isSoundEffectsEnabled) {
                    hostView.playSoundEffect(SoundEffectConstants.CLICK)
                }
                true
            }
            delta != 0 -> {
                performItemKeyboardReorder(node, delta, hostView)
                true
            }
            else -> false
        }
    }

    private fun handleAltGestureKey(
        node: ParchmentItemGestureNode,
        key: Key,
        info: ParchmentLayoutInfo,
        layoutDirection: LayoutDirection,
        hostView: View?,
    ): Boolean {
        val moveDelta =
            if (node.config.dragEnabled && node.callbacks.onMove != null) {
                resolveItemMoveDelta(key, info, layoutDirection)
            } else {
                0
            }
        val horizontal = key == Key.DirectionLeft || key == Key.DirectionRight
        val isRtl = layoutDirection == LayoutDirection.Rtl
        val invokeStart = (key == Key.DirectionLeft && !isRtl) || (key == Key.DirectionRight && isRtl)
        return when {
            moveDelta != 0 -> performItemKeyboardReorder(node, moveDelta, hostView)
            horizontal -> invokeItemKeyboardSwipe(node, isStart = invokeStart, hostView = hostView)
            else -> false
        }
    }

    private fun performItemKeyboardReorder(
        node: ParchmentItemGestureNode,
        delta: Int,
        hostView: View?,
    ): Boolean {
        val onMove = node.callbacks.onMove
        val stateCount = node.gestureState.state.totalItemsCount
        val totalCount = if (stateCount > 0) stateCount else node.gestureState.state.currentItemCount()
        val target = node.itemIndex + delta
        val valid = onMove != null && target in 0 until totalCount
        if (valid) {
            node.gestureState.hapticController?.dispatch(hostView, ParchmentHapticDetentType.SNAP_TICK)
            val sound = if (delta > 0) SoundEffectConstants.NAVIGATION_DOWN else SoundEffectConstants.NAVIGATION_UP
            if (hostView != null && hostView.isSoundEffectsEnabled) hostView.playSoundEffect(sound)
            onMove(node.itemIndex, target)
        }
        return valid
    }

    private fun invokeItemKeyboardSwipe(
        node: ParchmentItemGestureNode,
        isStart: Boolean?,
        hostView: View?,
    ): Boolean {
        val useStart = isStart ?: (node.config.swipeStartEnabled && node.callbacks.onSwipeStart != null)
        val enabled = if (useStart) node.config.swipeStartEnabled else node.config.swipeEndEnabled
        val callback = if (useStart) node.callbacks.onSwipeStart else node.callbacks.onSwipeEnd
        val canInvoke = enabled && callback != null
        if (canInvoke) {
            node.gestureState.hapticController?.dispatch(hostView, ParchmentHapticDetentType.CONFIRM)
            if (hostView != null && hostView.isSoundEffectsEnabled) {
                hostView.playSoundEffect(SoundEffectConstants.CLICK)
            }
            callback(node.itemIndex, node.itemKey)
        }
        return canInvoke
    }

    private fun resolveItemMoveDelta(
        key: Key,
        info: ParchmentLayoutInfo,
        layoutDirection: LayoutDirection,
    ): Int {
        val vertical = info.orientation == Orientation.Vertical
        val reversed =
            CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, layoutDirection)
        val raw =
            if (vertical) {
                if (key == Key.DirectionUp) {
                    -1
                } else if (key == Key.DirectionDown) {
                    1
                } else {
                    0
                }
            } else {
                if (key == Key.DirectionLeft) {
                    -1
                } else if (key == Key.DirectionRight) {
                    1
                } else {
                    0
                }
            }
        return if (reversed) -raw else raw
    }
}
