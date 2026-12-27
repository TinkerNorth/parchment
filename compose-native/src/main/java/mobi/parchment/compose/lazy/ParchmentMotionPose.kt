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
public class ParchmentMotionPose {
    /** Zero-based adapter index of the evaluated item. */
    public val itemIndex: Int

    /** Signed distance in pixels from the viewport center to the item center. */
    public val centerDistancePx: Float

    /** Clamped viewport progress in `[-1f, 1f]` where `0f` is centered. */
    public val normalizedProgress: Float

    /** Fraction of the item currently overlapping the viewport in `[0f, 1f]`. */
    public val visibleFraction: Float

    /** Main-axis extent of the viewport in pixels. */
    public val viewportExtentPx: Int

    /** Whether platform reduced motion is active (`MotionDurationScale == 0f`). */
    public val reducedMotion: Boolean

    /** Primary scroll orientation of the host layout. */
    public val orientation: Orientation

    /** Measured main-axis extent of the item in pixels (`0` when unspecified). */
    public val itemExtentPx: Int

    /** Signed instantaneous scroll velocity in pixels per second (`0f` when stationary). */
    public val scrollVelocityPxPerSecond: Float

    /** Whether the host layout is configured in right-to-left (`LayoutDirection.Rtl`) direction. */
    public val isRtl: Boolean

    /** Whether items are laid out and scrolled in reverse direction (`reverseLayout = true`). */
    public val reverseLayout: Boolean

    public constructor(
        itemIndex: Int,
        centerDistancePx: Float,
        normalizedProgress: Float,
        visibleFraction: Float,
        viewportExtentPx: Int,
        reducedMotion: Boolean,
    ) {
        this.itemIndex = itemIndex
        this.centerDistancePx = centerDistancePx
        this.normalizedProgress = normalizedProgress
        this.visibleFraction = visibleFraction
        this.viewportExtentPx = viewportExtentPx
        this.reducedMotion = reducedMotion
        this.orientation = Orientation.Vertical
        this.itemExtentPx = 0
        this.scrollVelocityPxPerSecond = 0f
        this.isRtl = false
        this.reverseLayout = false
    }

    internal constructor(
        base: ParchmentMotionPose,
        orientation: Orientation,
        itemExtentPx: Int,
        scrollVelocityPxPerSecond: Float,
        isRtl: Boolean = base.isRtl,
        reverseLayout: Boolean = base.reverseLayout,
    ) {
        this.itemIndex = base.itemIndex
        this.centerDistancePx = base.centerDistancePx
        this.normalizedProgress = base.normalizedProgress
        this.visibleFraction = base.visibleFraction
        this.viewportExtentPx = base.viewportExtentPx
        this.reducedMotion = base.reducedMotion
        this.orientation = orientation
        this.itemExtentPx = itemExtentPx.coerceAtLeast(0)
        this.scrollVelocityPxPerSecond = if (scrollVelocityPxPerSecond.isFinite()) scrollVelocityPxPerSecond else 0f
        this.isRtl = isRtl
        this.reverseLayout = reverseLayout
    }

    /**
     * Returns a copy of this pose enriched with layout [orientation], measured [itemExtentPx],
     * instantaneous [scrollVelocityPxPerSecond], right-to-left [isRtl], and [reverseLayout] flags.
     */
    public fun withContext(
        orientation: Orientation = this.orientation,
        itemExtentPx: Int = this.itemExtentPx,
        scrollVelocityPxPerSecond: Float = this.scrollVelocityPxPerSecond,
        isRtl: Boolean = this.isRtl,
        reverseLayout: Boolean = this.reverseLayout,
    ): ParchmentMotionPose =
        ParchmentMotionPose(
            base = this,
            orientation = orientation,
            itemExtentPx = itemExtentPx,
            scrollVelocityPxPerSecond = scrollVelocityPxPerSecond,
            isRtl = isRtl,
            reverseLayout = reverseLayout,
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentMotionPose &&
            itemIndex == other.itemIndex &&
            centerDistancePx == other.centerDistancePx &&
            normalizedProgress == other.normalizedProgress &&
            visibleFraction == other.visibleFraction &&
            viewportExtentPx == other.viewportExtentPx &&
            reducedMotion == other.reducedMotion &&
            orientation == other.orientation &&
            itemExtentPx == other.itemExtentPx &&
            scrollVelocityPxPerSecond == other.scrollVelocityPxPerSecond &&
            isRtl == other.isRtl &&
            reverseLayout == other.reverseLayout
    }

    override fun hashCode(): Int {
        var result = itemIndex
        result = HASH_MULTIPLIER * result + centerDistancePx.hashCode()
        result = HASH_MULTIPLIER * result + normalizedProgress.hashCode()
        result = HASH_MULTIPLIER * result + visibleFraction.hashCode()
        result = HASH_MULTIPLIER * result + viewportExtentPx
        result = HASH_MULTIPLIER * result + reducedMotion.hashCode()
        result = HASH_MULTIPLIER * result + orientation.hashCode()
        result = HASH_MULTIPLIER * result + itemExtentPx
        result = HASH_MULTIPLIER * result + scrollVelocityPxPerSecond.hashCode()
        result = HASH_MULTIPLIER * result + isRtl.hashCode()
        result = HASH_MULTIPLIER * result + reverseLayout.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentMotionPose(index=$itemIndex, centerDistancePx=$centerDistancePx, " +
            "progress=$normalizedProgress, visible=$visibleFraction, reduced=$reducedMotion, " +
            "orientation=$orientation, itemExtentPx=$itemExtentPx, velocity=$scrollVelocityPxPerSecond, " +
            "isRtl=$isRtl, reverseLayout=$reverseLayout)"

    public companion object {
        /**
         * Computes a [ParchmentMotionPose] for visible [itemIndex] from [layoutInfo] relative to
         * the padded viewport center, or `null` if offscreen.
         */
        public fun compute(
            layoutInfo: ParchmentLayoutInfo,
            itemIndex: Int,
            reducedMotion: Boolean = false,
            isRtl: Boolean = false,
        ): ParchmentMotionPose? {
            val item = layoutInfo.findVisibleItem(itemIndex) ?: return null
            val vertical = layoutInfo.orientation == Orientation.Vertical
            val itemStart = if (vertical) item.offset.y else item.offset.x
            val itemExtent = if (vertical) item.size.height else item.size.width
            val viewportExtent = if (vertical) layoutInfo.viewportSize.height else layoutInfo.viewportSize.width
            val leadingPad = layoutInfo.beforeContentPadding.coerceAtLeast(0)
            val trailingPad = layoutInfo.afterContentPadding.coerceAtLeast(0)
            val mirrored = if (vertical) layoutInfo.reverseLayout else (isRtl xor layoutInfo.reverseLayout)
            val physicalStartPad = if (mirrored) trailingPad else leadingPad
            val physicalEndPad = if (mirrored) leadingPad else trailingPad
            val safeViewport = viewportExtent.coerceAtLeast(1)
            val safeExtent = itemExtent.coerceAtLeast(1)
            val totalPad = physicalStartPad + physicalEndPad
            val paddedExtent = (safeViewport - totalPad).coerceAtLeast(1)
            val viewportCenter =
                if (totalPad < safeViewport) {
                    physicalStartPad.toFloat() + paddedExtent.toFloat() * HALF
                } else {
                    safeViewport.toFloat() * HALF
                }
            val centerDistance = itemStart.toFloat() + safeExtent.toFloat() * HALF - viewportCenter
            val halfPadded = max(paddedExtent.toFloat() * HALF, 1f)
            val progress = (centerDistance / halfPadded).coerceIn(-1f, 1f)
            val visiblePixels = (min(itemStart + itemExtent, safeViewport) - max(itemStart, 0)).coerceAtLeast(0)
            val visibleFraction = (visiblePixels.toFloat() / safeExtent.toFloat()).coerceIn(0f, 1f)
            return ParchmentMotionPose(
                itemIndex = itemIndex,
                centerDistancePx = centerDistance,
                normalizedProgress = progress,
                visibleFraction = visibleFraction,
                viewportExtentPx = paddedExtent,
                reducedMotion = reducedMotion,
            ).withContext(
                orientation = layoutInfo.orientation,
                itemExtentPx = itemExtent,
                isRtl = isRtl,
                reverseLayout = layoutInfo.reverseLayout,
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
            ).withContext(itemExtentPx = itemExtentPx.coerceAtLeast(0))
        }
    }
}
