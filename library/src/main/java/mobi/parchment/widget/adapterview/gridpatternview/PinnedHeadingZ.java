// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

/** Keeps Android's Z-aware paint and touch order in sync with the pinned heading. */
final class PinnedHeadingZ
        implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private final Rect mHeadingBounds = new Rect();
    private final Rect mSiblingBounds = new Rect();
    private ViewGroup mHost;
    private View mHeading;
    private ViewTreeObserver mObserver;
    private float mAppElevation;
    private float mAppliedElevation;
    private boolean mLifted;
    private boolean mPreDrawRegistered;
    private boolean mWasAttached;
    private boolean mPausedForDetach;

    void place(final ViewGroup host, final View heading) {
        if (heading != mHeading || host != mHost) {
            clear();
            if (heading != null && host != null) {
                mHost = host;
                mHeading = heading;
                mWasAttached = host.isAttachedToWindow();
                mPausedForDetach = false;
                mHost.addOnAttachStateChangeListener(this);
                registerPreDraw();
            }
        } else if (mHeading != null && mHost != null) {
            if (mHost.isAttachedToWindow()) {
                mWasAttached = true;
                mPausedForDetach = false;
            }
            if (!mPausedForDetach) {
                registerPreDraw();
            }
        }
        if (mHeading != null && mHeading.getParent() == mHost) update();
    }

    void clear() {
        if (mHeading == null) return;
        unregisterPreDraw();
        if (mHost != null) {
            mHost.removeOnAttachStateChangeListener(this);
        }
        if (mLifted && mHeading.getElevation() == mAppliedElevation) {
            mHeading.setElevation(mAppElevation);
        }
        mLifted = false;
        mWasAttached = false;
        mPausedForDetach = false;
        mHeading = null;
        mHost = null;
    }

    void detachFromWindow() {
        mPausedForDetach = true;
        unregisterPreDraw();
    }

    void attachToWindow() {
        if (mHost == null || mHeading == null) return;
        if (mHost.isAttachedToWindow()) {
            mWasAttached = true;
        }
        mPausedForDetach = false;
        registerPreDraw();
        if (mHeading.getParent() == mHost) update();
    }

    @Override
    public void onViewAttachedToWindow(final View v) {
        if (v == mHost && mHeading != null) {
            mWasAttached = true;
            mPausedForDetach = false;
            registerPreDraw();
            if (mHeading.getParent() == mHost) update();
        }
    }

    @Override
    public void onViewDetachedFromWindow(final View v) {
        if (v == mHost) {
            mWasAttached = true;
            mPausedForDetach = true;
            unregisterPreDraw();
        }
    }

    @Override
    public boolean onPreDraw() {
        if (mHeading == null || mHost == null) {
            unregisterPreDraw();
            return true;
        }
        if (mPausedForDetach || (mWasAttached && !mHost.isAttachedToWindow())) {
            mPausedForDetach = true;
            unregisterPreDraw();
            return true;
        }
        if (mHeading.getParent() == mHost) update();
        return true;
    }

    private void registerPreDraw() {
        if (mHost == null || mHeading == null) return;
        if (mHost.isAttachedToWindow()) {
            mWasAttached = true;
        }
        final ViewTreeObserver current = mHost.getViewTreeObserver();
        if (mPreDrawRegistered && mObserver == current && current != null && current.isAlive()) {
            return;
        }
        unregisterPreDraw();
        if (current != null && current.isAlive()) {
            mObserver = current;
            current.addOnPreDrawListener(this);
            mPreDrawRegistered = true;
        }
    }

    private void unregisterPreDraw() {
        final ViewTreeObserver observer = mObserver;
        final boolean wasRegistered = mPreDrawRegistered;
        mObserver = null;
        mPreDrawRegistered = false;
        if (observer != null && observer.isAlive()) {
            observer.removeOnPreDrawListener(this);
        }
        if ((wasRegistered || observer != null) && mHost != null) {
            final ViewTreeObserver current = mHost.getViewTreeObserver();
            if (current != null && current != observer && current.isAlive()) {
                current.removeOnPreDrawListener(this);
            }
        }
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
        final int childCount = mHost.getChildCount();
        if (childCount <= 1) return natural;
        float highest = natural;
        boolean headingRectComputed = false;
        for (int i = 0; i < childCount; i++) {
            final View child = mHost.getChildAt(i);
            if (child == mHeading || child.getVisibility() != View.VISIBLE) continue;
            final float z = child.getZ();
            if (!(z > highest)) continue;
            if (!headingRectComputed) {
                mHeading.getHitRect(mHeadingBounds);
                final boolean padded = mHost.getClipToPadding();
                if (!mHeadingBounds.intersect(
                        padded ? mHost.getPaddingLeft() : 0,
                        padded ? mHost.getPaddingTop() : 0,
                        mHost.getWidth() - (padded ? mHost.getPaddingRight() : 0),
                        mHost.getHeight() - (padded ? mHost.getPaddingBottom() : 0))) {
                    return natural;
                }
                headingRectComputed = true;
            }
            child.getHitRect(mSiblingBounds);
            if (Rect.intersects(mHeadingBounds, mSiblingBounds)) highest = z;
        }
        return highest;
    }
}
