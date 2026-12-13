// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;

/** Internal layout engine for a vertically scrolling grid of justified rows. */
public final class JustifiedLayoutManager extends SpatialLayoutManager<JustifiedIndex> {
    private int mTargetHeight;

    /**
     * Creates a justified-row layout manager.
     *
     * @param host collection host view
     * @param listener selection listener
     * @param recycler view binding and recycling coordinator
     * @param targetHeight positive target row height in pixels
     * @param spacing inter-item spacing in pixels
     */
    public JustifiedLayoutManager(
            final AbstractAdapterView<?, View> host,
            final OnSelectedListener listener,
            final AdapterViewManager recycler,
            final int targetHeight,
            final int spacing) {
        super(host, listener, recycler, spacing);
        mTargetHeight = checkedHeight(targetHeight);
    }

    private static int checkedHeight(final int height) {
        if (height < 1) throw new IllegalArgumentException("Target row height must be positive");
        return height;
    }

    /**
     * Returns the configured target row height in pixels.
     *
     * @return target row height in pixels
     */
    public int getTargetRowHeight() {
        return mTargetHeight;
    }

    /**
     * Sets a positive target row height and requests reflow.
     *
     * @param height positive target row height in pixels
     */
    public void setTargetRowHeight(final int height) {
        if (height == mTargetHeight) return;
        mTargetHeight = checkedHeight(height);
        requestReflow();
    }

    @Override
    JustifiedIndex createIndex(final ItemAspectRatios ratios) {
        return new JustifiedIndex(ratios, mContentWidth, mTargetHeight, getCellSpacing());
    }

    @Override
    int physicalLeft(final SpatialIndex index, final int position) {
        final int leading = index.left(position);
        return isRightToLeft() ? mContentWidth - leading - index.width(position) : leading;
    }

    private boolean isRightToLeft() {
        return mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    @Override
    protected int getCollectionBreadth() {
        final JustifiedIndex index = index();
        return index.packedCount() == getAdapterCount() ? index.columnCount() : -1;
    }

    @Override
    int enabledNeighbor(final JustifiedIndex index, final int source, final int direction) {
        final int row = index.row(source);
        if (direction == View.FOCUS_DOWN || direction == View.FOCUS_UP) {
            final int step = direction == View.FOCUS_DOWN ? 1 : -1;
            return neighborAcrossRows(index, source, row, step);
        }
        final boolean forward = (direction == View.FOCUS_RIGHT) != isRightToLeft();
        return neighborWithinRow(index, source, row, forward);
    }

    private int neighborWithinRow(
            final JustifiedIndex index, final int source, final int row, final boolean forward) {
        final int count = getAdapterCount();
        final int first = index.firstInRow(row, count);
        final int end = index.endOfRow(row, count);
        final int step = forward ? 1 : -1;
        for (int next = source + step; next >= first && next < end; next += step) {
            if (enabled(next)) return next;
        }
        return INVALID_POSITION;
    }

    private int neighborAcrossRows(
            final JustifiedIndex index, final int source, final int row, final int step) {
        final long center = doubledCenter(index, source);
        final int count = getAdapterCount();
        for (int next = row + step; next >= 0 && next < count; next += step) {
            final int first = index.firstInRow(next, count);
            if (first == INVALID_POSITION) break;
            final int end = index.endOfRow(next, count);
            final int nearest = nearestEnabled(index, center, first, end);
            if (nearest != INVALID_POSITION) return nearest;
        }
        return INVALID_POSITION;
    }

    private int nearestEnabled(
            final JustifiedIndex index, final long center, final int first, final int end) {
        int best = INVALID_POSITION;
        long bestDistance = Long.MAX_VALUE;
        for (int position = first; position < end; position++) {
            if (!enabled(position)) continue;
            final long distance = Math.abs(center - doubledCenter(index, position));
            if (distance < bestDistance) {
                best = position;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static long doubledCenter(final JustifiedIndex index, final int position) {
        return 2L * index.left(position) + index.width(position);
    }
}
