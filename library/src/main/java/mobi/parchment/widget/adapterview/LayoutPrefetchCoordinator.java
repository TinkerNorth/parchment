// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.ViewGroup;
import android.widget.Adapter;

/**
 * Coordinates adjacent, trajectory-planned, and passive-scene prefetching, media forecasting, and
 * viewport/pixel-range projection on behalf of {@link LayoutManager}.
 */
final class LayoutPrefetchCoordinator<Cell> {
    private static final int MAX_PASSIVE_PREFETCH_SCENES = 8;

    private final LayoutManager<Cell> mLayout;
    private final ViewGroup mViewGroup;
    private boolean mAllowDisplayListWarmup;
    private ScrollTrajectoryPredictor mPlannedPredictor;
    private int mSettlingLandingFirst = LayoutManager.INVALID_POSITION;
    private int mSettlingLandingLast = LayoutManager.INVALID_POSITION;
    private int[] mPassivePrefetchScenes;
    private int mPassivePrefetchCount;
    private int mPassiveImminentCount;

    LayoutPrefetchCoordinator(final LayoutManager<Cell> layout, final ViewGroup viewGroup) {
        mLayout = layout;
        mViewGroup = viewGroup;
    }

    int settlingLandingFirst() {
        return mSettlingLandingFirst;
    }

    int settlingLandingLast() {
        return mSettlingLandingLast;
    }

    ScrollTrajectoryPredictor plannedPredictorForTest() {
        return mPlannedPredictor;
    }

    boolean hasPassivePrefetchScenes() {
        return mPassivePrefetchCount > 0 && mPassivePrefetchScenes != null;
    }

    void resetPassiveAndPlannedState() {
        mPlannedPredictor = null;
        mPassivePrefetchCount = 0;
        mPassiveImminentCount = 0;
        mSettlingLandingFirst = LayoutManager.INVALID_POSITION;
        mSettlingLandingLast = LayoutManager.INVALID_POSITION;
    }

    void setDisplayListWarmupEnabled(final boolean enabled) {
        mAllowDisplayListWarmup = enabled;
        if (!enabled) mLayout.mAdapterViewManager.clearDisplayListWarmupJobs();
    }

    void setSettlingLandingZone(final int first, final int last) {
        if (first >= 0 && last >= first) {
            mSettlingLandingFirst = first;
            mSettlingLandingLast = last;
        } else {
            mSettlingLandingFirst = LayoutManager.INVALID_POSITION;
            mSettlingLandingLast = LayoutManager.INVALID_POSITION;
        }
        mLayout.mRequests.syncPendingLandingZone();
    }

    void clearSettlingLandingZone() {
        if (mSettlingLandingFirst == LayoutManager.INVALID_POSITION
                && mSettlingLandingLast == LayoutManager.INVALID_POSITION) {
            return;
        }
        mSettlingLandingFirst = LayoutManager.INVALID_POSITION;
        mSettlingLandingLast = LayoutManager.INVALID_POSITION;
        mLayout.mRequests.syncPendingLandingZone();
    }

    void setPlannedCandidates(final ScrollTrajectoryPredictor predictor) {
        mPlannedPredictor = predictor;
    }

    void clearPlannedCandidates() {
        mPlannedPredictor = null;
    }

    void setPassivePrefetchScenes(final int[] scenes, final int count, final int imminentCount) {
        if (scenes == null || count <= 0) {
            mPassivePrefetchCount = 0;
            mPassiveImminentCount = 0;
            return;
        }
        final int limit = Math.min(count, MAX_PASSIVE_PREFETCH_SCENES);
        if (mPassivePrefetchScenes == null) {
            mPassivePrefetchScenes = new int[MAX_PASSIVE_PREFETCH_SCENES];
        }
        System.arraycopy(scenes, 0, mPassivePrefetchScenes, 0, limit);
        mPassivePrefetchCount = limit;
        mPassiveImminentCount = Math.max(0, Math.min(imminentCount, limit));
    }

    void clearPassivePrefetchScenes() {
        mPassivePrefetchCount = 0;
        mPassiveImminentCount = 0;
    }

    boolean collectUpcomingMedia(
            final int direction, final Adapter adapter, final MediaForecastSubscription sink) {
        final int generation = mLayout.bindingGeneration();
        final long command = mLayout.mRequests.viewportRequest();
        if (mLayout.mCells.isEmpty()
                || !adapter.hasStableIds()
                || generation != mLayout.bindingGeneration()) {
            return false;
        }
        final int count = adapter.getCount();
        final int extent = mLayout.getSizeInsidePadding(mViewGroup);
        if (extent <= 0 || generation != mLayout.bindingGeneration()) return false;
        final int physical = direction == 0 ? mLayout.initialMediaDirection() : direction;
        final int displacement = mLayout.axisDelta(physical) > 0 ? -extent : extent;
        final int end = mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        int previous = LayoutManager.INVALID_POSITION;
        for (int i = 0; i < 2; i++) {
            final int position = mLayout.upcomingPosition(displacement, end, previous);
            if (generation != mLayout.bindingGeneration()
                    || command != mLayout.mRequests.viewportRequest()) {
                return false;
            }
            if (position < 0
                    || position >= count
                    || position == previous
                    || mLayout.getViewForPosition(position) != null) {
                break;
            }
            final long id = adapter.getItemId(position);
            if (generation != mLayout.bindingGeneration()
                    || command != mLayout.mRequests.viewportRequest()) {
                return false;
            }
            final int width = mLayout.mediaDimension(position, true);
            if (generation != mLayout.bindingGeneration()
                    || command != mLayout.mRequests.viewportRequest()) {
                return false;
            }
            final int height = mLayout.mediaDimension(position, false);
            if (generation != mLayout.bindingGeneration()
                    || command != mLayout.mRequests.viewportRequest()) {
                return false;
            }
            sink.offer(position, id, width, height);
            previous = position;
        }
        return !mViewGroup.isLayoutRequested();
    }

    void syncBoundCacheViewportRange(
            final int firstPosition,
            final int lastPosition,
            final int displacement,
            final int viewportEnd) {
        if (mLayout.isPassive()) {
            mLayout.mAdapterViewManager.clearBoundCacheKinematics();
            return;
        }
        final int direction = mLayout.boundCacheScrollDirection(displacement);
        final boolean fastScroll =
                displacement != 0
                        && Math.abs((long) displacement) * 3L >= Math.max(1L, viewportEnd);
        final int circularCount = mLayout.isCircular() ? mLayout.getAdapterCount() : 0;
        mLayout.mAdapterViewManager.updateBoundCacheViewport(
                firstPosition, lastPosition, direction, fastScroll, circularCount);
    }

    void syncBoundCacheViewport(final int displacement, final int viewportEnd) {
        if (mLayout.isPassive()) {
            mLayout.mAdapterViewManager.clearBoundCacheKinematics();
            return;
        }
        if (mLayout.mCells.isEmpty()) {
            syncBoundCacheViewportRange(
                    LayoutManager.INVALID_POSITION, LayoutManager.INVALID_POSITION, 0, viewportEnd);
            return;
        }
        int firstPosition = LayoutManager.INVALID_POSITION;
        for (int index = 0; index < mLayout.mCells.size(); index++) {
            final Cell cell = mLayout.mCells.get(index);
            if (mLayout.getCellViewCount(cell) > 0) {
                firstPosition = mLayout.getPosition(mLayout.getCellView(cell, 0));
                break;
            }
        }
        int lastPosition = LayoutManager.INVALID_POSITION;
        for (int index = mLayout.mCells.size() - 1; index >= 0; index--) {
            final Cell cell = mLayout.mCells.get(index);
            final int count = mLayout.getCellViewCount(cell);
            if (count > 0) {
                lastPosition = mLayout.getPosition(mLayout.getCellView(cell, count - 1));
                break;
            }
        }
        if (firstPosition < 0 || lastPosition < 0) {
            firstPosition = mLayout.getFirstPositionInDrawnCell(mLayout.mCells.get(0));
            lastPosition =
                    mLayout.getLastPositionInDrawnCell(
                            mLayout.mCells.get(mLayout.mCells.size() - 1));
        }
        if (firstPosition < 0 || lastPosition < 0) {
            syncBoundCacheViewportRange(
                    LayoutManager.INVALID_POSITION, LayoutManager.INVALID_POSITION, 0, viewportEnd);
            return;
        }
        syncBoundCacheViewportRange(firstPosition, lastPosition, displacement, viewportEnd);
    }

    int adjacentPosition(final int displacement) {
        if (displacement == 0 || mLayout.mCells.isEmpty()) return LayoutManager.INVALID_POSITION;
        final int viewportEnd =
                mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        syncBoundCacheViewport(displacement, viewportEnd);
        if (!mLayout.usesViewportTiles()) return adjacentCellPosition(displacement);
        final int eviction = mLayout.mAdapterViewManager.getPrefetchEvictionPosition();
        return mLayout.findAdjacentPosition(displacement, viewportEnd, eviction);
    }

    int adjacentCellPosition(final int displacement) {
        final int count = mLayout.windowCellLimit();
        if (mLayout.mCells.size() >= count) return LayoutManager.INVALID_POSITION;
        final int cell =
                mLayout.boundCacheScrollDirection(displacement) > 0
                        ? mLayout.mWindow.getNextCellPosition()
                        : mLayout.mWindow.decrementCellPosition(
                                mLayout.mWindow.startCellPosition());
        if (cell < 0 || cell >= count) return LayoutManager.INVALID_POSITION;
        final int position = mLayout.getFirstAdapterPositionInCell(cell);
        return position < mLayout.getAdapterCount() ? position : LayoutManager.INVALID_POSITION;
    }

    boolean resolveVisibleRange(final int[] outFirstLast) {
        final int count = mLayout.getAdapterCount();
        if (count <= 0 || mLayout.mCells.isEmpty()) {
            outFirstLast[0] = LayoutManager.INVALID_POSITION;
            outFirstLast[1] = LayoutManager.INVALID_POSITION;
            return false;
        }
        int first = mLayout.getFirstVisibleAdapterPosition();
        int last = mLayout.getLastVisibleAdapterPosition();
        if (first < 0 || last < 0) {
            first = mLayout.getFirstPositionInDrawnCell(mLayout.mCells.get(0));
            last =
                    mLayout.getLastPositionInDrawnCell(
                            mLayout.mCells.get(mLayout.mCells.size() - 1));
        }
        if (first < 0 || last < 0) {
            outFirstLast[0] = LayoutManager.INVALID_POSITION;
            outFirstLast[1] = LayoutManager.INVALID_POSITION;
            return false;
        }
        first = Math.max(0, Math.min(count - 1, first));
        last = Math.max(0, Math.min(count - 1, last));
        if (!mLayout.isCircular() && first > last) last = count - 1;
        outFirstLast[0] = first;
        outFirstLast[1] = last;
        return true;
    }

    int estimateAverageItemExtent() {
        final int drawnCells = mLayout.mCells.size();
        if (drawnCells == 0) return 0;
        final int spacing = Math.max(0, mLayout.getCellSpacing());
        long totalExtent = 0L;
        long totalItems = 0L;
        for (int index = 0; index < drawnCells; index++) {
            final Cell cell = mLayout.mCells.get(index);
            totalExtent += Math.max(0, mLayout.getCellSize(cell)) + (long) spacing;
            final int first = mLayout.getFirstPositionInDrawnCell(cell);
            final int last = mLayout.getLastPositionInDrawnCell(cell);
            final int logicalCount =
                    first >= 0 && last >= first
                            ? (last - first + 1)
                            : Math.max(1, mLayout.getCellViewCount(cell));
            totalItems += logicalCount;
        }
        if (totalExtent <= 0L || totalItems <= 0L) return 0;
        final long perItem = Math.round((double) totalExtent / (double) totalItems);
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, perItem));
    }

    boolean resolvePixelRange(
            final long startDeltaPx, final long endDeltaPx, final int[] outFirstLast) {
        final int count = mLayout.getAdapterCount();
        final int cellCount = mLayout.getCellCount();
        if (count <= 0 || cellCount <= 0 || mLayout.mCells.isEmpty() || endDeltaPx < startDeltaPx) {
            outFirstLast[0] = LayoutManager.INVALID_POSITION;
            outFirstLast[1] = LayoutManager.INVALID_POSITION;
            return false;
        }
        final int drawnCells = mLayout.mCells.size();
        final int spacing = Math.max(0, mLayout.getCellSpacing());
        long totalStep = 0L;
        for (int index = 0; index < drawnCells; index++) {
            totalStep +=
                    Math.max(0, mLayout.getCellSize(mLayout.mCells.get(index))) + (long) spacing;
        }
        final long avgCellStep = Math.max(1L, totalStep / drawnCells);
        final long firstCellStartRel =
                (long) mLayout.getCellStart(mLayout.mCells.get(0)) - mLayout.getStartSizePadding();
        final long effectiveEnd = Math.max(startDeltaPx, endDeltaPx - 1L);
        final long firstCellDelta =
                LayoutManager.floorDiv(startDeltaPx - firstCellStartRel, avgCellStep);
        final long lastCellDelta =
                LayoutManager.floorDiv(effectiveEnd - firstCellStartRel, avgCellStep);
        final long rawFirstCell = (long) mLayout.mWindow.startCellPosition() + firstCellDelta;
        final long rawLastCell = (long) mLayout.mWindow.startCellPosition() + lastCellDelta;
        return resolveCellIntervalToPositions(
                rawFirstCell, rawLastCell, cellCount, count, outFirstLast);
    }

    boolean resolveCellIntervalToPositions(
            final long rawFirstCell,
            final long rawLastCell,
            final int cellCount,
            final int adapterCount,
            final int[] outFirstLast) {
        if (cellCount <= 0 || adapterCount <= 0) {
            outFirstLast[0] = LayoutManager.INVALID_POSITION;
            outFirstLast[1] = LayoutManager.INVALID_POSITION;
            return false;
        }
        final long span = Math.max(0L, rawLastCell - rawFirstCell);
        final int firstCell;
        final int lastCell;
        if (mLayout.isCircular()) {
            firstCell = (int) LayoutManager.floorMod(rawFirstCell, cellCount);
            final long wrappedLast = firstCell + Math.min((long) cellCount - 1L, span);
            lastCell = (int) Math.min((long) cellCount - 1L, wrappedLast);
        } else if (rawLastCell < 0L) {
            firstCell = 0;
            lastCell = (int) Math.min((long) cellCount - 1L, span);
        } else if (rawFirstCell >= cellCount) {
            lastCell = cellCount - 1;
            firstCell = (int) Math.max(0L, lastCell - Math.min((long) lastCell, span));
        } else {
            firstCell = (int) Math.max(0L, Math.min((long) cellCount - 1L, rawFirstCell));
            lastCell = (int) Math.max(firstCell, Math.min((long) cellCount - 1L, rawLastCell));
        }
        final int firstPos =
                Math.max(
                        0,
                        Math.min(
                                adapterCount - 1,
                                mLayout.getFirstAdapterPositionInCell(firstCell)));
        final int lastPos =
                Math.max(
                        firstPos,
                        Math.min(adapterCount - 1, mLayout.getLastAdapterPositionInCell(lastCell)));
        outFirstLast[0] = firstPos;
        outFirstLast[1] = lastPos;
        return true;
    }

    int leadingEdgeRemainingPx(final int adapterScrollDirection) {
        if (mLayout.mCells.isEmpty()) return 0;
        if (adapterScrollDirection >= 0) {
            final int viewportEnd =
                    mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
            return Math.max(0, mLayout.mWindow.nextCellOffset() - viewportEnd);
        }
        return Math.max(0, mLayout.getCellSpacing() - mLayout.mWindow.offset());
    }

    boolean shouldSchedulePrefetch(final int displacement) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        if (mLayout.isPassive()) {
            if (views.getPrefetchCount() <= 0 || mLayout.getAdapterCount() <= 0) return false;
            if (views.hasPendingPreparedJob(mAllowDisplayListWarmup)) return true;
            if (mPassivePrefetchCount <= 0) return false;
            if (mPassiveImminentCount > 0) return true;
            return views.boundCapacity() > 2 && !views.wouldEvictNonPrefetchedOnPrefetch();
        }
        if (displacement == 0) return false;
        if (mPlannedPredictor != null && mPlannedPredictor.candidateCount() > 0) return true;
        if (views.hasPendingPreparedJob(mAllowDisplayListWarmup)) return true;
        if (mLayout.mCells.isEmpty()) {
            return mViewGroup.isAttachedToWindow()
                    && mViewGroup.isLayoutRequested()
                    && mLayout.getAdapterCount() > 0;
        }
        if (mLayout.hasContiguousWindow()) {
            return approachingAdjacentCell(displacement)
                    && adjacentCellPosition(displacement) != LayoutManager.INVALID_POSITION;
        }
        return mLayout.approachingViewportTile(displacement);
    }

    void prefetchAdjacent(final int displacement, final long deadline) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        if (views.nanoTime() >= deadline) return;
        if (mLayout.isPassive()) {
            prefetchPassiveScenes(deadline);
            return;
        }
        final ScrollTrajectoryPredictor planned = mPlannedPredictor;
        if (planned != null && planned.candidateCount() > 0) {
            prefetchPlanned(planned, deadline);
            return;
        }
        try {
            final boolean hasPendingJob = views.hasPendingPreparedJob(mAllowDisplayListWarmup);
            if (mLayout.hasContiguousWindow()
                    && !approachingAdjacentCell(displacement)
                    && !hasPendingJob) {
                return;
            }
            final int position = adjacentPosition(displacement);
            if (position == LayoutManager.INVALID_POSITION) {
                if (hasPendingJob) {
                    views.prefetchStep(
                            mViewGroup,
                            LayoutManager.INVALID_POSITION,
                            0,
                            0,
                            deadline,
                            mAllowDisplayListWarmup);
                }
                return;
            }
            if (!prefetchPosition(position, deadline)) return;
            if (views.getPrefetchCount() < 2 || !mLayout.usesViewportTiles()) return;
            if (views.nanoTime() >= deadline || mLayout.mCells.isEmpty()) return;
            final int eviction = views.getPrefetchEvictionPosition();
            if (eviction == position) return;
            final int viewportEnd =
                    mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
            final int second =
                    mLayout.findSecondAdjacentPosition(
                            displacement, viewportEnd, eviction, position);
            if (second != LayoutManager.INVALID_POSITION) prefetchPosition(second, deadline);
        } catch (final AdapterViewManager.StaleSceneBinding stale) {
            // Adapter mutated mid-prefetch; abort cleanly until next layout pass.
        }
    }

    private void prefetchPlanned(final ScrollTrajectoryPredictor predictor, final long deadline) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final int candidateCount = predictor.candidateCount();
        final int adapterCount = mLayout.getAdapterCount();
        if (candidateCount <= 0 || adapterCount <= 0) return;
        final int uiCap = Math.max(1, views.getPrefetchCount());
        int uiPrepared = 0;
        boolean uiBudgetExhausted = false;
        try {
            for (int index = 0; index < candidateCount; index++) {
                if (views.nanoTime() >= deadline) return;
                final int position = predictor.candidatePosition(index);
                if (position < 0
                        || position >= adapterCount
                        || mLayout.isPositionMaterialized(position)) {
                    continue;
                }
                if (predictor.isCandidateWorkerOnly(index)) {
                    views.prepareWorkerOnly(
                            position,
                            mLayout.prefetchWidthMeasureSpec(position),
                            mLayout.prefetchHeightMeasureSpec(position));
                    continue;
                }
                if (uiBudgetExhausted) continue;
                final boolean alreadyCached = views.hasBoundCached(position);
                if (!alreadyCached
                        && uiPrepared >= uiCap
                        && views.boundCount() + 1 >= views.boundCapacity()) {
                    uiBudgetExhausted = true;
                    continue;
                }
                final int eviction = views.getPrefetchEvictionPosition();
                if (eviction != LayoutManager.INVALID_POSITION
                        && eviction != position
                        && isProtectedPlannedCandidate(
                                predictor, index, predictor.candidateTier(index), eviction)) {
                    uiBudgetExhausted = true;
                    continue;
                }
                if (!prefetchPosition(position, deadline)) {
                    uiBudgetExhausted = true;
                    continue;
                }
                if (!alreadyCached) uiPrepared++;
                if (views.hasIncompleteUiJob(position, mAllowDisplayListWarmup)) {
                    uiBudgetExhausted = true;
                }
            }
        } catch (final AdapterViewManager.StaleSceneBinding stale) {
            // Adapter mutated mid-prefetch; abort cleanly until next layout pass.
        }
    }

    private boolean isProtectedPlannedCandidate(
            final ScrollTrajectoryPredictor predictor,
            final int currentIndex,
            final int currentTier,
            final int evictionPosition) {
        for (int prior = 0; prior < currentIndex; prior++) {
            if (!predictor.isCandidateWorkerOnly(prior)
                    && predictor.candidatePosition(prior) == evictionPosition) {
                return true;
            }
        }
        return currentTier >= ScrollTrajectoryPredictor.TIER_LANDING
                && mSettlingLandingFirst >= 0
                && evictionPosition >= mSettlingLandingFirst
                && evictionPosition <= mSettlingLandingLast;
    }

    private void prefetchPassiveScenes(final long deadline) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final int sceneCount = mPassivePrefetchCount;
        final int[] scenes = mPassivePrefetchScenes;
        final int cellCount = mLayout.getCellCount();
        final int adapterCount = mLayout.getAdapterCount();
        if (cellCount <= 0 || adapterCount <= 0) return;
        final int sceneCap = Math.max(1, views.getPrefetchCount());
        int preparedScenes = 0;
        try {
            if (views.nanoTime() >= deadline) return;
            purgeDisallowedPassiveMeasureJobs();
            if (sceneCount <= 0 || scenes == null) {
                drainPendingPassivePreparedJob(deadline);
                return;
            }
            for (int sceneIndex = 0; sceneIndex < sceneCount; sceneIndex++) {
                if (views.nanoTime() >= deadline) return;
                final boolean imminent = sceneIndex < mPassiveImminentCount;
                final int boundCapacity = views.boundCapacity();
                final int freeSlots = boundCapacity - views.boundCount();
                if (!imminent) {
                    if (boundCapacity <= 2 || views.wouldEvictNonPrefetchedOnPrefetch()) {
                        drainPendingPassivePreparedJob(deadline);
                        return;
                    }
                    if (preparedScenes >= sceneCap && freeSlots <= 2) {
                        drainPendingPassivePreparedJob(deadline);
                        return;
                    }
                } else if (preparedScenes >= sceneCap && (boundCapacity <= 2 || freeSlots <= 2)) {
                    drainPendingPassivePreparedJob(deadline);
                    return;
                }
                final int scene = scenes[sceneIndex];
                if (scene < 0 || scene >= cellCount || mLayout.mPassive.drawnScene(scene) != null)
                    continue;
                final int firstPos = Math.max(0, mLayout.getFirstAdapterPositionInCell(scene));
                final int lastPos =
                        Math.min(adapterCount - 1, mLayout.getLastAdapterPositionInCell(scene));
                boolean preparedAnyInScene = false;
                for (int pos = firstPos; pos <= lastPos; pos++) {
                    if (views.nanoTime() >= deadline) return;
                    if (mLayout.getViewForPosition(pos) != null) continue;
                    final boolean alreadyCached = views.hasBoundCached(pos);
                    if (!alreadyCached
                            && !imminent
                            && (boundCapacity <= 2 || views.wouldEvictNonPrefetchedOnPrefetch())) {
                        drainPendingPassivePreparedJob(deadline);
                        return;
                    }
                    if (!alreadyCached) {
                        final int eviction = views.getPrefetchEvictionPosition();
                        if (eviction != LayoutManager.INVALID_POSITION
                                && eviction != pos
                                && isUpcomingPassivePosition(scenes, sceneIndex, pos, eviction)) {
                            drainPendingPassivePreparedJob(deadline);
                            return;
                        }
                    }
                    if (!prefetchPosition(pos, deadline)) return;
                    if (!alreadyCached) preparedAnyInScene = true;
                    if (views.hasIncompleteUiJob(pos, mAllowDisplayListWarmup)) return;
                }
                if (preparedAnyInScene) preparedScenes++;
            }
            drainPendingPassivePreparedJob(deadline);
        } catch (final AdapterViewManager.StaleSceneBinding stale) {
            // Adapter mutated mid-prefetch; abort cleanly until next layout pass.
        }
    }

    private boolean canPromotePassivePreparedPosition(
            final int pendingPos, final boolean allowEvictNonPrefetched) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        final int adapterCount = mLayout.getAdapterCount();
        if (pendingPos < 0
                || pendingPos >= adapterCount
                || views.hasBoundCached(pendingPos)
                || mLayout.isPositionMaterialized(pendingPos)) {
            return false;
        }
        if (!allowEvictNonPrefetched && views.wouldEvictNonPrefetchedOnPrefetch()) return false;
        return !wouldEvictHigherPriorityPassiveScene(
                pendingPos, views.getPrefetchEvictionPosition());
    }

    private boolean wouldEvictHigherPriorityPassiveScene(final int pendingPos, final int eviction) {
        if (eviction == LayoutManager.INVALID_POSITION || eviction == pendingPos) return false;
        final int count = mPassivePrefetchCount;
        final int[] scenes = mPassivePrefetchScenes;
        final int cellCount = mLayout.getCellCount();
        final int adapterCount = mLayout.getAdapterCount();
        if (count <= 0 || scenes == null || cellCount <= 0 || adapterCount <= 0) return false;
        for (int index = 0; index < count; index++) {
            final int scene = scenes[index];
            if (scene < 0 || scene >= cellCount) continue;
            final int first = Math.max(0, mLayout.getFirstAdapterPositionInCell(scene));
            final int last =
                    Math.min(adapterCount - 1, mLayout.getLastAdapterPositionInCell(scene));
            if (pendingPos >= first && pendingPos <= last) {
                return eviction >= first && eviction < pendingPos;
            }
            if (eviction >= first && eviction <= last) return true;
        }
        return false;
    }

    private void purgeDisallowedPassiveMeasureJobs() {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        for (int attempt = 0; attempt < 8; attempt++) {
            final int measurePos = views.nextPendingMeasurePosition();
            if (measurePos == LayoutManager.INVALID_POSITION) return;
            final boolean allowEvict = isInPassivePrefetchScenes(measurePos, mPassiveImminentCount);
            if (canPromotePassivePreparedPosition(measurePos, allowEvict)) return;
            if (!views.cancelPreparedJob(measurePos)) return;
        }
    }

    private void drainPendingPassivePreparedJob(final long deadline) {
        final AdapterViewManager views = mLayout.mAdapterViewManager;
        for (int attempt = 0; attempt < 8; attempt++) {
            if (views.nanoTime() >= deadline) return;
            final int pendingPos = views.nextPendingPreparedPosition(mAllowDisplayListWarmup);
            if (pendingPos == LayoutManager.INVALID_POSITION) return;
            if (views.hasBoundCached(pendingPos)) {
                if (views.cancelNonWarmupPreparedJob(pendingPos)) continue;
                prefetchPosition(pendingPos, deadline);
                return;
            }
            if (canPromotePassivePreparedPosition(pendingPos, false)) {
                prefetchPosition(pendingPos, deadline);
                return;
            }
            if (!views.cancelPreparedJob(pendingPos)) return;
        }
    }

    boolean isInPassivePrefetchScenes(final int position) {
        return isInPassivePrefetchScenes(position, mPassivePrefetchCount);
    }

    private boolean isInPassivePrefetchScenes(final int position, final int maxCount) {
        final int count = Math.min(mPassivePrefetchCount, maxCount);
        final int[] scenes = mPassivePrefetchScenes;
        if (position < 0 || count <= 0 || scenes == null) return false;
        final int cellCount = mLayout.getCellCount();
        final int adapterCount = mLayout.getAdapterCount();
        if (cellCount <= 0 || adapterCount <= 0) return false;
        for (int index = 0; index < count; index++) {
            final int scene = scenes[index];
            if (scene < 0 || scene >= cellCount) continue;
            final int first = Math.max(0, mLayout.getFirstAdapterPositionInCell(scene));
            final int last =
                    Math.min(adapterCount - 1, mLayout.getLastAdapterPositionInCell(scene));
            if (position >= first && position <= last) return true;
        }
        return false;
    }

    private boolean isUpcomingPassivePosition(
            final int[] scenes,
            final int currentSceneIndex,
            final int currentPosition,
            final int evictionPosition) {
        final int adapterCount = mLayout.getAdapterCount();
        for (int index = 0; index <= currentSceneIndex; index++) {
            final int scene = scenes[index];
            final int first = Math.max(0, mLayout.getFirstAdapterPositionInCell(scene));
            final int last =
                    Math.min(adapterCount - 1, mLayout.getLastAdapterPositionInCell(scene));
            final int limit = index == currentSceneIndex ? currentPosition - 1 : last;
            if (evictionPosition >= first && evictionPosition <= limit) return true;
        }
        return false;
    }

    private boolean approachingAdjacentCell(final int displacement) {
        if (displacement > 0) return (long) mLayout.mWindow.offset() + displacement > 0;
        final int viewportEnd =
                mLayout.getScrollDirectionManager().getViewGroupLaidOutSize(mViewGroup);
        return (long) mLayout.mWindow.nextCellOffset() + displacement <= viewportEnd;
    }

    private boolean prefetchPosition(final int position, final long deadline) {
        try {
            final int widthSpec = mLayout.prefetchWidthMeasureSpec(position);
            final int heightSpec = mLayout.prefetchHeightMeasureSpec(position);
            if (mAllowDisplayListWarmup) {
                return mLayout.mAdapterViewManager.prefetchStep(
                        mViewGroup, position, widthSpec, heightSpec, deadline, true);
            }
            return mLayout.mAdapterViewManager.prefetch(
                    mViewGroup, position, widthSpec, heightSpec, deadline);
        } catch (final AdapterViewManager.StaleSceneBinding stale) {
            return false;
        }
    }
}
