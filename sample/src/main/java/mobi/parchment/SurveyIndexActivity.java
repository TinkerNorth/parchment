// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.content.res.Resources;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.CheckedTextView;
import android.widget.TextView;
import java.util.BitSet;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.StableIdLookup;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class SurveyIndexActivity extends Activity
        implements View.OnClickListener,
                AdapterView.OnItemClickListener,
                OnViewportChangedListener {
    private static final int FOG_ARCH = 1;
    private static final int RED_WHARF = 3;
    private static final int STATION_SIZE = 50_000;
    private static final int DISTANT_POSITION = 90_000;
    private final SectionAdapter mStations =
            new SectionAdapter(
                    1, SectionAdapter.StableIdMode.ISOLATED, SectionAdapter.ViewTypeMode.SHARED);
    private ListView<SectionAdapter> mList;
    private TextView mStatus;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_survey_index);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
        final boolean reversed = state != null && state.getBoolean("reversed");
        final Station arch = new Station(getResources(), FOG_ARCH, state);
        final Station wharf = new Station(getResources(), RED_WHARF, state);
        mStations.insertSection(0, arch, FOG_ARCH);
        mStations.insertSection(reversed ? 0 : 1, wharf, RED_WHARF);
        mStatus = findViewById(R.id.survey_status);
        mList = findViewById(R.id.parchment_view);
        mList.setAdapter(mStations);
        mList.setOnItemClickListener(this);
        mList.addOnViewportChangedListener(this);
        findViewById(R.id.survey_start).setOnClickListener(this);
        findViewById(R.id.survey_jump).setOnClickListener(this);
        findViewById(R.id.survey_swap).setOnClickListener(this);
        TvMode.applyOverscanToActivityRoot(this);
    }

    @Override
    public void onClick(final View control) {
        if (control.getId() == R.id.survey_swap) swapStations();
        else jump(control.getId() == R.id.survey_start ? 0 : DISTANT_POSITION);
    }

    private void jump(final int target) {
        final long current = mList.getScrollOffsetPixels();
        if (current == AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) {
            mList.scrollToPositionWithOffset(target, 0);
            return;
        }
        final long rows = mStations.getItemExtentPrefix(target, mList, true);
        final int gap = getResources().getDimensionPixelSize(R.dimen.suite_space_xs);
        final long destination = rows + (long) gap * target;
        mList.scrollByPixels((int) (destination - current));
    }

    private void swapStations() {
        final int reading = mList.getFirstVisiblePosition() / STATION_SIZE;
        final int other = 1 - reading;
        final Station station = station(other);
        mStations.removeSection(other);
        mStations.insertSection(reading, station, station.mKey);
    }

    private Station station(final int index) {
        return (Station) mStations.getSectionAdapter(index);
    }

    @Override
    public void onItemClick(
            final AdapterView<?> parent, final View row, final int position, final long id) {
        station(position / STATION_SIZE).toggle(position % STATION_SIZE);
    }

    @Override
    public void onViewportChanged(final View host, final ViewportState state) {
        final long pixels = state.getScrollOffsetPixels();
        if (pixels == AbstractAdapterView.UNKNOWN_SCROLL_OFFSET) return;
        mStatus.setText(
                getString(
                        R.string.survey_status,
                        state.getFirstVisiblePosition() + 1,
                        state.getItemCount(),
                        pixels));
    }

    @Override
    protected void onSaveInstanceState(final Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("reversed", station(0).mKey == RED_WHARF);
        for (int index = 0; index < mStations.getSectionCount(); index++) {
            final Station station = station(index);
            state.putLongArray(Integer.toString(station.mKey), station.mMarks.toLongArray());
        }
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    private static final class Station extends IncrementalAdapter
            implements FixedItemExtentProvider, StableIdLookup {
        private static final int[] TIDE_CM = {
            132, 142, 163, 193, 222, 245, 257, 250, 221, 192, 168, 140
        };
        private static final int ROW_HEIGHT_IN_EMS = 5;
        private final Resources mResources;
        private final int mKey;
        private final String mName;
        private final int mRowHeight;
        private final BitSet mMarks;

        private Station(final Resources resources, final int key, final Bundle state) {
            mResources = resources;
            mKey = key;
            mName = resources.getStringArray(R.array.atlas_places)[key];
            mRowHeight =
                    ROW_HEIGHT_IN_EMS * resources.getDimensionPixelSize(R.dimen.survey_type_size);
            mMarks =
                    state == null
                            ? new BitSet()
                            : BitSet.valueOf(state.getLongArray(Integer.toString(key)));
        }

        private void toggle(final int position) {
            mMarks.flip(position);
            notifyItemRangeChanged(position, 1, mMarks.get(position));
        }

        @Override
        public int getCount() {
            return STATION_SIZE;
        }

        @Override
        public String getItem(final int position) {
            final int centimetres = TIDE_CM[(position + mKey) % TIDE_CM.length];
            return mResources.getString(R.string.survey_reading, mName, position + 1, centimetres);
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int positionForStableId(final long id) {
            return id >= 0 && id < STATION_SIZE ? (int) id : -1;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return vertical ? mRowHeight : 0;
        }

        @Override
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final CheckedTextView row =
                    recycled == null
                            ? (CheckedTextView)
                                    LayoutInflater.from(parent.getContext())
                                            .inflate(R.layout.survey_reading, parent, false)
                            : (CheckedTextView) recycled;
            row.getLayoutParams().height = mRowHeight;
            row.setText(getItem(position));
            row.setChecked(mMarks.get(position));
            return row;
        }

        @Override
        public View getView(
                final int position, final View row, final ViewGroup parent, final Object payload) {
            ((CheckedTextView) row).setChecked((Boolean) payload);
            return row;
        }
    }
}
