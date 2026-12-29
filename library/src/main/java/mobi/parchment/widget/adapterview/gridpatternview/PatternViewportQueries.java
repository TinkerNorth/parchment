// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.ViewGroup;
import java.util.BitSet;
import java.util.List;
import mobi.parchment.widget.adapterview.LayoutManager;

/**
 * Viewport range, pixel-window, and entering-tile geometry queries for {@link
 * GridPatternLayoutManager}.
 */
final class PatternViewportQueries {
    private final GridPatternLayoutManager mLayout;
    private final ViewGroup mViewGroup;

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
}
