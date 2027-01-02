// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import mobi.parchment.engine.ParallaxProjectionEngine.Config;
import mobi.parchment.engine.ParallaxProjectionEngine.Plane;
import mobi.parchment.engine.ParallaxProjectionEngine.SceneMapping;
import org.junit.Test;

/** Pure-JVM edge branch tests for ParallaxResolverKernel and ParallaxStripBounder. */
public final class ParallaxResolverEdgeTest {

    @Test
    public void prepareMapCacheInvalidationExceptionRethrowAndOrderConflicts() {
        final ParallaxProjectionEngine engine = new ParallaxProjectionEngine();
        final StubPlane fg =
                new StubPlane(new long[] {1L, 2L, 3L}, new long[] {400, 400, 400}, 400, 0, false);
        final StubPlane bg =
                new StubPlane(
                        new long[] {10L, 20L, 30L}, new long[] {400, 400, 400}, 400, 0, false);
        final SceneMapping posMap = ParallaxProjectionEngine.mapByPosition(new int[] {0, 1, 2});

        // 1. Resolve with mapping, then without mapping -> exercises clearMap() when mMapToken !=
        // null.
        final Config withMap = stripConfig(posMap);
        assertTrue(engine.resolve(fg, fg, 0, 0L, 0.0, 1, bg, bg, withMap, false));
        final Config noMap = stripConfig(null);
        assertTrue(engine.resolve(fg, fg, 0, 0L, 0.0, 1, bg, bg, noMap, false));

        // 2. Cache miss branches on prepareMap: different fgToken, bgToken, fgGen, bgGen, fg.count.
        assertTrue(engine.resolve(fg, "fgA", 0, 0L, 0.0, 1, bg, "bgA", withMap, false));
        assertTrue(engine.resolve(fg, "fgB", 0, 0L, 0.0, 1, bg, "bgA", withMap, false));
        assertTrue(engine.resolve(fg, "fgB", 0, 0L, 0.0, 1, bg, "bgB", withMap, false));
        fg.mGeneration = 2L;
        assertTrue(engine.resolve(fg, "fgB", 0, 0L, 0.0, 1, bg, "bgB", withMap, false));
        bg.mGeneration = 2L;
        assertTrue(engine.resolve(fg, "fgB", 0, 0L, 0.0, 1, bg, "bgB", withMap, false));

        // 3. SceneMapping throwing RuntimeException: rethrown when gen unchanged, swallowed when
        // changed.
        final SceneMapping throwingMap =
                new SceneMapping() {
                    @Override
                    public boolean usesKeys() {
                        return false;
                    }

                    @Override
                    public int[] resolve(
                            final Plane f, final Plane b, final long fgGen, final long bgGen) {
                        throw new IllegalStateException("boom");
                    }
                };
        final Config throwCfg = stripConfig(throwingMap);
        try {
            engine.resolve(fg, fg, 0, 0L, 0.0, 1, bg, bg, throwCfg, false);
            fail("Expected IllegalStateException to be rethrown");
        } catch (final IllegalStateException expected) {
            assertEquals("boom", expected.getMessage());
        }
        final SceneMapping raceThrowMap =
                new SceneMapping() {
                    @Override
                    public boolean usesKeys() {
                        return false;
                    }

                    @Override
                    public int[] resolve(
                            final Plane f, final Plane b, final long fgGen, final long bgGen) {
                        ((StubPlane) f).mGeneration++;
                        throw new IllegalStateException("stale");
                    }
                };
        assertFalse(
                engine.resolve(fg, fg, 0, 0L, 0.0, 1, bg, bg, stripConfig(raceThrowMap), false));

        // 4. SceneMapping returns non-null array AFTER fg or bg generation changed -> returns
        // false.
        final SceneMapping lateFgBump =
                new SceneMapping() {
                    @Override
                    public boolean usesKeys() {
                        return false;
                    }

                    @Override
                    public int[] resolve(
                            final Plane f, final Plane b, final long fgG, final long bgG) {
                        ((StubPlane) f).mGeneration++;
                        return new int[] {0, 1, 2};
                    }
                };
        assertFalse(engine.resolve(fg, fg, 0, 0L, 0.0, 1, bg, bg, stripConfig(lateFgBump), false));
        final SceneMapping lateBgBump =
                new SceneMapping() {
                    @Override
                    public boolean usesKeys() {
                        return false;
                    }

                    @Override
                    public int[] resolve(
                            final Plane f, final Plane b, final long fgG, final long bgG) {
                        ((StubPlane) b).mGeneration++;
                        return new int[] {0, 1, 2};
                    }
                };
        assertFalse(engine.resolve(fg, fg, 0, 0L, 0.0, 1, bg, bg, stripConfig(lateBgBump), false));

        // 5. Multiple out-of-order targets in keyed mapping: allowed in isolated, throws in strip
        // using key labels (exercises mOrderConflict >= 0 and keyLabel with keys).
        final SceneMapping multiInvert =
                ParallaxProjectionEngine.mapByKeys(
                        new long[] {1L, 2L, 3L}, new long[] {30L, 20L, 10L});
        final Config isoInvert =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_ONE_SCENE,
                                ParallaxProjectionEngine.ALIGNMENT_CENTER,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_CUT,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                multiInvert,
                                multiInvert);
        assertTrue(engine.resolve(fg, fg, 1, 0L, 0.0, 1, bg, bg, isoInvert, false));
        try {
            engine.resolve(fg, fg, 1, 0L, 0.0, 1, bg, bg, stripConfig(multiInvert), false);
            fail("Expected order conflict IAE");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Conflicting parallax landmarks"));
        }
    }

    @Test
    public void resolverUnknownExtentsBackwardNeighborCircularEndsAndAdjacentValidation() {
        final ParallaxProjectionEngine engine = new ParallaxProjectionEngine();
        final Config strip = stripConfig(null);

        // 1. Multi-cell chapter where distance(first, foregroundCell) == UNKNOWN -> returns false.
        final SceneMapping chapterMap = ParallaxProjectionEngine.mapByPosition(new int[] {0, 0, 1});
        final StubPlane noDistFg =
                new StubPlane(new long[] {1L, 2L, 3L}, new long[] {400, 400, 400}, 400, 0, false);
        noDistFg.mUnknownDistance = true;
        final StubPlane okBg3 =
                new StubPlane(
                        new long[] {10L, 20L, 30L}, new long[] {400, 400, 400}, 400, 0, false);
        assertFalse(
                engine.resolve(
                        noDistFg,
                        noDistFg,
                        1,
                        0L,
                        0.0,
                        1,
                        okBg3,
                        okBg3,
                        stripConfig(chapterMap),
                        false));

        // 2. Backward neighbor chapter failure (cell 1 needs cell 0 whose extent is -1).
        final StubPlane badPrevFg =
                new StubPlane(new long[] {1L, 2L}, new long[] {-1L, 400L}, 400, 0, false);
        final StubPlane okBg2 =
                new StubPlane(new long[] {10L, 20L}, new long[] {400L, 400L}, 400, 0, false);
        assertFalse(
                engine.resolve(badPrevFg, badPrevFg, 1, 100L, 0.0, 1, okBg2, okBg2, strip, false));

        // 3. boundStrip failure resets mStrip.mSubpixel = 0 and returns false.
        final StubPlane okFg2 =
                new StubPlane(new long[] {1L, 2L}, new long[] {400L, 400L}, 400, 0, false);
        final StubPlane badBg2 =
                new StubPlane(new long[] {10L, 20L}, new long[] {200L, -1L}, 400, 0, false);
        badBg2.mUnknownDistance = true;
        assertFalse(engine.resolve(okFg2, okFg2, 0, -50L, 0.25, 1, badBg2, badBg2, strip, false));
        assertEquals(0.0, engine.subpixel(), 0.0);

        // 4. Background extent < 0 at hold() target -> offset() returns UNKNOWN -> resolve false.
        final StubPlane negBg =
                new StubPlane(new long[] {10L, 20L}, new long[] {-1L, 400L}, 400, 0, false);
        assertFalse(engine.resolve(okFg2, okFg2, 0, 0L, 0.0, 1, negBg, negBg, strip, false));

        // 5. EDGES_ENDS_TOGETHER with circular foreground skips offerEndpoints; with finite
        // foreground where first/last extent < 0 returns false.
        final Config endsCfg =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_STRIP,
                                ParallaxProjectionEngine.ALIGNMENT_CENTER,
                                ParallaxProjectionEngine.EDGES_ENDS_TOGETHER,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_WRAP,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                null,
                                null);
        final StubPlane circFg2 =
                new StubPlane(new long[] {1L, 2L}, new long[] {400L, 400L}, 400, 0, true);
        assertTrue(engine.resolve(circFg2, circFg2, 0, 0L, 0.0, 1, okBg2, okBg2, endsCfg, false));

        final StubPlane negLastFg =
                new StubPlane(new long[] {1L, 2L, 3L}, new long[] {400L, 400L, -1L}, 400, 0, false);
        assertFalse(
                engine.resolve(negLastFg, negLastFg, 1, 0L, 0.0, 1, okBg3, okBg3, endsCfg, false));

        // 6. Overlapping zero-extent foreground scenes hit coincident stops in validateAdjacent
        // with matching background offsets (non-conflict return) and mismatching offsets
        // (conflict).
        final StubPlane panCoincidentFg =
                new StubPlane(new long[] {1L, 2L}, new long[] {600L, 600L}, 400, -400, false);
        final StubPlane matchingPanBg =
                new StubPlane(new long[] {10L, 20L}, new long[] {600L, 600L}, 400, -400, false);
        assertTrue(
                engine.resolve(
                        panCoincidentFg,
                        panCoincidentFg,
                        0,
                        -200L,
                        0.0,
                        1,
                        matchingPanBg,
                        matchingPanBg,
                        strip,
                        false));

        // Circular seam targetTravel when background distance is UNKNOWN returns false in
        // interpolate.
        final StubPlane circUnknownBg =
                new StubPlane(
                        new long[] {10L, 20L, 30L}, new long[] {400L, 400L, 400L}, 400, 0, true);
        circUnknownBg.mUnknownDistance = true;
        final SceneMapping seamMap = ParallaxProjectionEngine.mapByPosition(new int[] {1, 1});
        assertFalse(
                engine.resolve(
                        circFg2,
                        circFg2,
                        1,
                        -200L,
                        0.0,
                        1,
                        circUnknownBg,
                        circUnknownBg,
                        stripConfig(seamMap),
                        false));

        // 7. Isolated handoff edge cases: target unchanged between adjacent cells -> -1 / +Inf;
        // on-demand next chapter fails -> +Inf; empty targets -> peekTargetScene returns -1.
        final SceneMapping sameTarget = ParallaxProjectionEngine.mapByPosition(new int[] {0, 0});
        final Config isoSame =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_ONE_SCENE,
                                ParallaxProjectionEngine.ALIGNMENT_START,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_CUT,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                sameTarget,
                                sameTarget);
        assertTrue(engine.resolve(okFg2, okFg2, 0, 0L, 0.0, 1, okBg2, okBg2, isoSame, false));
        assertEquals(-1, engine.handoffScene(1));
        assertEquals(Double.POSITIVE_INFINITY, engine.handoffDistancePx(1), 0.0);

        // Isolated panning cell 0 where cell 1 has extent -1 when probed on demand by
        // handoffDistancePx.
        final StubPlane panFg =
                new StubPlane(new long[] {1L, 2L}, new long[] {800L, 600L}, 400, 0, false);
        final Config isoNoMap =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_ONE_SCENE,
                                ParallaxProjectionEngine.ALIGNMENT_START,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_CUT,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                null,
                                null);
        assertTrue(engine.resolve(panFg, panFg, 0, -50L, 0.0, 1, okBg2, okBg2, isoNoMap, false));
        panFg.mExtents[1] = -1L; // on-demand chapter(mNext, 1) now fails
        assertEquals(Double.POSITIVE_INFINITY, engine.handoffDistancePx(1), 0.0);
        // Also test when foreground generation bumps during on-demand chapter probe.
        panFg.mExtents[1] = 600L;
        panFg.mBumpOnExtentRead = 1;
        assertEquals(Double.POSITIVE_INFINITY, engine.handoffDistancePx(1), 0.0);

        // StripBounder: boundedSuffix with step <= 0 and FALLBACK_MEASURE where finalExtent < 0.
        final StubPlane negLastStepBg =
                new StubPlane(new long[] {1L, 2L, 3L}, new long[] {50L, 50L, -1L}, 400, -60, false);
        negLastStepBg.mUnknownDistance = true;
        final ParallaxContracts.StripState st = new ParallaxContracts.StripState();
        st.mScene = 0;
        st.mStart = 10L;
        final Config measureCfg =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_STRIP,
                                ParallaxProjectionEngine.ALIGNMENT_CENTER,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_MEASURE,
                                ParallaxProjectionEngine.SEAM_WRAP,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                null,
                                null);
        assertFalse(ParallaxStripBounder.boundStrip(st, negLastStepBg, measureCfg));
    }

    private static Config stripConfig(final SceneMapping mapping) {
        return new Config()
                .set(
                        ParallaxProjectionEngine.PRESENTATION_STRIP,
                        ParallaxProjectionEngine.ALIGNMENT_CENTER,
                        ParallaxProjectionEngine.EDGES_CONTENT,
                        ParallaxProjectionEngine.GRAVITY_CENTER,
                        ParallaxProjectionEngine.FALLBACK_LOCAL,
                        ParallaxProjectionEngine.SEAM_WRAP,
                        ParallaxProjectionEngine.INTERIOR_PAN,
                        ParallaxProjectionEngine.CURVE_LINEAR,
                        0.5,
                        mapping,
                        mapping);
    }

    private static final class StubPlane implements Plane {
        private final long[] mKeys;
        final long[] mExtents;
        private final int mViewport;
        private final int mSpacing;
        private final boolean mCircular;
        long mGeneration;
        boolean mUnknownDistance;
        int mBumpOnExtentRead = -1;

        StubPlane(
                final long[] keys,
                final long[] extents,
                final int viewport,
                final int spacing,
                final boolean circular) {
            mKeys = keys;
            mExtents = extents;
            mViewport = viewport;
            mSpacing = spacing;
            mCircular = circular;
        }

        @Override
        public int count() {
            return mKeys.length;
        }

        @Override
        public int viewport() {
            return mViewport;
        }

        @Override
        public int spacing() {
            return mSpacing;
        }

        @Override
        public boolean circular() {
            return mCircular;
        }

        @Override
        public long generation() {
            return mGeneration;
        }

        @Override
        public long key(final int cell) {
            return mKeys[cell];
        }

        @Override
        public long extent(final int cell) {
            if (cell == mBumpOnExtentRead) {
                mGeneration++;
            }
            return mExtents[cell];
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            if (mUnknownDistance && !traverse) {
                return ParallaxProjectionEngine.UNKNOWN;
            }
            long sum = 0L;
            for (int i = first; i < last; i++) {
                if (mExtents[i] < 0L) {
                    return ParallaxProjectionEngine.UNKNOWN;
                }
                sum += mExtents[i] + mSpacing;
            }
            return sum;
        }
    }
}
