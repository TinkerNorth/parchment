// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import mobi.parchment.engine.CarouselEngine.Preset;
import org.junit.Test;

/** Pure-JVM geometry, preset, circularity, masking, and edge-solver tests for CarouselEngine. */
public final class CarouselEngineGeometryTest {

    @Test
    public void allFivePresetsRoundTripMetadataAndEmptyZeroWidthCases() {
        for (final Preset preset : Preset.values()) {
            final CarouselEngine populated =
                    CarouselEngine.create(1000, 16, 400, 100, preset, 10, false);
            assertEquals(preset, populated.preset());
            assertEquals(1000, populated.viewportExtentPx());
            assertEquals(10, populated.itemCount());
            assertTrue(populated.fullWidth() > 0);
            assertTrue(populated.largeCount() >= 1);

            final CarouselEngine zeroCount =
                    CarouselEngine.create(1000, 16, 400, 100, preset, 0, true);
            assertEquals(preset, zeroCount.preset());
            assertEquals(0, zeroCount.itemCount());
            assertEquals(0, zeroCount.fullWidth());
            assertEquals(0, zeroCount.largeCount());
            assertEquals(0, zeroCount.step());
            assertFalse(zeroCount.isCircular());
            assertEquals(0L, zeroCount.maxScroll());
            assertEquals(0L, zeroCount.focalScroll(0));
            assertEquals(0L, zeroCount.nearestFocalScroll(0, 100L));
            assertEquals(0, zeroCount.maxFocalIndex());
            assertEquals(CarouselEngine.INVALID_POSITION, zeroCount.focalPosition(0L));
            assertEquals(0L, zeroCount.scrollForEdge(0, 50, false));
            assertEquals(0L, zeroCount.firstSlot(0L));
            assertEquals(0L, zeroCount.endExclusiveSlot(0L));
            assertEquals(0, zeroCount.adapterPosition(5L));
            assertFalse(zeroCount.isPrimarySlotForPosition(0L, 0L, 0L, 1L));
            assertEquals(0, zeroCount.startForSlot(0L, 0L));
            assertEquals(0, zeroCount.endForSlot(0L, 0L));
            assertEquals(0f, zeroCount.maskFraction(50), 0f);
            assertEquals(0f, zeroCount.focalFraction(50), 0f);

            final CarouselEngine zeroWidth =
                    CarouselEngine.create(0, 16, 400, 100, preset, 5, true);
            assertEquals(0, zeroWidth.viewportExtentPx());
            assertEquals(0, zeroWidth.fullWidth());
            assertFalse(zeroWidth.isCircular());
            assertEquals(0, zeroWidth.exposedInViewport(0, 10));
            assertEquals(0, zeroWidth.focalPosition(100L));
            assertEquals(0, zeroWidth.maxFocalIndex());
            assertEquals(0L, zeroWidth.firstSlot(10L));
            assertEquals(0L, zeroWidth.endExclusiveSlot(10L));
            assertEquals(0, zeroWidth.start(0, 0L));
        }
    }

    @Test
    public void centeredHeroHandlesOneTwoThreeAndNarrowFallbackLayouts() {
        final CarouselEngine single =
                CarouselEngine.create(900, 12, 400, 100, Preset.CENTERED_HERO, 1, true);
        assertFalse(single.isCircular());
        assertFalse(single.hasSymmetricPreviews());
        assertEquals(900, single.fullWidth());
        assertEquals(0, single.peek());
        assertEquals(0, single.focalPosition(50L));
        assertEquals(0, single.first(0L));
        assertEquals(1, single.endExclusive(0L));

        final CarouselEngine twoCard =
                CarouselEngine.create(900, 12, 400, 100, Preset.CENTERED_HERO, 2, true);
        assertFalse(twoCard.isCircular());
        assertFalse(twoCard.hasSymmetricPreviews());
        assertEquals(0, twoCard.first(0L));
        assertEquals(2, twoCard.endExclusive(0L));

        final CarouselEngine twoCardUnbounded =
                CarouselEngine.createUnboundedCircular(
                        900, 12, 400, 100, Preset.CENTERED_HERO, 2, true);
        assertTrue(twoCardUnbounded.isCircular());

        // Narrow width with huge gap in unbounded mode forces availForHero < 1 fallback branch.
        final CarouselEngine cramped =
                CarouselEngine.createUnboundedCircular(
                        10, 8, 400, 50, Preset.CENTERED_HERO, 5, true);
        assertEquals(10, cramped.fullWidth());
        assertEquals(0, cramped.peek());
        assertFalse(cramped.hasSymmetricPreviews());

        // Finite 5-card symmetric centered hero: verify frame == 0, middle, and frame == count-1
        // across local < -2, -2, -1, 0, 1, 2, and > 2 for both start and end edges.
        final CarouselEngine symFinite =
                CarouselEngine.create(1000, 10, 400, 120, Preset.CENTERED_HERO, 6, false);
        assertTrue(symFinite.hasSymmetricPreviews());
        assertTrue(symFinite.peek() > 0);
        final long step = symFinite.step();
        // Frame 0 (scroll = 0): positions -1, 0, 1, 2, 3
        for (int pos = -1; pos <= 4; pos++) {
            final int s = symFinite.start(pos, 0L);
            final int e = symFinite.end(pos, 0L);
            assertTrue("pos=" + pos + " start=" + s + " end=" + e, e >= s);
        }
        // Middle frame (scroll = 2 * step): positions 0, 1, 2, 3, 4
        for (int pos = 0; pos <= 5; pos++) {
            final int s = symFinite.start(pos, 2L * step);
            final int e = symFinite.end(pos, 2L * step);
            assertTrue(e >= s);
        }
        // Last frame (scroll = 5 * step): positions 0..6 (local -5..-3, -2, -1, 0, +1)
        final long lastScroll = symFinite.maxScroll();
        for (int pos = 0; pos <= 6; pos++) {
            final int s = symFinite.start(pos, lastScroll);
            final int e = symFinite.end(pos, lastScroll);
            assertTrue(e >= s);
        }
        // Interpolated mid-frame scroll
        final int midStart = symFinite.start(2, step + step / 2L);
        final int midEnd = symFinite.end(2, step + step / 2L);
        assertTrue(midEnd > midStart);
    }

    @Test
    public void uncontainedAndFullScreenFiniteEpochAndUnboundedCircularBranches() {
        // Finite uncontained where total extent <= viewport -> maxScroll == 0, circular inactive.
        final CarouselEngine shortUncontained =
                CarouselEngine.create(1000, 10, 200, 0, Preset.UNCONTAINED, 3, true);
        assertFalse(shortUncontained.isCircular());
        assertTrue(shortUncontained.isUncontainedFlow());
        assertEquals(0L, shortUncontained.maxScroll());
        assertEquals(0, shortUncontained.maxFocalIndex());
        assertEquals(0, shortUncontained.focalPosition(50L));

        // Unbounded circular uncontained with totalFiniteExtent > width vs <= width.
        final CarouselEngine unboundedEnough =
                CarouselEngine.createUnboundedCircular(
                        500, 10, 200, 0, Preset.UNCONTAINED, 4, true);
        assertTrue(unboundedEnough.isCircular());
        assertEquals(-123L, unboundedEnough.clamp(-123L));
        assertTrue(unboundedEnough.firstSlot(-250L) < 0L);
        assertTrue(unboundedEnough.endExclusiveSlot(-250L) > unboundedEnough.firstSlot(-250L));
        // Uncontained offscreen clipping: rawEnd <= 0 -> 0 and rawStart >= width -> width.
        assertEquals(0, unboundedEnough.startForSlot(-10L, 0L));
        assertEquals(500, unboundedEnough.endForSlot(20L, 0L));

        // Epoch-circular uncontained with remainder >= fullWidth in firstSlot.
        final CarouselEngine epochUncontained =
                CarouselEngine.create(500, 40, 200, 0, Preset.UNCONTAINED, 6, true);
        assertTrue(epochUncontained.isCircular());
        final long base = epochUncontained.centerScrollOffset();
        // Inside the 40px gap after fullWidth=200: remainder == 210 >= 200 -> candidate = base + 1.
        assertEquals(base / epochUncontained.step() + 1L, epochUncontained.firstSlot(base + 210L));
        assertEquals(base / epochUncontained.step(), epochUncontained.firstSlot(base + 100L));

        // Unbounded circular nearestFocalScroll picking next (+period) and prev (-period) cycles.
        final CarouselEngine unboundedFull =
                CarouselEngine.createUnboundedCircular(
                        400, 10, 400, 0, Preset.FULL_SCREEN, 4, true);
        final long period = unboundedFull.periodLength();
        assertEquals(period, unboundedFull.nearestFocalScroll(0, period - 50L));
        assertEquals(-unboundedFull.step(), unboundedFull.nearestFocalScroll(3, 50L));

        // Finite nearestFocalScroll & epoch-circular nearestFocalScroll stepping down a cycle.
        final CarouselEngine finiteFull =
                CarouselEngine.create(400, 10, 400, 0, Preset.FULL_SCREEN, 4, false);
        assertEquals(finiteFull.focalScroll(2), finiteFull.nearestFocalScroll(2, 0L));
        assertEquals(finiteFull.focalScroll(0), finiteFull.nearestFocalScroll(-5, 0L));
        assertEquals(finiteFull.focalScroll(3), finiteFull.nearestFocalScroll(99, 0L));

        final CarouselEngine epochFull =
                CarouselEngine.create(400, 10, 400, 0, Preset.FULL_SCREEN, 4, true);
        final long ep = epochFull.periodLength();
        assertEquals(ep - epochFull.step(), epochFull.nearestFocalScroll(3, ep + 10L));
        assertEquals(2L * ep, epochFull.nearestFocalScroll(0, ep + ep - 10L));
    }

    @Test
    public void scrollForEdgeCoversUncontainedMaskedCircularLtrAndRtlDirections() {
        // Uncontained LTR and RTL
        final CarouselEngine uncontained =
                CarouselEngine.create(600, 12, 200, 0, Preset.UNCONTAINED, 8, false);
        assertEquals(uncontained.step() * 3L - 100L, uncontained.scrollForEdge(3, 100, false));
        final long rtlScroll = uncontained.scrollForEdge(3, 100, true);
        assertTrue(rtlScroll >= 0L && rtlScroll <= uncontained.maxScroll());

        // Masked finite HERO: target == initial, target > initial (dir -1), target < initial (dir
        // +1)
        final CarouselEngine hero =
                CarouselEngine.create(1000, 16, 500, 120, Preset.HERO, 8, false);
        final long focal2 = hero.focalScroll(2);
        final int initialStart = hero.start(2, focal2);
        assertEquals(focal2, hero.scrollForEdge(2, initialStart, false));
        final long movedRight = hero.scrollForEdge(2, initialStart + 80, false);
        assertTrue(movedRight <= focal2);
        final long movedLeft = hero.scrollForEdge(2, initialStart - 80, false);
        assertTrue(movedLeft >= focal2);
        final long rtlHero = hero.scrollForEdge(2, 200, true);
        assertTrue(rtlHero >= 0L);

        // Masked epoch-circular & unbounded-circular CENTERED_HERO (symmetric previews)
        final CarouselEngine symEpoch =
                CarouselEngine.create(1000, 16, 480, 120, Preset.CENTERED_HERO, 6, true);
        final long symFocal = symEpoch.focalScroll(2);
        final int symInitial = symEpoch.start(2, symFocal);
        assertEquals(symFocal, symEpoch.scrollForEdge(2, symInitial, false));
        assertTrue(symEpoch.scrollForEdge(2, symInitial + 100, false) <= symFocal);
        assertTrue(symEpoch.scrollForEdge(2, symInitial - 100, false) >= symFocal);

        final CarouselEngine symUnbounded =
                CarouselEngine.createUnboundedCircular(
                        1000, 16, 480, 120, Preset.CENTERED_HERO, 6, true);
        final long unbScroll = symUnbounded.scrollForEdge(2, 100, false);
        assertTrue(unbScroll != Long.MIN_VALUE);
    }

    @Test
    public void circularPrimarySlotEdgeForPositionMaskAndFocalFractionBranches() {
        // Circular MULTI_BROWSE where endSlot - firstSlot > itemCount (e.g. large=2, count=3 in
        // unbounded mode: visible window spans 4 slots > 3 items, so one position repeats!).
        final CarouselEngine repeated =
                CarouselEngine.createUnboundedCircular(
                        1000, 10, 400, 100, Preset.MULTI_BROWSE, 3, true);
        assertTrue(repeated.isCircular());
        assertEquals(2, repeated.largeCount());
        final long scroll = repeated.step() / 2L;
        final long firstV = repeated.firstSlot(scroll);
        final long endV = repeated.endExclusiveSlot(scroll);
        assertTrue(endV - firstV > repeated.itemCount());

        int primariesForPos0 = 0;
        for (long slot = firstV; slot < endV; slot++) {
            final boolean primary = repeated.isPrimarySlotForPosition(slot, scroll, firstV, endV);
            if (repeated.adapterPosition(slot) == 0 && primary) {
                primariesForPos0++;
            }
        }
        assertEquals(1, primariesForPos0);

        // Slot completely collapsed (myExposed <= 0) is never primary.
        assertFalse(repeated.isPrimarySlotForPosition(firstV - 5L, scroll, firstV, endV));

        // edgeForPosition in circular mode: both inside [firstV, endV) and wrapped outside.
        final long farScroll = repeated.step() * 10L + 50L;
        final int pos0Start = repeated.start(0, farScroll);
        final int pos0End = repeated.end(0, farScroll);
        assertTrue(pos0End >= pos0Start);
        // Directly in-window position:
        final int inWindowStart = repeated.start(1, 0L);
        final int inWindowEnd = repeated.end(1, 0L);
        assertTrue(inWindowEnd > inWindowStart);

        // Non-circular with mCount == mLarge (all items fit as focal cards -> peek == 0).
        final CarouselEngine allFit =
                CarouselEngine.create(1000, 10, 400, 100, Preset.MULTI_BROWSE, 2, false);
        assertEquals(2, allFit.largeCount());
        assertEquals(0, allFit.peek());
        assertEquals(0f, allFit.maskFraction(0), 0f);
        assertEquals(1f, allFit.maskFraction(allFit.fullWidth()), 0f);
        assertEquals(0.5f, allFit.maskFraction(allFit.fullWidth() / 2), 0.01f);
        assertEquals(0f, allFit.focalFraction(0), 0f);
        assertEquals(1f, allFit.focalFraction(allFit.fullWidth()), 0f);
        // mPeek == 0 -> focalFraction delegates to maskFraction.
        assertEquals(
                allFit.maskFraction(allFit.fullWidth() / 2),
                allFit.focalFraction(allFit.fullWidth() / 2),
                0.001f);

        // Masked with peek > 0: exposed <= peek -> 0f, exposed in (peek, fullWidth) -> (0, 1).
        final CarouselEngine withPeek =
                CarouselEngine.create(1000, 10, 400, 120, Preset.HERO, 6, false);
        assertTrue(withPeek.peek() > 0);
        assertEquals(0f, withPeek.focalFraction(withPeek.peek()), 0f);
        final float midFocal = withPeek.focalFraction((withPeek.peek() + withPeek.fullWidth()) / 2);
        assertTrue(midFocal > 0f && midFocal < 1f);
        assertEquals(0, withPeek.exposedInViewport(100, 100));
        assertEquals(0, withPeek.exposedInViewport(200, 100));

        // Finite HERO last frame (local == -1, local == mLarge with end=true/false).
        final long heroMax = withPeek.maxScroll();
        assertTrue(
                withPeek.end(withPeek.itemCount() - 1, heroMax)
                        > withPeek.start(withPeek.itemCount() - 1, heroMax));
        assertTrue(withPeek.end(0, heroMax) >= withPeek.start(0, heroMax));
    }
}
