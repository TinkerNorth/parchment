// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.SnapPosition;

/** Immutable configuration attributes for {@link GridPatternLayoutManager}. */
public class GridPatternLayoutManagerAttributes extends LayoutManagerAttributes {
    private final float mRatio;

    /**
     * Creates immutable pattern layout manager attributes.
     *
     * @param isCircularScroll {@code true} to wrap endlessly
     * @param snapToPosition {@code true} to snap resting cells
     * @param isViewPager {@code true} to advance one page per fling
     * @param viewPagerInterval fixed cells per page, or {@code 0} for viewport paging
     * @param snapPosition snap alignment mode
     * @param scrollWithinContent {@code true} to bound scrolling within finite content
     * @param cellSpacing spacing between cells in pixels
     * @param selectOnSnap {@code true} to update selection when settling
     * @param selectWhileScrolling {@code true} to update selection while scrolling
     * @param isVertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param ratio height-to-width ratio of one pattern grid unit
     */
    public GridPatternLayoutManagerAttributes(
            final boolean isCircularScroll,
            final boolean snapToPosition,
            final boolean isViewPager,
            final int viewPagerInterval,
            final SnapPosition snapPosition,
            final boolean scrollWithinContent,
            final int cellSpacing,
            final boolean selectOnSnap,
            final boolean selectWhileScrolling,
            final boolean isVertical,
            final float ratio) {
        super(
                isCircularScroll,
                snapToPosition,
                isViewPager,
                viewPagerInterval,
                snapPosition,
                scrollWithinContent,
                cellSpacing,
                selectOnSnap,
                selectWhileScrolling,
                isVertical);
        mRatio = ratio;
    }

    /**
     * Returns the tile aspect ratio along the scrolling axis.
     *
     * @return height-to-width ratio of one pattern grid unit
     */
    public float getRatio() {
        return mRatio;
    }
}
