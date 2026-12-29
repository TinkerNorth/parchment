// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.Test;

public final class EdgeAutoScrollMathTest {

    @Test
    public void pureGeometryAndSpeedCalculationsAreClampedAndFiniteSafe() {
        assertThat(EdgeAutoScrollMath.computeMaxSpeedPxPerSec(1f)).isEqualTo(960f);
        assertThat(EdgeAutoScrollMath.computeMaxSpeedPxPerSec(0.25f)).isEqualTo(480f);
        assertThat(EdgeAutoScrollMath.computeMaxSpeedPxPerSec(Float.NaN)).isEqualTo(960f);
        assertThat(EdgeAutoScrollMath.computeMaxSpeedPxPerSec(-2f)).isEqualTo(960f);

        assertThat(EdgeAutoScrollMath.computeEdgeZonePx(24, 400)).isEqualTo(48);
        assertThat(EdgeAutoScrollMath.computeEdgeZonePx(100, 200)).isEqualTo(50);
        assertThat(EdgeAutoScrollMath.computeEdgeZonePx(0, 200)).isZero();

        // Start edge zone [0..50): coordinate 0 -> proximity 1.0, direction +1; coordinate 25 ->
        // 0.5.
        assertThat(EdgeAutoScrollMath.computeProximity(0f, 400, 50)).isEqualTo(1f);
        assertThat(EdgeAutoScrollMath.computeProximity(25f, 400, 50))
                .isCloseTo(0.5f, within(1e-5f));
        assertThat(EdgeAutoScrollMath.computeDirection(25f, 400, 50)).isEqualTo(1);

        // Middle: proximity 0, direction 0.
        assertThat(EdgeAutoScrollMath.computeProximity(200f, 400, 50)).isZero();
        assertThat(EdgeAutoScrollMath.computeDirection(200f, 400, 50)).isZero();

        // End edge zone (350..400]: coordinate 375 -> proximity 0.5, direction -1; 450 -> 1.0.
        assertThat(EdgeAutoScrollMath.computeProximity(375f, 400, 50))
                .isCloseTo(0.5f, within(1e-5f));
        assertThat(EdgeAutoScrollMath.computeDirection(375f, 400, 50)).isEqualTo(-1);
        assertThat(EdgeAutoScrollMath.computeProximity(450f, 400, 50)).isEqualTo(1f);
        assertThat(EdgeAutoScrollMath.computeProximity(Float.NaN, 400, 50)).isZero();

        // Quadratic speed ramp.
        assertThat(EdgeAutoScrollMath.computeSpeedPxPerSec(0.5f, 1000f))
                .isCloseTo(250f, within(1e-4f));
        assertThat(EdgeAutoScrollMath.computeSpeedPxPerSec(1.5f, 1000f)).isEqualTo(1000f);

        // Clamped frame delta nanos.
        assertThat(EdgeAutoScrollMath.computeClampedFrameDeltaNanos(0L, 1_000_000_000L))
                .isEqualTo(EdgeAutoScrollMath.DEFAULT_FRAME_DELTA_NANOS);
        assertThat(EdgeAutoScrollMath.computeClampedFrameDeltaNanos(100L, 100L)).isZero();
        assertThat(EdgeAutoScrollMath.computeClampedFrameDeltaNanos(100L, 100L + 100_000_000L))
                .isEqualTo(EdgeAutoScrollMath.MAX_FRAME_DELTA_NANOS);
    }

    @Test
    public void statefulAccumulatorIntegratesSubpixelStepsAndResetsOnEdgeFlipOrStop() {
        final EdgeAutoScrollMath math = new EdgeAutoScrollMath();

        // Pointer inside middle -> inactive.
        assertThat(math.updatePointer(200f, 400, 25)).isFalse();
        assertThat(math.isActive()).isFalse();
        assertThat(math.step(1_000_000_000L, 960f, true))
                .isEqualTo(EdgeAutoScrollMath.STEP_STOPPED);

        // Pointer at start edge (coord=0, zone=50 -> proximity=1.0, dir=+1, speed=960 px/s).
        // First step uses DEFAULT_FRAME_DELTA_NANOS (16.666667ms -> 15.999999f => 15 px + 0.999999
        // remainder); second 16.666667ms frame carries the sub-pixel remainder -> 16 px.
        assertThat(math.updatePointer(0f, 400, 25)).isTrue();
        assertThat(math.direction()).isEqualTo(1);
        assertThat(math.step(1_000_000_000L, 960f, true)).isEqualTo(15);
        assertThat(math.step(1_016_666_667L, 960f, true)).isEqualTo(16);

        // Low proximity (45 in zone 50 -> proximity=0.10, speed=9.6 px/s) accumulates sub-pixel
        // steps (0.16 px on initial 16.67ms frame -> returns 0 while staying active).
        math.reset();
        assertThat(math.updatePointer(45f, 400, 25)).isTrue();
        assertThat(math.step(1_000_000_000L, 960f, true)).isZero();
        assertThat(math.step(1_001_000_000L, 960f, true)).isZero();

        // Flipping to trailing edge resets remainder & timestamp and scrolls negative.
        assertThat(math.updatePointer(400f, 400, 25)).isTrue();
        assertThat(math.direction()).isEqualTo(-1);
        assertThat(math.step(2_000_000_000L, 960f, true)).isEqualTo(-15);

        // Unscrollable direction returns STEP_STOPPED cleanly.
        assertThat(math.step(2_016_666_667L, 960f, false))
                .isEqualTo(EdgeAutoScrollMath.STEP_STOPPED);
    }
}
