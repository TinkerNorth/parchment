// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.RowLifecycle;

public final class TideCard extends LinearLayout implements RowLifecycle {
    private int mNumber;
    private boolean mBoundOnce;
    private RecyclingActivity.Totals mTotals;

    public TideCard(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    void register(final RecyclingActivity.Totals totals, final int number) {
        mTotals = totals;
        mNumber = number;
    }

    boolean markBound() {
        final boolean reused = mBoundOnce;
        mBoundOnce = true;
        return reused;
    }

    void show(final int day, final Bitmap chart, final int bind) {
        final TextView title = findViewById(R.id.recycling_day);
        title.setText(getResources().getString(R.string.recycling_day, day));
        final TextView label = findViewById(R.id.recycling_label);
        label.setText(getResources().getString(R.string.recycling_card, mNumber, bind));
        this.<ImageView>findViewById(R.id.recycling_chart).setImageBitmap(chart);
    }

    @Override
    public void onRowUnbound() {
        TvFocusHelper.resetForRecycle(this);
        this.<ImageView>findViewById(R.id.recycling_chart).setImageDrawable(null);
        mTotals.unbound();
    }

    @Override
    public void onRowReleased() {
        mTotals.released();
        mTotals = null;
    }
}
