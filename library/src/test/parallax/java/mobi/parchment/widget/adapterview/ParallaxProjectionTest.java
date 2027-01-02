// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public final class ParallaxProjectionTest {
    private final ParallaxProjection mProjection = new ParallaxProjection();
    private final Plane mGallery = new Plane(300, 20, 300, 180, 540, 240, 300);
    private final Plane mArt = new Plane(300, 20, 300, 600, 120, 480, 300);

    @Test
    public void snapProjectionUsesTheSameFractionsAtEachPlanesOwnPaddedSize() {
        final Plane front = new Plane(300, 0, 80, 80, 80, 80, 80, 80);
        final Plane back = new Plane(200, 0, 120, 120, 120, 120, 120, 120);
        front.mCustom = new SnapAlignment(.25, .5, 6);
        final ParallaxOptions snap =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.GUTTERS).build();
        assertEquals(124, scroll(front, back, 39, snap));
        assertEquals(56, mProjection.mReadingLine);
        final ParallaxOptions start =
                new ParallaxOptions.Builder()
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .alignment(ParallaxOptions.Alignment.START)
                        .build();
        assertEquals(120, scroll(front, back, 80, start));
        assertEquals(0, mProjection.mReadingLine);
    }

    @Test
    public void snapAlignmentFollowsTheEndAndReturnsToCenterForOnScreenAndFreeScroll() {
        final Plane front = new Plane(100, 0, 100, 100, 100);
        final Plane back = new Plane(120, 0, 80, 80, 80);
        final ParallaxOptions snap = ParallaxOptions.DEFAULT;

        assertTrue(mProjection.resolve(front, 1, 0, SnapPosition.end, back, snap, false));
        assertEquals(40, mProjection.mStart);
        assertTrue(mProjection.resolve(front, 1, 0, SnapPosition.onScreen, back, snap, false));
        assertEquals(20, mProjection.mStart);
        assertTrue(mProjection.resolve(front, 1, 0, null, back, snap, false));
        assertEquals(20, mProjection.mStart);
    }

    @Test
    public void fiveUnequalScenesMatchIndependentOracleAtEveryPixelInBothDirections() {
        final long[] positions = {0, 260, 520, 760, 1050, 1340};
        final long[] scrolls = {0, 470, 850, 850, 1170, 1580};
        for (int direction = -1; direction <= 1; direction += 2) {
            for (int i = 0; i <= 1340; i++) {
                final int q = direction < 0 ? 1340 - i : i;
                int segment = 0;
                while (segment < positions.length - 2 && q > positions[segment + 1]) segment++;
                final long source = q - positions[segment];
                final long targetTravel = scrolls[segment + 1] - scrolls[segment];
                final long distance = positions[segment + 1] - positions[segment];
                final long expected =
                        scrolls[segment] + Math.round((double) source * targetTravel / distance);
                assertEquals(
                        "At " + q, expected, scroll(mGallery, mArt, q, ParallaxOptions.DEFAULT));
            }
        }
    }

    @Test
    public void directSeekAndOtherVisibleAnchorsProduceTheSameFrame() {
        for (int anchor = 0; anchor < mGallery.count(); anchor++) {
            assertTrue(resolve(mGallery, mArt, 920, anchor, ParallaxOptions.DEFAULT, false));
            assertEquals(1027, mArt.start(mProjection.mScene) - mProjection.mStart);
        }
    }

    @Test
    public void isolationCutsToLaterSceneAtMidpointAndLeavesStageAroundShortArt() {
        final ParallaxOptions options =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build();
        assertEquals(0, scroll(mGallery, mArt, 129, options));
        assertEquals(470, scroll(mGallery, mArt, 130, options));
        assertTrue(mProjection.mIsolated);
        assertEquals(850, scroll(mGallery, mArt, 640, options));
        assertEquals(2, mProjection.mScene);
        assertEquals(90, mProjection.mStart);
    }

    @Test
    public void oddOversizedSingletonPreservesCenterAndBothFlushEdgesWithUnequalViewports() {
        final Plane front = new Plane(360, 0, 1001);
        final Plane back = new Plane(361, 0, 600);
        assertEquals(0, scroll(front, back, 0, ParallaxOptions.DEFAULT));
        assertEquals(119, scroll(front, back, 320, ParallaxOptions.DEFAULT));
        assertEquals(239, scroll(front, back, 641, ParallaxOptions.DEFAULT));
        assertTrue(resolve(front, back, 0, 0, ParallaxOptions.DEFAULT, true));
        assertEquals(-119, mProjection.mStart);
        assertTrue(resolve(front, back, 641, 0, ParallaxOptions.DEFAULT, true));
        assertEquals(-119, mProjection.mStart);
        assertTrue(mProjection.mIsolated);
    }

    @Test
    public void nativeIntegerAlignmentPlacesOddShortSceneExactly() {
        final Plane front = new Plane(300, 20, 300, 179, 400);
        final Plane back = new Plane(120, 20, 800, 803, 400);
        assertEquals(1161, scroll(front, back, 260, ParallaxOptions.DEFAULT));
    }

    @Test
    public void guttersAndContentBoundsChooseDifferentReachablePoses() {
        final Plane front = new Plane(100, 0, 100, 100, 100);
        final Plane back = new Plane(100, 0, 40, 60, 200);
        assertEquals(0, scroll(front, back, 0, ParallaxOptions.DEFAULT));
        final ParallaxOptions gutters =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.GUTTERS).build();
        assertEquals(-30, scroll(front, back, 0, gutters));
    }

    @Test
    public void threeQuarterPagesReverseAtBothClampsWithoutLosingFractionalTravel() {
        final Plane front = new Plane(192, 0, 192, 192, 192, 192, 192);
        final Plane back = new Plane(192, 0, 144, 144, 144, 144, 144);
        final ParallaxOptions gutters =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.GUTTERS).build();
        for (final ParallaxOptions options :
                new ParallaxOptions[] {ParallaxOptions.DEFAULT, gutters}) {
            // Align the centers of equal-index pages. The first center is 24 px short.
            // Content holds through 32 px and is already flush at 736 of 768 px.
            for (int step = 0; step <= 2 * 768; step++) {
                final int travel = step <= 768 ? step : 2 * 768 - step;
                final double aligned = 0.75 * travel - 24;
                final double expected =
                        options == gutters ? aligned : Math.max(0, Math.min(528, aligned));
                final long offset = scroll(front, back, travel, options);
                final String frame = options.mEdges + " at step " + step;
                assertEquals(frame, Math.round(expected), offset);
                assertEquals(frame, expected, offset - mProjection.mSubpixel, 0.0);
            }
        }
    }

    @Test
    public void endsTogetherRegistersReachableEdgesWithPrecedenceAndKeepsInnerStops() {
        final Plane front = new Plane(100, 0, 40, 160, 40);
        final Plane back = new Plane(100, 0, 120, 200, 120);
        final ParallaxOptions options =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER).build();
        assertEquals(0, scroll(front, back, 0, options));
        assertEquals(60, scroll(front, back, 20, options));
        assertEquals(120, scroll(front, back, 40, options));
        assertEquals(220, scroll(front, back, 100, options));
        assertEquals(280, scroll(front, back, 120, options));
        assertEquals(340, scroll(front, back, 140, options));
    }

    @Test
    public void finiteAndShortCircularStripsHonorWholeStripGravityIndependentlyOfPose() {
        final Plane front = new Plane(100, 10, 130, 150);
        final Plane back = new Plane(120, 10, 30, 21);
        for (final boolean circular : new boolean[] {false, true}) {
            front.mCircular = circular;
            assertEquals(-29, scroll(front, back, 150, ParallaxOptions.DEFAULT));
            assertFalse(mProjection.mWrap);
            final ParallaxOptions end =
                    new ParallaxOptions.Builder().underfill(ParallaxOptions.Gravity.END).build();
            assertEquals(-59, scroll(front, back, 0, end));
        }
    }

    @Test
    public void circularSeamUsesActualTailExtentAndBothGapsFromEitherSide() {
        final Plane front = new Plane(100, 20, 100, 100, 40);
        final Plane back = new Plane(100, 30, 180, 150, 60);
        front.mCircular = true;
        // Foreground tail center is 210; next entry is 300. Background poses are 370 and 520.
        assertTrue(resolve(front, back, 255, 2, ParallaxOptions.DEFAULT, false));
        assertEquals(445, back.start(mProjection.mScene) - mProjection.mStart);
        assertTrue(mProjection.mWrap);
        assertTrue(resolve(front, back, -45, 0, ParallaxOptions.DEFAULT, false));
        final long period = back.start(2) + 60 + 30;
        final long leftPose = back.start(mProjection.mScene) - mProjection.mStart;
        assertEquals(445 % period, Math.floorMod(leftPose, period));
        final ParallaxOptions cut =
                new ParallaxOptions.Builder().seam(ParallaxOptions.Seam.CUT).build();
        assertTrue(resolve(front, back, 255, 2, cut, false));
        assertEquals(0, mProjection.mScene);
        assertFalse(mProjection.mWrap);
        final ParallaxOptions hold =
                new ParallaxOptions.Builder().seam(ParallaxOptions.Seam.HOLD).build();
        assertTrue(resolve(front, back, 280, 2, hold, false));
        assertEquals(2, mProjection.mScene);
    }

    @Test
    public void stableKeysSurviveIndependentInsertionsAndOnlyDependentIntervalsGoBlank() {
        final Plane front = new Plane(100, 0, 100, 100, 100);
        final Plane back = new Plane(100, 0, 200, 200, 200);
        front.mKeys = new long[] {13, 27, 305};
        back.mKeys = new long[] {22, 24, 28};
        final ParallaxSceneMap map =
                new ParallaxSceneMap(new long[] {305, 13, 27}, new long[] {28, 22, 24});
        final ParallaxOptions options = new ParallaxOptions.Builder().sceneMap(map).build();
        assertEquals(150, scroll(front, back, 50, options));
        back.mKeys = new long[] {22, 30, 28};
        back.mGeneration++;
        assertFalse(resolve(front, back, 50, 0, options, false));
        assertFalse(resolve(front, back, 125, 1, options, false));
        assertEquals(50, scroll(front, back, 0, options));
        assertEquals(450, scroll(front, back, 200, options));
        back.mKeys = new long[] {22, 24, 28};
        back.mGeneration++;
        assertEquals(150, scroll(front, back, 50, options));
    }

    @Test
    public void consecutiveSourcesFormOneChapterIncludingSpacing() {
        final Plane front = new Plane(100, 20, 100, 100, 100);
        final Plane back = new Plane(100, 20, 200, 100);
        final int[] positions = {0, 0, 1};
        final ParallaxSceneMap map = ParallaxSceneMap.byPosition(positions);
        positions[1] = 1;
        final ParallaxOptions options = new ParallaxOptions.Builder().sceneMap(map).build();
        assertEquals(0, scroll(front, back, 0, options));
        assertEquals(50, scroll(front, back, 60, options));
        assertEquals(100, scroll(front, back, 120, options));
        assertEquals(160, scroll(front, back, 180, options));
    }

    @Test
    public void sparseMeasuredSpanRequiresTraversalButExactLandmarkDoesNot() {
        final Plane front = new Plane(100, 1, 100, 100);
        final Plane back = new Plane(100, 1, 100, 100, 100, 100, 100);
        back.mIndexed = false;
        final ParallaxSceneMap map = ParallaxSceneMap.byPosition(new int[] {0, 4});
        final ParallaxOptions local = new ParallaxOptions.Builder().sceneMap(map).build();
        assertFalse(resolve(front, back, 50, 0, local, false));
        assertEquals(404, scroll(front, back, 101, local));
        final ParallaxOptions measure =
                new ParallaxOptions.Builder()
                        .sceneMap(map)
                        .fallback(ParallaxOptions.Fallback.MEASURE)
                        .build();
        assertEquals(200, scroll(front, back, 50, measure));
    }

    @Test
    public void zeroCountOrOrdinalMismatchPaintsStage() {
        assertFalse(resolve(mGallery, new Plane(100, 0), 0, 0, ParallaxOptions.DEFAULT, false));
        assertFalse(
                resolve(mGallery, new Plane(100, 0, 100), 0, 0, ParallaxOptions.DEFAULT, false));
        final Plane empty = new Plane(100, 0);
        assertFalse(
                mProjection.resolve(
                        empty, -1, 0, SnapPosition.start, mArt, ParallaxOptions.DEFAULT, false));
    }

    @Test
    public void validOverlapInterpolatesButInvertedOrConflictingStopsNameScenes() {
        final Plane front = new Plane(100, -10, 100, 100);
        final Plane back = new Plane(100, -20, 100, 100);
        assertEquals(40, scroll(front, back, 45, ParallaxOptions.DEFAULT));
        final Plane invalid = new Plane(100, -100, 50, 50);
        try {
            scroll(invalid, back, -25, ParallaxOptions.DEFAULT);
            fail("Conflicting landmarks");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("0 and 1"));
        }
        final Plane coincident = new Plane(100, -50, 50, 50);
        try {
            scroll(coincident, back, -25, ParallaxOptions.DEFAULT);
            fail("Coincident landmarks");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("0 and 1"));
        }
    }

    @Test
    public void customReadingLineAndCurveRegisterArrivalsAndHandoffIsInclusive() {
        final Plane front = new Plane(100, 0, 80, 80);
        final Plane back = new Plane(100, 0, 60, 100);
        final ParallaxOptions options =
                new ParallaxOptions.Builder()
                        .alignment(ParallaxOptions.Alignment.START)
                        .curve(ParallaxOptions.Curve.SMOOTHSTEP)
                        .edges(ParallaxOptions.Edges.GUTTERS)
                        .build();
        assertEquals(9, scroll(front, back, 20, options));
        assertEquals(60, scroll(front, back, 80, options));
        assertEquals(0, mProjection.mReadingLine);
        final ParallaxOptions cut =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .handoff(0.25)
                        .build();
        assertEquals(60, scroll(front, back, 10, cut));
        assertEquals(-20, scroll(front, back, 9, cut));
    }

    @Test
    public void staticSourceKeepsItsRegisteredPoseWithEndsTogether() {
        final Plane front = new Plane(100, 0, 100);
        final Plane back = new Plane(100, 0, 1000);
        final ParallaxOptions options =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER).build();
        assertEquals(450, scroll(front, back, 0, options));
    }

    @Test
    public void halfPixelRoundsTowardIncreasingTravelEvenWhenBinaryFractionRoundsLow() {
        final Plane front = new Plane(10, 0, 10, 10);
        final Plane back = new Plane(45, 0, 45, 45);
        assertEquals(32, scroll(front, back, 7, ParallaxOptions.DEFAULT));
    }

    @Test
    public void sparseUnorderedMapsCanCutButAForwardStripReportsTheConflictingKeys() {
        final Plane front = new Plane(100, 1, 100, 100, 100);
        final Plane back = new Plane(100, 1, 100, 100, 100);
        front.mKeys = new long[] {91, 92, 93};
        final ParallaxSceneMap map = new ParallaxSceneMap(new long[] {91, 93}, new long[] {2, 0});
        final ParallaxOptions isolated =
                new ParallaxOptions.Builder()
                        .sceneMap(map)
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build();
        assertEquals(202, scroll(front, back, 0, isolated));
        try {
            scroll(front, back, 0, new ParallaxOptions.Builder().sceneMap(map).build());
            fail("A forward strip must preserve target order");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("91 and 93"));
        }
    }

    @Test
    public void adapterReplacementDuringFirstKeyReadAbandonsMapBeforeReadingStaleOrdinals() {
        final Plane front = new Plane(100, 0, 100, 100);
        final Plane back = new Plane(100, 0, 100, 100);
        front.mChangeOnKey = true;
        final ParallaxSceneMap map = new ParallaxSceneMap(new long[] {0, 1}, new long[] {0, 1});
        final ParallaxOptions options = new ParallaxOptions.Builder().sceneMap(map).build();
        assertFalse(resolve(front, back, 0, 0, options, false));
        assertEquals(1, front.mKeyReads);
        assertEquals(0, scroll(front, back, 0, options));
    }

    @Test
    public void isolatedHandoffWithCoincidentSourcesReportsBothConflictingScenes() {
        final Plane front = new Plane(100, -50, 50, 50);
        final Plane back = new Plane(100, 0, 100, 100);
        final ParallaxOptions isolated =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build();
        for (int anchor = 0; anchor < 2; anchor++) {
            try {
                resolve(front, back, -25, anchor, isolated, false);
                fail("Coincident handoff");
            } catch (final IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("0 and 1"));
            }
        }
    }

    @Test
    public void freeScrollReadsAtCenterYetReachableEndsUseNativeStartAlignment() {
        final Plane front = new Plane(100, 0, 40, 100, 40);
        front.mNativeBound = SnapPosition.start;
        final Plane back = new Plane(100, 0, 200, 100, 200);
        final ParallaxOptions together =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER).build();
        assertEquals(0, scroll(front, back, 0, together));
        assertEquals(200, scroll(front, back, 40, together));
        assertEquals(400, scroll(front, back, 140, together));
    }

    @Test
    public void sparseTargetBeyondDoublePixelPrecisionStillRoundsExactly() {
        final int width = 1000000000;
        final Plane front = new Plane(width, 0, width, width);
        final WidePlane back = new WidePlane();
        final int last = back.count() - 1;
        final ParallaxSceneMap map = ParallaxSceneMap.byPosition(new int[] {0, last});
        final ParallaxOptions options =
                new ParallaxOptions.Builder()
                        .sceneMap(map)
                        .alignment(ParallaxOptions.Alignment.START)
                        .build();
        final long q = 200000001;
        assertTrue(mProjection.resolve(front, 0, -q, SnapPosition.start, back, options, false));
        final java.math.BigInteger span =
                java.math.BigInteger.valueOf(back.distance(0, last, false));
        final long expected =
                span.multiply(java.math.BigInteger.valueOf(q))
                        .add(java.math.BigInteger.valueOf(width / 2))
                        .divide(java.math.BigInteger.valueOf(width))
                        .longValueExact();
        final long observed = back.distance(0, mProjection.mScene, false) - mProjection.mStart;
        assertEquals(expected, observed);
    }

    @Test
    public void endsTogetherKeepsUnderfilledArtInsideTheResizedViewport() {
        final Plane front = new Plane(60, 0, 200);
        final Plane back = new Plane(60, 0, 79);
        for (final ParallaxOptions.Gravity gravity : ParallaxOptions.Gravity.values()) {
            for (final ParallaxOptions.Curve curve : ParallaxOptions.Curve.values()) {
                final ParallaxOptions options =
                        new ParallaxOptions.Builder()
                                .edges(ParallaxOptions.Edges.ENDS_TOGETHER)
                                .underfill(gravity)
                                .curve(curve)
                                .build();
                front.mViewport = back.mViewport = 60;
                assertEquals(19, scroll(front, back, 140, options));
                front.mViewport = back.mViewport = 100;
                final int inset =
                        gravity == ParallaxOptions.Gravity.START
                                ? 0
                                : gravity == ParallaxOptions.Gravity.END ? 21 : 10;
                for (int q = 0; q <= 100; q++) {
                    assertEquals(-inset, scroll(front, back, q, options));
                    assertEquals(0.0, mProjection.mSubpixel, 0.0);
                }
            }
        }
    }

    @Test
    public void endsTogetherHoldsUnreachableOuterStopsOnly() {
        final Plane front = new Plane(100, 0, 200, 200, 200);
        final Plane back = new Plane(100, 0, 80, 200, 80);
        final ParallaxOptions together =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER).build();
        for (int q = 0; q <= 100; q++) {
            assertEquals(0, scroll(front, back, q, together));
            assertEquals(260, scroll(front, back, 500 - q, together));
        }
        assertEquals(130, scroll(front, back, 250, together));
        front.mCustom = new SnapAlignment(.5, .5, 4);
        assertTrue(
                mProjection.resolve(front, 0, -1, .25, SnapPosition.center, back, together, false));
        assertEquals(0, mProjection.mStart);
        assertEquals(0.0, mProjection.mSubpixel, 0.0);
        final Plane inverted = new Plane(100, -150, 200, 200, 200);
        try {
            scroll(front, inverted, 150, together);
            fail("Backwards travel between real landmarks");
        } catch (final IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("0 and 1"));
        }
    }

    @Test
    public void endsTogetherDoesNotSupplyMissingPairsOrBreakGroupedChapters() {
        final Plane front = new Plane(100, 0, 100, 100, 100);
        final Plane back = new Plane(100, 0, 100, 100, 100, 100);
        final ParallaxOptions.Builder builder =
                new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.ENDS_TOGETHER);
        final ParallaxOptions suspended =
                builder.sceneMap(ParallaxSceneMap.byPosition(new int[] {0, 1})).build();
        for (int q = 0; q <= 200; q++) {
            assertFalse(resolve(front, back, q, q / 100, suspended, false));
        }
        final ParallaxOptions keys =
                builder.sceneMap(new ParallaxSceneMap(new long[] {0, 1, 2}, new long[] {1, 2, 2}))
                        .build();
        assertEquals(0, scroll(front, back, 0, keys));
        assertEquals(300, scroll(front, back, 200, keys));
        assertEquals(1, mProjection.mForegroundFirstCell);
        assertEquals(2, mProjection.mForegroundLastCell);
        back.mKeys = new long[] {0, 7, 2, 3};
        back.mGeneration++;
        assertFalse(resolve(front, back, 0, 0, keys, false));
        assertFalse(resolve(front, back, 1, 0, keys, false));
        assertEquals(200, scroll(front, back, 100, keys));
        back.mKeys = new long[] {0, 1, 7, 3};
        back.mGeneration++;
        assertFalse(resolve(front, back, 199, 1, keys, false));
        assertFalse(resolve(front, back, 200, 2, keys, false));
        back.mKeys = null;
        back.mGeneration++;
        assertEquals(300, scroll(front, back, 200, keys));
        final ParallaxOptions hole =
                builder.sceneMap(ParallaxSceneMap.byPosition(new int[] {0, -1, 2})).build();
        assertFalse(resolve(front, back, 1, 0, hole, false));
        assertFalse(resolve(front, back, 199, 1, hole, false));
        assertEquals(0, scroll(front, back, 0, hole));
        assertEquals(300, scroll(front, back, 200, hole));
    }

    @Test
    public void isolatedHandoffsMeasureFromChapterExitToEntryInEitherDirection() {
        final Plane front = new Plane(100, 10, 95, 95, 60, 240);
        final Plane back = new Plane(100, 0, 100, 100, 100);
        for (final double fraction : new double[] {0, .25, .5, 1}) {
            final ParallaxOptions options =
                    new ParallaxOptions.Builder()
                            .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                            .handoff(fraction)
                            .sceneMap(ParallaxSceneMap.byPosition(new int[] {0, 0, 1, 2}))
                            .build();
            // Group exit 100, short scene center 190, last entry 280.
            final double firstCut = 100 + 90 * fraction;
            final double secondCut = 190 + 90 * fraction;
            for (int quarter = 0; quarter <= 420 * 4; quarter++) {
                final double q = quarter * .25;
                final int anchor = q < 105 ? 0 : q < 210 ? 1 : q < 280 ? 2 : 3;
                assertTrue(
                        mProjection.resolve(
                                front,
                                anchor,
                                front.start(anchor) - Math.round(q),
                                Math.round(q) - q,
                                SnapPosition.center,
                                back,
                                options,
                                false));
                final int scene = mProjection.mScene;
                assertEquals(scene == 2 ? -1 : scene + 1, mProjection.handoffScene(1));
                assertEquals(scene - 1, mProjection.handoffScene(-1));
                assertEquals(
                        scene == 2
                                ? Double.POSITIVE_INFINITY
                                : (scene == 0 ? firstCut : secondCut) - q,
                        mProjection.handoffDistancePx(1),
                        1e-10);
                assertEquals(
                        scene == 0
                                ? Double.POSITIVE_INFINITY
                                : q - (scene == 1 ? firstCut : secondCut),
                        mProjection.handoffDistancePx(-1),
                        1e-10);
            }
        }
    }

    @Test
    public void isolatedSeamPredictionRespectsHoldAndIgnoresMissingOrRepeatedTargets() {
        final Plane front = new Plane(100, 0, 200, 200, 200);
        front.mCircular = true;
        final Plane back = new Plane(100, 0, 100, 100, 100);
        final ParallaxOptions.Builder builder =
                new ParallaxOptions.Builder().presentation(ParallaxOptions.Presentation.ONE_SCENE);
        for (final ParallaxOptions.Seam seam : ParallaxOptions.Seam.values()) {
            final ParallaxOptions options = builder.seam(seam).build();
            final int cut = seam == ParallaxOptions.Seam.HOLD ? 600 : 550;
            for (int q = 490; q <= 610; q++) {
                assertTrue(resolve(front, back, q, 2, options, false));
                final int direction = q < cut ? 1 : -1;
                assertEquals(q < cut ? 2 : 0, mProjection.mScene);
                assertEquals(q < cut ? 0 : 2, mProjection.handoffScene(direction));
                assertEquals(Math.abs(cut - q), mProjection.handoffDistancePx(direction), 1e-10);
            }
        }
        final ParallaxOptions hole =
                builder.sceneMap(ParallaxSceneMap.byPosition(new int[] {0, -1, 0})).build();
        assertTrue(resolve(front, back, 50, 0, hole, false));
        for (final int direction : new int[] {-1, 1}) {
            assertEquals(-1, mProjection.handoffScene(direction));
            assertEquals(Double.POSITIVE_INFINITY, mProjection.handoffDistancePx(direction), 0.0);
        }
    }

    @Test
    public void missingNeighborGeometryCannotForceMeasurementEvenWithFallbackEnabled() {
        final Plane front = new Plane(100, 0, 200, 50, 50, 50);
        final Plane back = new Plane(100, 0, 100, 100);
        front.mIndexed = false;
        final ParallaxOptions options =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .fallback(ParallaxOptions.Fallback.MEASURE)
                        .sceneMap(ParallaxSceneMap.byPosition(new int[] {0, 1, 1, 1}))
                        .build();
        assertTrue(resolve(front, back, 99, 0, options, false));
        assertEquals(Double.POSITIVE_INFINITY, mProjection.handoffDistancePx(1), 0.0);
        front.mIndexed = true;
        assertEquals(51.0, mProjection.handoffDistancePx(1), 0.0);
        front.mGeneration++;
        assertEquals(-1, mProjection.handoffScene(1));
        assertEquals(Double.POSITIVE_INFINITY, mProjection.handoffDistancePx(1), 0.0);
        assertEquals(0, mProjection.mScene);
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

    @Test
    public void knownLandmarkRemainsVisibleAcrossCoincidentZeroWidthMissingScenes() {
        final Plane front = new Plane(100, 0, 0, 0, 0);
        final Plane back = new Plane(100, 0, 100);
        final ParallaxOptions options =
                new ParallaxOptions.Builder()
                        .sceneMap(ParallaxSceneMap.byPosition(new int[] {-1, -1, 0}))
                        .build();
        for (int anchor = 0; anchor < 3; anchor++) {
            assertTrue(resolve(front, back, -50, anchor, options, false));
            assertEquals(0, mProjection.mScene);
            assertEquals(0, mProjection.mStart);
        }
    }

    private long scroll(
            final Plane front, final Plane back, final long q, final ParallaxOptions options) {
        int anchor = 0;
        while (anchor + 1 < front.count() && front.start(anchor + 1) <= q) anchor++;
        assertTrue(resolve(front, back, q, anchor, options, false));
        return back.start(mProjection.mScene) - mProjection.mStart;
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

    private static final class Plane implements ParallaxProjection.ViewPlane {
        int mViewport;
        final int mGap;
        final int[] mExtents;
        long[] mKeys;
        boolean mCircular;
        boolean mIndexed = true;
        boolean mChangeOnKey;
        int mKeyReads;
        long mGeneration;
        SnapPosition mNativeBound;
        SnapAlignment mCustom;

        @Override
        public SnapAlignment snapAlignment() {
            return mCustom;
        }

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
        public boolean boundsToContent() {
            return mNativeBound == null;
        }

        @Override
        public SnapPosition boundAlignment(final SnapPosition fallback) {
            return mNativeBound == null ? fallback : mNativeBound;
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
            return mGeneration;
        }

        @Override
        public long key(final int cell) {
            if (mChangeOnKey) {
                mGeneration++;
                mChangeOnKey = false;
            }
            mKeyReads++;
            return mKeys == null ? cell : mKeys[cell];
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
