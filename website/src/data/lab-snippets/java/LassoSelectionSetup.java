// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import android.widget.TextView;

import mobi.parchment.widget.adapterview.DragRangeSelectController;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class LassoSelectionSetup {
    // The adapter must report stable IDs. Long-press a tile to start the range.
    public static DragRangeSelectController bind(GridView<?> grid, TextView badge) {
        return DragRangeSelectController.attach(
                grid, (anchor, current, count) -> badge.setText(Integer.toString(count)));
    }
}
