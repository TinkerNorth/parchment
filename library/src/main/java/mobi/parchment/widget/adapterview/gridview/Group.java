// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** One laid-out row or column cell of views inside {@link GridView}. */
public class Group {

    private static final int NO_PIXEL = 0;
    private static final int FIRST_VIEW_INDEX = 0;
    private static final int SECOND_VIEW_INDEX = 1;

    private final List<View> mViews = new ArrayList<View>();

    /**
     * Returns a shallow copy of the child views in this group.
     *
     * @return list of child views
     */
    public List<View> getViews() {
        return new ArrayList<View>(mViews);
    }

    /**
     * Returns the child view at the given group-local index.
     *
     * @param index zero-based index within this group
     * @return child view at {@code index}
     */
    public View getView(final int index) {
        return mViews.get(index);
    }

    private final boolean mIsVerticalScroll;

    private int mFirstPosition;

    /**
     * Creates an empty grid group.
     *
     * @param isVerticalScroll {@code true} for a vertical grid row, {@code false} for a horizontal
     *     grid column
     */
    public Group(final boolean isVerticalScroll) {
        this(isVerticalScroll, 0);
    }

    Group(final boolean isVerticalScroll, final int firstPosition) {
        mFirstPosition = firstPosition;
        mIsVerticalScroll = isVerticalScroll;
    }

    int firstPosition() {
        return mFirstPosition;
    }

    void reset(final int firstPosition) {
        mViews.clear();
        mFirstPosition = firstPosition;
    }

    boolean isVerticalScroll() {
        return mIsVerticalScroll;
    }

    /**
     * Returns the minimum top edge across all views in this group.
     *
     * @return top coordinate in pixels, or {@code 0} when empty
     */
    public int getTop() {
        if (mViews.isEmpty()) return NO_PIXEL;

        int lowestPixel = mViews.get(FIRST_VIEW_INDEX).getTop();
        for (int viewIndex = SECOND_VIEW_INDEX; viewIndex < mViews.size(); viewIndex++) {
            final int top = mViews.get(viewIndex).getTop();
            if (top < lowestPixel) lowestPixel = top;
        }
        return lowestPixel;
    }

    /**
     * Returns the minimum left edge across all views in this group.
     *
     * @return left coordinate in pixels, or {@code 0} when empty
     */
    public int getLeft() {
        if (mViews.isEmpty()) return NO_PIXEL;

        int lowestPixel = mViews.get(FIRST_VIEW_INDEX).getLeft();
        for (int viewIndex = SECOND_VIEW_INDEX; viewIndex < mViews.size(); viewIndex++) {
            final int left = mViews.get(viewIndex).getLeft();
            if (left < lowestPixel) lowestPixel = left;
        }
        return lowestPixel;
    }

    /**
     * Returns the maximum bottom edge across all views in this group.
     *
     * @return bottom coordinate in pixels, or {@code 0} when empty
     */
    public int getBottom() {
        if (mViews.isEmpty()) return NO_PIXEL;

        int highestPixel = mViews.get(FIRST_VIEW_INDEX).getBottom();
        for (int viewIndex = SECOND_VIEW_INDEX; viewIndex < mViews.size(); viewIndex++) {
            final int bottom = mViews.get(viewIndex).getBottom();
            if (bottom > highestPixel) highestPixel = bottom;
        }
        return highestPixel;
    }

    /**
     * Returns the maximum right edge across all views in this group.
     *
     * @return right coordinate in pixels, or {@code 0} when empty
     */
    public int getRight() {
        if (mViews.isEmpty()) return NO_PIXEL;

        int highestPixel = mViews.get(FIRST_VIEW_INDEX).getRight();
        for (int viewIndex = SECOND_VIEW_INDEX; viewIndex < mViews.size(); viewIndex++) {
            final int right = mViews.get(viewIndex).getRight();
            if (right > highestPixel) highestPixel = right;
        }
        return highestPixel;
    }

    /**
     * Returns the combined measured height of this group.
     *
     * @return measured height in pixels
     */
    public int getMeasuredHeight() {
        int groupHeight = 0;
        for (final View view : mViews) {
            final int height = view.getMeasuredHeight();

            if (mIsVerticalScroll) {
                if (height > groupHeight) {
                    groupHeight = height;
                }
            } else {
                groupHeight += height;
            }
        }
        return groupHeight;
    }

    /**
     * Returns the combined measured width of this group.
     *
     * @return measured width in pixels
     */
    public int getMeasuredWidth() {
        int groupWidth = 0;
        for (final View view : mViews) {
            final int width = view.getMeasuredWidth();

            if (!mIsVerticalScroll) {
                if (width > groupWidth) {
                    groupWidth = width;
                }
            } else {
                groupWidth += width;
            }
        }
        return groupWidth;
    }

    /**
     * Returns the widest view representing this group along the horizontal axis.
     *
     * @return widest child view, or {@code null} when empty
     */
    public View getHorizontalScrollRepresentative() {
        return getWidestView();
    }

    private View getWidestView() {
        int fattestWidth = 0;
        View fattestView = null;

        for (final View view : mViews) {
            final int width = view.getWidth();

            if (width > fattestWidth) {
                fattestWidth = width;
                fattestView = view;
            }
        }

        return fattestView;
    }

    /**
     * Returns the tallest view representing this group along the vertical axis.
     *
     * @return tallest child view, or {@code null} when empty
     */
    public View getVerticalScrollRepresentative() {
        return getTallestView();
    }

    private View getTallestView() {
        int tallestHeight = 0;
        View tallestView = null;

        for (final View view : mViews) {
            final int height = view.getHeight();

            if (height > tallestHeight) {
                tallestHeight = height;
                tallestView = view;
            }
        }

        return tallestView;
    }

    /**
     * Returns the last child view in this group.
     *
     * @return last view, or {@code null} when empty
     */
    public View getLastView() {
        if (mViews.isEmpty()) {
            return null;
        }
        final int lastIndex = mViews.size() - 1;
        return mViews.get(lastIndex);
    }

    /**
     * Returns the first child view in this group.
     *
     * @return first view, or {@code null} when empty
     */
    public View getFirstView() {
        if (mViews.isEmpty()) {
            return null;
        }
        return mViews.get(FIRST_VIEW_INDEX);
    }

    /** Removes all child views from this group. */
    public void clear() {
        mViews.clear();
    }

    /**
     * Returns the number of child views in this group.
     *
     * @return child view count
     */
    public int getNumberOfItems() {
        return mViews.size();
    }

    /**
     * Appends a child view to this group.
     *
     * @param view child view to add
     */
    public void addView(final View view) {
        mViews.add(view);
    }

    /**
     * Returns the total measured breadth across views and inter-item spacing.
     *
     * @param cellSpacing spacing between adjacent views in pixels
     * @return total breadth in pixels
     */
    public int getBreadth(final int cellSpacing) {
        int breadth = 0;

        for (final View view : mViews) {
            if (!mIsVerticalScroll) {
                final int height = view.getMeasuredHeight();
                breadth += height;
            } else {
                final int width = view.getMeasuredWidth();
                breadth += width;
            }
        }
        final int numberOfCellSpacings = Math.max(0, mViews.size() - 1);
        final int cellSpacingBreadth = numberOfCellSpacings * cellSpacing;

        return breadth + cellSpacingBreadth;
    }

    /**
     * Returns whether this group contains no views.
     *
     * @return {@code true} when empty
     */
    public boolean isEmpty() {
        return mViews.isEmpty();
    }
}
