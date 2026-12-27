// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.util.packFloats
import kotlin.math.abs
import kotlin.math.sqrt

private const val PRESET_HASH_MULTIPLIER = 31
private const val DEFAULT_ARC_MAX_ROTATION_DEG = 18f
private const val DEFAULT_COVER_FLOW_ROTATION_DEG = 35f
private const val DEFAULT_COVER_FLOW_MIN_SCALE = 0.82f
private const val DEFAULT_COVER_FLOW_MIN_ALPHA = 0.55f
private const val DEFAULT_COVER_FLOW_CAMERA_DISTANCE = 12f
private const val DEFAULT_STACK_VISIBLE_DEPTH = 4
private const val DEFAULT_STACK_SCALE_STEP = 0.06f
private const val MAX_STACK_SCALE_STEP = 0.5f
private const val MIN_STACK_SCALE = 0.25f
private const val DEFAULT_STACK_OFFSET_STEP_PX = 24f

internal interface DirectLayerTransformPolicy : ParchmentCardTransformPolicy {
    fun applyDirect(
        scope: GraphicsLayerScope,
        centerDistancePx: Float,
        normalizedProgress: Float,
    )
}

/**
 * Stock bounded 2D/3D [ParchmentCardTransformPolicy] presets with automatic reduced-motion
 * identity fallbacks.
 */
@Immutable
public object ParchmentMotionPresets {
    /**
     * Curves items along a circular arc of [arcRadiusPx], tilting up to [maxRotationDeg]. Falls
     * back cleanly to a straight [ParchmentTransformResult.Identity] layout when [arcRadiusPx] is
     * non-positive/non-finite or reduced motion is active.
     */
    public fun arcPath(
        arcRadiusPx: Float,
        maxRotationDeg: Float = DEFAULT_ARC_MAX_ROTATION_DEG,
    ): ParchmentCardTransformPolicy = ArcPathPolicy(arcRadiusPx, maxRotationDeg)

    /**
     * Cover-flow 3D preset centering the active print at scale `1f` and highest `zIndex` while
     * tilting leading and trailing neighbors symmetrically in opposite Y-rotation directions.
     */
    public fun coverFlow(
        maxRotationYDeg: Float = DEFAULT_COVER_FLOW_ROTATION_DEG,
        minScale: Float = DEFAULT_COVER_FLOW_MIN_SCALE,
        minAlpha: Float = DEFAULT_COVER_FLOW_MIN_ALPHA,
        cameraDistance: Float = DEFAULT_COVER_FLOW_CAMERA_DISTANCE,
    ): ParchmentCardTransformPolicy {
        require(maxRotationYDeg >= 0f && maxRotationYDeg.isFinite()) { "maxRotationYDeg must be nonnegative." }
        require(minScale in 0f..1f) { "minScale must be in 0..1." }
        require(minAlpha in 0f..1f) { "minAlpha must be in 0..1." }
        require(cameraDistance > 0f && cameraDistance.isFinite()) { "cameraDistance must be positive." }
        return CoverFlowPolicy(maxRotationYDeg, minScale, minAlpha, cameraDistance)
    }

    /**
     * Stacked-deck preset exposing at most [visibleDepth] trailing cards behind the front card with
     * progressive scale and Y-offset steps, collapsing to a flat [ParchmentTransformResult.Identity]
     * under reduced motion.
     */
    public fun stackedCards(
        visibleDepth: Int = DEFAULT_STACK_VISIBLE_DEPTH,
        scaleStep: Float = DEFAULT_STACK_SCALE_STEP,
        offsetStepPx: Float = DEFAULT_STACK_OFFSET_STEP_PX,
    ): ParchmentCardTransformPolicy {
        require(visibleDepth >= 1) { "visibleDepth must be at least 1." }
        require(scaleStep in 0f..MAX_STACK_SCALE_STEP) { "scaleStep must be in 0..0.5." }
        require(offsetStepPx >= 0f && offsetStepPx.isFinite()) { "offsetStepPx must be nonnegative." }
        return StackedCardsPolicy(visibleDepth, scaleStep, offsetStepPx)
    }
}

@Immutable
private class ArcPathPolicy(
    private val arcRadiusPx: Float,
    private val maxRotationDeg: Float,
) : DirectLayerTransformPolicy {
    private val valid: Boolean = arcRadiusPx.isFinite() && arcRadiusPx > 0f && maxRotationDeg.isFinite()

    override fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult {
        if (pose.reducedMotion || !valid) return ParchmentTransformResult.Identity
        val clampedX = pose.centerDistancePx.coerceIn(-arcRadiusPx, arcRadiusPx)
        val deflection = arcRadiusPx - sqrt(arcRadiusPx * arcRadiusPx - clampedX * clampedX)
        val rotation = (pose.normalizedProgress * maxRotationDeg).coerceIn(-maxRotationDeg, maxRotationDeg)
        return ParchmentTransformResult.ofPacked(
            translationPacked = packFloats(0f, deflection),
            rotationZCameraPacked = packFloats(rotation, ParchmentTransformResult.Identity.cameraDistance),
        )
    }

    override fun applyDirect(
        scope: GraphicsLayerScope,
        centerDistancePx: Float,
        normalizedProgress: Float,
    ) {
        if (!valid) return
        val clampedX = centerDistancePx.coerceIn(-arcRadiusPx, arcRadiusPx)
        scope.translationY = arcRadiusPx - sqrt(arcRadiusPx * arcRadiusPx - clampedX * clampedX)
        scope.rotationZ = (normalizedProgress * maxRotationDeg).coerceIn(-maxRotationDeg, maxRotationDeg)
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is ArcPathPolicy && arcRadiusPx == other.arcRadiusPx && maxRotationDeg == other.maxRotationDeg)

    override fun hashCode(): Int = PRESET_HASH_MULTIPLIER * arcRadiusPx.hashCode() + maxRotationDeg.hashCode()
}

@Immutable
private class CoverFlowPolicy(
    private val maxRotationYDeg: Float,
    private val minScale: Float,
    private val minAlpha: Float,
    private val cameraDistance: Float,
) : DirectLayerTransformPolicy {
    private val clampedCameraDistance: Float = cameraDistance.coerceAtLeast(1f)

    override fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult {
        if (pose.reducedMotion) return ParchmentTransformResult.Identity
        val fraction = abs(pose.normalizedProgress).coerceIn(0f, 1f)
        val scale = 1f - (1f - minScale) * fraction
        val alpha = 1f - (1f - minAlpha) * fraction
        val angleY = -pose.normalizedProgress * maxRotationYDeg
        val zOrder = 1f - fraction
        return ParchmentTransformResult.ofPacked(
            scalePacked = packFloats(scale, scale),
            alphaZPacked = packFloats(alpha, zOrder),
            rotationXYPacked = packFloats(0f, angleY),
            rotationZCameraPacked = packFloats(0f, clampedCameraDistance),
        )
    }

    override fun applyDirect(
        scope: GraphicsLayerScope,
        centerDistancePx: Float,
        normalizedProgress: Float,
    ) {
        val fraction = abs(normalizedProgress).coerceIn(0f, 1f)
        val scale = (1f - (1f - minScale) * fraction).coerceAtLeast(0f)
        scope.scaleX = scale
        scope.scaleY = scale
        scope.alpha = (1f - (1f - minAlpha) * fraction).coerceIn(0f, 1f)
        scope.rotationY = -normalizedProgress * maxRotationYDeg
        scope.cameraDistance = clampedCameraDistance
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is CoverFlowPolicy &&
                    maxRotationYDeg == other.maxRotationYDeg &&
                    minScale == other.minScale &&
                    minAlpha == other.minAlpha &&
                    cameraDistance == other.cameraDistance
            )

    override fun hashCode(): Int {
        var result = maxRotationYDeg.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + minScale.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + minAlpha.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

@Immutable
private class StackedCardsPolicy(
    private val visibleDepth: Int,
    private val scaleStep: Float,
    private val offsetStepPx: Float,
) : DirectLayerTransformPolicy {
    override fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult =
        if (pose.reducedMotion) {
            ParchmentTransformResult.Identity
        } else if (pose.normalizedProgress < 0f) {
            val exitAlpha = (1f + pose.normalizedProgress).coerceIn(0f, 1f)
            ParchmentTransformResult.ofPacked(
                alphaZPacked = packFloats(exitAlpha, visibleDepth.toFloat() + 1f),
            )
        } else {
            val depthLimit = visibleDepth.toFloat()
            val depth = (pose.normalizedProgress * depthLimit).coerceIn(0f, depthLimit)
            val scale = (1f - depth * scaleStep).coerceAtLeast(MIN_STACK_SCALE)
            val alpha = if (depth >= depthLimit) 0f else (1f - depth / depthLimit).coerceIn(0f, 1f)
            ParchmentTransformResult.ofPacked(
                scalePacked = packFloats(scale, scale),
                alphaZPacked = packFloats(alpha, depthLimit - depth),
                translationPacked = packFloats(0f, depth * offsetStepPx),
            )
        }

    override fun applyDirect(
        scope: GraphicsLayerScope,
        centerDistancePx: Float,
        normalizedProgress: Float,
    ) {
        if (normalizedProgress < 0f) {
            scope.alpha = (1f + normalizedProgress).coerceIn(0f, 1f)
        } else {
            val depthLimit = visibleDepth.toFloat()
            val depth = (normalizedProgress * depthLimit).coerceIn(0f, depthLimit)
            val scale = (1f - depth * scaleStep).coerceAtLeast(MIN_STACK_SCALE)
            scope.scaleX = scale
            scope.scaleY = scale
            scope.alpha = if (depth >= depthLimit) 0f else (1f - depth / depthLimit).coerceIn(0f, 1f)
            scope.translationY = depth * offsetStepPx
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is StackedCardsPolicy &&
                    visibleDepth == other.visibleDepth &&
                    scaleStep == other.scaleStep &&
                    offsetStepPx == other.offsetStepPx
            )

    override fun hashCode(): Int {
        var result = visibleDepth
        result = PRESET_HASH_MULTIPLIER * result + scaleStep.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + offsetStepPx.hashCode()
        return result
    }
}
