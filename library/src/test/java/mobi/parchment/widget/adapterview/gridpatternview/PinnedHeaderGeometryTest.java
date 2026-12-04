// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public final class PinnedHeaderGeometryTest {
    @Test
    public void headersFillTheBreadthAndReleaseAtTheirOwnOccupiedEdgeOnBothAxes() {
        verifyEdge(true);
        verifyEdge(false);
    }

    @Test
    public void aPreviouslyEmptyHeadingDoesNotChangeAnOlderMeasuredIndex() {
        final SectionLayout heading = SectionLayout.rows().withPinnedHeader(24);
        final SectionLayout[] layouts = {null, heading, SectionLayout.grid(2)};
        final int[] counts = {4, 0, 3};
        final PatternChapterIndex before =
                PatternChapterIndex.sections(fallback(true), counts, layouts);
        final PatternChapterIndex.Pixels beforePixels = before.measure(120, 0, 1f);
        counts[1] = 1;
        final PatternChapterIndex after =
                PatternChapterIndex.sections(fallback(true), counts, layouts);
        final PatternChapterIndex.Pixels afterPixels = after.measure(120, 0, 1f);
        final int run = after.groupForPosition(4);
        final long edge = afterPixels.start(run);
        assertFalse(before.hasPinnedHeaders());
        assertNull(beforePixels.pinnedHeaderAt(edge));
        assertTrue(after.isPinnedHeader(run));
        assertEquals(4, afterPixels.pinnedHeaderAt(edge).mPosition);
        counts[1] = 0;
        assertNull(beforePixels.pinnedHeaderAt(edge));
        assertEquals(4, afterPixels.pinnedHeaderAt(edge).mPosition);
    }

    private static void verifyEdge(final boolean vertical) {
        final SectionLayout row = SectionLayout.rows();
        final SectionLayout header = row.withPinnedHeader(48);
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback(vertical),
                        new int[] {2, 0, 3, 1, 1},
                        new SectionLayout[] {
                            header, header, SectionLayout.grid(3), header.withPinnedHeader(36), null
                        });
        final PatternChapterIndex.Pixels pixels = index.measure(176, 8, 1f);
        assertEquals(3, index.breadth());
        assertEquals(5, index.groupCount());
        assertEquals(0, index.first(0));
        assertEquals(1, index.first(1));
        assertEquals(2, index.first(2));
        assertEquals(5, index.first(3));
        assertEquals(6, index.first(4));
        assertEquals(3, index.count(2));
        assertEquals(3, index.groupForPosition(5));
        assertEquals(4, index.line(4));
        assertTrue(index.hasPinnedHeaders());
        assertTrue(index.isPinnedHeader(0));
        assertFalse(index.isPinnedHeader(1));
        assertFalse(index.isPinnedHeader(2));
        assertTrue(index.isPinnedHeader(3));
        assertFalse(index.isPinnedHeader(4));
        final GridPatternItemDefinition logical = index.definition(0).itemAt(0);
        assertEquals(3, vertical ? logical.getWidth() : logical.getHeight());
        assertEquals(1, vertical ? logical.getHeight() : logical.getWidth());
        final PatternGeometry.Tile tile = pixels.geometry(0).tile(0);
        assertEquals(176, vertical ? tile.mWidth : tile.mHeight);
        assertEquals(48, tile.mEnd);
        assertEquals(56, pixels.start(1));
        assertEquals(240, pixels.start(2));
        assertEquals(301, pixels.start(3));
        assertEquals(345, pixels.start(4));
        assertNull(pixels.pinnedHeaderAt(-1));
        final PatternChapterIndex.PinnedHeader first = pixels.pinnedHeaderAt(0);
        assertEquals(0, first.mGroup);
        assertEquals(0, first.mPosition);
        assertEquals(48, first.mExtent);
        assertEquals(0, first.mNaturalStart);
        assertEquals(232, first.mOccupiedEnd);
        for (final int s : new int[] {0, 16, 176, 200, 231, 200, 176, 16, 0}) {
            assertSame(first, pixels.pinnedHeaderAt(s));
            assertEquals(Math.min(s, 184), first.placedStart(s));
        }
        for (final int s : new int[] {232, 239, 240, 300, 337, 344, 345}) {
            assertNull(pixels.pinnedHeaderAt(s));
        }
        final PatternChapterIndex.PinnedHeader alone = pixels.pinnedHeaderAt(336);
        assertEquals(5, alone.mPosition);
        assertEquals(301, alone.placedStart(336));
        assertEquals(337, alone.mOccupiedEnd);
    }

    @Test
    public void sparseCroppedBodiesKeepTheirBlankLinesAndSnapshotsSurviveResize() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final GridPatternGroupDefinition pattern =
                    new GridPatternGroupDefinition(
                            vertical,
                            Arrays.asList(
                                    tile(vertical, 0, 0, 1, 2),
                                    tile(vertical, 3, 1, 1, 1),
                                    tile(vertical, 9, 0, 1, 1)));
            final SectionLayout policy = SectionLayout.mosaic(pattern).withPinnedHeader(30);
            final PatternChapterIndex index =
                    PatternChapterIndex.sections(
                            fallback(vertical),
                            new int[] {3, 1},
                            new SectionLayout[] {policy, policy});
            final PatternChapterIndex.Pixels first = index.measure(100, 0, 1f);
            final PatternChapterIndex.Pixels resized = index.measure(200, 0, 1f);
            assertEquals(5, index.line(2));
            assertEquals(230, first.start(2));
            assertEquals(430, resized.start(2));
            assertEquals(0, first.pinnedHeaderAt(100).mPosition);
            assertEquals(200, first.pinnedHeaderAt(225).placedStart(225));
            assertEquals(3, first.pinnedHeaderAt(230).mPosition);
            assertEquals(0, resized.pinnedHeaderAt(230).mPosition);
            assertEquals(200, first.pinnedHeaderAt(229).placedStart(229));
        }
    }

    @Test
    public void distantSeeksUseLongCoordinatesAndDoNotExpandTheRepeatedRows() {
        final int count = Integer.MAX_VALUE - 2;
        final SectionLayout header = SectionLayout.rows().withPinnedHeader(50);
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback(true), new int[] {count, 2}, new SectionLayout[] {header, header});
        final PatternChapterIndex.Pixels pixels = index.measure(1000, 1, 1f);
        final long start = 51L + (count - 1L) * 1001;
        assertEquals(start, pixels.start(count));
        assertEquals(count - 1, pixels.groupForPixel(start - 2));
        assertNull(pixels.pinnedHeaderAt(start - 1));
        assertEquals(count, pixels.pinnedHeaderAt(start).mPosition);
        assertEquals(0, pixels.pinnedHeaderAt(start - 2).mPosition);
        assertEquals(start - 51, pixels.pinnedHeaderAt(start - 2).placedStart(start - 2));
        assertNull(pixels.pinnedHeaderAt(Long.MAX_VALUE));
    }

    @Test
    public void theBasePolicyAndItsOtherHeaderKeepIndependentDimensions() {
        final SectionLayout plain = SectionLayout.grid(3);
        final SectionLayout narrow = plain.withPinnedHeader(17);
        final SectionLayout tall = narrow.withPinnedHeader(100);
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback(true),
                        new int[] {4, 4, 4},
                        new SectionLayout[] {narrow, plain, tall});
        final PatternChapterIndex.Pixels pixels = index.measure(101, 5, 2f);
        assertEquals(17, pixels.geometry(0).tile(0).mHeight);
        assertEquals(3, index.count(1));
        assertFalse(index.isPinnedHeader(2));
        assertEquals(100, pixels.geometry(4).tile(0).mHeight);
        assertEquals(1, index.count(4));
        assertEquals(101, pixels.geometry(4).tile(0).mWidth);
    }

    @Test
    public void adjacentHeaderOnlySectionsHandOffAtTheExactEdgeInEitherDirection() {
        final SectionLayout tall = SectionLayout.rows().withPinnedHeader(96);
        final SectionLayout shortBand = tall.withPinnedHeader(9);
        for (final boolean vertical : new boolean[] {true, false}) {
            final PatternChapterIndex index =
                    PatternChapterIndex.sections(
                            fallback(vertical),
                            new int[] {0, 1, 0, 1, 0},
                            new SectionLayout[] {tall, tall, tall, shortBand, tall});
            final PatternChapterIndex.Pixels pixels = index.measure(37, 0, 1f);
            assertEquals(2, index.groupCount());
            assertEquals(2, index.line(2));
            for (final int s : new int[] {95, 96, 104, 105, 104, 96, 95}) {
                final PatternChapterIndex.PinnedHeader header = pixels.pinnedHeaderAt(s);
                if (s == 105) assertNull(header);
                else {
                    final boolean first = s < 96;
                    assertEquals(first ? 0 : 1, header.mPosition);
                    assertEquals(first ? 0 : 96, header.placedStart(s));
                }
            }
            final PatternChapterIndex empty =
                    PatternChapterIndex.sections(
                            fallback(vertical), new int[] {0}, new SectionLayout[] {tall});
            assertFalse(empty.hasPinnedHeaders());
            assertFalse(empty.isPinnedHeader(0));
            assertNull(empty.measure(37, 8, 1f).pinnedHeaderAt(0));
        }
    }

    @Test
    public void remoteOccupiedLaneDoesNotExpandTheHeaderOrRoundAwayItsLastPixel() {
        for (final boolean vertical : new boolean[] {true, false}) {
            final GridPatternGroupDefinition distant =
                    new GridPatternGroupDefinition(
                            vertical,
                            Collections.singletonList(
                                    tile(vertical, 0, Integer.MAX_VALUE - 1, 1, 1)));
            final SectionLayout policy = SectionLayout.mosaic(distant).withPinnedHeader(31);
            final PatternChapterIndex index =
                    PatternChapterIndex.sections(
                            fallback(vertical),
                            new int[] {2, 1},
                            new SectionLayout[] {policy, policy});
            final PatternChapterIndex.Pixels pixels = index.measure(101, 3, 0.5f);
            assertEquals(Integer.MAX_VALUE, index.breadth());
            assertSame(index.definition(0), index.definition(2));
            assertSame(pixels.geometry(0), pixels.geometry(2));
            final GridPatternItemDefinition logical = index.definition(0).itemAt(0);
            assertEquals(Integer.MAX_VALUE, vertical ? logical.getWidth() : logical.getHeight());
            final PatternGeometry.Tile tile = pixels.geometry(0).tile(0);
            assertEquals(101, vertical ? tile.mWidth : tile.mHeight);
            assertEquals(31, tile.mEnd);
        }
    }

    @Test
    public void extentMustBePositive() {
        for (final int invalid : new int[] {0, -1}) {
            try {
                SectionLayout.rows().withPinnedHeader(invalid);
                fail("Accepted a nonpositive heading extent");
            } catch (final IllegalArgumentException expected) {
                assertFalse(expected.getMessage().isEmpty());
            }
        }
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
