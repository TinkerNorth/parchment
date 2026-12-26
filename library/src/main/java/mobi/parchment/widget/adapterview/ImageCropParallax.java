// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.NonNull;

/**
 * Bounded per-item image-inside-frame crop parallax calculator.
 *
 * <p>Translates an image child inside a clipped frame by {@code (speed - 1) * centerDistancePx},
 * strictly clamped to both the configured {@code maxTravelPx} and the caller's available overscan
 * margin so blank frame borders are never exposed. Cuts cleanly to {@code 0} under reduced motion.
 */
public final class ImageCropParallax {
    private final float mSpeed;
    private final float mMaxTravelPx;

    /**
     * Creates a bounded image-crop parallax helper.
     *
     * @param speed parallax speed relative to the viewport (for example {@code 0.8f} lags behind)
     * @param maxTravelPx nonnegative maximum translation in pixels in either direction
     */
    public ImageCropParallax(final float speed, final float maxTravelPx) {
        if (!Float.isFinite(speed)) {
            throw new IllegalArgumentException("speed must be finite");
        }
        if (!Float.isFinite(maxTravelPx) || maxTravelPx < 0f) {
            throw new IllegalArgumentException("maxTravelPx must be finite and nonnegative");
        }
        mSpeed = speed;
        mMaxTravelPx = maxTravelPx;
    }

    /**
     * Returns the configured parallax speed multiplier.
     *
     * @return speed multiplier
     */
    public float getSpeed() {
        return mSpeed;
    }

    /**
     * Returns the configured maximum translation travel in pixels.
     *
     * @return maximum travel in pixels
     */
    public float getMaxTravelPx() {
        return mMaxTravelPx;
    }

    /**
     * Computes the bounded scroll-axis translation in pixels for the given item pose.
     *
     * @param pose read-only item motion pose
     * @return bounded translation in pixels, or {@code 0} when reduced motion is active
     */
    public float computeTranslationPx(@NonNull final ItemMotionPose pose) {
        return computeTranslationPx(pose, mMaxTravelPx);
    }

    /**
     * Computes the bounded scroll-axis translation in pixels clamped to both {@link
     * #getMaxTravelPx()} and the available image overscan margin.
     *
     * @param pose read-only item motion pose
     * @param overscanPx nonnegative available overscan margin in pixels on each side of the crop
     * @return bounded translation in pixels, or {@code 0} when reduced motion is active
     */
    public float computeTranslationPx(@NonNull final ItemMotionPose pose, final float overscanPx) {
        if (pose.isReducedMotion()) {
            return 0f;
        }
        if (!Float.isFinite(overscanPx) || overscanPx <= 0f || mMaxTravelPx <= 0f) {
            return 0f;
        }
        final float bound = Math.min(mMaxTravelPx, overscanPx);
        final float raw = (mSpeed - 1f) * pose.getCenterDistancePx();
        return Math.max(-bound, Math.min(bound, raw));
    }

    /**
     * Applies the computed bounded crop translation to an inner image view along the collection's
     * scroll axis and zeroes the cross axis.
     *
     * @param imageView inner image view inside the clipped item frame
     * @param pose read-only item motion pose
     * @param overscanPx nonnegative available overscan margin in pixels on each side of the crop
     */
    public void applyToImageView(
            @NonNull final View imageView,
            @NonNull final ItemMotionPose pose,
            final float overscanPx) {
        final float translation = computeTranslationPx(pose, overscanPx);
        if (pose.isVertical()) {
            imageView.setTranslationX(0f);
            imageView.setTranslationY(translation);
        } else {
            imageView.setTranslationX(translation);
            imageView.setTranslationY(0f);
        }
    }

    /**
     * Resets any crop translation on an inner image view back to zero.
     *
     * @param imageView inner image view to reset
     */
    public static void resetImageView(@NonNull final View imageView) {
        imageView.setTranslationX(0f);
        imageView.setTranslationY(0f);
    }
}
