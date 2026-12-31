// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.Random;
import mobi.parchment.engine.PatternViewportEngine.GroupSpec;
import mobi.parchment.engine.PatternViewportEngine.Template;
import mobi.parchment.engine.PatternViewportEngine.TileSpec;
import org.junit.Test;

/** Checks the same geometry with full, prefix and lazily populated engine caches. */
public final class GeometryBoundaryTest {
    @Test
    public void prefixSearchDoesNotLeakOrDiscardTheWarmSuffix() {
        final UnitSpans spans = new UnitSpans();
        final GridSpanEngine engine = GridSpanEngine.fixed(1080, 4, 3, spans);
        final int count = 257;
        final int bands = engine.bandCount(count);
        for (int prefix = 0; prefix <= count; prefix++) {
            for (int band = 0; band <= bands; band++) {
                assertEquals(Math.min(3 * band, prefix), engine.firstInBand(band, prefix));
            }
        }
        assertEquals(count, spans.mReads);
    }

    @Test
    public void requestedGapAndLaneCountCannotPushSpansPastTheEdge() {
        final int[] sizes = {1, 2, 3, 48, 1080, 50_000, Integer.MAX_VALUE};
        for (final int width : sizes) {
            for (final int lanes : sizes) {
                for (final int gap : new int[] {0, 1, 24, 50_000, Integer.MAX_VALUE}) {
                    final GridSpanEngine engine = GridSpanEngine.fixed(width, gap, lanes, null);
                    assertEquals(gap, engine.spacingPx());
                    assertEquals(lanes, engine.laneCount());
                    assertEquals(width, engine.spanWidth(0, lanes));
                    for (final int lane : new int[] {0, lanes / 2, lanes - 1}) {
                        final int left = engine.laneLeft(lane);
                        final int single = engine.spanWidth(lane, 1);
                        assertTrue(left >= 0);
                        assertTrue(single > 0);
                        assertTrue((long) left + single <= width);
                        assertEquals(width, (long) left + engine.spanWidth(lane, lanes - lane));
                    }
                }
            }
        }
        final GridSpanEngine narrow = GridSpanEngine.fixed(48, 24, 3, null);
        assertEquals(22, narrow.laneLeft(1) - narrow.spanWidth(0, 1));
        final GridSpanEngine normal = GridSpanEngine.fixed(1080, 24, 3, null);
        assertEquals(24, normal.laneLeft(1) - normal.spanWidth(0, 1));
    }

    @Test
    public void finitePatternWindowsKeepExactTileEdgesBeyondTheIntegerPixelRange() {
        final int count = Integer.MAX_VALUE;
        final int size = 1080;
        final int extent = 1919;
        final long end = (long) count * size;
        final TileSpec tile = new TileSpec(0, 0, 1, 1);
        final GroupSpec group = GroupSpec.of(true, Collections.singletonList(tile));
        final Template template = Template.of(true, Collections.singletonList(group));
        final PatternViewportEngine engine =
                PatternViewportEngine.forChapters(template, null, count, size, 0, 1f);
        assertEquals(end, engine.totalLength());
        for (final long origin : new long[] {0L, 1L << 31, 1L << 32, end}) {
            for (final int delta : new int[] {-extent, -size, -1, 0, 1, size, extent}) {
                final long start = origin + delta;
                final long first = Math.min(count, Math.max(0L, start) / size);
                final long limit = Math.min(count, (start + extent + size - 1) / size);
                assertEquals(limit - first, engine.queryVisible(start, extent));
                for (int slot = 0; slot < limit - first; slot++) {
                    final long position = first + slot;
                    assertEquals(position, engine.visiblePosition(slot));
                    assertEquals(position * size - start, engine.visibleMainEdge(slot));
                }
            }
        }
    }

    @Test
    public void masonryGapAnchorAgreesWithExhaustiveNearestAcrossEveryLane() {
        final Random random = new Random(4801206L);
        int windows = 0;
        for (int sample = 0; sample < 96; sample++) {
            final int columns = 1 + random.nextInt(5);
            final int count = 64 + random.nextInt(85);
            final Ratios ratios = new Ratios(count, random);
            final SpatialIndexEngine warm =
                    SpatialIndexEngine.masonry(ratios, 480, columns, 64, 64);
            warm.ensureThrough(Long.MAX_VALUE, count);
            for (int i = 0; i < count; i += 4) {
                final long start = warm.itemEnd(i) + random.nextInt(64);
                final long end = start + 12;
                if (end > warm.totalExtent() || warm.queryVisible(start, end, count) != 0) {
                    continue;
                }
                windows++;
                long nearest = Long.MAX_VALUE;
                for (int position = 0; position < count; position++) {
                    nearest = Math.min(nearest, distance(warm, position, start));
                }
                final int reads = ratios.mReads;
                final int anchor = warm.gapAnchor(start, count);
                assertEquals(reads, ratios.mReads);
                assertEquals(nearest, distance(warm, anchor, start));
                final SpatialIndexEngine cold =
                        SpatialIndexEngine.masonry(ratios, 480, columns, 64, 64);
                assertEquals(0, cold.queryVisible(start, end, count));
                final int before = cold.packedCount();
                assertEquals(anchor, cold.gapAnchor(start, count));
                assertTrue(cold.packedCount() <= before + 1);
            }
        }
        assertTrue(windows > 500);
    }

    @Test
    public void masonryHandlesEdgesTiesAndShorterPrefixes() {
        final SpatialIndexEngine engine = SpatialIndexEngine.masonry(null, 20, 2, 0, 20);
        assertEquals(-1, engine.gapAnchor(0, 0));
        assertEquals(0, engine.gapAnchor(-1, 20));
        assertEquals(0, engine.gapAnchor(20, 20));
        assertEquals(2, engine.gapAnchor(21, 20));
        assertEquals(0, engine.gapAnchor(21, 1));
        assertEquals(0, engine.gapAnchor(Long.MAX_VALUE, 2));
        assertEquals(-1, SpatialIndexEngine.masonry(null, 0, 2, 0, 20).gapAnchor(1, 1));
    }

    private static long distance(
            final SpatialIndexEngine engine, final int position, final long pixel) {
        return Math.max(engine.itemStart(position) - pixel, pixel - engine.itemEnd(position));
    }

    private static final class UnitSpans implements GridSpanEngine.SpanLookup {
        int mReads;

        @Override
        public int getSpanSize(final int position, final int lanes) {
            mReads++;
            return 1;
        }

        @Override
        public int getHingeSpanPolicy(final int position, final int lanes) {
            return 0;
        }
    }

    private static final class Ratios implements SpatialIndexEngine.AspectRatioLookup {
        private final float[] mValues;
        int mReads;

        Ratios(final int count, final Random random) {
            mValues = new float[count];
            for (int i = 0; i < count; i++) {
                mValues[i] = 0.7f + random.nextFloat() * 0.6f;
            }
        }

        @Override
        public float getItemAspectRatio(final int position) {
            mReads++;
            return mValues[position];
        }
    }
}
