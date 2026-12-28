// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewParent;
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
    private static final float LEGACY_COVER_FLOW_CAMERA_BASE_DP = 2400f;
    private static final float MIN_CAMERA_CLEARANCE_FACTOR = 4f;
    private static final float CAMERA_DISTANCE_EPSILON = 1e-2f;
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
     * neighbors oppositely around the cross axis (Y when horizontal, X when vertical) up to {@code
     * maxRotationYDeg}, scales down toward {@code minScale}, fades toward {@code minAlpha}, applies
     * density-squared perspective camera distance, and elevates the centered card in front.
     *
     * @param maxRotationYDeg nonnegative maximum cross-axis tilt in degrees
     * @param minScale minimum scale in {@code (0, 1]} at {@code |progress| == 1}
     * @param minAlpha minimum alpha in {@code [0, 1]} at {@code |progress| == 1}
     * @param cameraDistanceMultiplier positive perspective camera-distance multiplier applied with
     *     squared display density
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
     * Creates an orientation-aware true 3D cover-flow {@link SpatialMotionPolicy} with monotonic
     * inward foreshortening and overlap pull, automatic Z-order ({@code 1 - |p|}), depth dimming,
     * and focal specular sheen.
     *
     * @param maxRotationDeg nonnegative maximum tilt angle in degrees around the cross axis
     * @param minScale minimum scale in {@code (0, 1]} at {@code |progress| == 1}
     * @param minAlpha minimum alpha in {@code [0, 1]} at {@code |progress| == 1}
     * @param overlapCompressionFraction nonnegative overlap pull fraction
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
     * a convex drum of radius {@code radiusPx} using arc-length angle {@code theta = centerDistance
     * / radiusPx}, scaling across the full {@code [minScale, 1]} range by {@code cos(theta)},
     * sorting by {@code cos(theta)}, and culling back-facing cards past {@code min(90,
     * maxArcDegrees)} degrees.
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
     * Creates a spine-hinged 3D book page-flip {@link SpatialMotionPolicy} anchoring active leaves
     * at center, lifting the outgoing leaf around its leading spine (RTL- and orientation-aware)
     * with automatic back-face culling past {@code 90} degrees while revealing the flat incoming
     * leaf underneath.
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
     * density-scaled radial arc offset, and perspective distance.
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
                twistDegrees, depthScale, radialOffsetPx, false, cameraDistanceMultiplier);
    }

    /**
     * Creates an in-place anchor-collapsed 3D card deck stack {@link SpatialMotionPolicy} with
     * default depth, progressive scaling, density-scaled stack offset, and fan angle.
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
     * Creates an in-place anchor-collapsed 3D card deck stack {@link SpatialMotionPolicy} where
     * trailing cards collapse behind the front card with shrinkage-compensated step peeks,
     * progressive scaling, fan tilt, RTL mirroring, and depth Z-ordering, while the leading card
     * peels smoothly off the front of the deck.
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
        return new CardDeckStackPolicy(
                visibleDepth, scaleStep, offsetStepPx, false, fanRotationDeg);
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

    private static float safeDensity(final float density) {
        return Float.isFinite(density) && density > 1f ? density : 1f;
    }

    private static boolean resolveAxisReversed(
            @NonNull final View itemView, final boolean vertical) {
        final ViewParent parent = itemView.getParent();
        if (parent instanceof AbstractAdapterView<?, ?>) {
            final LayoutManager<?> layout = ((AbstractAdapterView<?, ?>) parent).sceneLayout();
            return layout != null && layout.getScrollDirectionManager().reversed();
        }
        return !vertical && itemView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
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
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.isVertical(),
                    pose.isReducedMotion());
        }

        @Override
        public void applyRaw(
                @NonNull final View itemView,
                final float normalizedProgress,
                final float centerDistancePx,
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
            final float rotation = (vertical ? -progress : progress) * mMaxRotationDeg;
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
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.isVertical(),
                    pose.isReducedMotion());
        }

        @Override
        public void applyRaw(
                @NonNull final View itemView,
                final float normalizedProgress,
                final float centerDistancePx,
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
            final double safeDensity = safeDensity(ItemMotionPose.displayDensity(itemView));
            double cameraDistanceDouble =
                    (double) LEGACY_COVER_FLOW_CAMERA_BASE_DP
                            * safeDensity
                            * safeDensity
                            * (double) mCameraDistanceMultiplier;
            final float maxExtent = Math.max(itemView.getWidth(), itemView.getHeight());
            if (maxExtent > 0f) {
                final double minClearanceDistance =
                        (double) MIN_CAMERA_CLEARANCE_FACTOR * (double) maxExtent * safeDensity;
                if (!Double.isFinite(minClearanceDistance)) {
                    cameraDistanceDouble = Float.MAX_VALUE;
                } else if (cameraDistanceDouble < minClearanceDistance) {
                    cameraDistanceDouble = minClearanceDistance;
                }
            }
            final float cameraDistance =
                    MotionTransform3D.clampFinitePositive(cameraDistanceDouble);
            if (Float.isFinite(cameraDistance)
                    && Math.abs(itemView.getCameraDistance() - cameraDistance)
                            > CAMERA_DISTANCE_EPSILON) {
                itemView.setCameraDistance(cameraDistance);
            }
            itemView.setTranslationX(0f);
            itemView.setTranslationY(0f);
            itemView.setRotation(0f);
            if (vertical) {
                itemView.setRotationX(progress * mMaxRotationYDeg);
                itemView.setRotationY(0f);
            } else {
                itemView.setRotationX(0f);
                itemView.setRotationY(-progress * mMaxRotationYDeg);
            }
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
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.isVertical(),
                    pose.isReducedMotion());
        }

        @Override
        public void applyRaw(
                @NonNull final View itemView,
                final float normalizedProgress,
                final float centerDistancePx,
                final boolean vertical,
                final boolean reducedMotion) {
            if (reducedMotion) {
                ItemMotionPolicy.resetTransformProperties(itemView);
                return;
            }
            final boolean axisReversed = resolveAxisReversed(itemView, vertical);
            final float progress = ItemMotionPose.clampProgress(normalizedProgress);
            final float logicalProgress = axisReversed ? -progress : progress;
            final float depth = Math.max(0f, logicalProgress) * mVisibleDepth;
            final float boundedDepth = Math.min(depth, (float) mVisibleDepth);
            final float scale = Math.max(0.5f, 1f - (boundedDepth * mScaleStep));
            final float offset = boundedDepth * mOffsetStepPx;
            final float depthRatio = boundedDepth / (float) mVisibleDepth;
            final float alpha = Math.max(0f, 1f - (depthRatio * depthRatio));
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
                itemView.setTranslationY(axisReversed ? offset : -offset);
            } else {
                itemView.setTranslationX(axisReversed ? offset : -offset);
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
            final boolean axisReversed = resolveAxisReversed(itemView, pose.isVertical());
            final float density = ItemMotionPose.displayDensity(itemView);
            evaluateRawWithContext(
                    pose.getPosition(),
                    pose.getNormalizedProgress(),
                    pose.getCenterDistancePx(),
                    pose.getViewportExtentPx(),
                    itemExtent,
                    pose.isVertical(),
                    pose.isReducedMotion(),
                    axisReversed,
                    density,
                    out);
            out.applyToView(itemView, density);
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
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float extent = resolveExtent(itemExtentPx, viewportExtentPx);
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float halfViewport;
            final float p;
            if (Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f) {
                halfViewport = viewportExtentPx * 0.5f;
                final float clampedCenterDist =
                        Math.max(-halfViewport, Math.min(halfViewport, safeCenterDist));
                p = clampedCenterDist / halfViewport;
            } else {
                halfViewport = extent > 0f ? extent : 1f;
                p = ItemMotionPose.clampProgress(normalizedProgress);
            }
            final float absP = Math.abs(p);
            final float angleDeg = p * mMaxRotationDeg;
            final double thetaRad = Math.toRadians(Math.abs(angleDeg));
            final float cosTheta = (float) Math.cos(thetaRad);
            final float scale = 1f - ((1f - mMinScale) * absP);
            final float alpha = 1f - ((1f - mMinAlpha) * absP);

            final float halfExtent = extent * 0.5f;
            final float rawPullMag =
                    ((1f - (scale * cosTheta)) + (mOverlapCompressionFraction * absP)) * halfExtent;
            final double maxThetaRad = Math.toRadians(mMaxRotationDeg);
            final double sinMax = maxThetaRad >= HALF_PI ? 1.0 : Math.sin(maxThetaRad);
            final float maxSlopePerUnitP =
                    ((1f - mMinScale)
                                    + (float) (maxThetaRad * sinMax)
                                    + mOverlapCompressionFraction)
                            * halfExtent;
            final float maxAllowedSlope = COVER_FLOW_MAX_PULL_SLOPE_RATIO * halfViewport;
            final float pullScale =
                    maxSlopePerUnitP > maxAllowedSlope && maxSlopePerUnitP > 0f
                            ? maxAllowedSlope / maxSlopePerUnitP
                            : 1f;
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
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            evaluateRawWithContext(
                    itemPosition,
                    normalizedProgress,
                    centerDistancePx,
                    viewportExtentPx,
                    itemExtentPx,
                    vertical,
                    reducedMotion,
                    false,
                    1f,
                    out);
        }

        @Override
        public void evaluateRawWithContext(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean axisReversed,
                final float density,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float safeDensity = safeDensity(density);
            final float radius;
            if (mAutoRadius) {
                final float validViewport =
                        Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f
                                ? viewportExtentPx
                                : 0f;
                final float validItem =
                        Float.isFinite(itemExtentPx) && itemExtentPx > 0f ? itemExtentPx : 0f;
                if (validViewport > 0f) {
                    radius =
                            Math.max(
                                    validViewport * CYLINDER_AUTO_RADIUS_VIEWPORT_FRACTION,
                                    validItem * CYLINDER_AUTO_RADIUS_ITEM_FACTOR);
                } else {
                    radius =
                            Math.max(
                                    DEFAULT_CYLINDER_FALLBACK_RADIUS_DP * safeDensity,
                                    validItem * CYLINDER_AUTO_RADIUS_ITEM_FACTOR);
                }
            } else {
                radius = mRadiusPx;
            }
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final double thetaRad = safeCenterDist / (double) radius;
            final double maxVisibleRad = Math.min(HALF_PI, Math.toRadians(mMaxArcDegrees));
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            if (Math.abs(thetaRad) >= maxVisibleRad) {
                out.setVisible(false);
                out.setAlpha(0f);
                out.setZOrder(-1f);
                return;
            }
            final double cosTheta = Math.cos(thetaRad);
            final float translation = (float) (radius * Math.sin(thetaRad)) - safeCenterDist;
            final float depth = (float) Math.max(0.0, cosTheta);
            final float scale = mMinScale + ((1f - mMinScale) * depth);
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
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float validItem =
                    Float.isFinite(itemExtentPx) && itemExtentPx > 0f ? itemExtentPx : 0f;
            final float validViewport =
                    Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f
                            ? viewportExtentPx
                            : 0f;
            final float maxExtent = Math.max(validItem, validViewport);
            final float denom = maxExtent > 0f ? maxExtent : 1f;
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float t = safeCenterDist / denom;
            final float absT = Math.abs(t);
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            if (absT >= 1f) {
                out.setVisible(false);
                out.setAlpha(0f);
                out.setZOrder(-1f);
                return;
            }
            if (vertical) {
                if (t > 0f) {
                    out.setPivotFractionY(0f);
                } else if (t < 0f) {
                    out.setPivotFractionY(1f);
                }
                out.setRotationX(-t * 90f);
            } else {
                if (t > 0f) {
                    out.setPivotFractionX(0f);
                } else if (t < 0f) {
                    out.setPivotFractionX(1f);
                }
                out.setRotationY(t * 90f);
            }
            out.setDimAlpha(absT * mMaxDimAlpha);
            out.setZOrder(1f - absT);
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
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            evaluateRawWithContext(
                    itemPosition,
                    normalizedProgress,
                    centerDistancePx,
                    viewportExtentPx,
                    itemExtentPx,
                    vertical,
                    reducedMotion,
                    false,
                    1f,
                    out);
        }

        @Override
        public void evaluateRawWithContext(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean axisReversed,
                final float density,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float denom =
                    Float.isFinite(itemExtentPx) && itemExtentPx > 0f
                            ? itemExtentPx
                            : (Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f
                                    ? viewportExtentPx
                                    : 1f);
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float logicalT =
                    axisReversed ? (-safeCenterDist / denom) : (safeCenterDist / denom);
            out.setCameraDistanceMultiplier(mCameraDistanceMultiplier);
            if (logicalT <= 0f) {
                final float flip = Math.max(0f, Math.min(1f, -logicalT));
                if (flip >= 0.5f) {
                    out.setVisible(false);
                    out.setAlpha(0f);
                    out.setZOrder(-1f);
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
                out.setDimAlpha(flip * mMaxDimAlpha * 0.5f);
                out.setVisible(true);
            } else {
                final float u = Math.max(0f, Math.min(1f, logicalT));
                if (u >= 1f) {
                    out.setVisible(false);
                    out.setAlpha(0f);
                    out.setZOrder(-1f);
                    return;
                }
                if (vertical) {
                    out.setTranslationY(-safeCenterDist);
                } else {
                    out.setTranslationX(-safeCenterDist);
                }
                out.setZOrder(1f - u);
                out.setDimAlpha(u * mMaxDimAlpha);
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
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float denom =
                    Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f
                            ? viewportExtentPx * 0.5f
                            : 1f;
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float p = ItemMotionPose.clampProgress(safeCenterDist / denom);
            final float absP = Math.abs(p);
            final boolean even = (itemPosition & 1) == 0;
            final float foldDeg = absP * ACCORDION_MAX_FOLD_DEG;
            final double foldRad = Math.toRadians(foldDeg);
            final float extent =
                    Float.isFinite(itemExtentPx) && itemExtentPx > 0f ? itemExtentPx : denom;
            final float foreshorten = (float) ((1.0 - Math.cos(foldRad)) * extent);
            final float pull;
            if (even && safeCenterDist < 0f) {
                pull = foreshorten;
            } else if (!even && safeCenterDist > 0f) {
                pull = -foreshorten;
            } else {
                pull = 0f;
            }

            if (vertical) {
                out.setPivotFractionY(even ? 0f : 1f);
                out.setRotationX(even ? -foldDeg : foldDeg);
                out.setTranslationY(pull);
            } else {
                out.setPivotFractionX(even ? 0f : 1f);
                out.setRotationY(even ? foldDeg : -foldDeg);
                out.setTranslationX(pull);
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
        private final boolean mAutoDensityOffset;
        private final float mCameraDistanceMultiplier;

        HelixDepthWheelPolicy(
                final float twistDegrees,
                final float depthScale,
                final float radialOffsetPx,
                final boolean autoDensityOffset,
                final float cameraDistanceMultiplier) {
            mTwistDegrees = twistDegrees;
            mDepthScale = depthScale;
            mRadialOffsetPx = radialOffsetPx;
            mAutoDensityOffset = autoDensityOffset;
            mCameraDistanceMultiplier = cameraDistanceMultiplier;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            evaluateRawWithContext(
                    itemPosition,
                    normalizedProgress,
                    centerDistancePx,
                    viewportExtentPx,
                    itemExtentPx,
                    vertical,
                    reducedMotion,
                    false,
                    1f,
                    out);
        }

        @Override
        public void evaluateRawWithContext(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean axisReversed,
                final float density,
                @NonNull final MotionTransform3D out) {
            out.reset();
            if (reducedMotion) {
                return;
            }
            final float p = ItemMotionPose.clampProgress(normalizedProgress);
            final float absP = Math.abs(p);
            final float effectiveRadialOffset =
                    mAutoDensityOffset ? mRadialOffsetPx * safeDensity(density) : mRadialOffsetPx;
            final float crossArc = (float) Math.sin(p * HALF_PI) * effectiveRadialOffset;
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
                out.setRotationX(-twist * 0.5f);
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
        private final boolean mAutoDensityOffset;
        private final float mFanRotationDeg;

        CardDeckStackPolicy(
                final int visibleDepth,
                final float scaleStep,
                final float offsetStepPx,
                final boolean autoDensityOffset,
                final float fanRotationDeg) {
            mVisibleDepth = visibleDepth;
            mScaleStep = scaleStep;
            mOffsetStepPx = offsetStepPx;
            mAutoDensityOffset = autoDensityOffset;
            mFanRotationDeg = fanRotationDeg;
        }

        @Override
        public void evaluateRaw(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                @NonNull final MotionTransform3D out) {
            evaluateRawWithContext(
                    itemPosition,
                    normalizedProgress,
                    centerDistancePx,
                    viewportExtentPx,
                    itemExtentPx,
                    vertical,
                    reducedMotion,
                    false,
                    1f,
                    out);
        }

        @Override
        public void evaluateRawWithContext(
                final int itemPosition,
                final float normalizedProgress,
                final float centerDistancePx,
                final float viewportExtentPx,
                final float itemExtentPx,
                final boolean vertical,
                final boolean reducedMotion,
                final boolean axisReversed,
                final float density,
                @NonNull final MotionTransform3D out) {
            out.reset();
            final float stepExtent =
                    Float.isFinite(itemExtentPx) && itemExtentPx > 0f
                            ? itemExtentPx
                            : (Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f
                                    ? viewportExtentPx
                                    : 1f);
            final float safeCenterDist = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
            final float logicalDist = axisReversed ? -safeCenterDist : safeCenterDist;
            final float signedDepth = logicalDist / stepExtent;
            if (reducedMotion) {
                out.setZOrder(Math.max(0f, (float) mVisibleDepth - Math.abs(signedDepth)));
                return;
            }
            if (signedDepth < 0f) {
                final float peel = Math.min(1f, -signedDepth);
                if (peel >= 1f) {
                    out.setVisible(false);
                    out.setAlpha(0f);
                    out.setZOrder((float) mVisibleDepth + 2f);
                    return;
                }
                out.setRotationZ((axisReversed ? 1f : -1f) * peel * DECK_PEEL_ROTATION_DEG);
                out.setAlpha(1f - peel);
                out.setZOrder((float) mVisibleDepth + 1f + peel);
                out.setVisible(true);
            } else {
                if (signedDepth >= (float) mVisibleDepth) {
                    out.setVisible(false);
                    out.setAlpha(0f);
                    out.setZOrder(-1f);
                    return;
                }
                final float effectiveOffsetStep =
                        mAutoDensityOffset ? mOffsetStepPx * safeDensity(density) : mOffsetStepPx;
                final float scale = Math.max(MIN_DECK_SCALE, 1f - (signedDepth * mScaleStep));
                final float stackDirection = axisReversed ? -1f : 1f;
                final float peekDisplacement =
                        (signedDepth * effectiveOffsetStep) + (0.5f * stepExtent * (1f - scale));
                final float anchorShift = -safeCenterDist + (stackDirection * peekDisplacement);
                final float depthFraction = signedDepth / (float) mVisibleDepth;

                if (vertical) {
                    out.setTranslationY(anchorShift);
                } else {
                    out.setTranslationX(anchorShift);
                }
                out.setScaleX(scale);
                out.setScaleY(scale);
                out.setRotationZ(stackDirection * signedDepth * mFanRotationDeg);
                out.setAlpha(1f - (depthFraction * DECK_MAX_ALPHA_REDUCTION));
                out.setZOrder((float) mVisibleDepth - signedDepth);
                out.setDimAlpha(depthFraction * DECK_MAX_DIM);
                out.setVisible(true);
            }
        }
    }
}
