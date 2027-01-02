// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import mobi.parchment.compose.lazy.internal.motion.AccordionFoldPolicy
import mobi.parchment.compose.lazy.internal.motion.ArcPathPolicy
import mobi.parchment.compose.lazy.internal.motion.BookFlipPolicy
import mobi.parchment.compose.lazy.internal.motion.CardCubePolicy
import mobi.parchment.compose.lazy.internal.motion.CardDeckStackPolicy
import mobi.parchment.compose.lazy.internal.motion.CoverFlow3DPolicy
import mobi.parchment.compose.lazy.internal.motion.CoverFlowPolicy
import mobi.parchment.compose.lazy.internal.motion.CylindricalWheelPolicy
import mobi.parchment.compose.lazy.internal.motion.HelixDepthWheelPolicy
import mobi.parchment.compose.lazy.internal.motion.StackedCardsPolicy

private const val RIGHT_ANGLE_DEG = 90f
private const val HALF_CIRCLE_DEG = 180f
private const val DEFAULT_ARC_MAX_ROTATION_DEG = 18f
private const val DEFAULT_COVER_FLOW_ROTATION_DEG = 35f
private const val DEFAULT_COVER_FLOW_MIN_SCALE = 0.82f
private const val DEFAULT_COVER_FLOW_MIN_ALPHA = 0.55f
private const val DEFAULT_COVER_FLOW_CAMERA_DISTANCE = 12f
private const val DEFAULT_STACK_VISIBLE_DEPTH = 4
private const val DEFAULT_STACK_SCALE_STEP = 0.06f
private const val MAX_STACK_SCALE_STEP = 0.5f
private const val DEFAULT_STACK_OFFSET_STEP_PX = 24f
private const val DEFAULT_COVER_FLOW_3D_ROTATION_DEG = 42f
private const val DEFAULT_COVER_FLOW_3D_MIN_SCALE = 0.80f
private const val DEFAULT_COVER_FLOW_3D_OVERLAP = 0.28f
private const val MAX_OVERLAP_COMPRESSION = 0.80f
private const val DEFAULT_COVER_FLOW_3D_MAX_DIM = 0.35f
private const val AUTO_WHEEL_RADIUS_PX = 0f
private const val DEFAULT_WHEEL_MAX_ARC_DEG = 85f
private const val DEFAULT_WHEEL_MIN_SCALE = 0.72f
private const val DEFAULT_CUBE_MAX_DIM = 0.30f
private const val DEFAULT_BOOK_MAX_DIM = 0.25f
private const val DEFAULT_ACCORDION_MAX_DIM = 0.25f
private const val DEFAULT_HELIX_TWIST_DEG = 22f
private const val DEFAULT_HELIX_DEPTH_SCALE = 0.76f
private const val DEFAULT_HELIX_RADIAL_OFFSET_PX = 48f
private const val DEFAULT_DECK_SCALE_STEP = 0.05f
private const val DEFAULT_DECK_OFFSET_STEP_PX = 22f
private const val DEFAULT_DECK_FAN_ROTATION_DEG = 2.5f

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
     *
     * @param arcRadiusPx radius in pixels, with nonpositive values disabling curvature
     * @param maxRotationDeg maximum tilt in degrees at the viewport edge
     * @return a transform that bends the item path along an arc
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
     *
     * @param maxRotationYDeg maximum cross-axis tilt in degrees
     * @param minScale minimum scale factor between zero and one
     * @param minAlpha minimum neighbor opacity between zero and one
     * @param cameraDistance positive perspective distance multiplier, scaled for density and card size
     * @return a cover-flow transform for either scroll orientation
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
     *
     * @param visibleDepth maximum number of visible trailing cards
     * @param scaleStep scale reduction per card, from zero to one half
     * @param offsetStepPx distance in pixels between successive card edges
     * @return a policy that stacks and fades trailing cards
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
     *
     * @param maxRotationDeg maximum tilt in degrees at the viewport edge
     * @param minScale minimum scale factor between zero and one
     * @param overlapCompressionFraction inward overlap fraction between zero and 0.8
     * @param maxDimAlpha strongest black overlay opacity between zero and one
     * @param cameraDistance positive perspective distance multiplier, scaled for density and card size
     * @return a perspective cover-flow policy with depth shading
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
     *
     * @param radiusPx radius in pixels, or zero to fit the viewport and item extent
     * @param maxArcDegrees positive arc limit in degrees up to 180
     * @param minScale minimum scale factor between zero and one
     * @param backFaceFade whether to fade cards as they turn away from the viewer
     * @param cameraDistance positive perspective distance multiplier, scaled for density and card size
     * @return a wheel policy that projects cards onto a convex cylinder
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
     *
     * @param cameraDistance positive perspective distance multiplier, scaled for density and card size
     * @param maxDimAlpha strongest black overlay opacity between zero and one
     * @return a transition policy that shares a hinge between adjacent cards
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
     *
     * @param cameraDistance positive perspective distance multiplier, scaled for density and card size
     * @param maxDimAlpha strongest black overlay opacity between zero and one
     * @return a page-turn policy with a logical leading-edge spine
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
     *
     * @param cameraDistance positive perspective distance multiplier, scaled for density and card size
     * @param maxDimAlpha strongest black overlay opacity between zero and one
     * @return a folding policy that alternates pivots by item parity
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
     *
     * @param twistDegrees maximum radial tilt in degrees
     * @param depthScale scale factor at the back of the wheel
     * @param radialOffsetPx maximum lateral displacement in pixels
     * @param cameraDistance positive perspective distance multiplier, scaled for density and card size
     * @return a helical policy with radial drift and depth scaling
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
     *
     * @param visibleDepth maximum number of visible trailing cards
     * @param scaleStep scale reduction per card, from zero to one half
     * @param offsetStepPx distance in pixels between successive card edges
     * @param fanRotationDeg rotation step in degrees between adjacent cards
     * @return a deck policy with alternating rotations and a peeling front card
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

internal fun sanitizeFinite(value: Float): Float = if (value.isFinite()) value else 0f

internal fun clampUnitProgress(progress: Float): Float = sanitizeFinite(progress).coerceIn(-1f, 1f)

internal fun isLogicalReversed(
    horizontal: Boolean,
    isRtl: Boolean,
    reverseLayout: Boolean,
): Boolean = if (horizontal) (isRtl xor reverseLayout) else reverseLayout
