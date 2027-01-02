// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.Display;

/**
 * Passive background velocity tracker and predictive scene prefetcher for {@link ParallaxStage}.
 */
final class PassiveParallaxPrefetcher {
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final long PASSIVE_HORIZON_NANOS = 400_000_000L;
    private static final double PASSIVE_DRAG_HORIZON_SECONDS = 0.35;
    private static final int MAX_UPCOMING_BACKGROUND_SCENES = 8;
    private static final int MAX_FOREGROUND_CELL_PROBES = 64;

    private boolean mHasLastBackgroundPose;
    private int mLastBackgroundScene;
    private double mLastBackgroundPose;
    private long mLastBackgroundTimeNanos;
    private double mLastBackgroundDeltaPx;
    private final int[] mUpcomingBackgroundScenes = new int[MAX_UPCOMING_BACKGROUND_SCENES];
    private final int[] mWorkingRangeBackgroundScenes = new int[MAX_UPCOMING_BACKGROUND_SCENES];
    private final int[] mForegroundVisibleScratch = new int[2];
    private final int[] mForegroundHorizonScratch = new int[2];
    private final int[] mForegroundLandingScratch = new int[2];

    void resetMotionState() {
        mHasLastBackgroundPose = false;
        mLastBackgroundDeltaPx = 0.0;
    }

    void clearBackgroundMotion(
            final AbstractAdapterView<?, ?> background, final ThermalGovernor.Tier tier) {
        resetMotionState();
        if (background != null) {
            background.mFramePipeline.mTelemetry.reportPassiveVelocity(0f, tier);
        }
    }

    void reportBackgroundMotion(
            final AbstractAdapterView<?, ?> background,
            final ParallaxProjection.ViewPlane back,
            final int scene,
            final boolean wrap,
            final double pose,
            final long nowNanos,
            final ThermalGovernor.Tier thermalTier) {
        if (mHasLastBackgroundPose) {
            final double deltaPx =
                    backgroundTravelPx(
                            back, mLastBackgroundScene, mLastBackgroundPose, scene, pose, wrap);
            mLastBackgroundDeltaPx = deltaPx;
            if (nowNanos > mLastBackgroundTimeNanos) {
                final float velocityPxPerSec =
                        (float)
                                ((deltaPx * NANOS_PER_SECOND)
                                        / (double) (nowNanos - mLastBackgroundTimeNanos));
                background.mFramePipeline.mTelemetry.reportPassiveVelocity(
                        velocityPxPerSec, thermalTier);
            }
        }
        mHasLastBackgroundPose = true;
        mLastBackgroundScene = scene;
        mLastBackgroundPose = pose;
        mLastBackgroundTimeNanos = nowNanos;
    }

    void drivePassiveBackgroundPrefetch(
            final AbstractAdapterView<?, ?> nativeForeground,
            final int anchor,
            final AbstractAdapterView<?, ?> background,
            final ParallaxProjection.ViewPlane back,
            final ParallaxProjection projection,
            final boolean reducedMotion,
            final ThermalGovernor.Tier thermalTier) {
        final boolean prefetchConfigured =
                background.mPrefetchCoordinator.configuredPrefetchCount() > 0;
        final boolean hasSubscribers = background.mPrefetchCoordinator.hasSubscribers();
        if (!prefetchConfigured && !hasSubscribers) {
            return;
        }
        final ThermalGovernor.Tier effectiveTier =
                background.mFramePipeline.mTelemetry.syncPassiveThermalTier(thermalTier);
        final boolean prefetchOptedIn =
                prefetchConfigured
                        && background.mPrefetchCoordinator.effectivePrefetchCount() > 0
                        && effectiveTier != ThermalGovernor.Tier.SEVERE;
        if (nativeForeground == null
                || reducedMotion
                || effectiveTier == ThermalGovernor.Tier.SEVERE) {
            background.mPrefetchCoordinator.cancelPassiveScenePrefetch();
            if (hasSubscribers) {
                background.mPrefetchCoordinator.dispatchPassiveWorkingRange(
                        reducedMotion ? ThermalGovernor.Tier.SEVERE : effectiveTier,
                        0,
                        null,
                        0,
                        WorkingRangeSnapshot.EMPTY_POSITION);
            }
            return;
        }
        final LayoutManager<?> fgLayout = nativeForeground.sceneLayout();
        final LayoutManager<?> bgLayout = background.sceneLayout();
        final int fgCellCount = fgLayout.getCellCount();
        final int backCount = back.count();
        if (fgCellCount <= 0
                || backCount <= 0
                || !fgLayout.resolveVisibleRange(mForegroundVisibleScratch)) {
            background.mPrefetchCoordinator.cancelPassiveScenePrefetch();
            if (hasSubscribers) {
                background.mPrefetchCoordinator.clearTracker();
            }
            return;
        }
        final ScrollState fgState = nativeForeground.currentScrollState();
        if (fgState == ScrollState.idle) {
            background.mPrefetchCoordinator.cancelPassiveScenePrefetch();
            if (hasSubscribers) {
                background.mPrefetchCoordinator.dispatchPassiveWorkingRange(
                        effectiveTier, 0, null, 0, WorkingRangeSnapshot.EMPTY_POSITION);
            }
            return;
        }
        final int fgViewport = Math.max(1, fgLayout.getSizeInsidePadding(nativeForeground));
        int dir = 0;
        long horizonContentPx = 0L;
        long landingContentPx = 0L;
        boolean hasLanding = false;
        boolean prioritizeLanding = false;
        if (fgState == ScrollState.settling) {
            final double remainingPhysicalPx =
                    nativeForeground
                            .mAdapterViewInitializer
                            .getChildTouchListener()
                            .predictRemainingTotalOffset();
            final long nowNanos = nativeForeground.mFramePipeline.currentPhysicsTimeNanos();
            final long remainingNanos =
                    nativeForeground
                            .mAdapterViewInitializer
                            .getChildTouchListener()
                            .remainingDurationNanos(nowNanos);
            final ScrollAnimator oracle =
                    nativeForeground
                            .mAdapterViewInitializer
                            .getChildTouchListener()
                            .scrollAnimator();
            dir =
                    remainingPhysicalPx != 0.0
                            ? fgLayout.physicalToAdapterDirection(remainingPhysicalPx)
                            : fgLayout.physicalToAdapterDirection(
                                    nativeForeground.mFramePipeline
                                            .lastPhysicalFrameDisplacement());
            if (dir != 0 && remainingNanos > 0L && remainingPhysicalPx != 0.0 && oracle != null) {
                final long tHorizon = Math.min(remainingNanos, PASSIVE_HORIZON_NANOS);
                final double baseOffset = oracle.predictOffsetAtNanos(nowNanos);
                final double horizonOffset =
                        oracle.predictOffsetAtNanos(safeAddNanos(nowNanos, tHorizon));
                horizonContentPx = Math.round((double) dir * Math.abs(horizonOffset - baseOffset));
                landingContentPx = Math.round((double) dir * Math.abs(remainingPhysicalPx));
                hasLanding = true;
                final double speed =
                        Math.abs(
                                nativeForeground
                                        .mAdapterViewInitializer
                                        .getChildTouchListener()
                                        .predictVelocityAtNanos(nowNanos));
                prioritizeLanding =
                        remainingNanos
                                        <= ScrollTrajectoryPredictor
                                                .LANDING_PRIORITY_MAX_REMAINING_NANOS
                                || speed
                                        > ScrollTrajectoryPredictor
                                                        .LANDING_PRIORITY_SPEED_VIEWPORTS_PER_SEC
                                                * (double) fgViewport;
            }
        } else {
            final double dragPredicted =
                    nativeForeground.mTrajectoryPredictor.predictDragDisplacement(
                            PASSIVE_DRAG_HORIZON_SECONDS);
            if (dragPredicted != 0.0) {
                dir = fgLayout.physicalToAdapterDirection(dragPredicted);
                horizonContentPx = Math.round((double) dir * Math.abs(dragPredicted));
            } else {
                final int lastDisp =
                        nativeForeground.mFramePipeline.lastPhysicalFrameDisplacement();
                dir = fgLayout.physicalToAdapterDirection(lastDisp);
                if (dir != 0) {
                    final int avgExtent = Math.max(1, fgLayout.estimateAverageItemExtent());
                    horizonContentPx = (long) dir * avgExtent;
                }
            }
        }
        if (dir == 0) {
            background.mPrefetchCoordinator.cancelPassiveScenePrefetch();
            if (hasSubscribers) {
                background.mPrefetchCoordinator.dispatchPassiveWorkingRange(
                        effectiveTier, 0, null, 0, WorkingRangeSnapshot.EMPTY_POSITION);
            }
            return;
        }

        int landingScene = WorkingRangeSnapshot.EMPTY_POSITION;
        if (hasLanding
                && fgLayout.resolvePixelRange(
                        landingContentPx,
                        landingContentPx + fgViewport,
                        fgViewport,
                        mForegroundLandingScratch)) {
            final int landingFgPos =
                    dir > 0 ? mForegroundLandingScratch[0] : mForegroundLandingScratch[1];
            if (landingFgPos >= 0) {
                landingScene =
                        projection.peekTargetScene(
                                fgLayout.getCellPosition(landingFgPos), backCount);
            }
        }

        int upcomingCount = 0;
        int workingRangeCount = 0;
        boolean workingRangeStopped = false;
        if (prioritizeLanding
                && landingScene >= 0
                && bgLayout.mPassive.drawnScene(landingScene) == null) {
            upcomingCount = appendUpcomingScene(upcomingCount, landingScene);
        }

        final boolean fgCircular = fgLayout.isCircular();
        final int fgVisFirstCell = fgLayout.getCellPosition(mForegroundVisibleScratch[0]);
        final int fgVisLastCell = fgLayout.getCellPosition(mForegroundVisibleScratch[1]);
        final int visCellSpan =
                (fgCircular && fgVisFirstCell > fgVisLastCell)
                        ? (fgCellCount - fgVisFirstCell) + (fgVisLastCell + 1)
                        : Math.max(0, fgVisLastCell - fgVisFirstCell + 1);
        final int projectedFgCell =
                dir > 0 ? projection.mForegroundLastCell : projection.mForegroundFirstCell;
        final int activeFgCell =
                (projectedFgCell >= 0 && projectedFgCell < fgCellCount) ? projectedFgCell : anchor;
        int visScanStart = -1;
        int visScanSteps = 0;
        if (fgVisFirstCell >= 0
                && fgVisLastCell >= 0
                && visCellSpan > 0
                && activeFgCell >= 0
                && activeFgCell < fgCellCount) {
            final int activeOffsetFromFirst =
                    fgCircular
                            ? (int)
                                    LayoutManager.floorMod(
                                            (long) activeFgCell - fgVisFirstCell, fgCellCount)
                            : activeFgCell - fgVisFirstCell;
            if (activeOffsetFromFirst >= 0 && activeOffsetFromFirst < visCellSpan) {
                visScanSteps =
                        dir > 0 ? (visCellSpan - 1) - activeOffsetFromFirst : activeOffsetFromFirst;
                visScanStart = nextCell(activeFgCell, dir, fgCircular, fgCellCount);
            }
        }
        final boolean isSettling = fgState == ScrollState.settling;
        // Always probe the adjacent cell after the visible scan, even when the queues filled early.
        final int edge = dir > 0 ? fgVisLastCell : fgVisFirstCell;
        int visibleOffset = 0;
        boolean adjacent;
        do {
            adjacent =
                    visibleOffset >= visScanSteps
                            || (upcomingCount >= MAX_UPCOMING_BACKGROUND_SCENES
                                    && (workingRangeStopped
                                            || workingRangeCount
                                                    >= MAX_UPCOMING_BACKGROUND_SCENES));
            final int fgCell =
                    adjacent
                            ? nextCell(edge, dir, fgCircular, fgCellCount)
                            : scanCell(visScanStart, dir, visibleOffset, fgCircular, fgCellCount);
            visibleOffset++;
            if (fgCell < 0 || fgCell >= fgCellCount) {
                continue;
            }
            final int targetScene = projection.peekTargetScene(fgCell, backCount);
            if (targetScene >= 0 && bgLayout.mPassive.drawnScene(targetScene) == null) {
                if (!isBeyondSettlingLanding(
                        isSettling, targetScene, landingScene, dir, projection.mWrap)) {
                    upcomingCount = appendUpcomingScene(upcomingCount, targetScene);
                }
                if (!workingRangeStopped) {
                    final int nextRangeCount =
                            appendContiguousWorkingRangeScene(workingRangeCount, targetScene);
                    if (nextRangeCount < 0) {
                        workingRangeStopped = true;
                    } else {
                        workingRangeCount = nextRangeCount;
                    }
                }
            }
        } while (!adjacent);

        final long horStart = dir > 0 ? fgViewport : Math.min(-1L, horizonContentPx);
        final long horEnd = dir > 0 ? Math.max(fgViewport + 1L, fgViewport + horizonContentPx) : 0L;
        if (fgLayout.resolvePixelRange(horStart, horEnd, fgViewport, mForegroundHorizonScratch)) {
            final int horFirstCell = fgLayout.getCellPosition(mForegroundHorizonScratch[0]);
            final int horLastCell = fgLayout.getCellPosition(mForegroundHorizonScratch[1]);
            final int totalCells =
                    (fgCircular && horFirstCell > horLastCell)
                            ? (fgCellCount - horFirstCell) + (horLastCell + 1)
                            : Math.max(0, horLastCell - horFirstCell + 1);
            final int cellStride =
                    totalCells > MAX_FOREGROUND_CELL_PROBES
                            ? (totalCells + MAX_FOREGROUND_CELL_PROBES - 1)
                                    / MAX_FOREGROUND_CELL_PROBES
                            : 1;
            final int scanStart = dir > 0 ? horFirstCell : horLastCell;
            for (int offset = 0;
                    offset < totalCells
                            && (upcomingCount < MAX_UPCOMING_BACKGROUND_SCENES
                                    || (!workingRangeStopped
                                            && workingRangeCount < MAX_UPCOMING_BACKGROUND_SCENES));
                    offset += cellStride) {
                final int fgCell = scanCell(scanStart, dir, offset, fgCircular, fgCellCount);
                if (fgCell < 0 || fgCell >= fgCellCount) {
                    continue;
                }
                if (fgVisFirstCell >= 0 && visCellSpan > 0) {
                    final int offsetFromFirst =
                            fgCircular
                                    ? (int)
                                            LayoutManager.floorMod(
                                                    (long) fgCell - fgVisFirstCell, fgCellCount)
                                    : fgCell - fgVisFirstCell;
                    if (offsetFromFirst >= 0 && offsetFromFirst < visCellSpan) {
                        continue;
                    }
                }
                final int targetScene = projection.peekTargetScene(fgCell, backCount);
                if (targetScene >= 0 && bgLayout.mPassive.drawnScene(targetScene) == null) {
                    if (!isBeyondSettlingLanding(
                            isSettling, targetScene, landingScene, dir, projection.mWrap)) {
                        upcomingCount = appendUpcomingScene(upcomingCount, targetScene);
                    }
                    if (!workingRangeStopped) {
                        final int nextRangeCount =
                                appendContiguousWorkingRangeScene(workingRangeCount, targetScene);
                        if (nextRangeCount < 0) {
                            workingRangeStopped = true;
                        } else {
                            workingRangeCount = nextRangeCount;
                        }
                    }
                }
            }
        }

        if (!prioritizeLanding
                && landingScene >= 0
                && bgLayout.mPassive.drawnScene(landingScene) == null) {
            upcomingCount = appendUpcomingScene(upcomingCount, landingScene);
        }

        final int imminentCount =
                !prefetchOptedIn
                        ? 0
                        : computeImminentCount(
                                nativeForeground,
                                fgLayout,
                                bgLayout,
                                back,
                                projection,
                                isSettling,
                                dir,
                                upcomingCount);

        if (hasSubscribers) {
            background.mPrefetchCoordinator.dispatchPassiveWorkingRange(
                    effectiveTier,
                    dir,
                    mWorkingRangeBackgroundScenes,
                    workingRangeCount,
                    landingScene);
        }
        if (prefetchOptedIn && upcomingCount > 0) {
            background.mPrefetchCoordinator.schedulePassiveScenePrefetch(
                    mUpcomingBackgroundScenes,
                    upcomingCount,
                    imminentCount,
                    dir,
                    nativeForeground.mFramePipeline.activeVsyncFrameTimeNanos(),
                    nativeForeground.mFramePipeline.activeVsyncDeadlineNanos(),
                    effectiveTier);
        } else {
            background.mPrefetchCoordinator.cancelPassiveScenePrefetch();
        }
    }

    private static int nextCell(
            final int cell, final int dir, final boolean circular, final int count) {
        final int step = dir > 0 ? 1 : -1;
        return scanCell(cell, step, 1, circular, count);
    }

    private static int scanCell(
            final int start,
            final int dir,
            final int offset,
            final boolean circular,
            final int count) {
        return circular
                ? (int) LayoutManager.floorMod((long) start + (long) dir * offset, count)
                : start + dir * offset;
    }

    private int computeImminentCount(
            final AbstractAdapterView<?, ?> nativeForeground,
            final LayoutManager<?> fgLayout,
            final LayoutManager<?> bgLayout,
            final ParallaxProjection.ViewPlane back,
            final ParallaxProjection projection,
            final boolean settling,
            final int dir,
            final int upcomingCount) {
        if (upcomingCount <= 0) {
            return 0;
        }
        if (settling) {
            return upcomingCount;
        }
        final Display display = nativeForeground.getDisplay();
        final float refreshRate =
                display != null && display.getRefreshRate() > 0f ? display.getRefreshRate() : 60f;
        final double frameSeconds = 1.0 / (double) refreshRate;
        final double predFgStep =
                Math.abs(
                        nativeForeground.mTrajectoryPredictor.predictDragDisplacement(
                                frameSeconds));
        final double fgStepPx =
                Math.max(
                        Math.abs(
                                (double)
                                        nativeForeground.mFramePipeline
                                                .lastPhysicalFrameDisplacement()),
                        predFgStep);
        if (projection.mIsolated) {
            final int handoffScene = projection.handoffScene(dir);
            if (mUpcomingBackgroundScenes[0] == handoffScene
                    && projection.handoffDistancePx(dir) <= Math.max(1.0, fgStepPx)) {
                return 1;
            }
            return 0;
        }
        double bgStepPx = mLastBackgroundDeltaPx;
        if (bgStepPx <= 0.0 && fgStepPx > 0.0) {
            final long bgExtent =
                    projection.mScene >= 0 ? Math.max(1L, back.extent(projection.mScene)) : 1L;
            final int fgExtent = Math.max(1, fgLayout.estimateAverageItemExtent());
            bgStepPx = fgStepPx * (double) bgExtent / (double) fgExtent;
        }
        final int remainingBgEdgePx = bgLayout.mPassive.passiveEdgeDistancePx(dir);
        return (double) remainingBgEdgePx <= Math.max(1.0, bgStepPx) ? 1 : 0;
    }

    private static boolean isBeyondSettlingLanding(
            final boolean settling,
            final int scene,
            final int landingScene,
            final int dir,
            final boolean wrap) {
        if (!settling || landingScene < 0 || wrap) {
            return false;
        }
        return dir > 0 ? scene > landingScene : scene < landingScene;
    }

    private int appendContiguousWorkingRangeScene(final int count, final int scene) {
        if (count == 0) {
            mWorkingRangeBackgroundScenes[0] = scene;
            return 1;
        }
        final int previous = mWorkingRangeBackgroundScenes[count - 1];
        if (scene == previous) {
            return count;
        }
        for (int index = 0; index < count; index++) {
            if (mWorkingRangeBackgroundScenes[index] == scene) {
                return -1;
            }
        }
        if (count == 1) {
            final int step = scene - previous;
            if (step != 1 && step != -1) {
                return -1;
            }
        } else {
            final int expectedStep =
                    mWorkingRangeBackgroundScenes[1] - mWorkingRangeBackgroundScenes[0];
            if (scene - previous != expectedStep) {
                return -1;
            }
        }
        if (count >= MAX_UPCOMING_BACKGROUND_SCENES) {
            return count;
        }
        mWorkingRangeBackgroundScenes[count] = scene;
        return count + 1;
    }

    private static long safeAddNanos(final long base, final long delta) {
        if (delta >= 0L && base > Long.MAX_VALUE - delta) {
            return Long.MAX_VALUE;
        }
        if (delta < 0L && base < Long.MIN_VALUE - delta) {
            return Long.MIN_VALUE;
        }
        return base + delta;
    }

    private int appendUpcomingScene(final int count, final int scene) {
        if (count >= MAX_UPCOMING_BACKGROUND_SCENES) {
            return count;
        }
        for (int index = 0; index < count; index++) {
            if (mUpcomingBackgroundScenes[index] == scene) {
                return count;
            }
        }
        mUpcomingBackgroundScenes[count] = scene;
        return count + 1;
    }

    private static double backgroundTravelPx(
            final ParallaxProjection.ViewPlane back,
            final int previousScene,
            final double previousPose,
            final int currentScene,
            final double currentPose,
            final boolean wrap) {
        final double rawDelta = previousPose - currentPose;
        if (currentScene == previousScene) {
            if (wrap) {
                final int count = back.count();
                final long cycle =
                        count > 0 ? back.distance(0, count, false) : ParallaxProjection.UNKNOWN;
                if (cycle > 0L) {
                    return Math.abs(wrapSignedShift(rawDelta, (double) cycle));
                }
            }
            return Math.abs(rawDelta);
        }
        final int lo = Math.min(previousScene, currentScene);
        final int hi = Math.max(previousScene, currentScene);
        final long travel = back.distance(lo, hi, false);
        if (travel != ParallaxProjection.UNKNOWN) {
            final double signedShift =
                    currentScene > previousScene
                            ? (previousPose + travel) - currentPose
                            : (previousPose - travel) - currentPose;
            if (wrap) {
                final int count = back.count();
                final long cycle =
                        count > 0 ? back.distance(0, count, false) : ParallaxProjection.UNKNOWN;
                if (cycle > 0L) {
                    return Math.abs(wrapSignedShift(signedShift, (double) cycle));
                }
            }
            return Math.abs(signedShift);
        }
        if (wrap) {
            final int count = back.count();
            final long tailFromPrevious = back.distance(previousScene, count, false);
            final long headToCurrent = back.distance(0, currentScene, false);
            if (tailFromPrevious != ParallaxProjection.UNKNOWN
                    && headToCurrent != ParallaxProjection.UNKNOWN) {
                return Math.abs((previousPose + tailFromPrevious + headToCurrent) - currentPose);
            }
            final long tailFromCurrent = back.distance(currentScene, count, false);
            final long headToPrevious = back.distance(0, previousScene, false);
            if (tailFromCurrent != ParallaxProjection.UNKNOWN
                    && headToPrevious != ParallaxProjection.UNKNOWN) {
                return Math.abs((previousPose - tailFromCurrent - headToPrevious) - currentPose);
            }
        }
        return Math.abs(rawDelta);
    }

    private static double wrapSignedShift(final double shift, final double cycle) {
        double wrapped = shift % cycle;
        if (wrapped > 0.5 * cycle) {
            wrapped -= cycle;
        } else if (wrapped < -0.5 * cycle) {
            wrapped += cycle;
        }
        return wrapped;
    }
}
