// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.packFloats
import androidx.compose.ui.util.unpackFloat1
import androidx.compose.ui.util.unpackFloat2
import mobi.parchment.compose.lazy.internal.core.numericHash
import mobi.parchment.compose.lazy.internal.motion.resolveSafeLayerCameraDistance
import kotlin.math.PI
import kotlin.math.abs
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
 *
 * @param left minimum projected x coordinate in pixels
 * @param top minimum projected y coordinate in pixels
 * @param right maximum projected x coordinate in pixels
 * @param bottom maximum projected y coordinate in pixels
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

    /**
     * Returns `true` when these projected bounds intersect `[0, viewportWidth] x [0, viewportHeight]`.
     *
     * @param viewportWidth viewport width in pixels
     * @param viewportHeight viewport height in pixels
     * @return `true` if the projected box overlaps the viewport
     */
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
        var result = left.numericHash()
        result = BOUNDS_HASH_MULTIPLIER * result + top.numericHash()
        result = BOUNDS_HASH_MULTIPLIER * result + right.numericHash()
        result = BOUNDS_HASH_MULTIPLIER * result + bottom.numericHash()
        return result
    }

    override fun toString(): String = "ParchmentProjectedBounds(l=$left, t=$top, r=$right, b=$bottom)"

    public companion object {
        /**
         * Returns `true` when an un-projected item slot lies within the viewport expanded by
         * [candidateOverscanPx] on both ends and should be admitted for 3D transform evaluation.
         *
         * @param itemStartPx leading item coordinate in viewport pixels
         * @param itemExtentPx item length along the scroll axis in pixels
         * @param viewportExtentPx length of the viewport along the scroll axis in pixels
         * @param candidateOverscanPx extra candidate range on each side of the viewport in pixels
         * @return `true` if this slot qualifies for projection
         */
        public fun isAdmittedCandidate(
            itemStartPx: Int,
            itemExtentPx: Int,
            viewportExtentPx: Int,
            candidateOverscanPx: Int,
        ): Boolean {
            require(candidateOverscanPx >= 0) { "candidateOverscanPx must be nonnegative." }
            val end = itemStartPx.toLong() + itemExtentPx
            return end > -candidateOverscanPx && itemStartPx < viewportExtentPx.toLong() + candidateOverscanPx
        }

        /**
         * Projects the 4 corners of an item's local box through [transform] around its configured
         * [ParchmentTransformResult.transformOrigin] using Compose's perspective camera distance at
         * `density = 1f` and returns the resulting axis-aligned viewport bounding box.
         *
         * @param itemLeft left edge before the transform in viewport pixels
         * @param itemTop top edge before the transform in viewport pixels
         * @param itemWidth unscaled width in pixels
         * @param itemHeight unscaled height in pixels
         * @param transform evaluated layer geometry for this item
         * @return the smallest axis-aligned box containing all four projected corners
         */
        public fun project(
            itemLeft: Float,
            itemTop: Float,
            itemWidth: Float,
            itemHeight: Float,
            transform: ParchmentTransformResult,
        ): ParchmentProjectedBounds = project(Offset(itemLeft, itemTop), Size(itemWidth, itemHeight), transform, 1f)

        internal fun project(
            bounds: Rect,
            transform: ParchmentTransformResult,
            density: Float = 1f,
        ): ParchmentProjectedBounds = project(bounds.topLeft, bounds.size, transform, density)

        private fun project(
            origin: Offset,
            size: Size,
            transform: ParchmentTransformResult,
            density: Float,
        ): ParchmentProjectedBounds {
            val pivot = transform.transformOrigin
            val translated = pivotOffset(origin, size, pivot, transform.translationX, transform.translationY)
            val camera = resolveSafeLayerCameraDistance(transform.cameraDistance, density, size)
            return translated.projectCorners(
                Size(size.width * transform.scaleX, size.height * transform.scaleY),
                pivot,
                packFloats(transform.rotationX, transform.rotationY),
                packFloats(transform.rotationZ, camera),
                ::ParchmentProjectedBounds,
            )
        }

        internal fun isScopeVisibleAfterProjection(
            origin: Offset,
            size: Size,
            scope: ParchmentMotionTransformScope,
            signedDensity: Float,
            info: ParchmentLayoutInfo,
        ): Boolean {
            if (!scope.visible || !(scope.alpha > 0f)) return false
            val pivot = scope.transformOrigin
            val translated = pivotOffset(origin, size, pivot, scope.translationX, scope.translationY)
            val camera = resolveSafeLayerCameraDistance(scope.cameraDistance, abs(signedDensity), size)
            val scaled = Size(size.width * scope.scaleX.coerceAtLeast(0f), size.height * scope.scaleY.coerceAtLeast(0f))
            return translated.projectCorners(
                scaled,
                pivot,
                packFloats(scope.rotationX, scope.rotationY),
                packFloats(scope.rotationZ, camera),
            ) { left, top, right, bottom ->
                info.intersectsClip(signedDensity < 0f, left, top, right, bottom)
            }
        }

        private fun ParchmentLayoutInfo.intersectsClip(
            rtl: Boolean,
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
        ): Boolean {
            val viewport = viewportSize
            if (viewport.width <= 0 || viewport.height <= 0) return true
            val axis = axisConfig
            val main = if (axis.clipToPadding) axis.physicalMainPadding(rtl) else IntOffset.Zero
            val cross = axis.crossPadding
            val vertical = axis.orientation == Orientation.Vertical
            val x = if (vertical) (if (rtl) IntOffset(cross.y, cross.x) else cross) else main
            val y = if (vertical) main else cross
            val endX = viewport.width - x.y
            val endY = viewport.height - y.y
            val horizontal = endX > x.x && right > x.x && left < endX
            val verticalOverlap = endY > y.x && bottom > y.x && top < endY
            return horizontal && verticalOverlap
        }

        private fun pivotOffset(
            origin: Offset,
            size: Size,
            pivot: TransformOrigin,
            translationX: Float,
            translationY: Float,
        ): Offset =
            Offset(
                origin.x + size.width * pivot.pivotFractionX + translationX,
                origin.y + size.height * pivot.pivotFractionY + translationY,
            )

        private inline fun <T> Offset.projectCorners(
            scaled: Size,
            pivot: TransformOrigin,
            rotationXY: Long,
            rotationZCamera: Long,
            result: (Float, Float, Float, Float) -> T,
        ): T {
            val ox = x
            val oy = y
            val minLocalX = -scaled.width * pivot.pivotFractionX
            val maxLocalX = scaled.width * (1f - pivot.pivotFractionX)
            val minLocalY = -scaled.height * pivot.pivotFractionY
            val maxLocalY = scaled.height * (1f - pivot.pivotFractionY)
            val rotationX = unpackFloat1(rotationXY)
            val rotationY = unpackFloat2(rotationXY)
            val rotationZ = unpackFloat1(rotationZCamera)
            val hasX = rotationX != 0f
            val hasY = rotationY != 0f
            val hasZ = rotationZ != 0f
            if (!hasX && !hasY && !hasZ) {
                return result(
                    ox + minLocalX,
                    oy + minLocalY,
                    ox + maxLocalX,
                    oy + maxLocalY,
                )
            }
            val cosX = if (hasX) cos(rotationX * DEG_TO_RAD) else 1f
            val sinX = if (hasX) sin(rotationX * DEG_TO_RAD) else 0f
            val cosY = if (hasY) cos(rotationY * DEG_TO_RAD) else 1f
            val sinY = if (hasY) sin(rotationY * DEG_TO_RAD) else 0f
            val cosZ = if (hasZ) cos(rotationZ * DEG_TO_RAD) else 1f
            val sinZ = if (hasZ) sin(rotationZ * DEG_TO_RAD) else 0f

            // Apply Rx -> Ry -> Rz using HWUI depth signs (dz > 0 recedes into screen):
            // u = (cosY * cosZ, cosY * sinZ, +sinY),
            // v = (sinX * sinY * cosZ - cosX * sinZ, sinX * sinY * sinZ + cosX * cosZ, -sinX * cosY).
            val ux = cosY * cosZ
            val uy = cosY * sinZ
            val uz = sinY
            val vx = sinX * sinY * cosZ - cosX * sinZ
            val vy = sinX * sinY * sinZ + cosX * cosZ
            val vz = -sinX * cosY
            val effectiveCamera = unpackFloat2(rotationZCamera)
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

            return result(
                min(min(px0, px1), min(px2, px3)),
                min(min(py0, py1), min(py2, py3)),
                max(max(px0, px1), max(px2, px3)),
                max(max(py0, py1), max(py2, py3)),
            )
        }

        /**
         * Returns `true` if a card remains visible after 3D projection and opacity evaluation.
         *
         * @param projectedBounds axis-aligned box enclosing the transformed card
         * @param viewportWidth viewport width in pixels
         * @param viewportHeight viewport height in pixels
         * @param alpha effective opacity of the transformed card
         * @return `true` for a positive opacity and an overlapping box
         */
        public fun isVisibleAfterProjection(
            projectedBounds: ParchmentProjectedBounds,
            viewportWidth: Float,
            viewportHeight: Float,
            alpha: Float,
        ): Boolean = alpha > 0f && projectedBounds.intersectsViewport(viewportWidth, viewportHeight)
    }
}
