// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;
import java.util.Objects;

/**
 * Built-in bounded {@link ItemMotionPolicy} and true 3D {@link SpatialMotionPolicy} presets for
 * curved arc paths, 3D cover-flow carousels, cylindrical wheels, 3D cubes, book flips, accordion
 * folds, helical depth wheels, and stacked card decks.
 */
public final class CardTransformPresets {
    private static final float DEFAULT_CAMERA_MULTIPLIER =
            MotionTransform3D.DEFAULT_CAMERA_DISTANCE_MULTIPLIER;

    private static final double HALF_PI = Math.PI * 0.5;
    private static final float DEFAULT_COVER_FLOW_3D_ROTATION_DEG = 42f;
    private static final float DEFAULT_COVER_FLOW_3D_MIN_SCALE = 0.78f;
    private static final float DEFAULT_COVER_FLOW_3D_MIN_ALPHA = 0.65f;
    private static final float DEFAULT_COVER_FLOW_3D_OVERLAP = 0.45f;
    private static final float DEFAULT_COVER_FLOW_3D_DIM = 0.32f;
    private static final float COVER_FLOW_SPECULAR_PEAK = 0.14f;
    private static final float COVER_FLOW_MAX_PULL_SLOPE_RATIO = 0.72f;
    private static final float DEFAULT_CYLINDER_ARC_DEG = 110f;
    private static final float DEFAULT_CYLINDER_MIN_SCALE = 0.72f;
    private static final float DEFAULT_CYLINDER_FALLBACK_RADIUS_DP = 360f;
    private static final float CYLINDER_AUTO_RADIUS_VIEWPORT_FRACTION = 0.65f;
    private static final float CYLINDER_AUTO_RADIUS_ITEM_FACTOR = 1.15f;
    private static final float CYLINDER_MAX_DIM = 0.35f;
    private static final float DEFAULT_CUBE_DIM = 0.4f;
    private static final float DEFAULT_BOOK_FLIP_DIM = 0.35f;
    private static final float DEFAULT_ACCORDION_DIM = 0.35f;
    private static final float ACCORDION_MAX_FOLD_DEG = 65f;
    private static final float DEFAULT_HELIX_TWIST_DEG = 28f;
    private static final float DEFAULT_HELIX_DEPTH_SCALE = 0.78f;
    private static final float DEFAULT_HELIX_RADIAL_OFFSET_DP = 28f;
    private static final float HELIX_MAX_DIM = 0.24f;
    private static final float HELIX_SPECULAR_PEAK = 0.12f;
    private static final int DEFAULT_DECK_VISIBLE_DEPTH = 4;
    private static final float DEFAULT_DECK_SCALE_STEP = 0.06f;
    private static final float DEFAULT_DECK_OFFSET_STEP_DP = 16f;
    private static final float DEFAULT_DECK_FAN_ROTATION_DEG = 2.5f;
    private static final float MIN_DECK_SCALE = 0.25f;
    private static final float DECK_MAX_DIM = 0.35f;
    private static final float DECK_MAX_ALPHA_REDUCTION = 0.35f;
    private static final float DECK_PEEL_ROTATION_DEG = 12f;

    private CardTransformPresets() {}

    /**
     * Creates a curved arc-path motion policy along a circle of radius {@code arcRadiusPx}.
     *
     * @param arcRadiusPx circle radius in pixels; non-positive values produce flat identity layout
     * @param maxRotationDeg maximum tangential rotation in degrees at {@code |progress| == 1}
     * @return reusable arc-path {@link ItemMotionPolicy}
     */
    @NonNull
    public static ItemMotionPolicy arcTable(final float arcRadiusPx, final float maxRotationDeg) {
        if (!Float.isFinite(arcRadiusPx) || !Float.isFinite(maxRotationDeg)) {
            throw new IllegalArgumentException("arcTable parameters must be finite");
        }
        return new InternalItemMotionPolicy.ArcTablePolicy(arcRadiusPx, maxRotationDeg);
    }

    /**
     * Creates a 3D cover-flow motion policy tilting neighbors around the cross axis.
     *
     * @param maxRotationYDeg nonnegative maximum cross-axis tilt in degrees
     * @param minScale minimum scale in {@code (0, 1]} at {@code |progress| == 1}
     * @param minAlpha minimum alpha in {@code [0, 1]} at {@code |progress| == 1}
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @return reusable cover-flow {@link ItemMotionPolicy}
     */
    @NonNull
    public static ItemMotionPolicy coverFlow(
            final float maxRotationYDeg,
            final float minScale,
            final float minAlpha,
            final float cameraDistanceMultiplier) {
        validateNonNeg(maxRotationYDeg, "maxRotationYDeg");
        validatePositiveUnit(minScale, "minScale");
        validateUnit(minAlpha, "minAlpha");
        validateCamera(cameraDistanceMultiplier);
        return new InternalItemMotionPolicy.CoverFlowPolicy(
                maxRotationYDeg, minScale, minAlpha, cameraDistanceMultiplier);
    }

    /**
     * Creates a stacked card deck policy limiting visible depth to {@code visibleDepth}.
     *
     * @param visibleDepth positive number of stacked cards visible in depth
     * @param scaleStep scale reduction per depth step in {@code [0, 0.5]}
     * @param offsetStepPx nonnegative translation offset in pixels per depth step
     * @return reusable stacked-cards {@link ItemMotionPolicy}
     */
    @NonNull
    public static ItemMotionPolicy stackedCards(
            final int visibleDepth, final float scaleStep, final float offsetStepPx) {
        validateDeckParams(visibleDepth, scaleStep, offsetStepPx);
        return new InternalItemMotionPolicy.StackedCardsPolicy(
                visibleDepth, scaleStep, offsetStepPx);
    }

    /**
     * Creates an orientation-aware true 3D cover-flow {@link SpatialMotionPolicy} with defaults.
     *
     * @return reusable 3D cover-flow {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy coverFlow3D() {
        return coverFlow3D(
                DEFAULT_COVER_FLOW_3D_ROTATION_DEG,
                DEFAULT_COVER_FLOW_3D_MIN_SCALE,
                DEFAULT_COVER_FLOW_3D_MIN_ALPHA,
                DEFAULT_COVER_FLOW_3D_OVERLAP,
                DEFAULT_COVER_FLOW_3D_DIM,
                DEFAULT_CAMERA_MULTIPLIER);
    }

    /**
     * Creates an orientation-aware true 3D cover-flow {@link SpatialMotionPolicy}.
     *
     * @param maxRotationDeg nonnegative maximum tilt angle in degrees around the cross axis
     * @param minScale minimum scale in {@code (0, 1]} at {@code |progress| == 1}
     * @param minAlpha minimum alpha in {@code [0, 1]} at {@code |progress| == 1}
     * @param overlapCompressionFraction nonnegative overlap pull fraction
     * @param maxDimAlpha maximum depth-dimming scrim opacity in {@code [0, 1]}
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @return reusable 3D cover-flow {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy coverFlow3D(
            final float maxRotationDeg,
            final float minScale,
            final float minAlpha,
            final float overlapCompressionFraction,
            final float maxDimAlpha,
            final float cameraDistanceMultiplier) {
        validateNonNeg(maxRotationDeg, "maxRotationDeg");
        validatePositiveUnit(minScale, "minScale");
        validateUnit(minAlpha, "minAlpha");
        validateNonNeg(overlapCompressionFraction, "overlapCompressionFraction");
        validateUnit(maxDimAlpha, "maxDimAlpha");
        validateCamera(cameraDistanceMultiplier);
        return new CoverFlow3DPolicy(
                maxRotationDeg,
                minScale,
                minAlpha,
                overlapCompressionFraction,
                maxDimAlpha,
                cameraDistanceMultiplier);
    }

    /**
     * Creates a circular 3D cylindrical wheel {@link SpatialMotionPolicy} with auto-scaled radius.
     *
     * @return reusable cylindrical-wheel {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy cylindricalWheel() {
        return new CylindricalWheelPolicy(
                0f,
                true,
                DEFAULT_CYLINDER_ARC_DEG,
                DEFAULT_CYLINDER_MIN_SCALE,
                true,
                DEFAULT_CAMERA_MULTIPLIER);
    }

    /**
     * Creates a true circular 3D cylindrical wheel {@link SpatialMotionPolicy}.
     *
     * @param radiusPx positive cylinder radius in pixels
     * @param maxArcDegrees maximum half-arc angle in degrees within {@code (0, 180]}
     * @param minScale minimum scale in {@code (0, 1]}
     * @param backFaceFade {@code true} to fade opacity smoothly toward the horizon
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @return reusable cylindrical-wheel {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy cylindricalWheel(
            final float radiusPx,
            final float maxArcDegrees,
            final float minScale,
            final boolean backFaceFade,
            final float cameraDistanceMultiplier) {
        validateRange(radiusPx, 0f, false, Float.POSITIVE_INFINITY, "radiusPx");
        validateRange(maxArcDegrees, 0f, false, 180f, "maxArcDegrees");
        validatePositiveUnit(minScale, "minScale");
        validateCamera(cameraDistanceMultiplier);
        return new CylindricalWheelPolicy(
                radiusPx, false, maxArcDegrees, minScale, backFaceFade, cameraDistanceMultiplier);
    }

    /**
     * Creates an edge-pivoted 90-degree 3D cube {@link SpatialMotionPolicy} with default settings.
     *
     * @return reusable 3D card-cube {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy cardCube() {
        return cardCube(DEFAULT_CAMERA_MULTIPLIER, DEFAULT_CUBE_DIM);
    }

    /**
     * Creates an edge-pivoted 90-degree 3D cube {@link SpatialMotionPolicy}.
     *
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @param maxDimAlpha maximum depth-dimming scrim opacity in {@code [0, 1]}
     * @return reusable 3D card-cube {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy cardCube(
            final float cameraDistanceMultiplier, final float maxDimAlpha) {
        validateCamera(cameraDistanceMultiplier);
        validateUnit(maxDimAlpha, "maxDimAlpha");
        return new CardCubePolicy(cameraDistanceMultiplier, maxDimAlpha);
    }

    /**
     * Creates a spine-hinged 3D book page-flip {@link SpatialMotionPolicy} with default settings.
     *
     * @return reusable book-flip {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy bookFlip() {
        return bookFlip(DEFAULT_CAMERA_MULTIPLIER, DEFAULT_BOOK_FLIP_DIM);
    }

    /**
     * Creates a spine-hinged 3D book page-flip {@link SpatialMotionPolicy}.
     *
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @param maxDimAlpha maximum depth-dimming scrim opacity in {@code [0, 1]}
     * @return reusable book-flip {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy bookFlip(
            final float cameraDistanceMultiplier, final float maxDimAlpha) {
        validateCamera(cameraDistanceMultiplier);
        validateUnit(maxDimAlpha, "maxDimAlpha");
        return new BookFlipPolicy(cameraDistanceMultiplier, maxDimAlpha);
    }

    /**
     * Creates an alternating V-fold accordion {@link SpatialMotionPolicy} with default settings.
     *
     * @return reusable accordion-fold {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy accordionFold() {
        return accordionFold(DEFAULT_CAMERA_MULTIPLIER, DEFAULT_ACCORDION_DIM);
    }

    /**
     * Creates an alternating V-fold accordion {@link SpatialMotionPolicy}.
     *
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @param maxDimAlpha maximum crease-dimming scrim opacity in {@code [0, 1]}
     * @return reusable accordion-fold {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy accordionFold(
            final float cameraDistanceMultiplier, final float maxDimAlpha) {
        validateCamera(cameraDistanceMultiplier);
        validateUnit(maxDimAlpha, "maxDimAlpha");
        return new AccordionFoldPolicy(cameraDistanceMultiplier, maxDimAlpha);
    }

    /**
     * Creates a helical depth-wheel {@link SpatialMotionPolicy} with default parameters.
     *
     * @return reusable helix depth-wheel {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy helixDepthWheel() {
        return new HelixDepthWheelPolicy(
                DEFAULT_HELIX_TWIST_DEG,
                DEFAULT_HELIX_DEPTH_SCALE,
                DEFAULT_HELIX_RADIAL_OFFSET_DP,
                true,
                DEFAULT_CAMERA_MULTIPLIER);
    }

    /**
     * Creates a helical depth-wheel {@link SpatialMotionPolicy}.
     *
     * @param twistDegrees nonnegative maximum helical twist angle in degrees
     * @param depthScale minimum depth scale in {@code (0, 1]} at {@code |progress| == 1}
     * @param radialOffsetPx nonnegative maximum cross-axis helical offset in pixels
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @return reusable helix depth-wheel {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy helixDepthWheel(
            final float twistDegrees,
            final float depthScale,
            final float radialOffsetPx,
            final float cameraDistanceMultiplier) {
        validateNonNeg(twistDegrees, "twistDegrees");
        validatePositiveUnit(depthScale, "depthScale");
        validateNonNeg(radialOffsetPx, "radialOffsetPx");
        validateCamera(cameraDistanceMultiplier);
        return new HelixDepthWheelPolicy(
                twistDegrees, depthScale, radialOffsetPx, false, cameraDistanceMultiplier);
    }

    /**
     * Creates an anchor-collapsed 3D card deck stack {@link SpatialMotionPolicy} with defaults.
     *
     * @return reusable card-deck-stack {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy cardDeckStack() {
        return new CardDeckStackPolicy(
                DEFAULT_DECK_VISIBLE_DEPTH,
                DEFAULT_DECK_SCALE_STEP,
                DEFAULT_DECK_OFFSET_STEP_DP,
                true,
                DEFAULT_DECK_FAN_ROTATION_DEG);
    }

    /**
     * Creates an in-place anchor-collapsed 3D card deck stack {@link SpatialMotionPolicy}.
     *
     * @param visibleDepth positive number of stacked cards visible in depth
     * @param scaleStep scale reduction per depth step in {@code [0, 0.5]}
     * @param offsetStepPx nonnegative translation offset in pixels per depth step
     * @param fanRotationDeg finite progressive Z-rotation fan angle in degrees per depth step
     * @return reusable card-deck-stack {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy cardDeckStack(
            final int visibleDepth,
            final float scaleStep,
            final float offsetStepPx,
            final float fanRotationDeg) {
        validateDeckParams(visibleDepth, scaleStep, offsetStepPx);
        if (!Float.isFinite(fanRotationDeg)) {
            throw new IllegalArgumentException("fanRotationDeg must be finite");
        }
        return new CardDeckStackPolicy(
                visibleDepth, scaleStep, offsetStepPx, false, fanRotationDeg);
    }

    private static void validateDeckParams(
            final int visibleDepth, final float scaleStep, final float offsetStepPx) {
        if (visibleDepth < 1) throw new IllegalArgumentException("visibleDepth must be at least 1");
        validateRange(scaleStep, 0f, true, 0.5f, "scaleStep");
        validateNonNeg(offsetStepPx, "offsetStepPx");
    }

    private static void validateCamera(final float value) {
        validateRange(value, 0f, false, Float.POSITIVE_INFINITY, "cameraDistanceMultiplier");
    }

    private static void validateNonNeg(final float value, final String name) {
        validateRange(value, 0f, true, Float.POSITIVE_INFINITY, name);
    }

    private static void validateUnit(final float value, final String name) {
        validateRange(value, 0f, true, 1f, name);
    }

    private static void validatePositiveUnit(final float value, final String name) {
        validateRange(value, 0f, false, 1f, name);
    }

    private static void validateRange(
            final float value,
            final float min,
            final boolean minInclusive,
            final float max,
            final String name) {
        if (!Float.isFinite(value) || (minInclusive ? value < min : value <= min) || value > max) {
            throw new IllegalArgumentException(name + " out of valid range: " + value);
        }
    }

    static float safeDensity(final float density) {
        return Float.isFinite(density) && density > 1f ? density : 1f;
    }

    static float posOr(final float value, final float fallback) {
        return Float.isFinite(value) && value > 0f ? value : fallback;
    }

    static void cull(final MotionTransform3D out, final float zOrder) {
        out.setVisible(false);
        out.setAlpha(0f);
        out.setZOrder(zOrder);
    }

    private abstract static class SpatialPolicyBase
            implements SpatialMotionPolicy, MotionTransform3D.InternalSpatialEvaluator {
        final float mCamMult;
        final float mMaxDim;

        SpatialPolicyBase(final float camMult, final float maxDim) {
            mCamMult = camMult;
            mMaxDim = maxDim;
        }

        @Override
        public final void evaluate(
                @NonNull final ItemMotionPose pose, @NonNull final MotionTransform3D out) {
            Objects.requireNonNull(pose, "pose");
            Objects.requireNonNull(out, "out");
            evaluateRaw(
                    pose.getPosition(),
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.getViewportExtentPx(),
                    pose.getViewportExtentPx() * 0.5f,
                    pose.isVertical(),
                    pose.isReducedMotion(),
                    out);
        }

        @Override
        public final void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
            Objects.requireNonNull(itemView, "itemView");
            Objects.requireNonNull(pose, "pose");
            final MotionTransform3D out = new MotionTransform3D();
            final float rawExtent = pose.isVertical() ? itemView.getHeight() : itemView.getWidth();
            final float itemExtent = rawExtent > 0f ? rawExtent : pose.getViewportExtentPx() * 0.5f;
            final float density = ItemMotionPose.displayDensity(itemView);
            evaluateRawWithContext(
                    pose.getPosition(),
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.getViewportExtentPx(),
                    itemExtent,
                    pose.isVertical(),
                    pose.isReducedMotion(),
                    AbstractAdapterView.isParentAxisReversed(itemView, pose.isVertical()),
                    density,
                    out);
            out.applyToView(itemView, density);
            MotionTransform3D.applyStandaloneVisibility(itemView, out.isVisible());
        }
    }

    private static final class CoverFlow3DPolicy extends SpatialPolicyBase {
        private final float mMaxRot;
        private final float mMinScale;
        private final float mMinAlpha;
        private final float mOverlap;

        CoverFlow3DPolicy(
                final float maxRot,
                final float minScale,
                final float minAlpha,
                final float overlap,
                final float maxDim,
                final float camMult) {
            super(camMult, maxDim);
            mMaxRot = maxRot;
            mMinScale = minScale;
            mMinAlpha = minAlpha;
            mOverlap = overlap;
        }

        @Override
        public void evaluateRaw(
                final int pos,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) return;
            final float extent = posOr(itemExtentPx, posOr(viewportExtentPx, 0f) * 0.5f);
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float halfViewport;
            final float p;
            if (Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f) {
                halfViewport = viewportExtentPx * 0.5f;
                p = Math.max(-halfViewport, Math.min(halfViewport, safeCenterDist)) / halfViewport;
            } else {
                halfViewport = extent > 0f ? extent : 1f;
                p = ItemMotionPose.clampProgress(normalizedProgress);
            }
            final float absP = Math.abs(p);
            final float angleDeg = p * mMaxRot;
            final float cosTheta = (float) Math.cos(Math.toRadians(Math.abs(angleDeg)));
            final float scale = 1f - ((1f - mMinScale) * absP);
            final float halfExtent = extent * 0.5f;
            final float rawPullMag = ((1f - (scale * cosTheta)) + (mOverlap * absP)) * halfExtent;
            final double maxThetaRad = Math.toRadians(mMaxRot);
            final double sinMax = maxThetaRad >= HALF_PI ? 1.0 : Math.sin(maxThetaRad);
            final float maxSlope =
                    ((1f - mMinScale) + (float) (maxThetaRad * sinMax) + mOverlap) * halfExtent;
            final float maxAllowed = COVER_FLOW_MAX_PULL_SLOPE_RATIO * halfViewport;
            final float pullScale =
                    maxSlope > maxAllowed && maxSlope > 0f ? maxAllowed / maxSlope : 1f;
            final float pull = -Math.signum(p) * rawPullMag * pullScale;
            if (vertical) {
                out.setRotationX(angleDeg);
                out.setTranslationY(pull);
            } else {
                out.setRotationY(-angleDeg);
                out.setTranslationX(pull);
            }
            out.setScaleX(scale);
            out.setScaleY(scale);
            out.setAlpha(1f - ((1f - mMinAlpha) * absP));
            out.setZOrder(1f - absP);
            out.setDimAlpha(absP * mMaxDim);
            out.setSpecularIntensity(Math.max(0f, 1f - (2f * absP)) * COVER_FLOW_SPECULAR_PEAK);
            out.setCameraDistanceMultiplier(mCamMult);
            out.setVisible(true);
        }
    }

    private static final class CylindricalWheelPolicy extends SpatialPolicyBase {
        private final float mRadiusPx;
        private final float mMaxArcDeg;
        private final float mMinScale;
        private final boolean mAutoRadius;
        private final boolean mBackFaceFade;

        CylindricalWheelPolicy(
                final float radiusPx,
                final boolean autoRadius,
                final float maxArcDeg,
                final float minScale,
                final boolean backFaceFade,
                final float camMult) {
            super(camMult, 0f);
            mRadiusPx = radiusPx;
            mAutoRadius = autoRadius;
            mMaxArcDeg = maxArcDeg;
            mMinScale = minScale;
            mBackFaceFade = backFaceFade;
        }

        @Override
        public void evaluateRaw(
                final int pos,
                final float p,
                final float dist,
                final float vp,
                final float item,
                final boolean v,
                final boolean rm,
                @NonNull final MotionTransform3D out) {
            evaluateRawWithContext(pos, p, dist, vp, item, v, rm, false, 1f, out);
        }

        @Override
        public void evaluateRawWithContext(
                final int pos,
                final float p,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean rev,
                final float density,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) return;
            final float radius;
            if (mAutoRadius) {
                final float validVp = posOr(viewportExtentPx, 0f);
                final float base =
                        validVp > 0f
                                ? validVp * CYLINDER_AUTO_RADIUS_VIEWPORT_FRACTION
                                : DEFAULT_CYLINDER_FALLBACK_RADIUS_DP * safeDensity(density);
                radius = Math.max(base, posOr(itemExtentPx, 0f) * CYLINDER_AUTO_RADIUS_ITEM_FACTOR);
            } else {
                radius = mRadiusPx;
            }
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final double thetaRad = safeCenterDist / (double) radius;
            out.setCameraDistanceMultiplier(mCamMult);
            if (Math.abs(thetaRad) >= Math.min(HALF_PI, Math.toRadians(mMaxArcDeg))) {
                cull(out, -1f);
                return;
            }
            final double cosTheta = Math.cos(thetaRad);
            final float translation = (float) (radius * Math.sin(thetaRad)) - safeCenterDist;
            final float scale = mMinScale + ((1f - mMinScale) * (float) Math.max(0.0, cosTheta));
            final float thetaDeg = (float) Math.toDegrees(thetaRad);
            if (vertical) {
                out.setTranslationY(translation);
                out.setRotationX(-thetaDeg);
            } else {
                out.setTranslationX(translation);
                out.setRotationY(thetaDeg);
            }
            out.setScaleX(scale);
            out.setScaleY(scale);
            out.setAlpha(mBackFaceFade ? Math.max(0f, (float) cosTheta) : 1f);
            out.setZOrder((float) cosTheta);
            out.setDimAlpha((float) (1.0 - cosTheta) * CYLINDER_MAX_DIM);
            out.setVisible(true);
        }
    }

    private static final class CardCubePolicy extends SpatialPolicyBase {
        CardCubePolicy(final float camMult, final float maxDim) {
            super(camMult, maxDim);
        }

        @Override
        public void evaluateRaw(
                final int pos,
                final float p,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) return;
            final float maxExtent = Math.max(posOr(itemExtentPx, 0f), posOr(viewportExtentPx, 0f));
            final float t =
                    (Float.isFinite(centerDistancePx) ? centerDistancePx : 0f)
                            / (maxExtent > 0f ? maxExtent : 1f);
            final float absT = Math.abs(t);
            out.setCameraDistanceMultiplier(mCamMult);
            if (absT >= 1f) {
                cull(out, -1f);
                return;
            }
            if (vertical) {
                if (t > 0f) out.setPivotFractionY(0f);
                else if (t < 0f) out.setPivotFractionY(1f);
                out.setRotationX(-t * 90f);
            } else {
                if (t > 0f) out.setPivotFractionX(0f);
                else if (t < 0f) out.setPivotFractionX(1f);
                out.setRotationY(t * 90f);
            }
            out.setDimAlpha(absT * mMaxDim);
            out.setZOrder(1f - absT);
            out.setVisible(true);
        }
    }

    private static final class BookFlipPolicy extends SpatialPolicyBase {
        BookFlipPolicy(final float camMult, final float maxDim) {
            super(camMult, maxDim);
        }

        @Override
        public void evaluateRaw(
                final int pos,
                final float p,
                final float dist,
                final float vp,
                final float item,
                final boolean v,
                final boolean rm,
                @NonNull final MotionTransform3D out) {
            evaluateRawWithContext(pos, p, dist, vp, item, v, rm, false, 1f, out);
        }

        @Override
        public void evaluateRawWithContext(
                final int pos,
                final float p,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean axisReversed,
                final float density,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) return;
            final float denom = posOr(itemExtentPx, posOr(viewportExtentPx, 1f));
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float logicalT =
                    axisReversed ? (-safeCenterDist / denom) : (safeCenterDist / denom);
            out.setCameraDistanceMultiplier(mCamMult);
            if (logicalT <= 0f) {
                final float flip = Math.max(0f, Math.min(1f, -logicalT));
                if (flip >= 0.5f) {
                    cull(out, -1f);
                    return;
                }
                if (vertical) {
                    out.setPivotFractionY(axisReversed ? 1f : 0f);
                    out.setTranslationY(-safeCenterDist);
                    out.setRotationX((axisReversed ? -1f : 1f) * flip * 180f);
                } else {
                    out.setPivotFractionX(axisReversed ? 1f : 0f);
                    out.setTranslationX(-safeCenterDist);
                    out.setRotationY((axisReversed ? 1f : -1f) * flip * 180f);
                }
                out.setZOrder(2f - flip);
                out.setDimAlpha(flip * mMaxDim * 0.5f);
                out.setVisible(true);
            } else {
                final float u = Math.max(0f, Math.min(1f, logicalT));
                if (u >= 1f) {
                    cull(out, -1f);
                    return;
                }
                if (vertical) out.setTranslationY(-safeCenterDist);
                else out.setTranslationX(-safeCenterDist);
                out.setZOrder(1f - u);
                out.setDimAlpha(u * mMaxDim);
                out.setVisible(true);
            }
        }
    }

    private static final class AccordionFoldPolicy extends SpatialPolicyBase {
        AccordionFoldPolicy(final float camMult, final float maxDim) {
            super(camMult, maxDim);
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float p,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) return;
            final float denom =
                    Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f
                            ? viewportExtentPx * 0.5f
                            : 1f;
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float absP = Math.abs(ItemMotionPose.clampProgress(safeCenterDist / denom));
            final boolean even = (itemPosition & 1) == 0;
            final float foldDeg = absP * ACCORDION_MAX_FOLD_DEG;
            final float extent = posOr(itemExtentPx, denom);
            final float foreshorten = (float) ((1.0 - Math.cos(Math.toRadians(foldDeg))) * extent);
            final float pull =
                    even && safeCenterDist < 0f
                            ? foreshorten
                            : (!even && safeCenterDist > 0f ? -foreshorten : 0f);
            if (vertical) {
                out.setPivotFractionY(even ? 0f : 1f);
                out.setRotationX(even ? -foldDeg : foldDeg);
                out.setTranslationY(pull);
            } else {
                out.setPivotFractionX(even ? 0f : 1f);
                out.setRotationY(even ? foldDeg : -foldDeg);
                out.setTranslationX(pull);
            }
            out.setDimAlpha(absP * mMaxDim);
            out.setZOrder(1f - absP);
            out.setCameraDistanceMultiplier(mCamMult);
            out.setVisible(true);
        }
    }

    private static final class HelixDepthWheelPolicy extends SpatialPolicyBase {
        private final float mTwistDeg;
        private final float mDepthScale;
        private final float mRadialOffsetPx;
        private final boolean mAutoDensity;

        HelixDepthWheelPolicy(
                final float twistDeg,
                final float depthScale,
                final float radialOffsetPx,
                final boolean autoDensity,
                final float camMult) {
            super(camMult, 0f);
            mTwistDeg = twistDeg;
            mDepthScale = depthScale;
            mRadialOffsetPx = radialOffsetPx;
            mAutoDensity = autoDensity;
        }

        @Override
        public void evaluateRaw(
                final int pos,
                final float p,
                final float dist,
                final float vp,
                final float item,
                final boolean v,
                final boolean rm,
                @NonNull final MotionTransform3D out) {
            evaluateRawWithContext(pos, p, dist, vp, item, v, rm, false, 1f, out);
        }

        @Override
        public void evaluateRawWithContext(
                final int pos,
                final float normalizedProgress,
                final float dist,
                final float vp,
                final float item,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean rev,
                final float density,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) return;
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            final float absP = Math.abs(p);
            final float effectiveRadial =
                    mAutoDensity ? mRadialOffsetPx * safeDensity(density) : mRadialOffsetPx;
            final float crossArc = (float) Math.sin(p * HALF_PI) * effectiveRadial;
            final float focus = (float) Math.cos(absP * HALF_PI);
            final float scale = mDepthScale + ((1f - mDepthScale) * focus);
            final float twist = -p * mTwistDeg;
            final float roll = p * (mTwistDeg * 0.45f);
            if (vertical) {
                out.setTranslationX(crossArc);
                out.setRotationX(-twist);
                out.setRotationY(twist * 0.5f);
                out.setRotationZ(roll);
            } else {
                out.setTranslationY(crossArc);
                out.setRotationX(-twist * 0.5f);
                out.setRotationY(twist);
                out.setRotationZ(roll);
            }
            out.setScaleX(scale);
            out.setScaleY(scale);
            out.setAlpha(0.55f + (0.45f * focus));
            out.setZOrder(1f - absP);
            out.setDimAlpha(absP * HELIX_MAX_DIM);
            out.setSpecularIntensity(Math.max(0f, 1f - (2f * absP)) * HELIX_SPECULAR_PEAK);
            out.setCameraDistanceMultiplier(mCamMult);
            out.setVisible(true);
        }
    }

    private static final class CardDeckStackPolicy extends SpatialPolicyBase {
        private final int mVisibleDepth;
        private final float mScaleStep;
        private final float mOffsetStepPx;
        private final float mFanRotDeg;
        private final boolean mAutoDensity;

        CardDeckStackPolicy(
                final int visibleDepth,
                final float scaleStep,
                final float offsetStepPx,
                final boolean autoDensity,
                final float fanRotDeg) {
            super(DEFAULT_CAMERA_MULTIPLIER, 0f);
            mVisibleDepth = visibleDepth;
            mScaleStep = scaleStep;
            mOffsetStepPx = offsetStepPx;
            mAutoDensity = autoDensity;
            mFanRotDeg = fanRotDeg;
        }

        @Override
        public void evaluateRaw(
                final int pos,
                final float p,
                final float dist,
                final float vp,
                final float item,
                final boolean v,
                final boolean rm,
                @NonNull final MotionTransform3D out) {
            evaluateRawWithContext(pos, p, dist, vp, item, v, rm, false, 1f, out);
        }

        @Override
        public void evaluateRawWithContext(
                final int pos,
                final float p,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean axisReversed,
                final float density,
                @NonNull final MotionTransform3D out) {
            out.reset();
            final float stepExtent = posOr(itemExtentPx, posOr(viewportExtentPx, 1f));
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float signedDepth =
                    (axisReversed ? -safeCenterDist : safeCenterDist) / stepExtent;
            if (reducedMotion) {
                out.setZOrder(Math.max(0f, (float) mVisibleDepth - Math.abs(signedDepth)));
                return;
            }
            if (signedDepth < 0f) {
                final float peel = Math.min(1f, -signedDepth);
                if (peel >= 1f) {
                    cull(out, (float) mVisibleDepth + 2f);
                    return;
                }
                out.setRotationZ((axisReversed ? 1f : -1f) * peel * DECK_PEEL_ROTATION_DEG);
                out.setAlpha(1f - peel);
                out.setZOrder((float) mVisibleDepth + 1f + peel);
                out.setVisible(true);
            } else {
                if (signedDepth >= (float) mVisibleDepth) {
                    cull(out, -1f);
                    return;
                }
                final float effectiveStep =
                        mAutoDensity ? mOffsetStepPx * safeDensity(density) : mOffsetStepPx;
                final float scale = Math.max(MIN_DECK_SCALE, 1f - (signedDepth * mScaleStep));
                final float stackDir = axisReversed ? -1f : 1f;
                final float peek =
                        (signedDepth * effectiveStep) + (0.5f * stepExtent * (1f - scale));
                final float shift = -safeCenterDist + (stackDir * peek);
                final float depthFrac = signedDepth / (float) mVisibleDepth;
                if (vertical) out.setTranslationY(shift);
                else out.setTranslationX(shift);
                out.setScaleX(scale);
                out.setScaleY(scale);
                out.setRotationZ(stackDir * signedDepth * mFanRotDeg);
                out.setAlpha(1f - (depthFrac * DECK_MAX_ALPHA_REDUCTION));
                out.setZOrder((float) mVisibleDepth - signedDepth);
                out.setDimAlpha(depthFrac * DECK_MAX_DIM);
                out.setVisible(true);
            }
        }
    }
}
