// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Provides dynamic lane control for a pinch session on a regular or masonry grid.
 *
 * @see LayoutManager#createLaneCountAdjuster()
 */
public interface LaneCountAdjustable {
    /**
     * Returns the current requested or resolved positive lane count.
     *
     * @return positive number of lanes
     */
    int getLaneCount();

    /**
     * Sets a positive fixed lane count and requests a layout reflow.
     *
     * @param count positive number of lanes
     */
    void setFixedLaneCount(int count);
}
