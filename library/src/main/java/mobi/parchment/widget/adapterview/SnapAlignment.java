// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import java.util.List;
import mobi.parchment.widget.adapterview.snapposition.ScrollWithinContentSnapPosition;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionInterface;
import mobi.parchment.widget.adapterview.snapposition.SnapPositionSelector;

/** A reading line for a list cell, grid row or pattern group. */
public final class SnapAlignment {
    private final double mViewportFraction;
    private final double mCellFraction;
    private final int mOffsetPx;

    /**
     * Places a fraction of the cell at the given fraction of the padded viewport.
     *
     * @param viewportFraction alignment point across the padded viewport in {@code [0, 1]}
     * @param cellFraction alignment point across the cell in {@code [0, 1]}
     */
    public SnapAlignment(final double viewportFraction, final double cellFraction) {
        this(viewportFraction, cellFraction, 0);
    }

    /**
     * Fractions must be between zero and one inclusive. A positive offset moves the cell toward the
     * bottom or right. On an opted-in horizontal RTL host, fractions and positive offsets run from
     * right to left. The difference between the two fractional distances is truncated toward zero
     * before applying the offset. At least one pixel of a nonempty cell stays inside a nonempty
     * viewport.
     *
     * @param viewportFraction alignment point across the padded viewport in {@code [0, 1]}
     * @param cellFraction alignment point across the cell in {@code [0, 1]}
     * @param offsetPx additional pixel offset applied after fractional alignment
     */
    public SnapAlignment(
            final double viewportFraction, final double cellFraction, final int offsetPx) {
        if (!(viewportFraction >= 0
                && viewportFraction <= 1
                && cellFraction >= 0
                && cellFraction <= 1))
            throw new IllegalArgumentException("Snap fractions must be in [0, 1]");
        mViewportFraction = viewportFraction;
        mCellFraction = cellFraction;
        mOffsetPx = offsetPx;
    }

    long start(final int size, final long extent) {
        if (size <= 0) return 0;
        final long distance = (long) (size * mViewportFraction - extent * mCellFraction);
        final long leadingLimit = extent > 0 ? 1L - extent : 0;
        final long trailingLimit = extent > 0 ? size - 1L : size;
        return Math.max(leadingLimit, Math.min(trailingLimit, distance + mOffsetPx));
    }

    <C> SnapPositionInterface<C> strategy(final boolean withinContent) {
        if (mViewportFraction == .5 && mCellFraction == .5 && mOffsetPx == 0) {
            return SnapPositionSelector.getSnapPositionInterface(
                    SnapPosition.center, withinContent);
        }
        final Position<C> position = new Position<>(this);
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
                                            ? 1 - mAlignment.mCellFraction
                                            : mAlignment.mCellFraction));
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
}
