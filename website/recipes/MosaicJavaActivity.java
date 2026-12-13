// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import java.util.Arrays;
import java.util.List;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;

public final class MosaicJavaActivity extends Activity {
    private static final String[] PLACES =
            new String[] {
                "Cove",
                "Fog Arch",
                "Haven",
                "Moss Bay",
                "Ledge",
                "Pier",
                "Inlet",
                "Shoal",
                "Estuary",
                "Point",
                "Kelp",
                "Sound"
            };

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.motion_mosaic);
        final GridPatternView<ArrayAdapter<String>> prints = findViewById(R.id.prints);
        final List<GridPatternItemDefinition> heroGroup =
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 2, 2),
                        new GridPatternItemDefinition(0, 2, 1, 1),
                        new GridPatternItemDefinition(1, 2, 1, 1));
        final List<GridPatternItemDefinition> pairGroup =
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1));
        prints.addGridPatternGroupDefinition(heroGroup);
        prints.addGridPatternGroupDefinition(pairGroup);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.motion_card, PLACES);
        prints.setAdapter(adapter);
    }
}
