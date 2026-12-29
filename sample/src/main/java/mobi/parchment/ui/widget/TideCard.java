// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.RowLifecycle;

public final class TideCard extends LinearLayout implements RowLifecycle {
    public interface Counters {
        void unbound();

        void released();
    }

    private ImageView mChart;
    private TextView mTitle;
    private TextView mLabel;
    private int mNumber;
    private boolean mBoundOnce;
    private Counters mTotals;

    public TideCard(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public void register(final Counters totals, final int number) {
        mTotals = totals;
        mNumber = number;
    }

    public boolean markBound() {
        final boolean reused = mBoundOnce;
        mBoundOnce = true;
        return reused;
    }

    public void show(final int day, final Bitmap chart, final int bind) {
        if (mTitle == null) {
            mChart = findViewById(R.id.recycling_chart);
            mTitle = findViewById(R.id.recycling_day);
            mLabel = findViewById(R.id.recycling_label);
        }
        mTitle.setText(getResources().getString(R.string.recycling_day, day));
        mLabel.setText(getResources().getString(R.string.recycling_card, mNumber, bind));
        mChart.setImageBitmap(chart);
    }

    @Override
    public void onRowUnbound() {
        TvFocusHelper.resetForRecycle(this);
        mChart.setImageDrawable(null);
        mTotals.unbound();
    }

    @Override
    public void onRowReleased() {
        mTotals.released();
        mTotals = null;
    }
}
