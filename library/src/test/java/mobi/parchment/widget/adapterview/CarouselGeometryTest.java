// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;
import mobi.parchment.engine.CarouselEngine;
import org.junit.Test;

public final class CarouselGeometryTest {
    @Test
    public void nullPresetUsesHeroAndFiniteCycleIncludesTheFinalStep() {
        final CarouselEngine g = CarouselGeometry.create(300, 10, 100, 40, null, 5, false);
        assertEquals(CarouselEngine.Preset.HERO, g.preset());
        assertEquals(1300L, CarouselGeometry.cycleLength(g));
        assertEquals(1040L, g.maxScroll());
        assertEquals(0L, g.clamp(-1L));
        assertEquals(1040L, g.clamp(Long.MAX_VALUE));
    }

    @Test
    public void centeredHeroKeepsTheViewsGapWhenSymmetricPreviewsCannotFit() {
        final CarouselEngine g =
                CarouselGeometry.create(
                        4, 1, 100, 40, MaskedCarouselView.Preset.CENTERED_HERO, 3, false);
        assertEquals(2, g.fullWidth());
        assertEquals(3, g.step());
        assertEquals(0, g.peek());
        assertFalse(g.hasSymmetricPreviews());
        slot(g, 0, 0L, 0, 2);
        slot(g, 2, 6L, 1, 3);
    }

    @Test
    public void fullScreenCapsTheGapAndRetainsSignedVirtualSlotsBeyondIntRange() {
        final CarouselEngine g =
                CarouselGeometry.create(
                        4,
                        Integer.MAX_VALUE,
                        100,
                        40,
                        MaskedCarouselView.Preset.FULL_SCREEN,
                        3,
                        true);
        assertTrue(g.isCircular());
        assertEquals(6, g.step());
        assertEquals(18L, g.maxScroll());
        final long slot = -(1L << 33);
        final long scroll = slot * g.step() + 2L;
        assertEquals(scroll, g.clamp(scroll));
        assertEquals(slot, g.firstSlot(scroll));
        assertEquals(slot + 1, g.endExclusiveSlot(scroll));
        assertEquals(1, g.adapterPosition(slot));
        assertEquals(-2, g.startForSlot(slot, scroll));
        assertEquals(2, g.endForSlot(slot, scroll));
        assertEquals(0L, g.scrollForEdge(0, 0, true));
    }

    @Test
    public void signedSlotArithmeticUsesFloorRoundingBeforeTheOrigin() {
        assertEquals(-2L, CarouselGeometry.floorDivLong(-7L, 6L));
        assertEquals(5L, CarouselGeometry.floorModLong(-7L, 6L));
        assertEquals(5, CarouselGeometry.floorModInt(-7, 6));
        assertEquals(1, CarouselGeometry.floorModLongToInt(-(1L << 33), 3));
    }

    @Test
    public void heroOpensTheTrailingPreviewAndRetiresTheLeadingCardContinuously() {
        final CarouselEngine g =
                CarouselGeometry.create(300, 10, 100, 40, MaskedCarouselView.Preset.HERO, 5, false);
        assertEquals(250, g.fullWidth());
        slot(g, 0, 0, 0, 250);
        slot(g, 1, 0, 260, 300);
        slot(g, 0, 130, 0, 125);
        slot(g, 1, 130, 130, 275);
        slot(g, 2, 130, 280, 300);
        slot(g, 1, 260, 0, 250);
        slot(g, 2, 260, 260, 300);
        assertEquals(1040, g.maxScroll());
        slot(g, 3, 1040, 0, 40);
        slot(g, 4, 1040, 50, 300);
    }

    @Test
    public void multipleFullCardsFitExactlyAtThePreferredWidthThreshold() {
        final CarouselEngine two =
                CarouselGeometry.create(
                        369, 10, 100, 40, MaskedCarouselView.Preset.MULTI_BROWSE, 50, false);
        final CarouselEngine three =
                CarouselGeometry.create(
                        370, 10, 100, 40, MaskedCarouselView.Preset.MULTI_BROWSE, 50, false);
        assertEquals(2, two.largeCount());
        assertEquals(3, three.largeCount());
        assertEquals(100, three.fullWidth());
        slot(three, 0, 0, 0, 100);
        slot(three, 1, 0, 110, 210);
        slot(three, 2, 0, 220, 320);
        slot(three, 3, 0, 330, 370);
        slot(three, 49, three.maxScroll(), 270, 370);
    }

    @Test
    public void emptySingletonTinyAndDeepCatalogsHaveFiniteWindows() {
        final CarouselEngine empty =
                CarouselGeometry.create(
                        300, 7, 100, 40, MaskedCarouselView.Preset.MULTI_BROWSE, 0, false);
        assertEquals(0, empty.maxScroll());
        assertEquals(0, empty.endExclusive(0));
        final CarouselEngine one =
                CarouselGeometry.create(300, 7, 100, 40, MaskedCarouselView.Preset.HERO, 1, false);
        slot(one, 0, 0, 0, 300);
        assertEquals(0, one.maxScroll());
        final CarouselEngine tiny =
                CarouselGeometry.create(
                        1, 20, 5, 40, MaskedCarouselView.Preset.MULTI_BROWSE, 4, false);
        assertEquals(1, tiny.fullWidth());
        slot(tiny, 3, tiny.maxScroll(), 0, 1);
        final CarouselEngine huge =
                CarouselGeometry.create(
                        370,
                        10,
                        100,
                        40,
                        MaskedCarouselView.Preset.MULTI_BROWSE,
                        Integer.MAX_VALUE,
                        false);
        final long deep = huge.maxScroll() - 35;
        assertTrue(huge.first(deep) >= Integer.MAX_VALUE - 5);
        assertEquals(Integer.MAX_VALUE, huge.endExclusive(deep));
        assertTrue(huge.maxScroll() > Integer.MAX_VALUE);
    }

    @Test
    public void everyPreviewFitsWithinItsSourceAndPreferredPeekForSmallWidths() {
        for (int width = 1; width <= 200; width += 3) {
            for (final int preferred : new int[] {1, 3, 12, 43, 100}) {
                final CarouselEngine g =
                        CarouselGeometry.create(
                                width,
                                2,
                                preferred,
                                48,
                                MaskedCarouselView.Preset.MULTI_BROWSE,
                                151,
                                false);
                final long[] stops = {0, g.step() / 2L, g.maxScroll()};
                for (final long scroll : stops) {
                    for (int position = g.first(scroll);
                            position < g.endExclusive(scroll);
                            position++) {
                        final int start = g.start(position, scroll);
                        final int end = g.end(position, scroll);
                        assertTrue(start >= 0 && end >= start && end <= width);
                        assertTrue(
                                "mask exceeds source "
                                        + width
                                        + "/"
                                        + preferred
                                        + " at "
                                        + position,
                                end - start <= g.fullWidth());
                    }
                }
                if (g.largeCount() < 151) {
                    final int pos = g.largeCount();
                    assertTrue(g.end(pos, 0) - g.start(pos, 0) <= 48);
                }
            }
        }
    }

    @Test
    public void uncontainedPixel8GeometryHasConsistentReachableFocalPositions() {
        final CarouselEngine g =
                CarouselGeometry.create(
                        1080, 24, 525, 48, MaskedCarouselView.Preset.UNCONTAINED, 5, false);
        assertEquals(525, g.fullWidth());
        assertEquals(549, g.step());
        assertEquals(1641L, g.maxScroll());
        assertEquals(3, g.maxFocalIndex());

        assertEquals(0L, g.focalScroll(0));
        assertEquals(549L, g.focalScroll(1));
        assertEquals(1098L, g.focalScroll(2));
        assertEquals(1641L, g.focalScroll(3));
        assertEquals(1641L, g.focalScroll(4));

        for (int pos = 0; pos <= g.maxFocalIndex(); pos++) {
            assertEquals(pos, g.focalPosition(g.focalScroll(pos)));
        }
        assertEquals(3, g.focalPosition(g.maxScroll()));
        assertEquals(g.maxScroll(), g.focalScroll(g.focalPosition(g.maxScroll())));

        // Final partial span [1098, 1641] has length 543: 1369 -> 2, 1370 -> 3.
        assertEquals(2, g.focalPosition(1369L));
        assertEquals(3, g.focalPosition(1370L));

        int previous = 0;
        for (long scroll = 0L; scroll <= g.maxScroll(); scroll++) {
            final int current = g.focalPosition(scroll);
            assertTrue(current >= previous && current <= g.maxFocalIndex());
            previous = current;
        }
        assertEquals(g.maxFocalIndex(), previous);
    }

    @Test
    public void uncontainedEdgeCasesKeepFocalScrollAndPositionConsistent() {
        // Exact step multiple maxScroll = 3 * 552 = 1656.
        final CarouselEngine exact =
                CarouselGeometry.create(
                        1080, 24, 528, 48, MaskedCarouselView.Preset.UNCONTAINED, 5, false);
        assertEquals(552, exact.step());
        assertEquals(1656L, exact.maxScroll());
        assertEquals(3, exact.maxFocalIndex());
        for (int pos = 0; pos <= exact.maxFocalIndex(); pos++) {
            assertEquals(pos, exact.focalPosition(exact.focalScroll(pos)));
        }

        // Tiny terminal remainder maxScroll = 20 with step = 520.
        final CarouselEngine tinyTail =
                CarouselGeometry.create(
                        1000, 20, 500, 48, MaskedCarouselView.Preset.UNCONTAINED, 2, false);
        assertEquals(520, tinyTail.step());
        assertEquals(20L, tinyTail.maxScroll());
        assertEquals(1, tinyTail.maxFocalIndex());
        assertEquals(0L, tinyTail.focalScroll(0));
        assertEquals(20L, tinyTail.focalScroll(1));
        assertEquals(0, tinyTail.focalPosition(0L));
        assertEquals(0, tinyTail.focalPosition(9L));
        assertEquals(1, tinyTail.focalPosition(10L));
        assertEquals(1, tinyTail.focalPosition(20L));

        // All items fit inside viewport (maxScroll == 0).
        final CarouselEngine fits =
                CarouselGeometry.create(
                        1000, 10, 300, 48, MaskedCarouselView.Preset.UNCONTAINED, 2, false);
        assertEquals(0L, fits.maxScroll());
        assertEquals(0, fits.maxFocalIndex());
        assertEquals(0, fits.focalPosition(0L));

        // Circular UNCONTAINED wraps cleanly across all 5 items.
        final CarouselEngine circular =
                CarouselGeometry.create(
                        1080, 24, 525, 48, MaskedCarouselView.Preset.UNCONTAINED, 5, true);
        assertTrue(circular.isCircular());
        assertEquals(4, circular.maxFocalIndex());
        assertEquals(2745L, circular.periodLength());
        for (int pos = 0; pos < 5; pos++) {
            assertEquals(pos, circular.focalPosition(circular.focalScroll(pos)));
        }
        assertEquals(4, circular.focalPosition(-549L));
    }

    @Test
    public void twoItemCircularCenteredHeroNeverDuplicatesItemInBothPreviewSlots() {
        final CarouselEngine two =
                CarouselGeometry.create(
                        300, 10, 180, 40, MaskedCarouselView.Preset.CENTERED_HERO, 2, true);
        assertTrue(two.isCircular());
        assertFalse(two.hasSymmetricPreviews());
        assertEquals(250, two.fullWidth());
        assertEquals(40, two.peek());
        assertEquals(260, two.step());

        final long[] stops = {0L, two.step(), -two.step(), 2L * two.step(), -2L * two.step()};
        for (final long scroll : stops) {
            final Set<Integer> seenPositions = new HashSet<>();
            int visibleSlots = 0;
            for (long slot = two.firstSlot(scroll); slot < two.endExclusiveSlot(scroll); slot++) {
                final int start = two.startForSlot(slot, scroll);
                final int end = two.endForSlot(slot, scroll);
                if (end <= start) {
                    continue;
                }
                visibleSlots++;
                final int pos = two.adapterPosition(slot);
                assertTrue(
                        "Duplicate adapter position " + pos + " at scroll " + scroll,
                        seenPositions.add(pos));
            }
            assertEquals(2, visibleSlots);
            assertEquals(2, seenPositions.size());
        }

        // Three items still activate symmetric leading + trailing previews with 3 distinct items.
        final CarouselEngine three =
                CarouselGeometry.create(
                        300, 10, 180, 40, MaskedCarouselView.Preset.CENTERED_HERO, 3, true);
        assertTrue(three.isCircular());
        assertTrue(three.hasSymmetricPreviews());
        final Set<Integer> threePositions = new HashSet<>();
        int threeVisible = 0;
        for (long slot = three.firstSlot(0L); slot < three.endExclusiveSlot(0L); slot++) {
            if (three.endForSlot(slot, 0L) > three.startForSlot(slot, 0L)) {
                threeVisible++;
                assertTrue(threePositions.add(three.adapterPosition(slot)));
            }
        }
        assertEquals(3, threeVisible);
    }

    private static void slot(
            final CarouselEngine g,
            final int p,
            final long scroll,
            final int start,
            final int end) {
        assertEquals(start, g.start(p, scroll));
        assertEquals(end, g.end(p, scroll));
    }
}
