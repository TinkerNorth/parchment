// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.pageinterval;

/** Selects the paging interval strategy configured by {@code parchment_viewPagerInterval}. */
public final class PageIntervalSelector {

    private static final int VIEWPORT_VIEW_PAGER_INTERVAL = 0;

    private PageIntervalSelector() {}

    /**
     * Returns whether the configured interval advances by a fixed cell count instead of a viewport.
     *
     * @param viewPagerInterval configured interval value
     * @return {@code true} when non-zero
     */
    public static boolean pagesByCellCount(final int viewPagerInterval) {
        return viewPagerInterval != VIEWPORT_VIEW_PAGER_INTERVAL;
    }

    /**
     * Returns the paging strategy for the given interval configuration.
     *
     * @param <Cell> layout cell type managed by the host
     * @param viewPagerInterval configured interval value, or {@code 0} for viewport paging
     * @return matching paging strategy
     */
    public static <Cell> PageIntervalInterface<Cell> getPageIntervalInterface(
            final int viewPagerInterval) {
        if (pagesByCellCount(viewPagerInterval)) {
            return new CellCountPageInterval<Cell>(viewPagerInterval);
        }
        return new ViewportPageInterval<Cell>();
    }
}
