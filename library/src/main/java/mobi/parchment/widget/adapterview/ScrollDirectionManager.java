// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

/**
 * Abstracts physical and logical scroll/breadth coordinates for vertical and horizontal layouts.
 */
public class ScrollDirectionManager {

    private boolean mIsVerticalScroll;
    private boolean mReversed;
    private boolean mReverseReadingLine;
    private int mViewport;
    private ChildOffsetObserver mOffsetObserver;

    final void setChildOffsetObserver(final ChildOffsetObserver observer) {
        mOffsetObserver = observer;
    }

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

    /**
     * Returns whether logical scroll coordinates are physically mirrored.
     *
     * @return {@code true} when reversed or logical RTL is active
     */
    public final boolean reversed() {
        return mReversed;
    }

    final int delta(final int distance) {
        return mReversed
                ? (distance == Integer.MIN_VALUE ? Integer.MAX_VALUE : -distance)
                : distance;
    }

    /**
     * Converts a physical/logical interval into its leading edge coordinate.
     *
     * @param start interval start coordinate in pixels
     * @param end interval end coordinate in pixels
     * @return leading coordinate in pixels
     */
    public int start(final int start, final int end) {
        return mReversed ? mViewport - end : start;
    }

    /**
     * Converts a physical/logical interval into its trailing edge coordinate.
     *
     * @param start interval start coordinate in pixels
     * @param end interval end coordinate in pixels
     * @return trailing coordinate in pixels
     */
    public int end(final int start, final int end) {
        return mReversed ? mViewport - start : end;
    }

    /**
     * Lays out a child view using logical scroll-axis and breadth-axis bounds.
     *
     * @param child child view to position
     * @param start leading coordinate along the scroll axis in pixels
     * @param end trailing coordinate along the scroll axis in pixels
     * @param breadthStart leading coordinate along the breadth axis in pixels
     * @param breadthEnd trailing coordinate along the breadth axis in pixels
     */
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

    /**
     * Creates a direction manager for the given scroll orientation.
     *
     * @param isVerticalScroll {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public ScrollDirectionManager(final boolean isVerticalScroll) {
        mIsVerticalScroll = isVerticalScroll;
    }

    /**
     * Creates a direction manager from layout attributes.
     *
     * @param attributes layout attributes specifying scroll orientation
     */
    public ScrollDirectionManager(final LayoutManagerAttributes attributes) {
        mIsVerticalScroll = attributes.isVertical();
    }

    final void setVerticalScroll(final boolean vertical) {
        mIsVerticalScroll = vertical;
    }

    /**
     * Returns whether this manager operates on a vertical scroll axis.
     *
     * @return {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public boolean isVerticalScroll() {
        return mIsVerticalScroll;
    }

    /**
     * Translates a child view along the scroll axis.
     *
     * @param view child view to offset
     * @param displacement signed logical displacement in pixels
     */
    public void offsetView(final View view, final int displacement) {
        final int physical = delta(displacement);
        if (isVerticalScroll()) {
            offsetView(view, 0, physical);
        } else {
            offsetView(view, physical, 0);
        }
    }

    /**
     * Translates a child view by explicit physical pixel offsets along both axes.
     *
     * @param view child view to offset
     * @param dx horizontal pixel delta
     * @param dy vertical pixel delta
     */
    public void offsetView(final View view, final int dx, final int dy) {
        if (dx == 0 && dy == 0) {
            return;
        }
        final ChildOffsetObserver observer;
        if (mOffsetObserver != null) {
            observer = mOffsetObserver;
        } else {
            final ViewParent parent = view.getParent();
            observer = parent instanceof ChildOffsetObserver ? (ChildOffsetObserver) parent : null;
        }
        final View previousOffsetChild = observer != null ? observer.beginChildOffset(view) : null;
        try {
            if (dx != 0) {
                view.offsetLeftAndRight(dx);
            }
            if (dy != 0) {
                view.offsetTopAndBottom(dy);
            }
        } finally {
            if (observer != null) {
                observer.endChildOffset(previousOffsetChild);
            }
        }
    }

    /**
     * Returns the view's leading edge coordinate along the scroll axis.
     *
     * @param view laid-out child view
     * @return leading coordinate in pixels
     */
    public int getViewStart(final View view) {
        return mIsVerticalScroll
                ? start(view.getTop(), view.getBottom())
                : start(view.getLeft(), view.getRight());
    }

    /**
     * Returns the view's trailing edge coordinate along the scroll axis.
     *
     * @param view laid-out child view
     * @return trailing coordinate in pixels
     */
    public int getViewEnd(final View view) {
        return mIsVerticalScroll
                ? end(view.getTop(), view.getBottom())
                : end(view.getLeft(), view.getRight());
    }

    /**
     * Returns the view's measured extent along the scroll axis.
     *
     * @param view measured child view
     * @return measured extent in pixels
     */
    public int getViewSize(final View view) {
        if (isVerticalScroll()) return view.getMeasuredHeight();
        return view.getMeasuredWidth();
    }

    /**
     * Returns the view's leading edge coordinate along the breadth axis.
     *
     * @param view laid-out child view
     * @return breadth start coordinate in pixels
     */
    public int getViewBreadthStart(final View view) {
        if (isVerticalScroll()) return view.getLeft();
        return view.getTop();
    }

    /**
     * Returns the view's trailing edge coordinate along the breadth axis.
     *
     * @param view laid-out child view
     * @return breadth end coordinate in pixels
     */
    public int getViewBreadthEnd(final View view) {
        if (isVerticalScroll()) return view.getRight();
        return view.getBottom();
    }

    /**
     * Returns the view's measured extent perpendicular to the scroll axis.
     *
     * @param view measured child view
     * @return measured breadth in pixels
     */
    public int getViewBreadth(final View view) {
        if (isVerticalScroll()) return view.getMeasuredWidth();
        return view.getMeasuredHeight();
    }

    /**
     * Returns the host view group's measured extent along the scroll axis.
     *
     * @param viewGroup measured host container
     * @return measured size in pixels
     */
    public int getViewGroupSize(final ViewGroup viewGroup) {
        if (isVerticalScroll()) return View.MeasureSpec.getSize(viewGroup.getMeasuredHeight());
        return View.MeasureSpec.getSize(viewGroup.getMeasuredWidth());
    }

    /**
     * Returns the host view group's laid-out extent along the scroll axis.
     *
     * @param viewGroup laid-out host container
     * @return laid-out size in pixels
     */
    public int getViewGroupLaidOutSize(final ViewGroup viewGroup) {
        if (isVerticalScroll()) return viewGroup.getHeight();
        return viewGroup.getWidth();
    }

    /**
     * Returns the sum of padding perpendicular to the scroll axis.
     *
     * @param viewGroup host container
     * @return combined breadth padding in pixels
     */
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

    /**
     * Selects the measure spec corresponding to the scroll axis.
     *
     * @param widthMeasureSpec horizontal measure specification
     * @param heightMeasureSpec vertical measure specification
     * @return scroll-axis measure specification
     */
    public int getSizeMeasureSpec(final int widthMeasureSpec, final int heightMeasureSpec) {
        if (isVerticalScroll()) return heightMeasureSpec;
        return widthMeasureSpec;
    }

    /**
     * Selects the measure spec perpendicular to the scroll axis.
     *
     * @param widthMeasureSpec horizontal measure specification
     * @param heightMeasureSpec vertical measure specification
     * @return breadth-axis measure specification
     */
    public int getBreadthMeasureSpec(final int widthMeasureSpec, final int heightMeasureSpec) {
        if (isVerticalScroll()) return widthMeasureSpec;
        return heightMeasureSpec;
    }

    /**
     * Maps scroll-axis size and breadth back to physical width.
     *
     * @param size extent along the scroll axis in pixels
     * @param breadth extent perpendicular to the scroll axis in pixels
     * @return width in pixels
     */
    public int toWidth(final int size, final int breadth) {
        if (isVerticalScroll()) return breadth;
        return size;
    }

    /**
     * Maps scroll-axis size and breadth back to physical height.
     *
     * @param size extent along the scroll axis in pixels
     * @param breadth extent perpendicular to the scroll axis in pixels
     * @return height in pixels
     */
    public int toHeight(final int size, final int breadth) {
        if (isVerticalScroll()) return size;
        return breadth;
    }

    /**
     * Computes the scroll-axis extent of a layout rectangle.
     *
     * @param left left coordinate in pixels
     * @param top top coordinate in pixels
     * @param right right coordinate in pixels
     * @param bottom bottom coordinate in pixels
     * @return scroll-axis extent in pixels
     */
    public int getDrawSize(int left, int top, int right, int bottom) {
        if (isVerticalScroll()) return bottom - top;
        return right - left;
    }

    /**
     * Computes the breadth-axis extent of a layout rectangle.
     *
     * @param left left coordinate in pixels
     * @param top top coordinate in pixels
     * @param right right coordinate in pixels
     * @param bottom bottom coordinate in pixels
     * @return breadth-axis extent in pixels
     */
    public int getDrawBreadth(int left, int top, int right, int bottom) {
        if (isVerticalScroll()) return right - left;
        return bottom - top;
    }

    /**
     * Returns a drawable's intrinsic dimension along the scroll axis.
     *
     * @param drawable drawable to inspect
     * @return intrinsic size in pixels
     */
    public int getDrawableSize(final Drawable drawable) {
        if (isVerticalScroll()) return drawable.getIntrinsicHeight();
        return drawable.getIntrinsicWidth();
    }

    /**
     * Writes physical canvas bounds from logical scroll-axis and breadth-axis intervals.
     *
     * @param bounds rectangle to populate
     * @param start leading coordinate along the scroll axis in pixels
     * @param end trailing coordinate along the scroll axis in pixels
     * @param breadthStart leading coordinate along the breadth axis in pixels
     * @param breadthEnd trailing coordinate along the breadth axis in pixels
     */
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
