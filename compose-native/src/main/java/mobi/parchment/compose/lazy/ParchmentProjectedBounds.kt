// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val BOUNDS_HASH_MULTIPLIER = 31
private const val HALF_EXTENT = 0.5f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val CAMERA_DISTANCE_SCALE_PX = 72f
private const val MIN_PERSPECTIVE_DENOM = 0.05f
private const val CORNER_COUNT = 4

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
         * Projects the 4 corners of an item's local box through [transform] around its center pivot
         * using Compose's perspective camera distance and returns the resulting axis-aligned
         * viewport bounding box.
         */
        public fun project(
            itemLeft: Float,
            itemTop: Float,
            itemWidth: Float,
            itemHeight: Float,
            transform: ParchmentTransformResult,
        ): ParchmentProjectedBounds {
            val halfW = itemWidth * HALF_EXTENT
            val halfH = itemHeight * HALF_EXTENT
            val cx = itemLeft + halfW
            val cy = itemTop + halfH
            val rx = transform.rotationX * DEG_TO_RAD
            val ry = transform.rotationY * DEG_TO_RAD
            val rz = transform.rotationZ * DEG_TO_RAD
            val cosX = cos(rx)
            val sinX = sin(rx)
            val cosY = cos(ry)
            val sinY = sin(ry)
            val cosZ = cos(rz)
            val sinZ = sin(rz)
            val cameraZ = max(transform.cameraDistance, 1f) * CAMERA_DISTANCE_SCALE_PX

            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            val cornersX = floatArrayOf(-halfW, halfW, halfW, -halfW)
            val cornersY = floatArrayOf(-halfH, -halfH, halfH, halfH)
            for (i in 0 until CORNER_COUNT) {
                val sx = cornersX[i] * transform.scaleX
                val sy = cornersY[i] * transform.scaleY
                // Rotate Z, then X, then Y, then apply perspective projection.
                val x1 = sx * cosZ - sy * sinZ
                val y1 = sx * sinZ + sy * cosZ
                val y2 = y1 * cosX
                val z2 = y1 * sinX
                val x3 = x1 * cosY + z2 * sinY
                val z3 = -x1 * sinY + z2 * cosY
                val denom = max(MIN_PERSPECTIVE_DENOM, 1f - (z3 / cameraZ))
                val px = cx + (x3 / denom) + transform.translationX
                val py = cy + (y2 / denom) + transform.translationY
                minX = min(minX, px)
                minY = min(minY, py)
                maxX = max(maxX, px)
                maxY = max(maxY, py)
            }
            return ParchmentProjectedBounds(minX, minY, maxX, maxY)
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
