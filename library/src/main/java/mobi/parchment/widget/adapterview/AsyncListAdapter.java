// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Compares immutable items on the supplied worker executor and publishes the newest list on main.
 *
 * @param <T> immutable item model type
 */
public abstract class AsyncListAdapter<T> extends IncrementalAdapter implements StableIdLookup {
    private static final String DUPLICATE_ID_ERROR =
            "AsyncListAdapter requires unique stable IDs. Duplicate ID: ";

    /** Terminal outcome of an {@link #submitList(List, OnListSubmittedListener)} request. */
    public enum SubmitOutcome {
        /** The submitted snapshot was published as the active adapter contents. */
        COMMITTED,
        /** A newer {@link #submitList} call superseded this submission before it published. */
        SUPERSEDED,
        /** The submission was rejected (for example, duplicate stable IDs or worker rejection). */
        REJECTED
    }

    /** Receives one terminal outcome on the main looper for a {@link #submitList} request. */
    public interface OnListSubmittedListener {
        /**
         * Called once on the main looper when the submission commits, is superseded, or is
         * rejected.
         *
         * @param outcome terminal submission outcome
         */
        void onListSubmitted(@NonNull SubmitOutcome outcome);
    }

    private final Executor mWorker;
    final Handler mMain = new Handler(Looper.getMainLooper());
    Map<Long, Integer> mPositions = Collections.emptyMap();
    List<T> mItems = Collections.emptyList();
    private final PendingComparison<T> mPending = new PendingComparison<>();
    volatile long mGeneration;
    @Nullable private OnListSubmittedListener mPendingListener;
    private long mPendingListenerGeneration;

    /**
     * Creates an asynchronous diffing list adapter.
     *
     * @param worker background executor running list comparisons and payload creation
     */
    protected AsyncListAdapter(final Executor worker) {
        mWorker = worker;
    }

    /**
     * The ID must be unique within a snapshot and remain stable for the item's lifetime.
     *
     * @param item list item
     * @return stable unique ID for {@code item}
     */
    protected abstract long getStableId(T item);

    /**
     * Returns whether two versions of the same stable item have identical bound content.
     *
     * @param previous previously published item
     * @param next newly submitted item
     * @return {@code true} if no rebind is required
     */
    protected abstract boolean areContentsTheSame(T previous, T next);

    /**
     * Returns a partial-bind payload for two versions of the same stable item. The default requests
     * a full bind. Overrides can compare the previously published item with the submitted item on
     * the worker executor.
     *
     * @param previous previously published item
     * @param next newly submitted item
     * @return change payload for partial rebinding, or {@code null} for a full bind
     */
    protected Object getChangePayload(final T previous, final T next) {
        return null;
    }

    /**
     * Takes a shallow snapshot. Item comparisons and payload creation run on the worker executor.
     *
     * @param items ordered list of items to diff and publish, or {@code null} for an empty list
     */
    @MainThread
    public final void submitList(@Nullable final List<? extends T> items) {
        submitList(items, null);
    }

    /**
     * Takes a shallow snapshot, compares it on the worker executor, publishes it on the main
     * looper, and invokes {@code listener} once on the main looper with the terminal {@link
     * SubmitOutcome}.
     *
     * <p>{@code listener} receives {@link SubmitOutcome#COMMITTED} even when the submitted snapshot
     * has identical contents or is an immediate empty-to-empty no-op, {@link
     * SubmitOutcome#SUPERSEDED} if a newer {@code submitList} call replaces this submission before
     * publication, and {@link SubmitOutcome#REJECTED} if the worker rejects execution or the
     * snapshot contains duplicate stable IDs.
     *
     * @param items ordered list of items to diff and publish, or {@code null} for an empty list
     * @param listener optional main-thread callback receiving the terminal submission outcome
     */
    @MainThread
    public final void submitList(
            @Nullable final List<? extends T> items,
            @Nullable final OnListSubmittedListener listener) {
        final List<T> snapshot =
                items == null || items.isEmpty() ? Collections.emptyList() : new ArrayList<>(items);
        final long previousGeneration = mGeneration;
        final long generation = previousGeneration + 1L;
        final OnListSubmittedListener superseded = mPendingListener;
        final long previousListenerGeneration = mPendingListenerGeneration;
        mGeneration = generation;

        if (mItems.isEmpty() && snapshot.isEmpty()) {
            mPending.mLatest.set(null);
            mPendingListener = null;
            mPendingListenerGeneration = 0L;
            if (superseded != null) {
                superseded.onListSubmitted(SubmitOutcome.SUPERSEDED);
            }
            if (listener != null) {
                listener.onListSubmitted(SubmitOutcome.COMMITTED);
            }
            return;
        }

        mPendingListener = listener;
        mPendingListenerGeneration = listener == null ? 0L : generation;
        final Compare<T> comparison = new Compare<>(this, mItems, snapshot, generation);
        try {
            mPending.submit(mWorker, comparison);
        } catch (final RuntimeException | Error failure) {
            if (mPending.rollback(comparison)) {
                mGeneration = previousGeneration;
                mPendingListener = superseded;
                mPendingListenerGeneration = previousListenerGeneration;
                if (listener != null) {
                    listener.onListSubmitted(SubmitOutcome.REJECTED);
                }
            }
            throw failure;
        }
        if (superseded != null) {
            superseded.onListSubmitted(SubmitOutcome.SUPERSEDED);
        }
    }

    @Nullable
    OnListSubmittedListener takePendingListener(final long generation) {
        if (mPendingListener == null || mPendingListenerGeneration != generation) {
            return null;
        }
        final OnListSubmittedListener listener = mPendingListener;
        mPendingListener = null;
        mPendingListenerGeneration = 0L;
        return listener;
    }

    @Override
    public final boolean hasStableIds() {
        return true;
    }

    @Override
    public final int getCount() {
        return mItems.size();
    }

    @Override
    public final T getItem(final int position) {
        return mItems.get(position);
    }

    @Override
    public final long getItemId(final int position) {
        return getStableId(getItem(position));
    }

    @Override
    public final int positionForStableId(final long id) {
        final Integer position = mPositions.get(id);
        return position == null ? LayoutManager.INVALID_POSITION : position;
    }

    private static final class PendingComparison<T> implements Runnable {
        final AtomicReference<Compare<T>> mLatest = new AtomicReference<>();

        PendingComparison() {}

        void submit(final Executor worker, final Compare<T> comparison) {
            final Compare<T> replaced = mLatest.getAndSet(comparison);
            if (replaced != null) return;
            worker.execute(this);
        }

        boolean rollback(final Compare<T> comparison) {
            return mLatest.compareAndSet(comparison, null);
        }

        @Override
        public void run() {
            final Compare<T> latest = mLatest.getAndSet(null);
            if (latest != null) latest.run();
        }
    }

    private static final class Compare<T> implements Runnable {
        private final AsyncListAdapter<T> mAdapter;
        private final Map<Long, Integer> mPreviousPositions;
        private final List<T> mPrevious;
        private final List<T> mNext;
        private final long mGeneration;

        Compare(
                final AsyncListAdapter<T> adapter,
                final List<T> previous,
                final List<T> next,
                final long generation) {
            mAdapter = adapter;
            mPrevious = previous;
            mPreviousPositions = adapter.mPositions;
            mNext = next;
            mGeneration = generation;
        }

        @Override
        public void run() {
            if (isSuperseded()) return;
            final int oldSize = mPrevious.size();
            final int nextSize = mNext.size();
            final Map<Long, Integer> nextPositions = new HashMap<>();
            final Difference difference = new Difference(oldSize, nextSize);
            int changedStart = Integer.MAX_VALUE;
            int changedEnd = 0;
            for (int index = 0; index < nextSize; index++) {
                if (isSuperseded()) return;
                final T next = mNext.get(index);
                final long id = mAdapter.getStableId(next);
                final Integer existing = nextPositions.put(id, index);
                if (existing != null) {
                    if (!isSuperseded()) {
                        final RejectDuplicateId<T> rejection =
                                new RejectDuplicateId<>(mAdapter, mGeneration, id);
                        mAdapter.mMain.post(rejection);
                    }
                    return;
                }
                final Integer previous = mPreviousPositions.get(id);
                if (previous == null) {
                    difference.mStructureChanged = true;
                    if (index < changedStart) changedStart = index;
                    if (index + 1 > changedEnd) changedEnd = index + 1;
                    continue;
                }
                final int previousIndex = previous;
                difference.mPositions[previousIndex] = index;
                if (previousIndex != index) {
                    difference.mStructureChanged = true;
                    final int low = Math.min(previousIndex, index);
                    final int high = Math.max(previousIndex, index) + 1;
                    if (low < changedStart) changedStart = low;
                    if (high > changedEnd) changedEnd = high;
                }
                final T old = mPrevious.get(previousIndex);
                if (mAdapter.areContentsTheSame(old, next)) continue;
                if (isSuperseded()) return;
                difference.mPayloads[index] = mAdapter.getChangePayload(old, next);
                difference.mContentChanged = true;
                if (index < changedStart) changedStart = index;
                if (index + 1 > changedEnd) changedEnd = index + 1;
            }

            if (isSuperseded()) return;
            if (difference.mStructureChanged) {
                for (int oldIndex = 0; oldIndex < oldSize; oldIndex++) {
                    if (difference.mPositions[oldIndex] == LayoutManager.INVALID_POSITION) {
                        if (oldIndex < changedStart) changedStart = oldIndex;
                        if (oldIndex + 1 > changedEnd) changedEnd = oldIndex + 1;
                    }
                }
            }
            int prependedCount = 0;
            if (!difference.mContentChanged && nextSize > oldSize) {
                final int delta = nextSize - oldSize;
                boolean purePrepend = true;
                for (int oldIndex = 0; oldIndex < oldSize; oldIndex++) {
                    if (difference.mPositions[oldIndex] != oldIndex + delta) {
                        purePrepend = false;
                        break;
                    }
                }
                if (purePrepend) {
                    prependedCount = delta;
                }
            }
            difference.mChangedStart = changedStart == Integer.MAX_VALUE ? 0 : changedStart;
            difference.mChangedEnd = changedEnd;
            difference.mPrependedCount = prependedCount;

            if (isSuperseded()) return;
            final Publish<T> publish =
                    new Publish<>(mAdapter, mNext, nextPositions, difference, mGeneration);
            mAdapter.mMain.post(publish);
        }

        private boolean isSuperseded() {
            return mAdapter.mGeneration != mGeneration;
        }
    }

    private static final class Difference implements AdapterUpdate {
        final int[] mPositions;
        final Object[] mPayloads;
        boolean mStructureChanged;
        boolean mContentChanged;
        int mChangedStart;
        int mChangedEnd;
        int mPrependedCount;

        Difference(final int oldSize, final int newSize) {
            mPositions = new int[oldSize];
            Arrays.fill(mPositions, LayoutManager.INVALID_POSITION);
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
            return mPositions[previous];
        }

        @Override
        public Object payloadAt(final int position) {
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

    private static final class Publish<T> implements Runnable {
        private final AsyncListAdapter<T> mAdapter;
        private final List<T> mNext;
        private final Map<Long, Integer> mPositions;
        private final Difference mDifference;
        private final long mGeneration;

        Publish(
                final AsyncListAdapter<T> adapter,
                final List<T> next,
                final Map<Long, Integer> positions,
                final Difference difference,
                final long generation) {
            mAdapter = adapter;
            mNext = next;
            mDifference = difference;
            mPositions = positions;
            mGeneration = generation;
        }

        @Override
        public void run() {
            if (mGeneration != mAdapter.mGeneration) return;
            final OnListSubmittedListener listener = mAdapter.takePendingListener(mGeneration);
            mAdapter.mItems = mNext;
            mAdapter.mPositions = mPositions;
            if (mDifference.mStructureChanged || mDifference.mContentChanged) {
                mAdapter.dispatchUpdate(mDifference);
            }
            if (listener != null) {
                listener.onListSubmitted(SubmitOutcome.COMMITTED);
            }
        }
    }

    private static final class RejectDuplicateId<T> implements Runnable {
        private final AsyncListAdapter<T> mAdapter;
        private final long mGeneration;
        private final long mDuplicateId;

        RejectDuplicateId(
                final AsyncListAdapter<T> adapter, final long generation, final long duplicateId) {
            mAdapter = adapter;
            mGeneration = generation;
            mDuplicateId = duplicateId;
        }

        @Override
        public void run() {
            if (mGeneration != mAdapter.mGeneration) return;
            final OnListSubmittedListener listener = mAdapter.takePendingListener(mGeneration);
            if (listener != null) {
                listener.onListSubmitted(SubmitOutcome.REJECTED);
            }
            throw new IllegalArgumentException(DUPLICATE_ID_ERROR + mDuplicateId);
        }
    }
}
