// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class CarouselGeometryTest {
    @Test
    public void heroOpensTheTrailingPreviewAndRetiresTheLeadingCardContinuously() {
        final CarouselGeometry g = new CarouselGeometry(300, 10, 100, 40, false, 5);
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
        final CarouselGeometry two = new CarouselGeometry(369, 10, 100, 40, true, 50);
        final CarouselGeometry three = new CarouselGeometry(370, 10, 100, 40, true, 50);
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
        final CarouselGeometry empty = new CarouselGeometry(300, 7, 100, 40, true, 0);
        assertEquals(0, empty.maxScroll());
        assertEquals(0, empty.endExclusive(0));
        final CarouselGeometry one = new CarouselGeometry(300, 7, 100, 40, false, 1);
        slot(one, 0, 0, 0, 300);
        assertEquals(0, one.maxScroll());
        final CarouselGeometry tiny = new CarouselGeometry(1, 20, 5, 40, true, 4);
        assertEquals(1, tiny.fullWidth());
        slot(tiny, 3, tiny.maxScroll(), 0, 1);
        final CarouselGeometry huge =
                new CarouselGeometry(370, 10, 100, 40, true, Integer.MAX_VALUE);
        final long deep = huge.maxScroll() - 35;
        assertTrue(huge.first(deep) >= Integer.MAX_VALUE - 5);
        assertEquals(Integer.MAX_VALUE, huge.endExclusive(deep));
        assertTrue(huge.maxScroll() > Integer.MAX_VALUE);
    }

    @Test
    public void everyPreviewFitsWithinItsSourceAndPreferredPeekForSmallWidths() {
        for (int width = 1; width <= 200; width += 3) {
            for (final int preferred : new int[] {1, 3, 12, 43, 100}) {
                final CarouselGeometry g = new CarouselGeometry(width, 2, preferred, 48, true, 151);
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

    private static void slot(
            final CarouselGeometry g,
            final int p,
            final long scroll,
            final int start,
            final int end) {
        assertEquals(start, g.start(p, scroll));
        assertEquals(end, g.end(p, scroll));
    }
}
