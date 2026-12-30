// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable

private const val HASH_MULTIPLIER = 31
internal const val DEFAULT_PREFETCH_LOOKAHEAD_COUNT = 2

/**
 * Snapshot of the active prefetch working range ahead of the visible viewport.
 *
 * @param firstIndex inclusive start of the prefetch range
 * @param lastIndex inclusive end, smaller than the start for an empty range
 * @param direction direction of travel in item order
 */
@Immutable
public class ParchmentWorkingRange(
    public val firstIndex: Int,
    public val lastIndex: Int,
    public val direction: Int,
) {
    /** Whether this working range contains zero item indices. */
    public val isEmpty: Boolean
        get() = firstIndex > lastIndex

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentWorkingRange) return false
        return firstIndex == other.firstIndex && lastIndex == other.lastIndex && direction == other.direction
    }

    override fun hashCode(): Int {
        var result = firstIndex
        result = HASH_MULTIPLIER * result + lastIndex
        result = HASH_MULTIPLIER * result + direction
        return result
    }

    override fun toString(): String =
        "ParchmentWorkingRange(firstIndex=$firstIndex, lastIndex=$lastIndex, " +
            "direction=$direction)"

    public companion object {
        /** Empty working range sentinel (`firstIndex > lastIndex`). */
        public val Empty: ParchmentWorkingRange = ParchmentWorkingRange(firstIndex = 0, lastIndex = -1, direction = 0)
    }
}

/**
 * Opt-in observer notified whenever positions enter or exit a layout's lookahead working range.
 *
 * A resize or a change in lookahead can move this range while scrolling is idle. When an observer
 * is removed or replaced, it receives exits for its remaining positions and an empty range. A new
 * observer receives entries for the positions active at its first measurement.
 *
 * Callbacks run synchronously during measurement or disposal. Defer programmatic scrolling to a
 * later frame while the layout is attached. Scrolling directly here can reenter measurement.
 */
@Immutable
public fun interface ParchmentWorkingRangeObserver {
    public fun onWorkingRangeChanged(
        entered: IntArray,
        exited: IntArray,
        range: ParchmentWorkingRange,
    )
}

/**
 * Immutable lookahead prefetch configuration applied to a [ParchmentState].
 *
 * @param lookaheadCount number of items to prepare beyond the viewport
 * @param workingRangeObserver optional callback for changes to the active prefetch range
 */
@Immutable
public class ParchmentPrefetchConfig(
    public val lookaheadCount: Int = DEFAULT_PREFETCH_LOOKAHEAD_COUNT,
    public val workingRangeObserver: ParchmentWorkingRangeObserver? = null,
) {
    init {
        require(lookaheadCount >= 0) { "lookaheadCount must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPrefetchConfig) return false
        return lookaheadCount == other.lookaheadCount && workingRangeObserver == other.workingRangeObserver
    }

    override fun hashCode(): Int {
        var result = lookaheadCount
        result = HASH_MULTIPLIER * result + workingRangeObserver.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentPrefetchConfig(lookaheadCount=$lookaheadCount)"

    public companion object {
        /** Default lookahead prefetch configuration (`lookaheadCount = 2`). */
        public val Default: ParchmentPrefetchConfig = ParchmentPrefetchConfig()

        /** Prefetch configuration disabling speculative lookahead (`lookaheadCount = 0`). */
        public val Disabled: ParchmentPrefetchConfig = ParchmentPrefetchConfig(lookaheadCount = 0)
    }
}
