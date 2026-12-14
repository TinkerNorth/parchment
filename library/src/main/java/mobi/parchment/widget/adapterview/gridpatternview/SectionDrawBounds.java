// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

/**
 * Immutable geometry for the visible part of a decorated section. Coordinates in host pixels use a
 * half-open rectangle. Content coordinates are measured along the scrolling axis.
 */
public final class SectionDrawBounds {
    private final int mFirstPosition, mItemCount, mLeft, mTop, mRight, mBottom;
    private final long mStart, mEnd, mViewportStart;
    private final boolean mVertical;

    SectionDrawBounds(
            final PatternChapterIndex.SectionRange section,
            final boolean vertical,
            final long leading,
            final int left,
            final int top,
            final int right,
            final int bottom) {
        mFirstPosition = section.mFirstPosition;
        mItemCount = section.mItemCount;
        mStart = section.mStart;
        mEnd = section.mOccupiedEnd;
        mVertical = vertical;
        mViewportStart = leading;
        mLeft = left;
        mTop = top;
        mRight = right;
        mBottom = bottom;
    }

    /**
     * First global adapter position, including any header.
     *
     * @return starting adapter index of the section
     */
    public int getFirstPosition() {
        return mFirstPosition;
    }

    /**
     * Number of real items, including supplementary rows.
     *
     * @return section item count
     */
    public int getItemCount() {
        return mItemCount;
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
     * Inclusive natural start of the section in content pixels.
     *
     * @return section start coordinate along the scroll axis
     */
    public long getSectionStart() {
        return mStart;
    }

    /**
     * Exclusive natural end, before the following inter-section gap.
     *
     * @return section end coordinate along the scroll axis
     */
    public long getSectionEnd() {
        return mEnd;
    }

    /**
     * Content coordinate at the padded leading edge for this occurrence.
     *
     * @return viewport start coordinate in content pixels
     */
    public long getViewportStart() {
        return mViewportStart;
    }

    /**
     * Returns the visible left edge in host coordinates.
     *
     * @return left coordinate in pixels
     */
    public int getLeft() {
        return mLeft;
    }

    /**
     * Returns the visible top edge in host coordinates.
     *
     * @return top coordinate in pixels
     */
    public int getTop() {
        return mTop;
    }

    /**
     * Returns the visible right edge in host coordinates.
     *
     * @return right coordinate in pixels
     */
    public int getRight() {
        return mRight;
    }

    /**
     * Returns the visible bottom edge in host coordinates.
     *
     * @return bottom coordinate in pixels
     */
    public int getBottom() {
        return mBottom;
    }
}
