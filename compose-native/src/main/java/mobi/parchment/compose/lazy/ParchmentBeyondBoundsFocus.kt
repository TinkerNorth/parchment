// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import mobi.parchment.compose.lazy.internal.core.numericHash
import mobi.parchment.compose.lazy.internal.focus.TvFocusGroupElement
import mobi.parchment.compose.lazy.internal.focus.isValidBringIntoViewInput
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
 * into TV pivot scrolling. The leading edge follows layout direction and scroll order.
 * Overlapping content padding, sticky headers and [leadingInsetPx] count only once.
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
        return distanceInViewport(offset - inset, size, containerSize - inset)
    }

    internal fun distanceInViewport(
        offset: Float,
        size: Float,
        available: Float,
    ): Float {
        val itemExtent = abs(size)
        val rawTarget = pivotFraction * available - itemFraction * itemExtent
        val clampedTarget =
            if (itemExtent <= available) {
                rawTarget.coerceIn(0f, available - itemExtent)
            } else {
                rawTarget.coerceAtLeast(0f)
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
        var result = pivotFraction.numericHash()
        result = HASH_MULTIPLIER * result + itemFraction.numericHash()
        result = HASH_MULTIPLIER * result + leadingInsetPx.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentPivotBringIntoViewSpec(pivot=$pivotFraction, item=$itemFraction)"
}

/**
 * Marks a scrollable row, shelf, or grid container as a TV focus group that automatically saves
 * and restores its last focused child when D-pad focus leaves and re-enters the container.
 *
 * Native Parchment scrollables reuse their existing focus group and remember one stable item
 * key. [LazyParchmentShelf] already enables this behavior. Applying the modifier there supplies
 * a custom fallback.
 *
 * @param fallback optional [FocusRequester] focused when no remembered item can receive focus
 * @return a [Modifier] applying focus restoration and focus grouping
 */
public fun Modifier.parchmentTvFocusGroup(fallback: FocusRequester = FocusRequester.Default): Modifier {
    val group = TvFocusGroupElement(fallback)
    return then(group)
}
