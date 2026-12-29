// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import java.util.WeakHashMap;

/**
 * Immutable read-only viewport motion snapshot supplied to {@link ItemMotionPolicy} for one laid
 * out item view.
 */
public final class ItemMotionPose {
    private static final float MIN_PROGRESS = -1f;
    private static final float MAX_PROGRESS = 1f;
    private static final float HALF = 0.5f;
    private static final float DEFAULT_CAMERA_DISTANCE_DP = 1280f;
    private static final float CAMERA_DISTANCE_EPSILON = 1e-2f;
    private static final WeakHashMap<View, Boolean> LEGACY_EXPLICIT_PIVOT_VIEWS =
            new WeakHashMap<>();

    private final int mPosition;
    private final float mCenterDistancePx;
    private final float mNormalizedProgress;
    private final float mVisibilityFraction;
    private final float mViewportExtentPx;
    private final float mScrollVelocityPxPerSecond;
    private final boolean mVertical;
    private final boolean mReducedMotion;

    /**
     * Creates an immutable item motion pose.
     *
     * @param position adapter position of the item, or {@link AbstractAdapterView#INVALID_POSITION}
     * @param centerDistancePx signed distance in pixels from the viewport center to the item center
     * @param normalizedProgress viewport progress clamped to {@code [-1, 1]}
     * @param visibilityFraction clipped visible fraction of the item along the scroll axis in
     *     {@code [0, 1]}
     * @param viewportExtentPx positive or zero viewport extent in pixels along the scroll axis
     * @param scrollVelocityPxPerSecond signed main-axis scroll velocity in pixels per second
     * @param vertical {@code true} for vertical collections, {@code false} for horizontal
     * @param reducedMotion {@code true} when system reduced-motion or disabled-animator preference
     *     is active
     */
    public ItemMotionPose(
            final int position,
            final float centerDistancePx,
            final float normalizedProgress,
            final float visibilityFraction,
            final float viewportExtentPx,
            final float scrollVelocityPxPerSecond,
            final boolean vertical,
            final boolean reducedMotion) {
        mPosition = position;
        mCenterDistancePx = Float.isFinite(centerDistancePx) ? centerDistancePx : 0f;
        mNormalizedProgress = clamp(normalizedProgress, MIN_PROGRESS, MAX_PROGRESS);
        mVisibilityFraction = clamp(visibilityFraction, 0f, 1f);
        mViewportExtentPx =
                Float.isFinite(viewportExtentPx) && viewportExtentPx > 0f ? viewportExtentPx : 0f;
        mScrollVelocityPxPerSecond =
                Float.isFinite(scrollVelocityPxPerSecond) ? scrollVelocityPxPerSecond : 0f;
        mVertical = vertical;
        mReducedMotion = reducedMotion;
    }

    /**
     * Returns the adapter position of the item.
     *
     * @return adapter position, or {@link AbstractAdapterView#INVALID_POSITION}
     */
    public int getPosition() {
        return mPosition;
    }

    /**
     * Returns the signed pixel distance from the viewport center to the item center along the
     * scroll axis.
     *
     * @return signed center distance in pixels
     */
    public float getCenterDistancePx() {
        return mCenterDistancePx;
    }

    /**
     * Returns the normalized viewport progress in {@code [-1, 1]}, where {@code 0} means the item
     * center aligns with the viewport center.
     *
     * @return normalized viewport progress in {@code [-1, 1]}
     */
    public float getNormalizedProgress() {
        return mNormalizedProgress;
    }

    /**
     * Returns the clipped visible fraction of the item along the scroll axis in {@code [0, 1]}.
     *
     * @return visible fraction in {@code [0, 1]}
     */
    public float getVisibilityFraction() {
        return mVisibilityFraction;
    }

    /**
     * Returns the padded viewport extent along the scroll axis in pixels.
     *
     * @return viewport extent in pixels
     */
    public float getViewportExtentPx() {
        return mViewportExtentPx;
    }

    /**
     * Returns the signed main-axis scroll velocity in pixels per second, or {@code 0} when idle.
     *
     * @return scroll velocity in pixels per second
     */
    public float getScrollVelocityPxPerSecond() {
        return mScrollVelocityPxPerSecond;
    }

    /**
     * Returns whether the host collection scrolls vertically.
     *
     * @return {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public boolean isVertical() {
        return mVertical;
    }

    /**
     * Returns whether reduced motion is currently active.
     *
     * @return {@code true} when animations or motion should cut to their flat static fallback
     */
    public boolean isReducedMotion() {
        return mReducedMotion;
    }

    /**
     * Measures the read-only motion pose of a laid-out child view relative to the padded viewport.
     *
     * @param child laid-out child view
     * @param position adapter position of the child
     * @param viewportStart viewport start edge in host coordinates
     * @param viewportEnd viewport end edge in host coordinates
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param scrollVelocityPxPerSecond signed main-axis scroll velocity in pixels per second
     * @param reducedMotion {@code true} when reduced motion is active
     * @return immutable pose snapshot for the child
     */
    @NonNull
    public static ItemMotionPose measureForChild(
            @NonNull final View child,
            final int position,
            final int viewportStart,
            final int viewportEnd,
            final boolean vertical,
            final float scrollVelocityPxPerSecond,
            final boolean reducedMotion) {
        final float childStart = vertical ? child.getTop() : child.getLeft();
        final float childEnd = vertical ? child.getBottom() : child.getRight();
        final float childExtent = Math.max(0f, childEnd - childStart);
        final float viewportExtent = Math.max(0f, viewportEnd - viewportStart);
        final float viewportCenter = viewportStart + (viewportExtent * HALF);
        final float childCenter = childStart + (childExtent * HALF);
        final float centerDistance = childCenter - viewportCenter;
        final float halfViewport = viewportExtent * HALF;
        final float normalized =
                halfViewport > 0f
                        ? clamp(centerDistance / halfViewport, MIN_PROGRESS, MAX_PROGRESS)
                        : 0f;
        final float visibleStart = Math.max(childStart, viewportStart);
        final float visibleEnd = Math.min(childEnd, viewportEnd);
        final float visibleExtent = Math.max(0f, visibleEnd - visibleStart);
        final float visibilityFraction =
                childExtent > 0f ? clamp(visibleExtent / childExtent, 0f, 1f) : 0f;
        return new ItemMotionPose(
                position,
                centerDistance,
                normalized,
                visibilityFraction,
                viewportExtent,
                scrollVelocityPxPerSecond,
                vertical,
                reducedMotion);
    }

    static boolean isAnimatorGloballyDisabled() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !Api26Animators.areAnimatorsEnabled();
    }

    static boolean isSystemReducedMotion(@NonNull final Context context) {
        if (context != null) {
            try {
                final ContentResolver resolver = context.getContentResolver();
                if (resolver != null) {
                    final float scale =
                            Settings.Global.getFloat(
                                    resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
                    if (!Float.isFinite(scale) || scale <= 0f) {
                        return true;
                    }
                }
            } catch (final RuntimeException ignored) {
                // Fall back to ValueAnimator.areAnimatorsEnabled() when settings access fails.
            }
        }
        return isAnimatorGloballyDisabled();
    }

    static float clampProgress(final float value) {
        return clamp(value, MIN_PROGRESS, MAX_PROGRESS);
    }

    static float displayDensity(@NonNull final View itemView) {
        final Resources resources = itemView.getResources();
        final DisplayMetrics metrics = resources != null ? resources.getDisplayMetrics() : null;
        final float density = metrics != null ? metrics.density : 1f;
        return Float.isFinite(density) && density > 0f ? density : 1f;
    }

    static float defaultCameraDistance(@NonNull final View itemView) {
        return DEFAULT_CAMERA_DISTANCE_DP * displayDensity(itemView);
    }

    static void markLegacyExplicitPivot(@NonNull final View itemView) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return;
        }
        synchronized (LEGACY_EXPLICIT_PIVOT_VIEWS) {
            LEGACY_EXPLICIT_PIVOT_VIEWS.put(itemView, Boolean.TRUE);
        }
    }

    static void resetPivotLegacy(
            @NonNull final View itemView, final boolean resetX, final boolean resetY) {
        final boolean explicitlySet;
        synchronized (LEGACY_EXPLICIT_PIVOT_VIEWS) {
            explicitlySet =
                    !LEGACY_EXPLICIT_PIVOT_VIEWS.isEmpty()
                            && LEGACY_EXPLICIT_PIVOT_VIEWS.get(itemView) != null;
        }
        final int width = itemView.getWidth();
        final int height = itemView.getHeight();
        if (resetX) {
            final float curX = itemView.getPivotX();
            if (width > 0) {
                final float half = width * HALF;
                final boolean centered =
                        Float.compare(curX, half) == 0
                                || (width > 1 && Float.compare(curX, (float) (width / 2)) == 0);
                if ((explicitlySet || Float.compare(curX, 0f) != 0) && !centered) {
                    itemView.setPivotX(half);
                }
            } else if (Float.compare(curX, 0f) != 0) {
                itemView.setPivotX(0f);
            }
        }
        if (resetY) {
            final float curY = itemView.getPivotY();
            if (height > 0) {
                final float half = height * HALF;
                final boolean centered =
                        Float.compare(curY, half) == 0
                                || (height > 1 && Float.compare(curY, (float) (height / 2)) == 0);
                if ((explicitlySet || Float.compare(curY, 0f) != 0) && !centered) {
                    itemView.setPivotY(half);
                }
            } else if (Float.compare(curY, 0f) != 0) {
                itemView.setPivotY(0f);
            }
        }
        if (explicitlySet && resetX && resetY && width > 0 && height > 0) {
            synchronized (LEGACY_EXPLICIT_PIVOT_VIEWS) {
                LEGACY_EXPLICIT_PIVOT_VIEWS.remove(itemView);
            }
        }
    }

    static void resetCameraDistanceAndPivot(@NonNull final View itemView) {
        final float defaultCameraDistance = defaultCameraDistance(itemView);
        if (Math.abs(itemView.getCameraDistance() - defaultCameraDistance)
                > CAMERA_DISTANCE_EPSILON) {
            itemView.setCameraDistance(defaultCameraDistance);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (Api28Pivot.isPivotSet(itemView)) {
                Api28Pivot.resetPivot(itemView);
            }
        } else {
            resetPivotLegacy(itemView, true, true);
        }
    }

    private static float clamp(final float value, final float min, final float max) {
        if (!Float.isFinite(value)) {
            return 0f;
        }
        return Math.max(min, Math.min(max, value));
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ItemMotionPose)) {
            return false;
        }
        final ItemMotionPose that = (ItemMotionPose) other;
        return mPosition == that.mPosition
                && Float.compare(that.mCenterDistancePx, mCenterDistancePx) == 0
                && Float.compare(that.mNormalizedProgress, mNormalizedProgress) == 0
                && Float.compare(that.mVisibilityFraction, mVisibilityFraction) == 0
                && Float.compare(that.mViewportExtentPx, mViewportExtentPx) == 0
                && Float.compare(that.mScrollVelocityPxPerSecond, mScrollVelocityPxPerSecond) == 0
                && mVertical == that.mVertical
                && mReducedMotion == that.mReducedMotion;
    }

    @Override
    public int hashCode() {
        int result = mPosition;
        result = 31 * result + Float.floatToIntBits(mCenterDistancePx);
        result = 31 * result + Float.floatToIntBits(mNormalizedProgress);
        result = 31 * result + Float.floatToIntBits(mVisibilityFraction);
        result = 31 * result + Float.floatToIntBits(mViewportExtentPx);
        result = 31 * result + Float.floatToIntBits(mScrollVelocityPxPerSecond);
        result = 31 * result + (mVertical ? 1 : 0);
        result = 31 * result + (mReducedMotion ? 1 : 0);
        return result;
    }

    @NonNull
    @Override
    public String toString() {
        return "ItemMotionPose{position="
                + mPosition
                + ", centerDistancePx="
                + mCenterDistancePx
                + ", normalizedProgress="
                + mNormalizedProgress
                + ", visibilityFraction="
                + mVisibilityFraction
                + ", viewportExtentPx="
                + mViewportExtentPx
                + ", scrollVelocityPxPerSecond="
                + mScrollVelocityPxPerSecond
                + ", vertical="
                + mVertical
                + ", reducedMotion="
                + mReducedMotion
                + '}';
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static final class Api26Animators {
        private Api26Animators() {}

        static boolean areAnimatorsEnabled() {
            return ValueAnimator.areAnimatorsEnabled();
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    static final class Api28Pivot {
        private Api28Pivot() {}

        static boolean isPivotSet(@NonNull final View view) {
            return view.isPivotSet();
        }

        static void resetPivot(@NonNull final View view) {
            view.resetPivot();
        }
    }
}
