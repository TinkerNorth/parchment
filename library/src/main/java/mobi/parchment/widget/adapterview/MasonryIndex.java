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
    private static final int CHECKPOINT_SHIFT = 6;
    private static final int CHECKPOINT_STRIDE = 1 << CHECKPOINT_SHIFT;
    private static final int CHECKPOINT_MASK = CHECKPOINT_STRIDE - 1;
    private static final int MAX_CHECKPOINT_COLUMNS = 256;

    private final int mColumns;
    private final int mHorizontalGap;
    private final int mVerticalGap;
    private final int mBaseWidth;
    private final int mWideColumns;

    private long[] mTops = new long[INITIAL_CAPACITY];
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

    // 64-item block checkpoints stored in block-local coordinates (add block delta on read).
    private long[] mCheckpointMinY = new long[INITIAL_CAPACITY];
    private long[] mCheckpointMaxY = new long[INITIAL_CAPACITY];
    private int[] mCheckpointLaneCounts;

    // Power-of-two Fenwick trees storing lazy O(log(N/64)) block suffix shifts after coupling.
    private long[] mBlockDeltaTree;
    private boolean mHasBlockDelta;
    private int[][] mLaneRowDeltaTrees;
    private boolean mHasLaneRowDelta;

    // Saved suffix state for lazy coupling termination on non-structural range edits.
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
        if (mFirstStart >= mCount && mHeight <= start) return;
        final int activeBlocks = activeBlockCount();
        final int block = mFirstStart >>> CHECKPOINT_SHIFT;
        if ((mFirstStart & CHECKPOINT_MASK) == 0) {
            if (block < activeBlocks && checkpointMaxY(block) <= start) return;
        } else if (block + 1 < activeBlocks && checkpointMaxY(block + 1) <= start) {
            return;
        }
        final int lanes = Math.min(mFirstStart, mOccupied);
        for (int lane = 0; lane < lanes; lane++) {
            final int before = countBefore(lane, mFirstStart);
            final int position = packedPosition(lane, before - 1);
            if (packedBottom(position) > start) addCrossing(position);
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
        if (limit == 0) return 0;
        final int blocks = (limit + CHECKPOINT_MASK) >>> CHECKPOINT_SHIFT;
        int lowBlock = 0;
        int highBlock = blocks;
        while (lowBlock < highBlock) {
            final int mid = (lowBlock + highBlock) >>> 1;
            if (checkpointMinY(mid) < pixel) lowBlock = mid + 1;
            else highBlock = mid;
        }
        if (lowBlock == 0) return 0;
        final int block = lowBlock - 1;
        final long delta = blockYDelta(block);
        int low = (block << CHECKPOINT_SHIFT) + 1;
        int high = Math.min(limit, lowBlock << CHECKPOINT_SHIFT);
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (mTops[mid] + delta < pixel) low = mid + 1;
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
            if (packedBottom(position) <= y) low = mid + 1;
            else high = mid;
        }
        if (low == 0) return 0;
        final int previous = low - 1;
        final long previousEnd = packedBottom(packedPosition(lane, previous));
        final long nextStart = previousEnd + mVerticalGap;
        if (y < nextStart && y - previousEnd <= nextStart - y) return previous;
        if (low < rows) return low;
        return positionInLane(lane, low, itemCount) == -1 ? previous : low;
    }

    @Override
    void invalidateFrom(final int position) {
        final int clamped = Math.max(0, position);
        if (mSavedCount > 0) {
            abandonPendingSuffix();
        }
        if (clamped >= mCount) return;
        if (clamped == 0) {
            mCount = 0;
            mOccupied = 0;
            mHeight = 0;
            mRowCount = 0;
            clearBlockDeltas();
            return;
        }
        final int newOccupied = Math.min(clamped, mColumns);
        long height = 0;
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
        if (mOccupied == mColumns) buildHeap();
    }

    @Override
    void invalidateRange(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        final int start = Math.max(0, firstPosition);
        if (structureChanged) {
            invalidateFrom(start);
            return;
        }
        if (endPosition <= start) return;
        if (mSavedCount > 0) {
            if (start >= mSavedCount) return;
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
        if (start >= mCount) return;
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
        if (mSavedLaneSizes != null) return;
        mSavedLaneSizes = new int[mColumns];
        mOldLaneSizes = new int[mColumns];
        mOldLastBottom = new long[mColumns];
        mDirtyLaterBase = new int[mColumns];
        mRowDeltas = new int[mColumns];
        mStagedLaterPositions = new int[mColumns][];
    }

    private void rewindForPendingSuffix(final int start) {
        final int newOccupied = Math.min(start, mColumns);
        long height = 0;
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
        if (mOccupied == mColumns) buildHeap();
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

    private void clearBlockDeltas() {
        if (mHasBlockDelta) {
            Arrays.fill(mBlockDeltaTree, 0L);
            mHasBlockDelta = false;
        }
        if (mHasLaneRowDelta) {
            Arrays.fill(mLaneRowDeltaTrees, null);
            mHasLaneRowDelta = false;
        }
    }

    private int activeBlockCount() {
        return mCount == 0 ? 0 : ((mCount - 1) >>> CHECKPOINT_SHIFT) + 1;
    }

    private int countBefore(final int lane, final int position) {
        final int size = mLaneSizes[lane];
        if (size == 0 || position <= lane) return 0;
        if (position >= mCount) return size;
        if (size == 1 || packedPosition(lane, size - 1) < position) return size;
        int low;
        int high;
        if (mColumns <= MAX_CHECKPOINT_COLUMNS) {
            final int block = position >>> CHECKPOINT_SHIFT;
            low = checkpointLaneCount(block, lane);
            if ((position & CHECKPOINT_MASK) == 0) return low;
            final int nextBlock = block + 1;
            high = nextBlock < activeBlockCount() ? checkpointLaneCount(nextBlock, lane) : size;
        } else {
            low = 1;
            high = size;
        }
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (packedPosition(lane, mid) < position) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private long packedTop(final int position) {
        return mTops[position] + blockYDelta(position >>> CHECKPOINT_SHIFT);
    }

    private long packedBottom(final int position) {
        return mBottoms[position] + blockYDelta(position >>> CHECKPOINT_SHIFT);
    }

    private int packedRow(final int position) {
        return mRows[position] + laneRowDelta(mLanes[position], position >>> CHECKPOINT_SHIFT);
    }

    private int packedPosition(final int lane, final int row) {
        if (row == 0) return lane;
        if (mSavedCount > 0 && row >= mDirtyLaterBase[lane]) {
            return mStagedLaterPositions[lane][row - mDirtyLaterBase[lane]];
        }
        return mLaterPositions[lane][row - 1];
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
        return packedBottom(packedPosition(lane, mLaneSizes[lane] - 1));
    }

    private int readHeight(final int position, final int lane) {
        final float ratio = aspectRatio(position);
        final long pixels = Math.round(laneWidth(lane) / (double) ratio);
        return (int) Math.max(1L, Math.min(View.MEASURED_SIZE_MASK, pixels));
    }

    private void append() {
        final int position = mCount;
        final boolean firstInLane = mOccupied < mColumns;
        final int lane = firstInLane ? mOccupied : mShortest[0];
        final long top = nextTop();
        final long bottom = top + readHeight(position, lane);

        final int block = position >>> CHECKPOINT_SHIFT;
        if ((position & CHECKPOINT_MASK) == 0) {
            recordCheckpoint(block, top, mHeight);
        }

        if (mSavedCount > 0) {
            final int oldLane = mLanes[position];
            final long oldBottom = mBottoms[position] + blockYDelta(block);
            mOldLastBottom[oldLane] = oldBottom;
            mOldLaneSizes[oldLane]++;
        }

        if (position == mBottoms.length) growItems();
        if (firstInLane) {
            if (lane == mLaneSizes.length) growLanes();
            mLaneSizes[lane] = 0;
            mShortest[mOccupied++] = lane;
        }
        final int row = mLaneSizes[lane]++;
        final long yDelta = blockYDelta(block);
        final int rDelta = laneRowDelta(lane, block);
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
        if (!firstInLane) siftDown(0);
        else if (mOccupied == mColumns) buildHeap();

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
            if (delta != 0) anyRowDelta = true;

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
            if (newTotalRows > maxRows) maxRows = newTotalRows;
        }

        if (firstFullBlock > b0 && (deltaY != 0L || anyRowDelta)) {
            final int blockEnd = Math.min(savedCount, firstFullBlock << CHECKPOINT_SHIFT);
            for (int q = p; q < blockEnd; q++) {
                mTops[q] += deltaY;
                mBottoms[q] += deltaY;
                if (anyRowDelta) {
                    final int rd = rowDelta[mLanes[q]];
                    if (rd != 0) mRows[q] += rd;
                }
            }
        }

        if (firstFullBlock <= bLast) {
            if (deltaY != 0L) {
                addBlockDeltaRange(firstFullBlock, bLast + 1, deltaY);
            }
            if (anyRowDelta) {
                for (int lane = 0; lane < mColumns; lane++) {
                    if (rowDelta[lane] != 0) {
                        addLaneRowDeltaRange(lane, firstFullBlock, bLast + 1, rowDelta[lane]);
                    }
                }
            }
        }

        mCount = savedCount;
        mHeight = mSavedHeight + deltaY;
        mRowCount = maxRows;
        mSavedCount = 0;
        for (int lane = 0; lane < mColumns; lane++) mShortest[lane] = lane;
        buildHeap();
    }

    private void recordCheckpoint(final int block, final long minY, final long maxY) {
        if (block >= mCheckpointMinY.length) {
            final int capacity = nextCapacity(Math.max(INITIAL_CAPACITY, block + 1));
            mCheckpointMinY = Arrays.copyOf(mCheckpointMinY, capacity);
            mCheckpointMaxY = Arrays.copyOf(mCheckpointMaxY, capacity);
        }
        final long yDelta = blockYDelta(block);
        mCheckpointMinY[block] = minY - yDelta;
        mCheckpointMaxY[block] = maxY - yDelta;
        if (block > 0 && mColumns <= MAX_CHECKPOINT_COLUMNS) {
            final int offset = (block - 1) * mColumns;
            final int required = offset + mColumns;
            if (mCheckpointLaneCounts == null || required > mCheckpointLaneCounts.length) {
                final int blocks = Math.max(INITIAL_CAPACITY, nextCapacity(block));
                final long target = Math.max(required, (long) blocks * mColumns);
                final int newLen = (int) Math.min(Integer.MAX_VALUE, target);
                mCheckpointLaneCounts =
                        mCheckpointLaneCounts == null
                                ? new int[newLen]
                                : Arrays.copyOf(mCheckpointLaneCounts, newLen);
            }
            for (int lane = 0; lane < mColumns; lane++) {
                final int count = lane < mOccupied ? mLaneSizes[lane] : 0;
                mCheckpointLaneCounts[offset + lane] = count - laneRowDelta(lane, block);
            }
        }
    }

    private long checkpointMinY(final int block) {
        return mCheckpointMinY[block] + blockYDelta(block);
    }

    private long checkpointMaxY(final int block) {
        return mCheckpointMaxY[block] + blockYDelta(block);
    }

    private int checkpointLaneCount(final int block, final int lane) {
        if (block == 0) return 0;
        return mCheckpointLaneCounts[(block - 1) * mColumns + lane] + laneRowDelta(lane, block);
    }

    private void addBlockDeltaRange(
            final int fromBlock, final int toBlockExclusive, final long delta) {
        if (delta == 0L || fromBlock >= toBlockExclusive) return;
        ensureBlockDeltaCapacity(toBlockExclusive + 1);
        mHasBlockDelta = true;
        fenwickAddLong(mBlockDeltaTree, fromBlock + 1, delta);
        fenwickAddLong(mBlockDeltaTree, toBlockExclusive + 1, -delta);
    }

    private void ensureBlockDeltaCapacity(final int required) {
        if (mBlockDeltaTree != null && mBlockDeltaTree.length - 1 >= required) return;
        final int capacity = nextPowerOfTwo(required);
        mBlockDeltaTree =
                mBlockDeltaTree == null
                        ? new long[capacity + 1]
                        : Arrays.copyOf(mBlockDeltaTree, capacity + 1);
    }

    private static void fenwickAddLong(final long[] tree, final int index, final long delta) {
        for (int i = index; i < tree.length; i += i & -i) {
            tree[i] += delta;
        }
    }

    private long blockYDelta(final int block) {
        if (!mHasBlockDelta || block == 0) return 0L;
        final long[] tree = mBlockDeltaTree;
        int i = Math.min(block + 1, tree.length - 1);
        long sum = 0L;
        while (i > 0) {
            sum += tree[i];
            i -= i & -i;
        }
        return sum;
    }

    private void addLaneRowDeltaRange(
            final int lane, final int fromBlock, final int toBlockExclusive, final int delta) {
        if (delta == 0 || fromBlock >= toBlockExclusive) return;
        if (mLaneRowDeltaTrees == null) {
            mLaneRowDeltaTrees = new int[mColumns][];
        }
        int[] tree = mLaneRowDeltaTrees[lane];
        final int required = toBlockExclusive + 1;
        if (tree == null || tree.length - 1 < required) {
            final int capacity = nextPowerOfTwo(required);
            tree = tree == null ? new int[capacity + 1] : Arrays.copyOf(tree, capacity + 1);
            mLaneRowDeltaTrees[lane] = tree;
        }
        mHasLaneRowDelta = true;
        fenwickAddInt(tree, fromBlock + 1, delta);
        fenwickAddInt(tree, toBlockExclusive + 1, -delta);
    }

    private static void fenwickAddInt(final int[] tree, final int index, final int delta) {
        for (int i = index; i < tree.length; i += i & -i) {
            tree[i] += delta;
        }
    }

    private int laneRowDelta(final int lane, final int block) {
        if (!mHasLaneRowDelta || block == 0) return 0;
        final int[] tree = mLaneRowDeltaTrees[lane];
        if (tree == null) return 0;
        int i = Math.min(block + 1, tree.length - 1);
        int sum = 0;
        while (i > 0) {
            sum += tree[i];
            i -= i & -i;
        }
        return sum;
    }

    private void ensureLaterCapacity(final int lane, final int required) {
        final int[] positions = mLaterPositions[lane];
        if (positions == null) {
            mLaterPositions[lane] = new int[Math.max(INITIAL_CAPACITY, required)];
        } else if (positions.length < required) {
            mLaterPositions[lane] =
                    Arrays.copyOf(positions, Math.max(required, nextCapacity(positions.length)));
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
            staged = Arrays.copyOf(staged, Math.max(slot + 1, nextCapacity(staged.length)));
            mStagedLaterPositions[lane] = staged;
        }
        staged[slot] = position;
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
        mTops = Arrays.copyOf(mTops, capacity);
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

    private static int nextPowerOfTwo(final int minValue) {
        int capacity = INITIAL_CAPACITY;
        while (capacity < minValue) {
            if (capacity >= (1 << 30)) return 1 << 30;
            capacity <<= 1;
        }
        return capacity;
    }
}
