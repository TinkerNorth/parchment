// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class PagingJavaActivity extends Activity {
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
        setContentView(R.layout.motion_paging);
        final ListView<ArrayAdapter<String>> prints = findViewById(R.id.prints);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.motion_page, PLACES);
        prints.setAdapter(adapter);
    }
}
