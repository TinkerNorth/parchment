// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class ScrollTrajectoryPredictorTest {

    private static final long BASE_TIME_NANOS = 10_000_000_000L;
    private static final long FRAME_60HZ_NANOS = 16_666_667L;
    private static final long FRAME_120HZ_NANOS = 8_333_333L;
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    private static final class MutableClock implements ScrollAnimator.FrameClock {
        long mNowNanos = BASE_TIME_NANOS;

        @Override
        public long nowNanos() {
            return mNowNanos;
        }
    }

    @Test
    public void kalmanFilter_tracksConstantVelocityDragAccuratelyAndBoundsHorizon() {
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        final double trueVelocityPxPerSec = 1200.0;
        long now = BASE_TIME_NANOS;
        for (int frame = 0; frame < 15; frame++) {
            final int stepPx =
                    (int) Math.round(trueVelocityPxPerSec * (FRAME_60HZ_NANOS / NANOS_PER_SECOND));
            predictor.observeDrag(stepPx, now);
            now += FRAME_60HZ_NANOS;
        }

        assertThat(predictor.hasDragSample()).isTrue();
        assertThat(predictor.estimatedVelocityPxPerSec())
                .isCloseTo(trueVelocityPxPerSec, within(50.0));
        assertThat(Math.abs(predictor.estimatedAccelerationPxPerSecSq())).isLessThan(400.0);

        final double pred200ms = predictor.predictDragDisplacement(0.20);
        assertThat(pred200ms).isCloseTo(240.0, within(20.0));

        // Horizon beyond 0.35s must clamp to 0.35s.
        final double pred350ms = predictor.predictDragDisplacement(0.35);
        final double pred1000ms = predictor.predictDragDisplacement(1.00);
        assertThat(pred1000ms).isEqualTo(pred350ms);
        assertThat(pred350ms).isCloseTo(420.0, within(30.0));

        // Non-positive and non-finite horizons return 0.
        assertThat(predictor.predictDragDisplacement(0.0)).isZero();
        assertThat(predictor.predictDragDisplacement(-0.1)).isZero();
        assertThat(predictor.predictDragDisplacement(Double.NaN)).isZero();
        assertThat(predictor.predictDragDisplacement(Double.POSITIVE_INFINITY)).isZero();
    }

    @Test
    public void kalmanFilter_tracksAcceleratingAndDeceleratingDragWithoutReverseSnapback() {
        // Accelerating forward drag: v(t) increases from 400 px/s at +3600 px/s^2.
        final ScrollTrajectoryPredictor accelPredictor = new ScrollTrajectoryPredictor(16);
        long now = BASE_TIME_NANOS;
        double prevPos = 0.0;
        for (int frame = 0; frame < 14; frame++) {
            final double t = frame * (FRAME_60HZ_NANOS / NANOS_PER_SECOND);
            final double exactPos = 400.0 * t + 0.5 * 3600.0 * t * t;
            final int stepPx = (int) Math.round(exactPos - prevPos);
            prevPos += stepPx;
            accelPredictor.observeDrag(stepPx, now);
            now += FRAME_60HZ_NANOS;
        }
        assertThat(accelPredictor.estimatedVelocityPxPerSec()).isGreaterThan(900.0);
        assertThat(accelPredictor.estimatedAccelerationPxPerSecSq()).isPositive();
        final double linearEstimate = accelPredictor.estimatedVelocityPxPerSec() * 0.20;
        assertThat(accelPredictor.predictDragDisplacement(0.20)).isGreaterThan(linearEstimate);

        // Strongly decelerating drag: velocity positive, acceleration strongly negative.
        // Prediction over 0.35s MUST truncate at t_stop = -v/a and NEVER predict reverse snapback.
        final ScrollTrajectoryPredictor decelPredictor = new ScrollTrajectoryPredictor(16);
        now = BASE_TIME_NANOS;
        prevPos = 0.0;
        final double v0 = 2400.0;
        final double decel = -9000.0;
        for (int frame = 0; frame < 12; frame++) {
            final double t = frame * (FRAME_60HZ_NANOS / NANOS_PER_SECOND);
            final double exactPos = v0 * t + 0.5 * decel * t * t;
            final int stepPx = (int) Math.round(exactPos - prevPos);
            prevPos += stepPx;
            decelPredictor.observeDrag(stepPx, now);
            now += FRAME_60HZ_NANOS;
        }
        assertThat(decelPredictor.estimatedVelocityPxPerSec()).isPositive();
        assertThat(decelPredictor.estimatedAccelerationPxPerSecSq()).isNegative();

        final double v = decelPredictor.estimatedVelocityPxPerSec();
        final double a = decelPredictor.estimatedAccelerationPxPerSecSq();
        final double tStop = -v / a;
        assertThat(tStop).isLessThan(ScrollTrajectoryPredictor.MAX_DRAG_HORIZON_SECONDS);

        final double predictedAtMaxHorizon = decelPredictor.predictDragDisplacement(0.35);
        final double expectedPeak = -(v * v) / (2.0 * a);
        assertThat(predictedAtMaxHorizon).isPositive();
        assertThat(predictedAtMaxHorizon).isCloseTo(expectedPeak, within(1e-6));
        // Displacement must remain monotone non-decreasing up to tStop and flat afterwards.
        assertThat(decelPredictor.predictDragDisplacement(tStop * 0.5))
                .isLessThan(predictedAtMaxHorizon);
        assertThat(decelPredictor.predictDragDisplacement(tStop))
                .isCloseTo(predictedAtMaxHorizon, within(1e-6));
    }

    @Test
    public void kalmanFilter_handlesNegativeDragLargeGapResetAndTinyDtClamp() {
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        long now = BASE_TIME_NANOS;
        for (int frame = 0; frame < 8; frame++) {
            predictor.observeDrag(-15, now);
            now += FRAME_120HZ_NANOS;
        }
        assertThat(predictor.estimatedVelocityPxPerSec()).isNegative();
        assertThat(predictor.predictDragDisplacement(0.15)).isNegative();

        // Large gap (> 100 ms) resets kinematics cleanly to 0 velocity/acceleration.
        now += 150_000_000L;
        predictor.observeDrag(-10, now);
        assertThat(predictor.estimatedVelocityPxPerSec()).isZero();
        assertThat(predictor.estimatedAccelerationPxPerSecSq()).isZero();

        // Sub-0.1ms dt clamps to MIN_DT_NANOS without NaN/Infinity.
        predictor.observeDrag(-1, now + 1_000L);
        assertThat(Double.isNaN(predictor.estimatedVelocityPxPerSec())).isFalse();
        assertThat(Double.isInfinite(predictor.estimatedVelocityPxPerSec())).isFalse();

        predictor.reset();
        assertThat(predictor.hasDragSample()).isFalse();
        assertThat(predictor.confirmedDirection()).isZero();
        assertThat(predictor.shouldCancelOnReversal()).isFalse();
        assertThat(predictor.predictDragDisplacement(0.2)).isZero();
    }

    @Test
    public void reversalHysteresis_ignoresSinglePixelJitterAndTriggersOnSustainedReversal() {
        final int threshold = ScrollTrajectoryPredictor.defaultHysteresisThresholdPx(24, 2.0f);
        assertThat(threshold).isEqualTo(16); // max(24/2 = 12, 8dp * 2.0 = 16)
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(threshold);

        long now = BASE_TIME_NANOS;
        predictor.observeDrag(-20, now);
        assertThat(predictor.confirmedDirection()).isEqualTo(-1);
        assertThat(predictor.shouldCancelOnReversal()).isFalse();

        // Single-frame 1-px touch jitter in opposite direction MUST NOT cancel or flip direction.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(1, now);
        assertThat(predictor.shouldCancelOnReversal()).isFalse();
        assertThat(predictor.confirmedDirection()).isEqualTo(-1);
        assertThat(predictor.oppositeAccumPx()).isEqualTo(1);
        assertThat(predictor.consecutiveOppositeFrames()).isEqualTo(1);

        // Resuming original direction clears opposite accumulators.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(-18, now);
        assertThat(predictor.shouldCancelOnReversal()).isFalse();
        assertThat(predictor.confirmedDirection()).isEqualTo(-1);
        assertThat(predictor.oppositeAccumPx()).isZero();
        assertThat(predictor.consecutiveOppositeFrames()).isZero();

        // Two consecutive small opposite frames flip direction and trigger reversal cancellation.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(3, now);
        assertThat(predictor.shouldCancelOnReversal()).isFalse();
        assertThat(predictor.confirmedDirection()).isEqualTo(-1);

        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(2, now);
        assertThat(predictor.shouldCancelOnReversal()).isTrue();
        assertThat(predictor.confirmedDirection()).isEqualTo(1);

        // Next frame in new direction does not re-trigger reversal.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(10, now);
        assertThat(predictor.shouldCancelOnReversal()).isFalse();
        assertThat(predictor.confirmedDirection()).isEqualTo(1);

        // Single-frame opposite move >= threshold flips immediately.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(-threshold, now);
        assertThat(predictor.shouldCancelOnReversal()).isTrue();
        assertThat(predictor.confirmedDirection()).isEqualTo(-1);
    }

    @Test
    public void
            settlingOracle_matchesSplineDecelerateLinearAndSpringCurvesWithoutMutatingPhysics() {
        final Context context = ApplicationProvider.getApplicationContext();

        // 1. Cubic spline fling curve
        final MutableClock flingClock = new MutableClock();
        final ScrollAnimator flingAnimator = new ScrollAnimator(context, true, flingClock);
        flingAnimator.flingBy(0f, -4500f);
        flingClock.mNowNanos += 50_000_000L;
        assertThat(flingAnimator.computeScrollOffset(flingClock.mNowNanos)).isTrue();
        verifyOracleAcrossFractions("spline-fling", flingAnimator, flingClock.mNowNanos);

        // 2. Quadratic deceleration curve (snapTo)
        final MutableClock decelClock = new MutableClock();
        final ScrollAnimator decelAnimator = new ScrollAnimator(context, true, decelClock);
        decelAnimator.snapTo(900);
        decelClock.mNowNanos += 25_000_000L;
        assertThat(decelAnimator.computeScrollOffset(decelClock.mNowNanos)).isTrue();
        verifyOracleAcrossFractions("decelerate", decelAnimator, decelClock.mNowNanos);

        // 3. Linear seek curve (seekBy)
        final MutableClock linearClock = new MutableClock();
        final ScrollAnimator linearAnimator = new ScrollAnimator(context, true, linearClock);
        linearAnimator.seekBy(-1500);
        linearClock.mNowNanos += 10_000_000L;
        assertThat(linearAnimator.computeScrollOffset(linearClock.mNowNanos)).isTrue();
        verifyOracleAcrossFractions("linear", linearAnimator, linearClock.mNowNanos);

        // 4. Critically-damped spring settling curve (settleFlingWithSpring)
        final MutableClock springClock = new MutableClock();
        final ScrollAnimator springAnimator = new ScrollAnimator(context, true, springClock);
        springAnimator.flingBy(0f, 3200f);
        // Pick a spring target shorter than matched deceleration to force MODE_CRITICAL_SPRING.
        springAnimator.settleFlingWithSpring(120);
        springClock.mNowNanos += 12_000_000L;
        assertThat(springAnimator.computeScrollOffset(springClock.mNowNanos)).isTrue();
        verifyOracleAcrossFractions("critical-spring", springAnimator, springClock.mNowNanos);
    }

    private static void verifyOracleAcrossFractions(
            final String label, final ScrollAnimator animator, final long nowNanos) {
        final double offsetBefore = animator.getCurrentExactOffset();
        final float velBefore = animator.getCurrentSignedVelocity();
        final boolean finishedBefore = animator.isFinished();
        final double remainingPx = animator.predictRemainingTotalOffset();
        final long remainingDurationNanos = animator.remainingDurationNanos(nowNanos);

        assertThat(remainingDurationNanos).as(label + " remainingDuration").isPositive();
        assertThat(Math.abs(remainingPx)).as(label + " remainingPx").isGreaterThan(10.0);

        final double baseOffset = animator.predictOffsetAtNanos(nowNanos);
        final double sign = remainingPx >= 0.0 ? 1.0 : -1.0;

        // Distance 0 enters immediately.
        assertThat(
                        ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                                0.0, nowNanos, remainingPx, remainingDurationNanos, animator))
                .isZero();

        // Distance beyond remaining total offset is never reached.
        assertThat(
                        ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                                Math.abs(remainingPx) + 50.0,
                                nowNanos,
                                remainingPx,
                                remainingDurationNanos,
                                animator))
                .isEqualTo(Long.MAX_VALUE);

        long previousEntry = 0L;
        for (final double fraction : new double[] {0.10, 0.30, 0.55, 0.80, 0.92}) {
            final double leadDistance = Math.abs(remainingPx) * fraction;
            final long enterNanos =
                    ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                            leadDistance, nowNanos, remainingPx, remainingDurationNanos, animator);
            assertThat(enterNanos)
                    .as(label + " enter at fraction " + fraction)
                    .isGreaterThanOrEqualTo(previousEntry)
                    .isLessThanOrEqualTo(remainingDurationNanos);
            previousEntry = enterNanos;

            final double achievedProgress =
                    sign * (animator.predictOffsetAtNanos(nowNanos + enterNanos) - baseOffset);
            assertThat(achievedProgress)
                    .as(label + " progress accuracy at fraction " + fraction)
                    .isCloseTo(leadDistance, within(Math.max(2.0, Math.abs(remainingPx) * 0.015)));
        }

        // Verify exit time exceeds entry time when item exits before stop, or returns MAX_VALUE.
        final int itemExtent = 40;
        final int viewportExtent = 100;
        final double smallLead = Math.abs(remainingPx) * 0.10;
        final long enterSmall =
                ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                        smallLead, nowNanos, remainingPx, remainingDurationNanos, animator);
        final long exitSmall =
                ScrollTrajectoryPredictor.estimateExitTimeNanos(
                        smallLead,
                        itemExtent,
                        viewportExtent,
                        nowNanos,
                        remainingPx,
                        remainingDurationNanos,
                        animator);
        if (smallLead + viewportExtent + itemExtent <= Math.abs(remainingPx)) {
            assertThat(exitSmall)
                    .isGreaterThan(enterSmall)
                    .isLessThanOrEqualTo(remainingDurationNanos);
        } else {
            assertThat(exitSmall).isEqualTo(Long.MAX_VALUE);
        }

        // Verify ZERO mutation of ScrollAnimator / ScrollPhysicsEngine state.
        assertThat(animator.getCurrentExactOffset()).isEqualTo(offsetBefore);
        assertThat(animator.getCurrentSignedVelocity()).isEqualTo(velBefore);
        assertThat(animator.isFinished()).isEqualTo(finishedBefore);
        assertThat(animator.predictRemainingTotalOffset()).isEqualTo(remainingPx);
        assertThat(animator.remainingDurationNanos(nowNanos)).isEqualTo(remainingDurationNanos);
    }

    @Test
    public void uncatchableSkip_skipsBlurPastItemsButAlwaysProtectsLandingZone() {
        final int viewport = 1000;
        final long totalPrepNanos = 12_000_000L; // 12 ms
        final long uiPrepNanos = 4_000_000L; // 4 ms

        // Item leaves viewport before total prep completes -> uncatchable.
        assertThat(
                        ScrollTrajectoryPredictor.isUncatchable(
                                2_000_000L,
                                10_000_000L,
                                totalPrepNanos,
                                uiPrepNanos,
                                1500.0,
                                viewport,
                                false))
                .isTrue();

        // Same timings, but item IS in the landing zone -> MUST NEVER BE SKIPPED.
        assertThat(
                        ScrollTrajectoryPredictor.isUncatchable(
                                2_000_000L,
                                10_000_000L,
                                totalPrepNanos,
                                uiPrepNanos,
                                5000.0,
                                viewport,
                                true))
                .isFalse();

        // Fast fling (> 3 * viewport = 3000 px/s) where enter < uiPrep -> skipped even if exit >=
        // totalPrep.
        assertThat(
                        ScrollTrajectoryPredictor.isUncatchable(
                                3_000_000L,
                                40_000_000L,
                                totalPrepNanos,
                                uiPrepNanos,
                                -3500.0,
                                viewport,
                                false))
                .isTrue();

        // Moderate speed (<= 3 * viewport) where exit >= totalPrep -> NOT skipped even if enter <
        // uiPrep.
        assertThat(
                        ScrollTrajectoryPredictor.isUncatchable(
                                3_000_000L,
                                40_000_000L,
                                totalPrepNanos,
                                uiPrepNanos,
                                2500.0,
                                viewport,
                                false))
                .isFalse();

        // Fast fling landing-zone item with enter < uiPrep -> still protected!
        assertThat(
                        ScrollTrajectoryPredictor.isUncatchable(
                                1_000_000L,
                                Long.MAX_VALUE,
                                totalPrepNanos,
                                uiPrepNanos,
                                6000.0,
                                viewport,
                                true))
                .isFalse();
    }

    @Test
    public void candidatePlanner_ordersFourTiersDeduplicatesAndEvictsLowPriorityWhenFull() {
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        final long frameInterval = FRAME_60HZ_NANOS;
        final long totalPrep = 5_000_000L;
        final long uiPrep = 2_000_000L;
        final int viewport = 1000;
        final double speed = 3200.0; // > 2.5x viewport and > 3.0x viewport
        final long remainingDuration = 800_000_000L; // <= 1.2s

        predictor.beginPlan();

        // Offer 35 PRELOAD items first to verify capacity eviction & deduplication.
        for (int pos = 50; pos < 85; pos++) {
            predictor.offerCandidate(
                    pos,
                    200_000_000L + (pos - 50) * 5_000_000L,
                    500_000_000L,
                    totalPrep,
                    uiPrep,
                    frameInterval,
                    speed,
                    viewport,
                    remainingDuration,
                    false,
                    false,
                    true);
        }
        assertThat(predictor.candidateCount()).isEqualTo(ScrollTrajectoryPredictor.MAX_CANDIDATES);

        // Offer blur-past uncatchable display item -> must be rejected.
        assertThat(
                        predictor.offerCandidate(
                                9,
                                1_000_000L,
                                3_000_000L,
                                totalPrep,
                                uiPrep,
                                frameInterval,
                                speed,
                                viewport,
                                remainingDuration,
                                false,
                                true,
                                true))
                .isFalse();

        // Offer DISPLAY items out of enter-time order.
        predictor.offerCandidate(
                14,
                140_000_000L,
                400_000_000L,
                totalPrep,
                uiPrep,
                frameInterval,
                speed,
                viewport,
                remainingDuration,
                false,
                true,
                true);
        predictor.offerCandidate(
                12,
                90_000_000L,
                350_000_000L,
                totalPrep,
                uiPrep,
                frameInterval,
                speed,
                viewport,
                remainingDuration,
                false,
                true,
                true);

        // Offer LANDING-zone items (must evict lowest Tier 3 entries and sit in Tier 1).
        predictor.offerCandidate(
                42,
                600_000_000L,
                Long.MAX_VALUE,
                totalPrep,
                uiPrep,
                frameInterval,
                speed,
                viewport,
                remainingDuration,
                true,
                false,
                false);
        predictor.offerCandidate(
                40,
                550_000_000L,
                Long.MAX_VALUE,
                totalPrep,
                uiPrep,
                frameInterval,
                speed,
                viewport,
                remainingDuration,
                true,
                false,
                false);

        // Offer URGENT catchable item (totalPrep <= enter <= 4 * frameInterval).
        predictor.offerCandidate(
                10,
                25_000_000L,
                180_000_000L,
                totalPrep,
                uiPrep,
                frameInterval,
                speed,
                viewport,
                remainingDuration,
                false,
                true,
                true);

        // Re-offer position 50 (currently Tier 3) as Tier 2 DISPLAY -> must upgrade in-place with
        // zero duplicates.
        predictor.offerCandidate(
                50,
                120_000_000L,
                380_000_000L,
                totalPrep,
                uiPrep,
                frameInterval,
                speed,
                viewport,
                remainingDuration,
                false,
                true,
                true);

        // Re-offer position 10 at lower priority -> must stay Tier 0 without duplicating.
        predictor.offerCandidate(
                10,
                25_000_000L,
                180_000_000L,
                totalPrep,
                uiPrep,
                frameInterval,
                speed,
                viewport,
                remainingDuration,
                false,
                false,
                true);

        assertThat(predictor.candidateCount()).isEqualTo(ScrollTrajectoryPredictor.MAX_CANDIDATES);

        // Index 0: Tier 0 urgent catchable (pos 10)
        assertThat(predictor.candidatePosition(0)).isEqualTo(10);
        assertThat(predictor.candidateTier(0)).isEqualTo(ScrollTrajectoryPredictor.TIER_URGENT);
        assertThat(predictor.isCandidateWorkerOnly(0)).isFalse();

        // Indices 1..2: Tier 1 landing zone (pos 40 then pos 42)
        assertThat(predictor.candidatePosition(1)).isEqualTo(40);
        assertThat(predictor.candidateTier(1)).isEqualTo(ScrollTrajectoryPredictor.TIER_LANDING);
        assertThat(predictor.isCandidateWorkerOnly(1)).isFalse();
        assertThat(predictor.candidatePosition(2)).isEqualTo(42);
        assertThat(predictor.candidateTier(2)).isEqualTo(ScrollTrajectoryPredictor.TIER_LANDING);
        assertThat(predictor.isCandidateWorkerOnly(2)).isFalse();

        // Indices 3..5: Tier 2 DISPLAY in ascending enterNanos order (pos 12 -> 50 -> 14)
        assertThat(predictor.candidatePosition(3)).isEqualTo(12);
        assertThat(predictor.candidateTier(3)).isEqualTo(ScrollTrajectoryPredictor.TIER_DISPLAY);
        assertThat(predictor.isCandidateWorkerOnly(3)).isFalse();
        assertThat(predictor.candidatePosition(4)).isEqualTo(50);
        assertThat(predictor.candidateTier(4)).isEqualTo(ScrollTrajectoryPredictor.TIER_DISPLAY);
        assertThat(predictor.isCandidateWorkerOnly(4)).isFalse();
        assertThat(predictor.candidatePosition(5)).isEqualTo(14);
        assertThat(predictor.candidateTier(5)).isEqualTo(ScrollTrajectoryPredictor.TIER_DISPLAY);
        assertThat(predictor.isCandidateWorkerOnly(5)).isFalse();

        // Indices 6..31: Tier 3 PRELOAD marked workerOnly = true, strictly unique positions.
        final Set<Integer> seenPositions = new HashSet<>();
        for (int i = 0; i < predictor.candidateCount(); i++) {
            final int pos = predictor.candidatePosition(i);
            assertThat(seenPositions.add(pos)).as("duplicate candidate position " + pos).isTrue();
            if (i >= 6) {
                assertThat(predictor.candidateTier(i))
                        .isEqualTo(ScrollTrajectoryPredictor.TIER_PRELOAD);
                assertThat(predictor.isCandidateWorkerOnly(i)).isTrue();
            }
        }
        assertThat(seenPositions).doesNotContain(9);
    }

    @Test
    public void planSettlingCandidates_integratesWorkingRangeSnapshotAndScrollAnimatorOracle() {
        final Context context = ApplicationProvider.getApplicationContext();
        final MutableClock clock = new MutableClock();
        final ScrollAnimator animator = new ScrollAnimator(context, true, clock);
        animator.flingBy(0f, -3600f);
        clock.mNowNanos += 16_000_000L;
        animator.computeScrollOffset(clock.mNowNanos);

        final WorkingRangeTracker tracker = new WorkingRangeTracker();
        tracker.update(null, ThermalGovernor.Tier.NOMINAL, 5, 9, 200, 1000, 200, 1, 25, 29);

        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(16);
        final int planned =
                predictor.planSettlingCandidates(
                        tracker.getCurrentSnapshot(),
                        0,
                        200,
                        1000,
                        clock.mNowNanos,
                        animator.predictRemainingTotalOffset(),
                        animator.remainingDurationNanos(clock.mNowNanos),
                        animator.predictVelocityAtNanos(clock.mNowNanos),
                        animator,
                        4_000_000L,
                        1_500_000L,
                        FRAME_60HZ_NANOS);

        assertThat(planned).isGreaterThan(0);
        // Verify non-decreasing tier ordering and zero duplicates.
        int prevTier = -1;
        final Set<Integer> positions = new HashSet<>();
        for (int i = 0; i < planned; i++) {
            final int tier = predictor.candidateTier(i);
            assertThat(tier).isGreaterThanOrEqualTo(prevTier);
            prevTier = tier;
            assertThat(positions.add(predictor.candidatePosition(i))).isTrue();
            assertThat(predictor.isCandidateWorkerOnly(i))
                    .isEqualTo(tier == ScrollTrajectoryPredictor.TIER_PRELOAD);
        }
        // Landing-zone positions must be present in the plan.
        assertThat(positions).contains(25, 26, 27, 28, 29);
    }

    @Test
    public void settlingOracle_nowBeforeStartNanos_includesLeadOffsetAndReachesLandingZone() {
        final Context context = ApplicationProvider.getApplicationContext();
        final MutableClock clock = new MutableClock();
        // Simulate CALLBACK_INPUT starting a fling 3 ms after VSYNC, while CALLBACK_ANIMATION runs
        // at nowNanos = VSYNC < startNanos.
        final long vsyncNanos = BASE_TIME_NANOS;
        final long leadNanos = 3_000_000L;
        clock.mNowNanos = vsyncNanos + leadNanos;

        final ScrollAnimator animator = new ScrollAnimator(context, true, clock);
        animator.flingBy(0f, -3000f);

        final long rawDurationNanos = animator.remainingDurationNanos(clock.mNowNanos);
        final long remainingFromVsync = animator.remainingDurationNanos(vsyncNanos);
        assertThat(remainingFromVsync).isEqualTo(leadNanos + rawDurationNanos);

        final double totalRemaining = animator.predictRemainingTotalOffset();
        final double absRemaining = Math.abs(totalRemaining);
        assertThat(absRemaining).isGreaterThan(50.0);

        // Must compute finite entry times all the way through exact landing distance (fraction
        // 1.0).
        final long enterHalf =
                ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                        absRemaining * 0.50,
                        vsyncNanos,
                        totalRemaining,
                        remainingFromVsync,
                        animator);
        final long enterNearEnd =
                ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                        absRemaining * 0.95,
                        vsyncNanos,
                        totalRemaining,
                        remainingFromVsync,
                        animator);
        final long enterExactEnd =
                ScrollTrajectoryPredictor.estimateEntryTimeNanos(
                        absRemaining, vsyncNanos, totalRemaining, remainingFromVsync, animator);

        assertThat(enterHalf).isGreaterThanOrEqualTo(leadNanos).isLessThan(remainingFromVsync);
        assertThat(enterNearEnd).isGreaterThan(enterHalf).isLessThanOrEqualTo(remainingFromVsync);
        assertThat(enterExactEnd)
                .isNotEqualTo(Long.MAX_VALUE)
                .isGreaterThanOrEqualTo(enterNearEnd)
                .isLessThanOrEqualTo(remainingFromVsync);
    }

    @Test
    public void planSettlingCandidates_circularWrapForwardAndReverse_preservesWrappedLandingZone() {
        final Context context = ApplicationProvider.getApplicationContext();

        // 1. Forward wrap: 20 items, visible [17..19], wrapped landing [2..4], direction +1.
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(0, 17, 19, true, true, 20)).isZero();
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(2, 17, 19, true, true, 20))
                .isEqualTo(2);
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(4, 17, 19, true, true, 20))
                .isEqualTo(4);
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(18, 17, 19, true, true, 20))
                .isEqualTo(-1);

        final MutableClock fwdClock = new MutableClock();
        final ScrollAnimator fwdAnimator = new ScrollAnimator(context, true, fwdClock);
        fwdAnimator.flingBy(0f, -2400f);
        fwdClock.mNowNanos += FRAME_60HZ_NANOS;
        fwdAnimator.computeScrollOffset(fwdClock.mNowNanos);

        final WorkingRangeTracker fwdTracker = new WorkingRangeTracker();
        fwdTracker.update(null, ThermalGovernor.Tier.NOMINAL, 17, 19, 20, 600, 200, 1, 2, 4, true);

        final ScrollTrajectoryPredictor fwdPredictor = new ScrollTrajectoryPredictor(16);
        final int fwdCount =
                fwdPredictor.planSettlingCandidates(
                        fwdTracker.getCurrentSnapshot(),
                        0,
                        200,
                        600,
                        fwdClock.mNowNanos,
                        fwdAnimator.predictRemainingTotalOffset(),
                        fwdAnimator.remainingDurationNanos(fwdClock.mNowNanos),
                        fwdAnimator.predictVelocityAtNanos(fwdClock.mNowNanos),
                        fwdAnimator,
                        4_000_000L,
                        1_500_000L,
                        FRAME_60HZ_NANOS,
                        true,
                        20);
        assertThat(fwdCount).isPositive();
        final Set<Integer> fwdPositions = new HashSet<>();
        for (int i = 0; i < fwdCount; i++) {
            fwdPositions.add(fwdPredictor.candidatePosition(i));
        }
        assertThat(fwdPositions).contains(2, 3, 4);

        // 2. Reverse wrap: 20 items, visible [0..2], wrapped landing [16..18], direction -1.
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(19, 0, 2, false, true, 20)).isZero();
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(18, 0, 2, false, true, 20))
                .isEqualTo(1);
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(16, 0, 2, false, true, 20))
                .isEqualTo(3);
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(1, 0, 2, false, true, 20))
                .isEqualTo(-1);

        final MutableClock revClock = new MutableClock();
        final ScrollAnimator revAnimator = new ScrollAnimator(context, true, revClock);
        revAnimator.flingBy(0f, 2400f);
        revClock.mNowNanos += FRAME_60HZ_NANOS;
        revAnimator.computeScrollOffset(revClock.mNowNanos);

        final WorkingRangeTracker revTracker = new WorkingRangeTracker();
        revTracker.update(null, ThermalGovernor.Tier.NOMINAL, 0, 2, 20, 600, 200, -1, 16, 18, true);

        final ScrollTrajectoryPredictor revPredictor = new ScrollTrajectoryPredictor(16);
        final int revCount =
                revPredictor.planSettlingCandidates(
                        revTracker.getCurrentSnapshot(),
                        0,
                        200,
                        600,
                        revClock.mNowNanos,
                        revAnimator.predictRemainingTotalOffset(),
                        revAnimator.remainingDurationNanos(revClock.mNowNanos),
                        revAnimator.predictVelocityAtNanos(revClock.mNowNanos),
                        revAnimator,
                        4_000_000L,
                        1_500_000L,
                        FRAME_60HZ_NANOS,
                        true,
                        20);
        assertThat(revCount).isPositive();
        final Set<Integer> revPositions = new HashSet<>();
        for (int i = 0; i < revCount; i++) {
            revPositions.add(revPredictor.candidatePosition(i));
        }
        assertThat(revPositions).contains(16, 17, 18);

        // 3. Straddling-seam visible range [18, 19, 0] (visFirst=18, visLast=0 on 20 items).
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(18, 18, 0, true, true, 20))
                .isEqualTo(-1);
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(19, 18, 0, true, true, 20))
                .isEqualTo(-1);
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(0, 18, 0, true, true, 20))
                .isEqualTo(-1);
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(1, 18, 0, true, true, 20)).isZero();
        assertThat(ScrollTrajectoryPredictor.computeStepsAhead(17, 18, 0, false, true, 20))
                .isZero();
    }

    @Test
    public void offerCandidate_unreachableDisplayRangeItem_notScheduledForUiThread() {
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(8);
        predictor.beginPlan();

        // Unreachable non-landing item inside display and preload ranges must not enter UI-thread
        // TIER_DISPLAY; it remains eligible only as worker-only TIER_PRELOAD.
        final boolean admittedWithPreload =
                predictor.offerCandidate(
                        15,
                        Long.MAX_VALUE,
                        Long.MAX_VALUE,
                        2_000_000L,
                        1_000_000L,
                        FRAME_60HZ_NANOS,
                        1200.0,
                        480,
                        200_000_000L,
                        false,
                        true,
                        true);
        assertThat(admittedWithPreload).isTrue();
        assertThat(predictor.candidateCount()).isEqualTo(1);
        assertThat(predictor.candidatePosition(0)).isEqualTo(15);
        assertThat(predictor.candidateTier(0)).isEqualTo(ScrollTrajectoryPredictor.TIER_PRELOAD);
        assertThat(predictor.isCandidateWorkerOnly(0)).isTrue();

        predictor.beginPlan();
        final boolean admittedDisplayOnly =
                predictor.offerCandidate(
                        15,
                        Long.MAX_VALUE,
                        Long.MAX_VALUE,
                        2_000_000L,
                        1_000_000L,
                        FRAME_60HZ_NANOS,
                        1200.0,
                        480,
                        200_000_000L,
                        false,
                        true,
                        false);
        assertThat(admittedDisplayOnly).isFalse();
        assertThat(predictor.candidateCount()).isZero();
    }

    @Test
    public void dragTrajectory_singleStepVersusSustainedDrag_tracksSustainedMotion() {
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(8);
        assertThat(predictor.hasSustainedDrag()).isFalse();

        predictor.observeDrag(-32.0, 1_000_000_000L);
        assertThat(predictor.confirmedDirection()).isEqualTo(-1);
        assertThat(predictor.hasSustainedDrag()).isFalse();

        predictor.observeDrag(-32.0, 1_016_666_667L);
        assertThat(predictor.hasSustainedDrag()).isTrue();

        predictor.reset();
        assertThat(predictor.hasSustainedDrag()).isFalse();
    }

    @Test
    public void hasSustainedDrag_ignoresZeroSamplesOppositeJitterAndResetsOnReversal() {
        final ScrollTrajectoryPredictor predictor = new ScrollTrajectoryPredictor(8);
        long now = 1_000_000_000L;

        // Zero-displacement samples must never establish sustained drag.
        predictor.observeDrag(0.0, now);
        assertThat(predictor.hasSustainedDrag()).isFalse();
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(0.0, now);
        assertThat(predictor.hasSustainedDrag()).isFalse();

        // First real forward sample sets direction, still only 1 sample.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(-20.0, now);
        assertThat(predictor.confirmedDirection()).isEqualTo(-1);
        assertThat(predictor.hasSustainedDrag()).isFalse();

        // Zero and sub-threshold opposite jitter samples must not increment the count.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(0.0, now);
        assertThat(predictor.hasSustainedDrag()).isFalse();
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(4.0, now);
        assertThat(predictor.confirmedDirection()).isEqualTo(-1);
        assertThat(predictor.hasSustainedDrag()).isFalse();

        // Second same-direction sample establishes sustained drag.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(-20.0, now);
        assertThat(predictor.hasSustainedDrag()).isTrue();

        // Confirmed reversal resets mDragSampleCount back to 1 until sustained in new direction.
        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(64.0, now);
        assertThat(predictor.confirmedDirection()).isEqualTo(1);
        assertThat(predictor.hasSustainedDrag()).isFalse();

        now += FRAME_60HZ_NANOS;
        predictor.observeDrag(20.0, now);
        assertThat(predictor.hasSustainedDrag()).isTrue();
    }
}
