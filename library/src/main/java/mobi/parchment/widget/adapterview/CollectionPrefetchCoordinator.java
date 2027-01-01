// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import java.util.Objects;

/**
 * Coordinates concentric working-range observation, thermal prefetch clamping, fling landing-zone
 * planning, and passive parallax scene prefetch for {@link AbstractAdapterView}.
 */
final class CollectionPrefetchCoordinator {
    private final AbstractAdapterView<?, ?> mHost;
    private final WorkingRangeTracker mWorkingRangeTracker = new WorkingRangeTracker();
    private final int[] mVisibleRangeScratch = new int[2];
    private final int[] mLandingRangeScratch = new int[2];

    private WorkingRangeSpec mWorkingRangeSpec = WorkingRangeSpec.DEFAULT;
    private ThermalGovernor.Tier mLastAppliedThermalTier = ThermalGovernor.Tier.NOMINAL;
    private int mConfiguredPrefetchCount;
    private int mEffectivePrefetchCount;
    private AdjacentPrefetch mPrefetch;
    private boolean mWorkingRangeSpecDirtyInLayout;

    CollectionPrefetchCoordinator(final AbstractAdapterView<?, ?> host) {
        mHost = host;
    }

    void setWorkingRangeSpec(@NonNull final WorkingRangeSpec spec) {
        final WorkingRangeSpec validated = Objects.requireNonNull(spec, "spec");
        mWorkingRangeSpec = validated;
        mWorkingRangeTracker.setSpec(validated);
        mHost.mAdapterViewInitializer
                .getAdapterViewManager()
                .setPreparationCapacity(validated.getMaxConcurrentPreparations());
        final ThermalGovernor.Tier tier = mHost.mFramePipeline.mTelemetry.currentThermalTier();
        mHost.sceneLayout()
                .mPrefetch
                .setDisplayListWarmupEnabled(
                        validated.isDisplayListWarmupEnabled()
                                && tier == ThermalGovernor.Tier.NOMINAL);
        if (!mHost.mPassive && mHost.mFramePipeline.isInLayoutFrame()) {
            mWorkingRangeSpecDirtyInLayout = true;
        } else if (!mHost.mPassive
                && (mHost.isLaidOut() || !mHost.sceneLayout().mCells.isEmpty())
                && !mHost.isLayoutRequested()) {
            refreshWorkingRangeNow(tier);
        }
    }

    @NonNull
    WorkingRangeSpec getWorkingRangeSpec() {
        return mWorkingRangeSpec;
    }

    @NonNull
    WorkingRangeSubscription observeWorkingRange(@NonNull final OnWorkingRangeListener listener) {
        Objects.requireNonNull(listener, "listener");
        final boolean laidOut =
                (mHost.isLaidOut() || !mHost.sceneLayout().mCells.isEmpty())
                        && !mHost.isLayoutRequested();
        if (laidOut && !mWorkingRangeTracker.hasSubscribers()) {
            if (mHost.mPassive) {
                dispatchPassiveWorkingRange(
                        mHost.mFramePipeline.mTelemetry.currentThermalTier(),
                        0,
                        null,
                        0,
                        WorkingRangeSnapshot.EMPTY_POSITION);
            } else {
                refreshWorkingRangeNow(mHost.mFramePipeline.mTelemetry.currentThermalTier());
            }
        }
        final WorkingRangeSubscription subscription = mWorkingRangeTracker.subscribe(listener);
        if (laidOut) {
            try {
                mWorkingRangeTracker.deliverInitialSnapshot(subscription, mHost);
            } catch (final Throwable failure) {
                // The caller never received this subscription and cannot close it.
                subscription.close();
                throw failure;
            }
        }
        return subscription;
    }

    void setItemPrefetchCount(final int count) {
        if (count < 0 || count > 2) {
            throw new IllegalArgumentException("Item prefetch count must be between 0 and 2");
        }
        mConfiguredPrefetchCount = count;
        applyEffectivePrefetchCount(mHost.mFramePipeline.mTelemetry.currentThermalTier(), true);
    }

    int configuredPrefetchCount() {
        return mConfiguredPrefetchCount;
    }

    int effectivePrefetchCount() {
        return mEffectivePrefetchCount;
    }

    boolean hasSubscribers() {
        return mWorkingRangeTracker.hasSubscribers();
    }

    AdjacentPrefetch prefetchForTest() {
        return mPrefetch;
    }

    void clearTracker() {
        mWorkingRangeTracker.resetBeforeLayout(mHost);
    }

    void cancelPrefetch() {
        if (mPrefetch != null) mPrefetch.cancel();
    }

    void scheduleForRepeatingInput(final int logicalDisplacement, final ThermalGovernor.Tier tier) {
        if (mPrefetch != null && tier != ThermalGovernor.Tier.SEVERE && logicalDisplacement != 0) {
            mPrefetch.scheduleWithDeadline(logicalDisplacement, 0L, 0L, false);
        }
    }

    void applyEffectivePrefetchCount(final ThermalGovernor.Tier tier, final boolean forceReset) {
        final boolean tierChanged = tier != mLastAppliedThermalTier;
        mLastAppliedThermalTier = tier;
        final LayoutManager<?> layout = mHost.mAdapterViewInitializer.getLayoutManager();
        final AdapterViewManager recycler = mHost.mAdapterViewInitializer.getAdapterViewManager();
        layout.mPrefetch.setDisplayListWarmupEnabled(
                mWorkingRangeSpec.isDisplayListWarmupEnabled()
                        && tier == ThermalGovernor.Tier.NOMINAL);
        if (tier == ThermalGovernor.Tier.SEVERE) {
            layout.mPrefetch.clearPlannedCandidates();
            layout.mPrefetch.clearPassivePrefetchScenes();
            layout.mPrefetch.clearSettlingLandingZone();
            recycler.cancelAllPreparedJobs();
            cancelPrefetch();
            mHost.mFramePipeline.clearDragPredictionAndInvalidateIfNeeded();
            mHost.mFramePipeline.mTelemetry.discardFlingLayers(false);
        }
        final int effective = ThermalGovernor.clampPrefetchCount(tier, mConfiguredPrefetchCount);
        if (forceReset || effective != mEffectivePrefetchCount) {
            mEffectivePrefetchCount = effective;
            recycler.setPrefetchCount(effective);
            if (effective > 0) {
                recycler.setPreparationCapacity(mWorkingRangeSpec.getMaxConcurrentPreparations());
            }
            cancelPrefetch();
            mPrefetch = effective == 0 ? null : AdjacentPrefetch.create(mHost, layout);
        }
        if (tierChanged
                && !mHost.mPassive
                && !mHost.mFramePipeline.isInLayoutFrame()
                && (mHost.isLaidOut() || !mHost.sceneLayout().mCells.isEmpty())
                && !mHost.isLayoutRequested()
                && (mWorkingRangeTracker.hasSubscribers() || mEffectivePrefetchCount > 0)) {
            refreshWorkingRangeNow(tier);
        }
    }

    void drainWorkingRangeSpecUpdatesAfterLayout() {
        int remaining = 4;
        while (remaining-- > 0 && consumeWorkingRangeSpecDirtyInLayout()) {
            if (!mHost.mPassive) {
                refreshWorkingRangeNow(mHost.mFramePipeline.mTelemetry.currentThermalTier());
            }
        }
    }

    void updatePredictiveStateAndPrefetch(
            final LayoutManager<?> layoutManager,
            final ChildTouchGestureListener animator,
            final ScrollState scrollState,
            final int logicalDisplacement,
            final int physicalDisplacement,
            final long physicsTimeNanos,
            final long frameTimeNanos,
            final long deadlineNanos,
            final boolean useActiveVsync,
            final ThermalGovernor.Tier thermalTier) {
        final boolean trackRanges =
                mWorkingRangeTracker.hasSubscribers() || mEffectivePrefetchCount > 0;
        if (scrollState == ScrollState.settling) {
            final double remainingPhysicalPx = animator.predictRemainingTotalOffset();
            final long remainingDurationNanos = animator.remainingDurationNanos(physicsTimeNanos);
            final int adapterDir =
                    remainingPhysicalPx != 0.0
                            ? layoutManager.physicalToAdapterDirection(remainingPhysicalPx)
                            : (physicalDisplacement != 0
                                    ? layoutManager.physicalToAdapterDirection(physicalDisplacement)
                                    : 0);
            final int itemCount = mHost.getCount();
            final boolean hasVisible =
                    itemCount > 0 && layoutManager.resolveVisibleRange(mVisibleRangeScratch);
            final int visFirst =
                    hasVisible ? mVisibleRangeScratch[0] : WorkingRangeSnapshot.EMPTY_POSITION;
            final int visLast =
                    hasVisible ? mVisibleRangeScratch[1] : WorkingRangeSnapshot.EMPTY_POSITION;
            final int viewportPx = Math.max(0, layoutManager.getSizeInsidePadding(mHost));
            final int avgExtent = hasVisible ? layoutManager.estimateAverageItemExtent() : 0;

            final boolean hasLanding =
                    resolveSettlingRange(
                            layoutManager,
                            hasVisible,
                            remainingPhysicalPx,
                            adapterDir,
                            thermalTier,
                            viewportPx);
            final int landingFirst =
                    hasLanding ? mLandingRangeScratch[0] : WorkingRangeSnapshot.EMPTY_POSITION;
            final int landingLast =
                    hasLanding ? mLandingRangeScratch[1] : WorkingRangeSnapshot.EMPTY_POSITION;
            layoutManager.mPrefetch.setSettlingLandingZone(landingFirst, landingLast);
            if (trackRanges) {
                mWorkingRangeTracker.update(
                        mHost,
                        thermalTier,
                        visFirst,
                        visLast,
                        itemCount,
                        viewportPx,
                        avgExtent,
                        adapterDir,
                        landingFirst,
                        landingLast,
                        layoutManager.isCircular());
            }
            final int effectiveLogicalDisplacement =
                    logicalDisplacement != 0
                            ? logicalDisplacement
                            : (remainingPhysicalPx != 0.0 && remainingDurationNanos > 0L
                                    ? layoutManager.axisDelta(remainingPhysicalPx > 0.0 ? 1 : -1)
                                    : 0);
            if (mPrefetch == null
                    || thermalTier == ThermalGovernor.Tier.SEVERE
                    || effectiveLogicalDisplacement == 0) {
                layoutManager.mPrefetch.clearPlannedCandidates();
                cancelPrefetch();
                return;
            }
            if (hasVisible
                    && remainingDurationNanos > 0L
                    && remainingPhysicalPx != 0.0
                    && avgExtent > 0) {
                prunePreparedJobsOutsideWorkingRange(landingFirst, landingLast);
                final int planned =
                        planSettlingCandidates(
                                layoutManager,
                                animator,
                                physicsTimeNanos,
                                remainingPhysicalPx,
                                remainingDurationNanos,
                                viewportPx,
                                avgExtent,
                                adapterDir);
                if (planned > 0) {
                    layoutManager.mPrefetch.setPlannedCandidates(mHost.mTrajectoryPredictor);
                } else {
                    layoutManager.mPrefetch.clearPlannedCandidates();
                }
            } else {
                layoutManager.mPrefetch.clearPlannedCandidates();
            }
            mPrefetch.scheduleWithDeadline(
                    effectiveLogicalDisplacement,
                    useActiveVsync ? frameTimeNanos : 0L,
                    useActiveVsync ? deadlineNanos : 0L,
                    true);
            return;
        }

        layoutManager.mPrefetch.clearSettlingLandingZone();
        layoutManager.mPrefetch.clearPlannedCandidates();

        if (scrollState == ScrollState.dragging) {
            final ScrollTrajectoryPredictor predictor = mHost.mTrajectoryPredictor;
            final int confirmedDir = predictor.confirmedDirection();
            final int adapterDir =
                    confirmedDir != 0
                            ? layoutManager.physicalToAdapterDirection(confirmedDir)
                            : (physicalDisplacement != 0
                                    ? layoutManager.physicalToAdapterDirection(physicalDisplacement)
                                    : 0);
            if (trackRanges) {
                updateWorkingRangeFromLayout(layoutManager, thermalTier, adapterDir);
            }
            if (mPrefetch != null) {
                if (thermalTier == ThermalGovernor.Tier.SEVERE || logicalDisplacement == 0) {
                    cancelPrefetch();
                } else {
                    final boolean allowReversalCancel =
                            predictor.consumePendingReversal()
                                    || (confirmedDir != 0
                                            && Integer.signum(confirmedDir)
                                                    == Integer.signum(physicalDisplacement));
                    final boolean immediateDeadline =
                            useActiveVsync && predictor.hasSustainedDrag();
                    mPrefetch.scheduleWithDeadline(
                            logicalDisplacement,
                            immediateDeadline ? frameTimeNanos : 0L,
                            immediateDeadline ? deadlineNanos : 0L,
                            allowReversalCancel);
                }
            }
            return;
        }

        cancelPrefetch();
        if (trackRanges) {
            updateWorkingRangeFromLayout(layoutManager, thermalTier, 0);
        }
    }

    void updateWorkingRangeFromLayout(
            final LayoutManager<?> layoutManager,
            final ThermalGovernor.Tier thermalTier,
            final int adapterDir) {
        final int itemCount = mHost.getCount();
        if (itemCount <= 0 || !layoutManager.resolveVisibleRange(mVisibleRangeScratch)) {
            mWorkingRangeTracker.clear(mHost);
            return;
        }
        final int viewportPx = Math.max(0, layoutManager.getSizeInsidePadding(mHost));
        final int avgExtent = layoutManager.estimateAverageItemExtent();
        mWorkingRangeTracker.update(
                mHost,
                thermalTier,
                mVisibleRangeScratch[0],
                mVisibleRangeScratch[1],
                itemCount,
                viewportPx,
                avgExtent,
                adapterDir,
                WorkingRangeSnapshot.EMPTY_POSITION,
                WorkingRangeSnapshot.EMPTY_POSITION,
                layoutManager.isCircular());
    }

    void refreshWorkingRangeNow(final ThermalGovernor.Tier thermalTier) {
        final LayoutManager<?> layout = mHost.sceneLayout();
        final ScrollState state = mHost.currentScrollState();
        if (state == ScrollState.settling) {
            final ChildTouchGestureListener animator =
                    mHost.mAdapterViewInitializer.getChildTouchListener();
            final double remainingPhysicalPx = animator.predictRemainingTotalOffset();
            final int adapterDir =
                    remainingPhysicalPx != 0.0
                            ? layout.physicalToAdapterDirection(remainingPhysicalPx)
                            : 0;
            final int itemCount = mHost.getCount();
            final boolean hasVisible =
                    itemCount > 0 && layout.resolveVisibleRange(mVisibleRangeScratch);
            final int viewportPx = Math.max(0, layout.getSizeInsidePadding(mHost));
            final int avgExtent = hasVisible ? layout.estimateAverageItemExtent() : 0;
            final boolean hasLanding =
                    resolveSettlingRange(
                            layout,
                            hasVisible,
                            remainingPhysicalPx,
                            adapterDir,
                            thermalTier,
                            viewportPx);
            final int landingFirst =
                    hasLanding ? mLandingRangeScratch[0] : WorkingRangeSnapshot.EMPTY_POSITION;
            final int landingLast =
                    hasLanding ? mLandingRangeScratch[1] : WorkingRangeSnapshot.EMPTY_POSITION;
            layout.mPrefetch.setSettlingLandingZone(landingFirst, landingLast);
            mWorkingRangeTracker.update(
                    mHost,
                    thermalTier,
                    hasVisible ? mVisibleRangeScratch[0] : WorkingRangeSnapshot.EMPTY_POSITION,
                    hasVisible ? mVisibleRangeScratch[1] : WorkingRangeSnapshot.EMPTY_POSITION,
                    itemCount,
                    viewportPx,
                    avgExtent,
                    adapterDir,
                    landingFirst,
                    landingLast,
                    layout.isCircular());
            return;
        }
        final int confirmedDir = mHost.mTrajectoryPredictor.confirmedDirection();
        final int dir =
                state == ScrollState.dragging && confirmedDir != 0
                        ? layout.physicalToAdapterDirection(confirmedDir)
                        : 0;
        updateWorkingRangeFromLayout(layout, thermalTier, dir);
    }

    private boolean resolveSettlingRange(
            final LayoutManager<?> layout,
            final boolean hasVisible,
            final double remainingPhysicalPx,
            final int adapterDir,
            final ThermalGovernor.Tier thermalTier,
            final int viewportPx) {
        if (!hasVisible
                || remainingPhysicalPx == 0.0
                || adapterDir == 0
                || thermalTier == ThermalGovernor.Tier.SEVERE) {
            return false;
        }
        final long contentShiftPx = Math.round((double) adapterDir * Math.abs(remainingPhysicalPx));
        return layout.resolvePixelRange(
                contentShiftPx, contentShiftPx + viewportPx, viewportPx, mLandingRangeScratch);
    }

    void refreshWorkingRangeAtRest() {
        if (mWorkingRangeTracker.hasSubscribers() || mEffectivePrefetchCount > 0) {
            updateWorkingRangeFromLayout(
                    mHost.sceneLayout(), mHost.mFramePipeline.mTelemetry.currentThermalTier(), 0);
        }
    }

    void cancelPassiveScenePrefetch() {
        mHost.sceneLayout().mPrefetch.clearPassivePrefetchScenes();
        cancelPrefetch();
    }

    void schedulePassiveScenePrefetch(
            final int[] scenes,
            final int count,
            final int imminentCount,
            final int adapterDirection,
            final long frameTimeNanos,
            final long preferredDeadlineNanos,
            final ThermalGovernor.Tier thermalTier) {
        applyEffectivePrefetchCount(thermalTier, false);
        if (!mHost.mPassive
                || mPrefetch == null
                || mEffectivePrefetchCount <= 0
                || thermalTier == ThermalGovernor.Tier.SEVERE
                || scenes == null
                || count <= 0) {
            cancelPassiveScenePrefetch();
            return;
        }
        mHost.sceneLayout().mPrefetch.setPassivePrefetchScenes(scenes, count, imminentCount);
        final int syntheticDisplacement = adapterDirection < 0 ? 1 : -1;
        mPrefetch.scheduleWithDeadline(
                syntheticDisplacement, frameTimeNanos, preferredDeadlineNanos, true);
    }

    void dispatchPassiveWorkingRange(
            final ThermalGovernor.Tier thermalTier,
            final int scrollDirection,
            final int[] upcomingScenes,
            final int upcomingCount,
            final int landingScene) {
        final LayoutManager<?> layout = mHost.sceneLayout();
        final int itemCount = mHost.getCount();
        if (itemCount <= 0 || !layout.resolveVisibleRange(mVisibleRangeScratch)) {
            mWorkingRangeTracker.clear(mHost);
            return;
        }
        final int rawVisFirst = mVisibleRangeScratch[0];
        final int rawVisLast = mVisibleRangeScratch[1];
        final int visFirst = rawVisFirst;
        final int visLast = rawVisFirst > rawVisLast ? itemCount - 1 : rawVisLast;
        final int empty = WorkingRangeSnapshot.EMPTY_POSITION;
        if (thermalTier == ThermalGovernor.Tier.SEVERE) {
            mWorkingRangeTracker.publish(
                    mHost, visFirst, visLast, empty, empty, empty, empty, empty, empty, empty,
                    empty, 0);
            return;
        }
        final float effDisplay =
                WorkingRangeTracker.effectiveDisplayScreens(mWorkingRangeSpec, thermalTier);
        final float effPreload =
                WorkingRangeTracker.effectivePreloadScreens(mWorkingRangeSpec, thermalTier);
        final float effTrailing =
                WorkingRangeTracker.effectiveTrailingScreens(mWorkingRangeSpec, thermalTier);

        final int cellCount = layout.getCellCount();
        int dispFirst = empty;
        int dispLast = empty;
        int preFirst = empty;
        int preLast = empty;
        if (upcomingScenes != null && upcomingCount > 0 && cellCount > 0) {
            final int displayLimit =
                    effDisplay <= 0f
                            ? 0
                            : thermalTier == ThermalGovernor.Tier.MODERATE
                                    ? 1
                                    : Math.min(
                                            upcomingCount,
                                            Math.max(1, (int) Math.ceil(effDisplay)));
            final int preloadLimit =
                    effPreload <= 0f
                            ? 0
                            : thermalTier == ThermalGovernor.Tier.MODERATE
                                    ? Math.min(upcomingCount, 2)
                                    : upcomingCount;
            for (int index = 0; index < upcomingCount; index++) {
                final int scene = upcomingScenes[index];
                if (scene < 0 || scene >= cellCount) {
                    continue;
                }
                final int sceneFirst =
                        Math.max(
                                0,
                                Math.min(
                                        itemCount - 1,
                                        layout.getFirstAdapterPositionInCell(scene)));
                final int sceneLast =
                        Math.max(
                                sceneFirst,
                                Math.min(
                                        itemCount - 1, layout.getLastAdapterPositionInCell(scene)));
                if (index < displayLimit) {
                    dispFirst = dispFirst == empty ? sceneFirst : Math.min(dispFirst, sceneFirst);
                    dispLast = dispLast == empty ? sceneLast : Math.max(dispLast, sceneLast);
                }
                if (index < preloadLimit) {
                    preFirst = preFirst == empty ? sceneFirst : Math.min(preFirst, sceneFirst);
                    preLast = preLast == empty ? sceneLast : Math.max(preLast, sceneLast);
                }
            }
        }
        int landFirst = empty;
        int landLast = empty;
        if (landingScene >= 0 && landingScene < cellCount) {
            landFirst =
                    Math.max(
                            0,
                            Math.min(
                                    itemCount - 1,
                                    layout.getFirstAdapterPositionInCell(landingScene)));
            landLast =
                    Math.max(
                            landFirst,
                            Math.min(
                                    itemCount - 1,
                                    layout.getLastAdapterPositionInCell(landingScene)));
        }
        int trailFirst = empty;
        int trailLast = empty;
        final int dir = Integer.signum(scrollDirection);
        if (effTrailing > 0f && dir != 0) {
            if (dir > 0 && rawVisFirst > 0) {
                trailFirst = rawVisFirst - 1;
                trailLast = rawVisFirst - 1;
            } else if (dir < 0 && rawVisLast + 1 < itemCount) {
                trailFirst = rawVisLast + 1;
                trailLast = rawVisLast + 1;
            }
        }
        mWorkingRangeTracker.publish(
                mHost,
                visFirst,
                visLast,
                dispFirst,
                dispLast,
                preFirst,
                preLast,
                trailFirst,
                trailLast,
                landFirst,
                landLast,
                dir);
    }

    private boolean consumeWorkingRangeSpecDirtyInLayout() {
        final boolean dirty = mWorkingRangeSpecDirtyInLayout;
        mWorkingRangeSpecDirtyInLayout = false;
        return dirty;
    }

    private void prunePreparedJobsOutsideWorkingRange(
            final int landingFirst, final int landingLast) {
        mHost.mAdapterViewInitializer
                .getAdapterViewManager()
                .cancelPreparedJobsOutside(mWorkingRangeTracker, landingFirst, landingLast);
    }

    private int planSettlingCandidates(
            final LayoutManager<?> layoutManager,
            final ChildTouchGestureListener animator,
            final long physicsTimeNanos,
            final double remainingPhysicalPx,
            final long remainingDurationNanos,
            final int viewportPx,
            final int averageItemExtentPx,
            final int adapterDir) {
        final ScrollTrajectoryPredictor predictor = mHost.mTrajectoryPredictor;
        predictor.beginPlan();
        if (mWorkingRangeTracker.isEmpty() || averageItemExtentPx <= 0) {
            return 0;
        }
        final AdapterViewManager recycler = mHost.mAdapterViewInitializer.getAdapterViewManager();
        final ScrollAnimator oracle = animator.scrollAnimator();
        final double currentSpeed = Math.abs(animator.predictVelocityAtNanos(physicsTimeNanos));
        final long frameIntervalNanos = mHost.mFramePipeline.mTelemetry.displayFrameIntervalNanos();
        final int leadingRemainingPx = layoutManager.leadingEdgeRemainingPx(adapterDir);
        final boolean forward = adapterDir >= 0;
        final boolean circular = layoutManager.isCircular();
        final int itemCount = mHost.getCount();
        final int visFirst =
                mVisibleRangeScratch[0] >= 0
                        ? mVisibleRangeScratch[0]
                        : mWorkingRangeTracker.visibleFirst();
        final int visLast =
                mVisibleRangeScratch[1] >= 0
                        ? mVisibleRangeScratch[1]
                        : mWorkingRangeTracker.visibleLast();
        final int landFirst = mWorkingRangeTracker.landingFirst();
        final int landLast = mWorkingRangeTracker.landingLast();
        final int dispFirst = mWorkingRangeTracker.displayFirst();
        final int dispLast = mWorkingRangeTracker.displayLast();
        final int preFirst = mWorkingRangeTracker.preloadFirst();
        final int preLast = mWorkingRangeTracker.preloadLast();
        final boolean hasOracleSpan = oracle != null && remainingDurationNanos > 0L;
        final double baseOffset =
                hasOracleSpan ? oracle.predictOffsetAtNanos(physicsTimeNanos) : 0.0;
        final double signedSpan =
                hasOracleSpan
                        ? oracle.predictOffsetAtNanos(
                                        ScrollTrajectoryPredictor.safeAddNanos(
                                                physicsTimeNanos, remainingDurationNanos))
                                - baseOffset
                        : 0.0;

        offerSettlingRange(
                layoutManager,
                recycler,
                predictor,
                landFirst,
                landLast,
                landFirst,
                landLast,
                dispFirst,
                dispLast,
                preFirst,
                preLast,
                visFirst,
                visLast,
                forward,
                circular,
                itemCount,
                leadingRemainingPx,
                averageItemExtentPx,
                viewportPx,
                physicsTimeNanos,
                remainingPhysicalPx,
                remainingDurationNanos,
                currentSpeed,
                oracle,
                baseOffset,
                signedSpan,
                frameIntervalNanos,
                ScrollTrajectoryPredictor.TIER_LANDING);
        offerSettlingRange(
                layoutManager,
                recycler,
                predictor,
                dispFirst,
                dispLast,
                landFirst,
                landLast,
                dispFirst,
                dispLast,
                preFirst,
                preLast,
                visFirst,
                visLast,
                forward,
                circular,
                itemCount,
                leadingRemainingPx,
                averageItemExtentPx,
                viewportPx,
                physicsTimeNanos,
                remainingPhysicalPx,
                remainingDurationNanos,
                currentSpeed,
                oracle,
                baseOffset,
                signedSpan,
                frameIntervalNanos,
                ScrollTrajectoryPredictor.TIER_DISPLAY);
        if (!predictor.isFullAtOrAboveTier(ScrollTrajectoryPredictor.TIER_DISPLAY)) {
            offerSettlingRange(
                    layoutManager,
                    recycler,
                    predictor,
                    preFirst,
                    preLast,
                    landFirst,
                    landLast,
                    dispFirst,
                    dispLast,
                    preFirst,
                    preLast,
                    visFirst,
                    visLast,
                    forward,
                    circular,
                    itemCount,
                    leadingRemainingPx,
                    averageItemExtentPx,
                    viewportPx,
                    physicsTimeNanos,
                    remainingPhysicalPx,
                    remainingDurationNanos,
                    currentSpeed,
                    oracle,
                    baseOffset,
                    signedSpan,
                    frameIntervalNanos,
                    ScrollTrajectoryPredictor.TIER_PRELOAD);
        }
        return predictor.candidateCount();
    }

    private void offerSettlingRange(
            final LayoutManager<?> layoutManager,
            final AdapterViewManager recycler,
            final ScrollTrajectoryPredictor predictor,
            final int rangeFirst,
            final int rangeLast,
            final int landFirst,
            final int landLast,
            final int dispFirst,
            final int dispLast,
            final int preFirst,
            final int preLast,
            final int visFirst,
            final int visLast,
            final boolean forward,
            final boolean circular,
            final int itemCount,
            final int leadingRemainingPx,
            final int averageItemExtentPx,
            final int viewportPx,
            final long physicsTimeNanos,
            final double remainingPhysicalPx,
            final long remainingDurationNanos,
            final double currentSpeed,
            final ScrollAnimator oracle,
            final double baseOffset,
            final double signedSpan,
            final long frameIntervalNanos,
            final int passTier) {
        if (rangeFirst < 0 || rangeLast < rangeFirst) {
            return;
        }
        int effectiveFirst = rangeFirst;
        int effectiveLast = rangeLast;
        if (passTier == ScrollTrajectoryPredictor.TIER_PRELOAD
                && dispFirst >= 0
                && dispLast >= dispFirst) {
            if (forward && effectiveFirst >= dispFirst && effectiveFirst <= dispLast) {
                effectiveFirst = dispLast + 1;
            } else if (!forward && effectiveLast >= dispFirst && effectiveLast <= dispLast) {
                effectiveLast = dispFirst - 1;
            }
            if (effectiveLast < effectiveFirst) {
                return;
            }
        }
        final double absRemaining = Math.abs(remainingPhysicalPx);
        final long urgentHorizonNanos =
                ScrollTrajectoryPredictor.URGENT_HORIZON_FRAMES * Math.max(1L, frameIntervalNanos);

        final int start = forward ? effectiveFirst : effectiveLast;
        final int step = forward ? 1 : -1;
        final int count = effectiveLast - effectiveFirst + 1;
        for (int index = 0; index < count; index++) {
            final int pos = start + index * step;
            final boolean inLanding = landFirst >= 0 && pos >= landFirst && pos <= landLast;
            if (passTier != ScrollTrajectoryPredictor.TIER_LANDING && inLanding) {
                continue;
            }
            final boolean inDisplay = dispFirst >= 0 && pos >= dispFirst && pos <= dispLast;
            if (passTier == ScrollTrajectoryPredictor.TIER_PRELOAD && inDisplay) {
                continue;
            }
            if (layoutManager.isPositionMaterialized(pos)) {
                continue;
            }
            final int stepsAhead =
                    ScrollTrajectoryPredictor.computeStepsAhead(
                            pos, visFirst, visLast, forward, circular, itemCount);
            if (stepsAhead < 0) {
                continue;
            }
            final boolean inPreload = preFirst >= 0 && pos >= preFirst && pos <= preLast;

            double leadDistancePx =
                    Math.max(
                            0.0,
                            (double) leadingRemainingPx
                                    + (double) stepsAhead * (double) averageItemExtentPx);
            if (inLanding && leadDistancePx > absRemaining) {
                leadDistancePx = absRemaining;
            }
            final long enterNanos =
                    ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                            leadDistancePx,
                            physicsTimeNanos,
                            remainingPhysicalPx,
                            remainingDurationNanos,
                            oracle,
                            baseOffset,
                            signedSpan);
            if (!circular) {
                if (passTier == ScrollTrajectoryPredictor.TIER_DISPLAY
                        && predictor.isFullAtOrAboveTier(ScrollTrajectoryPredictor.TIER_LANDING)
                        && enterNanos > urgentHorizonNanos) {
                    break;
                }
                if (passTier == ScrollTrajectoryPredictor.TIER_PRELOAD
                        && predictor.isFullAtOrAboveTier(ScrollTrajectoryPredictor.TIER_PRELOAD)
                        && (forward || enterNanos > predictor.worstCandidateEnterNanos())) {
                    break;
                }
            }
            final long exitNanos =
                    inLanding
                            ? Long.MAX_VALUE
                            : ScrollTrajectoryPredictor.estimateExitTimeNanos(
                                    leadDistancePx,
                                    averageItemExtentPx,
                                    viewportPx,
                                    physicsTimeNanos,
                                    remainingPhysicalPx,
                                    remainingDurationNanos,
                                    oracle,
                                    baseOffset,
                                    signedSpan);
            final long totalPrepNanos = recycler.estimateRemainingPrepNanos(pos);
            final long uiPrepNanos = recycler.estimateUiPrepNanos(pos);
            predictor.offerCandidate(
                    pos,
                    enterNanos,
                    exitNanos,
                    totalPrepNanos,
                    uiPrepNanos,
                    frameIntervalNanos,
                    currentSpeed,
                    viewportPx,
                    remainingDurationNanos,
                    inLanding,
                    inDisplay,
                    inPreload);
        }
    }
}
