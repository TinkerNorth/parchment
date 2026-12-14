// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.snapposition;

import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.Move;

/** Computes edge-aligned snap coordinates for content-bounded layouts. */
public final class ContentBound {

    private ContentBound() {}

    /**
     * Returns the leading or trailing viewport edge for a cell based on scroll direction.
     *
     * @param <Cell> layout cell type managed by the host
     * @param layoutManager active layout manager
     * @param size padded viewport size in pixels
     * @param cellSize extent of the cell along the scroll axis in pixels
     * @param move scroll direction context
     * @return leading coordinate in pixels
     */
    public static <Cell> int getAbsoluteSnapPosition(
            final LayoutManager<Cell> layoutManager,
            final int size,
            final int cellSize,
            final Move move) {
        final int startSizePadding = layoutManager.getStartSizePadding();
        switch (move) {
            case back:
                return startSizePadding + size - cellSize;
            case forward:
            case none:
            default:
                return startSizePadding;
        }
    }
}
