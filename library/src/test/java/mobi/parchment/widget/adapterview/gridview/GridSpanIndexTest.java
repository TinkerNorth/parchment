// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;
import org.junit.Test;

public final class GridSpanIndexTest {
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
        final GridSpanIndex index = new GridSpanIndex(lookup, lanes);
        assertEquals(bands[80_000], index.band(80_000));
        assertEquals(80_001, lookup.mReads);
        for (int seek = 0; seek < 500; seek++) {
            final int position = random.nextInt(80_000);
            assertEquals(bands[position], index.band(position));
            assertEquals(starts[position], index.lane(position));
            assertEquals(sizes[position], index.span(position));
            assertEquals(firsts[bands[position]], index.first(bands[position], count));
        }
        assertEquals(80_001, lookup.mReads);
        assertEquals(band + 1, index.bandCount(count));
        assertEquals(count, index.first(band + 1, count));
        assertEquals(count, lookup.mReads);
    }

    @Test
    public void emptyAdapterNeedsNoMetadataAndLargeLaneCountCannotOverflow() {
        final int[] sizes = {Integer.MAX_VALUE - 2, 1, 3, Integer.MAX_VALUE};
        final CountingLookup lookup = new CountingLookup(sizes);
        final GridSpanIndex index = new GridSpanIndex(lookup, Integer.MAX_VALUE);
        assertEquals(0, index.first(0, 0));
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
            final GridSpanIndex index = new GridSpanIndex(lookup, 3);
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
            new GridSpanIndex(lookup, 3).band(-1);
        } finally {
            assertEquals(0, lookup.mReads);
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void changingACachedItemToAnOversizedSpanFailsWhenTheLookupIsReadAgain() {
        final int[] sizes = {1, 2};
        final GridSpanIndex index = new GridSpanIndex(new CountingLookup(sizes), 3);
        assertEquals(1, index.bandCount(sizes.length));
        sizes[1] = 4;
        index.invalidateChanges(1, 2);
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
