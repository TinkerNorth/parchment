// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class ParallaxJavaActivity extends Activity {
    private static final String[] PRINTS =
            new String[] {"West", "North", "East", "South", "Estuary"};
    private static final String[] CAPTIONS =
            new String[] {"Fog Arch", "Cedar Bluff", "Old Wharf", "Moss Bay", "Tidal Reach"};

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.motion_parallax);
        final ParallaxView gallery = findViewById(R.id.gallery);
        final ListView<ArrayAdapter<String>> prints = findViewById(R.id.prints);
        final ListView<ArrayAdapter<String>> captions = findViewById(R.id.captions);

        final ArrayAdapter<String> printAdapter =
                new ArrayAdapter<>(this, R.layout.motion_print, PRINTS);
        final ArrayAdapter<String> captionAdapter =
                new ArrayAdapter<>(this, R.layout.motion_caption, CAPTIONS);
        prints.setAdapter(printAdapter);
        captions.setAdapter(captionAdapter);

        final ParallaxOptions pair =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.STRIP)
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .edges(ParallaxOptions.Edges.ENDS_TOGETHER)
                        .fallback(ParallaxOptions.Fallback.MEASURE)
                        .build();
        gallery.setOptions(pair);
    }
}
