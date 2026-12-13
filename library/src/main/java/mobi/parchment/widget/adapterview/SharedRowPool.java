// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.view.View;
import androidx.annotation.MainThread;
import java.util.ArrayList;
import java.util.List;

/** A screen-owned pool of detached, unbound rows of one interchangeable layout type. */
@MainThread
public final class SharedRowPool implements AutoCloseable {
    private final int mCapacity;
    private final List<Donor> mRows = new ArrayList<>();
    private boolean mClosed;

    /**
     * Bounds the total number of retained rows across all participating hosts.
     *
     * @param capacity maximum number of detached rows kept in the pool
     */
    public SharedRowPool(final int capacity) {
        if (capacity < 0) throw new IllegalArgumentException("Negative pool capacity");
        mCapacity = capacity;
    }

    void offer(final Context context, final View row) {
        if (mClosed || mRows.size() >= mCapacity || row.hasTransientState()) {
            release(row);
            return;
        }
        mRows.add(new Donor(context, row));
    }

    View take(final Context context) {
        View row = remove(context);
        while (row != null && row.hasTransientState()) {
            release(row);
            row = remove(context);
        }
        return row;
    }

    private View remove(final Context context) {
        for (int index = mRows.size() - 1; index >= 0; index--) {
            if (mRows.get(index).mContext == context) return mRows.remove(index).mView;
        }
        return null;
    }

    /** Releases the pool's current rows. Future offers can refill it. */
    public void clear() {
        if (mRows.isEmpty()) return;
        final List<Donor> retired = new ArrayList<>(mRows);
        mRows.clear();
        for (final Donor donor : retired) release(donor.mView);
    }

    /** Releases retained rows and any future offers when the owning screen is destroyed. */
    @Override
    public void close() {
        mClosed = true;
        clear();
    }

    static void release(final View row) {
        if (row instanceof RowLifecycle) ((RowLifecycle) row).onRowReleased();
    }

    private static final class Donor {
        private final Context mContext;
        private final View mView;

        Donor(final Context context, final View view) {
            mContext = context;
            mView = view;
        }
    }
}
