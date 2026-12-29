// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.recycling;

import android.util.SparseIntArray;
import android.view.View;
import androidx.annotation.NonNull;
import mobi.parchment.widget.adapterview.OnWorkingRangeListener;
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot;
import mobi.parchment.widget.adapterview.WorkingRangeTier;

public final class WorkingRangeObserver implements OnWorkingRangeListener {
    private final View mHost;
    private final SparseIntArray mActiveTiers = new SparseIntArray();
    private WorkingRangeSnapshot mSnapshot = WorkingRangeSnapshot.EMPTY;

    public WorkingRangeObserver(final View host) {
        mHost = host;
    }

    @Override
    public void onWorkingRangeChanged(
            @NonNull final View view, @NonNull final WorkingRangeSnapshot snapshot) {
        if (view == mHost) {
            mSnapshot = snapshot;
        }
    }

    @Override
    public void onItemEnteredRange(final int position, @NonNull final WorkingRangeTier tier) {
        final int mask = mActiveTiers.get(position, 0) | (1 << tier.ordinal());
        mActiveTiers.put(position, mask);
    }

    @Override
    public void onItemExitedRange(final int position, @NonNull final WorkingRangeTier tier) {
        final int mask = mActiveTiers.get(position, 0) & ~(1 << tier.ordinal());
        if (mask == 0) {
            mActiveTiers.delete(position);
        } else {
            mActiveTiers.put(position, mask);
        }
    }

    public WorkingRangeSnapshot snapshot() {
        return mSnapshot;
    }

    public boolean isInTier(final int position, final WorkingRangeTier tier) {
        return (mActiveTiers.get(position, 0) & (1 << tier.ordinal())) != 0;
    }
}
