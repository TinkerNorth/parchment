// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.widget.TextView;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;

public final class FieldNoteActivity extends BaseSampleActivity {
    public static final String PLACE = "place";

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        final int place = getIntent().getIntExtra(PLACE, -1);
        if (place < 0 || place >= CoastalCatalog.SCENE_COUNT) {
            finish();
            return;
        }
        setContentView(R.layout.activity_field_note);
        setTitle(getResources().getStringArray(R.array.atlas_places)[place]);
        final CoastImage print = findViewById(R.id.field_note_print);
        print.showCentered(CoastalCatalog.artwork(place));
        final TextView observation = findViewById(R.id.field_note_observation);
        observation.setText(getResources().getStringArray(R.array.atlas_notes)[place]);
        final String[] marks = getResources().getStringArray(R.array.atlas_details);
        final int first = place * CoastalCatalog.DETAILS_PER_SCENE;
        final TextView details = findViewById(R.id.field_note_details);
        details.setText(
                getString(
                        R.string.atlas_field_marks,
                        marks[first],
                        marks[first + 1],
                        marks[first + 2],
                        marks[first + 3]));
    }
}
