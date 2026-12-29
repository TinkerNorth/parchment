// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.NestedScrollingChildHelper;
import androidx.core.view.NestedScrollingParent;
import androidx.core.view.NestedScrollingParent3;
import androidx.core.view.ViewCompat;
import androidx.core.view.ViewParentCompat;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.NestedFlingConnection;
import mobi.parchment.widget.adapterview.NestedTouchConnection;

/**
 * Connects Parchment's touch drags and settling flings to AndroidX typed nested-scrolling parents.
 *
 * <p>Implements both {@link NestedFlingConnection} ({@link ViewCompat#TYPE_NON_TOUCH}) and {@link
 * NestedTouchConnection} ({@link ViewCompat#TYPE_TOUCH} consumed-distance reporting) so {@code
 * CoordinatorLayout}, {@code AppBarLayout}, and {@code SwipeRefreshLayout} coordinate cleanly while
 * preserving {@code EdgeEffect} overscroll stretch whenever the parent consumes zero pixels.
 */
public final class AndroidXNestedFling implements NestedFlingConnection, NestedTouchConnection {
    private final View mView;
    private final NestedScrollingChildHelper mChild;
    private final int[] mConsumed = new int[2];
    private boolean mVertical;

    private AndroidXNestedFling(final View view) {
        mView = view;
        mChild = new NestedScrollingChildHelper(view);
        mChild.setNestedScrollingEnabled(true);
    }

    /**
     * Installs the bridge on a Parchment list or grid.
     *
     * @param view host collection whose drags and settling flings dispatch to nested scrolling
     *     parents
     */
    public static void install(final AbstractAdapterView<?, ?> view) {
        view.setNestedFlingConnection(new AndroidXNestedFling(view));
    }

    @Override
    public boolean start(final int axis) {
        mVertical = axis == View.SCROLL_AXIS_VERTICAL;
        return mChild.startNestedScroll(axis, ViewCompat.TYPE_NON_TOUCH);
    }

    @Override
    public int preScroll(final int distance) {
        mConsumed[0] = 0;
        mConsumed[1] = 0;
        mChild.dispatchNestedPreScroll(
                mVertical ? 0 : distance,
                mVertical ? distance : 0,
                mConsumed,
                null,
                ViewCompat.TYPE_NON_TOUCH);
        return mConsumed[mVertical ? 1 : 0];
    }

    @Override
    public int scroll(final int consumed, final int unconsumed) {
        mConsumed[0] = 0;
        mConsumed[1] = 0;
        mChild.dispatchNestedScroll(
                mVertical ? 0 : consumed,
                mVertical ? consumed : 0,
                mVertical ? 0 : unconsumed,
                mVertical ? unconsumed : 0,
                null,
                ViewCompat.TYPE_NON_TOUCH,
                mConsumed);
        return mConsumed[mVertical ? 1 : 0];
    }

    @Override
    public void stop() {
        mChild.stopNestedScroll(ViewCompat.TYPE_NON_TOUCH);
    }

    @Override
    public boolean dispatchNestedTouchScroll(
            final int dxConsumed,
            final int dyConsumed,
            final int dxUnconsumed,
            final int dyUnconsumed,
            @Nullable final int[] offsetInWindow,
            @NonNull final int[] consumed) {
        if (!mView.isNestedScrollingEnabled() || !mView.hasNestedScrollingParent()) {
            return false;
        }
        if (dxConsumed == 0 && dyConsumed == 0 && dxUnconsumed == 0 && dyUnconsumed == 0) {
            if (offsetInWindow != null) {
                offsetInWindow[0] = 0;
                offsetInWindow[1] = 0;
            }
            return false;
        }
        final int axes =
                ((dxConsumed != 0 || dxUnconsumed != 0) ? View.SCROLL_AXIS_HORIZONTAL : 0)
                        | ((dyConsumed != 0 || dyUnconsumed != 0) ? View.SCROLL_AXIS_VERTICAL : 0);
        final NestedScrollingParent3 parent = findActiveNestedTouchParent3(mView, axes);
        if (parent == null) {
            final boolean dispatched =
                    mView.dispatchNestedScroll(
                            dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, offsetInWindow);
            if (dispatched) {
                consumed[0] += dxUnconsumed;
                consumed[1] += dyUnconsumed;
            }
            return dispatched;
        }
        int startX = 0;
        int startY = 0;
        if (offsetInWindow != null) {
            mView.getLocationInWindow(offsetInWindow);
            startX = offsetInWindow[0];
            startY = offsetInWindow[1];
        }
        ViewParentCompat.onNestedScroll(
                (ViewParent) parent,
                mView,
                dxConsumed,
                dyConsumed,
                dxUnconsumed,
                dyUnconsumed,
                ViewCompat.TYPE_TOUCH,
                consumed);
        if (offsetInWindow != null) {
            mView.getLocationInWindow(offsetInWindow);
            offsetInWindow[0] -= startX;
            offsetInWindow[1] -= startY;
        }
        return true;
    }

    private static NestedScrollingParent3 findActiveNestedTouchParent3(
            final View view, final int axes) {
        ViewParent current = view.getParent();
        while (current != null) {
            final int activeAxes;
            if (current instanceof NestedScrollingParent) {
                activeAxes = ((NestedScrollingParent) current).getNestedScrollAxes();
            } else if (current instanceof ViewGroup) {
                activeAxes = ((ViewGroup) current).getNestedScrollAxes();
            } else {
                activeAxes = View.SCROLL_AXIS_NONE;
            }
            if ((activeAxes & axes) != 0) {
                return current instanceof NestedScrollingParent3
                        ? (NestedScrollingParent3) current
                        : null;
            }
            current = current.getParent();
        }
        return null;
    }
}
