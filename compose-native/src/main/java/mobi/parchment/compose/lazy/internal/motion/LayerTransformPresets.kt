// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.ui.util.packFloats
import mobi.parchment.compose.lazy.DirectMotionPolicy
import mobi.parchment.compose.lazy.MutableSpatialPose
import mobi.parchment.compose.lazy.ParchmentCardTransformPolicy
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.clampUnitProgress
import mobi.parchment.compose.lazy.internal.core.numericHash
import mobi.parchment.compose.lazy.isLogicalReversed
import kotlin.math.abs
import kotlin.math.sqrt

private const val PRESET_HASH_MULTIPLIER = 31
private const val ARC_RADIUS_CLAMP_RATIO = 0.95
private const val MIN_STACK_SCALE = 0.25f

internal interface DirectLayerTransformPolicy :
    ParchmentCardTransformPolicy,
    DirectMotionPolicy

private fun computeArcSagitta(
    centerDistancePx: Float,
    arcRadiusPx: Float,
): Float {
    val radius = arcRadiusPx.toDouble()
    val safeDistance = if (centerDistancePx.isFinite()) abs(centerDistancePx.toDouble()) else 0.0
    val clampedDist = minOf(safeDistance, radius * ARC_RADIUS_CLAMP_RATIO)
    val radicand = maxOf(0.0, (radius - clampedDist) * (radius + clampedDist))
    val denom = radius + sqrt(radicand)
    val sagittaDouble = if (denom > 0.0) (clampedDist * clampedDist) / denom else 0.0
    return if (sagittaDouble.isFinite()) sagittaDouble.toFloat() else 0f
}

@Immutable
internal class ArcPathPolicy(
    private val arcRadiusPx: Float,
    private val maxRotationDeg: Float,
) : DirectLayerTransformPolicy {
    private val valid: Boolean = arcRadiusPx.isFinite() && arcRadiusPx > 0f && maxRotationDeg.isFinite()

    override fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult {
        if (pose.reducedMotion || !valid) return ParchmentTransformResult.Identity
        val vertical = pose.orientation == Orientation.Vertical
        val sagitta = computeArcSagitta(pose.centerDistancePx, arcRadiusPx)
        val progress = clampUnitProgress(pose.normalizedProgress)
        val rotation = (if (vertical) -progress else progress) * maxRotationDeg
        val translationPacked = if (vertical) packFloats(sagitta, 0f) else packFloats(0f, sagitta)
        return ParchmentTransformResult.ofPacked(
            translationPacked = translationPacked,
            rotationZCameraPacked = packFloats(rotation, ParchmentTransformResult.Identity.cameraDistance),
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (!valid || pose.reducedMotion) return
        val vertical = pose.orientation == Orientation.Vertical
        val sagitta = computeArcSagitta(pose.centerDistancePx, arcRadiusPx)
        val progress = clampUnitProgress(pose.normalizedProgress)
        if (vertical) {
            translationX = sagitta
            translationY = 0f
        } else {
            translationX = 0f
            translationY = sagitta
        }
        rotationZ = (if (vertical) -progress else progress) * maxRotationDeg
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is ArcPathPolicy && arcRadiusPx == other.arcRadiusPx && maxRotationDeg == other.maxRotationDeg)

    override fun hashCode(): Int = PRESET_HASH_MULTIPLIER * arcRadiusPx.numericHash() + maxRotationDeg.numericHash()
}

@Immutable
internal class CoverFlowPolicy(
    private val maxRotationYDeg: Float,
    private val minScale: Float,
    private val minAlpha: Float,
    private val cameraDistance: Float,
) : DirectLayerTransformPolicy {
    private val clampedCameraDistance: Float = cameraDistance.coerceAtLeast(1f)

    override fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult {
        if (pose.reducedMotion) return ParchmentTransformResult.Identity
        val progress = clampUnitProgress(pose.normalizedProgress)
        val fraction = abs(progress)
        val scale = (1f - (1f - minScale) * fraction).coerceAtLeast(0f)
        val alpha = (1f - (1f - minAlpha) * fraction).coerceIn(0f, 1f)
        val vertical = pose.orientation == Orientation.Vertical
        val rotX = if (vertical) progress * maxRotationYDeg else 0f
        val rotY = if (vertical) 0f else -progress * maxRotationYDeg
        val zOrder = 1f - fraction
        return ParchmentTransformResult.ofPacked(
            scalePacked = packFloats(scale, scale),
            alphaZPacked = packFloats(alpha, zOrder),
            rotationXYPacked = packFloats(rotX, rotY),
            rotationZCameraPacked = packFloats(0f, clampedCameraDistance),
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) return
        val progress = clampUnitProgress(pose.normalizedProgress)
        val fraction = abs(progress)
        val scale = (1f - (1f - minScale) * fraction).coerceAtLeast(0f)
        val vertical = pose.orientation == Orientation.Vertical
        scaleX = scale
        scaleY = scale
        alpha = (1f - (1f - minAlpha) * fraction).coerceIn(0f, 1f)
        if (vertical) {
            rotationX = progress * maxRotationYDeg
            rotationY = 0f
        } else {
            rotationX = 0f
            rotationY = -progress * maxRotationYDeg
        }
        cameraDistance = clampedCameraDistance
        zIndex = 1f - fraction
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
        var result = maxRotationYDeg.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + minScale.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + minAlpha.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

@Immutable
internal class StackedCardsPolicy(
    private val visibleDepth: Int,
    private val scaleStep: Float,
    private val offsetStepPx: Float,
) : DirectLayerTransformPolicy {
    override fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult =
        if (pose.reducedMotion) {
            ParchmentTransformResult.Identity
        } else {
            evaluateStacked(pose)
        }

    private fun evaluateStacked(pose: ParchmentMotionPose): ParchmentTransformResult {
        val vertical = pose.orientation == Orientation.Vertical
        val logicalReversed = isLogicalReversed(!vertical, pose.isRtl, pose.reverseLayout)
        val progress = clampUnitProgress(pose.normalizedProgress)
        val logicalProgress = if (logicalReversed) -progress else progress
        val depthLimit = visibleDepth.toFloat()
        return if (logicalProgress < 0f) {
            val exitAlpha = (1f + logicalProgress).coerceIn(0f, 1f)
            ParchmentTransformResult.ofPacked(alphaZPacked = packFloats(exitAlpha, depthLimit + 1f))
        } else {
            val depth = (logicalProgress * depthLimit).coerceIn(0f, depthLimit)
            val scale = (1f - depth * scaleStep).coerceAtLeast(MIN_STACK_SCALE)
            val depthRatio = depth / depthLimit
            val alpha = if (depth >= depthLimit) 0f else (1f - depthRatio * depthRatio).coerceIn(0f, 1f)
            val signedOffset = if (logicalReversed) depth * offsetStepPx else -(depth * offsetStepPx)
            val translationPacked = if (vertical) packFloats(0f, signedOffset) else packFloats(signedOffset, 0f)
            ParchmentTransformResult.ofPacked(
                scalePacked = packFloats(scale, scale),
                alphaZPacked = packFloats(alpha, (depthLimit - depth).coerceAtLeast(0f)),
                translationPacked = translationPacked,
            )
        }
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) return
        val vertical = pose.orientation == Orientation.Vertical
        val logicalReversed = isLogicalReversed(!vertical, pose.isRtl, pose.reverseLayout)
        val progress = clampUnitProgress(pose.normalizedProgress)
        val logicalProgress = if (logicalReversed) -progress else progress
        if (logicalProgress < 0f) {
            zIndex = visibleDepth.toFloat() + 1f
            alpha = (1f + logicalProgress).coerceIn(0f, 1f)
            translationX = 0f
            translationY = 0f
            return
        }
        val depthLimit = visibleDepth.toFloat()
        val depth = (logicalProgress * depthLimit).coerceIn(0f, depthLimit)
        val scale = (1f - depth * scaleStep).coerceAtLeast(MIN_STACK_SCALE)
        val depthRatio = depth / depthLimit
        val signedOffset = if (logicalReversed) depth * offsetStepPx else -(depth * offsetStepPx)
        scaleX = scale
        scaleY = scale
        zIndex = (depthLimit - depth).coerceAtLeast(0f)
        alpha = if (depth >= depthLimit) 0f else (1f - depthRatio * depthRatio).coerceIn(0f, 1f)
        if (vertical) {
            translationX = 0f
            translationY = signedOffset
        } else {
            translationX = signedOffset
            translationY = 0f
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
        result = PRESET_HASH_MULTIPLIER * result + scaleStep.numericHash()
        result = PRESET_HASH_MULTIPLIER * result + offsetStepPx.numericHash()
        return result
    }
}
