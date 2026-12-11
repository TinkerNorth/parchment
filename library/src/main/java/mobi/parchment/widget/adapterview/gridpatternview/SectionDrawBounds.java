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

    /** First global adapter position, including any header. */
    public int getFirstPosition() {
        return mFirstPosition;
    }

    /** Number of real items, including supplementary rows. */
    public int getItemCount() {
        return mItemCount;
    }

    public boolean isVertical() {
        return mVertical;
    }

    /** Inclusive natural start of the section in content pixels. */
    public long getSectionStart() {
        return mStart;
    }

    /** Exclusive natural end, before the following inter-section gap. */
    public long getSectionEnd() {
        return mEnd;
    }

    /** Content coordinate at the padded leading edge for this occurrence. */
    public long getViewportStart() {
        return mViewportStart;
    }

    public int getLeft() {
        return mLeft;
    }

    public int getTop() {
        return mTop;
    }

    public int getRight() {
        return mRight;
    }

    public int getBottom() {
        return mBottom;
    }
}
