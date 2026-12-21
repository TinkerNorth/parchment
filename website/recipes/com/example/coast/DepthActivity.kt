// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxSceneMap
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.listview.ListView

class DepthActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_depth)
        val gallery = findViewById<ParallaxView>(R.id.gallery)
        val prints = findViewById<ListView<ArrayAdapter<String>>>(R.id.prints)
        val captions = findViewById<ListView<ArrayAdapter<String>>>(R.id.captions)

        prints.adapter = ArrayAdapter(this, R.layout.motion_sheet, arrayOf("Tide pool"))
        captions.adapter =
            ArrayAdapter(
                this,
                R.layout.motion_note,
                arrayOf("01   Surface light", "02   Kelp forest", "03   Rock shelf"),
            )
        val pair =
            ParallaxOptions
                .Builder()
                .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                .sceneMap(ParallaxSceneMap.byPosition(intArrayOf(0, 0, 0)))
                .fallback(ParallaxOptions.Fallback.MEASURE)
                .build()
        gallery.setOptions(pair)
    }
}
