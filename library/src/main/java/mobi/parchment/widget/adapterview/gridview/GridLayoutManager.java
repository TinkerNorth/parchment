// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.engine.GridSpanEngine;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.FoldHingeBounds;
import mobi.parchment.widget.adapterview.HingeSpanPolicy;
import mobi.parchment.widget.adapterview.LaneCountAdjustable;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

/** Layout manager for fixed, adaptive, and spanning {@link GridView} collections. */
public class GridLayoutManager extends LayoutManager<Group> {
    private static final int MAX_MEASURE_SPEC_SIZE = (1 << 30) - 1;
    private static final int MAX_POOLED_GROUPS = 16;

    private final GridLayoutManagerAttributes mGridLayoutManagerAttributes;
    private final ArrayList<Group> mGroupPool = new ArrayList<>();
    private GridLaneSizing mLaneSizing;
    private int mLaneCount;
    private int mHingeLeftLanes;
    private boolean mLaneCountChanged;
    private GridSpanSizeLookup mRequestedSpanLookup;
    private GridSpanLookupAdapter mSpanLookup;
    private GridSpanEngine mSpans;

    /**
     * Creates a grid layout manager with a fixed lane count from the supplied attributes.
     *
     * @param viewGroup host collection view
     * @param onSelectedListener callback notified when the selected position changes
     * @param adapterViewManager view binding and recycling coordinator
     * @param gridLayoutManagerAttributes grid layout configuration attributes
     */
    public GridLayoutManager(
            final ViewGroup viewGroup,
            final OnSelectedListener onSelectedListener,
            final AdapterViewManager adapterViewManager,
            final GridLayoutManagerAttributes gridLayoutManagerAttributes) {
        this(
                viewGroup,
                onSelectedListener,
                adapterViewManager,
                gridLayoutManagerAttributes,
                GridLaneSizing.fixed(gridLayoutManagerAttributes.getNumberOfViewsPerCell()));
    }

    GridLayoutManager(
            final ViewGroup viewGroup,
            final OnSelectedListener onSelectedListener,
            final AdapterViewManager adapterViewManager,
            final GridLayoutManagerAttributes gridLayoutManagerAttributes,
            final GridLaneSizing laneSizing) {
        super(viewGroup, onSelectedListener, adapterViewManager, gridLayoutManagerAttributes);
        mLaneSizing = laneSizing;
        mLaneCount = laneSizing.mFixedCount;
        mGridLayoutManagerAttributes = gridLayoutManagerAttributes;
    }

    void setSpanSizeLookup(final GridSpanSizeLookup lookup) {
        if (mRequestedSpanLookup == lookup) return;
        mRequestedSpanLookup = lookup;
        getViewGroup().requestLayout();
    }

    @Override
    protected void invalidatePixelIndex() {
        super.invalidatePixelIndex();
        // Views measure pixel bounds separately, so the engine only packs logical lanes.
        mSpans =
                mSpanLookup == null
                        ? null
                        : GridSpanEngine.withHinge(0, 0, mLaneCount, mHingeLeftLanes, mSpanLookup);
    }

    @Override
    protected void onFoldHingeBoundsChanged() {
        invalidatePixelIndex();
    }

    @Override
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        if (mSpans == null)
            return super.invalidateItemGeometry(firstPosition, endPosition, structureChanged);
        if (!structureChanged) return mSpans.invalidateChanges(firstPosition, endPosition);
        mSpans.invalidateFrom(firstPosition);
        return true;
    }

    @Override
    protected boolean usesDeferredRtlMeasurement() {
        return getClass() == GridLayoutManager.class
                && getAdapterViewManager().getClass() == AdapterViewManager.class;
    }

    @Override
    protected boolean hasVariableCellMembership() {
        return mSpanLookup != null;
    }

    void setMinLaneSize(final int minimumSize) {
        final GridLaneSizing sizing = GridLaneSizing.adaptive(minimumSize, getCellSpacing());
        if (mLaneSizing.mMinimumSize == minimumSize) return;
        mLaneSizing = sizing;
        getViewGroup().requestLayout();
    }

    @Override
    protected LaneCountAdjustable createLaneCountAdjuster() {
        return new GridLaneAdjuster(this);
    }

    void setFixedLaneCount(final int count) {
        final GridLaneSizing sizing = GridLaneSizing.fixed(count);
        if (!mLaneSizing.isAdaptive() && mLaneSizing.mFixedCount == count) return;
        mLaneSizing = sizing;
        getViewGroup().requestLayout();
    }

    @Override
    protected boolean savesItemPositionAnchor() {
        return mLaneSizing.isAdaptive()
                || mSpanLookup != null
                || mLaneCountChanged
                || mLaneSizing.mFixedCount != mLaneCount;
    }

    @Override
    public void measure(
            final ViewGroup viewGroup, final int widthMeasureSpec, final int heightMeasureSpec) {
        final int breadthSpec =
                getScrollDirectionManager()
                        .getBreadthMeasureSpec(widthMeasureSpec, heightMeasureSpec);
        long effectiveBreadth = paddedBreadth(breadthSpec);
        if (mLaneSizing.isAdaptive()
                && isVerticalScroll()
                && View.MeasureSpec.getMode(breadthSpec) != View.MeasureSpec.UNSPECIFIED) {
            final FoldHingeBounds hinge = getFoldHingeBounds();
            if (hinge != null
                    && !hinge.isEmpty()
                    && hinge.isVerticalHinge()
                    && hinge.isSeparating()) {
                final int hostWidth = View.MeasureSpec.getSize(breadthSpec);
                final long leftAvail =
                        Math.max(
                                0L,
                                (long) hinge.leftPaneWidth(hostWidth) - getStartBreadthPadding());
                final int rightStart = hinge.rightPaneStart(hostWidth);
                final long rightAvail =
                        Math.max(0L, (long) (hostWidth - getEndBreadthPadding()) - rightStart);
                if (leftAvail > 0L && rightAvail > 0L) {
                    effectiveBreadth = leftAvail + rightAvail;
                }
            }
        }
        final int nextCount = mLaneSizing.resolve(breadthSpec, effectiveBreadth, getCellSpacing());
        int nextHingeLeftLanes = 0;
        if (isVerticalScroll()
                && nextCount >= 2
                && View.MeasureSpec.getMode(breadthSpec) != View.MeasureSpec.UNSPECIFIED) {
            final int hostWidth = View.MeasureSpec.getSize(breadthSpec);
            final FoldHingeBounds hinge = activeVerticalHinge(hostWidth, nextCount);
            if (hinge != null) {
                nextHingeLeftLanes = hinge.computeLeftLaneCount(hostWidth, nextCount);
            }
        }
        final GridSpanSizeLookup activeLookup = mSpanLookup == null ? null : mSpanLookup.mLookup;
        if (nextCount != mLaneCount
                || mRequestedSpanLookup != activeLookup
                || nextHingeLeftLanes != mHingeLeftLanes) {
            if (nextCount != mLaneCount) {
                mLaneCountChanged = true;
            }
            beginGridReflow();
            mLaneCount = nextCount;
            if (mRequestedSpanLookup != activeLookup) {
                mSpanLookup =
                        mRequestedSpanLookup == null
                                ? null
                                : new GridSpanLookupAdapter(mRequestedSpanLookup);
            }
            mHingeLeftLanes = nextHingeLeftLanes;
            invalidatePixelIndex();
            endGridReflow();
        }
        super.measure(viewGroup, widthMeasureSpec, heightMeasureSpec);
    }

    private long paddedBreadth(final int spec) {
        final long available =
                (long) View.MeasureSpec.getSize(spec)
                        - getStartBreadthPadding()
                        - getEndBreadthPadding();
        return Math.max(0L, available);
    }

    @Override
    protected boolean usesStandardCellLayout() {
        return getClass() == GridLayoutManager.class;
    }

    @Override
    public View getView(final Group group) {
        return getRepresentative(group);
    }

    private int getMaxMeasureWidth() {
        final int w = ViewGroupUtilities.getViewGroupMeasuredWidthPadding(getViewGroup());
        return isVerticalScroll() ? laneBreadth(w, getWidthMeasureSpec()) : w;
    }

    private int getMaxMeasureHeight() {
        final int h = ViewGroupUtilities.getViewGroupMeasuredHeightPadding(getViewGroup());
        return isVerticalScroll() ? h : laneBreadth(h, getHeightMeasureSpec());
    }

    private int laneBreadth(final int measuredBreadth, final int breadthSpec) {
        final int count = getNumberOfViewsPerCell();
        final int spacing = getCellSpacing();
        final long gaps = (long) (count - 1) * spacing;
        final long available =
                (mLaneSizing.isAdaptive() ? paddedBreadth(breadthSpec) : (long) measuredBreadth)
                        - gaps;
        return (int) Math.min(MAX_MEASURE_SPEC_SIZE, Math.max(0L, available) / count);
    }

    private int breadthSpec() {
        return getScrollDirectionManager()
                .getBreadthMeasureSpec(getWidthMeasureSpec(), getHeightMeasureSpec());
    }

    private long slotBoundary(final int lane, final long breadth) {
        final long gridPitch = Math.max(0L, breadth + getCellSpacing());
        return gridPitch * lane / mLaneCount;
    }

    private int reservedBreadth(final int position, final long breadth) {
        final int lane = mSpans.lane(position);
        final int end = lane + mSpans.span(position);
        final long size =
                slotBoundary(end, breadth) - slotBoundary(lane, breadth) - getCellSpacing();
        return (int) Math.min(MAX_MEASURE_SPEC_SIZE, Math.max(0L, size));
    }

    private int measuredSlotBreadth(final int position) {
        return reservedBreadth(position, paddedBreadth(breadthSpec()));
    }

    private int slotMeasureMode() {
        final int mode = View.MeasureSpec.getMode(breadthSpec());
        return mode == View.MeasureSpec.UNSPECIFIED ? mode : View.MeasureSpec.EXACTLY;
    }

    @Override
    protected int mediaDimension(final int position, final boolean width) {
        if (width != isVerticalScroll())
            return mobi.parchment.widget.adapterview.MediaTarget.UNKNOWN_SIZE;
        return width
                ? getChildWidthMeasureSpecSize(position)
                : getChildHeightMeasureSpecSize(position);
    }

    @Override
    protected int getChildHeightMeasureSpecSize(final int position) {
        if (mSpans == null) return getMaxMeasureHeight();
        return isVerticalScroll() ? 0 : measuredSlotBreadth(position);
    }

    private int currentMeasureHostWidth() {
        final int spec = getWidthMeasureSpec();
        if (View.MeasureSpec.getMode(spec) != View.MeasureSpec.UNSPECIFIED) {
            return View.MeasureSpec.getSize(spec);
        }
        return getViewGroup().getMeasuredWidth();
    }

    @Nullable
    private FoldHingeBounds activeVerticalHinge(final int hostWidthPx, final int laneCount) {
        if (!isVerticalScroll() || laneCount < 2 || hostWidthPx <= 0) {
            return null;
        }
        final FoldHingeBounds hinge = getFoldHingeBounds();
        if (hinge == null || hinge.isEmpty() || !hinge.isVerticalHinge() || !hinge.isSeparating()) {
            return null;
        }
        final int startPad = getStartBreadthPadding();
        final int endPad = getEndBreadthPadding();
        final int leftAvail = hinge.leftPaneWidth(hostWidthPx) - startPad;
        final int rightStart = hinge.rightPaneStart(hostWidthPx);
        final int rightAvail = (hostWidthPx - endPad) - rightStart;
        if (leftAvail <= 0 || rightAvail <= 0) {
            return null;
        }
        final int leftLanes = hinge.computeLeftLaneCount(hostWidthPx, laneCount);
        return leftLanes >= 1 && leftLanes < laneCount ? hinge : null;
    }

    private int clampHingeStartLane(
            final int lane, final int leftLanes, @Nullable final HingeSpanPolicy policy) {
        final int clamped = Math.max(0, Math.min(mLaneCount - 1, lane));
        if (policy == HingeSpanPolicy.LEFT_PANE_ONLY) {
            return Math.min(clamped, leftLanes - 1);
        }
        if (policy == HingeSpanPolicy.RIGHT_PANE_ONLY) {
            return Math.max(clamped, leftLanes);
        }
        return clamped;
    }

    private int clampHingeEndLane(
            final int startLane,
            final int span,
            final int leftLanes,
            @Nullable final HingeSpanPolicy policy) {
        final int rawEnd = Math.min(mLaneCount - 1, startLane + Math.max(1, span) - 1);
        if (policy == HingeSpanPolicy.LEFT_PANE_ONLY) {
            return Math.max(startLane, Math.min(rawEnd, leftLanes - 1));
        }
        if (policy == HingeSpanPolicy.RIGHT_PANE_ONLY) {
            return Math.max(startLane, Math.min(rawEnd, mLaneCount - 1));
        }
        return Math.max(startLane, rawEnd);
    }

    private int hingeSlotStart(
            @NonNull final FoldHingeBounds hinge, final int lane, final int hostWidthPx) {
        final int startPad = getStartBreadthPadding();
        final int endPad = getEndBreadthPadding();
        final int spacing = getCellSpacing();
        final int leftLanes = hinge.computeLeftLaneCount(hostWidthPx, mLaneCount);
        if (lane < leftLanes) {
            final long leftAvail = Math.max(0L, (long) hinge.leftPaneWidth(hostWidthPx) - startPad);
            final long pitch = Math.max(0L, leftAvail + spacing);
            return (int) (startPad + (pitch * lane) / leftLanes);
        }
        final int rightLanes = mLaneCount - leftLanes;
        final int rightLaneIndex = lane - leftLanes;
        final int rightStart = hinge.rightPaneStart(hostWidthPx);
        final long rightAvail = Math.max(0L, (long) (hostWidthPx - endPad) - rightStart);
        final long pitch = Math.max(0L, rightAvail + spacing);
        return (int) (rightStart + (pitch * rightLaneIndex) / rightLanes);
    }

    private int hingeSlotEnd(
            @NonNull final FoldHingeBounds hinge, final int lane, final int hostWidthPx) {
        final int startPad = getStartBreadthPadding();
        final int endPad = getEndBreadthPadding();
        final int spacing = getCellSpacing();
        final int leftLanes = hinge.computeLeftLaneCount(hostWidthPx, mLaneCount);
        if (lane < leftLanes) {
            final long leftAvail = Math.max(0L, (long) hinge.leftPaneWidth(hostWidthPx) - startPad);
            final long pitch = Math.max(0L, leftAvail + spacing);
            final long end = startPad + (pitch * (lane + 1L)) / leftLanes - spacing;
            return (int) Math.max(hingeSlotStart(hinge, lane, hostWidthPx), end);
        }
        final int rightLanes = mLaneCount - leftLanes;
        final int rightLaneIndex = lane - leftLanes;
        final int rightStart = hinge.rightPaneStart(hostWidthPx);
        final long rightAvail = Math.max(0L, (long) (hostWidthPx - endPad) - rightStart);
        final long pitch = Math.max(0L, rightAvail + spacing);
        final long end = rightStart + (pitch * (rightLaneIndex + 1L)) / rightLanes - spacing;
        return (int) Math.max(hingeSlotStart(hinge, lane, hostWidthPx), end);
    }

    private int hingeLaneWidth(
            @NonNull final FoldHingeBounds hinge,
            final int startLane,
            final int span,
            final int hostWidthPx) {
        final int clampedStart = Math.max(0, Math.min(mLaneCount - 1, startLane));
        final int clampedEnd =
                Math.max(
                        clampedStart,
                        Math.min(mLaneCount - 1, clampedStart + Math.max(1, span) - 1));
        final int size =
                hingeSlotEnd(hinge, clampedEnd, hostWidthPx)
                        - hingeSlotStart(hinge, clampedStart, hostWidthPx);
        return Math.min(MAX_MEASURE_SPEC_SIZE, Math.max(0, size));
    }

    @Override
    protected int getChildWidthMeasureSpecSize(final int position) {
        final int hostWidth = currentMeasureHostWidth();
        final FoldHingeBounds hinge = activeVerticalHinge(hostWidth, mLaneCount);
        if (hinge != null) {
            if (mSpans == null) {
                return hingeLaneWidth(hinge, position % mLaneCount, 1, hostWidth);
            }
            final int leftLanes = hinge.computeLeftLaneCount(hostWidth, mLaneCount);
            final HingeSpanPolicy policy =
                    mSpanLookup.mLookup.getHingeSpanPolicy(position, mLaneCount);
            final int startLane = clampHingeStartLane(mSpans.lane(position), leftLanes, policy);
            final int endLane =
                    clampHingeEndLane(startLane, mSpans.span(position), leftLanes, policy);
            return hingeLaneWidth(hinge, startLane, endLane - startLane + 1, hostWidth);
        }
        if (mSpans == null) return getMaxMeasureWidth();
        return isVerticalScroll() ? measuredSlotBreadth(position) : 0;
    }

    @Override
    public void measure(final Group group, final ViewGroup viewGroup) {
        final int generation = bindingGeneration();
        final int clears = passiveClearCount();
        final boolean uniform = mSpans == null;
        final int hostWidth = currentMeasureHostWidth();
        final FoldHingeBounds hinge = activeVerticalHinge(hostWidth, mLaneCount);
        final int widthMode = View.MeasureSpec.getMode(getWidthMeasureSpec());
        final int slotWidth = uniform && hinge == null ? getChildWidthMeasureSpec() : 0;
        final int slotHeight = uniform ? getChildHeightMeasureSpec() : 0;
        final int count = group.getNumberOfItems();
        for (int index = 0; index < count; index++) {
            final int position = group.firstPosition() + index;
            final int width;
            if (uniform && hinge != null) {
                width =
                        View.MeasureSpec.makeMeasureSpec(
                                hingeLaneWidth(hinge, index, 1, hostWidth), widthMode);
            } else {
                width = uniform ? slotWidth : getChildWidthMeasureSpec(position);
            }
            final int height = uniform ? slotHeight : getChildHeightMeasureSpec(position);
            mAdapterViewManager.measureView(group.getView(index), width, height);
            if (generation != bindingGeneration() || clears != passiveClearCount()) return;
        }
    }

    @Override
    public View getLastAdapterPositionView(Group group) {
        return group.getLastView();
    }

    @Override
    public View getFirstAdapterPositionView(Group group) {
        return group.getFirstView();
    }

    @Override
    protected int getFirstAdapterPositionInCell(final int cellPosition) {
        if (mSpans != null) return mSpans.firstInBand(cellPosition, getAdapterCount());
        final int numberOfItemsPerCell = getNumberOfViewsPerCell();
        final int adapterPosition = numberOfItemsPerCell * cellPosition;
        return adapterPosition;
    }

    @Override
    protected int getDrawPosition(final List<Group> groups, final int drawCellPosition) {
        if (mSpans != null) {
            int children = 0;
            for (int index = 0; index < drawCellPosition; index++) {
                children += groups.get(index).getNumberOfItems();
            }
            return children;
        }
        final int numberOfItemsPerCell = getNumberOfViewsPerCell();
        final int drawPosition = numberOfItemsPerCell * drawCellPosition;
        return drawPosition;
    }

    @Override
    protected int getChildWidthMeasureSpecMode() {
        if (mSpans != null)
            return isVerticalScroll() ? slotMeasureMode() : View.MeasureSpec.UNSPECIFIED;
        final int widthMeasureSpec = getWidthMeasureSpec();
        return View.MeasureSpec.getMode(widthMeasureSpec);
    }

    @Override
    protected int getChildHeightMeasureSpecMode() {
        if (mSpans != null)
            return isVerticalScroll() ? View.MeasureSpec.UNSPECIFIED : slotMeasureMode();
        final int heightMeasureSpec = getHeightMeasureSpec();
        return View.MeasureSpec.getMode(heightMeasureSpec);
    }

    @Override
    protected int getLastAdapterPositionInCell(final int cellPosition) {
        if (mSpans != null) return mSpans.firstInBand(cellPosition + 1, getAdapterCount()) - 1;
        final int numberOfItemsPerCell = getNumberOfViewsPerCell();
        final long last = numberOfItemsPerCell * ((long) cellPosition + 1) - 1;
        return (int) Math.min(Integer.MAX_VALUE, last);
    }

    @Override
    protected int getCellCount() {
        if (mSpans != null) return mSpans.bandCount(getAdapterCount());
        final AdapterViewManager adapterViewManager = getAdapterViewManager();
        final int adapterCount = adapterViewManager.getAdapterCount();
        final int numberOfViewsPerCell = getNumberOfViewsPerCell();
        final int remainderViews = adapterCount % numberOfViewsPerCell;
        final int numberOfFullCells = adapterCount / numberOfViewsPerCell;

        return numberOfFullCells + Math.min(remainderViews, 1);
    }

    @Override
    protected boolean canShiftDrawnCells() {
        return true;
    }

    @Override
    protected int getCellPosition(final int adapterPosition) {
        if (mSpans != null) {
            final int count = getAdapterCount();
            if (adapterPosition < 0 || count == 0) return 0;
            return mSpans.band(Math.min(adapterPosition, count - 1));
        }
        final int numberOfItemsPerCell = getNumberOfViewsPerCell();
        final int cellPosition = adapterPosition / numberOfItemsPerCell;
        return cellPosition;
    }

    @Override
    public View getLastView(final Group group) {
        final View lastView = group.getLastView();
        return lastView;
    }

    @Override
    public View getFirstView(final Group group) {
        final View view = group.getFirstView();
        return view;
    }

    @Override
    public List<View> getViews(final Group group) {
        return group.getViews();
    }

    @Override
    public int getCellViewCount(final Group group) {
        return group.getNumberOfItems();
    }

    @Override
    public View getCellView(final Group group, final int viewIndex) {
        return group.getView(viewIndex);
    }

    @Override
    protected int getCollectionBreadth() {
        return getNumberOfViewsPerCell();
    }

    @Override
    protected int getRequestedOrResolvedLaneCount() {
        return mLaneSizing.isAdaptive() ? mLaneCount : mLaneSizing.mFixedCount;
    }

    @Override
    protected void getItemBoundsInCell(final int position, final Rect bounds) {
        if (mSpans == null) {
            super.getItemBoundsInCell(position, bounds);
            return;
        }
        final int lane = mSpans.lane(position);
        if (isVerticalScroll()) bounds.set(lane, 0, lane + mSpans.span(position), 1);
        else bounds.set(0, lane, 1, lane + mSpans.span(position));
    }

    /**
     * Returns the resolved number of lanes across the breadth axis.
     *
     * @return positive lane count
     */
    public int getNumberOfViewsPerCell() {
        return mLaneCount;
    }

    @Override
    protected int prefetchWidthMeasureSpec(final int position) {
        if (mSpans != null) return getChildWidthMeasureSpec(position);
        final int hostWidth = currentMeasureHostWidth();
        final FoldHingeBounds hinge = activeVerticalHinge(hostWidth, mLaneCount);
        if (hinge != null) {
            return View.MeasureSpec.makeMeasureSpec(
                    hingeLaneWidth(hinge, position % mLaneCount, 1, hostWidth),
                    View.MeasureSpec.getMode(getWidthMeasureSpec()));
        }
        return getChildWidthMeasureSpec();
    }

    @Override
    protected int prefetchHeightMeasureSpec(final int position) {
        return mSpans != null ? getChildHeightMeasureSpec(position) : getChildHeightMeasureSpec();
    }

    @Override
    protected int estimateAverageItemExtent() {
        if (mSpans == null && !mCells.isEmpty()) {
            final int drawn = mCells.size();
            final int spacing = Math.max(0, getCellSpacing());
            long totalBandStep = 0L;
            for (int index = 0; index < drawn; index++) {
                totalBandStep += Math.max(0, getCellSize(mCells.get(index))) + (long) spacing;
            }
            if (totalBandStep > 0L) {
                final double avgBandStep = (double) totalBandStep / (double) drawn;
                final double perItem =
                        avgBandStep / (double) Math.max(1, getNumberOfViewsPerCell());
                return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, Math.round(perItem)));
            }
        }
        return super.estimateAverageItemExtent();
    }

    private int getChildWidthMeasureSpec() {
        final int widthMeasureSpec = getWidthMeasureSpec();
        if (isVerticalScroll()) {
            final int maxMeasureWidth = getMaxMeasureWidth();
            final int measureSpecMode = View.MeasureSpec.getMode(widthMeasureSpec);
            return View.MeasureSpec.makeMeasureSpec(maxMeasureWidth, measureSpecMode);
        }
        return View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
    }

    private int getChildHeightMeasureSpec() {
        final int heightMeasureSpec = getHeightMeasureSpec();
        if (isVerticalScroll()) {
            return View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        }
        final int maxMeasureHeight = getMaxMeasureHeight();
        final int measureSpecMode = View.MeasureSpec.getMode(heightMeasureSpec);
        return View.MeasureSpec.makeMeasureSpec(maxMeasureHeight, measureSpecMode);
    }

    @Override
    protected Group getCell(final int adapterPosition) {
        final boolean uniform = mSpans == null;
        final int count = getAdapterCount();
        final int limit =
                uniform
                        ? adapterPosition
                                + Math.min(getNumberOfViewsPerCell(), count - adapterPosition)
                        : mSpans.firstInBand(mSpans.band(adapterPosition) + 1, count);
        final int hostWidth = currentMeasureHostWidth();
        final FoldHingeBounds hinge = activeVerticalHinge(hostWidth, mLaneCount);
        final int widthMode = View.MeasureSpec.getMode(getWidthMeasureSpec());
        final int slotWidth = uniform && hinge == null ? getChildWidthMeasureSpec() : 0;
        final int slotHeight = uniform ? getChildHeightMeasureSpec() : 0;
        final Group group = obtainGroup(uniform ? 0 : adapterPosition);
        boolean complete = false;
        try {
            for (int position = adapterPosition; position < limit; position++) {
                final int laneIndex = position - adapterPosition;
                final int width;
                if (uniform && hinge != null) {
                    width =
                            View.MeasureSpec.makeMeasureSpec(
                                    hingeLaneWidth(hinge, laneIndex, 1, hostWidth), widthMode);
                } else {
                    width = uniform ? slotWidth : getChildWidthMeasureSpec(position);
                }
                final int height = uniform ? slotHeight : getChildHeightMeasureSpec(position);
                group.addView(mAdapterViewManager.getView(mViewGroup, position, width, height));
            }
            complete = true;
            return group;
        } finally {
            if (!complete) {
                for (int index = group.getNumberOfItems() - 1; index >= 0; index--) {
                    releaseSupersededViewportView(group.getView(index));
                }
                recycleCellContainer(group);
            }
        }
    }

    private Group obtainGroup(final int firstPosition) {
        final int pooled = mGroupPool.size();
        if (pooled > 0) {
            final Group group = mGroupPool.remove(pooled - 1);
            group.reset(firstPosition);
            return group;
        }
        return new Group(isVerticalScroll(), firstPosition);
    }

    @Override
    protected void recycleCellContainer(final Group cell) {
        if (cell == null) return;
        cell.reset(0);
        if (cell.getClass() == Group.class
                && cell.isVerticalScroll() == isVerticalScroll()
                && mGroupPool.size() < MAX_POOLED_GROUPS) {
            mGroupPool.add(cell);
        }
    }

    @Override
    protected void clearCellContainerPool() {
        mGroupPool.clear();
    }

    @Override
    public void layoutCell(
            final Group group,
            final int cellStart,
            final int cellEnd,
            final int firstAdapterPositionInCell,
            final int breadth,
            final int cellSpacing) {
        final int size = cellEnd - cellStart;
        // Wrapping to the last occupied slot must not repartition the lanes during layout.
        final int gridBreadth = reservesHingeSlots(group) ? currentMeasureHostWidth() : breadth;
        if (mSpans == null) {
            layoutUniformGroup(
                    group, cellStart, size, firstAdapterPositionInCell, gridBreadth, cellSpacing);
        } else {
            layoutSpanningGroup(
                    group, cellStart, size, firstAdapterPositionInCell, gridBreadth, cellSpacing);
        }
    }

    private void layoutUniformGroup(
            final Group group,
            final int start,
            final int size,
            final int first,
            final int breadth,
            final int spacing) {
        final FoldHingeBounds hinge = activeVerticalHinge(breadth, mLaneCount);
        if (hinge != null) {
            for (int index = 0; index < group.getNumberOfItems(); index++) {
                final View view = group.getView(index);
                final int slotStart = hingeSlotStart(hinge, index, breadth);
                final int slotEnd = hingeSlotEnd(hinge, index, breadth);
                final int childBreadth = getViewBreadth(view);
                final int aligned =
                        getBreadthOffset(Math.max(0, slotEnd - slotStart), childBreadth);
                final int left = slotStart + aligned;
                if (!layoutChild(
                        view, first + index, start, size, left, left + childBreadth, spacing)) {
                    return;
                }
            }
            return;
        }
        int offset = uniformBreadthStart(breadth, group.getBreadth(spacing));
        for (int index = 0; index < group.getNumberOfItems(); index++) {
            final View view = group.getView(index);
            final int end = offset + getViewBreadth(view);
            if (!layoutChild(view, first + index, start, size, offset, end, spacing)) return;
            offset = end + spacing;
        }
    }

    private int uniformBreadthStart(final int breadth, final int groupBreadth) {
        final int startPadding = getStartBreadthPadding();
        final int endPadding = getEndBreadthPadding();
        final int paddedBreadth = Math.max(0, breadth - startPadding - endPadding);
        final boolean alignEnd =
                isVerticalScroll()
                        ? mGridLayoutManagerAttributes.isRight()
                        : mGridLayoutManagerAttributes.isBottom();
        final boolean alignStart =
                isVerticalScroll()
                        ? mGridLayoutManagerAttributes.isLeft()
                        : mGridLayoutManagerAttributes.isTop();
        if (alignEnd) {
            return startPadding + paddedBreadth - groupBreadth;
        }
        if (alignStart) {
            return startPadding;
        }
        return (breadth - groupBreadth) / 2;
    }

    private void layoutSpanningGroup(
            final Group group,
            final int start,
            final int size,
            final int first,
            final int breadth,
            final int spacing) {
        final FoldHingeBounds hinge = activeVerticalHinge(breadth, mLaneCount);
        if (hinge != null) {
            final int leftLanes = hinge.computeLeftLaneCount(breadth, mLaneCount);
            for (int index = 0; index < group.getNumberOfItems(); index++) {
                final int position = first + index;
                final View view = group.getView(index);
                final HingeSpanPolicy policy =
                        mSpanLookup.mLookup.getHingeSpanPolicy(position, mLaneCount);
                final int lane = clampHingeStartLane(mSpans.lane(position), leftLanes, policy);
                final int endLane =
                        clampHingeEndLane(lane, mSpans.span(position), leftLanes, policy);
                final int slotStart = hingeSlotStart(hinge, lane, breadth);
                final int slotEnd = hingeSlotEnd(hinge, endLane, breadth);
                final int childBreadth = getViewBreadth(view);
                final int aligned =
                        getBreadthOffset(Math.max(0, slotEnd - slotStart), childBreadth);
                final int left = slotStart + aligned;
                if (!layoutChild(view, position, start, size, left, left + childBreadth, spacing)) {
                    return;
                }
            }
            return;
        }
        final long gridBreadth = layoutBreadth(breadth);
        for (int index = 0; index < group.getNumberOfItems(); index++) {
            final int position = first + index;
            final View view = group.getView(index);
            final int childBreadth = getViewBreadth(view);
            final int offset = spanStart(position, gridBreadth, childBreadth);
            if (!layoutChild(view, position, start, size, offset, offset + childBreadth, spacing))
                return;
        }
    }

    private boolean layoutChild(
            final View view,
            final int position,
            final int groupStart,
            final int groupSize,
            final int breadthStart,
            final int breadthEnd,
            final int spacing) {
        final int generation = bindingGeneration();
        final int clears = passiveClearCount();
        view.setSelected(isViewSelected(position));
        if (generation != bindingGeneration() || clears != passiveClearCount()) return false;
        final int size = getViewSize(view);
        final int start = groupStart + getSizeOffset(groupSize, size, spacing);
        final int end = start + size;
        getScrollDirectionManager().layout(view, start, end, breadthStart, breadthEnd);
        return generation == bindingGeneration() && clears == passiveClearCount();
    }

    private long layoutBreadth(final int breadth) {
        final int spec = breadthSpec();
        if (View.MeasureSpec.getMode(spec) != View.MeasureSpec.UNSPECIFIED)
            return paddedBreadth(spec);
        return Math.max(0L, (long) breadth - getStartBreadthPadding() - getEndBreadthPadding());
    }

    private int spanStart(final int position, final long breadth, final int viewBreadth) {
        final long slot = slotBoundary(mSpans.lane(position), breadth);
        final int aligned = getBreadthOffset(reservedBreadth(position, breadth), viewBreadth);
        return (int) (getStartBreadthPadding() + slot + aligned);
    }

    @Override
    protected boolean usesMultiViewCells() {
        return true;
    }

    @Override
    protected int passiveMemberEnd(final int maximum, final int size) {
        return getSizeOffset(maximum, size, getCellSpacing()) + size;
    }

    @Override
    protected int memberEnd(final Group group, final int index) {
        final int member = getViewSize(getCellView(group, index));
        return getSizeOffset(getCellSize(group), member, getCellSpacing()) + member;
    }

    // End-aligned scroll-axis offsets intentionally subtract cellSpacing to match the compensating
    // +cellSpacing offset in getPlacedSceneStart(Group) and passive bottom-aligned grid contracts.
    private int getSizeOffset(final int parentSize, final int childSize, final int cellSpacing) {
        final boolean vertical = isVerticalScroll();
        if (vertical
                ? mGridLayoutManagerAttributes.isBottom()
                : mGridLayoutManagerAttributes.isRight()) {
            return parentSize - cellSpacing - childSize;
        }
        if (vertical
                ? mGridLayoutManagerAttributes.isTop()
                : mGridLayoutManagerAttributes.isLeft()) {
            return 0;
        }
        return (parentSize - childSize) / 2;
    }

    private int getBreadthOffset(final int breadth, final int groupBreadth) {
        final boolean vertical = isVerticalScroll();
        if (vertical
                ? mGridLayoutManagerAttributes.isRight()
                : mGridLayoutManagerAttributes.isBottom()) {
            return breadth - groupBreadth;
        }
        if (vertical
                ? mGridLayoutManagerAttributes.isLeft()
                : mGridLayoutManagerAttributes.isTop()) {
            return 0;
        }
        return (breadth - groupBreadth) / 2;
    }

    @Override
    protected int getPlacedSceneStart(final Group group) {
        final boolean endGravity =
                isVerticalScroll()
                        ? mGridLayoutManagerAttributes.isBottom()
                        : mGridLayoutManagerAttributes.isRight();
        return getCellStart(group) + (endGravity ? getCellSpacing() : 0);
    }

    @Override
    public int getCellStart(final Group group) {
        return isVerticalScroll()
                ? getScrollDirectionManager().start(group.getTop(), group.getBottom())
                : getScrollDirectionManager().start(group.getLeft(), group.getRight());
    }

    @Override
    public int getCellEnd(final Group group) {
        return isVerticalScroll()
                ? getScrollDirectionManager().end(group.getTop(), group.getBottom())
                : getScrollDirectionManager().end(group.getLeft(), group.getRight());
    }

    @Override
    public int getCellSize(final Group group) {
        if (isVerticalScroll()) return group.getMeasuredHeight();
        return group.getMeasuredWidth();
    }

    /**
     * Returns the measured extent of a grid group perpendicular to the scroll axis.
     *
     * @param group laid-out grid group
     * @return breadth in pixels
     */
    protected int getGroupBreadth(final Group group) {
        if (isVerticalScroll()) return group.getMeasuredWidth();
        return group.getMeasuredHeight();
    }

    // Uniform rows entirely on the left wrap to the children and spacing alone.
    private boolean reservesHingeSlots(final Group group) {
        return mHingeLeftLanes > 0
                && (mSpans != null || group.getNumberOfItems() > mHingeLeftLanes);
    }

    @Override
    public int getCellBreadth(final Group group) {
        if (group.isEmpty()) return 0;
        if (mSpans != null) return spanningGroupBreadth(group);
        if (reservesHingeSlots(group)) {
            final int hostWidth = currentMeasureHostWidth();
            final FoldHingeBounds hinge = activeVerticalHinge(hostWidth, mLaneCount);
            if (hinge != null) {
                final int endLane = Math.min(mLaneCount - 1, group.getNumberOfItems() - 1);
                return Math.max(
                        0, hingeSlotEnd(hinge, endLane, hostWidth) - getStartBreadthPadding());
            }
        }
        return group.getBreadth(getCellSpacing());
    }

    private int spanningGroupBreadth(final Group group) {
        final int spec = breadthSpec();
        if (View.MeasureSpec.getMode(spec) == View.MeasureSpec.UNSPECIFIED) {
            return intrinsicGridBreadth(group);
        }
        final int last = group.firstPosition() + group.getNumberOfItems() - 1;
        final int hostWidth = currentMeasureHostWidth();
        final FoldHingeBounds hinge = activeVerticalHinge(hostWidth, mLaneCount);
        if (hinge != null) {
            final int leftLanes = hinge.computeLeftLaneCount(hostWidth, mLaneCount);
            final HingeSpanPolicy policy = mSpanLookup.mLookup.getHingeSpanPolicy(last, mLaneCount);
            final int lane = clampHingeStartLane(mSpans.lane(last), leftLanes, policy);
            final int endLane = clampHingeEndLane(lane, mSpans.span(last), leftLanes, policy);
            return Math.max(0, hingeSlotEnd(hinge, endLane, hostWidth) - getStartBreadthPadding());
        }
        final int endLane = mSpans.lane(last) + mSpans.span(last);
        final long end = slotBoundary(endLane, paddedBreadth(spec)) - getCellSpacing();
        return (int) Math.max(0L, end);
    }

    private int intrinsicGridBreadth(final Group group) {
        final int spacing = getCellSpacing();
        long pitch = 0;
        for (int index = 0; index < group.getNumberOfItems(); index++) {
            final int span = mSpans.span(group.firstPosition() + index);
            final long breadth = (long) getViewBreadth(group.getView(index)) + spacing;
            pitch = Math.max(pitch, (breadth + span - 1) / span);
        }
        return (int) Math.min(MAX_MEASURE_SPEC_SIZE, Math.max(0L, pitch * mLaneCount - spacing));
    }

    private View getRepresentative(final Group group) {
        if (isVerticalScroll()) return group.getVerticalScrollRepresentative();
        return group.getHorizontalScrollRepresentative();
    }
}
