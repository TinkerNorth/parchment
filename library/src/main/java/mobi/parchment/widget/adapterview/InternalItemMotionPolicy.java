// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;

/**
 * Package-private zero-allocation fast path for built-in {@link ItemMotionPolicy} presets invoked
 * directly by {@link AbstractAdapterView} without allocating per-child {@link ItemMotionPose}
 * snapshots.
 */
abstract class InternalItemMotionPolicy implements ItemMotionPolicy {
    private static final float LEGACY_COVER_FLOW_CAMERA_BASE_DP = 2400f;
    private static final float MIN_CAMERA_CLEARANCE_FACTOR = 4f;
    private static final float CAMERA_DISTANCE_EPSILON = 1e-2f;
    private static final float STACK_ELEVATION_STEP = 4f;
    private static final float COVER_FLOW_CENTER_ELEVATION = 12f;

    @Override
    public final void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
        applyRaw(
                itemView,
                pose.getNormalizedProgress(),
                pose.getCenterDistancePx(),
                pose.isVertical(),
                pose.isReducedMotion());
    }

    @Override
    public final void reset(@NonNull final View itemView) {
        ItemMotionPolicy.resetTransformProperties(itemView);
    }

    abstract void applyRaw(
            @NonNull View itemView,
            float normalizedProgress,
            float centerDistancePx,
            boolean vertical,
            boolean reducedMotion);

    static final class ArcTablePolicy extends InternalItemMotionPolicy {
        private final float mArcRadiusPx;
        private final float mMaxRotationDeg;

        ArcTablePolicy(final float arcRadiusPx, final float maxRotationDeg) {
            mArcRadiusPx = arcRadiusPx;
            mMaxRotationDeg = maxRotationDeg;
        }

        @Override
        void applyRaw(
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
    }

    static final class CoverFlowPolicy extends InternalItemMotionPolicy {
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
        void applyRaw(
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
            final double safeDensity =
                    CardTransformPresets.safeDensity(ItemMotionPose.displayDensity(itemView));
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
    }

    static final class StackedCardsPolicy extends InternalItemMotionPolicy {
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
        void applyRaw(
                @NonNull final View itemView,
                final float normalizedProgress,
                final float centerDistancePx,
                final boolean vertical,
                final boolean reducedMotion) {
            if (reducedMotion) {
                ItemMotionPolicy.resetTransformProperties(itemView);
                return;
            }
            final boolean axisReversed =
                    AbstractAdapterView.isParentAxisReversed(itemView, vertical);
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
    }
}
