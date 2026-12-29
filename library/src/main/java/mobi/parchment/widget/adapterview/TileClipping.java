// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

/** Computes the full and clipped tile bounds in the same host coordinate system. */
final class TileClipping {
    private final Rect mViewport = new Rect();
    private final Rect mClip = new Rect();
    private final Matrix mToParent = new Matrix();
    private final Matrix mToHost = new Matrix();
    private final RectF mAncestorClip = new RectF();
    private final Rect mHeading = new Rect();
    private final Rect mOverlap = new Rect();
    private final RectF mFull = new RectF();
    private final RectF mVisible = new RectF();
    private final Rect mBounds = new Rect();

    boolean viewport(final ViewGroup host, final View heading) {
        mHeading.setEmpty();
        if (!host.isShown()
                || host.getWindowVisibility() != View.VISIBLE
                || !host.getLocalVisibleRect(mViewport)) return false;
        if (!intersectAncestorClips(host)) return false;
        if (host.getClipToPadding()
                && !mViewport.intersect(
                        host.getPaddingLeft(),
                        host.getPaddingTop(),
                        host.getWidth() - host.getPaddingRight(),
                        host.getHeight() - host.getPaddingBottom())) return false;
        if (heading != null && measure(host, heading)) mHeading.set(mBounds);
        return true;
    }

    private boolean intersectAncestorClips(final ViewGroup host) {
        mToParent.reset();
        for (View current = host; current != null; current = parent(current)) {
            if (current.getAlpha() <= 0f) return false;
            if (readClip(current, mClip)) {
                if (!mToParent.invert(mToHost)) return false;
                mAncestorClip.set(mClip);
                mToHost.mapRect(mAncestorClip);
                mAncestorClip.round(mClip);
                if (!mViewport.intersect(mClip)) return false;
            }
            final View parent = parent(current);
            if (parent != null) {
                mToParent.postConcat(current.getMatrix());
                mToParent.postTranslate(
                        current.getLeft() - parent.getScrollX(),
                        current.getTop() - parent.getScrollY());
            }
        }
        return true;
    }

    static boolean readClip(final View view, final Rect bounds) {
        if (Build.VERSION.SDK_INT >= 23) return view.getClipBounds(bounds);
        final Rect clip = view.getClipBounds();
        if (clip == null) return false;
        bounds.set(clip);
        return true;
    }

    private static View parent(final View view) {
        final ViewParent parent = view.getParent();
        return parent instanceof View ? (View) parent : null;
    }

    boolean intersectsHost(final ViewGroup host, final View content) {
        return intersectsHost(host, content, null);
    }

    boolean intersectsHost(final ViewGroup host, final View content, final Rect available) {
        mViewport.set(0, 0, host.getWidth(), host.getHeight());
        if (readClip(host, mClip) && !mViewport.intersect(mClip)) return false;
        if (host.getClipToPadding()
                && !mViewport.intersect(
                        host.getPaddingLeft(),
                        host.getPaddingTop(),
                        host.getWidth() - host.getPaddingRight(),
                        host.getHeight() - host.getPaddingBottom())) return false;
        return measure(host, content, available);
    }

    boolean measure(final ViewGroup host, final View content) {
        return measure(host, content, null);
    }

    private boolean measure(final ViewGroup host, final View content, final Rect available) {
        mFull.set(0, 0, content.getWidth(), content.getHeight());
        mVisible.set(mFull);
        for (View child = content; child != host; ) {
            if (child.getVisibility() != View.VISIBLE
                    || child.getAlpha() <= 0f
                    || mVisible.isEmpty()) return false;
            if (readClip(child, mClip)
                    && !mVisible.intersect(mClip.left, mClip.top, mClip.right, mClip.bottom))
                return false;
            final ViewParent parent = child.getParent();
            if (!(parent instanceof ViewGroup)) return false;
            final ViewGroup group = (ViewGroup) parent;
            if (group.getClipChildren()
                    && !mVisible.intersect(0, 0, child.getWidth(), child.getHeight())) return false;
            child.getMatrix().mapRect(mFull);
            child.getMatrix().mapRect(mVisible);
            final int left = child.getLeft() - group.getScrollX();
            final int top = child.getTop() - group.getScrollY();
            mFull.offset(left, top);
            mVisible.offset(left, top);
            if (available != null && group == host) mVisible.round(available);
            if (group.getClipToPadding()
                    && hasPadding(group)
                    && !mVisible.intersect(
                            group.getPaddingLeft(),
                            group.getPaddingTop(),
                            group.getWidth() - group.getPaddingRight(),
                            group.getHeight() - group.getPaddingBottom())) return false;
            child = group;
        }
        if (!mVisible.intersect(mViewport.left, mViewport.top, mViewport.right, mViewport.bottom))
            return false;
        mVisible.round(mBounds);
        return !mBounds.isEmpty();
    }

    void viewportBounds(final Rect bounds) {
        bounds.set(mViewport);
    }

    private static boolean hasPadding(final ViewGroup group) {
        return group.getPaddingLeft() != 0
                || group.getPaddingTop() != 0
                || group.getPaddingRight() != 0
                || group.getPaddingBottom() != 0;
    }

    Rect bounds() {
        return mBounds;
    }

    double fraction(final boolean isHeading) {
        final double fullArea = (double) mFull.width() * mFull.height();
        if (fullArea <= 0.0 || !Double.isFinite(fullArea)) {
            return 0.0;
        }
        double area = (double) mVisible.width() * mVisible.height();
        if (!isHeading && mOverlap.setIntersect(mBounds, mHeading)) {
            area -= (double) mOverlap.width() * mOverlap.height();
            if (mOverlap.left == mBounds.left && mOverlap.right == mBounds.right) {
                if (mOverlap.top == mBounds.top) mBounds.top = mOverlap.bottom;
                else if (mOverlap.bottom == mBounds.bottom) mBounds.bottom = mOverlap.top;
            } else if (mOverlap.top == mBounds.top && mOverlap.bottom == mBounds.bottom) {
                if (mOverlap.left == mBounds.left) mBounds.left = mOverlap.right;
                else if (mOverlap.right == mBounds.right) mBounds.right = mOverlap.left;
            }
        }
        if (!Double.isFinite(area) || area <= 0.0) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, area / fullArea));
    }
}
