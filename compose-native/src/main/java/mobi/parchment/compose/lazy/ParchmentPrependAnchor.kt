// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable

private const val HASH_MULTIPLIER = 31

/**
 * Policy governing how scroll position responds when items are prepended to the leading edge of a
 * Parchment lazy layout.
 */
@Immutable
public enum class ParchmentPrependAnchorPolicy {
    /**
     * Always maintains the exact viewport pixel position of the previously visible anchor item
     * across top prepends (even when previously positioned at index `0`, offset `0`), emitting a
     * [ParchmentPrependEvent] so callers can display a "New items" affordance.
     */
    MAINTAIN_VIEWPORT_ANCHOR,

    /**
     * Keeps the viewport pinned at scroll offset `0` when already resting at the very start so
     * newly prepended items appear immediately; otherwise maintains the exact viewport pixel edge
     * of the current reading anchor with zero jump and emits [ParchmentPrependEvent].
     */
    PIN_START_IF_AT_START,

    /** Leaves the current scroll offset untouched across top prepends. */
    NONE,
}

/**
 * Immutable event emitted when a top prepend is absorbed by a Parchment lazy layout while holding
 * the viewport anchored to an existing item.
 *
 * @property prependedCount positive number of items inserted before the previous leading item
 * @property firstNewItemIndex nonnegative index of the first newly prepended item (`0`, or `1`
 *   when inserted after a pinned leading header)
 * @property anchorKey stable 64-bit key of the existing item kept anchored in the viewport
 */
@Immutable
public class ParchmentPrependEvent(
    public val prependedCount: Int,
    public val firstNewItemIndex: Int,
    public val anchorKey: Long,
) {
    init {
        require(prependedCount > 0) { "prependedCount must be positive." }
        require(firstNewItemIndex >= 0) { "firstNewItemIndex must be nonnegative." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPrependEvent) return false
        return prependedCount == other.prependedCount &&
            firstNewItemIndex == other.firstNewItemIndex &&
            anchorKey == other.anchorKey
    }

    override fun hashCode(): Int {
        var result = prependedCount
        result = HASH_MULTIPLIER * result + firstNewItemIndex
        result = HASH_MULTIPLIER * result + anchorKey.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentPrependEvent(prependedCount=$prependedCount, " +
            "firstNewItemIndex=$firstNewItemIndex, anchorKey=$anchorKey)"
}
