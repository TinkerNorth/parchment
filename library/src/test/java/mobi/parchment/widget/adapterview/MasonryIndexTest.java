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
