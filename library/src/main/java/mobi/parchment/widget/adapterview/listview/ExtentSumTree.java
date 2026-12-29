// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview;

import mobi.parchment.engine.ExtentSumEngine;

/**
 * Run-length compressed B+ SumTree of positive row steps, plus a sparse residual-delta B+ SumTree
 * for patching stale prefix entries in logarithmic time, backed by {@link ExtentSumEngine}.
 */
final class ExtentSumTree {
    static final int MAX_ENTRIES = 32;
    static final int MIN_ENTRIES = 8;

    /** Callback supplying positive row steps ({@code extent + spacing}) on demand. */
    interface StepProvider {
        /**
         * Returns the positive row step at {@code position}, or {@code <= 0} when unavailable.
         *
         * @param position adapter item position
         * @return positive step in pixels, or {@code <= 0}
         */
        long stepAt(int position);
    }

    private static final class StepSourceAdapter implements ExtentSumEngine.StepSource {
        StepProvider mProvider;

        @Override
        public long stepAt(final int position) {
            return mProvider.stepAt(position);
        }
    }

    private final ExtentSumEngine mEngine = new ExtentSumEngine();
    private final StepSourceAdapter mStepAdapter = new StepSourceAdapter();

    int rowCount() {
        return mEngine.rowCount();
    }

    int runCount() {
        return mEngine.runCount();
    }

    long totalExtent() {
        return mEngine.totalExtent();
    }

    long estimatedBytes() {
        return mEngine.estimatedBytes();
    }

    void clear() {
        mEngine.clear();
    }

    long start(final int cell) {
        return mEngine.start(cell);
    }

    long stepAt(final int position) {
        return mEngine.stepAt(position);
    }

    int find(final long minimumNextStart) {
        return mEngine.find(minimumNextStart);
    }

    boolean appendRun(final int length, final long step) {
        return mEngine.appendRun(length, step);
    }

    boolean setStep(final int position, final long newStep) {
        return mEngine.setStep(position, newStep);
    }

    boolean invalidateRange(final int start, final int end, final StepProvider provider) {
        mStepAdapter.mProvider = provider;
        try {
            return mEngine.invalidateRange(start, end, mStepAdapter);
        } finally {
            mStepAdapter.mProvider = null;
        }
    }

    void truncate(final int newRowCount) {
        mEngine.truncate(newRowCount);
    }

    boolean prependRun(final int length, final long step) {
        return mEngine.prependRun(length, step);
    }

    boolean insertRunAt(final int index, final int length, final long step) {
        return mEngine.insertRunAt(index, length, step);
    }

    boolean splicePrepend(final ExtentSumTree prefix) {
        if (prefix == null) {
            return true;
        }
        return mEngine.splicePrepend(prefix.mEngine);
    }

    boolean spliceInsertAt(final int index, final ExtentSumTree inserted) {
        if (inserted == null) {
            return true;
        }
        return mEngine.spliceInsertAt(index, inserted.mEngine);
    }

    boolean checkInvariants() {
        return mEngine.checkInvariants();
    }

    /** Sparse key-ordered B+ SumTree mapping patched row indices to signed extent deltas. */
    static final class SparseDeltaTree {
        private final ExtentSumEngine.SparseDeltaIndex mIndex =
                new ExtentSumEngine.SparseDeltaIndex();

        int entryCount() {
            return mIndex.entryCount();
        }

        long estimatedBytes() {
            return mIndex.estimatedBytes();
        }

        long deltaAt(final int position) {
            return mIndex.deltaAt(position);
        }

        long prefixSum(final int exclusiveEnd) {
            return mIndex.prefixSum(exclusiveEnd);
        }

        boolean addDelta(final int position, final long delta) {
            return mIndex.addDelta(position, delta);
        }

        void clearRange(final int start, final int end) {
            mIndex.clearRange(start, end);
        }

        void shiftPositions(final int delta) {
            mIndex.shiftPositions(delta);
        }

        void shiftPositionsFrom(final int fromPosition, final int delta) {
            mIndex.shiftPositionsFrom(fromPosition, delta);
        }

        boolean checkInvariants() {
            return mIndex.checkInvariants();
        }
    }
}
