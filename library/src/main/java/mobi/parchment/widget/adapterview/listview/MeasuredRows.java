// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

/** Contiguous measured steps retained after an adapter prefix contradicts a real row. */
final class MeasuredRows {
    private static final int MAX_STEPS = 2048;
    private static final long NO_START = -1L;
    private static final int NO_POSITION = -1;

    private final long[] mBoundaries = new long[MAX_STEPS + 1];
    private int mFirst;
    private int mEnd;
    private boolean mValid;

    void observe(final int position, final int extent, final int spacing) {
        final boolean invalidExtent = extent <= 0;
        final boolean invalidSpacing = spacing < 0;
        final boolean invalidPosition = position < 0 || position == Integer.MAX_VALUE;
        if (invalidExtent || invalidSpacing || invalidPosition) {
            clear();
            return;
        }
        final long step = (long) extent + spacing;
        final boolean isEmpty = mFirst == mEnd;
        if (isEmpty) {
            resetSpan(position, step);
            return;
        }
        if (position == mEnd) {
            append(position, step);
            return;
        }
        final int nextPosition = position + 1;
        if (nextPosition == mFirst) {
            prepend(position, step);
            return;
        }
        final boolean insideSpan = position >= mFirst && position < mEnd;
        if (insideSpan && matchesRecordedStep(position, step)) {
            return;
        }
        resetSpan(position, step);
    }

    private void clear() {
        mFirst = 0;
        mEnd = 0;
        mValid = false;
    }

    private void resetSpan(final int position, final long step) {
        mValid = false;
        mFirst = position;
        mEnd = position;
        final int baseSlot = slot(position);
        mBoundaries[baseSlot] = 0L;
        append(position, step);
    }

    private boolean matchesRecordedStep(final int position, final long step) {
        final long currentStart = start(position);
        final long nextStart = start(position + 1);
        final long recordedStep = nextStart - currentStart;
        return recordedStep == step;
    }

    private void append(final int position, final long step) {
        final int currentSlot = slot(position);
        final long nextBoundary = mBoundaries[currentSlot] + step;
        mEnd = position + 1;
        final int endSlot = slot(mEnd);
        mBoundaries[endSlot] = nextBoundary;
        final int minimumFirst = mEnd - MAX_STEPS;
        if (mFirst < minimumFirst) {
            mFirst = minimumFirst;
        }
    }

    private void prepend(final int position, final long step) {
        final int firstSlot = slot(mFirst);
        final long previousBoundary = mBoundaries[firstSlot] - step;
        mFirst = position;
        final int newFirstSlot = slot(mFirst);
        mBoundaries[newFirstSlot] = previousBoundary;
        final int spanLength = mEnd - mFirst;
        if (spanLength > MAX_STEPS) {
            mEnd--;
        }
    }

    private int slot(final int position) {
        return position % mBoundaries.length;
    }

    boolean prepare(final int first, final int last, final boolean prepend) {
        final boolean validWindow = first >= 0 && first <= last;
        final boolean hasRows = mFirst < mEnd;
        if (!validWindow || !hasRows) {
            mValid = false;
            return false;
        }
        final boolean coversStart = mFirst <= first;
        final boolean coversEnd = last < mEnd;
        final boolean coversWindow = coversStart && coversEnd;
        final int lastMeasured = mEnd - 1;
        final boolean coversGap = prepend ? mFirst < first : last < lastMeasured;
        mValid = coversWindow && coversGap;
        return mValid;
    }

    boolean isValid() {
        return mValid;
    }

    long start(final int position) {
        final boolean isEmpty = mFirst == mEnd;
        final boolean outOfRange = position < mFirst || position > mEnd;
        if (isEmpty || outOfRange) {
            return NO_START;
        }
        final int positionSlot = slot(position);
        final int firstSlot = slot(mFirst);
        return mBoundaries[positionSlot] - mBoundaries[firstSlot];
    }

    int find(final long minimumNextStart) {
        final boolean isEmpty = mFirst == mEnd;
        if (isEmpty) {
            return NO_POSITION;
        }
        int low = mFirst;
        int high = mEnd - 1;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            final long middleEnd = start(middle + 1);
            if (middleEnd < minimumNextStart) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }
}
