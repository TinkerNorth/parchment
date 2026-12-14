// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.pageinterval;

import mobi.parchment.widget.adapterview.LayoutManager;

/**
 * Advances pages by a fixed number of layout cells.
 *
 * @param <Cell> layout cell type managed by the host
 */
public final class CellCountPageInterval<Cell> implements PageIntervalInterface<Cell> {

    private final int mViewPagerInterval;

    /**
     * Creates a cell-count paging strategy.
     *
     * @param viewPagerInterval number of cells to step per page
     */
    public CellCountPageInterval(final int viewPagerInterval) {
        mViewPagerInterval = viewPagerInterval;
    }

    @Override
    public long getPageCellIndexForward(
            final LayoutManager<Cell> layoutManager,
            final int maximumPageSize,
            final int anchorIndex,
            final int anchorStart) {
        return (long) anchorIndex + mViewPagerInterval;
    }

    @Override
    public long getPageCellIndexBack(
            final LayoutManager<Cell> layoutManager,
            final int maximumPageSize,
            final int anchorIndex,
            final int anchorStart) {
        return (long) anchorIndex - mViewPagerInterval;
    }
}
