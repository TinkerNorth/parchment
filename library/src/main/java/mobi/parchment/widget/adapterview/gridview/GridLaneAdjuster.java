// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import mobi.parchment.widget.adapterview.LaneCountAdjustable;

/** Reads pending fixed counts even before the next layout pass. */
final class GridLaneAdjuster implements LaneCountAdjustable {
    private final GridLayoutManager mLayout;

    GridLaneAdjuster(final GridLayoutManager layout) {
        mLayout = layout;
    }

    @Override
    public int getLaneCount() {
        return mLayout.getRequestedOrResolvedLaneCount();
    }

    @Override
    public void setFixedLaneCount(final int count) {
        mLayout.setFixedLaneCount(count);
    }
}
