// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val BOUNDS_HASH_MULTIPLIER = 31
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val CAMERA_DISTANCE_SCALE_PX = 72f
private const val MIN_PERSPECTIVE_DENOM = 0.05f

/**
 * Axis-aligned projected screen bounds computed for a 3D-transformed card after applying scale,
 * X/Y/Z rotation with perspective foreshortening, and translation.
 */
@Immutable
public class ParchmentProjectedBounds(
    public val left: Float,
    public val top: Float,
    public val right: Float,
    public val bottom: Float,
) {
    /** Nonnegative horizontal span of these projected bounds in pixels. */
    public val width: Float
        get() = (right - left).coerceAtLeast(0f)

    /** Nonnegative vertical span of these projected bounds in pixels. */
    public val height: Float
        get() = (bottom - top).coerceAtLeast(0f)

    /** Returns `true` when these projected bounds intersect `[0, viewportWidth] x [0, viewportHeight]`. */
    public fun intersectsViewport(
        viewportWidth: Float,
        viewportHeight: Float,
    ): Boolean = right > 0f && left < viewportWidth && bottom > 0f && top < viewportHeight

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentProjectedBounds) return false
        return left == other.left && top == other.top && right == other.right && bottom == other.bottom
    }

    override fun hashCode(): Int {
        var result = left.hashCode()
        result = BOUNDS_HASH_MULTIPLIER * result + top.hashCode()
        result = BOUNDS_HASH_MULTIPLIER * result + right.hashCode()
        result = BOUNDS_HASH_MULTIPLIER * result + bottom.hashCode()
        return result
    }

    override fun toString(): String = "ParchmentProjectedBounds(l=$left, t=$top, r=$right, b=$bottom)"

    public companion object {
        /**
         * Returns `true` when an un-projected item slot lies within the viewport expanded by
         * [candidateOverscanPx] on both ends and should be admitted for 3D transform evaluation.
         */
        public fun isAdmittedCandidate(
            itemStartPx: Int,
            itemExtentPx: Int,
            viewportExtentPx: Int,
            candidateOverscanPx: Int,
        ): Boolean {
            require(candidateOverscanPx >= 0) { "candidateOverscanPx must be nonnegative." }
            val end = itemStartPx + itemExtentPx
            return end > -candidateOverscanPx && itemStartPx < viewportExtentPx + candidateOverscanPx
        }

        /**
         * Projects the 4 corners of an item's local box through [transform] around its configured
         * [ParchmentTransformResult.transformOrigin] using Compose's perspective camera distance at
         * `density = 1f` and returns the resulting axis-aligned viewport bounding box.
         */
        public fun project(
            itemLeft: Float,
            itemTop: Float,
            itemWidth: Float,
            itemHeight: Float,
            transform: ParchmentTransformResult,
        ): ParchmentProjectedBounds =
            project(
                bounds = Rect(itemLeft, itemTop, itemLeft + itemWidth, itemTop + itemHeight),
                transform = transform,
                density = 1f,
            )

        internal fun project(
            bounds: Rect,
            transform: ParchmentTransformResult,
            density: Float = 1f,
        ): ParchmentProjectedBounds {
            val itemWidth = bounds.width
            val itemHeight = bounds.height
            val pivotX = transform.transformOrigin.pivotFractionX
            val pivotY = transform.transformOrigin.pivotFractionY
            val ox = bounds.left + itemWidth * pivotX + transform.translationX
            val oy = bounds.top + itemHeight * pivotY + transform.translationY
            val minLocalX = -itemWidth * pivotX * transform.scaleX
            val maxLocalX = itemWidth * (1f - pivotX) * transform.scaleX
            val minLocalY = -itemHeight * pivotY * transform.scaleY
            val maxLocalY = itemHeight * (1f - pivotY) * transform.scaleY
            val hasX = transform.rotationX != 0f
            val hasY = transform.rotationY != 0f
            val hasZ = transform.rotationZ != 0f
            if (!hasX && !hasY && !hasZ) {
                return ParchmentProjectedBounds(
                    left = ox + minLocalX,
                    top = oy + minLocalY,
                    right = ox + maxLocalX,
                    bottom = oy + maxLocalY,
                )
            }
            val cosX = if (hasX) cos(transform.rotationX * DEG_TO_RAD) else 1f
            val sinX = if (hasX) sin(transform.rotationX * DEG_TO_RAD) else 0f
            val cosY = if (hasY) cos(transform.rotationY * DEG_TO_RAD) else 1f
            val sinY = if (hasY) sin(transform.rotationY * DEG_TO_RAD) else 0f
            val cosZ = if (hasZ) cos(transform.rotationZ * DEG_TO_RAD) else 1f
            val sinZ = if (hasZ) sin(transform.rotationZ * DEG_TO_RAD) else 0f

            // Apply Rx -> Ry -> Rz using HWUI depth signs (dz > 0 recedes into screen):
            // u = (cosY * cosZ, cosY * sinZ, +sinY),
            // v = (sinX * sinY * cosZ - cosX * sinZ, sinX * sinY * sinZ + cosX * cosZ, -sinX * cosY).
            val ux = cosY * cosZ
            val uy = cosY * sinZ
            val uz = sinY
            val vx = sinX * sinY * cosZ - cosX * sinZ
            val vy = sinX * sinY * sinZ + cosX * cosZ
            val vz = -sinX * cosY
            val effectiveCamera =
                resolveSafeLayerCameraDistance(transform.cameraDistance, density, itemWidth, itemHeight)
            val invCameraZ = 1f / (effectiveCamera * CAMERA_DISTANCE_SCALE_PX)

            val d0 = max(MIN_PERSPECTIVE_DENOM, 1f + (minLocalX * uz + minLocalY * vz) * invCameraZ)
            val px0 = ox + (minLocalX * ux + minLocalY * vx) / d0
            val py0 = oy + (minLocalX * uy + minLocalY * vy) / d0
            val d1 = max(MIN_PERSPECTIVE_DENOM, 1f + (maxLocalX * uz + minLocalY * vz) * invCameraZ)
            val px1 = ox + (maxLocalX * ux + minLocalY * vx) / d1
            val py1 = oy + (maxLocalX * uy + minLocalY * vy) / d1
            val d2 = max(MIN_PERSPECTIVE_DENOM, 1f + (maxLocalX * uz + maxLocalY * vz) * invCameraZ)
            val px2 = ox + (maxLocalX * ux + maxLocalY * vx) / d2
            val py2 = oy + (maxLocalX * uy + maxLocalY * vy) / d2
            val d3 = max(MIN_PERSPECTIVE_DENOM, 1f + (minLocalX * uz + maxLocalY * vz) * invCameraZ)
            val px3 = ox + (minLocalX * ux + maxLocalY * vx) / d3
            val py3 = oy + (minLocalX * uy + maxLocalY * vy) / d3

            return ParchmentProjectedBounds(
                left = min(min(px0, px1), min(px2, px3)),
                top = min(min(py0, py1), min(py2, py3)),
                right = max(max(px0, px1), max(px2, px3)),
                bottom = max(max(py0, py1), max(py2, py3)),
            )
        }

        /**
         * Returns `true` if a card remains visible after 3D projection and opacity evaluation.
         */
        public fun isVisibleAfterProjection(
            projectedBounds: ParchmentProjectedBounds,
            viewportWidth: Float,
            viewportHeight: Float,
            alpha: Float,
        ): Boolean = alpha > 0f && projectedBounds.intersectsViewport(viewportWidth, viewportHeight)
    }
}
