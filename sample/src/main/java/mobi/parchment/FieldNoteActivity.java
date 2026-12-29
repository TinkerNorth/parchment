// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.TextView;
import mobi.parchment.sample.R;

public final class FieldNoteActivity extends Activity {
    private static final String PLACE = "place";

    static Intent intentFor(final Context context, final int place) {
        return new Intent(context, FieldNoteActivity.class).putExtra(PLACE, place);
    }

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        final int place = getIntent().getIntExtra(PLACE, -1);
        if (place < 0 || place >= AtlasAdapter.PRINTS.length) {
            finish();
            return;
        }
        setContentView(R.layout.activity_field_note);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
        setTitle(getResources().getStringArray(R.array.atlas_places)[place]);
        final CoastImage print = findViewById(R.id.field_note_print);
        print.showCentered(AtlasAdapter.PRINTS[place]);
        final TextView observation = findViewById(R.id.field_note_observation);
        observation.setText(getResources().getStringArray(R.array.atlas_notes)[place]);
        final String[] marks = getResources().getStringArray(R.array.atlas_details);
        final int first = place * AtlasAdapter.DETAILS_PER_SCENE;
        final TextView details = findViewById(R.id.field_note_details);
        details.setText(
                getString(
                        R.string.atlas_field_marks,
                        marks[first],
                        marks[first + 1],
                        marks[first + 2],
                        marks[first + 3]));
        TvMode.applyOverscanToActivityRoot(this);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }
}
