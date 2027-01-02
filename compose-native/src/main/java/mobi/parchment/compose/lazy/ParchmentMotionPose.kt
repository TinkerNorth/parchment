// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import mobi.parchment.compose.lazy.internal.core.numericHash
import mobi.parchment.compose.lazy.internal.motion.populateSpatialPose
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

    internal constructor(pose: MutableSpatialPose) {
        itemIndex = pose.itemIndex
        centerDistancePx = pose.centerDistancePx
        normalizedProgress = pose.normalizedProgress
        visibleFraction = pose.visibleFraction
        viewportExtentPx = pose.viewportExtentPx
        reducedMotion = pose.reducedMotion
        orientation = pose.orientation
        itemExtentPx = pose.itemExtentPx.coerceAtLeast(0)
        val velocity = pose.scrollVelocityPxPerSecond
        scrollVelocityPxPerSecond = if (velocity.isFinite()) velocity else 0f
        isRtl = pose.isRtl
        reverseLayout = pose.reverseLayout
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
     *
     * @param orientation main scroll axis
     * @param itemExtentPx item length along the scroll axis in pixels
     * @param scrollVelocityPxPerSecond signed scroll speed in pixels per second
     * @param isRtl whether the host uses right-to-left layout direction
     * @param reverseLayout whether the scrolling order is reversed
     * @return a pose retaining the original geometry and the supplied layout context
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
        result = HASH_MULTIPLIER * result + centerDistancePx.numericHash()
        result = HASH_MULTIPLIER * result + normalizedProgress.numericHash()
        result = HASH_MULTIPLIER * result + visibleFraction.numericHash()
        result = HASH_MULTIPLIER * result + viewportExtentPx
        result = HASH_MULTIPLIER * result + reducedMotion.hashCode()
        result = HASH_MULTIPLIER * result + orientation.hashCode()
        result = HASH_MULTIPLIER * result + itemExtentPx
        result = HASH_MULTIPLIER * result + scrollVelocityPxPerSecond.numericHash()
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
         *
         * @param layoutInfo current measured viewport and item slots
         * @param itemIndex zero-based index of the item in the current data set
         * @param reducedMotion whether to request a neutral transform
         * @param isRtl whether the host uses right-to-left layout direction
         * @return the pose with clipping reflected in its visible fraction, or `null` for an absent slot
         */
        public fun compute(
            layoutInfo: ParchmentLayoutInfo,
            itemIndex: Int,
            reducedMotion: Boolean = false,
            isRtl: Boolean = false,
        ): ParchmentMotionPose? {
            val item = layoutInfo.findVisibleItem(itemIndex) ?: return null
            val pose = MutableSpatialPose()
            populateSpatialPose(layoutInfo, item, 0f, pose, isRtl)
            pose.reducedMotion = reducedMotion
            return ParchmentMotionPose(pose)
        }

        /**
         * Computes a [ParchmentMotionPose] directly from pixel item and viewport bounds.
         *
         * @param itemIndex zero-based index of the item in the current data set
         * @param itemStartPx leading item coordinate in viewport pixels
         * @param itemExtentPx item length along the scroll axis in pixels
         * @param viewportExtentPx length of the viewport along the scroll axis in pixels
         * @param reducedMotion whether to request a neutral transform
         * @return the pose relative to the center of an unpadded viewport
         */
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
            val overlapEnd = min(itemStartPx.toLong() + itemExtentPx, safeViewport.toLong())
            val visiblePixels = (overlapEnd - overlapStart).coerceAtLeast(0L)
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
