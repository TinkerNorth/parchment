// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;

/**
 * Built-in bounded {@link ItemMotionPolicy} presets for curved arc paths, 3D cover-flow carousels,
 * and stacked card decks.
 *
 * <p>Every preset cuts cleanly to neutral identity transforms when {@link
 * ItemMotionPose#isReducedMotion()} is {@code true} and restores all modified view properties
 * inside {@link ItemMotionPolicy#reset(View)}.
 */
public final class CardTransformPresets {
    private static final float MAX_CAMERA_DISTANCE_DENSITY = 8000f;
    private static final float STACK_ELEVATION_STEP = 4f;
    private static final float COVER_FLOW_CENTER_ELEVATION = 12f;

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
}
