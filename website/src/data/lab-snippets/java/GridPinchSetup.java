// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import android.widget.TextView;

import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class GridPinchSetup {
    public static GridPinchZoomController bind(GridView<?> grid, TextView readout) {
        int[] tiers = {1, 2, 3, 4};
        GridPinchZoomController zoom =
                GridPinchZoomController.attach(
                        grid,
                        tiers,
                        (columns, tierIndex, focalId, position) ->
                                readout.setText(Integer.toString(columns)));
        zoom.setColumnCount(3);
        return zoom;
    }
}
