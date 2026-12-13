// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

/**
 * Supplies the number of columns (vertical scroll) or rows (horizontal scroll) an item occupies.
 */
@FunctionalInterface
public interface GridSpanSizeLookup {
    /**
     * Returns a span from one through {@code laneCount}, inclusive. An out-of-range result causes
     * the grid to throw {@link IllegalArgumentException}. Read adapter data without binding a view.
     * Notify changes at every position whose span changes. A range notification keeps cached spans
     * before the earliest affected position.
     *
     * @param position adapter item position
     * @param laneCount total number of available lanes
     * @return number of lanes occupied by {@code position} in {@code [1, laneCount]}
     */
    int getSpanSize(int position, int laneCount);
}
