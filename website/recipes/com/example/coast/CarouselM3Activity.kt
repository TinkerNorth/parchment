// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import mobi.parchment.widget.adapterview.CarouselIndicatorView
import mobi.parchment.widget.adapterview.MaskedCarouselView

private const val MASK_PARALLAX_FACTOR = 0.5f

class CarouselM3Activity : Activity() {
    private var indicator: CarouselIndicatorView? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.motion_carousel_m3)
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
        prints.preset = MaskedCarouselView.Preset.CENTERED_HERO
        prints.isCircularScroll = true
        prints.itemMaskParallaxFactor = MASK_PARALLAX_FACTOR
        prints.isTapToFocusEnabled = true
        prints.isFocalSnapEnabled = true
        prints.adapter = ArrayAdapter(this, R.layout.motion_card, places)

        val dots = findViewById<CarouselIndicatorView>(R.id.indicator)
        dots.style = CarouselIndicatorView.Style.EXPANDING_PILL
        dots.attachTo(prints)
        indicator = dots
    }

    override fun onDestroy() {
        indicator?.detach()
        indicator = null
        super.onDestroy()
    }
}
