// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;
import java.util.Arrays;

/**
 * Pure-JVM masonry spatial packing kernel. Both item starts and each lane's ends are sorted, with
 * 64-item block checkpoints and lazy Fenwick suffix shifts for O(log N) range edits.
 */
final class MasonryKernel extends SpatialKernel {
    private static final int INITIAL_CAPACITY = MasonryCheckpoints.INITIAL_CAPACITY;
    private static final int CHECKPOINT_SHIFT = MasonryCheckpoints.CHECKPOINT_SHIFT;
    private static final int CHECKPOINT_MASK = MasonryCheckpoints.CHECKPOINT_MASK;
    private static final int MAX_CHECKPOINT_COLUMNS = MasonryCheckpoints.MAX_CHECKPOINT_COLUMNS;
    private static final int MAX_INITIAL_CAPACITY = 1 << 20;

    private final int mColumns;
    private final int mHorizontalGap;
    private final int mVerticalGap;
    private final int mBaseWidth;
    private final int mWideColumns;
    private final int mMaxHeight;
    private final int mMaxWideHeight;
    private final int mInitialLaneCapacity;
    private final MasonryCheckpoints mCheckpoints;

    private long[] mTops;
    private long[] mBottoms;
    private int[] mLanes;
    private int[] mRows;
    private int mCount;
    private long mHeight;
    private int mRowCount;

    private int[][] mLaterPositions = new int[INITIAL_CAPACITY][];
    private int[] mLaneSizes = new int[INITIAL_CAPACITY];
    private int[] mShortest = new int[INITIAL_CAPACITY];
    private int mOccupied;

    private int[] mCrossings = new int[INITIAL_CAPACITY];
    private int mCrossingCount;
    private int mFirstStart;

    private int mSavedCount;
    private long mSavedHeight;
    private int mDirtyStart;
    private int mDirtyEnd;
    private int[] mSavedLaneSizes;
    private int[] mOldLaneSizes;
    private long[] mOldLastBottom;
    private int[] mDirtyLaterBase;
    private int[] mRowDeltas;
    private int[][] mStagedLaterPositions;

    MasonryKernel(
            @Nullable final RatioLookup lookup,
            final int contentWidth,
            final int columnCount,
            final int horizontalGap,
            final int verticalGap,
            @Nullable final TileExtentLimit limit) {
        this(lookup, contentWidth, columnCount, horizontalGap, verticalGap, limit, 0);
    }

    MasonryKernel(
            @Nullable final RatioLookup lookup,
            final int contentWidth,
            final int columnCount,
            final int horizontalGap,
            final int verticalGap,
            @Nullable final TileExtentLimit limit,
            final int initialCapacity) {
        super(lookup);
        if (columnCount < 1 || contentWidth < 0 || horizontalGap < 0 || verticalGap < 0) {
            throw new IllegalArgumentException("Invalid masonry grid dimensions");
        }
        mColumns = Math.min(columnCount, contentWidth);
        mCheckpoints = new MasonryCheckpoints(mColumns);
        mVerticalGap = verticalGap;
        final int maxGap = mColumns > 1 ? (contentWidth - mColumns) / (mColumns - 1) : 0;
        mHorizontalGap = Math.min(horizontalGap, maxGap);
        final int usable = contentWidth - Math.max(0, mColumns - 1) * mHorizontalGap;
        mBaseWidth = mColumns == 0 ? 0 : usable / mColumns;
        mWideColumns = mColumns == 0 ? 0 : usable % mColumns;
        mMaxHeight = limit == null ? MAX_MEASURED_SIZE_PX : limit.maxExtentPx(mBaseWidth);
        mMaxWideHeight =
                mWideColumns == 0 || limit == null ? mMaxHeight : limit.maxExtentPx(mBaseWidth + 1);
        final int capacity =
                mColumns == 0 || initialCapacity <= INITIAL_CAPACITY
                        ? INITIAL_CAPACITY
                        : Math.min(initialCapacity, MAX_INITIAL_CAPACITY);
        mTops = new long[capacity];
        mBottoms = new long[capacity];
        mLanes = new int[capacity];
        mRows = new int[capacity];
        mInitialLaneCapacity =
                capacity > INITIAL_CAPACITY
                        ? Math.max(
                                INITIAL_CAPACITY,
                                Math.min(capacity, capacity / mColumns + INITIAL_CAPACITY))
                        : INITIAL_CAPACITY;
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
        return packedRow(position);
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
        return packedBottom(position);
    }

    @Override
    void ensureThrough(final long end, final int itemCount) {
        if (mColumns == 0) {
            return;
        }
        while (mCount < itemCount) {
            final long top = nextTop();
            if (top >= end) {
                return;
            }
            append(top, mCount);
        }
    }

    @Override
    int collectVisible(final long start, final long end, final int itemCount) {
        if (end <= start || end <= 0L || itemCount == 0 || mColumns == 0) {
            return 0;
        }
        ensureThrough(end, itemCount);
        mCrossingCount = 0;
        final int limit = Math.min(itemCount, mCount);
        mFirstStart = firstStartAtOrAfter(start, limit);
        final int stop = firstStartAtOrAfter(end, limit);
        if (mFirstStart > 0) {
            collectCrossings(start);
        }
        return stop - mFirstStart + mCrossingCount;
    }

    @Override
    int visiblePosition(final int slot) {
        return slot < mCrossingCount ? mCrossings[slot] : mFirstStart + (slot - mCrossingCount);
    }

    private void collectCrossings(final long start) {
        if (mFirstStart >= mCount && mHeight <= start) {
            return;
        }
        final int activeBlocks = activeBlockCount();
        final int block = mFirstStart >>> CHECKPOINT_SHIFT;
        if ((mFirstStart & CHECKPOINT_MASK) == 0) {
            if (block < activeBlocks && mCheckpoints.maxY(block) <= start) {
                return;
            }
        } else if (block + 1 < activeBlocks && mCheckpoints.maxY(block + 1) <= start) {
            return;
        }
        final int lanes = Math.min(mFirstStart, mOccupied);
        for (int lane = 0; lane < lanes; lane++) {
            final int before = countBefore(lane, mFirstStart);
            final int position = packedPosition(lane, before - 1);
            if (packedBottom(position) > start) {
                addCrossing(position);
            }
        }
    }

    private void addCrossing(final int position) {
        if (mCrossingCount == mCrossings.length) {
            mCrossings = Arrays.copyOf(mCrossings, MasonryCheckpoints.nextCapacity(mCrossingCount));
        }
        int slot = mCrossingCount++;
        while (slot > 0 && mCrossings[slot - 1] > position) {
            mCrossings[slot] = mCrossings[slot - 1];
            slot--;
        }
        mCrossings[slot] = position;
    }

    private int firstStartAtOrAfter(final long pixel, final int limit) {
        if (limit == 0) {
            return 0;
        }
        final int blocks = (limit + CHECKPOINT_MASK) >>> CHECKPOINT_SHIFT;
        int lowBlock = 0;
        int highBlock = blocks;
        while (lowBlock < highBlock) {
            final int mid = (lowBlock + highBlock) >>> 1;
            if (mCheckpoints.minY(mid) < pixel) {
                lowBlock = mid + 1;
            } else {
                highBlock = mid;
            }
        }
        if (lowBlock == 0) {
            return 0;
        }
        final int block = lowBlock - 1;
        final long delta = mCheckpoints.blockYDelta(block);
        int low = (block << CHECKPOINT_SHIFT) + 1;
        int high = Math.min(limit, lowBlock << CHECKPOINT_SHIFT);
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (mTops[mid] + delta < pixel) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    @Override
    int positionInLane(final int lane, final int row, final int itemCount) {
        if (lane < 0 || lane >= mColumns || lane >= itemCount || row < 0) {
            return -1;
        }
        ensurePosition(lane);
        while (mLaneSizes[lane] <= row && mCount < itemCount) {
            final long top = nextTop();
            append(top, mCount);
        }
        if (row >= mLaneSizes[lane]) {
            return -1;
        }
        final int position = packedPosition(lane, row);
        return position < itemCount ? position : -1;
    }

    @Override
    int rowNear(final int lane, final long y, final int itemCount) {
        if (positionInLane(lane, 0, itemCount) == -1) {
            return -1;
        }
        if (y < 0L) {
            return 0;
        }
        final long end = y == Long.MAX_VALUE ? y : y + 1L;
        ensureThrough(end, itemCount);
        final int rows = countBefore(lane, itemCount);
        int low = 0;
        int high = rows;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            final int position = packedPosition(lane, mid);
            if (packedBottom(position) <= y) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        if (low == 0) {
            return 0;
        }
        final int previous = low - 1;
        final long previousEnd = packedBottom(packedPosition(lane, previous));
        final long nextStart = previousEnd + mVerticalGap;
        if (y < nextStart && y - previousEnd <= nextStart - y) {
            return previous;
        }
        if (low < rows) {
            return low;
        }
        return positionInLane(lane, low, itemCount) == -1 ? previous : low;
    }

    @Override
    void invalidateFrom(final int position) {
        invalidateLookupFrom(position);
        final int clamped = Math.max(0, position);
        if (mSavedCount > 0) {
            abandonPendingSuffix();
        }
        if (clamped >= mCount) {
            return;
        }
        if (clamped == 0) {
            mCount = 0;
            mOccupied = 0;
            mHeight = 0L;
            mRowCount = 0;
            mCheckpoints.clearDeltas();
            return;
        }
        final int newOccupied = Math.min(clamped, mColumns);
        long height = 0L;
        int rowCount = 0;
        for (int lane = 0; lane < newOccupied; lane++) {
            final int size = countBefore(lane, clamped);
            mLaneSizes[lane] = size;
            height = Math.max(height, lastBottom(lane));
            rowCount = Math.max(rowCount, size);
            mShortest[lane] = lane;
        }
        mCount = clamped;
        mOccupied = newOccupied;
        mHeight = height;
        mRowCount = rowCount;
        if (mOccupied == mColumns) {
            buildHeap();
        }
    }

    @Override
    void invalidateRange(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        final int start = Math.max(0, firstPosition);
        if (structureChanged) {
            invalidateFrom(start);
            return;
        }
        if (endPosition <= start) {
            return;
        }
        invalidateLookupFrom(start);
        if (mSavedCount > 0) {
            if (start >= mSavedCount) {
                return;
            }
            if (endPosition >= mSavedCount) {
                abandonPendingSuffix();
                invalidateFrom(start);
                return;
            }
            if (start >= mCount) {
                mDirtyEnd = Math.max(mDirtyEnd, endPosition);
                return;
            }
            if (mCount == mDirtyStart) {
                final int saved = mSavedCount;
                mSavedCount = 0;
                rewindForPendingSuffix(start);
                mSavedCount = saved;
                mDirtyStart = start;
                mDirtyEnd = Math.max(mDirtyEnd, endPosition);
                return;
            }
            abandonPendingSuffix();
            invalidateFrom(start);
            return;
        }
        if (start >= mCount) {
            return;
        }
        if (endPosition >= mCount
                || mColumns == 0
                || mColumns > MAX_CHECKPOINT_COLUMNS
                || mOccupied < mColumns) {
            invalidateFrom(start);
            return;
        }
        ensurePendingStorage();
        final int savedCount = mCount;
        mSavedHeight = mHeight;
        System.arraycopy(mLaneSizes, 0, mSavedLaneSizes, 0, mColumns);
        rewindForPendingSuffix(start);
        mSavedCount = savedCount;
        mDirtyStart = start;
        mDirtyEnd = endPosition;
    }

    private void ensurePendingStorage() {
        if (mSavedLaneSizes != null) {
            return;
        }
        mSavedLaneSizes = new int[mColumns];
        mOldLaneSizes = new int[mColumns];
        mOldLastBottom = new long[mColumns];
        mDirtyLaterBase = new int[mColumns];
        mRowDeltas = new int[mColumns];
        mStagedLaterPositions = new int[mColumns][];
    }

    private void rewindForPendingSuffix(final int start) {
        final int newOccupied = Math.min(start, mColumns);
        long height = 0L;
        int rowCount = 0;
        for (int lane = 0; lane < newOccupied; lane++) {
            final int size = countBefore(lane, start);
            mLaneSizes[lane] = size;
            mOldLaneSizes[lane] = size;
            mDirtyLaterBase[lane] = Math.max(1, size);
            final long end = lastBottom(lane);
            mOldLastBottom[lane] = end;
            height = Math.max(height, end);
            rowCount = Math.max(rowCount, size);
            mShortest[lane] = lane;
        }
        for (int lane = newOccupied; lane < mColumns; lane++) {
            mLaneSizes[lane] = 0;
            mOldLaneSizes[lane] = 0;
            mDirtyLaterBase[lane] = 1;
            mOldLastBottom[lane] = 0L;
        }
        mCount = start;
        mOccupied = newOccupied;
        mHeight = height;
        mRowCount = rowCount;
        if (mOccupied == mColumns) {
            buildHeap();
        }
    }

    private void abandonPendingSuffix() {
        for (int lane = 0; lane < mOccupied; lane++) {
            final int base = mDirtyLaterBase[lane];
            final int stagedLen = mLaneSizes[lane] - base;
            if (stagedLen > 0) {
                ensureLaterCapacity(lane, mLaneSizes[lane] - 1);
                System.arraycopy(
                        mStagedLaterPositions[lane], 0, mLaterPositions[lane], base - 1, stagedLen);
            }
        }
        mSavedCount = 0;
    }

    private int activeBlockCount() {
        return mCount == 0 ? 0 : ((mCount - 1) >>> CHECKPOINT_SHIFT) + 1;
    }

    private int countBefore(final int lane, final int position) {
        final int size = mLaneSizes[lane];
        if (size == 0 || position <= lane) {
            return 0;
        }
        if (position >= mCount) {
            return size;
        }
        if (size == 1 || packedPosition(lane, size - 1) < position) {
            return size;
        }
        int low;
        int high;
        if (mColumns <= MAX_CHECKPOINT_COLUMNS) {
            final int block = position >>> CHECKPOINT_SHIFT;
            low = mCheckpoints.laneCount(block, lane);
            if ((position & CHECKPOINT_MASK) == 0) {
                return low;
            }
            final int nextBlock = block + 1;
            high = nextBlock < activeBlockCount() ? mCheckpoints.laneCount(nextBlock, lane) : size;
        } else {
            low = 1;
            high = size;
        }
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (packedPosition(lane, mid) < position) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private long packedTop(final int position) {
        return mTops[position] + mCheckpoints.blockYDelta(position >>> CHECKPOINT_SHIFT);
    }

    private long packedBottom(final int position) {
        return mBottoms[position] + mCheckpoints.blockYDelta(position >>> CHECKPOINT_SHIFT);
    }

    private int packedRow(final int position) {
        return mRows[position]
                + mCheckpoints.laneRowDelta(mLanes[position], position >>> CHECKPOINT_SHIFT);
    }

    private int packedPosition(final int lane, final int row) {
        if (row == 0) {
            return lane;
        }
        if (mSavedCount > 0 && row >= mDirtyLaterBase[lane]) {
            return mStagedLaterPositions[lane][row - mDirtyLaterBase[lane]];
        }
        return mLaterPositions[lane][row - 1];
    }

    private int laneWidth(final int lane) {
        return mBaseWidth + (lane < mWideColumns ? 1 : 0);
    }

    @Override
    int gapAnchor(final long pixel, final int itemCount) {
        if (mColumns == 0 || itemCount <= 0) {
            return -1;
        }
        ensureThrough(pixel, itemCount);
        final int limit = Math.min(itemCount, mCount);
        final int next = firstStartAtOrAfter(pixel, limit);
        if (next == 0) {
            ensurePosition(0);
            return 0;
        }
        final int previous = latestEndBefore(next);
        if (next == itemCount) {
            return previous;
        }
        final long nextStart = next < mCount ? packedTop(next) : nextTop();
        final long distanceToNext = nextStart - pixel;
        final long distanceToPrevious = pixel - packedBottom(previous);
        if (distanceToPrevious <= distanceToNext) {
            return previous;
        }
        ensurePosition(next);
        return next;
    }

    private int latestEndBefore(final int limit) {
        final int lanes = Math.min(limit, mOccupied);
        int best = -1;
        long latest = Long.MIN_VALUE;
        for (int lane = 0; lane < lanes; lane++) {
            final int rows = countBefore(lane, limit);
            final int candidate = packedPosition(lane, rows - 1);
            final long bottom = packedBottom(candidate);
            if (bottom > latest || (bottom == latest && candidate < best)) {
                best = candidate;
                latest = bottom;
            }
        }
        return best;
    }

    @Override
    void ensurePosition(final int position, final int itemCount) {
        ensurePosition(position);
    }

    private void ensurePosition(final int position) {
        if (position < 0 || mColumns == 0 || position == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Unavailable masonry position " + position);
        }
        while (mCount <= position) {
            final long top = nextTop();
            append(top, position);
        }
    }

    private long nextTop() {
        return mOccupied < mColumns ? 0L : lastBottom(mShortest[0]) + mVerticalGap;
    }

    private long lastBottom(final int lane) {
        return packedBottom(packedPosition(lane, mLaneSizes[lane] - 1));
    }

    private int heightFor(final float ratio, final int lane) {
        final long pixels = Math.round(laneWidth(lane) / (double) ratio);
        final int limit = lane < mWideColumns ? mMaxWideHeight : mMaxHeight;
        return (int) Math.max(1L, Math.min(limit, pixels));
    }

    private void append(final long top, final int target) {
        checkCanPack();
        final int position = mCount;
        final float ratio = aspectRatioForPacking(position, 0);
        if (ratio == 0f) return;
        final boolean firstInLane = mOccupied < mColumns;
        final int lane = firstInLane ? mOccupied : mShortest[0];
        final long bottom = top + heightFor(ratio, lane);

        final int block = position >>> CHECKPOINT_SHIFT;
        if ((position & CHECKPOINT_MASK) == 0) {
            mCheckpoints.record(block, top, mHeight, mOccupied, mLaneSizes);
        }

        if (mSavedCount > 0) {
            final int oldLane = mLanes[position];
            final long oldBottom = mBottoms[position] + mCheckpoints.blockYDelta(block);
            mOldLastBottom[oldLane] = oldBottom;
            mOldLaneSizes[oldLane]++;
        }

        if (position == mBottoms.length) {
            growItems(target);
        }
        if (firstInLane) {
            if (lane == mLaneSizes.length) {
                growLanes();
            }
            mLaneSizes[lane] = 0;
            mShortest[mOccupied++] = lane;
        }
        final int row = mLaneSizes[lane]++;
        final long yDelta = mCheckpoints.blockYDelta(block);
        final int rDelta = mCheckpoints.laneRowDelta(lane, block);
        mLanes[position] = lane;
        mRows[position] = row - rDelta;
        mTops[position] = top - yDelta;
        mBottoms[position] = bottom - yDelta;
        if (row > 0) {
            if (mSavedCount > 0) {
                storeStagedLaterPosition(lane, row, position);
            } else {
                storeLaterPosition(lane, row, position);
            }
        }
        mCount = position + 1;
        mHeight = Math.max(mHeight, bottom);
        mRowCount = Math.max(mRowCount, row + 1);
        if (!firstInLane) {
            siftDown(0, bottom);
        } else if (mOccupied == mColumns) {
            buildHeap();
        }

        if (mSavedCount > 0) {
            if (mCount == mSavedCount) {
                abandonPendingSuffix();
            } else if (mOccupied == mColumns && mCount >= mDirtyEnd) {
                tryCouple();
            }
        }
    }

    private void tryCouple() {
        final long deltaY = lastBottom(0) - mOldLastBottom[0];
        boolean coupled = true;
        for (int lane = 1; lane < mColumns; lane++) {
            if (lastBottom(lane) - mOldLastBottom[lane] != deltaY) {
                coupled = false;
                break;
            }
        }
        if (!coupled) {
            if (mWideColumns == 0 && mCount == Math.max(mDirtyEnd, mColumns)) {
                long modSum = 0L;
                for (int lane = 0; lane < mColumns; lane++) {
                    modSum += (lastBottom(lane) - mOldLastBottom[lane]) % mColumns;
                }
                if (modSum % mColumns != 0L) {
                    abandonPendingSuffix();
                }
            }
            return;
        }
        final int p = mCount;
        final int savedCount = mSavedCount;
        final int b0 = p >>> CHECKPOINT_SHIFT;
        final int bLast = (savedCount - 1) >>> CHECKPOINT_SHIFT;
        final int firstFullBlock = (p & CHECKPOINT_MASK) == 0 ? b0 : b0 + 1;

        boolean anyRowDelta = false;
        final int[] rowDelta = mRowDeltas;
        int maxRows = 0;
        for (int lane = 0; lane < mColumns; lane++) {
            final int oldRowsAtP = mOldLaneSizes[lane];
            final int newRowsAtP = mLaneSizes[lane];
            final int delta = newRowsAtP - oldRowsAtP;
            rowDelta[lane] = delta;
            if (delta != 0) {
                anyRowDelta = true;
            }

            final int tailLen = mSavedLaneSizes[lane] - oldRowsAtP;
            final int newTotalRows = newRowsAtP + tailLen;
            final int newTotalLater = newTotalRows - 1;
            if (newTotalLater > 0) {
                ensureLaterCapacity(lane, newTotalLater);
                final int[] later = mLaterPositions[lane];
                final int oldTailStart = oldRowsAtP - 1;
                final int newTailStart = newRowsAtP - 1;
                if (tailLen > 0 && newTailStart != oldTailStart) {
                    System.arraycopy(later, oldTailStart, later, newTailStart, tailLen);
                }
                final int base = mDirtyLaterBase[lane];
                final int stagedLen = newRowsAtP - base;
                if (stagedLen > 0) {
                    System.arraycopy(mStagedLaterPositions[lane], 0, later, base - 1, stagedLen);
                }
            }
            mLaneSizes[lane] = newTotalRows;
            if (newTotalRows > maxRows) {
                maxRows = newTotalRows;
            }
        }

        if (firstFullBlock > b0 && (deltaY != 0L || anyRowDelta)) {
            final int blockEnd = Math.min(savedCount, firstFullBlock << CHECKPOINT_SHIFT);
            for (int q = p; q < blockEnd; q++) {
                mTops[q] += deltaY;
                mBottoms[q] += deltaY;
                if (anyRowDelta) {
                    final int rd = rowDelta[mLanes[q]];
                    if (rd != 0) {
                        mRows[q] += rd;
                    }
                }
            }
        }

        if (firstFullBlock <= bLast) {
            if (deltaY != 0L) {
                mCheckpoints.addBlockDeltaRange(firstFullBlock, bLast + 1, deltaY);
            }
            if (anyRowDelta) {
                for (int lane = 0; lane < mColumns; lane++) {
                    if (rowDelta[lane] != 0) {
                        mCheckpoints.addLaneRowDeltaRange(
                                lane, firstFullBlock, bLast + 1, rowDelta[lane]);
                    }
                }
            }
        }

        mCount = savedCount;
        mHeight = mSavedHeight + deltaY;
        mRowCount = maxRows;
        mSavedCount = 0;
        for (int lane = 0; lane < mColumns; lane++) {
            mShortest[lane] = lane;
        }
        buildHeap();
    }

    private void ensureLaterCapacity(final int lane, final int required) {
        final int[] positions = mLaterPositions[lane];
        if (positions == null) {
            mLaterPositions[lane] = new int[Math.max(mInitialLaneCapacity, required)];
        } else if (positions.length < required) {
            mLaterPositions[lane] =
                    Arrays.copyOf(
                            positions,
                            Math.max(required, MasonryCheckpoints.nextCapacity(positions.length)));
        }
    }

    private void storeLaterPosition(final int lane, final int row, final int position) {
        final int slot = row - 1;
        ensureLaterCapacity(lane, slot + 1);
        mLaterPositions[lane][slot] = position;
    }

    private void storeStagedLaterPosition(final int lane, final int row, final int position) {
        final int slot = row - mDirtyLaterBase[lane];
        int[] staged = mStagedLaterPositions[lane];
        if (staged == null) {
            staged = new int[Math.max(INITIAL_CAPACITY, slot + 1)];
            mStagedLaterPositions[lane] = staged;
        } else if (staged.length <= slot) {
            staged =
                    Arrays.copyOf(
                            staged,
                            Math.max(slot + 1, MasonryCheckpoints.nextCapacity(staged.length)));
            mStagedLaterPositions[lane] = staged;
        }
        staged[slot] = position;
    }

    private void buildHeap() {
        for (int i = mOccupied / 2 - 1; i >= 0; i--) {
            final int lane = mShortest[i];
            final long end = lastBottom(lane);
            siftDown(i, end);
        }
    }

    // The root lane travels down the heap. Its end stays fixed, and each child needs
    // only one lookup through the lane positions and any pending block deltas.
    private void siftDown(final int root, final long end) {
        final int lane = mShortest[root];
        int slot = root;
        while (slot < mOccupied / 2) {
            int child = slot * 2 + 1;
            final int right = child + 1;
            int childLane = mShortest[child];
            long childEnd = lastBottom(childLane);
            if (right < mOccupied) {
                final int rightLane = mShortest[right];
                final long rightEnd = lastBottom(rightLane);
                if (shorter(rightEnd, rightLane, childEnd, childLane)) {
                    child = right;
                    childLane = rightLane;
                    childEnd = rightEnd;
                }
            }
            if (!shorter(childEnd, childLane, end, lane)) {
                break;
            }
            mShortest[slot] = childLane;
            slot = child;
        }
        mShortest[slot] = lane;
    }

    private static boolean shorter(final long endA, final int a, final long endB, final int b) {
        return endA < endB || (endA == endB && a < b);
    }

    private void growItems(final int target) {
        // A known target can skip intermediate copies. Look no further than one
        // checkpoint ahead so a distant request cannot force a large allocation.
        final long lastInBlock = (long) mBottoms.length + CHECKPOINT_MASK;
        final int limit = (int) Math.min(target, lastInBlock);
        int capacity = MasonryCheckpoints.nextCapacity(mBottoms.length);
        while (capacity <= limit) {
            capacity = MasonryCheckpoints.nextCapacity(capacity);
        }
        mTops = Arrays.copyOf(mTops, capacity);
        mBottoms = Arrays.copyOf(mBottoms, capacity);
        mLanes = Arrays.copyOf(mLanes, capacity);
        mRows = Arrays.copyOf(mRows, capacity);
    }

    private void growLanes() {
        final int capacity = MasonryCheckpoints.nextCapacity(mOccupied);
        mLaterPositions = Arrays.copyOf(mLaterPositions, capacity);
        mLaneSizes = Arrays.copyOf(mLaneSizes, capacity);
        mShortest = Arrays.copyOf(mShortest, capacity);
    }
}
