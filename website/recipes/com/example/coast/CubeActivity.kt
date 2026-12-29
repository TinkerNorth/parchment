// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.CardTransformPresets
import mobi.parchment.widget.adapterview.listview.ListView

class CubeActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_cube)
        val prints = findViewById<ListView<ArrayAdapter<String>>>(R.id.prints)
        val places =
            arrayOf(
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
                "Sound",
            )
        prints.setItemMotionPolicy(CardTransformPresets.cardCube())
        prints.setGpuWorkloadHintsEnabled(true)
        prints.adapter = ArrayAdapter(this, R.layout.motion_card, places)
    }
}
