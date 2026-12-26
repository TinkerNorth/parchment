// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview

import android.view.View

/**
 * Thin bridge over package-private [GridLaneSizing] and [GridSpanIndex].
 */
internal class GridSpanSurface(
    val breadthPx: Int,
    val horizontalSpacingPx: Int,
    fixedLanes: Int,
    minLaneSizePx: Int,
    lookup: GridSpanSizeLookup?,
) {
    private val sizing: GridLaneSizing =
        if (minLaneSizePx > 0) {
            GridLaneSizing.adaptive(minLaneSizePx, horizontalSpacingPx)
        } else {
            GridLaneSizing.fixed(fixedLanes)
        }

    val laneCount: Int =
        sizing.resolve(
            View.MeasureSpec.makeMeasureSpec(breadthPx.coerceAtLeast(0), View.MeasureSpec.EXACTLY),
            breadthPx.coerceAtLeast(0).toLong(),
            horizontalSpacingPx,
        )

    private val spans: GridSpanIndex? = lookup?.let { GridSpanIndex(it, laneCount) }

    fun band(position: Int): Int = spans?.band(position) ?: (position / laneCount)

    fun lane(position: Int): Int = spans?.lane(position) ?: (position % laneCount)

    fun span(position: Int): Int = spans?.span(position) ?: 1

    fun bandCount(itemCount: Int): Int =
        if (itemCount <= 0) {
            0
        } else {
            spans?.bandCount(itemCount) ?: ((itemCount - 1) / laneCount + 1)
        }

    fun firstInBand(
        bandIndex: Int,
        itemCount: Int,
    ): Int =
        if (spans != null) {
            spans.first(bandIndex, itemCount)
        } else {
            (bandIndex * laneCount).coerceAtMost(itemCount)
        }

    fun laneLeft(laneIndex: Int): Int {
        val usable = (breadthPx - horizontalSpacingPx * (laneCount - 1)).coerceAtLeast(0)
        val base = usable / laneCount
        val extra = usable % laneCount
        return laneIndex * (base + horizontalSpacingPx) + minOf(laneIndex, extra)
    }

    fun spanWidth(
        laneIndex: Int,
        spanCount: Int,
    ): Int {
        val usable = (breadthPx - horizontalSpacingPx * (laneCount - 1)).coerceAtLeast(0)
        val base = usable / laneCount
        val extra = usable % laneCount
        var total = 0
        for (slot in laneIndex until laneIndex + spanCount) {
            total += base + if (slot < extra) 1 else 0
        }
        return (total + horizontalSpacingPx * (spanCount - 1)).coerceAtLeast(1)
    }
}
