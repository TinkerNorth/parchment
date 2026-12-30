// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import mobi.parchment.widget.adapterview.CarouselAutoPlayController;
import mobi.parchment.widget.adapterview.CarouselIndicatorView;
import mobi.parchment.widget.adapterview.MaskedCarouselView;

public final class CoastalCarouselSetup {
    // Inflate coastal_carousel.xml and set its adapter before binding the indicator.
    public static AutoCloseable bind(
            MaskedCarouselView<?> carousel, CarouselIndicatorView indicator) {
        carousel.setItemMaskParallaxFactor(0.5f);
        carousel.setCircularScroll(true);
        indicator.setStyle(CarouselIndicatorView.Style.EXPANDING_PILL);
        indicator.setCircular(true);
        indicator.attachTo(carousel);
        CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();
        autoPlay.setIntervalMillis(4_000L);
        autoPlay.attach(carousel);
        return () -> {
            autoPlay.close();
            indicator.detach();
        };
    }
}
