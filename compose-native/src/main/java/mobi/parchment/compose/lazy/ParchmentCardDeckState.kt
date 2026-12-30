// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import mobi.parchment.compose.lazy.internal.motion.CardDeckReducer
import kotlin.math.abs

internal const val DEFAULT_DECK_DISMISS_THRESHOLD_FRACTION: Float = 0.38f
private const val SWIPE_DIRECTION_DEADZONE = 0.05f
private const val VELOCITY_PROJECTION_SECONDS = 0.18f

/**
 * Hoistable, saveable state controller for [LazyParchmentCardDeck] tracking the active top card,
 * live 2D peel progress, the 64 most recent distinct dismissals, and focus jumps.
 *
 * @param initialTopIndex nonnegative index to show once the first nonempty data arrives
 */
@Stable
public class ParchmentCardDeckState(
    initialTopIndex: Int = 0,
) {
    init {
        require(initialTopIndex >= 0) { "Initial top index must be nonnegative." }
    }

    private val reducer = CardDeckReducer(initialTopIndex)
    internal var generation: Long = 0L
        private set
    internal var settleJob: Job? = null

    /** True during an accepted drag and while the card settles or springs back. */
    public var isDragging: Boolean by mutableStateOf(false)
        private set

    /** Zero-based index of the card currently on top of the deck. */
    public var topIndex: Int by mutableIntStateOf(initialTopIndex)
        private set

    /** Normalized horizontal drag progress of the top card in `[-1f, 1f]`. */
    public var swipeProgressX: Float by mutableFloatStateOf(0f)
        private set

    /** Normalized vertical drag progress of the top card in `[-1f, 1f]`. */
    public var swipeProgressY: Float by mutableFloatStateOf(0f)
        private set

    // Reading raw progress in the deck's placement block would invalidate it on every move.
    internal var hasSwipeProgress: Boolean by mutableStateOf(false)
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
     * Dismisses the top card if one is available. Repeated dismissals of one index replace its
     * earlier undo entry.
     *
     * @param direction physical direction of the dismissal
     */
    public fun dismiss(direction: ParchmentCardSwipeDirection) {
        if (reducer.dismiss()) {
            lastDismissedDirection = direction
            publish()
        }
    }

    /**
     * Restores the most recently dismissed card to the top of the deck.
     *
     * @return true if a card was restored, false if the undo stack was empty
     */
    public fun undo(): Boolean {
        if (!reducer.undo()) return false
        publish()
        return true
    }

    /**
     * Brings a card to the front without rewriting the undo stack.
     *
     * @param index nonnegative position, clamped to the last available card
     */
    public fun bringToFront(index: Int) {
        require(index >= 0) { "Card index must be nonnegative." }
        reducer.bringToFront(index)
        publish()
    }

    /**
     * Clears the undo stack and cancels any active interaction.
     *
     * @param topIndex nonnegative starting position, clamped to the attached item count
     */
    public fun reset(topIndex: Int = 0) {
        require(topIndex >= 0) { "Top index must be nonnegative." }
        reducer.reset(topIndex)
        lastDismissedDirection = null
        publish()
    }

    /** Cancels the current drag or spring immediately without dismissing or calling the listener. */
    public fun cancelActiveInteraction() {
        generation++
        settleJob?.cancel()
        settleJob = null
        isDragging = false
        updateDrag(0f, 0f, 1f, 1f)
    }

    internal fun beginInteraction(): Long {
        generation++
        settleJob?.cancel()
        settleJob = null
        isDragging = true
        return generation
    }

    private fun publish() {
        topIndex = reducer.top
        dismissedCount = reducer.size
        cancelActiveInteraction()
    }

    internal fun syncItemCount(count: Int) {
        reducer.sync(count)
        if (topIndex != reducer.top || dismissedCount != reducer.size) {
            if (reducer.size == 0) lastDismissedDirection = null
            publish()
        }
    }

    internal fun updateDrag(
        offsetX: Float,
        offsetY: Float,
        deckWidthPx: Float,
        deckHeightPx: Float,
    ) {
        val safeW = if (deckWidthPx >= 1f) deckWidthPx else 1f
        val safeH = if (deckHeightPx >= 1f) deckHeightPx else 1f
        dragOffsetX = if (offsetX.isFinite()) offsetX else 0f
        dragOffsetY = if (offsetY.isFinite()) offsetY else 0f
        val progressX = (dragOffsetX / safeW).coerceIn(-1f, 1f)
        val progressY = (dragOffsetY / safeH).coerceIn(-1f, 1f)
        swipeProgressX = progressX
        swipeProgressY = progressY
        hasSwipeProgress = progressX != 0f || progressY != 0f
        activeSwipeDirection = resolveDeckSwipeDirection(progressX, progressY)
    }

    public companion object {
        private const val KEY_TOP_INDEX = "top_index"
        private const val KEY_DISMISSED_HISTORY = "dismissed_history"
        private const val KEY_DIRECTION = "last_dismissed_direction"

        /** Saves the top index, last dismissal direction and up to 64 undo positions. */
        public val Saver: Saver<ParchmentCardDeckState, Bundle> =
            object : Saver<ParchmentCardDeckState, Bundle> {
                override fun SaverScope.save(value: ParchmentCardDeckState): Bundle {
                    val bundle = Bundle()
                    bundle.putInt(KEY_TOP_INDEX, value.topIndex)
                    bundle.putIntArray(KEY_DISMISSED_HISTORY, value.reducer.snapshot())
                    bundle.putString(KEY_DIRECTION, value.lastDismissedDirection?.name)
                    return bundle
                }

                override fun restore(value: Bundle): ParchmentCardDeckState {
                    val top = value.getInt(KEY_TOP_INDEX).coerceAtLeast(0)
                    val state = ParchmentCardDeckState(initialTopIndex = top)
                    value.getIntArray(KEY_DISMISSED_HISTORY)?.let(state.reducer::restore)
                    state.dismissedCount = state.reducer.size
                    val saved = value.getString(KEY_DIRECTION)
                    state.lastDismissedDirection = ParchmentCardSwipeDirection.entries.firstOrNull { it.name == saved }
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
 * Immutable set of physical swipe directions. Pass no directions to disable swipe dismissal.
 *
 * @param directions permitted directions in any order
 */
@Immutable
public class ParchmentCardSwipeDirections(
    vararg directions: ParchmentCardSwipeDirection,
) {
    private val bits = directions.fold(0) { mask, direction -> mask or (1 shl direction.ordinal) }

    /**
     * Tests whether a direction is allowed.
     *
     * @param direction physical swipe direction
     * @return true when the direction belongs to this set
     */
    public operator fun contains(direction: ParchmentCardSwipeDirection): Boolean {
        val flag = 1 shl direction.ordinal
        return (bits and flag) != 0
    }

    internal fun isEmpty(): Boolean = bits == 0

    internal val horizontal: Boolean
        get() = ParchmentCardSwipeDirection.LEFT in this || ParchmentCardSwipeDirection.RIGHT in this

    internal val vertical: Boolean
        get() = ParchmentCardSwipeDirection.UP in this || ParchmentCardSwipeDirection.DOWN in this

    override fun equals(other: Any?): Boolean = other is ParchmentCardSwipeDirections && other.bits == bits

    override fun hashCode(): Int = bits
}

/**
 * Remembers and saves a [ParchmentCardDeckState] starting at [initialTopIndex].
 *
 * @param initialTopIndex nonnegative starting card index
 * @return the remembered or restored deck state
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
    allowedDirections: ParchmentCardSwipeDirections,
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
