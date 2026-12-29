// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/**
 * Computes scroll offsets, input scrollability, drag headroom, scrollbar geometry, wrapped breadth
 * measurement, and visible-item bounds on behalf of {@link LayoutManager}.
 */
final class LayoutViewportMetrics<Cell> {
    private static final int NO_BREADTH = 0;
    private static final int NOT_WRAPPING = -1;
    private static final int MAX = Integer.MAX_VALUE / 2;

    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private final LayoutManagerAttributes mAttributes;
    private int mMeasuredContentBreadth = NOT_WRAPPING;

    LayoutViewportMetrics(
            final LayoutManager<Cell> layout,
            final ViewGroup viewGroup,
            final LayoutManagerAttributes attributes) {
        mLayout = layout;
        mViewGroup = viewGroup;
        mAttributes = attributes;
    }

    boolean isWrappingBreadth() {
        return mMeasuredContentBreadth != NOT_WRAPPING;
    }

    boolean hasExactBreadth() {
        return mMeasuredContentBreadth == NOT_WRAPPING;
    }

    int measureBreadth(final ViewGroup viewGroup, final int breadthMeasureSpec) {
        final int mode = View.MeasureSpec.getMode(breadthMeasureSpec);
        final int specBreadth = View.MeasureSpec.getSize(breadthMeasureSpec);
        switch (mode) {
            case View.MeasureSpec.AT_MOST:
                return Math.min(getWrappedBreadth(viewGroup), specBreadth);
            case View.MeasureSpec.UNSPECIFIED:
                return getWrappedBreadth(viewGroup);
            case View.MeasureSpec.EXACTLY:
            default:
                mMeasuredContentBreadth = NOT_WRAPPING;
                return specBreadth;
        }
    }

    private int getWrappedBreadth(final ViewGroup viewGroup) {
        final int contentBreadth = getContentBreadth(viewGroup);
        final int breadthPadding =
                mLayout.getScrollDirectionManager().getViewGroupBreadthPadding(viewGroup);
        mMeasuredContentBreadth = contentBreadth;
        return contentBreadth + breadthPadding;
    }

    void requestLayoutWhenADrawnCellOutgrowsTheMeasure() {
        if (mMeasuredContentBreadth == NOT_WRAPPING) return;
        final int largestDrawnCellBreadth = getLargestDrawnCellBreadth();
        if (largestDrawnCellBreadth <= mMeasuredContentBreadth) return;
        mMeasuredContentBreadth = largestDrawnCellBreadth;
        mLayout.postRequestLayout();
    }

    private int getContentBreadth(final ViewGroup viewGroup) {
        if (mLayout.pendingJumpReplacesCells()) {
            final int adapterCount = mLayout.getAdapterCount();
            if (adapterCount == 0) return NO_BREADTH;
            final int targetPosition =
                    mLayout.requestCoordinator()
                            .getSelectionPosition(
                                    mLayout.requestCoordinator().pendingJumpPosition(),
                                    adapterCount);
            return getLargestViewportCellBreadth(
                    viewGroup, mLayout.getCellPosition(targetPosition));
        }
        if (!mLayout.mCells.isEmpty()) return getLargestDrawnCellBreadth();
        return getLargestViewportCellBreadth(viewGroup, mLayout.getStartCellPositionToDraw());
    }

    private int getLargestDrawnCellBreadth() {
        int largestBreadth = NO_BREADTH;
        for (int cellIndex = 0; cellIndex < mLayout.mCells.size(); cellIndex++) {
            largestBreadth =
                    Math.max(largestBreadth, mLayout.getCellBreadth(mLayout.mCells.get(cellIndex)));
        }
        return largestBreadth;
    }

    private int getLargestViewportCellBreadth(
            final ViewGroup viewGroup, final int initialStartCellPosition) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        if (views.isEmpty()) return NO_BREADTH;

        final int viewGroupSize = mLayout.getScrollDirectionManager().getViewGroupSize(viewGroup);
        final int cellSpacing = mLayout.getCellSpacing();
        final int cellCount = mLayout.windowCellLimit();
        final int adapterCount = mLayout.getAdapterCount();
        final int generation = views.bindingGeneration();
        int largestBreadth = NO_BREADTH;
        int nextCellStart = mLayout.getStartSizePadding();
        int cellPosition = initialStartCellPosition;
        if (mLayout.getFirstAdapterPositionInCell(cellPosition) >= adapterCount) {
            cellPosition = mLayout.getCellPosition(Math.max(adapterCount - 1, 0));
        }
        for (int cellsMeasured = 0; cellsMeasured < cellCount; cellsMeasured++) {
            if (nextCellStart > viewGroupSize) break;
            final int adapterPosition = mLayout.getFirstAdapterPositionInCell(cellPosition);
            if (adapterPosition >= adapterCount) break;
            final Cell cell = mLayout.getCell(adapterPosition);
            final int cellBreadth = mLayout.getCellBreadth(cell);
            final int cellSize = mLayout.getCellSize(cell);
            final int viewCount = mLayout.getCellViewCount(cell);
            for (int index = 0; index < viewCount; index++) {
                views.recycleMeasured(mLayout.getCellView(cell, index), generation);
            }
            mLayout.retireCell(cell);
            if (generation != views.bindingGeneration()) break;
            largestBreadth = Math.max(largestBreadth, cellBreadth);
            nextCellStart += cellSize + cellSpacing;
            cellPosition = mLayout.windowDriver().incrementCellPosition(cellPosition);
        }
        return largestBreadth;
    }

    long exactScrollOffset() {
        if (mLayout.isCircular() || mLayout.mCells.isEmpty()) {
            return LayoutHostPort.UNKNOWN_SCROLL_OFFSET;
        }
        final int cell = mLayout.getStartCellPosition();
        final int edge = mLayout.getCellStart(mLayout.mCells.get(0));
        final int generation = mLayout.bindingGeneration();
        final boolean reversedBefore = mLayout.getScrollDirectionManager().reversed();
        if (cell != 0
                && (!mLayout.preparePixelIndex() || generation != mLayout.bindingGeneration())) {
            return LayoutHostPort.UNKNOWN_SCROLL_OFFSET;
        }
        final long start = cell == 0 ? 0L : mLayout.getIndexedCellStart(cell);
        if (mLayout.mCells.isEmpty()
                || generation != mLayout.bindingGeneration()
                || reversedBefore != mLayout.getScrollDirectionManager().reversed()
                || start < 0L
                || (cell != 0 && !mLayout.measuredIndexIsValid())) {
            return LayoutHostPort.UNKNOWN_SCROLL_OFFSET;
        }
        final long logical = start + mLayout.getStartSizePadding() - edge;
        return reversedBefore ? -logical : logical;
    }

    int currentScrollItem() {
        if (mLayout.mCells.isEmpty()) return LayoutManager.INVALID_POSITION;
        if (mLayout.hasFlingSnapPosition()) {
            final Cell nearest =
                    mLayout.snapEngine()
                            .getNearestCellToSnapPosition(mLayout.getSizeInsidePadding(mViewGroup));
            return mLayout.getRepresentativePosition(nearest);
        }
        for (int index = 0; index < mLayout.mCells.size(); index++) {
            final View visible =
                    mLayout.updateCoordinator().firstVisibleGridMember(mLayout.mCells.get(index));
            if (visible != null) return mLayout.getPosition(visible);
        }
        return LayoutManager.INVALID_POSITION;
    }

    boolean canScrollForInput(final int direction) {
        if (direction == 0 || !mLayout.hasAScrollTarget()) return false;
        final int size = mLayout.getSizeInsidePadding(mViewGroup);
        if (size <= 0) return false;
        if (mLayout.isCircular()) {
            return mLayout.getCellCount() > 1 || mLayout.getCellSizeTotal() > size;
        }
        if (mLayout.windowDriver().shortContentAtEnd(size)) return false;
        if (direction > 0) {
            final Cell last = mLayout.mCells.get(mLayout.mCells.size() - 1);
            if (mLayout.getLastPositionInDrawnCell(last) < mLayout.getAdapterCount() - 1) {
                return true;
            }
            final int limit = mLayout.snapEngine().drawLimitMoveBackward(size, last);
            return mLayout.getCellStart(last) > limit;
        }
        final Cell first = mLayout.mCells.get(0);
        if (mLayout.getFirstPositionInDrawnCell(first) > 0) return true;
        final int limit = mLayout.snapEngine().drawLimitMoveForward(size, first);
        return mLayout.getCellEnd(first) < limit;
    }

    int getRemainingDragHeadroomPxForStaging(final int physicalDirection, final int animationId) {
        if (mAttributes.isViewPager() && animationId != mLayout.windowDriver().animationId()) {
            return getRemainingDragHeadroomPxInternal(physicalDirection, false);
        }
        return getRemainingDragHeadroomPxInternal(physicalDirection, true);
    }

    int getRemainingDragHeadroomPx(final int physicalDirection) {
        return getRemainingDragHeadroomPxInternal(physicalDirection, true);
    }

    private int getRemainingDragHeadroomPxInternal(
            final int physicalDirection, final boolean applyCurrentPageLimit) {
        if (!mLayout.supportsSubpixelCanvasTranslation()
                || mLayout.mCells.isEmpty()
                || physicalDirection == 0
                || !mLayout.hasAScrollTarget()) {
            return 0;
        }
        final int size = mLayout.getSizeInsidePadding(mViewGroup);
        if (size <= 0) return 0;
        if (mLayout.isCircular()) {
            return (mLayout.getCellCount() > 1 || mLayout.getCellSizeTotal() > size)
                    ? Integer.MAX_VALUE
                    : 0;
        }
        if (mLayout.windowDriver().shortContentAtEnd(size)) return 0;
        final int logicalDirection = mLayout.axisDelta(Integer.signum(physicalDirection));
        int headroom = Integer.MAX_VALUE;
        if (applyCurrentPageLimit
                && mAttributes.isViewPager()
                && mLayout.windowDriver().isAnimationGesture()) {
            final int animDisp = mLayout.windowDriver().animationDisplacement();
            final long remainingPage =
                    logicalDirection < 0
                            ? (long) mLayout.mViewPageDistanceForward + (long) animDisp
                            : (long) mLayout.mViewPageDistanceBack - (long) animDisp;
            if (remainingPage <= 0L) return 0;
            headroom = (int) Math.min(Integer.MAX_VALUE, remainingPage);
        }
        if (logicalDirection < 0) {
            final Cell last = mLayout.mCells.get(mLayout.mCells.size() - 1);
            if (mLayout.getLastPositionInDrawnCell(last) >= mLayout.getAdapterCount() - 1) {
                final int limit = mLayout.snapEngine().drawLimitMoveBackward(size, last);
                final int slack = mLayout.getCellStart(last) - limit;
                return slack <= 0 ? 0 : Math.min(headroom, slack);
            }
            return headroom;
        }
        final Cell first = mLayout.mCells.get(0);
        if (mLayout.getFirstPositionInDrawnCell(first) <= 0) {
            final int limit = mLayout.snapEngine().drawLimitMoveForward(size, first);
            final int slack = limit - mLayout.getCellEnd(first);
            return slack <= 0 ? 0 : Math.min(headroom, slack);
        }
        return headroom;
    }

    int adjacentFocusScrollDelta(final ViewGroup host, final int target) {
        if (mLayout.mCells.isEmpty() || mLayout.isPositionDrawn(target)) return 0;
        final int cellPosition = mLayout.getCellPosition(target);
        final long cellIndex = mLayout.snapEngine().getCellIndexOf(cellPosition);
        final int drawnCount = mLayout.mCells.size();
        final long deltaCells;
        if (cellIndex >= drawnCount) {
            if (mLayout.isCircular()) {
                final long cellCount = mLayout.getCellCount();
                final long ahead = cellIndex - (drawnCount - 1L);
                final long behind = cellIndex - cellCount;
                deltaCells = Math.abs(behind) < ahead ? behind : ahead;
            } else {
                deltaCells = cellIndex - (drawnCount - 1L);
            }
        } else if (cellIndex < 0) {
            deltaCells = cellIndex;
        } else {
            return 0;
        }
        if (deltaCells == 0L || Math.abs(deltaCells) > 2L) return 0;
        int start = mLayout.getStartSizePadding();
        final int end = start + mLayout.getSizeInsidePadding(host);
        final View pinned = mLayout.getPinnedHeading();
        if (pinned != null && pinned.getParent() == host) {
            final int headingEnd = mLayout.getScrollDirectionManager().getViewEnd(pinned);
            if (headingEnd > start && headingEnd < end) start = headingEnd;
        }
        final Cell edgeCell = mLayout.mCells.get(deltaCells > 0 ? drawnCount - 1 : 0);
        final int edgeSize = mLayout.getCellSize(edgeCell);
        final int spacing = Math.max(0, mLayout.getCellSpacing());
        final int cellStep =
                edgeSize > 0
                        ? edgeSize + spacing
                        : Math.max(1, (end - start) / Math.max(1, drawnCount));
        final int steps = (int) Math.abs(deltaCells);
        if (deltaCells > 0) {
            final int tailSlack = Math.max(0, mLayout.getCellEnd(edgeCell) - end);
            return mLayout.axisDelta(-Math.max(1, tailSlack + steps * cellStep));
        }
        final int headSlack = Math.max(0, start - mLayout.getCellStart(edgeCell));
        return mLayout.axisDelta(Math.max(1, headSlack + steps * cellStep));
    }

    int getFirstVisibleAdapterPosition() {
        final View heading = mLayout.getPinnedHeading();
        if (heading != null && heading.getParent() == mViewGroup) {
            return mLayout.getPosition(heading);
        }
        final int drawnCellCount = mLayout.mCells.size();
        for (int cellIndex = 0; cellIndex < drawnCellCount; cellIndex++) {
            final Cell cell = mLayout.mCells.get(cellIndex);
            if (isCellOnScreen(cell)) {
                if (mLayout.usesViewportTiles()) return mLayout.getFirstPositionInDrawnCell(cell);
                return mLayout.getPosition(mLayout.getCellView(cell, 0));
            }
        }
        return LayoutManager.INVALID_POSITION;
    }

    int getLastVisibleAdapterPosition() {
        for (int cellIndex = mLayout.mCells.size() - 1; cellIndex >= 0; cellIndex--) {
            final Cell cell = mLayout.mCells.get(cellIndex);
            if (isCellOnScreen(cell)) {
                if (mLayout.usesViewportTiles()) return mLayout.getLastPositionInDrawnCell(cell);
                return mLayout.getPosition(
                        mLayout.getCellView(cell, mLayout.getCellViewCount(cell) - 1));
            }
        }
        return LayoutManager.INVALID_POSITION;
    }

    private boolean isCellOnScreen(final Cell cell) {
        final int visibleStart = mLayout.getStartSizePadding();
        final int laidOutSize =
                mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        final int visibleEnd = laidOutSize - mLayout.getEndSizePadding();
        return mLayout.getCellEnd(cell) > visibleStart && mLayout.getCellStart(cell) < visibleEnd;
    }

    float getScrollBarExtent() {
        if (mLayout.mAdapterViewManager.getAdapterCount() == 0
                || mLayout.mCells.isEmpty()
                || mLayout.mLayoutCellCount <= 0f) {
            return 0;
        }
        final float averageVisibleCellSize = mLayout.mLayoutSize / mLayout.mLayoutCellCount;
        final float totalCellCount = mLayout.getCellCount();
        final float maxAverageCellSize = MAX / totalCellCount;
        if (averageVisibleCellSize < maxAverageCellSize) {
            return mLayout.getViewGroupSize(mViewGroup);
        }
        return MAX * (mLayout.mLayoutCellCount / totalCellCount);
    }

    float getScrollBarRange() {
        if (mLayout.mAdapterViewManager.getAdapterCount() == 0
                || mLayout.mCells.isEmpty()
                || mLayout.mLayoutCellCount <= 0f) {
            return 0;
        }
        final float averageVisibleCellSize = mLayout.mLayoutSize / mLayout.mLayoutCellCount;
        final float totalCellCount = mLayout.getCellCount();
        final float maxAverageCellSize = MAX / totalCellCount;
        return Math.min(averageVisibleCellSize, maxAverageCellSize) * totalCellCount;
    }

    float getScrollBarOffset() {
        if (mLayout.mAdapterViewManager.getAdapterCount() == 0
                || mLayout.mCells.isEmpty()
                || mLayout.mLayoutCellCount <= 0f) {
            return 0;
        }
        final Cell cell = mLayout.mCells.get(0);
        final float totalCellCount = mLayout.getCellCount();
        final float averageVisibleCellSize = mLayout.mLayoutSize / mLayout.mLayoutCellCount;
        final float maxAverageCellSize = MAX / totalCellCount;
        final float startPosition = mLayout.getStartCellPosition();
        final float offset = mLayout.getOffset() - mLayout.getStartSizePadding();
        final float rawLogical;
        if (averageVisibleCellSize < maxAverageCellSize) {
            rawLogical = averageVisibleCellSize * startPosition - offset;
        } else {
            final float viewSize = Math.max(mLayout.getCellSize(cell), 1);
            final float ratio = maxAverageCellSize / viewSize;
            rawLogical = maxAverageCellSize * startPosition - offset * ratio;
        }
        final float logical = Math.max(0f, rawLogical);
        return mLayout.getScrollDirectionManager().reversed()
                ? Math.max(0f, getScrollBarRange() - getScrollBarExtent() - logical)
                : logical;
    }
}
