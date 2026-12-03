// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.playground;

import mobi.parchment.sample.R;

public enum Cell {
    horizontal(R.layout.list_item_horizontal_picture, Extent.fixed),
    verticalList(R.layout.list_item_vertical_picture, Extent.fixed),
    verticalGrid(R.layout.list_item_gridview_picture, Extent.wrapsTheCaption),
    pattern(R.layout.list_item_gridpatternview_picture, Extent.fixed);

    public enum Extent {
        fixed,
        wrapsTheCaption
    }

    private final int mLayoutResourceId;
    private final Extent mExtentAlongTheScrollAxis;

    Cell(final int layoutResourceId, final Extent extentAlongTheScrollAxis) {
        mLayoutResourceId = layoutResourceId;
        mExtentAlongTheScrollAxis = extentAlongTheScrollAxis;
    }

    public int getLayoutResourceId() {
        return mLayoutResourceId;
    }

    public boolean variesAlongTheScrollAxis() {
        return mExtentAlongTheScrollAxis == Extent.wrapsTheCaption;
    }
}
