// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.TransformOrigin
import mobi.parchment.compose.lazy.DirectSpatialMotionPolicy
import mobi.parchment.compose.lazy.MutableSpatialPose
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.clampUnitProgress
import mobi.parchment.compose.lazy.internal.core.numericHash
import mobi.parchment.compose.lazy.isLogicalReversed
import mobi.parchment.compose.lazy.sanitizeFinite
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

private const val PRESET_HASH_MULTIPLIER = 31
private const val HALF = 0.5f
private const val RIGHT_ANGLE_DEG = 90f
private const val HALF_CIRCLE_DEG = 180f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val RAD_TO_DEG = (180.0 / PI).toFloat()
private const val HALF_PI_RAD = (PI * 0.5).toFloat()
private const val MIN_STACK_SCALE = 0.25f
private const val COVER_FLOW_3D_SPECULAR_MAX = 0.14f
private const val COVER_FLOW_MAX_PULL_SLOPE_RATIO = 0.72f
private const val CYLINDER_AUTO_RADIUS_VIEWPORT_FRACTION = 0.65f
private const val CYLINDER_AUTO_RADIUS_ITEM_FACTOR = 1.15f
private const val WHEEL_MAX_DIM_ALPHA = 0.30f
private const val BOOK_HALF_FLIP_SPAN = 0.5f
private const val BOOK_FRONT_Z_BASE = 2f
private const val ACCORDION_MAX_FOLD_DEG = 60f
private const val ACCORDION_SPECULAR_MAX = 0.10f
private const val HELIX_PULL_FRACTION = 0.12f
private const val HELIX_SECONDARY_TWIST_RATIO = 0.5f
private const val HELIX_ROLL_RATIO = 0.25f
private const val HELIX_MIN_ALPHA = 0.55f
private const val HELIX_MAX_DIM_ALPHA = 0.25f
private const val HELIX_SPECULAR_MAX = 0.12f
private const val DECK_PEEL_ROTATION_MULTIPLIER = 3f
private const val DECK_MAX_DIM_ALPHA = 0.28f
private val ORIGIN_LEFT_CENTER = TransformOrigin(0f, HALF)
private val ORIGIN_RIGHT_CENTER = TransformOrigin(1f, HALF)
private val ORIGIN_TOP_CENTER = TransformOrigin(HALF, 0f)
private val ORIGIN_BOTTOM_CENTER = TransformOrigin(HALF, 1f)

private fun resolveItemOrViewportExtent(
    itemExtentPx: Int,
    viewportExtentPx: Int,
): Float = (if (itemExtentPx > 0) itemExtentPx else viewportExtentPx).toFloat().coerceAtLeast(1f)

private fun resolveFoldExtent(
    itemExtentPx: Int,
    viewportExtentPx: Int,
): Float =
    when {
        itemExtentPx > 0 -> itemExtentPx.toFloat()
        viewportExtentPx > 0 -> viewportExtentPx.toFloat() * HALF
        else -> 0f
    }

@Immutable
internal class CoverFlow3DPolicy(
    private val maxRotationDeg: Float,
    private val minScale: Float,
    private val overlapCompressionFraction: Float,
    private val maxDimAlpha: Float,
    private val cameraDistance: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyCoverFlow(
            centerDistancePx = pose.centerDistancePx,
            normalizedProgress = pose.normalizedProgress,
            viewportExtentPx = pose.viewportExtentPx,
            itemExtentPx = pose.itemExtentPx,
            horizontal = pose.orientation == Orientation.Horizontal,
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyCoverFlow(
            centerDistancePx = pose.centerDistancePx,
            normalizedProgress = pose.normalizedProgress,
            viewportExtentPx = pose.viewportExtentPx,
            itemExtentPx = pose.itemExtentPx,
            horizontal = pose.orientation == Orientation.Horizontal,
        )
    }

    private fun ParchmentMotionTransformScope.applyCoverFlow(
        centerDistancePx: Float,
        normalizedProgress: Float,
        viewportExtentPx: Int,
        itemExtentPx: Int,
        horizontal: Boolean,
    ) {
        val safeCenterDist = sanitizeFinite(centerDistancePx)
        val extent =
            when {
                itemExtentPx > 0 -> itemExtentPx.toFloat()
                viewportExtentPx > 0 -> viewportExtentPx.toFloat() * HALF
                else -> 0f
            }
        val halfViewport: Float
        val p: Float
        if (viewportExtentPx > 0) {
            halfViewport = maxOf(viewportExtentPx.toFloat() * HALF, 1f)
            val clampedDist = safeCenterDist.coerceIn(-halfViewport, halfViewport)
            p = clampedDist / halfViewport
        } else {
            halfViewport = if (extent > 0f) extent else 1f
            p = clampUnitProgress(normalizedProgress)
        }
        val absP = abs(p)
        val angleDeg = -p * maxRotationDeg
        val thetaRad = abs(angleDeg) * DEG_TO_RAD
        val cosTheta = cos(thetaRad)
        val scale = 1f - (1f - minScale) * absP
        val pull = computeMonotonicPull(p, scale, cosTheta, extent, halfViewport)
        scaleX = scale
        scaleY = scale
        alpha = 1f
        zIndex = 1f - absP
        cameraDistance = clampedCamera
        dimAlpha = maxDimAlpha * absP
        val focusFactor = 1f - absP
        specularIntensity = COVER_FLOW_3D_SPECULAR_MAX * focusFactor * focusFactor
        visible = true
        if (horizontal) {
            rotationY = angleDeg
            rotationX = 0f
            translationX = pull
            translationY = 0f
        } else {
            rotationX = -angleDeg
            rotationY = 0f
            translationX = 0f
            translationY = pull
        }
    }

    private fun computeMonotonicPull(
        progress: Float,
        scale: Float,
        cosTheta: Float,
        extent: Float,
        halfViewport: Float,
    ): Float {
        val absProgress = abs(progress)
        val halfExtent = extent * HALF
        val rawPullMag = ((1f - scale * cosTheta) + overlapCompressionFraction * absProgress) * halfExtent
        val maxThetaRad = maxRotationDeg * DEG_TO_RAD
        val sinMax = if (maxThetaRad >= HALF_PI_RAD) 1f else sin(maxThetaRad)
        val maxSlopePerUnitP = ((1f - minScale) + maxThetaRad * sinMax + overlapCompressionFraction) * halfExtent
        val maxAllowedSlope = COVER_FLOW_MAX_PULL_SLOPE_RATIO * halfViewport
        val pullScale =
            if (maxSlopePerUnitP > maxAllowedSlope && maxSlopePerUnitP > 0f) {
                maxAllowedSlope / maxSlopePerUnitP
            } else {
                1f
            }
        return -sign(progress) * rawPullMag * pullScale
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is CoverFlow3DPolicy &&
            maxRotationDeg == other.maxRotationDeg &&
            minScale == other.minScale &&
            overlapCompressionFraction == other.overlapCompressionFraction &&
            maxDimAlpha == other.maxDimAlpha &&
            cameraDistance == other.cameraDistance
    }

    override fun hashCode(): Int {
        var result = maxRotationDeg.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + minScale.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + overlapCompressionFraction.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + maxDimAlpha.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

@Immutable
internal class CylindricalWheelPolicy(
    private val radiusPx: Float,
    private val maxArcDegrees: Float,
    private val minScale: Float,
    private val backFaceFade: Boolean,
    private val cameraDistance: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyWheel(
            centerDistancePx = pose.centerDistancePx,
            viewportExtentPx = pose.viewportExtentPx,
            itemExtentPx = pose.itemExtentPx,
            horizontal = pose.orientation == Orientation.Horizontal,
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyWheel(
            centerDistancePx = pose.centerDistancePx,
            viewportExtentPx = pose.viewportExtentPx,
            itemExtentPx = pose.itemExtentPx,
            horizontal = pose.orientation == Orientation.Horizontal,
        )
    }

    private fun ParchmentMotionTransformScope.applyWheel(
        centerDistancePx: Float,
        viewportExtentPx: Int,
        itemExtentPx: Int,
        horizontal: Boolean,
    ) {
        val safeDist = sanitizeFinite(centerDistancePx)
        val effectiveRadius = resolveWheelRadius(viewportExtentPx, itemExtentPx)
        val thetaRad = safeDist / effectiveRadius
        val maxVisibleRad = minOf(HALF_PI_RAD, maxArcDegrees * DEG_TO_RAD)
        cameraDistance = clampedCamera
        if (abs(thetaRad) >= maxVisibleRad) {
            visible = false
            alpha = 0f
            zIndex = -1f
            return
        }
        val cosTheta = cos(thetaRad).coerceAtLeast(0f)
        val displacement = effectiveRadius * sin(thetaRad) - safeDist
        val thetaDeg = thetaRad * RAD_TO_DEG
        val scale = minScale + (1f - minScale) * cosTheta
        scaleX = scale
        scaleY = scale
        alpha = if (backFaceFade) cosTheta.coerceIn(0f, 1f) else 1f
        zIndex = cosTheta
        dimAlpha = WHEEL_MAX_DIM_ALPHA * (1f - cosTheta)
        visible = true
        if (horizontal) {
            translationX = displacement
            translationY = 0f
            rotationY = thetaDeg
            rotationX = 0f
        } else {
            translationX = 0f
            translationY = displacement
            rotationX = -thetaDeg
            rotationY = 0f
        }
    }

    private fun resolveWheelRadius(
        viewportExtentPx: Int,
        itemExtentPx: Int,
    ): Float =
        if (radiusPx > 0f && radiusPx.isFinite()) {
            radiusPx
        } else {
            maxOf(
                viewportExtentPx.toFloat() * CYLINDER_AUTO_RADIUS_VIEWPORT_FRACTION,
                itemExtentPx.toFloat() * CYLINDER_AUTO_RADIUS_ITEM_FACTOR,
                1f,
            )
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is CylindricalWheelPolicy &&
            radiusPx == other.radiusPx &&
            maxArcDegrees == other.maxArcDegrees &&
            minScale == other.minScale &&
            backFaceFade == other.backFaceFade &&
            cameraDistance == other.cameraDistance
    }

    override fun hashCode(): Int {
        var result = radiusPx.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + maxArcDegrees.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + minScale.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + backFaceFade.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

@Immutable
internal class CardCubePolicy(
    private val cameraDistance: Float,
    private val maxDimAlpha: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyCube(
            centerDistancePx = pose.centerDistancePx,
            viewportExtentPx = pose.viewportExtentPx,
            itemExtentPx = pose.itemExtentPx,
            horizontal = pose.orientation == Orientation.Horizontal,
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyCube(
            centerDistancePx = pose.centerDistancePx,
            viewportExtentPx = pose.viewportExtentPx,
            itemExtentPx = pose.itemExtentPx,
            horizontal = pose.orientation == Orientation.Horizontal,
        )
    }

    private fun ParchmentMotionTransformScope.applyCube(
        centerDistancePx: Float,
        viewportExtentPx: Int,
        itemExtentPx: Int,
        horizontal: Boolean,
    ) {
        val denom = maxOf(itemExtentPx, viewportExtentPx).toFloat().coerceAtLeast(1f)
        val safeDist = sanitizeFinite(centerDistancePx)
        val t = safeDist / denom
        val absT = abs(t)
        cameraDistance = clampedCamera
        if (absT >= 1f) {
            visible = false
            alpha = 0f
            zIndex = -1f
            dimAlpha = maxDimAlpha
            return
        }
        dimAlpha = maxDimAlpha * absT
        zIndex = 1f - absT
        visible = true
        alpha = 1f
        if (horizontal) {
            transformOrigin =
                when {
                    t < 0f -> ORIGIN_RIGHT_CENTER
                    t > 0f -> ORIGIN_LEFT_CENTER
                    else -> TransformOrigin.Center
                }
            rotationY = t * RIGHT_ANGLE_DEG
            rotationX = 0f
        } else {
            transformOrigin =
                when {
                    t < 0f -> ORIGIN_BOTTOM_CENTER
                    t > 0f -> ORIGIN_TOP_CENTER
                    else -> TransformOrigin.Center
                }
            rotationX = -t * RIGHT_ANGLE_DEG
            rotationY = 0f
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is CardCubePolicy && cameraDistance == other.cameraDistance && maxDimAlpha == other.maxDimAlpha)

    override fun hashCode(): Int = PRESET_HASH_MULTIPLIER * cameraDistance.hashCode() + maxDimAlpha.numericHash()
}

@Immutable
internal class BookFlipPolicy(
    private val cameraDistance: Float,
    private val maxDimAlpha: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        val horizontal = pose.orientation == Orientation.Horizontal
        val denom = resolveItemOrViewportExtent(pose.itemExtentPx, pose.viewportExtentPx)
        applyFlip(
            centerDistancePx = pose.centerDistancePx,
            denomPx = denom,
            horizontal = horizontal,
            logicalReversed = isLogicalReversed(horizontal, pose.isRtl, pose.reverseLayout),
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        val horizontal = pose.orientation == Orientation.Horizontal
        val denom = resolveItemOrViewportExtent(pose.itemExtentPx, pose.viewportExtentPx)
        applyFlip(
            centerDistancePx = pose.centerDistancePx,
            denomPx = denom,
            horizontal = horizontal,
            logicalReversed = isLogicalReversed(horizontal, pose.isRtl, pose.reverseLayout),
        )
    }

    private fun ParchmentMotionTransformScope.applyFlip(
        centerDistancePx: Float,
        denomPx: Float,
        horizontal: Boolean,
        logicalReversed: Boolean,
    ) {
        val safeDist = sanitizeFinite(centerDistancePx)
        val logicalT = if (logicalReversed) (-safeDist / denomPx) else (safeDist / denomPx)
        cameraDistance = clampedCamera
        transformOrigin = resolveBookSpine(horizontal, logicalReversed)
        if (horizontal) {
            translationX = -safeDist
            translationY = 0f
        } else {
            translationX = 0f
            translationY = -safeDist
        }
        if (logicalT <= 0f) {
            applyOutgoingFlip(logicalT, horizontal, logicalReversed)
        } else {
            applyUnderlyingLeaf(logicalT)
        }
    }

    private fun resolveBookSpine(
        horizontal: Boolean,
        logicalReversed: Boolean,
    ): TransformOrigin =
        if (horizontal) {
            if (logicalReversed) ORIGIN_RIGHT_CENTER else ORIGIN_LEFT_CENTER
        } else {
            if (logicalReversed) ORIGIN_BOTTOM_CENTER else ORIGIN_TOP_CENTER
        }

    private fun ParchmentMotionTransformScope.applyOutgoingFlip(
        logicalT: Float,
        horizontal: Boolean,
        logicalReversed: Boolean,
    ) {
        val flip = (-logicalT).coerceIn(0f, 1f)
        val angleSign = if (logicalReversed) 1f else -1f
        if (horizontal) {
            rotationY = angleSign * flip * HALF_CIRCLE_DEG
            rotationX = 0f
        } else {
            rotationX = -angleSign * flip * HALF_CIRCLE_DEG
            rotationY = 0f
        }
        if (flip >= BOOK_HALF_FLIP_SPAN) {
            visible = false
            alpha = 0f
            zIndex = -1f
            return
        }
        visible = true
        alpha = 1f
        zIndex = BOOK_FRONT_Z_BASE - flip
        dimAlpha = maxDimAlpha * (flip / BOOK_HALF_FLIP_SPAN).coerceIn(0f, 1f)
    }

    private fun ParchmentMotionTransformScope.applyUnderlyingLeaf(logicalT: Float) {
        val clampedU = logicalT.coerceIn(0f, 1f)
        visible = logicalT < 1f
        alpha = if (visible) 1f else 0f
        zIndex = if (visible) 1f - clampedU else -1f
        dimAlpha = maxDimAlpha * clampedU
        rotationX = 0f
        rotationY = 0f
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is BookFlipPolicy && cameraDistance == other.cameraDistance && maxDimAlpha == other.maxDimAlpha)

    override fun hashCode(): Int = PRESET_HASH_MULTIPLIER * cameraDistance.hashCode() + maxDimAlpha.numericHash()
}

@Immutable
internal class AccordionFoldPolicy(
    private val cameraDistance: Float,
    private val maxDimAlpha: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        val extent = resolveFoldExtent(pose.itemExtentPx, pose.viewportExtentPx)
        applyFold(
            itemIndex = pose.itemIndex,
            centerDistancePx = pose.centerDistancePx,
            normalizedProgress = pose.normalizedProgress,
            extent = extent,
            horizontal = pose.orientation == Orientation.Horizontal,
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        val extent = resolveFoldExtent(pose.itemExtentPx, pose.viewportExtentPx)
        applyFold(
            itemIndex = pose.itemIndex,
            centerDistancePx = pose.centerDistancePx,
            normalizedProgress = pose.normalizedProgress,
            extent = extent,
            horizontal = pose.orientation == Orientation.Horizontal,
        )
    }

    private fun ParchmentMotionTransformScope.applyFold(
        itemIndex: Int,
        centerDistancePx: Float,
        normalizedProgress: Float,
        extent: Float,
        horizontal: Boolean,
    ) {
        val safeDist = sanitizeFinite(centerDistancePx)
        val absP = abs(clampUnitProgress(normalizedProgress))
        val evenItem = (itemIndex and 1) == 0
        val sign = if (evenItem) 1f else -1f
        val foldDeg = absP * ACCORDION_MAX_FOLD_DEG
        val foldRad = foldDeg * DEG_TO_RAD
        val foreshorten = (1f - cos(foldRad)) * extent
        val pull =
            when {
                evenItem && safeDist < 0f -> foreshorten
                !evenItem && safeDist > 0f -> -foreshorten
                else -> 0f
            }
        val sinFold = sin(foldRad)
        cameraDistance = clampedCamera
        zIndex = 1f - absP
        dimAlpha = maxDimAlpha * sinFold
        specularIntensity = if (evenItem) 0f else ACCORDION_SPECULAR_MAX * sinFold
        visible = true
        alpha = 1f
        if (horizontal) {
            transformOrigin = if (evenItem) ORIGIN_LEFT_CENTER else ORIGIN_RIGHT_CENTER
            rotationY = sign * foldDeg
            rotationX = 0f
            translationX = pull
            translationY = 0f
        } else {
            transformOrigin = if (evenItem) ORIGIN_TOP_CENTER else ORIGIN_BOTTOM_CENTER
            rotationX = -sign * foldDeg
            rotationY = 0f
            translationX = 0f
            translationY = pull
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is AccordionFoldPolicy &&
                    cameraDistance == other.cameraDistance &&
                    maxDimAlpha == other.maxDimAlpha
            )

    override fun hashCode(): Int = PRESET_HASH_MULTIPLIER * cameraDistance.hashCode() + maxDimAlpha.numericHash()
}

@Immutable
internal class HelixDepthWheelPolicy(
    private val twistDegrees: Float,
    private val depthScale: Float,
    private val radialOffsetPx: Float,
    private val cameraDistance: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyHelix(pose.centerDistancePx, pose.normalizedProgress, pose.orientation == Orientation.Horizontal)
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyHelix(pose.centerDistancePx, pose.normalizedProgress, pose.orientation == Orientation.Horizontal)
    }

    private fun ParchmentMotionTransformScope.applyHelix(
        centerDistancePx: Float,
        normalizedProgress: Float,
        horizontal: Boolean,
    ) {
        val safeDist = sanitizeFinite(centerDistancePx)
        val p = clampUnitProgress(normalizedProgress)
        val helixRad = p * HALF_PI_RAD
        val depthCos = cos(helixRad).coerceAtLeast(0f)
        val scale = depthScale + (1f - depthScale) * depthCos
        val crossArc = radialOffsetPx * sin(helixRad)
        val mainPull = -safeDist * HELIX_PULL_FRACTION * (1f - depthCos)
        scaleX = scale
        scaleY = scale
        alpha = (HELIX_MIN_ALPHA + (1f - HELIX_MIN_ALPHA) * depthCos).coerceIn(0f, 1f)
        dimAlpha = HELIX_MAX_DIM_ALPHA * (1f - depthCos)
        specularIntensity = HELIX_SPECULAR_MAX * depthCos * depthCos
        zIndex = depthCos
        cameraDistance = clampedCamera
        rotationZ = p * twistDegrees * HELIX_ROLL_RATIO
        visible = true
        if (horizontal) {
            translationX = mainPull
            translationY = crossArc
            rotationY = -p * twistDegrees
            rotationX = p * twistDegrees * HELIX_SECONDARY_TWIST_RATIO
        } else {
            translationX = crossArc
            translationY = mainPull
            rotationX = p * twistDegrees
            rotationY = -p * twistDegrees * HELIX_SECONDARY_TWIST_RATIO
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is HelixDepthWheelPolicy &&
            twistDegrees == other.twistDegrees &&
            depthScale == other.depthScale &&
            radialOffsetPx == other.radialOffsetPx &&
            cameraDistance == other.cameraDistance
    }

    override fun hashCode(): Int {
        var result = twistDegrees.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + depthScale.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + radialOffsetPx.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

@Immutable
internal class CardDeckStackPolicy(
    private val visibleDepth: Int,
    private val scaleStep: Float,
    private val offsetStepPx: Float,
    private val fanRotationDeg: Float,
) : DirectSpatialMotionPolicy {
    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        val horizontal = pose.orientation == Orientation.Horizontal
        val stepExtent = resolveItemOrViewportExtent(pose.itemExtentPx, pose.viewportExtentPx)
        applyDeck(
            itemIndex = pose.itemIndex,
            centerDistancePx = pose.centerDistancePx,
            stepExtent = stepExtent,
            horizontal = horizontal,
            logicalReversed = isLogicalReversed(horizontal, pose.isRtl, pose.reverseLayout),
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        val horizontal = pose.orientation == Orientation.Horizontal
        val stepExtent = resolveItemOrViewportExtent(pose.itemExtentPx, pose.viewportExtentPx)
        applyDeck(
            itemIndex = pose.itemIndex,
            centerDistancePx = pose.centerDistancePx,
            stepExtent = stepExtent,
            horizontal = horizontal,
            logicalReversed = isLogicalReversed(horizontal, pose.isRtl, pose.reverseLayout),
        )
    }

    private fun ParchmentMotionTransformScope.applyDeck(
        itemIndex: Int,
        centerDistancePx: Float,
        stepExtent: Float,
        horizontal: Boolean,
        logicalReversed: Boolean,
    ) {
        val depthLimit = visibleDepth.toFloat()
        val safeDist = sanitizeFinite(centerDistancePx)
        val logicalDist = if (logicalReversed) -safeDist else safeDist
        val signedDepth = logicalDist / stepExtent
        val stackDirection = if (logicalReversed) -1f else 1f
        if (signedDepth < 0f) {
            val peel = (-signedDepth).coerceIn(0f, 1f)
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
            rotationZ = -stackDirection * peel * fanRotationDeg * DECK_PEEL_ROTATION_MULTIPLIER
            alpha = (1f - peel).coerceIn(0f, 1f)
            dimAlpha = 0f
            val isVisible = peel < 1f && alpha > 0f
            visible = isVisible
            zIndex = if (isVisible) depthLimit + 1f + peel else -1f
            return
        }
        val clampedDepth = signedDepth.coerceIn(0f, depthLimit)
        val scale = (1f - clampedDepth * scaleStep).coerceAtLeast(MIN_STACK_SCALE)
        val peekDisplacement = clampedDepth * offsetStepPx + HALF * stepExtent * (1f - scale)
        val anchorShift = -safeDist + stackDirection * peekDisplacement
        if (horizontal) {
            translationX = anchorShift
            translationY = 0f
        } else {
            translationX = 0f
            translationY = anchorShift
        }
        scaleX = scale
        scaleY = scale
        val fanSign = if ((itemIndex and 1) == 0) stackDirection else -stackDirection
        rotationZ = fanSign * clampedDepth * fanRotationDeg
        visible = signedDepth < depthLimit
        zIndex = if (visible) depthLimit - clampedDepth else -1f
        dimAlpha = (clampedDepth / depthLimit) * DECK_MAX_DIM_ALPHA
        alpha = if (visible) (depthLimit - signedDepth).coerceIn(0f, 1f) else 0f
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is CardDeckStackPolicy &&
            visibleDepth == other.visibleDepth &&
            scaleStep == other.scaleStep &&
            offsetStepPx == other.offsetStepPx &&
            fanRotationDeg == other.fanRotationDeg
    }

    override fun hashCode(): Int {
        var result = visibleDepth
        result = PRESET_HASH_MULTIPLIER * result + scaleStep.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + offsetStepPx.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + fanRotationDeg.numericHash()
        return result
    }
}
