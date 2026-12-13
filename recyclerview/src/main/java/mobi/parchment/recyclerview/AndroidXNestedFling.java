// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import android.view.View;
import androidx.core.view.NestedScrollingChildHelper;
import androidx.core.view.ViewCompat;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.NestedFlingConnection;

/** Connects Parchment's settling flings to AndroidX typed nested-scrolling parents. */
public final class AndroidXNestedFling implements NestedFlingConnection {
    private final NestedScrollingChildHelper mChild;
    private final int[] mConsumed = new int[2];
    private boolean mVertical;

    private AndroidXNestedFling(final View view) {
        mChild = new NestedScrollingChildHelper(view);
        mChild.setNestedScrollingEnabled(true);
    }

    /**
     * Installs the bridge on a Parchment list or grid.
     *
     * @param view host collection whose settling flings dispatch to nested scrolling parents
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
}
