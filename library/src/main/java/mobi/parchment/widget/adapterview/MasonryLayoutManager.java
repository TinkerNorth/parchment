// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;

/** Internal layout engine for a finite collection with independently advancing columns. */
public final class MasonryLayoutManager extends SpatialLayoutManager<MasonryIndex>
        implements MasonryItemAspectRatios {
    private int mLaneCount;
    private int mReflowPosition = INVALID_POSITION;
    private int mReflowStart;
    private int mReflowGeneration;

    /**
     * Creates a masonry column layout manager.
     *
     * @param host collection host view
     * @param listener selection listener
     * @param recycler view binding and recycling coordinator
     * @param lanes positive number of columns
     * @param spacing inter-item spacing in pixels
     */
    public MasonryLayoutManager(
            final AbstractAdapterView<?, View> host,
            final OnSelectedListener listener,
            final AdapterViewManager recycler,
            final int lanes,
            final int spacing) {
        super(host, listener, recycler, spacing);
        mLaneCount = checkedLanes(lanes);
    }

    private static int checkedLanes(final int count) {
        if (count < 1) throw new IllegalArgumentException("Masonry lane count must be positive");
        return count;
    }

    /**
     * Returns the configured number of columns.
     *
     * @return positive column count
     */
    public int getLaneCount() {
        return mLaneCount;
    }

    /**
     * Sets a positive column count and requests reflow.
     *
     * @param lanes positive number of columns
     */
    public void setFixedLaneCount(final int lanes) {
        if (mLaneCount == lanes) return;
        mLaneCount = checkedLanes(lanes);
        requestReflow();
    }

    @Override
    void resizeViewport(final int height) {
        final int viewport = height - getStartSizePadding() - getEndSizePadding();
        if (viewport <= 0 || mCells.isEmpty()) {
            beginGridReflow();
            endGridReflow();
            return;
        }
        if (mHost.getFocusedChild() != null) {
            discardReflowAnchor();
            return;
        }
        final View first = mCells.get(0);
        rememberReflowAnchor(getPosition(first), getCellStart(first));
    }

    @Override
    void rememberReflowAnchor(final int position, final int offset) {
        if (hasReflowAnchor()) return;
        mReflowPosition = position;
        mReflowStart = offset;
        mReflowGeneration = bindingGeneration();
    }

    private boolean hasReflowAnchor() {
        return mReflowPosition != INVALID_POSITION && mReflowGeneration == bindingGeneration();
    }

    @Override
    long scrollForAnchor(final int position, final int offset, final int count) {
        if (hasReflowAnchor()) {
            return super.scrollForAnchor(mReflowPosition, mReflowStart, count);
        }
        return super.scrollForAnchor(position, offset, count);
    }

    @Override
    void discardReflowAnchor() {
        mReflowPosition = INVALID_POSITION;
    }

    @Override
    MasonryIndex createIndex(final ItemAspectRatios ratios) {
        return new MasonryIndex(
                ratios, mContentWidth, mLaneCount, getCellSpacing(), getCellSpacing());
    }

    @Override
    protected int getCollectionBreadth() {
        return mContentWidth > 0 ? index().columnCount() : mLaneCount;
    }

    @Override
    int enabledNeighbor(final MasonryIndex index, final int source, final int direction) {
        final int lane = index.lane(source);
        final int row = index.row(source);
        final int count = getAdapterCount();
        if (direction == View.FOCUS_DOWN || direction == View.FOCUS_UP) {
            final int step = direction == View.FOCUS_DOWN ? 1 : -1;
            return enabledInLane(index, lane, row + step, step, count);
        }
        final int step = direction == View.FOCUS_RIGHT ? 1 : -1;
        final long center = (index.top(source) + index.bottom(source)) / 2;
        for (int next = lane + step; next >= 0 && next < index.columnCount(); next += step) {
            final int adjacentRow = index.rowNear(next, center, count);
            final int candidate = index.positionInLane(next, adjacentRow, count);
            if (candidate == INVALID_POSITION) continue;
            if (enabled(candidate)) return candidate;
            final int above = enabledInLane(index, next, adjacentRow - 1, -1, count);
            final int below = enabledInLane(index, next, adjacentRow + 1, 1, count);
            if (above == INVALID_POSITION && below == INVALID_POSITION) continue;
            if (above == INVALID_POSITION) return below;
            if (below == INVALID_POSITION) return above;
            return center - index.bottom(above) <= index.top(below) - center ? above : below;
        }
        return INVALID_POSITION;
    }

    private int enabledInLane(
            final MasonryIndex index,
            final int lane,
            final int firstRow,
            final int step,
            final int count) {
        for (int row = firstRow; row >= 0 && row < count; row += step) {
            final int position = index.positionInLane(lane, row, count);
            if (position == INVALID_POSITION || enabled(position)) return position;
        }
        return INVALID_POSITION;
    }

    @Override
    protected LaneCountAdjustable createLaneCountAdjuster() {
        return new MasonryLaneAdjuster(this);
    }

    private static final class MasonryLaneAdjuster implements LaneCountAdjustable {
        private final MasonryLayoutManager mLayout;

        MasonryLaneAdjuster(final MasonryLayoutManager layout) {
            mLayout = layout;
        }

        @Override
        public int getLaneCount() {
            return mLayout.getLaneCount();
        }

        @Override
        public void setFixedLaneCount(final int count) {
            mLayout.setFixedLaneCount(count);
        }
    }
}
