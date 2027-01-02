// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import mobi.parchment.engine.ParallaxProjectionEngine.Config;
import mobi.parchment.engine.ParallaxProjectionEngine.Plane;
import mobi.parchment.engine.ParallaxProjectionEngine.SceneMapping;
import mobi.parchment.engine.ParallaxProjectionEngine.StripPlane;
import org.junit.Test;

/** Pure-JVM tests for ParallaxProjectionEngine, StripPlane, mappings, bounder, and resolver. */
public final class ParallaxEngineProjectionTest {

    @Test
    public void stripPlaneValidationFindSceneAtAndResolveStripOffset() {
        assertIllegalArg(() -> new StripPlane(500, 0, new long[] {1L}, new int[] {100, 200}));
        assertIllegalArg(() -> new StripPlane(500, 0, new long[] {1L}, new int[] {0}));
        assertIllegalArg(() -> new StripPlane(500, 0, new long[] {1L}, new int[] {-10}));

        final StripPlane empty = new StripPlane(500, 0, new long[0], new int[0]);
        assertEquals(0L, empty.totalExtent());
        assertEquals(0L, empty.maximumScroll());
        assertEquals(-1, empty.findSceneAt(0L));

        final StripPlane fg =
                new StripPlane(500, 10, new long[] {1L, 2L, 3L}, new int[] {400, 600, 500});
        assertEquals(1520L, fg.totalExtent());
        assertEquals(1020L, fg.maximumScroll());
        assertEquals(0L, fg.startOf(0));
        assertEquals(410L, fg.startOf(1));
        assertEquals(1020L, fg.startOf(2));
        assertEquals(0, fg.findSceneAt(-50L));
        assertEquals(0, fg.findSceneAt(0L));
        assertEquals(0, fg.findSceneAt(409L));
        assertEquals(1, fg.findSceneAt(410L));
        assertEquals(2, fg.findSceneAt(5000L));
        assertFalse(fg.hasCustomAlignment());
        assertEquals(0L, fg.customAlignedStart(500, 400L));
        assertEquals(
                ParallaxProjectionEngine.SNAP_END,
                fg.boundAlignment(ParallaxProjectionEngine.SNAP_END));
        assertTrue(fg.boundsToContent());

        final StripPlane bg =
                new StripPlane(500, 0, new long[] {10L, 20L, 30L}, new int[] {700, 800, 700});
        final Config cfg = new Config();
        assertNull(cfg.resolveSceneMapping(fg, bg, 0L, 0L));

        final ParallaxProjectionEngine engine = new ParallaxProjectionEngine();
        assertFalse(engine.resolveStripOffset(empty, 0L, bg, cfg, false));
        assertTrue(engine.resolveStripOffset(fg, -100L, bg, cfg, false));
        assertTrue(engine.resolveStripOffset(fg, 99_999L, bg, cfg, false));
        assertEquals(2, engine.foregroundFirstCell());
        assertEquals(2, engine.foregroundLastCell());
        engine.clear();
        assertEquals(-1, engine.foregroundFirstCell());
        assertEquals(-1, engine.foregroundLastCell());
    }

    @Test
    public void sceneMappingsValidationEqualityAndConcurrentGenerationHandling() {
        assertIllegalArg(() -> ParallaxProjectionEngine.mapByPosition(new int[] {0, -2}));
        assertIllegalArg(
                () -> ParallaxProjectionEngine.mapByKeys(new long[] {1L}, new long[] {10L, 20L}));
        assertIllegalArg(() ->
                ParallaxProjectionEngine.mapByKeys(new long[] {1L, 1L}, new long[] {10L, 20L}));

        final SceneMapping posA = ParallaxProjectionEngine.mapByPosition(new int[] {0, 5, -1});
        final SceneMapping posB = ParallaxProjectionEngine.mapByPosition(new int[] {0, 1, -1});
        assertEquals(posA, posA);
        assertNotEquals(posA, posB);
        assertNotEquals(posA, "other");
        assertFalse(posA.usesKeys());

        final StripPlane fg3 =
                new StripPlane(400, 0, new long[] {1L, 2L, 3L}, new int[] {400, 400, 400});
        final StripPlane fg2 = new StripPlane(400, 0, new long[] {1L, 2L}, new int[] {400, 400});
        final StripPlane bg2 = new StripPlane(400, 0, new long[] {10L, 20L}, new int[] {400, 400});
        final int[] resolved3 = posA.resolve(fg3, bg2, 0L, 0L);
        assertNotNull(resolved3);
        assertEquals(0, resolved3[0]);
        assertEquals(-1, resolved3[1]); // target 5 >= bgCount(2) -> -1
        assertEquals(-1, resolved3[2]);
        final int[] resolvedMismatch = posA.resolve(fg2, bg2, 0L, 0L);
        assertNotNull(resolvedMismatch);
        assertEquals(-1, resolvedMismatch[0]);

        final SceneMapping keyA =
                ParallaxProjectionEngine.mapByKeys(new long[] {1L, 2L}, new long[] {10L, 20L});
        final SceneMapping keyB =
                ParallaxProjectionEngine.mapByKeys(new long[] {1L, 2L}, new long[] {20L, 10L});
        assertEquals(keyA, keyA);
        assertNotEquals(keyA, keyB);
        assertNotEquals(keyA, posA);
        assertTrue(keyA.usesKeys());

        // Duplicate background key throws IAE.
        final StripPlane dupBg =
                new StripPlane(400, 0, new long[] {10L, 10L}, new int[] {400, 400});
        assertIllegalArg(() -> keyA.resolve(fg2, dupBg, 0L, 0L));

        // Duplicate foreground key throws IAE.
        final StripPlane dupFg = new StripPlane(400, 0, new long[] {1L, 1L}, new int[] {400, 400});
        assertIllegalArg(() -> keyA.resolve(dupFg, bg2, 0L, 0L));

        // Concurrent generation bump during bg scan and fg scan returns null.
        final MutatingPlane bgMut =
                new MutatingPlane(new long[] {10L, 20L}, new long[] {400, 400}, 400, 0, false);
        bgMut.mBumpGenOnKeyRead = 0;
        assertNull(keyA.resolve(fg2, bgMut, 0L, 0L));

        final MutatingPlane fgMut =
                new MutatingPlane(new long[] {1L, 2L}, new long[] {400, 400}, 400, 0, false);
        fgMut.mBumpGenOnKeyRead = 0;
        assertNull(keyA.resolve(fgMut, bg2, 0L, 0L));

        final MutatingPlane bgMutLate =
                new MutatingPlane(new long[] {10L, 20L}, new long[] {400, 400}, 400, 0, false);
        final MutatingPlane fgSteady =
                new MutatingPlane(new long[] {1L, 2L}, new long[] {400, 400}, 400, 0, false);
        assertNull(keyA.resolve(fgSteady, bgMutLate, 0L, 99L));
        assertNull(keyA.resolve(fgSteady, bgMutLate, 99L, 0L));
    }

    @Test
    public void stripBounderExactProgressLargeLimbsAndFallbackMeasurementBranches() {
        final ParallaxStripBounder bounder = new ParallaxStripBounder();

        // linearProgress edge branches: travel==0, numerator==0, numerator==denominator,
        // 64-bit binary multiplication (numerator > Long.MAX_VALUE / travel), exact vs rounded.
        assertEquals(0L, bounder.linearProgress(5L, 10L, 0L));
        assertEquals(0.0, bounder.mSubpixel, 0.0);
        assertEquals(0L, bounder.linearProgress(0L, 10L, 50L));
        assertEquals(50L, bounder.linearProgress(10L, 10L, 50L));
        assertEquals(25L, bounder.linearProgress(1L, 2L, 50L));
        assertEquals(0.0, bounder.mSubpixel, 0.0);
        assertEquals(1L, bounder.linearProgress(2L, 3L, 1L));
        assertTrue(bounder.mSubpixel > 0.0);
        assertEquals(0L, bounder.linearProgress(1L, 3L, 1L));
        assertTrue(bounder.mSubpixel < 0.0);

        // Large values overflowing numerator * travel -> exercises binary shift-and-add path.
        final long bigNum = 1L << 40;
        final long bigDen = 1L << 41;
        final long bigTravel = (1L << 35) + 3L;
        final long halfTravel = bounder.linearProgress(bigNum, bigDen, bigTravel);
        assertEquals((bigTravel + 1L) / 2L, halfTravel);

        // fractionalProgress: complement true/false, smooth true/false, large span across limbs,
        // s > 0.5, s < -0.5, and |s| < 0.5.
        final long bigSpan = (1L << 44) + (1L << 22) + 17L;
        final long p1 = bounder.fractionalProgress(-100L, 300L, 0.25, true, bigSpan);
        assertTrue(p1 > 0L && p1 < bigSpan);
        final long p2 = bounder.fractionalProgress(-300L, 100L, -0.25, false, bigSpan);
        assertTrue(p2 > 0L && p2 < bigSpan);
        final long p3 = bounder.fractionalProgress(-10L, 10L, -0.4, false, 11L);
        assertTrue(p3 >= 0L && p3 <= 11L);

        // boundStrip: negative extent -> false, prefix UNKNOWN -> false, suffix UNKNOWN -> false.
        final Config localCfg =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_STRIP,
                                ParallaxProjectionEngine.ALIGNMENT_CENTER,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_START,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_WRAP,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                null,
                                null);
        final Config measureCfg =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_STRIP,
                                ParallaxProjectionEngine.ALIGNMENT_CENTER,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_END,
                                ParallaxProjectionEngine.FALLBACK_MEASURE,
                                ParallaxProjectionEngine.SEAM_WRAP,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                null,
                                null);

        final ParallaxContracts.StripState state = new ParallaxContracts.StripState();

        final MutatingPlane negExtBg =
                new MutatingPlane(new long[] {1L}, new long[] {-1L}, 400, 0, false);
        state.mScene = 0;
        state.mStart = 0L;
        assertFalse(ParallaxStripBounder.boundStrip(state, negExtBg, localCfg));

        // Negative spacing makes step <= 0 in boundedDistance & boundedSuffix -> hits
        // measuredEdgeDistance!
        final MutatingPlane overlapBg =
                new MutatingPlane(
                        new long[] {1L, 2L, 3L}, new long[] {50L, 50L, 50L}, 400, -60, false);
        overlapBg.mReturnUnknownOnNonTraverse = true;
        overlapBg.mMeasuredDistance = 40L;
        state.mScene = 1;
        state.mStart = 50L;
        state.mWrap = false;
        assertFalse(ParallaxStripBounder.boundStrip(state, overlapBg, localCfg));
        assertTrue(ParallaxStripBounder.boundStrip(state, overlapBg, measureCfg));

        // Suffix missing extent & unknown finalExtent when indexed distance exists.
        final MutatingPlane missingSuffixBg =
                new MutatingPlane(
                        new long[] {1L, 2L, 3L}, new long[] {100L, 100L, -1L}, 400, 0, false);
        missingSuffixBg.mReturnUnknownOnNonTraverse = true;
        state.mScene = 0;
        state.mStart = 50L;
        assertFalse(ParallaxStripBounder.boundStrip(state, missingSuffixBg, localCfg));

        // Indexed distance succeeds but last extent is negative.
        missingSuffixBg.mReturnUnknownOnNonTraverse = false;
        state.mScene = 0;
        state.mStart = 50L;
        assertFalse(ParallaxStripBounder.boundStrip(state, missingSuffixBg, localCfg));

        // Prefix negative extent during backward walk.
        final MutatingPlane missingPrefixBg =
                new MutatingPlane(new long[] {1L, 2L}, new long[] {-1L, 100L}, 400, 0, false);
        missingPrefixBg.mReturnUnknownOnNonTraverse = true;
        state.mScene = 1;
        state.mStart = 50L;
        assertFalse(ParallaxStripBounder.boundStrip(state, missingPrefixBg, localCfg));
    }

    @Test
    public void resolverKernelInvalidInputsEdgeConflictsAndHandoffEdgeCases() {
        final ParallaxProjectionEngine engine = new ParallaxProjectionEngine();
        final StripPlane fg =
                new StripPlane(400, 0, new long[] {1L, 2L, 3L}, new int[] {400, 400, 400});
        final StripPlane bg =
                new StripPlane(400, 0, new long[] {10L, 20L, 30L}, new int[] {400, 400, 400});
        final Config cfg = new Config();

        // peekTargetScene edge cases: backgroundCount <= 0, out of bounds non-wrap, unmapped wrap.
        assertEquals(-1, engine.peekTargetScene(0, 0));
        assertEquals(-1, engine.peekTargetScene(-1, 3));
        assertEquals(-1, engine.peekTargetScene(5, 3));
        assertEquals(1, engine.peekTargetScene(1, 3));

        // Invalid subpixel / start / bounds / viewport inputs return false cleanly.
        assertFalse(engine.resolve(fg, fg, 0, 0L, Double.NaN, 1, bg, bg, cfg, false));
        assertFalse(engine.resolve(fg, fg, 0, 0L, Double.POSITIVE_INFINITY, 1, bg, bg, cfg, false));
        assertFalse(engine.resolve(fg, fg, 0, 0L, 5e18, 1, bg, bg, cfg, false));
        assertFalse(engine.resolve(fg, fg, 0, Long.MAX_VALUE, 2.0, 1, bg, bg, cfg, false));
        assertFalse(engine.resolve(fg, fg, 0, Long.MIN_VALUE + 1L, -2.0, 1, bg, bg, cfg, false));
        assertFalse(engine.resolve(fg, fg, 0, Long.MIN_VALUE, 0.0, 1, bg, bg, cfg, false));
        assertFalse(engine.resolve(fg, fg, -1, 0L, 0.0, 1, bg, bg, cfg, false));
        assertFalse(engine.resolve(fg, fg, 3, 0L, 0.0, 1, bg, bg, cfg, false));

        final StripPlane empty = new StripPlane(400, 0, new long[0], new int[0]);
        assertFalse(engine.resolve(fg, fg, 0, 0L, 0.0, 1, empty, empty, cfg, false));
        final StripPlane zeroVp = new StripPlane(0, 0, new long[] {1L}, new int[] {400});
        assertFalse(engine.resolve(zeroVp, zeroVp, 0, 0L, 0.0, 1, bg, bg, cfg, false));
        assertFalse(engine.resolve(fg, fg, 0, 0L, 0.0, 1, zeroVp, zeroVp, cfg, false));

        // peekTargetScene when config has mapping that failed to resolve (empty targets / null).
        final SceneMapping emptyPos = ParallaxProjectionEngine.mapByPosition(new int[0]);
        final Config mappedCfg =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_STRIP,
                                ParallaxProjectionEngine.ALIGNMENT_SNAP,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_WRAP,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                emptyPos,
                                emptyPos);
        assertFalse(engine.resolve(empty, empty, 0, 0L, 0.0, 1, bg, bg, mappedCfg, false));
        assertEquals(-1, engine.peekTargetScene(0, 3));

        // Unknown foreground/background extents & distances cause resolve to return false cleanly.
        final MutatingPlane unknownFg =
                new MutatingPlane(new long[] {1L, 2L}, new long[] {400L, -1L}, 400, 0, false);
        final MutatingPlane okBg =
                new MutatingPlane(new long[] {10L, 20L}, new long[] {400L, 400L}, 400, 0, false);
        assertFalse(engine.resolve(unknownFg, unknownFg, 1, 0L, 0.0, 1, okBg, okBg, cfg, false));
        // Neighbor chapter fails (cell 0 needs cell 1 whose extent is -1).
        assertFalse(engine.resolve(unknownFg, unknownFg, 0, -50L, 0.0, 1, okBg, okBg, cfg, false));

        // EDGES_ENDS_TOGETHER with unknown endpoint distance returns false.
        final MutatingPlane noEndpointDist =
                new MutatingPlane(
                        new long[] {1L, 2L, 3L}, new long[] {400L, 400L, 400L}, 400, 0, false);
        noEndpointDist.mReturnUnknownOnNonTraverse = true;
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
        assertFalse(
                engine.resolve(
                        noEndpointDist, noEndpointDist, 1, 0L, 0.0, 1, bg, bg, endsCfg, false));

        // Isolated handoffScene & handoffDistancePx: non-isolated -> -1 / +Inf,
        // isolated with valid next chapter, isolated with stale generation, circular SEAM_HOLD.
        assertTrue(engine.resolve(fg, fg, 1, 0L, 0.0, 1, bg, bg, cfg, false));
        assertEquals(-1, engine.handoffScene(1));
        assertEquals(Double.POSITIVE_INFINITY, engine.handoffDistancePx(1), 0.0);

        final MutatingPlane circFg =
                new MutatingPlane(new long[] {1L, 2L}, new long[] {600L, 600L}, 400, 0, true);
        final MutatingPlane circBg =
                new MutatingPlane(new long[] {10L, 20L}, new long[] {600L, 600L}, 400, 0, true);
        final Config holdIsoCfg =
                new Config()
                        .set(
                                ParallaxProjectionEngine.PRESENTATION_ONE_SCENE,
                                ParallaxProjectionEngine.ALIGNMENT_START,
                                ParallaxProjectionEngine.EDGES_CONTENT,
                                ParallaxProjectionEngine.GRAVITY_CENTER,
                                ParallaxProjectionEngine.FALLBACK_LOCAL,
                                ParallaxProjectionEngine.SEAM_HOLD,
                                ParallaxProjectionEngine.INTERIOR_PAN,
                                ParallaxProjectionEngine.CURVE_LINEAR,
                                0.5,
                                null,
                                null);
        assertTrue(
                engine.resolve(
                        circFg, circFg, 1, -100L, 0.0, 1, circBg, circBg, holdIsoCfg, false));
        assertEquals(0, engine.handoffScene(1));
        assertEquals(0, engine.handoffScene(-1));
        assertTrue(Double.isFinite(engine.handoffDistancePx(1)));
        assertTrue(Double.isFinite(engine.handoffDistancePx(-1)));

        // Stale background generation disables handoff lookup safely.
        circBg.mGeneration = 2L;
        assertEquals(-1, engine.handoffScene(1));
        assertEquals(Double.POSITIVE_INFINITY, engine.handoffDistancePx(1), 0.0);

        // Coincident isolated landmarks with different targets throw conflict
        // IllegalArgumentException.
        final MutatingPlane coincidentFg =
                new MutatingPlane(new long[] {1L, 2L}, new long[] {200L, 200L}, 400, -200, false);
        assertIllegalArg(() ->
                engine.resolve(
                        coincidentFg, coincidentFg, 0, 0L, 0.0, 1, okBg, okBg, holdIsoCfg, false));
    }

    private static final class MutatingPlane implements Plane {
        private final long[] mKeys;
        private final long[] mExtents;
        private final int mViewport;
        private final int mSpacing;
        private final boolean mCircular;
        long mGeneration;
        int mBumpGenOnKeyRead = -1;
        boolean mReturnUnknownOnNonTraverse;
        long mMeasuredDistance = ParallaxProjectionEngine.UNKNOWN;

        MutatingPlane(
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
            if (cell == mBumpGenOnKeyRead) {
                mGeneration++;
            }
            return mKeys[cell];
        }

        @Override
        public long extent(final int cell) {
            return mExtents[cell];
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            if (mReturnUnknownOnNonTraverse && !traverse) {
                return ParallaxProjectionEngine.UNKNOWN;
            }
            if (traverse && mMeasuredDistance != ParallaxProjectionEngine.UNKNOWN) {
                return mMeasuredDistance;
            }
            long total = 0L;
            for (int i = first; i < last; i++) {
                if (mExtents[i] < 0L) {
                    return ParallaxProjectionEngine.UNKNOWN;
                }
                total += mExtents[i] + mSpacing;
            }
            return total;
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
