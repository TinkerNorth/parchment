// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

public class ScrollDirectionManager {

    private final boolean mIsVerticalScroll;
    private boolean mReversed;
    private boolean mReverseReadingLine;
    private int mViewport;

    final void setOrder(final boolean reverse, final boolean logicalRtl) {
        mReverseReadingLine = reverse;
        mReversed = reverse != logicalRtl;
    }

    final boolean reversedFromReadingLine() {
        return mReverseReadingLine;
    }

    final void setViewport(final int extent) {
        mViewport = extent;
    }

    public final boolean reversed() {
        return mReversed;
    }

    final int delta(final int distance) {
        return mReversed
                ? (distance == Integer.MIN_VALUE ? Integer.MAX_VALUE : -distance)
                : distance;
    }

    public int start(final int start, final int end) {
        return mReversed ? mViewport - end : start;
    }

    public int end(final int start, final int end) {
        return mReversed ? mViewport - start : end;
    }

    public void layout(
            final View child,
            final int start,
            final int end,
            final int breadthStart,
            final int breadthEnd) {
        final int leading = start(start, end);
        final int trailing = end(start, end);
        if (mIsVerticalScroll) child.layout(breadthStart, leading, breadthEnd, trailing);
        else child.layout(leading, breadthStart, trailing, breadthEnd);
    }

    public ScrollDirectionManager(final boolean isVerticalScroll) {
        mIsVerticalScroll = isVerticalScroll;
    }

    public ScrollDirectionManager(final LayoutManagerAttributes attributes) {
        mIsVerticalScroll = attributes.isVertical();
    }

    public boolean isVerticalScroll() {
        return mIsVerticalScroll;
    }

    public void offsetView(final View view, final int displacement) {
        if (isVerticalScroll()) {
            view.offsetTopAndBottom(delta(displacement));
        } else {
            view.offsetLeftAndRight(delta(displacement));
        }
    }

    public int getViewStart(final View view) {
        return mIsVerticalScroll
                ? start(view.getTop(), view.getBottom())
                : start(view.getLeft(), view.getRight());
    }

    public int getViewEnd(final View view) {
        return mIsVerticalScroll
                ? end(view.getTop(), view.getBottom())
                : end(view.getLeft(), view.getRight());
    }

    public int getViewSize(final View view) {
        if (isVerticalScroll()) return view.getMeasuredHeight();
        return view.getMeasuredWidth();
    }

    public int getViewBreadthStart(final View view) {
        if (isVerticalScroll()) return view.getLeft();
        return view.getTop();
    }

    public int getViewBreadthEnd(final View view) {
        if (isVerticalScroll()) return view.getRight();
        return view.getBottom();
    }

    public int getViewBreadth(final View view) {
        if (isVerticalScroll()) return view.getMeasuredWidth();
        return view.getMeasuredHeight();
    }

    public int getViewGroupSize(final ViewGroup viewGroup) {
        if (isVerticalScroll()) return ViewGroupUtilities.getViewGroupMeasuredHeight(viewGroup);
        return ViewGroupUtilities.getViewGroupMeasuredWidth(viewGroup);
    }

    public int getViewGroupLaidOutSize(final ViewGroup viewGroup) {
        if (isVerticalScroll()) return viewGroup.getHeight();
        return viewGroup.getWidth();
    }

    public int getViewGroupBreadthPadding(final ViewGroup viewGroup) {
        if (isVerticalScroll()) return getHorizontalPadding(viewGroup);
        return getVerticalPadding(viewGroup);
    }

    private static int getHorizontalPadding(final ViewGroup viewGroup) {
        final int paddingLeft = viewGroup.getPaddingLeft();
        final int paddingRight = viewGroup.getPaddingRight();
        return paddingLeft + paddingRight;
    }

    private static int getVerticalPadding(final ViewGroup viewGroup) {
        final int paddingTop = viewGroup.getPaddingTop();
        final int paddingBottom = viewGroup.getPaddingBottom();
        return paddingTop + paddingBottom;
    }

    public int getSizeMeasureSpec(final int widthMeasureSpec, final int heightMeasureSpec) {
        if (isVerticalScroll()) return heightMeasureSpec;
        return widthMeasureSpec;
    }

    public int getBreadthMeasureSpec(final int widthMeasureSpec, final int heightMeasureSpec) {
        if (isVerticalScroll()) return widthMeasureSpec;
        return heightMeasureSpec;
    }

    public int toWidth(final int size, final int breadth) {
        if (isVerticalScroll()) return breadth;
        return size;
    }

    public int toHeight(final int size, final int breadth) {
        if (isVerticalScroll()) return size;
        return breadth;
    }

    public int getDrawSize(int left, int top, int right, int bottom) {
        if (isVerticalScroll()) return bottom - top;
        return right - left;
    }

    public int getDrawBreadth(int left, int top, int right, int bottom) {
        if (isVerticalScroll()) return right - left;
        return bottom - top;
    }

    public int getDrawableSize(final Drawable drawable) {
        if (isVerticalScroll()) return drawable.getIntrinsicHeight();
        return drawable.getIntrinsicWidth();
    }

    public void setDrawBounds(
            final Rect bounds,
            final int start,
            final int end,
            final int breadthStart,
            final int breadthEnd) {
        if (isVerticalScroll()) {
            setVerticalDrawBounds(
                    bounds, start(start, end), end(start, end), breadthStart, breadthEnd);
        } else {
            setHorizontalDrawBounds(
                    bounds, start(start, end), end(start, end), breadthStart, breadthEnd);
        }
    }

    private static void setVerticalDrawBounds(
            final Rect bounds,
            final int start,
            final int end,
            final int breadthStart,
            final int breadthEnd) {
        bounds.set(breadthStart, start, breadthEnd, end);
    }

    private static void setHorizontalDrawBounds(
            final Rect bounds,
            final int start,
            final int end,
            final int breadthStart,
            final int breadthEnd) {
        bounds.set(start, breadthStart, end, breadthEnd);
    }
}
