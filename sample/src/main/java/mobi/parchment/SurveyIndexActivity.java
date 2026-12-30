// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.TextView;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.survey.SurveyStation;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class SurveyIndexActivity extends BaseSampleActivity
        implements View.OnClickListener,
                AdapterView.OnItemClickListener,
                OnViewportChangedListener {
    private static final int FOG_ARCH = 1;
    private static final int RED_WHARF = 3;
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
        final boolean reversed = state != null && state.getBoolean("reversed");
        final SurveyStation arch = new SurveyStation(getResources(), FOG_ARCH, state);
        final SurveyStation wharf = new SurveyStation(getResources(), RED_WHARF, state);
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
        final int reading = mList.getFirstVisiblePosition() / SurveyStation.STATION_SIZE;
        final int other = 1 - reading;
        final SurveyStation station = station(other);
        mStations.removeSection(other);
        mStations.insertSection(reading, station, station.key());
    }

    private SurveyStation station(final int index) {
        return (SurveyStation) mStations.getSectionAdapter(index);
    }

    @Override
    public void onItemClick(
            final AdapterView<?> parent, final View row, final int position, final long id) {
        station(position / SurveyStation.STATION_SIZE)
                .toggle(position % SurveyStation.STATION_SIZE);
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
        state.putBoolean("reversed", station(0).key() == RED_WHARF);
        for (int index = 0; index < mStations.getSectionCount(); index++) {
            final SurveyStation station = station(index);
            station.save(state);
        }
    }
}
