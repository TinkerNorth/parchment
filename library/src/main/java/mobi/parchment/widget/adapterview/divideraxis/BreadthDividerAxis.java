// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.divideraxis;

import android.graphics.Rect;
import android.view.View;
import mobi.parchment.widget.adapterview.ScrollDirectionManager;

/** Projects divider bounds across the breadth axis perpendicular to scrolling. */
public final class BreadthDividerAxis implements DividerAxisInterface {

    private final ScrollDirectionManager mScrollDirectionManager;

    /**
     * Creates a breadth-axis divider projector.
     *
     * @param scrollDirectionManager orientation helper used to read and map view bounds
     */
    public BreadthDividerAxis(final ScrollDirectionManager scrollDirectionManager) {
        mScrollDirectionManager = scrollDirectionManager;
    }

    @Override
    public int getStart(final View view) {
        return mScrollDirectionManager.getViewBreadthStart(view);
    }

    @Override
    public int getEnd(final View view) {
        return mScrollDirectionManager.getViewBreadthEnd(view);
    }

    @Override
    public int getBandStart(final View view) {
        return mScrollDirectionManager.getViewStart(view);
    }

    @Override
    public int getBandEnd(final View view) {
        return mScrollDirectionManager.getViewEnd(view);
    }

    @Override
    public void setDividerBounds(
            final Rect bounds,
            final int dividerStart,
            final int dividerEnd,
            final int bandStart,
            final int bandEnd) {
        mScrollDirectionManager.setDrawBounds(bounds, bandStart, bandEnd, dividerStart, dividerEnd);
    }
}
