// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import java.util.Arrays;

/**
 * 64-item block checkpoints and power-of-two Fenwick lazy suffix-shift tables backing {@link
 * MasonryKernel}.
 */
final class MasonryCheckpoints {
    static final int INITIAL_CAPACITY = 8;
    static final int CHECKPOINT_SHIFT = 6;
    static final int CHECKPOINT_STRIDE = 1 << CHECKPOINT_SHIFT;
    static final int CHECKPOINT_MASK = CHECKPOINT_STRIDE - 1;
    static final int MAX_CHECKPOINT_COLUMNS = 256;

    private final int mColumns;
    private long[] mCheckpointMinY = new long[INITIAL_CAPACITY];
    private long[] mCheckpointMaxY = new long[INITIAL_CAPACITY];
    private int[] mCheckpointLaneCounts;
    private long[] mBlockDeltaTree;
    private boolean mHasBlockDelta;
    private int[][] mLaneRowDeltaTrees;
    private boolean mHasLaneRowDelta;

    MasonryCheckpoints(final int columns) {
        mColumns = columns;
    }

    void clearDeltas() {
        if (mHasBlockDelta) {
            Arrays.fill(mBlockDeltaTree, 0L);
            mHasBlockDelta = false;
        }
        if (mHasLaneRowDelta) {
            Arrays.fill(mLaneRowDeltaTrees, null);
            mHasLaneRowDelta = false;
        }
    }

    void record(
            final int block,
            final long minY,
            final long maxY,
            final int occupied,
            final int[] laneSizes) {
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
                final int count = lane < occupied ? laneSizes[lane] : 0;
                mCheckpointLaneCounts[offset + lane] = count - laneRowDelta(lane, block);
            }
        }
    }

    long minY(final int block) {
        return mCheckpointMinY[block] + blockYDelta(block);
    }

    long maxY(final int block) {
        return mCheckpointMaxY[block] + blockYDelta(block);
    }

    int laneCount(final int block, final int lane) {
        if (block == 0) {
            return 0;
        }
        return mCheckpointLaneCounts[(block - 1) * mColumns + lane] + laneRowDelta(lane, block);
    }

    void addBlockDeltaRange(final int fromBlock, final int toBlockExclusive, final long delta) {
        if (delta == 0L || fromBlock >= toBlockExclusive) {
            return;
        }
        final int required = toBlockExclusive + 1;
        if (mBlockDeltaTree == null || mBlockDeltaTree.length - 1 < required) {
            final int capacity = nextPowerOfTwo(required);
            mBlockDeltaTree =
                    mBlockDeltaTree == null
                            ? new long[capacity + 1]
                            : Arrays.copyOf(mBlockDeltaTree, capacity + 1);
        }
        mHasBlockDelta = true;
        fenwickAddLong(mBlockDeltaTree, fromBlock + 1, delta);
        fenwickAddLong(mBlockDeltaTree, toBlockExclusive + 1, -delta);
    }

    long blockYDelta(final int block) {
        if (!mHasBlockDelta || block == 0) {
            return 0L;
        }
        final long[] tree = mBlockDeltaTree;
        int i = Math.min(block + 1, tree.length - 1);
        long sum = 0L;
        while (i > 0) {
            sum += tree[i];
            i -= i & -i;
        }
        return sum;
    }

    void addLaneRowDeltaRange(
            final int lane, final int fromBlock, final int toBlockExclusive, final int delta) {
        if (delta == 0 || fromBlock >= toBlockExclusive) {
            return;
        }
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

    int laneRowDelta(final int lane, final int block) {
        if (!mHasLaneRowDelta || block == 0) {
            return 0;
        }
        final int[] tree = mLaneRowDeltaTrees[lane];
        if (tree == null) {
            return 0;
        }
        int i = Math.min(block + 1, tree.length - 1);
        int sum = 0;
        while (i > 0) {
            sum += tree[i];
            i -= i & -i;
        }
        return sum;
    }

    static int nextCapacity(final int count) {
        return (int) Math.min(Integer.MAX_VALUE, (long) count + count / 2);
    }

    private static void fenwickAddLong(final long[] tree, final int index, final long delta) {
        for (int i = index; i < tree.length; i += i & -i) {
            tree[i] += delta;
        }
    }

    private static void fenwickAddInt(final int[] tree, final int index, final int delta) {
        for (int i = index; i < tree.length; i += i & -i) {
            tree[i] += delta;
        }
    }

    private static int nextPowerOfTwo(final int minValue) {
        int capacity = INITIAL_CAPACITY;
        while (capacity < minValue) {
            if (capacity >= (1 << 30)) {
                return 1 << 30;
            }
            capacity <<= 1;
        }
        return capacity;
    }
}
