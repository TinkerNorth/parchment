// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.database.DataSetObservable;
import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.annotation.MainThread;

/** A platform adapter that can describe edits to Parchment. Mutate the data before notifying. */
public abstract class IncrementalAdapter extends BaseAdapter {
    private final Updates mUpdates = new Updates();

    /** Creates an incremental adapter with granular range notification support. */
    public IncrementalAdapter() {}

    @Override
    public void registerDataSetObserver(final DataSetObserver observer) {
        mUpdates.registerObserver(observer);
    }

    @Override
    public void unregisterDataSetObserver(final DataSetObserver observer) {
        mUpdates.unregisterObserver(observer);
    }

    @Override
    public void notifyDataSetChanged() {
        mUpdates.dispatchFull(false);
    }

    @Override
    public void notifyDataSetInvalidated() {
        mUpdates.dispatchFull(true);
    }

    /**
     * Binds the changed rows in the range. A null payload requests a full bind.
     *
     * @param start starting adapter index of the changed range
     * @param count number of contiguous changed items
     * @param payload optional change payload for partial rebinding, or {@code null} for a full bind
     */
    @MainThread
    public final void notifyItemRangeChanged(
            final int start, final int count, final Object payload) {
        checkRange(start, count, countForUpdate());
        if (count == 0) return;
        dispatchUpdate(new RangeUpdate(RangeUpdate.Kind.CHANGE, start, count, 0, payload));
    }

    /**
     * Notifies observers that {@code count} items were inserted starting at {@code start}.
     *
     * @param start insertion starting adapter index
     * @param count number of inserted items
     */
    @MainThread
    public final void notifyItemRangeInserted(final int start, final int count) {
        checkRange(start, count, countForUpdate());
        if (count == 0) return;
        dispatchUpdate(new RangeUpdate(RangeUpdate.Kind.INSERT, start, count, 0, null));
    }

    /**
     * Notifies observers that {@code count} items were removed starting at {@code start}.
     *
     * @param start removal starting adapter index
     * @param count number of removed items
     */
    @MainThread
    public final void notifyItemRangeRemoved(final int start, final int count) {
        final long previousCount = (long) countForUpdate() + count;
        checkRange(start, count, previousCount);
        if (count == 0) return;
        dispatchUpdate(new RangeUpdate(RangeUpdate.Kind.REMOVE, start, count, 0, null));
    }

    /**
     * Moves the contiguous range at from to the final starting index to.
     *
     * @param from previous starting adapter index
     * @param to final starting adapter index after the move
     * @param count number of moved items
     */
    @MainThread
    public final void notifyItemRangeMoved(final int from, final int to, final int count) {
        final int size = countForUpdate();
        checkRange(from, count, size);
        checkRange(to, count, size);
        if (from == to || count == 0) return;
        dispatchUpdate(new RangeUpdate(RangeUpdate.Kind.MOVE, from, count, to, null));
    }

    int countForUpdate() {
        return getCount();
    }

    private static void checkRange(final int start, final int count, final long limit) {
        final long end = (long) start + count;
        if (start < 0 || count < 0 || end > limit || limit > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Update range outside the adapter");
        }
    }

    /**
     * Override to apply a non-null payload to an attached, compatible row.
     *
     * @param position adapter item position
     * @param view attached compatible child view to update
     * @param parent collection parent view
     * @param payload non-null partial-bind payload supplied to {@link #notifyItemRangeChanged}
     * @return updated child view
     */
    public View getView(
            final int position, final View view, final ViewGroup parent, final Object payload) {
        return getView(position, view, parent);
    }

    final void dispatchUpdate(final AdapterUpdate update) {
        mUpdates.dispatch(update, false);
    }

    // An unobserved section can still receive a synchronous edit inside a child ID lookup.
    final int updateRevision() {
        return mUpdates.mRevision;
    }

    private static final class Updates extends DataSetObservable {
        private int mRevision;

        private void dispatchFull(final boolean invalidated) {
            dispatch(null, invalidated);
        }

        private boolean isRegistered(final DataSetObserver observer, final int position) {
            synchronized (mObservers) {
                if (position < mObservers.size() && mObservers.get(position) == observer) {
                    return true;
                }
                for (int index = 0; index < mObservers.size(); index++) {
                    if (mObservers.get(index) == observer) return true;
                }
                return false;
            }
        }

        private void dispatch(final AdapterUpdate update, final boolean invalidated) {
            final DataSetObserver[] snapshot;
            synchronized (mObservers) {
                mRevision++;
                if (mObservers.isEmpty()) return;
                snapshot = mObservers.toArray(new DataSetObserver[mObservers.size()]);
            }
            for (int index = snapshot.length - 1; index >= 0; index--) {
                final DataSetObserver observer = snapshot[index];
                if (!isRegistered(observer, index)) continue;
                if (invalidated) {
                    observer.onInvalidated();
                } else if (update != null && observer instanceof ItemUpdateObserver) {
                    ((ItemUpdateObserver) observer).onItemsUpdated(update);
                } else {
                    observer.onChanged();
                }
            }
        }
    }
}
