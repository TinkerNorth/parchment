// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import org.junit.Test;

public final class ParallaxProjectionSubpixelTest {
    private static final MathContext ORACLE = new MathContext(64, RoundingMode.HALF_EVEN);
    private static final double TOLERANCE = 1e-12;
    private static final long POSITIVE_ZERO_BITS = Double.doubleToRawLongBits(0.0);
    private static final long NEGATIVE_ZERO_BITS = Double.doubleToRawLongBits(-0.0);

    private final ParallaxProjection mProjection = new ParallaxProjection();

    @Test
    public void linearSubpixelMatchesBigDecimalOracleAndSignConventionAcrossNormalSpans() {
        final Plane unitFront = new Plane(3, 0, 3, 3);
        final Plane unitBack = new Plane(1, 0, 1, 1);
        final ParallaxOptions startGutters =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .build();

        assertTrue(resolve(unitFront, unitBack, 0, 0, startGutters, false));
        assertEquals(0, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertPositiveZero(mProjection.mSubpixel);

        assertTrue(resolve(unitFront, unitBack, 1, 0, startGutters, false));
        assertEquals(0, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertEquals(-1.0 / 3.0, mProjection.mSubpixel, 1e-15);

        assertTrue(resolve(unitFront, unitBack, 2, 0, startGutters, false));
        assertEquals(1, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertEquals(1.0 / 3.0, mProjection.mSubpixel, 1e-15);
        assertEquals(
                2.0 / 3.0,
                unitBack.start(mProjection.mScene) - (mProjection.mStart + mProjection.mSubpixel),
                1e-15);

        final Plane halfFront = new Plane(6, 0, 6, 6);
        final Plane halfBack = new Plane(3, 0, 3, 3);
        assertTrue(resolve(halfFront, halfBack, 1, 0, startGutters, false));
        assertEquals(0, mProjection.mScene);
        assertEquals(-1L, mProjection.mStart);
        assertEquals(0.5, mProjection.mSubpixel, 0.0);

        final Plane gallery = new Plane(300, 20, 300, 180, 540, 240, 300);
        final Plane art = new Plane(300, 20, 300, 600, 120, 480, 300);
        final long[] positions = {0, 260, 520, 760, 1050, 1340};
        final long[] scrolls = {0, 470, 850, 850, 1170, 1580};
        for (int direction = -1; direction <= 1; direction += 2) {
            for (int i = 0; i <= 1340; i++) {
                final int q = direction < 0 ? 1340 - i : i;
                final int anchor = anchorFor(gallery, q);
                assertTrue(resolve(gallery, art, q, anchor, ParallaxOptions.DEFAULT, false));
                assertValidSubpixel(mProjection.mSubpixel);
                int segment = 0;
                while (segment < positions.length - 2 && q > positions[segment + 1]) segment++;
                final BigDecimal expected =
                        oracleLinear(
                                BigDecimal.valueOf(q - positions[segment]),
                                positions[segment + 1] - positions[segment],
                                scrolls[segment],
                                scrolls[segment + 1] - scrolls[segment]);
                assertMatchesOracle("Linear at q=" + q, art, expected);
            }
        }
    }

    @Test
    public void smoothstepSubpixelMatchesBigDecimalOracleAcrossNormalSpans() {
        final int[] frontSizes = {7, 80, 1000, 100_000};
        final int[] backSizes = {3, 60, 777, 137_513};
        for (int index = 0; index < frontSizes.length; index++) {
            final int frontSize = frontSizes[index];
            final int backSize = backSizes[index];
            final Plane front = new Plane(frontSize, 0, frontSize, frontSize);
            final Plane back = new Plane(backSize, 0, backSize, backSize);
            final ParallaxOptions options =
                    new ParallaxOptions.Builder()
                            .alignment(ParallaxOptions.Alignment.START)
                            .curve(ParallaxOptions.Curve.SMOOTHSTEP)
                            .edges(ParallaxOptions.Edges.GUTTERS)
                            .build();
            final int step = Math.max(1, frontSize / 97);
            for (int q = 0; q <= frontSize; q += step) {
                assertTrue(resolve(front, back, q, 0, options, false));
                assertValidSubpixel(mProjection.mSubpixel);
                final BigDecimal expected =
                        oracleSmoothstep(BigDecimal.valueOf(q), frontSize, 0L, backSize);
                assertMatchesOracle("Smoothstep span=" + backSize + " q=" + q, back, expected);
            }
        }
    }

    @Test
    public void hugeSparseSpansBeyondDoublePrecisionMatchBigDecimalOracleForLinearAndSmoothstep() {
        final int width = 1_000_000_000;
        final Plane front = new Plane(width, 0, width, width);
        final WidePlane back = new WidePlane();
        final int last = back.count() - 1;
        final long span = back.distance(0, last, false);
        assertTrue(span > (1L << 61));
        final ParallaxSceneMap map = ParallaxSceneMap.byPosition(new int[] {0, last});
        final long[] queries = {
            1L,
            2L,
            3L,
            17L,
            200_000_001L,
            333_333_333L,
            499_999_999L,
            500_000_000L,
            500_000_001L,
            666_666_667L,
            799_999_999L,
            width - 17L,
            width - 3L,
            width - 2L,
            width - 1L
        };
        for (final ParallaxOptions.Curve curve : ParallaxOptions.Curve.values()) {
            final ParallaxOptions options =
                    new ParallaxOptions.Builder()
                            .sceneMap(map)
                            .alignment(ParallaxOptions.Alignment.START)
                            .curve(curve)
                            .build();
            int nonZeroResiduals = 0;
            for (final long q : queries) {
                assertTrue(
                        mProjection.resolve(
                                front, 0, -q, SnapPosition.start, back, options, false));
                assertValidSubpixel(mProjection.mSubpixel);
                if (mProjection.mSubpixel != 0.0) nonZeroResiduals++;
                final BigDecimal expected =
                        curve == ParallaxOptions.Curve.LINEAR
                                ? oracleLinear(BigDecimal.valueOf(q), width, 0L, span)
                                : oracleSmoothstep(BigDecimal.valueOf(q), width, 0L, span);
                final BigDecimal observed =
                        BigDecimal.valueOf(back.distance(0, mProjection.mScene, false))
                                .subtract(BigDecimal.valueOf(mProjection.mStart))
                                .subtract(new BigDecimal(mProjection.mSubpixel));
                final double error = observed.subtract(expected).abs().doubleValue();
                assertTrue(curve + " wide span error " + error + " at q=" + q, error < TOLERANCE);
            }
            assertTrue("Expected non-zero subpixel residuals for " + curve, nonZeroResiduals > 0);
        }
    }

    @Test
    public void subpixelIsPositiveZeroOnHoldIsolatedReducedMotionUnderfillAndClampedEdges() {
        final Plane front = new Plane(100, 0, 100, 100);
        final Plane back = new Plane(100, 0, 100, 100);
        final ParallaxOptions startGutters =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .build();

        assertTrue(
                mProjection.resolve(
                        front, 0, -10, -0.3, SnapPosition.start, back, startGutters, false));
        assertTrue(mProjection.mSubpixel != 0.0);

        mProjection.clear();
        assertPositiveZero(mProjection.mSubpixel);

        assertTrue(
                mProjection.resolve(
                        front, 0, -10, -0.3, SnapPosition.start, back, startGutters, false));
        assertFalse(
                mProjection.resolve(
                        front, 0, -10, Double.NaN, SnapPosition.start, back, startGutters, false));
        assertPositiveZero(mProjection.mSubpixel);

        assertFalse(
                mProjection.resolve(
                        front,
                        0,
                        -10,
                        Double.POSITIVE_INFINITY,
                        SnapPosition.start,
                        back,
                        startGutters,
                        false));
        assertPositiveZero(mProjection.mSubpixel);

        assertTrue(
                mProjection.resolve(
                        front, 0, 10, 0.3, SnapPosition.start, back, startGutters, false));
        assertPositiveZero(mProjection.mSubpixel);

        assertTrue(
                mProjection.resolve(
                        front, 1, -10, -0.3, SnapPosition.start, back, startGutters, false));
        assertPositiveZero(mProjection.mSubpixel);

        final ParallaxOptions oneScene =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build();
        assertTrue(
                mProjection.resolve(
                        front, 0, -33, -0.25, SnapPosition.center, back, oneScene, false));
        assertPositiveZero(mProjection.mSubpixel);

        final Plane tallFront = new Plane(100, 0, 300);
        final Plane tallBack = new Plane(100, 0, 500);
        assertTrue(
                mProjection.resolve(
                        tallFront,
                        0,
                        -37,
                        -0.4,
                        SnapPosition.center,
                        tallBack,
                        ParallaxOptions.DEFAULT,
                        true));
        assertPositiveZero(mProjection.mSubpixel);

        final Plane shortBack = new Plane(120, 10, 30, 21);
        for (final ParallaxOptions.Gravity gravity : ParallaxOptions.Gravity.values()) {
            final ParallaxOptions underfill =
                    new ParallaxOptions.Builder().underfill(gravity).build();
            assertTrue(
                    mProjection.resolve(
                            front,
                            0,
                            -33,
                            -0.25,
                            SnapPosition.center,
                            shortBack,
                            underfill,
                            false));
            assertPositiveZero(mProjection.mSubpixel);
        }

        final Plane leadingGutterBack = new Plane(100, 0, 60, 140);
        final ParallaxOptions centerGutters =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .build();
        final ParallaxOptions centerContent =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .edges(ParallaxOptions.Edges.CONTENT)
                        .build();

        assertTrue(
                mProjection.resolve(
                        front,
                        0,
                        -20,
                        0.3,
                        SnapPosition.center,
                        leadingGutterBack,
                        centerGutters,
                        false));
        assertEquals(0, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertEquals(0.3, mProjection.mSubpixel, 1e-12);

        assertTrue(
                mProjection.resolve(
                        front,
                        0,
                        -20,
                        0.3,
                        SnapPosition.center,
                        leadingGutterBack,
                        centerContent,
                        false));
        assertEquals(0, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertPositiveZero(mProjection.mSubpixel);

        final Plane trailingGutterBack = new Plane(100, 0, 140, 60);
        assertTrue(
                mProjection.resolve(
                        front,
                        0,
                        -80,
                        -0.3,
                        SnapPosition.center,
                        trailingGutterBack,
                        centerGutters,
                        false));
        assertEquals(1, mProjection.mScene);
        assertEquals(40L, mProjection.mStart);
        assertEquals(-0.3, mProjection.mSubpixel, 1e-12);

        assertTrue(
                mProjection.resolve(
                        front,
                        0,
                        -80,
                        -0.3,
                        SnapPosition.center,
                        trailingGutterBack,
                        centerContent,
                        false));
        assertEquals(1, mProjection.mScene);
        assertEquals(40L, mProjection.mStart);
        assertPositiveZero(mProjection.mSubpixel);
    }

    @Test
    public void continuousForegroundSubpixelIsSmoothAndMonotonicAcrossIntegerCrossings() {
        final Plane front = new Plane(100, 0, 100, 100, 100);
        final Plane back = new Plane(100, 0, 173, 89, 211);
        final ParallaxOptions linearGutters =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .curve(ParallaxOptions.Curve.LINEAR)
                        .build();
        final ParallaxOptions smoothGutters =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .curve(ParallaxOptions.Curve.SMOOTHSTEP)
                        .build();

        assertTrue(
                mProjection.resolve(
                        front, 0, -10, -0.49, SnapPosition.start, back, linearGutters, false));
        final double poseBefore =
                back.start(mProjection.mScene) - (mProjection.mStart + mProjection.mSubpixel);
        assertTrue(
                mProjection.resolve(
                        front, 0, -11, 0.49, SnapPosition.start, back, linearGutters, false));
        final double poseAfter =
                back.start(mProjection.mScene) - (mProjection.mStart + mProjection.mSubpixel);
        assertEquals(0.02 * (173.0 / 100.0), poseAfter - poseBefore, 1e-11);

        assertTrue(
                mProjection.resolve(
                        front, 0, -10, -0.5, SnapPosition.start, back, linearGutters, false));
        final int halfSceneA = mProjection.mScene;
        final long halfStartA = mProjection.mStart;
        final double halfSubA = mProjection.mSubpixel;
        assertTrue(
                mProjection.resolve(
                        front, 0, -11, 0.5, SnapPosition.start, back, linearGutters, false));
        assertEquals(halfSceneA, mProjection.mScene);
        assertEquals(halfStartA, mProjection.mStart);
        assertEquals(halfSubA, mProjection.mSubpixel, 0.0);

        assertTrue(
                mProjection.resolve(
                        front, 0, -10, -1.3, SnapPosition.start, back, linearGutters, false));
        final long normStart = mProjection.mStart;
        final double normSub = mProjection.mSubpixel;
        assertTrue(
                mProjection.resolve(
                        front, 0, -11, -0.3, SnapPosition.start, back, linearGutters, false));
        assertEquals(normStart, mProjection.mStart);
        assertEquals(normSub, mProjection.mSubpixel, 1e-12);

        for (final ParallaxOptions options : new ParallaxOptions[] {linearGutters, smoothGutters}) {
            BigDecimal previousPose = null;
            for (int step = -5; step <= 2005; step += 7) {
                final double q = step / 10.0;
                final long qRounded = Math.round(q);
                final double subpixel = qRounded - q;
                assertTrue(
                        mProjection.resolve(
                                front,
                                0,
                                -qRounded,
                                subpixel,
                                SnapPosition.start,
                                back,
                                options,
                                false));
                assertValidSubpixel(mProjection.mSubpixel);
                final BigDecimal exactQ =
                        BigDecimal.valueOf(qRounded).subtract(new BigDecimal(subpixel));
                final BigDecimal expected = expectedThreeSceneStart(exactQ, options.mCurve);
                assertMatchesOracle("Continuous q=" + q, back, expected);
                final BigDecimal observed =
                        BigDecimal.valueOf(back.start(mProjection.mScene))
                                .subtract(BigDecimal.valueOf(mProjection.mStart))
                                .subtract(new BigDecimal(mProjection.mSubpixel));
                if (previousPose != null) {
                    assertTrue("Non-monotonic at q=" + q, observed.compareTo(previousPose) >= 0);
                }
                previousPose = observed;

                if (q >= 99.0 && q <= 101.0) {
                    final long anchorStart = front.start(1) - qRounded;
                    assertTrue(
                            mProjection.resolve(
                                    front,
                                    1,
                                    anchorStart,
                                    subpixel,
                                    SnapPosition.start,
                                    back,
                                    options,
                                    false));
                    assertMatchesOracle("Anchor 1 continuous q=" + q, back, expected);
                }
            }
        }
    }

    @Test
    public void continuousForegroundSubpixelHandlesEndsTogetherAndCircularSeam() {
        final Plane front = new Plane(100, 0, 40, 160, 40);
        final Plane back = new Plane(100, 0, 120, 200, 120);
        final ParallaxOptions endsTogether =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER).build();

        assertTrue(
                mProjection.resolve(
                        front, 0, 0, 0.25, SnapPosition.center, back, endsTogether, false));
        assertEquals(0, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertPositiveZero(mProjection.mSubpixel);

        assertTrue(
                mProjection.resolve(
                        front, 0, 0, -0.25, SnapPosition.center, back, endsTogether, false));
        assertValidSubpixel(mProjection.mSubpixel);
        final BigDecimal expectedAfterStart = oracleLinear(new BigDecimal("0.25"), 40L, 0L, 120L);
        assertMatchesOracle("Ends together past start", back, expectedAfterStart);

        assertTrue(
                mProjection.resolve(
                        front, 2, 60, 0.25, SnapPosition.center, back, endsTogether, false));
        assertValidSubpixel(mProjection.mSubpixel);
        final BigDecimal expectedBeforeEnd = oracleLinear(new BigDecimal("39.75"), 40L, 220L, 120L);
        assertMatchesOracle("Ends together before end", back, expectedBeforeEnd);

        assertTrue(
                mProjection.resolve(
                        front, 2, 60, -0.25, SnapPosition.center, back, endsTogether, false));
        assertEquals(2, mProjection.mScene);
        assertEquals(-20L, mProjection.mStart);
        assertPositiveZero(mProjection.mSubpixel);

        final Plane circularFront = new Plane(100, 20, 100, 100, 40);
        final Plane circularBack = new Plane(100, 30, 180, 150, 60);
        circularFront.mCircular = true;
        final double seamStart = 210.0;
        final double seamSpan = 90.0;
        final double backStart = 370.0;
        final double backSpan = 150.0;
        for (int step = 0; step < 18; step++) {
            final double q = seamStart + step * 5.0 + 0.3;
            final long qRounded = Math.round(q);
            final double subpixel = qRounded - q;
            assertTrue(
                    mProjection.resolve(
                            circularFront,
                            2,
                            circularFront.start(2) - qRounded,
                            subpixel,
                            SnapPosition.center,
                            circularBack,
                            ParallaxOptions.DEFAULT,
                            false));
            assertTrue(mProjection.mWrap);
            assertValidSubpixel(mProjection.mSubpixel);
            final double expectedPose = backStart + ((q - seamStart) / seamSpan) * backSpan;
            final double observedPose =
                    circularBack.start(mProjection.mScene)
                            - (mProjection.mStart + mProjection.mSubpixel);
            final double period = circularBack.start(2) + 60.0 + 30.0;
            final double diff = Math.abs(Math.IEEEremainder(observedPose - expectedPose, period));
            assertTrue("Circular seam error " + diff + " at q=" + q, diff < TOLERANCE);
        }
    }

    @Test
    public void sevenArgResolveMatchesZeroSubpixelOverloadBitForBit() {
        final Plane front = new Plane(300, 20, 300, 180, 540, 240, 300);
        final Plane back = new Plane(300, 20, 300, 600, 120, 480, 300);
        final ParallaxProjection second = new ParallaxProjection();
        for (final ParallaxOptions.Curve curve : ParallaxOptions.Curve.values()) {
            final ParallaxOptions options = new ParallaxOptions.Builder().curve(curve).build();
            for (int q = 0; q <= 1340; q += 13) {
                final int anchor = anchorFor(front, q);
                final long start = front.start(anchor) - q;
                assertTrue(
                        mProjection.resolve(
                                front, anchor, start, SnapPosition.center, back, options, false));
                assertTrue(
                        second.resolve(
                                front,
                                anchor,
                                start,
                                0.0,
                                SnapPosition.center,
                                back,
                                options,
                                false));
                assertEquals(mProjection.mScene, second.mScene);
                assertEquals(mProjection.mStart, second.mStart);
                assertEquals(
                        Double.doubleToRawLongBits(mProjection.mSubpixel),
                        Double.doubleToRawLongBits(second.mSubpixel));
            }
        }
    }

    @Test
    public void nonFiniteOverflowAndNegativeZeroForegroundSubpixelAreHandledSafely() {
        final Plane front = new Plane(100, 0, 100, 100);
        final Plane back = new Plane(100, 0, 100, 100);
        final ParallaxOptions options =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .build();

        assertTrue(
                mProjection.resolve(front, 0, -10, -0.0, SnapPosition.start, back, options, false));
        assertEquals(0, mProjection.mScene);
        assertEquals(-10L, mProjection.mStart);
        assertPositiveZero(mProjection.mSubpixel);

        assertTrue(
                mProjection.resolve(front, 0, -10, -0.3, SnapPosition.start, back, options, false));
        assertTrue(mProjection.mSubpixel != 0.0);

        final double[] rejectedSubpixels = {
            Double.NEGATIVE_INFINITY, 1e20, -1e20, 4611686018427387904.0, -4611686018427387904.0
        };
        for (final double invalid : rejectedSubpixels) {
            assertFalse(
                    mProjection.resolve(
                            front, 0, -10, invalid, SnapPosition.start, back, options, false));
            assertPositiveZero(mProjection.mSubpixel);
        }

        assertFalse(
                mProjection.resolve(
                        front,
                        0,
                        Long.MAX_VALUE - 5L,
                        10.25,
                        SnapPosition.start,
                        back,
                        options,
                        false));
        assertPositiveZero(mProjection.mSubpixel);

        assertFalse(
                mProjection.resolve(
                        front,
                        0,
                        Long.MIN_VALUE + 5L,
                        -10.25,
                        SnapPosition.start,
                        back,
                        options,
                        false));
        assertPositiveZero(mProjection.mSubpixel);

        assertFalse(
                mProjection.resolve(
                        front,
                        0,
                        Long.MIN_VALUE + 5L,
                        -5.0,
                        SnapPosition.start,
                        back,
                        options,
                        false));
        assertPositiveZero(mProjection.mSubpixel);

        assertFalse(
                mProjection.resolve(
                        front, 0, Long.MIN_VALUE, 0.0, SnapPosition.start, back, options, false));
        assertPositiveZero(mProjection.mSubpixel);
    }

    @Test
    public void zeroSpanWithNonZeroForegroundSubpixelProducesPositiveZeroResidual() {
        final Plane front = new Plane(100, 0, 300);
        final Plane back = new Plane(100, 0, 100);
        for (final ParallaxOptions.Curve curve : ParallaxOptions.Curve.values()) {
            final ParallaxOptions options = new ParallaxOptions.Builder().curve(curve).build();
            assertTrue(
                    mProjection.resolve(
                            front, 0, -37, -0.3, SnapPosition.center, back, options, false));
            assertEquals(0, mProjection.mScene);
            assertEquals(0L, mProjection.mStart);
            assertPositiveZero(mProjection.mSubpixel);

            assertTrue(
                    mProjection.resolve(
                            front, 0, -142, 0.25, SnapPosition.center, back, options, false));
            assertEquals(0, mProjection.mScene);
            assertEquals(0L, mProjection.mStart);
            assertPositiveZero(mProjection.mSubpixel);
        }
    }

    @Test
    public void oneSceneAndCircularCutHandoffUseDoubleDoubleFractionPrecisionAtExactBoundary() {
        final Plane fifthFront = new Plane(5, 0, 5, 5);
        final Plane fifthBack = new Plane(5, 0, 5, 5);
        final ParallaxOptions oneSceneTenth =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .handoff(0.1)
                        .build();
        assertTrue(
                mProjection.resolve(
                        fifthFront,
                        0,
                        0,
                        -0.5,
                        SnapPosition.start,
                        fifthBack,
                        oneSceneTenth,
                        false));
        assertEquals(0, mProjection.mScene);
        assertPositiveZero(mProjection.mSubpixel);

        assertTrue(
                mProjection.resolve(
                        fifthFront,
                        0,
                        0,
                        -Math.nextUp(0.5),
                        SnapPosition.start,
                        fifthBack,
                        oneSceneTenth,
                        false));
        assertEquals(1, mProjection.mScene);
        assertPositiveZero(mProjection.mSubpixel);

        final Plane sixthFront = new Plane(3, 0, 3, 3);
        final Plane sixthBack = new Plane(3, 0, 3, 3);
        final ParallaxOptions oneSceneSixth =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .handoff(1.0 / 6.0)
                        .build();
        assertTrue(
                mProjection.resolve(
                        sixthFront,
                        0,
                        0,
                        -0.5,
                        SnapPosition.start,
                        sixthBack,
                        oneSceneSixth,
                        false));
        assertEquals(1, mProjection.mScene);
        assertPositiveZero(mProjection.mSubpixel);

        final ParallaxOptions oneSceneAboveSixth =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .handoff(Math.nextUp(1.0 / 6.0))
                        .build();
        assertTrue(
                mProjection.resolve(
                        sixthFront,
                        0,
                        0,
                        -0.5,
                        SnapPosition.start,
                        sixthBack,
                        oneSceneAboveSixth,
                        false));
        assertEquals(0, mProjection.mScene);
        assertPositiveZero(mProjection.mSubpixel);

        fifthFront.mCircular = true;
        final ParallaxOptions cutTenth =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .seam(ParallaxOptions.Seam.CUT)
                        .handoff(0.1)
                        .build();
        assertTrue(
                mProjection.resolve(
                        fifthFront, 1, 0, -0.5, SnapPosition.start, fifthBack, cutTenth, false));
        assertEquals(1, mProjection.mScene);
        assertPositiveZero(mProjection.mSubpixel);

        sixthFront.mCircular = true;
        final ParallaxOptions cutSixth =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .seam(ParallaxOptions.Seam.CUT)
                        .handoff(1.0 / 6.0)
                        .build();
        assertTrue(
                mProjection.resolve(
                        sixthFront, 1, 0, -0.5, SnapPosition.start, sixthBack, cutSixth, false));
        assertEquals(0, mProjection.mScene);
        assertPositiveZero(mProjection.mSubpixel);
    }

    @Test
    public void unindexedBackgroundBoundStripClampsSubpixelAtEdgesAndPreservesInteriorSubpixel() {
        final Plane front = new Plane(100, 0, 100, 100, 100);
        final Plane leadingBack = new Plane(100, 0, 60, 140, 100);
        leadingBack.mIndexed = false;
        final ParallaxOptions centerGutters =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .build();
        final ParallaxOptions centerContent =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.CENTER)
                        .edges(ParallaxOptions.Edges.CONTENT)
                        .build();

        assertTrue(
                mProjection.resolve(
                        front,
                        0,
                        -20,
                        0.3,
                        SnapPosition.center,
                        leadingBack,
                        centerGutters,
                        false));
        assertEquals(0, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertEquals(0.3, mProjection.mSubpixel, 1e-12);

        assertTrue(
                mProjection.resolve(
                        front,
                        0,
                        -20,
                        0.3,
                        SnapPosition.center,
                        leadingBack,
                        centerContent,
                        false));
        assertEquals(0, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertPositiveZero(mProjection.mSubpixel);

        final Plane trailingBack = new Plane(100, 0, 100, 140, 60);
        trailingBack.mIndexed = false;
        assertTrue(
                mProjection.resolve(
                        front,
                        1,
                        -80,
                        -0.3,
                        SnapPosition.center,
                        trailingBack,
                        centerGutters,
                        false));
        assertEquals(2, mProjection.mScene);
        assertEquals(40L, mProjection.mStart);
        assertEquals(-0.3, mProjection.mSubpixel, 1e-12);

        assertTrue(
                mProjection.resolve(
                        front,
                        1,
                        -80,
                        -0.3,
                        SnapPosition.center,
                        trailingBack,
                        centerContent,
                        false));
        assertEquals(2, mProjection.mScene);
        assertEquals(40L, mProjection.mStart);
        assertPositiveZero(mProjection.mSubpixel);

        final Plane fourFront = new Plane(100, 0, 100, 100, 100, 100);
        final Plane fourBack = new Plane(100, 0, 100, 100, 100, 100);
        fourBack.mIndexed = false;
        final ParallaxOptions startContent =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .edges(ParallaxOptions.Edges.CONTENT)
                        .build();
        assertTrue(
                mProjection.resolve(
                        fourFront, 1, 0, 0.3, SnapPosition.start, fourBack, startContent, false));
        assertEquals(1, mProjection.mScene);
        assertEquals(0L, mProjection.mStart);
        assertEquals(0.3, mProjection.mSubpixel, 1e-12);
    }

    private BigDecimal expectedThreeSceneStart(
            final BigDecimal q, final ParallaxOptions.Curve curve) {
        if (q.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO;
        final BigDecimal hundred = BigDecimal.valueOf(100);
        final BigDecimal twoHundred = BigDecimal.valueOf(200);
        if (q.compareTo(hundred) <= 0) {
            return curve == ParallaxOptions.Curve.LINEAR
                    ? oracleLinear(q, 100L, 0L, 173L)
                    : oracleSmoothstep(q, 100L, 0L, 173L);
        }
        if (q.compareTo(twoHundred) <= 0) {
            final BigDecimal delta = q.subtract(hundred);
            return curve == ParallaxOptions.Curve.LINEAR
                    ? oracleLinear(delta, 100L, 173L, 89L)
                    : oracleSmoothstep(delta, 100L, 173L, 89L);
        }
        return BigDecimal.valueOf(262L);
    }

    private static BigDecimal oracleLinear(
            final BigDecimal numerator, final long denominator, final long base, final long span) {
        return BigDecimal.valueOf(base)
                .add(
                        numerator
                                .multiply(BigDecimal.valueOf(span), ORACLE)
                                .divide(BigDecimal.valueOf(denominator), ORACLE),
                        ORACLE);
    }

    private static BigDecimal oracleSmoothstep(
            final BigDecimal numerator, final long denominator, final long base, final long span) {
        final BigDecimal f = numerator.divide(BigDecimal.valueOf(denominator), ORACLE);
        final BigDecimal threeMinusTwoF =
                BigDecimal.valueOf(3).subtract(f.multiply(BigDecimal.valueOf(2), ORACLE), ORACLE);
        final BigDecimal t = f.multiply(f, ORACLE).multiply(threeMinusTwoF, ORACLE);
        return BigDecimal.valueOf(base).add(t.multiply(BigDecimal.valueOf(span), ORACLE), ORACLE);
    }

    private void assertMatchesOracle(
            final String label, final Plane back, final BigDecimal expected) {
        final BigDecimal observed =
                BigDecimal.valueOf(back.start(mProjection.mScene))
                        .subtract(BigDecimal.valueOf(mProjection.mStart))
                        .subtract(new BigDecimal(mProjection.mSubpixel));
        final double error = observed.subtract(expected).abs().doubleValue();
        assertTrue(label + " error " + error, error < TOLERANCE);
    }

    private static void assertValidSubpixel(final double value) {
        assertFalse("Subpixel must not be NaN", Double.isNaN(value));
        assertFalse("Subpixel must not be infinite", Double.isInfinite(value));
        assertTrue("Subpixel out of [-0.5, 0.5]: " + value, value >= -0.5 && value <= 0.5);
        assertFalse(
                "Subpixel must not be -0.0",
                Double.doubleToRawLongBits(value) == NEGATIVE_ZERO_BITS);
    }

    private static void assertPositiveZero(final double value) {
        assertEquals(POSITIVE_ZERO_BITS, Double.doubleToRawLongBits(value));
    }

    private static int anchorFor(final Plane plane, final long q) {
        int anchor = 0;
        while (anchor + 1 < plane.count() && plane.start(anchor + 1) <= q) anchor++;
        return anchor;
    }

    private boolean resolve(
            final Plane front,
            final Plane back,
            final long q,
            final int anchor,
            final ParallaxOptions options,
            final boolean reduced) {
        return mProjection.resolve(
                front,
                anchor,
                front.start(anchor) - q,
                SnapPosition.center,
                back,
                options,
                reduced);
    }

    private static final class WidePlane implements ParallaxProjection.ViewPlane {
        @Override
        public int count() {
            return Integer.MAX_VALUE;
        }

        @Override
        public int viewport() {
            return 300;
        }

        @Override
        public int spacing() {
            return 0;
        }

        @Override
        public boolean circular() {
            return false;
        }

        @Override
        public long generation() {
            return 0;
        }

        @Override
        public long key(final int cell) {
            return cell;
        }

        @Override
        public long extent(final int cell) {
            return Integer.MAX_VALUE - 3;
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            return (long) (last - first) * extent(first);
        }
    }

    private static final class Plane implements ParallaxProjection.ViewPlane {
        final int mViewport;
        final int mGap;
        final int[] mExtents;
        boolean mCircular;
        boolean mIndexed = true;

        Plane(final int viewport, final int gap, final int... extents) {
            mViewport = viewport;
            mGap = gap;
            mExtents = extents;
        }

        long start(final int cell) {
            long start = 0;
            for (int i = 0; i < cell; i++) start += (long) mExtents[i] + mGap;
            return start;
        }

        @Override
        public int count() {
            return mExtents.length;
        }

        @Override
        public int viewport() {
            return mViewport;
        }

        @Override
        public int spacing() {
            return mGap;
        }

        @Override
        public boolean circular() {
            return mCircular;
        }

        @Override
        public long generation() {
            return 0;
        }

        @Override
        public long key(final int cell) {
            return cell;
        }

        @Override
        public long extent(final int cell) {
            return mExtents[cell];
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            if (!mIndexed && last - first > 1 && !traverse) return ParallaxProjection.UNKNOWN;
            return start(last) - start(first);
        }
    }
}
