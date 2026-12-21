// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView

class MosaicActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_mosaic)
        val prints = findViewById<GridPatternView<ArrayAdapter<String>>>(R.id.prints)
        prints.addGridPatternGroupDefinition(
            listOf(
                GridPatternItemDefinition(0, 0, 2, 2),
                GridPatternItemDefinition(0, 2, 1, 1),
                GridPatternItemDefinition(1, 2, 1, 1),
            ),
        )
        prints.addGridPatternGroupDefinition(
            listOf(
                GridPatternItemDefinition(0, 0, 1, 1),
                GridPatternItemDefinition(1, 0, 1, 1),
            ),
        )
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
        prints.adapter = ArrayAdapter(this, R.layout.motion_card, places)
    }
}
