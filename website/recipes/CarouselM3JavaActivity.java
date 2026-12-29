// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.MaskedCarouselView;

public final class CarouselM3JavaActivity extends Activity {
    private static final float MASK_PARALLAX_FACTOR = 0.5f;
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

    private CarouselIndicatorView mIndicator;

    @Override
    protected void onCreate(final Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.motion_carousel_m3);
        final MaskedCarouselView<ArrayAdapter<String>> prints = findViewById(R.id.prints);
        prints.setPreset(MaskedCarouselView.Preset.CENTERED_HERO);
        prints.setCircularScroll(true);
        prints.setItemMaskParallaxFactor(MASK_PARALLAX_FACTOR);
        prints.setTapToFocusEnabled(true);
        prints.setFocalSnapEnabled(true);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.motion_card, PLACES);
        prints.setAdapter(adapter);

        mIndicator = findViewById(R.id.indicator);
        mIndicator.setStyle(CarouselIndicatorView.Style.EXPANDING_PILL);
        mIndicator.attachTo(prints);
    }

    @Override
    protected void onDestroy() {
        if (mIndicator != null) {
            mIndicator.detach();
            mIndicator = null;
        }
        super.onDestroy();
    }
}
