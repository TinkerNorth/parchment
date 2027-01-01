// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import java.util.List;

/**
 * Owns snap alignment, reading-line targets, magnetic/fling snap projection, pager intervals, and
 * position-seek distance calculations on behalf of {@link LayoutManager}.
 */
final class SnapAndReadingLineEngine<Cell> {
    private static final int MAX = Integer.MAX_VALUE / 2;

    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private final LayoutManagerAttributes mAttributes;
    private final SnapStrategyPort.PageInterval<Cell> mPageIntervalInterface;
    private SnapStrategyPort<Cell> mSnapPositionInterface;
    private SnapAlignment mAlignment;
    private SnapStrategyPort<Cell> mSeekLine;
    private int mMaxFlingItems;
    private boolean mTapToSnapExplicit;
    private boolean mTapToSnapEnabled;
    private boolean mAlignCircularItems;
    private int mAlignmentTarget = LayoutManager.INVALID_POSITION;
    private int mAlignmentSize = -1;
    private int mAlignmentStartPadding;
    private int mAlignmentBreadth;

    SnapAndReadingLineEngine(
            final LayoutManager<Cell> layout,
            final ViewGroup viewGroup,
            final LayoutManagerAttributes attributes) {
        mLayout = layout;
        mViewGroup = viewGroup;
        mAttributes = attributes;
        mSnapPositionInterface =
                SnapStrategyFactory.resolveSnapStrategy(
                        getEffectiveSnapPosition(), attributes.scrollWithinContent());
        mPageIntervalInterface =
                SnapStrategyFactory.resolvePageInterval(attributes.getViewPagerInterval());
    }

    SnapAlignment alignment() {
        return mAlignment;
    }

    int alignmentTarget() {
        return mAlignmentTarget;
    }

    void setAlignmentTarget(final int target) {
        mAlignmentTarget = target;
    }

    void clearAlignmentTarget() {
        mAlignmentTarget = LayoutManager.INVALID_POSITION;
    }

    int alignmentSize() {
        return mAlignmentSize;
    }

    void updateAlignmentViewport(final int newSize, final int paddedBreadth) {
        mAlignmentSize = newSize;
        mAlignmentBreadth = paddedBreadth;
        mAlignmentStartPadding = mLayout.getStartSizePadding();
    }

    boolean setCellSnapAlignment(final SnapAlignment alignment) {
        if ((mLayout.isCircular() && !mAlignCircularItems) || alignment == mAlignment) return false;
        final int size = mLayout.getSizeInsidePadding(mViewGroup);
        rememberAlignmentTarget(size);
        mAlignment = alignment;
        mLayout.reconfigureSceneGeometry();
        updateSnapStrategy();
        return true;
    }

    void setMaxFlingItems(final int maxItems) {
        if (maxItems < 0) throw new IllegalArgumentException("maxFlingItems must be >= 0");
        mMaxFlingItems = maxItems;
    }

    int getMaxFlingItems() {
        return mMaxFlingItems;
    }

    void setTapToSnapEnabled(final boolean enabled) {
        mTapToSnapExplicit = true;
        mTapToSnapEnabled = enabled;
    }

    boolean isTapToSnapEnabled() {
        return mTapToSnapEnabled;
    }

    boolean shouldSnapOnTap() {
        return mTapToSnapExplicit ? mTapToSnapEnabled : mLayout.isSnapToPosition();
    }

    void updateSnapStrategy() {
        final boolean bounded = !mLayout.isCircular() && mAttributes.scrollWithinContent();
        mSnapPositionInterface =
                mAlignment == null
                        ? SnapStrategyFactory.resolveSnapStrategy(
                                getEffectiveSnapPosition(), bounded)
                        : SnapStrategyFactory.resolveAlignmentStrategy(mAlignment, bounded);
    }

    void rememberAlignmentTarget(final int size) {
        if (mAlignmentTarget != LayoutManager.INVALID_POSITION || mLayout.mCells.isEmpty()) return;
        final int selected = mLayout.getSelectedPosition();
        if (selected >= 0 && mLayout.isPositionDrawn(selected)) {
            mAlignmentTarget = selected;
        } else {
            mAlignmentTarget =
                    mLayout.getRepresentativePosition(
                            getNearestCellToSnapPosition(Math.max(0, size)));
        }
    }

    boolean alignmentViewportChanged(final int size, final int paddedBreadth) {
        return mAlignmentSize >= 0
                && (mAlignmentSize != size
                        || mAlignmentBreadth != paddedBreadth
                        || mAlignmentStartPadding != mLayout.getStartSizePadding());
    }

    boolean hasConfiguredReadingLine() {
        return mAlignment != null || !mAttributes.isSnapPositionOnScreen();
    }

    boolean hasExplicitReadingLine() {
        return mAlignment != null
                || (mAlignCircularItems
                        && mLayout.isSnapToPosition()
                        && !mAttributes.isSnapPositionOnScreen());
    }

    boolean isSnapToPosition() {
        return mAlignment != null || mAttributes.isSnapToPosition();
    }

    void alignCircularItems() {
        if (!mLayout.isCircular()) return;
        mAlignCircularItems = true;
        mSnapPositionInterface =
                SnapStrategyFactory.resolveSnapStrategy(getEffectiveSnapPosition(), false);
    }

    SnapPosition getEffectiveSnapPosition() {
        if (mLayout.isCircular() && !(mAlignCircularItems && mLayout.isSnapToPosition())) {
            return SnapPosition.onScreen;
        }
        final SnapPosition requested = mAttributes.getSnapPosition();
        if (mLayout.mWindow.useLogicalDirection() && mLayout.mWindow.isReverseLayout()) {
            if (requested == SnapPosition.start) return SnapPosition.end;
            if (requested == SnapPosition.end) return SnapPosition.start;
        }
        return requested;
    }

    boolean needsIncomingViewForRedrawOffset() {
        return mSnapPositionInterface.needsIncomingViewForRedrawOffset();
    }

    int redrawOffset(final View incoming, final View outgoing) {
        return mSnapPositionInterface.getRedrawOffset(
                mLayout.getScrollDirectionManager(), incoming, outgoing);
    }

    int absoluteSnapPosition(final int size, final int cellSize, final Move move) {
        return mSnapPositionInterface.getAbsoluteSnapPosition(mLayout, size, cellSize, move);
    }

    int drawLimitMoveBackward(final int size, final Cell cell) {
        return mSnapPositionInterface.getDrawLimitMoveBackwardOverDrawAdjust(
                mLayout, mLayout.mCells, size, cell);
    }

    int drawLimitMoveForward(final int size, final Cell cell) {
        return mSnapPositionInterface.getDrawLimitMoveForwardOverDrawAdjust(
                mLayout, mLayout.mCells, size, cell);
    }

    void setViewPageDistances(final int size) {
        if (!mAttributes.isViewPager()) return;
        final int anchorIndex = getNearestCellIndexToSnapPosition(size);
        final Cell anchorCell = mLayout.mCells.get(anchorIndex);
        final int anchorStart = mLayout.getCellStart(anchorCell);
        final int anchorSnapDisplacement = mLayout.getSnapDisplacement(size, anchorCell);
        final int anchorSnappedStart = anchorStart + anchorSnapDisplacement;
        final int viewportEnd = mLayout.getStartSizePadding() + size;
        final int maximumPageSize = viewportEnd - anchorSnappedStart;

        final long forwardCellIndex =
                mPageIntervalInterface.getPageCellIndexForward(
                        mLayout, maximumPageSize, anchorIndex, anchorStart);
        mLayout.mViewPageDistanceForward =
                mLayout.getCellStartAtIndex(forwardCellIndex) - anchorSnappedStart;

        final long backCellIndex =
                mPageIntervalInterface.getPageCellIndexBack(
                        mLayout, maximumPageSize, anchorIndex, anchorStart);
        mLayout.mViewPageDistanceBack =
                anchorSnappedStart - mLayout.getCellStartAtIndex(backCellIndex);
    }

    int getSnapDisplacement(final int size, final Cell cell) {
        return mSnapPositionInterface.getUnboundedSnapToPixelDistance(mLayout, size, cell);
    }

    int getCellStartAtIndex(final long cellIndex) {
        final int lastCellIndex = mLayout.mCells.size() - 1;
        if (cellIndex < 0) return mLayout.getCellStartExtrapolatedBeforeFirst(cellIndex);
        if (cellIndex > lastCellIndex) return mLayout.getCellStartExtrapolatedAfterLast(cellIndex);
        return mLayout.getCellStart(mLayout.mCells.get((int) cellIndex));
    }

    int getCellStartExtrapolatedBeforeFirst(final long cellIndex) {
        final Cell firstCell = mLayout.mCells.get(0);
        final long step = mLayout.getCellSize(firstCell) + mLayout.getCellSpacing();
        final long steps = Math.min(-cellIndex, getCellsBeforeFirst());
        return drawableCellStart(mLayout.getCellStart(firstCell) - steps * step);
    }

    int getCellStartExtrapolatedAfterLast(final long cellIndex) {
        final int lastCellIndex = mLayout.mCells.size() - 1;
        final Cell lastCell = mLayout.mCells.get(lastCellIndex);
        final long step = mLayout.getCellSize(lastCell) + mLayout.getCellSpacing();
        final long steps = Math.min(cellIndex - lastCellIndex, getCellsAfterLast());
        return drawableCellStart(mLayout.getCellStart(lastCell) + steps * step);
    }

    private static int drawableCellStart(final long cellStart) {
        if (cellStart > MAX) return MAX;
        if (cellStart < -MAX) return -MAX;
        return (int) cellStart;
    }

    int getNearestCellIndexToSnapPosition(final int size) {
        final int fittedSize =
                mSnapPositionInterface.getFittedContentSize(mLayout, mLayout.mCells, size);
        return getNearestCellIndexToSnapPosition(size, fittedSize);
    }

    private int getNearestCellIndexToSnapPosition(final int size, final int fittedSize) {
        int nearestCellIndex = 0;
        int nearestCellDistance = getCellSettleDistance(size, 0, fittedSize);
        for (int cellIndex = 1; cellIndex < mLayout.mCells.size(); cellIndex++) {
            final int currentCellDistance = getCellSettleDistance(size, cellIndex, fittedSize);
            if (isCloserToTheSnapPosition(
                    size, cellIndex, currentCellDistance, nearestCellIndex, nearestCellDistance)) {
                nearestCellDistance = currentCellDistance;
                nearestCellIndex = cellIndex;
            }
        }
        return nearestCellIndex;
    }

    private int getCellSettleDistance(final int size, final int cellIndex, final int fittedSize) {
        return mSnapPositionInterface.getCellSettleDistance(
                mLayout, mLayout.mCells, size, mLayout.mCells.get(cellIndex), fittedSize);
    }

    private boolean isCloserToTheSnapPosition(
            final int size,
            final int cellIndex,
            final int cellDistance,
            final int nearestCellIndex,
            final int nearestCellDistance) {
        if (cellDistance < nearestCellDistance) return true;
        if (cellDistance != nearestCellDistance) return false;
        return getCellDistanceFromSnapPosition(size, cellIndex)
                < getCellDistanceFromSnapPosition(size, nearestCellIndex);
    }

    private int getCellDistanceFromSnapPosition(final int size, final int cellIndex) {
        return mSnapPositionInterface.getCellDistanceFromSnapPosition(
                mLayout, size, mLayout.mCells.get(cellIndex));
    }

    Cell getNearestCellToSnapPosition(final int size) {
        if (mLayout.mCells.isEmpty()) return null;
        return mLayout.mCells.get(getNearestCellIndexToSnapPosition(size));
    }

    Cell getCellToSnapTo(final int size) {
        if (mLayout.mCells.isEmpty() || !hasConfiguredReadingLine()) return null;
        return getNearestCellToSnapPosition(size);
    }

    int getSnapToPixelDistance(final int size, final Cell cell, final int fittedSize) {
        return mSnapPositionInterface.getSnapToPixelDistance(
                mLayout, mLayout.mCells, size, cell, fittedSize);
    }

    int getSnapToPixelDistance(final int size, final Cell cell) {
        return mSnapPositionInterface.getSnapToPixelDistance(mLayout, mLayout.mCells, size, cell);
    }

    int getSnapToPixelDistanceForView(final int size, final View view) {
        final Cell cell = mLayout.getCellContainingView(view);
        return cell == null ? 0 : getSnapToPixelDistance(size, cell);
    }

    int getTapSnapDistanceForView(final int size, final View view) {
        final Cell cell = mLayout.getCellContainingView(view);
        if (cell == null) return 0;
        if (hasConfiguredReadingLine()) return getSnapToPixelDistance(size, cell);
        final boolean bounded = !mLayout.isCircular() && mAttributes.scrollWithinContent();
        final SnapStrategyPort<Cell> fallback =
                SnapStrategyFactory.resolveSnapStrategy(SnapPosition.center, bounded);
        return fallback.getSnapToPixelDistance(mLayout, mLayout.mCells, size, cell);
    }

    int getViewPagerScrollDistance(final Move move) {
        if (mLayout.mCells.isEmpty()) return 0;
        final int animDisp = mLayout.mWindow.animationDisplacement();
        return move == Move.forward
                ? -mLayout.mViewPageDistanceForward - animDisp
                : mLayout.mViewPageDistanceBack - animDisp;
    }

    boolean hasFlingSnapPosition() {
        return mLayout.isSnapToPosition()
                && hasConfiguredReadingLine()
                && !mLayout.mCells.isEmpty();
    }

    boolean hasReadingLineFlingSnap() {
        return mLayout.isSnapToPosition()
                && (getEffectiveSnapPosition() != SnapPosition.onScreen || mAlignment != null)
                && !mLayout.mCells.isEmpty();
    }

    int getFlingSnapAdjustment(final ViewGroup viewGroup, final int displacement) {
        if (!hasFlingSnapPosition()) return 0;
        return projectedSnap(viewGroup, displacement, false);
    }

    int getMagneticSnapAdjustment(
            final ViewGroup viewGroup, final int displacement, final float velocityPxPerSec) {
        final List<Cell> cells = mLayout.mCells;
        if (cells.isEmpty()
                || mLayout.mRequests.hasPendingReveal()
                || (displacement == 0 && mLayout.mRequests.isHoldingReveal())
                || mLayout.mRequests.hasPendingJump()) {
            return 0;
        }
        final SnapStrategyPort<Cell> snapInterface =
                hasConfiguredReadingLine()
                        ? mSnapPositionInterface
                        : SnapStrategyFactory.resolveSnapStrategy(
                                SnapPosition.start,
                                !mLayout.isCircular() && mAttributes.scrollWithinContent());
        final int size = mLayout.getSizeInsidePadding(viewGroup);
        final int cellSpacing = mLayout.getCellSpacing();
        final int fittedSize = snapInterface.getFittedContentSize(mLayout, cells, size);
        final Cell firstCell = cells.get(0);
        final Cell lastCell = cells.get(cells.size() - 1);
        final int firstDistance =
                snapInterface.getSnapToPixelDistance(mLayout, cells, size, firstCell, fittedSize);
        final int lastDistance =
                snapInterface.getSnapToPixelDistance(mLayout, cells, size, lastCell, fittedSize);

        if (displacement > firstDistance) {
            final long step = (long) mLayout.getCellSize(firstCell) + (long) cellSpacing;
            if (step <= 0L) {
                return LayoutManager.drawingCoordinate((long) firstDistance - (long) displacement);
            }
            final long limit = Math.max(0, getCellsBeforeFirst());
            final long distance = (long) displacement - (long) firstDistance;
            final long lowSteps = Math.min(distance / step, limit);
            final long highSteps = Math.min(lowSteps + 1L, limit);
            final long lowTarget = (long) firstDistance + lowSteps * step;
            final long highTarget = (long) firstDistance + highSteps * step;
            final long chosen =
                    preferSnapCandidate(displacement, lowTarget, highTarget, velocityPxPerSec);
            if (mMaxFlingItems > 0) {
                final long chosenSteps = chosen == highTarget ? highSteps : lowSteps;
                return clampSnapAdjustmentToMaxFlingItems(
                        snapInterface, size, fittedSize, displacement, -chosenSteps);
            }
            return LayoutManager.drawingCoordinate(chosen - (long) displacement);
        }

        if (displacement < lastDistance) {
            final long step = (long) mLayout.getCellSize(lastCell) + (long) cellSpacing;
            if (step <= 0L) {
                return LayoutManager.drawingCoordinate((long) lastDistance - (long) displacement);
            }
            final long limit = Math.max(0, getCellsAfterLast());
            final long distance = (long) lastDistance - (long) displacement;
            final long lowSteps = Math.min(distance / step, limit);
            final long highSteps = Math.min(lowSteps + 1L, limit);
            final long lowTarget = (long) lastDistance - lowSteps * step;
            final long highTarget = (long) lastDistance - highSteps * step;
            final long chosen =
                    preferSnapCandidate(displacement, lowTarget, highTarget, velocityPxPerSec);
            if (mMaxFlingItems > 0) {
                final long chosenSteps = chosen == highTarget ? highSteps : lowSteps;
                return clampSnapAdjustmentToMaxFlingItems(
                        snapInterface,
                        size,
                        fittedSize,
                        displacement,
                        (long) (cells.size() - 1) + chosenSteps);
            }
            return LayoutManager.drawingCoordinate(chosen - (long) displacement);
        }

        int nearestDistance = firstDistance;
        int nearestIndex = 0;
        for (int index = 0; index < cells.size(); index++) {
            final int distance =
                    snapInterface.getSnapToPixelDistance(
                            mLayout, cells, size, cells.get(index), fittedSize);
            final int preferred =
                    MagneticSnapPolicy.preferCandidate(
                            displacement, nearestDistance, distance, velocityPxPerSec);
            if (preferred != nearestDistance) {
                nearestDistance = preferred;
                nearestIndex = index;
            }
        }
        if (mMaxFlingItems > 0) {
            return clampSnapAdjustmentToMaxFlingItems(
                    snapInterface, size, fittedSize, displacement, nearestIndex);
        }
        return LayoutManager.drawingCoordinate((long) nearestDistance - (long) displacement);
    }

    private int clampSnapAdjustmentToMaxFlingItems(
            final SnapStrategyPort<Cell> snapInterface,
            final int size,
            final int fittedSize,
            final int displacement,
            final long rawCellIndex) {
        final int anchorIndex = findNearestCellIndex(snapInterface, size, fittedSize);
        final long minCell =
                Math.max(-((long) getCellsBeforeFirst()), (long) anchorIndex - mMaxFlingItems);
        final long maxCell =
                Math.min(
                        (long) (mLayout.mCells.size() - 1) + (long) getCellsAfterLast(),
                        (long) anchorIndex + mMaxFlingItems);
        final long clampedCell = Math.max(minCell, Math.min(maxCell, rawCellIndex));
        return LayoutManager.drawingCoordinate(
                targetDistanceForCellIndex(snapInterface, size, fittedSize, clampedCell)
                        - (long) displacement);
    }

    private int findNearestCellIndex(
            final SnapStrategyPort<Cell> snapInterface, final int size, final int fittedSize) {
        if (snapInterface == mSnapPositionInterface) {
            return getNearestCellIndexToSnapPosition(size, fittedSize);
        }
        final List<Cell> cells = mLayout.mCells;
        int nearestIndex = 0;
        int nearestDistance =
                snapInterface.getCellSettleDistance(mLayout, cells, size, cells.get(0), fittedSize);
        for (int index = 1; index < cells.size(); index++) {
            final int candidateDistance =
                    snapInterface.getCellSettleDistance(
                            mLayout, cells, size, cells.get(index), fittedSize);
            if (candidateDistance < nearestDistance) {
                nearestDistance = candidateDistance;
                nearestIndex = index;
            }
        }
        return nearestIndex;
    }

    private long targetDistanceForCellIndex(
            final SnapStrategyPort<Cell> snapInterface,
            final int size,
            final int fittedSize,
            final long cellIndex) {
        final List<Cell> cells = mLayout.mCells;
        final int drawnCount = cells.size();
        if (cellIndex >= 0L && cellIndex < drawnCount) {
            return snapInterface.getSnapToPixelDistance(
                    mLayout, cells, size, cells.get((int) cellIndex), fittedSize);
        }
        final int cellSpacing = mLayout.getCellSpacing();
        if (cellIndex < 0L) {
            final Cell firstCell = cells.get(0);
            final int firstDistance =
                    snapInterface.getSnapToPixelDistance(
                            mLayout, cells, size, firstCell, fittedSize);
            final long step =
                    Math.max(0L, (long) mLayout.getCellSize(firstCell) + (long) cellSpacing);
            return (long) firstDistance + (-cellIndex) * step;
        }
        final Cell lastCell = cells.get(drawnCount - 1);
        final int lastDistance =
                snapInterface.getSnapToPixelDistance(mLayout, cells, size, lastCell, fittedSize);
        final long step = Math.max(0L, (long) mLayout.getCellSize(lastCell) + (long) cellSpacing);
        return (long) lastDistance - (cellIndex - (drawnCount - 1L)) * step;
    }

    private static long preferSnapCandidate(
            final long projectedOffset,
            final long firstCandidate,
            final long secondCandidate,
            final float velocityPxPerSec) {
        if (firstCandidate >= Integer.MIN_VALUE
                && firstCandidate <= Integer.MAX_VALUE
                && secondCandidate >= Integer.MIN_VALUE
                && secondCandidate <= Integer.MAX_VALUE
                && projectedOffset >= Integer.MIN_VALUE
                && projectedOffset <= Integer.MAX_VALUE) {
            return MagneticSnapPolicy.preferCandidate(
                    (int) projectedOffset,
                    (int) firstCandidate,
                    (int) secondCandidate,
                    velocityPxPerSec);
        }
        if (Float.isFinite(velocityPxPerSec) && velocityPxPerSec != 0f) {
            final boolean firstCompatible =
                    firstCandidate == 0L
                            || (double) firstCandidate * (double) velocityPxPerSec >= 0.0;
            final boolean secondCompatible =
                    secondCandidate == 0L
                            || (double) secondCandidate * (double) velocityPxPerSec >= 0.0;
            if (firstCompatible && !secondCompatible) return firstCandidate;
            if (secondCompatible && !firstCompatible) return secondCandidate;
        }
        final long firstDistance = Math.abs(firstCandidate - projectedOffset);
        final long secondDistance = Math.abs(secondCandidate - projectedOffset);
        if (firstDistance < secondDistance) return firstCandidate;
        if (secondDistance < firstDistance) return secondCandidate;
        if (Float.isFinite(velocityPxPerSec) && velocityPxPerSec != 0f) {
            return velocityPxPerSec > 0f
                    ? Math.max(firstCandidate, secondCandidate)
                    : Math.min(firstCandidate, secondCandidate);
        }
        final long firstFromOrigin = Math.abs(firstCandidate);
        final long secondFromOrigin = Math.abs(secondCandidate);
        if (firstFromOrigin < secondFromOrigin) return firstCandidate;
        if (secondFromOrigin < firstFromOrigin) return secondCandidate;
        return Math.min(firstCandidate, secondCandidate);
    }

    int projectedScrollItem(final ViewGroup host, final int displacement) {
        if (mLayout.mCells.isEmpty()) return LayoutManager.INVALID_POSITION;
        if (displacement == 0) return mLayout.mMetrics.currentScrollItem();
        return projectedSnap(host, displacement, true);
    }

    private int projectedSnap(
            final ViewGroup viewGroup, final int displacement, final boolean item) {
        final List<Cell> cells = mLayout.mCells;
        final int size = mLayout.getSizeInsidePadding(viewGroup);
        final int cellSpacing = mLayout.getCellSpacing();
        final int fittedSize = mSnapPositionInterface.getFittedContentSize(mLayout, cells, size);
        final Cell firstCell = cells.get(0);
        final Cell lastCell = cells.get(cells.size() - 1);
        final int firstDistance = getSnapToPixelDistance(size, firstCell, fittedSize);
        final int lastDistance = getSnapToPixelDistance(size, lastCell, fittedSize);
        final int startCellPosition = mLayout.mWindow.startCellPosition();

        if (mMaxFlingItems > 0) {
            final long rawCellIndex;
            if (displacement > firstDistance) {
                final long step = (long) mLayout.getCellSize(firstCell) + (long) cellSpacing;
                rawCellIndex =
                        -(step <= 0L
                                ? 0L
                                : getExtrapolationSteps(
                                        (long) displacement - (long) firstDistance,
                                        step,
                                        getCellsBeforeFirst()));
            } else if (displacement < lastDistance) {
                final long step = (long) mLayout.getCellSize(lastCell) + (long) cellSpacing;
                final long steps =
                        step <= 0L
                                ? 0L
                                : getExtrapolationSteps(
                                        (long) lastDistance - (long) displacement,
                                        step,
                                        getCellsAfterLast());
                rawCellIndex = (long) (cells.size() - 1) + steps;
            } else {
                int nearestDistance = firstDistance;
                int nearestIndex = 0;
                for (int index = 0; index < cells.size(); index++) {
                    final int distance = getSnapToPixelDistance(size, cells.get(index), fittedSize);
                    if (Math.abs((long) distance - (long) displacement)
                            < Math.abs((long) nearestDistance - (long) displacement)) {
                        nearestIndex = index;
                        nearestDistance = distance;
                    }
                }
                rawCellIndex = nearestIndex;
            }
            final int anchorIndex = getNearestCellIndexToSnapPosition(size, fittedSize);
            final long minCell =
                    Math.max(-((long) getCellsBeforeFirst()), (long) anchorIndex - mMaxFlingItems);
            final long maxCell =
                    Math.min(
                            (long) (cells.size() - 1) + (long) getCellsAfterLast(),
                            (long) anchorIndex + mMaxFlingItems);
            final long clampedCell = Math.max(minCell, Math.min(maxCell, rawCellIndex));
            if (item) {
                if (clampedCell >= 0L && clampedCell < cells.size()) {
                    return mLayout.getRepresentativePosition(cells.get((int) clampedCell));
                }
                return projectedPosition((long) startCellPosition + clampedCell);
            }
            return LayoutManager.drawingCoordinate(
                    targetDistanceForCellIndex(
                                    mSnapPositionInterface, size, fittedSize, clampedCell)
                            - (long) displacement);
        }

        if (displacement > firstDistance) {
            final long step = (long) mLayout.getCellSize(firstCell) + (long) cellSpacing;
            if (step <= 0L) {
                return item
                        ? projectedPosition(startCellPosition)
                        : LayoutManager.drawingCoordinate(
                                (long) firstDistance - (long) displacement);
            }
            final long steps =
                    getExtrapolationSteps(
                            (long) displacement - (long) firstDistance,
                            step,
                            getCellsBeforeFirst());
            if (item) return projectedPosition((long) startCellPosition - steps);
            return LayoutManager.drawingCoordinate(
                    (long) firstDistance + steps * step - (long) displacement);
        }

        if (displacement < lastDistance) {
            final long step = (long) mLayout.getCellSize(lastCell) + (long) cellSpacing;
            if (step <= 0L) {
                return item
                        ? projectedPosition((long) startCellPosition + cells.size() - 1L)
                        : LayoutManager.drawingCoordinate(
                                (long) lastDistance - (long) displacement);
            }
            final long steps =
                    getExtrapolationSteps(
                            (long) lastDistance - (long) displacement, step, getCellsAfterLast());
            if (item)
                return projectedPosition((long) startCellPosition + cells.size() - 1L + steps);
            return LayoutManager.drawingCoordinate(
                    (long) lastDistance - steps * step - (long) displacement);
        }

        int nearestDistance = firstDistance;
        Cell nearest = firstCell;
        for (int i = 0; i < cells.size(); i++) {
            final Cell cell = cells.get(i);
            final int distance = getSnapToPixelDistance(size, cell, fittedSize);
            if (Math.abs((long) distance - (long) displacement)
                    < Math.abs((long) nearestDistance - (long) displacement)) {
                nearest = cell;
                nearestDistance = distance;
            }
        }
        return item
                ? mLayout.getRepresentativePosition(nearest)
                : LayoutManager.drawingCoordinate((long) nearestDistance - (long) displacement);
    }

    private int projectedPosition(final long cell) {
        final int count = mLayout.getCellCount();
        if (count == 0) return LayoutManager.INVALID_POSITION;
        final int ordinal =
                mLayout.isCircular()
                        ? (int) Math.floorMod(cell, (long) count)
                        : (int) Math.max(0L, Math.min(count - 1L, cell));
        return mLayout.getFirstAdapterPositionInCell(ordinal);
    }

    private static long getExtrapolationSteps(
            final long distance, final long step, final int cellLimit) {
        if (step <= 0L || distance <= 0L || cellLimit <= 0) return 0L;
        final long quotient = distance / step;
        final long remainder = distance % step;
        final long rounded = remainder >= (step - remainder) ? quotient + 1L : quotient;
        return Math.min(rounded, (long) cellLimit);
    }

    private int getCellsBeforeFirst() {
        return mAttributes.isCircularScroll()
                ? Integer.MAX_VALUE
                : mLayout.mWindow.startCellPosition();
    }

    private int getCellsAfterLast() {
        if (mAttributes.isCircularScroll()) return Integer.MAX_VALUE;
        return mLayout.getCellCount()
                - 1
                - (mLayout.mWindow.startCellPosition() + mLayout.mCells.size() - 1);
    }

    boolean isPositionDrawn(final int position) {
        if (mLayout.mCells.isEmpty()) return false;
        return isDrawn(getCellIndexOf(mLayout.getCellPosition(position)));
    }

    boolean isDrawn(final long cellIndex) {
        return cellIndex >= 0 && cellIndex < mLayout.mCells.size();
    }

    int getScrollToPositionDistance(final ViewGroup viewGroup, final int position) {
        final int size = mLayout.getSizeInsidePadding(viewGroup);
        final long cellIndex = getCellIndexOf(mLayout.getCellPosition(position));
        if (isDrawn(cellIndex)) return getScrollDistanceToADrawnCell(size, cellIndex);
        return getScrollDistanceToAnUndrawnCell(size, getWayToAnUndrawnCell(size, cellIndex));
    }

    int getSeekStepLimit(final ViewGroup viewGroup, final int position) {
        final int size = mLayout.getSizeInsidePadding(viewGroup);
        final long cellIndex = getCellIndexOf(mLayout.getCellPosition(position));
        if (isDrawn(cellIndex)) return getScrollDistanceToADrawnCell(size, cellIndex);
        final long way = getWayToAnUndrawnCell(size, cellIndex);
        final int distance = getScrollDistanceToAnUndrawnCell(size, way);
        final int keepsEdge =
                way < 0
                        ? mLayout.getViewGroupSize(viewGroup)
                                - mLayout.getCellStart(mLayout.mCells.get(0))
                        : -mLayout.getCellEnd(mLayout.mCells.get(mLayout.mCells.size() - 1));
        return Math.abs(keepsEdge) < Math.abs(distance) ? keepsEdge : distance;
    }

    int getSeekDistance(final ViewGroup viewGroup, final int position) {
        final int distance = getScrollToPositionDistance(viewGroup, position);
        return distance + Integer.signum(distance) * mLayout.getSeekRunway(viewGroup);
    }

    void setSeekLine(final SnapAlignment alignment) {
        final boolean bounded = !mLayout.isCircular() && mAttributes.scrollWithinContent();
        mSeekLine =
                alignment == null
                        ? null
                        : SnapStrategyFactory.resolveAlignmentStrategy(alignment, bounded);
    }

    int getScrollDistanceToADrawnCell(final int size, final long cellIndex) {
        return seekDistanceToCell(size, mLayout.mCells.get((int) cellIndex));
    }

    private int seekDistanceToCell(final int size, final Cell cell) {
        return mSeekLine == null
                ? getSnapToPixelDistance(size, cell)
                : mSeekLine.getSnapToPixelDistance(mLayout, mLayout.mCells, size, cell);
    }

    private long getWayToAnUndrawnCell(final int size, final long cellIndex) {
        if (!mAttributes.isCircularScroll()) return cellIndex;
        final long cellsBack = cellIndex - mLayout.getCellCount();
        final int forward = getScrollDistanceExtrapolatedAfterLast(size, cellIndex);
        final int back = getScrollDistanceExtrapolatedBeforeFirst(size, cellsBack);
        return Math.abs(back) < Math.abs(forward) ? cellsBack : cellIndex;
    }

    private int getScrollDistanceToAnUndrawnCell(final int size, final long way) {
        return way < 0
                ? getScrollDistanceExtrapolatedBeforeFirst(size, way)
                : getScrollDistanceExtrapolatedAfterLast(size, way);
    }

    private int getScrollDistanceExtrapolatedBeforeFirst(final int size, final long cellIndex) {
        final Cell firstCell = mLayout.mCells.get(0);
        return seekDistanceToCell(size, firstCell)
                + mLayout.getCellStart(firstCell)
                - mLayout.getCellStartAtIndex(cellIndex);
    }

    private int getScrollDistanceExtrapolatedAfterLast(final int size, final long cellIndex) {
        final Cell lastCell = mLayout.mCells.get(mLayout.mCells.size() - 1);
        return seekDistanceToCell(size, lastCell)
                + mLayout.getCellStart(lastCell)
                - mLayout.getCellStartAtIndex(cellIndex);
    }

    long getCellIndexOf(final int cellPosition) {
        final long start = mLayout.mWindow.startCellPosition();
        if (mAttributes.isCircularScroll()) {
            return Math.floorMod((long) cellPosition - start, (long) mLayout.getCellCount());
        }
        return (long) cellPosition - start;
    }

    int snapTo(final ViewGroup viewGroup) {
        if (mLayout.mRequests.hasPendingReveal()
                || mLayout.mRequests.isHoldingReveal()
                || mLayout.mRequests.hasPendingJump()) {
            return 0;
        }
        if (!mLayout.isSnapToPosition()) return 0;
        final int size = mLayout.getSizeInsidePadding(viewGroup);
        if (hasExplicitReadingLine()) {
            final int breadth =
                    mLayout.isVerticalScroll() ? viewGroup.getWidth() : viewGroup.getHeight();
            final int paddedBreadth =
                    breadth - mLayout.getStartBreadthPadding() - mLayout.getEndBreadthPadding();
            if (alignmentViewportChanged(size, paddedBreadth))
                rememberAlignmentTarget(mAlignmentSize);
        }
        if (mAlignmentTarget != LayoutManager.INVALID_POSITION) return 0;
        if (mLayout.mCells.isEmpty() || !hasConfiguredReadingLine()) return 0;
        final int fittedSize =
                mSnapPositionInterface.getFittedContentSize(mLayout, mLayout.mCells, size);
        final Cell nearestCell =
                mLayout.mCells.get(getNearestCellIndexToSnapPosition(size, fittedSize));
        selectTheCellTheSnapLandsOn(size, nearestCell, fittedSize);
        return getSnapToPixelDistance(size, nearestCell, fittedSize);
    }

    private void selectTheCellTheSnapLandsOn(
            final int size, final Cell nearestCell, final int fittedSize) {
        if (!mAttributes.selectOnSnap() || isTheSnapPositionShared(size, fittedSize)) return;
        selectFromCell(nearestCell);
    }

    void selectFromCell(final Cell cell) {
        final int selectedPosition = mLayout.getSelectedPosition();
        final int firstPosition = mLayout.getFirstPositionInDrawnCell(cell);
        final int lastPosition = mLayout.getLastPositionInDrawnCell(cell);
        if (firstPosition <= selectedPosition && selectedPosition <= lastPosition) return;
        if (mLayout.usesViewportTiles()) {
            mLayout.mRequests.selectPosition(mLayout.getRepresentativePosition(cell));
        } else {
            mLayout.setSelected(mLayout.getView(cell));
        }
    }

    private boolean isTheSnapPositionShared(final int size, final int fittedSize) {
        int count = 0;
        for (int index = 0; index < mLayout.mCells.size(); index++) {
            if (getCellSettleDistance(size, index, fittedSize) == 0
                    && (mAlignment != null || getCellDistanceFromSnapPosition(size, index) == 0)) {
                count++;
            }
        }
        return count > 1;
    }
}
