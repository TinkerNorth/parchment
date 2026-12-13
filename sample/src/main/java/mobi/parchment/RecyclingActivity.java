// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.TextView;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ItemContentAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class RecyclingActivity extends Activity
        implements CompoundButton.OnCheckedChangeListener, View.OnClickListener {
    private static final int CACHE_SLOTS = 4;
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private ListView<Tides> mCharts;
    private Totals mTotals;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_recycling);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
        mCharts = findViewById(R.id.parchment_view);
        mTotals = new Totals(findViewById(R.id.recycling_page));
        mCharts.setAdapter(new Tides(mWorker, mTotals));
        this.<CheckBox>findViewById(R.id.recycling_cache).setOnCheckedChangeListener(this);
        this.<CheckBox>findViewById(R.id.recycling_prefetch).setOnCheckedChangeListener(this);
        findViewById(R.id.recycling_replace).setOnClickListener(this);
    }

    @Override
    public void onCheckedChanged(final CompoundButton option, final boolean checked) {
        if (option.getId() == R.id.recycling_cache) {
            mCharts.setItemViewCacheSize(checked ? CACHE_SLOTS : 0);
        } else {
            mCharts.setItemPrefetchEnabled(checked);
        }
    }

    @Override
    public void onClick(final View control) {
        mCharts.setAdapter(new Tides(mWorker, mTotals));
    }

    @Override
    protected void onDestroy() {
        try {
            if (mCharts != null) {
                mCharts.setAdapter(null);
            }
            if (mTotals != null) {
                mTotals.cancel();
            }
        } finally {
            mWorker.shutdownNow();
            super.onDestroy();
        }
    }

    boolean isWorkerShutdown() {
        return mWorker.isShutdown();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    static final class Tides extends BaseAdapter implements ItemContentAdapter<Integer, Bitmap> {
        private static final int DAYS = 90;
        private static final int WIDTH = 320;
        private static final int HEIGHT = 128;
        private static final int CREST = 0xff88c0d0;
        private static final int SEA = 0xff537285;
        private final Executor mWorker;
        private final Totals mTotals;

        Tides(final Executor worker, final Totals totals) {
            mWorker = worker;
            mTotals = totals;
        }

        @Override
        public int getCount() {
            return DAYS;
        }

        @Override
        public Integer getItem(final int position) {
            return position + 1;
        }

        @Override
        public long getItemId(final int position) {
            return getItem(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public Executor getItemPreparationExecutor() {
            return mWorker;
        }

        @Override
        public Integer getItemPreparationKey(
                final int position, final int width, final int height) {
            return getItem(position);
        }

        @Override
        public Bitmap prepareItemContent(final Integer day, final CancellationSignal stop) {
            return chart(day, stop);
        }

        @Override
        public View bindPreparedItem(
                final int position,
                final View recycled,
                final ViewGroup parent,
                final Bitmap chart) {
            mTotals.mPrepared++;
            return bind(getItem(position), recycled, parent, chart);
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final int day = getItem(position);
            return bind(day, recycled, parent, chart(day, null));
        }

        private static Bitmap chart(final int day, final CancellationSignal stop) {
            final int[] pixels = new int[WIDTH * HEIGHT];
            for (int x = 0; x < WIDTH; x++) {
                if (stop != null && stop.isCanceled()) return null;
                final double time = day + (double) x / WIDTH;
                final double phase = 2 * Math.PI * time;
                final double primary = 0.31 * Math.sin(1.93 * phase);
                final double secondary = 0.16 * Math.sin(phase);
                final double level = 0.5 + primary + secondary;
                final int surface = (int) (level * HEIGHT);
                for (int y = surface; y < HEIGHT; y++) {
                    pixels[y * WIDTH + x] = y < surface + 4 ? CREST : SEA;
                }
            }
            return Bitmap.createBitmap(pixels, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        }

        private TideCard bind(
                final int day, final View recycled, final ViewGroup parent, final Bitmap chart) {
            final TideCard card;
            if (recycled == null) {
                final LayoutInflater inflater = LayoutInflater.from(parent.getContext());
                card = (TideCard) inflater.inflate(R.layout.recycling_card, parent, false);
                mTotals.mCreated++;
                card.register(mTotals, mTotals.mCreated);
            } else {
                card = (TideCard) recycled;
                mTotals.mReused++;
            }
            card.show(day, chart, mTotals.binds());
            mTotals.changed();
            return card;
        }
    }

    static final class Totals implements Runnable {
        private final View mPage;
        private boolean mPending;
        private int mCreated;
        private int mReused;
        private int mPrepared;
        private int mUnbound;
        private int mReleased;

        Totals(final View page) {
            mPage = page;
        }

        void unbound() {
            mUnbound++;
            changed();
        }

        void released() {
            mReleased++;
            changed();
        }

        void cancel() {
            mPending = false;
            mPage.removeCallbacks(this);
        }

        private int binds() {
            return mCreated + mReused;
        }

        private void changed() {
            if (mPending) return;
            mPending = true;
            mPage.post(this);
        }

        @Override
        public void run() {
            mPending = false;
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
}
