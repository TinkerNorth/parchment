// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import java.util.Arrays;

/** Stores the exclusive end of each item on a line of numbered slots across consecutive bands. */
final class GridSpanIndex {
    private final GridSpanSizeLookup mLookup;
    private final int mLanes;
    private long[] mEnds = new long[16];
    private int mCount;

    GridSpanIndex(final GridSpanSizeLookup lookup, final int lanes) {
        mLookup = lookup;
        mLanes = lanes;
    }

    void invalidateFrom(final int position) {
        mCount = Math.min(mCount, position);
    }

    boolean invalidateChanges(final int first, final int end) {
        final int cachedEnd = Math.min(end, mCount);
        for (int position = first; position < cachedEnd; position++) {
            if (readSpan(position) != span(position)) {
                invalidateFrom(position);
                return true;
            }
        }
        return false;
    }

    int band(final int position) {
        return (int) ((end(position) - 1) / mLanes);
    }

    int lane(final int position) {
        final long bandStart = (long) band(position) * mLanes;
        final long previous = position == 0 ? 0 : end(position - 1);
        return (int) Math.max(0L, previous - bandStart);
    }

    int span(final int position) {
        final int laneEnd = (int) ((end(position) - 1) % mLanes) + 1;
        return laneEnd - lane(position);
    }

    int bandCount(final int itemCount) {
        return itemCount == 0 ? 0 : band(itemCount - 1) + 1;
    }

    int first(final int band, final int itemCount) {
        if (band == 0) return 0;
        final long firstSlot = (long) band * mLanes + 1;
        while (mCount < itemCount && (mCount == 0 || mEnds[mCount - 1] < firstSlot)) {
            append();
        }
        final int found = Arrays.binarySearch(mEnds, 0, mCount, firstSlot);
        return found < 0 ? ~found : found;
    }

    private long end(final int position) {
        while (mCount <= position) append();
        if (position < 0 || position >= mEnds.length) {
            throw new IllegalArgumentException("Invalid grid span position " + position);
        }
        return mEnds[position];
    }

    private int readSpan(final int position) {
        final int span = mLookup.getSpanSize(position, mLanes);
        if (span < 1 || span > mLanes) {
            throw new IllegalArgumentException(
                    "Span "
                            + span
                            + " at position "
                            + position
                            + " must be between 1 and "
                            + mLanes);
        }
        return span;
    }

    private void append() {
        final int span = readSpan(mCount);
        if (mCount == mEnds.length) {
            final long capacity = (long) mCount + mCount / 2;
            mEnds = Arrays.copyOf(mEnds, (int) Math.min(Integer.MAX_VALUE, capacity));
        }
        final long previous = mCount == 0 ? 0 : mEnds[mCount - 1];
        final int remaining = mLanes - (int) (previous % mLanes);
        final long start = span > remaining ? previous + remaining : previous;
        mEnds[mCount++] = start + span;
    }
}
