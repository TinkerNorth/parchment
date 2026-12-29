// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Build;
import android.view.View;
import androidx.annotation.NonNull;
import java.util.Objects;
import java.util.WeakHashMap;

/**
 * Reusable mutable 3D transform output container populated by {@link SpatialMotionPolicy} without
 * per-frame heap allocations.
 *
 * <p>Call {@link #reset()} before evaluating a child pose to restore neutral identity defaults.
 * Perspective camera distance scales with the square of display density ({@code 480f * Math.max(1f,
 * density)^2 * cameraDistanceMultiplier}) so perspective depth stays invariant across screen
 * densities, where the default multiplier is {@link #DEFAULT_CAMERA_DISTANCE_MULTIPLIER}.
 */
public final class MotionTransform3D {
    /** Baseline Android perspective distance in density-independent pixels ({@code 1280f}). */
    public static final float BASE_CAMERA_DISTANCE_DP = 1280f;

    /** Default perspective camera-distance multiplier ({@code 8f}). */
    public static final float DEFAULT_CAMERA_DISTANCE_MULTIPLIER = 8f;

    private static final float CAMERA_DISTANCE_BASE_DP = 480f;
    private static final float MIN_CAMERA_CLEARANCE_FACTOR = 4f;
    private static final float CAMERA_DISTANCE_EPSILON = 1e-2f;
    private static final float DEFAULT_PIVOT_FRACTION = 0.5f;

    private static final WeakHashMap<View, Boolean> STANDALONE_HIDDEN_VIEWS = new WeakHashMap<>();

    private float mTranslationX;
    private float mTranslationY;
    private float mScaleX;
    private float mScaleY;
    private float mRotationX;
    private float mRotationY;
    private float mRotationZ;
    private float mPivotFractionX;
    private float mPivotFractionY;
    private float mAlpha;
    private float mZOrder;
    private float mCameraDistanceMultiplier;
    private float mDimAlpha;
    private float mSpecularIntensity;
    private boolean mVisible;

    /** Creates a new {@code MotionTransform3D} initialized to neutral identity defaults. */
    public MotionTransform3D() {
        reset();
    }

    /** Restores all fields to their neutral identity defaults. */
    public void reset() {
        mTranslationX = 0f;
        mTranslationY = 0f;
        mScaleX = 1f;
        mScaleY = 1f;
        mRotationX = 0f;
        mRotationY = 0f;
        mRotationZ = 0f;
        mPivotFractionX = DEFAULT_PIVOT_FRACTION;
        mPivotFractionY = DEFAULT_PIVOT_FRACTION;
        mAlpha = 1f;
        mZOrder = 0f;
        mCameraDistanceMultiplier = DEFAULT_CAMERA_DISTANCE_MULTIPLIER;
        mDimAlpha = 0f;
        mSpecularIntensity = 0f;
        mVisible = true;
    }

    /**
     * Copies all transform fields from {@code other} into this instance.
     *
     * @param other source transform to copy from
     * @throws NullPointerException if {@code other} is {@code null}
     */
    public void copyFrom(@NonNull final MotionTransform3D other) {
        Objects.requireNonNull(other, "other");
        mTranslationX = other.mTranslationX;
        mTranslationY = other.mTranslationY;
        mScaleX = other.mScaleX;
        mScaleY = other.mScaleY;
        mRotationX = other.mRotationX;
        mRotationY = other.mRotationY;
        mRotationZ = other.mRotationZ;
        mPivotFractionX = other.mPivotFractionX;
        mPivotFractionY = other.mPivotFractionY;
        mAlpha = other.mAlpha;
        mZOrder = other.mZOrder;
        mCameraDistanceMultiplier = other.mCameraDistanceMultiplier;
        mDimAlpha = other.mDimAlpha;
        mSpecularIntensity = other.mSpecularIntensity;
        mVisible = other.mVisible;
    }

    /**
     * Returns the horizontal translation in pixels.
     *
     * @return horizontal translation in pixels
     */
    public float getTranslationX() {
        return mTranslationX;
    }

    /**
     * Sets the horizontal translation in pixels. Non-finite values default to {@code 0f}.
     *
     * @param translationX horizontal translation in pixels
     */
    public void setTranslationX(final float translationX) {
        mTranslationX = sanitizeFinite(translationX, 0f);
    }

    /**
     * Returns the vertical translation in pixels.
     *
     * @return vertical translation in pixels
     */
    public float getTranslationY() {
        return mTranslationY;
    }

    /**
     * Sets the vertical translation in pixels. Non-finite values default to {@code 0f}.
     *
     * @param translationY vertical translation in pixels
     */
    public void setTranslationY(final float translationY) {
        mTranslationY = sanitizeFinite(translationY, 0f);
    }

    /**
     * Returns the horizontal scale factor.
     *
     * @return horizontal scale factor
     */
    public float getScaleX() {
        return mScaleX;
    }

    /**
     * Sets the horizontal scale factor. Non-finite values default to {@code 1f}.
     *
     * @param scaleX horizontal scale factor
     */
    public void setScaleX(final float scaleX) {
        mScaleX = sanitizeFinite(scaleX, 1f);
    }

    /**
     * Returns the vertical scale factor.
     *
     * @return vertical scale factor
     */
    public float getScaleY() {
        return mScaleY;
    }

    /**
     * Sets the vertical scale factor. Non-finite values default to {@code 1f}.
     *
     * @param scaleY vertical scale factor
     */
    public void setScaleY(final float scaleY) {
        mScaleY = sanitizeFinite(scaleY, 1f);
    }

    /**
     * Returns the rotation around the horizontal X axis in degrees.
     *
     * @return X-axis rotation in degrees
     */
    public float getRotationX() {
        return mRotationX;
    }

    /**
     * Sets the rotation around the horizontal X axis in degrees. Non-finite values default to
     * {@code 0f}.
     *
     * @param rotationX X-axis rotation in degrees
     */
    public void setRotationX(final float rotationX) {
        mRotationX = sanitizeFinite(rotationX, 0f);
    }

    /**
     * Returns the rotation around the vertical Y axis in degrees.
     *
     * @return Y-axis rotation in degrees
     */
    public float getRotationY() {
        return mRotationY;
    }

    /**
     * Sets the rotation around the vertical Y axis in degrees. Non-finite values default to {@code
     * 0f}.
     *
     * @param rotationY Y-axis rotation in degrees
     */
    public void setRotationY(final float rotationY) {
        mRotationY = sanitizeFinite(rotationY, 0f);
    }

    /**
     * Returns the in-plane rotation around the Z axis in degrees.
     *
     * @return Z-axis rotation in degrees
     */
    public float getRotationZ() {
        return mRotationZ;
    }

    /**
     * Sets the in-plane rotation around the Z axis in degrees. Non-finite values default to {@code
     * 0f}.
     *
     * @param rotationZ Z-axis rotation in degrees
     */
    public void setRotationZ(final float rotationZ) {
        mRotationZ = sanitizeFinite(rotationZ, 0f);
    }

    /**
     * Returns the horizontal pivot fraction relative to the child width ({@code 0.5f} is center).
     *
     * @return horizontal pivot fraction
     */
    public float getPivotFractionX() {
        return mPivotFractionX;
    }

    /**
     * Sets the horizontal pivot fraction relative to the child width. Non-finite values default to
     * {@code 0.5f}.
     *
     * @param pivotFractionX horizontal pivot fraction ({@code 0f} is left edge, {@code 1f} is right
     *     edge)
     */
    public void setPivotFractionX(final float pivotFractionX) {
        mPivotFractionX = sanitizeFinite(pivotFractionX, DEFAULT_PIVOT_FRACTION);
    }

    /**
     * Returns the vertical pivot fraction relative to the child height ({@code 0.5f} is center).
     *
     * @return vertical pivot fraction
     */
    public float getPivotFractionY() {
        return mPivotFractionY;
    }

    /**
     * Sets the vertical pivot fraction relative to the child height. Non-finite values default to
     * {@code 0.5f}.
     *
     * @param pivotFractionY vertical pivot fraction ({@code 0f} is top edge, {@code 1f} is bottom
     *     edge)
     */
    public void setPivotFractionY(final float pivotFractionY) {
        mPivotFractionY = sanitizeFinite(pivotFractionY, DEFAULT_PIVOT_FRACTION);
    }

    /**
     * Returns the child opacity clamped to {@code [0f, 1f]}.
     *
     * @return alpha in {@code [0f, 1f]}
     */
    public float getAlpha() {
        return mAlpha;
    }

    /**
     * Sets the child opacity, clamped to {@code [0f, 1f]}. Non-finite values default to {@code 1f}.
     *
     * @param alpha opacity in {@code [0f, 1f]}
     */
    public void setAlpha(final float alpha) {
        mAlpha = clampUnit(alpha, 1f);
    }

    /**
     * Returns the logical paint and hit-test depth order. Higher values draw later (in front) and
     * receive touch events first.
     *
     * @return logical Z-order key
     */
    public float getZOrder() {
        return mZOrder;
    }

    /**
     * Sets the logical paint and hit-test depth order. Higher values draw later (in front) and
     * receive touch events first. Non-finite values default to {@code 0f}.
     *
     * @param zOrder logical Z-order key
     */
    public void setZOrder(final float zOrder) {
        mZOrder = sanitizeFinite(zOrder, 0f);
    }

    /**
     * Returns the perspective camera-distance multiplier.
     *
     * @return positive perspective camera-distance multiplier
     */
    public float getCameraDistanceMultiplier() {
        return mCameraDistanceMultiplier;
    }

    /**
     * Sets the positive perspective camera-distance multiplier applied with squared display density
     * ({@code 480f * Math.max(1f, density)^2 * multiplier}). Non-finite or non-positive values fall
     * back to {@link #DEFAULT_CAMERA_DISTANCE_MULTIPLIER}.
     *
     * @param cameraDistanceMultiplier positive perspective multiplier
     */
    public void setCameraDistanceMultiplier(final float cameraDistanceMultiplier) {
        mCameraDistanceMultiplier =
                Float.isFinite(cameraDistanceMultiplier) && cameraDistanceMultiplier > 0f
                        ? cameraDistanceMultiplier
                        : DEFAULT_CAMERA_DISTANCE_MULTIPLIER;
    }

    /**
     * Returns the depth-dimming scrim opacity in {@code [0f, 1f]}.
     *
     * @return dim scrim alpha in {@code [0f, 1f]}
     */
    public float getDimAlpha() {
        return mDimAlpha;
    }

    /**
     * Sets the depth-dimming scrim opacity, clamped to {@code [0f, 1f]}. Non-finite values default
     * to {@code 0f}.
     *
     * @param dimAlpha dim scrim alpha in {@code [0f, 1f]}
     */
    public void setDimAlpha(final float dimAlpha) {
        mDimAlpha = clampUnit(dimAlpha, 0f);
    }

    /**
     * Returns the focal specular sheen intensity in {@code [0f, 1f]}.
     *
     * @return specular sheen intensity in {@code [0f, 1f]}
     */
    public float getSpecularIntensity() {
        return mSpecularIntensity;
    }

    /**
     * Sets the focal specular sheen intensity, clamped to {@code [0f, 1f]}. Non-finite values
     * default to {@code 0f}.
     *
     * @param specularIntensity specular sheen intensity in {@code [0f, 1f]}
     */
    public void setSpecularIntensity(final float specularIntensity) {
        mSpecularIntensity = clampUnit(specularIntensity, 0f);
    }

    /**
     * Returns whether this item should be drawn and participate in hit-testing. Returning {@code
     * false} performs back-face or depth culling without triggering layout invalidation.
     *
     * @return {@code true} if visible, {@code false} if culled
     */
    public boolean isVisible() {
        return mVisible;
    }

    /**
     * Sets whether this item should be drawn and participate in hit-testing.
     *
     * @param visible {@code true} if visible, {@code false} to cull back-facing or deeply occluded
     *     items
     */
    public void setVisible(final boolean visible) {
        mVisible = visible;
    }

    /**
     * Computes the density-invariant Android perspective camera distance in pixels for {@code
     * density} using {@code 480f * Math.max(1f, density)^2 * getCameraDistanceMultiplier()}.
     *
     * @param density display density scale factor
     * @return perspective camera distance in pixels
     */
    public float computeCameraDistancePx(final float density) {
        return computeCameraDistance(mCameraDistanceMultiplier, density);
    }

    static float computeCameraDistance(final float multiplier, final float density) {
        final double safeDensity = Float.isFinite(density) && density > 1f ? density : 1.0;
        final double safeMultiplier =
                Float.isFinite(multiplier) && multiplier > 0f
                        ? multiplier
                        : DEFAULT_CAMERA_DISTANCE_MULTIPLIER;
        final double distance =
                (double) CAMERA_DISTANCE_BASE_DP * safeDensity * safeDensity * safeMultiplier;
        return clampFinitePositive(distance);
    }

    static float computeCameraDistanceForView(
            final float multiplier, final float density, final float maxExtentPx) {
        final double safeDensity = Float.isFinite(density) && density > 1f ? density : 1.0;
        double distance = computeCameraDistance(multiplier, (float) safeDensity);
        if (Float.isFinite(maxExtentPx) && maxExtentPx > 0f) {
            final double minClearanceDistance =
                    (double) MIN_CAMERA_CLEARANCE_FACTOR * (double) maxExtentPx * safeDensity;
            if (!Double.isFinite(minClearanceDistance)) {
                distance = Float.MAX_VALUE;
            } else if (distance < minClearanceDistance) {
                distance = minClearanceDistance;
            }
        }
        return clampFinitePositive(distance);
    }

    static float clampFinitePositive(final double value) {
        if (!Double.isFinite(value) || value >= Float.MAX_VALUE) {
            return Float.MAX_VALUE;
        }
        if (value <= 0.0) {
            return 0f;
        }
        return (float) value;
    }

    void applyToView(@NonNull final View view, final float density) {
        final int width = view.getWidth();
        final int height = view.getHeight();
        final float maxExtent = Math.max(width, height);
        final float cameraDistance =
                computeCameraDistanceForView(mCameraDistanceMultiplier, density, maxExtent);
        if (Float.isFinite(cameraDistance)
                && Math.abs(view.getCameraDistance() - cameraDistance) > CAMERA_DISTANCE_EPSILON) {
            view.setCameraDistance(cameraDistance);
        }

        final boolean centeredPivotX = Float.compare(mPivotFractionX, DEFAULT_PIVOT_FRACTION) == 0;
        final boolean centeredPivotY = Float.compare(mPivotFractionY, DEFAULT_PIVOT_FRACTION) == 0;
        if (centeredPivotX && centeredPivotY) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (ItemMotionPose.Api28Pivot.isPivotSet(view)) {
                    ItemMotionPose.Api28Pivot.resetPivot(view);
                }
            } else {
                ItemMotionPose.resetPivotLegacy(view, true, true);
            }
        } else {
            if (centeredPivotX && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                ItemMotionPose.resetPivotLegacy(view, true, false);
            } else if (width > 0) {
                final float pivotX = normalizeZero(mPivotFractionX * width);
                if (Float.isFinite(pivotX)) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P && !centeredPivotX) {
                        ItemMotionPose.markLegacyExplicitPivot(view);
                    }
                    if (Float.compare(view.getPivotX(), pivotX) != 0) {
                        view.setPivotX(pivotX);
                    }
                }
            }
            if (centeredPivotY && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                ItemMotionPose.resetPivotLegacy(view, false, true);
            } else if (height > 0) {
                final float pivotY = normalizeZero(mPivotFractionY * height);
                if (Float.isFinite(pivotY)) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P && !centeredPivotY) {
                        ItemMotionPose.markLegacyExplicitPivot(view);
                    }
                    if (Float.compare(view.getPivotY(), pivotY) != 0) {
                        view.setPivotY(pivotY);
                    }
                }
            }
        }

        if (Float.compare(view.getTranslationX(), mTranslationX) != 0) {
            view.setTranslationX(mTranslationX);
        }
        if (Float.compare(view.getTranslationY(), mTranslationY) != 0) {
            view.setTranslationY(mTranslationY);
        }
        if (Float.compare(view.getScaleX(), mScaleX) != 0) {
            view.setScaleX(mScaleX);
        }
        if (Float.compare(view.getScaleY(), mScaleY) != 0) {
            view.setScaleY(mScaleY);
        }
        if (Float.compare(view.getRotationX(), mRotationX) != 0) {
            view.setRotationX(mRotationX);
        }
        if (Float.compare(view.getRotationY(), mRotationY) != 0) {
            view.setRotationY(mRotationY);
        }
        if (Float.compare(view.getRotation(), mRotationZ) != 0) {
            view.setRotation(mRotationZ);
        }
        if (Float.compare(view.getAlpha(), mAlpha) != 0) {
            view.setAlpha(mAlpha);
        }
    }

    static void applyStandaloneVisibility(@NonNull final View view, final boolean visible) {
        if (!visible) {
            if (view.getVisibility() == View.VISIBLE) {
                synchronized (STANDALONE_HIDDEN_VIEWS) {
                    STANDALONE_HIDDEN_VIEWS.put(view, Boolean.TRUE);
                }
                view.setVisibility(View.INVISIBLE);
            }
        } else {
            restoreStandaloneVisibility(view);
        }
    }

    static void restoreStandaloneVisibility(@NonNull final View view) {
        final boolean wasHiddenByPolicy;
        synchronized (STANDALONE_HIDDEN_VIEWS) {
            wasHiddenByPolicy =
                    !STANDALONE_HIDDEN_VIEWS.isEmpty()
                            && STANDALONE_HIDDEN_VIEWS.remove(view) != null;
        }
        if (wasHiddenByPolicy && view.getVisibility() == View.INVISIBLE) {
            view.setVisibility(View.VISIBLE);
        }
    }

    private static float sanitizeFinite(final float value, final float fallback) {
        if (!Float.isFinite(value)) {
            return fallback;
        }
        return normalizeZero(value);
    }

    private static float clampUnit(final float value, final float fallback) {
        if (!Float.isFinite(value)) {
            return fallback;
        }
        if (value <= 0f) {
            return 0f;
        }
        if (value >= 1f) {
            return 1f;
        }
        return value;
    }

    private static float normalizeZero(final float value) {
        return value == 0f ? 0f : value;
    }

    interface InternalSpatialEvaluator {
        void evaluateRaw(
                int itemPosition,
                float normalizedProgress,
                float centerDistancePx,
                float viewportExtentPx,
                float itemExtentPx,
                boolean vertical,
                boolean reducedMotion,
                @NonNull MotionTransform3D out);

        default void evaluateRawWithContext(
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
            evaluateRaw(
                    itemPosition,
                    normalizedProgress,
                    centerDistancePx,
                    viewportExtentPx,
                    itemExtentPx,
                    vertical,
                    reducedMotion,
                    out);
        }
    }
}
