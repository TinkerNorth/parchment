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
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

private const val PRESET_HASH_MULTIPLIER = 31
private const val HALF = 0.5f
private const val RIGHT_ANGLE_DEG = 90f
private const val HALF_CIRCLE_DEG = 180f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val RAD_TO_DEG = (180.0 / PI).toFloat()
private const val HALF_PI_RAD = (PI * 0.5).toFloat()

private const val DEFAULT_ARC_MAX_ROTATION_DEG = 18f
private const val ARC_RADIUS_CLAMP_RATIO = 0.95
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
private const val COVER_FLOW_MAX_PULL_SLOPE_RATIO = 0.72f

private const val AUTO_WHEEL_RADIUS_PX = 0f
private const val CYLINDER_AUTO_RADIUS_VIEWPORT_FRACTION = 0.65f
private const val CYLINDER_AUTO_RADIUS_ITEM_FACTOR = 1.15f
private const val DEFAULT_WHEEL_MAX_ARC_DEG = 85f
private const val DEFAULT_WHEEL_MIN_SCALE = 0.72f
private const val WHEEL_MAX_DIM_ALPHA = 0.30f

private const val DEFAULT_CUBE_MAX_DIM = 0.30f
private const val DEFAULT_BOOK_MAX_DIM = 0.25f
private const val BOOK_HALF_FLIP_SPAN = 0.5f
private const val BOOK_FRONT_Z_BASE = 2f

private const val DEFAULT_ACCORDION_MAX_DIM = 0.25f
private const val ACCORDION_MAX_FOLD_DEG = 60f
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

@JvmDefaultWithoutCompatibility
internal interface DirectLayerTransformPolicy : ParchmentCardTransformPolicy {
    fun applyDirect(
        scope: GraphicsLayerScope,
        pose: MutableSpatialPose,
    )

    fun applyDirect(
        scope: GraphicsLayerScope,
        centerDistancePx: Float,
        normalizedProgress: Float,
    ) {
        val scratch = MutableSpatialPose()
        scratch.centerDistancePx = centerDistancePx
        scratch.normalizedProgress = normalizedProgress
        scratch.orientation = Orientation.Vertical
        applyDirect(scope, scratch)
    }

    fun resolveZIndex(pose: MutableSpatialPose): Float = resolveZIndex(pose.normalizedProgress)

    fun resolveZIndex(normalizedProgress: Float): Float = 0f
}

/**
 * Stock bounded 2D/3D [ParchmentCardTransformPolicy] and [ParchmentSpatialMotionPolicy] presets
 * with automatic reduced-motion identity fallbacks.
 */
@Immutable
public object ParchmentMotionPresets {
    /**
     * Curves items perpendicular to the scroll axis along a circular arc of [arcRadiusPx]
     * (`translationY` when horizontal, `translationX` when vertical), tilting up to
     * [maxRotationDeg]. Falls back cleanly to a straight [ParchmentTransformResult.Identity] layout
     * when [arcRadiusPx] is non-positive/non-finite or reduced motion is active.
     */
    public fun arcPath(
        arcRadiusPx: Float,
        maxRotationDeg: Float = DEFAULT_ARC_MAX_ROTATION_DEG,
    ): ParchmentCardTransformPolicy = ArcPathPolicy(arcRadiusPx, maxRotationDeg)

    /**
     * Cover-flow 3D preset centering the active print at scale `1f` and highest `zIndex` while
     * tilting leading and trailing neighbors symmetrically in opposite cross-axis rotation
     * directions (`rotationY` when horizontal, `rotationX` when vertical) with density- and
     * bounds-aware perspective camera distance.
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
     * Orientation- and RTL-aware stacked-deck preset exposing at most [visibleDepth] trailing cards
     * behind the front card with progressive [scaleStep], main-axis [offsetStepPx], and crisp
     * quadratic depth fade, collapsing to a flat [ParchmentTransformResult.Identity] under reduced
     * motion.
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
     * Orientation-aware true 3D CoverFlow preset combining Y/X perspective rotation, bounded
     * monotonic inward overlap pull, parent-level center-on-top z-ordering, depth dimming up to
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
     * True 3D convex cylindrical drum preset projecting cards onto a cylinder of [radiusPx]
     * (default `0f` auto-scales to `maxOf(viewportExtent * 0.65f, itemExtent * 1.15f, 1f)`) via
     * true arc-length angle `theta = centerDistance / R` across `[-min(maxArcDegrees, 90),
     * +min(maxArcDegrees, 90)]` with unit center scroll derivative, cosine scaling across
     * `[minScale, 1f]`, cosine z-ordering, and automatic back-face culling.
     */
    public fun cylindricalWheel(
        radiusPx: Float = AUTO_WHEEL_RADIUS_PX,
        maxArcDegrees: Float = DEFAULT_WHEEL_MAX_ARC_DEG,
        minScale: Float = DEFAULT_WHEEL_MIN_SCALE,
        backFaceFade: Boolean = true,
        cameraDistance: Float = DEFAULT_COVER_FLOW_CAMERA_DISTANCE,
    ): ParchmentSpatialMotionPolicy {
        require(radiusPx >= 0f && radiusPx.isFinite()) { "radiusPx must be nonnegative (0f for auto-radius)." }
        require(maxArcDegrees > 0f && maxArcDegrees <= HALF_CIRCLE_DEG) { "maxArcDegrees must be in (0, 180]." }
        require(minScale in 0f..1f) { "minScale must be in 0..1." }
        require(cameraDistance > 0f && cameraDistance.isFinite()) { "cameraDistance must be positive." }
        return CylindricalWheelPolicy(radiusPx, maxArcDegrees, minScale, backFaceFade, cameraDistance)
    }

    /**
     * Edge-pivoted 3D cube transition rotating adjacent cards 90 degrees around their shared seam
     * normalized by `maxOf(itemExtentPx, viewportExtentPx)` with depth dimming up to [maxDimAlpha].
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
     * Spine-hinged 3D book page flip preset anchoring pages at center, flipping the outgoing leaf
     * around its leading spine (RTL-, orientation-, and `reverseLayout`-aware) with back-face
     * culling past 90 degrees while revealing the flat incoming leaf underneath.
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
     * with free-edge trigonometric foreshortening compensation and pleated depth shading.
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
     * travel of [radialOffsetPx], and symmetric horizontal/vertical radial tilt up to
     * [twistDegrees].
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
     * Orientation- and RTL-aware anchor-collapsed 3D card deck stack collapsing up to
     * [visibleDepth] trailing cards in place with shrinkage-compensated [offsetStepPx],
     * progressive [scaleStep], and alternating [fanRotationDeg] while peeling the leading card
     * smoothly off the front.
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

private fun sanitizeFinite(value: Float): Float = if (value.isFinite()) value else 0f

private fun clampUnitProgress(progress: Float): Float = sanitizeFinite(progress).coerceIn(-1f, 1f)

private fun isLogicalReversed(
    horizontal: Boolean,
    isRtl: Boolean,
    reverseLayout: Boolean,
): Boolean = if (horizontal) (isRtl xor reverseLayout) else reverseLayout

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
private class ArcPathPolicy(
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

    override fun applyDirect(
        scope: GraphicsLayerScope,
        pose: MutableSpatialPose,
    ) {
        if (!valid || pose.reducedMotion) return
        val vertical = pose.orientation == Orientation.Vertical
        val sagitta = computeArcSagitta(pose.centerDistancePx, arcRadiusPx)
        val progress = clampUnitProgress(pose.normalizedProgress)
        if (vertical) {
            scope.translationX = sagitta
            scope.translationY = 0f
        } else {
            scope.translationX = 0f
            scope.translationY = sagitta
        }
        scope.rotationZ = (if (vertical) -progress else progress) * maxRotationDeg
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

    override fun applyDirect(
        scope: GraphicsLayerScope,
        pose: MutableSpatialPose,
    ) {
        if (pose.reducedMotion) return
        val progress = clampUnitProgress(pose.normalizedProgress)
        val fraction = abs(progress)
        val scale = (1f - (1f - minScale) * fraction).coerceAtLeast(0f)
        val vertical = pose.orientation == Orientation.Vertical
        scope.scaleX = scale
        scope.scaleY = scale
        scope.alpha = (1f - (1f - minAlpha) * fraction).coerceIn(0f, 1f)
        if (vertical) {
            scope.rotationX = progress * maxRotationYDeg
            scope.rotationY = 0f
        } else {
            scope.rotationX = 0f
            scope.rotationY = -progress * maxRotationYDeg
        }
        scope.cameraDistance = resolveSafeLayerCameraDistance(clampedCameraDistance, scope.density, scope.size)
    }

    override fun resolveZIndex(normalizedProgress: Float): Float = 1f - abs(clampUnitProgress(normalizedProgress))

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

    override fun applyDirect(
        scope: GraphicsLayerScope,
        pose: MutableSpatialPose,
    ) {
        if (pose.reducedMotion) return
        val vertical = pose.orientation == Orientation.Vertical
        val logicalReversed = isLogicalReversed(!vertical, pose.isRtl, pose.reverseLayout)
        val progress = clampUnitProgress(pose.normalizedProgress)
        val logicalProgress = if (logicalReversed) -progress else progress
        if (logicalProgress < 0f) {
            scope.alpha = (1f + logicalProgress).coerceIn(0f, 1f)
            scope.translationX = 0f
            scope.translationY = 0f
            return
        }
        val depthLimit = visibleDepth.toFloat()
        val depth = (logicalProgress * depthLimit).coerceIn(0f, depthLimit)
        val scale = (1f - depth * scaleStep).coerceAtLeast(MIN_STACK_SCALE)
        val depthRatio = depth / depthLimit
        val signedOffset = if (logicalReversed) depth * offsetStepPx else -(depth * offsetStepPx)
        scope.scaleX = scale
        scope.scaleY = scale
        scope.alpha = if (depth >= depthLimit) 0f else (1f - depthRatio * depthRatio).coerceIn(0f, 1f)
        if (vertical) {
            scope.translationX = 0f
            scope.translationY = signedOffset
        } else {
            scope.translationX = signedOffset
            scope.translationY = 0f
        }
    }

    override fun resolveZIndex(pose: MutableSpatialPose): Float {
        val vertical = pose.orientation == Orientation.Vertical
        val logicalReversed = isLogicalReversed(!vertical, pose.isRtl, pose.reverseLayout)
        val progress = clampUnitProgress(pose.normalizedProgress)
        return resolveZIndex(if (logicalReversed) -progress else progress)
    }

    override fun resolveZIndex(normalizedProgress: Float): Float {
        val depthLimit = visibleDepth.toFloat()
        val progress = clampUnitProgress(normalizedProgress)
        return if (progress < 0f) {
            depthLimit + 1f
        } else {
            (depthLimit - (progress * depthLimit).coerceIn(0f, depthLimit)).coerceAtLeast(0f)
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
        result = PRESET_HASH_MULTIPLIER * result + scaleStep.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + offsetStepPx.hashCode()
        result = PRESET_HASH_MULTIPLIER * result + fanRotationDeg.hashCode()
        return result
    }
}
