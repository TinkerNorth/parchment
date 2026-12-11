// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

/** Keeps Android's Z-aware paint and touch order in sync with the pinned heading. */
final class PinnedHeadingZ implements ViewTreeObserver.OnPreDrawListener {
    private final Rect mHeadingBounds = new Rect();
    private final Rect mSiblingBounds = new Rect();
    private ViewGroup mHost;
    private View mHeading;
    private ViewTreeObserver mObserver;
    private float mAppElevation;
    private float mAppliedElevation;
    private boolean mLifted;

    void place(final ViewGroup host, final View heading) {
        if (heading != mHeading) {
            clear();
            if (heading != null) {
                mHost = host;
                mHeading = heading;
                mObserver = host.getViewTreeObserver();
                mObserver.addOnPreDrawListener(this);
            }
        }
        if (mHeading != null) update();
    }

    void clear() {
        if (mHeading == null) return;
        final ViewTreeObserver observer =
                mObserver.isAlive() ? mObserver : mHost.getViewTreeObserver();
        observer.removeOnPreDrawListener(this);
        if (mLifted && mHeading.getElevation() == mAppliedElevation) {
            mHeading.setElevation(mAppElevation);
        }
        mLifted = false;
        mHeading = null;
        mHost = null;
        mObserver = null;
    }

    @Override
    public boolean onPreDraw() {
        if (mHeading != null) update();
        return true;
    }

    private void update() {
        final float elevation = mHeading.getElevation();
        if (!mLifted || elevation != mAppliedElevation) mAppElevation = elevation;
        final float translation = mHeading.getTranslationZ();
        final float natural = mAppElevation + translation;
        final float highest = overlappingZ(natural);
        float desired = mAppElevation;
        if (highest > natural && translation != Float.NEGATIVE_INFINITY) {
            desired = Math.nextUp(highest) - translation;
            if (desired + translation <= highest) desired = Math.nextUp(desired);
        }
        if (desired != elevation) mHeading.setElevation(desired);
        mAppliedElevation = desired;
        mLifted = desired != mAppElevation;
    }

    private float overlappingZ(final float natural) {
        mHeading.getHitRect(mHeadingBounds);
        final boolean padded = mHost.getClipToPadding();
        if (!mHeadingBounds.intersect(
                padded ? mHost.getPaddingLeft() : 0,
                padded ? mHost.getPaddingTop() : 0,
                mHost.getWidth() - (padded ? mHost.getPaddingRight() : 0),
                mHost.getHeight() - (padded ? mHost.getPaddingBottom() : 0))) return natural;
        float highest = natural;
        for (int i = 0; i < mHost.getChildCount(); i++) {
            final View child = mHost.getChildAt(i);
            final float z = child.getZ();
            if (child == mHeading || child.getVisibility() != View.VISIBLE || !(z > highest))
                continue;
            child.getHitRect(mSiblingBounds);
            if (Rect.intersects(mHeadingBounds, mSiblingBounds)) highest = z;
        }
        return highest;
    }
}
