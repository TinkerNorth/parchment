// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;
import java.util.Arrays;

/**
 * Pure-JVM justified row-packing kernel using fixed-horizon Knuth-Plass dynamic programming to
 * minimize squared row-height deviation from the target height.
 */
final class JustifiedKernel extends SpatialKernel {
    private static final int INITIAL_CAPACITY = 8;
    static final double HORIZON_ROWS = 3.0;
    static final int MAX_HORIZON_ITEMS = 64;
    private static final double MAX_FIT = MAX_MEASURED_SIZE_PX;
    private static final double CRUSH_THRESHOLD_FRACTION = 0.5;
    private static final double MIN_FIT_FRACTION = 1e-6;

    private final int mWidth;
    private final double mTarget;
    private final int mGap;
    private final int mMaxItemsPerRow;
    @Nullable private final TileExtentLimit mLimit;

    private int[] mRows = new int[INITIAL_CAPACITY];
    private int[] mRights = new int[INITIAL_CAPACITY];
    private int[] mEnds = new int[INITIAL_CAPACITY];
    private long[] mBottoms = new long[INITIAL_CAPACITY];
    private int[] mMaxColumns = new int[INITIAL_CAPACITY];
    private int[] mRowHorizonEnds = new int[INITIAL_CAPACITY];
    private int mCount;
    private int mPackingItemCount;
    // Zero when idle, positive while measuring a row, negative if its horizon was invalidated.
    private int mLimitHorizonEnd;
    private int mRowCount;
    private int mFirstVisible;

    private float[] mLookaheadRatios = new float[INITIAL_CAPACITY];
    private int mLookaheadCount;
    private final double[] mDpCost = new double[MAX_HORIZON_ITEMS + 1];

    JustifiedKernel(
            @Nullable final SpatialIndexEngine.AspectRatioLookup lookup,
            final int width,
            final int target,
            final int gap,
            @Nullable final TileExtentLimit limit) {
        super(lookup);
        if (width < 0 || target < 1 || gap < 0) {
            throw new IllegalArgumentException("Invalid justified row dimensions");
        }
        mLimit = limit;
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
        return mRowCount == 0 ? 0L : mBottoms[mRowCount - 1];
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
        return row == 0 ? 0L : mBottoms[row - 1] + mGap;
    }

    private int rowStart(final int row) {
        return row == 0 ? 0 : mEnds[row - 1];
    }

    @Override
    void ensurePosition(final int position, final int itemCount) {
        if (position < 0 || position >= itemCount || mWidth == 0) {
            throw new IllegalArgumentException("Unavailable justified position " + position);
        }
        while (mCount <= position) {
            appendRow(itemCount);
        }
    }

    @Override
    void ensureThrough(final long end, final int itemCount) {
        if (mWidth == 0) {
            return;
        }
        while (mCount < itemCount && rowTop(mRowCount) < end) {
            appendRow(itemCount);
        }
    }

    @Override
    int firstInRow(final int row, final int itemCount) {
        if (row < 0 || row >= itemCount || mWidth == 0) {
            return -1;
        }
        while (mRowCount <= row && mCount < itemCount) {
            appendRow(itemCount);
        }
        return row < mRowCount ? rowStart(row) : -1;
    }

    @Override
    int endOfRow(final int row, final int itemCount) {
        return firstInRow(row, itemCount) < 0 ? -1 : mEnds[row];
    }

    @Override
    int collectVisible(final long start, final long end, final int itemCount) {
        if (end <= start || end <= 0L || mWidth == 0 || itemCount == 0) {
            return 0;
        }
        ensureThrough(end, itemCount);
        final int first = firstEndingAfter(start);
        final int stop = firstStartingAtOrAfter(end);
        mFirstVisible = rowStart(first);
        return rowStart(stop) - mFirstVisible;
    }

    @Override
    int visiblePosition(final int slot) {
        return mFirstVisible + slot;
    }

    private int firstEndingAfter(final long pixel) {
        int low = 0;
        int high = mRowCount;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (mBottoms[mid] <= pixel) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private int firstStartingAtOrAfter(final long pixel) {
        int low = 0;
        int high = mRowCount;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (rowTop(mid) < pixel) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    @Override
    int gapAnchor(final long pixel, final int itemCount) {
        if (mWidth == 0 || itemCount == 0) {
            return -1;
        }
        ensurePosition(0, itemCount);
        ensureThrough(pixel == Long.MAX_VALUE ? pixel : pixel + 1L, itemCount);
        final int next = firstEndingAfter(pixel);
        if (next == 0) {
            return 0;
        }
        final int previous = next - 1;
        if (next == mRowCount && mCount == itemCount) {
            return rowStart(previous);
        }
        final long nextTop = rowTop(next);
        if (pixel < nextTop && pixel - mBottoms[previous] <= nextTop - pixel) {
            return rowStart(previous);
        }
        return firstInRow(next, itemCount);
    }

    @Override
    void invalidateFrom(final int position) {
        invalidateLookupFrom(position);
        if (mLimitHorizonEnd > 0 && position <= mLimitHorizonEnd) {
            mLimitHorizonEnd = -1;
        }
        if (position <= 0) {
            mRowCount = 0;
            mCount = 0;
            mLookaheadCount = 0;
            return;
        }
        if (mRowCount > 0 && mRowHorizonEnds[mRowCount - 1] >= position) {
            mRowCount = firstHorizonReaching(position);
            mCount = rowStart(mRowCount);
            // A retained row's horizon can extend past the ratios still in the cache.
            invalidateLookupFrom(mCount);
            mLookaheadCount = 0;
            return;
        }
        if (position <= mCount) {
            mLookaheadCount = 0;
        } else if (position < mCount + mLookaheadCount) {
            mLookaheadCount = position - mCount;
        }
    }

    private int firstHorizonReaching(final int position) {
        int low = 0;
        int high = mRowCount;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (mRowHorizonEnds[mid] < position) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private void appendRow(final int itemCount) {
        checkCanPack();
        if (mLimitHorizonEnd != 0) {
            throw new IllegalStateException("Recursive packing during tile limit lookup");
        }
        if (inLookup() && itemCount != mPackingItemCount) {
            throw new IllegalStateException("Inconsistent item count during aspect ratio lookup");
        }
        mPackingItemCount = itemCount;
        if (mMaxItemsPerRow == 1) {
            appendSingleItemRow(itemCount);
            return;
        }
        final int remaining = itemCount - mCount;
        final int limit = Math.min(mMaxItemsPerRow, remaining);
        final int maxWindow = Math.min(MAX_HORIZON_ITEMS, remaining);
        final double horizonRatio = HORIZON_ROWS * (mWidth / mTarget);
        int loaded = mLookaheadCount;
        int window = 0;
        double windowSum = 0.0;
        while (window < maxWindow && (window == 0 || windowSum < horizonRatio)) {
            final float ratio = readLookahead(window, loaded);
            if (ratio == 0f) return;
            windowSum += ratio;
            window++;
            if (window > loaded) {
                loaded = window;
            }
        }
        if (window == MAX_HORIZON_ITEMS && window < limit) {
            final int windowAvailable = mWidth - (window - 1) * mGap;
            if (windowAvailable / windowSum > mTarget) {
                appendLongRow(window, windowSum, windowAvailable, loaded, limit, itemCount);
                return;
            }
        }
        mLookaheadCount = loaded;
        final int size = solveHorizon(window, mCount + window == itemCount);
        double rowSum = 0.0;
        for (int i = 0; i < size; i++) {
            rowSum += mLookaheadRatios[i];
        }
        final double fit = (mWidth - (size - 1) * mGap) / rowSum;
        commitRow(size, fit, rowSum, mCount + window, itemCount);
    }

    private void appendSingleItemRow(final int itemCount) {
        final int loaded = mLookaheadCount;
        final float ratio = readLookahead(0, loaded);
        if (ratio == 0f) return;
        if (loaded == 0) {
            mLookaheadCount = 1;
        }
        commitRow(1, (double) mWidth / ratio, ratio, mCount + 1, itemCount);
    }

    private void appendLongRow(
            final int initialSize,
            final double initialSum,
            final int initialAvailable,
            final int initialLoaded,
            final int limit,
            final int itemCount) {
        int size = initialSize;
        double rowSum = initialSum;
        double fit = initialAvailable / rowSum;
        int loaded = initialLoaded;
        int readCount = initialSize;
        while (size < limit && fit > mTarget) {
            final float ratio = readLookahead(size, loaded);
            if (ratio == 0f) return;
            if (size + 1 > loaded) {
                loaded = size + 1;
            }
            readCount = size + 1;
            final double nextSum = rowSum + ratio;
            final double nextFit = (mWidth - size * mGap) / nextSum;
            if (nextFit < mTarget && mTarget - nextFit > fit - mTarget) {
                break;
            }
            size++;
            rowSum = nextSum;
            fit = nextFit;
        }
        mLookaheadCount = loaded;
        commitRow(size, fit, rowSum, mCount + readCount, itemCount);
    }

    private float readLookahead(final int offset, final int loaded) {
        if (offset < loaded) {
            return mLookaheadRatios[offset];
        }
        final int start = mCount;
        final float ratio = aspectRatio(start + offset);
        // A nested request already committed this row and shifted the lookahead.
        if (start != mCount) return 0f;
        if (offset >= mLookaheadRatios.length) {
            mLookaheadRatios = Arrays.copyOf(mLookaheadRatios, capacityFor(offset + 1));
        }
        mLookaheadRatios[offset] = ratio;
        return ratio;
    }

    private int solveHorizon(final int window, final boolean reachesEnd) {
        mDpCost[window] = 0.0;
        int firstRowSize = 1;
        for (int i = window - 1; i >= 0; i--) {
            double bestCost = Double.POSITIVE_INFINITY;
            int bestNext = i + 1;
            double prevFit = Double.POSITIVE_INFINITY;
            double rowRatio = 0.0;
            final int maxEnd = Math.min(window, i + mMaxItemsPerRow);
            for (int j = i + 1; j <= maxEnd; j++) {
                rowRatio += mLookaheadRatios[j - 1];
                final int rowCount = j - i;
                final int available = mWidth - (rowCount - 1) * mGap;
                final double fit = available / rowRatio;
                final double cost;
                if (j == window && fit > mTarget && (reachesEnd || i > 0)) {
                    cost = 0.0;
                } else {
                    cost = rowCost(fit);
                }
                final double totalCost = cost + mDpCost[j];
                if (totalCost < bestCost || (totalCost == bestCost && prevFit > mTarget)) {
                    bestCost = totalCost;
                    bestNext = j;
                }
                prevFit = fit;
                if (fit <= mTarget && cost >= bestCost) {
                    break;
                }
            }
            mDpCost[i] = bestCost;
            if (i == 0) {
                firstRowSize = bestNext;
            }
        }
        return firstRowSize;
    }

    private double rowCost(final double fit) {
        final double clamped = Math.min(fit, MAX_FIT);
        final double delta = clamped - mTarget;
        final double base = delta * delta;
        final double half = CRUSH_THRESHOLD_FRACTION * mTarget;
        if (clamped >= half) {
            return base;
        }
        final double denom = Math.max(clamped, MIN_FIT_FRACTION * mTarget);
        final double scale = half / denom;
        return base * scale * scale;
    }

    private void commitRow(
            final int size,
            final double fit,
            final double total,
            final int horizonEnd,
            final int itemCount) {
        final boolean underfilledTail = mCount + size == itemCount && fit > mTarget;
        final double height = underfilledTail ? mTarget : fit;
        final int available = mWidth - (size - 1) * mGap;
        final int pixels =
                underfilledTail ? roundedSize(height * total, size, available) : available;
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
            mRowHorizonEnds = Arrays.copyOf(mRowHorizonEnds, capacity);
        }
        double sum = 0.0;
        int boundary = 0;
        int widest = 0;
        for (int column = 0; column < size; column++) {
            final int position = mCount + column;
            sum += mLookaheadRatios[column];
            final int remaining = size - column - 1;
            final double share = underfilledTail ? sum * mTarget : sum * pixels / total;
            final int previous = boundary;
            boundary =
                    remaining == 0 ? pixels : roundedSize(share, previous + 1, pixels - remaining);
            widest = Math.max(widest, boundary - previous);
            mRows[position] = mRowCount;
            mRights[position] = boundary + column * mGap;
        }
        mEnds[mRowCount] = end;
        mRowHorizonEnds[mRowCount] =
                mRowCount == 0 ? horizonEnd : Math.max(mRowHorizonEnds[mRowCount - 1], horizonEnd);
        final int limit = resolveLimit(widest);
        mBottoms[mRowCount] = rowTop(mRowCount) + roundedSize(height, 1, limit);
        mMaxColumns[mRowCount] = Math.max(columnCount(), size);
        mCount = end;
        mRowCount++;
        mLookaheadCount -= size;
        if (mLookaheadCount > 0) {
            System.arraycopy(mLookaheadRatios, size, mLookaheadRatios, 0, mLookaheadCount);
        }
    }

    private int resolveLimit(final int widest) {
        if (mLimit == null) {
            return MAX_MEASURED_SIZE_PX;
        }
        mLimitHorizonEnd = mRowHorizonEnds[mRowCount];
        try {
            final int limit = mLimit.maxExtentPx(widest);
            if (mLimitHorizonEnd < 0) {
                throw new IllegalStateException("Index invalidated during tile limit lookup");
            }
            return limit;
        } finally {
            mLimitHorizonEnd = 0;
        }
    }

    private static int roundedSize(final double value, final int min, final int max) {
        return (int) Math.max(min, Math.min(max, Math.round(value)));
    }

    private static int capacityFor(final int required) {
        return (int) Math.min(Integer.MAX_VALUE, (long) required + required / 2);
    }
}
