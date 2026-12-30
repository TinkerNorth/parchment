// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.labs;

import android.graphics.Rect;

import mobi.parchment.widget.adapterview.FoldHingeBounds;
import mobi.parchment.widget.adapterview.gridview.GridView;

public final class FoldableGridSetup {
    // Convert FoldingFeature bounds to grid-local pixels before calling this on posture changes.
    public static void update(
            GridView<?> grid, Rect localBounds, boolean vertical, boolean separating) {
        FoldHingeBounds hinge = new FoldHingeBounds(localBounds, vertical, separating);
        grid.setFoldHingeBounds(hinge);
    }

    public static void clear(GridView<?> grid) {
        grid.setFoldHingeBounds(FoldHingeBounds.NONE);
    }
}
