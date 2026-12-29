// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import mobi.parchment.compose.lazy.DeckCardSlotInfo
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirections
import mobi.parchment.compose.lazy.resolveDeckSwipeDirection

internal object DeckGestureSupport {
    fun isAllowedInitialDrag(
        deltaX: Float,
        deltaY: Float,
        allowedDirections: ParchmentCardSwipeDirections,
    ): Boolean {
        if (deltaX == 0f && deltaY == 0f) return false
        val direction = resolveDeckSwipeDirection(deltaX, deltaY, 0f)
        return direction != null && direction in allowedDirections
    }

    fun clampDragOffset(
        offsetX: Float,
        offsetY: Float,
        allowedDirections: ParchmentCardSwipeDirections,
    ): Offset {
        val x = if (offsetX < 0f) ParchmentCardSwipeDirection.LEFT else ParchmentCardSwipeDirection.RIGHT
        val y = if (offsetY < 0f) ParchmentCardSwipeDirection.UP else ParchmentCardSwipeDirection.DOWN
        return Offset(if (x in allowedDirections) offsetX else 0f, if (y in allowedDirections) offsetY else 0f)
    }

    suspend fun AwaitPointerEventScope.trackTopCardDrag(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        threshold: Float,
        runtime: DeckGestureRuntime,
    ) {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (down.isConsumed || currentEvent.changes.size > 1) return
        val initial = state.generation
        val first = awaitAllowedDragStart(down, runtime.allowedDirections)
        if (first == null || initial != state.generation || slot.cardIndex != state.topIndex) return
        val generation = state.beginInteraction()
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var move: PointerInputChange? = first
        while (generation == state.generation && move != null && move.pressed) {
            val delta = if (move === first) first.position - down.position else move.positionChange()
            move.consume()
            tracker.addPosition(move.uptimeMillis, move.position)
            val x = state.dragOffsetX + delta.x
            val y = state.dragOffsetY + delta.y
            val next = clampDragOffset(x, y, runtime.allowedDirections)
            state.updateDrag(next.x, next.y, runtime.bounds.widthPx, runtime.bounds.heightPx)
            move = awaitPointerEvent().trackedChange(down)
        }
        if (generation == state.generation) {
            if (move == null) {
                runtime.settle(slot, state, null)
            } else {
                move.consume()
                runtime.release(slot, state, threshold, tracker)
            }
        }
    }

    private fun PointerEvent.trackedChange(down: PointerInputChange): PointerInputChange? =
        changes.singleOrNull()?.takeIf { it.id == down.id && !it.isConsumed }

    private suspend fun AwaitPointerEventScope.awaitAllowedDragStart(
        down: PointerInputChange,
        allowed: ParchmentCardSwipeDirections,
    ): PointerInputChange? {
        while (true) {
            val change = awaitPointerEvent().trackedChange(down)
            if (change == null || !change.pressed) return null
            val delta = change.position - down.position
            if (delta.getDistance() > viewConfiguration.touchSlop) {
                return if (isAllowedInitialDrag(delta.x, delta.y, allowed)) change else null
            }
        }
    }

    suspend fun AwaitPointerEventScope.trackBackgroundCardTap(
        cardIndex: Int,
        state: ParchmentCardDeckState,
    ) {
        val pass = PointerEventPass.Initial
        val down = awaitFirstDown(requireUnconsumed = false, pass = pass)
        if (down.isConsumed || currentEvent.changes.size > 1) return
        val initial = state.generation
        val slop = viewConfiguration.touchSlop
        var change: PointerInputChange? = down
        while (change != null && change.pressed) {
            change =
                awaitPointerEvent(pass).trackedChange(down)?.takeIf {
                    state.generation == initial && (it.position - down.position).getDistance() <= slop
                }
        }
        if (change != null) {
            val position = change.position
            if (position.x in 0f..size.width.toFloat() && position.y in 0f..size.height.toFloat()) {
                change.consume()
                state.bringToFront(cardIndex)
            }
        }
    }
}
