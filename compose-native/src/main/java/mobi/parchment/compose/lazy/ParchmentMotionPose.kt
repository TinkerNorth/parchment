// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import kotlin.math.max
import kotlin.math.min

private const val HASH_MULTIPLIER = 31
private const val HALF = 0.5f

/**
 * Immutable per-item viewport pose computed during layout or placement without recomposing items.
 *
 * [centerDistancePx] is signed (`itemCenter - viewportCenter`); [normalizedProgress] spans
 * `[-1f, 1f]` across the viewport; [visibleFraction] spans `[0f, 1f]`.
 */
@Immutable
public class ParchmentMotionPose(
    public val itemIndex: Int,
    public val centerDistancePx: Float,
    public val normalizedProgress: Float,
    public val visibleFraction: Float,
    public val viewportExtentPx: Int,
    public val reducedMotion: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentMotionPose) return false
        return itemIndex == other.itemIndex &&
            centerDistancePx == other.centerDistancePx &&
            normalizedProgress == other.normalizedProgress &&
            visibleFraction == other.visibleFraction &&
            viewportExtentPx == other.viewportExtentPx &&
            reducedMotion == other.reducedMotion
    }

    override fun hashCode(): Int {
        var result = itemIndex
        result = HASH_MULTIPLIER * result + centerDistancePx.hashCode()
        result = HASH_MULTIPLIER * result + normalizedProgress.hashCode()
        result = HASH_MULTIPLIER * result + visibleFraction.hashCode()
        result = HASH_MULTIPLIER * result + viewportExtentPx
        result = HASH_MULTIPLIER * result + reducedMotion.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentMotionPose(index=$itemIndex, centerDistancePx=$centerDistancePx, " +
            "progress=$normalizedProgress, visible=$visibleFraction, reduced=$reducedMotion)"

    public companion object {
        /** Computes a [ParchmentMotionPose] for visible [itemIndex] from [layoutInfo], or `null` if offscreen. */
        public fun compute(
            layoutInfo: ParchmentLayoutInfo,
            itemIndex: Int,
            reducedMotion: Boolean = false,
        ): ParchmentMotionPose? {
            val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == itemIndex } ?: return null
            val vertical = layoutInfo.orientation == Orientation.Vertical
            val itemStart = if (vertical) item.offset.y else item.offset.x
            val itemExtent = if (vertical) item.size.height else item.size.width
            val viewportExtent = if (vertical) layoutInfo.viewportSize.height else layoutInfo.viewportSize.width
            return computeForBounds(
                itemIndex = itemIndex,
                itemStartPx = itemStart,
                itemExtentPx = itemExtent,
                viewportExtentPx = viewportExtent,
                reducedMotion = reducedMotion,
            )
        }

        /** Computes a [ParchmentMotionPose] directly from pixel item and viewport bounds. */
        public fun computeForBounds(
            itemIndex: Int,
            itemStartPx: Int,
            itemExtentPx: Int,
            viewportExtentPx: Int,
            reducedMotion: Boolean = false,
        ): ParchmentMotionPose {
            val safeViewport = viewportExtentPx.coerceAtLeast(1)
            val safeExtent = itemExtentPx.coerceAtLeast(1)
            val itemCenter = itemStartPx.toFloat() + safeExtent.toFloat() * HALF
            val viewportCenter = safeViewport.toFloat() * HALF
            val centerDistance = itemCenter - viewportCenter
            val halfViewport = max(viewportCenter, 1f)
            val progress = (centerDistance / halfViewport).coerceIn(-1f, 1f)
            val overlapStart = max(itemStartPx, 0)
            val overlapEnd = min(itemStartPx + itemExtentPx, safeViewport)
            val visiblePixels = (overlapEnd - overlapStart).coerceAtLeast(0)
            val visibleFraction = (visiblePixels.toFloat() / safeExtent.toFloat()).coerceIn(0f, 1f)
            return ParchmentMotionPose(
                itemIndex = itemIndex,
                centerDistancePx = centerDistance,
                normalizedProgress = progress,
                visibleFraction = visibleFraction,
                viewportExtentPx = safeViewport,
                reducedMotion = reducedMotion,
            )
        }
    }
}
