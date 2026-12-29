// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import kotlin.math.abs

private const val DEFAULT_TV_PIVOT_FRACTION = 0.3f
private const val HASH_MULTIPLIER = 31

/**
 * Leanback-style TV focus-pivot [BringIntoViewSpec] aligning the focused item to a fixed fraction
 * of the scrollable viewport while respecting an optional leading inset (such as pinned sticky
 * headers or floating top chrome).
 *
 * By default, the leading edge of the focused item ([itemFraction] `= 0f`) aligns to 30% of the
 * unobstructed viewport extent ([pivotFraction] `= 0.3f`), matching Android TV and Google TV
 * browse-row alignment. When an item fits within the unobstructed viewport and aligning to the
 * pivot would clip its trailing edge, the target position is clamped so the entire item remains
 * visible.
 *
 * Provide this spec via `LocalBringIntoViewSpec` around any native Parchment lazy layout to opt
 * into TV pivot scrolling.
 *
 * @param pivotFraction fraction in `[0f, 1f]` of the unobstructed viewport extent where the
 *   focused item aligns
 * @param itemFraction fraction in `[0f, 1f]` of the focused item's extent anchored to the pivot
 *   line (`0f` aligns the leading edge, `0.5f` centers the item)
 * @param leadingInsetPx provider returning the leading occluded inset in pixels subtracted from
 *   the available viewport before computing the pivot line
 */
@Stable
public class ParchmentPivotBringIntoViewSpec(
    public val pivotFraction: Float = DEFAULT_TV_PIVOT_FRACTION,
    public val itemFraction: Float = 0f,
    public val leadingInsetPx: () -> Float = { 0f },
) : BringIntoViewSpec {
    init {
        require(pivotFraction.isFinite() && pivotFraction in 0f..1f) {
            "pivotFraction must be finite and in [0f, 1f]."
        }
        require(itemFraction.isFinite() && itemFraction in 0f..1f) {
            "itemFraction must be finite and in [0f, 1f]."
        }
    }

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        if (!isValidBringIntoViewInput(offset, size, containerSize)) return 0f
        val rawInset = leadingInsetPx()
        val inset = if (rawInset.isFinite()) rawInset.coerceIn(0f, containerSize) else 0f
        val available = (containerSize - inset).coerceAtLeast(0f)
        val itemExtent = abs(size)
        val rawTarget = inset + pivotFraction * available - itemFraction * itemExtent
        val clampedTarget =
            if (itemExtent <= available) {
                rawTarget.coerceIn(inset, containerSize - itemExtent)
            } else {
                rawTarget.coerceAtLeast(inset)
            }
        return offset - clampedTarget
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentPivotBringIntoViewSpec) return false
        return pivotFraction == other.pivotFraction &&
            itemFraction == other.itemFraction &&
            leadingInsetPx == other.leadingInsetPx
    }

    override fun hashCode(): Int {
        var result = pivotFraction.hashCode()
        result = HASH_MULTIPLIER * result + itemFraction.hashCode()
        result = HASH_MULTIPLIER * result + leadingInsetPx.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentPivotBringIntoViewSpec(pivot=$pivotFraction, item=$itemFraction)"
}

/**
 * Marks a scrollable row, shelf, or grid container as a TV focus group that automatically saves
 * and restores its last focused child when D-pad focus leaves and re-enters the container.
 *
 * Combines Compose's [focusRestorer] and [focusGroup] modifiers in the required order so moving
 * vertically across nested horizontal browse shelves (such as [LazyParchmentShelf]) returns focus
 * to each shelf's previously focused item rather than resetting to the nearest geometric edge.
 *
 * @param fallback optional [FocusRequester] focused when restoring focus into a group that has no
 *   previously saved child or whose saved child is no longer composed
 * @return a [Modifier] applying focus restoration and focus grouping
 */
public fun Modifier.parchmentTvFocusGroup(fallback: FocusRequester = FocusRequester.Default): Modifier =
    this.focusRestorer(fallback).focusGroup()

private fun isValidBringIntoViewInput(
    offset: Float,
    size: Float,
    containerSize: Float,
): Boolean = offset.isFinite() && size.isFinite() && containerSize.isFinite() && containerSize > 0f
