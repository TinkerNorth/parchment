// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import mobi.parchment.widget.adapterview.ImageCropParallax;
import mobi.parchment.widget.adapterview.ItemMotionPolicy;
import mobi.parchment.widget.adapterview.ItemMotionPose;

public final class CropParallaxPolicy implements ItemMotionPolicy {
    public static final float DEFAULT_SPEED = 0.8f;
    private static final float OVERSCAN_FRACTION = 0.25f;

    private final ImageCropParallax mCropParallax;
    private boolean mReducedMotion;

    public CropParallaxPolicy(final float maxTravelPx) {
        mCropParallax = new ImageCropParallax(DEFAULT_SPEED, maxTravelPx);
    }

    public ImageCropParallax getCropParallax() {
        return mCropParallax;
    }

    public void setReducedMotion(final boolean reducedMotion) {
        mReducedMotion = reducedMotion;
    }

    public boolean isReducedMotion() {
        return mReducedMotion;
    }

    @Override
    public void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
        applyRecursive(itemView, pose);
    }

    @Override
    public void reset(@NonNull final View itemView) {
        resetRecursive(itemView);
    }

    private void applyRecursive(final View view, final ItemMotionPose pose) {
        if (view instanceof CoastImage) {
            if (mReducedMotion || pose.isReducedMotion()) {
                ImageCropParallax.resetImageView(view);
                return;
            }
            final int extent = pose.isVertical() ? view.getHeight() : view.getWidth();
            final float maxTravel = mCropParallax.getMaxTravelPx();
            final float overscanPx =
                    extent > 0 ? Math.min(maxTravel, extent * OVERSCAN_FRACTION) : maxTravel;
            mCropParallax.applyToImageView(view, pose, overscanPx);
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int count = group.getChildCount();
            for (int index = 0; index < count; index++) {
                applyRecursive(group.getChildAt(index), pose);
            }
        }
    }

    private static void resetRecursive(final View view) {
        if (view instanceof CoastImage) {
            ImageCropParallax.resetImageView(view);
            return;
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int count = group.getChildCount();
            for (int index = 0; index < count; index++) {
                resetRecursive(group.getChildAt(index));
            }
        }
    }
}
