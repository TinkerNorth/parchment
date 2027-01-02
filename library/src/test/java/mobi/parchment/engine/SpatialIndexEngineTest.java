// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.Arrays;
import org.junit.Test;

/** Pure-JVM branch coverage tests for SpatialIndexEngine, Masonry, Justified, and GridSpan. */
public final class SpatialIndexEngineTest {

    @Test
    public void spatialIndexEngineTopOfCollectVisibleMainSizeAndCrossKernelDefaults() {
        final SpatialIndexEngine zeroWidth = SpatialIndexEngine.masonry(null, 0, 3, 4, 4);
        assertEquals(0, zeroWidth.widthPx());
        assertEquals(0, zeroWidth.columnCount());
        assertEquals(0L, zeroWidth.topOf(0, 10));
        zeroWidth.ensureThrough(100L, 10);
        assertEquals(0, zeroWidth.packedCount());

        final SpatialIndexEngine masonry = SpatialIndexEngine.masonry(null, 300, 3, 0, 10);
        assertEquals(300, masonry.widthPx());
        assertEquals(0L, masonry.topOf(5, 0));
        assertEquals(0L, masonry.topOf(-3, 9));
        assertEquals(110L, masonry.topOf(3, 9));
        assertEquals(220L, masonry.topOf(99, 9));

        // Masonry returns -1 for justified-only row boundary queries (SpatialKernel defaults).
        assertEquals(-1, masonry.firstInRow(0, 9));
        assertEquals(-1, masonry.endOfRow(0, 9));

        // collectVisible with null output buffer, empty result, truncated buffer, and full buffer.
        assertEquals(6, masonry.collectVisible(0L, 200L, 9, null));
        assertEquals(6, masonry.visibleCount());
        final int[] smallBuf = new int[2];
        assertEquals(6, masonry.collectVisible(0L, 200L, 9, smallBuf));
        assertEquals(0, smallBuf[0]);
        assertEquals(1, smallBuf[1]);
        assertEquals(0, masonry.collectVisible(5000L, 5100L, 9, smallBuf));
        assertEquals(0, masonry.visibleCount());

        // itemMainSize clamps to 1 and Integer.MAX_VALUE.
        final SpatialIndexEngine tiny =
                SpatialIndexEngine.masonry(position -> 1_000_000f, 100, 1, 0, 0);
        tiny.ensurePosition(0, 1);
        assertEquals(1, tiny.itemMainSize(0));

        final SpatialIndexEngine giant =
                SpatialIndexEngine.masonry(
                        position -> 1e-12f, 100, 1, 0, 0, breadth -> Integer.MAX_VALUE);
        giant.ensurePosition(0, 1);
        assertEquals(Integer.MAX_VALUE, giant.itemMainSize(0));

        // Justified returns -1 for masonry-only lane queries (SpatialKernel defaults).
        final SpatialIndexEngine justified = SpatialIndexEngine.justified(null, 300, 100, 0);
        assertEquals(300, justified.widthPx());
        assertEquals(-1, justified.positionInLane(0, 0, 9));
        assertEquals(-1, justified.rowNear(0, 50L, 9));
        assertEquals(-1, justified.firstInRow(-1, 9));
        assertEquals(-1, justified.firstInRow(9, 9));
        assertEquals(-1, SpatialIndexEngine.justified(null, 0, 100, 0).firstInRow(0, 9));
    }

    @Test
    public void masonryValidationCrossingsPendingSuffixAndCheckpointBranches() {
        assertIllegalArg(() -> SpatialIndexEngine.masonry(null, 100, 0, 0, 0));
        assertIllegalArg(() -> SpatialIndexEngine.masonry(null, -1, 2, 0, 0));
        assertIllegalArg(() -> SpatialIndexEngine.masonry(null, 100, 2, -1, 0));
        assertIllegalArg(() -> SpatialIndexEngine.masonry(null, 100, 2, 0, -1));

        final SpatialIndexEngine zeroCols = SpatialIndexEngine.masonry(null, 0, 2, 0, 0);
        assertIllegalArg(() -> zeroCols.ensurePosition(0, 5));
        final SpatialIndexEngine basic = SpatialIndexEngine.masonry(null, 200, 2, 0, 0);
        assertIllegalArg(() -> basic.ensurePosition(-1, 5));
        assertIllegalArg(() -> basic.ensurePosition(Integer.MAX_VALUE, Integer.MAX_VALUE));

        // More than 8 tall crossing items across lanes triggers mCrossings array growth.
        final float[] crossingRatios = new float[160];
        Arrays.fill(crossingRatios, 1f);
        for (int i = 0; i < 12; i++) {
            crossingRatios[i] = 0.05f; // very tall in lanes 0..11
        }
        final SpatialIndexEngine wideCross =
                SpatialIndexEngine.masonry(pos -> crossingRatios[pos], 1200, 12, 0, 0);
        wideCross.ensurePosition(159, 160);
        final int vis = wideCross.queryVisible(500L, 600L, 160);
        assertTrue(vis >= 12);

        // Checkpoint early exit in collectCrossings when block+1 maxY <= start (non-block
        // boundary).
        final SpatialIndexEngine uniform = SpatialIndexEngine.masonry(null, 300, 3, 0, 0);
        uniform.ensurePosition(199, 200);
        final long start70 = uniform.itemStart(70);
        assertTrue(uniform.queryVisible(start70 + 100L, start70 + 150L, 200) > 0);
        assertEquals(
                0,
                uniform.queryVisible(
                        uniform.totalExtent() + 50L, uniform.totalExtent() + 100L, 200));

        // Pending-suffix invalidateRange edge branches + coupling with row deltas & clearDeltas.
        final float[] mutable = new float[640];
        Arrays.fill(mutable, 1f);
        final SpatialIndexEngine engine =
                SpatialIndexEngine.masonry(pos -> mutable[pos], 300, 3, 0, 0);
        engine.ensurePosition(639, 640);

        // Trigger pending suffix [64, 70), then test nested invalidateRange calls:
        engine.invalidateRange(64, 70, false);
        // start >= mSavedCount -> no-op
        engine.invalidateRange(700, 710, false);
        // start >= mCount and end < mSavedCount -> expands mDirtyEnd
        engine.invalidateRange(68, 75, false);
        // start < mCount while mCount == mDirtyStart -> rewinds earlier
        engine.invalidateRange(60, 62, false);
        // Advance past mDirtyStart so mCount != mDirtyStart, then invalidate earlier -> abandons
        engine.ensurePosition(63, 640);
        engine.invalidateRange(55, 58, false);
        engine.ensurePosition(639, 640);

        // Pending suffix where endPosition >= mSavedCount -> abandons and invalidates from start.
        engine.invalidateRange(64, 70, false);
        engine.invalidateRange(65, 640, false);
        engine.ensurePosition(639, 640);

        // Mutate item heights so coupling runs with both deltaY != 0 and anyRowDelta == true,
        // spanning multiple checkpoint blocks so Fenwick trees grow and then clearDeltas() runs!
        mutable[3] = 0.5f;
        mutable[4] = 0.5f;
        mutable[5] = 0.5f;
        engine.invalidateRange(3, 6, false);
        engine.ensurePosition(639, 640);
        assertEquals(640, engine.packedCount());

        // Trigger lane row-delta coupling: swap tall/short across lanes in [10, 16) so row counts
        // per lane shift before heights re-align.
        mutable[10] = 0.5f; // height 200 instead of 100
        mutable[11] = 1f;
        mutable[12] = 1f;
        mutable[13] = 1f;
        mutable[14] = 1f;
        engine.invalidateRange(10, 16, false);
        engine.ensurePosition(639, 640);

        // Expand further to force Fenwick tree growth, then invalidateFrom(0) to exercise
        // clearDeltas.
        final float[] bigRatios = new float[1200];
        Arrays.fill(bigRatios, 1f);
        final SpatialIndexEngine growEngine =
                SpatialIndexEngine.masonry(pos -> bigRatios[pos], 300, 3, 0, 0);
        growEngine.ensurePosition(1199, 1200);
        bigRatios[3] = 0.5f;
        bigRatios[4] = 0.5f;
        bigRatios[5] = 0.5f;
        growEngine.invalidateRange(3, 6, false);
        growEngine.ensurePosition(1199, 1200);
        growEngine.invalidateFrom(0);
        assertEquals(0, growEngine.packedCount());

        // Direct MasonryCheckpoints edge cases (zero delta, reversed range, growth, clearDeltas).
        final MasonryCheckpoints cp = new MasonryCheckpoints(2);
        cp.addBlockDeltaRange(1, 5, 0L);
        cp.addBlockDeltaRange(5, 5, 10L);
        cp.addBlockDeltaRange(1, 4, 10L);
        cp.addBlockDeltaRange(1, 20, 5L); // forces Arrays.copyOf growth on mBlockDeltaTree
        assertEquals(15L, cp.blockYDelta(2));
        cp.addLaneRowDeltaRange(0, 1, 5, 0);
        cp.addLaneRowDeltaRange(0, 5, 5, 1);
        cp.addLaneRowDeltaRange(0, 1, 4, 1);
        cp.addLaneRowDeltaRange(
                0, 1, 20, 2); // forces Arrays.copyOf growth on mLaneRowDeltaTrees[0]
        assertEquals(3, cp.laneRowDelta(0, 2));
        assertEquals(0, cp.laneRowDelta(1, 2));
        cp.clearDeltas();
        assertEquals(0L, cp.blockYDelta(2));
        assertEquals(0, cp.laneRowDelta(0, 2));
    }

    @Test
    public void justifiedLongRowSingleItemRowAndLookaheadInvalidationBranches() {
        assertIllegalArg(() -> SpatialIndexEngine.justified(null, -1, 100, 0));
        assertIllegalArg(() -> SpatialIndexEngine.justified(null, 100, 0, 0));
        assertIllegalArg(() -> SpatialIndexEngine.justified(null, 100, 100, -1));

        // mMaxItemsPerRow == 1 (width=10, gap=10 -> (10+10)/(1+10)=1): exercises
        // appendSingleItemRow.
        final SpatialIndexEngine singlePerRow = SpatialIndexEngine.justified(null, 10, 20, 10);
        singlePerRow.ensurePosition(3, 4);
        assertEquals(4, singlePerRow.knownRowCount());

        // Long row (> 64 narrow items with tiny ratios so windowAvailable / windowSum > target).
        final float[] narrowRatios = new float[120];
        Arrays.fill(narrowRatios, 0.02f);
        final SpatialIndexEngine longRow =
                SpatialIndexEngine.justified(pos -> narrowRatios[pos], 1000, 100, 2);
        longRow.ensurePosition(0, 120);
        assertTrue(longRow.endOfRow(0, 120) >= 64);

        // Long row branch where window == 64 but windowAvailable / windowSum <= target (no long
        // row).
        final float[] denseRatios = new float[120];
        Arrays.fill(denseRatios, 0.2f);
        final SpatialIndexEngine dense =
                SpatialIndexEngine.justified(pos -> denseRatios[pos], 1000, 100, 2);
        dense.ensurePosition(0, 120);
        assertTrue(dense.endOfRow(0, 120) < 64);

        // Invalidate strictly inside lookahead cache (position > mRowHorizonEnds[last]) vs <=
        // mCount.
        final SpatialIndexEngine partial = SpatialIndexEngine.justified(null, 300, 100, 0);
        partial.ensurePosition(0, 20);
        assertEquals(3, partial.packedCount());
        // Row 0 horizon extends past packedCount; invalidating far past lookahead is a no-op,
        // while invalidating inside lookahead trims mLookaheadCount.
        partial.invalidateFrom(100);
        assertEquals(3, partial.packedCount());
        // Pack single-item row (horizon == 1), then invalidate inside lookahead vs <= mCount.
        final JustifiedKernel jk = new JustifiedKernel(null, 300, 100, 0, null);
        jk.ensurePosition(0, 20);
        jk.invalidateFrom(10);
        assertEquals(3, jk.packedCount());

        // Nested lookup invalidation touching mOuterLookupPosition in SpatialKernel.
        final NestedInvalidatingLookup nestedLookup = new NestedInvalidatingLookup();
        final SpatialIndexEngine nestedEngine =
                SpatialIndexEngine.masonry(nestedLookup, 200, 2, 0, 0);
        nestedLookup.mEngine = nestedEngine;
        try {
            nestedEngine.ensurePosition(4, 5);
            fail("Expected IllegalStateException on outer lookup invalidation");
        } catch (final IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("invalidated"));
        }
    }

    @Test
    public void gridSpanEngineValidationAdaptiveAndNullLookupFastPaths() {
        assertIllegalArg(() -> GridSpanEngine.resolveAdaptiveLaneCount(1000, 0, 8));
        assertIllegalArg(() -> GridSpanEngine.resolveAdaptiveLaneCount(1000, 100, -1));
        assertIllegalArg(() -> GridSpanEngine.fixed(1000, 8, 0, null));
        assertIllegalArg(() -> GridSpanEngine.withHinge(1000, 8, 0, 0, null));

        final GridSpanEngine adaptive = GridSpanEngine.adaptive(1000, 16, 300, null);
        assertEquals(1000, adaptive.breadthPx());
        assertEquals(16, adaptive.spacingPx());
        assertEquals(3, adaptive.laneCount());

        // Uniform (null lookup) fast paths across every method.
        adaptive.invalidateFrom(0);
        assertFalse(adaptive.invalidateChanges(0, 10));
        assertEquals(0, adaptive.band(0));
        assertEquals(2, adaptive.band(7));
        assertEquals(1, adaptive.lane(7));
        assertEquals(1, adaptive.span(7));
        assertEquals(0, adaptive.bandCount(0));
        assertEquals(4, adaptive.bandCount(10));
        assertEquals(0, adaptive.firstInBand(0, 10));
        assertEquals(0, adaptive.firstInBand(1, 0));
        assertEquals(6, adaptive.firstInBand(2, 10));
        assertEquals(10, adaptive.firstInBand(9, 10));

        // Invalid custom span sizes & negative position errors.
        final GridSpanEngine badLow =
                GridSpanEngine.fixed(
                        400,
                        0,
                        3,
                        new GridSpanEngine.SpanLookup() {
                            @Override
                            public int getSpanSize(final int position, final int laneCount) {
                                return 0;
                            }

                            @Override
                            public int getHingeSpanPolicy(final int position, final int laneCount) {
                                return GridSpanEngine.HINGE_SPAN_ACROSS;
                            }
                        });
        assertIllegalArg(() -> badLow.band(0));
        assertIllegalArg(() -> badLow.band(-1));

        final GridSpanEngine badHigh =
                GridSpanEngine.fixed(
                        400,
                        0,
                        3,
                        new GridSpanEngine.SpanLookup() {
                            @Override
                            public int getSpanSize(final int position, final int laneCount) {
                                return laneCount + 1;
                            }

                            @Override
                            public int getHingeSpanPolicy(final int position, final int laneCount) {
                                return GridSpanEngine.HINGE_SPAN_ACROSS;
                            }
                        });
        assertIllegalArg(() -> badHigh.span(0));
    }

    private static final class NestedInvalidatingLookup
            implements SpatialIndexEngine.AspectRatioLookup {
        SpatialIndexEngine mEngine;
        private boolean mEntered;

        @Override
        public float getItemAspectRatio(final int position) {
            if (position == 1 && !mEntered) {
                mEntered = true;
                mEngine.ensurePosition(2, 5);
            } else if (position == 2) {
                mEngine.invalidateFrom(0);
            }
            return 1f;
        }
    }

    private static void assertIllegalArg(final Runnable action) {
        try {
            action.run();
            fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
        }
    }
}
