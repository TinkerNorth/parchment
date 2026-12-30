// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class CarouselEpochTest {
    @Test
    public void nearestOccurrenceAtBothEndsStillHasRequestedPosition() {
        final CarouselEngine engine =
                CarouselEngine.create(400, 8, 170, 48, CarouselEngine.Preset.FULL_SCREEN, 3, true);
        final long last = engine.maxScroll();
        final long step = engine.step();
        assertEquals(last - 2L * step, engine.nearestFocalScroll(1, last));
        assertEquals(last - step, engine.nearestFocalScroll(-1, Long.MAX_VALUE));
        assertEquals(last, engine.nearestFocalScroll(0, Long.MAX_VALUE));
        assertEquals(2L * step, engine.nearestFocalScroll(2, Long.MIN_VALUE));
        assertEquals(step, engine.nearestFocalScroll(1, -1L));
        assertEquals(0L, engine.nearestFocalScroll(0, 0L));
    }

    @Test
    public void tiesPreferTheCurrentCycleAndUnboundedViewsCanCrossZero() {
        final CarouselEngine engine =
                CarouselEngine.create(400, 8, 170, 48, CarouselEngine.Preset.FULL_SCREEN, 4, true);
        final long period = engine.periodLength();
        final long half = period / 2L;
        assertEquals(period, engine.nearestFocalScroll(0, period + half));
        assertEquals(period + half, engine.nearestFocalScroll(2, period));
        assertEquals(period * 2L, engine.nearestFocalScroll(0, period + half + 1L));
        assertEquals(half, engine.nearestFocalScroll(2, period - 1L));

        final CarouselEngine signed =
                CarouselEngine.createUnboundedCircular(
                        400, 8, 170, 48, CarouselEngine.Preset.FULL_SCREEN, 4, true);
        assertEquals(-signed.step(), signed.nearestFocalScroll(3, 0L));
        assertEquals(-period, signed.nearestFocalScroll(0, -period + 1L));
    }

    @Test
    public void fullScreenGapKeepsTheStridePositiveAtTheIntegerLimit() {
        final CarouselEngine engine =
                CarouselEngine.create(
                        1080,
                        Integer.MAX_VALUE,
                        170,
                        48,
                        CarouselEngine.Preset.FULL_SCREEN,
                        3,
                        true);
        assertTrue(engine.isCircular());
        assertEquals(Integer.MAX_VALUE, engine.step());
        assertEquals(2, engine.focalPosition(engine.focalScroll(2)));
    }

    @Test
    public void veryLargeEpochRetainsCompleteCyclesAndAUsableMiddle() {
        final int count = Integer.MAX_VALUE;
        final CarouselEngine engine =
                CarouselEngine.create(
                        1080, 3_000_000, 170, 48, CarouselEngine.Preset.FULL_SCREEN, count, true);
        final long end = engine.maxScroll();
        assertTrue(end > engine.periodLength());
        assertEquals(0L, end % engine.periodLength());
        assertEquals(0L, engine.centerScrollOffset() % engine.periodLength());
        assertEquals(end - engine.step(), engine.nearestFocalScroll(count - 1, end));
        assertEquals(count - 1, engine.focalPosition(engine.focalScroll(count - 1)));
    }
}
