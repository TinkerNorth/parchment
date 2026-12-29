// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;

/**
 * Pure-JVM nanosecond double-precision scroll physics, snap alignment, spline impact-velocity, and
 * trajectory prediction engine with zero steady-state heap allocations.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class ScrollPhysicsEngine {

    /** Physics mode constant when idle. */
    public static final int MODE_IDLE = 0;

    /** Physics mode constant for quadratic deceleration. */
    public static final int MODE_DECELERATE = 1;

    /** Physics mode constant for constant-velocity linear seek. */
    public static final int MODE_LINEAR = 2;

    /** Physics mode constant for AOSP cubic-spline fling. */
    public static final int MODE_SPLINE_FLING = 3;

    /** Physics mode constant for critically-damped harmonic spring. */
    public static final int MODE_CRITICAL_SPRING = 4;

    /** Critically-damped spring position settle epsilon in pixels. */
    public static final double SPRING_POSITION_EPSILON = 0.5;

    /** Critically-damped spring velocity settle epsilon in px/s. */
    public static final double SPRING_VELOCITY_EPSILON = 10.0;

    /** Maximum spring settle duration cap in seconds. */
    public static final double MAX_SPRING_SECONDS = 2.5;

    /** Minimum angular frequency (rad/s) selected by {@link #chooseSnapOmega}. */
    public static final double MIN_SNAP_OMEGA = 10.0;

    /** Default upper angular frequency (rad/s) selected by {@link #chooseSnapOmega}. */
    public static final double MAX_SNAP_OMEGA = 22.0;

    /** High-speed upper angular frequency (rad/s) selected to prevent same-direction overshoot. */
    public static final double MAX_HIGH_SPEED_SNAP_OMEGA = 1_000.0;

    /** Read-only trajectory oracle supplying position and velocity at arbitrary timestamps. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface TrajectoryOracle {
        /**
         * Predicts offset in pixels at {@code timeNanos} without mutating oracle state.
         *
         * @param timeNanos monotonic timestamp in nanoseconds
         * @return predicted scroll offset in pixels
         */
        double predictOffsetAtNanos(long timeNanos);

        /**
         * Predicts signed velocity in px/s at {@code timeNanos} without mutating oracle state.
         *
         * @param timeNanos monotonic timestamp in nanoseconds
         * @return predicted signed velocity in px/s
         */
        double predictVelocityAtNanos(long timeNanos);
    }

    /**
     * Pure-JVM dual-mode scroll trajectory tracker combining a 3-state Kalman filter with a 4-tier
     * settling candidate planner.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class TrajectoryTracker {
        /** Maximum capacity of the fixed-array 4-tier candidate priority buffer. */
        public static final int MAX_CANDIDATES = TrajectoryPlannerKernel.MAX_CANDIDATES;

        /** Priority tier for urgent catchable items entering within the urgent frame horizon. */
        public static final int TIER_URGENT = TrajectoryPlannerKernel.TIER_URGENT;

        /** Priority tier for items inside the predicted landing zone. */
        public static final int TIER_LANDING = TrajectoryPlannerKernel.TIER_LANDING;

        /** Priority tier for items inside the active display window. */
        public static final int TIER_DISPLAY = TrajectoryPlannerKernel.TIER_DISPLAY;

        /** Priority tier for worker-only speculative preload items. */
        public static final int TIER_PRELOAD = TrajectoryPlannerKernel.TIER_PRELOAD;

        private final TrajectoryKalmanKernel mKalman;
        private final TrajectoryPlannerKernel mPlanner = new TrajectoryPlannerKernel();

        /**
         * Creates a trajectory tracker with the supplied reversal hysteresis threshold.
         *
         * @param hysteresisThresholdPx minimum opposite displacement in pixels before reversal
         */
        public TrajectoryTracker(final int hysteresisThresholdPx) {
            mKalman = new TrajectoryKalmanKernel(hysteresisThresholdPx);
        }

        /**
         * Computes the default reversal hysteresis threshold from touch slop and display density.
         *
         * @param touchSlopPx scaled touch slop in pixels
         * @param density display density scale factor
         * @return positive hysteresis threshold in pixels
         */
        public static int defaultHysteresisThresholdPx(final int touchSlopPx, final float density) {
            return TrajectoryKalmanKernel.defaultHysteresisThresholdPx(touchSlopPx, density);
        }

        /**
         * Returns the configured reversal hysteresis threshold in pixels.
         *
         * @return positive hysteresis threshold in pixels
         */
        public int hysteresisThresholdPx() {
            return mKalman.hysteresisThresholdPx();
        }

        /** Resets Kalman kinematics, reversal hysteresis, and planned candidates. */
        public void reset() {
            mKalman.reset();
            mPlanner.beginPlan();
        }

        /**
         * Incorporates one touch-drag displacement sample into the Kalman filter.
         *
         * @param displacementPx signed drag displacement in pixels
         * @param nowNanos monotonic timestamp in nanoseconds
         */
        public void observeDrag(final double displacementPx, final long nowNanos) {
            mKalman.observeDrag(displacementPx, nowNanos);
        }

        /**
         * Predicts signed drag displacement over {@code horizonSeconds}.
         *
         * @param horizonSeconds prediction horizon in seconds
         * @return predicted signed displacement in pixels
         */
        public double predictDragDisplacement(final double horizonSeconds) {
            return mKalman.predictDragDisplacement(horizonSeconds);
        }

        /**
         * Returns the confirmed drag direction ({@code -1}, {@code 0}, or {@code +1}).
         *
         * @return confirmed direction sign
         */
        public int confirmedDirection() {
            return mKalman.confirmedDirection();
        }

        /**
         * Returns the rounded opposite-direction accumulation in pixels.
         *
         * @return opposite displacement accumulation in pixels
         */
        public int oppositeAccumPx() {
            return mKalman.oppositeAccumPx();
        }

        /**
         * Returns the consecutive opposite-direction frame count.
         *
         * @return consecutive opposite frame count
         */
        public int consecutiveOppositeFrames() {
            return mKalman.consecutiveOppositeFrames();
        }

        /**
         * Returns whether the most recent sample triggered a confirmed direction reversal.
         *
         * @return {@code true} if reversal triggered on the last sample
         */
        public boolean shouldCancelOnReversal() {
            return mKalman.shouldCancelOnReversal();
        }

        /**
         * Consumes and clears the sticky pending reversal flag.
         *
         * @return {@code true} if a reversal was pending
         */
        public boolean consumePendingReversal() {
            return mKalman.consumePendingReversal();
        }

        /**
         * Returns the filtered drag position estimate in pixels.
         *
         * @return estimated position in pixels
         */
        public double estimatedPositionPx() {
            return mKalman.estimatedPositionPx();
        }

        /**
         * Returns the filtered velocity estimate in px/s.
         *
         * @return estimated velocity in px/s
         */
        public double estimatedVelocityPxPerSec() {
            return mKalman.estimatedVelocityPxPerSec();
        }

        /**
         * Returns the filtered acceleration estimate in px/s^2.
         *
         * @return estimated acceleration in px/s^2
         */
        public double estimatedAccelerationPxPerSecSq() {
            return mKalman.estimatedAccelerationPxPerSecSq();
        }

        /**
         * Returns the active drag velocity estimate in px/s, or {@code 0.0} before sampling.
         *
         * @return drag velocity in px/s
         */
        public double dragVelocityPxPerSec() {
            return mKalman.dragVelocityPxPerSec();
        }

        /**
         * Returns the active drag acceleration estimate in px/s^2, or {@code 0.0} before sampling.
         *
         * @return drag acceleration in px/s^2
         */
        public double dragAccelerationPxPerSecSq() {
            return mKalman.dragAccelerationPxPerSecSq();
        }

        /**
         * Returns whether at least one drag sample has been recorded.
         *
         * @return {@code true} when sampled
         */
        public boolean hasDragSample() {
            return mKalman.hasDragSample();
        }

        /**
         * Returns whether at least two same-direction drag samples have been recorded.
         *
         * @return {@code true} when drag is sustained
         */
        public boolean hasSustainedDrag() {
            return mKalman.hasSustainedDrag();
        }

        /**
         * Estimates nanoseconds until {@code oracle} advances by {@code leadDistancePx}.
         *
         * @param leadDistancePx target distance in pixels
         * @param nowNanos current monotonic timestamp in nanoseconds
         * @param totalRemainingPx total remaining settling distance in pixels
         * @param remainingDurationNanos remaining settling duration in nanoseconds
         * @param oracle read-only curve oracle
         * @return estimated entry time delta in nanoseconds, or {@link Long#MAX_VALUE}
         */
        public static long estimateEntryTimeNanos(
                final double leadDistancePx,
                final long nowNanos,
                final double totalRemainingPx,
                final long remainingDurationNanos,
                @Nullable final TrajectoryOracle oracle) {
            return TrajectoryPlannerKernel.estimateEntryTimeNanos(
                    leadDistancePx, nowNanos, totalRemainingPx, remainingDurationNanos, oracle);
        }

        /**
         * Hoisted-endpoint overload of {@link #estimateEntryTimeNanos(double, long, double, long,
         * TrajectoryOracle)}.
         *
         * @param leadDistancePx target distance in pixels
         * @param nowNanos current monotonic timestamp in nanoseconds
         * @param totalRemainingPx total remaining settling distance in pixels
         * @param remainingDurationNanos remaining settling duration in nanoseconds
         * @param oracle read-only curve oracle
         * @param baseOffset precomputed offset at {@code nowNanos}
         * @param signedSpan precomputed signed offset span across {@code remainingDurationNanos}
         * @return estimated entry time delta in nanoseconds, or {@link Long#MAX_VALUE}
         */
        public static long estimateEntryTimeNanos(
                final double leadDistancePx,
                final long nowNanos,
                final double totalRemainingPx,
                final long remainingDurationNanos,
                @Nullable final TrajectoryOracle oracle,
                final double baseOffset,
                final double signedSpan) {
            return TrajectoryPlannerKernel.estimateEntryTimeNanos(
                    leadDistancePx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    oracle,
                    baseOffset,
                    signedSpan);
        }

        /**
         * Estimates nanoseconds until an item finishes crossing the viewport.
         *
         * @param leadDistancePx leading distance in pixels
         * @param itemExtentPx average item extent in pixels
         * @param viewportExtentPx viewport extent in pixels
         * @param nowNanos current monotonic timestamp in nanoseconds
         * @param totalRemainingPx total remaining settling distance in pixels
         * @param remainingDurationNanos remaining settling duration in nanoseconds
         * @param oracle read-only curve oracle
         * @return estimated exit time delta in nanoseconds, or {@link Long#MAX_VALUE}
         */
        public static long estimateExitTimeNanos(
                final double leadDistancePx,
                final int itemExtentPx,
                final int viewportExtentPx,
                final long nowNanos,
                final double totalRemainingPx,
                final long remainingDurationNanos,
                @Nullable final TrajectoryOracle oracle) {
            return TrajectoryPlannerKernel.estimateExitTimeNanos(
                    leadDistancePx,
                    itemExtentPx,
                    viewportExtentPx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    oracle);
        }

        /**
         * Hoisted-endpoint overload of {@link #estimateExitTimeNanos(double, int, int, long,
         * double, long, TrajectoryOracle)}.
         *
         * @param leadDistancePx leading distance in pixels
         * @param itemExtentPx average item extent in pixels
         * @param viewportExtentPx viewport extent in pixels
         * @param nowNanos current monotonic timestamp in nanoseconds
         * @param totalRemainingPx total remaining settling distance in pixels
         * @param remainingDurationNanos remaining settling duration in nanoseconds
         * @param oracle read-only curve oracle
         * @param baseOffset precomputed offset at {@code nowNanos}
         * @param signedSpan precomputed signed offset span across {@code remainingDurationNanos}
         * @return estimated exit time delta in nanoseconds, or {@link Long#MAX_VALUE}
         */
        public static long estimateExitTimeNanos(
                final double leadDistancePx,
                final int itemExtentPx,
                final int viewportExtentPx,
                final long nowNanos,
                final double totalRemainingPx,
                final long remainingDurationNanos,
                @Nullable final TrajectoryOracle oracle,
                final double baseOffset,
                final double signedSpan) {
            return TrajectoryPlannerKernel.estimateExitTimeNanos(
                    leadDistancePx,
                    itemExtentPx,
                    viewportExtentPx,
                    nowNanos,
                    totalRemainingPx,
                    remainingDurationNanos,
                    oracle,
                    baseOffset,
                    signedSpan);
        }

        /**
         * Determines whether a speculative item will blur past uncatchably and should be skipped.
         *
         * @param enterNanos estimated entry time in nanoseconds
         * @param exitNanos estimated exit time in nanoseconds
         * @param totalPrepNanos total preparation cost in nanoseconds
         * @param uiPrepNanos UI-thread preparation cost in nanoseconds
         * @param currentSpeedPxPerSec signed scroll speed in px/s
         * @param viewportExtentPx viewport extent in pixels
         * @param inLandingZone {@code true} if the item lies inside the settling landing zone
         * @return {@code true} if the item should be skipped
         */
        public static boolean isUncatchable(
                final long enterNanos,
                final long exitNanos,
                final long totalPrepNanos,
                final long uiPrepNanos,
                final double currentSpeedPxPerSec,
                final int viewportExtentPx,
                final boolean inLandingZone) {
            return TrajectoryPlannerKernel.isUncatchable(
                    enterNanos,
                    exitNanos,
                    totalPrepNanos,
                    uiPrepNanos,
                    currentSpeedPxPerSec,
                    viewportExtentPx,
                    inLandingZone);
        }

        /**
         * Computes non-negative item steps ahead of the visible window along the active scroll
         * direction, or {@code -1} if visible or behind.
         *
         * @param position candidate adapter position
         * @param visFirst first visible position
         * @param visLast last visible position
         * @param forward {@code true} when scrolling toward higher positions
         * @param circular {@code true} for wraparound collections
         * @param itemCount total adapter item count
         * @return nonnegative step count ahead, or {@code -1}
         */
        public static int computeStepsAhead(
                final int position,
                final int visFirst,
                final int visLast,
                final boolean forward,
                final boolean circular,
                final int itemCount) {
            return TrajectoryPlannerKernel.computeStepsAhead(
                    position, visFirst, visLast, forward, circular, itemCount);
        }

        /**
         * Saturating nanosecond addition preventing signed 64-bit overflow.
         *
         * @param base base timestamp in nanoseconds
         * @param delta signed delta in nanoseconds
         * @return saturated sum
         */
        public static long safeAddNanos(final long base, final long delta) {
            return TrajectoryPlannerKernel.safeAddNanos(base, delta);
        }

        /** Clears the fixed-array candidate priority buffer with zero allocation. */
        public void beginPlan() {
            mPlanner.beginPlan();
        }

        /**
         * Classifies, filters, deduplicates, and inserts a candidate into the 4-tier buffer.
         *
         * @param position adapter item position
         * @param enterNanos estimated entry time delta in nanoseconds
         * @param exitNanos estimated exit time delta in nanoseconds
         * @param totalPrepNanos total prep cost in nanoseconds
         * @param uiPrepNanos UI-thread prep cost in nanoseconds
         * @param frameIntervalNanos display frame interval in nanoseconds
         * @param currentSpeedPxPerSec signed scroll velocity in px/s
         * @param viewportExtentPx viewport extent in pixels
         * @param remainingDurationNanos remaining settling duration in nanoseconds
         * @param inLandingZone {@code true} if inside landing zone
         * @param inDisplayRange {@code true} if inside display range
         * @param inPreloadRange {@code true} if inside preload range
         * @return {@code true} if present in the candidate buffer after this call
         */
        public boolean offerCandidate(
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
            return mPlanner.offerCandidate(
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

        /**
         * Populates the 4-tier candidate priority plan for a settling scroll with zero allocations.
         *
         * @param visFirst first visible position
         * @param visLast last visible position
         * @param landFirst first landing-zone position, or {@code -1}
         * @param landLast last landing-zone position, or {@code -1}
         * @param dispFirst first display-range position, or {@code -1}
         * @param dispLast last display-range position, or {@code -1}
         * @param preFirst first preload-range position, or {@code -1}
         * @param preLast last preload-range position, or {@code -1}
         * @param scrollDirection scroll direction sign ({@code >= 0} forward, {@code < 0} backward)
         * @param leadingEdgeRemainingPx leading item overflow distance in pixels
         * @param averageItemExtentPx average item extent in pixels
         * @param viewportExtentPx viewport extent in pixels
         * @param nowNanos current monotonic timestamp in nanoseconds
         * @param totalRemainingPx total remaining settling distance in pixels
         * @param remainingDurationNanos remaining settling duration in nanoseconds
         * @param currentSpeedPxPerSec signed scroll velocity in px/s
         * @param oracle read-only physics oracle
         * @param totalPrepNanos total prep cost in nanoseconds
         * @param uiPrepNanos UI-thread prep cost in nanoseconds
         * @param frameIntervalNanos frame interval in nanoseconds
         * @param circular {@code true} for wraparound collections
         * @param itemCount total adapter item count
         * @return number of planned candidates
         */
        public int planSettlingCandidates(
                final int visFirst,
                final int visLast,
                final int landFirst,
                final int landLast,
                final int dispFirst,
                final int dispLast,
                final int preFirst,
                final int preLast,
                final int scrollDirection,
                final int leadingEdgeRemainingPx,
                final int averageItemExtentPx,
                final int viewportExtentPx,
                final long nowNanos,
                final double totalRemainingPx,
                final long remainingDurationNanos,
                final double currentSpeedPxPerSec,
                @Nullable final TrajectoryOracle oracle,
                final long totalPrepNanos,
                final long uiPrepNanos,
                final long frameIntervalNanos,
                final boolean circular,
                final int itemCount) {
            return mPlanner.planSettlingCandidates(
                    visFirst,
                    visLast,
                    landFirst,
                    landLast,
                    dispFirst,
                    dispLast,
                    preFirst,
                    preLast,
                    scrollDirection,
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
                    circular,
                    itemCount);
        }

        /**
         * Returns whether the candidate buffer is full at or above {@code maxTier}.
         *
         * @param maxTier inclusive maximum tier ordinal
         * @return {@code true} when saturated
         */
        public boolean isFullAtOrAboveTier(final int maxTier) {
            return mPlanner.isFullAtOrAboveTier(maxTier);
        }

        /**
         * Returns the entry timestamp of the lowest-priority candidate, or {@link Long#MAX_VALUE}.
         *
         * @return worst candidate entry delta in nanoseconds
         */
        public long worstCandidateEnterNanos() {
            return mPlanner.worstCandidateEnterNanos();
        }

        /**
         * Returns the number of candidates currently in the priority buffer.
         *
         * @return candidate count in {@code [0, MAX_CANDIDATES]}
         */
        public int candidateCount() {
            return mPlanner.candidateCount();
        }

        /**
         * Returns the adapter position of candidate {@code index}.
         *
         * @param index candidate slot index
         * @return adapter position
         */
        public int candidatePosition(final int index) {
            return mPlanner.candidatePosition(index);
        }

        /**
         * Returns the priority tier of candidate {@code index}.
         *
         * @param index candidate slot index
         * @return tier constant
         */
        public int candidateTier(final int index) {
            return mPlanner.candidateTier(index);
        }

        /**
         * Returns the estimated entry time delta of candidate {@code index}.
         *
         * @param index candidate slot index
         * @return entry time delta in nanoseconds
         */
        public long candidateEnterNanos(final int index) {
            return mPlanner.candidateEnterNanos(index);
        }

        /**
         * Returns whether candidate {@code index} is restricted to background worker preparation.
         *
         * @param index candidate slot index
         * @return {@code true} when worker-only
         */
        public boolean isCandidateWorkerOnly(final int index) {
            return mPlanner.isCandidateWorkerOnly(index);
        }
    }

    private final ScrollPhysicsKernel mKernel = new ScrollPhysicsKernel();

    /** Creates an idle scroll physics engine instance. */
    public ScrollPhysicsEngine() {}

    /**
     * Returns the precomputed AOSP spline position table entry at {@code index} in {@code [0,
     * 100]}.
     *
     * @param index sample table index in {@code [0, 100]}
     * @return normalized spline distance sample in {@code [0, 1]}
     */
    public static float splinePositionSample(final int index) {
        return ScrollPhysicsKernel.splinePositionSample(index);
    }

    /**
     * Computes the reading-line aligned start offset for a cell inside {@code viewportExtent}.
     *
     * @param viewportFraction viewport anchor fraction in {@code [0, 1]}
     * @param cellFraction cell anchor fraction in {@code [0, 1]}
     * @param offsetPx additional pixel offset
     * @param viewportExtent viewport size in pixels
     * @param itemExtent item extent in pixels
     * @return clamped aligned start pixel offset
     */
    public static long alignedStart(
            final double viewportFraction,
            final double cellFraction,
            final int offsetPx,
            final int viewportExtent,
            final long itemExtent) {
        return ScrollPhysicsKernel.alignedStart(
                viewportFraction, cellFraction, offsetPx, viewportExtent, itemExtent);
    }

    /**
     * Computes the AOSP spline impact velocity remaining after traveling {@code traveledDistancePx}
     * out of {@code totalFlingDistancePx}.
     *
     * @param initialVelocityPxPerSec signed initial fling velocity in px/s
     * @param traveledDistancePx nonnegative distance traveled before hitting a boundary
     * @param totalFlingDistancePx positive total natural fling distance in pixels
     * @return remaining signed impact velocity in px/s
     */
    public static double splineImpactVelocity(
            final double initialVelocityPxPerSec,
            final double traveledDistancePx,
            final double totalFlingDistancePx) {
        return ScrollPhysicsKernel.splineImpactVelocity(
                initialVelocityPxPerSec, traveledDistancePx, totalFlingDistancePx);
    }

    /**
     * Picks a critically-damped angular frequency targeting crisp settle times without target
     * overshoot or velocity amplification on same-direction snaps.
     *
     * @param distancePx signed snap travel distance in pixels
     * @param initialVelocityPxPerSec signed initial velocity in px/s
     * @param densityDpi display density in DPI
     * @return positive angular frequency in rad/s
     */
    public static double chooseSnapOmega(
            final double distancePx, final double initialVelocityPxPerSec, final float densityDpi) {
        return ScrollPhysicsKernel.chooseSnapOmega(distancePx, initialVelocityPxPerSec, densityDpi);
    }

    /**
     * Starts a quadratic deceleration animation.
     *
     * @param distance signed travel distance in pixels
     * @param durationNanos animation duration in nanoseconds
     * @param startNanos monotonic start timestamp in nanoseconds
     */
    public void startDecelerate(
            final double distance, final long durationNanos, final long startNanos) {
        mKernel.startDecelerate(distance, durationNanos, startNanos);
    }

    /**
     * Starts a constant-velocity linear animation.
     *
     * @param distance signed travel distance in pixels
     * @param durationNanos animation duration in nanoseconds
     * @param startNanos monotonic start timestamp in nanoseconds
     */
    public void startLinear(
            final double distance, final long durationNanos, final long startNanos) {
        mKernel.startLinear(distance, durationNanos, startNanos);
    }

    /**
     * Starts an AOSP cubic-spline fling animation.
     *
     * @param initialVelocityPxPerSec signed initial fling velocity in px/s
     * @param friction positive scroll friction coefficient
     * @param densityDpi positive display density in DPI
     * @param startNanos monotonic start timestamp in nanoseconds
     */
    public void startFling(
            final double initialVelocityPxPerSec,
            final double friction,
            final float densityDpi,
            final long startNanos) {
        mKernel.startFling(initialVelocityPxPerSec, friction, densityDpi, startNanos);
    }

    /**
     * Starts a critically-damped harmonic spring animation.
     *
     * @param startOffset starting offset in pixels
     * @param targetOffset resting target offset in pixels
     * @param initialVelocityPxPerSec signed initial velocity in px/s
     * @param angularFrequencyRadPerSec positive angular frequency in rad/s
     * @param startNanos monotonic start timestamp in nanoseconds
     */
    public void startCriticalSpring(
            final double startOffset,
            final double targetOffset,
            final double initialVelocityPxPerSec,
            final double angularFrequencyRadPerSec,
            final long startNanos) {
        mKernel.startCriticalSpring(
                startOffset,
                targetOffset,
                initialVelocityPxPerSec,
                angularFrequencyRadPerSec,
                startNanos);
    }

    /**
     * Retargets the final offset of the active animation.
     *
     * @param newFinalOffset updated target offset in pixels
     */
    public void setFinalOffset(final double newFinalOffset) {
        mKernel.setFinalOffset(newFinalOffset);
    }

    /**
     * Advances the active simulation to {@code nowNanos}.
     *
     * @param nowNanos monotonic frame timestamp in nanoseconds
     * @return {@code true} if the animation advanced, {@code false} if already finished
     */
    public boolean step(final long nowNanos) {
        return mKernel.step(nowNanos);
    }

    /**
     * Pure read-only position query at {@code timeNanos} with zero state mutation.
     *
     * @param timeNanos monotonic timestamp in nanoseconds
     * @return predicted offset in pixels
     */
    public double positionAtNanos(final long timeNanos) {
        return mKernel.positionAtNanos(timeNanos);
    }

    /**
     * Pure read-only signed velocity query in px/s at {@code timeNanos} with zero mutation.
     *
     * @param timeNanos monotonic timestamp in nanoseconds
     * @return predicted signed velocity in px/s
     */
    public double velocityAtNanos(final long timeNanos) {
        return mKernel.velocityAtNanos(timeNanos);
    }

    /**
     * Returns the current physics mode constant ({@code MODE_*}).
     *
     * @return mode constant
     */
    public int mode() {
        return mKernel.mMode;
    }

    /**
     * Returns the monotonic start timestamp in nanoseconds.
     *
     * @return start timestamp in nanoseconds
     */
    public long startNanos() {
        return mKernel.mStartNanos;
    }

    /**
     * Returns the current simulated offset in pixels.
     *
     * @return current offset in pixels
     */
    public double currentOffset() {
        return mKernel.mCurrentOffset;
    }

    /**
     * Returns the rounded integer current offset in pixels.
     *
     * @return rounded integer offset
     */
    public int currentOffsetInt() {
        return mKernel.currentOffsetInt();
    }

    /**
     * Returns the subpixel residual {@code currentOffset() - currentOffsetInt()}, or {@code 0f}
     * when finished.
     *
     * @return subpixel residual in pixels
     */
    public float subpixelResidual() {
        return mKernel.subpixelResidual();
    }

    /**
     * Returns the current signed velocity in px/s.
     *
     * @return current velocity in px/s
     */
    public double currentVelocity() {
        return mKernel.mCurrentVelocity;
    }

    /**
     * Returns the target final offset in pixels.
     *
     * @return target offset in pixels
     */
    public double targetOffset() {
        return mKernel.mTargetOffset;
    }

    /**
     * Returns the rounded integer target offset in pixels.
     *
     * @return rounded target offset
     */
    public int targetOffsetInt() {
        return mKernel.targetOffsetInt();
    }

    /**
     * Returns the ceiling animation duration in milliseconds.
     *
     * @return duration in milliseconds
     */
    public int durationMillis() {
        return mKernel.durationMillis();
    }

    /**
     * Returns the animation duration in nanoseconds.
     *
     * @return duration in nanoseconds
     */
    public long durationNanos() {
        return mKernel.mDurationNanos;
    }

    /**
     * Returns whether the active animation has completed.
     *
     * @return {@code true} when finished
     */
    public boolean isFinished() {
        return mKernel.mFinished;
    }

    /**
     * Forces the finished flag of the active animation.
     *
     * @param finished {@code true} to mark finished and zero velocity, {@code false} to resume if
     *     non-idle
     */
    public void forceFinished(final boolean finished) {
        mKernel.forceFinished(finished);
    }
}
