// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.DeckBoundsHolder
import mobi.parchment.compose.lazy.DeckCardSlotInfo
import mobi.parchment.compose.lazy.DeckReleaseSample
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirections
import mobi.parchment.compose.lazy.internal.core.CriticalSpringDriver
import mobi.parchment.compose.lazy.internal.focus.DeckFocusCoordinator
import mobi.parchment.compose.lazy.resolveDeckCommitDirection
import mobi.parchment.engine.ScrollPhysicsEngine

private const val DECK_EXIT_DISTANCE_MULTIPLIER = 1.45f

internal fun resolveDeckExitTarget(
    direction: ParchmentCardSwipeDirection,
    currentX: Float,
    currentY: Float,
    deckWidthPx: Float,
    deckHeightPx: Float,
): Offset =
    when {
        direction == ParchmentCardSwipeDirection.LEFT -> Offset(-deckWidthPx * DECK_EXIT_DISTANCE_MULTIPLIER, currentY)
        direction == ParchmentCardSwipeDirection.RIGHT -> Offset(deckWidthPx * DECK_EXIT_DISTANCE_MULTIPLIER, currentY)
        direction == ParchmentCardSwipeDirection.UP -> Offset(currentX, -deckHeightPx * DECK_EXIT_DISTANCE_MULTIPLIER)
        else -> Offset(currentX, deckHeightPx * DECK_EXIT_DISTANCE_MULTIPLIER)
    }

internal class DeckGestureRuntime(
    @JvmField val allowedDirections: ParchmentCardSwipeDirections,
    @JvmField val onDismissed: State<((Int, Long, ParchmentCardSwipeDirection) -> Unit)?>,
    private val coroutineScope: CoroutineScope,
    private val densityDpi: Float,
    @JvmField val reducedMotion: Boolean,
    @JvmField val bounds: DeckBoundsHolder = DeckBoundsHolder(),
) {
    @JvmField val focus = DeckFocusCoordinator()

    fun handleKeyEvent(
        event: KeyEvent,
        state: ParchmentCardDeckState,
        topSlot: DeckCardSlotInfo?,
        host: View,
    ): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val key = event.key
        val undo = isUndoKey(key) && state.canUndo
        val direction = keyDirection(key)
        val allowed = topSlot != null && direction != null && direction in allowedDirections
        if (event.nativeKeyEvent.repeatCount == 0) {
            when {
                undo -> {
                    if (state.undo() && host.isSoundEffectsEnabled) host.playSoundEffect(SoundEffectConstants.CLICK)
                }
                allowed -> {
                    if (host.isSoundEffectsEnabled) host.playSoundEffect(navigationSound(key))
                    settle(topSlot, state, direction)
                }
            }
        }
        return allowed || undo
    }

    private fun isUndoKey(key: Key): Boolean =
        when (key) {
            Key.ButtonB,
            Key.Delete,
            Key.Backspace,
            Key.ButtonL1,
            -> true
            else -> false
        }

    // Reserve one entire axis for focus traversal, even when touch accepts all directions.
    private fun keyDirection(key: Key): ParchmentCardSwipeDirection? =
        when {
            key == Key.DirectionLeft -> ParchmentCardSwipeDirection.LEFT
            key == Key.DirectionRight -> ParchmentCardSwipeDirection.RIGHT
            allowedDirections.horizontal -> null
            key == Key.DirectionUp -> ParchmentCardSwipeDirection.UP
            key == Key.DirectionDown -> ParchmentCardSwipeDirection.DOWN
            else -> null
        }

    private fun navigationSound(key: Key): Int =
        when (key) {
            Key.DirectionLeft -> SoundEffectConstants.NAVIGATION_LEFT
            Key.DirectionRight -> SoundEffectConstants.NAVIGATION_RIGHT
            Key.DirectionUp -> SoundEffectConstants.NAVIGATION_UP
            else -> SoundEffectConstants.NAVIGATION_DOWN
        }

    // A quadratic fit can report reverse velocity as a one-way swipe slows down.
    // Check recent movement on each axis so a real reversal still counts.
    private fun releaseVelocity(
        speed: Float,
        delta: Float,
        allowed: Boolean,
    ): Float = if (allowed && speed.isFinite() && speed * delta > 0f) speed else 0f

    fun release(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        threshold: Float,
        tracker: VelocityTracker,
        motion: Offset,
    ) {
        val velocity = tracker.calculateVelocity()
        val vx = releaseVelocity(velocity.x, motion.x, allowedDirections.horizontal)
        val vy = releaseVelocity(velocity.y, motion.y, allowedDirections.vertical)
        val sample = DeckReleaseSample(state.dragOffsetX, state.dragOffsetY, vx, vy, bounds.widthPx, bounds.heightPx)
        settle(slot, state, resolveDeckCommitDirection(sample, threshold, allowedDirections), vx, vy)
    }

    fun settle(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        direction: ParchmentCardSwipeDirection?,
        velocityX: Float = 0f,
        velocityY: Float = 0f,
    ) {
        if (state.topIndex != slot.cardIndex) return
        val generation = state.beginInteraction()
        if (reducedMotion || coroutineScope.coroutineContext[MonotonicFrameClock] == null) {
            finish(slot, state, direction)
            return
        }
        val start = Offset(state.dragOffsetX, state.dragOffsetY)
        val target =
            if (direction == null) {
                Offset.Zero
            } else {
                resolveDeckExitTarget(
                    direction,
                    start.x,
                    start.y,
                    bounds.widthPx,
                    bounds.heightPx,
                )
            }
        val job =
            coroutineScope.launch {
                val x = ScrollPhysicsEngine()
                val y = ScrollPhysicsEngine()
                var first = true
                do {
                    val frame = withFrameNanos { it }
                    if (generation != state.generation) return@launch
                    if (first) {
                        val lead = CriticalSpringDriver.computeInitialFrameLeadNanos(frame)
                        startSpring(x, start.x, target.x, velocityX, lead)
                        startSpring(y, start.y, target.y, velocityY, lead)
                        first = false
                    }
                    val activeX = x.step(frame)
                    val activeY = y.step(frame)
                    val offsetX = x.currentOffset().toFloat()
                    val offsetY = y.currentOffset().toFloat()
                    state.updateDrag(offsetX, offsetY, bounds.widthPx, bounds.heightPx)
                    val finished = x.isFinished && y.isFinished
                } while ((activeX || activeY) && !finished)
                state.settleJob = null
                finish(slot, state, direction)
            }
        if (job.isActive) state.settleJob = job
    }

    private fun startSpring(
        physics: ScrollPhysicsEngine,
        start: Float,
        target: Float,
        velocity: Float,
        lead: Long,
    ) {
        val omega = ScrollPhysicsEngine.chooseSnapOmega((target - start).toDouble(), velocity.toDouble(), densityDpi)
        physics.startCriticalSpring(start.toDouble(), target.toDouble(), velocity.toDouble(), omega, lead)
    }

    private fun finish(
        slot: DeckCardSlotInfo,
        state: ParchmentCardDeckState,
        direction: ParchmentCardSwipeDirection?,
    ) {
        if (direction == null) {
            state.cancelActiveInteraction()
        } else {
            state.dismiss(direction)
            if (state.topIndex != slot.cardIndex) {
                onDismissed.value?.invoke(slot.cardIndex, slot.cardKey, direction)
            }
        }
    }
}
