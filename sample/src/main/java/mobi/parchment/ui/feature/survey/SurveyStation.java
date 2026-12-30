// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.survey;

import android.content.res.Resources;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckedTextView;
import java.util.BitSet;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.IncrementalAdapter;
import mobi.parchment.widget.adapterview.StableIdLookup;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;

public final class SurveyStation extends IncrementalAdapter
        implements FixedItemExtentProvider, StableIdLookup {
    public static final int STATION_SIZE = 50_000;
    private static final int[] TIDE_CM = {
        132, 142, 163, 193, 222, 245, 257, 250, 221, 192, 168, 140
    };
    private static final int ROW_HEIGHT_IN_EMS = 5;
    private final Resources mResources;
    private final int mKey;
    private final String mName;
    private final int mRowHeight;
    private final BitSet mMarks;

    public SurveyStation(final Resources resources, final int key, final Bundle state) {
        mResources = resources;
        mKey = key;
        mName = resources.getStringArray(R.array.atlas_places)[key];
        mRowHeight = ROW_HEIGHT_IN_EMS * resources.getDimensionPixelSize(R.dimen.survey_type_size);
        mMarks =
                state == null
                        ? new BitSet()
                        : BitSet.valueOf(state.getLongArray(Integer.toString(key)));
    }

    public int key() {
        return mKey;
    }

    public void save(final Bundle state) {
        state.putLongArray(Integer.toString(mKey), mMarks.toLongArray());
    }

    public void toggle(final int position) {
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
