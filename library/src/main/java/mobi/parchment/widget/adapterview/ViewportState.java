// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.RestrictTo;

/** Immutable committed collection geometry and motion. Dimensions exclude the host padding. */
public final class ViewportState {
    /** No collection layout is available. */
    public static final ViewportState EMPTY =
            new ViewportState(
                    -1,
                    -1,
                    0,
                    0,
                    0,
                    0,
                    AbstractAdapterView.UNKNOWN_SCROLL_OFFSET,
                    false,
                    ScrollState.idle);

    private final int mFirst;
    private final int mLast;
    private final int mFirstEdge;
    private final int mCount;
    private final int mWidth;
    private final int mHeight;
    private final long mOffset;
    private final boolean mVertical;
    private final ScrollState mMotion;

    private ViewportState(
            final int first,
            final int last,
            final int firstEdge,
            final int count,
            final int width,
            final int height,
            final long offset,
            final boolean vertical,
            final ScrollState motion) {
        mFirst = first;
        mLast = last;
        mFirstEdge = firstEdge;
        mCount = count;
        mWidth = width;
        mHeight = height;
        mOffset = offset;
        mVertical = vertical;
        mMotion = motion;
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static ViewportState capture(
            final ViewportState previous,
            final int first,
            final int last,
            final int firstEdge,
            final int count,
            final int width,
            final int height,
            final long offset,
            final boolean vertical,
            final ScrollState motion) {
        if (previous.matches(
                first, last, firstEdge, count, width, height, offset, vertical, motion))
            return previous;
        return new ViewportState(
                first, last, firstEdge, count, width, height, offset, vertical, motion);
    }

    private boolean matches(
            final int first,
            final int last,
            final int firstEdge,
            final int count,
            final int width,
            final int height,
            final long offset,
            final boolean vertical,
            final ScrollState motion) {
        return mFirst == first
                && mLast == last
                && mFirstEdge == firstEdge
                && mCount == count
                && mWidth == width
                && mHeight == height
                && mOffset == offset
                && mVertical == vertical
                && mMotion == motion;
    }

    /** First visible adapter position, or -1 for an empty viewport. */
    public int getFirstVisiblePosition() {
        return mFirst;
    }

    /** Last visible adapter position. Circular endpoints may wrap. */
    public int getLastVisiblePosition() {
        return mLast;
    }

    /**
     * Physical leading edge of the first visible item relative to padding, or zero without a drawn
     * item.
     */
    public int getFirstVisibleEdgePixels() {
        return mFirstEdge;
    }

    public int getItemCount() {
        return mCount;
    }

    public int getWidthPixels() {
        return mWidth;
    }

    public int getHeightPixels() {
        return mHeight;
    }

    /** Signed exact scroll coordinate, or AbstractAdapterView.UNKNOWN_SCROLL_OFFSET. */
    public long getScrollOffsetPixels() {
        return mOffset;
    }

    public boolean isVertical() {
        return mVertical;
    }

    public ScrollState getScrollState() {
        return mMotion;
    }

    @Override
    public boolean equals(final Object value) {
        if (!(value instanceof ViewportState)) return false;
        final ViewportState other = (ViewportState) value;
        return other.matches(
                mFirst, mLast, mFirstEdge, mCount, mWidth, mHeight, mOffset, mVertical, mMotion);
    }

    @Override
    public int hashCode() {
        int result = mFirst * 31 + mLast;
        result = result * 31 + mFirstEdge;
        result = result * 31 + mCount;
        result = result * 31 + mWidth;
        result = result * 31 + mHeight;
        result = result * 31 + Long.hashCode(mOffset);
        result = result * 31 + Boolean.hashCode(mVertical);
        return result * 31 + mMotion.hashCode();
    }
}
