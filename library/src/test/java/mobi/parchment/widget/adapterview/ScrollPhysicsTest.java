// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.view.ViewConfiguration;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import mobi.parchment.engine.ScrollPhysicsEngine;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

@RunWith(RobolectricTestRunner.class)
public final class ScrollPhysicsTest {

    private static final long FRAME_120HZ_NANOS = 8_333_333L;
    private static final long FRAME_240HZ_NANOS = 4_166_667L;
    private static final long BASE_TIME_NANOS = 10_000_000_000L;
    private static final float MDPI = 160f;
    private static final float XXHDPI_420 = 420f;
    private static final double DEFAULT_FRICTION = ViewConfiguration.getScrollFriction();

    @Test
    public void modeLinear_120HzAnd240Hz_producesConstantStepsWithZeroJitter() {
        for (final long frameNanos : new long[] {FRAME_120HZ_NANOS, FRAME_240HZ_NANOS}) {
            final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
            final double distance = 1200.0;
            final long durationNanos = 300_000_000L;
            physics.startLinear(distance, durationNanos, BASE_TIME_NANOS);

            final double expectedStep = distance * ((double) frameNanos / (double) durationNanos);
            final double expectedVelocity = distance / (durationNanos * 1e-9);
            double prevOffset = 0.0;
            int interiorFrames = 0;

            for (long now = BASE_TIME_NANOS + frameNanos;
                    now < BASE_TIME_NANOS + durationNanos;
                    now += frameNanos) {
                assertThat(physics.step(now)).isTrue();
                assertThat(physics.isFinished()).isFalse();
                final double delta = physics.currentOffset() - prevOffset;
                assertThat(delta).isCloseTo(expectedStep, within(1e-9));
                assertThat(physics.currentVelocity()).isCloseTo(expectedVelocity, within(1e-9));
                prevOffset = physics.currentOffset();
                interiorFrames++;
            }

            assertThat(interiorFrames).isGreaterThan(30);
            assertThat(physics.step(BASE_TIME_NANOS + durationNanos)).isTrue();
            assertThat(physics.isFinished()).isTrue();
            assertThat(physics.currentOffset()).isEqualTo(distance);
            assertThat(physics.currentVelocity()).isZero();
            assertThat(physics.step(BASE_TIME_NANOS + durationNanos + frameNanos)).isFalse();
        }
    }

    @Test
    public void modeDecelerate_120HzAnd240Hz_producesConstantSecondDifferenceWithZeroJitter() {
        for (final long frameNanos : new long[] {FRAME_120HZ_NANOS, FRAME_240HZ_NANOS}) {
            final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
            final double distance = 500.0;
            final long durationNanos = 298_000_000L;
            physics.startDecelerate(distance, durationNanos, BASE_TIME_NANOS);

            final double du = (double) frameNanos / (double) durationNanos;
            final double expectedSecondDiff = -2.0 * distance * du * du;
            double prevOffset = 0.0;
            double prevDelta = Double.NaN;
            double prevVelocity = Double.POSITIVE_INFINITY;
            int interiorFrames = 0;

            for (long now = BASE_TIME_NANOS + frameNanos;
                    now < BASE_TIME_NANOS + durationNanos;
                    now += frameNanos) {
                assertThat(physics.step(now)).isTrue();
                assertThat(physics.isFinished()).isFalse();
                final double delta = physics.currentOffset() - prevOffset;
                assertThat(delta).isPositive();
                if (!Double.isNaN(prevDelta)) {
                    assertThat(delta).isLessThan(prevDelta);
                    assertThat(delta - prevDelta).isCloseTo(expectedSecondDiff, within(1e-9));
                }
                assertThat(physics.currentVelocity()).isLessThan(prevVelocity);
                prevVelocity = physics.currentVelocity();
                prevDelta = delta;
                prevOffset = physics.currentOffset();
                interiorFrames++;
            }

            assertThat(interiorFrames).isGreaterThan(30);
            assertThat(physics.step(BASE_TIME_NANOS + durationNanos)).isTrue();
            assertThat(physics.isFinished()).isTrue();
            assertThat(physics.currentOffset()).isEqualTo(distance);
            assertThat(physics.currentVelocity()).isZero();
        }
    }

    @Test
    public void modeSplineFling_120HzAnd240Hz_deceleratesMonotonicallyWithZeroAlternation() {
        for (final long frameNanos : new long[] {FRAME_120HZ_NANOS, FRAME_240HZ_NANOS}) {
            final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
            physics.startFling(-2400.0, DEFAULT_FRICTION, XXHDPI_420, BASE_TIME_NANOS);

            final long durationNanos = physics.durationNanos();
            double prevOffset = 0.0;
            double prevAbsDelta = Double.POSITIVE_INFINITY;
            double prevAbsVelocity = Double.POSITIVE_INFINITY;
            int interiorFrames = 0;

            for (long now = BASE_TIME_NANOS + frameNanos;
                    now < BASE_TIME_NANOS + durationNanos;
                    now += frameNanos) {
                assertThat(physics.step(now)).isTrue();
                assertThat(physics.isFinished()).isFalse();
                final double delta = physics.currentOffset() - prevOffset;
                assertThat(delta).isNegative();
                final double absDelta = Math.abs(delta);
                assertThat(absDelta).isLessThanOrEqualTo(prevAbsDelta + 1e-9);
                final double absVelocity = Math.abs(physics.currentVelocity());
                assertThat(absVelocity).isLessThanOrEqualTo(prevAbsVelocity + 1e-6);
                prevAbsDelta = absDelta;
                prevAbsVelocity = absVelocity;
                prevOffset = physics.currentOffset();
                interiorFrames++;
            }

            assertThat(interiorFrames).isGreaterThan(60);
            assertThat(physics.step(BASE_TIME_NANOS + durationNanos)).isTrue();
            assertThat(physics.isFinished()).isTrue();
            assertThat(physics.currentOffset()).isEqualTo(physics.targetOffset());
            assertThat(physics.currentVelocity()).isZero();
        }
    }

    @Test
    public void modeCriticalSpring_120HzAnd240Hz_advancesSmoothlyWithZeroQuantizationAlternation() {
        for (final long frameNanos : new long[] {FRAME_120HZ_NANOS, FRAME_240HZ_NANOS}) {
            // Pure exponential mode (v0 = omega * A => B = 0): exact constant frame-to-frame ratio.
            final double omega = 18.0;
            final double distance = 250.0;
            final double v0 = omega * distance;
            final ScrollPhysicsEngine exponential = new ScrollPhysicsEngine();
            exponential.startCriticalSpring(0.0, distance, v0, omega, BASE_TIME_NANOS);

            final double expectedRatio = Math.exp(-omega * frameNanos * 1e-9);
            double prevOffset = 0.0;
            double prevDelta = Double.NaN;
            int expFrames = 0;
            long now = BASE_TIME_NANOS;
            while (!exponential.isFinished()) {
                now += frameNanos;
                assertThat(exponential.step(now)).isTrue();
                if (!exponential.isFinished()) {
                    final double delta = exponential.currentOffset() - prevOffset;
                    assertThat(delta).isPositive();
                    if (!Double.isNaN(prevDelta)) {
                        assertThat(delta / prevDelta).isCloseTo(expectedRatio, within(1e-9));
                    }
                    prevDelta = delta;
                    prevOffset = exponential.currentOffset();
                    expFrames++;
                }
            }
            assertThat(expFrames).isGreaterThan(25);
            assertThat(exponential.currentOffset()).isEqualTo(distance);

            // Release snap from rest (v0 = 0): single smooth acceleration peak, zero oscillation.
            final ScrollPhysicsEngine fromRest = new ScrollPhysicsEngine();
            fromRest.startCriticalSpring(0.0, 200.0, 0.0, 20.0, BASE_TIME_NANOS);
            prevOffset = 0.0;
            prevDelta = 0.0;
            boolean deceleratingPhase = false;
            int restFrames = 0;
            now = BASE_TIME_NANOS;
            while (!fromRest.isFinished()) {
                now += frameNanos;
                assertThat(fromRest.step(now)).isTrue();
                if (!fromRest.isFinished()) {
                    final double delta = fromRest.currentOffset() - prevOffset;
                    assertThat(delta).isPositive();
                    if (restFrames > 0) {
                        if (deceleratingPhase) {
                            assertThat(delta).isLessThan(prevDelta);
                        } else if (delta < prevDelta) {
                            deceleratingPhase = true;
                        }
                    }
                    prevDelta = delta;
                    prevOffset = fromRest.currentOffset();
                    restFrames++;
                }
            }
            assertThat(deceleratingPhase).isTrue();
            assertThat(restFrames).isGreaterThan(30);
            assertThat(fromRest.currentOffset()).isEqualTo(200.0);
        }
    }

    @Test
    public void splineFling_at160DpiAndDefaultFriction_matchesAospDuration555AndOffsetMinus194() {
        final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
        physics.startFling(-1000.0, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);

        assertThat(physics.mode()).isEqualTo(ScrollPhysicsEngine.MODE_SPLINE_FLING);
        assertThat(physics.isFinished()).isFalse();
        assertThat(physics.durationMillis()).isEqualTo(555);
        assertThat(physics.targetOffsetInt()).isEqualTo(-194);

        assertThat(physics.step(BASE_TIME_NANOS + physics.durationNanos())).isTrue();
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffsetInt()).isEqualTo(-194);
        assertThat(physics.currentVelocity()).isZero();
        assertThat(physics.subpixelResidual()).isZero();

        final ScrollPhysicsEngine forward = new ScrollPhysicsEngine();
        forward.startFling(1000.0, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);
        assertThat(forward.durationMillis()).isEqualTo(555);
        assertThat(forward.targetOffsetInt()).isEqualTo(194);
    }

    @Test
    public void splineFling_higherFrictionShortensThrowAndDuration() {
        final ScrollPhysicsEngine low = new ScrollPhysicsEngine();
        final ScrollPhysicsEngine high = new ScrollPhysicsEngine();

        low.startFling(4800.0, 0.005, MDPI, BASE_TIME_NANOS);
        high.startFling(4800.0, 0.08, MDPI, BASE_TIME_NANOS);

        assertThat(high.targetOffsetInt()).isPositive().isLessThan(low.targetOffsetInt());
        assertThat(high.durationNanos()).isPositive().isLessThan(low.durationNanos());
    }

    @Test
    public void splineFling_setFinalOffset_retargetsAndKeepsDurationUnchanged() {
        final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
        physics.startFling(-1000.0, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);
        final long originalDurationNanos = physics.durationNanos();

        physics.setFinalOffset(-231.0);

        assertThat(physics.targetOffsetInt()).isEqualTo(-231);
        assertThat(physics.targetOffset()).isEqualTo(-231.0);
        assertThat(physics.durationMillis()).isEqualTo(555);
        assertThat(physics.durationNanos()).isEqualTo(originalDurationNanos);

        assertThat(physics.step(BASE_TIME_NANOS + originalDurationNanos)).isTrue();
        assertThat(physics.currentOffsetInt()).isEqualTo(-231);
        assertThat(physics.currentOffset()).isEqualTo(-231.0);
        assertThat(physics.isFinished()).isTrue();
    }

    @Test
    public void splineFling_extremeVelocitiesAndBounds_clampSafelyWithinIntRange() {
        final ScrollPhysicsEngine hugePositive = new ScrollPhysicsEngine();
        hugePositive.startFling(1e15, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);
        assertThat(hugePositive.targetOffsetInt()).isEqualTo(Integer.MAX_VALUE);
        assertThat(Double.isFinite(hugePositive.targetOffset())).isTrue();
        assertThat(hugePositive.durationMillis()).isPositive();

        final ScrollPhysicsEngine hugeNegative = new ScrollPhysicsEngine();
        hugeNegative.startFling(-1e15, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);
        assertThat(hugeNegative.targetOffsetInt()).isEqualTo(Integer.MIN_VALUE);
        assertThat(Double.isFinite(hugeNegative.targetOffset())).isTrue();

        final ScrollPhysicsEngine maxDouble = new ScrollPhysicsEngine();
        maxDouble.startFling(-Double.MAX_VALUE, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);
        assertThat(maxDouble.targetOffsetInt()).isEqualTo(Integer.MIN_VALUE);

        hugeNegative.setFinalOffset(Integer.MIN_VALUE);
        assertThat(hugeNegative.targetOffsetInt()).isEqualTo(Integer.MIN_VALUE);
        assertThat(hugeNegative.step(BASE_TIME_NANOS + hugeNegative.durationNanos())).isTrue();
        assertThat(hugeNegative.currentOffsetInt()).isEqualTo(Integer.MIN_VALUE);

        hugePositive.setFinalOffset(Integer.MAX_VALUE);
        assertThat(hugePositive.targetOffsetInt()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    public void splineLut_hasValidEndpointsStrictMonotonicityAndStrictConcavity() {
        assertThat(ScrollPhysicsEngine.splinePositionSample(0)).isEqualTo(0f);
        assertThat(ScrollPhysicsEngine.splinePositionSample(100)).isEqualTo(1f);

        float prevPosSlope = Float.POSITIVE_INFINITY;
        for (int i = 0; i < 100; i++) {
            final float posSlope =
                    ScrollPhysicsEngine.splinePositionSample(i + 1)
                            - ScrollPhysicsEngine.splinePositionSample(i);
            assertThat(posSlope).isPositive().isLessThan(prevPosSlope);
            prevPosSlope = posSlope;
        }
    }

    @Test
    public void guardrails_backwardClockOverflowAndNonFiniteInputs_areSafe() {
        final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();

        // Non-finite and degenerate inputs finish cleanly at 0.
        physics.startDecelerate(Double.NaN, 200_000_000L, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffset()).isZero();

        physics.startLinear(Double.POSITIVE_INFINITY, 200_000_000L, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffset()).isZero();

        physics.startDecelerate(100.0, 0L, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffset()).isEqualTo(100.0);
        assertThat(physics.currentVelocity()).isZero();

        physics.startLinear(0.0, 200_000_000L, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.durationNanos()).isZero();

        physics.startFling(Double.NaN, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();
        physics.startFling(1000.0, -0.01, MDPI, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();
        physics.startFling(1000.0, DEFAULT_FRICTION, 0f, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();

        physics.startCriticalSpring(0.0, 100.0, Double.NaN, 15.0, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffset()).isEqualTo(100.0);

        physics.startCriticalSpring(0.0, 100.0, 0.0, -5.0, BASE_TIME_NANOS);
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffset()).isEqualTo(100.0);

        // Backward clock (nowNanos < startNanos) clamps elapsed to 0.
        physics.startLinear(100.0, 200_000_000L, BASE_TIME_NANOS);
        assertThat(physics.positionAtNanos(BASE_TIME_NANOS - 50_000_000L)).isZero();
        assertThat(physics.step(BASE_TIME_NANOS - 50_000_000L)).isTrue();
        assertThat(physics.currentOffset()).isZero();
        assertThat(physics.isFinished()).isFalse();

        // Long.MAX_VALUE subtraction overflow finishes cleanly instead of wrapping negative.
        physics.startDecelerate(150.0, 200_000_000L, -1_000_000L);
        assertThat(physics.positionAtNanos(Long.MAX_VALUE)).isEqualTo(150.0);
        assertThat(physics.velocityAtNanos(Long.MAX_VALUE)).isZero();
        assertThat(physics.step(Long.MAX_VALUE)).isTrue();
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffset()).isEqualTo(150.0);

        physics.startCriticalSpring(0.0, 200.0, 500.0, 18.0, Long.MIN_VALUE);
        assertThat(physics.positionAtNanos(1_000L)).isEqualTo(200.0);
        assertThat(physics.velocityAtNanos(1_000L)).isZero();
        assertThat(physics.step(1_000L)).isTrue();
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffset()).isEqualTo(200.0);
    }

    @Test
    public void criticalSpring_preservesExactC1PositionAndVelocityContinuityAtStart() {
        final ScrollPhysicsEngine spring = new ScrollPhysicsEngine();
        final double x0 = 42.75;
        final double target = 310.0;
        final double v0 = 1450.25;
        final double omega = 16.5;

        spring.startCriticalSpring(x0, target, v0, omega, BASE_TIME_NANOS);

        assertThat(spring.mode()).isEqualTo(ScrollPhysicsEngine.MODE_CRITICAL_SPRING);
        assertThat(spring.isFinished()).isFalse();
        assertThat(spring.currentOffset()).isEqualTo(x0);
        assertThat(spring.currentVelocity()).isCloseTo(v0, within(1e-9));
        assertThat(spring.positionAtNanos(BASE_TIME_NANOS)).isEqualTo(x0);
        assertThat(spring.velocityAtNanos(BASE_TIME_NANOS)).isCloseTo(v0, within(1e-9));

        // Verify right-hand derivative limit v(0+) matches v0 to tight numerical precision.
        final long tinyDtNanos = 1_000L; // 1 microsecond
        final double xPlus = spring.positionAtNanos(BASE_TIME_NANOS + tinyDtNanos);
        final double finiteDiffVelocity = (xPlus - x0) / (tinyDtNanos * 1e-9);
        assertThat(finiteDiffVelocity).isCloseTo(v0, within(0.1));
        assertThat(spring.velocityAtNanos(BASE_TIME_NANOS + 1L)).isCloseTo(v0, within(1e-3));
    }

    @Test
    public void criticalSpring_midFlingHandoff_preservesExactC1Continuity() {
        final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
        physics.startFling(-2200.0, DEFAULT_FRICTION, XXHDPI_420, BASE_TIME_NANOS);

        final long handoffNanos = BASE_TIME_NANOS + 120_000_000L;
        assertThat(physics.step(handoffNanos)).isTrue();
        final double handoffOffset = physics.currentOffset();
        final double handoffVelocity = physics.currentVelocity();
        final double snapTarget = Math.floor(handoffOffset / 192.0) * 192.0 - 192.0;
        final double omega =
                ScrollPhysicsEngine.chooseSnapOmega(
                        snapTarget - handoffOffset, handoffVelocity, XXHDPI_420);

        physics.startCriticalSpring(
                handoffOffset, snapTarget, handoffVelocity, omega, handoffNanos);

        assertThat(physics.positionAtNanos(handoffNanos)).isEqualTo(handoffOffset);
        assertThat(physics.velocityAtNanos(handoffNanos)).isCloseTo(handoffVelocity, within(1e-9));
        assertThat(physics.step(handoffNanos)).isTrue();
        assertThat(physics.currentOffset()).isEqualTo(handoffOffset);
        assertThat(physics.currentVelocity()).isCloseTo(handoffVelocity, within(1e-6));
    }

    @Test
    public void criticalSpring_movingTowardTarget_approachesMonotonicallyWithoutOvershoot() {
        // Forward direction: |v0| <= omega * |d| guarantees monotonic approach without overshoot.
        final ScrollPhysicsEngine forward = new ScrollPhysicsEngine();
        final double omega = ScrollPhysicsEngine.chooseSnapOmega(200.0, 1200.0, MDPI);
        forward.startCriticalSpring(0.0, 200.0, 1200.0, omega, BASE_TIME_NANOS);

        double prev = forward.currentOffset();
        long now = BASE_TIME_NANOS;
        while (!forward.isFinished()) {
            now += FRAME_240HZ_NANOS;
            assertThat(forward.step(now)).isTrue();
            assertThat(forward.currentOffset()).isGreaterThanOrEqualTo(prev);
            assertThat(forward.currentOffset()).isLessThanOrEqualTo(200.0);
            prev = forward.currentOffset();
        }
        assertThat(forward.currentOffset()).isEqualTo(200.0);
        assertThat(forward.currentVelocity()).isZero();
        assertThat(forward.subpixelResidual()).isZero();

        // Negative direction symmetry.
        final ScrollPhysicsEngine backward = new ScrollPhysicsEngine();
        final double negOmega = ScrollPhysicsEngine.chooseSnapOmega(-200.0, -1200.0, MDPI);
        backward.startCriticalSpring(0.0, -200.0, -1200.0, negOmega, BASE_TIME_NANOS);

        prev = backward.currentOffset();
        now = BASE_TIME_NANOS;
        while (!backward.isFinished()) {
            now += FRAME_240HZ_NANOS;
            assertThat(backward.step(now)).isTrue();
            assertThat(backward.currentOffset()).isLessThanOrEqualTo(prev);
            assertThat(backward.currentOffset()).isGreaterThanOrEqualTo(-200.0);
            prev = backward.currentOffset();
        }
        assertThat(backward.currentOffset()).isEqualTo(-200.0);
        assertThat(backward.currentVelocity()).isZero();
        assertThat(backward.subpixelResidual()).isZero();
    }

    @Test
    public void criticalSpring_opposingInitialVelocity_turnsAroundSmoothlyAndConverges() {
        final ScrollPhysicsEngine spring = new ScrollPhysicsEngine();
        final double omega = ScrollPhysicsEngine.chooseSnapOmega(100.0, -800.0, MDPI);
        spring.startCriticalSpring(0.0, 100.0, -800.0, omega, BASE_TIME_NANOS);

        double minOffset = 0.0;
        boolean turnedAround = false;
        double prevOffset = 0.0;
        long now = BASE_TIME_NANOS;
        while (!spring.isFinished()) {
            now += FRAME_240HZ_NANOS;
            assertThat(spring.step(now)).isTrue();
            final double current = spring.currentOffset();
            minOffset = Math.min(minOffset, current);
            if (!turnedAround && current > prevOffset) {
                turnedAround = true;
            } else if (turnedAround) {
                // After the single smooth turnaround, it converges monotonically without overshoot.
                assertThat(current).isGreaterThanOrEqualTo(prevOffset);
            }
            assertThat(current).isLessThanOrEqualTo(100.0);
            prevOffset = current;
        }

        assertThat(minOffset).isNegative();
        assertThat(turnedAround).isTrue();
        assertThat(spring.currentOffset()).isEqualTo(100.0);
        assertThat(spring.currentVelocity()).isZero();
        assertThat(spring.subpixelResidual()).isZero();
    }

    @Test
    public void criticalSpring_atTargetWithNonZeroVelocity_doesNotFinishEarlyAndReturns() {
        final ScrollPhysicsEngine spring = new ScrollPhysicsEngine();
        spring.startCriticalSpring(50.0, 50.0, 600.0, 18.0, BASE_TIME_NANOS);

        assertThat(spring.isFinished()).isFalse();
        assertThat(spring.durationNanos()).isPositive();

        double maxExcursion = 50.0;
        long now = BASE_TIME_NANOS;
        while (!spring.isFinished()) {
            now += FRAME_240HZ_NANOS;
            assertThat(spring.step(now)).isTrue();
            maxExcursion = Math.max(maxExcursion, spring.currentOffset());
        }
        assertThat(maxExcursion).isGreaterThan(55.0);
        assertThat(spring.currentOffset()).isEqualTo(50.0);
        assertThat(spring.currentVelocity()).isZero();
    }

    @Test
    public void criticalSpring_chooseSnapOmega_preventsVelocityBoostAndHighSpeedOvershoot() {
        // Release snap from rest stays within [MIN_SNAP_OMEGA, MAX_SNAP_OMEGA] and settles fast.
        final double omegaRest = ScrollPhysicsEngine.chooseSnapOmega(200.0, 0.0, MDPI);
        assertThat(omegaRest)
                .isBetween(ScrollPhysicsEngine.MIN_SNAP_OMEGA, ScrollPhysicsEngine.MAX_SNAP_OMEGA);
        final ScrollPhysicsEngine restSpring = new ScrollPhysicsEngine();
        restSpring.startCriticalSpring(0.0, 200.0, 0.0, omegaRest, BASE_TIME_NANOS);
        assertThat(restSpring.durationMillis()).isLessThan(400);

        // Same-direction snap caps omega at 2 * |v0| / |d| when >= MIN_SNAP_OMEGA so peak |v| <=
        // |v0| and zero target overshoot occurs.
        final ScrollPhysicsEngine sameDir = new ScrollPhysicsEngine();
        final double omega160 = ScrollPhysicsEngine.chooseSnapOmega(-194.0, -1000.0, MDPI);
        assertThat(omega160)
                .isBetween(ScrollPhysicsEngine.MIN_SNAP_OMEGA, ScrollPhysicsEngine.MAX_SNAP_OMEGA);
        sameDir.startCriticalSpring(0.0, -194.0, -1000.0, omega160, BASE_TIME_NANOS);
        long now = BASE_TIME_NANOS;
        while (!sameDir.isFinished()) {
            now += FRAME_240HZ_NANOS;
            assertThat(sameDir.step(now)).isTrue();
            assertThat(sameDir.currentOffset()).isBetween(-194.0, 0.0);
            assertThat(Math.abs(sameDir.currentVelocity())).isLessThanOrEqualTo(1000.0 + 1e-6);
        }

        // High-speed short snap exceeds MAX_SNAP_OMEGA up to MAX_HIGH_SPEED_SNAP_OMEGA so B never
        // flips sign and target overshoot stays strictly zero.
        final double highSpeedOmega =
                ScrollPhysicsEngine.chooseSnapOmega(-100.0, -5000.0, XXHDPI_420);
        assertThat(highSpeedOmega).isCloseTo(50.0, within(1e-9));
        final ScrollPhysicsEngine highSpeed = new ScrollPhysicsEngine();
        highSpeed.startCriticalSpring(0.0, -100.0, -5000.0, highSpeedOmega, BASE_TIME_NANOS);
        now = BASE_TIME_NANOS;
        while (!highSpeed.isFinished()) {
            now += FRAME_240HZ_NANOS;
            assertThat(highSpeed.step(now)).isTrue();
            assertThat(highSpeed.currentOffset()).isBetween(-100.0, 0.0);
            assertThat(Math.abs(highSpeed.currentVelocity())).isLessThanOrEqualTo(5000.0 + 1e-6);
        }

        // Extreme speed/distance ratio clamps cleanly at MAX_HIGH_SPEED_SNAP_OMEGA.
        assertThat(ScrollPhysicsEngine.chooseSnapOmega(-10.0, -50_000.0, XXHDPI_420))
                .isEqualTo(ScrollPhysicsEngine.MAX_HIGH_SPEED_SNAP_OMEGA);

        // Edge inputs for chooseSnapOmega remain cleanly bounded.
        for (final double omega :
                new double[] {
                    ScrollPhysicsEngine.chooseSnapOmega(0.0, 0.0, MDPI),
                    ScrollPhysicsEngine.chooseSnapOmega(0.0, 500.0, MDPI),
                    ScrollPhysicsEngine.chooseSnapOmega(2.0, 0.0, MDPI),
                    ScrollPhysicsEngine.chooseSnapOmega(10.0, 0.0, MDPI),
                    ScrollPhysicsEngine.chooseSnapOmega(5000.0, 0.0, XXHDPI_420),
                    ScrollPhysicsEngine.chooseSnapOmega(Double.NaN, Double.POSITIVE_INFINITY, -1f)
                }) {
            assertThat(omega)
                    .isBetween(
                            ScrollPhysicsEngine.MIN_SNAP_OMEGA, ScrollPhysicsEngine.MAX_SNAP_OMEGA);
        }
    }

    @Test
    public void step_retrogradeTimestampNeverRewindsWhileOracleQueriesStayPureReadOnly() {
        final ScrollPhysicsEngine[] instances = {
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine()
        };
        instances[0].startDecelerate(300.0, 260_000_000L, BASE_TIME_NANOS);
        instances[1].startLinear(-450.0, 220_000_000L, BASE_TIME_NANOS);
        instances[2].startFling(-1800.0, DEFAULT_FRICTION, XXHDPI_420, BASE_TIME_NANOS);
        instances[3].startCriticalSpring(15.0, -210.0, -950.0, 18.5, BASE_TIME_NANOS);

        for (final ScrollPhysicsEngine physics : instances) {
            final long t1 = BASE_TIME_NANOS + 80_000_000L;
            final long t2Earlier = BASE_TIME_NANOS + 30_000_000L;
            final long t3Later = BASE_TIME_NANOS + 120_000_000L;

            assertThat(physics.step(t1)).isTrue();
            final double offsetAtT1 = physics.currentOffset();
            final double velocityAtT1 = physics.currentVelocity();

            // Retrograde step must hold at max elapsed (t1) rather than rewinding.
            assertThat(physics.step(t2Earlier)).isTrue();
            assertThat(physics.currentOffset()).isEqualTo(offsetAtT1);
            assertThat(physics.currentVelocity()).isEqualTo(velocityAtT1);

            // Pure read-only oracle still evaluates the analytic curve at t2Earlier without
            // mutating step state or monotonic progress.
            final double oraclePosAtT2 = physics.positionAtNanos(t2Earlier);
            final double oracleVelAtT2 = physics.velocityAtNanos(t2Earlier);
            assertThat(oraclePosAtT2).isNotEqualTo(offsetAtT1);
            assertThat(physics.currentOffset()).isEqualTo(offsetAtT1);
            assertThat(physics.currentVelocity()).isEqualTo(velocityAtT1);
            assertThat(Double.isFinite(oracleVelAtT2)).isTrue();

            // Subsequent forward step advances cleanly to t3Later.
            assertThat(physics.step(t3Later)).isTrue();
            assertThat(physics.currentOffset()).isEqualTo(physics.positionAtNanos(t3Later));
            assertThat(physics.currentVelocity()).isEqualTo(physics.velocityAtNanos(t3Later));
        }
    }

    @Test
    public void criticalSpring_transientSettledWindow_doesNotFinishEarly() {
        // Case 1: starts at target with v0 = 15 > 10; passes transiently inside (0.5, 10) at 20 ms
        // before peaking past 0.55 px at 100 ms.
        final ScrollPhysicsEngine atTarget = new ScrollPhysicsEngine();
        atTarget.startCriticalSpring(0.0, 0.0, 15.0, 10.0, BASE_TIME_NANOS);
        assertThat(atTarget.durationNanos()).isGreaterThan(100_000_000L);
        assertThat(atTarget.step(BASE_TIME_NANOS + 20_000_000L)).isTrue();
        assertThat(atTarget.isFinished()).isFalse();
        assertThat(atTarget.currentOffset()).isPositive();
        assertThat(atTarget.step(BASE_TIME_NANOS + 100_000_000L)).isTrue();
        assertThat(atTarget.isFinished()).isFalse();
        assertThat(Math.abs(atTarget.currentOffset())).isGreaterThan(0.5);
        assertThat(atTarget.step(BASE_TIME_NANOS + atTarget.durationNanos())).isTrue();
        assertThat(atTarget.isFinished()).isTrue();
        assertThat(atTarget.currentOffset()).isZero();
        assertThat(atTarget.currentVelocity()).isZero();

        // Case 2: overshoots past target across zero-crossing near 54 ms before peaking near 95 ms.
        final ScrollPhysicsEngine crossing = new ScrollPhysicsEngine();
        crossing.startCriticalSpring(0.0, 1.0, 50.0, 15.0, BASE_TIME_NANOS);
        assertThat(crossing.durationNanos()).isGreaterThan(95_000_000L);
        assertThat(crossing.step(BASE_TIME_NANOS + 54_000_000L)).isTrue();
        assertThat(crossing.isFinished()).isFalse();
        assertThat(crossing.step(BASE_TIME_NANOS + 95_000_000L)).isTrue();
        assertThat(crossing.isFinished()).isFalse();
        assertThat(Math.abs(1.0 - crossing.currentOffset())).isGreaterThan(0.5);
        assertThat(crossing.step(BASE_TIME_NANOS + crossing.durationNanos())).isTrue();
        assertThat(crossing.isFinished()).isTrue();
        assertThat(crossing.currentOffset()).isEqualTo(1.0);
        assertThat(crossing.currentVelocity()).isZero();
    }

    @Test
    public void criticalSpring_zeroBBranch_settlesExactlyAtDurationNanos() {
        final ScrollPhysicsEngine spring = new ScrollPhysicsEngine();
        // B = omega * A - v0 = 18 * 250 - 4500 = 0.
        spring.startCriticalSpring(0.0, 250.0, 4500.0, 18.0, BASE_TIME_NANOS);

        final long duration = spring.durationNanos();
        assertThat(duration).isPositive();
        assertThat(spring.step(BASE_TIME_NANOS + duration - 1L)).isTrue();
        assertThat(spring.isFinished()).isFalse();

        assertThat(spring.positionAtNanos(BASE_TIME_NANOS + duration)).isEqualTo(250.0);
        assertThat(spring.velocityAtNanos(BASE_TIME_NANOS + duration)).isZero();
        assertThat(spring.step(BASE_TIME_NANOS + duration)).isTrue();
        assertThat(spring.isFinished()).isTrue();
        assertThat(spring.currentOffset()).isEqualTo(250.0);
        assertThat(spring.currentVelocity()).isZero();
        assertThat(Float.floatToRawIntBits(spring.subpixelResidual())).isZero();
    }

    @Test
    public void extremeFiniteInputs_overflowAndIntBoundaryOvershoot_staySafeAndBounded() {
        // Huge finite velocity / omega that overflow spring B or omega * B finish cleanly.
        final ScrollPhysicsEngine hugeVel = new ScrollPhysicsEngine();
        hugeVel.startCriticalSpring(0.0, 100.0, Double.MAX_VALUE, 10.0, BASE_TIME_NANOS);
        assertThat(hugeVel.isFinished()).isTrue();
        assertThat(hugeVel.currentOffset()).isEqualTo(100.0);
        assertThat(hugeVel.currentVelocity()).isZero();
        assertThat(Float.floatToRawIntBits(hugeVel.subpixelResidual())).isZero();

        final ScrollPhysicsEngine hugeOmega = new ScrollPhysicsEngine();
        hugeOmega.startCriticalSpring(0.0, 100.0, 0.0, Double.MAX_VALUE, BASE_TIME_NANOS);
        assertThat(hugeOmega.isFinished()).isTrue();
        assertThat(hugeOmega.currentOffset()).isEqualTo(100.0);

        final ScrollPhysicsEngine hugeBMinusV = new ScrollPhysicsEngine();
        hugeBMinusV.startCriticalSpring(0.0, 0.0, 1e308, 1.0, BASE_TIME_NANOS);
        assertThat(hugeBMinusV.isFinished()).isTrue();
        assertThat(hugeBMinusV.currentOffset()).isZero();

        // Retargeting an active spring into coefficient overflow completes cleanly without NaN.
        final ScrollPhysicsEngine retargetOverflow = new ScrollPhysicsEngine();
        retargetOverflow.startCriticalSpring(0.0, 100.0, 0.0, 1e300, BASE_TIME_NANOS);
        retargetOverflow.setFinalOffset(1_000_000_000.0);
        assertThat(Double.isFinite(retargetOverflow.currentOffset())).isTrue();
        assertThat(Double.isFinite(retargetOverflow.currentVelocity())).isTrue();
        assertThat(retargetOverflow.subpixelResidual()).isBetween(-0.5f, 0.5f);

        // Overshooting spring near Integer.MAX_VALUE / Integer.MIN_VALUE clamps currentOffset so
        // subpixelResidual remains strictly inside [-0.5f, +0.5f] on every frame.
        final ScrollPhysicsEngine nearMax = new ScrollPhysicsEngine();
        nearMax.startCriticalSpring(
                Integer.MAX_VALUE, Integer.MAX_VALUE, 5000.0, 15.0, BASE_TIME_NANOS);
        long now = BASE_TIME_NANOS;
        while (!nearMax.isFinished()) {
            now += FRAME_120HZ_NANOS;
            assertThat(nearMax.step(now)).isTrue();
            assertThat(nearMax.currentOffset())
                    .isBetween((double) Integer.MIN_VALUE, (double) Integer.MAX_VALUE);
            assertThat(nearMax.subpixelResidual()).isBetween(-0.5f, 0.5f);
            assertThat(nearMax.positionAtNanos(now))
                    .isBetween((double) Integer.MIN_VALUE, (double) Integer.MAX_VALUE);
        }

        final ScrollPhysicsEngine nearMin = new ScrollPhysicsEngine();
        nearMin.startCriticalSpring(
                Integer.MIN_VALUE, Integer.MIN_VALUE, -5000.0, 15.0, BASE_TIME_NANOS);
        now = BASE_TIME_NANOS;
        while (!nearMin.isFinished()) {
            now += FRAME_120HZ_NANOS;
            assertThat(nearMin.step(now)).isTrue();
            assertThat(nearMin.currentOffset())
                    .isBetween((double) Integer.MIN_VALUE, (double) Integer.MAX_VALUE);
            assertThat(nearMin.subpixelResidual()).isBetween(-0.5f, 0.5f);
        }

        // Negative underflow fling (-Double.MIN_VALUE) normalizes to +0.0, never -0.0.
        final ScrollPhysicsEngine tinyNegativeFling = new ScrollPhysicsEngine();
        tinyNegativeFling.startFling(-Double.MIN_VALUE, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);
        assertThat(tinyNegativeFling.isFinished()).isTrue();
        assertThat(Double.doubleToRawLongBits(tinyNegativeFling.currentOffset())).isZero();
        assertThat(Double.doubleToRawLongBits(tinyNegativeFling.targetOffset())).isZero();
    }

    @Test
    @Config(qualifiers = "420dpi")
    public void scrollAnimator_settleFlingWithSpring_420dpi_hasExactC1NoBoostNoOvershoot() {
        final Context context = ApplicationProvider.getApplicationContext();

        // Pixel 8 fling-snap: -2402 px/s snapped to -448 px must beat 400 ms with 1.0x peak |v|.
        final ScrollAnimator pixel8 = createSteppableAnimator(context);
        pixel8.flingBy(0f, -2402f);
        final int pixel8SplineDuration = pixel8.getDuration();
        pixel8.settleFlingWithSpring(-448);
        assertThat(pixel8.getDuration()).isLessThanOrEqualTo(400);
        assertThat(pixel8.getDuration()).isLessThan(pixel8SplineDuration);
        verifyMonotonicNoBoostNoOvershoot(pixel8, -448, -2402.0);

        // Slow, fast, and extreme flings at 420 dpi.
        for (final float velocity : new float[] {-500f, -5000f, -8000f, -12_000f}) {
            final ScrollAnimator animator = createSteppableAnimator(context);
            animator.flingBy(0f, velocity);
            final int splineDuration = animator.getDuration();
            final int naturalTarget = animator.getFinalOffset();
            animator.settleFlingWithSpring(naturalTarget);
            assertThat(animator.getDuration()).isLessThan(splineDuration);
            verifyMonotonicNoBoostNoOvershoot(animator, naturalTarget, velocity);
        }

        // Short boundary-clamped snap at high speed: -5000 px/s into -100 px -> 40 ms, 0 overshoot.
        final ScrollAnimator clamped = createSteppableAnimator(context);
        clamped.flingBy(0f, -5000f);
        clamped.settleFlingWithSpring(-100);
        assertThat(clamped.getDuration()).isEqualTo(40);
        verifyMonotonicNoBoostNoOvershoot(clamped, -100, -5000.0);

        // High-friction fling settles without overshoot or velocity boost.
        final ScrollAnimator highFriction = createSteppableAnimator(context);
        highFriction.setFlingFriction(0.15f);
        highFriction.flingBy(0f, -3000f);
        final int hfSplineDuration = highFriction.getDuration();
        final int hfTarget = highFriction.getFinalOffset();
        highFriction.settleFlingWithSpring(hfTarget);
        assertThat(highFriction.getDuration()).isLessThan(hfSplineDuration);
        verifyMonotonicNoBoostNoOvershoot(highFriction, hfTarget, -3000.0);
    }

    @Test
    public void scrollAnimator_settleFlingWithSpring_160dpi_handlesFastSlowOpposingAndTinyFlicks() {
        final Context context = ApplicationProvider.getApplicationContext();

        // Fast and slow same-direction flings at 160 dpi.
        for (final float velocity : new float[] {-500f, -1000f, -5000f, -8000f, -12_000f}) {
            final ScrollAnimator animator = createSteppableAnimator(context);
            animator.flingBy(0f, velocity);
            final int splineDuration = animator.getDuration();
            final int naturalTarget = animator.getFinalOffset();
            animator.settleFlingWithSpring(naturalTarget);
            assertThat(animator.getDuration()).isLessThan(splineDuration);
            verifyMonotonicNoBoostNoOvershoot(animator, naturalTarget, velocity);
        }

        // Tiny forward flick snapping across a larger gap falls back to critically-damped spring
        // with exact C1 launch velocity, crisp settle time, and zero target overshoot.
        final ScrollAnimator tinyFlick = createSteppableAnimator(context);
        tinyFlick.flingBy(0f, -50f);
        tinyFlick.settleFlingWithSpring(-200);
        assertThat(tinyFlick.getDuration()).isLessThan(500);
        assertThat((double) tinyFlick.getCurrentSignedVelocity()).isCloseTo(-50.0, within(1e-3));
        long now = BASE_TIME_NANOS;
        double prev = 0.0;
        while (!tinyFlick.isFinished()) {
            now += FRAME_120HZ_NANOS;
            assertThat(tinyFlick.computeScrollOffset(now)).isTrue();
            assertThat(tinyFlick.getCurrentExactOffset()).isLessThanOrEqualTo(prev + 1e-9);
            assertThat(tinyFlick.getCurrentExactOffset()).isGreaterThanOrEqualTo(-200.0);
            prev = tinyFlick.getCurrentExactOffset();
        }
        assertThat(tinyFlick.getCurrrentOffset()).isEqualTo(-200);
        assertThat(tinyFlick.getSubpixelResidual()).isZero();

        // Opposite-sign snap reverses smoothly with C1 continuity and zero overshoot past target.
        final ScrollAnimator opposing = createSteppableAnimator(context);
        opposing.flingBy(0f, -300f);
        opposing.settleFlingWithSpring(50);
        assertThat((double) opposing.getCurrentSignedVelocity()).isCloseTo(-300.0, within(1e-3));
        now = BASE_TIME_NANOS;
        double minOffset = 0.0;
        while (!opposing.isFinished()) {
            now += FRAME_240HZ_NANOS;
            assertThat(opposing.computeScrollOffset(now)).isTrue();
            final double current = opposing.getCurrentExactOffset();
            minOffset = Math.min(minOffset, current);
            assertThat(current).isLessThanOrEqualTo(50.0);
        }
        assertThat(minOffset).isNegative();
        assertThat(opposing.getCurrrentOffset()).isEqualTo(50);
        assertThat(opposing.getSubpixelResidual()).isZero();

        // Non-finite fling velocity is sanitized safely before spring settle.
        final ScrollAnimator nanFling = createSteppableAnimator(context);
        nanFling.flingBy(0f, Float.NaN);
        nanFling.settleFlingWithSpring(80);
        assertThat(Double.isFinite(nanFling.getCurrentSignedVelocity())).isTrue();
        now = BASE_TIME_NANOS;
        while (!nanFling.isFinished()) {
            now += FRAME_120HZ_NANOS;
            nanFling.computeScrollOffset(now);
        }
        assertThat(nanFling.getCurrrentOffset()).isEqualTo(80);
    }

    private static ScrollAnimator createSteppableAnimator(final Context context) {
        return new ScrollAnimator(context, true, () -> BASE_TIME_NANOS);
    }

    private static void verifyMonotonicNoBoostNoOvershoot(
            final ScrollAnimator animator, final int target, final double launchVelocity) {
        final double absLaunch = Math.abs(launchVelocity);
        assertThat((double) animator.getCurrentSignedVelocity())
                .isCloseTo(launchVelocity, within(1e-2));
        long now = BASE_TIME_NANOS;
        double prevOffset = 0.0;
        double prevAbsVelocity = absLaunch;
        while (!animator.isFinished()) {
            now += FRAME_240HZ_NANOS;
            assertThat(animator.computeScrollOffset(now)).isTrue();
            final double offset = animator.getCurrentExactOffset();
            final double absVelocity = Math.abs(animator.getCurrentSignedVelocity());
            if (target < 0) {
                assertThat(offset).isLessThanOrEqualTo(prevOffset + 1e-9);
                assertThat(offset).isGreaterThanOrEqualTo(target);
            } else {
                assertThat(offset).isGreaterThanOrEqualTo(prevOffset - 1e-9);
                assertThat(offset).isLessThanOrEqualTo(target);
            }
            assertThat(absVelocity).isLessThanOrEqualTo(absLaunch + 1e-2);
            assertThat(absVelocity).isLessThanOrEqualTo(prevAbsVelocity + 1e-2);
            prevOffset = offset;
            prevAbsVelocity = absVelocity;
        }
        assertThat(animator.getCurrrentOffset()).isEqualTo(target);
        assertThat(animator.getCurrentSignedVelocity()).isZero();
        assertThat(Float.floatToRawIntBits(animator.getSubpixelResidual())).isZero();
    }

    @Test
    public void criticalSpring_estimatedDurationMatchesActualStepSettleAndRespectsSafetyCap() {
        final double[][] cases = {
            {0.0, 194.0, 1000.0, 22.0},
            {0.0, 100.0, 0.0, 18.0},
            {0.0, 100.0, -800.0, 20.0},
            {0.0, 100.0, 2000.0, 20.0},
            {0.0, 50.0, 2500.0, 16.0},
            {50.0, 50.0, 500.0, 18.0},
            {0.0, 1.0, 0.0, 15.0}
        };

        for (final double[] c : cases) {
            final ScrollPhysicsEngine spring = new ScrollPhysicsEngine();
            spring.startCriticalSpring(c[0], c[1], c[2], c[3], BASE_TIME_NANOS);
            final long estimatedNanos = spring.durationNanos();
            assertThat(estimatedNanos).isPositive();

            long now = BASE_TIME_NANOS;
            while (!spring.isFinished()) {
                now += FRAME_240HZ_NANOS;
                spring.step(now);
            }
            final long actualElapsedNanos = now - BASE_TIME_NANOS;
            assertThat(actualElapsedNanos).isGreaterThanOrEqualTo(estimatedNanos - 1_000L);
            assertThat(actualElapsedNanos - estimatedNanos).isLessThanOrEqualTo(FRAME_240HZ_NANOS);
        }

        // Safety cap terminates extreme low-omega huge-distance spring at MAX_SPRING_SECONDS.
        final ScrollPhysicsEngine slow = new ScrollPhysicsEngine();
        slow.startCriticalSpring(0.0, 100_000.0, 0.0, 1.0, BASE_TIME_NANOS);
        assertThat(slow.durationMillis())
                .isEqualTo((int) (ScrollPhysicsEngine.MAX_SPRING_SECONDS * 1000));
        final long capNanos = Math.round(ScrollPhysicsEngine.MAX_SPRING_SECONDS * 1_000_000_000.0);
        assertThat(slow.step(BASE_TIME_NANOS + capNanos)).isTrue();
        assertThat(slow.isFinished()).isTrue();
        assertThat(slow.currentOffset()).isEqualTo(100_000.0);
        assertThat(slow.currentVelocity()).isZero();
    }

    @Test
    public void subpixelResidual_inAllModes_isBoundedReconstructsOffsetAndZeroesAtRest() {
        final ScrollPhysicsEngine[] instances = {
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine()
        };
        instances[0].startDecelerate(213.7, 250_000_000L, BASE_TIME_NANOS);
        instances[1].startLinear(-317.3, 250_000_000L, BASE_TIME_NANOS);
        instances[2].startFling(-1350.0, DEFAULT_FRICTION, MDPI, BASE_TIME_NANOS);
        instances[3].startCriticalSpring(12.3, 240.6, 900.0, 19.0, BASE_TIME_NANOS);

        for (final ScrollPhysicsEngine physics : instances) {
            long now = BASE_TIME_NANOS;
            int activeFractionalFrames = 0;
            while (!physics.isFinished()) {
                now += FRAME_120HZ_NANOS;
                assertThat(physics.step(now)).isTrue();
                final float residual = physics.subpixelResidual();
                assertThat(residual).isBetween(-0.5f, 0.5f);
                if (!physics.isFinished()) {
                    final double reconstructed = physics.currentOffsetInt() + (double) residual;
                    assertThat(reconstructed).isCloseTo(physics.currentOffset(), within(1e-4));
                    if (Math.abs(residual) > 1e-4f) {
                        activeFractionalFrames++;
                    }
                } else {
                    assertThat(Float.floatToRawIntBits(residual)).isZero();
                }
            }
            assertThat(activeFractionalFrames).isGreaterThan(10);
            assertThat(Float.floatToRawIntBits(physics.subpixelResidual())).isZero();
        }

        // forceFinished(true) mid-flight immediately zeroes subpixelResidual and velocity.
        final ScrollPhysicsEngine interrupted = new ScrollPhysicsEngine();
        interrupted.startLinear(100.0, 300_000_000L, BASE_TIME_NANOS);
        assertThat(interrupted.step(BASE_TIME_NANOS + FRAME_120HZ_NANOS)).isTrue();
        assertThat(Math.abs(interrupted.subpixelResidual())).isGreaterThan(0.01f);

        interrupted.forceFinished(true);
        assertThat(interrupted.isFinished()).isTrue();
        assertThat(Float.floatToRawIntBits(interrupted.subpixelResidual())).isZero();
        assertThat(interrupted.currentVelocity()).isZero();
        assertThat(interrupted.step(BASE_TIME_NANOS + 2 * FRAME_120HZ_NANOS)).isFalse();
    }

    @Test
    public void oracleQueries_inAllModes_arePureReadOnlyAndMatchStepIdentically() {
        final ScrollPhysicsEngine[] instances = {
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine(),
            new ScrollPhysicsEngine()
        };
        instances[0].startDecelerate(300.0, 260_000_000L, BASE_TIME_NANOS);
        instances[1].startLinear(-450.0, 220_000_000L, BASE_TIME_NANOS);
        instances[2].startFling(-1800.0, DEFAULT_FRICTION, XXHDPI_420, BASE_TIME_NANOS);
        instances[3].startCriticalSpring(15.0, -210.0, -950.0, 18.5, BASE_TIME_NANOS);

        for (final ScrollPhysicsEngine physics : instances) {
            final double initialOffset = physics.currentOffset();
            final double initialVelocity = physics.currentVelocity();
            final boolean initialFinished = physics.isFinished();
            final long initialDuration = physics.durationNanos();
            final float initialResidual = physics.subpixelResidual();

            final long[] sampleTimes = {
                BASE_TIME_NANOS - 10_000_000L,
                BASE_TIME_NANOS,
                BASE_TIME_NANOS + FRAME_120HZ_NANOS,
                BASE_TIME_NANOS + initialDuration / 3,
                BASE_TIME_NANOS + (initialDuration * 2) / 3,
                BASE_TIME_NANOS + initialDuration + 50_000_000L
            };
            final double[] oraclePositions = new double[sampleTimes.length];
            final double[] oracleVelocities = new double[sampleTimes.length];

            for (int i = 0; i < sampleTimes.length; i++) {
                oraclePositions[i] = physics.positionAtNanos(sampleTimes[i]);
                oracleVelocities[i] = physics.velocityAtNanos(sampleTimes[i]);
            }

            // Confirm zero state mutation from arbitrary oracle queries.
            assertThat(physics.currentOffset()).isEqualTo(initialOffset);
            assertThat(physics.currentVelocity()).isEqualTo(initialVelocity);
            assertThat(physics.isFinished()).isEqualTo(initialFinished);
            assertThat(physics.durationNanos()).isEqualTo(initialDuration);
            assertThat(physics.subpixelResidual()).isEqualTo(initialResidual);

            // Stepping through those exact timestamps produces identical values.
            for (int i = 0; i < sampleTimes.length; i++) {
                assertThat(physics.step(sampleTimes[i])).isTrue();
                assertThat(physics.currentOffset()).isEqualTo(oraclePositions[i]);
                assertThat(physics.currentVelocity()).isEqualTo(oracleVelocities[i]);
            }
            assertThat(physics.isFinished()).isTrue();
        }
    }

    @Test
    public void idleMode_reportsZeroOffsetZeroVelocityAndFinished() {
        final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();

        assertThat(physics.mode()).isEqualTo(ScrollPhysicsEngine.MODE_IDLE);
        assertThat(physics.isFinished()).isTrue();
        assertThat(physics.currentOffset()).isZero();
        assertThat(physics.currentOffsetInt()).isZero();
        assertThat(physics.subpixelResidual()).isZero();
        assertThat(physics.currentVelocity()).isZero();
        assertThat(physics.targetOffset()).isZero();
        assertThat(physics.targetOffsetInt()).isZero();
        assertThat(physics.durationMillis()).isZero();
        assertThat(physics.durationNanos()).isZero();
        assertThat(physics.positionAtNanos(BASE_TIME_NANOS)).isZero();
        assertThat(physics.velocityAtNanos(BASE_TIME_NANOS)).isZero();
        assertThat(physics.step(BASE_TIME_NANOS)).isFalse();

        // forceFinished(false) cannot resurrect an unstarted IDLE physics instance.
        physics.forceFinished(false);
        assertThat(physics.isFinished()).isTrue();
    }

    @Test
    @Config(sdk = 35)
    public void vsyncFrameScheduler_api35_usesVsyncCallbackDeduplicatesCancelsAndReschedules() {
        final RecordingFrameListener listener = new RecordingFrameListener();
        final VsyncFrameScheduler scheduler = new VsyncFrameScheduler(listener);

        assertThat(scheduler.usesVsyncCallback()).isTrue();
        assertThat(scheduler.isScheduled()).isFalse();

        // Deduplication before delivery.
        assertThat(scheduler.requestFrame()).isTrue();
        assertThat(scheduler.isScheduled()).isTrue();
        assertThat(scheduler.requestFrame()).isFalse();

        // Cancel drops the pending callback cleanly.
        scheduler.cancel();
        assertThat(scheduler.isScheduled()).isFalse();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(listener.mCallCount).isZero();

        // Schedule and re-schedule inside onVsyncFrame.
        listener.mRescheduleRemaining = 1;
        listener.mScheduler = scheduler;
        assertThat(scheduler.requestFrame()).isTrue();

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(listener.mCallCount).isEqualTo(2);
        assertThat(listener.mScheduledOnEntryCount).isZero();
        assertThat(listener.mLastRescheduleAccepted).isTrue();
        assertThat(listener.mScheduledAfterReschedule).isTrue();
        assertThat(scheduler.isScheduled()).isFalse();
        assertThat(listener.mLastFrameTimeNanos).isPositive();
        assertThat(listener.mLastPresentationTimeNanos)
                .isGreaterThanOrEqualTo(listener.mLastFrameTimeNanos);
        assertThat(scheduler.lastFrameTimeNanos()).isEqualTo(listener.mLastFrameTimeNanos);
        assertThat(scheduler.lastPresentationTimeNanos())
                .isEqualTo(listener.mLastPresentationTimeNanos);
        assertThat(scheduler.lastDeadlineNanos()).isEqualTo(listener.mLastDeadlineNanos);

        // Next frame after clock advance delivers a strictly larger timestamp.
        final long previousFrameTime = listener.mLastFrameTimeNanos;
        ShadowSystemClock.advanceBy(Duration.ofMillis(16));
        assertThat(scheduler.requestFrame()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(listener.mCallCount).isEqualTo(3);
        assertThat(scheduler.isScheduled()).isFalse();
        assertThat(listener.mLastFrameTimeNanos).isGreaterThan(previousFrameTime);
    }

    @Test
    @Config(sdk = 31)
    public void vsyncFrameScheduler_api31_usesFrameCallbackDeduplicatesCancelsAndReschedules() {
        final RecordingFrameListener listener = new RecordingFrameListener();
        final VsyncFrameScheduler scheduler = new VsyncFrameScheduler(listener);

        assertThat(scheduler.usesVsyncCallback()).isFalse();
        assertThat(scheduler.isScheduled()).isFalse();

        assertThat(scheduler.requestFrame()).isTrue();
        assertThat(scheduler.requestFrame()).isFalse();
        assertThat(scheduler.isScheduled()).isTrue();

        scheduler.cancel();
        assertThat(scheduler.isScheduled()).isFalse();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(listener.mCallCount).isZero();

        listener.mRescheduleRemaining = 1;
        listener.mScheduler = scheduler;
        assertThat(scheduler.requestFrame()).isTrue();

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(listener.mCallCount).isEqualTo(2);
        assertThat(listener.mScheduledOnEntryCount).isZero();
        assertThat(listener.mLastRescheduleAccepted).isTrue();
        assertThat(listener.mScheduledAfterReschedule).isTrue();
        assertThat(scheduler.isScheduled()).isFalse();
        assertThat(listener.mLastFrameTimeNanos).isPositive();
        assertThat(listener.mLastPresentationTimeNanos).isEqualTo(listener.mLastFrameTimeNanos);
        assertThat(listener.mLastDeadlineNanos).isZero();
        assertThat(scheduler.lastPresentationTimeNanos()).isEqualTo(scheduler.lastFrameTimeNanos());
        assertThat(scheduler.lastDeadlineNanos()).isZero();

        final long previousFrameTime = listener.mLastFrameTimeNanos;
        ShadowSystemClock.advanceBy(Duration.ofMillis(16));
        assertThat(scheduler.requestFrame()).isTrue();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(listener.mCallCount).isEqualTo(3);
        assertThat(scheduler.isScheduled()).isFalse();
        assertThat(listener.mLastFrameTimeNanos).isGreaterThan(previousFrameTime);
    }

    @Test
    @Config(sdk = 35)
    public void vsyncFrameScheduler_dispatchFrameForTest_drivesDeterministic120HzAnd240HzPhysics() {
        for (final long intervalNanos : new long[] {FRAME_120HZ_NANOS, FRAME_240HZ_NANOS}) {
            final ScrollPhysicsEngine physics = new ScrollPhysicsEngine();
            physics.startLinear(600.0, 200_000_000L, BASE_TIME_NANOS);
            final double expectedStep = 600.0 * ((double) intervalNanos / 200_000_000.0);

            final PhysicsDrivingListener driver = new PhysicsDrivingListener(physics, expectedStep);
            final VsyncFrameScheduler scheduler = new VsyncFrameScheduler(driver);
            driver.mScheduler = scheduler;

            assertThat(scheduler.requestFrame()).isTrue();
            long presentation = BASE_TIME_NANOS;
            while (!physics.isFinished()) {
                presentation += intervalNanos;
                final long frameTime = presentation - intervalNanos;
                final long deadline = frameTime + intervalNanos - 1_000_000L;
                scheduler.dispatchFrameForTest(presentation, frameTime, deadline);
                assertThat(scheduler.lastPresentationTimeNanos()).isEqualTo(presentation);
                assertThat(scheduler.lastFrameTimeNanos()).isEqualTo(frameTime);
                assertThat(scheduler.lastDeadlineNanos()).isEqualTo(deadline);
            }

            assertThat(scheduler.isScheduled()).isFalse();
            assertThat(driver.mActiveFrames).isGreaterThan(20);
            assertThat(physics.currentOffset()).isEqualTo(600.0);

            // Idling the looper after test-driven dispatch must not double-deliver cancelled hooks.
            final int totalBeforeIdle = driver.mTotalCallbacks;
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(driver.mTotalCallbacks).isEqualTo(totalBeforeIdle);
        }
    }

    @Test
    @Config(sdk = 31)
    public void vsyncFrameScheduler_dispatchFrameForTest_fallsBackWhenPresentationNonPositive() {
        final RecordingFrameListener listener = new RecordingFrameListener();
        final VsyncFrameScheduler scheduler = new VsyncFrameScheduler(listener);

        assertThat(scheduler.requestFrame()).isTrue();
        scheduler.dispatchFrameForTest(0L, 50_000_000L, 58_000_000L);

        assertThat(scheduler.isScheduled()).isFalse();
        assertThat(listener.mCallCount).isEqualTo(1);
        assertThat(listener.mLastPresentationTimeNanos).isEqualTo(50_000_000L);
        assertThat(listener.mLastFrameTimeNanos).isEqualTo(50_000_000L);
        assertThat(listener.mLastDeadlineNanos).isEqualTo(58_000_000L);

        // Pending Choreographer callback was removed so idling does not fire a second frame.
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(listener.mCallCount).isEqualTo(1);

        // Stale/sentinel presentation timestamp earlier than frameTimeNanos also falls back.
        scheduler.dispatchFrameForTest(1L, 66_000_000L, 74_000_000L);
        assertThat(listener.mCallCount).isEqualTo(2);
        assertThat(listener.mLastPresentationTimeNanos).isEqualTo(66_000_000L);

        // Negative deadlineNanos clamps cleanly to 0L.
        scheduler.dispatchFrameForTest(82_000_000L, 74_000_000L, -500L);
        assertThat(listener.mCallCount).isEqualTo(3);
        assertThat(listener.mLastDeadlineNanos).isZero();
        assertThat(scheduler.lastDeadlineNanos()).isZero();
    }

    private static final class RecordingFrameListener implements VsyncFrameScheduler.FrameListener {
        private VsyncFrameScheduler mScheduler;
        private int mRescheduleRemaining;
        private int mCallCount;
        private int mScheduledOnEntryCount;
        private boolean mLastRescheduleAccepted;
        private boolean mScheduledAfterReschedule;
        private long mLastPresentationTimeNanos;
        private long mLastFrameTimeNanos;
        private long mLastDeadlineNanos;

        @Override
        public void onVsyncFrame(
                final long presentationTimeNanos,
                final long frameTimeNanos,
                final long deadlineNanos) {
            if (mScheduler != null && mScheduler.isScheduled()) {
                mScheduledOnEntryCount++;
            }
            mCallCount++;
            mLastPresentationTimeNanos = presentationTimeNanos;
            mLastFrameTimeNanos = frameTimeNanos;
            mLastDeadlineNanos = deadlineNanos;
            if (mRescheduleRemaining > 0 && mScheduler != null) {
                mRescheduleRemaining--;
                mLastRescheduleAccepted = mScheduler.requestFrame();
                mScheduledAfterReschedule = mScheduler.isScheduled();
            }
        }
    }

    private static final class PhysicsDrivingListener implements VsyncFrameScheduler.FrameListener {
        private final ScrollPhysicsEngine mPhysics;
        private final double mExpectedStep;
        private VsyncFrameScheduler mScheduler;
        private double mPreviousOffset;
        private int mActiveFrames;
        private int mTotalCallbacks;

        private PhysicsDrivingListener(
                final ScrollPhysicsEngine physics, final double expectedStep) {
            mPhysics = physics;
            mExpectedStep = expectedStep;
        }

        @Override
        public void onVsyncFrame(
                final long presentationTimeNanos,
                final long frameTimeNanos,
                final long deadlineNanos) {
            mTotalCallbacks++;
            assertThat(mPhysics.step(presentationTimeNanos)).isTrue();
            if (!mPhysics.isFinished()) {
                final double delta = mPhysics.currentOffset() - mPreviousOffset;
                assertThat(delta).isCloseTo(mExpectedStep, within(1e-9));
                mPreviousOffset = mPhysics.currentOffset();
                mActiveFrames++;
                assertThat(mScheduler.requestFrame()).isTrue();
            }
        }
    }
}
