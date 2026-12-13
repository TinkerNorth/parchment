// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.snapposition;

import android.view.View;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.Move;
import mobi.parchment.widget.adapterview.ScrollDirectionManager;

/**
 * Strategy computing snap alignment targets, draw limits, and settle distances for layout cells.
 *
 * @param <Cell> layout cell type managed by the host
 */
public interface SnapPositionInterface<Cell> {

    /**
     * Returns the forward overdraw limit for the trailing cell.
     *
     * @param layoutManager active layout manager
     * @param cells currently laid-out cells
     * @param size padded viewport size in pixels
     * @param cell reference trailing cell
     * @return forward draw limit coordinate in pixels
     */
    public int getDrawLimitMoveForwardOverDrawAdjust(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell);

    /**
     * Returns the backward overdraw limit for the leading cell.
     *
     * @param layoutManager active layout manager
     * @param cells currently laid-out cells
     * @param size padded viewport size in pixels
     * @param cell reference leading cell
     * @return backward draw limit coordinate in pixels
     */
    public int getDrawLimitMoveBackwardOverDrawAdjust(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell);

    /**
     * Returns the unsigned pixel distance between a cell and its snap target.
     *
     * @param layoutManager active layout manager
     * @param size padded viewport size in pixels
     * @param cell candidate cell
     * @return nonnegative distance in pixels
     */
    public int getCellDistanceFromSnapPosition(
            final LayoutManager<Cell> layoutManager, final int size, final Cell cell);

    /**
     * Returns the unsigned settle distance for a cell after applying content bounds.
     *
     * @param layoutManager active layout manager
     * @param cells currently laid-out cells
     * @param size padded viewport size in pixels
     * @param cell candidate cell
     * @return nonnegative settle distance in pixels
     */
    public int getCellSettleDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell);

    /**
     * Returns the signed pixel translation needed to snap a cell into place.
     *
     * @param layoutManager active layout manager
     * @param cells currently laid-out cells
     * @param size padded viewport size in pixels
     * @param cell target cell
     * @return signed translation in pixels
     */
    public int getSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager,
            final List<Cell> cells,
            final int size,
            final Cell cell);

    /** Sentinel indicating content does not fit wholly inside the viewport. */
    int NO_FITTED_CONTENT = -1;

    /**
     * Returns the total content size when all adapter items are drawn and fit inside the viewport.
     *
     * @param layout active layout manager
     * @param cells currently laid-out cells
     * @param size padded viewport size in pixels
     * @return fitted content size in pixels, or {@link #NO_FITTED_CONTENT}
     */
    default int getFittedContentSize(
            final LayoutManager<Cell> layout, final List<Cell> cells, final int size) {
        return NO_FITTED_CONTENT;
    }

    /**
     * Returns the unsigned settle distance using a precomputed fitted content size.
     *
     * @param layout active layout manager
     * @param cells currently laid-out cells
     * @param size padded viewport size in pixels
     * @param cell candidate cell
     * @param fittedContentSize precomputed fitted content size, or {@link #NO_FITTED_CONTENT}
     * @return nonnegative settle distance in pixels
     */
    default int getCellSettleDistance(
            final LayoutManager<Cell> layout,
            final List<Cell> cells,
            final int size,
            final Cell cell,
            final int fittedContentSize) {
        return getCellSettleDistance(layout, cells, size, cell);
    }

    /**
     * Returns the signed snap translation using a precomputed fitted content size.
     *
     * @param layout active layout manager
     * @param cells currently laid-out cells
     * @param size padded viewport size in pixels
     * @param cell target cell
     * @param fittedContentSize precomputed fitted content size, or {@link #NO_FITTED_CONTENT}
     * @return signed translation in pixels
     */
    default int getSnapToPixelDistance(
            final LayoutManager<Cell> layout,
            final List<Cell> cells,
            final int size,
            final Cell cell,
            final int fittedContentSize) {
        return getSnapToPixelDistance(layout, cells, size, cell);
    }

    /**
     * Returns the signed pixel translation to align a cell without clamping to content edges.
     *
     * @param layoutManager active layout manager
     * @param size padded viewport size in pixels
     * @param cell target cell
     * @return signed translation in pixels
     */
    public int getUnboundedSnapToPixelDistance(
            final LayoutManager<Cell> layoutManager, final int size, final Cell cell);

    /**
     * Returns whether {@link #getRedrawOffset} inspects {@code incomingView}.
     *
     * @return {@code true} when {@code getRedrawOffset} requires the incoming view, {@code false}
     *     otherwise.
     */
    default boolean needsIncomingViewForRedrawOffset() {
        return true;
    }

    /**
     * Returns the anchor coordinate for an incoming view replacing an outgoing view.
     *
     * @param scrollDirectionManager orientation helper
     * @param incomingView replacement view
     * @param outgoingView previously positioned view
     * @return leading edge coordinate for the incoming view in pixels
     */
    public int getRedrawOffset(
            final ScrollDirectionManager scrollDirectionManager,
            final View incomingView,
            final View outgoingView);

    /**
     * Returns the target leading edge coordinate for a cell of the given size.
     *
     * @param layoutManager active layout manager
     * @param size padded viewport size in pixels
     * @param cellSize extent of the cell along the scroll axis in pixels
     * @param move scroll direction context
     * @return target leading coordinate in pixels
     */
    public int getAbsoluteSnapPosition(
            final LayoutManager<Cell> layoutManager,
            final int size,
            final int cellSize,
            final Move move);
}
