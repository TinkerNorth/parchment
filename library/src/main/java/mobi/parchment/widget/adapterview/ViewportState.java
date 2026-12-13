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

    /**
     * Returns an immutable viewport snapshot, reusing {@code previous} when all values match.
     *
     * @param previous prior snapshot to reuse if unchanged
     * @param first first visible adapter position, or {@code -1}
     * @param last last visible adapter position, or {@code -1}
     * @param firstEdge leading physical edge of the first visible item relative to padding
     * @param count total adapter item count
     * @param width padded viewport width in pixels
     * @param height padded viewport height in pixels
     * @param offset exact scroll coordinate in pixels, or {@link
     *     AbstractAdapterView#UNKNOWN_SCROLL_OFFSET}
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param motion current scroll motion state
     * @return matching prior snapshot or a new immutable instance
     */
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

    /**
     * First visible adapter position, or -1 for an empty viewport.
     *
     * @return first visible adapter position, or {@code -1}
     */
    public int getFirstVisiblePosition() {
        return mFirst;
    }

    /**
     * Last visible adapter position. Circular endpoints may wrap.
     *
     * @return last visible adapter position, or {@code -1}
     */
    public int getLastVisiblePosition() {
        return mLast;
    }

    /**
     * Physical leading edge of the first visible item relative to padding, or zero without a drawn
     * item.
     *
     * @return leading edge offset in pixels
     */
    public int getFirstVisibleEdgePixels() {
        return mFirstEdge;
    }

    /**
     * Returns the adapter item count captured in this snapshot.
     *
     * @return total item count
     */
    public int getItemCount() {
        return mCount;
    }

    /**
     * Returns the padded viewport width in pixels.
     *
     * @return padded width in pixels
     */
    public int getWidthPixels() {
        return mWidth;
    }

    /**
     * Returns the padded viewport height in pixels.
     *
     * @return padded height in pixels
     */
    public int getHeightPixels() {
        return mHeight;
    }

    /**
     * Signed exact scroll coordinate, or AbstractAdapterView.UNKNOWN_SCROLL_OFFSET.
     *
     * @return scroll coordinate in pixels, or {@link AbstractAdapterView#UNKNOWN_SCROLL_OFFSET}
     */
    public long getScrollOffsetPixels() {
        return mOffset;
    }

    /**
     * Returns whether the host collection scrolls vertically.
     *
     * @return {@code true} for vertical scrolling, {@code false} for horizontal
     */
    public boolean isVertical() {
        return mVertical;
    }

    /**
     * Returns the scroll motion state at the time of capture.
     *
     * @return scroll motion state
     */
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
