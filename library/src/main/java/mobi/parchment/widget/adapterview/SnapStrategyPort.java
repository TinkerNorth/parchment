// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.List;

/**
 * Package-local bridge isolating {@link SnapAndReadingLineEngine} from the frozen {@code 3.1.0}
 * {@code snapposition} and {@code pageinterval} subpackages.
 */
interface SnapStrategyPort<Cell> {
    boolean needsIncomingViewForRedrawOffset();

    int getRedrawOffset(
            ScrollDirectionManager scrollDirectionManager, View incoming, View outgoing);

    int getAbsoluteSnapPosition(LayoutManager<Cell> layout, int size, int cellSize, Move move);

    int getDrawLimitMoveBackwardOverDrawAdjust(
            LayoutManager<Cell> layout, List<Cell> cells, int size, Cell cell);

    int getDrawLimitMoveForwardOverDrawAdjust(
            LayoutManager<Cell> layout, List<Cell> cells, int size, Cell cell);

    int getUnboundedSnapToPixelDistance(LayoutManager<Cell> layout, int size, Cell cell);

    int getFittedContentSize(LayoutManager<Cell> layout, List<Cell> cells, int size);

    int getCellSettleDistance(
            LayoutManager<Cell> layout, List<Cell> cells, int size, Cell cell, int fittedSize);

    int getCellDistanceFromSnapPosition(LayoutManager<Cell> layout, int size, Cell cell);

    int getSnapToPixelDistance(
            LayoutManager<Cell> layout, List<Cell> cells, int size, Cell cell, int fittedSize);

    int getSnapToPixelDistance(LayoutManager<Cell> layout, List<Cell> cells, int size, Cell cell);

    interface PageInterval<Cell> {
        long getPageCellIndexForward(
                LayoutManager<Cell> layout, int maximumPageSize, int anchorIndex, int anchorStart);

        long getPageCellIndexBack(
                LayoutManager<Cell> layout, int maximumPageSize, int anchorIndex, int anchorStart);
    }
}
