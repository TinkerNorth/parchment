// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.engine.ScrollPhysicsEngine
import mobi.parchment.widget.adapterview.SnapAlignment
import kotlin.math.abs

internal object CircularVirtualSpace {
    const val CIRCULAR_EPOCH_CYCLES: Long = 2048L

    fun circularVirtualMaxScroll(periodLength: Long): Long {
        if (periodLength <= 0L) return 0L
        val cycles = minOf(CIRCULAR_EPOCH_CYCLES, Long.MAX_VALUE / periodLength)
        return periodLength * cycles
    }

    fun circularCenterOffset(periodLength: Long): Long {
        if (periodLength <= 0L) return 0L
        return circularVirtualMaxScroll(periodLength) / 2L / periodLength * periodLength
    }

    fun wrapCircularPosition(
        offset: Long,
        periodLength: Long,
    ): Long {
        if (periodLength <= 0L) return 0L
        val mod = offset % periodLength
        return if (mod < 0L) mod + periodLength else mod
    }

    fun nearestCircularOffset(
        currentOffset: Long,
        periodLength: Long,
        targetInPeriod: Long,
        maxScroll: Long,
    ): Long {
        if (periodLength <= 0L || maxScroll <= 0L) return 0L
        val wrappedTarget = wrapCircularPosition(targetInPeriod, periodLength)
        val cycleBase = (currentOffset / periodLength) * periodLength
        val candidates =
            longArrayOf(
                cycleBase - periodLength + wrappedTarget,
                cycleBase + wrappedTarget,
                cycleBase + periodLength + wrappedTarget,
            )
        var best = -1L
        var bestDist = Long.MAX_VALUE
        for (candidate in candidates) {
            if (candidate in 0L..maxScroll) {
                val dist = abs(candidate - currentOffset)
                if (dist < bestDist) {
                    bestDist = dist
                    best = candidate
                }
            }
        }
        return if (best >= 0L) best else wrappedTarget.coerceIn(0L, maxScroll)
    }

    fun isEffectiveReverseScrolling(
        orientation: Orientation,
        reverseLayout: Boolean,
        layoutDirection: LayoutDirection,
    ): Boolean =
        if (orientation == Orientation.Vertical) {
            reverseLayout
        } else {
            (layoutDirection == LayoutDirection.Rtl) xor reverseLayout
        }
}

internal object ViewportItemMetrics {
    private const val HALF = 0.5f

    fun viewportMainExtent(info: ParchmentLayoutInfo): Int =
        if (info.orientation == Orientation.Vertical) info.viewportSize.height else info.viewportSize.width

    fun logicalItemStart(
        item: ParchmentItemInfo,
        vertical: Boolean,
        viewportMain: Int,
        mirrored: Boolean,
    ): Int {
        val physical = if (vertical) item.offset.y else item.offset.x
        val extent = if (vertical) item.size.height else item.size.width
        return if (mirrored) viewportMain - physical - extent else physical
    }

    fun visibleMainOverlapPx(
        item: ParchmentItemInfo,
        vertical: Boolean,
        viewportExtent: Int,
    ): Int {
        val start = if (vertical) item.offset.y else item.offset.x
        val extent = if (vertical) item.size.height else item.size.width
        return if (viewportExtent > 0) {
            (minOf(start + extent, viewportExtent) - maxOf(start, 0)).coerceAtLeast(0)
        } else {
            extent.coerceAtLeast(0)
        }
    }

    fun findMostVisibleItem(
        infos: List<ParchmentItemInfo>,
        vertical: Boolean,
        viewportExtent: Int,
    ): ParchmentItemInfo? {
        if (infos.isEmpty()) return null
        var best = infos[0]
        var bestOverlap = -1
        for (i in infos.indices) {
            val candidate = infos[i]
            val overlap = visibleMainOverlapPx(candidate, vertical, viewportExtent)
            if (overlap > bestOverlap) {
                bestOverlap = overlap
                best = candidate
            }
        }
        return best
    }

    fun findCenterMostItemIndex(
        info: ParchmentLayoutInfo,
        fallbackIndex: Int,
    ): Int {
        val visible = info.visibleItemsInfo
        if (visible.isEmpty()) return fallbackIndex
        val vertical = info.orientation == Orientation.Vertical
        val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
        val viewportCenter = viewportExtent.toFloat() * HALF
        var bestIndex = fallbackIndex
        var bestDist = Float.POSITIVE_INFINITY
        for (i in visible.indices) {
            val item = visible[i]
            val start = if (vertical) item.offset.y.toFloat() else item.offset.x.toFloat()
            val extent = if (vertical) item.size.height.toFloat() else item.size.width.toFloat()
            val dist = abs(start + extent * HALF - viewportCenter)
            if (dist < bestDist) {
                bestDist = dist
                bestIndex = item.index
            }
        }
        return bestIndex
    }
}

internal object CriticalSpringDriver {
    const val DEFAULT_SNAP_DENSITY_DPI: Float = 160f
    const val INITIAL_FRAME_LEAD_NANOS: Long = 8_000_000L
    const val NO_FRAME_NANOS: Long = Long.MIN_VALUE

    fun alignedStart(
        alignment: SnapAlignment,
        viewportExtentPx: Int,
        itemExtentPx: Long,
    ): Long =
        ScrollPhysicsEngine.alignedStart(
            alignment.viewportFraction,
            alignment.cellFraction,
            alignment.offsetPx,
            viewportExtentPx,
            itemExtentPx,
        )

    fun computeInitialFrameLeadNanos(frameNanos: Long): Long =
        if (frameNanos > Long.MIN_VALUE + INITIAL_FRAME_LEAD_NANOS) {
            frameNanos - INITIAL_FRAME_LEAD_NANOS
        } else {
            frameNanos
        }
}
