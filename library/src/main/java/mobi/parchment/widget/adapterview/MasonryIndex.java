// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.Arrays;

/**
 * Packs an adapter prefix in content coordinates. Both item starts and each lane's ends are sorted.
 */
final class MasonryIndex extends SpatialIndex {
    private static final int INITIAL_CAPACITY = 8;

    private final int mColumns;
    private final int mHorizontalGap;
    private final int mVerticalGap;
    private final int mBaseWidth;
    private final int mWideColumns;

    private long[] mBottoms = new long[INITIAL_CAPACITY];
    private int[] mLanes = new int[INITIAL_CAPACITY];
    private int[] mRows = new int[INITIAL_CAPACITY];
    private int mCount;
    private long mHeight;
    private int mRowCount;

    // The first item in lane L is always position L; allocate its row array only for later items.
    private int[][] mLaterPositions = new int[INITIAL_CAPACITY][];
    private int[] mLaneSizes = new int[INITIAL_CAPACITY];
    private int[] mShortest = new int[INITIAL_CAPACITY];
    private int mOccupied;

    // Only tiles crossing the leading viewport edge can precede the contiguous range of new starts.
    private int[] mCrossings = new int[INITIAL_CAPACITY];
    private int mCrossingCount;
    private int mFirstStart;

    MasonryIndex(
            final ItemAspectRatios lookup,
            final int contentWidth,
            final int columnCount,
            final int horizontalGap,
            final int verticalGap) {
        super(lookup);
        if (columnCount < 1 || contentWidth < 0 || horizontalGap < 0 || verticalGap < 0) {
            throw new IllegalArgumentException("Invalid masonry grid dimensions");
        }
        mColumns = Math.min(columnCount, contentWidth);
        mVerticalGap = verticalGap;
        final int maxGap = mColumns > 1 ? (contentWidth - mColumns) / (mColumns - 1) : 0;
        mHorizontalGap = Math.min(horizontalGap, maxGap);
        final int usable = contentWidth - Math.max(0, mColumns - 1) * mHorizontalGap;
        mBaseWidth = mColumns == 0 ? 0 : usable / mColumns;
        mWideColumns = mColumns == 0 ? 0 : usable % mColumns;
    }

    @Override
    int columnCount() {
        return mColumns;
    }

    @Override
    int packedCount() {
        return mCount;
    }

    @Override
    long knownHeight() {
        return mHeight;
    }

    @Override
    int knownRowCount() {
        return mRowCount;
    }

    @Override
    int lane(final int position) {
        ensurePosition(position);
        return mLanes[position];
    }

    @Override
    int row(final int position) {
        ensurePosition(position);
        return mRows[position];
    }

    @Override
    int left(final int position) {
        final int lane = lane(position);
        return lane * (mBaseWidth + mHorizontalGap) + Math.min(lane, mWideColumns);
    }

    @Override
    int width(final int position) {
        return laneWidth(lane(position));
    }

    @Override
    long top(final int position) {
        ensurePosition(position);
        return packedTop(position);
    }

    @Override
    long bottom(final int position) {
        ensurePosition(position);
        return mBottoms[position];
    }

    @Override
    void ensureThrough(final long end, final int itemCount) {
        if (mColumns == 0) return;
        while (mCount < itemCount && nextTop() < end) append();
    }

    @Override
    int collectVisible(final long start, final long end, final int itemCount) {
        mCrossingCount = 0;
        if (end <= start || end <= 0 || itemCount == 0 || mColumns == 0) return 0;
        ensureThrough(end, itemCount);
        final int limit = Math.min(itemCount, mCount);
        mFirstStart = firstStartAtOrAfter(start, limit);
        final int stop = firstStartAtOrAfter(end, limit);
        if (mFirstStart > 0) collectCrossings(start);
        return stop - mFirstStart + mCrossingCount;
    }

    @Override
    int visiblePosition(final int index) {
        return index < mCrossingCount ? mCrossings[index] : mFirstStart + (index - mCrossingCount);
    }

    private void collectCrossings(final long start) {
        final int lanes = Math.min(mFirstStart, mOccupied);
        for (int lane = 0; lane < lanes; lane++) {
            final int before = countBefore(lane, mFirstStart);
            final int position = packedPosition(lane, before - 1);
            if (mBottoms[position] > start) addCrossing(position);
        }
    }

    private void addCrossing(final int position) {
        if (mCrossingCount == mCrossings.length) {
            mCrossings = Arrays.copyOf(mCrossings, nextCapacity(mCrossingCount));
        }
        int slot = mCrossingCount++;
        while (slot > 0 && mCrossings[slot - 1] > position) {
            mCrossings[slot] = mCrossings[slot - 1];
            slot--;
        }
        mCrossings[slot] = position;
    }

    private int firstStartAtOrAfter(final long pixel, final int limit) {
        int low = 0;
        int high = limit;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (packedTop(mid) < pixel) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    int positionInLane(final int lane, final int row, final int itemCount) {
        if (lane < 0 || lane >= mColumns || lane >= itemCount || row < 0) return -1;
        ensurePosition(lane);
        while (mLaneSizes[lane] <= row && mCount < itemCount) append();
        if (row >= mLaneSizes[lane]) return -1;
        final int position = packedPosition(lane, row);
        return position < itemCount ? position : -1;
    }

    int rowNear(final int lane, final long y, final int itemCount) {
        if (positionInLane(lane, 0, itemCount) == -1) return -1;
        if (y < 0) return 0;
        final long end = y == Long.MAX_VALUE ? y : y + 1;
        ensureThrough(end, itemCount);
        final int rows = countBefore(lane, itemCount);
        int low = 0;
        int high = rows;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            final int position = packedPosition(lane, mid);
            if (mBottoms[position] <= y) low = mid + 1;
            else high = mid;
        }
        if (low == 0) return 0;
        final int previous = low - 1;
        final long previousEnd = mBottoms[packedPosition(lane, previous)];
        final long nextStart = previousEnd + mVerticalGap;
        if (y < nextStart && y - previousEnd <= nextStart - y) return previous;
        if (low < rows) return low;
        return positionInLane(lane, low, itemCount) == -1 ? previous : low;
    }

    @Override
    void invalidateFrom(final int position) {
        if (position >= mCount) return;
        mCount = Math.max(0, position);
        mOccupied = Math.min(mCount, mColumns);
        mHeight = 0;
        mRowCount = 0;
        for (int lane = 0; lane < mOccupied; lane++) {
            final int size = countBefore(lane, mCount);
            mLaneSizes[lane] = size;
            mHeight = Math.max(mHeight, lastBottom(lane));
            mRowCount = Math.max(mRowCount, size);
            mShortest[lane] = lane;
        }
        if (mOccupied == mColumns) buildHeap();
    }

    private int countBefore(final int lane, final int position) {
        final int size = mLaneSizes[lane];
        if (size == 1 || packedPosition(lane, size - 1) < position) return size;
        final int found = Arrays.binarySearch(mLaterPositions[lane], 0, size - 1, position);
        return 1 + (found < 0 ? ~found : found);
    }

    private long packedTop(final int position) {
        final int row = mRows[position];
        if (row == 0) return 0;
        final int previous = packedPosition(mLanes[position], row - 1);
        return mBottoms[previous] + mVerticalGap;
    }

    private int packedPosition(final int lane, final int row) {
        return row == 0 ? lane : mLaterPositions[lane][row - 1];
    }

    private int laneWidth(final int lane) {
        return mBaseWidth + (lane < mWideColumns ? 1 : 0);
    }

    @Override
    int gapAnchor(final long y, final int itemCount) {
        final int row = rowNear(0, y, itemCount);
        return positionInLane(0, row, itemCount);
    }

    @Override
    void ensurePosition(final int position, final int itemCount) {
        ensurePosition(position);
    }

    private void ensurePosition(final int position) {
        if (position < 0 || mColumns == 0 || position == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Unavailable masonry position " + position);
        }
        while (mCount <= position) append();
    }

    private long nextTop() {
        return mOccupied < mColumns ? 0 : lastBottom(mShortest[0]) + mVerticalGap;
    }

    private long lastBottom(final int lane) {
        return mBottoms[packedPosition(lane, mLaneSizes[lane] - 1)];
    }

    private int readHeight(final int position, final int lane) {
        final float ratio = aspectRatio(position);
        final long pixels = Math.round(laneWidth(lane) / (double) ratio);
        return (int) Math.max(1L, Math.min(View.MEASURED_SIZE_MASK, pixels));
    }

    private void append() {
        final boolean firstInLane = mOccupied < mColumns;
        final int lane = firstInLane ? mOccupied : mShortest[0];
        final long bottom = nextTop() + readHeight(mCount, lane);
        if (mCount == mBottoms.length) growItems();
        if (firstInLane) {
            if (lane == mLaneSizes.length) growLanes();
            mLaneSizes[lane] = 0;
            mShortest[mOccupied++] = lane;
        }
        final int row = mLaneSizes[lane]++;
        mLanes[mCount] = lane;
        mRows[mCount] = row;
        mBottoms[mCount] = bottom;
        if (row > 0) storeLaterPosition(lane, row);
        mCount++;
        mHeight = Math.max(mHeight, bottom);
        mRowCount = Math.max(mRowCount, row + 1);
        if (!firstInLane) siftDown(0);
        else if (mOccupied == mColumns) buildHeap();
    }

    private void storeLaterPosition(final int lane, final int row) {
        final int slot = row - 1;
        final int[] positions = mLaterPositions[lane];
        if (positions == null) mLaterPositions[lane] = new int[INITIAL_CAPACITY];
        else if (positions.length == slot) {
            mLaterPositions[lane] = Arrays.copyOf(positions, nextCapacity(slot));
        }
        mLaterPositions[lane][slot] = mCount;
    }

    private void buildHeap() {
        for (int i = mOccupied / 2 - 1; i >= 0; i--) siftDown(i);
    }

    private void siftDown(final int root) {
        final int lane = mShortest[root];
        int slot = root;
        while (slot < mOccupied / 2) {
            int child = slot * 2 + 1;
            final int right = child + 1;
            if (right < mOccupied && shorter(mShortest[right], mShortest[child])) child = right;
            if (!shorter(mShortest[child], lane)) break;
            mShortest[slot] = mShortest[child];
            slot = child;
        }
        mShortest[slot] = lane;
    }

    private boolean shorter(final int a, final int b) {
        final long endA = lastBottom(a);
        final long endB = lastBottom(b);
        return endA < endB || (endA == endB && a < b);
    }

    private void growItems() {
        final int capacity = nextCapacity(mCount);
        mBottoms = Arrays.copyOf(mBottoms, capacity);
        mLanes = Arrays.copyOf(mLanes, capacity);
        mRows = Arrays.copyOf(mRows, capacity);
    }

    private void growLanes() {
        final int capacity = nextCapacity(mOccupied);
        mLaterPositions = Arrays.copyOf(mLaterPositions, capacity);
        mLaneSizes = Arrays.copyOf(mLaneSizes, capacity);
        mShortest = Arrays.copyOf(mShortest, capacity);
    }

    private static int nextCapacity(final int count) {
        return (int) Math.min(Integer.MAX_VALUE, (long) count + count / 2);
    }
}
