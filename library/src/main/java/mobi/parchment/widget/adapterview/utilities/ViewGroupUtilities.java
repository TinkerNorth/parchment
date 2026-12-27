// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.utilities;

import android.view.View;
import android.view.ViewGroup;

/** Measurement helpers for reading {@link ViewGroup} dimensions with or without padding. */
public class ViewGroupUtilities {

    /** Creates a view-group measurement helper instance. */
    public ViewGroupUtilities() {}

    /**
     * Returns the measured height size component of a view group.
     *
     * @param viewGroup measured container
     * @return measured height in pixels
     */
    public static int getViewGroupMeasuredHeight(final ViewGroup viewGroup) {
        final int viewGroupHeightMeasureSpec = viewGroup.getMeasuredHeight();
        final int viewGroupHeightSize = View.MeasureSpec.getSize(viewGroupHeightMeasureSpec);
        return viewGroupHeightSize;
    }

    /**
     * Returns the measured width size component of a view group.
     *
     * @param viewGroup measured container
     * @return measured width in pixels
     */
    public static int getViewGroupMeasuredWidth(final ViewGroup viewGroup) {
        final int viewGroupWidthMeasureSpec = viewGroup.getMeasuredWidth();
        final int viewGroupWidthSize = View.MeasureSpec.getSize(viewGroupWidthMeasureSpec);
        return viewGroupWidthSize;
    }

    /**
     * Returns the measured width of a view group excluding horizontal padding.
     *
     * @param viewGroup measured container
     * @return padded width in pixels
     */
    public static int getViewGroupMeasuredWidthPadding(final ViewGroup viewGroup) {
        final int viewGroupWidthSize = getViewGroupMeasuredWidth(viewGroup);
        final int paddingRight = viewGroup.getPaddingRight();
        final int paddingLeft = viewGroup.getPaddingLeft();
        return (int) Math.max(0L, (long) viewGroupWidthSize - paddingLeft - paddingRight);
    }

    /**
     * Returns the measured height of a view group excluding vertical padding.
     *
     * @param viewGroup measured container
     * @return padded height in pixels
     */
    public static int getViewGroupMeasuredHeightPadding(final ViewGroup viewGroup) {

        final int viewGroupHeightSize = getViewGroupMeasuredHeight(viewGroup);
        final int paddingTop = viewGroup.getPaddingTop();
        final int paddingBottom = viewGroup.getPaddingBottom();
        return (int) Math.max(0L, (long) viewGroupHeightSize - paddingBottom - paddingTop);
    }
}
