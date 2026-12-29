// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.BitSet;
import java.util.List;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.ScrollDirectionManager;
import mobi.parchment.widget.adapterview.SnapPosition;

/** Layout manager for repeating mosaic patterns and sectioned {@link GridPatternView} hosts. */
public class GridPatternLayoutManager extends LayoutManager<GridPatternGroup> {

    private final BitSet mVisibleTiles = new BitSet();
    private final PatternStickyHeadingController mSticky;
    private final PatternDrawOrderHelper mDrawOrder;
    private final PatternTileSynchronizer mTileSync;
    private final PatternViewportQueries mQueries;
    private final PatternChapterCoordinator mChapters;
    private final GridPatternLayoutManagerAttributes mGridPatternLayoutManagerAttributes;

    /**
     * Creates a pattern layout manager.
     *
     * @param viewGroup host collection view
     * @param onSelectedListener callback notified when the selected position changes
     * @param adapterViewManager view binding and recycling coordinator
     * @param layoutManagerAttributes pattern layout configuration attributes
     */
    public GridPatternLayoutManager(
            final ViewGroup viewGroup,
            final OnSelectedListener onSelectedListener,
            final AdapterViewManager adapterViewManager,
            final LayoutManagerAttributes layoutManagerAttributes) {
        super(viewGroup, onSelectedListener, adapterViewManager, layoutManagerAttributes);
        mGridPatternLayoutManagerAttributes =
                (GridPatternLayoutManagerAttributes) layoutManagerAttributes;
        mSticky = new PatternStickyHeadingController(this, viewGroup);
        mDrawOrder = new PatternDrawOrderHelper(this, viewGroup);
        mTileSync = new PatternTileSynchronizer(this, viewGroup, mSticky, mDrawOrder);
        mQueries = new PatternViewportQueries(this, viewGroup);
        mChapters =
                new PatternChapterCoordinator(this, viewGroup, mGridPatternLayoutManagerAttributes);
    }

    /**
     * Appends one repeating pattern group definition to the configured sequence.
     *
     * @param gridPatternGroupDefinition group definition to add
     */
    public void addGridPatternGroupDefinition(
            final GridPatternGroupDefinition gridPatternGroupDefinition) {
        mChapters.admitDefinition(gridPatternGroupDefinition);
    }

    void setPatternChapterStarts(final int... starts) {
        mChapters.setPatternChapterStarts(starts);
    }

    void setSectionLayoutLookup(final SectionLayoutLookup<? super Adapter> lookup) {
        mChapters.setSectionLayoutLookup(lookup);
    }

    ScrollDirectionManager patternDirection() {
        return getScrollDirectionManager();
    }

    int patternFrameDisplacement() {
        return getFrameDisplacement();
    }

    AdapterViewManager patternViewManager() {
        return getAdapterViewManager();
    }

    @Override
    protected int mediaDimension(final int position, final boolean width) {
        return width
                ? getChildWidthMeasureSpecSize(position)
                : getChildHeightMeasureSpecSize(position);
    }

    @Override
    public void measure(
            final ViewGroup viewGroup, final int widthMeasureSpec, final int heightMeasureSpec) {
        mChapters.onMeasureStart();
        super.measure(viewGroup, widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected boolean headingKeepsEdge(
            final int heading, final int edge, final int body, final int bodyStart) {
        return mChapters.headingKeepsEdge(heading, edge, body, bodyStart);
    }

    @Override
    protected int revealCellStart(final int position) {
        return mChapters.revealCellStart(position);
    }

    @Override
    protected int itemEndInCell(final int position) {
        return mChapters.itemEndInCell(position);
    }

    @Override
    protected long cellStartForEdge(final int position, final int edgeFromPadding) {
        return mChapters.cellStartForEdge(position, edgeFromPadding);
    }

    boolean hasActiveChapters() {
        return mChapters.hasActiveChapters();
    }

    @Override
    protected boolean hasVariableCellMembership() {
        return mChapters.hasVariableCellMembership();
    }

    @Override
    protected boolean savesItemPositionAnchor() {
        return mChapters.hasActiveChapters();
    }

    @Override
    protected void invalidatePixelIndex() {
        mSticky.clearDecorations();
        mChapters.invalidatePixelIndex();
        super.invalidatePixelIndex();
    }

    @Override
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        if (!structureChanged || !hasVariableCellMembership()) return false;
        invalidatePixelIndex();
        return true;
    }

    List<GridPatternGroupDefinition> chapterDefinitions() {
        return mChapters.chapterDefinitions();
    }

    PatternChapterIndex accessibilityChapters() {
        return mChapters.accessibilityChapters();
    }

    PatternChapterIndex chapters() {
        return mChapters.chapters();
    }

    PatternChapterIndex.Pixels chapterPixels() {
        return mChapters.chapterPixels();
    }

    int measuredPatternBreadth() {
        return mChapters.measuredPatternBreadth();
    }

    PatternChapterIndex.Pixels measuredChapters(
            final PatternChapterIndex index, final int breadth) {
        return mChapters.measuredChapters(index, breadth);
    }

    /**
     * Replaces all configured repeating pattern group definitions.
     *
     * @param gridPatternGroupDefinitions replacement group definitions, or {@code null} to clear
     */
    public void setGridPatternGroupDefinitions(
            final List<GridPatternGroupDefinition> gridPatternGroupDefinitions) {
        mChapters.setDefinitions(gridPatternGroupDefinitions);
    }

    @Override
    protected boolean usesStandardCellLayout() {
        return getClass() == GridPatternLayoutManager.class;
    }

    @Override
    protected boolean usesDecelerateFlingSettle() {
        return getClass() == GridPatternLayoutManager.class;
    }

    @Override
    protected boolean usesCachedCellDividers() {
        return getClass() == GridPatternLayoutManager.class;
    }

    @Override
    protected Object getCachedDividerCellKey(final int cellIndex) {
        return mCells.get(cellIndex).getGeometryKey();
    }

    @Override
    protected int getCachedDividerTileCount(final int cellIndex) {
        return mCells.get(cellIndex).getLogicalItemCount();
    }

    @Override
    protected void getCachedDividerTileBounds(
            final int cellIndex, final int tileIndex, final Rect outBounds) {
        mCells.get(cellIndex).getTileBounds(tileIndex, outBounds);
    }

    @Override
    public View getLastView(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.getLastView();
    }

    @Override
    public View getView(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.getFirstView();
    }

    @Override
    public View getFirstView(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.getFirstView();
    }

    @Override
    public int getCellStart(final GridPatternGroup gridPatternGroup) {
        return isVerticalScroll() ? gridPatternGroup.getTop() : gridPatternGroup.getLeft();
    }

    @Override
    public int getCellEnd(final GridPatternGroup gridPatternGroup) {
        return isVerticalScroll() ? gridPatternGroup.getBottom() : gridPatternGroup.getRight();
    }

    @Override
    public int getCellSize(final GridPatternGroup gridPatternGroup) {
        return isVerticalScroll() ? gridPatternGroup.getHeight() : gridPatternGroup.getWidth();
    }

    @Override
    public int getCellBreadth(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.getBreadth();
    }

    @Override
    public int measureBreadth(final ViewGroup viewGroup, final int breadthMeasureSpec) {
        return View.MeasureSpec.getSize(breadthMeasureSpec);
    }

    @Override
    public List<View> getViews(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.getViews();
    }

    @Override
    public int getCellViewCount(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.getNumberOfItems();
    }

    @Override
    public View getCellView(final GridPatternGroup gridPatternGroup, final int viewIndex) {
        return gridPatternGroup.getView(viewIndex);
    }

    @Override
    protected GridPatternGroup getCell(final int adapterPosition) {
        return bindGroup(adapterPosition, false);
    }

    private GridPatternGroup bindGroup(
            final int adapterPosition, final boolean overlappingDeferred) {
        return mChapters.bindGroup(adapterPosition, overlappingDeferred);
    }

    @Override
    protected void recycleCellContainer(final GridPatternGroup cell) {
        mChapters.recycleGroup(cell);
    }

    @Override
    protected void clearCellContainerPool() {
        mChapters.clearGroupPool();
    }

    int presentItemCount(final int first, final GridPatternGroupDefinition definition) {
        return mChapters.presentItemCount(first, definition);
    }

    @Override
    protected GridPatternGroup getLayoutCell(final int position) {
        if (!usesViewportTiles()) {
            return usesDeferredOverlappingTiles()
                    ? bindGroup(position, true)
                    : super.getLayoutCell(position);
        }
        return mChapters.newVirtualizedGroup(position);
    }

    @Override
    protected Long getAnchorId(final GridPatternGroup group) {
        return group.firstPosition() < 0
                ? super.getAnchorId(group)
                : (group.mHasAnchorId ? group.mAnchorId : null);
    }

    @Override
    public int getFirstPositionInDrawnCell(final GridPatternGroup group) {
        return group.firstPosition() < 0
                ? super.getFirstPositionInDrawnCell(group)
                : group.firstPosition();
    }

    @Override
    public int getLastPositionInDrawnCell(final GridPatternGroup group) {
        return group.firstPosition() < 0
                ? super.getLastPositionInDrawnCell(group)
                : group.firstPosition() + group.getLogicalItemCount() - 1;
    }

    @Override
    protected int getRepresentativePosition(final GridPatternGroup group) {
        if (group.firstPosition() < 0) return super.getRepresentativePosition(group);
        return group.firstPosition()
                + group.getGridPatternGroupDefinition()
                        .getFirstGridGroupPosition(group.getLogicalItemCount());
    }

    @Override
    protected int getJumpCellOffset(final int position, final GridPatternGroup outgoing) {
        if (outgoing.firstPosition() < 0) return super.getJumpCellOffset(position, outgoing);
        final SnapPosition snap = getEffectiveSnapPosition();
        final int start = getCellStart(outgoing);
        if (snap == SnapPosition.start || snap == SnapPosition.onScreen) return start;
        final PatternGeometry.Tile from =
                outgoing.geometry()
                        .tile(getRepresentativePosition(outgoing) - outgoing.firstPosition());
        final int outgoingSize = isVerticalScroll() ? from.mHeight : from.mWidth;
        final int incomingSize =
                isVerticalScroll()
                        ? getChildHeightMeasureSpecSize(position)
                        : getChildWidthMeasureSpecSize(position);
        final int difference = outgoingSize - incomingSize;
        return start + (snap == SnapPosition.center ? difference / 2 : difference);
    }

    @Override
    protected boolean preparePixelIndex() {
        return usesViewportTiles() && getCellSpacing() >= 0;
    }

    @Override
    protected boolean usesViewportTiles() {
        return getClass() == GridPatternLayoutManager.class
                && (isPassive() || getCellSpacing() >= 0);
    }

    @Override
    protected long getIndexedCellStart(final int cell) {
        return mChapters.getIndexedCellStart(cell);
    }

    PatternGeometry geometryFor(final GridPatternGroupDefinition definition) {
        return definition.geometry(
                mViewGroup, getCellSpacing(), mGridPatternLayoutManagerAttributes.getRatio());
    }

    int groupExtent(final PatternGeometry geometry, final int count) {
        final PatternGeometry.Tile last = geometry.tile(count - 1);
        return isVerticalScroll() ? last.mOccupiedHeight : last.mOccupiedWidth;
    }

    private boolean usesDeferredOverlappingTiles() {
        return getClass() == GridPatternLayoutManager.class && hostTracksLayoutDirection();
    }

    View obtainTile(
            final int position,
            final PatternGeometry.Tile tile,
            final boolean overlappingDeferred) {
        final int width = View.MeasureSpec.makeMeasureSpec(tile.mWidth, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(tile.mHeight, View.MeasureSpec.EXACTLY);
        if (overlappingDeferred) return bindOverlappingPatternTile(position, width, height);
        return getAdapterViewManager().getView(mViewGroup, position, width, height);
    }

    @Override
    protected void keepFocusedChildren(final GridPatternGroup leaving) {
        mTileSync.keepFocusedChildren(
                leaving, mChapters.hasSectionLookup(), mChapters.currentChapters());
    }

    @Override
    protected boolean hasPinnedChildren() {
        return mTileSync.hasPinnedChildren();
    }

    @Override
    public void destroy() {
        mDrawOrder.clearCustomDrawingOrder(false);
        super.destroy();
    }

    @Override
    protected void releasePinnedChildren() {
        mTileSync.releasePinnedChildren();
    }

    @Override
    protected void regroupPinnedChildren(final View retained) {
        mTileSync.regroupPinnedChildren(retained);
    }

    @Override
    protected View takePinnedChildForUpdate() {
        return mTileSync.takePinnedChildForUpdate();
    }

    @Override
    protected boolean resolveVisibleRange(final int[] outFirstLast) {
        return mQueries.resolveVisibleRange(
                mCells, mGridPatternLayoutManagerAttributes.isCircularScroll(), outFirstLast);
    }

    @Override
    protected int leadingEdgeRemainingPx(final int adapterScrollDirection) {
        final int gap = mQueries.leadingEdgeRemainingPx(mCells, adapterScrollDirection);
        return gap >= 0 ? gap : super.leadingEdgeRemainingPx(adapterScrollDirection);
    }

    @Override
    protected int estimateAverageItemExtent() {
        if (preparePixelIndex()) {
            final int count = getAdapterCount();
            final int cellCount = getCellCount();
            if (count > 0 && cellCount > 0) {
                final long total = getIndexedCellStart(cellCount);
                if (total > 0L) {
                    return (int)
                            Math.max(
                                    1L,
                                    Math.min(
                                            Integer.MAX_VALUE,
                                            Math.round((double) total / (double) count)));
                }
            }
        }
        return super.estimateAverageItemExtent();
    }

    @Override
    protected boolean resolvePixelRange(
            final long startDeltaPx,
            final long endDeltaPx,
            final int viewportSize,
            final int[] outFirstLast) {
        if (mQueries.resolvePixelRange(
                mCells,
                mGridPatternLayoutManagerAttributes.isCircularScroll(),
                startDeltaPx,
                endDeltaPx,
                outFirstLast)) {
            return true;
        }
        return super.resolvePixelRange(startDeltaPx, endDeltaPx, viewportSize, outFirstLast);
    }

    @Override
    protected boolean approachingViewportTile(final int displacement) {
        return mQueries.approachingViewportTile(mCells, displacement);
    }

    @Override
    protected int findAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction) {
        return mQueries.findEnteringTile(
                mCells, mTileSync, displacement, viewportEnd, eviction, INVALID_POSITION);
    }

    @Override
    protected int findSecondAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction, final int first) {
        return mQueries.findEnteringTile(
                mCells, mTileSync, displacement, viewportEnd, eviction, first);
    }

    @Override
    protected void synchronizeViewportChildren(final int viewportEnd) {
        if (!usesViewportTiles()) return;
        mTileSync.synchronizeViewportChildren(
                mCells,
                viewportEnd,
                mChapters.hasSectionLookup(),
                mGridPatternLayoutManagerAttributes.isCircularScroll());
    }

    @Override
    protected void drawSectionDecorations(final Canvas canvas, final boolean overlay) {
        drawSectionDecorations(canvas, overlay, 0f, 0f, false);
    }

    @Override
    protected void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final boolean stationaryPinnedHeading) {
        mSticky.drawSectionDecorations(
                canvas,
                overlay,
                subpixelDx,
                subpixelDy,
                stationaryPinnedHeading,
                !mCells.isEmpty());
    }

    @Override
    protected void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final float pinnedHeadingDelta) {
        mSticky.drawSectionDecorations(
                canvas, overlay, subpixelDx, subpixelDy, pinnedHeadingDelta, !mCells.isEmpty());
    }

    @Override
    protected boolean isPinnedHeadingStationary() {
        return mSticky.isPinnedHeadingStationary();
    }

    @Override
    protected float getPinnedHeadingVisualDelta(final float renderOffset) {
        return mSticky.getPinnedHeadingVisualDelta(renderOffset);
    }

    @Override
    protected boolean consumeSectionDecorationRedraw() {
        return mSticky.consumeSectionDecorationRedraw();
    }

    @Override
    protected boolean hasVisibleSectionDecorations() {
        return mSticky.hasVisibleSectionDecorations();
    }

    @Override
    protected View getPinnedHeading() {
        return mSticky.stickyView();
    }

    @Override
    protected boolean isCollectionHeading(final int position) {
        if (!mChapters.hasSectionLookup()) return false;
        final PatternChapterIndex index = mChapters.chapters();
        return index.isHeader(index.groupForPosition(position));
    }

    @Override
    protected int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        return mDrawOrder.getChildDrawingOrder(childCount, drawingPosition, mSticky.stickyView());
    }

    @Override
    protected void offsetCell(final GridPatternGroup group, final int displacement) {
        group.setStartOffset(getCellStart(group) + displacement);
        super.offsetCell(group, displacement);
    }

    @Override
    public void layoutCell(
            final GridPatternGroup gridPatternGroup,
            final int cellStart,
            final int cellEnd,
            final int firstAdapterPositionInCell,
            final int breadth,
            final int cellSpacing) {
        gridPatternGroup.setStartOffset(cellStart);
        final PatternGeometry geometry = gridPatternGroup.geometry();
        final int generation = bindingGeneration();
        final int clearCount = passiveClearCount();
        final boolean active =
                cellSpacing < 0
                        && !isPassive()
                        && usesDeferredOverlappingTiles()
                        && isViewportPassValid(generation, clearCount);
        if (active) {
            for (int child = 0; child < gridPatternGroup.getNumberOfItems(); child++) {
                final PatternGeometry.Tile tile = geometry.tile(gridPatternGroup.tileIndex(child));
                measureOverlappingPatternTile(
                        gridPatternGroup.getView(child), tile.mWidth, tile.mHeight);
                if (!isViewportPassValid(generation, clearCount)) return;
            }
        }
        for (int child = 0; child < gridPatternGroup.getNumberOfItems(); child++) {
            final int index = gridPatternGroup.tileIndex(child);
            mTileSync.placeTile(
                    gridPatternGroup.getView(child),
                    geometry.tile(index),
                    cellStart,
                    firstAdapterPositionInCell + index,
                    active
                            ? PatternTileSynchronizer.Placement.ENTERING
                            : PatternTileSynchronizer.Placement.CELL,
                    generation,
                    clearCount);
            if (active && !isViewportPassValid(generation, clearCount)) return;
        }
    }

    @Override
    protected int getChildHeightMeasureSpecSize(final int adapterPosition) {
        final int cellPosition = getCellPosition(adapterPosition);
        return geometryFor(definitionForCellPosition(cellPosition))
                .tile(adapterPosition - getFirstAdapterPositionInCell(cellPosition))
                .mHeight;
    }

    @Override
    protected int getChildWidthMeasureSpecSize(final int adapterPosition) {
        final int cellPosition = getCellPosition(adapterPosition);
        return geometryFor(definitionForCellPosition(cellPosition))
                .tile(adapterPosition - getFirstAdapterPositionInCell(cellPosition))
                .mWidth;
    }

    @Override
    protected int getCellBreadthUnits(final int cell) {
        final GridPatternGroupDefinition group = definitionForCellPosition(cell);
        return isVerticalScroll() ? group.getWidth() : group.getHeight();
    }

    @Override
    protected int getCollectionBreadth() {
        return mChapters.getCollectionBreadth();
    }

    @Override
    protected long getCollectionLine(final int cell) {
        return mChapters.getCollectionLine(cell);
    }

    @Override
    protected void getItemBoundsInCell(final int position, final Rect bounds) {
        mChapters.getItemBoundsInCell(position, bounds);
    }

    GridPatternGroupDefinition definitionForCellPosition(final int cellPosition) {
        return mChapters.definitionForCellPosition(cellPosition);
    }

    @Override
    public int getChildWidthMeasureSpecMode() {
        return View.MeasureSpec.EXACTLY;
    }

    @Override
    public int getChildHeightMeasureSpecMode() {
        return View.MeasureSpec.EXACTLY;
    }

    @Override
    public void measure(final GridPatternGroup gridPatternGroup, final ViewGroup viewGroup) {
        mChapters.measureGroup(gridPatternGroup, viewGroup);
    }

    @Override
    public View getLastAdapterPositionView(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.viewForTile(gridPatternGroup.getLogicalItemCount() - 1);
    }

    @Override
    public View getFirstAdapterPositionView(final GridPatternGroup gridPatternGroup) {
        return gridPatternGroup.viewForTile(0);
    }

    @Override
    protected int getFirstAdapterPositionInCell(final int cellPosition) {
        return mChapters.getFirstAdapterPositionInCell(cellPosition);
    }

    @Override
    protected int getDrawPosition(
            final List<GridPatternGroup> gridPatternGroups, final int drawCellPosition) {
        int drawPosition = 0;
        for (int index = 0; index < drawCellPosition; index++) {
            drawPosition += gridPatternGroups.get(index).getNumberOfItems();
        }
        return drawPosition;
    }

    @Override
    protected int getLastAdapterPositionInCell(final int cellPosition) {
        return mChapters.getLastAdapterPositionInCell(cellPosition);
    }

    @Override
    protected int getCellCount() {
        return mChapters.getCellCount();
    }

    @Override
    public int getCellPosition(final int adapterPosition) {
        return mChapters.getCellPosition(adapterPosition);
    }

    /** Clears all configured repeating pattern group definitions and rebuilds drawn cells. */
    public void clearGridPatternGroupDefinition() {
        if (!mChapters.hasDefinitions()) return;
        final int firstPosition = getFirstDrawnAdapterPosition();
        mChapters.removeAllDefinitions();
        rebuildCellsAt(firstPosition);
    }

    long contentLeading(final GridPatternGroup first) {
        return getIndexedCellStart(getCellPosition(first.firstPosition()))
                + getStartSizePadding()
                - getCellStart(first);
    }

    BitSet visibleTiles() {
        return mVisibleTiles;
    }

    List<GridPatternGroup> groupPoolForTest() {
        return mChapters.groupPoolForTest();
    }

    void commitPatternSectionDecorations() {
        final boolean hasLookup = mChapters.hasSectionLookup();
        final PatternChapterIndex chapters = hasLookup ? mChapters.chapters() : null;
        mSticky.commitSectionDecorations(
                mCells,
                hasLookup,
                chapters,
                mGridPatternLayoutManagerAttributes.isCircularScroll());
    }

    int patternViewStart(final View view) {
        return getViewStart(view);
    }

    int patternStartSizePadding() {
        return getStartSizePadding();
    }

    int patternEndSizePadding() {
        return getEndSizePadding();
    }

    int patternStartBreadthPadding() {
        return getStartBreadthPadding();
    }

    int patternLeadingAdmissionMargin() {
        return leadingAdmissionMargin();
    }

    int patternTrailingAdmissionMargin() {
        return trailingAdmissionMargin();
    }

    long patternIndexedCellStart(final int cell) {
        return getIndexedCellStart(cell);
    }

    int patternCellCount() {
        return getCellCount();
    }

    boolean patternPreparePixelIndex() {
        return preparePixelIndex();
    }

    boolean patternUsesViewportTiles() {
        return usesViewportTiles();
    }

    int patternFindIndexedCell(final long pixel, final int count) {
        return findIndexedCell(pixel, count);
    }

    int patternFirstAdapterPositionInCell(final int cell) {
        return getFirstAdapterPositionInCell(cell);
    }

    int patternLastAdapterPositionInCell(final int cell) {
        return getLastAdapterPositionInCell(cell);
    }

    int superFindAdjacentPosition(final int d, final int end) {
        return super.findAdjacentPosition(d, end, INVALID_POSITION);
    }

    boolean supportsPatternCustomDrawingOrder() {
        return supportsHostCustomDrawingOrder();
    }

    void setPatternCustomDrawingOrderEnabled(final boolean enabled) {
        setHostChildrenDrawingOrderEnabled(enabled);
    }

    boolean patternHasAccessibilityFocus(final View view) {
        return hasAccessibilityFocus(view);
    }

    void patternReleaseViewportView(final View view) {
        releaseViewportView(view);
    }

    void patternDetachViewportView(final View view) {
        detachViewportView(view);
    }

    int patternBindingGeneration() {
        return bindingGeneration();
    }

    int patternPassiveClearCount() {
        return passiveClearCount();
    }

    boolean patternIsViewportPassValid(final int gen, final int clears) {
        return isViewportPassValid(gen, clears);
    }

    void patternPostRequestLayout() {
        postRequestLayout();
    }

    boolean patternIsPassive() {
        return isPassive();
    }

    int patternPassiveSceneClipStart() {
        return passiveSceneClipStart();
    }

    int patternSelectedPosition() {
        return getSelectedPosition();
    }

    int patternFocusPositionToRestore() {
        return getFocusPositionToRestore();
    }

    int patternBoundCacheScrollDirection(final int displacement) {
        return boundCacheScrollDirection(displacement);
    }

    void patternSyncBoundCacheViewportRange(
            final int first, final int last, final int disp, final int end) {
        syncBoundCacheViewportRange(first, last, disp, end);
    }

    View patternAttachTile(
            final int pos,
            final int idx,
            final int w,
            final int h,
            final int gen,
            final int clears) {
        return attachPatternTile(pos, idx, w, h, gen, clears);
    }

    View patternViewForPosition(final int position) {
        return getViewForPosition(position);
    }

    int patternChildWidthMeasureSpec(final int position) {
        return getChildWidthMeasureSpec(position);
    }

    int patternChildHeightMeasureSpec(final int position) {
        return getChildHeightMeasureSpec(position);
    }

    boolean patternIsViewSelected(final int position) {
        return isViewSelected(position);
    }

    boolean patternIsChildMeasuredFor(final View view, final int w, final int h) {
        return isChildMeasuredFor(view, w, h);
    }

    void patternBeginGridReflow() {
        beginGridReflow();
    }

    void patternInvalidatePixelIndex() {
        invalidatePixelIndex();
    }

    void patternEndGridReflow(final boolean sections) {
        endGridReflow(sections);
    }

    void patternReconfigureSceneGeometry() {
        reconfigureSceneGeometry();
    }

    Adapter patternResolveHostAdapter() {
        return resolveHostAdapter();
    }

    int patternPolicyCellStart(final int position, final int inset) {
        return policyCellStart(position, inset);
    }

    boolean patternHasStableIdAt(final int position) {
        return hasStableIdAt(position);
    }

    long patternStableIdValueAt(final int position) {
        return stableIdValueAt(position);
    }

    AdapterViewManager patternAdapterViewManager() {
        return getAdapterViewManager();
    }
}
