// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;

/**
 * Viewport range, pixel-window, entering-tile geometry queries, custom drawing-order tracking,
 * sticky pinned-heading state, and section decoration rendering for {@link
 * GridPatternLayoutManager}.
 */
final class PatternViewportQueries {
    private static final int CHILD_INDEX_MAP_THRESHOLD = 8;

    private final GridPatternLayoutManager mLayout;
    private final ViewGroup mViewGroup;
    private final List<View> mDrawingOrder = new ArrayList<>();
    private final PinnedHeadingZ mHeadingZ = new PinnedHeadingZ();
    private IdentityHashMap<View, Integer> mChildIndexScratch;
    private int[] mChildDrawingIndices;
    private boolean[] mSeenChildIndices;
    private int mCustomDrawingOrderCount;
    private SectionDecorations mDecorations;
    private View mStickyView;
    private int mStickyStart;
    private PatternChapterIndex.PinnedHeader mStickyHeader;
    private long mStickyLeading;

    PatternViewportQueries(final GridPatternLayoutManager layout, final ViewGroup viewGroup) {
        mLayout = layout;
        mViewGroup = viewGroup;
    }

    boolean resolveVisibleRange(
            final List<GridPatternGroup> cells, final boolean circular, final int[] outFirstLast) {
        final int adapterCount = mLayout.getAdapterCount();
        if (adapterCount <= 0 || cells.isEmpty()) {
            outFirstLast[0] = LayoutManager.INVALID_POSITION;
            outFirstLast[1] = LayoutManager.INVALID_POSITION;
            return false;
        }
        final int visibleStart = mLayout.patternStartSizePadding();
        final int laidOutSize = mLayout.patternDirection().getViewGroupLaidOutSize(mViewGroup);
        final int visibleEnd = laidOutSize - mLayout.patternEndSizePadding();

        int firstVisible = LayoutManager.INVALID_POSITION;
        int lastVisible = LayoutManager.INVALID_POSITION;
        final int drawnCount = cells.size();
        for (int cellIndex = 0; cellIndex < drawnCount; cellIndex++) {
            final GridPatternGroup group = cells.get(cellIndex);
            final int groupStart = mLayout.getCellStart(group);
            final int groupEnd = mLayout.getCellEnd(group);
            if (groupEnd <= visibleStart || groupStart >= visibleEnd) continue;
            final int groupFirstPos = group.firstPosition();
            final int logicalCount = group.getLogicalItemCount();
            if (groupFirstPos < 0 || groupFirstPos >= adapterCount || logicalCount <= 0) continue;
            final int present = Math.min(logicalCount, adapterCount - groupFirstPos);
            final PatternGeometry geometry = group.geometry();
            int groupMin = LayoutManager.INVALID_POSITION;
            int groupMax = LayoutManager.INVALID_POSITION;
            if (geometry != null) {
                for (int tileIndex = 0; tileIndex < present; tileIndex++) {
                    final PatternGeometry.Tile tile = geometry.tile(tileIndex);
                    final long tileStart = (long) groupStart + tile.mStart;
                    final long tileEnd = (long) groupStart + tile.mEnd;
                    if (tileEnd > visibleStart && tileStart < visibleEnd) {
                        final int pos = groupFirstPos + tileIndex;
                        if (groupMin == LayoutManager.INVALID_POSITION || pos < groupMin) {
                            groupMin = pos;
                        }
                        if (groupMax == LayoutManager.INVALID_POSITION || pos > groupMax) {
                            groupMax = pos;
                        }
                    }
                }
            } else {
                groupMin = groupFirstPos;
                groupMax = groupFirstPos + present - 1;
            }
            if (groupMin != LayoutManager.INVALID_POSITION) {
                if (firstVisible == LayoutManager.INVALID_POSITION) firstVisible = groupMin;
                lastVisible = groupMax;
            }
        }
        if (firstVisible < 0 || lastVisible < 0) {
            firstVisible = mLayout.getFirstPositionInDrawnCell(cells.get(0));
            lastVisible = mLayout.getLastPositionInDrawnCell(cells.get(drawnCount - 1));
        }
        if (firstVisible < 0 || lastVisible < 0) {
            outFirstLast[0] = LayoutManager.INVALID_POSITION;
            outFirstLast[1] = LayoutManager.INVALID_POSITION;
            return false;
        }
        firstVisible = Math.max(0, Math.min(adapterCount - 1, firstVisible));
        lastVisible = Math.max(0, Math.min(adapterCount - 1, lastVisible));
        if (!circular && firstVisible > lastVisible) lastVisible = adapterCount - 1;
        outFirstLast[0] = firstVisible;
        outFirstLast[1] = lastVisible;
        return true;
    }

    int leadingEdgeRemainingPx(
            final List<GridPatternGroup> cells, final int adapterScrollDirection) {
        if (cells.isEmpty()) return -1;
        final int adapterCount = mLayout.getAdapterCount();
        final int visibleStart = mLayout.patternStartSizePadding();
        final int laidOutSize = mLayout.patternDirection().getViewGroupLaidOutSize(mViewGroup);
        final int visibleEnd = laidOutSize - mLayout.patternEndSizePadding();
        final int drawnCount = cells.size();
        long bestGap = Long.MAX_VALUE;
        for (int cellIndex = 0; cellIndex < drawnCount; cellIndex++) {
            final GridPatternGroup group = cells.get(cellIndex);
            final PatternGeometry geometry = group.geometry();
            final int groupFirstPos = group.firstPosition();
            final int logicalCount = group.getLogicalItemCount();
            if (geometry == null || groupFirstPos < 0 || logicalCount <= 0) continue;
            final int groupStart = mLayout.getCellStart(group);
            final int present = Math.min(logicalCount, adapterCount - groupFirstPos);
            for (int tileIndex = 0; tileIndex < present; tileIndex++) {
                final PatternGeometry.Tile tile = geometry.tile(tileIndex);
                if (adapterScrollDirection >= 0) {
                    final long tileStart = (long) groupStart + tile.mStart;
                    if (tileStart >= visibleEnd) {
                        final long gap = tileStart - visibleEnd;
                        if (gap < bestGap) bestGap = gap;
                    }
                } else {
                    final long tileEnd = (long) groupStart + tile.mEnd;
                    if (tileEnd <= visibleStart) {
                        final long gap = visibleStart - tileEnd;
                        if (gap < bestGap) bestGap = gap;
                    }
                }
            }
        }
        return bestGap == Long.MAX_VALUE
                ? -1
                : (int) Math.min(Integer.MAX_VALUE, Math.max(0L, bestGap));
    }

    boolean resolvePixelRange(
            final List<GridPatternGroup> cells,
            final boolean circular,
            final long startDeltaPx,
            final long endDeltaPx,
            final int[] outFirstLast) {
        if (!mLayout.patternPreparePixelIndex()
                || circular
                || cells.isEmpty()
                || endDeltaPx < startDeltaPx) {
            return false;
        }
        final int count = mLayout.getAdapterCount();
        final int cellCount = mLayout.patternCellCount();
        if (count <= 0 || cellCount <= 0) return false;
        final GridPatternGroup firstDrawn = cells.get(0);
        final int firstDrawnPos = mLayout.getFirstPositionInDrawnCell(firstDrawn);
        if (firstDrawnPos < 0) return false;
        final int firstGroupOrdinal = mLayout.getCellPosition(firstDrawnPos);
        final long origin = mLayout.patternIndexedCellStart(firstGroupOrdinal);
        final long total = mLayout.patternIndexedCellStart(cellCount);
        if (origin < 0L || total <= 0L) return false;

        final long currentStart =
                origin + mLayout.patternStartSizePadding() - mLayout.getCellStart(firstDrawn);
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
                mLayout.patternFindIndexedCell(Math.max(1L, absStart + 1L), cellCount);
        final int lastGroup = mLayout.patternFindIndexedCell(Math.max(1L, absEnd), cellCount);
        if (firstGroup < 0 || lastGroup < firstGroup) return false;

        final int firstPos =
                findExtremeIntersectingTilePosition(firstGroup, absStart, absEnd, true, count);
        final int lastPos =
                findExtremeIntersectingTilePosition(lastGroup, absStart, absEnd, false, count);
        final int resolvedFirst =
                firstPos >= 0
                        ? firstPos
                        : Math.max(
                                0,
                                Math.min(
                                        count - 1,
                                        mLayout.patternFirstAdapterPositionInCell(firstGroup)));
        final int resolvedLast =
                lastPos >= 0
                        ? lastPos
                        : Math.max(
                                resolvedFirst,
                                Math.min(
                                        count - 1,
                                        mLayout.patternLastAdapterPositionInCell(lastGroup)));
        outFirstLast[0] = Math.max(0, Math.min(count - 1, resolvedFirst));
        outFirstLast[1] = Math.max(outFirstLast[0], Math.min(count - 1, resolvedLast));
        return true;
    }

    private int findExtremeIntersectingTilePosition(
            final int groupOrdinal,
            final long absStart,
            final long absEnd,
            final boolean findFirst,
            final int adapterCount) {
        final long groupStart = mLayout.patternIndexedCellStart(groupOrdinal);
        if (groupStart < 0L) return LayoutManager.INVALID_POSITION;
        final int groupFirstPos = mLayout.patternFirstAdapterPositionInCell(groupOrdinal);
        if (groupFirstPos < 0 || groupFirstPos >= adapterCount) {
            return LayoutManager.INVALID_POSITION;
        }
        final PatternGeometry geometry;
        final int present;
        if (mLayout.hasActiveChapters()) {
            final PatternChapterIndex index = mLayout.chapters();
            if (groupOrdinal >= index.groupCount()) return LayoutManager.INVALID_POSITION;
            geometry =
                    mLayout.measuredChapters(index, mLayout.measuredPatternBreadth())
                            .geometry(groupOrdinal);
            present =
                    Math.min(
                            adapterCount - groupFirstPos,
                            index.first(groupOrdinal + 1) - groupFirstPos);
        } else {
            final GridPatternGroupDefinition definition =
                    mLayout.definitionForCellPosition(groupOrdinal);
            geometry = mLayout.geometryFor(definition);
            present = Math.min(definition.getNumberOfItems(), adapterCount - groupFirstPos);
        }
        int matched = LayoutManager.INVALID_POSITION;
        for (int index = 0; index < present; index++) {
            final PatternGeometry.Tile tile = geometry.tile(index);
            final long tileStart = groupStart + tile.mStart;
            final long tileEnd = groupStart + tile.mEnd;
            if (tileEnd > absStart && tileStart < absEnd) {
                final int pos = groupFirstPos + index;
                if (findFirst) return pos;
                matched = pos;
            }
        }
        return matched;
    }

    boolean approachingViewportTile(final List<GridPatternGroup> cells, final int displacement) {
        if (!mLayout.patternUsesViewportTiles()
                || cells.isEmpty()
                || mLayout.getCellSpacing() < 0) {
            return true;
        }
        final int viewportEnd = mLayout.patternDirection().getViewGroupLaidOutSize(mViewGroup);
        if (Math.abs((long) displacement) > viewportEnd) return false;
        final boolean forward = displacement < 0;
        final GridPatternGroup group = cells.get(forward ? cells.size() - 1 : 0);
        final int start = mLayout.getCellStart(group);
        final long nextStart = (long) start + displacement;
        if (!group.retainsStartInDirection(group.geometry(), viewportEnd, nextStart, forward)) {
            return true;
        }
        final long boundary =
                forward
                        ? (long) mLayout.getCellEnd(group) + mLayout.getCellSpacing()
                        : (long) start - mLayout.getCellSpacing();
        final long nextEdge = forward ? (long) viewportEnd - displacement : -(long) displacement;
        return forward ? nextEdge > boundary : nextEdge < boundary;
    }

    int findEnteringTile(
            final List<GridPatternGroup> cells,
            final PatternTileSynchronizer sync,
            final int displacement,
            final int viewportEnd,
            final int eviction,
            final int skip) {
        if (Math.abs((long) displacement) > viewportEnd) return LayoutManager.INVALID_POSITION;
        final int entering =
                tileEnteringViewport(
                        cells,
                        sync,
                        displacement,
                        viewportEnd,
                        LayoutManager.INVALID_POSITION,
                        skip);
        if (entering == LayoutManager.INVALID_POSITION
                || eviction == LayoutManager.INVALID_POSITION
                || eviction == entering) {
            return entering;
        }
        if (tileEnteringViewport(
                                cells,
                                sync,
                                -displacement,
                                viewportEnd,
                                eviction,
                                LayoutManager.INVALID_POSITION)
                        == eviction
                || tileEnteringViewport(
                                cells,
                                sync,
                                displacement,
                                viewportEnd,
                                eviction,
                                LayoutManager.INVALID_POSITION)
                        == eviction) {
            return LayoutManager.INVALID_POSITION;
        }
        return entering;
    }

    private int tileEnteringViewport(
            final List<GridPatternGroup> cells,
            final PatternTileSynchronizer sync,
            final int displacement,
            final int viewportEnd,
            final int wanted,
            final int skip) {
        final boolean forward = displacement < 0;
        final GridPatternGroup group = cells.get(forward ? cells.size() - 1 : 0);
        final int edge = forward ? viewportEnd : 0;
        final long nextEdge = (long) edge - displacement;
        final long low = Math.min(edge, nextEdge);
        final long high = Math.max(edge, nextEdge);
        final int start = mLayout.getCellStart(group);
        final int tile =
                tileIntersecting(
                        sync,
                        group.geometry(),
                        group.firstPosition(),
                        group.getLogicalItemCount(),
                        low - start,
                        high - start,
                        wanted,
                        skip,
                        group);
        if (tile != LayoutManager.INVALID_POSITION) return tile;

        final long boundary =
                forward
                        ? (long) mLayout.getCellEnd(group) + mLayout.getCellSpacing()
                        : (long) start - mLayout.getCellSpacing();
        if (forward ? high <= boundary : low >= boundary) return LayoutManager.INVALID_POSITION;
        final int first = mLayout.superFindAdjacentPosition(displacement, viewportEnd);
        if (first == LayoutManager.INVALID_POSITION) return LayoutManager.INVALID_POSITION;
        final GridPatternGroupDefinition definition =
                mLayout.definitionForCellPosition(mLayout.getCellPosition(first));
        final int count = mLayout.presentItemCount(first, definition);
        final PatternGeometry geometry = mLayout.geometryFor(definition);
        final long neighborStart =
                forward ? boundary : boundary - mLayout.groupExtent(geometry, count);
        return tileIntersecting(
                sync,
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
            final PatternTileSynchronizer sync,
            final PatternGeometry geometry,
            final int first,
            final int count,
            final long low,
            final long high,
            final int wanted,
            final int skip,
            final GridPatternGroup drawn) {
        if (wanted != LayoutManager.INVALID_POSITION) {
            final int index = wanted - first;
            if (index < 0 || index >= count) return LayoutManager.INVALID_POSITION;
            final PatternGeometry.Tile tile = geometry.tile(index);
            return tile.mEnd > low && tile.mStart < high ? wanted : LayoutManager.INVALID_POSITION;
        }
        final BitSet visibleTiles = mLayout.visibleTiles();
        geometry.intersecting(low, high, count, visibleTiles);
        for (int tile = visibleTiles.nextSetBit(0);
                tile >= 0;
                tile = visibleTiles.nextSetBit(tile + 1)) {
            final int position = first + tile;
            if (position == skip) continue;
            if (drawn != null ? drawn.viewForTile(tile) == null : !sync.isPinned(position)) {
                return position;
            }
        }
        return LayoutManager.INVALID_POSITION;
    }

    boolean hasCustomDrawingOrder() {
        return mCustomDrawingOrderCount != 0;
    }

    int getChildDrawingOrder(
            final int childCount, final int drawingPosition, final View stickyView) {
        if (drawingPosition < 0 || drawingPosition >= childCount) return drawingPosition;
        if (mCustomDrawingOrderCount == childCount && mChildDrawingIndices != null) {
            final int mapped = mChildDrawingIndices[drawingPosition];
            if (mapped >= 0 && mapped < childCount) return mapped;
        }
        if (stickyView != null) {
            final int stickyIndex = mViewGroup.indexOfChild(stickyView);
            if (stickyIndex >= 0 && stickyIndex < childCount) {
                if (drawingPosition == childCount - 1) return stickyIndex;
                return drawingPosition < stickyIndex ? drawingPosition : drawingPosition + 1;
            }
        }
        return drawingPosition;
    }

    void clearCustomDrawingOrder(final boolean invalidateIfActive) {
        final boolean wasActive = mCustomDrawingOrderCount != 0;
        mCustomDrawingOrderCount = 0;
        mLayout.setPatternCustomDrawingOrderEnabled(false);
        if (invalidateIfActive && wasActive) mViewGroup.invalidate();
    }

    void restoreDrawingOrder(
            final List<GridPatternGroup> cells, final List<View> pinned, final View stickyView) {
        for (int index = 1; index < pinned.size(); index++) {
            final View child = pinned.get(index);
            int slot = index;
            while (slot > 0 && precedes(child, pinned.get(slot - 1))) {
                pinned.set(slot, pinned.get(slot - 1));
                slot--;
            }
            pinned.set(slot, child);
        }
        int pin = 0;
        while (pin < pinned.size() && mLayout.patternViewStart(pinned.get(pin)) < 0) {
            mDrawingOrder.add(pinned.get(pin++));
        }
        for (int cell = 0; cell < cells.size(); cell++) {
            final GridPatternGroup group = cells.get(cell);
            for (int child = 0; child < group.getNumberOfItems(); child++) {
                mDrawingOrder.add(group.getView(child));
            }
        }
        while (pin < pinned.size()) mDrawingOrder.add(pinned.get(pin++));
        if (mLayout.supportsPatternCustomDrawingOrder()) {
            applyCustomDrawingOrder(stickyView);
        } else {
            if (stickyView != null && mDrawingOrder.remove(stickyView)) {
                mDrawingOrder.add(stickyView);
            }
            int index = 0;
            while (index < mDrawingOrder.size()
                    && mViewGroup.getChildAt(index) == mDrawingOrder.get(index)) index++;
            for (; index < mDrawingOrder.size(); index++) {
                mViewGroup.bringChildToFront(mDrawingOrder.get(index));
            }
        }
        mDrawingOrder.clear();
    }

    private void applyCustomDrawingOrder(final View stickyView) {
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
                if (child != null) childIndices.put(child, i);
            }
        }
        final int stickyIndex;
        if (stickyView == null) {
            stickyIndex = LayoutManager.INVALID_POSITION;
        } else if (childIndices != null) {
            final Integer mapped = childIndices.get(stickyView);
            stickyIndex = mapped != null ? mapped.intValue() : LayoutManager.INVALID_POSITION;
        } else {
            stickyIndex = mViewGroup.indexOfChild(stickyView);
        }
        final boolean hasStickyChild = stickyIndex >= 0 && stickyIndex < childCount;
        final int nonStickyCount = hasStickyChild ? childCount - 1 : childCount;
        if (hasStickyChild) mSeenChildIndices[stickyIndex] = true;
        int out = 0;
        boolean identity = true;
        boolean changed = previousCount != childCount;
        for (int index = 0; index < mDrawingOrder.size() && out < nonStickyCount; index++) {
            final View target = mDrawingOrder.get(index);
            final int childIndex;
            if (childIndices != null) {
                final Integer mapped = target != null ? childIndices.get(target) : null;
                childIndex = mapped != null ? mapped.intValue() : LayoutManager.INVALID_POSITION;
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
        if (childIndices != null) childIndices.clear();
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
        mLayout.setPatternCustomDrawingOrderEnabled(true);
        if (changed) mViewGroup.invalidate();
    }

    private boolean precedes(final View first, final View second) {
        final int firstPosition = mLayout.getPosition(first);
        final int secondPosition = mLayout.getPosition(second);
        if (mLayout.getCellPosition(firstPosition) == mLayout.getCellPosition(secondPosition)) {
            return firstPosition < secondPosition;
        }
        return mLayout.patternViewStart(first) < mLayout.patternViewStart(second);
    }

    View stickyView() {
        return mStickyView;
    }

    int stickyStart() {
        return mStickyStart;
    }

    void clearDecorations() {
        if (mDecorations != null) mDecorations.clear();
    }

    void clearHeadingZ() {
        mHeadingZ.clear();
    }

    void resetAll() {
        clearDecorations();
        mHeadingZ.clear();
        mStickyView = null;
        mStickyHeader = null;
        mStickyLeading = 0L;
    }

    void clearHeadingZIfStickyChanged(final int stickyPosition) {
        if (mStickyView != null && mLayout.getPosition(mStickyView) != stickyPosition) {
            mHeadingZ.clear();
        }
    }

    void updateStickyView(final View stickyView) {
        mStickyView = stickyView;
        if (mStickyView == null) {
            mStickyHeader = null;
        } else {
            final int delta = mStickyStart - mLayout.patternViewStart(mStickyView);
            if (delta != 0) mLayout.patternDirection().offsetView(mStickyView, delta);
        }
    }

    void placeHeadingZ() {
        mHeadingZ.place(mViewGroup, mStickyView);
    }

    int resolvePinnedHeader(
            final List<GridPatternGroup> cells,
            final boolean hasSectionLookup,
            final boolean circular) {
        mStickyHeader = null;
        if (!hasSectionLookup
                || cells.isEmpty()
                || mLayout.getCellSpacing() < 0
                || !mLayout.chapters().hasPinnedHeaders()) {
            return LayoutManager.INVALID_POSITION;
        }
        final GridPatternGroup first = cells.get(0);
        long leading = mLayout.contentLeading(first);
        if (circular) {
            final long cycle = mLayout.patternIndexedCellStart(mLayout.patternCellCount());
            if (cycle <= 0) return LayoutManager.INVALID_POSITION;
            leading %= cycle;
            if (leading < 0) leading += cycle;
        }
        final PatternChapterIndex.Pixels pixels = mLayout.chapterPixels();
        final PatternChapterIndex.PinnedHeader header = pixels.pinnedHeaderAt(leading);
        if (header == null) return LayoutManager.INVALID_POSITION;
        mStickyHeader = header;
        mStickyLeading = leading;
        mStickyStart =
                (int) (mLayout.patternStartSizePadding() + (header.placedStart(leading) - leading));
        return header.mPosition;
    }

    void commitSectionDecorations(
            final List<GridPatternGroup> cells,
            final boolean hasSectionLookup,
            final PatternChapterIndex chapters,
            final boolean circular) {
        if (!hasSectionLookup
                || chapters == null
                || !chapters.hasDecorations()
                || cells.isEmpty()
                || mLayout.getCellSpacing() < 0) {
            clearDecorations();
            return;
        }
        final GridPatternGroup first = cells.get(0);
        final long leading = mLayout.contentLeading(first);
        final long cycle =
                circular ? mLayout.patternIndexedCellStart(mLayout.patternCellCount()) : 0;
        if (mDecorations == null) mDecorations = new SectionDecorations();
        mDecorations.commit(
                mViewGroup,
                mLayout.chapterPixels(),
                mLayout.isVerticalScroll(),
                leading,
                cycle,
                mLayout.getCellStart(first),
                mLayout.getCellEnd(cells.get(cells.size() - 1)),
                mLayout.patternDirection().reversed(),
                mLayout.patternLeadingAdmissionMargin(),
                mLayout.patternTrailingAdmissionMargin());
    }

    void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final boolean stationaryPinnedHeading,
            final boolean hasCells) {
        if (mDecorations != null && hasCells) {
            mDecorations.draw(
                    canvas, mStickyView, overlay, subpixelDx, subpixelDy, stationaryPinnedHeading);
        }
    }

    void drawSectionDecorations(
            final Canvas canvas,
            final boolean overlay,
            final float subpixelDx,
            final float subpixelDy,
            final float pinnedHeadingDelta,
            final boolean hasCells) {
        if (mDecorations != null && hasCells) {
            mDecorations.draw(
                    canvas, mStickyView, overlay, subpixelDx, subpixelDy, pinnedHeadingDelta);
        }
    }

    boolean isPinnedHeadingStationary() {
        return mStickyView != null && mStickyStart == mLayout.patternStartSizePadding();
    }

    float getPinnedHeadingVisualDelta(final float renderOffset) {
        if (mStickyView == null || renderOffset == 0f || !Float.isFinite(renderOffset)) return 0f;
        final PatternChapterIndex.PinnedHeader header = mStickyHeader;
        if (header == null) return isPinnedHeadingStationary() ? 0f : renderOffset;
        final int axisSign = mLayout.patternDirection().reversed() ? -1 : 1;
        final double logicalRenderOffset = (double) axisSign * (double) renderOffset;
        final double predictedLeading = (double) mStickyLeading - logicalRenderOffset;
        final double minStart = (double) header.mNaturalStart;
        final double maxStart = (double) (header.mOccupiedEnd - header.mExtent);
        final double clamped = Math.max(minStart, Math.min(predictedLeading, maxStart));
        final double predictedLogicalStickyStart =
                (double) mLayout.patternStartSizePadding() + (clamped - predictedLeading);
        final double logicalDelta = predictedLogicalStickyStart - (double) mStickyStart;
        final float physicalDelta = (float) ((double) axisSign * logicalDelta);
        return (Float.isFinite(physicalDelta) && physicalDelta != 0f) ? physicalDelta : 0f;
    }

    boolean consumeSectionDecorationRedraw() {
        return mDecorations != null && mDecorations.consumeRedrawNeeded();
    }

    boolean hasVisibleSectionDecorations() {
        return mDecorations != null && mDecorations.hasVisibleDecorations();
    }
}
