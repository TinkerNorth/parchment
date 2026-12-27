// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.util.packFloats
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private const val PRESET_HASH_MULTIPLIER = 31
private const val HALF = 0.5f
private const val RIGHT_ANGLE_DEG = 90f
private const val HALF_CIRCLE_DEG = 180f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val HALF_PI_RAD = (PI * 0.5).toFloat()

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

private const val DEFAULT_COVER_FLOW_3D_ROTATION_DEG = 42f
private const val DEFAULT_COVER_FLOW_3D_MIN_SCALE = 0.80f
private const val DEFAULT_COVER_FLOW_3D_OVERLAP = 0.28f
private const val MAX_OVERLAP_COMPRESSION = 0.80f
private const val DEFAULT_COVER_FLOW_3D_MAX_DIM = 0.35f
private const val COVER_FLOW_3D_SPECULAR_MAX = 0.14f

private const val DEFAULT_WHEEL_RADIUS_PX = 640f
private const val DEFAULT_WHEEL_MAX_ARC_DEG = 85f
private const val DEFAULT_WHEEL_MIN_SCALE = 0.72f
private const val WHEEL_MAX_DIM_ALPHA = 0.30f

private const val DEFAULT_CUBE_MAX_DIM = 0.30f
private const val DEFAULT_BOOK_MAX_DIM = 0.25f
private const val BOOK_BACK_FACE_PROGRESS = -0.5f
private const val BOOK_HALF_FLIP_SPAN = 0.5f
private const val BOOK_FRONT_Z_BASE = 2f

private const val DEFAULT_ACCORDION_MAX_DIM = 0.25f
private const val ACCORDION_MAX_FOLD_DEG = 60f
private const val ACCORDION_PULL_FACTOR = 0.5f
private const val ACCORDION_SPECULAR_MAX = 0.10f

private const val DEFAULT_HELIX_TWIST_DEG = 22f
private const val DEFAULT_HELIX_DEPTH_SCALE = 0.76f
private const val DEFAULT_HELIX_RADIAL_OFFSET_PX = 48f
private const val HELIX_PULL_FRACTION = 0.12f
private const val HELIX_SECONDARY_TWIST_RATIO = 0.5f
private const val HELIX_ROLL_RATIO = 0.25f
private const val HELIX_MIN_ALPHA = 0.55f
private const val HELIX_MAX_DIM_ALPHA = 0.25f
private const val HELIX_SPECULAR_MAX = 0.12f

private const val DEFAULT_DECK_SCALE_STEP = 0.05f
private const val DEFAULT_DECK_OFFSET_STEP_PX = 22f
private const val DEFAULT_DECK_FAN_ROTATION_DEG = 2.5f
private const val DECK_PEEL_ROTATION_MULTIPLIER = 3f
private const val DECK_MAX_DIM_ALPHA = 0.28f

private val ORIGIN_LEFT_CENTER = TransformOrigin(0f, HALF)
private val ORIGIN_RIGHT_CENTER = TransformOrigin(1f, HALF)
private val ORIGIN_TOP_CENTER = TransformOrigin(HALF, 0f)
private val ORIGIN_BOTTOM_CENTER = TransformOrigin(HALF, 1f)

internal interface DirectLayerTransformPolicy : ParchmentCardTransformPolicy {
    fun applyDirect(
        scope: GraphicsLayerScope,
        centerDistancePx: Float,
        normalizedProgress: Float,
    )

    fun resolveZIndex(normalizedProgress: Float): Float = 0f
}

/**
 * Stock bounded 2D/3D [ParchmentCardTransformPolicy] and [ParchmentSpatialMotionPolicy] presets
 * with automatic reduced-motion identity fallbacks.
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

    /**
     * Orientation-aware true 3D CoverFlow preset combining Y/X perspective rotation, inward
     * trigonometric overlap pull, parent-level center-on-top z-ordering, depth dimming up to
     * [maxDimAlpha], and subtle focal specular sheen.
     */
    public fun coverFlow3D(
        maxRotationDeg: Float = DEFAULT_COVER_FLOW_3D_ROTATION_DEG,
        minScale: Float = DEFAULT_COVER_FLOW_3D_MIN_SCALE,
        overlapCompressionFraction: Float = DEFAULT_COVER_FLOW_3D_OVERLAP,
        maxDimAlpha: Float = DEFAULT_COVER_FLOW_3D_MAX_DIM,
        cameraDistance: Float = DEFAULT_COVER_FLOW_CAMERA_DISTANCE,
    ): ParchmentSpatialMotionPolicy {
        require(maxRotationDeg in 0f..RIGHT_ANGLE_DEG) { "maxRotationDeg must be in 0..90." }
        require(minScale in 0f..1f) { "minScale must be in 0..1." }
        require(overlapCompressionFraction in 0f..MAX_OVERLAP_COMPRESSION) {
            "overlapCompressionFraction must be in 0..0.8."
        }
        require(maxDimAlpha in 0f..1f) { "maxDimAlpha must be in 0..1." }
        require(cameraDistance > 0f && cameraDistance.isFinite()) { "cameraDistance must be positive." }
        return CoverFlow3DPolicy(maxRotationDeg, minScale, overlapCompressionFraction, maxDimAlpha, cameraDistance)
    }

    /**
     * True 3D cylindrical drum preset projecting cards onto a wheel of [radiusPx] across
     * `[-maxArcDegrees, +maxArcDegrees]` with `R * sin(theta) - centerDistance`, cosine z-ordering,
     * and automatic back-face culling once `|theta| >= 90` degrees.
     */
    public fun cylindricalWheel(
        radiusPx: Float = DEFAULT_WHEEL_RADIUS_PX,
        maxArcDegrees: Float = DEFAULT_WHEEL_MAX_ARC_DEG,
        minScale: Float = DEFAULT_WHEEL_MIN_SCALE,
        backFaceFade: Boolean = true,
        cameraDistance: Float = DEFAULT_COVER_FLOW_CAMERA_DISTANCE,
    ): ParchmentSpatialMotionPolicy {
        require(radiusPx > 0f && radiusPx.isFinite()) { "radiusPx must be positive." }
        require(maxArcDegrees > 0f && maxArcDegrees <= HALF_CIRCLE_DEG) { "maxArcDegrees must be in (0, 180]." }
        require(minScale in 0f..1f) { "minScale must be in 0..1." }
        require(cameraDistance > 0f && cameraDistance.isFinite()) { "cameraDistance must be positive." }
        return CylindricalWheelPolicy(radiusPx, maxArcDegrees, minScale, backFaceFade, cameraDistance)
    }

    /**
     * Edge-pivoted 3D cube transition rotating adjacent cards 90 degrees around their shared seam
     * with depth dimming up to [maxDimAlpha].
     */
    public fun cardCube(
        cameraDistance: Float = DEFAULT_COVER_FLOW_CAMERA_DISTANCE,
        maxDimAlpha: Float = DEFAULT_CUBE_MAX_DIM,
    ): ParchmentSpatialMotionPolicy {
        require(cameraDistance > 0f && cameraDistance.isFinite()) { "cameraDistance must be positive." }
        require(maxDimAlpha in 0f..1f) { "maxDimAlpha must be in 0..1." }
        return CardCubePolicy(cameraDistance, maxDimAlpha)
    }

    /**
     * Spine-hinged 3D book page flip preset anchoring pages at center, flipping the active leaf
     * around its leading spine with back-face culling past 90 degrees and depth shading on the
     * underlying leaf.
     */
    public fun bookFlip(
        cameraDistance: Float = DEFAULT_COVER_FLOW_CAMERA_DISTANCE,
        maxDimAlpha: Float = DEFAULT_BOOK_MAX_DIM,
    ): ParchmentSpatialMotionPolicy {
        require(cameraDistance > 0f && cameraDistance.isFinite()) { "cameraDistance must be positive." }
        require(maxDimAlpha in 0f..1f) { "maxDimAlpha must be in 0..1." }
        return BookFlipPolicy(cameraDistance, maxDimAlpha)
    }

    /**
     * Alternating V-fold accordion crease preset hinging even and odd cards on opposite seam edges
     * with inward trigonometric compression and pleated depth shading.
     */
    public fun accordionFold(
        cameraDistance: Float = DEFAULT_COVER_FLOW_CAMERA_DISTANCE,
        maxDimAlpha: Float = DEFAULT_ACCORDION_MAX_DIM,
    ): ParchmentSpatialMotionPolicy {
        require(cameraDistance > 0f && cameraDistance.isFinite()) { "cameraDistance must be positive." }
        require(maxDimAlpha in 0f..1f) { "maxDimAlpha must be in 0..1." }
        return AccordionFoldPolicy(cameraDistance, maxDimAlpha)
    }

    /**
     * Helical 3D depth wheel preset combining cosine Z-depth scaling, cross-axis sinusoidal arc
     * travel of [radialOffsetPx], and multi-axis radial tilt up to [twistDegrees].
     */
    public fun helixDepthWheel(
        twistDegrees: Float = DEFAULT_HELIX_TWIST_DEG,
        depthScale: Float = DEFAULT_HELIX_DEPTH_SCALE,
        radialOffsetPx: Float = DEFAULT_HELIX_RADIAL_OFFSET_PX,
        cameraDistance: Float = DEFAULT_COVER_FLOW_CAMERA_DISTANCE,
    ): ParchmentSpatialMotionPolicy {
        require(twistDegrees >= 0f && twistDegrees.isFinite()) { "twistDegrees must be nonnegative." }
        require(depthScale in 0f..1f) { "depthScale must be in 0..1." }
        require(radialOffsetPx >= 0f && radialOffsetPx.isFinite()) { "radialOffsetPx must be nonnegative." }
        require(cameraDistance > 0f && cameraDistance.isFinite()) { "cameraDistance must be positive." }
        return HelixDepthWheelPolicy(twistDegrees, depthScale, radialOffsetPx, cameraDistance)
    }

    /**
     * Anchor-collapsed 3D card deck stack collapsing up to [visibleDepth] trailing cards in place
     * with progressive [scaleStep], [offsetStepPx], and alternating [fanRotationDeg] while peeling
     * the leading card smoothly off the top edge.
     */
    public fun cardDeckStack(
        visibleDepth: Int = DEFAULT_STACK_VISIBLE_DEPTH,
        scaleStep: Float = DEFAULT_DECK_SCALE_STEP,
        offsetStepPx: Float = DEFAULT_DECK_OFFSET_STEP_PX,
        fanRotationDeg: Float = DEFAULT_DECK_FAN_ROTATION_DEG,
    ): ParchmentSpatialMotionPolicy {
        require(visibleDepth >= 1) { "visibleDepth must be at least 1." }
        require(scaleStep in 0f..MAX_STACK_SCALE_STEP) { "scaleStep must be in 0..0.5." }
        require(offsetStepPx >= 0f && offsetStepPx.isFinite()) { "offsetStepPx must be nonnegative." }
        require(fanRotationDeg.isFinite()) { "fanRotationDeg must be finite." }
        return CardDeckStackPolicy(visibleDepth, scaleStep, offsetStepPx, fanRotationDeg)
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

    override fun resolveZIndex(normalizedProgress: Float): Float = 1f - abs(normalizedProgress).coerceIn(0f, 1f)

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

    override fun resolveZIndex(normalizedProgress: Float): Float {
        val depthLimit = visibleDepth.toFloat()
        return if (normalizedProgress < 0f) {
            depthLimit + 1f
        } else {
            depthLimit - (normalizedProgress * depthLimit).coerceIn(0f, depthLimit)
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

@Immutable
private class CoverFlow3DPolicy(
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
        applyCoverFlow(pose.centerDistancePx, pose.normalizedProgress, pose.orientation == Orientation.Horizontal)
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyCoverFlow(pose.centerDistancePx, pose.normalizedProgress, pose.orientation == Orientation.Horizontal)
    }

    private fun ParchmentMotionTransformScope.applyCoverFlow(
        centerDistancePx: Float,
        normalizedProgress: Float,
        horizontal: Boolean,
    ) {
        val p = normalizedProgress.coerceIn(-1f, 1f)
        val absP = abs(p)
        val angleDeg = -p * maxRotationDeg
        val pull = -centerDistancePx * overlapCompressionFraction * abs(sin(angleDeg * DEG_TO_RAD))
        val scale = 1f - (1f - minScale) * absP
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
        var result = maxRotationDeg.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + minScale.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + overlapCompressionFraction.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + maxDimAlpha.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

@Immutable
private class CylindricalWheelPolicy(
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
            pose.centerDistancePx,
            pose.normalizedProgress,
            pose.viewportExtentPx,
            pose.orientation == Orientation.Horizontal,
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyWheel(
            pose.centerDistancePx,
            pose.normalizedProgress,
            pose.viewportExtentPx,
            pose.orientation == Orientation.Horizontal,
        )
    }

    private fun ParchmentMotionTransformScope.applyWheel(
        centerDistancePx: Float,
        normalizedProgress: Float,
        viewportExtentPx: Int,
        horizontal: Boolean,
    ) {
        val halfViewport = max(viewportExtentPx.toFloat() * HALF, 1f)
        val rawProgress =
            if (abs(centerDistancePx) > halfViewport) {
                centerDistancePx / halfViewport
            } else {
                normalizedProgress
            }
        val thetaDeg = rawProgress * maxArcDegrees
        if (abs(thetaDeg) >= RIGHT_ANGLE_DEG) {
            visible = false
            alpha = 0f
            zIndex = -1f
            return
        }
        val thetaRad = thetaDeg * DEG_TO_RAD
        val cosTheta = cos(thetaRad)
        val displacement = radiusPx * sin(thetaRad) - centerDistancePx
        val scale = minScale + (1f - minScale) * cosTheta
        scaleX = scale
        scaleY = scale
        alpha = if (backFaceFade) cosTheta.coerceIn(0f, 1f) else 1f
        zIndex = cosTheta
        dimAlpha = WHEEL_MAX_DIM_ALPHA * (1f - cosTheta)
        cameraDistance = clampedCamera
        visible = true
        if (horizontal) {
            translationX = displacement
            translationY = 0f
            rotationY = -thetaDeg
            rotationX = 0f
        } else {
            translationX = 0f
            translationY = displacement
            rotationX = thetaDeg
            rotationY = 0f
        }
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
        var result = radiusPx.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + maxArcDegrees.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + minScale.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + backFaceFade.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

@Immutable
private class CardCubePolicy(
    private val cameraDistance: Float,
    private val maxDimAlpha: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyCube(pose.normalizedProgress, pose.orientation == Orientation.Horizontal)
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyCube(pose.normalizedProgress, pose.orientation == Orientation.Horizontal)
    }

    private fun ParchmentMotionTransformScope.applyCube(
        normalizedProgress: Float,
        horizontal: Boolean,
    ) {
        val p = normalizedProgress.coerceIn(-1f, 1f)
        val absP = abs(p)
        cameraDistance = clampedCamera
        dimAlpha = maxDimAlpha * absP
        zIndex = 1f - absP
        visible = absP < 1f
        alpha = if (visible) 1f else 0f
        if (horizontal) {
            transformOrigin = if (p < 0f) ORIGIN_RIGHT_CENTER else ORIGIN_LEFT_CENTER
            rotationY = p * RIGHT_ANGLE_DEG
            rotationX = 0f
        } else {
            transformOrigin = if (p < 0f) ORIGIN_BOTTOM_CENTER else ORIGIN_TOP_CENTER
            rotationX = -p * RIGHT_ANGLE_DEG
            rotationY = 0f
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is CardCubePolicy && cameraDistance == other.cameraDistance && maxDimAlpha == other.maxDimAlpha)

    override fun hashCode(): Int = PRESET_HASH_MULTIPLIER * cameraDistance.hashCode() + maxDimAlpha.hashCode()
}

@Immutable
private class BookFlipPolicy(
    private val cameraDistance: Float,
    private val maxDimAlpha: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyFlip(pose.centerDistancePx, pose.normalizedProgress, pose.orientation == Orientation.Horizontal)
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyFlip(pose.centerDistancePx, pose.normalizedProgress, pose.orientation == Orientation.Horizontal)
    }

    private fun ParchmentMotionTransformScope.applyFlip(
        centerDistancePx: Float,
        normalizedProgress: Float,
        horizontal: Boolean,
    ) {
        val p = normalizedProgress.coerceIn(-1f, 1f)
        cameraDistance = clampedCamera
        transformOrigin = if (horizontal) ORIGIN_LEFT_CENTER else ORIGIN_TOP_CENTER
        if (horizontal) {
            translationX = -centerDistancePx
            translationY = 0f
        } else {
            translationX = 0f
            translationY = -centerDistancePx
        }
        if (p <= BOOK_BACK_FACE_PROGRESS) {
            visible = false
            alpha = 0f
            zIndex = 0f
            if (horizontal) rotationY = p * HALF_CIRCLE_DEG else rotationX = -p * HALF_CIRCLE_DEG
        } else if (p <= 0f) {
            val flipFraction = (-p / BOOK_HALF_FLIP_SPAN).coerceIn(0f, 1f)
            visible = true
            alpha = 1f
            zIndex = BOOK_FRONT_Z_BASE + p
            dimAlpha = maxDimAlpha * flipFraction
            if (horizontal) {
                rotationY = p * HALF_CIRCLE_DEG
                rotationX = 0f
            } else {
                rotationX = -p * HALF_CIRCLE_DEG
                rotationY = 0f
            }
        } else {
            visible = p < 1f
            alpha = if (visible) 1f else 0f
            zIndex = 1f - p
            dimAlpha = maxDimAlpha * p
            rotationX = 0f
            rotationY = 0f
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is BookFlipPolicy && cameraDistance == other.cameraDistance && maxDimAlpha == other.maxDimAlpha)

    override fun hashCode(): Int = PRESET_HASH_MULTIPLIER * cameraDistance.hashCode() + maxDimAlpha.hashCode()
}

@Immutable
private class AccordionFoldPolicy(
    private val cameraDistance: Float,
    private val maxDimAlpha: Float,
) : DirectSpatialMotionPolicy {
    private val clampedCamera: Float = cameraDistance.coerceAtLeast(1f)

    override fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyFold(
            pose.itemIndex,
            pose.centerDistancePx,
            pose.normalizedProgress,
            pose.orientation == Orientation.Horizontal,
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyFold(
            pose.itemIndex,
            pose.centerDistancePx,
            pose.normalizedProgress,
            pose.orientation == Orientation.Horizontal,
        )
    }

    private fun ParchmentMotionTransformScope.applyFold(
        itemIndex: Int,
        centerDistancePx: Float,
        normalizedProgress: Float,
        horizontal: Boolean,
    ) {
        val absP = abs(normalizedProgress.coerceIn(-1f, 1f))
        val evenItem = (itemIndex and 1) == 0
        val sign = if (evenItem) 1f else -1f
        val foldDeg = absP * ACCORDION_MAX_FOLD_DEG
        val foldRad = foldDeg * DEG_TO_RAD
        val pull = -centerDistancePx * (1f - cos(foldRad)) * ACCORDION_PULL_FACTOR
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

    override fun hashCode(): Int = PRESET_HASH_MULTIPLIER * cameraDistance.hashCode() + maxDimAlpha.hashCode()
}

@Immutable
private class HelixDepthWheelPolicy(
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
        val p = normalizedProgress.coerceIn(-1f, 1f)
        val helixRad = p * HALF_PI_RAD
        val depthCos = cos(helixRad)
        val scale = depthScale + (1f - depthScale) * depthCos
        val crossArc = radialOffsetPx * sin(helixRad)
        val mainPull = -centerDistancePx * HELIX_PULL_FRACTION * (1f - depthCos)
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
        var result = twistDegrees.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + depthScale.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + radialOffsetPx.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

@Immutable
private class CardDeckStackPolicy(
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
        applyDeck(
            pose.itemIndex,
            pose.centerDistancePx,
            pose.normalizedProgress,
            pose.itemExtentPx,
            pose.orientation == Orientation.Horizontal,
        )
    }

    override fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose) {
        if (pose.reducedMotion) {
            reset()
            return
        }
        applyDeck(
            pose.itemIndex,
            pose.centerDistancePx,
            pose.normalizedProgress,
            pose.itemExtentPx,
            pose.orientation == Orientation.Horizontal,
        )
    }

    private fun ParchmentMotionTransformScope.applyDeck(
        itemIndex: Int,
        centerDistancePx: Float,
        normalizedProgress: Float,
        itemExtentPx: Int,
        horizontal: Boolean,
    ) {
        val depthLimit = visibleDepth.toFloat()
        if (normalizedProgress < 0f || centerDistancePx < 0f) {
            val peel = abs(normalizedProgress).coerceIn(0f, 1f)
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
            rotationZ = -peel * fanRotationDeg * DECK_PEEL_ROTATION_MULTIPLIER
            alpha = (1f - peel).coerceIn(0f, 1f)
            dimAlpha = 0f
            zIndex = depthLimit + 1f
            visible = alpha > 0f
            return
        }
        val rawDepth =
            if (itemExtentPx > 0) {
                centerDistancePx / itemExtentPx.toFloat()
            } else {
                normalizedProgress * depthLimit
            }
        val clampedDepth = rawDepth.coerceIn(0f, depthLimit)
        val anchorShift = -centerDistancePx + clampedDepth * offsetStepPx
        if (horizontal) {
            translationX = anchorShift
            translationY = 0f
        } else {
            translationX = 0f
            translationY = anchorShift
        }
        val scale = (1f - clampedDepth * scaleStep).coerceAtLeast(MIN_STACK_SCALE)
        scaleX = scale
        scaleY = scale
        val fanSign = if ((itemIndex and 1) == 0) 1f else -1f
        rotationZ = fanSign * clampedDepth * fanRotationDeg
        zIndex = depthLimit - clampedDepth
        dimAlpha = (clampedDepth / depthLimit) * DECK_MAX_DIM_ALPHA
        visible = rawDepth < depthLimit
        alpha = if (visible) (depthLimit - rawDepth).coerceIn(0f, 1f) else 0f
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
        result = PRESET_HASH_MULTIPLIER * result + scaleStep.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + offsetStepPx.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + fanRotationDeg.hashCode()
        return result
    }
}
