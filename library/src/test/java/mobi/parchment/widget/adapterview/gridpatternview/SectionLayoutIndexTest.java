// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Collections;
import java.util.Random;
import org.junit.Test;

public final class SectionLayoutIndexTest {
    @Test
    public void mixedSectionsKeepTheirOwnGridAndCropEachChapterAtItsOccupiedTile() {
        verifyMixed(true);
        verifyMixed(false);
    }

    private static void verifyMixed(final boolean vertical) {
        final PatternChapterIndex.Template fallback = fallback(vertical);
        final GridPatternGroupDefinition mosaic = sparse(vertical);
        final SectionLayout hero = SectionLayout.mosaic(mosaic);
        final SectionLayout grid = SectionLayout.grid(3);
        final SectionLayout[] policies = {hero, SectionLayout.rows(), grid, hero, null, hero};
        final int[] counts = {0, 2, 4, 4, 1, 2};
        final PatternChapterIndex index = PatternChapterIndex.sections(fallback, counts, policies);
        final PatternChapterIndex.Pixels pixels = index.measure(120, 0, 1f);
        final int[] first = {0, 1, 2, 5, 6, 9, 10, 11, 13};
        final int[] lines = {0, 1, 2, 3, 4, 9, 11, 14, 16};
        final int[] starts = {0, 120, 240, 280, 320, 470, 530, 890, 950};
        assertEquals(8, index.groupCount());
        assertEquals(4, index.breadth());
        for (int group = 0; group <= index.groupCount(); group++) {
            assertEquals(first[group], index.first(group));
            assertEquals(lines[group], index.line(group));
            assertEquals(starts[group], pixels.start(group));
            if (group < index.groupCount()) {
                assertEquals(group, pixels.groupForPixel(starts[group]));
                assertEquals(group, index.groupForPosition(first[group + 1] - 1));
            }
        }
        assertEquals(3, index.definition(2).getNumberOfItems());
        final PatternGeometry.Tile gridTile = pixels.geometry(2).tile(2);
        assertEquals(80, vertical ? gridTile.mLeft : gridTile.mTop);
        assertEquals(40, vertical ? gridTile.mWidth : gridTile.mHeight);
        assertSame(index.definition(4), index.definition(7));
        assertSame(pixels.geometry(4), pixels.geometry(7));
        counts[1] = 300;
        policies[2] = null;
        assertEquals(13, index.itemCount());
        assertEquals(3, index.definition(2).getNumberOfItems());
    }

    @Test
    public void authoredPolicyCopiesGroupArrayMutableGroupAndTileValuesAtConstruction() {
        final GridPatternGroupDefinition group = sparse(true);
        final GridPatternGroupDefinition[] source = {group, fallbackGroup(true)};
        final SectionLayout first = SectionLayout.mosaic(source);
        group.getGridPatternItemDefinitions().clear();
        source[0] = null;
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback(true), new int[] {8, 2}, new SectionLayout[] {first, first});
        assertEquals(3, index.count(0));
        assertEquals(1, index.count(1));
        assertEquals(3, index.count(2));
        assertEquals(1, index.count(3));
        assertEquals(2, index.count(4));
        assertEquals(4, index.definition(0).getWidth());
        assertSame(index.definition(0), index.definition(4));
    }

    @Test
    public void distantSeeksUseLongChapterCoordinatesAndASecondMeasurementLeavesFirstIntact() {
        final PatternChapterIndex.Template fallback = fallback(true);
        final SectionLayout[] layouts = {null, SectionLayout.grid(3), null};
        final int[] counts = {Integer.MAX_VALUE - 6, 5, 1};
        final PatternChapterIndex index = PatternChapterIndex.sections(fallback, counts, layouts);
        final int grid = counts[0];
        assertEquals(grid, index.groupForPosition(grid + 2));
        assertEquals(grid + 1, index.groupForPosition(grid + 4));
        assertEquals(grid + 2, index.groupForPosition(Integer.MAX_VALUE - 1));
        assertEquals(3L * grid + 2, index.line(grid + 2));
        final PatternChapterIndex.Pixels before = index.measure(119, 1, 1f);
        final long gridTop = 360L * grid;
        assertEquals(gridTop, before.start(grid));
        assertEquals(grid, before.groupForPixel(gridTop + 39));
        assertEquals(grid + 1, before.groupForPixel(gridTop + 40));
        final PatternChapterIndex.Pixels after = index.measure(59, 1, 1f);
        assertEquals(180L * grid, after.start(grid));
        assertEquals(gridTop, before.start(grid));
        assertNotSame(before.geometry(grid), after.geometry(grid));
        final PatternChapterIndex next =
                PatternChapterIndex.sections(fallback, new int[] {2, 5, 1}, layouts);
        assertSame(after.geometry(grid), next.measure(59, 1, 1f).geometry(2));
    }

    @Test
    public void sparseGridKeepsItsDeclaredCrossAxisSizeAndOnlyReportsOccupiedColumns() {
        final SectionLayout huge = SectionLayout.grid(Integer.MAX_VALUE);
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback(true), new int[] {2}, new SectionLayout[] {huge});
        assertEquals(2, index.breadth());
        assertEquals(1, index.groupCount());
        final PatternGeometry.Tile first = index.measure(200, 0, 1f).geometry(0).tile(0);
        assertEquals(1, first.mWidth);
        final SectionLayout grid = SectionLayout.grid(5);
        final PatternChapterIndex partial =
                PatternChapterIndex.sections(
                        fallback(false), new int[] {2}, new SectionLayout[] {grid});
        final PatternGeometry.Tile second = partial.measure(100, 0, 1f).geometry(0).tile(1);
        assertEquals(20, second.mTop);
        assertEquals(20, second.mHeight);
    }

    @Test
    public void sectionsSharingAGridReuseItsWidestOccupiedBandInEitherOrder() {
        final SectionLayout grid = SectionLayout.grid(20);
        final PatternChapterIndex.Template fallback = fallback(true);
        final PatternChapterIndex mixed =
                PatternChapterIndex.sections(
                        fallback, new int[] {1, 4, 2}, new SectionLayout[] {grid, grid, grid});
        assertSame(mixed.definition(0), mixed.definition(1));
        assertSame(mixed.definition(0), mixed.definition(2));
        final PatternChapterIndex.Pixels measured = mixed.measure(240, 0, 1f);
        assertSame(measured.geometry(0), measured.geometry(1));
        assertEquals(1, mixed.count(0));
        assertEquals(4, mixed.count(1));
        assertEquals(2, mixed.count(2));
        final PatternChapterIndex larger =
                PatternChapterIndex.sections(fallback, new int[] {16}, new SectionLayout[] {grid});
        assertEquals(16, larger.breadth());
        assertEquals(4, mixed.breadth());
        assertEquals(4, mixed.definition(0).getNumberOfItems());
    }

    @Test
    public void emptySectionsContributeNoGroupOrGapAndInvalidSizesAreRejected() {
        final PatternChapterIndex.Template fallback = fallback(false);
        final SectionLayout[] layouts = {SectionLayout.grid(5), null};
        final PatternChapterIndex empty =
                PatternChapterIndex.sections(fallback, new int[] {0, 0}, layouts);
        assertEquals(0, empty.groupCount());
        assertEquals(0, empty.line(0));
        assertEquals(-1, empty.groupForPosition(0));
        assertEquals(0, empty.measure(100, 20, 1f).start(0));
        assertEquals(-1, empty.measure(100, 20, 1f).groupForPixel(0));
        assertInvalid(fallback, new int[] {1}, layouts);
        assertInvalid(fallback, new int[] {-1, 1}, layouts);
        assertInvalid(fallback, new int[] {Integer.MAX_VALUE, 1}, layouts);
        try {
            SectionLayout.grid(0);
            fail("Accepted empty grid");
        } catch (final IllegalArgumentException expected) {
            assertFalse(expected.getMessage().isEmpty());
        }
        final GridPatternGroupDefinition emptyGroup = new GridPatternGroupDefinition(true, null);
        assertInvalidMosaic();
        assertInvalidMosaic(emptyGroup);
        assertInvalidMosaic((GridPatternGroupDefinition) null);
    }

    @Test
    public void randomSectionRunsMatchWalkingTilesForGroupPixelsAndCollectionLines() {
        final Random random = new Random(1010);
        for (int run = 0; run < 40; run++) {
            final boolean vertical = random.nextBoolean();
            final int breadth = 90 + random.nextInt(180);
            final int spacing = random.nextInt(6);
            final GridPatternGroupDefinition sparse = sparse(vertical);
            final GridPatternGroupDefinition tall = fallbackGroup(vertical);
            final GridPatternGroupDefinition rows = band(vertical, 1);
            final GridPatternGroupDefinition pair = band(vertical, 2);
            final GridPatternGroupDefinition[][] expected = {
                {rows}, {pair}, {sparse, tall}, {tall}
            };
            final SectionLayout[] choices = {
                SectionLayout.rows(),
                SectionLayout.grid(2),
                SectionLayout.mosaic(sparse, tall),
                null
            };
            final int[] counts = new int[25];
            final int[] selected = new int[counts.length];
            final SectionLayout[] layouts = new SectionLayout[counts.length];
            for (int s = 0; s < counts.length; s++) {
                counts[s] = random.nextInt(12);
                selected[s] = random.nextInt(choices.length);
                layouts[s] = choices[selected[s]];
            }
            final PatternChapterIndex index =
                    PatternChapterIndex.sections(fallback(vertical), counts, layouts);
            final PatternChapterIndex.Pixels pixels = index.measure(breadth, spacing, 1f);
            int global = 0;
            int group = 0;
            int lanes = 0;
            long line = 0;
            long start = 0;
            for (int s = 0; s < counts.length; s++) {
                final GridPatternGroupDefinition[] groups = expected[selected[s]];
                int definition = 0;
                int remaining = counts[s];
                while (remaining > 0) {
                    final GridPatternGroupDefinition pattern = groups[definition];
                    final int n = Math.min(remaining, pattern.getNumberOfItems());
                    final PatternGeometry geometry = pattern.geometry(breadth, spacing, 1f);
                    assertEquals(n, index.count(group));
                    assertEquals(global, index.first(group));
                    assertEquals(line, index.line(group));
                    assertEquals(start, pixels.start(group));
                    int occupied = 0;
                    int extent = 0;
                    for (int i = 0; i < n; i++) {
                        final GridPatternItemDefinition tile = pattern.itemAt(i);
                        final int bottom = tile.getTop() + tile.getHeight();
                        final int right = tile.getLeft() + tile.getWidth();
                        occupied = Math.max(occupied, vertical ? bottom : right);
                        lanes = Math.max(lanes, vertical ? right : bottom);
                        extent = Math.max(extent, geometry.tile(i).mEnd);
                        assertEquals(group, index.groupForPosition(global + i));
                        assertEquals(
                                geometry.tile(i).mStart, pixels.geometry(group).tile(i).mStart);
                        assertEquals(geometry.tile(i).mEnd, pixels.geometry(group).tile(i).mEnd);
                    }
                    assertEquals(group, pixels.groupForPixel(start));
                    assertEquals(group, pixels.groupForPixel(start + extent + spacing - 1));
                    line += occupied;
                    start += extent + spacing;
                    remaining -= n;
                    global += n;
                    group++;
                    definition = (definition + 1) % groups.length;
                }
            }
            assertEquals(global, index.itemCount());
            assertEquals(lanes, index.breadth());
            assertEquals(line, index.line(group));
            assertEquals(start, pixels.start(group));
        }
    }

    @Test
    public void editingTheSourceTileBeforeEitherHostMeasuresLeavesTheAuthoredRectangleIntact() {
        final MutableTile tile = new MutableTile();
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(true, Collections.singletonList(tile));
        final SectionLayout policy = SectionLayout.mosaic(group);
        tile.mWidth = 8;
        for (final boolean vertical : new boolean[] {true, false}) {
            final PatternChapterIndex index =
                    PatternChapterIndex.sections(
                            fallback(vertical), new int[] {1}, new SectionLayout[] {policy});
            final GridPatternItemDefinition owned = index.definition(0).itemAt(0);
            assertEquals(2, owned.getWidth());
            assertEquals(1, owned.getHeight());
            assertEquals(vertical ? 2 : 1, index.breadth());
        }
    }

    @Test
    public void
            snapshotMeasurementReusesTheDefinitionGeometryAndKeepsCallerDefinitionsIndependent() {
        final GridPatternGroupDefinition mutable = band(true, 3);
        assertNotSame(mutable.geometry(90, 0, 1f), mutable.geometry(90, 0, 1f));
        final GridPatternGroupDefinition custom = new CustomSnapshot(mutable);
        assertNotSame(custom.geometry(90, 0, 1f), custom.geometry(90, 0, 1f));
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        fallback(true),
                        new int[] {12},
                        new SectionLayout[] {SectionLayout.mosaic(mutable)});
        final PatternGeometry measured = index.measure(90, 0, 1f).geometry(0);
        final GridPatternGroupDefinition owned = index.definition(0);
        assertSame(measured, owned.geometry(90, 0, 1f));
        assertNotSame(measured, owned.geometry(91, 0, 1f));
    }

    private static final class CustomSnapshot extends GridPatternGroupDefinition {
        private CustomSnapshot(final GridPatternGroupDefinition source) {
            super(source, true);
        }
    }

    private static final class MutableTile extends GridPatternItemDefinition {
        private int mWidth = 2;

        private MutableTile() {
            super(0, 0, 1, 2);
        }

        @Override
        public int getWidth() {
            return mWidth;
        }
    }

    private static GridPatternGroupDefinition band(final boolean vertical, final int lanes) {
        final GridPatternGroupDefinition group = new GridPatternGroupDefinition(vertical, null);
        for (int lane = 0; lane < lanes; lane++)
            group.addGridPatternItemDefinition(tile(vertical, 0, lane, 1, 1));
        return group;
    }

    private static void assertInvalidMosaic(final GridPatternGroupDefinition... groups) {
        try {
            SectionLayout.mosaic(groups);
            fail("Accepted empty mosaic group");
        } catch (final IllegalArgumentException expected) {
            assertFalse(expected.getMessage().isEmpty());
        }
    }

    private static void assertInvalid(
            final PatternChapterIndex.Template fallback,
            final int[] counts,
            final SectionLayout[] layouts) {
        try {
            PatternChapterIndex.sections(fallback, counts, layouts);
            fail("Accepted invalid section counts");
        } catch (final IllegalArgumentException expected) {
            assertFalse(expected.getMessage().isEmpty());
        }
    }

    private static GridPatternGroupDefinition fallbackGroup(final boolean vertical) {
        return new GridPatternGroupDefinition(
                vertical, Collections.singletonList(tile(vertical, 0, 0, 3, 1)));
    }

    private static PatternChapterIndex.Template fallback(final boolean vertical) {
        return new PatternChapterIndex.Template(
                vertical, Collections.singletonList(fallbackGroup(vertical)));
    }

    private static GridPatternGroupDefinition sparse(final boolean vertical) {
        return new GridPatternGroupDefinition(
                vertical,
                Arrays.asList(
                        tile(vertical, 0, 0, 2, 2),
                        tile(vertical, 0, 2, 1, 2),
                        tile(vertical, 4, 2, 1, 1)));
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
