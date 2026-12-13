// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.snapposition;

import android.view.View;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.Move;
import mobi.parchment.widget.adapterview.ScrollDirectionManager;

/**
 * Decorates a snap strategy so finite collections do not scroll past their content edges.
 *
 * @param <Cell> layout cell type managed by the host
 */
public final class ScrollWithinContentSnapPosition<Cell> implements SnapPositionInterface<Cell> {

    private static final int FIRST_ADAPTER_POSITION = 0;
    private static final int NO_LOWEST_CELL_START = Integer.MIN_VALUE;
    private static final int NO_HIGHEST_CELL_START = Integer.MAX_VALUE;

    private final SnapPositionInterface<Cell> mSnapPosition;

    /**
     * Wraps a snap strategy with finite content-edge bounds.
     *
     * @param snapPosition underlying alignment strategy
     */
    public ScrollWithinContentSnapPosition(final SnapPositionInterface<Cell> snapPosition) {
        mSnapPosition = snapPosition;
    }

    @Override
    public int getDrawLimitMoveForwardOverDrawAdjust(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell) {
        final int fittedSize = getFittedContentSize(layoutManager, cells, size);
        final int contentStartLimit = getContentStartLimit(layoutManager, size, fittedSize);
        final int cellSize = layoutManager.getCellSize(cell);
        return contentStartLimit + cellSize;
    }

    @Override
    public int getDrawLimitMoveBackwardOverDrawAdjust(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell) {
        final int fittedSize = getFittedContentSize(layoutManager, cells, size);
        final int contentEndLimit = getContentEndLimit(layoutManager, size, fittedSize);
        final int cellSize = layoutManager.getCellSize(cell);
        return contentEndLimit - cellSize;
    }

    @Override
    public int getCellDistanceFromSnapPosition(
            final LayoutManager<Cell> layoutManager, final int size, final Cell cell) {
        return mSnapPosition.getCellDistanceFromSnapPosition(layoutManager, size, cell);
    }

    @Override
    public int getCellSettleDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell) {
        final int snapDistance = getSnapToPixelDistance(layoutManager, cells, size, cell);
        return Math.abs(snapDistance);
    }

    @Override
    public int getSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell) {
        final int fittedSize = getFittedContentSize(layoutManager, cells, size);
        return getSnapToPixelDistance(layoutManager, cells, size, cell, fittedSize);
    }

    @Override
    public int getCellSettleDistance(
            final LayoutManager<Cell> layout,
            final List<Cell> cells,
            final int size,
            final Cell cell,
            final int fittedSize) {
        return Math.abs(getSnapToPixelDistance(layout, cells, size, cell, fittedSize));
    }

    @Override
    public int getSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell,
            final int fittedSize) {
        final int snapDistance = getUnboundedSnapToPixelDistance(layoutManager, size, cell);
        final int cellStart = layoutManager.getCellStart(cell);
        final int snappedCellStart = cellStart + snapDistance;
        final int lowestCellStart =
                getLowestCellStart(layoutManager, cells, size, cell, fittedSize);
        final int highestCellStart =
                getHighestCellStart(layoutManager, cells, size, cell, fittedSize);
        final int reachableCellStart = clamp(snappedCellStart, lowestCellStart, highestCellStart);
        return reachableCellStart - cellStart;
    }

    @Override
    public int getUnboundedSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager, final int size, final Cell cell) {
        return mSnapPosition.getUnboundedSnapToPixelDistance(layoutManager, size, cell);
    }

    @Override
    public boolean needsIncomingViewForRedrawOffset() {
        return mSnapPosition.needsIncomingViewForRedrawOffset();
    }

    @Override
    public int getRedrawOffset(
            final ScrollDirectionManager scrollDirectionManager,
            final View incomingView,
            final View outgoingView) {
        return mSnapPosition.getRedrawOffset(scrollDirectionManager, incomingView, outgoingView);
    }

    @Override
    public int getAbsoluteSnapPosition(
            final LayoutManager<Cell> layoutManager,
            final int size,
            final int cellSize,
            final Move move) {
        return ContentBound.getAbsoluteSnapPosition(layoutManager, size, cellSize, move);
    }

    private int getContentStartLimit(
            final LayoutManager<Cell> layoutManager, final int size, final int fittedSize) {
        final int leading = layoutManager.getStartSizePadding();
        if (fittedSize == NO_FITTED_CONTENT) return leading;
        final int aligned =
                mSnapPosition.getAbsoluteSnapPosition(layoutManager, size, fittedSize, Move.none);
        return clamp(aligned, leading, leading + size - fittedSize);
    }

    private int getContentEndLimit(
            final LayoutManager<Cell> layoutManager, final int size, final int fittedSize) {
        if (fittedSize == NO_FITTED_CONTENT) return layoutManager.getStartSizePadding() + size;
        return getContentStartLimit(layoutManager, size, fittedSize) + fittedSize;
    }

    @Override
    public int getFittedContentSize(
            final LayoutManager<Cell> layoutManager, final List<Cell> cells, final int size) {
        if (cells.isEmpty()) return NO_FITTED_CONTENT;
        if (!isFirstCellDrawn(layoutManager, cells)) return NO_FITTED_CONTENT;
        if (!isLastCellDrawn(layoutManager, cells)) return NO_FITTED_CONTENT;
        final int contentSize = layoutManager.getCellSizeTotal();
        return contentSize <= size ? contentSize : NO_FITTED_CONTENT;
    }

    private static <Cell> boolean isFirstCellDrawn(
            final LayoutManager<Cell> layoutManager, final List<Cell> cells) {
        final Cell firstCell = cells.get(0);
        final int firstPosition = layoutManager.getFirstPositionInDrawnCell(firstCell);
        return firstPosition == FIRST_ADAPTER_POSITION;
    }

    private static <Cell> boolean isLastCellDrawn(
            final LayoutManager<Cell> layoutManager, final List<Cell> cells) {
        final int lastCellIndex = cells.size() - 1;
        final Cell lastCell = cells.get(lastCellIndex);
        final int lastPosition = layoutManager.getLastPositionInDrawnCell(lastCell);
        final int lastAdapterPosition = layoutManager.getAdapterCount() - 1;
        return lastPosition == lastAdapterPosition;
    }

    private int getHighestCellStart(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell,
            final int fittedSize) {
        final boolean isFirstCellDrawn = isFirstCellDrawn(layoutManager, cells);
        if (!isFirstCellDrawn) {
            return NO_HIGHEST_CELL_START;
        }
        final Cell firstCell = cells.get(0);
        final int firstCellStart = layoutManager.getCellStart(firstCell);
        final int cellStart = layoutManager.getCellStart(cell);
        final int cellStartInsideTheContent = cellStart - firstCellStart;
        final int contentStartLimit = getContentStartLimit(layoutManager, size, fittedSize);
        return contentStartLimit + cellStartInsideTheContent;
    }

    private int getLowestCellStart(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell,
            final int fittedSize) {
        final boolean isLastCellDrawn = isLastCellDrawn(layoutManager, cells);
        if (!isLastCellDrawn) {
            return NO_LOWEST_CELL_START;
        }
        final int lastCellIndex = cells.size() - 1;
        final Cell lastCell = cells.get(lastCellIndex);
        final int lastCellEnd = layoutManager.getCellEnd(lastCell);
        final int cellStart = layoutManager.getCellStart(cell);
        final int contentFromTheCellStart = lastCellEnd - cellStart;
        final int contentEndLimit = getContentEndLimit(layoutManager, size, fittedSize);
        return contentEndLimit - contentFromTheCellStart;
    }

    private static int clamp(final int value, final int lowest, final int highest) {
        final int atLeastTheLowest = Math.max(value, lowest);
        return Math.min(atLeastTheLowest, highest);
    }
}
