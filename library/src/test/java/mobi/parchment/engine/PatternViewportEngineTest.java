// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine.GroupSpec;
import mobi.parchment.engine.PatternViewportEngine.SectionSpec;
import mobi.parchment.engine.PatternViewportEngine.Template;
import mobi.parchment.engine.PatternViewportEngine.TileSpec;
import org.junit.Test;

/** Pure-JVM tests covering pattern viewport, template, group, interval, and visible buffer math. */
public final class PatternViewportEngineTest {

    @Test
    public void groupSpecFiltersInvalidTilesAndExposesGridUnits() {
        final List<TileSpec> mixed =
                Arrays.asList(
                        null,
                        new TileSpec(-1, 0, 1, 1),
                        new TileSpec(0, -1, 1, 1),
                        new TileSpec(0, 0, 0, 1),
                        new TileSpec(0, 0, 1, 0),
                        new TileSpec(Integer.MAX_VALUE, 0, 2, 1),
                        new TileSpec(0, Integer.MAX_VALUE, 1, 2),
                        new TileSpec(0, 0, 2, 3),
                        new TileSpec(2, 1, 1, 2));
        final GroupSpec trimmed = GroupSpec.of(true, mixed);
        assertEquals(3, trimmed.widthUnits());
        assertEquals(3, trimmed.heightUnits());

        final GroupSpec exact =
                GroupSpec.of(
                        false, Arrays.asList(new TileSpec(0, 0, 2, 1), new TileSpec(0, 1, 2, 2)));
        assertEquals(3, exact.widthUnits());
        assertEquals(2, exact.heightUnits());

        try {
            GroupSpec.of(true, Collections.singletonList(new TileSpec(0, 0, 0, 1)));
            fail("Expected IllegalArgumentException for all-undrawable group");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("at least one tile"));
        }
    }

    @Test
    public void templateAndSectionSpecValidateAndExposeMetadata() {
        final GroupSpec verticalGroup =
                GroupSpec.of(
                        true,
                        Arrays.asList(
                                new TileSpec(0, 0, 1, 1),
                                new TileSpec(0, 1, 1, 1),
                                new TileSpec(1, 0, 1, 2)));
        final Template horizontal = Template.of(false, Arrays.asList(verticalGroup, verticalGroup));
        assertFalse(horizontal.isVertical());
        assertEquals(2, horizontal.groupCount());
        assertEquals(6, horizontal.capacity());

        try {
            Template.of(true, Collections.<GroupSpec>emptyList());
            fail("Expected IllegalArgumentException for empty template");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("at least one tile group"));
        }

        final SectionSpec gridNoHeader = SectionSpec.grid(3, 0, true, 24);
        assertEquals(0, gridNoHeader.headerExtentPx());
        assertFalse(gridNoHeader.isPinnedHeader());
        assertEquals(24, gridNoHeader.footerExtentPx());

        final SectionSpec gridPinned = SectionSpec.grid(2, 60, true, 0);
        assertEquals(60, gridPinned.headerExtentPx());
        assertTrue(gridPinned.isPinnedHeader());
        assertEquals(0, gridPinned.footerExtentPx());

        final SectionSpec gridUnpinned = SectionSpec.grid(2, 60, false, 12);
        assertFalse(gridUnpinned.isPinnedHeader());
        assertEquals(12, gridUnpinned.footerExtentPx());

        final SectionSpec mosaicNoHeader =
                SectionSpec.mosaic(Collections.singletonList(verticalGroup), 0, true, 18);
        assertEquals(0, mosaicNoHeader.headerExtentPx());
        assertFalse(mosaicNoHeader.isPinnedHeader());
        assertEquals(18, mosaicNoHeader.footerExtentPx());

        final SectionSpec mosaicUnpinned =
                SectionSpec.mosaic(Collections.singletonList(verticalGroup), 48, false, 0);
        assertEquals(48, mosaicUnpinned.headerExtentPx());
        assertFalse(mosaicUnpinned.isPinnedHeader());

        assertSectionSpecThrows(() -> SectionSpec.grid(0, 0, false, 0));
        assertSectionSpecThrows(() -> SectionSpec.grid(2, -1, false, 0));
        assertSectionSpecThrows(() -> SectionSpec.grid(2, 0, false, -1));
        assertSectionSpecThrows(
                () -> SectionSpec.mosaic(Collections.<GroupSpec>emptyList(), 0, false, 0));
        assertSectionSpecThrows(
                () -> SectionSpec.mosaic(Collections.singletonList(verticalGroup), -1, false, 0));
        assertSectionSpecThrows(
                () -> SectionSpec.mosaic(Collections.singletonList(verticalGroup), 0, false, -1));
    }

    @Test
    public void forChaptersEmptyNonEmptyAndHorizontalTileAccessors() {
        final GroupSpec g =
                GroupSpec.of(
                        false,
                        Arrays.asList(
                                new TileSpec(0, 0, 1, 1),
                                new TileSpec(1, 0, 1, 1),
                                new TileSpec(0, 1, 2, 1)));
        final Template horizontal = Template.of(false, Collections.singletonList(g));

        assertArrayEquals(new int[] {4, 9}, PatternViewportEngine.copyChapterStarts(0, 4, 9));
        assertArrayEquals(new int[] {3}, PatternViewportEngine.copyChapterStarts(3));

        try {
            PatternViewportEngine.forChapters(horizontal, null, -1, 400, 8, 1f);
            fail("Expected IAE for negative itemCount");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("nonnegative"));
        }

        final PatternViewportEngine empty =
                PatternViewportEngine.forChapters(horizontal, new int[0], 0, 400, 8, 1f);
        assertFalse(empty.isVertical());
        assertEquals(400, empty.breadthPx());
        assertEquals(8, empty.spacingPx());
        assertEquals(1f, empty.ratio(), 0f);
        assertEquals(0L, empty.totalLength());
        assertEquals(0, empty.lineCount());
        assertEquals(0, empty.breadthUnits());
        assertEquals(0, empty.groupCount());
        assertEquals(-1, empty.groupForPosition(0));
        assertEquals(-1, empty.groupForPixel(0L));
        assertEquals(0L, empty.scrollForTile(0, 0, 300));
        assertEquals(0L, empty.tileStart(0));
        assertEquals(0L, empty.tileEnd(0));
        assertEquals(0, empty.tileWidth(0));
        assertEquals(0, empty.tileHeight(0));
        assertEquals(0, empty.tileCrossStart(0));
        assertEquals(PatternViewportEngine.NO_EDGE, empty.adjacentEdge(0L, true));
        assertEquals(PatternViewportEngine.NO_EDGE, empty.adjacentEdge(0L, false));
        assertEquals(0, empty.queryVisible(0L, 400));
        assertEquals(0, empty.visibleCount());
        assertEquals(0, empty.queryVisible(0L, 0));
        assertEquals(0, empty.queryVisible(-500L, 400));

        final PatternViewportEngine chaptered =
                PatternViewportEngine.forChapters(horizontal, new int[] {0, 4}, 9, 408, 8, 1.5f);
        assertFalse(chaptered.isVertical());
        assertTrue(chaptered.totalLength() > 0L);
        assertTrue(chaptered.lineCount() > 0);
        assertEquals(2, chaptered.breadthUnits());
        assertEquals(4, chaptered.groupCount());
        assertEquals(0, chaptered.groupForPosition(0));
        assertEquals(2, chaptered.groupForPosition(4));
        assertEquals(-1, chaptered.groupForPosition(-1));
        assertEquals(4, chaptered.firstPositionInGroup(2));
        assertEquals(1, chaptered.itemCountInGroup(1));
        assertTrue(chaptered.lineForGroup(2) > 0L);
        assertEquals(0, chaptered.groupForPixel(0L));
        assertEquals(0L, chaptered.groupStartPixel(0));
        assertTrue(chaptered.scrollForTile(4, 10, 200) > 0L);

        assertEquals(chaptered.tileStart(0), chaptered.tileStart(-5));
        assertEquals(chaptered.tileEnd(8), chaptered.tileEnd(99));
        assertTrue(chaptered.tileWidth(0) > 0);
        assertTrue(chaptered.tileHeight(1) > 0);
        assertTrue(chaptered.tileCrossStart(1) > 0);
        assertEquals(0, chaptered.tileWidth(-1));
        assertEquals(0, chaptered.tileHeight(9));
        assertEquals(0, chaptered.tileCrossStart(9));
        assertEquals(0, chaptered.tileCrossStart(-1));

        final int visible = chaptered.queryVisible(0L, (int) chaptered.totalLength() + 100);
        assertEquals(9, visible);
        assertEquals(9, chaptered.visibleCount());
        assertEquals(chaptered.tileCrossStart(1), chaptered.visibleCrossEdge(1));

        // Chapter-only sections (mSections == null) exercise PixelIndex.firstRun fallback.
        assertEquals(2, chaptered.sectionCount());
        final PatternSectionRange chapterRange = chaptered.section(1);
        assertEquals(4, chapterRange.firstPosition());
        assertEquals(5, chapterRange.itemCount());
        assertTrue(chapterRange.start() > 0L);
        assertEquals(chaptered.totalLength(), chapterRange.occupiedEnd());
    }

    @Test
    public void forSectionsCoversHorizontalVerticalCachingHeadersPinnedAndAdjacentEdges() {
        final GroupSpec g =
                GroupSpec.of(
                        true,
                        Arrays.asList(
                                new TileSpec(0, 0, 1, 1),
                                new TileSpec(0, 1, 1, 1),
                                new TileSpec(1, 0, 1, 2)));
        final Template vertical = Template.of(true, Collections.singletonList(g));
        final Template horizontal = Template.of(false, Collections.singletonList(g));

        try {
            PatternViewportEngine.forSections(
                    vertical, new int[] {4, 5}, new SectionSpec[] {null}, 600, 8, 1f);
            fail("Expected IAE for mismatched section specs");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("section spec"));
        }

        final SectionSpec sharedGrid = SectionSpec.grid(3, 50, true, 30);
        final SectionSpec sharedMosaic =
                SectionSpec.mosaic(Collections.singletonList(g), 40, false, 0);
        final PatternViewportEngine vertEngine =
                PatternViewportEngine.forSections(
                        vertical,
                        new int[] {2, 10, 8, 6},
                        new SectionSpec[] {sharedGrid, sharedGrid, sharedMosaic, null},
                        600,
                        10,
                        1f);
        assertEquals(26, vertEngine.itemCount());
        assertTrue(vertEngine.isHeaderGroup(0));
        assertTrue(vertEngine.isPinnedHeaderGroup(0));
        assertFalse(vertEngine.isHeaderGroup(1));
        assertFalse(vertEngine.isPinnedHeaderGroup(1));

        // Reuse the same SectionSpec instances in horizontal orientation and with larger/smaller
        // counts to exercise SectionDescriptor.template vertical/horizontal cache hits & misses.
        final PatternViewportEngine horizEngine =
                PatternViewportEngine.forSections(
                        horizontal,
                        new int[] {4, 10, 8},
                        new SectionSpec[] {sharedGrid, sharedGrid, sharedMosaic},
                        600,
                        10,
                        1f);
        assertFalse(horizEngine.isVertical());
        assertTrue(horizEngine.hasPinnedHeaders());

        // Trigger a second SectionDescriptor.template call when previous.firstGroupSize() <
        // occupied
        // and when previous.firstGroupSize() >= occupied.
        final SectionSpec growingGrid = SectionSpec.grid(4, 0, false, 0);
        final PatternViewportEngine small =
                PatternViewportEngine.forSections(
                        vertical, new int[] {2}, new SectionSpec[] {growingGrid}, 400, 8, 1f);
        final PatternViewportEngine larger =
                PatternViewportEngine.forSections(
                        vertical, new int[] {4}, new SectionSpec[] {growingGrid}, 400, 8, 1f);
        final PatternViewportEngine cached =
                PatternViewportEngine.forSections(
                        vertical, new int[] {3}, new SectionSpec[] {growingGrid}, 400, 8, 1f);
        assertEquals(2, small.breadthUnits());
        assertEquals(4, larger.breadthUnits());
        assertEquals(3, cached.breadthUnits());

        // Verify PatternPinnedHeader & PatternSectionRange value-object contracts.
        final PatternPinnedHeader header = vertEngine.pinnedHeaderAt(10L);
        assertNotNull(header);
        assertEquals(0, header.group());
        assertEquals(0, header.position());
        assertEquals(0L, header.naturalStart());
        assertEquals(50, header.extent());
        assertTrue(header.occupiedEnd() > 50L);
        assertEquals(10L, header.placedStart(10L));

        final PatternSectionRange sec0 = vertEngine.section(0);
        assertEquals(0, sec0.firstPosition());
        assertEquals(2, sec0.itemCount());
        assertEquals(0L, sec0.start());
        assertEquals(header.occupiedEnd(), sec0.occupiedEnd());
        assertSame(sec0, vertEngine.section(0));

        // Vertical tileCrossStart and PatternVisibleBuffer buffer growth (> 16 visible tiles).
        assertEquals(0, vertEngine.tileCrossStart(0));
        final int allVisible = vertEngine.queryVisible(0L, (int) vertEngine.totalLength() + 100);
        assertEquals(26, allVisible);
        assertEquals(26, vertEngine.visibleCount());
        for (int slot = 0; slot < allVisible; slot++) {
            assertEquals(slot, vertEngine.visiblePosition(slot));
        }

        // Forward and backward adjacentEdge across group boundaries and past both ends.
        final long total = vertEngine.totalLength();
        assertEquals(PatternViewportEngine.NO_EDGE, vertEngine.adjacentEdge(0L, false));
        assertEquals(PatternViewportEngine.NO_EDGE, vertEngine.adjacentEdge(total + 500L, true));
        long cursor = 0L;
        int forwardSteps = 0;
        while (true) {
            final long next = vertEngine.adjacentEdge(cursor + 1L, true);
            if (next == PatternViewportEngine.NO_EDGE) {
                break;
            }
            assertTrue(next > cursor);
            cursor = next;
            forwardSteps++;
        }
        assertTrue(forwardSteps >= 5);

        long backCursor = total + 100L;
        int backwardSteps = 0;
        while (true) {
            final long prev = vertEngine.adjacentEdge(backCursor, false);
            if (prev == PatternViewportEngine.NO_EDGE) {
                break;
            }
            assertTrue(prev < backCursor);
            backCursor = prev;
            backwardSteps++;
        }
        assertTrue(backwardSteps >= 5);
    }

    @Test
    public void patternGroupKernelAndIntervalKernelLimitAndCacheBranches() {
        final PatternGroupKernel emptyV = PatternGroupKernel.equalLanes(true, 3, 0);
        assertEquals(3, emptyV.mWidthUnits);
        assertEquals(0, emptyV.mHeightUnits);
        final PatternGroupKernel emptyH = PatternGroupKernel.equalLanes(false, 3, 0);
        assertEquals(0, emptyH.mWidthUnits);
        assertEquals(3, emptyH.mHeightUnits);
        final PatternGroupKernel nonEmptyH = PatternGroupKernel.equalLanes(false, 3, 2);
        assertEquals(1, nonEmptyH.mWidthUnits);
        assertEquals(3, nonEmptyH.mHeightUnits);

        // Cache hit and cache miss on PatternGroupKernel.geometry.
        final PatternIntervalKernel g1 = nonEmptyH.geometry(300, 6, 1f);
        assertSame(g1, nonEmptyH.geometry(300, 6, 1f));
        final PatternIntervalKernel g2 = nonEmptyH.geometry(360, 6, 1f);
        assertFalse(g1 == g2);

        // TileExtentLimit scaling (both applied and no-op) in vertical and horizontal modes.
        final List<TileSpec> tiles =
                Arrays.asList(
                        new TileSpec(0, 0, 3, 1),
                        new TileSpec(0, 1, 1, 1),
                        new TileSpec(1, 1, 2, 1));
        final TileExtentLimit tightLimit = breadth -> 120;
        final TileExtentLimit looseLimit = breadth -> 10_000;

        final GroupSpec vertClamped = GroupSpec.of(true, tiles, tightLimit);
        final PatternViewportEngine vertEngine =
                PatternViewportEngine.forChapters(
                        Template.of(true, Collections.singletonList(vertClamped)),
                        null,
                        3,
                        600,
                        10,
                        1f);
        assertTrue(vertEngine.tileHeight(0) <= 120);
        assertTrue(vertEngine.tileHeight(1) >= 1);

        final GroupSpec horizClamped = GroupSpec.of(false, tiles, tightLimit);
        final PatternViewportEngine horizEngine =
                PatternViewportEngine.forChapters(
                        Template.of(false, Collections.singletonList(horizClamped)),
                        null,
                        3,
                        600,
                        10,
                        1f);
        assertTrue(horizEngine.tileWidth(0) <= 120);

        final GroupSpec vertUnclamped = GroupSpec.of(true, tiles, looseLimit);
        final PatternViewportEngine unclampedEngine =
                PatternViewportEngine.forChapters(
                        Template.of(true, Collections.singletonList(vertUnclamped)),
                        null,
                        3,
                        600,
                        10,
                        1f);
        assertTrue(unclampedEngine.tileHeight(0) > 120);

        // Exercise PatternIntervalKernel.countQueryVisits, empty tree, pixelEdge fixedExtent,
        // clampInt lower bound, and PatternChapterKernel default createHeader / breadth(0).
        final PatternIntervalKernel emptyTree =
                new PatternIntervalKernel(
                        400, 0, 1f, new PatternIntervalKernel.MeasuredTile[0], true);
        assertEquals(0, emptyTree.countQueryVisits(0, 100));
        assertEquals(0, emptyTree.treeDepth());

        final List<TileSpec> wideTiles = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            wideTiles.add(new TileSpec(i * 2, 0, 2, 1));
        }
        final GroupSpec tallGroup = GroupSpec.of(true, wideTiles);
        final PatternIntervalKernel deep = tallGroup.mKernel.geometry(100, 4, 1f);
        assertEquals(0, deep.countQueryVisits(50, 50));
        assertEquals(1, deep.countQueryVisits(-50, 0));
        assertEquals(1, deep.countQueryVisits(100_000, 100_100));
        assertTrue(deep.countQueryVisits(0, 300) > 1);
        assertTrue(deep.countQueryVisits(1500, 1800) > 1);
        assertTrue(deep.countQueryVisits(4000, 4500) > 1);
        assertTrue(deep.treeDepth() >= 3);

        // Fixed extent cross-axis interior line (line != units).
        assertEquals(100, PatternIntervalKernel.pixelEdge(2, 50, 200, 0, 1f, true, 1L, true));
        assertEquals(200, PatternIntervalKernel.pixelEdge(2, 50, 200, 0, 1f, true, 2L, false));

        // Large positive viewportEnd hitting clampInt(Integer.MIN_VALUE) via visibleBounds.
        final PatternIntervalKernel.MeasuredTile[] hugeTile =
                new PatternIntervalKernel.MeasuredTile[] {
                    new PatternIntervalKernel.MeasuredTile(
                            0, Integer.MAX_VALUE - 5, Integer.MAX_VALUE, 0, 0, 10, 5, 10, 5)
                };
        final PatternViewportEngine.Intervals intervals =
                new PatternViewportEngine.Intervals(100, 0, 1f, hugeTile) {};
        final BitSet bits = new BitSet();
        final long packed = intervals.visibleBounds(0, 100, 1, bits);
        assertEquals(
                100 - (Integer.MAX_VALUE - 5), PatternViewportEngine.Intervals.unpackMin(packed));

        // PatternChapterKernel.TemplateIndex.breadth(0) and default createHeader.
        final PatternTemplateKernel ptKernel =
                Template.of(true, Collections.singletonList(vertClamped)).mKernel;
        assertEquals(0, ptKernel.breadth(0));
        final PatternChapterKernel baseChapters = new PatternChapterKernel(ptKernel, new int[0], 3);
        final PatternChapterKernel.HeaderBounds hb = baseChapters.createHeader(0, 0, 10L, 100L, 20);
        assertEquals(10L, hb.placedStart(5L));
        assertEquals(80L, hb.placedStart(95L));
    }

    private static void assertSectionSpecThrows(final Runnable action) {
        try {
            action.run();
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}
