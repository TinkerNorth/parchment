// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static mobi.parchment.engine.GridSpanEngine.HINGE_LEFT_PANE_ONLY;
import static mobi.parchment.engine.GridSpanEngine.HINGE_RIGHT_PANE_ONLY;
import static mobi.parchment.engine.GridSpanEngine.HINGE_SPAN_ACROSS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Random;
import org.junit.Test;

public final class GridSpanPrefixTest {
    private static final int COUNT = 129;

    @Test
    public void everyWarmPrefixMatchesGreedyPackingAfterSpanAndPaneChanges() {
        for (final int lanes : new int[] {1, 3, 9, Integer.MAX_VALUE}) {
            checkEdits(lanes, 0);
            if (lanes > 1) {
                checkEdits(lanes, lanes / 2);
            }
        }
    }

    private static void checkEdits(final int lanes, final int split) {
        final Spans spans = new Spans(lanes);
        final GridSpanEngine engine = GridSpanEngine.withHinge(48, 24, lanes, split, spans);
        checkPackingAndPrefixes(engine, spans, lanes, split);

        spans.mSizes[63] = lanes;
        spans.mSizes[64] = 1;
        engine.invalidateFrom(63);
        checkPackingAndPrefixes(engine, spans, lanes, split);

        spans.mSizes[64] = lanes;
        assertFalse(engine.invalidateChanges(0, 64));
        assertEquals(lanes > 1, engine.invalidateChanges(63, 65));
        checkPackingAndPrefixes(engine, spans, lanes, split);

        if (split > 0) {
            spans.mPolicies[127] = HINGE_RIGHT_PANE_ONLY;
        } else {
            spans.mSizes[127] = lanes;
        }
        assertEquals(lanes > 1, engine.invalidateChanges(126, COUNT));
        checkPackingAndPrefixes(engine, spans, lanes, split);
    }

    private static void checkPackingAndPrefixes(
            final GridSpanEngine engine, final Spans spans, final int lanes, final int split) {
        final int[] first = new int[COUNT + 1];
        int band = 0;
        int cursor = 0;
        for (int position = 0; position < COUNT; position++) {
            final int policy = split == 0 ? HINGE_SPAN_ACROSS : spans.mPolicies[position];
            final int left = policy == HINGE_RIGHT_PANE_ONLY ? split : 0;
            final int right = policy == HINGE_LEFT_PANE_ONLY ? split : lanes;
            final int size = Math.min(spans.mSizes[position], right - left);
            int lane = Math.max(cursor, left);
            if (size > right - lane) {
                band++;
                first[band] = position;
                lane = left;
            }
            cursor = lane + size;
            assertEquals(band, engine.band(position));
            assertEquals(lane, engine.lane(position));
            assertEquals(size, engine.span(position));
        }

        final int bands = band + 1;
        first[bands] = COUNT;
        final int reads = spans.mReads;
        for (int prefix = 0; prefix <= COUNT; prefix++) {
            for (int row = 0; row <= bands; row++) {
                final int expected = Math.min(first[row], prefix);
                assertEquals(expected, engine.firstInBand(row, prefix));
            }
        }
        assertEquals(bands, engine.bandCount(COUNT));
        assertEquals(reads, spans.mReads);
    }

    @Test
    public void internalSpanEndsAtTheSamePixelAsItsLastLaneEvenWhenLanesSharePixels() {
        final Random random = new Random(0xc67439a5L);
        for (final int width : new int[] {1, 48, 1080, Integer.MAX_VALUE}) {
            for (final int lanes : new int[] {3, 9, 50_000, Integer.MAX_VALUE}) {
                for (final int gap : new int[] {0, 24, Integer.MAX_VALUE}) {
                    final GridSpanEngine engine = GridSpanEngine.fixed(width, gap, lanes, null);
                    for (int sample = 0; sample < 64; sample++) {
                        final int first = random.nextInt(lanes);
                        final int size = 1 + random.nextInt(lanes - first);
                        final int last = first + size - 1;
                        final long left = engine.laneLeft(first);
                        final long end = left + engine.spanWidth(first, size);
                        assertTrue(left >= 0 && end > left && end <= width);
                        assertEquals((long) engine.laneLeft(last) + engine.spanWidth(last, 1), end);
                    }
                }
            }
        }
    }

    private static final class Spans implements GridSpanEngine.SpanLookup {
        private final int[] mSizes = new int[COUNT];
        private final int[] mPolicies = new int[COUNT];
        private int mReads;

        Spans(final int lanes) {
            final Random random = new Random(0xc67439a5L);
            for (int position = 0; position < COUNT; position++) {
                mSizes[position] = 1 + random.nextInt(lanes);
                mPolicies[position] = random.nextInt(3);
            }
            mSizes[63] = 1;
            mSizes[64] = lanes;
            mSizes[127] = 1;
            mPolicies[63] = HINGE_SPAN_ACROSS;
            mPolicies[64] = HINGE_SPAN_ACROSS;
            mPolicies[127] = HINGE_LEFT_PANE_ONLY;
        }

        @Override
        public int getSpanSize(final int position, final int lanes) {
            mReads++;
            return mSizes[position];
        }

        @Override
        public int getHingeSpanPolicy(final int position, final int lanes) {
            mReads++;
            return mPolicies[position];
        }
    }
}
