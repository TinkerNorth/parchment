// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import java.util.List;

/**
 * Handles viewport edge eviction, entering-cell materialization (append/prepend), disjoint indexed
 * window seeking, and bound-headroom estimation for {@link WindowLayoutDriver}.
 */
final class WindowCellFiller<Cell> {
    private static final int MAX = Integer.MAX_VALUE / 2;

    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private final WindowLayoutDriver<Cell> mDriver;

    WindowCellFiller(
            final LayoutManager<Cell> layout,
            final ViewGroup viewGroup,
            final WindowLayoutDriver<Cell> driver) {
        mLayout = layout;
        mViewGroup = viewGroup;
        mDriver = driver;
    }

    void layoutCells(final int viewportEnd, final int breadth) {
        mDriver.clearAdmissionMarginsChanged();
        final List<Cell> cells = mLayout.mCells;
        int nextOffset = mDriver.offset();
        mLayout.mLayoutSize = 0;
        final int spacing = mLayout.getCellSpacing();
        int cellPosition = mDriver.startCellPosition();
        for (int index = 0; index < cells.size(); index++) {
            final Cell cell = cells.get(index);
            final int firstPosition = mLayout.getFirstAdapterPositionInCell(cellPosition);
            final int cellSize = mLayout.getCellSize(cell);
            final int end = nextOffset + cellSize;
            mLayout.layoutCell(cell, nextOffset, end, firstPosition, breadth, spacing);
            mLayout.mLayoutSize += cellSize;
            nextOffset = end + spacing;
            cellPosition = mDriver.incrementCellPosition(cellPosition);
        }
        mDriver.setNextCellOffset(nextOffset);
        fillViewport(viewportEnd, breadth);
    }

    void moveCells(final int displacement, final int viewportEnd, final int breadth) {
        if (displacement == 0 && !mDriver.admissionMarginsChanged()) return;
        mDriver.clearAdmissionMarginsChanged();
        if (displacement != 0) {
            mDriver.setNextCellOffset(mDriver.nextCellOffset() + displacement);
            final List<Cell> cells = mLayout.mCells;
            for (int index = 0; index < cells.size(); index++) {
                mLayout.offsetCell(cells.get(index), displacement);
            }
        }
        fillViewport(viewportEnd, breadth);
    }

    boolean seekSceneIntact(
            final int seekGeneration, final boolean seekReversed, final boolean seekStackFromEnd) {
        return mLayout.cellHost() != null
                && mLayout.bindingGeneration() == seekGeneration
                && mLayout.getScrollDirectionManager().reversed() == seekReversed
                && mDriver.isStackFromEnd() == seekStackFromEnd;
    }

    boolean seekDisjointWindow(
            final long movedStart,
            final int viewportEnd,
            final int seekGeneration,
            final boolean seekReversed,
            final boolean seekStackFromEnd) {
        if (mLayout.mCells.isEmpty()) return false;
        final int spacing = mLayout.getCellSpacing();
        final long span =
                (long) mDriver.nextCellOffset()
                        - mLayout.getCellStart(mLayout.mCells.get(0))
                        - spacing;
        if (movedStart <= viewportEnd && movedStart + span >= 0L) return false;
        final boolean prepend = movedStart > viewportEnd;
        final boolean prepared =
                mLayout.isCircular()
                        ? mLayout.preparePixelIndex()
                        : mLayout.prepareFiniteSeek(prepend);
        if (!prepared) return false;
        if (!seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                || mLayout.mCells.isEmpty()) {
            mLayout.abortFiniteSeek();
            return false;
        }
        return seekIndexedWindow(
                mDriver.startCellPosition(),
                movedStart,
                viewportEnd,
                prepend,
                true,
                seekGeneration,
                seekReversed,
                seekStackFromEnd);
    }

    boolean reseekDisjointWindow(
            final int sourceCell,
            final long movedStart,
            final int viewportEnd,
            final boolean prepend,
            final int seekGeneration,
            final boolean seekReversed,
            final boolean seekStackFromEnd) {
        return seekIndexedWindow(
                sourceCell,
                movedStart,
                viewportEnd,
                prepend,
                false,
                seekGeneration,
                seekReversed,
                seekStackFromEnd);
    }

    private boolean seekIndexedWindow(
            final int sourceCell,
            final long movedStart,
            final int viewportEnd,
            final boolean prepend,
            final boolean requireCells,
            final int seekGeneration,
            final boolean seekReversed,
            final boolean seekStackFromEnd) {
        if (!seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
            mLayout.abortFiniteSeek();
            return false;
        }
        final int spacing = mLayout.getCellSpacing();
        final long origin = mLayout.getIndexedCellStart(sourceCell);
        if (origin < 0L || !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
            mLayout.abortFiniteSeek();
            return false;
        }
        final int count = mLayout.getCellCount();
        final int edge = prepend ? viewportEnd : 0;
        long pixel = origin - movedStart + edge;
        if (mLayout.isCircular()) {
            final long cycle = mLayout.getIndexedCellStart(count);
            if (cycle <= 0L
                    || !mLayout.measuredIndexIsValid()
                    || !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
                mLayout.abortFiniteSeek();
                return false;
            }
            pixel = Math.floorMod(pixel, cycle);
            if (!prepend && pixel == 0L && spacing == 0) pixel = cycle;
        }
        final int destination = mLayout.findIndexedCell(pixel + (prepend ? 1L : spacing), count);
        final long destinationStart =
                destination < 0 || !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                        ? -1L
                        : mLayout.getIndexedCellStart(destination);
        if (!seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                || (requireCells && mLayout.mCells.isEmpty())
                || destination < 0
                || destinationStart < 0L
                || !mLayout.measuredIndexIsValid()) {
            mLayout.abortFiniteSeek();
            return false;
        }
        final long offset = destinationStart - pixel + edge;
        final boolean offsetFits = offset >= -MAX && offset <= MAX;
        final boolean safeEndpointClamp =
                !offsetFits
                        && !mLayout.isCircular()
                        && canClampEndpointOvershoot(
                                offset,
                                destination,
                                destinationStart,
                                pixel,
                                edge,
                                count,
                                viewportEnd,
                                spacing,
                                requireCells,
                                seekGeneration,
                                seekReversed,
                                seekStackFromEnd);
        if ((!offsetFits && !safeEndpointClamp)
                || !seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)) {
            mLayout.abortFiniteSeek();
            return false;
        }
        final boolean ascending =
                mLayout.boundCacheScrollDirection(mDriver.frameDisplacement()) >= 0;
        while (!mLayout.mCells.isEmpty()) {
            removeEdgeCell(ascending ? 0 : mLayout.mCells.size() - 1);
        }
        mLayout.beginIndexedSeek(sourceCell, destination, safeEndpointClamp);
        mDriver.setStartCellPosition(destination);
        final int clampedOffset = (int) Math.max(-MAX, Math.min(MAX, offset));
        mDriver.setOffset(clampedOffset);
        mDriver.setNextCellOffset(clampedOffset);
        mLayout.mLayoutSize = 0;
        return true;
    }

    private boolean canClampEndpointOvershoot(
            final long offset,
            final int destination,
            final long destinationStart,
            final long pixel,
            final int edge,
            final int count,
            final int viewportEnd,
            final int spacing,
            final boolean requireCells,
            final int seekGeneration,
            final boolean seekReversed,
            final boolean seekStackFromEnd) {
        if (offset > MAX) return destination == 0 && MAX > viewportEnd;
        if (destination != count - 1) return false;
        final long contentEnd = mLayout.getIndexedCellStart(count);
        if (!seekSceneIntact(seekGeneration, seekReversed, seekStackFromEnd)
                || (requireCells && mLayout.mCells.isEmpty())
                || contentEnd < 0L
                || !mLayout.measuredIndexIsValid()) {
            return false;
        }
        final long lastCellStep = contentEnd - destinationStart;
        final long lastCellEnd = contentEnd - spacing;
        final long lastCellSize = lastCellEnd - destinationStart;
        return (lastCellEnd - pixel + edge) < 0L && lastCellSize < MAX && lastCellStep <= MAX;
    }

    private void fillViewport(final int viewportEnd, final int breadth) {
        final int spacing = mLayout.getCellSpacing();
        final int generation = mLayout.bindingGeneration();
        final int enteringBoundHits = countEnteringBoundHits(viewportEnd, spacing);
        mLayout.mAdapterViewManager.setFillBoundHeadroom(enteringBoundHits);
        try {
            removeCellsBeforeStart(spacing);
            if (!mLayout.hasActiveHost(generation)) {
                mLayout.mLayoutCellCount = mLayout.mCells.size();
                return;
            }
            removeCellsAfterEnd(viewportEnd, spacing);
            if (!mLayout.hasActiveHost(generation)) {
                mLayout.mLayoutCellCount = mLayout.mCells.size();
                return;
            }
            appendCells(viewportEnd, breadth, spacing);
            if (mLayout.hasActiveHost(generation)) {
                prependCells(viewportEnd, breadth, spacing);
            }
            mLayout.mLayoutCellCount = mLayout.mCells.size();
        } finally {
            mLayout.mAdapterViewManager.clearFillBoundHeadroom();
        }
    }

    private int countEnteringBoundHits(final int viewportEnd, final int spacing) {
        final int boundCount = mLayout.mAdapterViewManager.boundCount();
        if (boundCount <= 0 || mLayout.mCells.isEmpty() || !mLayout.usesStandardCellLayout()) {
            return 0;
        }
        final int adapterCount = mLayout.getAdapterCount();
        if (adapterCount <= 0) return 0;
        final int cellCount = mLayout.windowCellLimit();
        int hits = 0;
        final int trailingMargin = mDriver.trailingAdmissionMargin();
        final long trailingLimit =
                viewportEnd > Integer.MAX_VALUE - trailingMargin
                        ? Integer.MAX_VALUE
                        : (long) viewportEnd + trailingMargin;
        if (mDriver.nextCellOffset() <= trailingLimit) {
            int cellPosition = mDriver.getNextCellPosition();
            long cursor = mDriver.nextCellOffset();
            while (cursor <= trailingLimit
                    && cellPosition >= 0
                    && cellPosition < cellCount
                    && hits < boundCount) {
                final int firstPos = mLayout.getFirstAdapterPositionInCell(cellPosition);
                if (firstPos < 0 || firstPos >= adapterCount) break;
                final int lastPos =
                        Math.min(
                                adapterCount - 1,
                                mLayout.getLastAdapterPositionInCell(cellPosition));
                final int extent = boundCellExtentIfAllCached(firstPos, lastPos);
                if (extent <= 0) break;
                hits += (lastPos - firstPos + 1);
                cursor += (long) extent + spacing;
                cellPosition = mDriver.incrementCellPosition(cellPosition);
            }
        }
        final int leadingMargin = mDriver.leadingAdmissionMargin();
        final long prependThreshold =
                leadingMargin > 0 ? Math.min(0L, (long) spacing - leadingMargin - 1L) : 0L;
        if (mDriver.offset() > prependThreshold) {
            int cellPosition = mDriver.decrementCellPosition(mDriver.startCellPosition());
            long cursor = mDriver.offset();
            while (cursor > prependThreshold && cellPosition >= 0 && hits < boundCount) {
                final int firstPos = mLayout.getFirstAdapterPositionInCell(cellPosition);
                if (firstPos < 0 || firstPos >= adapterCount) break;
                final int lastPos =
                        Math.min(
                                adapterCount - 1,
                                mLayout.getLastAdapterPositionInCell(cellPosition));
                final int extent = boundCellExtentIfAllCached(firstPos, lastPos);
                if (extent <= 0) break;
                hits += (lastPos - firstPos + 1);
                cursor -= (long) extent + spacing;
                cellPosition = mDriver.decrementCellPosition(cellPosition);
            }
        }
        return Math.min(hits, boundCount);
    }

    private int boundCellExtentIfAllCached(final int firstPos, final int lastPos) {
        int maxExtent = 0;
        for (int pos = firstPos; pos <= lastPos; pos++) {
            final View cached = mLayout.mAdapterViewManager.peekBoundView(pos);
            if (cached == null) return 0;
            final int size = mLayout.getScrollDirectionManager().getViewSize(cached);
            if (size > maxExtent) maxExtent = size;
        }
        return maxExtent;
    }

    private void removeCellsBeforeStart(final int spacing) {
        final int leadingFloor = -mDriver.leadingAdmissionMargin();
        final int generation = mLayout.bindingGeneration();
        while (!mLayout.mCells.isEmpty() && mLayout.hasActiveHost(generation)) {
            final int size = mLayout.getCellSize(mLayout.mCells.get(0));
            final int end = mDriver.offset() + size;
            if (end >= leadingFloor) return;
            removeEdgeCell(0);
            if (!mLayout.hasActiveHost(generation)) return;
            mLayout.mLayoutSize -= size;
            mDriver.setOffset(end + spacing);
            mDriver.setStartCellPosition(
                    mDriver.incrementCellPosition(mDriver.startCellPosition()));
        }
    }

    private void removeCellsAfterEnd(final int viewportEnd, final int spacing) {
        final int trailingMargin = mDriver.trailingAdmissionMargin();
        final int trailingLimit =
                viewportEnd > Integer.MAX_VALUE - trailingMargin
                        ? Integer.MAX_VALUE
                        : viewportEnd + trailingMargin;
        final int generation = mLayout.bindingGeneration();
        while (!mLayout.mCells.isEmpty() && mLayout.hasActiveHost(generation)) {
            final int lastIndex = mLayout.mCells.size() - 1;
            final int size = mLayout.getCellSize(mLayout.mCells.get(lastIndex));
            final int start = mDriver.nextCellOffset() - spacing - size;
            if (start <= trailingLimit) return;
            removeEdgeCell(lastIndex);
            if (!mLayout.hasActiveHost(generation)) return;
            mLayout.mLayoutSize -= size;
            mDriver.setNextCellOffset(start);
        }
    }

    void removeEdgeCell(final int index) {
        final AdapterViewHandler host = mLayout.cellHost();
        final int generation = mLayout.bindingGeneration();
        final Cell cell = mLayout.mCells.remove(index);
        final int viewportEnd =
                mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        final int frameDisp = mDriver.frameDisplacement();
        if (!mLayout.mCells.isEmpty()) {
            mLayout.prefetchCoordinator().syncBoundCacheViewport(frameDisp, viewportEnd);
        } else {
            final int count = mLayout.getAdapterCount();
            final int direction = mLayout.boundCacheScrollDirection(frameDisp);
            final int cellViewCount = mLayout.getCellViewCount(cell);
            int firstInCell =
                    cellViewCount > 0
                            ? mLayout.getPosition(mLayout.getCellView(cell, 0))
                            : mLayout.getFirstPositionInDrawnCell(cell);
            int lastInCell =
                    cellViewCount > 0
                            ? mLayout.getPosition(mLayout.getCellView(cell, cellViewCount - 1))
                            : mLayout.getLastPositionInDrawnCell(cell);
            if (firstInCell < 0) firstInCell = mLayout.getFirstPositionInDrawnCell(cell);
            if (lastInCell < 0) lastInCell = mLayout.getLastPositionInDrawnCell(cell);
            final int nextPos;
            if (count <= 0) {
                nextPos = LayoutManager.INVALID_POSITION;
            } else if (direction >= 0) {
                if (lastInCell < 0) nextPos = LayoutManager.INVALID_POSITION;
                else if (lastInCell < count - 1) nextPos = lastInCell + 1;
                else nextPos = mLayout.isCircular() ? 0 : LayoutManager.INVALID_POSITION;
            } else {
                if (firstInCell < 0) nextPos = LayoutManager.INVALID_POSITION;
                else if (firstInCell > 0) nextPos = firstInCell - 1;
                else nextPos = mLayout.isCircular() ? count - 1 : LayoutManager.INVALID_POSITION;
            }
            mLayout.syncBoundCacheViewportRange(nextPos, nextPos, frameDisp, viewportEnd);
        }
        mLayout.keepFocusedChildren(cell);
        final int count = mLayout.getCellViewCount(cell);
        final boolean ascending = mLayout.boundCacheScrollDirection(frameDisp) >= 0;
        for (int step = 0; step < count; step++) {
            final int viewIndex = ascending ? step : count - 1 - step;
            final View view = mLayout.getCellView(cell, viewIndex);
            if (mLayout.hasActiveHost(generation)) {
                mLayout.detachViewportView(view);
            } else if (host != null) {
                mLayout.recycleSupersededView(host, view, generation);
            }
        }
        mLayout.retireCell(cell);
    }

    private Cell enteringCell(final int first, final boolean append, final long minimumSize) {
        final AttachmentMeasurer rows = mLayout.attachmentMeasurer();
        if (rows == null) return mLayout.getLayoutCell(first);
        final int index = append ? nextChildIndex() : 0;
        final int generation = mLayout.bindingGeneration();
        final AdapterViewHandler host = mLayout.cellHost();
        Cell cell = null;
        try {
            rows.admit(index, minimumSize);
            try {
                cell = mLayout.getLayoutCell(first);
            } finally {
                rows.endAdmission();
            }
            if (rows.isMultiViewCellLayout()
                    && (minimumSize <= 0 || mLayout.getCellSize(cell) >= minimumSize)
                    && needsGridDirection(cell, rows)) {
                attachGridRow(cell, first, index, generation, rows, minimumSize > 0);
            }
            return cell;
        } catch (final AdapterViewManager.StaleSceneBinding changed) {
            if (cell != null) mLayout.recycleSupersededCell(host, cell, generation);
            return null;
        }
    }

    private boolean needsGridDirection(final Cell cell, final AttachmentMeasurer rows) {
        final int count = mLayout.getCellViewCount(cell);
        for (int member = 0; member < count; member++) {
            if (rows.needsDirection(mLayout.getCellView(cell, member))) return true;
        }
        return false;
    }

    private void attachGridRow(
            final Cell cell,
            final int first,
            final int index,
            final int generation,
            final AttachmentMeasurer rows,
            final boolean probe) {
        if (!mLayout.hasActiveHost(generation)) throw new AdapterViewManager.StaleSceneBinding();
        final int count = mLayout.getCellViewCount(cell);
        for (int member = 0; member < count; member++) {
            rows.attachGridMember(
                    mLayout.getCellView(cell, member),
                    first + member,
                    index + member,
                    probe,
                    false);
        }
    }

    private void appendCells(final int viewportEnd, final int breadth, final int spacing) {
        final int trailingMargin = mDriver.trailingAdmissionMargin();
        final int trailingLimit =
                viewportEnd > Integer.MAX_VALUE - trailingMargin
                        ? Integer.MAX_VALUE
                        : viewportEnd + trailingMargin;
        final int leadingFloor = -mDriver.leadingAdmissionMargin();
        if (mDriver.nextCellOffset() > trailingLimit) return;
        final int cellCount = mLayout.windowCellLimit();
        int cellPosition = mDriver.getNextCellPosition();
        int skipped = 0;
        long maxReachedOffset = mDriver.nextCellOffset();
        while (mDriver.nextCellOffset() <= trailingLimit
                && cellPosition < cellCount
                && mLayout.mCells.size() < cellCount) {
            final int firstPosition = mLayout.getFirstAdapterPositionInCell(cellPosition);
            if (firstPosition >= mLayout.getAdapterCount()) break;
            final int generation = mLayout.bindingGeneration();
            final Cell cell =
                    enteringCell(
                            firstPosition, true, (long) leadingFloor - mDriver.nextCellOffset());
            if (cell == null) return;
            if (mLayout.cellHost() == null || generation != mLayout.bindingGeneration()) {
                mLayout.recycleViews(cell);
                return;
            }
            final int size = mLayout.getCellSize(cell);
            final int start = mDriver.nextCellOffset();
            final long endLong = (long) start + (long) size;
            final int end = LayoutManager.drawingCoordinate(endLong);
            if (endLong < leadingFloor) {
                final long nextOffsetLong = endLong + (long) spacing;
                mLayout.recycleViews(cell);
                mDriver.setNextCellOffset(LayoutManager.drawingCoordinate(nextOffsetLong));
                cellPosition = mDriver.incrementCellPosition(cellPosition);
                if (mLayout.mCells.isEmpty()) {
                    mDriver.setOffset(mDriver.nextCellOffset());
                    mDriver.setStartCellPosition(cellPosition);
                }
                if (nextOffsetLong > maxReachedOffset) {
                    maxReachedOffset = nextOffsetLong;
                    skipped = 0;
                } else if (++skipped >= cellCount) {
                    break;
                }
            } else {
                final int committedSize =
                        placeEnteringCell(
                                cell,
                                start,
                                end,
                                firstPosition,
                                breadth,
                                spacing,
                                true,
                                generation);
                if (committedSize < 0 || !mLayout.hasActiveHost(generation)) return;
                mLayout.mCells.add(cell);
                mLayout.mLayoutSize += committedSize;
                final long nextOffsetLong = (long) start + (long) committedSize + (long) spacing;
                mDriver.setNextCellOffset(LayoutManager.drawingCoordinate(nextOffsetLong));
                if (nextOffsetLong > maxReachedOffset) maxReachedOffset = nextOffsetLong;
                skipped = 0;
                cellPosition = mDriver.incrementCellPosition(cellPosition);
            }
        }
    }

    private void prependCells(final int viewportEnd, final int breadth, final int spacing) {
        final int leadingMargin = mDriver.leadingAdmissionMargin();
        final int trailingMargin = mDriver.trailingAdmissionMargin();
        final int prependThreshold =
                leadingMargin > 0 ? Math.min(0, spacing - leadingMargin - 1) : 0;
        final int trailingLimit =
                viewportEnd > Integer.MAX_VALUE - trailingMargin
                        ? Integer.MAX_VALUE
                        : viewportEnd + trailingMargin;
        if (mDriver.offset() <= prependThreshold) return;
        final int cellCount = mLayout.windowCellLimit();
        int cellPosition = mDriver.decrementCellPosition(mDriver.startCellPosition());
        int skipped = 0;
        long minReachedOffset = mDriver.offset();
        while (mDriver.offset() > prependThreshold
                && cellPosition >= 0
                && mLayout.mCells.size() < cellCount) {
            final int firstPosition = mLayout.getFirstAdapterPositionInCell(cellPosition);
            if (firstPosition < 0 || firstPosition >= mLayout.getAdapterCount()) break;
            final int generation = mLayout.bindingGeneration();
            final Cell cell =
                    enteringCell(
                            firstPosition,
                            false,
                            (long) mDriver.offset() - spacing - trailingLimit);
            if (cell == null) return;
            if (mLayout.cellHost() == null || generation != mLayout.bindingGeneration()) {
                mLayout.recycleViews(cell);
                return;
            }
            final int size = mLayout.getCellSize(cell);
            final long endLong = (long) mDriver.offset() - (long) spacing;
            final long startLong = endLong - (long) size;
            final int end = LayoutManager.drawingCoordinate(endLong);
            final int start = LayoutManager.drawingCoordinate(startLong);
            if (startLong <= trailingLimit) {
                final boolean wasEmpty = mLayout.mCells.isEmpty();
                final int committedSize =
                        placeEnteringCell(
                                cell,
                                start,
                                end,
                                firstPosition,
                                breadth,
                                spacing,
                                false,
                                generation);
                if (committedSize < 0 || !mLayout.hasActiveHost(generation)) return;
                if (wasEmpty) mDriver.setNextCellOffset(mDriver.offset());
                mLayout.mCells.add(0, cell);
                mDriver.setStartCellPosition(cellPosition);
                mLayout.mLayoutSize += committedSize;
                final long nextOffsetLong = endLong - (long) committedSize;
                mDriver.setOffset(LayoutManager.drawingCoordinate(nextOffsetLong));
                if (nextOffsetLong < minReachedOffset) minReachedOffset = nextOffsetLong;
                skipped = 0;
            } else {
                mLayout.recycleViews(cell);
                mDriver.setOffset(start);
                if (startLong < minReachedOffset) {
                    minReachedOffset = startLong;
                    skipped = 0;
                } else if (++skipped >= cellCount) {
                    break;
                }
            }
            cellPosition = mDriver.decrementCellPosition(cellPosition);
        }
    }

    private int placeEnteringCell(
            final Cell cell,
            final int start,
            final int end,
            final int first,
            final int breadth,
            final int spacing,
            final boolean fromStart,
            final int generation) {
        final AdapterViewHandler host = mLayout.cellHost();
        final int focused = mLayout.getFocusPositionToRestore();
        final boolean restoringFocus =
                focused >= first && (long) focused - first < mLayout.getCellViewCount(cell);
        if (mLayout.attachmentMeasurer() != null
                && mLayout.getCellViewCount(cell) > 0
                && mLayout.getCellView(cell, 0).getParent() == mViewGroup) {
            mLayout.layoutCell(cell, start, end, first, breadth, spacing);
            if (mLayout.hasActiveHost(generation)) return end - start;
            mLayout.recycleSupersededCell(host, cell, generation);
            return -1;
        }
        final int nestedReattach = prepareNestedCollectionsForReattach(cell);
        final boolean overlappingTiles =
                spacing < 0
                        && mLayout.mAdapterViewManager.tracksLayoutDirection()
                        && mLayout.usesStandardCellLayout();
        final boolean attachBeforeLayout =
                restoringFocus || nestedReattach != LayoutManager.REATTACH_NONE || overlappingTiles;
        final int childIndex = fromStart ? nextChildIndex() : 0;
        if (!attachBeforeLayout) {
            mLayout.layoutCell(cell, start, end, first, breadth, spacing);
            if (!mLayout.hasActiveHost(generation)) {
                mLayout.recycleSupersededCell(host, cell, generation);
                return -1;
            }
            if (!attachCell(cell, first, childIndex, generation)) {
                mLayout.recycleSupersededCell(host, cell, generation);
                return -1;
            }
            return end - start;
        }
        if (!attachCell(cell, first, childIndex, generation)) {
            mLayout.recycleSupersededCell(host, cell, generation);
            return -1;
        }
        int committedSize = end - start;
        if (nestedReattach != LayoutManager.REATTACH_NONE) {
            remeasureDirtyCellViews(cell);
            if (!mLayout.hasActiveHost(generation)) {
                mLayout.recycleSupersededCell(host, cell, generation);
                return -1;
            }
            committedSize = mLayout.getCellSize(cell);
        }
        final int layoutStart = fromStart ? start : end - committedSize;
        final int layoutEnd = fromStart ? start + committedSize : end;
        mLayout.layoutCell(cell, layoutStart, layoutEnd, first, breadth, spacing);
        if (!mLayout.hasActiveHost(generation)) {
            mLayout.recycleSupersededCell(host, cell, generation);
            return -1;
        }
        return committedSize;
    }

    private int prepareNestedCollectionsForReattach(final Cell cell) {
        int mode = LayoutManager.REATTACH_NONE;
        final int count = mLayout.getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            final int viewMode =
                    mLayout.prepareNestedCollectionViewForReattach(
                            mLayout.getCellView(cell, index));
            if (viewMode > mode) mode = viewMode;
        }
        return mode;
    }

    private void remeasureDirtyCellViews(final Cell cell) {
        final int count = mLayout.getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            if (mLayout.getCellView(cell, index).isLayoutRequested()) {
                mLayout.measure(cell, mViewGroup);
                return;
            }
        }
    }

    private int nextChildIndex() {
        if (mLayout.usesStandardCellLayout()) return mLayout.mAdapterViewManager.viewportCount();
        return mLayout.getDrawPosition(mLayout.mCells, mLayout.mCells.size());
    }

    private boolean attachCell(
            final Cell cell,
            final int firstPosition,
            final int drawPosition,
            final int generation) {
        final int count = mLayout.getCellViewCount(cell);
        for (int index = 0; index < count; index++) {
            if (!mLayout.hasActiveHost(generation)) return false;
            mLayout.attachViewportView(
                    mLayout.getCellView(cell, index), firstPosition + index, drawPosition + index);
        }
        return mLayout.hasActiveHost(generation);
    }
}
