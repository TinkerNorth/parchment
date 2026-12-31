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
import kotlinx.coroutines.CancellationException
import mobi.parchment.compose.lazy.DeckCardSlotInfo
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirections
import mobi.parchment.compose.lazy.resolveDeckSwipeDirection
import kotlin.math.abs

// Match the stopped-pointer timeout used by Compose VelocityTracker for a stationary release.
private const val STOPPED_POINTER_MS = 40L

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
        if (currentEvent.trackedChange(down) == null) return
        val initial = state.generation
        val first = awaitAllowedDragStart(down, runtime.allowedDirections)
        if (first == null || initial != state.generation || slot.cardIndex != state.topIndex) return
        val generation = state.beginInteraction()
        val tracker = VelocityTracker()
        val slop = viewConfiguration.touchSlop
        var lastX = down.uptimeMillis
        var lastY = lastX
        var confirmedX = -STOPPED_POINTER_MS - 1L
        var confirmedY = confirmedX
        var motion = Offset.Zero
        var position = down.position
        tracker.addPosition(lastX, position)
        var move: PointerInputChange? = first
        while (generation == state.generation && move?.pressed == true) {
            val delta = if (move === first) first.position - down.position else move.positionChange()
            move.consume()
            // Use the same deltas as the drag even when the host moves between events.
            position += delta
            val time = move.uptimeMillis
            tracker.addPosition(time, position)
            motion = motion.recent(time, lastX, lastY).advance(delta, slop)
            // A tiny movement after a pause must not revive a stale velocity estimate.
            if (delta.x != 0f) {
                lastX = time
                confirmedX = confirmMotion(time, confirmedX, motion.x, slop)
            }
            if (delta.y != 0f) {
                lastY = time
                confirmedY = confirmMotion(time, confirmedY, motion.y, slop)
            }
            val x = state.dragOffsetX + delta.x
            val y = state.dragOffsetY + delta.y
            val next = clampDragOffset(x, y, runtime.allowedDirections)
            state.updateDrag(next.x, next.y, runtime.bounds.widthPx, runtime.bounds.heightPx)
            move =
                try {
                    awaitPointerEvent().trackedChange(down)
                } catch (cancelled: CancellationException) {
                    // A pointer handler can restart while the same deck and card remain mounted.
                    if (state.generation == generation) state.cancelActiveInteraction()
                    throw cancelled
                }
        }
        if (generation == state.generation) {
            if (move == null) {
                runtime.settle(slot, state, null)
            } else {
                move.consume()
                val recent = motion.recent(move.uptimeMillis, confirmedX, confirmedY)
                runtime.release(slot, state, threshold, tracker, recent)
            }
        }
    }

    // Once travel reaches touch slop, keep tracking reversals until the axis stops.
    private fun confirmMotion(
        now: Long,
        confirmed: Long,
        travel: Float,
        slop: Float,
    ): Long = if (now - confirmed <= STOPPED_POINTER_MS || abs(travel) >= slop) now else confirmed

    // Ignore small corrections, but let a reversal take over after one touch slop.
    private fun Offset.advance(
        delta: Offset,
        slop: Float,
    ): Offset = Offset((x + delta.x).coerceIn(-slop, slop), (y + delta.y).coerceIn(-slop, slop))

    private fun Offset.recent(
        now: Long,
        lastX: Long,
        lastY: Long,
    ): Offset =
        Offset(
            if (now - lastX > STOPPED_POINTER_MS) 0f else x,
            if (now - lastY > STOPPED_POINTER_MS) 0f else y,
        )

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
        if (currentEvent.trackedChange(down) == null) return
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
