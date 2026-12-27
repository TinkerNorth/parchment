// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.ui.unit.Constraints

internal class SpatialTilePlacement(
    val position: Int,
    val lane: Int,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
)

/**
 * Thin bridge over package-private [MasonryIndex] and [JustifiedIndex].
 */
internal class SpatialIndexSurface private constructor(
    private val index: SpatialIndex,
    val widthPx: Int,
) {
    val columnCount: Int
        get() = index.columnCount()

    val knownRowCount: Int
        get() = index.knownRowCount()

    fun knownHeight(): Long = index.knownHeight()

    fun packedCount(): Int = index.packedCount()

    fun ensureThrough(
        endPixel: Long,
        itemCount: Int,
    ) {
        index.ensureThrough(endPixel, itemCount)
    }

    fun topOf(
        position: Int,
        itemCount: Int,
    ): Long {
        if (itemCount <= 0 || widthPx <= 0) return 0L
        val bounded = position.coerceIn(0, itemCount - 1)
        index.ensurePosition(bounded, itemCount)
        return index.top(bounded)
    }

    fun visible(
        offset: Long,
        extent: Int,
        itemCount: Int,
    ): List<SpatialTilePlacement> {
        val end = offset.coerceAtMost(Long.MAX_VALUE - extent.coerceAtLeast(0)) + extent.coerceAtLeast(0)
        val count = if (extent > 0 && itemCount > 0) index.collectVisible(offset, end, itemCount) else 0
        if (count == 0) return emptyList()
        val result = ArrayList<SpatialTilePlacement>(count)
        for (slot in 0 until count) {
            val pos = index.visiblePosition(slot)
            val top = index.top(pos)
            val bottom = index.bottom(pos)
            result.add(
                SpatialTilePlacement(
                    position = pos,
                    lane = index.lane(pos),
                    left = index.left(pos),
                    top = (top - offset).toInt(),
                    width = index.width(pos),
                    height = (bottom - top).toInt().coerceAtLeast(1),
                ),
            )
        }
        return result
    }

    fun invalidateFrom(position: Int) {
        index.invalidateFrom(position)
    }

    fun tileConstraints(
        position: Int,
        itemCount: Int,
    ): Constraints? {
        if (position !in 0 until itemCount || widthPx <= 0) return null
        index.ensurePosition(position, itemCount)
        val width = index.width(position)
        val height = (index.bottom(position) - index.top(position)).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        return if (width > 0 && height > 0) Constraints.fixed(width, height) else null
    }

    fun tilePlacement(
        position: Int,
        offset: Long,
        itemCount: Int,
    ): SpatialTilePlacement? {
        if (position !in 0 until itemCount || widthPx <= 0) return null
        index.ensurePosition(position, itemCount)
        val width = index.width(position)
        val top = index.top(position)
        val height = (index.bottom(position) - top).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        return if (width > 0 && height > 0) {
            SpatialTilePlacement(
                position = position,
                lane = index.lane(position),
                left = index.left(position),
                top = (top - offset).toInt(),
                width = width,
                height = height,
            )
        } else {
            null
        }
    }

    companion object {
        fun masonry(
            ratios: ItemAspectRatios,
            widthPx: Int,
            columns: Int,
            horizontalGapPx: Int,
            verticalGapPx: Int,
        ): SpatialIndexSurface {
            val index = MasonryIndex(ratios, widthPx, columns, horizontalGapPx, verticalGapPx)
            return SpatialIndexSurface(index, widthPx)
        }

        fun justified(
            ratios: ItemAspectRatios,
            widthPx: Int,
            targetRowHeightPx: Int,
            gapPx: Int,
        ): SpatialIndexSurface {
            val index = JustifiedIndex(ratios, widthPx, targetRowHeightPx, gapPx)
            return SpatialIndexSurface(index, widthPx)
        }
    }
}
