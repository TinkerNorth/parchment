// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.database.DataSetObservable;
import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.annotation.MainThread;
import java.util.ArrayList;
import java.util.List;

/** A platform adapter that can describe edits to Parchment. Mutate the data before notifying. */
public abstract class IncrementalAdapter extends BaseAdapter {
    private final Updates mUpdates = new Updates();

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
        mUpdates.notifyChanged();
    }

    @Override
    public void notifyDataSetInvalidated() {
        mUpdates.notifyInvalidated();
    }

    /** Binds the changed rows in the range. A null payload requests a full bind. */
    @MainThread
    public final void notifyItemRangeChanged(
            final int start, final int count, final Object payload) {
        checkRange(start, count, countForUpdate());
        if (count == 0) return;
        dispatchUpdate(new RangeUpdate(RangeUpdate.Kind.CHANGE, start, count, 0, payload));
    }

    @MainThread
    public final void notifyItemRangeInserted(final int start, final int count) {
        checkRange(start, count, countForUpdate());
        if (count == 0) return;
        dispatchUpdate(new RangeUpdate(RangeUpdate.Kind.INSERT, start, count, 0, null));
    }

    @MainThread
    public final void notifyItemRangeRemoved(final int start, final int count) {
        final long previousCount = (long) countForUpdate() + count;
        checkRange(start, count, previousCount);
        if (count == 0) return;
        dispatchUpdate(new RangeUpdate(RangeUpdate.Kind.REMOVE, start, count, 0, null));
    }

    /** Moves the contiguous range at from to the final starting index to. */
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

    /** Override to apply a non-null payload to an attached, compatible row. */
    public View getView(
            final int position, final View view, final ViewGroup parent, final Object payload) {
        return getView(position, view, parent);
    }

    final void dispatchUpdate(final AdapterUpdate update) {
        mUpdates.dispatch(update);
    }

    private static final class Updates extends DataSetObservable {
        private void dispatch(final AdapterUpdate update) {
            final List<DataSetObserver> observers = new ArrayList<>(mObservers);
            for (int index = observers.size() - 1; index >= 0; index--) {
                final DataSetObserver observer = observers.get(index);
                if (!mObservers.contains(observer)) continue;
                if (observer instanceof ItemUpdateObserver) {
                    ((ItemUpdateObserver) observer).onItemsUpdated(update);
                } else {
                    observer.onChanged();
                }
            }
        }
    }
}
