// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.Arrays;

/**
 * Packs rows in adapter order. When the fit height crosses the target, the closer height wins; a
 * tie includes the crossing photo. An underfilled final row stays at the target height. Cumulative
 * widths round to the nearest pixel, reserving at least one pixel for each remaining photo.
 */
final class JustifiedIndex extends SpatialIndex {
    private static final int INITIAL_CAPACITY = 8;

    private final int mWidth;
    private final double mTarget;
    private final int mGap;
    private final int mMaxItemsPerRow;

    private int[] mRows = new int[INITIAL_CAPACITY];
    private int[] mRights = new int[INITIAL_CAPACITY];
    private int[] mEnds = new int[INITIAL_CAPACITY];
    private long[] mBottoms = new long[INITIAL_CAPACITY];
    private int[] mMaxColumns = new int[INITIAL_CAPACITY];
    private int mCount;
    private int mRowCount;
    private int mFirstVisible;

    private float[] mRowRatios = new float[INITIAL_CAPACITY];
    private int mLookahead = -1;
    private float mLookaheadRatio;

    JustifiedIndex(
            final ItemAspectRatios lookup, final int width, final int target, final int gap) {
        super(lookup);
        if (width < 0 || target < 1 || gap < 0) {
            throw new IllegalArgumentException("Invalid justified row dimensions");
        }
        mWidth = width;
        mTarget = target;
        mGap = gap;
        mMaxItemsPerRow = (int) (((long) width + gap) / (1L + gap));
    }

    @Override
    int packedCount() {
        return mCount;
    }

    @Override
    int knownRowCount() {
        return mRowCount;
    }

    @Override
    long knownHeight() {
        return mRowCount == 0 ? 0 : mBottoms[mRowCount - 1];
    }

    @Override
    int columnCount() {
        return mRowCount == 0 ? 0 : mMaxColumns[mRowCount - 1];
    }

    @Override
    int row(final int position) {
        return mRows[position];
    }

    @Override
    int lane(final int position) {
        return position - rowStart(row(position));
    }

    @Override
    int left(final int position) {
        return position == rowStart(row(position)) ? 0 : mRights[position - 1] + mGap;
    }

    @Override
    int width(final int position) {
        return mRights[position] - left(position);
    }

    @Override
    long top(final int position) {
        return rowTop(row(position));
    }

    @Override
    long bottom(final int position) {
        return mBottoms[row(position)];
    }

    private long rowTop(final int row) {
        return row == 0 ? 0 : mBottoms[row - 1] + mGap;
    }

    private int rowStart(final int row) {
        return row == 0 ? 0 : mEnds[row - 1];
    }

    @Override
    void ensurePosition(final int position, final int itemCount) {
        if (position < 0 || position >= itemCount || mWidth == 0) {
            throw new IllegalArgumentException("Unavailable justified position " + position);
        }
        while (mCount <= position) appendRow(itemCount);
    }

    @Override
    void ensureThrough(final long end, final int itemCount) {
        if (mWidth == 0) return;
        while (mCount < itemCount && rowTop(mRowCount) < end) appendRow(itemCount);
    }

    int firstInRow(final int row, final int itemCount) {
        if (row < 0 || row >= itemCount || mWidth == 0) return -1;
        while (mRowCount <= row && mCount < itemCount) appendRow(itemCount);
        return row < mRowCount ? rowStart(row) : -1;
    }

    int endOfRow(final int row, final int itemCount) {
        return firstInRow(row, itemCount) < 0 ? -1 : mEnds[row];
    }

    @Override
    int collectVisible(final long start, final long end, final int itemCount) {
        if (end <= start || end <= 0 || mWidth == 0 || itemCount == 0) return 0;
        ensureThrough(end, itemCount);
        final int first = firstEndingAfter(start);
        final int stop = firstStartingAtOrAfter(end);
        mFirstVisible = rowStart(first);
        return rowStart(stop) - mFirstVisible;
    }

    @Override
    int visiblePosition(final int index) {
        return mFirstVisible + index;
    }

    private int firstEndingAfter(final long pixel) {
        int low = 0;
        int high = mRowCount;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (mBottoms[mid] <= pixel) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private int firstStartingAtOrAfter(final long pixel) {
        int low = 0;
        int high = mRowCount;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (rowTop(mid) < pixel) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    @Override
    int gapAnchor(final long pixel, final int itemCount) {
        if (mWidth == 0 || itemCount == 0) return -1;
        ensurePosition(0, itemCount);
        ensureThrough(pixel == Long.MAX_VALUE ? pixel : pixel + 1, itemCount);
        final int next = firstEndingAfter(pixel);
        if (next == 0) return 0;
        final int previous = next - 1;
        if (next == mRowCount && mCount == itemCount) return rowStart(previous);
        final long nextTop = rowTop(next);
        if (pixel < nextTop && pixel - mBottoms[previous] <= nextTop - pixel) {
            return rowStart(previous);
        }
        return firstInRow(next, itemCount);
    }

    @Override
    void invalidateFrom(final int position) {
        if (mCount == 0 || position > mCount) return;
        // The photo just beyond a completed row may have decided that row's break.
        final int previous = position <= 0 ? 0 : position - 1;
        mRowCount = mRows[previous];
        mCount = rowStart(mRowCount);
        mLookahead = -1;
    }

    private void appendRow(final int itemCount) {
        final int limit = Math.min(mMaxItemsPerRow, itemCount - mCount);
        int size = 0;
        double sum = 0;
        double fit = Double.POSITIVE_INFINITY;
        while (size < limit && fit > mTarget) {
            final int position = mCount + size;
            final float ratio = ratioAt(position);
            final double nextSum = sum + ratio;
            final double nextFit = (mWidth - size * mGap) / nextSum;
            if (nextFit < mTarget && mTarget - nextFit > fit - mTarget) {
                mLookahead = position;
                mLookaheadRatio = ratio;
                break;
            }
            if (size == mRowRatios.length) {
                mRowRatios = Arrays.copyOf(mRowRatios, capacityFor(size + 1));
            }
            mRowRatios[size++] = ratio;
            sum = nextSum;
            fit = nextFit;
        }
        final boolean underfilledTail = mCount + size == itemCount && fit > mTarget;
        final double height = underfilledTail ? mTarget : fit;
        final int available = mWidth - (size - 1) * mGap;
        final int pixels = underfilledTail ? roundedSize(height * sum, size, available) : available;
        storeRow(size, height, pixels, sum, underfilledTail);
    }

    private float ratioAt(final int position) {
        if (position == mLookahead) {
            mLookahead = -1;
            return mLookaheadRatio;
        }
        return aspectRatio(position);
    }

    private void storeRow(
            final int size,
            final double height,
            final int pixels,
            final double total,
            final boolean underfilledTail) {
        final int end = mCount + size;
        if (end > mRows.length) {
            final int capacity = capacityFor(end);
            mRows = Arrays.copyOf(mRows, capacity);
            mRights = Arrays.copyOf(mRights, capacity);
        }
        if (mRowCount == mEnds.length) {
            final int capacity = capacityFor(mRowCount + 1);
            mEnds = Arrays.copyOf(mEnds, capacity);
            mBottoms = Arrays.copyOf(mBottoms, capacity);
            mMaxColumns = Arrays.copyOf(mMaxColumns, capacity);
        }
        double sum = 0;
        int boundary = 0;
        for (int column = 0; column < size; column++) {
            final int position = mCount + column;
            sum += mRowRatios[column];
            final int remaining = size - column - 1;
            final double share = underfilledTail ? sum * mTarget : sum * pixels / total;
            boundary =
                    remaining == 0 ? pixels : roundedSize(share, boundary + 1, pixels - remaining);
            mRows[position] = mRowCount;
            mRights[position] = boundary + column * mGap;
        }
        mEnds[mRowCount] = end;
        mBottoms[mRowCount] = rowTop(mRowCount) + roundedSize(height, 1, View.MEASURED_SIZE_MASK);
        mMaxColumns[mRowCount] = Math.max(columnCount(), size);
        mCount = end;
        mRowCount++;
    }

    private static int roundedSize(final double value, final int min, final int max) {
        return (int) Math.max(min, Math.min(max, Math.round(value)));
    }

    private static int capacityFor(final int required) {
        return (int) Math.min(Integer.MAX_VALUE, (long) required + required / 2);
    }
}
