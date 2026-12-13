// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxSceneMap;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class DepthJavaActivity extends Activity {
    private static final String[] SHEETS = new String[] {"Tide pool"};
    private static final String[] NOTES =
            new String[] {"01   Surface light", "02   Kelp forest", "03   Rock shelf"};
    private static final int[] SCENE_INDICES = new int[] {0, 0, 0};

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.motion_depth);
        final ParallaxView gallery = findViewById(R.id.gallery);
        final ListView<ArrayAdapter<String>> prints = findViewById(R.id.prints);
        final ListView<ArrayAdapter<String>> captions = findViewById(R.id.captions);

        final ArrayAdapter<String> sheetAdapter =
                new ArrayAdapter<>(this, R.layout.motion_sheet, SHEETS);
        final ArrayAdapter<String> noteAdapter =
                new ArrayAdapter<>(this, R.layout.motion_note, NOTES);
        prints.setAdapter(sheetAdapter);
        captions.setAdapter(noteAdapter);

        final ParallaxSceneMap sceneMap = ParallaxSceneMap.byPosition(SCENE_INDICES);
        final ParallaxOptions pair =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .sceneMap(sceneMap)
                        .fallback(ParallaxOptions.Fallback.MEASURE)
                        .build();
        gallery.setOptions(pair);
    }
}
