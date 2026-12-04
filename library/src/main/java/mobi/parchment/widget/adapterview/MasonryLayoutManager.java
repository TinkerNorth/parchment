// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;

/** Internal layout engine for a finite collection with independently advancing columns. */
public final class MasonryLayoutManager extends ListLayoutManager
        implements SpatialLayout, MasonryItemAspectRatios {
    private final AbstractAdapterView<?, View> mHost;
    private int mLaneCount;
    private int mMeasuredLanes;
    private int mContentWidth;
    private long mScrollY;
    private int mGapPosition = INVALID_POSITION;
    private int mGapOffset;
    private MasonryIndex mIndex;

    public MasonryLayoutManager(
            final AbstractAdapterView<?, View> host,
            final OnSelectedListener listener,
            final AdapterViewManager recycler,
            final int lanes,
            final int spacing) {
        super(
                host,
                listener,
                recycler,
                new LayoutManagerAttributes(
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.onScreen,
                        true,
                        spacing,
                        false,
                        false,
                        true));
        if (spacing < 0) throw new IllegalArgumentException("Masonry spacing must be nonnegative");
        mHost = host;
        mLaneCount = checkedLanes(lanes);
    }

    private static int checkedLanes(final int count) {
        if (count < 1) throw new IllegalArgumentException("Masonry lane count must be positive");
        return count;
    }

    public int getLaneCount() {
        return mLaneCount;
    }

    public void setFixedLaneCount(final int lanes) {
        if (mLaneCount == lanes) return;
        mLaneCount = checkedLanes(lanes);
        mHost.requestLayout();
    }

    @Override
    public void measure(final ViewGroup parent, final int widthSpec, final int heightSpec) {
        final int width =
                Math.max(
                        0,
                        View.MeasureSpec.getSize(widthSpec)
                                - getStartBreadthPadding()
                                - getEndBreadthPadding());
        if (mContentWidth != width || mMeasuredLanes != mLaneCount) {
            beginGridReflow();
            mMeasuredLanes = mLaneCount;
            mContentWidth = width;
            invalidatePixelIndex();
            endGridReflow();
        }
        super.measure(parent, widthSpec, heightSpec);
    }

    @Override
    public int measureBreadth(final ViewGroup parent, final int breadthSpec) {
        return View.MeasureSpec.getSize(breadthSpec);
    }

    @Override
    protected void invalidatePixelIndex() {
        mIndex = null;
    }

    @Override
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        if (mIndex != null) mIndex.invalidateFrom(firstPosition);
        return true;
    }

    @Override
    protected boolean hasVariableCellMembership() {
        return true;
    }

    @Override
    protected boolean savesItemPositionAnchor() {
        return true;
    }

    private MasonryIndex index() {
        if (mIndex == null) {
            final Adapter adapter = mHost.getAdapter();
            final MasonryItemAspectRatios ratios =
                    adapter instanceof MasonryItemAspectRatios ? this : null;
            mIndex =
                    new MasonryIndex(
                            ratios, mContentWidth, mLaneCount, getCellSpacing(), getCellSpacing());
        }
        return mIndex;
    }

    @Override
    public float getItemAspectRatio(final int position) {
        final int generation = bindingGeneration();
        final MasonryItemAspectRatios ratios = (MasonryItemAspectRatios) mHost.getAdapter();
        final float ratio = ratios.getItemAspectRatio(position);
        checkBindingGeneration(generation);
        return ratio;
    }

    @Override
    public int gapAnchorPosition() {
        return mGapPosition;
    }

    @Override
    public int gapAnchorOffset() {
        return mGapOffset;
    }

    @Override
    public int placeWindow(
            final int anchor,
            final int anchorOffset,
            final int displacement,
            final int viewportSize) {
        final int viewport =
                Math.max(0, viewportSize - getStartSizePadding() - getEndSizePadding());
        final int count = getAdapterCount();
        mGapPosition = INVALID_POSITION;
        if (count == 0 || viewport == 0 || mContentWidth == 0) {
            removeAllItems();
            mScrollY = 0;
            return 0;
        }
        final int generation = bindingGeneration();
        final MasonryIndex index = index();
        final int position = Math.max(0, Math.min(count - 1, anchor));
        final long anchorY = index.top(position) + getStartSizePadding() - anchorOffset;
        final long previous = boundedScroll(index, anchorY, viewport, count);
        mScrollY = boundedScroll(index, previous - displacement, viewport, count);
        final long start = mHost.getClipToPadding() ? mScrollY : mScrollY - getStartSizePadding();
        final long end =
                mHost.getClipToPadding()
                        ? mScrollY + viewport
                        : mScrollY + viewport + getEndSizePadding();
        final int visible = index.collectVisible(start, end, count);
        if (visible == 0) {
            final int row = index.rowNear(0, mScrollY, count);
            mGapPosition = index.positionInLane(0, row, count);
            mGapOffset = (int) (index.top(mGapPosition) - mScrollY + getStartSizePadding());
        }
        checkBindingGeneration(generation);
        reconcile(index, visible, generation);
        return (int) (previous - mScrollY);
    }

    private static long boundedScroll(
            final MasonryIndex index, final long target, final int viewport, final int count) {
        final long start = Math.max(0L, target);
        index.ensureThrough(start + viewport, count);
        if (index.packedCount() < count) return start;
        return Math.min(start, Math.max(0L, index.knownHeight() - viewport));
    }

    private void removeAllItems() {
        while (!mCells.isEmpty()) detachViewportView(mCells.remove(mCells.size() - 1));
    }

    private void reconcile(final MasonryIndex index, final int visible, final int generation) {
        int next = visible - 1;
        for (int child = mCells.size() - 1; child >= 0; child--) {
            final View view = mCells.get(child);
            final int position = getPosition(view);
            while (next >= 0 && index.visiblePosition(next) > position) next--;
            if (next >= 0 && index.visiblePosition(next) == position) continue;
            mCells.remove(child);
            detachViewportView(view);
            checkBindingGeneration(generation);
        }
        for (int child = 0; child < visible; child++) {
            final int position = index.visiblePosition(child);
            final View view;
            if (child < mCells.size() && getPosition(mCells.get(child)) == position) {
                view = mCells.get(child);
            } else {
                view = getCell(position);
                mCells.add(child, view);
                attachViewportView(view, position, child);
                checkBindingGeneration(generation);
            }
            final int top = (int) (index.top(position) - mScrollY + getStartSizePadding());
            final int left = getStartBreadthPadding() + index.left(position);
            view.layout(left, top, left + view.getMeasuredWidth(), top + view.getMeasuredHeight());
            view.setSelected(isViewSelected(position));
            checkBindingGeneration(generation);
        }
    }

    private void checkBindingGeneration(final int generation) {
        if (generation != bindingGeneration()) throw new AdapterViewManager.StaleSceneBinding();
    }

    @Override
    protected View getCell(final int position) {
        return mAdapterViewManager.getView(
                mHost,
                position,
                getChildWidthMeasureSpec(position),
                getChildHeightMeasureSpec(position));
    }

    @Override
    public void measure(final View view, final ViewGroup parent) {
        final int position = getPosition(view);
        mAdapterViewManager.measureView(
                view, getChildWidthMeasureSpec(position), getChildHeightMeasureSpec(position));
    }

    @Override
    protected int getChildWidthMeasureSpecMode() {
        return View.MeasureSpec.EXACTLY;
    }

    @Override
    protected int getChildHeightMeasureSpecMode() {
        return View.MeasureSpec.EXACTLY;
    }

    @Override
    protected int getChildWidthMeasureSpecSize(final int position) {
        return mContentWidth == 0 ? 0 : index().width(position);
    }

    @Override
    protected int getChildHeightMeasureSpecSize(final int position) {
        if (mContentWidth == 0) return 0;
        final MasonryIndex index = index();
        return (int) (index.bottom(position) - index.top(position));
    }

    @Override
    public boolean isPositionDrawn(final int position) {
        return getViewForPosition(position) != null;
    }

    @Override
    boolean canScrollForInput(final int direction) {
        if (direction == 0 || !hasAScrollTarget()) return false;
        if (direction < 0) return mScrollY > 0;
        final MasonryIndex index = index();
        final int viewport = getSizeInsidePadding(mHost);
        return index.packedCount() < getAdapterCount() || index.knownHeight() > mScrollY + viewport;
    }

    @Override
    public boolean hasAScrollTarget() {
        return getAdapterCount() > 0 && mContentWidth > 0 && getSizeInsidePadding(mHost) > 0;
    }

    @Override
    public int getScrollToPositionDistance(final ViewGroup parent, final int position) {
        if (!hasAScrollTarget()) return 0;
        final MasonryIndex index = index();
        final int viewport = getSizeInsidePadding(parent);
        try {
            final long top = index.top(clampToAdapter(position));
            final long destination = boundedScroll(index, top, viewport, getAdapterCount());
            return boundedDistance(mScrollY - destination);
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return 0;
        }
    }

    private static int boundedDistance(final long distance) {
        return (int) Math.max(-Integer.MAX_VALUE, Math.min(Integer.MAX_VALUE, distance));
    }

    @Override
    public int getSeekDistance(final ViewGroup parent, final int position) {
        return getScrollToPositionDistance(parent, position);
    }

    @Override
    public int getSeekStepLimit(final ViewGroup parent, final int position) {
        return getScrollToPositionDistance(parent, position);
    }

    @Override
    protected boolean usesViewportTiles() {
        return true;
    }

    @Override
    protected int findAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction) {
        final long boundary = displacement < 0 ? mScrollY + getSizeInsidePadding(mHost) : mScrollY;
        final long start = displacement < 0 ? boundary : boundary - displacement;
        final long end = displacement < 0 ? boundary - displacement : boundary;
        final MasonryIndex index = index();
        final int count;
        try {
            count = index.collectVisible(start, end, getAdapterCount());
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return INVALID_POSITION;
        }
        for (int offset = 0; offset < count; offset++) {
            final int position =
                    index.visiblePosition(displacement < 0 ? offset : count - 1 - offset);
            if (position != eviction && !isPositionDrawn(position)) return position;
        }
        return INVALID_POSITION;
    }

    @Override
    protected int getCollectionBreadth() {
        return mContentWidth > 0 ? index().columnCount() : mLaneCount;
    }

    @Override
    protected long getCollectionLine(final int position) {
        if (getAdapterCount() == 0 || mContentWidth == 0) return 0;
        final MasonryIndex index = index();
        if (position < getAdapterCount()) return index.row(position);
        return index.packedCount() == getAdapterCount() ? index.knownRowCount() : -1;
    }

    @Override
    protected void getItemBoundsInCell(final int position, final Rect bounds) {
        final int lane = index().lane(position);
        bounds.set(lane, 0, lane + 1, 1);
    }

    @Override
    public int neighbor(final int source, final int direction) {
        if (mContentWidth == 0 || source < 0 || source >= getAdapterCount())
            return INVALID_POSITION;
        try {
            return enabledNeighbor(source, direction);
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return INVALID_POSITION;
        }
    }

    private int enabledNeighbor(final int source, final int direction) {
        final MasonryIndex index = index();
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

    private boolean enabled(final int position) {
        final Adapter adapter = mHost.getAdapter();
        return !(adapter instanceof ListAdapter) || ((ListAdapter) adapter).isEnabled(position);
    }

    private double estimatedContentHeight() {
        if (mIndex == null || mIndex.packedCount() == 0) return 0;
        return (double) mIndex.knownHeight() * getAdapterCount() / mIndex.packedCount();
    }

    @Override
    public float getScrollBarRange() {
        return (float) Math.min(Integer.MAX_VALUE, estimatedContentHeight());
    }

    private double scrollBarScale() {
        return Math.min(1, Integer.MAX_VALUE / Math.max(1, estimatedContentHeight()));
    }

    @Override
    public float getScrollBarOffset() {
        return (float) (mScrollY * scrollBarScale());
    }

    @Override
    public float getScrollBarExtent() {
        final double extent = Math.min(getSizeInsidePadding(mHost), estimatedContentHeight());
        return (float) (extent * scrollBarScale());
    }
}
