// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-JVM list diffing kernel computing stable-ID remapping, change payloads, dirty ranges, and
 * pure or tail-evicting prepend detection without any Android dependencies.
 */
final class ListDiffEngine {
    static final int INVALID_POSITION = -1;

    /** Supplies stable IDs, content equality, and change payloads for diffing. */
    interface ItemDiffer<T> {
        long getStableId(T item);

        boolean areContentsTheSame(T previous, T next);

        Object getChangePayload(T previous, T next);
    }

    /** Cooperative cancellation predicate polled during worker diffing. */
    interface CancellationSignal {
        boolean isCancelled();
    }

    /** Bounds-checked {@link AdapterUpdate} implementation produced by {@link ListDiffEngine}. */
    static final class Difference implements AdapterUpdate {
        final int[] mPositions;
        final Object[] mPayloads;
        boolean mStructureChanged;
        boolean mContentChanged;
        int mChangedStart;
        int mChangedEnd;
        int mPrependedCount;

        Difference(final int oldSize, final int newSize) {
            mPositions = new int[oldSize];
            Arrays.fill(mPositions, INVALID_POSITION);
            mPayloads = new Object[newSize];
            Arrays.fill(mPayloads, UNCHANGED);
            mStructureChanged = oldSize != newSize;
        }

        @Override
        public boolean changesStructure() {
            return mStructureChanged;
        }

        @Override
        public int mapPosition(final int previous) {
            if (previous < 0 || previous >= mPositions.length) {
                return INVALID_POSITION;
            }
            return mPositions[previous];
        }

        @Override
        public Object payloadAt(final int position) {
            if (position < 0 || position >= mPayloads.length) {
                return UNCHANGED;
            }
            return mPayloads[position];
        }

        @Override
        public int changedStart() {
            return mChangedStart;
        }

        @Override
        public int changedEnd() {
            return mChangedEnd;
        }

        @Override
        public int prependedCount() {
            return mPrependedCount;
        }
    }

    /** Outcome of a single {@link #computeDiff} pass. */
    static final class DiffResult {
        static final int STATUS_COMPUTED = 0;
        static final int STATUS_CANCELLED = 1;
        static final int STATUS_DUPLICATE_ID = 2;

        static final DiffResult CANCELLED = new DiffResult(STATUS_CANCELLED, 0L, null, null);

        final int mStatus;
        final long mDuplicateId;
        final Map<Long, Integer> mNextPositions;
        final Difference mDifference;

        private DiffResult(
                final int status,
                final long duplicateId,
                final Map<Long, Integer> nextPositions,
                final Difference difference) {
            mStatus = status;
            mDuplicateId = duplicateId;
            mNextPositions = nextPositions;
            mDifference = difference;
        }

        static DiffResult duplicateId(final long duplicateId) {
            return new DiffResult(STATUS_DUPLICATE_ID, duplicateId, null, null);
        }

        static DiffResult computed(
                final Map<Long, Integer> nextPositions, final Difference difference) {
            return new DiffResult(STATUS_COMPUTED, 0L, nextPositions, difference);
        }
    }

    private ListDiffEngine() {}

    static <T> DiffResult computeDiff(
            final List<T> previous,
            final Map<Long, Integer> previousPositions,
            final List<T> next,
            final ItemDiffer<T> differ,
            final CancellationSignal cancellation) {
        if (cancellation.isCancelled()) {
            return DiffResult.CANCELLED;
        }
        final int oldSize = previous.size();
        final int nextSize = next.size();
        final Map<Long, Integer> nextPositions = new HashMap<>();
        final Difference difference = new Difference(oldSize, nextSize);
        int changedStart = Integer.MAX_VALUE;
        int changedEnd = 0;
        for (int index = 0; index < nextSize; index++) {
            if (cancellation.isCancelled()) {
                return DiffResult.CANCELLED;
            }
            final T nextItem = next.get(index);
            final long id = differ.getStableId(nextItem);
            final Integer existing = nextPositions.put(id, index);
            if (existing != null) {
                if (cancellation.isCancelled()) {
                    return DiffResult.CANCELLED;
                }
                return DiffResult.duplicateId(id);
            }
            final Integer prevIndexObj = previousPositions.get(id);
            if (prevIndexObj == null) {
                difference.mStructureChanged = true;
                if (index < changedStart) {
                    changedStart = index;
                }
                if (index + 1 > changedEnd) {
                    changedEnd = index + 1;
                }
                continue;
            }
            final int previousIndex = prevIndexObj;
            difference.mPositions[previousIndex] = index;
            if (previousIndex != index) {
                difference.mStructureChanged = true;
                final int low = Math.min(previousIndex, index);
                final int high = Math.max(previousIndex, index) + 1;
                if (low < changedStart) {
                    changedStart = low;
                }
                if (high > changedEnd) {
                    changedEnd = high;
                }
            }
            final T oldItem = previous.get(previousIndex);
            if (differ.areContentsTheSame(oldItem, nextItem)) {
                continue;
            }
            if (cancellation.isCancelled()) {
                return DiffResult.CANCELLED;
            }
            difference.mPayloads[index] = differ.getChangePayload(oldItem, nextItem);
            difference.mContentChanged = true;
            if (index < changedStart) {
                changedStart = index;
            }
            if (index + 1 > changedEnd) {
                changedEnd = index + 1;
            }
        }

        if (cancellation.isCancelled()) {
            return DiffResult.CANCELLED;
        }
        if (difference.mStructureChanged) {
            for (int oldIndex = 0; oldIndex < oldSize; oldIndex++) {
                if (difference.mPositions[oldIndex] == INVALID_POSITION) {
                    if (oldIndex < changedStart) {
                        changedStart = oldIndex;
                    }
                    if (oldIndex + 1 > changedEnd) {
                        changedEnd = oldIndex + 1;
                    }
                }
            }
        }
        difference.mChangedStart = changedStart == Integer.MAX_VALUE ? 0 : changedStart;
        difference.mChangedEnd = changedEnd;
        difference.mPrependedCount = detectPrependedCount(difference, oldSize, nextSize);

        if (cancellation.isCancelled()) {
            return DiffResult.CANCELLED;
        }
        return DiffResult.computed(nextPositions, difference);
    }

    /**
     * Detects both pure prepends ({@code nextSize > oldSize}) and bounded-eviction prepends where
     * tail items are evicted to maintain a fixed maximum window ({@code nextSize <= oldSize +
     * delta}), while rejecting rotations, mid-inserts, appends, and content modifications.
     */
    static int detectPrependedCount(
            final Difference difference, final int oldSize, final int nextSize) {
        if (difference.mContentChanged || nextSize <= 0) {
            return 0;
        }
        if (oldSize == 0) {
            return nextSize;
        }
        final int delta = difference.mPositions[0];
        if (delta <= 0 || delta >= nextSize) {
            return 0;
        }
        final int retained = nextSize - delta;
        if (retained <= 0 || retained > oldSize) {
            return 0;
        }
        for (int oldIndex = 0; oldIndex < retained; oldIndex++) {
            if (difference.mPositions[oldIndex] != oldIndex + delta) {
                return 0;
            }
        }
        for (int oldIndex = retained; oldIndex < oldSize; oldIndex++) {
            if (difference.mPositions[oldIndex] != INVALID_POSITION) {
                return 0;
            }
        }
        return delta;
    }
}
