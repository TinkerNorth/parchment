// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import mobi.parchment.engine.CarouselEngine;
import org.junit.Test;

public class CarouselLayoutMathTest {

    private static CarouselEngine engine(
            final int count,
            final int viewport,
            final int preferred,
            final boolean circular,
            final MaskedCarouselView.Preset preset) {
        return CarouselGeometry.create(viewport, 8, preferred, 48, preset, count, circular);
    }

    @Test
    public void validationWindowBoundsAndVisibilityRangeCoverLinearAndCircularModes() {
        assertEquals(0f, CarouselLayoutMath.validateCornerRadius(-0f), 0f);
        assertEquals(12f, CarouselLayoutMath.validateCornerRadius(12f), 0f);
        assertThrows(
                IllegalArgumentException.class, () -> CarouselLayoutMath.validateCornerRadius(-1f));
        assertThrows(
                IllegalArgumentException.class,
                () -> CarouselLayoutMath.validateCornerRadius(Float.NaN));
        assertThrows(
                IllegalArgumentException.class,
                () -> CarouselLayoutMath.validateCornerRadius(Float.POSITIVE_INFINITY));

        assertEquals(0f, CarouselLayoutMath.validateMaskParallaxFactor(-0f), 0f);
        assertEquals(0.5f, CarouselLayoutMath.validateMaskParallaxFactor(0.5f), 0f);
        assertThrows(
                IllegalArgumentException.class,
                () -> CarouselLayoutMath.validateMaskParallaxFactor(-0.1f));
        assertThrows(
                IllegalArgumentException.class,
                () -> CarouselLayoutMath.validateMaskParallaxFactor(1.1f));
        assertThrows(
                IllegalArgumentException.class,
                () -> CarouselLayoutMath.validateMaskParallaxFactor(Float.NaN));

        assertEquals(Integer.MAX_VALUE, CarouselLayoutMath.bounded(Long.MAX_VALUE));
        assertEquals(-Integer.MAX_VALUE, CarouselLayoutMath.bounded(Long.MIN_VALUE));

        final CarouselEngine linear = engine(8, 400, 200, false, MaskedCarouselView.Preset.HERO);
        final CarouselEngine circular = engine(6, 400, 200, true, MaskedCarouselView.Preset.HERO);
        final CarouselEngine single = engine(1, 400, 200, false, MaskedCarouselView.Preset.HERO);

        assertEquals(0, CarouselLayoutMath.reachableStopCount(linear, 0, 400));
        assertEquals(8, CarouselLayoutMath.reachableStopCount(linear, 8, 0));
        assertEquals(6, CarouselLayoutMath.reachableStopCount(circular, 6, 400));
        assertEquals(1, CarouselLayoutMath.reachableStopCount(single, 1, 400));
        assertTrue(CarouselLayoutMath.reachableStopCount(linear, 8, 400) > 1);

        final long firstLin = linear.firstSlot(0L);
        final long endLin = linear.endExclusiveSlot(0L);
        assertTrue(CarouselLayoutMath.isSlotOutOfWindow(linear, 0L, firstLin, endLin, -1L, -1));
        assertTrue(
                CarouselLayoutMath.isSlotOutOfWindow(
                        linear, 0L, firstLin, endLin, endLin, (int) endLin));
        assertFalse(CarouselLayoutMath.isSlotOutOfWindow(linear, 0L, firstLin, endLin, 0L, 0));

        final long firstCirc = circular.firstSlot(0L);
        final long endCirc = circular.endExclusiveSlot(0L);
        assertTrue(
                CarouselLayoutMath.isSlotOutOfWindow(
                        circular, 0L, firstCirc, endCirc, Long.MIN_VALUE, 0));
        assertTrue(
                CarouselLayoutMath.isSlotOutOfWindow(
                        circular, 0L, firstCirc, endCirc, firstCirc - 1, 0));
        assertTrue(
                CarouselLayoutMath.isSlotOutOfWindow(circular, 0L, firstCirc, endCirc, endCirc, 0));
        assertTrue(
                CarouselLayoutMath.isSlotOutOfWindow(
                        circular, 0L, firstCirc, endCirc, firstCirc, 99));
        assertFalse(CarouselLayoutMath.isSlotOutOfWindow(circular, 0L, firstCirc, endCirc, 0L, 0));

        assertEquals(
                100L,
                CarouselLayoutMath.computePlaceWindowBeforeScroll(linear, 0, false, 0, 0, 0, 100L));
        assertTrue(
                CarouselLayoutMath.computePlaceWindowBeforeScroll(
                                linear, 150, true, 5, -900, 10, 0L)
                        >= 0L);

        final int[] vis = new int[2];
        CarouselLayoutMath.findVisibleRange(circular, 0L, firstCirc, endCirc, vis);
        assertTrue(vis[0] >= 0 && vis[1] >= 0);
        CarouselLayoutMath.drawnRevealDisplacement(linear, 0L, 3);
        CarouselLayoutMath.computePlacedSceneStart(linear, 8, 50L, 2, Long.MIN_VALUE);
        CarouselLayoutMath.computePlacedSceneStart(circular, 8, 50L, 2, 2L);
        CarouselLayoutMath.computePlacedSceneStart(circular, 8, 50L, 2, Long.MIN_VALUE);

        final CarouselEngine zeroStep = engine(0, 0, 0, false, MaskedCarouselView.Preset.HERO);
        assertEquals(0, CarouselLayoutMath.leadingEdgeRemainingPx(zeroStep, 10L, 1));
        assertEquals(0, CarouselLayoutMath.leadingEdgeRemainingPx(linear, 0L, 1));
        assertTrue(CarouselLayoutMath.leadingEdgeRemainingPx(linear, 25L, 1) > 0);
        assertEquals(25, CarouselLayoutMath.leadingEdgeRemainingPx(linear, 25L, -1));
    }

    @Test
    public void resolvePixelRangeCoversInvalidCircularLinearClampsAndOverflow() {
        final CarouselEngine linear = engine(10, 400, 200, false, MaskedCarouselView.Preset.HERO);
        final CarouselEngine circular = engine(6, 400, 200, true, MaskedCarouselView.Preset.HERO);
        final int[] out = new int[2];

        assertFalse(CarouselLayoutMath.resolvePixelRange(linear, 0, 400, 0L, 0L, 100L, out));
        assertFalse(CarouselLayoutMath.resolvePixelRange(linear, 10, 0, 0L, 0L, 100L, out));
        assertFalse(CarouselLayoutMath.resolvePixelRange(linear, 10, 400, 0L, 200L, 100L, out));

        assertTrue(CarouselLayoutMath.resolvePixelRange(linear, 10, 400, 0L, -300L, -50L, out));
        assertEquals(0, out[0]);
        assertTrue(CarouselLayoutMath.resolvePixelRange(linear, 10, 400, 100L, -200L, 200L, out));
        assertEquals(0, out[0]);
        assertTrue(CarouselLayoutMath.resolvePixelRange(linear, 10, 400, 0L, 50000L, 50500L, out));
        assertEquals(9, out[1]);
        assertTrue(
                CarouselLayoutMath.resolvePixelRange(
                        linear, 10, 400, 100L, Long.MAX_VALUE - 5, Long.MAX_VALUE, out));
        assertTrue(CarouselLayoutMath.resolvePixelRange(linear, 10, 400, 0L, -50000L, 50000L, out));
        assertEquals(0, out[0]);
        assertEquals(9, out[1]);

        assertTrue(CarouselLayoutMath.resolvePixelRange(circular, 6, 400, 100L, -400L, -100L, out));
        assertTrue(out[0] >= 0 && out[0] < 6);
        assertTrue(
                CarouselLayoutMath.resolvePixelRange(
                        circular, 6, 400, 100L, Long.MAX_VALUE - 10, Long.MAX_VALUE, out));
        assertTrue(out[0] >= 0 && out[1] < 6);
    }

    @Test
    public void snapScrollBarIndicatorAndCircularFocusDeltaCoverAllBranches() {
        final CarouselEngine linear = engine(8, 400, 200, false, MaskedCarouselView.Preset.HERO);
        final CarouselEngine circular = engine(6, 400, 200, true, MaskedCarouselView.Preset.HERO);
        final CarouselEngine single = engine(1, 400, 200, false, MaskedCarouselView.Preset.HERO);
        final CarouselEngine empty = engine(0, 400, 200, false, MaskedCarouselView.Preset.HERO);

        assertEquals(
                0,
                CarouselLayoutMath.computeMagneticSnapAdjustment(
                        empty, 0, 400, 0L, -50, -500f, 0, null));
        assertEquals(
                0,
                CarouselLayoutMath.computeMagneticSnapAdjustment(
                        linear, 8, 0, 0L, -50, -500f, 0, null));
        CarouselLayoutMath.computeMagneticSnapAdjustment(
                linear, 8, 400, 100L, -120, -1000f, 2, null);
        CarouselLayoutMath.computeMagneticSnapAdjustment(
                circular, 6, 400, 100L, -500, -1000f, 1, null);
        final MagneticSnapPolicy wideCapture = new MagneticSnapPolicy(500, 5000f);
        final MagneticSnapPolicy tightEscape = new MagneticSnapPolicy(1, 10f);
        CarouselLayoutMath.computeMagneticSnapAdjustment(
                linear, 8, 400, 100L, -90, -500f, 0, wideCapture);
        CarouselLayoutMath.computeMagneticSnapAdjustment(
                linear, 8, 400, 100L, -90, -500f, 0, tightEscape);
        CarouselLayoutMath.computeMagneticSnapAdjustment(
                linear, 8, 400, 100L, -90, -500f, 2, wideCapture);

        final int[] countAndPage = new int[2];
        final float[] frac = new float[1];
        assertTrue(CarouselLayoutMath.readIndicatorPageState(empty, 0, 0L, countAndPage, frac));
        assertEquals(0, countAndPage[0]);
        assertTrue(CarouselLayoutMath.readIndicatorPageState(single, 1, 0L, countAndPage, frac));
        assertEquals(0, countAndPage[1]);
        assertTrue(
                CarouselLayoutMath.readIndicatorPageState(circular, 6, 250L, countAndPage, frac));
        assertTrue(frac[0] >= 0f && frac[0] <= 1f);
        assertTrue(CarouselLayoutMath.readIndicatorPageState(linear, 8, 120L, countAndPage, frac));
        assertTrue(
                CarouselLayoutMath.readIndicatorPageState(
                        linear, 8, linear.maxScroll() + 100L, countAndPage, frac));
        assertEquals(linear.maxFocalIndex(), countAndPage[1]);
        assertEquals(0f, frac[0], 0f);

        assertEquals(0f, CarouselLayoutMath.computeScrollBarOffset(empty, 0, 0L, false), 0f);
        assertEquals(0f, CarouselLayoutMath.computeScrollBarExtent(empty, 0), 0f);
        assertTrue(CarouselLayoutMath.computeScrollBarRange(linear, 400) > 400.0);
        assertTrue(CarouselLayoutMath.computeScrollBarRange(circular, 400) > 400.0);
        CarouselLayoutMath.computeScrollBarOffset(linear, 400, 150L, false);
        CarouselLayoutMath.computeScrollBarOffset(linear, 400, 150L, true);
        CarouselLayoutMath.computeScrollBarOffset(circular, 400, 150L, false);
        CarouselLayoutMath.computeScrollBarOffset(circular, 400, 150L, true);
        assertTrue(CarouselLayoutMath.computeScrollBarExtent(linear, 400) > 0f);

        final int step = circular.step();
        assertEquals(0L, CarouselLayoutMath.nearestReachableFocalScroll(empty, 100L, 1f));
        assertEquals(
                step, CarouselLayoutMath.nearestReachableFocalScroll(circular, step / 2L, 10f));
        assertEquals(0L, CarouselLayoutMath.nearestReachableFocalScroll(circular, step / 2L, -10f));
        assertEquals(0L, CarouselLayoutMath.nearestReachableFocalScroll(circular, 5L, 10f));
        assertEquals(
                step, CarouselLayoutMath.nearestReachableFocalScroll(circular, step - 5L, -10f));

        assertEquals(0, CarouselLayoutMath.nearestFocalAdjustment(empty, 0, 0L, -10, 0f, 0));
        CarouselLayoutMath.nearestFocalAdjustment(linear, 8, 50L, -100, -500f, 2);
        assertEquals(0, CarouselLayoutMath.computeScrollToPositionDistance(empty, 0, 0L, 0));
        CarouselLayoutMath.computeScrollToPositionDistance(linear, 8, 0L, 3);
        CarouselLayoutMath.computeScrollToPositionDistance(circular, 6, 0L, 3);
        final int tieFwd = CarouselLayoutMath.computeCircularFocusDelta(circular, 6, 0L, 3, true);
        final int tieBwd = CarouselLayoutMath.computeCircularFocusDelta(circular, 6, 0L, 3, false);
        assertEquals(-tieFwd, tieBwd);
        assertTrue(CarouselLayoutMath.computeCircularFocusDelta(circular, 6, 0L, 1, true) < 0);
        assertTrue(CarouselLayoutMath.computeCircularFocusDelta(circular, 6, 0L, 5, true) > 0);
    }
}
