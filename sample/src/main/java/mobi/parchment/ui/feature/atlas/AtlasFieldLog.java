// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.atlas;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.RecyclerParallaxView;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class AtlasFieldLog extends RecyclerView.Adapter<AtlasFieldLog.Entry> {
    private final String[] mPlaces;

    private AtlasFieldLog(final String[] places) {
        mPlaces = places;
        setHasStableIds(true);
    }

    public static void install(final RecyclerParallaxView pair) {
        final AtlasWalk walk = AtlasWalk.FIELD_LOG;
        final ListView<AtlasAdapter> background = pair.findViewById(R.id.atlas_background);
        background.setAdapter(new AtlasAdapter(pair.getContext(), walk, walk.mBackground));
        final RecyclerView notes = pair.findViewById(R.id.atlas_foreground);
        final GridPatternGroupDefinition page =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        notes.setLayoutManager(
                new PatternLayoutManager(
                        RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(page)));
        notes.setAdapter(
                new AtlasFieldLog(pair.getResources().getStringArray(R.array.atlas_places)));
        pair.setOptions(walk.mOptions);
    }

    @Override
    public int getItemCount() {
        return AtlasWalk.FieldLog.size();
    }

    @Override
    public long getItemId(final int position) {
        return AtlasWalk.Page.FIELD_NOTE.idFor(AtlasWalk.FieldLog.place(position));
    }

    @NonNull
    @Override
    public Entry onCreateViewHolder(@NonNull final ViewGroup parent, final int viewType) {
        return new Entry(
                LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.atlas_log_entry, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull final Entry entry, final int position) {
        final int place = AtlasWalk.FieldLog.place(position);
        entry.bind(place, mPlaces[place]);
    }

    public static final class Entry extends RecyclerView.ViewHolder
            implements View.OnClickListener {
        private final Button mOpen;
        private int mPlace;

        Entry(final View view) {
            super(view);
            mOpen = view.findViewById(R.id.open_field_note);
            mOpen.setOnClickListener(this);
        }

        void bind(final int place, final String name) {
            mPlace = place;
            mOpen.setText(mOpen.getResources().getString(R.string.atlas_read_note, name));
        }

        @Override
        public void onClick(final View view) {
            SampleNavigator.open(view.getContext(), SampleDestination.fieldNote(mPlace));
        }
    }
}
