// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.MaskedCarouselView

class CarouselActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_carousel)
        val prints = findViewById<MaskedCarouselView<ArrayAdapter<String>>>(R.id.prints)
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
