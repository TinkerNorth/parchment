// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.animation.Animation;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Tracks previously attached tiles whose drawn bounds extend beyond their logical window. */
final class TransformedTiles
        implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private final ViewGroup mViewport;
    private final RectF mBounds = new RectF();
    private final BitSet mWithinGroup = new BitSet();
    private final List<View> mDrawing = new ArrayList<>();
    private ViewTreeObserver mObserver;
    private boolean mWatching;
    private boolean mPreDrawRegistered;
    private boolean mAttachListenerRegistered;
    private boolean mWasAttached;
    private boolean mPausedForDetach;

    TransformedTiles(final ViewGroup viewport) {
        mViewport = viewport;
    }

    void beginLayout() {
        mDrawing.clear();
        mWithinGroup.clear();
    }

    boolean keep(final View view, final boolean withinGroup) {
        if (!((withinGroup && hasLegacyAnimation(view)) || transformedIntoViewport(view)))
            return false;
        if (withinGroup) mWithinGroup.set(mDrawing.size());
        mDrawing.add(view);
        return true;
    }

    private static boolean hasLegacyAnimation(final View view) {
        // Android applies this transformation during draw. Sampling it here would advance its
        // clock and dispatch the application's start, repeat or end callbacks during layout.
        final Animation animation = view.getAnimation();
        return animation != null && (!animation.hasEnded() || animation.getFillAfter());
    }

    private boolean transformedIntoViewport(final View view) {
        if (view.getVisibility() != View.VISIBLE || view.getMatrix().isIdentity()) return false;
        mBounds.set(0, 0, view.getWidth(), view.getHeight());
        view.getMatrix().mapRect(mBounds);
        mBounds.offset(view.getLeft(), view.getTop());
        return mBounds.left < mViewport.getWidth()
                && mBounds.right > 0
                && mBounds.top < mViewport.getHeight()
                && mBounds.bottom > 0;
    }

    void endLayout() {
        final boolean watch = !mDrawing.isEmpty();
        if (watch) {
            mWatching = true;
            if (!mAttachListenerRegistered) {
                mViewport.addOnAttachStateChangeListener(this);
                mAttachListenerRegistered = true;
            }
            if (mViewport.isAttachedToWindow()) {
                mWasAttached = true;
                mPausedForDetach = false;
            }
            if (!mPausedForDetach) {
                registerPreDraw();
            }
        } else {
            mWatching = false;
            mPausedForDetach = false;
            unregisterPreDraw();
            if (mAttachListenerRegistered) {
                mViewport.removeOnAttachStateChangeListener(this);
                mAttachListenerRegistered = false;
            }
        }
    }

    void clear() {
        beginLayout();
        endLayout();
    }

    void detachFromWindow() {
        mPausedForDetach = true;
        unregisterPreDraw();
    }

    void attachToWindow() {
        if (mViewport.isAttachedToWindow()) {
            mWasAttached = true;
        }
        mPausedForDetach = false;
        if (mWatching) {
            registerPreDraw();
        }
    }

    @Override
    public void onViewAttachedToWindow(final View v) {
        if (v == mViewport) {
            mWasAttached = true;
            mPausedForDetach = false;
            if (mWatching) {
                registerPreDraw();
            }
        }
    }

    @Override
    public void onViewDetachedFromWindow(final View v) {
        if (v == mViewport) {
            mWasAttached = true;
            mPausedForDetach = true;
            unregisterPreDraw();
        }
    }

    @Override
    public boolean onPreDraw() {
        if (!mWatching || mPausedForDetach || (mWasAttached && !mViewport.isAttachedToWindow())) {
            if (mWasAttached && !mViewport.isAttachedToWindow()) {
                mPausedForDetach = true;
            }
            unregisterPreDraw();
            return true;
        }
        // A property animation can end after scrolling has stopped. Ask for one normal layout
        // when something becomes recyclable, without scheduling frames for static transforms.
        for (int index = 0; index < mDrawing.size(); index++) {
            final View view = mDrawing.get(index);
            if ((mWithinGroup.get(index) && hasLegacyAnimation(view))
                    || transformedIntoViewport(view)) continue;
            mViewport.requestLayout();
            break;
        }
        return true;
    }

    private void registerPreDraw() {
        if (mViewport.isAttachedToWindow()) {
            mWasAttached = true;
        }
        final ViewTreeObserver current = mViewport.getViewTreeObserver();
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
        if (wasRegistered || observer != null) {
            final ViewTreeObserver current = mViewport.getViewTreeObserver();
            if (current != null && current != observer && current.isAlive()) {
                current.removeOnPreDrawListener(this);
            }
        }
    }
}
