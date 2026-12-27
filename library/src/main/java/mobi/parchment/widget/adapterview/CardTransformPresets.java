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
 *
 * <p>Every preset cuts cleanly to neutral identity transforms when {@link
 * ItemMotionPose#isReducedMotion()} is {@code true} and restores all modified view properties
 * inside {@link ItemMotionPolicy#reset(View)}.
 */
public final class CardTransformPresets {
    private static final float MAX_CAMERA_DISTANCE_DENSITY = 8000f;
    private static final float STACK_ELEVATION_STEP = 4f;
    private static final float COVER_FLOW_CENTER_ELEVATION = 12f;
    private static final double HALF_PI = Math.PI * 0.5;
    private static final float DEFAULT_CAMERA_MULTIPLIER =
            MotionTransform3D.DEFAULT_CAMERA_DISTANCE_MULTIPLIER;
    private static final float DEFAULT_COVER_FLOW_3D_ROTATION_DEG = 42f;
    private static final float DEFAULT_COVER_FLOW_3D_MIN_SCALE = 0.78f;
    private static final float DEFAULT_COVER_FLOW_3D_MIN_ALPHA = 0.65f;
    private static final float DEFAULT_COVER_FLOW_3D_OVERLAP = 0.45f;
    private static final float DEFAULT_COVER_FLOW_3D_DIM = 0.32f;
    private static final float COVER_FLOW_SPECULAR_PEAK = 0.14f;
    private static final float DEFAULT_CYLINDER_ARC_DEG = 110f;
    private static final float DEFAULT_CYLINDER_MIN_SCALE = 0.72f;
    private static final float DEFAULT_CYLINDER_FALLBACK_RADIUS_PX = 360f;
    private static final float CYLINDER_AUTO_RADIUS_FRACTION = 0.6f;
    private static final float CYLINDER_MAX_DIM = 0.35f;
    private static final float DEFAULT_CUBE_DIM = 0.4f;
    private static final float DEFAULT_BOOK_FLIP_DIM = 0.35f;
    private static final float DEFAULT_ACCORDION_DIM = 0.35f;
    private static final float ACCORDION_MAX_FOLD_DEG = 65f;
    private static final float DEFAULT_HELIX_TWIST_DEG = 28f;
    private static final float DEFAULT_HELIX_DEPTH_SCALE = 0.78f;
    private static final float DEFAULT_HELIX_RADIAL_OFFSET_PX = 48f;
    private static final float HELIX_MAX_DIM = 0.24f;
    private static final float HELIX_SPECULAR_PEAK = 0.12f;
    private static final int DEFAULT_DECK_VISIBLE_DEPTH = 4;
    private static final float DEFAULT_DECK_SCALE_STEP = 0.06f;
    private static final float DEFAULT_DECK_OFFSET_STEP_PX = 22f;
    private static final float DEFAULT_DECK_FAN_ROTATION_DEG = 2.5f;

    private CardTransformPresets() {}

    /**
     * Creates a curved arc-path motion policy offsetting items perpendicular to the scroll axis
     * along a circle of radius {@code arcRadiusPx} and rotating tangentially up to {@code
     * maxRotationDeg}.
     *
     * <p>Non-positive radii fall back cleanly to neutral identity transforms.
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
        return new ArcTablePolicy(arcRadiusPx, maxRotationDeg);
    }

    /**
     * Creates a 3D cover-flow motion policy that centers the active item at scale {@code 1}, tilts
     * neighbors oppositely around the Y axis up to {@code maxRotationYDeg}, scales down toward
     * {@code minScale}, fades toward {@code minAlpha}, and elevates the centered card in front.
     *
     * @param maxRotationYDeg nonnegative maximum Y-axis tilt in degrees
     * @param minScale minimum scale in {@code (0, 1]} at {@code |progress| == 1}
     * @param minAlpha minimum alpha in {@code [0, 1]} at {@code |progress| == 1}
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier applied with
     *     display density
     * @return reusable cover-flow {@link ItemMotionPolicy}
     */
    @NonNull
    public static ItemMotionPolicy coverFlow(
            final float maxRotationYDeg,
            final float minScale,
            final float minAlpha,
            final float cameraDistanceMultiplier) {
        if (!Float.isFinite(maxRotationYDeg) || maxRotationYDeg < 0f) {
            throw new IllegalArgumentException("maxRotationYDeg must be finite and nonnegative");
        }
        if (!Float.isFinite(minScale) || minScale <= 0f || minScale > 1f) {
            throw new IllegalArgumentException("minScale must be in (0, 1]");
        }
        if (!Float.isFinite(minAlpha) || minAlpha < 0f || minAlpha > 1f) {
            throw new IllegalArgumentException("minAlpha must be in [0, 1]");
        }
        if (!Float.isFinite(cameraDistanceMultiplier) || cameraDistanceMultiplier <= 0f) {
            throw new IllegalArgumentException("cameraDistanceMultiplier must be positive");
        }
        return new CoverFlowPolicy(maxRotationYDeg, minScale, minAlpha, cameraDistanceMultiplier);
    }

    /**
     * Creates a stacked card deck policy limiting visible depth to {@code visibleDepth}, scaling
     * deeper cards down by {@code scaleStep} per depth level, and offsetting them by {@code
     * offsetStepPx}.
     *
     * @param visibleDepth positive number of stacked cards visible in depth
     * @param scaleStep scale reduction per depth step in {@code [0, 0.5]}
     * @param offsetStepPx nonnegative translation offset in pixels per depth step
     * @return reusable stacked-cards {@link ItemMotionPolicy}
     */
    @NonNull
    public static ItemMotionPolicy stackedCards(
            final int visibleDepth, final float scaleStep, final float offsetStepPx) {
        if (visibleDepth < 1) {
            throw new IllegalArgumentException("visibleDepth must be at least 1");
        }
        if (!Float.isFinite(scaleStep) || scaleStep < 0f || scaleStep > 0.5f) {
            throw new IllegalArgumentException("scaleStep must be in [0, 0.5]");
        }
        if (!Float.isFinite(offsetStepPx) || offsetStepPx < 0f) {
            throw new IllegalArgumentException("offsetStepPx must be finite and nonnegative");
        }
        return new StackedCardsPolicy(visibleDepth, scaleStep, offsetStepPx);
    }

    /**
     * Creates an orientation-aware true 3D cover-flow {@link SpatialMotionPolicy} with default
     * perspective, inward trigonometric pull, automatic Z-ordering, depth dimming, and focal
     * specular sheen.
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
     * Creates an orientation-aware true 3D cover-flow {@link SpatialMotionPolicy} with inward
     * trigonometric pull ({@code -sign(p) * (1 - cos(theta)) * itemExtent * overlapCompression}),
     * automatic Z-order ({@code 1 - |p|}), depth dimming, and focal specular sheen.
     *
     * @param maxRotationDeg nonnegative maximum tilt angle in degrees around the cross axis
     * @param minScale minimum scale in {@code (0, 1]} at {@code |progress| == 1}
     * @param minAlpha minimum alpha in {@code [0, 1]} at {@code |progress| == 1}
     * @param overlapCompressionFraction nonnegative trigonometric overlap pull fraction
     * @param maxDimAlpha maximum depth-dimming scrim opacity in {@code [0, 1]}
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @return reusable 3D cover-flow {@link SpatialMotionPolicy}
     * @throws IllegalArgumentException if any parameter is non-finite or outside its valid domain
     */
    @NonNull
    public static SpatialMotionPolicy coverFlow3D(
            final float maxRotationDeg,
            final float minScale,
            final float minAlpha,
            final float overlapCompressionFraction,
            final float maxDimAlpha,
            final float cameraDistanceMultiplier) {
        if (!Float.isFinite(maxRotationDeg) || maxRotationDeg < 0f) {
            throw new IllegalArgumentException("maxRotationDeg must be finite and nonnegative");
        }
        if (!Float.isFinite(minScale) || minScale <= 0f || minScale > 1f) {
            throw new IllegalArgumentException("minScale must be in (0, 1]");
        }
        if (!Float.isFinite(minAlpha) || minAlpha < 0f || minAlpha > 1f) {
            throw new IllegalArgumentException("minAlpha must be in [0, 1]");
        }
        if (!Float.isFinite(overlapCompressionFraction) || overlapCompressionFraction < 0f) {
            throw new IllegalArgumentException(
                    "overlapCompressionFraction must be finite and nonnegative");
        }
        validateUnitRange(maxDimAlpha, "maxDimAlpha");
        validatePositiveMultiplier(cameraDistanceMultiplier);
        return new CoverFlow3DPolicy(
                maxRotationDeg,
                minScale,
                minAlpha,
                overlapCompressionFraction,
                maxDimAlpha,
                cameraDistanceMultiplier);
    }

    /**
     * Creates a true circular 3D cylindrical wheel {@link SpatialMotionPolicy} that auto-scales its
     * cylinder radius to the viewport extent and performs automatic back-face culling past {@code
     * 90} degrees.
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
     * Creates a true circular 3D cylindrical wheel {@link SpatialMotionPolicy} placing items along
     * a cylinder of radius {@code radiusPx}, tilting tangentially by {@code -theta}, scaling by
     * cylindrical depth, sorting by {@code cos(theta)}, and culling back-facing cards whenever
     * {@code |theta| > pi/2}.
     *
     * @param radiusPx positive cylinder radius in pixels
     * @param maxArcDegrees maximum half-arc angle in degrees within {@code (0, 180]}
     * @param minScale minimum scale in {@code (0, 1]}
     * @param backFaceFade {@code true} to fade opacity smoothly with {@code cos(theta)} toward the
     *     horizon, {@code false} to keep front-facing cards opaque
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @return reusable cylindrical-wheel {@link SpatialMotionPolicy}
     * @throws IllegalArgumentException if any parameter is non-finite or outside its valid domain
     */
    @NonNull
    public static SpatialMotionPolicy cylindricalWheel(
            final float radiusPx,
            final float maxArcDegrees,
            final float minScale,
            final boolean backFaceFade,
            final float cameraDistanceMultiplier) {
        if (!Float.isFinite(radiusPx) || radiusPx <= 0f) {
            throw new IllegalArgumentException("radiusPx must be finite and positive");
        }
        if (!Float.isFinite(maxArcDegrees) || maxArcDegrees <= 0f || maxArcDegrees > 180f) {
            throw new IllegalArgumentException("maxArcDegrees must be in (0, 180]");
        }
        if (!Float.isFinite(minScale) || minScale <= 0f || minScale > 1f) {
            throw new IllegalArgumentException("minScale must be in (0, 1]");
        }
        validatePositiveMultiplier(cameraDistanceMultiplier);
        return new CylindricalWheelPolicy(
                radiusPx, false, maxArcDegrees, minScale, backFaceFade, cameraDistanceMultiplier);
    }

    /**
     * Creates an edge-pivoted 90-degree 3D cube {@link SpatialMotionPolicy} with default
     * perspective and depth dimming.
     *
     * @return reusable 3D card-cube {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy cardCube() {
        return cardCube(DEFAULT_CAMERA_MULTIPLIER, DEFAULT_CUBE_DIM);
    }

    /**
     * Creates an edge-pivoted 90-degree 3D cube {@link SpatialMotionPolicy} with zero seam gaps,
     * hinge pivots on the shared inner edges, depth dimming, and frontmost Z-ordering.
     *
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @param maxDimAlpha maximum depth-dimming scrim opacity in {@code [0, 1]}
     * @return reusable 3D card-cube {@link SpatialMotionPolicy}
     * @throws IllegalArgumentException if any parameter is non-finite or outside its valid domain
     */
    @NonNull
    public static SpatialMotionPolicy cardCube(
            final float cameraDistanceMultiplier, final float maxDimAlpha) {
        validatePositiveMultiplier(cameraDistanceMultiplier);
        validateUnitRange(maxDimAlpha, "maxDimAlpha");
        return new CardCubePolicy(cameraDistanceMultiplier, maxDimAlpha);
    }

    /**
     * Creates a spine-hinged 3D book page-flip {@link SpatialMotionPolicy} with default perspective
     * and depth dimming.
     *
     * @return reusable book-flip {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy bookFlip() {
        return bookFlip(DEFAULT_CAMERA_MULTIPLIER, DEFAULT_BOOK_FLIP_DIM);
    }

    /**
     * Creates a spine-hinged 3D book page-flip {@link SpatialMotionPolicy} pivoting on the leading
     * spine edge ({@code pivotFraction = 0f}), rotating {@code -clamp(p, 0, 1) * 180} degrees with
     * anchor collapse and automatic back-face culling past {@code 90} degrees.
     *
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @param maxDimAlpha maximum depth-dimming scrim opacity in {@code [0, 1]}
     * @return reusable book-flip {@link SpatialMotionPolicy}
     * @throws IllegalArgumentException if any parameter is non-finite or outside its valid domain
     */
    @NonNull
    public static SpatialMotionPolicy bookFlip(
            final float cameraDistanceMultiplier, final float maxDimAlpha) {
        validatePositiveMultiplier(cameraDistanceMultiplier);
        validateUnitRange(maxDimAlpha, "maxDimAlpha");
        return new BookFlipPolicy(cameraDistanceMultiplier, maxDimAlpha);
    }

    /**
     * Creates an alternating V-fold accordion {@link SpatialMotionPolicy} with default perspective
     * and crease dimming.
     *
     * @return reusable accordion-fold {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy accordionFold() {
        return accordionFold(DEFAULT_CAMERA_MULTIPLIER, DEFAULT_ACCORDION_DIM);
    }

    /**
     * Creates an alternating V-fold accordion {@link SpatialMotionPolicy} hinging even panels on
     * {@code pivotFraction = 0f} and odd panels on {@code pivotFraction = 1f} with opposing
     * rotations up to {@code +-65} degrees and inward trigonometric compression so folded creases
     * meet cleanly.
     *
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @param maxDimAlpha maximum crease-dimming scrim opacity in {@code [0, 1]}
     * @return reusable accordion-fold {@link SpatialMotionPolicy}
     * @throws IllegalArgumentException if any parameter is non-finite or outside its valid domain
     */
    @NonNull
    public static SpatialMotionPolicy accordionFold(
            final float cameraDistanceMultiplier, final float maxDimAlpha) {
        validatePositiveMultiplier(cameraDistanceMultiplier);
        validateUnitRange(maxDimAlpha, "maxDimAlpha");
        return new AccordionFoldPolicy(cameraDistanceMultiplier, maxDimAlpha);
    }

    /**
     * Creates a helical depth-wheel {@link SpatialMotionPolicy} with default twist, focal scale,
     * radial arc offset, and perspective distance.
     *
     * @return reusable helix depth-wheel {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy helixDepthWheel() {
        return helixDepthWheel(
                DEFAULT_HELIX_TWIST_DEG,
                DEFAULT_HELIX_DEPTH_SCALE,
                DEFAULT_HELIX_RADIAL_OFFSET_PX,
                DEFAULT_CAMERA_MULTIPLIER);
    }

    /**
     * Creates a helical depth-wheel {@link SpatialMotionPolicy} combining a sinusoidal cross-axis
     * arc ({@code sin(p * pi/2) * radialOffsetPx}), focal magnification toward {@code 1f}, radial
     * 3D tilt, and automatic front-to-back Z-ordering ({@code 1 - |p|}).
     *
     * @param twistDegrees nonnegative maximum helical twist angle in degrees
     * @param depthScale minimum depth scale in {@code (0, 1]} at {@code |progress| == 1}
     * @param radialOffsetPx nonnegative maximum cross-axis helical offset in pixels
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier
     * @return reusable helix depth-wheel {@link SpatialMotionPolicy}
     * @throws IllegalArgumentException if any parameter is non-finite or outside its valid domain
     */
    @NonNull
    public static SpatialMotionPolicy helixDepthWheel(
            final float twistDegrees,
            final float depthScale,
            final float radialOffsetPx,
            final float cameraDistanceMultiplier) {
        if (!Float.isFinite(twistDegrees) || twistDegrees < 0f) {
            throw new IllegalArgumentException("twistDegrees must be finite and nonnegative");
        }
        if (!Float.isFinite(depthScale) || depthScale <= 0f || depthScale > 1f) {
            throw new IllegalArgumentException("depthScale must be in (0, 1]");
        }
        if (!Float.isFinite(radialOffsetPx) || radialOffsetPx < 0f) {
            throw new IllegalArgumentException("radialOffsetPx must be finite and nonnegative");
        }
        validatePositiveMultiplier(cameraDistanceMultiplier);
        return new HelixDepthWheelPolicy(
                twistDegrees, depthScale, radialOffsetPx, cameraDistanceMultiplier);
    }

    /**
     * Creates an in-place anchor-collapsed 3D card deck stack {@link SpatialMotionPolicy} with
     * default depth, progressive scaling, stack offset, and fan angle.
     *
     * @return reusable card-deck-stack {@link SpatialMotionPolicy}
     */
    @NonNull
    public static SpatialMotionPolicy cardDeckStack() {
        return cardDeckStack(
                DEFAULT_DECK_VISIBLE_DEPTH,
                DEFAULT_DECK_SCALE_STEP,
                DEFAULT_DECK_OFFSET_STEP_PX,
                DEFAULT_DECK_FAN_ROTATION_DEG);
    }

    /**
     * Creates an in-place anchor-collapsed 3D card deck stack {@link SpatialMotionPolicy} where
     * cards at {@code progress >= 0} collapse behind the front card ({@code translation =
     * -centerDistancePx + depth * offsetStepPx}) with progressive scaling, fan tilt, and depth
     * Z-ordering, while cards at {@code progress < 0} peel cleanly off the leading edge.
     *
     * @param visibleDepth positive number of stacked cards visible in depth
     * @param scaleStep scale reduction per depth step in {@code [0, 0.5]}
     * @param offsetStepPx nonnegative translation offset in pixels per depth step
     * @param fanRotationDeg finite progressive Z-rotation fan angle in degrees per depth step
     * @return reusable card-deck-stack {@link SpatialMotionPolicy}
     * @throws IllegalArgumentException if any parameter is non-finite or outside its valid domain
     */
    @NonNull
    public static SpatialMotionPolicy cardDeckStack(
            final int visibleDepth,
            final float scaleStep,
            final float offsetStepPx,
            final float fanRotationDeg) {
        if (visibleDepth < 1) {
            throw new IllegalArgumentException("visibleDepth must be at least 1");
        }
        if (!Float.isFinite(scaleStep) || scaleStep < 0f || scaleStep > 0.5f) {
            throw new IllegalArgumentException("scaleStep must be in [0, 0.5]");
        }
        if (!Float.isFinite(offsetStepPx) || offsetStepPx < 0f) {
            throw new IllegalArgumentException("offsetStepPx must be finite and nonnegative");
        }
        if (!Float.isFinite(fanRotationDeg)) {
            throw new IllegalArgumentException("fanRotationDeg must be finite");
        }
        return new CardDeckStackPolicy(visibleDepth, scaleStep, offsetStepPx, fanRotationDeg);
    }

    private static void validatePositiveMultiplier(final float cameraDistanceMultiplier) {
        if (!Float.isFinite(cameraDistanceMultiplier) || cameraDistanceMultiplier <= 0f) {
            throw new IllegalArgumentException("cameraDistanceMultiplier must be positive");
        }
    }

    private static void validateUnitRange(final float value, final String name) {
        if (!Float.isFinite(value) || value < 0f || value > 1f) {
            throw new IllegalArgumentException(name + " must be in [0, 1]");
        }
    }

    private static float resolveExtent(final float itemExtentPx, final float viewportExtentPx) {
        if (Float.isFinite(itemExtentPx) && itemExtentPx > 0f) {
            return itemExtentPx;
        }
        if (Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f) {
            return viewportExtentPx * 0.5f;
        }
        return 0f;
    }

    private static double clampDouble(final double value, final double min, final double max) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static final class ArcTablePolicy implements InternalItemMotionPolicy {
        private final float mArcRadiusPx;
        private final float mMaxRotationDeg;

        ArcTablePolicy(final float arcRadiusPx, final float maxRotationDeg) {
            mArcRadiusPx = arcRadiusPx;
            mMaxRotationDeg = maxRotationDeg;
        }

        @Override
        public void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
            applyRaw(
                    itemView,
                    pose.getPosition(),
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.getViewportExtentPx(),
                    0f,
                    pose.isVertical(),
                    pose.isReducedMotion());
        }

        @Override
        public void applyRaw(
                @NonNull final View itemView,
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion) {
            if (reducedMotion || mArcRadiusPx <= 0f) {
                ItemMotionPolicy.resetTransformProperties(itemView);
                return;
            }
            final float progress = ItemMotionPose.clampProgress(normalizedProgress);
            final double radius = mArcRadiusPx;
            final double safeDistance =
                    Float.isFinite(centerDistancePx) ? Math.abs((double) centerDistancePx) : 0.0;
            final double clampedDist = Math.min(safeDistance, radius * 0.95);
            final double radicand = Math.max(0.0, (radius - clampedDist) * (radius + clampedDist));
            final double denom = radius + Math.sqrt(radicand);
            final double sagittaDouble = denom > 0.0 ? (clampedDist * clampedDist) / denom : 0.0;
            final float sagitta = Double.isFinite(sagittaDouble) ? (float) sagittaDouble : 0f;
            final float rotation = progress * mMaxRotationDeg;
            itemView.setScaleX(1f);
            itemView.setScaleY(1f);
            itemView.setAlpha(1f);
            itemView.setRotationX(0f);
            itemView.setRotationY(0f);
            itemView.setTranslationZ(0f);
            if (vertical) {
                itemView.setTranslationX(sagitta);
                itemView.setTranslationY(0f);
            } else {
                itemView.setTranslationX(0f);
                itemView.setTranslationY(sagitta);
            }
            itemView.setRotation(rotation);
        }

        @Override
        public void reset(@NonNull final View itemView) {
            ItemMotionPolicy.resetTransformProperties(itemView);
        }
    }

    private static final class CoverFlowPolicy implements InternalItemMotionPolicy {
        private final float mMaxRotationYDeg;
        private final float mMinScale;
        private final float mMinAlpha;
        private final float mCameraDistanceMultiplier;

        CoverFlowPolicy(
                final float maxRotationYDeg,
                final float minScale,
                final float minAlpha,
                final float cameraDistanceMultiplier) {
            mMaxRotationYDeg = maxRotationYDeg;
            mMinScale = minScale;
            mMinAlpha = minAlpha;
            mCameraDistanceMultiplier = cameraDistanceMultiplier;
        }

        @Override
        public void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
            applyRaw(
                    itemView,
                    pose.getPosition(),
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.getViewportExtentPx(),
                    0f,
                    pose.isVertical(),
                    pose.isReducedMotion());
        }

        @Override
        public void applyRaw(
                @NonNull final View itemView,
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion) {
            if (reducedMotion) {
                ItemMotionPolicy.resetTransformProperties(itemView);
                return;
            }
            final float progress = ItemMotionPose.clampProgress(normalizedProgress);
            final float absProgress = Math.abs(progress);
            final float scale = 1f - ((1f - mMinScale) * absProgress);
            final float alpha = 1f - ((1f - mMinAlpha) * absProgress);
            final float rotationY = -progress * mMaxRotationYDeg;
            final float density = ItemMotionPose.displayDensity(itemView);
            final float cameraDistance =
                    mCameraDistanceMultiplier * MAX_CAMERA_DISTANCE_DENSITY * Math.max(1f, density);
            if (Float.isFinite(cameraDistance)
                    && Float.compare(itemView.getCameraDistance(), cameraDistance) != 0) {
                itemView.setCameraDistance(cameraDistance);
            }
            itemView.setTranslationX(0f);
            itemView.setTranslationY(0f);
            itemView.setRotation(0f);
            itemView.setRotationX(0f);
            itemView.setRotationY(rotationY);
            itemView.setScaleX(scale);
            itemView.setScaleY(scale);
            itemView.setAlpha(alpha);
            itemView.setTranslationZ((1f - absProgress) * COVER_FLOW_CENTER_ELEVATION);
        }

        @Override
        public void reset(@NonNull final View itemView) {
            ItemMotionPolicy.resetTransformProperties(itemView);
        }
    }

    private static final class StackedCardsPolicy implements InternalItemMotionPolicy {
        private final int mVisibleDepth;
        private final float mScaleStep;
        private final float mOffsetStepPx;

        StackedCardsPolicy(
                final int visibleDepth, final float scaleStep, final float offsetStepPx) {
            mVisibleDepth = visibleDepth;
            mScaleStep = scaleStep;
            mOffsetStepPx = offsetStepPx;
        }

        @Override
        public void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
            applyRaw(
                    itemView,
                    pose.getPosition(),
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.getViewportExtentPx(),
                    0f,
                    pose.isVertical(),
                    pose.isReducedMotion());
        }

        @Override
        public void applyRaw(
                @NonNull final View itemView,
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion) {
            if (reducedMotion) {
                ItemMotionPolicy.resetTransformProperties(itemView);
                return;
            }
            final float progress = ItemMotionPose.clampProgress(normalizedProgress);
            final float depth = Math.max(0f, progress) * mVisibleDepth;
            final float boundedDepth = Math.min(depth, (float) mVisibleDepth);
            final float scale = Math.max(0.5f, 1f - (boundedDepth * mScaleStep));
            final float offset = boundedDepth * mOffsetStepPx;
            final float alpha = Math.max(0f, 1f - (boundedDepth / (float) mVisibleDepth));
            final float absDepth =
                    Math.min(Math.abs(progress) * mVisibleDepth, (float) mVisibleDepth);
            final float zOrder = Math.max(0f, (mVisibleDepth - absDepth) * STACK_ELEVATION_STEP);
            itemView.setRotation(0f);
            itemView.setRotationX(0f);
            itemView.setRotationY(0f);
            itemView.setScaleX(scale);
            itemView.setScaleY(scale);
            itemView.setAlpha(alpha);
            itemView.setTranslationZ(zOrder);
            if (vertical) {
                itemView.setTranslationX(0f);
                itemView.setTranslationY(-offset);
            } else {
                itemView.setTranslationX(-offset);
                itemView.setTranslationY(0f);
            }
        }

        @Override
        public void reset(@NonNull final View itemView) {
            ItemMotionPolicy.resetTransformProperties(itemView);
        }
    }

    private abstract static class SpatialPolicyBase
            implements SpatialMotionPolicy, MotionTransform3D.InternalSpatialEvaluator {

        @Override
        public final void evaluate(
                @NonNull final ItemMotionPose pose, @NonNull final MotionTransform3D out) {
            Objects.requireNonNull(pose, "pose");
            Objects.requireNonNull(out, "out");
            final float fallbackExtent = pose.getViewportExtentPx() * 0.5f;
            evaluateRaw(
                    pose.getPosition(),
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.getViewportExtentPx(),
                    fallbackExtent,
                    pose.getScrollVelocityPxPerSecond(),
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
            evaluateRaw(
                    pose.getPosition(),
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.getViewportExtentPx(),
                    itemExtent,
                    pose.getScrollVelocityPxPerSecond(),
                    pose.isVertical(),
                    pose.isReducedMotion(),
                    out);
            out.applyToView(itemView, ItemMotionPose.displayDensity(itemView));
            MotionTransform3D.applyStandaloneVisibility(itemView, out.isVisible());
        }
    }

    private static final class CoverFlow3DPolicy extends SpatialPolicyBase {
        private final float mMaxRotationDeg;
        private final float mMinScale;
        private final float mMinAlpha;
        private final float mOverlapCompressionFraction;
        private final float mMaxDimAlpha;
        private final float mCameraDistanceMultiplier;

        CoverFlow3DPolicy(
                final float maxRotationDeg,
                final float minScale,
                final float minAlpha,
                final float overlapCompressionFraction,
                final float maxDimAlpha,
                final float cameraDistanceMultiplier) {
            mMaxRotationDeg = maxRotationDeg;
            mMinScale = minScale;
            mMinAlpha = minAlpha;
            mOverlapCompressionFraction = overlapCompressionFraction;
            mMaxDimAlpha = maxDimAlpha;
            mCameraDistanceMultiplier = cameraDistanceMultiplier;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final float scrollVelocityPxPerSecond,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            final float absP = Math.abs(p);
            final float angleDeg = p * mMaxRotationDeg;
            final double thetaRad = Math.toRadians(Math.abs(angleDeg));
            final float extent = resolveExtent(itemExtentPx, viewportExtentPx);
            final float pull =
                    -Math.signum(p)
                            * (float) (1.0 - Math.cos(thetaRad))
                            * extent
                            * mOverlapCompressionFraction;
            final float scale = 1f - ((1f - mMinScale) * absP);
            final float alpha = 1f - ((1f - mMinAlpha) * absP);

            if (vertical) {
                out.setRotationX(angleDeg);
                out.setTranslationY(pull);
            } else {
                out.setRotationY(-angleDeg);
                out.setTranslationX(pull);
            }
            out.setScaleX(scale);
            out.setScaleY(scale);
            out.setAlpha(alpha);
            out.setZOrder(1f - absP);
            out.setDimAlpha(absP * mMaxDimAlpha);
            out.setSpecularIntensity(Math.max(0f, 1f - (2f * absP)) * COVER_FLOW_SPECULAR_PEAK);
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            out.setVisible(true);
        }
    }

    private static final class CylindricalWheelPolicy extends SpatialPolicyBase {
        private final float mRadiusPx;
        private final boolean mAutoRadius;
        private final float mMaxArcDegrees;
        private final float mMinScale;
        private final boolean mBackFaceFade;
        private final float mCameraDistanceMultiplier;

        CylindricalWheelPolicy(
                final float radiusPx,
                final boolean autoRadius,
                final float maxArcDegrees,
                final float minScale,
                final boolean backFaceFade,
                final float cameraDistanceMultiplier) {
            mRadiusPx = radiusPx;
            mAutoRadius = autoRadius;
            mMaxArcDegrees = maxArcDegrees;
            mMinScale = minScale;
            mBackFaceFade = backFaceFade;
            mCameraDistanceMultiplier = cameraDistanceMultiplier;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final float scrollVelocityPxPerSecond,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            final double maxArcRad = Math.toRadians(mMaxArcDegrees);
            final double theta = clampDouble(p * maxArcRad, -Math.PI, Math.PI);
            final double absTheta = Math.abs(theta);
            final double cosTheta = Math.cos(theta);
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            out.setZOrder((float) cosTheta);
            if (absTheta > HALF_PI) {
                out.setVisible(false);
                out.setAlpha(0f);
                return;
            }
            final float radius;
            if (mAutoRadius) {
                radius =
                        Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f
                                ? viewportExtentPx * CYLINDER_AUTO_RADIUS_FRACTION
                                : DEFAULT_CYLINDER_FALLBACK_RADIUS_PX;
            } else {
                radius = mRadiusPx;
            }
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float translation = (float) (radius * Math.sin(theta)) - safeCenterDist;
            final float depth = (float) ((1.0 + cosTheta) * 0.5);
            final float scale = mMinScale + ((1f - mMinScale) * depth);
            final float rotationDeg = (float) -Math.toDegrees(theta);

            if (vertical) {
                out.setTranslationY(translation);
                out.setRotationX(rotationDeg);
            } else {
                out.setTranslationX(translation);
                out.setRotationY(rotationDeg);
            }
            out.setScaleX(scale);
            out.setScaleY(scale);
            out.setAlpha(mBackFaceFade ? Math.max(0f, (float) cosTheta) : 1f);
            out.setDimAlpha((float) (1.0 - cosTheta) * CYLINDER_MAX_DIM);
            out.setVisible(true);
        }
    }

    private static final class CardCubePolicy extends SpatialPolicyBase {
        private final float mCameraDistanceMultiplier;
        private final float mMaxDimAlpha;

        CardCubePolicy(final float cameraDistanceMultiplier, final float maxDimAlpha) {
            mCameraDistanceMultiplier = cameraDistanceMultiplier;
            mMaxDimAlpha = maxDimAlpha;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final float scrollVelocityPxPerSecond,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            final float absP = Math.abs(p);
            if (vertical) {
                if (p > 0f) {
                    out.setPivotFractionY(0f);
                } else if (p < 0f) {
                    out.setPivotFractionY(1f);
                }
                out.setRotationX(-p * 90f);
            } else {
                if (p > 0f) {
                    out.setPivotFractionX(0f);
                } else if (p < 0f) {
                    out.setPivotFractionX(1f);
                }
                out.setRotationY(p * 90f);
            }
            out.setDimAlpha(absP * mMaxDimAlpha);
            out.setZOrder(1f - absP);
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            out.setVisible(true);
        }
    }

    private static final class BookFlipPolicy extends SpatialPolicyBase {
        private final float mCameraDistanceMultiplier;
        private final float mMaxDimAlpha;

        BookFlipPolicy(final float cameraDistanceMultiplier, final float maxDimAlpha) {
            mCameraDistanceMultiplier = cameraDistanceMultiplier;
            mMaxDimAlpha = maxDimAlpha;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final float scrollVelocityPxPerSecond,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float flip = Math.max(0f, Math.min(1f, p));
            final float angleDeg = -flip * 180f;

            if (vertical) {
                out.setPivotFractionY(0f);
                if (p > 0f) {
                    out.setTranslationY(-safeCenterDist);
                }
                out.setRotationX(angleDeg);
            } else {
                out.setPivotFractionX(0f);
                if (p > 0f) {
                    out.setTranslationX(-safeCenterDist);
                }
                out.setRotationY(angleDeg);
            }
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            if (p > 0f) {
                out.setZOrder(1f - flip);
                if (Math.abs(angleDeg) > 90f) {
                    out.setVisible(false);
                    out.setAlpha(0f);
                } else {
                    out.setVisible(true);
                    out.setDimAlpha(Math.min(1f, flip * 2f) * mMaxDimAlpha);
                }
            } else {
                final float absP = Math.abs(p);
                out.setZOrder(1f - absP);
                out.setDimAlpha(absP * mMaxDimAlpha);
                out.setVisible(true);
            }
        }
    }

    private static final class AccordionFoldPolicy extends SpatialPolicyBase {
        private final float mCameraDistanceMultiplier;
        private final float mMaxDimAlpha;

        AccordionFoldPolicy(final float cameraDistanceMultiplier, final float maxDimAlpha) {
            mCameraDistanceMultiplier = cameraDistanceMultiplier;
            mMaxDimAlpha = maxDimAlpha;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final float scrollVelocityPxPerSecond,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            final float absP = Math.abs(p);
            final boolean even = itemPosition >= 0 ? (itemPosition & 1) == 0 : p >= 0f;
            final float foldDeg = absP * ACCORDION_MAX_FOLD_DEG;
            final float signedFold = even ? foldDeg : -foldDeg;
            final double thetaRad = Math.toRadians(foldDeg);
            final float extent = resolveExtent(itemExtentPx, viewportExtentPx);
            final float compressionMag = (float) (1.0 - Math.cos(thetaRad)) * extent * 0.5f;
            final float compression = p < 0f ? compressionMag : -compressionMag;

            if (vertical) {
                out.setPivotFractionY(even ? 0f : 1f);
                out.setRotationX(signedFold);
                out.setTranslationY(compression);
            } else {
                out.setPivotFractionX(even ? 0f : 1f);
                out.setRotationY(signedFold);
                out.setTranslationX(compression);
            }
            out.setDimAlpha(absP * mMaxDimAlpha);
            out.setZOrder(1f - absP);
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            out.setVisible(true);
        }
    }

    private static final class HelixDepthWheelPolicy extends SpatialPolicyBase {
        private final float mTwistDegrees;
        private final float mDepthScale;
        private final float mRadialOffsetPx;
        private final float mCameraDistanceMultiplier;

        HelixDepthWheelPolicy(
                final float twistDegrees,
                final float depthScale,
                final float radialOffsetPx,
                final float cameraDistanceMultiplier) {
            mTwistDegrees = twistDegrees;
            mDepthScale = depthScale;
            mRadialOffsetPx = radialOffsetPx;
            mCameraDistanceMultiplier = cameraDistanceMultiplier;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final float scrollVelocityPxPerSecond,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            final float absP = Math.abs(p);
            final float crossArc = (float) Math.sin(p * HALF_PI) * mRadialOffsetPx;
            final float focus = (float) Math.cos(absP * HALF_PI);
            final float scale = mDepthScale + ((1f - mDepthScale) * focus);
            final float alpha = 0.55f + (0.45f * focus);
            final float twist = -p * mTwistDegrees;
            final float roll = p * (mTwistDegrees * 0.45f);

            if (vertical) {
                out.setTranslationX(crossArc);
                out.setRotationX(-twist);
                out.setRotationY(twist * 0.5f);
                out.setRotationZ(roll);
            } else {
                out.setTranslationY(crossArc);
                out.setRotationY(twist);
                out.setRotationZ(roll);
            }
            out.setScaleX(scale);
            out.setScaleY(scale);
            out.setAlpha(alpha);
            out.setZOrder(1f - absP);
            out.setDimAlpha(absP * HELIX_MAX_DIM);
            out.setSpecularIntensity(Math.max(0f, 1f - (2f * absP)) * HELIX_SPECULAR_PEAK);
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            out.setVisible(true);
        }
    }

    private static final class CardDeckStackPolicy extends SpatialPolicyBase {
        private final int mVisibleDepth;
        private final float mScaleStep;
        private final float mOffsetStepPx;
        private final float mFanRotationDeg;

        CardDeckStackPolicy(
                final int visibleDepth,
                final float scaleStep,
                final float offsetStepPx,
                final float fanRotationDeg) {
            mVisibleDepth = visibleDepth;
            mScaleStep = scaleStep;
            mOffsetStepPx = offsetStepPx;
            mFanRotationDeg = fanRotationDeg;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final float scrollVelocityPxPerSecond,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            if (reducedMotion) {
                out.setZOrder(Math.max(0f, mVisibleDepth - (Math.abs(p) * mVisibleDepth)));
                return;
            }
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            if (p >= 0f) {
                final float depth = p * mVisibleDepth;
                final float clampedDepth = Math.min(depth, (float) mVisibleDepth);
                final float anchorCollapse = -safeCenterDist + (clampedDepth * mOffsetStepPx);
                final float scale = Math.max(0.25f, 1f - (clampedDepth * mScaleStep));
                final float alpha = Math.max(0f, 1f - (clampedDepth / (float) mVisibleDepth));
                final float zOrder = (float) mVisibleDepth - clampedDepth;
                final float fanRot = clampedDepth * mFanRotationDeg;

                if (vertical) {
                    out.setTranslationY(anchorCollapse);
                } else {
                    out.setTranslationX(anchorCollapse);
                }
                out.setScaleX(scale);
                out.setScaleY(scale);
                out.setRotationZ(fanRot);
                out.setAlpha(alpha);
                out.setZOrder(zOrder);
                out.setDimAlpha(Math.min(0.45f, (clampedDepth / (float) mVisibleDepth) * 0.35f));
                out.setVisible(depth < (float) mVisibleDepth);
            } else {
                final float peel = Math.abs(p);
                final float peelTilt = Math.max(6f, Math.abs(mFanRotationDeg) * 2f);
                out.setRotationZ(-peel * peelTilt);
                out.setAlpha(Math.max(0f, 1f - (peel * 0.85f)));
                out.setZOrder((float) mVisibleDepth + peel);
                out.setVisible(peel < 1f);
            }
        }
    }
}
