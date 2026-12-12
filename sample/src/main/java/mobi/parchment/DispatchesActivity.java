// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.Activity;
import android.content.res.Resources;
import android.database.DataSetObserver;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AsyncListAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class DispatchesActivity extends Activity implements View.OnClickListener {
    private static final int PAGE_SIZE = 10;
    private static final int FIRST_REPORT = 21;
    private static final int LAST_REPORT = 40;
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private final Publication mPublication = new Publication();
    private ListView<Reports> mFeed;
    private View mLatest;
    private int mFirst;
    private int mLast;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_dispatches);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        mFirst = state == null ? FIRST_REPORT : state.getInt("first");
        mLast = state == null ? LAST_REPORT : state.getInt("last");
        mFeed = findViewById(R.id.parchment_view);
        mLatest = findViewById(R.id.dispatches_latest);
        mLatest.setOnClickListener(this);
        findViewById(R.id.dispatches_older).setOnClickListener(this);
        findViewById(R.id.dispatches_receive).setOnClickListener(this);
        mFeed.setAdapter(new Reports(mWorker, getResources()));
        mFeed.setFollowTailThreshold(
                getResources().getDimensionPixelSize(R.dimen.dispatches_follow_distance));
        mFeed.getAdapter().registerDataSetObserver(mPublication);
        publish();
    }

    @Override
    public void onClick(final View button) {
        if (!button.isEnabled()) return;
        if (button == mLatest) {
            mFeed.scrollToPosition(mFeed.getCount() - 1);
            return;
        }
        if (button.getId() == R.id.dispatches_older) mFirst = Math.max(1, mFirst - PAGE_SIZE);
        else mLast++;
        publish();
    }

    private void publish() {
        final View older = findViewById(R.id.dispatches_older);
        older.setEnabled(mFirst > 1);
        older.setAlpha(older.isEnabled() ? 1f : 0.5f);
        mLatest.setEnabled(false);
        final ArrayList<Integer> ids = new ArrayList<>();
        for (int id = mFirst; id <= mLast; id++) ids.add(id);
        mFeed.getAdapter().submitList(ids);
    }

    @Override
    protected void onSaveInstanceState(final Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("first", mFirst);
        state.putInt("last", mLast);
    }

    @Override
    protected void onDestroy() {
        mFeed.getAdapter().unregisterDataSetObserver(mPublication);
        mFeed.setAdapter(null);
        mWorker.shutdown();
        super.onDestroy();
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    private final class Publication extends DataSetObserver {
        @Override
        public void onChanged() {
            mLatest.setEnabled(true);
            final TextView status = findViewById(R.id.dispatches_status);
            status.setText(getString(R.string.dispatches_range, mFirst, mLast));
        }
    }

    private static final class Reports extends AsyncListAdapter<Integer> {
        private final String[] mPlaces;
        private final String[] mReports;

        private Reports(final Executor worker, final Resources resources) {
            super(worker);
            mPlaces = resources.getStringArray(R.array.atlas_places);
            mReports = resources.getStringArray(R.array.dispatches_reports);
        }

        @Override
        protected long getStableId(final Integer id) {
            return id;
        }

        @Override
        protected boolean areContentsTheSame(final Integer previous, final Integer next) {
            return previous.equals(next);
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View row =
                    convert == null
                            ? LayoutInflater.from(parent.getContext())
                                    .inflate(R.layout.dispatch_report, parent, false)
                            : convert;
            final int id = getItem(position);
            final int scene = (id - 1) % mPlaces.length;
            final String station =
                    parent.getResources()
                            .getString(R.string.dispatches_station, id, mPlaces[scene]);
            row.<CoastImage>findViewById(R.id.dispatches_photo).showScene(scene, 0);
            row.<TextView>findViewById(R.id.dispatches_station).setText(station);
            row.<TextView>findViewById(R.id.dispatches_report)
                    .setText(mReports[(id - 1) % mReports.length]);
            return row;
        }
    }
}
