// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import mobi.parchment.engine.ScrollPhysicsEngine.TrajectoryOracle;
import mobi.parchment.engine.ScrollPhysicsEngine.TrajectoryTracker;
import org.junit.Test;

/** Pure-JVM edge branch tests for ScrollPhysicsKernel and TrajectoryPlannerKernel solvers. */
public final class TrajectoryPlannerEdgeTest {

    @Test
    public void scrollPhysicsKernelSplineEndSampleSpringBracketsAndFiniteGuards() {
        final ScrollPhysicsEngine engine = new ScrollPhysicsEngine();

        // Huge fling duration hits MAX_DURATION_NANOS (2_147_483_647_000_000L).
        engine.startFling(Double.MAX_VALUE, 1e-300, 160f, 0L);
        final long nearEnd = engine.durationNanos() - 1L;
        assertTrue(engine.positionAtNanos(nearEnd) > 0.0);
        assertTrue(engine.velocityAtNanos(nearEnd) >= 0.0);
        assertTrue(engine.step(nearEnd));
        assertTrue(engine.step(engine.durationNanos()));
        assertTrue(engine.isFinished());

        // Finite rawDurationMillis >= Integer.MAX_VALUE clamp in startFling.
        engine.startFling(1e12, 1e-6, 160f, 0L);
        assertEquals(Integer.MAX_VALUE, engine.durationMillis());

        // Spring bracket else-branch with t1 > 0 (settled at both t1 and t2):
        // a = 0, v0 = -15, omega = 20 -> b = 15, omegaB = 300, t1 = 0.05, t2 = 0.10.
        engine.startCriticalSpring(0.0, 0.0, -15.0, 20.0, 0L);
        assertFalse(engine.isFinished());
        assertTrue(engine.durationNanos() > 0L && engine.durationNanos() < 100_000_000L);

        // Spring bracket else-branch with t1 == 0 (settled at t2):
        // a = 0.55, v0 = 2.0, omega = 20 -> b = 9, omegaB = 180, t1 = 0, t2 = 7/180.
        engine.startCriticalSpring(0.0, 0.55, 2.0, 20.0, 0L);
        assertFalse(engine.isFinished());
        assertTrue(engine.durationNanos() > 0L && engine.durationNanos() < 50_000_000L);

        // isFiniteSpringCoefficients: b * MAX_SPRING_SECONDS infinite while b & omegaB are finite.
        engine.startCriticalSpring(0.0, 10.0, -1.0e308, 0.5, 0L);
        assertTrue(engine.isFinished());

        // isFiniteSpringCoefficients: omegaB * MAX_SPRING_SECONDS infinite while b*2.5 is finite.
        engine.startCriticalSpring(0.0, 10.0, -4.0e307, 2.0, 0L);
        assertTrue(engine.isFinished());

        // Direct clamp NaN branch via ScrollPhysicsKernel.chooseSnapOmega and safe elapsed
        // overflow.
        engine.startDecelerate(500.0, 200_000_000L, Long.MIN_VALUE + 10L);
        assertEquals(500.0, engine.positionAtNanos(Long.MAX_VALUE), 0.0);
        assertEquals(0.0, engine.velocityAtNanos(Long.MAX_VALUE), 0.0);
    }

    @Test
    public void trajectoryPlannerNewtonAndSecantSafeguardsCoverAllBracketTransitions() {
        final TrajectoryOracle unitOracle =
                new TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return timeNanos * 1e-6;
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        return 1000.0;
                    }
                };

        // Remaining duration <= 0 & absSpan < lead & infinite lead on both overloads.
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(10.0, 0L, 100.0, 0L, unitOracle));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        10.0, 0L, 100.0, 0L, unitOracle, 0.0, 100.0));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        Double.POSITIVE_INFINITY, 0L, 100.0, 1000L, unitOracle, 0.0, 100.0));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateEntryTimeNanos(
                        50.0, 0L, 100.0, 1000L, unitOracle, 0.0, 20.0));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateExitTimeNanos(
                        Double.POSITIVE_INFINITY, 50, 100, 0L, 500.0, 1000L, unitOracle));
        assertEquals(
                Long.MAX_VALUE,
                TrajectoryTracker.estimateExitTimeNanos(
                        Double.NaN, 50, 100, 0L, 500.0, 1000L, unitOracle, 0.0, 500.0));

        // Oracle with zero/negative velocity forces Newton skip; non-monotone offset values
        // force fHi <= fLo fallback, clamp(value < min), nextCandidate <= tLo, and >= tHi!
        final TrajectoryOracle tinyBracketLow =
                new TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return timeNanos == 1L ? 10.0 : 90.0;
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        return 0.0;
                    }
                };
        assertTrue(
                TrajectoryTracker.estimateEntryTimeNanos(
                                15.0, 0L, 100.0, 3L, tinyBracketLow, 0.0, 100.0)
                        >= 0L);

        // Velocity tiny/huge so newtonDouble lands inside (tLo, tHi) yet rounds to tLo or tHi!
        final TrajectoryOracle roundToBoundary =
                new TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return timeNanos <= 1L ? 10.0 : 80.0;
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        // -err / vel * 1e9 ~= -0.9 -> rounds to tLo when tCandidate = tLo + 1!
                        return 1.0e11;
                    }
                };
        assertTrue(
                TrajectoryTracker.estimateEntryTimeNanos(
                                79.0, 0L, 100.0, 3L, roundToBoundary, 0.0, 100.0)
                        >= 0L);

        // Oracle whose fMid drops below fLo on step 0 -> fHi == fLo -> secant hits `: 0.5`
        // AND loop end hits `tLo + ((tHi - tLo) >>> 1)`!
        final TrajectoryOracle invertedOracle =
                new TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return timeNanos == 5L ? 0.0 : (timeNanos > 5L ? -10.0 : 120.0);
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        return -500.0;
                    }
                };
        assertTrue(
                TrajectoryTracker.estimateEntryTimeNanos(
                                50.0, 0L, 100.0, 10L, invertedOracle, 0.0, 100.0)
                        >= 0L);

        // Oracle that forces nextCandidate <= tLo (tHi - tLo == 2, frac = 0.1 -> round(0.2) == 0)
        // and nextCandidate >= tHi (tHi - tLo == 2, frac = 0.9 -> round(1.8) == 2).
        final TrajectoryOracle narrowLow =
                new TrajectoryOracle() {
                    @Override
                    public double predictOffsetAtNanos(final long timeNanos) {
                        return timeNanos == 1L ? 0.0 : 95.0;
                    }

                    @Override
                    public double predictVelocityAtNanos(final long timeNanos) {
                        return Double.NaN;
                    }
                };
        assertTrue(
                TrajectoryTracker.estimateEntryTimeNanos(1.0, 0L, 100.0, 3L, narrowLow, 0.0, 100.0)
                        >= 0L);
        assertTrue(
                TrajectoryTracker.estimateEntryTimeNanos(94.0, 0L, 100.0, 3L, narrowLow, 0.0, 100.0)
                        >= 0L);

        // safeAddNanos non-overflowing negative delta and circular computeStepsAhead itemCount <=
        // 0.
        assertEquals(90L, TrajectoryTracker.safeAddNanos(100L, -10L));
        assertEquals(2, TrajectoryTracker.computeStepsAhead(8, 0, 5, true, true, 0));
    }

    @Test
    public void trajectoryPlannerLandingPriorityPreloadOverlapAndEarlyBreakBranches() {
        final TrajectoryTracker tracker = new TrajectoryTracker(16);

        // prioritizeLanding with remainingDurationNanos > 1.2s across speed/viewport guards:
        final long longRemaining = 2_000_000_000L;
        final long enter = 500_000_000L;
        final long exit = 900_000_000L;
        // viewport <= 0 -> does not prioritize landing; falls to TIER_DISPLAY
        tracker.beginPlan();
        assertTrue(
                tracker.offerCandidate(
                        1,
                        enter,
                        exit,
                        1000L,
                        500L,
                        16_000_000L,
                        9000.0,
                        0,
                        longRemaining,
                        true,
                        true,
                        false));
        assertEquals(TrajectoryTracker.TIER_DISPLAY, tracker.candidateTier(0));

        // NaN speed -> not prioritized
        tracker.beginPlan();
        assertTrue(
                tracker.offerCandidate(
                        2,
                        enter,
                        exit,
                        1000L,
                        500L,
                        16_000_000L,
                        Double.NaN,
                        500,
                        longRemaining,
                        true,
                        true,
                        false));
        assertEquals(TrajectoryTracker.TIER_DISPLAY, tracker.candidateTier(0));

        // Infinite speed -> not prioritized
        tracker.beginPlan();
        assertTrue(
                tracker.offerCandidate(
                        3,
                        enter,
                        exit,
                        1000L,
                        500L,
                        16_000_000L,
                        Double.POSITIVE_INFINITY,
                        500,
                        longRemaining,
                        true,
                        true,
                        false));
        assertEquals(TrajectoryTracker.TIER_DISPLAY, tracker.candidateTier(0));

        // Slow speed (<= 2.5 * 500 = 1250) -> not prioritized
        tracker.beginPlan();
        assertTrue(
                tracker.offerCandidate(
                        4,
                        enter,
                        exit,
                        1000L,
                        500L,
                        16_000_000L,
                        800.0,
                        500,
                        longRemaining,
                        true,
                        true,
                        false));
        assertEquals(TrajectoryTracker.TIER_DISPLAY, tracker.candidateTier(0));

        // Fast speed (> 2.5 * 500) -> prioritized as TIER_LANDING!
        tracker.beginPlan();
        assertTrue(
                tracker.offerCandidate(
                        5,
                        enter,
                        exit,
                        1000L,
                        500L,
                        16_000_000L,
                        2000.0,
                        500,
                        longRemaining,
                        true,
                        true,
                        false));
        assertEquals(TrajectoryTracker.TIER_LANDING, tracker.candidateTier(0));

        final TrajectoryOracle slowOracle =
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

        // 1. oracle != null with remainingDurationNanos <= 0 (hasOracleSpan == false)
        // 2. rangeLast < rangeFirst (landFirst=5, landLast=2)
        // 3. preload range extending BEFORE display range (forward) -> hits passTier==PRELOAD &&
        // inDisplay
        // 4. stepsAhead < 0 when display/preload range overlaps visible window [10, 15]
        final int count =
                tracker.planSettlingCandidates(
                        10,
                        15,
                        5,
                        2,
                        14,
                        20,
                        12,
                        25,
                        1,
                        0,
                        50,
                        500,
                        0L,
                        1000.0,
                        0L,
                        1000.0,
                        slowOracle,
                        1000L,
                        500L,
                        16_000_000L,
                        false,
                        50);
        assertTrue(count > 0);

        // Backward scroll with preload range starting above display range (preLast > dispLast)
        // AND no display range (-1, -1) in another call to hit dispFirst < 0 branch.
        final int backPreloadOverlap =
                tracker.planSettlingCandidates(
                        80,
                        85,
                        -1,
                        -1,
                        60,
                        75,
                        10,
                        78,
                        -1,
                        0,
                        50,
                        500,
                        0L,
                        5000.0,
                        5_000_000_000L,
                        -1000.0,
                        slowOracle,
                        1000L,
                        500L,
                        16_000_000L,
                        false,
                        100);
        assertEquals(TrajectoryTracker.MAX_CANDIDATES, backPreloadOverlap);

        final int noDisplay =
                tracker.planSettlingCandidates(
                        0,
                        2,
                        -1,
                        -1,
                        -1,
                        -1,
                        3,
                        60,
                        1,
                        0,
                        50,
                        500,
                        0L,
                        5000.0,
                        5_000_000_000L,
                        1000.0,
                        slowOracle,
                        1000L,
                        500L,
                        16_000_000L,
                        false,
                        100);
        assertEquals(TrajectoryTracker.MAX_CANDIDATES, noDisplay);

        // Circular mode with full landing & preload ranges skips the `!circular` early break.
        final int circularFull =
                tracker.planSettlingCandidates(
                        0,
                        2,
                        3,
                        38,
                        3,
                        45,
                        3,
                        50,
                        1,
                        0,
                        50,
                        500,
                        0L,
                        5000.0,
                        2_000_000_000L,
                        2000.0,
                        slowOracle,
                        1000L,
                        500L,
                        16_000_000L,
                        true,
                        60);
        assertEquals(TrajectoryTracker.MAX_CANDIDATES, circularFull);
    }
}
