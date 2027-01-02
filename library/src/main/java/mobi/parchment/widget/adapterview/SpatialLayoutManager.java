// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;

/** Owns the finite viewport, recycling and anchors for collections placed in two dimensions. */
abstract class SpatialLayoutManager<I extends SpatialIndex> extends ListLayoutManager
        implements SpatialLayout, ItemAspectRatios {
    final AbstractAdapterView<?, View> mHost;
    int mContentWidth;
    private boolean mReflowRequested = true;
    private long mScrollY;
    private int mGapPosition = INVALID_POSITION;
    private int mGapOffset;
    private I mIndex;

    SpatialLayoutManager(
            final AbstractAdapterView<?, View> host,
            final OnSelectedListener listener,
            final AdapterViewManager recycler,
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
        if (spacing < 0) throw new IllegalArgumentException("Cell spacing must be nonnegative");
        mHost = host;
    }

    final void requestReflow() {
        mReflowRequested = true;
        mHost.requestLayout();
    }

    @Override
    protected boolean usesSpatialPlacement() {
        return true;
    }

    @Override
    protected boolean usesStandardLinearExtentIndex() {
        return false;
    }

    @Override
    protected boolean supportsTabFocusNavigation() {
        return false;
    }

    @Override
    protected int mediaDimension(final int position, final boolean width) {
        return width
                ? getChildWidthMeasureSpecSize(position)
                : getChildHeightMeasureSpecSize(position);
    }

    @Override
    public void measure(final ViewGroup parent, final int widthSpec, final int heightSpec) {
        final int width =
                Math.max(
                        0,
                        View.MeasureSpec.getSize(widthSpec)
                                - getStartBreadthPadding()
                                - getEndBreadthPadding());
        if (mContentWidth != width || mReflowRequested) {
            beginGridReflow();
            mReflowRequested = false;
            mContentWidth = width;
            invalidatePixelIndex();
            endGridReflow();
        } else if (!isPassive() && (!mCells.isEmpty() || mGapPosition != INVALID_POSITION)) {
            final int height = View.MeasureSpec.getSize(heightSpec);
            final int previous = getScrollDirectionManager().getViewGroupLaidOutSize(parent);
            if (height != previous) resizeViewport(height);
        }
        super.measure(parent, widthSpec, heightSpec);
    }

    void resizeViewport(final int height) {}

    @Override
    public int measureBreadth(final ViewGroup parent, final int breadthSpec) {
        return View.MeasureSpec.getSize(breadthSpec);
    }

    @Override
    protected void invalidatePixelIndex() {
        super.invalidatePixelIndex();
        mIndex = null;
    }

    @Override
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        if (mIndex != null) mIndex.invalidateRange(firstPosition, endPosition, structureChanged);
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

    abstract I createIndex(ItemAspectRatios ratios);

    final I index() {
        if (mIndex == null) {
            final ItemAspectRatios ratios =
                    mHost.getAdapter() instanceof ItemAspectRatios ? this : null;
            mIndex = createIndex(ratios);
        }
        return mIndex;
    }

    private I indexForPosition(final int position) {
        final I index = index();
        index.ensurePosition(position, getAdapterCount());
        return index;
    }

    @Override
    public float getItemAspectRatio(final int position) {
        final int generation = bindingGeneration();
        final ItemAspectRatios ratios = (ItemAspectRatios) mHost.getAdapter();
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
        final long anchorY = scrollForAnchor(anchor, anchorOffset, count);
        final SpatialIndex index = index();
        final long previous = boundedScroll(index, anchorY, viewport, count);
        mScrollY = boundedScroll(index, previous - displacement, viewport, count);
        final int applied = (int) (previous - mScrollY);
        final float renderOffset = renderOffsetForAdmission(displacement, applied);
        final long baseStart =
                mHost.getClipToPadding() ? mScrollY : mScrollY - getStartSizePadding();
        final long baseEnd =
                mHost.getClipToPadding()
                        ? mScrollY + viewport
                        : mScrollY + viewport + getEndSizePadding();
        final long pad =
                renderOffset == 0f ? 0L : Math.max(1L, (long) Math.ceil(Math.abs(renderOffset)));
        final long start = renderOffset > 0f ? baseStart - pad : baseStart;
        final long end = renderOffset < 0f ? baseEnd + pad : baseEnd;
        final int visible = index.collectVisible(start, end, count);
        if (visible == 0) {
            mGapPosition = index.gapAnchor(mScrollY, count);
            mGapOffset = (int) (index.top(mGapPosition) - mScrollY + getStartSizePadding());
        }
        checkBindingGeneration(generation);
        reconcile(index, visible, applied, viewportSize, generation);
        return applied;
    }

    long scrollForAnchor(final int anchor, final int offset, final int count) {
        final int position = Math.max(0, Math.min(count - 1, anchor));
        final SpatialIndex index = indexForPosition(position);
        return index.top(position) + getStartSizePadding() - offset;
    }

    private float renderOffsetForAdmission(final int displacement, final int applied) {
        if (displacement != 0 && applied != displacement) return 0f;
        return mHost.mFramePipeline.stagedRenderOffsetForAdmission();
    }

    private static long boundedScroll(
            final SpatialIndex index, final long target, final int viewport, final int count) {
        final long start = Math.max(0L, target);
        index.ensureThrough(start + viewport, count);
        if (index.packedCount() < count) return start;
        return Math.min(start, Math.max(0L, index.knownHeight() - viewport));
    }

    private void removeAllItems() {
        while (!mCells.isEmpty()) detachViewportView(mCells.remove(mCells.size() - 1));
    }

    private void reconcile(
            final SpatialIndex index,
            final int visible,
            final int appliedDisplacement,
            final int viewportEnd,
            final int generation) {
        final int firstVisible = visible > 0 ? index.visiblePosition(0) : INVALID_POSITION;
        final int lastVisible = visible > 0 ? index.visiblePosition(visible - 1) : INVALID_POSITION;
        syncBoundCacheViewportRange(firstVisible, lastVisible, appliedDisplacement, viewportEnd);
        final int direction = boundCacheScrollDirection(appliedDisplacement);
        if (direction >= 0) {
            int next = 0;
            int child = 0;
            while (child < mCells.size()) {
                final View view = mCells.get(child);
                final int position = getPosition(view);
                while (next < visible && index.visiblePosition(next) < position) next++;
                if (next < visible && index.visiblePosition(next) == position) {
                    child++;
                    continue;
                }
                mCells.remove(child);
                detachViewportView(view);
                checkBindingGeneration(generation);
            }
        } else {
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
        }
        for (int child = 0; child < visible; child++) {
            final int position = index.visiblePosition(child);
            final boolean existing =
                    child < mCells.size() && getPosition(mCells.get(child)) == position;
            final View view =
                    existing ? mCells.get(child) : attachItem(position, child, generation);
            final int top = (int) (index.top(position) - mScrollY + getStartSizePadding());
            final int left = getStartBreadthPadding() + physicalLeft(index, position);
            final int width = view.getMeasuredWidth();
            final int height = view.getMeasuredHeight();
            if (existing
                    && !view.isLayoutRequested()
                    && view.isLaidOut()
                    && view.getWidth() == width
                    && view.getHeight() == height) {
                getScrollDirectionManager()
                        .offsetView(view, left - view.getLeft(), top - view.getTop());
            } else {
                view.layout(left, top, left + width, top + height);
            }
            view.setSelected(isViewSelected(position));
            checkBindingGeneration(generation);
        }
    }

    private View attachItem(final int position, final int child, final int generation) {
        final int width = getChildWidthMeasureSpec(position);
        final int height = getChildHeightMeasureSpec(position);
        final boolean exact = AdapterViewManager.usesExactItemDimensions(mAdapterViewManager);
        final View view;
        if (exact && mHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
            view = mAdapterViewManager.getView(mHost, position, width, height, true);
        } else {
            view = mAdapterViewManager.getView(mHost, position, width, height);
        }
        mCells.add(child, view);
        attachViewportView(view, position, child);
        checkBindingGeneration(generation);
        if (exact) {
            mAdapterViewManager.measureAfterAttachment(view, width, height);
            checkBindingGeneration(generation);
        }
        return view;
    }

    int physicalLeft(final SpatialIndex index, final int position) {
        return index.left(position);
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
        return mContentWidth == 0 ? 0 : indexForPosition(position).width(position);
    }

    @Override
    protected int getChildHeightMeasureSpecSize(final int position) {
        if (mContentWidth == 0) return 0;
        final SpatialIndex index = indexForPosition(position);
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
        final SpatialIndex index = index();
        final int viewport = getSizeInsidePadding(mHost);
        return index.packedCount() < getAdapterCount() || index.knownHeight() > mScrollY + viewport;
    }

    @Override
    int getRemainingDragHeadroomPx(final int physicalDirection) {
        if (!supportsSubpixelCanvasTranslation()
                || mCells.isEmpty()
                || physicalDirection == 0
                || !hasAScrollTarget()) {
            return 0;
        }
        if (physicalDirection > 0) {
            return mScrollY <= 0L ? 0 : (int) Math.min(Integer.MAX_VALUE, mScrollY);
        }
        final SpatialIndex index = mIndex;
        if (index == null) {
            return 0;
        }
        final int count = getAdapterCount();
        if (index.packedCount() < count) {
            return Integer.MAX_VALUE;
        }
        final int viewport = getSizeInsidePadding(mHost);
        final long remaining = index.knownHeight() - viewport - mScrollY;
        return remaining <= 0L ? 0 : (int) Math.min(Integer.MAX_VALUE, remaining);
    }

    @Override
    long exactScrollOffset() {
        return mScrollY;
    }

    @Override
    public boolean hasAScrollTarget() {
        return getAdapterCount() > 0 && mContentWidth > 0 && getSizeInsidePadding(mHost) > 0;
    }

    @Override
    int adjacentFocusScrollDelta(final ViewGroup parent, final int position) {
        if (!hasAScrollTarget() || isPositionDrawn(position)) return 0;
        final int viewport = getSizeInsidePadding(parent);
        if (viewport <= 0) return 0;
        try {
            final int destinationPosition = clampToAdapter(position);
            final SpatialIndex index = indexForPosition(destinationPosition);
            final long top = index.top(destinationPosition);
            final long bottom = index.bottom(destinationPosition);
            final long desiredScroll;
            if (top < mScrollY) {
                desiredScroll = top;
            } else if (bottom > mScrollY + viewport) {
                desiredScroll = bottom - viewport;
            } else {
                return 0;
            }
            final long bounded = boundedScroll(index, desiredScroll, viewport, getAdapterCount());
            return boundedDistance(mScrollY - bounded);
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return 0;
        }
    }

    @Override
    public int getScrollToPositionDistance(final ViewGroup parent, final int position) {
        if (!hasAScrollTarget()) return 0;
        final int viewport = getSizeInsidePadding(parent);
        try {
            final int destinationPosition = clampToAdapter(position);
            final SpatialIndex index = indexForPosition(destinationPosition);
            final long top = index.top(destinationPosition);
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
    protected int estimateAverageItemExtent() {
        if (mIndex != null && mIndex.packedCount() > 0 && mIndex.knownHeight() > 0L) {
            return (int)
                    Math.max(
                            1L,
                            Math.min(
                                    Integer.MAX_VALUE,
                                    Math.round(
                                            (double) mIndex.knownHeight()
                                                    / (double) mIndex.packedCount())));
        }
        return super.estimateAverageItemExtent();
    }

    @Override
    protected int leadingEdgeRemainingPx(final int adapterScrollDirection) {
        return 0;
    }

    @Override
    protected boolean resolvePixelRange(
            final long startDeltaPx,
            final long endDeltaPx,
            final int viewportSize,
            final int[] outFirstLast) {
        final int count = getAdapterCount();
        if (count <= 0 || mContentWidth <= 0 || endDeltaPx < startDeltaPx) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        try {
            final SpatialIndex geometry = index();
            final long span = Math.max(1L, endDeltaPx - startDeltaPx);
            long qStart = mScrollY + startDeltaPx;
            long qEnd = mScrollY + endDeltaPx;
            if (qEnd <= 0L) {
                qStart = 0L;
                qEnd = span;
            } else if (qStart < 0L) {
                qStart = 0L;
            }
            geometry.ensureThrough(qEnd, count);
            if (geometry.packedCount() >= count
                    && geometry.knownHeight() > 0L
                    && qStart >= geometry.knownHeight()) {
                qEnd = geometry.knownHeight();
                qStart = Math.max(0L, qEnd - span);
            }
            final int visible = geometry.collectVisible(qStart, qEnd, count);
            if (visible <= 0) {
                outFirstLast[0] = INVALID_POSITION;
                outFirstLast[1] = INVALID_POSITION;
                return false;
            }
            final int first = geometry.visiblePosition(0);
            final int last = geometry.visiblePosition(visible - 1);
            if (first < 0 || last < first) {
                outFirstLast[0] = INVALID_POSITION;
                outFirstLast[1] = INVALID_POSITION;
                return false;
            }
            outFirstLast[0] = Math.max(0, Math.min(count - 1, first));
            outFirstLast[1] = Math.max(outFirstLast[0], Math.min(count - 1, last));
            return true;
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
    }

    @Override
    protected boolean usesViewportTiles() {
        return true;
    }

    @Override
    protected int upcomingPosition(final int displacement, final int end, final int previous) {
        final boolean forward = displacement < 0;
        final long edge = forward ? mScrollY + getSizeInsidePadding(mHost) : mScrollY;
        final long low = forward ? edge : edge - displacement;
        final long high = forward ? edge - displacement : edge;
        try {
            final SpatialIndex geometry = index();
            final int count = geometry.collectVisible(low, high, getAdapterCount());
            long nearest = Long.MAX_VALUE;
            int result = INVALID_POSITION;
            for (int i = 0; i < count; i++) {
                final int position = geometry.visiblePosition(i);
                if (position == previous || getViewForPosition(position) != null) continue;
                final long gap =
                        forward ? geometry.top(position) - edge : edge - geometry.bottom(position);
                if (gap >= 0 && gap < nearest) {
                    nearest = gap;
                    result = position;
                }
            }
            return result;
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return INVALID_POSITION;
        }
    }

    @Override
    protected int findAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction) {
        final long boundary = displacement < 0 ? mScrollY + getSizeInsidePadding(mHost) : mScrollY;
        final long start = displacement < 0 ? boundary : boundary - displacement;
        final long end = displacement < 0 ? boundary - displacement : boundary;
        final SpatialIndex index = index();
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
    protected long getCollectionLine(final int position) {
        if (getAdapterCount() == 0 || mContentWidth == 0) return 0;
        final SpatialIndex index = index();
        if (position < getAdapterCount()) return indexForPosition(position).row(position);
        return index.packedCount() == getAdapterCount() ? index.knownRowCount() : -1;
    }

    @Override
    protected void getItemBoundsInCell(final int position, final Rect bounds) {
        final int lane = indexForPosition(position).lane(position);
        bounds.set(lane, 0, lane + 1, 1);
    }

    @Override
    public int neighbor(final int source, final int direction) {
        if (mContentWidth == 0 || source < 0 || source >= getAdapterCount())
            return INVALID_POSITION;
        try {
            return enabledNeighbor(indexForPosition(source), source, direction);
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            return INVALID_POSITION;
        }
    }

    abstract int enabledNeighbor(I index, int source, int direction);

    final boolean enabled(final int position) {
        final Adapter adapter = mHost.getAdapter();
        final int generation = bindingGeneration();
        final boolean enabled =
                !(adapter instanceof ListAdapter) || ((ListAdapter) adapter).isEnabled(position);
        checkBindingGeneration(generation);
        return enabled;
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
