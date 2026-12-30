// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.PlaybackFocusConfig;
import mobi.parchment.widget.adapterview.SharedRowPool;
import mobi.parchment.widget.adapterview.SharedRowPoolProvider;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class TvBrowseJavaActivity extends Activity {
    private static final double TV_KEYLINE_FRACTION = 0.16;
    private static final long FEATURED_RAIL_ID = 1L;
    private static final int SHARED_POOL_CAPACITY = 16;
    private static final String[] PLACES =
            new String[] {
                "Spatial 3D gallery",
                "Shoreline cinema",
                "Tidal atlas",
                "Coastal carousel",
                "Coastal shelves",
                "Chapter mosaics",
                "Editorial issue",
                "Print selection"
            };

    private final ShelfStateStore mShelves = new ShelfStateStore();
    private final SharedRowPool mRowPool = new SharedRowPool(SHARED_POOL_CAPACITY);
    private ActivePlaybackFocusController mPlaybackFocus;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.motion_tv_browse);
        final ListView<RailAdapter> rail = findViewById(R.id.prints);
        rail.setFocusAlignment(SnapAlignment.keyline(TV_KEYLINE_FRACTION, 0));
        final RailAdapter adapter = new RailAdapter(this, PLACES, mRowPool);
        mShelves.bind(FEATURED_RAIL_ID, rail, adapter, true);

        final PlaybackFocusConfig config =
                new PlaybackFocusConfig.Builder().preferFocusedItem(true).build();
        mPlaybackFocus =
                rail.observePlaybackFocus(
                        config,
                        (activePos, activeId, nextPos, nextId, scrollingTooFast) -> {
                            // Start or crossfade the focused card's hero preview or trailer here.
                        });
    }

    @Override
    protected void onDestroy() {
        if (mPlaybackFocus != null) {
            mPlaybackFocus.close();
            mPlaybackFocus = null;
        }
        mRowPool.close();
        super.onDestroy();
    }

    private static final class RailAdapter extends ArrayAdapter<String>
            implements SharedRowPoolProvider {
        private final SharedRowPool mPool;

        RailAdapter(final Context context, final String[] items, final SharedRowPool pool) {
            super(context, R.layout.motion_tv_card, items);
            mPool = pool;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int viewType) {
            return mPool;
        }
    }
}
