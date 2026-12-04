// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public final class JustifiedIndexTest {
    @Test
    public void fullRowsRoundCumulativeWidthsAndFinalRowKeepsItsTargetHeight() {
        final JustifiedIndex index = new JustifiedIndex(null, 315, 100, 5);
        index.ensurePosition(4, 5);
        assertPhoto(index, 0, 0, 0, 0, 102, 0, 102);
        assertPhoto(index, 1, 0, 1, 107, 101, 0, 102);
        assertPhoto(index, 2, 0, 2, 213, 102, 0, 102);
        assertPhoto(index, 3, 1, 0, 0, 100, 107, 207);
        assertPhoto(index, 4, 1, 1, 105, 100, 107, 207);
        assertEquals(3, index.columnCount());
        assertEquals(207, index.knownHeight());
        assertEquals(2, index.knownRowCount());
        assertVisible(index, -4, 1, 5, 0, 1, 2);
        assertVisible(index, 101, 102, 5, 0, 1, 2);
        assertVisible(index, 102, 107, 5);
        assertVisible(index, 105, 108, 5, 3, 4);
        assertVisible(index, 207, Long.MAX_VALUE, 5);
    }

    @Test
    public void closestHeightWinsOnEitherSideAndEqualErrorsIncludeTheCrossingPhoto() {
        final JustifiedIndex before = new JustifiedIndex(null, 120, 99, 0);
        before.ensurePosition(0, 2);
        assertPhoto(before, 0, 0, 0, 0, 120, 0, 120);
        final JustifiedIndex after = new JustifiedIndex(null, 120, 80, 0);
        after.ensurePosition(0, 2);
        assertPhoto(after, 1, 0, 1, 60, 60, 0, 60);
        final JustifiedIndex tie = new JustifiedIndex(null, 120, 90, 0);
        tie.ensurePosition(0, 2);
        assertPhoto(tie, 1, 0, 1, 60, 60, 0, 60);
        final JustifiedIndex exact = new JustifiedIndex(new Lookup(2, 1, 4), 152, 50, 2);
        exact.ensurePosition(2, 3);
        assertPhoto(exact, 0, 0, 0, 0, 100, 0, 50);
        assertPhoto(exact, 1, 0, 1, 102, 50, 0, 50);
        assertPhoto(exact, 2, 1, 0, 0, 152, 52, 90);
    }

    @Test
    public void nearestGapAnchorIncludesColdNextRowAndSharedEdgesChooseTheNextRow() {
        final JustifiedIndex index = new JustifiedIndex(null, 22, 8, 6);
        assertEquals(0, index.gapAnchor(Long.MIN_VALUE, 5));
        assertEquals(2, index.packedCount());
        assertEquals(0, index.gapAnchor(11, 5));
        assertEquals(2, index.gapAnchor(12, 5));
        assertEquals(14, index.top(2));
        assertEquals(4, index.gapAnchor(Long.MAX_VALUE, 5));
        assertEquals(4, index.firstInRow(2, 5));
        assertEquals(5, index.endOfRow(2, 5));
        assertEquals(-1, index.endOfRow(-1, 5));
        assertEquals(-1, index.firstInRow(3, 5));
        final JustifiedIndex flush = new JustifiedIndex(null, 20, 10, 0);
        assertEquals(2, flush.gapAnchor(10, 4));
        assertEquals(20, flush.knownHeight());
        final JustifiedIndex cold = new JustifiedIndex(null, 20, 10, 0);
        assertEquals(4, cold.firstInRow(2, 6));
        assertEquals(6, cold.endOfRow(2, 6));
    }

    @Test
    public void emptyRequestsDoNotReadMetadataAndAbsentWidthProducesNoPositions() {
        final Lookup lookup = new Lookup(1, 2, 3);
        final JustifiedIndex empty = new JustifiedIndex(lookup, 0, 2, 1);
        empty.ensureThrough(Long.MAX_VALUE, 3);
        assertVisible(empty, 0, Long.MAX_VALUE, 3);
        assertEquals(-1, empty.gapAnchor(120, 3));
        assertEquals(-1, empty.firstInRow(0, 3));
        assertEquals(0, empty.columnCount());
        assertEquals(0, empty.knownHeight());
        final JustifiedIndex index = new JustifiedIndex(lookup, 30, 10, 1);
        assertVisible(index, Long.MIN_VALUE, 0, 3);
        assertVisible(index, 2, 2, 3);
        assertVisible(index, 3, 2, 3);
        assertVisible(index, 0, Long.MAX_VALUE, 0);
        assertEquals(-1, index.gapAnchor(4, 0));
        assertEquals(0, lookup.mReads);
        assertInvalidPosition(empty, 0, 3);
        assertInvalidPosition(index, 3, 3);
        assertInvalidPosition(index, -1, 3);
    }

    @Test
    public void tinyWidthsHugeGapsAndExtremeRatiosKeepPositivePhotoBounds() {
        final Lookup extreme = new Lookup(Float.MIN_VALUE, Float.MAX_VALUE, Float.MIN_VALUE);
        final JustifiedIndex index = new JustifiedIndex(extreme, 3, 1, 0);
        index.ensurePosition(2, 3);
        assertPhoto(index, 0, 0, 0, 0, 1, 0, 1);
        assertPhoto(index, 1, 0, 1, 1, 2, 0, 1);
        assertPhoto(index, 2, 1, 0, 0, 1, 1, 2);
        final JustifiedIndex gap =
                new JustifiedIndex(new Lookup(Float.MIN_VALUE, 1, 2), 1, 3, Integer.MAX_VALUE);
        gap.ensurePosition(2, 3);
        assertEquals(0x00ffffff, gap.bottom(0));
        final long top = 0x00ffffffL + Integer.MAX_VALUE;
        assertPhoto(gap, 1, 1, 0, 0, 1, top, top + 1);
        assertEquals(top + 1 + Integer.MAX_VALUE, gap.top(2));
        assertVisible(gap, top - 1, top + 1, 3, 1);
        final JustifiedIndex wide =
                new JustifiedIndex(null, Integer.MAX_VALUE, 1, Integer.MAX_VALUE);
        wide.ensurePosition(1, 2);
        assertEquals(Integer.MAX_VALUE, wide.width(0));
        assertEquals(1, wide.width(1));
    }

    @Test
    public void invalidDimensionsAreRejected() {
        final int[][] invalid = {{-1, 2, 0}, {10, 0, 0}, {10, -1, 0}, {10, 2, -1}};
        for (final int[] dimensions : invalid) {
            try {
                new JustifiedIndex(null, dimensions[0], dimensions[1], dimensions[2]);
                fail("Accepted " + Arrays.toString(dimensions));
            } catch (final IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("dimensions"));
            }
        }
    }

    @Test
    public void invalidLookaheadIdentifiesThePositionAndDoesNotPublishAHalfRow() {
        final Lookup lookup = new Lookup(3, 1, 1);
        final JustifiedIndex index = new JustifiedIndex(lookup, 60, 20, 0);
        final float[] invalid = {
            0, -1, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY
        };
        for (final float ratio : invalid) {
            lookup.mRatios[2] = ratio;
            try {
                index.ensurePosition(1, 3);
                fail("Accepted " + ratio);
            } catch (final IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("position 2"));
            }
            assertEquals(1, index.packedCount());
            assertEquals(20, index.knownHeight());
        }
        lookup.mRatios[2] = 2;
        index.ensurePosition(2, 3);
        assertPhoto(index, 2, 1, 1, 20, 40, 20, 40);
    }

    @Test
    public void changeAtNextRowStartReconsidersTheRejectedPhotoAndDropsStaleBreadth() {
        final Lookup lookup = new Lookup(1, 1, 7, 1, 1, 1, 3, 1, 1, 1);
        final JustifiedIndex index = new JustifiedIndex(lookup, 60, 20, 0);
        index.ensurePosition(9, 10);
        assertEquals(1, index.row(2));
        assertEquals(3, index.columnCount());
        lookup.mRatios[2] = 1;
        index.invalidateFrom(2);
        assertEquals(0, index.packedCount());
        assertEquals(0, index.columnCount());
        index.ensurePosition(2, 10);
        assertEquals(0, index.row(2));
        index.ensurePosition(9, 10);
        lookup.mRatios[8] = 4;
        index.invalidateFrom(8);
        assertTrue(index.packedCount() > 0);
        final int prefixReads = lookup.mReads;
        index.ensurePosition(index.packedCount() - 1, 10);
        assertEquals(prefixReads, lookup.mReads);
        assertMatchesFresh(index, lookup, 10);
        index.invalidateFrom(1000);
        assertEquals(10, index.packedCount());
        index.invalidateFrom(-5);
        assertEquals(0, index.knownHeight());
    }

    @Test
    public void appendReopensPartialLastRowAndTruncationRecomputesItsNewEnding() {
        final Lookup lookup = new Lookup(1, 1, 1, 1, 1, 1, 1);
        final JustifiedIndex index = new JustifiedIndex(lookup, 60, 20, 0);
        index.ensurePosition(3, 4);
        assertPhoto(index, 3, 1, 0, 0, 20, 20, 40);
        index.invalidateFrom(4);
        assertEquals(3, index.packedCount());
        assertMatchesFresh(index, lookup, 7);
        index.invalidateFrom(5);
        assertMatchesFresh(index, lookup, 5);
        index.invalidateFrom(0);
        assertEquals(0, index.knownRowCount());
        assertEquals(0, index.columnCount());
    }

    @Test
    public void lazyForwardAndReverseSeeksMatchBruteForceRowChoiceAndIntersections() {
        final Random random = new Random(485);
        final int count = 30_000;
        final float[] ratios = new float[count];
        for (int p = 0; p < count; p++) ratios[p] = (1 + random.nextInt(32)) / 8f;
        final Lookup lookup = new Lookup(ratios);
        final int width = 511;
        final int target = 79;
        final int gap = 5;
        final Oracle expected = new Oracle(ratios, width, target, gap);
        final JustifiedIndex index = new JustifiedIndex(lookup, width, target, gap);
        final int distant = count - 100;
        index.ensurePosition(distant, count);
        assertEquals(expected.mTops[distant], index.top(distant));
        final int warmReads = lookup.mReads;
        assertTrue(warmReads < count);
        assertTrue(warmReads <= index.packedCount() + 1);
        for (int run = 0; run < 100; run++) {
            final int p = random.nextInt(distant - 150);
            final long start = expected.mTops[p] + random.nextInt(160) - 80;
            final long end = start + 300;
            final int found = index.collectVisible(start, end, count);
            int visible = 0;
            for (int i = 0; i < count && expected.mTops[i] < end; i++) {
                if (expected.mBottoms[i] > start) assertEquals(i, index.visiblePosition(visible++));
            }
            assertEquals(visible, found);
            assertPhoto(
                    index,
                    p,
                    expected.mRows[p],
                    expected.mColumns[p],
                    expected.mLefts[p],
                    expected.mWidths[p],
                    expected.mTops[p],
                    expected.mBottoms[p]);
        }
        assertEquals(warmReads, lookup.mReads);
        index.ensureThrough(Long.MAX_VALUE, count);
        assertEquals(count, lookup.mReads);
        for (int p = 0; p < count; p++) {
            assertPhoto(
                    index,
                    p,
                    expected.mRows[p],
                    expected.mColumns[p],
                    expected.mLefts[p],
                    expected.mWidths[p],
                    expected.mTops[p],
                    expected.mBottoms[p]);
        }
        assertEquals(expected.mBottoms[count - 1], index.knownHeight());
        assertEquals(expected.mRows[count - 1] + 1, index.knownRowCount());
    }

    private static void assertMatchesFresh(
            final JustifiedIndex index, final Lookup lookup, final int count) {
        final JustifiedIndex fresh = new JustifiedIndex(new Lookup(lookup.mRatios), 60, 20, 0);
        fresh.ensurePosition(count - 1, count);
        index.ensurePosition(count - 1, count);
        for (int p = 0; p < count; p++) {
            assertPhoto(
                    index,
                    p,
                    fresh.row(p),
                    fresh.lane(p),
                    fresh.left(p),
                    fresh.width(p),
                    fresh.top(p),
                    fresh.bottom(p));
        }
        assertEquals(fresh.columnCount(), index.columnCount());
    }

    private static void assertInvalidPosition(
            final JustifiedIndex index, final int position, final int count) {
        try {
            index.ensurePosition(position, count);
            fail("Accepted position " + position);
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("position " + position));
        }
    }

    private static void assertPhoto(
            final JustifiedIndex index,
            final int position,
            final int row,
            final int column,
            final int left,
            final int width,
            final long top,
            final long bottom) {
        assertEquals(row, index.row(position));
        assertEquals(column, index.lane(position));
        assertEquals(left, index.left(position));
        assertEquals(width, index.width(position));
        assertEquals(top, index.top(position));
        assertEquals(bottom, index.bottom(position));
    }

    private static void assertVisible(
            final JustifiedIndex index,
            final long start,
            final long end,
            final int count,
            final int... expected) {
        assertEquals(expected.length, index.collectVisible(start, end, count));
        for (int i = 0; i < expected.length; i++)
            assertEquals(expected[i], index.visiblePosition(i));
    }

    private static final class Lookup implements ItemAspectRatios {
        private final float[] mRatios;
        private int mReads;

        private Lookup(final float... ratios) {
            mRatios = ratios;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            mReads++;
            return mRatios[position];
        }
    }

    private static final class Oracle {
        private final int[] mRows;
        private final int[] mColumns;
        private final int[] mLefts;
        private final int[] mWidths;
        private final long[] mTops;
        private final long[] mBottoms;

        private Oracle(final float[] ratios, final int width, final int target, final int gap) {
            final int count = ratios.length;
            mRows = new int[count];
            mColumns = new int[count];
            mLefts = new int[count];
            mWidths = new int[count];
            mTops = new long[count];
            mBottoms = new long[count];
            int start = 0;
            int row = 0;
            long top = 0;
            while (start < count) {
                double total = 0;
                double bestError = Double.POSITIVE_INFINITY;
                double bestHeight = 0;
                int end = start;
                for (int p = start; p < count; p++) {
                    final int pixels = width - gap * (p - start);
                    if (pixels < p - start + 1) break;
                    total += ratios[p];
                    final double height = pixels / total;
                    final double error = Math.abs(height - target);
                    if (error <= bestError) {
                        bestError = error;
                        bestHeight = height;
                        end = p + 1;
                    }
                }
                final double height = end == count ? Math.min(target, bestHeight) : bestHeight;
                final long bottom = top + Math.round(height);
                // Ratios in this fixture have exact integer eighths, so pixel ties are exact.
                int eighths = 0;
                for (int p = start; p < end; p++) eighths += Math.round(ratios[p] * 8);
                final int available = width - (end - start - 1) * gap;
                final boolean tail = height < bestHeight;
                int prefix = 0;
                int right = -gap;
                for (int p = start; p < end; p++) {
                    mRows[p] = row;
                    mColumns[p] = p - start;
                    mTops[p] = top;
                    mBottoms[p] = bottom;
                    mLefts[p] = right + gap;
                    prefix += Math.round(ratios[p] * 8);
                    final int boundary =
                            tail
                                    ? (target * prefix + 4) / 8
                                    : (2 * available * prefix + eighths) / (2 * eighths);
                    right = boundary + (p - start) * gap;
                    mWidths[p] = right - mLefts[p];
                }
                top = bottom + gap;
                start = end;
                row++;
            }
        }
    }
}
