// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.listview.ListView

class ParallaxActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_parallax)
        val gallery = findViewById<ParallaxView>(R.id.gallery)
        val prints = findViewById<ListView<ArrayAdapter<String>>>(R.id.prints)
        val captions = findViewById<ListView<ArrayAdapter<String>>>(R.id.captions)

        prints.adapter =
            ArrayAdapter(
                this,
                R.layout.motion_print,
                arrayOf("West", "North", "East", "South", "Estuary"),
            )
        captions.adapter =
            ArrayAdapter(
                this,
                R.layout.motion_caption,
                arrayOf("Fog Arch", "Cedar Bluff", "Old Wharf", "Moss Bay", "Tidal Reach"),
            )
        val pair =
            ParallaxOptions
                .Builder()
                .presentation(ParallaxOptions.Presentation.STRIP)
                .alignment(ParallaxOptions.Alignment.CENTER)
                .edges(ParallaxOptions.Edges.ENDS_TOGETHER)
                .fallback(ParallaxOptions.Fallback.MEASURE)
                .build()
        gallery.setOptions(pair)
    }
}
