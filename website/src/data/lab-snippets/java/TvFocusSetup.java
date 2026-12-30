// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import android.content.Context;
import android.widget.Adapter;

import mobi.parchment.widget.adapterview.Orientation;
import mobi.parchment.widget.adapterview.ShelfStateStore;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.SnapPosition;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class TvFocusSetup {
    // Keep one store for the screen. Each adapter should return focusable card views.
    private final ShelfStateStore shelves = new ShelfStateStore();

    public <A extends Adapter> ListView<A> createRail(Context context, long railId, A adapter) {
        ListView<A> rail = new ListView<>(context, Orientation.horizontal, SnapPosition.start);
        rail.setClipChildren(false);
        rail.setClipToPadding(false);
        rail.setFocusAlignment(SnapAlignment.keyline(0.16, 0));
        shelves.bind(railId, rail, adapter);
        return rail;
    }
}
