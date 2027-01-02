// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;
import mobi.parchment.engine.GridSpanEngine;
import mobi.parchment.widget.foldable.HingeSpanPolicy;
import org.junit.Test;

public final class GridSpanLookupAdapterTest {
    @Test
    public void hingeFitDoesNotWrapAtMaximumLaneCount() {
        final int lanes = Integer.MAX_VALUE;
        final int leftLanes = lanes / 2;
        for (final HingeSpanPolicy policy :
                new HingeSpanPolicy[] {
                    HingeSpanPolicy.LEFT_PANE_ONLY, HingeSpanPolicy.RIGHT_PANE_ONLY
                }) {
            final PolicyLookup lookup =
                    new PolicyLookup(
                            new int[] {lanes - 1, lanes},
                            new HingeSpanPolicy[] {HingeSpanPolicy.SPAN_ACROSS, policy});
            final GridSpanEngine index =
                    GridSpanEngine.withHinge(
                            0, 0, lanes, leftLanes, new GridSpanLookupAdapter(lookup));
            assertEquals(1, index.band(1));
            assertEquals(policy == HingeSpanPolicy.LEFT_PANE_ONLY ? 0 : leftLanes, index.lane(1));
        }
    }

    @Test
    public void randomSeeksMatchSequentialPackingAndReadEachPositionOnce() {
        final int count = 100_000;
        final int lanes = 7;
        final int[] sizes = new int[count];
        final int[] bands = new int[count];
        final int[] starts = new int[count];
        final int[] firsts = new int[count];
        final Random random = new Random(401);
        int band = 0;
        int used = 0;
        for (int position = 0; position < count; position++) {
            final int size = 1 + random.nextInt(lanes);
            if (used + size > lanes) {
                band++;
                used = 0;
            }
            if (used == 0) firsts[band] = position;
            sizes[position] = size;
            starts[position] = used;
            bands[position] = band;
            used += size;
        }
        final CountingLookup lookup = new CountingLookup(sizes);
        final GridSpanEngine index =
                GridSpanEngine.withHinge(0, 0, lanes, 0, new GridSpanLookupAdapter(lookup));
        assertEquals(bands[80_000], index.band(80_000));
        assertEquals(80_001, lookup.mReads);
        for (int seek = 0; seek < 500; seek++) {
            final int position = random.nextInt(80_000);
            assertEquals(bands[position], index.band(position));
            assertEquals(starts[position], index.lane(position));
            assertEquals(sizes[position], index.span(position));
            assertEquals(firsts[bands[position]], index.firstInBand(bands[position], count));
        }
        assertEquals(80_001, lookup.mReads);
        assertEquals(band + 1, index.bandCount(count));
        assertEquals(count, index.firstInBand(band + 1, count));
        assertEquals(count, lookup.mReads);
    }

    @Test
    public void emptyAdapterNeedsNoMetadataAndLargeLaneCountCannotOverflow() {
        final int[] sizes = {Integer.MAX_VALUE - 2, 1, 3, Integer.MAX_VALUE};
        final CountingLookup lookup = new CountingLookup(sizes);
        final GridSpanEngine index =
                GridSpanEngine.withHinge(
                        0, 0, Integer.MAX_VALUE, 0, new GridSpanLookupAdapter(lookup));
        assertEquals(0, index.firstInBand(0, 0));
        assertEquals(0, index.bandCount(0));
        assertEquals(0, lookup.mReads);
        assertEquals(3, index.bandCount(sizes.length));
        assertEquals(Integer.MAX_VALUE - 2, index.lane(1));
        assertEquals(0, index.lane(2));
        assertEquals(Integer.MAX_VALUE, index.span(3));
    }

    @Test
    public void zeroNegativeAndOversizedSpansIdentifyOffendingPositionAndLaneCount() {
        for (final int invalid : new int[] {0, -1, 4}) {
            final CountingLookup lookup = new CountingLookup(new int[] {1, invalid});
            final GridSpanEngine index =
                    GridSpanEngine.withHinge(0, 0, 3, 0, new GridSpanLookupAdapter(lookup));
            try {
                index.band(1);
                throw new AssertionError("Accepted invalid span " + invalid);
            } catch (final IllegalArgumentException error) {
                assertTrue(error.getMessage().contains("position 1"));
                assertTrue(error.getMessage().contains("3"));
                assertTrue(error.getMessage().contains(Integer.toString(invalid)));
            }
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativePositionIsRejectedBeforeReadingAnySpan() {
        final CountingLookup lookup = new CountingLookup(new int[0]);
        try {
            GridSpanEngine.withHinge(0, 0, 3, 0, new GridSpanLookupAdapter(lookup)).band(-1);
        } finally {
            assertEquals(0, lookup.mReads);
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void changingACachedItemToAnOversizedSpanFailsWhenTheLookupIsReadAgain() {
        final int[] sizes = {1, 2};
        final GridSpanEngine index =
                GridSpanEngine.withHinge(
                        0, 0, 3, 0, new GridSpanLookupAdapter(new CountingLookup(sizes)));
        assertEquals(1, index.bandCount(sizes.length));
        sizes[1] = 4;
        index.invalidateChanges(1, 2);
    }

    @Test
    public void hingeSpanPoliciesClampToPanesAndNeverStraddleVerticalBoundary() {
        // 4 total lanes split 2 left [0..1] | 2 right [2..3]
        final int[] sizes = {4, 4, 4, 1, 2, 1, 2};
        final HingeSpanPolicy[] policies = {
            HingeSpanPolicy.SPAN_ACROSS, // pos 0: band 0, lane 0, span 4 (full banner across hinge)
            HingeSpanPolicy.LEFT_PANE_ONLY, // pos 1: band 1, lane 0, span 2 (clamped to left pane)
            HingeSpanPolicy.RIGHT_PANE_ONLY, // pos 2: band 1, lane 2, span 2 (right pane same band)
            HingeSpanPolicy.LEFT_PANE_ONLY, // pos 3: band 2, lane 0, span 1 (left pane)
            HingeSpanPolicy.LEFT_PANE_ONLY, // pos 4: doesn't fit remaining 1 left lane -> band 3,
            // lane 0, span 2
            HingeSpanPolicy.RIGHT_PANE_ONLY, // pos 5: band 3, lane 2, span 1 (jumps to right pane)
            HingeSpanPolicy.RIGHT_PANE_ONLY, // pos 6: doesn't fit remaining 1 right lane -> band 4,
            // lane 2, span 2
        };
        final PolicyLookup lookup = new PolicyLookup(sizes, policies);
        final GridSpanEngine index =
                GridSpanEngine.withHinge(0, 0, 4, 2, new GridSpanLookupAdapter(lookup));

        assertEquals(0, index.band(0));
        assertEquals(0, index.lane(0));
        assertEquals(4, index.span(0));

        assertEquals(1, index.band(1));
        assertEquals(0, index.lane(1));
        assertEquals(2, index.span(1));

        assertEquals(1, index.band(2));
        assertEquals(2, index.lane(2));
        assertEquals(2, index.span(2));

        assertEquals(2, index.band(3));
        assertEquals(0, index.lane(3));
        assertEquals(1, index.span(3));

        assertEquals(3, index.band(4));
        assertEquals(0, index.lane(4));
        assertEquals(2, index.span(4));

        assertEquals(3, index.band(5));
        assertEquals(2, index.lane(5));
        assertEquals(1, index.span(5));

        assertEquals(4, index.band(6));
        assertEquals(2, index.lane(6));
        assertEquals(2, index.span(6));

        assertEquals(5, index.bandCount(sizes.length));
        assertEquals(0, index.firstInBand(0, sizes.length));
        assertEquals(1, index.firstInBand(1, sizes.length));
        assertEquals(3, index.firstInBand(2, sizes.length));
        assertEquals(4, index.firstInBand(3, sizes.length));
        assertEquals(6, index.firstInBand(4, sizes.length));

        // Changing policy on cached item invalidates from that position cleanly.
        policies[1] = HingeSpanPolicy.RIGHT_PANE_ONLY;
        assertTrue(index.invalidateChanges(1, 2));
        assertEquals(1, index.band(1));
        assertEquals(2, index.lane(1));
        assertEquals(2, index.span(1));
    }

    @Test
    public void defaultHingeSpanPolicyValidatesArgumentsAndReturnsSpanAcross() {
        final GridSpanSizeLookup lookup = (position, laneCount) -> 1;
        assertEquals(HingeSpanPolicy.SPAN_ACROSS, lookup.getHingeSpanPolicy(0, 1));
        assertEquals(HingeSpanPolicy.SPAN_ACROSS, lookup.getHingeSpanPolicy(5, 4));

        for (final int[] bad : new int[][] {{-1, 2}, {0, 0}, {0, -3}}) {
            try {
                lookup.getHingeSpanPolicy(bad[0], bad[1]);
                throw new AssertionError("Accepted invalid query " + bad[0] + ", " + bad[1]);
            } catch (final IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("position=" + bad[0]));
                assertTrue(expected.getMessage().contains("laneCount=" + bad[1]));
            }
        }
    }

    private static final class PolicyLookup implements GridSpanSizeLookup {
        private final int[] mSizes;
        private final HingeSpanPolicy[] mPolicies;

        private PolicyLookup(final int[] sizes, final HingeSpanPolicy[] policies) {
            mSizes = sizes;
            mPolicies = policies;
        }

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            return mSizes[position];
        }

        @Override
        public HingeSpanPolicy getHingeSpanPolicy(final int position, final int laneCount) {
            return mPolicies[position];
        }
    }

    private static final class CountingLookup implements GridSpanSizeLookup {
        private final int[] mSizes;
        private int mReads;

        private CountingLookup(final int[] sizes) {
            mSizes = sizes;
        }

        @Override
        public int getSpanSize(final int position, final int laneCount) {
            mReads++;
            return mSizes[position];
        }
    }
}
