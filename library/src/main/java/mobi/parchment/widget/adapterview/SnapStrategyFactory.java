// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.List;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalInterface;
import mobi.parchment.widget.adapterview.pageinterval.PageIntervalSelector;
import mobi.parchment.widget.adapterview.snapposition.ScrollWithinContentSnapPosition;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionInterface;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionSelector;

/** Converts the published snap and paging strategies to the layout engine's local ports. */
final class SnapStrategyFactory {
    private SnapStrategyFactory() {}

    static <Cell> SnapStrategyPort<Cell> resolveSnapStrategy(
            final SnapPosition snapPosition, final boolean bounded) {
        return new SnapPositionAdapter<Cell>(
                SnapPositionSelector.getSnapPositionInterface(snapPosition, bounded));
    }

    static <Cell> SnapStrategyPort<Cell> resolveAlignmentStrategy(
            final SnapAlignment alignment, final boolean bounded) {
        return new SnapPositionAdapter<Cell>(strategy(alignment, bounded));
    }

    static <Cell> SnapStrategyPort.PageInterval<Cell> resolvePageInterval(final int interval) {
        return new PageIntervalAdapter<Cell>(
                PageIntervalSelector.<Cell>getPageIntervalInterface(interval));
    }

    private static <C> SnapPositionInterface<C> strategy(
            final SnapAlignment alignment, final boolean withinContent) {
        if (alignment.getViewportFraction() == .5
                && alignment.getCellFraction() == .5
                && alignment.getOffsetPx() == 0) {
            return SnapPositionSelector.getSnapPositionInterface(
                    SnapPosition.center, withinContent);
        }
        final Position<C> position = new Position<>(alignment);
        return withinContent ? new ScrollWithinContentSnapPosition<>(position) : position;
    }

    private static final class Position<C> implements SnapPositionInterface<C> {
        private final SnapAlignment mAlignment;

        Position(final SnapAlignment alignment) {
            mAlignment = alignment;
        }

        @Override
        public int getDrawLimitMoveForwardOverDrawAdjust(
                final LayoutManager<C> layout, final List<C> cells, final int size, final C cell) {
            final int extent = layout.getCellSize(cell);
            return getAbsoluteSnapPosition(layout, size, extent, Move.none) + extent;
        }

        @Override
        public int getDrawLimitMoveBackwardOverDrawAdjust(
                final LayoutManager<C> layout, final List<C> cells, final int size, final C cell) {
            return getAbsoluteSnapPosition(layout, size, layout.getCellSize(cell), Move.none);
        }

        @Override
        public int getCellDistanceFromSnapPosition(
                final LayoutManager<C> layout, final int size, final C cell) {
            return Math.abs(getUnboundedSnapToPixelDistance(layout, size, cell));
        }

        @Override
        public int getCellSettleDistance(
                final LayoutManager<C> layout, final List<C> cells, final int size, final C cell) {
            return getCellDistanceFromSnapPosition(layout, size, cell);
        }

        @Override
        public int getSnapToPixelDistance(
                final LayoutManager<C> layout, final List<C> cells, final int size, final C cell) {
            return getUnboundedSnapToPixelDistance(layout, size, cell);
        }

        @Override
        public int getUnboundedSnapToPixelDistance(
                final LayoutManager<C> layout, final int size, final C cell) {
            return getAbsoluteSnapPosition(layout, size, layout.getCellSize(cell), Move.none)
                    - layout.getCellStart(cell);
        }

        @Override
        public int getRedrawOffset(
                final ScrollDirectionManager axis, final View incoming, final View outgoing) {
            final int sizeDifference = axis.getViewSize(outgoing) - axis.getViewSize(incoming);
            return axis.getViewStart(outgoing)
                    + (int)
                            (sizeDifference
                                    * (axis.reversedFromReadingLine()
                                            ? 1 - mAlignment.getCellFraction()
                                            : mAlignment.getCellFraction()));
        }

        @Override
        public int getAbsoluteSnapPosition(
                final LayoutManager<C> layout, final int size, final int extent, final Move move) {
            final long physical = mAlignment.start(size, extent);
            final long logical =
                    layout.getScrollDirectionManager().reversedFromReadingLine()
                            ? size - extent - physical
                            : physical;
            return layout.getStartSizePadding() + (int) logical;
        }
    }

    private static final class SnapPositionAdapter<Cell> implements SnapStrategyPort<Cell> {
        private final SnapPositionInterface<Cell> mDelegate;

        SnapPositionAdapter(final SnapPositionInterface<Cell> delegate) {
            mDelegate = delegate;
        }

        @Override
        public boolean needsIncomingViewForRedrawOffset() {
            return mDelegate.needsIncomingViewForRedrawOffset();
        }

        @Override
        public int getRedrawOffset(
                final ScrollDirectionManager scrollDirectionManager,
                final View incoming,
                final View outgoing) {
            return mDelegate.getRedrawOffset(scrollDirectionManager, incoming, outgoing);
        }

        @Override
        public int getAbsoluteSnapPosition(
                final LayoutManager<Cell> layout,
                final int size,
                final int cellSize,
                final Move move) {
            return mDelegate.getAbsoluteSnapPosition(layout, size, cellSize, move);
        }

        @Override
        public int getDrawLimitMoveBackwardOverDrawAdjust(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell) {
            return mDelegate.getDrawLimitMoveBackwardOverDrawAdjust(layout, cells, size, cell);
        }

        @Override
        public int getDrawLimitMoveForwardOverDrawAdjust(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell) {
            return mDelegate.getDrawLimitMoveForwardOverDrawAdjust(layout, cells, size, cell);
        }

        @Override
        public int getUnboundedSnapToPixelDistance(
                final LayoutManager<Cell> layout, final int size, final Cell cell) {
            return mDelegate.getUnboundedSnapToPixelDistance(layout, size, cell);
        }

        @Override
        public int getFittedContentSize(
                final LayoutManager<Cell> layout, final List<Cell> cells, final int size) {
            return mDelegate.getFittedContentSize(layout, cells, size);
        }

        @Override
        public int getCellSettleDistance(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell,
                final int fittedSize) {
            return mDelegate.getCellSettleDistance(layout, cells, size, cell, fittedSize);
        }

        @Override
        public int getCellDistanceFromSnapPosition(
                final LayoutManager<Cell> layout, final int size, final Cell cell) {
            return mDelegate.getCellDistanceFromSnapPosition(layout, size, cell);
        }

        @Override
        public int getSnapToPixelDistance(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell,
                final int fittedSize) {
            return mDelegate.getSnapToPixelDistance(layout, cells, size, cell, fittedSize);
        }

        @Override
        public int getSnapToPixelDistance(
                final LayoutManager<Cell> layout,
                final List<Cell> cells,
                final int size,
                final Cell cell) {
            return mDelegate.getSnapToPixelDistance(layout, cells, size, cell);
        }
    }

    private static final class PageIntervalAdapter<Cell>
            implements SnapStrategyPort.PageInterval<Cell> {
        private final PageIntervalInterface<Cell> mDelegate;

        PageIntervalAdapter(final PageIntervalInterface<Cell> delegate) {
            mDelegate = delegate;
        }

        @Override
        public long getPageCellIndexForward(
                final LayoutManager<Cell> layout,
                final int maximumPageSize,
                final int anchorIndex,
                final int anchorStart) {
            return mDelegate.getPageCellIndexForward(
                    layout, maximumPageSize, anchorIndex, anchorStart);
        }

        @Override
        public long getPageCellIndexBack(
                final LayoutManager<Cell> layout,
                final int maximumPageSize,
                final int anchorIndex,
                final int anchorStart) {
            return mDelegate.getPageCellIndexBack(
                    layout, maximumPageSize, anchorIndex, anchorStart);
        }
    }
}
