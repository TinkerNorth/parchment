// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Immutable layout configuration shared by {@link LayoutManager} implementations. */
public class LayoutManagerAttributes {

    private static class DefaultValues {
        private static final SnapPosition SNAP_POSITION = SnapPosition.center;
        private static final int VIEW_PAGER_INTERVAL = 0;
    }

    private final boolean mIsCircularScroll;
    private final boolean mIsViewPager;
    private final boolean mIsVertical;
    private final int mViewPagerInterval;
    private final boolean mSnapToPosition;
    private final SnapPosition mSnapPosition;
    private final boolean mScrollWithinContent;
    private final int mCellSpacing;
    private final boolean mSelectOnSnap;
    private final boolean mSelectWhileScrolling;

    /**
     * Creates immutable layout manager attributes.
     *
     * @param isCircularScroll {@code true} to wrap endlessly
     * @param snapToPosition {@code true} to snap resting cells
     * @param isViewPager {@code true} to advance one page per fling
     * @param viewPagerInterval fixed cells per page, or {@code 0} for viewport paging
     * @param snapPosition snap alignment mode, defaulting to {@link SnapPosition#center} if {@code
     *     null}
     * @param scrollWithinContent {@code true} to bound scrolling within finite content
     * @param cellSpacing spacing between cells in pixels
     * @param selectOnSnap {@code true} to update selection when settling
     * @param selectWhileScrolling {@code true} to update selection while scrolling
     * @param isVertical {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public LayoutManagerAttributes(
            final boolean isCircularScroll,
            final boolean snapToPosition,
            final boolean isViewPager,
            final int viewPagerInterval,
            final SnapPosition snapPosition,
            final boolean scrollWithinContent,
            final int cellSpacing,
            final boolean selectOnSnap,
            final boolean selectWhileScrolling,
            final boolean isVertical) {
        super();

        if (snapPosition != null) mSnapPosition = snapPosition;
        else mSnapPosition = DefaultValues.SNAP_POSITION;

        mViewPagerInterval = Math.max(viewPagerInterval, DefaultValues.VIEW_PAGER_INTERVAL);
        mIsViewPager = isViewPager;
        mIsCircularScroll = isCircularScroll;
        mSnapToPosition = snapToPosition;
        mScrollWithinContent = scrollWithinContent;
        mCellSpacing = cellSpacing;
        mSelectOnSnap = selectOnSnap;
        mIsVertical = isVertical;
        mSelectWhileScrolling = selectWhileScrolling;
    }

    /**
     * Returns whether circular wraparound scrolling is enabled.
     *
     * @return {@code true} for circular scrolling
     */
    public boolean isCircularScroll() {
        return mIsCircularScroll;
    }

    /**
     * Returns whether cells snap into alignment when scrolling settles.
     *
     * @return {@code true} when snapping is enabled
     */
    public boolean isSnapToPosition() {
        return mSnapToPosition;
    }

    /**
     * Returns the configured snap alignment mode.
     *
     * @return snap position mode
     */
    public SnapPosition getSnapPosition() {
        return mSnapPosition;
    }

    /**
     * Returns whether selection updates when scrolling settles on a cell.
     *
     * @return {@code true} to select on snap
     */
    public boolean selectOnSnap() {
        return mSelectOnSnap;
    }

    /**
     * Returns the spacing between adjacent cells in pixels.
     *
     * @return cell spacing in pixels
     */
    public int getCellSpacing() {
        return mCellSpacing;
    }

    /**
     * Returns whether pager fling mode is enabled.
     *
     * @return {@code true} for pager mode
     */
    public boolean isViewPager() {
        return mIsViewPager;
    }

    /**
     * Returns the configured pager cell step, or {@code 0} for viewport-sized paging.
     *
     * @return nonnegative pager interval
     */
    public int getViewPagerInterval() {
        return mViewPagerInterval;
    }

    /**
     * Returns whether the collection scrolls vertically.
     *
     * @return {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public boolean isVertical() {
        return mIsVertical;
    }

    /**
     * Returns whether the snap position is {@link SnapPosition#onScreen}.
     *
     * @return {@code true} for on-screen snapping
     */
    public boolean isSnapPositionOnScreen() {
        return mSnapPosition == SnapPosition.onScreen;
    }

    /**
     * Returns whether selection updates continuously during scrolling.
     *
     * @return {@code true} to select while scrolling
     */
    public boolean selectWhileScrolling() {
        return mSelectWhileScrolling;
    }

    /**
     * Returns whether scrolling is clamped inside finite content bounds.
     *
     * @return {@code true} when bounded to content edges
     */
    public boolean scrollWithinContent() {
        return mScrollWithinContent;
    }
}
