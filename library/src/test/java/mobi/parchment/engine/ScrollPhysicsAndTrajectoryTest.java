// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import mobi.parchment.engine.ScrollPhysicsEngine.TrajectoryOracle;
import mobi.parchment.engine.ScrollPhysicsEngine.TrajectoryTracker;
import org.junit.Test;

/** Pure-JVM tests for ScrollPhysicsEngine, ScrollPhysicsKernel, Kalman, and TrajectoryPlanner. */
public final class ScrollPhysicsAndTrajectoryTest {

    @Test
    public void staticHelpersAlignedStartSplineImpactAndSnapOmegaBranches() {
        // alignedStart: viewport <= 0, itemExtent <= 0, itemExtent > 0 clamping.
        assertEquals(0L, ScrollPhysicsEngine.alignedStart(0.5, 0.5, 0, 0, 100L));
        assertEquals(0L, ScrollPhysicsEngine.alignedStart(0.5, 0.5, -500, 400, 0L));
        assertEquals(400L, ScrollPhysicsEngine.alignedStart(0.5, 0.5, 500, 400, 0L));
        assertEquals(-199L, ScrollPhysicsEngine.alignedStart(0.0, 0.0, -500, 400, 200L));
        assertEquals(399L, ScrollPhysicsEngine.alignedStart(1.0, 0.0, 500, 400, 200L));

        // splineImpactVelocity: non-finite / zero / non-positive / ratio >= 1 / valid.
        assertEquals(0.0, ScrollPhysicsEngine.splineImpactVelocity(Double.NaN, 10.0, 100.0), 0.0);
        assertEquals(0.0, ScrollPhysicsEngine.splineImpactVelocity(0.0, 10.0, 100.0), 0.0);
        assertEquals(0.0, ScrollPhysicsEngine.splineImpactVelocity(1000.0, Double.NaN, 100.0), 0.0);
        assertEquals(
                0.0,
                ScrollPhysicsEngine.splineImpactVelocity(1000.0, 10.0, Double.POSITIVE_INFINITY),
                0.0);
        assertEquals(0.0, ScrollPhysicsEngine.splineImpactVelocity(1000.0, 10.0, 0.0), 0.0);
        assertEquals(0.0, ScrollPhysicsEngine.splineImpactVelocity(1000.0, 100.0, 100.0), 0.0);
        assertEquals(0.0, ScrollPhysicsEngine.splineImpactVelocity(1000.0, 200.0, 100.0), 0.0);
        assertTrue(ScrollPhysicsEngine.splineImpactVelocity(-2000.0, 25.0, 100.0) < 0.0);

        // chooseSnapOmega: non-finite inputs, invalid density, tiny distance small/large vel,
        // same-direction high-speed no-overshoot & no-boost clamping.
        assertEquals(
                ScrollPhysicsEngine.MAX_SNAP_OMEGA,
                ScrollPhysicsEngine.chooseSnapOmega(Double.NaN, Double.NaN, 0f),
                0.0);
        assertEquals(
                ScrollPhysicsEngine.MAX_SNAP_OMEGA,
                ScrollPhysicsEngine.chooseSnapOmega(0.1, 1.0, Float.NaN),
                0.0);
        final double smallDistFastVel =
                ScrollPhysicsEngine.chooseSnapOmega(0.1, 500.0, Float.POSITIVE_INFINITY);
        assertTrue(
                smallDistFastVel >= ScrollPhysicsEngine.MIN_SNAP_OMEGA
                        && smallDistFastVel <= ScrollPhysicsEngine.MAX_SNAP_OMEGA);
        // Same-direction very high velocity pushes omega above MAX_SNAP_OMEGA up to high-speed cap.
        final double highSpeedOmega = ScrollPhysicsEngine.chooseSnapOmega(10.0, 5000.0, 420f);
        assertTrue(highSpeedOmega > ScrollPhysicsEngine.MAX_SNAP_OMEGA);
        // Moderate same-direction velocity where noBoostOmega >= MIN_SNAP_OMEGA clamps omega down.
        final double noBoostOmega = ScrollPhysicsEngine.chooseSnapOmega(50.0, 300.0, 420f);
        assertTrue(noBoostOmega >= ScrollPhysicsEngine.MIN_SNAP_OMEGA);

        assertEquals(0.0f, ScrollPhysicsEngine.splinePositionSample(0), 0.0f);
        assertEquals(1.0f, ScrollPhysicsEngine.splinePositionSample(100), 0.0f);
    }

    @Test
    public void physicsModesFlingOverflowSpringBranchesRetargetAndForceFinished() {
        final ScrollPhysicsEngine engine = new ScrollPhysicsEngine();
        assertEquals(ScrollPhysicsEngine.MODE_IDLE, engine.mode());
        assertTrue(engine.isFinished());
        assertEquals(0.0, engine.positionAtNanos(100L), 0.0);
        assertEquals(0.0, engine.velocityAtNanos(100L), 0.0);
        assertEquals(0f, engine.subpixelResidual(), 0f);
        assertEquals(0, engine.durationMillis());
        assertFalse(engine.step(100L));
        engine.forceFinished(false); // idle stays finished
        assertTrue(engine.isFinished());
        engine.setFinalOffset(Double.NaN); // non-finite ignored
        engine.setFinalOffset(42.0); // idle retarget completes at target
        assertEquals(42.0, engine.currentOffset(), 0.0);

        // Timed decelerate & linear: immediate completion on zero duration / zero distance.
        engine.startDecelerate(100.0, 0L, 1000L);
        assertTrue(engine.isFinished());
        engine.setFinalOffset(120.0); // duration == 0 -> completes immediately
        assertEquals(120.0, engine.currentOffset(), 0.0);

        engine.startLinear(100.0, 100_000_000L, 1000L);
        assertTrue(engine.step(1000L + 50_000_000L));
        assertEquals(50.0, engine.currentOffset(), 0.1);
        assertEquals(50.0, engine.positionAtNanos(1000L + 50_000_000L), 0.1);
        assertTrue(engine.velocityAtNanos(1000L + 50_000_000L) > 0.0);
        engine.forceFinished(true);
        assertTrue(engine.isFinished());
        engine.forceFinished(false); // non-idle resumes
        assertFalse(engine.isFinished());
        assertTrue(engine.step(1000L + 200_000_000L));
        assertTrue(engine.isFinished());

        // startFling validation & extreme overflows (splineRatio infinite, rawDistance infinite).
        engine.startFling(0.0, 0.015, 420f, 0L);
        assertTrue(engine.isFinished());
        engine.startFling(1000.0, Double.NaN, 420f, 0L);
        assertTrue(engine.isFinished());
        engine.startFling(1000.0, 0.015, Float.NaN, 0L);
        assertTrue(engine.isFinished());
        engine.startFling(Double.MAX_VALUE, 1e-300, 160f, 0L); // splineRatio == +Inf
        assertEquals(Integer.MAX_VALUE, engine.targetOffsetInt());
        engine.startFling(-Double.MAX_VALUE, 1e-300, 160f, 0L); // splineRatio == +Inf, negative vel
        assertEquals(Integer.MIN_VALUE, engine.targetOffsetInt());
        engine.startFling(1e200, 0.015, 160f, 0L); // finite splineRatio, infinite rawDistance (+)
        assertEquals(Integer.MAX_VALUE, engine.targetOffsetInt());
        engine.startFling(-1e200, 0.015, 160f, 0L); // finite splineRatio, infinite rawDistance (-)
        assertEquals(Integer.MIN_VALUE, engine.targetOffsetInt());
        engine.startFling(1e-10, 0.015, 160f, 0L); // tiny duration -> finishes immediately
        assertTrue(engine.isFinished());

        // Critical spring invalid inputs, finite coefficient overflow, already settled,
        // mSpringB == 0 (both absA <= eps and absA > eps), and t1/t2 duration bracket branches.
        engine.startCriticalSpring(Double.NaN, 10.0, 0.0, 15.0, 0L);
        assertTrue(engine.isFinished());
        engine.startCriticalSpring(0.0, Double.NaN, 0.0, 15.0, 0L);
        assertTrue(engine.isFinished());
        engine.startCriticalSpring(0.0, 10.0, 0.0, Double.NaN, 0L);
        assertTrue(engine.isFinished());
        engine.startCriticalSpring(0.0, 10.0, 0.0, -5.0, 0L);
        assertTrue(engine.isFinished());
        // Overflow in b * MAX_SPRING_SECONDS and omegaB * MAX_SPRING_SECONDS
        engine.startCriticalSpring(0.0, 10.0, 1e307, 1e5, 0L);
        assertTrue(engine.isFinished());
        // Already settled
        engine.startCriticalSpring(10.0, 10.1, 1.0, 15.0, 0L);
        assertTrue(engine.isFinished());
        // mSpringB == 0 with absA <= EPSILON and absV > EPSILON (not settled due to velocity)
        engine.startCriticalSpring(0.0, 0.25, 20.0 * 0.25, 20.0, 0L);
        // Set absA == 0.25, omega == 100 -> v = 25 > 10, b == 0 -> absA <= EPSILON branch!
        engine.startCriticalSpring(0.0, 0.25, 25.0, 100.0, 0L);
        assertFalse(engine.isFinished());
        assertTrue(engine.durationNanos() > 0L);
        // setFinalOffset on spring: already settled, overflow, and active retarget.
        engine.startCriticalSpring(0.0, 100.0, 0.0, 15.0, 100L);
        assertEquals(0.0, engine.positionAtNanos(100L), 0.0);
        assertEquals(0.0, engine.velocityAtNanos(100L), 0.0);
        engine.setFinalOffset(0.1); // settles immediately since a=0.1, v=0
        assertTrue(engine.isFinished());
        engine.startCriticalSpring(0.0, 100.0, 0.0, 1e305, 100L);
        // Force huge omega with valid initial a=0 -> b=0, then retarget to overflow omega*a!
        engine.startCriticalSpring(0.0, 0.0, 0.0, 1e305, 100L);
        engine.setFinalOffset(100.0);
        assertTrue(engine.isFinished());

        // Spring bracket: tiny omega so not settled even at MAX_SPRING_SECONDS -> caps at
        // MAX_SPRING_NANOS.
        engine.startCriticalSpring(0.0, 10_000.0, 0.0, 0.05, 0L);
        assertEquals(2500, engine.durationMillis());
        // Spring bracket: t1 > 0 and settled at t2 -> hits else-if (t1 > 0 &&
        // !isSpringSettledAt(t1))
        // and else branch (settled at t1 or t1 == 0).
        engine.startCriticalSpring(0.0, 1.0, 200.0, 20.0, 0L);
        assertTrue(engine.durationNanos() > 0L);
        engine.startCriticalSpring(0.0, 0.6, -10.0, 10.0, 0L);
        assertTrue(engine.durationNanos() > 0L);
    }

    @Test
    public void trajectoryKalmanDefaultHysteresisAndPredictionBranches() {
        assertEquals(8, TrajectoryTracker.defaultHysteresisThresholdPx(10, 0f));
        assertEquals(8, TrajectoryTracker.defaultHysteresisThresholdPx(10, Float.NaN));
        assertEquals(
                8, TrajectoryTracker.defaultHysteresisThresholdPx(10, Float.POSITIVE_INFINITY));
        assertEquals(24, TrajectoryTracker.defaultHysteresisThresholdPx(20, 3f));

        final TrajectoryTracker tracker = new TrajectoryTracker(16);
        assertEquals(16, tracker.hysteresisThresholdPx());
        assertFalse(tracker.hasDragSample());
        assertFalse(tracker.hasSustainedDrag());
        assertEquals(0.0, tracker.dragVelocityPxPerSec(), 0.0);
        assertEquals(0.0, tracker.dragAccelerationPxPerSecSq(), 0.0);
        assertEquals(0.0, tracker.estimatedPositionPx(), 0.0);
        assertEquals(0.0, tracker.estimatedVelocityPxPerSec(), 0.0);
        assertEquals(0.0, tracker.estimatedAccelerationPxPerSecSq(), 0.0);
        assertEquals(0, tracker.oppositeAccumPx());
        assertEquals(0.0, tracker.predictDragDisplacement(0.1), 0.0);

        // Non-finite drag sample is ignored.
        tracker.observeDrag(Double.NaN, 1_000_000_000L);
        tracker.observeDrag(Double.POSITIVE_INFINITY, 1_000_000_000L);
        assertFalse(tracker.hasDragSample());

        // Normal drag, acceleration, and deceleration (v * a < 0 stopping time branch).
        final long t0 = 1_000_000_000L;
        tracker.observeDrag(0.0, t0);
        assertTrue(tracker.hasDragSample());
        assertEquals(0.0, tracker.predictDragDisplacement(0.1), 0.0);
        tracker.observeDrag(40.0, t0 + 16_000_000L);
        tracker.observeDrag(60.0, t0 + 32_000_000L);
        assertTrue(tracker.hasSustainedDrag());
        assertTrue(tracker.estimatedPositionPx() > 0.0);
        assertTrue(tracker.dragVelocityPxPerSec() > 0.0);
        assertTrue(tracker.dragAccelerationPxPerSecSq() != 0.0);
        assertEquals(0.0, tracker.predictDragDisplacement(Double.NaN), 0.0);
        assertEquals(0.0, tracker.predictDragDisplacement(Double.POSITIVE_INFINITY), 0.0);
        assertEquals(0.0, tracker.predictDragDisplacement(-0.1), 0.0);
        assertTrue(tracker.predictDragDisplacement(0.5) > 0.0);

        // Decelerate sharply to trigger mV * mA < 0 with tStop < t.
        tracker.observeDrag(5.0, t0 + 48_000_000L);
        tracker.observeDrag(2.0, t0 + 64_000_000L);
        assertTrue(tracker.predictDragDisplacement(0.35) >= 0.0);

        // Negative dt or huge dt reinitializes kinematics.
        tracker.observeDrag(10.0, t0);
        tracker.observeDrag(10.0, t0 + 500_000_000L);
        tracker.reset();
        assertFalse(tracker.hasDragSample());
        assertEquals(0.0, tracker.estimatedPositionPx(), 0.0);
    }

    @Test
    public void trajectoryPlannerEntryExitUncatchableStepsAndSaturatedBufferBranches() {
        final TrajectoryOracle linearOracle =
                new TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return timeNanos * 1e-6; // 1000 px/s
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        return 1000.0;
                    }
                };
        // Non-finite / null / <= 0 guards on both estimateEntryTimeNanos & estimateExitTimeNanos.
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        Double.NaN, 0L, 500.0, 500_000_000L, linearOracle));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        Double.POSITIVE_INFINITY, 0L, 500.0, 500_000_000L, linearOracle));
        assertEquals(
                0L,
                TrajectoryTracker.estimateEntryTimeNanos(
                        0.0, 0L, 500.0, 500_000_000L, linearOracle));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(10.0, 0L, 500.0, 500_000_000L, null));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        10.0, 0L, Double.NaN, 500_000_000L, linearOracle));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        10.0, 0L, Double.POSITIVE_INFINITY, 500_000_000L, linearOracle));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        Double.NaN, 0L, 500.0, 500_000_000L, linearOracle, 0.0, 500.0));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        10.0, 0L, Double.NaN, 500_000_000L, linearOracle, 0.0, 500.0));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        10.0,
                        0L,
                        Double.POSITIVE_INFINITY,
                        500_000_000L,
                        linearOracle,
                        0.0,
                        500.0));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        10.0, 0L, 500.0, 500_000_000L, linearOracle, 0.0, Double.NaN));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        10.0, 0L, 500.0, 500_000_000L, linearOracle, 0.0, 0.0));
        assertEquals(
                1L,
                TrajectoryTracker.estimateEntryTimeNanos(
                        10.0, 0L, 500.0, 1L, linearOracle, 0.0, 500.0));

        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateExitTimeNanos(
                        Double.NaN, 100, 500, 0L, 1000.0, 500_000_000L, linearOracle));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateExitTimeNanos(
                        Double.POSITIVE_INFINITY,
                        100,
                        500,
                        0L,
                        1000.0,
                        500_000_000L,
                        linearOracle,
                        0.0,
                        1000.0));
        assertTrue(
                TrajectoryTracker.estimateExitTimeNanos(
                                50.0, 100, 200, 0L, 1000.0, 1_000_000_000L, linearOracle)
                        > 0L);

        // Adversarial flat-velocity / NaN-velocity / non-monotone oracle exercises safeguarded
        // bisection fallback, nextCandidate <= tLo / >= tHi clamping, and fHi <= fLo midpoint!
        final TrajectoryOracle flatOracle =
                new TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return timeNanos < 2L ? 0.0 : 0.0;
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        return Double.NaN;
                    }
                };
        assertTrue(
                TrajectoryTracker.estimateEntryTimeNanos(
                                50.0, 0L, 100.0, 10L, flatOracle, 0.0, 100.0)
                        >= 0L);
        final TrajectoryOracle jumpOracle =
                new TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return timeNanos < 2L ? 100.0 : 100.0;
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        return Double.POSITIVE_INFINITY;
                    }
                };
        assertTrue(
                TrajectoryTracker.estimateEntryTimeNanos(
                                50.0, 0L, 100.0, 4L, jumpOracle, 0.0, 100.0)
                        >= 0L);

        // isUncatchable & computeStepsAhead edge cases.
        assertFalse(TrajectoryTracker.isUncatchable(0L, 0L, 100L, 100L, 9999.0, 500, true));
        assertFalse(TrajectoryTracker.isUncatchable(0L, 500L, 100L, 100L, Double.NaN, 500, false));
        assertFalse(
                TrajectoryTracker.isUncatchable(
                        0L, 500L, 100L, 100L, Double.POSITIVE_INFINITY, 500, false));
        assertFalse(TrajectoryTracker.isUncatchable(0L, 500L, 100L, 100L, 9999.0, 0, false));
        assertEquals(-1, TrajectoryTracker.computeStepsAhead(-1, 0, 5, true, false, 10));
        assertEquals(-1, TrajectoryTracker.computeStepsAhead(6, -1, 5, true, false, 10));
        assertEquals(-1, TrajectoryTracker.computeStepsAhead(6, 0, -1, true, false, 10));
        assertEquals(-1, TrajectoryTracker.computeStepsAhead(6, 5, 2, true, false, 10));
        assertEquals(-1, TrajectoryTracker.computeStepsAhead(10, 0, 2, true, true, 10));
        assertEquals(0, TrajectoryTracker.computeStepsAhead(1, 2, 5, false, false, 10));
        assertEquals(-1, TrajectoryTracker.computeStepsAhead(1, 8, 2, true, true, 10));
        assertEquals(0, TrajectoryTracker.computeStepsAhead(3, 8, 2, true, true, 10));
        assertEquals(0, TrajectoryTracker.computeStepsAhead(7, 8, 2, false, true, 10));

        // safeAddNanos saturation both directions.
        assertEquals(Long.MAX_VALUE, TrajectoryTracker.safeAddNanos(Long.MAX_VALUE - 5L, 10L));
        assertEquals(Long.MIN_VALUE, TrajectoryTracker.safeAddNanos(Long.MIN_VALUE + 5L, -10L));

        // offerCandidate & planSettlingCandidates edge paths: negative position,
        // worstCandidateEnterNanos,
        // candidateEnterNanos, backward scrolling, saturated landing/preload early-break!
        final TrajectoryTracker tracker = new TrajectoryTracker(16);
        assertEquals(Long.MAX_VALUE, tracker.worstCandidateEnterNanos());
        assertFalse(
                tracker.offerCandidate(
                        -1,
                        1000L,
                        10_000L,
                        100L,
                        50L,
                        16_000_000L,
                        500.0,
                        1000,
                        500_000_000L,
                        false,
                        true,
                        false));
        assertEquals(
                0,
                tracker.planSettlingCandidates(
                        0,
                        5,
                        6,
                        10,
                        6,
                        10,
                        6,
                        10,
                        1,
                        0,
                        0,
                        1000,
                        0L,
                        500.0,
                        500_000_000L,
                        500.0,
                        linearOracle,
                        1000L,
                        500L,
                        16_000_000L,
                        false,
                        50));

        // Saturated landing buffer (> 32 landing items) -> early break in display pass; also
        // backward
        // preload pass with display overlap trimming & worstCandidateEnterNanos break!
        final int forwardCount =
                tracker.planSettlingCandidates(
                        0,
                        3,
                        4,
                        40,
                        4,
                        60,
                        4,
                        80,
                        1,
                        0,
                        50,
                        500,
                        0L,
                        5000.0,
                        2_000_000_000L,
                        2000.0,
                        linearOracle,
                        1000L,
                        500L,
                        16_000_000L,
                        false,
                        100);
        assertEquals(TrajectoryTracker.MAX_CANDIDATES, forwardCount);
        assertTrue(tracker.isFullAtOrAboveTier(TrajectoryTracker.TIER_LANDING));
        assertTrue(tracker.candidateEnterNanos(0) >= 0L);
        assertTrue(tracker.worstCandidateEnterNanos() >= tracker.candidateEnterNanos(0));

        // Backward scroll with no landing range and preload overlapping display range (trimmed &
        // full).
        final int backwardCount =
                tracker.planSettlingCandidates(
                        90,
                        95,
                        -1,
                        -1,
                        80,
                        89,
                        10,
                        89,
                        -1,
                        0,
                        50,
                        500,
                        0L,
                        5000.0,
                        5_000_000_000L,
                        -1000.0,
                        linearOracle,
                        1000L,
                        500L,
                        16_000_000L,
                        false,
                        100);
        assertEquals(TrajectoryTracker.MAX_CANDIDATES, backwardCount);
        assertTrue(tracker.isCandidateWorkerOnly(backwardCount - 1));

        // Preload completely subsumed by display range -> preload pass exits via
        // effectiveLast < effectiveFirst; pos 3 (0px lead) enters TIER_DISPLAY and 4..8
        // TIER_PRELOAD.
        final int subsumed =
                tracker.planSettlingCandidates(
                        0,
                        2,
                        -1,
                        -1,
                        3,
                        10,
                        4,
                        8,
                        1,
                        0,
                        50,
                        500,
                        0L,
                        1000.0,
                        0L,
                        500.0,
                        null,
                        1000L,
                        500L,
                        16_000_000L,
                        false,
                        20);
        assertEquals(6, subsumed);
    }
}
