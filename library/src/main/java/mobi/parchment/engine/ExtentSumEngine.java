// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;

/**
 * Pure-JVM run-length compressed B+ SumTree and sparse residual-delta index for logarithmic linear
 * list extent queries, appends, prepends, interior splices, and measured-height healing.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class ExtentSumEngine {

    /** Sentinel returned when a row start or step query is out of bounds. */
    public static final long NO_START = -1L;

    /** Sentinel returned when {@link #find(long)} is invoked on an empty index. */
    public static final int NO_POSITION = -1;

    /** Callback supplying positive row steps ({@code extent + spacing}) on demand. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface StepSource {
        /**
         * Returns the positive row step at {@code position}, or {@code <= 0} when unavailable.
         *
         * @param position adapter item position
         * @return positive step in pixels, or {@code <= 0}
         */
        long stepAt(int position);
    }

    /** Immutable summary snapshot of an {@link ExtentSumEngine} instance. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class RunSnapshot {
        private final int mRowCount;
        private final int mRunCount;
        private final long mTotalExtent;
        private final long mEstimatedBytes;

        RunSnapshot(
                final int rowCount,
                final int runCount,
                final long totalExtent,
                final long estimatedBytes) {
            mRowCount = rowCount;
            mRunCount = runCount;
            mTotalExtent = totalExtent;
            mEstimatedBytes = estimatedBytes;
        }

        /**
         * Returns the total number of indexed rows.
         *
         * @return nonnegative row count
         */
        public int rowCount() {
            return mRowCount;
        }

        /**
         * Returns the number of compressed runs currently stored in the tree.
         *
         * @return nonnegative run count
         */
        public int runCount() {
            return mRunCount;
        }

        /**
         * Returns the sum of all row steps in pixels.
         *
         * @return cumulative extent in pixels
         */
        public long totalExtent() {
            return mTotalExtent;
        }

        /**
         * Returns an estimate of the heap bytes retained by tree nodes.
         *
         * @return estimated retained heap bytes
         */
        public long estimatedBytes() {
            return mEstimatedBytes;
        }
    }

    /**
     * Pure-JVM sparse residual-delta B+ SumTree storing only non-zero per-position adjustments over
     * an external exact-prefix extent source.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class SparseDeltaIndex {
        private final ExtentSparseDeltaTree mTree = new ExtentSparseDeltaTree();

        /** Creates an empty sparse delta index allocating zero tree nodes until patched. */
        public SparseDeltaIndex() {}

        /**
         * Returns the number of non-zero patched entries stored in this index.
         *
         * @return active patch entry count
         */
        public int entryCount() {
            return mTree.entryCount();
        }

        /**
         * Returns an estimate of the heap bytes retained by this index.
         *
         * @return estimated retained heap bytes
         */
        public long estimatedBytes() {
            return mTree.estimatedBytes();
        }

        /** Clears all stored deltas and releases tree nodes. */
        public void clear() {
            mTree.clear();
        }

        /**
         * Returns the cumulative residual delta stored at {@code position}.
         *
         * @param position nonnegative adapter position
         * @return stored delta in pixels, or {@code 0} when unpatched
         */
        public long deltaAt(final int position) {
            return mTree.deltaAt(position);
        }

        /**
         * Returns the sum of all residual deltas strictly before {@code exclusiveEnd}.
         *
         * @param exclusiveEnd exclusive upper position bound
         * @return cumulative delta sum in pixels
         */
        public long prefixSum(final int exclusiveEnd) {
            return mTree.prefixSum(exclusiveEnd);
        }

        /**
         * Adds {@code delta} to the residual entry at {@code position}, removing the entry if the
         * combined delta becomes zero.
         *
         * @param position nonnegative adapter position
         * @param delta signed delta in pixels
         * @return {@code true} if applied without overflow, {@code false} otherwise
         */
        public boolean addDelta(final int position, final long delta) {
            return mTree.addDelta(position, delta);
        }

        /**
         * Removes all residual entries in {@code [start, end)}.
         *
         * @param start inclusive lower position bound
         * @param end exclusive upper position bound
         */
        public void clearRange(final int start, final int end) {
            mTree.clearRange(start, end);
        }

        /**
         * Shifts all stored delta positions upward by {@code delta}, dropping entries that would
         * exceed {@link Integer#MAX_VALUE}.
         *
         * @param delta nonnegative shift amount
         */
        public void shiftPositions(final int delta) {
            mTree.shiftPositions(delta);
        }

        /**
         * Shifts stored delta positions at or after {@code fromPosition} upward by {@code delta} in
         * logarithmic time, preserving entries before {@code fromPosition}.
         *
         * @param fromPosition inclusive lower position bound to shift
         * @param delta nonnegative shift amount
         */
        public void shiftPositionsFrom(final int fromPosition, final int delta) {
            mTree.shiftPositionsFrom(fromPosition, delta);
        }

        /**
         * Verifies all internal B+ tree structural and aggregate invariants.
         *
         * @return {@code true} when all invariants hold
         */
        public boolean checkInvariants() {
            return mTree.checkInvariants();
        }
    }

    private final ExtentRunTree mTree = new ExtentRunTree();

    /** Creates an empty run-length extent sum engine. */
    public ExtentSumEngine() {}

    /**
     * Returns the total number of rows currently indexed.
     *
     * @return nonnegative row count
     */
    public int rowCount() {
        return mTree.rowCount();
    }

    /**
     * Returns the number of compressed runs currently stored.
     *
     * @return nonnegative run count
     */
    public int runCount() {
        return mTree.runCount();
    }

    /**
     * Returns the sum of all row steps in pixels.
     *
     * @return total cumulative extent in pixels
     */
    public long totalExtent() {
        return mTree.totalExtent();
    }

    /**
     * Returns an estimate of the heap bytes retained by tree nodes.
     *
     * @return estimated retained heap bytes
     */
    public long estimatedBytes() {
        return mTree.estimatedBytes();
    }

    /**
     * Captures an immutable summary snapshot of the current tree metrics.
     *
     * @return immutable {@link RunSnapshot}
     */
    @NonNull
    public RunSnapshot snapshot() {
        return new RunSnapshot(
                mTree.rowCount(), mTree.runCount(), mTree.totalExtent(), mTree.estimatedBytes());
    }

    /** Clears all indexed runs and resets the engine to empty. */
    public void clear() {
        mTree.clear();
    }

    /**
     * Returns the cumulative pixel start offset of row {@code cell} in {@code [0, rowCount()]}.
     *
     * @param cell row index in {@code [0, rowCount()]}
     * @return cumulative pixel offset, or {@link #NO_START} if out of bounds
     */
    public long start(final int cell) {
        return mTree.start(cell);
    }

    /**
     * Returns the positive row step stored at {@code position}.
     *
     * @param position row index in {@code [0, rowCount())}
     * @return row step in pixels, or {@link #NO_START} if out of bounds
     */
    public long stepAt(final int position) {
        return mTree.stepAt(position);
    }

    /**
     * Returns the first row index whose exclusive end pixel is at least {@code minimumNextStart}.
     *
     * @param minimumNextStart target cumulative pixel threshold
     * @return matching row index in {@code [0, rowCount())}, or {@link #NO_POSITION} when empty
     */
    public int find(final long minimumNextStart) {
        return mTree.find(minimumNextStart);
    }

    /**
     * Appends a uniform run of {@code length} rows, each with positive step {@code step}.
     *
     * @param length positive row count
     * @param step positive step per row in pixels
     * @return {@code true} if appended without overflow, {@code false} otherwise
     */
    public boolean appendRun(final int length, final long step) {
        return mTree.appendRun(length, step);
    }

    /**
     * Replaces the step stored for a single row at {@code position}.
     *
     * @param position row index in {@code [0, rowCount())}
     * @param newStep positive replacement step in pixels
     * @return {@code true} if updated without overflow, {@code false} otherwise
     */
    public boolean setStep(final int position, final long newStep) {
        return mTree.setStep(position, newStep);
    }

    /**
     * Replaces steps in {@code [start, end)} with values read from {@code source}.
     *
     * @param start inclusive start row index
     * @param end exclusive end row index
     * @param source callback supplying replacement positive row steps
     * @return {@code true} if the range was updated cleanly, {@code false} otherwise
     */
    public boolean invalidateRange(
            final int start, final int end, @NonNull final StepSource source) {
        return mTree.invalidateRange(start, end, source);
    }

    /**
     * Truncates the tree to retain only the first {@code newRowCount} rows.
     *
     * @param newRowCount desired retained row count
     */
    public void truncate(final int newRowCount) {
        mTree.truncate(newRowCount);
    }

    /**
     * Prepends a uniform run of {@code length} rows at index {@code 0}.
     *
     * @param length nonnegative row count
     * @param step positive step per row in pixels
     * @return {@code true} if prepended without overflow, {@code false} otherwise
     */
    public boolean prependRun(final int length, final long step) {
        return mTree.prependRun(length, step);
    }

    /**
     * Inserts a uniform run of {@code length} rows with step {@code step} at {@code index} in
     * logarithmic time, coalescing adjacent runs of equal step.
     *
     * @param index insertion index in {@code [0, rowCount()]}
     * @param length nonnegative row count
     * @param step positive step per row in pixels
     * @return {@code true} if inserted without overflow, {@code false} otherwise
     */
    public boolean insertRunAt(final int index, final int length, final long step) {
        return mTree.insertRunAt(index, length, step);
    }

    /**
     * Splices all runs from {@code prefix} ahead of this tree in logarithmic time, clearing {@code
     * prefix} upon success.
     *
     * @param prefix source engine to prepend, or {@code null} for a no-op
     * @return {@code true} if spliced without overflow, {@code false} otherwise
     */
    public boolean splicePrepend(@Nullable final ExtentSumEngine prefix) {
        return mTree.splicePrepend(prefix == null ? null : prefix.mTree);
    }

    /**
     * Splices all runs from {@code inserted} at {@code index} in logarithmic time, clearing {@code
     * inserted} upon success.
     *
     * @param index insertion index in {@code [0, rowCount()]}
     * @param inserted source engine to splice, or {@code null} for a no-op
     * @return {@code true} if spliced without overflow, {@code false} otherwise
     */
    public boolean spliceInsertAt(final int index, @Nullable final ExtentSumEngine inserted) {
        return mTree.spliceInsertAt(index, inserted == null ? null : inserted.mTree);
    }

    /**
     * Verifies all internal B+ tree structural, coalescing, and aggregate invariants.
     *
     * @return {@code true} when all invariants hold
     */
    public boolean checkInvariants() {
        return mTree.checkInvariants();
    }
}
