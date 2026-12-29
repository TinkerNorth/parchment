// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable

/**
 * Supplies estimated or exact pixel extents for items in [LazyParchmentList] and
 * [LazyParchmentShelf] before composition, enabling logarithmic jumps across million-item
 * collections without composing intermediate rows.
 */
@Immutable
public fun interface ParchmentItemExtentProvider {
    /**
     * Returns the estimated or exact main-axis extent in pixels for [position], or a non-positive
     * value to fall back to the layout's default estimate.
     *
     * @param position zero-based item position
     * @param vertical `true` for vertical lists, `false` for horizontal shelves
     * @return positive extent in pixels, or `<= 0` when unknown
     */
    public fun getItemExtent(
        position: Int,
        vertical: Boolean,
    ): Int

    /**
     * Optional O(1) prefix sum of item extents (excluding spacing) for the first [count] items
     * (`0 until count`).
     *
     * Return a negative value when exact prefix sums are not available; the layout will then index
     * per-item extents in a run-length compressed `ExtentSumEngine`.
     *
     * @param count exclusive prefix end in `0..itemCount`
     * @param vertical `true` for vertical lists, `false` for horizontal shelves
     * @return cumulative extent in pixels, or a negative sentinel when unavailable
     */
    public fun getItemExtentPrefix(
        count: Int,
        vertical: Boolean,
    ): Long = -1L

    /**
     * Monotonic generation token incremented whenever extent estimates change for the same
     * provider instance, prompting [LazyParchmentList] and [LazyParchmentShelf] to rebuild their
     * cached extent surface.
     *
     * @param vertical `true` for vertical lists, `false` for horizontal shelves
     * @return generation token
     */
    public fun getItemExtentGeneration(vertical: Boolean): Long = 0L
}
