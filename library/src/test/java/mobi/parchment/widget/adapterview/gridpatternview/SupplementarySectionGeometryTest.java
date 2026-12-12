// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public final class SupplementarySectionGeometryTest {
    @Test
    public void adjacentHeadingSkipsEmptyAndUnheadedSectionsWithoutExpandingTheirItems() {
        final SectionLayout heading = SectionLayout.rows().withHeader(30);
        final SectionLayout pin = SectionLayout.rows().withPinnedHeader(24);
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback(true),
                        new int[] {0, 4, 20000000, 3, 0, 1},
                        new SectionLayout[] {pin, heading, null, pin, pin, heading});
        assertEquals(-1, index.adjacentHeading(2, false));
        assertEquals(20000004, index.adjacentHeading(2, true));
        assertEquals(0, index.adjacentHeading(15000000, false));
        assertEquals(20000004, index.adjacentHeading(15000000, true));
        assertEquals(0, index.adjacentHeading(20000006, false));
        assertEquals(20000007, index.adjacentHeading(20000006, true));
        assertEquals(20000004, index.adjacentHeading(20000007, false));
        assertEquals(-1, index.adjacentHeading(20000007, true));
        assertEquals(-1, index.adjacentHeading(-1, true));
    }

    @Test
    public void asymmetricBandsRestartTheBodyAndMoveTheFooterOnlyWhenANewLineIsNeeded() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final SectionLayout policy = SectionLayout.grid(2).withHeader(20).withFooter(30);
            final PatternChapterIndex initial = twoSections(vertical, 5, policy);
            final PatternChapterIndex.Pixels pixels = initial.measure(120, 0, 1f);
            assertEquals(5, initial.groupCount());
            assertEquals(2, pixels.sectionCount());
            assertEquals(2, initial.breadth());
            assertTrue(initial.isHeader(0));
            assertFalse(initial.isPinnedHeader(0));
            assertTrue(initial.isFooter(3));
            assertFalse(initial.isFooter(4));
            assertEquals(2, initial.count(1));
            assertEquals(1, initial.count(2));
            assertEquals(4, initial.first(3));
            assertEquals(3, initial.line(3));
            assertEquals(20, pixels.start(1));
            assertEquals(80, pixels.start(2));
            assertEquals(140, pixels.start(3));
            assertEquals(170, pixels.start(4));
            fixedTile(initial, pixels, vertical, 0, 120, 20);
            fixedTile(initial, pixels, vertical, 3, 120, 30);
            range(pixels, 0, 0, 5, 0, 170, policy);
            range(pixels, 1, 5, 1, 170, 290, null);
            final PatternChapterIndex filled = twoSections(vertical, 6, policy);
            assertEquals(5, filled.first(3));
            assertEquals(140, filled.measure(120, 0, 1f).start(3));
            final PatternChapterIndex grown = twoSections(vertical, 7, policy);
            assertEquals(6, grown.first(4));
            assertEquals(200, grown.measure(120, 0, 1f).start(4));
            range(pixels, 0, 0, 5, 0, 170, policy);
        }
    }

    @Test
    public void occupiedRangesSkipTheInterSectionGapButIncludeTheCroppedBandAndFooter() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final SectionLayout pinned = SectionLayout.grid(2).withPinnedHeader(20).withFooter(30);
            final PatternChapterIndex index = twoSections(vertical, 5, pinned);
            final PatternChapterIndex.Pixels pixels = index.measure(126, 6, 1f);
            range(pixels, 0, 0, 5, 0, 188, pinned);
            range(pixels, 1, 5, 1, 194, 320, null);
            assertEquals(0, pixels.firstSectionIntersecting(-5, 1));
            assertEquals(0, pixels.firstSectionIntersecting(87, 91));
            assertEquals(0, pixels.firstSectionIntersecting(158, 187));
            assertEquals(0, pixels.firstSectionIntersecting(187, 199));
            assertEquals(-1, pixels.firstSectionIntersecting(188, 194));
            assertEquals(1, pixels.firstSectionIntersecting(189, 195));
            assertEquals(1, pixels.firstSectionIntersecting(194, 195));
            assertEquals(-1, pixels.firstSectionIntersecting(320, Long.MAX_VALUE));
            assertEquals(-1, pixels.firstSectionIntersecting(91, 91));
            assertEquals(-1, pixels.firstSectionIntersecting(91, 90));
            assertEquals(-1, pixels.firstSectionIntersecting(Long.MIN_VALUE, 0));
            final PatternChapterIndex.PinnedHeader header = pixels.pinnedHeaderAt(180);
            assertNotNull(header);
            assertEquals(188, header.mOccupiedEnd);
            assertEquals(168, header.placedStart(180));
            assertNull(pixels.pinnedHeaderAt(188));
        }
    }

    @Test
    public void realItemCountDeterminesWhichSupplementaryRolesFit() {
        final SectionLayout footer = SectionLayout.grid(4).withFooter(29);
        final SectionLayout both = footer.withHeader(13);
        for (final boolean vertical : new boolean[] {true, false}) {
            final PatternChapterIndex index =
                    PatternChapterIndex.sections(
                            fallback(vertical),
                            new int[] {0, 1, 0, 1, 2, 0},
                            new SectionLayout[] {both, both, footer, footer, both, both});
            final PatternChapterIndex.Pixels p = index.measure(76, 6, 2f);
            assertEquals(3, p.sectionCount());
            assertEquals(4, index.groupCount());
            assertTrue(index.isHeader(0));
            assertFalse(index.isFooter(0));
            assertFalse(index.isHeader(1));
            assertTrue(index.isFooter(1));
            assertTrue(index.isHeader(2));
            assertTrue(index.isFooter(3));
            range(p, 0, 0, 1, 0, 13, both);
            range(p, 1, 1, 1, 19, 48, footer);
            range(p, 2, 2, 2, 54, 102, both);
            final PatternChapterIndex empty =
                    PatternChapterIndex.sections(
                            fallback(vertical), new int[] {0}, new SectionLayout[] {both});
            final PatternChapterIndex.Pixels noRows = empty.measure(76, 6, 2f);
            assertEquals(0, noRows.sectionCount());
            assertEquals(-1, noRows.firstSectionIntersecting(-100, 200));
        }
    }

    @Test
    public void replacingAHeaderReplacesItsPinButKeepsTheIndependentFooter() {
        final SectionLayout plain = SectionLayout.rows();
        final SectionLayout pinned = plain.withPinnedHeader(18).withFooter(31);
        final SectionLayout flowing = pinned.withHeader(12);
        final SectionLayout repinned = flowing.withPinnedHeader(9).withFooter(7);
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback(true),
                        new int[] {2, 2, 2, 2},
                        new SectionLayout[] {pinned, plain, flowing, repinned});
        final PatternChapterIndex.Pixels p = index.measure(100, 0, 3f);
        assertTrue(index.isPinnedHeader(0));
        assertEquals(18, p.geometry(0).tile(0).mHeight);
        assertFalse(index.isHeader(2));
        assertFalse(index.isFooter(3));
        assertTrue(index.isHeader(4));
        assertFalse(index.isPinnedHeader(4));
        assertEquals(12, p.geometry(4).tile(0).mHeight);
        assertEquals(31, p.geometry(5).tile(0).mHeight);
        assertTrue(index.isPinnedHeader(6));
        assertEquals(9, p.geometry(6).tile(0).mHeight);
        assertEquals(7, p.geometry(7).tile(0).mHeight);
    }

    @Test
    public void sparsePartialMosaicAndDeepBodyRangesDoNotDependOnBoundTiles() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final GridPatternGroupDefinition sparse =
                    new GridPatternGroupDefinition(
                            vertical,
                            Arrays.asList(
                                    tile(vertical, 0, 0, 2, 2),
                                    tile(vertical, 5, 1, 1, 1),
                                    tile(vertical, 7, 0, 1, 2)));
            final SectionLayout mosaic = SectionLayout.mosaic(sparse).withHeader(4).withFooter(7);
            final int count = Integer.MAX_VALUE - 4;
            final PatternChapterIndex index =
                    PatternChapterIndex.sections(
                            fallback(vertical),
                            new int[] {count, 0, 4},
                            new SectionLayout[] {null, mosaic, mosaic});
            final PatternChapterIndex.Pixels p = index.measure(100, 0, 1f);
            final long start = 100L * count;
            assertEquals(2, p.sectionCount());
            assertEquals(1, p.firstSectionIntersecting(start + 160, start + 190));
            range(p, 1, count, 4, start, start + 311, mosaic);
            assertEquals(start + 304, p.start(index.groupCount() - 1));
            assertTrue(index.isFooter(index.groupCount() - 1));
            assertEquals(0, p.firstSectionIntersecting(start - 2, start + 190));
        }
    }

    @Test
    public void aViewportStartingInADistantGapVisitsOnlyItsTwoIntersectingSections() {
        final int size = 16384;
        final int[] counts = new int[size * 2];
        final SectionLayout[] layouts = new SectionLayout[counts.length];
        final SectionLayout footer = SectionLayout.rows().withFooter(3);
        for (int i = 0; i < size; i++) {
            counts[2 * i + 1] = 1;
            layouts[2 * i + 1] = footer;
        }
        final PatternChapterIndex index =
                PatternChapterIndex.sections(fallback(true), counts, layouts);
        final PatternChapterIndex.Pixels pixels = index.measure(67, 2, 1f);
        Arrays.fill(counts, 0);
        Arrays.fill(layouts, null);
        final int previous = size - 4;
        final long start = 5L * previous + 4;
        final long end = start + 7;
        final int first = pixels.firstSectionIntersecting(start, end);
        assertEquals(previous + 1, first);
        int visited = 0;
        for (int ordinal = first; ordinal < pixels.sectionCount(); ordinal++) {
            final PatternChapterIndex.SectionRange range = pixels.section(ordinal);
            if (range.mStart >= end) break;
            assertTrue(range.mOccupiedEnd > start);
            assertSame(footer, range.mLayout);
            assertEquals(previous + 1 + visited, range.mFirstPosition);
            visited++;
        }
        assertEquals(2, visited);
        assertEquals(-1, pixels.firstSectionIntersecting(5L * size, Long.MAX_VALUE));
    }

    @Test
    public void onlyPositiveSupplementaryExtentsAreAccepted() {
        for (final int bad : new int[] {0, -1}) {
            try {
                SectionLayout.rows().withHeader(bad);
                fail("Accepted a nonpositive header");
            } catch (final IllegalArgumentException expected) {
                assertFalse(expected.getMessage().isEmpty());
            }
            try {
                SectionLayout.rows().withFooter(bad);
                fail("Accepted a nonpositive footer");
            } catch (final IllegalArgumentException expected) {
                assertFalse(expected.getMessage().isEmpty());
            }
        }
    }

    private static void range(
            final PatternChapterIndex.Pixels pixels,
            final int ordinal,
            final int first,
            final int count,
            final long start,
            final long end,
            final SectionLayout layout) {
        final PatternChapterIndex.SectionRange range = pixels.section(ordinal);
        assertNotNull(range);
        assertEquals(first, range.mFirstPosition);
        assertEquals(count, range.mItemCount);
        assertEquals(start, range.mStart);
        assertEquals(end, range.mOccupiedEnd);
        assertSame(layout, range.mLayout);
        assertSame(range, pixels.section(ordinal));
    }

    private static void fixedTile(
            final PatternChapterIndex index,
            final PatternChapterIndex.Pixels pixels,
            final boolean vertical,
            final int group,
            final int cross,
            final int extent) {
        final PatternGeometry.Tile tile = pixels.geometry(group).tile(0);
        assertEquals(cross, vertical ? tile.mWidth : tile.mHeight);
        assertEquals(extent, tile.mEnd);
        final GridPatternItemDefinition cell = index.definition(group).itemAt(0);
        assertEquals(index.breadth(), vertical ? cell.getWidth() : cell.getHeight());
    }

    private static PatternChapterIndex twoSections(
            final boolean vertical, final int size, final SectionLayout policy) {
        return PatternChapterIndex.sections(
                fallback(vertical),
                new int[] {0, size, 1},
                new SectionLayout[] {policy, policy, null});
    }

    private static PatternChapterIndex.Template fallback(final boolean vertical) {
        return new PatternChapterIndex.Template(
                vertical,
                Collections.singletonList(
                        new GridPatternGroupDefinition(
                                vertical, Collections.singletonList(tile(vertical, 0, 0, 1, 1)))));
    }

    private static GridPatternItemDefinition tile(
            final boolean vertical,
            final int line,
            final int lane,
            final int lines,
            final int lanes) {
        return vertical
                ? new GridPatternItemDefinition(line, lane, lines, lanes)
                : new GridPatternItemDefinition(lane, line, lanes, lines);
    }
}
