// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.AdapterView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.LayoutManager;
import mobi.parchment.widget.adapterview.LayoutManagerAttributes;
import mobi.parchment.widget.adapterview.OnSelectedListener;
import mobi.parchment.widget.adapterview.PatternTileBridge;
import mobi.parchment.widget.adapterview.ScrollDirectionManager;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.SnapPosition;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

/** Layout manager for repeating mosaic patterns and sectioned {@link GridPatternView} hosts. */
public class GridPatternLayoutManager extends LayoutManager<GridPatternGroup> {

    private static final int FALLBACK_ITEM_TOP = 0;
    private static final int FALLBACK_ITEM_LEFT = 0;
    private static final int FALLBACK_ITEM_HEIGHT = 1;
    private static final int FALLBACK_ITEM_WIDTH = 1;
    private static final int NO_ITEMS = 0;
    private static final int[] NO_CHAPTER_STARTS = new int[0];
    private static final int SECTION_READ_ATTEMPTS = 2;
    private static final int MAX_POOLED_GROUPS = 16;
    private static final int CHILD_INDEX_MAP_THRESHOLD = 8;
    private static final int[] EMPTY_GROUP_ENDS = new int[0];

    private final List<GridPatternGroupDefinition> mGridPatternGroupDefinitions =
            new ArrayList<GridPatternGroupDefinition>();
    private final GridPatternGroupDefinition mFallbackGridPatternGroupDefinition;
    private int[] mGroupEnds = EMPTY_GROUP_ENDS;
    private int mGroupEndCount;
    private final ArrayList<GridPatternGroup> mGroupPool = new ArrayList<>();
    private int mNumberOfGridItemsPerRepetition;
    private final TransformedTiles mTransformedTiles;
    private final List<View> mDrawingOrder = new ArrayList<>();
    private IdentityHashMap<View, Integer> mChildIndexScratch;
    private int[] mChildDrawingIndices;
    private boolean[] mSeenChildIndices;
    private int mCustomDrawingOrderCount;
    private SectionDecorations mDecorations;
    private final PinnedHeadingZ mHeadingZ = new PinnedHeadingZ();
    private View mStickyView;
    private int mStickyStart;
    private PatternChapterIndex.PinnedHeader mStickyHeader;
    private long mStickyLeading;
    private final List<View> mPinned = new ArrayList<>();
    private final BitSet mVisibleTiles = new BitSet();
    private long[] mPixelStarts;
    private int mIndexedBreadth;
    private int[] mChapterStarts = NO_CHAPTER_STARTS;
    private int[] mRequestedChapterStarts = mChapterStarts;
    private SectionLayoutLookup<? super Adapter> mRequestedSectionLookup;
    private SectionLayoutLookup<? super Adapter> mSectionLookup;
    private boolean mSectionLookupChanged;
    private SectionRead mSectionRead;
    private boolean mRetrySections;
    private boolean mMeasuredWithChapters;
    private PatternChapterIndex.Template mChapterTemplate;
    private int mChapterBreadth;
    private PatternChapterIndex mChapters;
    private PatternChapterIndex.Pixels mChapterPixels;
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
        mTransformedTiles = new TransformedTiles(viewGroup);
        mGridPatternLayoutManagerAttributes =
                (GridPatternLayoutManagerAttributes) layoutManagerAttributes;
        final boolean isVerticalScroll = layoutManagerAttributes.isVertical();
        mFallbackGridPatternGroupDefinition =
                createFallbackGridPatternGroupDefinition(isVerticalScroll);
    }

    private static GridPatternGroupDefinition createFallbackGridPatternGroupDefinition(
            final boolean isVerticalScroll) {
        final GridPatternItemDefinition gridPatternItemDefinition =
                new GridPatternItemDefinition(
                        FALLBACK_ITEM_TOP,
                        FALLBACK_ITEM_LEFT,
                        FALLBACK_ITEM_HEIGHT,
                        FALLBACK_ITEM_WIDTH);
        final List<GridPatternItemDefinition> gridPatternItemDefinitions =
                new ArrayList<GridPatternItemDefinition>();
        gridPatternItemDefinitions.add(gridPatternItemDefinition);
        final GridPatternGroupDefinition fallback =
                new GridPatternGroupDefinition(isVerticalScroll, gridPatternItemDefinitions);
        return new GridPatternGroupDefinition(fallback, isVerticalScroll);
    }

    /**
     * Appends one repeating pattern group definition to the configured sequence.
     *
     * @param gridPatternGroupDefinition group definition to add
     */
    public void addGridPatternGroupDefinition(
            final GridPatternGroupDefinition gridPatternGroupDefinition) {
        admitGridPatternGroupDefinition(gridPatternGroupDefinition);
    }

    void setPatternChapterStarts(final int... starts) {
        final int[] requested = PatternChapterIndex.copyStarts(starts);
        if (Arrays.equals(mRequestedChapterStarts, requested)) return;
        mRequestedChapterStarts = requested;
        getViewGroup().requestLayout();
    }

    void setSectionLayoutLookup(final SectionLayoutLookup<? super Adapter> lookup) {
        if (lookup == null && mRequestedSectionLookup == null) return;
        mRequestedSectionLookup = lookup;
        mSectionLookupChanged = true;
        cancelSectionRead();
        getViewGroup().requestLayout();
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
        applyChapterConfiguration();
        if (mSectionLookup != null && mChapters == null) chapters();
        mMeasuredWithChapters = hasActiveChapters();
        super.measure(viewGroup, widthMeasureSpec, heightMeasureSpec);
    }

    private void applyChapterConfiguration() {
        final boolean newSections = mSectionLookupChanged || mRetrySections;
        final boolean newStarts =
                mRequestedSectionLookup == null && mRequestedChapterStarts != mChapterStarts;
        if (!newSections && !newStarts) return;
        final boolean regroup = newSections || activeStartsChanged();
        if (regroup) beginGridReflow();
        mChapterStarts = mRequestedChapterStarts;
        mSectionLookup = mRequestedSectionLookup;
        mSectionLookupChanged = false;
        mRetrySections = false;
        invalidatePixelIndex();
        if (regroup) endGridReflow(newSections);
        else reconfigureSceneGeometry();
    }

    @Override
    protected boolean headingKeepsEdge(
            final int heading, final int edge, final int body, final int bodyStart) {
        final PatternChapterIndex index = chapters();
        if (!index.hasPinnedHeaders() || body >= index.itemCount()) return false;
        final PatternChapterIndex.Pixels pixels = measuredChapters(index, measuredPatternBreadth());
        final long scroll =
                pixels.start(index.groupForPosition(body))
                        - (bodyStart - (long) getStartSizePadding());
        final PatternChapterIndex.PinnedHeader pin = pixels.pinnedHeaderAt(scroll);
        return pin != null && pin.mPosition == heading && pin.placedStart(scroll) - scroll == edge;
    }

    @Override
    protected int revealCellStart(final int position) {
        final int proposed = policyCellStart(position, 0);
        final PatternChapterIndex index = chapters();
        if (getCellSpacing() < 0 || !index.hasPinnedHeaders() || position >= index.itemCount()) {
            return proposed;
        }
        final PatternChapterIndex.Pixels pixels = measuredChapters(index, measuredPatternBreadth());
        final long leading =
                pixels.start(index.groupForPosition(position)) + getStartSizePadding() - proposed;
        final PatternChapterIndex.PinnedHeader heading = pixels.pinnedHeaderAt(leading);
        if (heading == null || heading.mPosition == position) return proposed;
        final long occupied = heading.placedStart(leading) + heading.mExtent - leading;
        final int inset = (int) Math.min(occupied, measuredViewport() - 1L);
        return inset > 0 ? policyCellStart(position, inset) : proposed;
    }

    @Override
    protected int itemEndInCell(final int position) {
        final PatternChapterIndex index = chapters();
        final int group = index.groupForPosition(position);
        return measuredChapters(index, measuredPatternBreadth())
                .geometry(group)
                .tile(position - index.first(group))
                .mEnd;
    }

    private int measuredViewport() {
        return isVerticalScroll()
                ? ViewGroupUtilities.getViewGroupMeasuredHeightPadding(mViewGroup)
                : ViewGroupUtilities.getViewGroupMeasuredWidthPadding(mViewGroup);
    }

    @Override
    protected long cellStartForEdge(final int position, final int edgeFromPadding) {
        final PatternChapterIndex index = chapters();
        if (index.itemCount() == 0) return getStartSizePadding();
        final int bounded = Math.min(position, index.itemCount() - 1);
        final PatternChapterIndex.Pixels pixels = measuredChapters(index, measuredPatternBreadth());
        final int group = index.groupForPosition(bounded);
        if (mGridPatternLayoutManagerAttributes.isCircularScroll()) {
            final int inset = pixels.geometry(group).tile(bounded - index.first(group)).mStart;
            return (long) getStartSizePadding() + edgeFromPadding - inset;
        }
        final long offset = pixels.scrollForTile(bounded, edgeFromPadding, measuredViewport());
        return getStartSizePadding() + pixels.start(group) - offset;
    }

    private boolean activeStartsChanged() {
        final int count = getAdapterCount();
        final int shared = Math.min(mChapterStarts.length, mRequestedChapterStarts.length);
        int i = 0;
        while (i < shared && mChapterStarts[i] == mRequestedChapterStarts[i]) i++;
        return (i < mChapterStarts.length && mChapterStarts[i] < count)
                || (i < mRequestedChapterStarts.length && mRequestedChapterStarts[i] < count);
    }

    private boolean hasActiveChapters() {
        return mSectionLookup != null
                || (mChapterStarts.length != 0 && mChapterStarts[0] < getAdapterCount());
    }

    @Override
    protected boolean hasVariableCellMembership() {
        // Drawn cells can still belong to a chapter whose lead was just removed.
        return mMeasuredWithChapters || hasActiveChapters();
    }

    @Override
    protected boolean savesItemPositionAnchor() {
        return hasActiveChapters();
    }

    @Override
    protected void invalidatePixelIndex() {
        if (mDecorations != null) mDecorations.clear();
        cancelSectionRead();
        mChapters = null;
        mChapterPixels = null;
        super.invalidatePixelIndex();
    }

    @Override
    protected boolean invalidateItemGeometry(
            final int firstPosition, final int endPosition, final boolean structureChanged) {
        if (!structureChanged || !hasVariableCellMembership()) return false;
        invalidatePixelIndex();
        return true;
    }

    private List<GridPatternGroupDefinition> chapterDefinitions() {
        return hasNoGridPatternGroupDefinition()
                ? Collections.singletonList(mFallbackGridPatternGroupDefinition)
                : mGridPatternGroupDefinitions;
    }

    PatternChapterIndex accessibilityChapters() {
        return isPassive() || mSectionLookup == null || mSectionLookupChanged || mRetrySections
                ? null
                : mChapters;
    }

    private PatternChapterIndex chapters() {
        final int count = getAdapterCount();
        if (mChapters == null || mChapters.itemCount() != count) {
            final PatternChapterIndex.Template template = chapterTemplate();
            mChapters =
                    mSectionLookup == null
                            ? new PatternChapterIndex(template, mChapterStarts, count)
                            : sectionChapters(count);
            mChapterPixels = null;
        }
        return mChapters;
    }

    private PatternChapterIndex.Template chapterTemplate() {
        if (mChapterTemplate == null) {
            mChapterTemplate =
                    new PatternChapterIndex.Template(isVerticalScroll(), chapterDefinitions());
        }
        return mChapterTemplate;
    }

    private PatternChapterIndex sectionChapters(final int count) {
        if (mSectionRead != null) {
            return new PatternChapterIndex(chapterTemplate(), NO_CHAPTER_STARTS, count);
        }
        mSectionRead = new SectionRead();
        try {
            for (int attempt = 0; attempt < SECTION_READ_ATTEMPTS; attempt++) {
                if (mSectionLookupChanged) break;
                if (mSectionLookup == null) {
                    return new PatternChapterIndex(
                            chapterTemplate(), mChapterStarts, getAdapterCount());
                }
                mSectionRead.mCancelled = false;
                final PatternChapterIndex index =
                        mSectionRead.read(chapterTemplate(), sectionAdapters(), mSectionLookup);
                if (index != null) return index;
            }
            // Android may consume a request made during measure in the current traversal.
            mRetrySections = true;
            postRequestLayout();
            return new PatternChapterIndex(chapterTemplate(), NO_CHAPTER_STARTS, getAdapterCount());
        } finally {
            mSectionRead = null;
        }
    }

    private void cancelSectionRead() {
        if (mSectionRead != null) mSectionRead.mCancelled = true;
    }

    private static final class SectionRead {
        boolean mCancelled;

        PatternChapterIndex read(
                final PatternChapterIndex.Template template,
                final Adapter[] children,
                final SectionLayoutLookup<? super Adapter> lookup) {
            final int[] counts = new int[children.length];
            final SectionLayout[] layouts = new SectionLayout[children.length];
            for (int i = 0; i < children.length && !mCancelled; i++) {
                final Adapter child = children[i];
                counts[i] = child.getCount();
                if (!mCancelled && counts[i] > 0) layouts[i] = lookup.layoutFor(child);
            }
            return mCancelled ? null : PatternChapterIndex.sections(template, counts, layouts);
        }
    }

    private Adapter[] sectionAdapters() {
        final Adapter root = ((AdapterView<?>) getViewGroup()).getAdapter();
        if (root == null) return new Adapter[0];
        if (!(root instanceof SectionAdapter)) return new Adapter[] {root};
        final SectionAdapter sections = (SectionAdapter) root;
        final Adapter[] children = new Adapter[sections.getSectionCount()];
        for (int i = 0; i < children.length; i++) {
            children[i] = sections.getSectionAdapter(i);
        }
        return children;
    }

    /**
     * Replaces all configured repeating pattern group definitions.
     *
     * @param gridPatternGroupDefinitions replacement group definitions, or {@code null} to clear
     */
    public void setGridPatternGroupDefinitions(
            final List<GridPatternGroupDefinition> gridPatternGroupDefinitions) {
        removeAllGridPatternGroupDefinitions();
        if (gridPatternGroupDefinitions == null) {
            return;
        }
        final List<GridPatternGroupDefinition> gridPatternGroupDefinitionsToAdmit =
                new ArrayList<GridPatternGroupDefinition>(gridPatternGroupDefinitions);
        for (final GridPatternGroupDefinition gridPatternGroupDefinition :
                gridPatternGroupDefinitionsToAdmit) {
            admitGridPatternGroupDefinition(gridPatternGroupDefinition);
        }
    }

    private void admitGridPatternGroupDefinition(
            final GridPatternGroupDefinition gridPatternGroupDefinition) {
        final boolean isVerticalScroll = isVerticalScroll();
        final GridPatternGroupDefinition admittedGridPatternGroupDefinition =
                new GridPatternGroupDefinition(gridPatternGroupDefinition, isVerticalScroll);
        final int numberOfItems = admittedGridPatternGroupDefinition.getNumberOfItems();
        final boolean hasNoItems = numberOfItems == NO_ITEMS;
        if (hasNoItems) {
            return;
        }
        invalidateDefinitions();
        mGridPatternGroupDefinitions.add(admittedGridPatternGroupDefinition);
        mNumberOfGridItemsPerRepetition += numberOfItems;
        if (mGroupEndCount == mGroupEnds.length) {
            mGroupEnds = Arrays.copyOf(mGroupEnds, mGroupEndCount == 0 ? 4 : mGroupEndCount * 2);
        }
        mGroupEnds[mGroupEndCount++] = mNumberOfGridItemsPerRepetition;
    }

    private void invalidateDefinitions() {
        mPixelStarts = null;
        mChapterTemplate = null;
        invalidatePixelIndex();
        reconfigureSceneGeometry();
    }

    private boolean hasNoGridPatternGroupDefinition() {
        return mGridPatternGroupDefinitions.isEmpty();
    }

    @Override
    protected boolean usesStandardCellLayout() {
        return getClass() == GridPatternLayoutManager.class;
    }

    @Override
    public View getLastView(final GridPatternGroup gridPatternGroup) {
        final View lastView = gridPatternGroup.getLastView();
        return lastView;
    }

    @Override
    public View getView(final GridPatternGroup gridPatternGroup) {
        final View representativeView = gridPatternGroup.getFirstView();
        return representativeView;
    }

    @Override
    public View getFirstView(final GridPatternGroup gridPatternGroup) {
        final View firstView = gridPatternGroup.getFirstView();
        return firstView;
    }

    @Override
    public int getCellStart(final GridPatternGroup gridPatternGroup) {
        if (isVerticalScroll()) {
            return gridPatternGroup.getTop();
        }
        return gridPatternGroup.getLeft();
    }

    @Override
    public int getCellEnd(final GridPatternGroup gridPatternGroup) {
        if (isVerticalScroll()) {
            return gridPatternGroup.getBottom();
        }
        return gridPatternGroup.getRight();
    }

    @Override
    public int getCellSize(final GridPatternGroup gridPatternGroup) {
        if (isVerticalScroll()) {
            return gridPatternGroup.getHeight();
        }
        return gridPatternGroup.getWidth();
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
        final List<View> views = gridPatternGroup.getViews();
        return views;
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
        return bindGroup(adapterPosition, null);
    }

    private GridPatternGroup bindGroup(final int adapterPosition, final PatternTileBridge tiles) {
        final GridPatternGroup gridPatternGroup = newGroup(adapterPosition);
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                gridPatternGroup.getGridPatternGroupDefinition();
        final int positionLimit =
                adapterPosition + presentItemCount(adapterPosition, gridPatternGroupDefinition);
        final PatternGeometry geometry = gridPatternGroup.geometry();
        for (int position = adapterPosition; position < positionLimit; position++) {
            final int gridPatternItemDefinitionPosition = position - adapterPosition;
            final PatternGeometry.Tile tile = geometry.tile(gridPatternItemDefinitionPosition);
            final View view = obtainTile(position, tile, tiles);
            if (view == null) break;
            gridPatternGroup.addView(view);
        }

        return gridPatternGroup;
    }

    private GridPatternGroup newGroup(final int firstPosition) {
        final GridPatternGroupDefinition definition =
                getGridPatternGroupDefinitionForCellPosition(getCellPosition(firstPosition));
        final int pooled = mGroupPool.size();
        if (pooled > 0) {
            final GridPatternGroup group = mGroupPool.remove(pooled - 1);
            group.reset(definition, getCellSpacing());
            return group;
        }
        return new GridPatternGroup(
                definition,
                mViewGroup,
                isVerticalScroll(),
                mGridPatternLayoutManagerAttributes.getRatio(),
                getCellSpacing());
    }

    @Override
    protected void recycleCellContainer(final GridPatternGroup cell) {
        if (cell == null) return;
        cell.clearForPool();
        if (cell.getClass() == GridPatternGroup.class
                && cell.matchesHost(
                        mViewGroup,
                        isVerticalScroll(),
                        mGridPatternLayoutManagerAttributes.getRatio())
                && mGroupPool.size() < MAX_POOLED_GROUPS) {
            mGroupPool.add(cell);
        }
    }

    @Override
    protected void clearCellContainerPool() {
        mGroupPool.clear();
    }

    private int presentItemCount(final int first, final GridPatternGroupDefinition definition) {
        if (hasActiveChapters()) {
            final PatternChapterIndex index = chapters();
            if (first >= index.itemCount()) return 0;
            return index.first(index.groupForPosition(first) + 1) - first;
        }
        return Math.min(definition.getNumberOfItems(), getAdapterCount() - first);
    }

    @Override
    protected GridPatternGroup getLayoutCell(final int position) {
        if (!usesViewportTiles()) {
            final PatternTileBridge tiles = overlappingTiles();
            return tiles == null ? super.getLayoutCell(position) : bindGroup(position, tiles);
        }
        final GridPatternGroup group = newGroup(position);
        final int limit = presentItemCount(position, group.getGridPatternGroupDefinition());
        group.virtualize(position, limit);
        final boolean hasStableId = hasStableIdAt(position);
        group.mHasAnchorId = hasStableId;
        group.mAnchorId = hasStableId ? stableIdValueAt(position) : 0L;
        return group;
    }

    @Override
    protected Long getAnchorId(final GridPatternGroup group) {
        if (group.firstPosition() < 0) {
            return super.getAnchorId(group);
        }
        return group.mHasAnchorId ? group.mAnchorId : null;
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
        final int representative = getRepresentativePosition(outgoing) - outgoing.firstPosition();
        final PatternGeometry.Tile from = outgoing.geometry().tile(representative);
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
        // Negative spacing allows overlapping cells whose starts need not increase.
        return getClass() == GridPatternLayoutManager.class
                && (isPassive() || getCellSpacing() >= 0);
    }

    private int measuredPatternBreadth() {
        return isVerticalScroll()
                ? ViewGroupUtilities.getViewGroupMeasuredWidthPadding(mViewGroup)
                : ViewGroupUtilities.getViewGroupMeasuredHeightPadding(mViewGroup);
    }

    private PatternChapterIndex.Pixels measuredChapters(
            final PatternChapterIndex index, final int breadth) {
        if (mChapterPixels == null || mChapterBreadth != breadth) {
            mChapterPixels =
                    index.measure(
                            breadth,
                            getCellSpacing(),
                            mGridPatternLayoutManagerAttributes.getRatio());
            mChapterBreadth = breadth;
        }
        return mChapterPixels;
    }

    @Override
    protected long getIndexedCellStart(final int cell) {
        final int breadth = measuredPatternBreadth();
        final int spacing = getCellSpacing();
        if (hasActiveChapters()) return measuredChapters(chapters(), breadth).start(cell);
        final int groups = Math.max(1, mGridPatternGroupDefinitions.size());
        if (mPixelStarts == null || mIndexedBreadth != breadth) {
            mPixelStarts = new long[groups + 1];
            for (int index = 0; index < groups; index++) {
                final GridPatternGroupDefinition definition =
                        getGridPatternGroupDefinitionForCellPosition(index);
                mPixelStarts[index + 1] =
                        mPixelStarts[index]
                                + groupExtent(definition, definition.getNumberOfItems())
                                + spacing;
            }
            mIndexedBreadth = breadth;
        }
        final int count = getCellCount();
        // The final group may contain only a prefix. Its true extent matters at the circular seam.
        if (cell == count && count > 0) {
            final int last = count - 1;
            final GridPatternGroupDefinition definition =
                    getGridPatternGroupDefinitionForCellPosition(last);
            final int present = getAdapterCount() - getFirstAdapterPositionInCell(last);
            return (last / groups) * mPixelStarts[groups]
                    + mPixelStarts[last % groups]
                    + groupExtent(definition, present)
                    + spacing;
        }
        return (cell / groups) * mPixelStarts[groups] + mPixelStarts[cell % groups];
    }

    private int groupExtent(final GridPatternGroupDefinition definition, final int count) {
        final PatternGeometry geometry =
                definition.geometry(
                        mViewGroup,
                        getCellSpacing(),
                        mGridPatternLayoutManagerAttributes.getRatio());
        return groupExtent(geometry, count);
    }

    private int groupExtent(final PatternGeometry geometry, final int count) {
        final PatternGeometry.Tile last = geometry.tile(count - 1);
        return isVerticalScroll() ? last.mOccupiedHeight : last.mOccupiedWidth;
    }

    private PatternTileBridge overlappingTiles() {
        if (getClass() != GridPatternLayoutManager.class) return null;
        final AdapterViewManager views = getAdapterViewManager();
        return views instanceof PatternTileBridge ? (PatternTileBridge) views : null;
    }

    private View obtainTile(
            final int position, final PatternGeometry.Tile tile, final PatternTileBridge tiles) {
        final int width = View.MeasureSpec.makeMeasureSpec(tile.mWidth, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(tile.mHeight, View.MeasureSpec.EXACTLY);
        if (tiles != null) return tiles.bindOverlappingTile(mViewGroup, position, width, height);
        return getAdapterViewManager().getView(mViewGroup, position, width, height);
    }

    @Override
    protected void keepFocusedChildren(final GridPatternGroup leaving) {
        if (leaving.firstPosition() < 0) return;
        final boolean heading =
                mSectionLookup != null
                        && chapters().hasPinnedHeaders()
                        && mChapters.isPinnedHeader(
                                mChapters.groupForPosition(leaving.firstPosition()));
        for (int child = leaving.getNumberOfItems() - 1; child >= 0; child--) {
            final View view = leaving.getView(child);
            if (view != mStickyView
                    && !heading
                    && !view.hasFocus()
                    && !hasAccessibilityFocus(view)
                    && view.getMatrix().isIdentity()) continue;
            leaving.remove(child);
            mPinned.add(view);
        }
    }

    @Override
    protected boolean hasPinnedChildren() {
        return !mPinned.isEmpty();
    }

    @Override
    public void destroy() {
        clearCustomDrawingOrder(false);
        super.destroy();
    }

    @Override
    protected void releasePinnedChildren() {
        if (mDecorations != null) mDecorations.clear();
        mHeadingZ.clear();
        mStickyView = null;
        mStickyHeader = null;
        mStickyLeading = 0L;
        clearCustomDrawingOrder(false);
        for (int index = 0; index < mPinned.size(); index++) {
            releaseViewportView(mPinned.get(index));
        }
        mPinned.clear();
        mTransformedTiles.clear();
    }

    @Override
    protected void regroupPinnedChildren(final View retained) {
        if (retained != null) mPinned.remove(retained);
        releasePinnedChildren();
        if (retained != null) mPinned.add(retained);
    }

    @Override
    protected View takePinnedChildForUpdate() {
        mHeadingZ.clear();
        return mPinned.isEmpty() ? null : mPinned.remove(mPinned.size() - 1);
    }

    private View takePinned(final int position) {
        for (int index = 0; index < mPinned.size(); index++) {
            if (getPosition(mPinned.get(index)) == position) return mPinned.remove(index);
        }
        return null;
    }

    /**
     * Resolves the inclusive adapter position span of in-flow pattern tiles currently intersecting
     * the padded viewport, excluding out-of-flow pinned or sticky headings.
     *
     * @param outFirstLast two-element scratch array populated with {@code [first, last]}
     * @return {@code true} when a valid visible position span was resolved
     */
    @Override
    protected boolean resolveVisibleRange(final int[] outFirstLast) {
        final int adapterCount = getAdapterCount();
        if (adapterCount <= 0 || mCells.isEmpty()) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        final int visibleStart = getStartSizePadding();
        final int laidOutSize = getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        final int visibleEnd = laidOutSize - getEndSizePadding();

        int firstVisible = INVALID_POSITION;
        int lastVisible = INVALID_POSITION;
        final int drawnCount = mCells.size();
        for (int cellIndex = 0; cellIndex < drawnCount; cellIndex++) {
            final GridPatternGroup group = mCells.get(cellIndex);
            final int groupStart = getCellStart(group);
            final int groupEnd = getCellEnd(group);
            if (groupEnd <= visibleStart || groupStart >= visibleEnd) {
                continue;
            }
            final int groupFirstPos = group.firstPosition();
            final int logicalCount = group.getLogicalItemCount();
            if (groupFirstPos < 0 || groupFirstPos >= adapterCount || logicalCount <= 0) {
                continue;
            }
            final int present = Math.min(logicalCount, adapterCount - groupFirstPos);
            final PatternGeometry geometry = group.geometry();
            int groupMin = INVALID_POSITION;
            int groupMax = INVALID_POSITION;
            if (geometry != null) {
                for (int tileIndex = 0; tileIndex < present; tileIndex++) {
                    final PatternGeometry.Tile tile = geometry.tile(tileIndex);
                    final long tileStart = (long) groupStart + tile.mStart;
                    final long tileEnd = (long) groupStart + tile.mEnd;
                    if (tileEnd > visibleStart && tileStart < visibleEnd) {
                        final int pos = groupFirstPos + tileIndex;
                        if (groupMin == INVALID_POSITION || pos < groupMin) {
                            groupMin = pos;
                        }
                        if (groupMax == INVALID_POSITION || pos > groupMax) {
                            groupMax = pos;
                        }
                    }
                }
            } else {
                groupMin = groupFirstPos;
                groupMax = groupFirstPos + present - 1;
            }
            if (groupMin != INVALID_POSITION) {
                if (firstVisible == INVALID_POSITION) {
                    firstVisible = groupMin;
                }
                lastVisible = groupMax;
            }
        }
        if (firstVisible < 0 || lastVisible < 0) {
            firstVisible = getFirstPositionInDrawnCell(mCells.get(0));
            lastVisible = getLastPositionInDrawnCell(mCells.get(drawnCount - 1));
        }
        if (firstVisible < 0 || lastVisible < 0) {
            outFirstLast[0] = INVALID_POSITION;
            outFirstLast[1] = INVALID_POSITION;
            return false;
        }
        firstVisible = Math.max(0, Math.min(adapterCount - 1, firstVisible));
        lastVisible = Math.max(0, Math.min(adapterCount - 1, lastVisible));
        if (!mGridPatternLayoutManagerAttributes.isCircularScroll() && firstVisible > lastVisible) {
            lastVisible = adapterCount - 1;
        }
        outFirstLast[0] = firstVisible;
        outFirstLast[1] = lastVisible;
        return true;
    }

    @Override
    protected int leadingEdgeRemainingPx(final int adapterScrollDirection) {
        if (mCells.isEmpty()) {
            return 0;
        }
        final int adapterCount = getAdapterCount();
        final int visibleStart = getStartSizePadding();
        final int laidOutSize = getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        final int visibleEnd = laidOutSize - getEndSizePadding();
        final int drawnCount = mCells.size();
        if (adapterScrollDirection >= 0) {
            long bestGap = Long.MAX_VALUE;
            for (int cellIndex = 0; cellIndex < drawnCount; cellIndex++) {
                final GridPatternGroup group = mCells.get(cellIndex);
                final PatternGeometry geometry = group.geometry();
                final int groupFirstPos = group.firstPosition();
                final int logicalCount = group.getLogicalItemCount();
                if (geometry == null || groupFirstPos < 0 || logicalCount <= 0) {
                    continue;
                }
                final int groupStart = getCellStart(group);
                final int present = Math.min(logicalCount, adapterCount - groupFirstPos);
                for (int tileIndex = 0; tileIndex < present; tileIndex++) {
                    final long tileStart = (long) groupStart + geometry.tile(tileIndex).mStart;
                    if (tileStart >= visibleEnd) {
                        final long gap = tileStart - visibleEnd;
                        if (gap < bestGap) {
                            bestGap = gap;
                        }
                    }
                }
            }
            if (bestGap != Long.MAX_VALUE) {
                return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, bestGap));
            }
            return super.leadingEdgeRemainingPx(adapterScrollDirection);
        }
        long bestGap = Long.MAX_VALUE;
        for (int cellIndex = 0; cellIndex < drawnCount; cellIndex++) {
            final GridPatternGroup group = mCells.get(cellIndex);
            final PatternGeometry geometry = group.geometry();
            final int groupFirstPos = group.firstPosition();
            final int logicalCount = group.getLogicalItemCount();
            if (geometry == null || groupFirstPos < 0 || logicalCount <= 0) {
                continue;
            }
            final int groupStart = getCellStart(group);
            final int present = Math.min(logicalCount, adapterCount - groupFirstPos);
            for (int tileIndex = 0; tileIndex < present; tileIndex++) {
                final long tileEnd = (long) groupStart + geometry.tile(tileIndex).mEnd;
                if (tileEnd <= visibleStart) {
                    final long gap = visibleStart - tileEnd;
                    if (gap < bestGap) {
                        bestGap = gap;
                    }
                }
            }
        }
        if (bestGap != Long.MAX_VALUE) {
            return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, bestGap));
        }
        return super.leadingEdgeRemainingPx(adapterScrollDirection);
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
        if (preparePixelIndex()
                && !mGridPatternLayoutManagerAttributes.isCircularScroll()
                && !mCells.isEmpty()
                && endDeltaPx >= startDeltaPx) {
            final int count = getAdapterCount();
            final int cellCount = getCellCount();
            if (count > 0 && cellCount > 0) {
                final GridPatternGroup firstDrawn = mCells.get(0);
                final int firstDrawnPos = getFirstPositionInDrawnCell(firstDrawn);
                if (firstDrawnPos >= 0) {
                    final int firstGroupOrdinal = getCellPosition(firstDrawnPos);
                    final long origin = getIndexedCellStart(firstGroupOrdinal);
                    final long total = getIndexedCellStart(cellCount);
                    if (origin >= 0L && total > 0L) {
                        final long currentStart =
                                origin + getStartSizePadding() - getCellStart(firstDrawn);
                        final long span = Math.max(0L, endDeltaPx - startDeltaPx);
                        long absStart = currentStart + startDeltaPx;
                        long absEnd = currentStart + endDeltaPx;
                        if (absEnd <= 0L) {
                            absStart = 0L;
                            absEnd = Math.max(1L, span);
                        } else if (absStart < 0L) {
                            absStart = 0L;
                        }
                        if (absStart >= total) {
                            absEnd = total;
                            absStart = Math.max(0L, total - Math.max(1L, span));
                        }
                        final int firstGroup =
                                findIndexedCell(Math.max(1L, absStart + 1L), cellCount);
                        final int lastGroup = findIndexedCell(Math.max(1L, absEnd), cellCount);
                        if (firstGroup >= 0 && lastGroup >= firstGroup) {
                            final int firstPos =
                                    findExtremeIntersectingTilePosition(
                                            firstGroup, absStart, absEnd, true, count);
                            final int lastPos =
                                    findExtremeIntersectingTilePosition(
                                            lastGroup, absStart, absEnd, false, count);
                            final int resolvedFirst =
                                    firstPos >= 0
                                            ? firstPos
                                            : Math.max(
                                                    0,
                                                    Math.min(
                                                            count - 1,
                                                            getFirstAdapterPositionInCell(
                                                                    firstGroup)));
                            final int resolvedLast =
                                    lastPos >= 0
                                            ? lastPos
                                            : Math.max(
                                                    resolvedFirst,
                                                    Math.min(
                                                            count - 1,
                                                            getLastAdapterPositionInCell(
                                                                    lastGroup)));
                            outFirstLast[0] = Math.max(0, Math.min(count - 1, resolvedFirst));
                            outFirstLast[1] =
                                    Math.max(outFirstLast[0], Math.min(count - 1, resolvedLast));
                            return true;
                        }
                    }
                }
            }
        }
        return super.resolvePixelRange(startDeltaPx, endDeltaPx, viewportSize, outFirstLast);
    }

    private int findExtremeIntersectingTilePosition(
            final int groupOrdinal,
            final long absStart,
            final long absEnd,
            final boolean findFirst,
            final int adapterCount) {
        final long groupStart = getIndexedCellStart(groupOrdinal);
        if (groupStart < 0L) {
            return INVALID_POSITION;
        }
        final int groupFirstPos = getFirstAdapterPositionInCell(groupOrdinal);
        if (groupFirstPos < 0 || groupFirstPos >= adapterCount) {
            return INVALID_POSITION;
        }
        final PatternGeometry geometry;
        final int present;
        if (hasActiveChapters()) {
            final PatternChapterIndex index = chapters();
            if (groupOrdinal >= index.groupCount()) {
                return INVALID_POSITION;
            }
            geometry = measuredChapters(index, measuredPatternBreadth()).geometry(groupOrdinal);
            present =
                    Math.min(
                            adapterCount - groupFirstPos,
                            index.first(groupOrdinal + 1) - groupFirstPos);
        } else {
            final GridPatternGroupDefinition definition =
                    getGridPatternGroupDefinitionForCellPosition(groupOrdinal);
            geometry =
                    definition.geometry(
                            mViewGroup,
                            getCellSpacing(),
                            mGridPatternLayoutManagerAttributes.getRatio());
            present = Math.min(definition.getNumberOfItems(), adapterCount - groupFirstPos);
        }
        int matched = INVALID_POSITION;
        for (int index = 0; index < present; index++) {
            final PatternGeometry.Tile tile = geometry.tile(index);
            final long tileStart = groupStart + tile.mStart;
            final long tileEnd = groupStart + tile.mEnd;
            if (tileEnd > absStart && tileStart < absEnd) {
                final int pos = groupFirstPos + index;
                if (findFirst) {
                    return pos;
                }
                matched = pos;
            }
        }
        return matched;
    }

    @Override
    protected boolean approachingViewportTile(final int displacement) {
        if (!usesViewportTiles() || mCells.isEmpty() || getCellSpacing() < 0) {
            return true;
        }
        final int viewportEnd = getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        final long magnitude = Math.abs((long) displacement);
        if (magnitude > viewportEnd) {
            return false;
        }
        final boolean forward = displacement < 0;
        final int edgeCellIndex = forward ? mCells.size() - 1 : 0;
        final GridPatternGroup group = mCells.get(edgeCellIndex);
        final int start = getCellStart(group);
        final long nextStart = (long) start + displacement;
        final boolean staysWithinGroupInterval =
                group.retainsStartInDirection(group.geometry(), viewportEnd, nextStart, forward);
        if (!staysWithinGroupInterval) {
            return true;
        }
        final long boundary =
                forward
                        ? (long) getCellEnd(group) + getCellSpacing()
                        : (long) start - getCellSpacing();
        final long nextEdge = forward ? (long) viewportEnd - displacement : -(long) displacement;
        if (forward) {
            return nextEdge > boundary;
        }
        return nextEdge < boundary;
    }

    @Override
    protected int findAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction) {
        return findEnteringTile(displacement, viewportEnd, eviction, INVALID_POSITION);
    }

    @Override
    protected int findSecondAdjacentPosition(
            final int displacement, final int viewportEnd, final int eviction, final int first) {
        return findEnteringTile(displacement, viewportEnd, eviction, first);
    }

    private int findEnteringTile(
            final int displacement, final int viewportEnd, final int eviction, final int skip) {
        if (Math.abs((long) displacement) > viewportEnd) return INVALID_POSITION;
        final int entering =
                tileEnteringViewport(displacement, viewportEnd, INVALID_POSITION, skip);
        if (entering == INVALID_POSITION || eviction == INVALID_POSITION || eviction == entering) {
            return entering;
        }
        if (tileEnteringViewport(-displacement, viewportEnd, eviction, INVALID_POSITION) == eviction
                || tileEnteringViewport(displacement, viewportEnd, eviction, INVALID_POSITION)
                        == eviction) {
            return INVALID_POSITION;
        }
        return entering;
    }

    private int tileEnteringViewport(
            final int displacement, final int viewportEnd, final int wanted, final int skip) {
        final boolean forward = displacement < 0;
        final GridPatternGroup group = mCells.get(forward ? mCells.size() - 1 : 0);
        final int edge = forward ? viewportEnd : 0;
        final long nextEdge = (long) edge - displacement;
        final long low = Math.min(edge, nextEdge);
        final long high = Math.max(edge, nextEdge);
        final int start = getCellStart(group);
        final int tile =
                tileIntersecting(
                        group.geometry(),
                        group.firstPosition(),
                        group.getLogicalItemCount(),
                        low - start,
                        high - start,
                        wanted,
                        skip,
                        group);
        if (tile != INVALID_POSITION) return tile;

        final long boundary =
                forward
                        ? (long) getCellEnd(group) + getCellSpacing()
                        : (long) start - getCellSpacing();
        if (forward ? high <= boundary : low >= boundary) return INVALID_POSITION;
        final int first = super.findAdjacentPosition(displacement, viewportEnd, INVALID_POSITION);
        if (first == INVALID_POSITION) return INVALID_POSITION;
        final GridPatternGroupDefinition definition =
                getGridPatternGroupDefinitionForCellPosition(getCellPosition(first));
        final int count = presentItemCount(first, definition);
        final PatternGeometry geometry =
                definition.geometry(
                        mViewGroup,
                        getCellSpacing(),
                        mGridPatternLayoutManagerAttributes.getRatio());
        final long neighborStart = forward ? boundary : boundary - groupExtent(geometry, count);
        return tileIntersecting(
                geometry,
                first,
                count,
                low - neighborStart,
                high - neighborStart,
                wanted,
                skip,
                null);
    }

    private int tileIntersecting(
            final PatternGeometry geometry,
            final int first,
            final int count,
            final long low,
            final long high,
            final int wanted,
            final int skip,
            final GridPatternGroup drawn) {
        if (wanted != INVALID_POSITION) {
            final int index = wanted - first;
            if (index < 0 || index >= count) return INVALID_POSITION;
            final PatternGeometry.Tile tile = geometry.tile(index);
            return tile.mEnd > low && tile.mStart < high ? wanted : INVALID_POSITION;
        }
        geometry.intersecting(low, high, count, mVisibleTiles);
        for (int tile = mVisibleTiles.nextSetBit(0);
                tile >= 0;
                tile = mVisibleTiles.nextSetBit(tile + 1)) {
            final int position = first + tile;
            if (position == skip) continue;
            if (drawn != null ? drawn.viewForTile(tile) == null : !isPinned(position))
                return position;
        }
        return INVALID_POSITION;
    }

    private boolean isPinned(final int position) {
        for (int index = 0; index < mPinned.size(); index++) {
            if (getPosition(mPinned.get(index)) == position) return true;
        }
        return false;
    }

    private boolean isPinnedView(final View view) {
        for (int index = 0; index < mPinned.size(); index++) {
            if (mPinned.get(index) == view) return true;
        }
        return false;
    }

    private boolean hasPinnedInRange(final GridPatternGroup group) {
        for (int index = 0; index < mPinned.size(); index++) {
            if (group.containsPosition(getPosition(mPinned.get(index)))) return true;
        }
        return false;
    }

    @Override
    protected void synchronizeViewportChildren(final int viewportEnd) {
        if (!usesViewportTiles()) return;
        final int generation = bindingGeneration();
        final int clearCount = passiveClearCount();
        synchronizeTiles(viewportEnd, generation, clearCount);
        if (mCells.isEmpty() || isViewportPassValid(generation, clearCount)) return;
        for (int index = 0; index < mCells.size(); index++) {
            mCells.get(index).invalidateViewport();
        }
        postRequestLayout();
    }

    private void synchronizeTiles(
            final int viewportEnd, final int generation, final int clearCount) {
        final boolean passive = isPassive();
        final int leadMargin = passive ? 0 : leadingAdmissionMargin();
        final int trailMargin = passive ? 0 : trailingAdmissionMargin();
        final int clipStart = passive ? passiveSceneClipStart() : -leadMargin;
        final int clipLength =
                passive ? (viewportEnd - clipStart) : (viewportEnd + leadMargin + trailMargin);
        if (!passive) mTransformedTiles.beginLayout();
        int childStart = 0;
        if (!mPinned.isEmpty() && !mCells.isEmpty()) {
            final int firstCellPosition = mCells.get(0).firstPosition();
            while (childStart < mViewGroup.getChildCount()) {
                final View leading = mViewGroup.getChildAt(childStart);
                if (!isPinnedView(leading) || getPosition(leading) >= firstCellPosition) {
                    break;
                }
                childStart++;
            }
        }
        final boolean hadPins = !mPinned.isEmpty();
        final int sticky = passive ? INVALID_POSITION : pinnedHeader();
        final View previousSticky = mStickyView;
        if (previousSticky != null && getPosition(previousSticky) != sticky) mHeadingZ.clear();
        for (int cell = 0; cell < mCells.size(); cell++) {
            final GridPatternGroup group = mCells.get(cell);
            final int first = group.firstPosition();
            final int count = group.getLogicalItemCount();
            final int start = getCellStart(group);
            final PatternGeometry geometry = group.geometry();
            final int selected = passive ? INVALID_POSITION : getSelectedPosition();
            final int restore = passive ? INVALID_POSITION : getFocusPositionToRestore();
            final int localStart = start - clipStart;
            final boolean groupHasPinned = hasPinnedInRange(group);
            final boolean groupHasRestore = group.containsPosition(restore);
            final boolean groupHasSticky = group.containsPosition(sticky);
            final boolean groupHasPreviousSticky =
                    previousSticky != null && group.viewForTile(0) == previousSticky;
            if (groupHasPreviousSticky && first != sticky) {
                placeTile(
                        previousSticky,
                        geometry.tile(0),
                        start,
                        first,
                        Placement.RETAINED,
                        generation,
                        clearCount);
                if (!isViewportPassValid(generation, clearCount)) return;
            }
            if (groupHasSticky
                    && count == 1
                    && !groupHasPinned
                    && !groupHasRestore
                    && group.retainsSingleTile(0)) {
                childStart += 1;
                continue;
            }
            final boolean ordinaryWindow =
                    !groupHasPinned
                            && !groupHasRestore
                            && !groupHasSticky
                            && !groupHasPreviousSticky;
            if (ordinaryWindow
                    && group.retainsVisibleTiles(geometry, localStart, clipLength, selected)) {
                childStart += group.getNumberOfItems();
                continue;
            }
            geometry.visibleTiles(group, localStart, clipLength, selected, mVisibleTiles);
            if (!ordinaryWindow) group.invalidateViewport();
            includeRequiredPosition(selected, first, count);
            includeRequiredPosition(restore, first, count);
            includeRequiredPosition(sticky, first, count);
            if (groupHasPinned) {
                for (int pin = 0; pin < mPinned.size(); pin++) {
                    includeRequiredPosition(getPosition(mPinned.get(pin)), first, count);
                }
            }
            if (!passive) {
                syncGroupDetachmentViewport(cell, first, viewportEnd);
            }
            final int direction = boundCacheScrollDirection(getFrameDisplacement());
            if (direction >= 0) {
                int removeChild = 0;
                while (removeChild < group.getNumberOfItems()) {
                    final int index = group.tileIndex(removeChild);
                    if (mVisibleTiles.get(index)) {
                        removeChild++;
                        continue;
                    }
                    final View view = group.getView(removeChild);
                    if (!passive
                            && (view.hasFocus()
                                    || hasAccessibilityFocus(view)
                                    || mTransformedTiles.keep(view, true))) {
                        mVisibleTiles.set(index);
                        group.invalidateViewport();
                        removeChild++;
                    } else {
                        group.remove(removeChild);
                        detachViewportView(view);
                        if (!isViewportPassValid(generation, clearCount)) return;
                    }
                }
            } else {
                for (int removeChild = group.getNumberOfItems() - 1;
                        removeChild >= 0;
                        removeChild--) {
                    final int index = group.tileIndex(removeChild);
                    if (mVisibleTiles.get(index)) continue;
                    final View view = group.getView(removeChild);
                    if (!passive
                            && (view.hasFocus()
                                    || hasAccessibilityFocus(view)
                                    || mTransformedTiles.keep(view, true))) {
                        mVisibleTiles.set(index);
                        group.invalidateViewport();
                    } else {
                        group.remove(removeChild);
                        detachViewportView(view);
                        if (!isViewportPassValid(generation, clearCount)) return;
                    }
                }
            }
            int child = 0;
            for (int index = mVisibleTiles.nextSetBit(0);
                    index >= 0;
                    index = mVisibleTiles.nextSetBit(index + 1)) {
                if (child == group.getNumberOfItems() || group.tileIndex(child) != index) {
                    final PatternGeometry.Tile tile = geometry.tile(index);
                    final int position = first + index;
                    final int targetStart = position == sticky ? mStickyStart : start;
                    View view = takePinned(position);
                    final Placement placement;
                    if (view == null) {
                        final int width =
                                View.MeasureSpec.makeMeasureSpec(
                                        tile.mWidth, View.MeasureSpec.EXACTLY);
                        final int height =
                                View.MeasureSpec.makeMeasureSpec(
                                        tile.mHeight, View.MeasureSpec.EXACTLY);
                        view =
                                PatternTileBridge.attach(
                                        this,
                                        position,
                                        childStart + child,
                                        width,
                                        height,
                                        generation,
                                        clearCount);
                        if (view == null) return;
                        placement = Placement.ENTERING;
                    } else {
                        placement = Placement.RETAINED;
                    }
                    group.insert(child, index, view);
                    placeTile(view, tile, targetStart, position, placement, generation, clearCount);
                    if (!isViewportPassValid(generation, clearCount)) return;
                }
                child++;
            }
            childStart += child;
        }
        if (passive) {
            clearCustomDrawingOrder(true);
            commitSectionDecorations();
            return;
        }
        positionPinnedChildren(childStart, sticky, generation, clearCount);
        if (!isViewportPassValid(generation, clearCount)) return;
        mStickyView = sticky == INVALID_POSITION ? null : getViewForPosition(sticky);
        if (mStickyView == null) {
            mStickyHeader = null;
        } else {
            final int delta = mStickyStart - getViewStart(mStickyView);
            if (delta != 0) getScrollDirectionManager().offsetView(mStickyView, delta);
        }
        if (mCells.isEmpty()) {
            clearCustomDrawingOrder(true);
        } else if (hadPins
                || !mPinned.isEmpty()
                || previousSticky != null
                || mStickyView != null
                || mCustomDrawingOrderCount != 0) {
            restoreDrawingOrder();
        }
        mHeadingZ.place(mViewGroup, mStickyView);
        mTransformedTiles.endLayout();
        commitSectionDecorations();
    }

    private void syncGroupDetachmentViewport(
            final int cell, final int first, final int viewportEnd) {
        int firstVisible = INVALID_POSITION;
        for (int index = 0; index < cell; index++) {
            final GridPatternGroup earlier = mCells.get(index);
            if (earlier.getNumberOfItems() > 0) {
                firstVisible = getPosition(earlier.getView(0));
                break;
            }
        }
        if (firstVisible < 0) {
            final int firstBit = mVisibleTiles.nextSetBit(0);
            if (firstBit >= 0) {
                firstVisible = first + firstBit;
            } else {
                for (int index = cell + 1; index < mCells.size(); index++) {
                    final GridPatternGroup later = mCells.get(index);
                    if (later.getNumberOfItems() > 0) {
                        firstVisible = getPosition(later.getView(0));
                        break;
                    }
                    if (later.firstPosition() >= 0) {
                        firstVisible = later.firstPosition();
                        break;
                    }
                }
            }
        }

        int lastVisible = INVALID_POSITION;
        for (int index = mCells.size() - 1; index > cell; index--) {
            final GridPatternGroup later = mCells.get(index);
            final int items = later.getNumberOfItems();
            if (items > 0) {
                lastVisible = getPosition(later.getView(items - 1));
                break;
            }
            if (later.firstPosition() >= 0) {
                lastVisible = later.firstPosition();
                break;
            }
        }
        if (lastVisible < 0) {
            final int lastLength = mVisibleTiles.length();
            if (lastLength > 0) {
                lastVisible = first + lastLength - 1;
            } else {
                for (int index = cell - 1; index >= 0; index--) {
                    final GridPatternGroup earlier = mCells.get(index);
                    final int items = earlier.getNumberOfItems();
                    if (items > 0) {
                        lastVisible = getPosition(earlier.getView(items - 1));
                        break;
                    }
                }
            }
        }

        syncBoundCacheViewportRange(firstVisible, lastVisible, getFrameDisplacement(), viewportEnd);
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
        if (mDecorations != null && !mCells.isEmpty()) {
            mDecorations.draw(
                    canvas, mStickyView, overlay, subpixelDx, subpixelDy, stationaryPinnedHeading);
        }
    }

    @Override
    protected void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final float pinnedHeadingDelta) {
        if (mDecorations != null && !mCells.isEmpty()) {
            mDecorations.draw(
                    canvas, mStickyView, overlay, subpixelDx, subpixelDy, pinnedHeadingDelta);
        }
    }

    @Override
    protected boolean isPinnedHeadingStationary() {
        return mStickyView != null && mStickyStart == getStartSizePadding();
    }

    @Override
    protected float getPinnedHeadingVisualDelta(final float renderOffset) {
        if (mStickyView == null || renderOffset == 0f || !Float.isFinite(renderOffset)) {
            return 0f;
        }
        final PatternChapterIndex.PinnedHeader header = mStickyHeader;
        if (header == null) {
            return isPinnedHeadingStationary() ? 0f : renderOffset;
        }
        final int axisSign = getScrollDirectionManager().reversed() ? -1 : 1;
        final double logicalRenderOffset = (double) axisSign * (double) renderOffset;
        final double predictedLeading = (double) mStickyLeading - logicalRenderOffset;
        final double minStart = (double) header.mNaturalStart;
        final double maxStart = (double) (header.mOccupiedEnd - header.mExtent);
        final double clamped = Math.max(minStart, Math.min(predictedLeading, maxStart));
        final double predictedLogicalStickyStart =
                (double) getStartSizePadding() + (clamped - predictedLeading);
        final double logicalDelta = predictedLogicalStickyStart - (double) mStickyStart;
        final float physicalDelta = (float) ((double) axisSign * logicalDelta);
        return (Float.isFinite(physicalDelta) && physicalDelta != 0f) ? physicalDelta : 0f;
    }

    @Override
    protected boolean consumeSectionDecorationRedraw() {
        return mDecorations != null && mDecorations.consumeRedrawNeeded();
    }

    @Override
    protected boolean hasVisibleSectionDecorations() {
        return mDecorations != null && mDecorations.hasVisibleDecorations();
    }

    private void commitSectionDecorations() {
        if (mSectionLookup == null
                || mChapters == null
                || !mChapters.hasDecorations()
                || mCells.isEmpty()
                || getCellSpacing() < 0) {
            if (mDecorations != null) mDecorations.clear();
            return;
        }
        final GridPatternGroup first = mCells.get(0);
        final long leading = contentLeading(first);
        final long cycle =
                mGridPatternLayoutManagerAttributes.isCircularScroll()
                        ? getIndexedCellStart(getCellCount())
                        : 0;
        if (mDecorations == null) mDecorations = new SectionDecorations();
        mDecorations.commit(
                mViewGroup,
                mChapterPixels,
                isVerticalScroll(),
                leading,
                cycle,
                getCellStart(first),
                getCellEnd(mCells.get(mCells.size() - 1)),
                getScrollDirectionManager().reversed(),
                leadingAdmissionMargin(),
                trailingAdmissionMargin());
    }

    private long contentLeading(final GridPatternGroup first) {
        return getIndexedCellStart(getCellPosition(first.firstPosition()))
                + getStartSizePadding()
                - getCellStart(first);
    }

    private int pinnedHeader() {
        mStickyHeader = null;
        if (mSectionLookup == null
                || mCells.isEmpty()
                || getCellSpacing() < 0
                || !chapters().hasPinnedHeaders()) return INVALID_POSITION;
        final GridPatternGroup first = mCells.get(0);
        long leading = contentLeading(first);
        if (mGridPatternLayoutManagerAttributes.isCircularScroll()) {
            final long cycle = getIndexedCellStart(getCellCount());
            if (cycle <= 0) return INVALID_POSITION;
            leading %= cycle;
            if (leading < 0) leading += cycle;
        }
        final PatternChapterIndex.PinnedHeader header = mChapterPixels.pinnedHeaderAt(leading);
        if (header == null) return INVALID_POSITION;
        mStickyHeader = header;
        mStickyLeading = leading;
        mStickyStart = (int) (getStartSizePadding() + (header.placedStart(leading) - leading));
        return header.mPosition;
    }

    @Override
    protected View getPinnedHeading() {
        return mStickyView;
    }

    @Override
    protected boolean isCollectionHeading(final int position) {
        if (mSectionLookup == null) return false;
        final PatternChapterIndex index = chapters();
        return index.isHeader(index.groupForPosition(position));
    }

    @Override
    protected int getChildDrawingOrder(final int childCount, final int drawingPosition) {
        if (drawingPosition < 0 || drawingPosition >= childCount) {
            return drawingPosition;
        }
        if (mCustomDrawingOrderCount == childCount && mChildDrawingIndices != null) {
            final int mapped = mChildDrawingIndices[drawingPosition];
            if (mapped >= 0 && mapped < childCount) {
                return mapped;
            }
        }
        if (mStickyView != null) {
            final int stickyIndex = mViewGroup.indexOfChild(mStickyView);
            if (stickyIndex >= 0 && stickyIndex < childCount) {
                if (drawingPosition == childCount - 1) return stickyIndex;
                return drawingPosition < stickyIndex ? drawingPosition : drawingPosition + 1;
            }
        }
        return drawingPosition;
    }

    private void clearCustomDrawingOrder(final boolean invalidateIfActive) {
        final boolean wasActive = mCustomDrawingOrderCount != 0;
        mCustomDrawingOrderCount = 0;
        setHostChildrenDrawingOrderEnabled(false);
        if (invalidateIfActive && wasActive) {
            mViewGroup.invalidate();
        }
    }

    private void applyCustomDrawingOrder() {
        final int childCount = mViewGroup.getChildCount();
        if (childCount <= 1) {
            clearCustomDrawingOrder(true);
            return;
        }
        final int previousCount = mCustomDrawingOrderCount;
        if (mChildDrawingIndices == null || mChildDrawingIndices.length < childCount) {
            mChildDrawingIndices = new int[childCount];
        }
        if (mSeenChildIndices == null || mSeenChildIndices.length < childCount) {
            mSeenChildIndices = new boolean[childCount];
        } else {
            Arrays.fill(mSeenChildIndices, 0, childCount, false);
        }
        IdentityHashMap<View, Integer> childIndices = null;
        if (childCount > CHILD_INDEX_MAP_THRESHOLD) {
            childIndices = mChildIndexScratch;
            if (childIndices == null) {
                childIndices = new IdentityHashMap<>(childCount);
                mChildIndexScratch = childIndices;
            } else {
                childIndices.clear();
            }
            for (int i = 0; i < childCount; i++) {
                final View child = mViewGroup.getChildAt(i);
                if (child != null) {
                    childIndices.put(child, i);
                }
            }
        }
        final int stickyIndex;
        if (mStickyView == null) {
            stickyIndex = INVALID_POSITION;
        } else if (childIndices != null) {
            final Integer mapped = childIndices.get(mStickyView);
            stickyIndex = mapped != null ? mapped.intValue() : INVALID_POSITION;
        } else {
            stickyIndex = mViewGroup.indexOfChild(mStickyView);
        }
        final boolean hasStickyChild = stickyIndex >= 0 && stickyIndex < childCount;
        final int nonStickyCount = hasStickyChild ? childCount - 1 : childCount;
        if (hasStickyChild) {
            mSeenChildIndices[stickyIndex] = true;
        }
        int out = 0;
        boolean identity = true;
        boolean changed = previousCount != childCount;
        for (int index = 0; index < mDrawingOrder.size() && out < nonStickyCount; index++) {
            final View target = mDrawingOrder.get(index);
            final int childIndex;
            if (childIndices != null) {
                final Integer mapped = target != null ? childIndices.get(target) : null;
                childIndex = mapped != null ? mapped.intValue() : INVALID_POSITION;
            } else {
                childIndex = mViewGroup.indexOfChild(target);
            }
            if (childIndex < 0 || childIndex >= childCount || mSeenChildIndices[childIndex]) {
                continue;
            }
            mSeenChildIndices[childIndex] = true;
            if (childIndex != out) identity = false;
            if (!changed && mChildDrawingIndices[out] != childIndex) changed = true;
            mChildDrawingIndices[out++] = childIndex;
        }
        if (childIndices != null) {
            childIndices.clear();
        }
        if (out < nonStickyCount) {
            for (int childIndex = 0; childIndex < childCount; childIndex++) {
                if (mSeenChildIndices[childIndex]) continue;
                if (childIndex != out) identity = false;
                if (!changed && mChildDrawingIndices[out] != childIndex) changed = true;
                mChildDrawingIndices[out++] = childIndex;
            }
        }
        if (hasStickyChild) {
            if (stickyIndex != out) identity = false;
            if (!changed && mChildDrawingIndices[out] != stickyIndex) changed = true;
            mChildDrawingIndices[out] = stickyIndex;
        }
        if (identity) {
            clearCustomDrawingOrder(true);
            return;
        }
        mCustomDrawingOrderCount = childCount;
        setHostChildrenDrawingOrderEnabled(true);
        if (changed) {
            mViewGroup.invalidate();
        }
    }

    private void restoreDrawingOrder() {
        // A translated tile from an earlier group can overlap a later tile. Preserve their
        // native draw order without detaching a focus owner or interrupting an animation.
        for (int index = 1; index < mPinned.size(); index++) {
            final View child = mPinned.get(index);
            int slot = index;
            while (slot > 0 && precedes(child, mPinned.get(slot - 1))) {
                mPinned.set(slot, mPinned.get(slot - 1));
                slot--;
            }
            mPinned.set(slot, child);
        }
        int pin = 0;
        while (pin < mPinned.size() && getViewStart(mPinned.get(pin)) < 0) {
            mDrawingOrder.add(mPinned.get(pin++));
        }
        for (int cell = 0; cell < mCells.size(); cell++) {
            final GridPatternGroup group = mCells.get(cell);
            for (int child = 0; child < group.getNumberOfItems(); child++) {
                mDrawingOrder.add(group.getView(child));
            }
        }
        while (pin < mPinned.size()) mDrawingOrder.add(mPinned.get(pin++));
        if (mViewGroup instanceof AbstractAdapterView) {
            applyCustomDrawingOrder();
        } else {
            if (mStickyView != null && mDrawingOrder.remove(mStickyView)) {
                mDrawingOrder.add(mStickyView);
            }
            int index = 0;
            while (index < mDrawingOrder.size()
                    && mViewGroup.getChildAt(index) == mDrawingOrder.get(index)) index++;
            for (; index < mDrawingOrder.size(); index++)
                mViewGroup.bringChildToFront(mDrawingOrder.get(index));
        }
        mDrawingOrder.clear();
    }

    private boolean precedes(final View first, final View second) {
        final int firstPosition = getPosition(first);
        final int secondPosition = getPosition(second);
        if (getCellPosition(firstPosition) == getCellPosition(secondPosition)) {
            return firstPosition < secondPosition;
        }
        return getViewStart(first) < getViewStart(second);
    }

    private void ensurePinned(
            final int position, final int childCount, final int generation, final int clearCount) {
        if (position < 0 || getViewForPosition(position) != null) return;
        final View view =
                PatternTileBridge.attach(
                        this,
                        position,
                        childCount + mPinned.size(),
                        getChildWidthMeasureSpec(position),
                        getChildHeightMeasureSpec(position),
                        generation,
                        clearCount);
        if (view != null) mPinned.add(view);
    }

    private void positionPinnedChildren(
            final int childCount, final int sticky, final int generation, final int clearCount) {
        if (mCells.isEmpty()) return;
        final int restore = getFocusPositionToRestore();
        final int retained = mPinned.size();
        ensurePinned(restore, childCount, generation, clearCount);
        if (!isViewportPassValid(generation, clearCount)) return;
        ensurePinned(sticky, childCount, generation, clearCount);
        if (!isViewportPassValid(generation, clearCount)) return;
        if (mPinned.isEmpty()) return;
        final GridPatternGroup first = mCells.get(0);
        final long origin = getIndexedCellStart(getCellPosition(first.firstPosition()));
        for (int index = mPinned.size() - 1; index >= 0; index--) {
            final View view = mPinned.get(index);
            final int position = getPosition(view);
            final int cell = getCellPosition(position);
            final int cellStart;
            if (position == sticky) {
                cellStart = mStickyStart;
            } else {
                long relative = getIndexedCellStart(cell) - origin;
                if (mGridPatternLayoutManagerAttributes.isCircularScroll()) {
                    final long cycle = getIndexedCellStart(getCellCount());
                    if (relative > cycle / 2) relative -= cycle;
                    else if (relative < -cycle / 2) relative += cycle;
                }
                final long offset = getCellStart(first) + relative;
                cellStart =
                        (int)
                                Math.max(
                                        -Integer.MAX_VALUE / 2,
                                        Math.min(Integer.MAX_VALUE / 2, offset));
            }
            final GridPatternGroupDefinition definition =
                    getGridPatternGroupDefinitionForCellPosition(cell);
            final PatternGeometry geometry =
                    definition.geometry(
                            mViewGroup,
                            getCellSpacing(),
                            mGridPatternLayoutManagerAttributes.getRatio());
            final PatternGeometry.Tile tile =
                    geometry.tile(position - getFirstAdapterPositionInCell(cell));
            final Placement placement = index < retained ? Placement.RETAINED : Placement.ENTERING;
            placeTile(view, tile, cellStart, position, placement, generation, clearCount);
            if (!isViewportPassValid(generation, clearCount)) return;
            if (position != sticky
                    && position != restore
                    && !view.hasFocus()
                    && !hasAccessibilityFocus(view)
                    && !mTransformedTiles.keep(view, false)) {
                mPinned.remove(index);
                detachViewportView(view);
                if (!isViewportPassValid(generation, clearCount)) return;
            }
        }
    }

    private void includeRequiredPosition(final int position, final int first, final int count) {
        final int index = position - first;
        if (index >= 0 && index < count) mVisibleTiles.set(index);
    }

    @Override
    protected void offsetCell(final GridPatternGroup group, final int displacement) {
        final int start = getCellStart(group);
        group.setStartOffset(start + displacement);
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
        final PatternTileBridge tiles = cellSpacing < 0 && !isPassive() ? overlappingTiles() : null;
        final boolean active = tiles != null && isViewportPassValid(generation, clearCount);
        if (active) {
            for (int child = 0; child < gridPatternGroup.getNumberOfItems(); child++) {
                final PatternGeometry.Tile tile = geometry.tile(gridPatternGroup.tileIndex(child));
                tiles.measureOverlappingTile(
                        mViewGroup, gridPatternGroup.getView(child), tile.mWidth, tile.mHeight);
                if (!isViewportPassValid(generation, clearCount)) return;
            }
        }
        for (int child = 0; child < gridPatternGroup.getNumberOfItems(); child++) {
            final int index = gridPatternGroup.tileIndex(child);
            placeTile(
                    gridPatternGroup.getView(child),
                    geometry.tile(index),
                    cellStart,
                    firstAdapterPositionInCell + index,
                    active ? Placement.ENTERING : Placement.CELL,
                    generation,
                    clearCount);
            if (active && !isViewportPassValid(generation, clearCount)) return;
        }
    }

    private enum Placement {
        CELL,
        ENTERING,
        RETAINED
    }

    private void placeTile(
            final View view,
            final PatternGeometry.Tile tile,
            final int cellStart,
            final int position,
            final Placement placement,
            final int generation,
            final int clearCount) {
        final boolean vertical = isVerticalScroll();
        final int breadthStart = getStartBreadthPadding();
        final int logicalLeft = (vertical ? breadthStart : cellStart) + tile.mLeft;
        final int logicalTop = (vertical ? cellStart : breadthStart) + tile.mTop;
        final ScrollDirectionManager direction = getScrollDirectionManager();
        final int left;
        final int top;
        final int right;
        final int bottom;
        if (vertical) {
            left = logicalLeft;
            right = logicalLeft + tile.mWidth;
            top = direction.start(logicalTop, logicalTop + tile.mHeight);
            bottom = direction.end(logicalTop, logicalTop + tile.mHeight);
        } else {
            left = direction.start(logicalLeft, logicalLeft + tile.mWidth);
            right = direction.end(logicalLeft, logicalLeft + tile.mWidth);
            top = logicalTop;
            bottom = logicalTop + tile.mHeight;
        }
        final boolean selected = isViewSelected(position);
        if (view.isSelected() != selected) {
            view.setSelected(selected);
            if (placement != Placement.CELL && !isViewportPassValid(generation, clearCount)) return;
        }
        final int width = right - left;
        final int height = bottom - top;
        if (placement == Placement.RETAINED) {
            final int widthSpec =
                    View.MeasureSpec.makeMeasureSpec(width, getChildWidthMeasureSpecMode());
            final int heightSpec =
                    View.MeasureSpec.makeMeasureSpec(height, getChildHeightMeasureSpecMode());
            final boolean measured = isChildMeasuredFor(view, widthSpec, heightSpec);
            if (measured
                    && view.isLaidOut()
                    && view.getWidth() == width
                    && view.getHeight() == height) {
                final int dx = left - view.getLeft();
                final int dy = top - view.getTop();
                direction.offsetView(view, dx, dy);
                return;
            }
            if (!measured) {
                getAdapterViewManager().measureView(view, widthSpec, heightSpec);
                if (!isViewportPassValid(generation, clearCount)) return;
            }
        }
        view.layout(left, top, right, bottom);
    }

    @Override
    protected int getChildHeightMeasureSpecSize(final int adapterPosition) {
        final int cellPosition = getCellPosition(adapterPosition);
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                getGridPatternGroupDefinitionForCellPosition(cellPosition);
        final int firstAdapterPosition = getFirstAdapterPositionInCell(cellPosition);
        final int gridItemPosition = adapterPosition - firstAdapterPosition;
        final int cellSpacing = getCellSpacing();
        final float ratio = mGridPatternLayoutManagerAttributes.getRatio();
        final ViewGroup viewGroup = getViewGroup();
        final PatternGeometry geometry =
                gridPatternGroupDefinition.geometry(viewGroup, cellSpacing, ratio);
        return geometry.tile(gridItemPosition).mHeight;
    }

    @Override
    protected int getChildWidthMeasureSpecSize(final int adapterPosition) {
        final int cellPosition = getCellPosition(adapterPosition);
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                getGridPatternGroupDefinitionForCellPosition(cellPosition);
        final int firstAdapterPosition = getFirstAdapterPositionInCell(cellPosition);
        final int gridItemPosition = adapterPosition - firstAdapterPosition;
        final int cellSpacing = getCellSpacing();
        final float ratio = mGridPatternLayoutManagerAttributes.getRatio();
        final ViewGroup viewGroup = getViewGroup();
        final PatternGeometry geometry =
                gridPatternGroupDefinition.geometry(viewGroup, cellSpacing, ratio);
        return geometry.tile(gridItemPosition).mWidth;
    }

    @Override
    protected int getCellBreadthUnits(final int cell) {
        final GridPatternGroupDefinition group = getGridPatternGroupDefinitionForCellPosition(cell);
        return isVerticalScroll() ? group.getWidth() : group.getHeight();
    }

    @Override
    protected int getCollectionBreadth() {
        if (hasActiveChapters()) return chapters().breadth();
        int maximum = 1;
        final int used = Math.min(getCellCount(), mGridPatternGroupDefinitions.size());
        for (int index = 0; index < used; index++) {
            maximum = Math.max(maximum, getCellBreadthUnits(index));
        }
        return maximum;
    }

    @Override
    protected long getCollectionLine(final int cell) {
        if (hasActiveChapters()) return chapters().line(cell);
        if (hasNoGridPatternGroupDefinition()) return cell;
        final int groups = mGridPatternGroupDefinitions.size();
        final int cycles = cell / groups;
        final int remainder = cell % groups;
        long line = 0;
        for (int index = 0; index < groups; index++) {
            final GridPatternGroupDefinition group = mGridPatternGroupDefinitions.get(index);
            final int length = isVerticalScroll() ? group.getHeight() : group.getWidth();
            final long occurrences = (long) cycles + (index < remainder ? 1 : 0);
            line += occurrences * length;
        }
        return line;
    }

    @Override
    protected void getItemBoundsInCell(final int position, final Rect bounds) {
        final int cell = getCellPosition(position);
        final int index = position - getFirstAdapterPositionInCell(cell);
        final GridPatternGroupDefinition group = getGridPatternGroupDefinitionForCellPosition(cell);
        final GridPatternItemDefinition item = group.itemAt(index);
        final int left = item.getLeft();
        final int top = item.getTop();
        bounds.set(left, top, left + item.getWidth(), top + item.getHeight());
    }

    private GridPatternGroupDefinition getGridPatternGroupDefinitionForCellPosition(
            final int cellPosition) {
        if (hasActiveChapters()) {
            final PatternChapterIndex index = chapters();
            return index.groupCount() == 0
                    ? mFallbackGridPatternGroupDefinition
                    : index.definition(cellPosition);
        }
        if (hasNoGridPatternGroupDefinition()) return mFallbackGridPatternGroupDefinition;
        final int gridPatternGroupDefinitionCount = mGridPatternGroupDefinitions.size();
        final int gridPatternGroupDefinitionPosition =
                cellPosition % gridPatternGroupDefinitionCount;
        return mGridPatternGroupDefinitions.get(gridPatternGroupDefinitionPosition);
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
        final GridPatternGroupDefinition gridPatternGroupDefinition =
                gridPatternGroup.getGridPatternGroupDefinition();
        final AdapterViewManager adapterViewManager = getAdapterViewManager();
        final int cellSpacing = getCellSpacing();
        final float ratio = mGridPatternLayoutManagerAttributes.getRatio();
        final PatternGeometry geometry =
                gridPatternGroupDefinition.geometry(viewGroup, cellSpacing, ratio);
        final int generation = bindingGeneration();
        final int clearCount = passiveClearCount();
        for (int index = 0; index < gridPatternGroup.getNumberOfItems(); index++) {
            final View view = gridPatternGroup.getView(index);
            final PatternGeometry.Tile tile = geometry.tile(gridPatternGroup.tileIndex(index));
            final int maxMeasureWidth = tile.mWidth;
            final int maxMeasureHeight = tile.mHeight;
            final int widthMeasureSpec =
                    View.MeasureSpec.makeMeasureSpec(
                            maxMeasureWidth, getChildWidthMeasureSpecMode());
            final int heightMeasureSpec =
                    View.MeasureSpec.makeMeasureSpec(
                            maxMeasureHeight, getChildHeightMeasureSpecMode());

            adapterViewManager.measureView(view, widthMeasureSpec, heightMeasureSpec);
            if (generation != bindingGeneration() || clearCount != passiveClearCount()) return;
        }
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
        if (hasActiveChapters()) {
            final PatternChapterIndex index = chapters();
            return index.first(Math.min(cellPosition, index.groupCount()));
        }
        if (hasNoGridPatternGroupDefinition()) {
            return cellPosition;
        }
        final int gridPatternGroupDefinitionSize = mGridPatternGroupDefinitions.size();
        final int gridPatternGroupDefinitionsRepeated =
                cellPosition / gridPatternGroupDefinitionSize;
        final int gridPatternGroupDefinitionPosition =
                cellPosition % gridPatternGroupDefinitionSize;

        final int adapterPositionOffset =
                gridPatternGroupDefinitionPosition <= 0
                        ? 0
                        : mGroupEnds[gridPatternGroupDefinitionPosition - 1];

        final int adapterPosition =
                gridPatternGroupDefinitionsRepeated * mNumberOfGridItemsPerRepetition
                        + adapterPositionOffset;

        return adapterPosition;
    }

    @Override
    protected int getDrawPosition(
            final List<GridPatternGroup> gridPatternGroups, final int drawCellPosition) {

        int drawPosition = 0;

        for (int index = 0; index < drawCellPosition; index++) {
            final GridPatternGroup gridPatternGroup = gridPatternGroups.get(index);
            final int numberOfItems = gridPatternGroup.getNumberOfItems();
            drawPosition += numberOfItems;
        }

        return drawPosition;
    }

    @Override
    protected int getLastAdapterPositionInCell(final int cellPosition) {
        if (hasActiveChapters()) return getFirstAdapterPositionInCell(cellPosition + 1) - 1;
        if (hasNoGridPatternGroupDefinition()) {
            return cellPosition;
        }
        final int gridPatternGroupDefinitionSize = mGridPatternGroupDefinitions.size();
        final int gridPatternGroupDefinitionsRepeated =
                cellPosition / gridPatternGroupDefinitionSize;
        final int gridPatternGroupDefinitionPosition =
                cellPosition % gridPatternGroupDefinitionSize;

        final int end =
                gridPatternGroupDefinitionPosition < 0
                        ? 0
                        : mGroupEnds[gridPatternGroupDefinitionPosition];
        final long start =
                (long) gridPatternGroupDefinitionsRepeated * mNumberOfGridItemsPerRepetition;
        return (int) Math.min(Integer.MAX_VALUE, start + end - 1);
    }

    @Override
    protected int getCellCount() {
        if (hasActiveChapters()) {
            final int groups = chapters().groupCount();
            return groups == 0 ? -1 : groups;
        }
        final AdapterViewManager adapterViewManager = getAdapterViewManager();
        final int adapterCount = adapterViewManager.getAdapterCount();
        if (adapterCount <= 0) {
            return -1;
        }

        final int endPosition = Math.max(0, adapterCount - 1);
        return getCellPosition(endPosition) + 1;
    }

    @Override
    public int getCellPosition(final int adapterPosition) {
        if (hasActiveChapters()) return Math.max(0, chapters().groupForPosition(adapterPosition));
        if (hasNoGridPatternGroupDefinition()) {
            return adapterPosition;
        }
        final int adapterPositionOffset = adapterPosition % mNumberOfGridItemsPerRepetition;
        final int numberOfRepetitions = adapterPosition / mNumberOfGridItemsPerRepetition;

        int first = 0;
        int last = mGroupEndCount - 1;
        while (first < last) {
            final int middle = first + (last - first) / 2;
            if (adapterPositionOffset < mGroupEnds[middle]) {
                last = middle;
            } else {
                first = middle + 1;
            }
        }
        final int numberOfCellsRepeated = numberOfRepetitions * mGridPatternGroupDefinitions.size();
        final int cellPosition = numberOfCellsRepeated + first;
        return cellPosition;
    }

    /** Clears all configured repeating pattern group definitions and rebuilds drawn cells. */
    public void clearGridPatternGroupDefinition() {
        if (hasNoGridPatternGroupDefinition()) return;
        final int firstPosition = getFirstDrawnAdapterPosition();
        removeAllGridPatternGroupDefinitions();
        rebuildCellsAt(firstPosition);
    }

    private void removeAllGridPatternGroupDefinitions() {
        invalidateDefinitions();
        mGroupEndCount = 0;
        mGridPatternGroupDefinitions.clear();
        mNumberOfGridItemsPerRepetition = NO_ITEMS;
    }
}
