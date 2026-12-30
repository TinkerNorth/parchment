// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.recycling;

import android.view.View;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.TideCard;

public final class RecyclingCounters implements Runnable, TideCard.Counters {
    private final View mPage;
    private boolean mPending;
    private boolean mDetached;
    private int mCreated;
    private int mReused;
    private int mPrepared;
    private int mUnbound;
    private int mReleased;

    public RecyclingCounters(final View page) {
        mPage = page;
    }

    int created() {
        if (mDetached) {
            return 0;
        }
        mCreated++;
        changed();
        return mCreated;
    }

    void reused() {
        if (mDetached) {
            return;
        }
        mReused++;
        changed();
    }

    int bound() {
        if (mDetached) {
            return 0;
        }
        changed();
        return binds();
    }

    void prepared() {
        if (mDetached) {
            return;
        }
        mPrepared++;
        changed();
    }

    @Override
    public void unbound() {
        if (mDetached) {
            return;
        }
        mUnbound++;
        changed();
    }

    @Override
    public void released() {
        if (mDetached) {
            return;
        }
        mReleased++;
        changed();
    }

    public void detach() {
        mDetached = true;
        mPending = false;
        mPage.removeCallbacks(this);
    }

    private int binds() {
        return mCreated + mReused;
    }

    public void changed() {
        if (mDetached || mPending) {
            return;
        }
        mPending = true;
        mPage.post(this);
    }

    @Override
    public void run() {
        mPending = false;
        if (mDetached) {
            return;
        }
        display(R.id.recycling_created, R.string.recycling_created, mCreated);
        display(R.id.recycling_reused, R.string.recycling_reused, mReused);
        display(R.id.recycling_binds, R.string.recycling_binds, binds());
        display(R.id.recycling_prepared, R.string.recycling_prepared, mPrepared);
        display(R.id.recycling_unbound, R.string.recycling_unbound, mUnbound);
        display(R.id.recycling_released, R.string.recycling_released, mReleased);
    }

    private void display(final int target, final int label, final int count) {
        final TextView text = mPage.findViewById(target);
        text.setText(mPage.getResources().getString(label, count));
    }
}
