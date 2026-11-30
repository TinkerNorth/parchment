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

/**
 * Compares immutable items on the supplied worker executor and publishes the newest list on main.
 */
public abstract class AsyncListAdapter<T> extends IncrementalAdapter {
    private final Executor mWorker;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private List<T> mItems = Collections.emptyList();
    private long mGeneration;

    protected AsyncListAdapter(final Executor worker) {
        mWorker = worker;
    }

    /** The ID must be unique within a snapshot and remain stable for the item's lifetime. */
    protected abstract long getStableId(T item);

    protected abstract boolean areContentsTheSame(T previous, T next);

    protected Object getChangePayload(final T previous, final T next) {
        return null;
    }

    /**
     * Takes a shallow snapshot. Item comparisons and payload creation run on the worker executor.
     */
    @MainThread
    public final void submitList(final List<? extends T> items) {
        final List<T> snapshot = new ArrayList<>(items);
        final long generation = ++mGeneration;
        mWorker.execute(new Compare<>(this, mItems, snapshot, generation));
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

    private static final class Compare<T> implements Runnable {
        private final AsyncListAdapter<T> mAdapter;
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
            mNext = next;
            mGeneration = generation;
        }

        @Override
        public void run() {
            final Map<Long, Integer> oldPositions = new HashMap<>();
            for (int index = 0; index < mPrevious.size(); index++) {
                final long id = mAdapter.getStableId(mPrevious.get(index));
                oldPositions.put(id, index);
            }

            final Difference difference = new Difference(mPrevious.size(), mNext.size());
            for (int index = 0; index < mNext.size(); index++) {
                final T next = mNext.get(index);
                final long id = mAdapter.getStableId(next);
                final Integer previous = oldPositions.get(id);
                if (previous == null) {
                    difference.mStructureChanged = true;
                    continue;
                }
                difference.mPositions[previous] = index;
                if (previous != index) difference.mStructureChanged = true;
                final T old = mPrevious.get(previous);
                if (mAdapter.areContentsTheSame(old, next)) continue;
                difference.mPayloads[index] = mAdapter.getChangePayload(old, next);
                difference.mContentChanged = true;
            }

            mAdapter.mMain.post(new Publish<>(mAdapter, mNext, difference, mGeneration));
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
        private final Difference mDifference;
        private final long mGeneration;

        private Publish(
                final AsyncListAdapter<T> adapter,
                final List<T> next,
                final Difference difference,
                final long generation) {
            mAdapter = adapter;
            mNext = next;
            mDifference = difference;
            mGeneration = generation;
        }

        @Override
        public void run() {
            if (mGeneration != mAdapter.mGeneration) return;
            mAdapter.mItems = mNext;
            if (mDifference.mStructureChanged || mDifference.mContentChanged) {
                mAdapter.dispatchUpdate(mDifference);
            }
        }
    }
}
