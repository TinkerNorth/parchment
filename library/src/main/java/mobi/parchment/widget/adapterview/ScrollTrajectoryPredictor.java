// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import mobi.parchment.engine.ScrollPhysicsEngine;

/**
 * Zero-allocation dual-mode scroll trajectory predictor and 4-tier candidate priority planner
 * delegating core Kalman filtering and settling planning to {@link
 * ScrollPhysicsEngine.TrajectoryTracker}.
 */
final class ScrollTrajectoryPredictor {
    static final int MAX_CANDIDATES = ScrollPhysicsEngine.TrajectoryTracker.MAX_CANDIDATES;

    static final int TIER_URGENT = ScrollPhysicsEngine.TrajectoryTracker.TIER_URGENT;
    static final int TIER_LANDING = ScrollPhysicsEngine.TrajectoryTracker.TIER_LANDING;
    static final int TIER_DISPLAY = ScrollPhysicsEngine.TrajectoryTracker.TIER_DISPLAY;
    static final int TIER_PRELOAD = ScrollPhysicsEngine.TrajectoryTracker.TIER_PRELOAD;

    static final long MIN_DT_NANOS = 100_000L; // 0.1 ms
    static final long MAX_DT_NANOS = 100_000_000L; // 100 ms
    static final double ACCEL_DECAY_TAU_SECONDS = 0.08;
    static final double MEASUREMENT_NOISE_R = 4.0;
    static final double MAX_DRAG_HORIZON_SECONDS = 0.35;

    static final double FAST_FLING_VIEWPORTS_PER_SEC = 3.0;
    static final double LANDING_PRIORITY_SPEED_VIEWPORTS_PER_SEC = 2.5;
    static final long LANDING_PRIORITY_MAX_REMAINING_NANOS = 1_200_000_000L; // 1.2 s
    static final long URGENT_HORIZON_FRAMES = 4L;
    static final int CONSECUTIVE_OPPOSITE_FRAMES_THRESHOLD = 2;
    static final float DEFAULT_HYSTERESIS_DP = 8f;

    private static final class AnimatorOracleBridge
            implements ScrollPhysicsEngine.TrajectoryOracle {
        ScrollAnimator mAnimator;

        @Override
        public double predictOffsetAtNanos(final long timeNanos) {
            return mAnimator.predictOffsetAtNanos(timeNanos);
        }

        @Override
        public double predictVelocityAtNanos(final long timeNanos) {
            return mAnimator.predictVelocityAtNanos(timeNanos);
        }
    }

    private static final ThreadLocal<AnimatorOracleBridge> STATIC_ORACLE = new ThreadLocal<>();

    private final ScrollPhysicsEngine.TrajectoryTracker mTracker;
    private final AnimatorOracleBridge mInstanceOracle = new AnimatorOracleBridge();

    ScrollTrajectoryPredictor(final int hysteresisThresholdPx) {
        mTracker = new ScrollPhysicsEngine.TrajectoryTracker(hysteresisThresholdPx);
    }

    static int defaultHysteresisThresholdPx(final int touchSlopPx, final float density) {
        return ScrollPhysicsEngine.TrajectoryTracker.defaultHysteresisThresholdPx(
                touchSlopPx, density);
    }

    int hysteresisThresholdPx() {
        return mTracker.hysteresisThresholdPx();
    }

    void reset() {
        mTracker.reset();
    }

    void observeDrag(final int displacementPx, final long nowNanos) {
        mTracker.observeDrag(displacementPx, nowNanos);
    }

    void observeDrag(final double displacementPx, final long nowNanos) {
        mTracker.observeDrag(displacementPx, nowNanos);
    }

    double predictDragDisplacement(final double horizonSeconds) {
        return mTracker.predictDragDisplacement(horizonSeconds);
    }

    int confirmedDirection() {
        return mTracker.confirmedDirection();
    }

    int oppositeAccumPx() {
        return mTracker.oppositeAccumPx();
    }

    int consecutiveOppositeFrames() {
        return mTracker.consecutiveOppositeFrames();
    }

    boolean shouldCancelOnReversal() {
        return mTracker.shouldCancelOnReversal();
    }

    boolean consumePendingReversal() {
        return mTracker.consumePendingReversal();
    }

    double estimatedPositionPx() {
        return mTracker.estimatedPositionPx();
    }

    double estimatedVelocityPxPerSec() {
        return mTracker.estimatedVelocityPxPerSec();
    }

    double estimatedAccelerationPxPerSecSq() {
        return mTracker.estimatedAccelerationPxPerSecSq();
    }

    double dragVelocityPxPerSec() {
        return mTracker.dragVelocityPxPerSec();
    }

    double dragAccelerationPxPerSecSq() {
        return mTracker.dragAccelerationPxPerSecSq();
    }

    boolean hasDragSample() {
        return mTracker.hasDragSample();
    }

    boolean hasSustainedDrag() {
        return mTracker.hasSustainedDrag();
    }

    private static AnimatorOracleBridge borrowStaticOracle(final ScrollAnimator animator) {
        AnimatorOracleBridge bridge = STATIC_ORACLE.get();
        if (bridge == null) {
            bridge = new AnimatorOracleBridge();
            STATIC_ORACLE.set(bridge);
        }
        bridge.mAnimator = animator;
        return bridge;
    }

    static long estimateEntryTimeNanos(
            final double leadDistancePx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final ScrollAnimator oracle) {
        if (oracle == null) {
            return ScrollPhysicsEngine.TrajectoryTracker.estimateEntryTimeNanos(
                    leadDistancePx, nowNanos, totalRemainingPx, remainingDurationNanos, null);
        }
        final AnimatorOracleBridge bridge = borrowStaticOracle(oracle);
        try {
            return ScrollPhysicsEngine.TrajectoryTracker.estimateEntryTimeNanos(
                    leadDistancePx, nowNanos, totalRemainingPx, remainingDurationNanos, bridge);
        } finally {
            bridge.mAnimator = null;
        }
    }

    static long estimateEntryTimeNanos(
            final double leadDistancePx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final ScrollAnimator oracle,
            final double baseOffset,
            final double signedSpan) {
        if (oracle == null) {
            return ScrollPhysicsEngine.TrajectoryTracker.estimateEntryTimeNanos(
                    leadDistancePx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    null,
                    baseOffset,
                    signedSpan);
        }
        final AnimatorOracleBridge bridge = borrowStaticOracle(oracle);
        try {
            return ScrollPhysicsEngine.TrajectoryTracker.estimateEntryTimeNanos(
                    leadDistancePx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    bridge,
                    baseOffset,
                    signedSpan);
        } finally {
            bridge.mAnimator = null;
        }
    }

    static long estimateExitTimeNanos(
            final double leadDistancePx,
            final int itemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final ScrollAnimator oracle) {
        if (oracle == null) {
            return ScrollPhysicsEngine.TrajectoryTracker.estimateExitTimeNanos(
                    leadDistancePx,
                    itemExtentPx,
                    viewportExtentPx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    null);
        }
        final AnimatorOracleBridge bridge = borrowStaticOracle(oracle);
        try {
            return ScrollPhysicsEngine.TrajectoryTracker.estimateExitTimeNanos(
                    leadDistancePx,
                    itemExtentPx,
                    viewportExtentPx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    bridge);
        } finally {
            bridge.mAnimator = null;
        }
    }

    static long estimateExitTimeNanos(
            final double leadDistancePx,
            final int itemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final ScrollAnimator oracle,
            final double baseOffset,
            final double signedSpan) {
        if (oracle == null) {
            return ScrollPhysicsEngine.TrajectoryTracker.estimateExitTimeNanos(
                    leadDistancePx,
                    itemExtentPx,
                    viewportExtentPx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    null,
                    baseOffset,
                    signedSpan);
        }
        final AnimatorOracleBridge bridge = borrowStaticOracle(oracle);
        try {
            return ScrollPhysicsEngine.TrajectoryTracker.estimateExitTimeNanos(
                    leadDistancePx,
                    itemExtentPx,
                    viewportExtentPx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    bridge,
                    baseOffset,
                    signedSpan);
        } finally {
            bridge.mAnimator = null;
        }
    }

    static boolean isUncatchable(
            final long enterNanos,
            final long exitNanos,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final double currentSpeedPxPerSec,
            final int viewportExtentPx,
            final boolean inLandingZone) {
        return ScrollPhysicsEngine.TrajectoryTracker.isUncatchable(
                enterNanos,
                exitNanos,
                totalPrepNanos,
                uiPrepNanos,
                currentSpeedPxPerSec,
                viewportExtentPx,
                inLandingZone);
    }

    void beginPlan() {
        mTracker.beginPlan();
    }

    boolean offerCandidate(
            final int position,
            final long enterNanos,
            final long exitNanos,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos,
            final double currentSpeedPxPerSec,
            final int viewportExtentPx,
            final long remainingDurationNanos,
            final boolean inLandingZone,
            final boolean inDisplayRange,
            final boolean inPreloadRange) {
        return mTracker.offerCandidate(
                position,
                enterNanos,
                exitNanos,
                totalPrepNanos,
                uiPrepNanos,
                frameIntervalNanos,
                currentSpeedPxPerSec,
                viewportExtentPx,
                remainingDurationNanos,
                inLandingZone,
                inDisplayRange,
                inPreloadRange);
    }

    static int computeStepsAhead(
            final int position,
            final int visFirst,
            final int visLast,
            final boolean forward,
            final boolean circular,
            final int itemCount) {
        return ScrollPhysicsEngine.TrajectoryTracker.computeStepsAhead(
                position, visFirst, visLast, forward, circular, itemCount);
    }

    int planSettlingCandidates(
            final WorkingRangeSnapshot snapshot,
            final int leadingEdgeRemainingPx,
            final int averageItemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final double currentSpeedPxPerSec,
            final ScrollAnimator oracle,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos) {
        return planSettlingCandidates(
                snapshot,
                leadingEdgeRemainingPx,
                averageItemExtentPx,
                viewportExtentPx,
                nowNanos,
                totalRemainingPx,
                remainingDurationNanos,
                currentSpeedPxPerSec,
                oracle,
                totalPrepNanos,
                uiPrepNanos,
                frameIntervalNanos,
                false,
                0);
    }

    int planSettlingCandidates(
            final WorkingRangeSnapshot snapshot,
            final int leadingEdgeRemainingPx,
            final int averageItemExtentPx,
            final int viewportExtentPx,
            final long nowNanos,
            final double totalRemainingPx,
            final long remainingDurationNanos,
            final double currentSpeedPxPerSec,
            final ScrollAnimator oracle,
            final long totalPrepNanos,
            final long uiPrepNanos,
            final long frameIntervalNanos,
            final boolean circular,
            final int itemCount) {
        if (snapshot == null || snapshot.isEmpty() || averageItemExtentPx <= 0) {
            mTracker.beginPlan();
            return 0;
        }
        final ScrollPhysicsEngine.TrajectoryOracle bridged;
        if (oracle != null) {
            mInstanceOracle.mAnimator = oracle;
            bridged = mInstanceOracle;
        } else {
            bridged = null;
        }
        try {
            return mTracker.planSettlingCandidates(
                    snapshot.getVisibleFirst(),
                    snapshot.getVisibleLast(),
                    snapshot.getLandingFirst(),
                    snapshot.getLandingLast(),
                    snapshot.getDisplayFirst(),
                    snapshot.getDisplayLast(),
                    snapshot.getPreloadFirst(),
                    snapshot.getPreloadLast(),
                    snapshot.getScrollDirection(),
                    leadingEdgeRemainingPx,
                    averageItemExtentPx,
                    viewportExtentPx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    currentSpeedPxPerSec,
                    bridged,
                    totalPrepNanos,
                    uiPrepNanos,
                    frameIntervalNanos,
                    circular,
                    itemCount);
        } finally {
            mInstanceOracle.mAnimator = null;
        }
    }

    boolean isFullAtOrAboveTier(final int maxTier) {
        return mTracker.isFullAtOrAboveTier(maxTier);
    }

    long worstCandidateEnterNanos() {
        return mTracker.worstCandidateEnterNanos();
    }

    int candidateCount() {
        return mTracker.candidateCount();
    }

    int candidatePosition(final int index) {
        return mTracker.candidatePosition(index);
    }

    int candidateTier(final int index) {
        return mTracker.candidateTier(index);
    }

    long candidateEnterNanos(final int index) {
        return mTracker.candidateEnterNanos(index);
    }

    boolean isCandidateWorkerOnly(final int index) {
        return mTracker.isCandidateWorkerOnly(index);
    }

    static long safeAddNanos(final long base, final long delta) {
        return ScrollPhysicsEngine.TrajectoryTracker.safeAddNanos(base, delta);
    }
}
