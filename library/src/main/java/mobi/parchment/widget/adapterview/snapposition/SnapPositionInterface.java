// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.snapposition;

import android.view.View;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.Move;
import mobi.parchment.widget.adapterview.ScrollDirectionManager;

public interface SnapPositionInterface<Cell> {

    public int getDrawLimitMoveForwardOverDrawAdjust(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell);

    public int getDrawLimitMoveBackwardOverDrawAdjust(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell);

    public int getCellDistanceFromSnapPosition(
            final LayoutManager<Cell> layoutManager, final int size, final Cell cell);

    public int getCellSettleDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell);

    public int getSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell);

    int NO_FITTED_CONTENT = -1;

    default int getFittedContentSize(
            final LayoutManager<Cell> layout, final List<Cell> cells, final int size) {
        return NO_FITTED_CONTENT;
    }

    default int getCellSettleDistance(
            final LayoutManager<Cell> layout,
            final List<Cell> cells,
            final int size,
            final Cell cell,
            final int fittedContentSize) {
        return getCellSettleDistance(layout, cells, size, cell);
    }

    default int getSnapToPixelDistance(
            final LayoutManager<Cell> layout,
            final List<Cell> cells,
            final int size,
            final Cell cell,
            final int fittedContentSize) {
        return getSnapToPixelDistance(layout, cells, size, cell);
    }

    public int getUnboundedSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager, final int size, final Cell cell);

    public int getRedrawOffset(
            final ScrollDirectionManager scrollDirectionManager,
            final View incomingView,
            final View outgoingView);

    public int getAbsoluteSnapPosition(
            final LayoutManager<Cell> layoutManager,
            final int size,
            final int cellSize,
            final Move move);
}
