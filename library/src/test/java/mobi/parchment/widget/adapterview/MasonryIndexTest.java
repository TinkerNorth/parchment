// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Random;
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios;
import org.junit.Test;

public final class MasonryIndexTest {
    @Test
    public void leftmostShortestLaneUsesItsOwnWidthAndExcludesTrailingGap() {
        final MasonryIndex index = new MasonryIndex(null, 18, 3, 1, 2);
        final int[] lanes = {0, 1, 2, 1, 2, 0};
        final int[] lefts = {0, 7, 13, 7, 13, 0};
        final int[] widths = {6, 5, 5, 5, 5, 6};
        final int[] tops = {0, 0, 0, 7, 7, 8};
        for (int p = 0; p < lanes.length; p++) {
            assertEquals(lanes[p], index.lane(p));
            assertEquals(lefts[p], index.left(p));
            assertEquals(widths[p], index.width(p));
            assertEquals(tops[p], index.top(p));
            assertEquals(tops[p] + widths[p], index.bottom(p));
        }
        assertEquals(14, index.knownHeight());
        assertEquals(2, index.knownRowCount());
        assertVisible(index, 6, 7, 6);
        assertVisible(index, 7, 8, 6, 3, 4);
        assertVisible(index, 11, 12, 6, 3, 4, 5);
        assertVisible(index, 12, 14, 6, 5);
        assertVisible(index, 14, Long.MAX_VALUE, 6);
    }

    @Test
    public void tinyAndEmptyViewportsCannotProduceMissingOrOverflowingLanes() {
        final Lookup lookup = squares(3);
        final MasonryIndex empty = new MasonryIndex(lookup, 0, 3, 12, 3);
        assertEquals(0, empty.columnCount());
        assertVisible(empty, 0, Long.MAX_VALUE, 3);
        assertEquals(-1, empty.positionInLane(0, 0, 3));
        assertEquals(0, empty.knownHeight());
        assertEquals(0, lookup.mReads);
        final MasonryIndex tiny =
                new MasonryIndex(lookup, 2, Integer.MAX_VALUE, Integer.MAX_VALUE, 0);
        assertEquals(2, tiny.columnCount());
        assertVisible(tiny, 0, 1, 3, 0, 1);
        assertEquals(1, tiny.left(1));
        assertEquals(1, tiny.width(1));
        final MasonryIndex wideGap = new MasonryIndex(null, 10, 3, Integer.MAX_VALUE, 0);
        assertEquals(0, wideGap.left(0));
        assertEquals(5, wideGap.left(1));
        assertEquals(9, wideGap.left(2));
        assertEquals(1, wideGap.width(2));
        final MasonryIndex huge =
                new MasonryIndex(lookup, Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 1);
        assertVisible(huge, 0, 1, 3, 0, 1, 2);
        assertEquals(2, huge.left(2));
    }

    @Test
    public void negativeBoundsAndEmptyRequestsLeaveUntouchedMetadataCold() {
        final Lookup lookup = squares(4);
        final MasonryIndex index = new MasonryIndex(lookup, 21, 2, 1, 2);
        assertVisible(index, Long.MIN_VALUE, 0, 4);
        assertVisible(index, 20, 20, 4);
        assertVisible(index, 3, 1, 4);
        assertVisible(index, 0, 10, 0);
        assertEquals(0, lookup.mReads);
        assertVisible(index, Long.MIN_VALUE, 2, 4, 0, 1);
        assertEquals(2, lookup.mReads);
        assertVisible(index, 10, 12, 4);
        assertEquals(2, lookup.mReads);
    }

    @Test
    public void veryTallItemsStillIntersectAfterThousandsOfOtherItemsStart() {
        final Lookup lookup = squares(30_000);
        Arrays.fill(lookup.mRatios, 100f);
        lookup.mRatios[0] = 0.001f;
        final MasonryIndex index = new MasonryIndex(lookup, 200, 2, 0, 0);
        assertVisible(index, 12_000, 12_002, 30_000, 0, 12_001, 12_002);
        assertEquals(12_003, lookup.mReads);
        assertVisible(index, 5_000, 5_002, 30_000, 0, 5_001, 5_002);
        assertVisible(index, 12_001, 12_002, 30_000, 0, 12_002);
        assertEquals(12_003, lookup.mReads);
    }

    @Test
    public void metadataOnlySeeksAndReverseViewportsMatchASequentialPackingOracle() {
        final int count = 100_000;
        final int columns = 5;
        final Lookup lookup = squares(count);
        final Random random = new Random(9314);
        final float[] ratios = {1f, 3f / 4, 16f / 9, 1f / 64, 9f, 1f / 7};
        final int[] lanes = new int[count];
        final int[] rows = new int[count];
        final long[] tops = new long[count];
        final long[] bottoms = new long[count];
        final long[] next = new long[columns];
        final int[] counts = new int[columns];
        for (int p = 0; p < count; p++) {
            lookup.mRatios[p] = ratios[random.nextInt(ratios.length)];
            int shortest = 0;
            for (int lane = 1; lane < columns; lane++) {
                if (next[lane] < next[shortest]) shortest = lane;
            }
            lanes[p] = shortest;
            rows[p] = counts[shortest]++;
            tops[p] = next[shortest];
            final int width = shortest < 2 ? 101 : 100;
            bottoms[p] = tops[p] + Math.round(width / (double) lookup.mRatios[p]);
            next[shortest] = bottoms[p] + 8;
        }
        final MasonryIndex index = new MasonryIndex(lookup, 514, columns, 3, 8);
        assertEquals(tops[91_000], index.top(91_000));
        assertEquals(91_001, lookup.mReads);
        for (int run = 0; run < 150; run++) {
            final int p = random.nextInt(89_000);
            assertEquals(lanes[p], index.lane(p));
            assertEquals(rows[p], index.row(p));
            assertEquals(p, index.positionInLane(lanes[p], rows[p], count));
            assertEquals(rows[p], index.rowNear(lanes[p], tops[p], count));
            final long start = tops[p] + random.nextInt(30) - 10;
            final long end = start + 730;
            final int size = index.collectVisible(start, end, count);
            int found = 0;
            for (int i = 0; i < count && tops[i] < end; i++) {
                if (bottoms[i] > start) assertEquals(i, index.visiblePosition(found++));
            }
            assertEquals(found, size);
        }
        assertEquals(91_001, lookup.mReads);
        index.ensureThrough(Long.MAX_VALUE, count);
        assertEquals(count, lookup.mReads);
        assertEquals(count, index.packedCount());
        assertEquals(Arrays.stream(next).max().getAsLong() - 8, index.knownHeight());
        assertEquals(Arrays.stream(counts).max().getAsInt(), index.knownRowCount());
    }

    @Test
    public void suffixRepackAfterEditRetainsOnlyUnchangedPrefixAndRemovesOldLaneAssignments() {
        final Lookup lookup = squares(50);
        final MasonryIndex index = new MasonryIndex(lookup, 80, 4, 0, 4);
        index.ensureThrough(Long.MAX_VALUE, 45);
        index.invalidateFrom(60);
        assertEquals(45, index.packedCount());
        lookup.mRatios[7] = 0.1f;
        index.invalidateFrom(7);
        assertEquals(7, index.packedCount());
        assertEquals(44, index.knownHeight());
        assertEquals(2, index.knownRowCount());
        final MasonryIndex fresh = new MasonryIndex(new Lookup(lookup.mRatios), 80, 4, 0, 4);
        for (int p = 0; p < 32; p++) {
            assertEquals(fresh.top(p), index.top(p));
            assertEquals(fresh.bottom(p), index.bottom(p));
            assertEquals(fresh.row(p), index.row(p));
            assertEquals(fresh.lane(p), index.lane(p));
        }
        assertEquals(45 + 32 - 7, lookup.mReads);
        index.invalidateFrom(2);
        assertEquals(1, index.knownRowCount());
        assertEquals(20, index.knownHeight());
        index.invalidateFrom(0);
        assertEquals(0, index.knownHeight());
        assertEquals(0, index.knownRowCount());
        assertVisible(index, 0, 1, 5, 0, 1, 2, 3);
    }

    @Test
    public void rowNavigationCrossesGapsClampsEndsAndRejectsUnoccupiedLanes() {
        final MasonryIndex index = new MasonryIndex(null, 30, 3, 0, 6);
        assertEquals(-1, index.rowNear(2, 100, 2));
        assertEquals(-1, index.rowNear(-1, 0, 2));
        assertEquals(-1, index.positionInLane(3, 0, 9));
        assertEquals(-1, index.positionInLane(0, -1, 9));
        assertEquals(-1, index.positionInLane(0, 10, 9));
        assertEquals(0, index.rowNear(0, Long.MIN_VALUE, 9));
        assertEquals(0, index.rowNear(0, 13, 9));
        assertEquals(1, index.rowNear(0, 14, 9));
        assertEquals(1, index.rowNear(0, 16, 9));
        assertEquals(2, index.rowNear(0, Long.MAX_VALUE, 9));
        final MasonryIndex cold = new MasonryIndex(null, 30, 3, 0, 6);
        assertEquals(2, cold.rowNear(1, 30, 9));
        assertEquals(7, cold.positionInLane(1, 2, 9));
    }

    @Test
    public void adjacentRowsGiveTheirSharedEdgeToTheFollowingRow() {
        final MasonryIndex index = new MasonryIndex(null, 20, 2, 0, 0);
        assertEquals(1, index.rowNear(1, 10, 4));
        assertEquals(1, index.rowNear(1, 20, 4));
    }

    @Test
    public void allInvalidRatiosIdentifyTheirPositionAndCanBeCorrectedWithoutResetting() {
        final float[] invalid = {
            0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY
        };
        final Lookup lookup = squares(4);
        final MasonryIndex index = new MasonryIndex(lookup, 20, 2, 0, 0);
        for (final float ratio : invalid) {
            lookup.mRatios[2] = ratio;
            try {
                index.bottom(2);
                fail("Accepted ratio " + ratio);
            } catch (final IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("position 2"));
            }
            assertEquals(2, index.packedCount());
        }
        lookup.mRatios[2] = 4;
        assertEquals(13, index.bottom(2));
    }

    @Test
    public void minAndMaxFiniteRatiosRoundSafelyAndContentCoordinatesCanExceedIntegers() {
        final Lookup lookup = new Lookup(new float[] {Float.MAX_VALUE, Float.MIN_VALUE, 1f});
        final MasonryIndex index =
                new MasonryIndex(lookup, 20, 1, Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(1L, index.bottom(0));
        assertEquals(1L + Integer.MAX_VALUE, index.top(1));
        assertEquals(index.top(1) + 0x00ffffff, index.bottom(1));
        final long top = index.bottom(1) + Integer.MAX_VALUE;
        assertEquals(top, index.top(2));
        assertVisible(index, top, top + 1, 3, 2);
        assertEquals(top + 20, index.knownHeight());
    }

    @Test
    public void checkpointedSeeksAndBlockBoundariesMatchSequentialOracleAcrossHundredThousand() {
        final int count = 100_000;
        final int columns = 4;
        final Lookup lookup = squares(count);
        final Random random = new Random(4042);
        final float[] ratios = {1f, 0.5f, 2f, 4f / 3f, 3f / 4f, 0.01f};
        final int[] lanes = new int[count];
        final int[] rows = new int[count];
        final long[] tops = new long[count];
        final long[] bottoms = new long[count];
        final long[] next = new long[columns];
        final int[] counts = new int[columns];
        for (int p = 0; p < count; p++) {
            lookup.mRatios[p] = ratios[random.nextInt(ratios.length)];
            int shortest = 0;
            for (int lane = 1; lane < columns; lane++) {
                if (next[lane] < next[shortest]) shortest = lane;
            }
            lanes[p] = shortest;
            rows[p] = counts[shortest]++;
            tops[p] = next[shortest];
            final int width = shortest < 2 ? 100 : 99;
            bottoms[p] = tops[p] + Math.round(width / (double) lookup.mRatios[p]);
            next[shortest] = bottoms[p] + 5;
        }
        final MasonryIndex index = new MasonryIndex(lookup, 407, columns, 3, 5);
        index.ensureThrough(Long.MAX_VALUE, count);
        final int[] boundaries = {
            0, 1, 63, 64, 65, 127, 128, 129, 4095, 4096, 63_999, 64_000, 64_001, count - 1
        };
        for (final int p : boundaries) {
            assertEquals(lanes[p], index.lane(p));
            assertEquals(rows[p], index.row(p));
            assertEquals(tops[p], index.top(p));
            assertEquals(bottoms[p], index.bottom(p));
            assertEquals(p, index.positionInLane(lanes[p], rows[p], count));
            assertEquals(rows[p], index.rowNear(lanes[p], tops[p], count));
            final long start = tops[p];
            final long end = start + 150;
            final int visible = index.collectVisible(start, end, count);
            int expected = 0;
            for (int i = 0; i < count && tops[i] < end; i++) {
                if (bottoms[i] > start) assertEquals(i, index.visiblePosition(expected++));
            }
            assertEquals(expected, visible);
        }
        index.invalidateFrom(64_000);
        assertEquals(64_000, index.packedCount());
        long maxBottom = 0;
        final int[] partialCounts = new int[columns];
        for (int p = 0; p < 64_000; p++) {
            maxBottom = Math.max(maxBottom, bottoms[p]);
            partialCounts[lanes[p]]++;
        }
        assertEquals(maxBottom, index.knownHeight());
        assertEquals(Arrays.stream(partialCounts).max().getAsInt(), index.knownRowCount());
        index.invalidateFrom(64);
        assertEquals(64, index.packedCount());
        index.invalidateFrom(63);
        assertEquals(63, index.packedCount());
    }

    @Test
    public void rangeEditsDiscardVisibleSlotsAndReassignTheNextShortestLane() {
        final Lookup lookup = squares(4);
        final MasonryIndex index = new MasonryIndex(lookup, 40, 2, 0, 0);
        assertVisible(index, 20, 21, 4, 2, 3);
        assertEquals(2, index.mEngine.visibleCount());
        assertEquals(2, index.positionInLane(0, 1, 4));

        lookup.mRatios[0] = 0.5f;
        index.invalidateRange(0, 1, false);
        assertEquals(0, index.mEngine.visibleCount());
        assertVisible(index, 20, 21, 4, 0, 2);
        assertEquals(2, index.positionInLane(1, 1, 4));
        assertEquals(3, index.positionInLane(0, 1, 4));

        index.invalidateRange(2, 4, true);
        assertEquals(0, index.mEngine.visibleCount());
        assertVisible(index, 20, 21, 2, 0);
        assertEquals(-1, index.positionInLane(1, 1, 2));
    }

    @Test
    public void lazyCouplingAfterSingleItemEditMatchesFreshIndexWithBoundedReads() {
        final int count = 100_000;
        final int columns = 4;
        final Lookup lookup = squares(count);
        final Random random = new Random(1310);
        final float[] ratios = {1f, 0.5f, 2f};
        for (int p = 0; p < count; p++) {
            lookup.mRatios[p] = ratios[random.nextInt(ratios.length)];
        }
        lookup.mRatios[7] = 1f;
        final MasonryIndex index = new MasonryIndex(lookup, 200, columns, 0, 0);
        index.ensureThrough(Long.MAX_VALUE, count);
        assertEquals(count, lookup.mReads);

        final int readsBefore = lookup.mReads;
        lookup.mRatios[7] = 1f / 3f;
        index.invalidateRange(7, 8, false);
        assertEquals(readsBefore, lookup.mReads);
        assertEquals(7, index.packedCount());

        final long lastTop = index.top(count - 1);
        final int readsUsed = lookup.mReads - readsBefore;
        assertTrue("Expected < 100 reads after coupling, got " + readsUsed, readsUsed < 100);
        assertEquals(count, index.packedCount());

        final MasonryIndex fresh = new MasonryIndex(new Lookup(lookup.mRatios), 200, columns, 0, 0);
        fresh.ensureThrough(Long.MAX_VALUE, count);
        assertEquals(fresh.top(count - 1), lastTop);
        assertExactParity(fresh, index, count, new Random(77));
    }

    @Test
    public void lazyCouplingHandlesRowCountChangesBlockBoundariesAndSingleColumn() {
        // Explicit rowDelta != 0 coupling: item 2 grows from 10 -> 30, coupling at p = 5 with
        // deltaY = +10 and rowDelta = [-1, +1].
        final int count = 500;
        final Lookup lookup = squares(count);
        final MasonryIndex index = new MasonryIndex(lookup, 20, 2, 0, 0);
        index.ensureThrough(Long.MAX_VALUE, count);
        final int readsBefore = lookup.mReads;
        lookup.mRatios[2] = 1f / 3f;
        index.invalidateRange(2, 3, false);
        assertEquals(readsBefore, lookup.mReads);
        index.ensurePosition(count - 1, count);
        assertEquals(3, lookup.mReads - readsBefore);

        final MasonryIndex fresh1 = new MasonryIndex(new Lookup(lookup.mRatios), 20, 2, 0, 0);
        fresh1.ensureThrough(Long.MAX_VALUE, count);
        assertExactParity(fresh1, index, count, new Random(19));

        // Second edit in a later block with opposite rowDelta, exercising Fenwick accumulation.
        final int readsBeforeSecond = lookup.mReads;
        lookup.mRatios[70] = 1f / 3f;
        index.invalidateRange(70, 71, false);
        index.ensurePosition(count - 1, count);
        assertTrue(lookup.mReads - readsBeforeSecond < 20);
        final MasonryIndex fresh2 = new MasonryIndex(new Lookup(lookup.mRatios), 20, 2, 0, 0);
        fresh2.ensureThrough(Long.MAX_VALUE, count);
        assertExactParity(fresh2, index, count, new Random(23));

        // Exact 64-item block boundary coupling (single-column edit at index 63 couples at p = 64).
        final Lookup singleLookup = squares(300);
        final MasonryIndex single = new MasonryIndex(singleLookup, 40, 1, 0, 3);
        single.ensureThrough(Long.MAX_VALUE, 300);
        final int singleReadsBefore = singleLookup.mReads;
        singleLookup.mRatios[63] = 0.25f;
        single.invalidateRange(63, 64, false);
        single.ensurePosition(299, 300);
        assertEquals(1, singleLookup.mReads - singleReadsBefore);
        final MasonryIndex freshSingle =
                new MasonryIndex(new Lookup(singleLookup.mRatios), 40, 1, 0, 3);
        freshSingle.ensureThrough(Long.MAX_VALUE, 300);
        assertExactParity(freshSingle, single, 300, new Random(31));

        // Two-column edit coupling exactly at p = 64 (items 61..63, rowDelta = [+1, -1]).
        final Lookup boundaryLookup = squares(300);
        final MasonryIndex boundary = new MasonryIndex(boundaryLookup, 20, 2, 0, 0);
        boundary.ensureThrough(Long.MAX_VALUE, 300);
        final int boundaryReadsBefore = boundaryLookup.mReads;
        boundaryLookup.mRatios[61] = 1f / 3f;
        boundary.invalidateRange(61, 62, false);
        boundary.ensurePosition(299, 300);
        assertEquals(3, boundaryLookup.mReads - boundaryReadsBefore);
        final MasonryIndex freshBoundary =
                new MasonryIndex(new Lookup(boundaryLookup.mRatios), 20, 2, 0, 0);
        freshBoundary.ensureThrough(Long.MAX_VALUE, 300);
        assertExactParity(freshBoundary, boundary, 300, new Random(37));
    }

    @Test
    public void consecutiveRangeEditsPartialRepacksAndStructureInvalidationsPreserveExactParity() {
        final int initialCount = 400;
        final int expandedCount = 600;
        final Lookup lookup = squares(expandedCount);
        final Random random = new Random(555);
        final float[] ratios = {1f, 0.5f, 2f};
        for (int p = 0; p < expandedCount; p++) {
            lookup.mRatios[p] = ratios[random.nextInt(ratios.length)];
        }
        lookup.mRatios[80] = 1f;
        lookup.mRatios[12] = 1f;
        final MasonryIndex index = new MasonryIndex(lookup, 300, 3, 0, 0);
        index.ensureThrough(Long.MAX_VALUE, initialCount);

        // 1. Empty range and beyond-packed range are no-ops.
        index.invalidateRange(10, 10, false);
        index.invalidateRange(500, 505, false);
        assertEquals(initialCount, index.packedCount());

        // 2. Later-then-earlier consecutive edits before layout preserve the saved suffix.
        final int reads1 = lookup.mReads;
        lookup.mRatios[80] = 1f / 3f;
        index.invalidateRange(80, 81, false);
        lookup.mRatios[12] = 0.5f;
        index.invalidateRange(12, 13, false);
        assertEquals(reads1, lookup.mReads);
        index.ensurePosition(initialCount - 1, initialCount);
        assertTrue(lookup.mReads - reads1 < 150);
        assertExactParity(
                freshIndex(lookup.mRatios, 300, 3, 0, 0, initialCount),
                index,
                initialCount,
                new Random(1));

        // 3. Earlier-then-later consecutive edits (with firstPosition < columnCount).
        final int reads2 = lookup.mReads;
        lookup.mRatios[0] = 0.5f;
        index.invalidateRange(0, 1, false);
        lookup.mRatios[25] = 2f;
        index.invalidateRange(25, 26, false);
        assertEquals(reads2, lookup.mReads);
        index.ensurePosition(initialCount - 1, initialCount);
        assertExactParity(
                freshIndex(lookup.mRatios, 300, 3, 0, 0, initialCount),
                index,
                initialCount,
                new Random(2));

        // 4. Partial repack followed by later edit, then followed by earlier edit.
        lookup.mRatios[15] = 0.7f;
        index.invalidateRange(15, 16, false);
        index.top(22);
        lookup.mRatios[40] = 1f;
        index.invalidateRange(40, 41, false);
        index.top(30);
        lookup.mRatios[5] = 0.5f;
        index.invalidateRange(5, 6, false);
        index.ensurePosition(initialCount - 1, initialCount);
        assertExactParity(
                freshIndex(lookup.mRatios, 300, 3, 0, 0, initialCount),
                index,
                initialCount,
                new Random(3));

        // 5. Pending suffix followed by structural invalidateRange and invalidateFrom.
        lookup.mRatios[70] = 2f;
        index.invalidateRange(70, 71, false);
        index.invalidateRange(120, 125, true);
        assertEquals(70, index.packedCount());
        index.ensurePosition(initialCount - 1, initialCount);
        assertExactParity(
                freshIndex(lookup.mRatios, 300, 3, 0, 0, initialCount),
                index,
                initialCount,
                new Random(4));

        // 6. Append new items beyond previous savedCount after Fenwick block shifts are active.
        index.ensureThrough(Long.MAX_VALUE, expandedCount);
        assertExactParity(
                freshIndex(lookup.mRatios, 300, 3, 0, 0, expandedCount),
                index,
                expandedCount,
                new Random(5));

        // 7. Non-coupling edit (DeltaH % columns != 0) abandons cleanly and preserves parity.
        lookup.mRatios[1] = 0.37f;
        index.invalidateRange(1, 2, false);
        index.ensureThrough(Long.MAX_VALUE, expandedCount);
        assertExactParity(
                freshIndex(lookup.mRatios, 300, 3, 0, 0, expandedCount),
                index,
                expandedCount,
                new Random(6));
    }

    @Test
    public void invalidRatioDuringLazyCouplingLeavesStateConsistentAndCanRecover() {
        final int count = 500;
        final Lookup lookup = squares(count);
        final MasonryIndex index = new MasonryIndex(lookup, 200, 2, 0, 4);
        index.ensureThrough(Long.MAX_VALUE, count);

        final int readsBefore = lookup.mReads;
        lookup.mRatios[7] = Float.NaN;
        index.invalidateRange(7, 8, false);
        assertEquals(7, index.packedCount());
        try {
            index.top(200);
            fail("Expected invalid aspect ratio rejection");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("position 7"));
        }
        assertEquals(7, index.packedCount());

        lookup.mRatios[7] = 100f / 308f;
        final long tailTop = index.top(count - 1);
        assertTrue(lookup.mReads - readsBefore < 30);
        final MasonryIndex fresh = freshIndex(lookup.mRatios, 200, 2, 0, 4, count);
        assertEquals(fresh.top(count - 1), tailTop);
        assertExactParity(fresh, index, count, new Random(88));
    }

    @Test
    public void hugeColumnCountInvalidationNeverAllocatesPerColumnCheckpointTables() {
        final Lookup hugeLookup = squares(10);
        final MasonryIndex huge =
                new MasonryIndex(hugeLookup, Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 1);
        huge.ensurePosition(4, 10);
        hugeLookup.mRatios[1] = 0.5f;
        huge.invalidateRange(1, 2, false);
        assertEquals(1, huge.packedCount());
        huge.ensurePosition(4, 10);
        assertExactParity(
                freshIndex(hugeLookup.mRatios, Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 1, 5),
                huge,
                5,
                new Random(91));

        // Column count above MAX_CHECKPOINT_COLUMNS (256) falls back cleanly.
        final int count = 600;
        final Lookup wideLookup = squares(count);
        final MasonryIndex wide = new MasonryIndex(wideLookup, 300, 300, 0, 2);
        wide.ensureThrough(Long.MAX_VALUE, count);
        wideLookup.mRatios[10] = 0.5f;
        wide.invalidateRange(10, 11, false);
        wide.ensureThrough(Long.MAX_VALUE, count);
        assertExactParity(
                freshIndex(wideLookup.mRatios, 300, 300, 0, 2, count), wide, count, new Random(92));
    }

    private static MasonryIndex freshIndex(
            final float[] ratios,
            final int width,
            final int columns,
            final int horizontalGap,
            final int verticalGap,
            final int count) {
        final MasonryIndex fresh =
                new MasonryIndex(
                        new Lookup(ratios.clone()), width, columns, horizontalGap, verticalGap);
        fresh.ensureThrough(Long.MAX_VALUE, count);
        return fresh;
    }

    private static void assertExactParity(
            final MasonryIndex expected,
            final MasonryIndex actual,
            final int count,
            final Random random) {
        assertEquals(expected.packedCount(), actual.packedCount());
        assertEquals(expected.knownHeight(), actual.knownHeight());
        assertEquals(expected.knownRowCount(), actual.knownRowCount());
        for (int p = 0; p < count; p++) {
            assertEquals("lane at " + p, expected.lane(p), actual.lane(p));
            assertEquals("row at " + p, expected.row(p), actual.row(p));
            assertEquals("left at " + p, expected.left(p), actual.left(p));
            assertEquals("width at " + p, expected.width(p), actual.width(p));
            assertEquals("top at " + p, expected.top(p), actual.top(p));
            assertEquals("bottom at " + p, expected.bottom(p), actual.bottom(p));
        }
        final int samples = Math.min(count, 100);
        for (int i = 0; i < samples; i++) {
            final int p = i == 0 ? 0 : i == 1 ? count - 1 : random.nextInt(count);
            final int lane = expected.lane(p);
            final int row = expected.row(p);
            assertEquals(p, actual.positionInLane(lane, row, count));
            assertEquals(
                    expected.rowNear(lane, expected.top(p), count),
                    actual.rowNear(lane, expected.top(p), count));
            final long start = expected.top(p) - 10;
            final long end = start + 350;
            final int expectedVisible = expected.collectVisible(start, end, count);
            final int actualVisible = actual.collectVisible(start, end, count);
            assertEquals(expectedVisible, actualVisible);
            for (int v = 0; v < expectedVisible; v++) {
                assertEquals(expected.visiblePosition(v), actual.visiblePosition(v));
            }
        }
    }

    private static void assertVisible(
            final MasonryIndex index,
            final long start,
            final long end,
            final int count,
            final int... expected) {
        assertEquals(expected.length, index.collectVisible(start, end, count));
        for (int i = 0; i < expected.length; i++)
            assertEquals(expected[i], index.visiblePosition(i));
    }

    private static Lookup squares(final int count) {
        final float[] ratios = new float[count];
        Arrays.fill(ratios, 1f);
        return new Lookup(ratios);
    }

    private static final class Lookup implements MasonryItemAspectRatios {
        private final float[] mRatios;
        private int mReads;

        private Lookup(final float[] ratios) {
            mRatios = ratios;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            mReads++;
            return mRatios[position];
        }
    }
}
