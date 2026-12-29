// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlin.math.abs

internal const val DEFAULT_DECK_DISMISS_THRESHOLD_FRACTION: Float = 0.38f
private const val SWIPE_DIRECTION_DEADZONE = 0.05f
private const val VELOCITY_PROJECTION_SECONDS = 0.18f

/**
 * Hoistable, saveable state controller for [LazyParchmentCardDeck] tracking the active top card,
 * live 2D peel progress, multi-step undo history, and focus jumps.
 */
@Stable
public class ParchmentCardDeckState(
    initialTopIndex: Int = 0,
) {
    init {
        require(initialTopIndex >= 0) { "Initial top index must be nonnegative." }
    }

    private val dismissedHistory: ArrayList<Int> = ArrayList()
    private var attachedItemCount: Int = -1

    /** Zero-based index of the card currently on top of the deck. */
    public var topIndex: Int by mutableIntStateOf(initialTopIndex)
        private set

    /** Normalized horizontal drag progress of the top card in `[-1f, 1f]`. */
    public var swipeProgressX: Float by mutableFloatStateOf(0f)
        private set

    /** Normalized vertical drag progress of the top card in `[-1f, 1f]`. */
    public var swipeProgressY: Float by mutableFloatStateOf(0f)
        private set

    /** Dominant active swipe direction during a live peel gesture, or `null` inside deadzone. */
    public var activeSwipeDirection: ParchmentCardSwipeDirection? by mutableStateOf(null)
        private set

    /** Number of dismissed cards currently recorded on the undo stack. */
    public var dismissedCount: Int by mutableIntStateOf(0)
        private set

    /** Whether at least one dismissed card is available to restore via [undo]. */
    public val canUndo: Boolean
        get() = dismissedCount > 0

    internal var dragOffsetX: Float by mutableFloatStateOf(0f)
        private set

    internal var dragOffsetY: Float by mutableFloatStateOf(0f)
        private set

    internal var lastDismissedDirection: ParchmentCardSwipeDirection? by mutableStateOf(null)
        private set

    /**
     * Dismisses the current [topIndex] card in [direction], pushing it onto the undo stack and
     * advancing [topIndex] to the next card.
     */
    public fun dismiss(direction: ParchmentCardSwipeDirection) {
        if (attachedItemCount >= 0 && topIndex >= attachedItemCount) return
        dismissedHistory.add(topIndex)
        topIndex += 1
        dismissedCount = dismissedHistory.size
        lastDismissedDirection = direction
        clearDrag()
    }

    /**
     * Restores the most recently dismissed card back to the top of the deck, returning `true` if a
     * card was restored or `false` when the undo stack is empty.
     */
    public fun undo(): Boolean {
        if (dismissedHistory.isEmpty()) return false
        topIndex = dismissedHistory.removeAt(dismissedHistory.lastIndex)
        dismissedCount = dismissedHistory.size
        clearDrag()
        return true
    }

    /**
     * Brings the card at nonnegative [index] immediately to the front of the deck without altering
     * [dismissedCount].
     */
    public fun bringToFront(index: Int) {
        require(index >= 0) { "Card index must be nonnegative." }
        topIndex = if (attachedItemCount > 0) index.coerceAtMost(attachedItemCount - 1) else index
        clearDrag()
    }

    /** Resets [topIndex], clears the undo stack, and cancels any active swipe progress. */
    public fun reset(topIndex: Int = 0) {
        require(topIndex >= 0) { "Top index must be nonnegative." }
        dismissedHistory.clear()
        this.topIndex = topIndex
        dismissedCount = 0
        lastDismissedDirection = null
        clearDrag()
    }

    internal fun syncItemCount(count: Int) {
        val clampedCount = count.coerceAtLeast(0)
        attachedItemCount = clampedCount
        if (topIndex > clampedCount) {
            topIndex = clampedCount
            clearDrag()
        }
        if (dismissedHistory.isNotEmpty()) {
            var write = 0
            for (read in dismissedHistory.indices) {
                val idx = dismissedHistory[read]
                if (idx in 0 until clampedCount) {
                    dismissedHistory[write++] = idx
                }
            }
            while (dismissedHistory.size > write) {
                dismissedHistory.removeAt(dismissedHistory.lastIndex)
            }
            if (dismissedCount != dismissedHistory.size) {
                dismissedCount = dismissedHistory.size
            }
        }
    }

    internal fun updateDrag(
        offsetX: Float,
        offsetY: Float,
        deckWidthPx: Float,
        deckHeightPx: Float,
    ) {
        val safeW = deckWidthPx.coerceAtLeast(1f)
        val safeH = deckHeightPx.coerceAtLeast(1f)
        dragOffsetX = if (offsetX.isFinite()) offsetX else 0f
        dragOffsetY = if (offsetY.isFinite()) offsetY else 0f
        swipeProgressX = (dragOffsetX / safeW).coerceIn(-1f, 1f)
        swipeProgressY = (dragOffsetY / safeH).coerceIn(-1f, 1f)
        activeSwipeDirection = resolveDeckSwipeDirection(swipeProgressX, swipeProgressY)
    }

    internal fun clearDrag() {
        dragOffsetX = 0f
        dragOffsetY = 0f
        swipeProgressX = 0f
        swipeProgressY = 0f
        activeSwipeDirection = null
    }

    internal fun snapshotDismissedHistory(): IntArray = IntArray(dismissedHistory.size) { dismissedHistory[it] }

    internal fun restoreDismissedHistory(indices: IntArray) {
        dismissedHistory.clear()
        for (i in indices.indices) {
            val idx = indices[i]
            if (idx >= 0) dismissedHistory.add(idx)
        }
        dismissedCount = dismissedHistory.size
    }

    public companion object {
        private const val KEY_TOP_INDEX = "top_index"
        private const val KEY_DISMISSED_HISTORY = "dismissed_history"

        /** Saveable `Bundle` [Saver] preserving [topIndex] and full multi-step undo history. */
        public val Saver: Saver<ParchmentCardDeckState, Bundle> =
            object : Saver<ParchmentCardDeckState, Bundle> {
                override fun SaverScope.save(value: ParchmentCardDeckState): Bundle {
                    val bundle = Bundle()
                    bundle.putInt(KEY_TOP_INDEX, value.topIndex)
                    bundle.putIntArray(KEY_DISMISSED_HISTORY, value.snapshotDismissedHistory())
                    return bundle
                }

                override fun restore(value: Bundle): ParchmentCardDeckState {
                    val top = value.getInt(KEY_TOP_INDEX).coerceAtLeast(0)
                    val state = ParchmentCardDeckState(initialTopIndex = top)
                    value.getIntArray(KEY_DISMISSED_HISTORY)?.let(state::restoreDismissedHistory)
                    return state
                }
            }
    }
}

/**
 * Cardinal direction in which a card inside [LazyParchmentCardDeck] can be swiped or dismissed.
 */
public enum class ParchmentCardSwipeDirection {
    /** Swiped or dismissed toward the left edge. */
    LEFT,

    /** Swiped or dismissed toward the right edge. */
    RIGHT,

    /** Swiped or dismissed toward the top edge. */
    UP,

    /** Swiped or dismissed toward the bottom edge. */
    DOWN,
}

/**
 * Remembers and saves a [ParchmentCardDeckState] starting at [initialTopIndex].
 */
@Composable
public fun rememberParchmentCardDeckState(initialTopIndex: Int = 0): ParchmentCardDeckState =
    rememberSaveable(saver = ParchmentCardDeckState.Saver) {
        ParchmentCardDeckState(initialTopIndex = initialTopIndex)
    }

internal class DeckReleaseSample(
    @JvmField val offsetX: Float,
    @JvmField val offsetY: Float,
    @JvmField val velocityX: Float,
    @JvmField val velocityY: Float,
    @JvmField val deckWidthPx: Float,
    @JvmField val deckHeightPx: Float,
)

internal fun resolveDeckSwipeDirection(
    progressX: Float,
    progressY: Float,
    deadzone: Float = SWIPE_DIRECTION_DEADZONE,
): ParchmentCardSwipeDirection? {
    val ax = abs(progressX)
    val ay = abs(progressY)
    return when {
        ax < deadzone && ay < deadzone -> null
        ax >= ay -> if (progressX >= 0f) ParchmentCardSwipeDirection.RIGHT else ParchmentCardSwipeDirection.LEFT
        else -> if (progressY >= 0f) ParchmentCardSwipeDirection.DOWN else ParchmentCardSwipeDirection.UP
    }
}

internal fun resolveDeckCommitDirection(
    sample: DeckReleaseSample,
    dismissThresholdFraction: Float,
    allowedDirections: Set<ParchmentCardSwipeDirection>,
): ParchmentCardSwipeDirection? {
    if (allowedDirections.isEmpty()) return null
    val safeW = sample.deckWidthPx.coerceAtLeast(1f)
    val safeH = sample.deckHeightPx.coerceAtLeast(1f)
    val projectedX = sample.offsetX + sample.velocityX * VELOCITY_PROJECTION_SECONDS
    val projectedY = sample.offsetY + sample.velocityY * VELOCITY_PROJECTION_SECONDS
    val normX = abs(projectedX) / safeW
    val normY = abs(projectedY) / safeH
    val horiz =
        if (normX >= dismissThresholdFraction) {
            if (projectedX >= 0f) ParchmentCardSwipeDirection.RIGHT else ParchmentCardSwipeDirection.LEFT
        } else {
            null
        }
    val vert =
        if (normY >= dismissThresholdFraction) {
            if (projectedY >= 0f) ParchmentCardSwipeDirection.DOWN else ParchmentCardSwipeDirection.UP
        } else {
            null
        }
    val validH = horiz?.takeIf { it in allowedDirections }
    val validV = vert?.takeIf { it in allowedDirections }
    return when {
        validH != null && validV != null -> if (normX >= normY) validH else validV
        validH != null -> validH
        else -> validV
    }
}
