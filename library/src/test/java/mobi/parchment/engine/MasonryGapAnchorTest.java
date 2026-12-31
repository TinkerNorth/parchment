// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public final class MasonryGapAnchorTest {
    private static final int WIDTH = 1080;
    private static final int MAX_HEIGHT = (1 << 24) - 1;

    @Test
    public void editedAndShortenedListsChooseTheNearestItemAcrossAllColumns() {
        checkEdits(new Tiles(1, 0, 160));
        checkEdits(new Tiles(3, 0, 160));
        checkEdits(new Tiles(7, 2, 160));
    }

    @Test
    public void longGapsKeepTheSameTieRulesWithAndWithoutLaneCheckpoints() {
        checkEdits(new Tiles(256, Integer.MAX_VALUE, Integer.MAX_VALUE));
        checkEdits(new Tiles(257, Integer.MAX_VALUE, Integer.MAX_VALUE));
    }

    private static void checkEdits(final Tiles tiles) {
        final SpatialIndexEngine engine = tiles.newEngine();
        tiles.checkAnchors(engine);

        Arrays.fill(tiles.mRatios, 0, tiles.mColumns, 2f);
        engine.invalidateRange(0, tiles.mColumns, false);
        tiles.checkAnchors(engine);

        tiles.mRatios[63] = 0.25f;
        tiles.mRatios[64] = Float.MAX_VALUE;
        engine.invalidateRange(63, 65, false);
        tiles.checkAnchors(engine);

        tiles.mRatios[64] = 0.75f;
        engine.invalidateFrom(64);
        tiles.checkAnchors(engine);

        tiles.mRatios[127] = Float.MIN_VALUE;
        tiles.mRatios[128] = Float.MAX_VALUE;
        engine.invalidateRange(127, 129, true);
        tiles.checkAnchors(engine);
    }

    private static final class Tiles implements SpatialIndexEngine.AspectRatioLookup {
        private final int mColumns;
        private final int mHorizontalGap;
        private final int mVerticalGap;
        private final float[] mRatios;
        private int mReads;

        Tiles(final int columns, final int horizontalGap, final int verticalGap) {
            mColumns = columns;
            mHorizontalGap = horizontalGap;
            mVerticalGap = verticalGap;
            mRatios = new float[Math.max(129, 2 * columns + 3)];
            Arrays.fill(mRatios, 0, columns, 1f);
            final Random random = new Random(0xc67439a5L);
            for (int position = columns; position < mRatios.length; position++) {
                mRatios[position] = 0.5f + 0.125f * random.nextInt(10);
            }
        }

        @Override
        public float getItemAspectRatio(final int position) {
            mReads++;
            return mRatios[position];
        }

        SpatialIndexEngine newEngine() {
            return SpatialIndexEngine.masonry(this, WIDTH, mColumns, mHorizontalGap, mVerticalGap);
        }

        void checkAnchors(final SpatialIndexEngine engine) {
            final int count = mRatios.length;
            final long[] starts = new long[count];
            final long[] ends = new long[count];
            final int[] latest = new int[count];
            final long[] bottoms = new long[mColumns];
            final int maxGap = mColumns == 1 ? 0 : (WIDTH - mColumns) / (mColumns - 1);
            final int usable = WIDTH - Math.min(maxGap, mHorizontalGap) * (mColumns - 1);
            for (int position = 0; position < count; position++) {
                final int lane = shortestColumn(bottoms);
                final int width = usable / mColumns + (lane < usable % mColumns ? 1 : 0);
                final long height = Math.round(width / (double) mRatios[position]);
                starts[position] = bottoms[lane] == 0 ? 0 : bottoms[lane] + mVerticalGap;
                ends[position] = starts[position] + Math.max(1, Math.min(MAX_HEIGHT, height));
                bottoms[lane] = ends[position];
                final int previous = position == 0 ? 0 : latest[position - 1];
                latest[position] = ends[position] > ends[previous] ? position : previous;

                assertEquals(latest[position], engine.gapAnchor(Long.MAX_VALUE, position + 1));
                assertEquals(lane, engine.itemLane(position));
                assertEquals(starts[position], engine.itemStart(position));
                assertEquals(ends[position], engine.itemEnd(position));
            }
            boolean gapAfterEdit = false;
            for (int next = count - 1; next > 0; next--) {
                final int previous = latest[next - 1];
                final long left = ends[previous];
                final long right = starts[next];
                final int reads = mReads;
                assertEquals(previous, engine.gapAnchor(Long.MAX_VALUE, next));
                assertEquals(reads, mReads);
                if (left >= right) {
                    continue;
                }
                gapAfterEdit |= next > 64;
                checkGap(engine, next, previous, left, right);
            }
            assertTrue(gapAfterEdit);
        }

        private static int shortestColumn(final long[] bottoms) {
            int shortest = 0;
            for (int lane = 1; lane < bottoms.length; lane++) {
                if (bottoms[lane] < bottoms[shortest]) {
                    shortest = lane;
                }
            }
            return shortest;
        }

        private void checkGap(
                final SpatialIndexEngine warm,
                final int next,
                final int previous,
                final long left,
                final long right) {
            final int count = mRatios.length;
            final long midpoint = left + (right - left) / 2;
            for (final long pixel : new long[] {left, midpoint, right - 1}) {
                final int expected = pixel - left <= right - pixel ? previous : next;
                final int reads = mReads;
                assertEquals(0, warm.queryVisible(pixel, pixel + 1, count));
                assertEquals(expected, warm.gapAnchor(pixel, count));
                assertEquals(expected, warm.gapAnchor(pixel, next + 1));
                assertEquals(previous, warm.gapAnchor(pixel, next));
                assertEquals(reads, mReads);

                final SpatialIndexEngine cold = newEngine();
                assertEquals(0, cold.queryVisible(pixel, pixel + 1, count));
                final int packed = cold.packedCount();
                assertEquals(expected, cold.gapAnchor(pixel, count));
                assertTrue(cold.packedCount() <= packed + 1);
            }
        }
    }
}
