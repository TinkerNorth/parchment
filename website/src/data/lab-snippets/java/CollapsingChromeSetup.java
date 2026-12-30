// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import android.view.View;

import mobi.parchment.widget.adapterview.CollapsingChromeTracker;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class CollapsingChromeSetup {
    public static CollapsingChromeTracker bind(ListView<?> feed, View banner, View fab) {
        float density = feed.getResources().getDisplayMetrics().density;
        float rangePx = 160 * density;
        CollapsingChromeTracker chrome =
                CollapsingChromeTracker.attach(
                        feed,
                        rangePx,
                        24 * density,
                        16 * density,
                        (progress, visible) -> {
                            banner.setTranslationY(-progress * rangePx * 0.5f);
                            fab.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
                        });
        chrome.setSnapHeaderToNearestEdge(true);
        return chrome;
    }
}
