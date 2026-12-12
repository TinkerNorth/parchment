// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

/** Maps a press into a descendant and paints the destination through the same child transforms. */
final class ItemGestureBounds {
    private final ViewGroup mHost;
    private final Matrix mInverse = new Matrix();
    private final float[] mPoint = new float[2];
    private final Rect mClip = new Rect();

    ItemGestureBounds(final ViewGroup host) {
        mHost = host;
    }

    boolean contains(final View item, final View handle, final float x, final float y) {
        mPoint[0] = x;
        mPoint[1] = y;
        return mapTo(handle, item);
    }

    private boolean mapTo(final View child, final View required) {
        if (child == mHost) return required == null && insideClip(child);
        final ViewParent parent = child.getParent();
        if (!(parent instanceof ViewGroup)
                || child.getVisibility() != View.VISIBLE
                || child.getAlpha() <= 0f) return false;
        final ViewGroup group = (ViewGroup) parent;
        if (!mapTo(group, child == required ? null : required)) return false;
        if (group.getClipToPadding()
                && (mPoint[0] < group.getPaddingLeft()
                        || mPoint[0] >= group.getWidth() - group.getPaddingRight()
                        || mPoint[1] < group.getPaddingTop()
                        || mPoint[1] >= group.getHeight() - group.getPaddingBottom())) return false;
        mPoint[0] += group.getScrollX() - child.getLeft();
        mPoint[1] += group.getScrollY() - child.getTop();
        final Matrix matrix = child.getMatrix();
        if (!matrix.isIdentity()) {
            if (!matrix.invert(mInverse)) return false;
            mInverse.mapPoints(mPoint);
        }
        final float x = mPoint[0];
        final float y = mPoint[1];
        if (x < 0 || y < 0 || x >= child.getWidth() || y >= child.getHeight()) return false;
        return insideClip(child);
    }

    private boolean insideClip(final View child) {
        return !TileClipping.readClip(child, mClip)
                || mClip.contains((int) mPoint[0], (int) mPoint[1]);
    }

    boolean clipTo(final Canvas canvas, final View child) {
        if (child == mHost) {
            // Android has already applied the host scroll before dispatchDraw.
            canvas.translate(mHost.getScrollX(), mHost.getScrollY());
            return !TileClipping.readClip(mHost, mClip) || canvas.clipRect(mClip);
        }
        final ViewParent parent = child.getParent();
        if (!(parent instanceof ViewGroup)) return false;
        final ViewGroup group = (ViewGroup) parent;
        if (!clipTo(canvas, group)) return false;
        if (group.getClipToPadding()
                && !canvas.clipRect(
                        group.getPaddingLeft(),
                        group.getPaddingTop(),
                        group.getWidth() - group.getPaddingRight(),
                        group.getHeight() - group.getPaddingBottom())) return false;
        canvas.translate(child.getLeft() - group.getScrollX(), child.getTop() - group.getScrollY());
        canvas.concat(child.getMatrix());
        if (!canvas.clipRect(0, 0, child.getWidth(), child.getHeight())) return false;
        return !TileClipping.readClip(child, mClip) || canvas.clipRect(mClip);
    }
}
