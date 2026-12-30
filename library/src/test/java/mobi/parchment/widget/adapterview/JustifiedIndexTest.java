// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.engine.SpatialIndexEngine.JUSTIFIED_HORIZON_ROWS;
import static mobi.parchment.engine.SpatialIndexEngine.JUSTIFIED_MAX_HORIZON_ITEMS;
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
        final JustifiedIndex afterMax =
                new JustifiedIndex(new Lookup(Float.MAX_VALUE, 1, 1), 100, 50, 0);
        afterMax.ensurePosition(2, 3);
        assertPhoto(afterMax, 0, 0, 0, 0, 100, 0, 1);
        assertPhoto(afterMax, 1, 1, 0, 0, 50, 1, 51);
        assertPhoto(afterMax, 2, 1, 1, 50, 50, 1, 51);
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
        final float[] skinny = new float[120];
        Arrays.fill(skinny, 0.05f);
        final Lookup skinnyLookup = new Lookup(skinny);
        final JustifiedIndex longRow = new JustifiedIndex(skinnyLookup, 500, 100, 0);
        longRow.ensurePosition(119, 120);
        assertEquals(0, longRow.row(99));
        assertEquals(1, longRow.row(100));
        assertEquals(100, longRow.bottom(0));
        assertEquals(200, longRow.bottom(100));
        assertEquals(120, skinnyLookup.mReads);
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
        final float[] invalid = {
            0, -1, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY
        };
        final Lookup firstHorizon = new Lookup(3, 1, 1);
        final JustifiedIndex cold = new JustifiedIndex(firstHorizon, 60, 20, 0);
        for (final float ratio : invalid) {
            firstHorizon.mRatios[2] = ratio;
            try {
                cold.ensurePosition(1, 3);
                fail("Accepted " + ratio);
            } catch (final IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("position 2"));
            }
            assertEquals(0, cold.packedCount());
            assertEquals(0, cold.knownHeight());
        }
        firstHorizon.mRatios[2] = 2;
        cold.ensurePosition(2, 3);
        assertPhoto(cold, 2, 1, 1, 20, 40, 20, 40);

        final Lookup laterHorizon = new Lookup(3, 3, 3, 1, 1);
        final JustifiedIndex partial = new JustifiedIndex(laterHorizon, 60, 20, 0);
        for (final float ratio : invalid) {
            laterHorizon.mRatios[4] = ratio;
            try {
                partial.ensurePosition(1, 5);
                fail("Accepted " + ratio);
            } catch (final IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("position 4"));
            }
            assertEquals(1, partial.packedCount());
            assertEquals(20, partial.knownHeight());
        }
        laterHorizon.mRatios[4] = 2;
        partial.ensurePosition(4, 5);
        assertPhoto(partial, 4, 3, 1, 20, 40, 60, 80);
    }

    @Test
    public void retryAfterALookupThrowsAnywhereInALongRowMatchesAnUninterruptedPack() {
        final float[] ratios = new float[130];
        Arrays.fill(ratios, 0.04f);
        final JustifiedIndex fresh = new JustifiedIndex(new Lookup(ratios), 500, 100, 0);
        fresh.ensurePosition(ratios.length - 1, ratios.length);
        for (int fault = 0; fault < 120; fault++) {
            final Lookup lookup = new Lookup(ratios);
            lookup.mFailAt = fault;
            final JustifiedIndex recovering = new JustifiedIndex(lookup, 500, 100, 0);
            try {
                recovering.ensurePosition(119, ratios.length);
                fail("Did not request ratio " + fault);
            } catch (final IllegalStateException expected) {
                assertEquals("Unavailable at " + fault, expected.getMessage());
            }
            assertEquals(0, recovering.packedCount());
            assertEquals(0, recovering.knownRowCount());
            lookup.mFailAt = -1;
            recovering.ensurePosition(ratios.length - 1, ratios.length);
            assertSameGallery(fresh, recovering, ratios.length);
        }
    }

    @Test
    public void partialSeeksBeforeTruncationAppendAndEditsMatchAFreshGallery() {
        final Random random = new Random(0xC0FFEEL);
        checkGalleryEdits(random, 60, 20, 0);
        checkGalleryEdits(random, 300, 100, 4);
        checkGalleryEdits(random, 127, 100, 1);
        checkGalleryEdits(random, 1, 5, 0);
        checkGalleryEdits(random, 10, 5, 10);
    }

    private static void checkGalleryEdits(
            final Random random, final int width, final int target, final int gap) {
        final float[] ratios = new float[192];
        Arrays.fill(ratios, 0.02f);
        final JustifiedIndex live = new JustifiedIndex(new Lookup(ratios), width, target, gap);
        int count = 130;
        for (int step = 0; step < 120; step++) {
            live.ensurePosition(random.nextInt(count), count);
            final int newCount = 1 + random.nextInt(ratios.length);
            final int changed = random.nextInt(newCount);
            final int firstChange = Math.min(changed, count);
            ratios[changed] = step % 3 == 0 ? 0.02f : 0.25f + random.nextFloat() * 3;
            live.invalidateFrom(firstChange);
            count = newCount;
            final JustifiedIndex fresh = new JustifiedIndex(new Lookup(ratios), width, target, gap);
            fresh.ensurePosition(count - 1, count);
            for (int seek = 0; seek < 3; seek++) {
                final int position = random.nextInt(count);
                live.ensurePosition(position, count);
                assertSamePhoto(fresh, live, position);
            }
            // Alternate between checking the whole gallery and editing a partially warm index.
            if (step % 2 == 0) {
                live.ensurePosition(count - 1, count);
                assertSameGallery(fresh, live, count);
            }
        }
    }

    @Test
    public void rangeEditsDiscardVisibleSlotsAndRepackRowsThatReadAhead() {
        final Lookup lookup = new Lookup(1, 1, 7, 1, 1, 1, 3, 1, 1, 1);
        final JustifiedIndex index = new JustifiedIndex(lookup, 60, 20, 0);
        assertVisible(index, 0, 1, 10, 0, 1);
        assertEquals(2, index.mEngine.visibleCount());

        lookup.mRatios[2] = 1;
        index.invalidateRange(2, 3, false);
        assertEquals(0, index.mEngine.visibleCount());
        assertVisible(index, 0, 1, 10, 0, 1, 2);
        assertEquals(3, index.endOfRow(0, 10));
        assertMatchesFresh(index, lookup, 10);

        index.invalidateRange(5, 10, true);
        assertEquals(0, index.mEngine.visibleCount());
        assertMatchesFresh(index, lookup, 5);
        assertVisible(index, 0, Long.MAX_VALUE, 5, 0, 1, 2, 3, 4);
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
        assertEquals(0, index.packedCount());
        assertMatchesFresh(index, lookup, 7);
        index.invalidateFrom(5);
        assertMatchesFresh(index, lookup, 5);
        index.invalidateFrom(0);
        assertEquals(0, index.knownRowCount());
        assertEquals(0, index.columnCount());

        final Lookup longer = new Lookup(1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1);
        final JustifiedIndex prefix = new JustifiedIndex(longer, 60, 20, 0);
        prefix.ensurePosition(9, 10);
        prefix.invalidateFrom(10);
        assertEquals(3, prefix.packedCount());
        final int prefixReads = longer.mReads;
        prefix.ensurePosition(2, 13);
        assertEquals(prefixReads, longer.mReads);
        assertMatchesFresh(prefix, longer, 13);

        final Lookup reopen = new Lookup(1.2f, 1.2f, 1.4f, 1.4f, 5f);
        final JustifiedIndex boundary = new JustifiedIndex(reopen, 60, 20, 0);
        boundary.ensurePosition(3, 4);
        assertEquals(0, boundary.row(2));
        boundary.invalidateFrom(4);
        assertMatchesFresh(boundary, reopen, 5);
        assertEquals(1, boundary.row(2));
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
        assertTrue(warmReads <= index.packedCount() + JUSTIFIED_MAX_HORIZON_ITEMS);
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

    @Test
    public void knuthPlassStrictlyBeatsGreedyOnMixedPhotoGalleries() {
        final float[] orphanTrap = {1.4f, 1.4f, 0.8f, 1.8f, 1.8f, 3.0f};
        final JustifiedIndex trap = new JustifiedIndex(new Lookup(orphanTrap), 300, 100, 0);
        trap.ensurePosition(orphanTrap.length - 1, orphanTrap.length);
        assertEquals(0, trap.row(2));
        assertEquals(1, trap.row(3));
        assertEquals(1, trap.row(4));
        assertEquals(2, trap.row(5));
        final long trapKpError = totalSquaredHeightError(trap, orphanTrap.length, 100);
        final long trapGreedyError = greedySquaredHeightError(orphanTrap, 300, 100, 0);
        assertEquals(578L, trapKpError);
        assertEquals(1643L, trapGreedyError);

        final Random random = new Random(1337);
        final float[] cameraRatios = {
            9f / 16f, 2f / 3f, 3f / 4f, 4f / 5f, 1f, 5f / 4f, 4f / 3f, 3f / 2f, 16f / 9f, 21f / 9f,
            3f
        };
        final int[] widths = {360, 412, 540, 720, 1080};
        final int[] targets = {80, 100, 120, 150, 180};
        final int[] gaps = {0, 4, 8};
        long kpTotalError = 0;
        long greedyTotalError = 0;
        int kpRows = 0;
        int greedyRows = 0;
        for (int trial = 0; trial < 200; trial++) {
            final int count = 50 + random.nextInt(71);
            final float[] ratios = new float[count];
            for (int p = 0; p < count; p++) {
                ratios[p] = cameraRatios[random.nextInt(cameraRatios.length)];
            }
            final int target = targets[random.nextInt(targets.length)];
            final int width = Math.max(widths[random.nextInt(widths.length)], target * 3);
            final int gap = gaps[random.nextInt(gaps.length)];
            final JustifiedIndex index = new JustifiedIndex(new Lookup(ratios), width, target, gap);
            index.ensurePosition(count - 1, count);
            kpTotalError += totalSquaredHeightError(index, count, target);
            kpRows += index.knownRowCount();
            greedyTotalError += greedySquaredHeightError(ratios, width, target, gap);
            greedyRows += greedyRowCount(ratios, width, target, gap);
        }
        final double kpMse = (double) kpTotalError / kpRows;
        final double greedyMse = (double) greedyTotalError / greedyRows;
        assertTrue(
                "Expected >10% MSE improvement, got KP=" + kpMse + " vs greedy=" + greedyMse,
                kpMse < greedyMse * 0.90);
        assertTrue(kpTotalError * 10L < greedyTotalError * 9L);
    }

    @Test
    public void incrementalPackingAndColdJumpsProduceIdenticalGeometry() {
        final Random random = new Random(9182);
        final int count = 30_000;
        final int targetPosition = 29_900;
        final float[] ratios = new float[count];
        for (int p = 0; p < count; p++) ratios[p] = (1 + random.nextInt(32)) / 8f;
        final Lookup incrementalLookup = new Lookup(ratios);
        final JustifiedIndex incremental = new JustifiedIndex(incrementalLookup, 511, 79, 5);
        for (int p = 0; p <= targetPosition; p++) {
            incremental.ensurePosition(p, count);
        }
        final Lookup coldLookup = new Lookup(ratios);
        final JustifiedIndex cold = new JustifiedIndex(coldLookup, 511, 79, 5);
        cold.ensurePosition(targetPosition, count);
        assertEquals(cold.packedCount(), incremental.packedCount());
        assertEquals(cold.knownRowCount(), incremental.knownRowCount());
        assertEquals(cold.knownHeight(), incremental.knownHeight());
        assertEquals(cold.columnCount(), incremental.columnCount());
        assertEquals(coldLookup.mReads, incrementalLookup.mReads);
        for (int p = 0; p <= targetPosition; p++) {
            assertPhoto(
                    incremental,
                    p,
                    cold.row(p),
                    cold.lane(p),
                    cold.left(p),
                    cold.width(p),
                    cold.top(p),
                    cold.bottom(p));
        }
    }

    @Test
    public void oneMillionItemGalleryViewportLayoutReadsFewerThanTenRatios() {
        final int[] reads = {0};
        final ItemAspectRatios photos =
                new ItemAspectRatios() {
                    @Override
                    public float getItemAspectRatio(final int position) {
                        reads[0]++;
                        return position == 0 ? 2.25f : 1f;
                    }
                };
        final int count = 1_000_000;
        final JustifiedIndex index = new JustifiedIndex(photos, 104, 50, 4);
        index.ensurePosition(0, count);
        final int visible = index.collectVisible(0, 100, count);
        assertEquals(3, visible);
        assertEquals(3, index.packedCount());
        assertEquals(100, index.knownHeight());
        assertPhoto(index, 0, 0, 0, 0, 104, 0, 46);
        assertPhoto(index, 1, 1, 0, 0, 50, 50, 100);
        assertPhoto(index, 2, 1, 1, 54, 50, 50, 100);
        assertTrue("Expected < 10 ratio reads, got " + reads[0], reads[0] < 10);
    }

    private static long totalSquaredHeightError(
            final JustifiedIndex index, final int count, final int target) {
        long error = 0;
        final int rows = index.knownRowCount();
        for (int row = 0; row < rows; row++) {
            final int first = index.firstInRow(row, count);
            final long height = index.bottom(first) - index.top(first);
            final long delta = height - target;
            error += delta * delta;
        }
        return error;
    }

    private static long greedySquaredHeightError(
            final float[] ratios, final int width, final int target, final int gap) {
        final int maxItemsPerRow = (int) (((long) width + gap) / (1L + gap));
        long error = 0;
        int start = 0;
        while (start < ratios.length) {
            final int limit = Math.min(maxItemsPerRow, ratios.length - start);
            int size = 0;
            double sum = 0;
            double fit = Double.POSITIVE_INFINITY;
            while (size < limit && fit > target) {
                final double nextSum = sum + ratios[start + size];
                final double nextFit = (width - size * gap) / nextSum;
                if (nextFit < target && target - nextFit > fit - target) break;
                size++;
                sum = nextSum;
                fit = nextFit;
            }
            final boolean tail = start + size == ratios.length && fit > target;
            final long height =
                    tail ? target : Math.max(1L, Math.min(0x00ffffffL, Math.round(fit)));
            final long delta = height - target;
            error += delta * delta;
            start += size;
        }
        return error;
    }

    private static int greedyRowCount(
            final float[] ratios, final int width, final int target, final int gap) {
        final int maxItemsPerRow = (int) (((long) width + gap) / (1L + gap));
        int rows = 0;
        int start = 0;
        while (start < ratios.length) {
            final int limit = Math.min(maxItemsPerRow, ratios.length - start);
            int size = 0;
            double sum = 0;
            double fit = Double.POSITIVE_INFINITY;
            while (size < limit && fit > target) {
                final double nextSum = sum + ratios[start + size];
                final double nextFit = (width - size * gap) / nextSum;
                if (nextFit < target && target - nextFit > fit - target) break;
                size++;
                sum = nextSum;
                fit = nextFit;
            }
            rows++;
            start += size;
        }
        return rows;
    }

    private static void assertMatchesFresh(
            final JustifiedIndex index, final Lookup lookup, final int count) {
        final JustifiedIndex fresh = new JustifiedIndex(new Lookup(lookup.mRatios), 60, 20, 0);
        fresh.ensurePosition(count - 1, count);
        index.ensurePosition(count - 1, count);
        assertSameGallery(fresh, index, count);
    }

    private static void assertSameGallery(
            final JustifiedIndex fresh, final JustifiedIndex index, final int count) {
        assertEquals(count, index.packedCount());
        assertEquals(fresh.knownHeight(), index.knownHeight());
        assertEquals(fresh.knownRowCount(), index.knownRowCount());
        assertEquals(fresh.columnCount(), index.columnCount());
        for (int p = 0; p < count; p++) {
            assertSamePhoto(fresh, index, p);
        }
    }

    private static void assertSamePhoto(
            final JustifiedIndex fresh, final JustifiedIndex index, final int position) {
        assertPhoto(
                index,
                position,
                fresh.row(position),
                fresh.lane(position),
                fresh.left(position),
                fresh.width(position),
                fresh.top(position),
                fresh.bottom(position));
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
        private int mFailAt = -1;

        private Lookup(final float... ratios) {
            mRatios = ratios;
        }

        @Override
        public float getItemAspectRatio(final int position) {
            mReads++;
            if (position == mFailAt) {
                throw new IllegalStateException("Unavailable at " + position);
            }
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
            final int maxItemsPerRow = (int) (((long) width + gap) / (1L + gap));
            final double horizonRatio = JUSTIFIED_HORIZON_ROWS * ((double) width / target);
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
                final int maxWindow = Math.min(JUSTIFIED_MAX_HORIZON_ITEMS, count - start);
                int window = 0;
                double windowSum = 0;
                while (window < maxWindow && (window == 0 || windowSum < horizonRatio)) {
                    windowSum += ratios[start + window];
                    window++;
                }
                final boolean reachesEnd = start + window == count;
                final double[] dp = new double[window + 1];
                int bestFirstSize = 1;
                for (int i = window - 1; i >= 0; i--) {
                    double bestCost = Double.POSITIVE_INFINITY;
                    int bestNext = i + 1;
                    double prevFit = Double.POSITIVE_INFINITY;
                    double rowRatio = 0;
                    final int maxEnd = Math.min(window, i + maxItemsPerRow);
                    for (int j = i + 1; j <= maxEnd; j++) {
                        rowRatio += ratios[start + j - 1];
                        final int available = width - (j - i - 1) * gap;
                        final double fit = available / rowRatio;
                        final double cost;
                        if (j == window && fit > target && (reachesEnd || i > 0)) {
                            cost = 0;
                        } else {
                            cost = referenceRowCost(fit, target);
                        }
                        final double total = cost + dp[j];
                        if (total < bestCost || (total == bestCost && prevFit > target)) {
                            bestCost = total;
                            bestNext = j;
                        }
                        prevFit = fit;
                    }
                    dp[i] = bestCost;
                    if (i == 0) bestFirstSize = bestNext;
                }
                final int end = start + bestFirstSize;
                // Ratios in this fixture have exact integer eighths, so pixel ties are exact.
                int eighths = 0;
                for (int p = start; p < end; p++) eighths += Math.round(ratios[p] * 8);
                final int available = width - (end - start - 1) * gap;
                final double bestHeight = (8.0 * available) / eighths;
                final boolean tail = end == count && bestHeight > target;
                final double height = tail ? target : bestHeight;
                final long bottom = top + Math.round(height);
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

        private static double referenceRowCost(final double fit, final double target) {
            final double clamped = Math.min(fit, 0x00ffffff);
            final double delta = clamped - target;
            final double base = delta * delta;
            final double half = 0.5 * target;
            if (clamped >= half) return base;
            final double denom = Math.max(clamped, 1e-6 * target);
            final double scale = half / denom;
            return base * scale * scale;
        }
    }
}
