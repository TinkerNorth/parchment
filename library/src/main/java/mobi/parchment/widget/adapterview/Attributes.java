// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import mobi.parchment.R;

/** Parsed shared XML attributes for Parchment collection views. */
public class Attributes {

    private static class DefaultValues {
        private static final int CELL_SPACING = 0;
        private static final int VIEW_PAGER_INTERVAL = 0;
        private static final Orientation ORIENTATION = Orientation.vertical;
        private static final boolean IS_CIRCULAR_SCROLL = false;
        private static final boolean SNAP_TO_POSITION = false;
        private static final boolean IS_VIEW_PAGER = false;
        private static final boolean SELECT_ON_SNAP = false;
        private static final SnapPosition SNAP_POSITION = SnapPosition.center;
        private static final boolean SELECT_WHILE_SCROLLING = false;
        private static final boolean SCROLL_WITHIN_CONTENT = false;
        private static final Drawable DIVIDER = null;
        private static final int DIVIDER_SIZE = CellDivider.INTRINSIC_SIZE;
        private static final int NO_DIVIDER_SIZE = 0;
    }

    private Orientation mOrientation;
    private boolean mIsCircularScroll;
    private boolean mSnapToPosition;
    private SnapPosition mSnapPosition;
    private float mCellSpacing;
    private boolean mSelectOnSnap;
    private boolean mIsVertical;
    private boolean mSelectWhileScrolling;
    private boolean mScrollWithinContent;

    private boolean mIsViewPager;
    private int mViewPagerInterval;
    private Drawable mDivider;
    private int mDividerSize;

    /**
     * Parses shared Parchment XML attributes.
     *
     * @param context view context
     * @param attributeSet XML attribute set, or {@code null}
     */
    public Attributes(final Context context, final AttributeSet attributeSet) {
        initialize(context, attributeSet);
    }

    private void initialize(Context context, AttributeSet attributeSet) {
        if (attributeSet != null) {
            final TypedArray typedArray =
                    context.getTheme()
                            .obtainStyledAttributes(attributeSet, R.styleable.ListView, 0, 0);

            try {
                final int snapPositionOrdinal =
                        typedArray.getInteger(
                                R.styleable.ListView_parchment_snapPosition,
                                SnapPosition.onScreen.ordinal());
                final SnapPosition[] snapPositionValues = SnapPosition.values();
                if (snapPositionValues.length > snapPositionOrdinal && snapPositionOrdinal >= 0)
                    mSnapPosition = SnapPosition.values()[snapPositionOrdinal];
                else mSnapPosition = DefaultValues.SNAP_POSITION;

                mIsViewPager =
                        typedArray.getBoolean(
                                R.styleable.ListView_parchment_isViewPager,
                                DefaultValues.IS_VIEW_PAGER);
                final int viewPagerInterval =
                        typedArray.getInteger(
                                R.styleable.ListView_parchment_viewPagerInterval,
                                DefaultValues.VIEW_PAGER_INTERVAL);
                mViewPagerInterval = Math.max(viewPagerInterval, DefaultValues.VIEW_PAGER_INTERVAL);
                mIsCircularScroll =
                        typedArray.getBoolean(
                                R.styleable.ListView_parchment_isCircularScroll,
                                DefaultValues.IS_CIRCULAR_SCROLL);
                mSnapToPosition =
                        typedArray.getBoolean(
                                R.styleable.ListView_parchment_snapToPosition,
                                DefaultValues.SNAP_TO_POSITION);
                mCellSpacing =
                        typedArray.getDimensionPixelSize(
                                R.styleable.ListView_parchment_cellSpacing,
                                DefaultValues.CELL_SPACING);
                mSelectOnSnap =
                        typedArray.getBoolean(
                                R.styleable.ListView_parchment_selectOnSnap,
                                DefaultValues.SELECT_ON_SNAP);
                mSelectWhileScrolling =
                        typedArray.getBoolean(
                                R.styleable.ListView_parchment_selectWhileScrolling,
                                DefaultValues.SELECT_WHILE_SCROLLING);
                mScrollWithinContent =
                        typedArray.getBoolean(
                                R.styleable.ListView_parchment_scrollWithinContent,
                                DefaultValues.SCROLL_WITHIN_CONTENT);
                mDivider = typedArray.getDrawable(R.styleable.ListView_parchment_divider);
                mDividerSize = getDividerSize(typedArray);

                final int orientationOrdinal =
                        typedArray.getInteger(
                                R.styleable.ListView_parchment_orientation,
                                DefaultValues.ORIENTATION.ordinal());
                final Orientation[] orientationValues = Orientation.values();
                if (orientationValues.length > orientationOrdinal && orientationOrdinal >= 0) {
                    mOrientation = Orientation.values()[orientationOrdinal];
                } else {
                    mOrientation = DefaultValues.ORIENTATION;
                }

            } finally {
                typedArray.recycle();
            }
        } else {
            mViewPagerInterval = DefaultValues.VIEW_PAGER_INTERVAL;
            mIsViewPager = DefaultValues.IS_VIEW_PAGER;
            mSnapPosition = DefaultValues.SNAP_POSITION;
            mIsCircularScroll = DefaultValues.IS_CIRCULAR_SCROLL;
            mSnapToPosition = DefaultValues.SNAP_TO_POSITION;

            mCellSpacing = DefaultValues.CELL_SPACING;
            mSelectOnSnap = DefaultValues.SELECT_ON_SNAP;
            mSelectWhileScrolling = DefaultValues.SELECT_WHILE_SCROLLING;
            mScrollWithinContent = DefaultValues.SCROLL_WITHIN_CONTENT;
            mOrientation = DefaultValues.ORIENTATION;
            mDivider = DefaultValues.DIVIDER;
            mDividerSize = DefaultValues.DIVIDER_SIZE;
        }

        final boolean isVertical = mOrientation == Orientation.vertical;
        mIsVertical = isVertical;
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
     * Returns whether pager fling mode is enabled.
     *
     * @return {@code true} for pager mode
     */
    public boolean isViewPager() {
        return mIsViewPager;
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
     * Returns the spacing between adjacent cells in pixels.
     *
     * @return cell spacing in pixels
     */
    public float getCellSpacing() {
        return mCellSpacing;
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
     * Returns whether selection updates when scrolling settles on a cell.
     *
     * @return {@code true} to select on snap
     */
    public boolean selectOnSnap() {
        return mSelectOnSnap;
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

    private static int getDividerSize(final TypedArray typedArray) {
        final boolean isDividerSizeDeclared =
                typedArray.hasValue(R.styleable.ListView_parchment_dividerSize);
        if (isDividerSizeDeclared) {
            return getDeclaredDividerSize(typedArray);
        }
        return DefaultValues.DIVIDER_SIZE;
    }

    private static int getDeclaredDividerSize(final TypedArray typedArray) {
        final int dividerSize =
                typedArray.getDimensionPixelSize(
                        R.styleable.ListView_parchment_dividerSize, DefaultValues.NO_DIVIDER_SIZE);
        return Math.max(dividerSize, DefaultValues.NO_DIVIDER_SIZE);
    }

    /**
     * Returns the divider drawable drawn between cells, if configured.
     *
     * @return divider drawable, or {@code null}
     */
    public Drawable getDivider() {
        return mDivider;
    }

    /**
     * Returns the divider thickness in pixels, or {@link CellDivider#INTRINSIC_SIZE}.
     *
     * @return divider thickness in pixels or intrinsic sentinel
     */
    public int getDividerSize() {
        return mDividerSize;
    }

    /**
     * Overrides the vertical scroll axis flag.
     *
     * @param isVertical {@code true} for vertical scrolling, {@code false} for horizontal
     */
    protected void setIsVertical(final boolean isVertical) {
        mIsVertical = isVertical;
    }

    /**
     * Returns the configured scroll orientation.
     *
     * @return scroll orientation
     */
    public Orientation getOrientation() {
        return mOrientation;
    }
}
