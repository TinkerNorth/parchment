// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.utilities.ViewGroupUtilities;

/**
 * Owns chapter/section lookup, chapter index materialization, and indexed pixel-start tables for
 * {@link GridPatternLayoutManager}.
 */
final class PatternChapterCoordinator {
    private static final int NO_ITEMS = 0;
    private static final int[] EMPTY_GROUP_ENDS = new int[0];
    private static final int[] NO_CHAPTER_STARTS = new int[0];
    private static final int SECTION_READ_ATTEMPTS = 2;
    private static final int MAX_POOLED_GROUPS = 16;

    private final GridPatternLayoutManager mLayout;
    private final ViewGroup mViewGroup;
    private final GridPatternLayoutManagerAttributes mAttributes;
    private List<GridPatternGroupDefinition> mDefinitions =
            new ArrayList<GridPatternGroupDefinition>();
    private final GridPatternGroupDefinition mFallbackDefinition;
    private int[] mGroupEnds = EMPTY_GROUP_ENDS;
    private int mGroupEndCount;
    private int mItemsPerRepetition;
    private final ArrayList<GridPatternGroup> mGroupPool = new ArrayList<>();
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

    PatternChapterCoordinator(
            final GridPatternLayoutManager layout,
            final ViewGroup viewGroup,
            final GridPatternLayoutManagerAttributes attributes) {
        mLayout = layout;
        mViewGroup = viewGroup;
        mAttributes = attributes;
        mFallbackDefinition = createFallbackDefinition(attributes.isVertical());
    }

    private static GridPatternGroupDefinition createFallbackDefinition(final boolean vertical) {
        final List<GridPatternItemDefinition> items = new ArrayList<GridPatternItemDefinition>(1);
        items.add(new GridPatternItemDefinition(0, 0, 1, 1));
        final GridPatternGroupDefinition fallback = new GridPatternGroupDefinition(vertical, items);
        return new GridPatternGroupDefinition(fallback, vertical);
    }

    List<GridPatternGroupDefinition> chapterDefinitions() {
        return mDefinitions.isEmpty()
                ? Collections.singletonList(mFallbackDefinition)
                : mDefinitions;
    }

    boolean hasDefinitions() {
        return !mDefinitions.isEmpty();
    }

    void setDefinitions(final List<GridPatternGroupDefinition> definitions) {
        removeAllDefinitions();
        if (definitions == null) return;
        final List<GridPatternGroupDefinition> toAdmit =
                new ArrayList<GridPatternGroupDefinition>(definitions);
        for (final GridPatternGroupDefinition definition : toAdmit) {
            admitDefinition(definition);
        }
    }

    void admitDefinition(final GridPatternGroupDefinition definition) {
        final GridPatternGroupDefinition admitted =
                new GridPatternGroupDefinition(definition, mLayout.isVerticalScroll());
        final int numberOfItems = admitted.getNumberOfItems();
        if (numberOfItems == NO_ITEMS) return;
        invalidateAllDefinitions();
        mDefinitions.add(admitted);
        mItemsPerRepetition += numberOfItems;
        if (mGroupEndCount == mGroupEnds.length) {
            mGroupEnds = Arrays.copyOf(mGroupEnds, mGroupEndCount == 0 ? 4 : mGroupEndCount * 2);
        }
        mGroupEnds[mGroupEndCount++] = mItemsPerRepetition;
    }

    void removeAllDefinitions() {
        invalidateAllDefinitions();
        mGroupEndCount = 0;
        mDefinitions.clear();
        mItemsPerRepetition = NO_ITEMS;
    }

    private void invalidateAllDefinitions() {
        invalidateDefinitions();
        mLayout.patternInvalidatePixelIndex();
        mLayout.patternReconfigureSceneGeometry();
    }

    GridPatternGroupDefinition definitionForCellPosition(final int cellPosition) {
        if (hasActiveChapters()) {
            final PatternChapterIndex index = chapters();
            return index.groupCount() == 0 ? mFallbackDefinition : index.definition(cellPosition);
        }
        if (mDefinitions.isEmpty()) return mFallbackDefinition;
        return mDefinitions.get(cellPosition % mDefinitions.size());
    }

    int getCollectionBreadth() {
        if (hasActiveChapters()) return chapters().breadth();
        int maximum = 1;
        final int used = Math.min(mLayout.patternCellCount(), mDefinitions.size());
        for (int index = 0; index < used; index++) {
            final GridPatternGroupDefinition group = definitionForCellPosition(index);
            maximum =
                    Math.max(
                            maximum,
                            mLayout.isVerticalScroll() ? group.getWidth() : group.getHeight());
        }
        return maximum;
    }

    int getFirstAdapterPositionInCell(final int cellPosition) {
        if (hasActiveChapters()) {
            final PatternChapterIndex index = chapters();
            return index.first(Math.min(cellPosition, index.groupCount()));
        }
        if (mDefinitions.isEmpty()) return cellPosition;
        final int count = mDefinitions.size();
        final int offset = cellPosition % count;
        return (cellPosition / count) * mItemsPerRepetition
                + (offset <= 0 ? 0 : mGroupEnds[offset - 1]);
    }

    int getLastAdapterPositionInCell(final int cellPosition) {
        if (hasActiveChapters()) return getFirstAdapterPositionInCell(cellPosition + 1) - 1;
        if (mDefinitions.isEmpty()) return cellPosition;
        final int count = mDefinitions.size();
        final int offset = cellPosition % count;
        final int end = offset < 0 ? 0 : mGroupEnds[offset];
        final long start = (long) (cellPosition / count) * mItemsPerRepetition;
        return (int) Math.min(Integer.MAX_VALUE, start + end - 1);
    }

    int getCellCount() {
        if (hasActiveChapters()) {
            final int groups = chapters().groupCount();
            return groups == 0 ? -1 : groups;
        }
        final int adapterCount = mLayout.patternAdapterViewManager().getAdapterCount();
        return adapterCount <= 0 ? -1 : getCellPosition(Math.max(0, adapterCount - 1)) + 1;
    }

    int getCellPosition(final int adapterPosition) {
        if (hasActiveChapters()) {
            return Math.max(0, chapters().groupForPosition(adapterPosition));
        }
        if (mDefinitions.isEmpty()) return adapterPosition;
        final int offset = adapterPosition % mItemsPerRepetition;
        int first = 0;
        int last = mGroupEndCount - 1;
        while (first < last) {
            final int middle = first + (last - first) / 2;
            if (offset < mGroupEnds[middle]) last = middle;
            else first = middle + 1;
        }
        return (adapterPosition / mItemsPerRepetition) * mDefinitions.size() + first;
    }

    long getIndexedCellStart(final int cell) {
        return getIndexedCellStart(cell, mDefinitions);
    }

    long getCollectionLine(final int cell) {
        return getCollectionLine(cell, mDefinitions);
    }

    List<GridPatternGroup> groupPoolForTest() {
        return mGroupPool;
    }

    void setPatternChapterStarts(final int... starts) {
        final int[] requested = PatternChapterIndex.copyStarts(starts);
        if (Arrays.equals(mRequestedChapterStarts, requested)) return;
        mRequestedChapterStarts = requested;
        mViewGroup.requestLayout();
    }

    void setSectionLayoutLookup(final SectionLayoutLookup<? super Adapter> lookup) {
        if (lookup == null && mRequestedSectionLookup == null) return;
        mRequestedSectionLookup = lookup;
        mSectionLookupChanged = true;
        cancelSectionRead();
        mViewGroup.requestLayout();
    }

    boolean hasSectionLookup() {
        return mSectionLookup != null;
    }

    PatternChapterIndex currentChapters() {
        return mChapters;
    }

    PatternChapterIndex.Pixels chapterPixels() {
        return mChapterPixels;
    }

    void onMeasureStart() {
        applyChapterConfiguration();
        if (mSectionLookup != null && mChapters == null) chapters();
        mMeasuredWithChapters = hasActiveChapters();
    }

    private void applyChapterConfiguration() {
        final boolean newSections = mSectionLookupChanged || mRetrySections;
        final boolean newStarts =
                mRequestedSectionLookup == null && mRequestedChapterStarts != mChapterStarts;
        if (!newSections && !newStarts) return;
        final boolean regroup = newSections || activeStartsChanged();
        if (regroup) mLayout.patternBeginGridReflow();
        mChapterStarts = mRequestedChapterStarts;
        mSectionLookup = mRequestedSectionLookup;
        mSectionLookupChanged = false;
        mRetrySections = false;
        mLayout.patternInvalidatePixelIndex();
        if (regroup) mLayout.patternEndGridReflow(newSections);
        else mLayout.patternReconfigureSceneGeometry();
    }

    private boolean activeStartsChanged() {
        final int count = mLayout.getAdapterCount();
        final int shared = Math.min(mChapterStarts.length, mRequestedChapterStarts.length);
        int i = 0;
        while (i < shared && mChapterStarts[i] == mRequestedChapterStarts[i]) i++;
        return (i < mChapterStarts.length && mChapterStarts[i] < count)
                || (i < mRequestedChapterStarts.length && mRequestedChapterStarts[i] < count);
    }

    boolean hasActiveChapters() {
        return mSectionLookup != null
                || (mChapterStarts.length != 0 && mChapterStarts[0] < mLayout.getAdapterCount());
    }

    boolean hasVariableCellMembership() {
        return mMeasuredWithChapters || hasActiveChapters();
    }

    void invalidatePixelIndex() {
        cancelSectionRead();
        mChapters = null;
        mChapterPixels = null;
    }

    void invalidateDefinitions() {
        mPixelStarts = null;
        mChapterTemplate = null;
    }

    PatternChapterIndex accessibilityChapters() {
        return mLayout.patternIsPassive()
                        || mSectionLookup == null
                        || mSectionLookupChanged
                        || mRetrySections
                ? null
                : mChapters;
    }

    PatternChapterIndex chapters() {
        final int count = mLayout.getAdapterCount();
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
                    new PatternChapterIndex.Template(
                            mLayout.isVerticalScroll(), mLayout.chapterDefinitions());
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
                            chapterTemplate(), mChapterStarts, mLayout.getAdapterCount());
                }
                mSectionRead.mCancelled = false;
                final PatternChapterIndex index =
                        mSectionRead.read(chapterTemplate(), sectionAdapters(), mSectionLookup);
                if (index != null) return index;
            }
            mRetrySections = true;
            mLayout.patternPostRequestLayout();
            return new PatternChapterIndex(
                    chapterTemplate(), NO_CHAPTER_STARTS, mLayout.getAdapterCount());
        } finally {
            mSectionRead = null;
        }
    }

    private void cancelSectionRead() {
        if (mSectionRead != null) mSectionRead.mCancelled = true;
    }

    private Adapter[] sectionAdapters() {
        final Adapter root = mLayout.patternResolveHostAdapter();
        if (root == null) return new Adapter[0];
        if (!(root instanceof SectionAdapter)) return new Adapter[] {root};
        final SectionAdapter sections = (SectionAdapter) root;
        final Adapter[] children = new Adapter[sections.getSectionCount()];
        for (int i = 0; i < children.length; i++) {
            children[i] = sections.getSectionAdapter(i);
        }
        return children;
    }

    int measuredPatternBreadth() {
        return mLayout.isVerticalScroll()
                ? ViewGroupUtilities.getViewGroupMeasuredWidthPadding(mViewGroup)
                : ViewGroupUtilities.getViewGroupMeasuredHeightPadding(mViewGroup);
    }

    private int measuredViewport() {
        return mLayout.isVerticalScroll()
                ? ViewGroupUtilities.getViewGroupMeasuredHeightPadding(mViewGroup)
                : ViewGroupUtilities.getViewGroupMeasuredWidthPadding(mViewGroup);
    }

    PatternChapterIndex.Pixels measuredChapters(
            final PatternChapterIndex index, final int breadth) {
        if (mChapterPixels == null || mChapterBreadth != breadth) {
            mChapterPixels =
                    index.measure(breadth, mLayout.getCellSpacing(), mAttributes.getRatio());
            mChapterBreadth = breadth;
        }
        return mChapterPixels;
    }

    boolean headingKeepsEdge(
            final int heading, final int edge, final int body, final int bodyStart) {
        final PatternChapterIndex index = chapters();
        if (!index.hasPinnedHeaders() || body >= index.itemCount()) return false;
        final PatternChapterIndex.Pixels pixels = measuredChapters(index, measuredPatternBreadth());
        final long scroll =
                pixels.start(index.groupForPosition(body))
                        - (bodyStart - (long) mLayout.patternStartSizePadding());
        final PatternChapterIndex.PinnedHeader pin = pixels.pinnedHeaderAt(scroll);
        return pin != null && pin.mPosition == heading && pin.placedStart(scroll) - scroll == edge;
    }

    int revealCellStart(final int position) {
        final int proposed = mLayout.patternPolicyCellStart(position, 0);
        final PatternChapterIndex index = chapters();
        if (mLayout.getCellSpacing() < 0
                || !index.hasPinnedHeaders()
                || position >= index.itemCount()) {
            return proposed;
        }
        final PatternChapterIndex.Pixels pixels = measuredChapters(index, measuredPatternBreadth());
        final long leading =
                pixels.start(index.groupForPosition(position))
                        + mLayout.patternStartSizePadding()
                        - proposed;
        final PatternChapterIndex.PinnedHeader heading = pixels.pinnedHeaderAt(leading);
        if (heading == null || heading.mPosition == position) return proposed;
        final long occupied = heading.placedStart(leading) + heading.mExtent - leading;
        final int inset = (int) Math.min(occupied, measuredViewport() - 1L);
        return inset > 0 ? mLayout.patternPolicyCellStart(position, inset) : proposed;
    }

    int itemEndInCell(final int position) {
        final PatternChapterIndex index = chapters();
        final int group = index.groupForPosition(position);
        return measuredChapters(index, measuredPatternBreadth())
                .geometry(group)
                .tile(position - index.first(group))
                .mEnd;
    }

    long cellStartForEdge(final int position, final int edgeFromPadding) {
        final PatternChapterIndex index = chapters();
        if (index.itemCount() == 0) return mLayout.patternStartSizePadding();
        final int bounded = Math.min(position, index.itemCount() - 1);
        final PatternChapterIndex.Pixels pixels = measuredChapters(index, measuredPatternBreadth());
        final int group = index.groupForPosition(bounded);
        if (mAttributes.isCircularScroll()) {
            final int inset = pixels.geometry(group).tile(bounded - index.first(group)).mStart;
            return (long) mLayout.patternStartSizePadding() + edgeFromPadding - inset;
        }
        final long offset = pixels.scrollForTile(bounded, edgeFromPadding, measuredViewport());
        return mLayout.patternStartSizePadding() + pixels.start(group) - offset;
    }

    long getIndexedCellStart(final int cell, final List<GridPatternGroupDefinition> definitions) {
        final int breadth = measuredPatternBreadth();
        final int spacing = mLayout.getCellSpacing();
        if (hasActiveChapters()) return measuredChapters(chapters(), breadth).start(cell);
        final int groups = Math.max(1, definitions.size());
        if (mPixelStarts == null || mIndexedBreadth != breadth) {
            mPixelStarts = new long[groups + 1];
            for (int index = 0; index < groups; index++) {
                final GridPatternGroupDefinition definition =
                        mLayout.definitionForCellPosition(index);
                mPixelStarts[index + 1] =
                        mPixelStarts[index]
                                + mLayout.groupExtent(
                                        mLayout.geometryFor(definition),
                                        definition.getNumberOfItems())
                                + spacing;
            }
            mIndexedBreadth = breadth;
        }
        final int count = mLayout.patternCellCount();
        if (cell == count && count > 0) {
            final int last = count - 1;
            final GridPatternGroupDefinition definition = mLayout.definitionForCellPosition(last);
            final int present =
                    mLayout.getAdapterCount() - mLayout.patternFirstAdapterPositionInCell(last);
            return (last / groups) * mPixelStarts[groups]
                    + mPixelStarts[last % groups]
                    + mLayout.groupExtent(mLayout.geometryFor(definition), present)
                    + spacing;
        }
        return (cell / groups) * mPixelStarts[groups] + mPixelStarts[cell % groups];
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

    GridPatternGroup bindGroup(final int adapterPosition, final boolean overlappingDeferred) {
        final GridPatternGroup group = newGroup(adapterPosition);
        final int positionLimit =
                adapterPosition
                        + presentItemCount(adapterPosition, group.getGridPatternGroupDefinition());
        final PatternGeometry geometry = group.geometry();
        for (int position = adapterPosition; position < positionLimit; position++) {
            final PatternGeometry.Tile tile = geometry.tile(position - adapterPosition);
            final View view = mLayout.obtainTile(position, tile, overlappingDeferred);
            if (view == null) break;
            group.addView(view);
        }
        return group;
    }

    GridPatternGroup newVirtualizedGroup(final int position) {
        final GridPatternGroup group = newGroup(position);
        group.virtualize(
                position, presentItemCount(position, group.getGridPatternGroupDefinition()));
        final boolean hasStableId = mLayout.patternHasStableIdAt(position);
        group.mHasAnchorId = hasStableId;
        group.mAnchorId = hasStableId ? mLayout.patternStableIdValueAt(position) : 0L;
        return group;
    }

    private GridPatternGroup newGroup(final int firstPosition) {
        final GridPatternGroupDefinition definition =
                mLayout.definitionForCellPosition(mLayout.getCellPosition(firstPosition));
        final int pooled = mGroupPool.size();
        if (pooled > 0) {
            final GridPatternGroup group = mGroupPool.remove(pooled - 1);
            group.reset(definition, mLayout.getCellSpacing());
            return group;
        }
        return new GridPatternGroup(
                definition,
                mViewGroup,
                mLayout.isVerticalScroll(),
                mAttributes.getRatio(),
                mLayout.getCellSpacing());
    }

    void recycleGroup(final GridPatternGroup cell) {
        if (cell == null) return;
        cell.clearForPool();
        if (cell.getClass() == GridPatternGroup.class
                && cell.matchesHost(mViewGroup, mLayout.isVerticalScroll(), mAttributes.getRatio())
                && mGroupPool.size() < MAX_POOLED_GROUPS) {
            mGroupPool.add(cell);
        }
    }

    void clearGroupPool() {
        mGroupPool.clear();
    }

    int presentItemCount(final int first, final GridPatternGroupDefinition definition) {
        if (hasActiveChapters()) {
            final PatternChapterIndex index = chapters();
            if (first >= index.itemCount()) return 0;
            return index.first(index.groupForPosition(first) + 1) - first;
        }
        return Math.min(definition.getNumberOfItems(), mLayout.getAdapterCount() - first);
    }

    long getCollectionLine(final int cell, final List<GridPatternGroupDefinition> definitions) {
        if (hasActiveChapters()) return chapters().line(cell);
        if (definitions.isEmpty()) return cell;
        final int groups = definitions.size();
        final int cycles = cell / groups;
        final int remainder = cell % groups;
        long line = 0;
        for (int index = 0; index < groups; index++) {
            final GridPatternGroupDefinition group = definitions.get(index);
            final int length = mLayout.isVerticalScroll() ? group.getHeight() : group.getWidth();
            line += ((long) cycles + (index < remainder ? 1 : 0)) * length;
        }
        return line;
    }

    void getItemBoundsInCell(final int position, final Rect bounds) {
        final int cell = mLayout.getCellPosition(position);
        final GridPatternItemDefinition item =
                mLayout.definitionForCellPosition(cell)
                        .itemAt(position - mLayout.patternFirstAdapterPositionInCell(cell));
        bounds.set(
                item.getLeft(),
                item.getTop(),
                item.getLeft() + item.getWidth(),
                item.getTop() + item.getHeight());
    }

    void measureGroup(final GridPatternGroup gridPatternGroup, final ViewGroup viewGroup) {
        final PatternGeometry geometry =
                gridPatternGroup
                        .getGridPatternGroupDefinition()
                        .geometry(viewGroup, mLayout.getCellSpacing(), mAttributes.getRatio());
        final AdapterViewManager adapterViewManager = mLayout.patternAdapterViewManager();
        final int generation = mLayout.patternBindingGeneration();
        final int clearCount = mLayout.patternPassiveClearCount();
        for (int index = 0; index < gridPatternGroup.getNumberOfItems(); index++) {
            final View view = gridPatternGroup.getView(index);
            final PatternGeometry.Tile tile = geometry.tile(gridPatternGroup.tileIndex(index));
            adapterViewManager.measureView(
                    view,
                    View.MeasureSpec.makeMeasureSpec(
                            tile.mWidth, mLayout.getChildWidthMeasureSpecMode()),
                    View.MeasureSpec.makeMeasureSpec(
                            tile.mHeight, mLayout.getChildHeightMeasureSpecMode()));
            if (generation != mLayout.patternBindingGeneration()
                    || clearCount != mLayout.patternPassiveClearCount()) {
                return;
            }
        }
    }
}
