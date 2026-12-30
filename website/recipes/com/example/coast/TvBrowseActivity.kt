// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.SharedRowPool
import mobi.parchment.widget.adapterview.SharedRowPoolProvider
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.listview.ListView

private const val TV_KEYLINE_FRACTION = 0.16
private const val FEATURED_RAIL_ID = 1L
private const val SHARED_POOL_CAPACITY = 16

class TvBrowseActivity : Activity() {
    private val shelves = ShelfStateStore()
    private val rowPool = SharedRowPool(SHARED_POOL_CAPACITY)
    private var playbackFocus: ActivePlaybackFocusController? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_tv_browse)
        val rail = findViewById<ListView<RailAdapter>>(R.id.prints)
        val places =
            arrayOf(
                "Spatial 3D gallery",
                "Shoreline cinema",
                "Tidal atlas",
                "Coastal carousel",
                "Coastal shelves",
                "Chapter mosaics",
                "Editorial issue",
                "Print selection",
            )
        rail.setFocusAlignment(SnapAlignment.keyline(TV_KEYLINE_FRACTION, 0))
        val adapter = RailAdapter(this, places, rowPool)
        shelves.bind(FEATURED_RAIL_ID, rail, adapter, true)

        val config = PlaybackFocusConfig.Builder().preferFocusedItem(true).build()
        playbackFocus = rail.observePlaybackFocus(config) { _, _, _, _, _ -> }
    }

    override fun onDestroy() {
        playbackFocus?.close()
        playbackFocus = null
        rowPool.close()
        super.onDestroy()
    }

    private class RailAdapter(
        context: Context,
        items: Array<String>,
        private val pool: SharedRowPool,
    ) : ArrayAdapter<String>(context, R.layout.motion_tv_card, items),
        SharedRowPoolProvider {
        override fun getSharedRowPool(viewType: Int): SharedRowPool = pool
    }
}
