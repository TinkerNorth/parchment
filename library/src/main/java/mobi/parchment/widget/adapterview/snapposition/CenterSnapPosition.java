// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.snapposition;

import android.view.View;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.Move;
import mobi.parchment.widget.adapterview.ScrollDirectionManager;

/**
 * Snaps cells to the center of the padded viewport.
 *
 * @param <Cell> layout cell type managed by the host
 */
public class CenterSnapPosition<Cell> implements SnapPositionInterface<Cell> {

    /** Creates a center-aligning snap strategy. */
    public CenterSnapPosition() {}

    @Override
    public int getDrawLimitMoveForwardOverDrawAdjust(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell) {
        final int cellSize = layoutManager.getCellSize(cell);
        final int snappedCellStart = getSnappedCellStart(layoutManager, size, cellSize);
        return snappedCellStart + cellSize;
    }

    @Override
    public int getDrawLimitMoveBackwardOverDrawAdjust(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell) {
        final int cellSize = layoutManager.getCellSize(cell);
        return getSnappedCellStart(layoutManager, size, cellSize);
    }

    private int getSnappedCellStart(
            final LayoutManager<Cell> layoutManager, final int size, final int cellSize) {
        final int startSizePadding = layoutManager.getStartSizePadding();
        final int emptySpace = size - cellSize;
        return startSizePadding + emptySpace / 2;
    }

    private int getCellDisplacementFromSnapPosition(
            LayoutManager<Cell> layoutManager, int size, Cell cell) {
        final int startSizePadding = layoutManager.getStartSizePadding();
        final int currentCellCenter = layoutManager.getCellCenter(cell);
        final int center = startSizePadding + size / 2;
        final int displacement = center - currentCellCenter;
        return displacement;
    }

    @Override
    public int getCellDistanceFromSnapPosition(
            final LayoutManager<Cell> layoutManager, final int size, final Cell cell) {
        final int displacement = getCellDisplacementFromSnapPosition(layoutManager, size, cell);
        return Math.abs(displacement);
    }

    @Override
    public int getCellSettleDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell) {
        return getCellDistanceFromSnapPosition(layoutManager, size, cell);
    }

    @Override
    public int getSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell) {
        return getUnboundedSnapToPixelDistance(layoutManager, size, cell);
    }

    @Override
    public int getUnboundedSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager, final int size, final Cell cell) {
        final int cellSize = layoutManager.getCellSize(cell);
        final int snappedCellStart = getSnappedCellStart(layoutManager, size, cellSize);
        final int cellStart = layoutManager.getCellStart(cell);

        return snappedCellStart - cellStart;
    }

    @Override
    public int getRedrawOffset(
            final ScrollDirectionManager scrollDirectionManager,
            final View incomingView,
            final View outgoingView) {
        final int outgoingViewStart = scrollDirectionManager.getViewStart(outgoingView);
        final int incomingViewSize = scrollDirectionManager.getViewSize(incomingView);
        final int outgoingViewSize = scrollDirectionManager.getViewSize(outgoingView);
        final int viewDifference = (outgoingViewSize - incomingViewSize) / 2;

        return outgoingViewStart + viewDifference;
    }

    @Override
    public int getAbsoluteSnapPosition(
            final LayoutManager<Cell> layoutManager,
            final int size,
            final int cellSize,
            final Move move) {
        return getSnappedCellStart(layoutManager, size, cellSize);
    }
}
