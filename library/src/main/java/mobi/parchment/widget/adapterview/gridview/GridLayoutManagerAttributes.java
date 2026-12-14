// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.Orientation;
import mobi.parchment.widget.adapterview.SnapPosition;

/** Immutable configuration attributes for {@link GridLayoutManager}. */
public class GridLayoutManagerAttributes extends LayoutManagerAttributes {
    private final int mNumberOfViewsPerCell;
    private final Orientation mOrientation;
    private final boolean mIsLeft;
    private final boolean mIsRight;
    private final boolean mIsTop;
    private final boolean mIsBottom;

    /**
     * Creates immutable grid layout manager attributes.
     *
     * @param numberOfViewsPerCell number of lanes per grid cell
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
     * @param isTop {@code true} for top gravity
     * @param isBottom {@code true} for bottom gravity
     * @param isLeft {@code true} for left gravity
     * @param isRight {@code true} for right gravity
     */
    public GridLayoutManagerAttributes(
            final int numberOfViewsPerCell,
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
            final boolean isTop,
            final boolean isBottom,
            final boolean isLeft,
            final boolean isRight) {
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
        mNumberOfViewsPerCell = numberOfViewsPerCell;
        if (isVertical) {
            mOrientation = Orientation.vertical;
        } else {
            mOrientation = Orientation.horizontal;
        }
        mIsTop = isTop;
        mIsBottom = isBottom;
        mIsLeft = isLeft;
        mIsRight = isRight;
    }

    /**
     * Returns the configured lane count per grid cell.
     *
     * @return positive lane count
     */
    public int getNumberOfViewsPerCell() {
        return mNumberOfViewsPerCell;
    }

    /**
     * Returns the primary scroll orientation.
     *
     * @return scroll orientation
     */
    public Orientation getOrientation() {
        return mOrientation;
    }

    /**
     * Returns whether top gravity is enabled.
     *
     * @return {@code true} when top-aligned
     */
    public boolean isTop() {
        return mIsTop;
    }

    /**
     * Returns whether bottom gravity is enabled.
     *
     * @return {@code true} when bottom-aligned
     */
    public boolean isBottom() {
        return mIsBottom;
    }

    /**
     * Returns whether left gravity is enabled.
     *
     * @return {@code true} when left-aligned
     */
    public boolean isLeft() {
        return mIsLeft;
    }

    /**
     * Returns whether right gravity is enabled.
     *
     * @return {@code true} when right-aligned
     */
    public boolean isRight() {
        return mIsRight;
    }
}
