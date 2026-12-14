// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.pageinterval;

import mobi.parchment.widget.adapterview.LayoutManager;

/**
 * Computes the target cell index for one pager step forward or backward.
 *
 * @param <Cell> layout cell type managed by the host
 */
public interface PageIntervalInterface<Cell> {

    /**
     * Computes the target cell index when paging forward from the anchor cell.
     *
     * @param layoutManager active layout manager
     * @param maximumPageSize available viewport extent in pixels
     * @param anchorIndex index of the anchor cell
     * @param anchorStart start coordinate of the anchor cell in pixels
     * @return target cell index
     */
    public long getPageCellIndexForward(
            final LayoutManager<Cell> layoutManager,
            final int maximumPageSize,
            final int anchorIndex,
            final int anchorStart);

    /**
     * Computes the target cell index when paging backward from the anchor cell.
     *
     * @param layoutManager active layout manager
     * @param maximumPageSize available viewport extent in pixels
     * @param anchorIndex index of the anchor cell
     * @param anchorStart start coordinate of the anchor cell in pixels
     * @return target cell index
     */
    public long getPageCellIndexBack(
            final LayoutManager<Cell> layoutManager,
            final int maximumPageSize,
            final int anchorIndex,
            final int anchorStart);
}
