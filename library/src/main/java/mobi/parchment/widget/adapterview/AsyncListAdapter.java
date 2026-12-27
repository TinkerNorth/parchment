// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;
import androidx.annotation.MainThread;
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

    private final Executor mWorker;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private Map<Long, Integer> mPositions = Collections.emptyMap();
    private List<T> mItems = Collections.emptyList();
    private final PendingComparison<T> mPending = new PendingComparison<>();
    private volatile long mGeneration;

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
     * @param items ordered list of items to diff and publish
     */
    @MainThread
    public final void submitList(final List<? extends T> items) {
        final List<T> snapshot = new ArrayList<>(items);
        final long previousGeneration = mGeneration;
        final long generation = previousGeneration + 1L;
        mGeneration = generation;
        final Compare<T> comparison = new Compare<>(this, mItems, snapshot, generation);
        try {
            mPending.submit(mWorker, comparison);
        } catch (final RuntimeException | Error failure) {
            if (mPending.rollback(comparison)) {
                mGeneration = previousGeneration;
            }
            throw failure;
        }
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
        private final AtomicReference<Compare<T>> mLatest = new AtomicReference<>();

        private void submit(final Executor worker, final Compare<T> comparison) {
            final Compare<T> replaced = mLatest.getAndSet(comparison);
            if (replaced != null) return;
            worker.execute(this);
        }

        private boolean rollback(final Compare<T> comparison) {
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

        private Compare(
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
            final Map<Long, Integer> nextPositions = new HashMap<>();
            final Difference difference = new Difference(mPrevious.size(), mNext.size());
            for (int index = 0; index < mNext.size(); index++) {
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
                    continue;
                }
                difference.mPositions[previous] = index;
                if (previous != index) difference.mStructureChanged = true;
                final T old = mPrevious.get(previous);
                if (mAdapter.areContentsTheSame(old, next)) continue;
                if (isSuperseded()) return;
                difference.mPayloads[index] = mAdapter.getChangePayload(old, next);
                difference.mContentChanged = true;
            }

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
        private final int[] mPositions;
        private final Object[] mPayloads;
        private boolean mStructureChanged;
        private boolean mContentChanged;

        private Difference(final int oldSize, final int newSize) {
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
    }

    private static final class Publish<T> implements Runnable {
        private final AsyncListAdapter<T> mAdapter;
        private final List<T> mNext;
        private final Map<Long, Integer> mPositions;
        private final Difference mDifference;
        private final long mGeneration;

        private Publish(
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
            mAdapter.mItems = mNext;
            mAdapter.mPositions = mPositions;
            if (mDifference.mStructureChanged || mDifference.mContentChanged) {
                mAdapter.dispatchUpdate(mDifference);
            }
        }
    }

    private static final class RejectDuplicateId<T> implements Runnable {
        private final AsyncListAdapter<T> mAdapter;
        private final long mGeneration;
        private final long mDuplicateId;

        private RejectDuplicateId(
                final AsyncListAdapter<T> adapter, final long generation, final long duplicateId) {
            mAdapter = adapter;
            mGeneration = generation;
            mDuplicateId = duplicateId;
        }

        @Override
        public void run() {
            if (mGeneration != mAdapter.mGeneration) return;
            throw new IllegalArgumentException(DUPLICATE_ID_ERROR + mDuplicateId);
        }
    }
}
