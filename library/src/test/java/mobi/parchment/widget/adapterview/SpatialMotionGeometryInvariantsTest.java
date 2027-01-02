// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class SpatialMotionGeometryInvariantsTest {

    @Test
    public void cylindricalWheelGeometryInvariantsAcrossPixel8WidgetAndTablet() {
        final MotionTransform3D.InternalSpatialEvaluator wheel =
                (MotionTransform3D.InternalSpatialEvaluator)
                        CardTransformPresets.cylindricalWheel();
        final MotionTransform3D out = new MotionTransform3D();

        // Check Pixel 8 shelf (W=1080, w=525, gap=32), Pixel 8 full-page (1080/1080), small widget
        // (400/200), and tablet shelf & full-page (1600/525 & 1600/1600).
        final float[][] configs = {
            {1080f, 525f, 32f, 2.625f},
            {1080f, 1080f, 0f, 2.625f},
            {400f, 200f, 16f, 1.0f},
            {1600f, 525f, 32f, 2.0f},
            {1600f, 1600f, 0f, 2.0f},
        };
        for (final float[] cfg : configs) {
            final float viewportW = cfg[0];
            final float itemW = cfg[1];
            final float density = cfg[3];
            final float radius = Math.max(viewportW * 0.65f, itemW * 1.15f);
            final float horizon = (float) (radius * Math.PI * 0.5);

            // Monotonic visualX across (-horizon, +horizon) and convex drum signs.
            float prevVisualX = Float.NEGATIVE_INFINITY;
            for (int step = -18; step <= 18; step++) {
                final float c = (step / 20f) * horizon;
                wheel.evaluateRawWithContext(
                        0,
                        c / (viewportW * 0.5f),
                        c,
                        viewportW,
                        itemW,
                        false,
                        false,
                        false,
                        density,
                        out);
                assertTrue("Expected visible inside horizon at c=" + c, out.isVisible());
                final float visualX = c + out.getTranslationX();
                assertTrue(
                        "Expected monotonic visualX: " + prevVisualX + " -> " + visualX,
                        visualX > prevVisualX);
                prevVisualX = visualX;
                if (c > 0f) {
                    assertTrue("Expected convex rotY > 0 for c > 0", out.getRotationY() > 0f);
                } else if (c < 0f) {
                    assertTrue("Expected convex rotY < 0 for c < 0", out.getRotationY() < 0f);
                }
            }

            // Derivative d(visualX)/dc == 1.0 at center.
            wheel.evaluateRawWithContext(
                    0, 0f, 1f, viewportW, itemW, false, false, false, density, out);
            final float visPlus = 1f + out.getTranslationX();
            wheel.evaluateRawWithContext(
                    0, 0f, -1f, viewportW, itemW, false, false, false, density, out);
            final float visMinus = -1f + out.getTranslationX();
            assertEquals(1.0f, (visPlus - visMinus) * 0.5f, 0.002f);

            // Vertical convex drum: rotationX < 0 for c > 0.
            wheel.evaluateRawWithContext(
                    0, 0.5f, radius * 0.5f, viewportW, itemW, true, false, false, density, out);
            assertTrue(out.isVisible());
            assertTrue(out.getRotationX() < 0f);

            // Near 90-degree horizon reaches full minScale (0.72f).
            final float nearHorizon = horizon * 0.99f;
            wheel.evaluateRawWithContext(
                    0, 1f, nearHorizon, viewportW, itemW, false, false, false, density, out);
            assertTrue(out.isVisible());
            assertEquals(0.72f, out.getScaleX(), 0.02f);

            // Past horizon culls cleanly.
            wheel.evaluateRawWithContext(
                    0, 1f, horizon + 5f, viewportW, itemW, false, false, false, density, out);
            assertFalse(out.isVisible());
            assertEquals(0f, out.getAlpha(), 0.001f);
            assertEquals(-1f, out.getZOrder(), 0.001f);
        }

        // Pixel 8 shelf specific: resting neighbor at c = 557 is visible, and midpoint swipe has
        // zero >100px void between adjacent cards!
        final float pixelW = 1080f;
        final float pixelItem = 525f;
        final float pitch = 525f + 32f;
        wheel.evaluateRawWithContext(
                1, 1f, pitch, pixelW, pixelItem, false, false, false, 2.625f, out);
        assertTrue("Pixel 8 resting neighbor must stay visible", out.isVisible());
        assertTrue(out.getAlpha() > 0.5f);

        wheel.evaluateRawWithContext(
                0, -0.5f, -pitch * 0.5f, pixelW, pixelItem, false, false, false, 2.625f, out);
        final float leftVisualCenter = (-pitch * 0.5f) + out.getTranslationX();
        final float leftHalfW =
                pixelItem
                        * 0.5f
                        * out.getScaleX()
                        * (float) Math.cos(Math.toRadians(out.getRotationY()));
        final float leftRightEdge = leftVisualCenter + leftHalfW;

        wheel.evaluateRawWithContext(
                1, 0.5f, pitch * 0.5f, pixelW, pixelItem, false, false, false, 2.625f, out);
        final float rightVisualCenter = (pitch * 0.5f) + out.getTranslationX();
        final float rightHalfW =
                pixelItem
                        * 0.5f
                        * out.getScaleX()
                        * (float) Math.cos(Math.toRadians(out.getRotationY()));
        final float rightLeftEdge = rightVisualCenter - rightHalfW;
        final float midpointGap = rightLeftEdge - leftRightEdge;
        assertTrue(
                "Expected midpoint gap in [0, 100]px on Pixel 8, got " + midpointGap,
                midpointGap >= 0f && midpointGap <= 100f);
    }

    @Test
    public void cardCubeGeometryInvariantsFullScreenPagerAndShelves() {
        final MotionTransform3D.InternalSpatialEvaluator cube =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.cardCube();
        final MotionTransform3D leftOut = new MotionTransform3D();
        final MotionTransform3D rightOut = new MotionTransform3D();

        // 1. Full-screen pagers (Pixel 8 1080px and Tablet 1600px): exact +-45 deg (90 deg corner)
        // and BOTH faces visible at 50% swipe -> ZERO blank screen!
        for (final float extent : new float[] {1080f, 1600f}) {
            cube.evaluateRawWithContext(
                    0, -1f, -extent * 0.5f, extent, extent, false, false, false, 2.625f, leftOut);
            cube.evaluateRawWithContext(
                    1, 1f, extent * 0.5f, extent, extent, false, false, false, 2.625f, rightOut);
            assertTrue(leftOut.isVisible());
            assertTrue(rightOut.isVisible());
            assertEquals(1f, leftOut.getPivotFractionX(), 0.001f);
            assertEquals(0f, rightOut.getPivotFractionX(), 0.001f);
            assertEquals(-45f, leftOut.getRotationY(), 0.01f);
            assertEquals(45f, rightOut.getRotationY(), 0.01f);
            assertEquals(90f, rightOut.getRotationY() - leftOut.getRotationY(), 0.01f);

            // Vertical full-screen 50% swipe: exact +-45 deg around X.
            cube.evaluateRawWithContext(
                    0, -1f, -extent * 0.5f, extent, extent, true, false, false, 2.625f, leftOut);
            cube.evaluateRawWithContext(
                    1, 1f, extent * 0.5f, extent, extent, true, false, false, 2.625f, rightOut);
            assertTrue(leftOut.isVisible());
            assertTrue(rightOut.isVisible());
            assertEquals(45f, leftOut.getRotationX(), 0.01f);
            assertEquals(-45f, rightOut.getRotationX(), 0.01f);
        }

        // 2. Shelves (Pixel 8 1080/525+32, Tablet 1600/525+32, Small widget 400/200+16):
        // flanking cards at rest remain clearly visible!
        final float[][] shelves = {
            {1080f, 525f, 32f},
            {1600f, 525f, 32f},
            {400f, 200f, 16f},
        };
        for (final float[] shelf : shelves) {
            final float viewportW = shelf[0];
            final float itemW = shelf[1];
            final float pitch = itemW + shelf[2];
            cube.evaluateRawWithContext(
                    0, -1f, -pitch, viewportW, itemW, false, false, false, 2.625f, leftOut);
            cube.evaluateRawWithContext(
                    2, 1f, pitch, viewportW, itemW, false, false, false, 2.625f, rightOut);
            assertTrue("Left flanking card must stay visible on shelf", leftOut.isVisible());
            assertTrue("Right flanking card must stay visible on shelf", rightOut.isVisible());
            assertTrue(leftOut.getRotationY() < 0f && leftOut.getRotationY() > -90f);
            assertTrue(rightOut.getRotationY() > 0f && rightOut.getRotationY() < 90f);
        }
    }

    @Test
    public void bookFlipGeometryInvariantsLtrRtlVerticalAndZeroBlankFrames() {
        final MotionTransform3D.InternalSpatialEvaluator book =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.bookFlip();
        final MotionTransform3D outgoing = new MotionTransform3D();
        final MotionTransform3D incoming = new MotionTransform3D();

        // Sweep 0%..100% swipe across Pixel 8 1080px pager in LTR, RTL, and Vertical -> ZERO blank
        // frames!
        final float page = 1080f;
        for (int pct = 0; pct <= 100; pct++) {
            final float s = pct / 100f;

            // Horizontal LTR: outgoing moves 0 -> -1080, incoming moves +1080 -> 0.
            book.evaluateRawWithContext(
                    0, -s * 2f, -s * page, page, page, false, false, false, 2.625f, outgoing);
            book.evaluateRawWithContext(
                    1,
                    (1f - s) * 2f,
                    (1f - s) * page,
                    page,
                    page,
                    false,
                    false,
                    false,
                    2.625f,
                    incoming);
            assertTrue(
                    "LTR blank frame at pct=" + pct, outgoing.isVisible() || incoming.isVisible());
            if (pct > 0 && pct < 50) {
                assertTrue(outgoing.isVisible());
                assertTrue(incoming.isVisible());
                assertEquals(0f, outgoing.getPivotFractionX(), 0.001f);
                assertTrue(outgoing.getRotationY() < 0f);
                assertEquals(0f, incoming.getRotationY(), 0.001f);
                assertTrue(outgoing.getZOrder() > incoming.getZOrder());
            } else if (pct >= 50) {
                assertFalse(outgoing.isVisible());
                assertTrue(incoming.isVisible());
            }

            // Horizontal RTL: outgoing moves 0 -> +1080, incoming moves -1080 -> 0.
            book.evaluateRawWithContext(
                    0, s * 2f, s * page, page, page, false, false, true, 2.625f, outgoing);
            book.evaluateRawWithContext(
                    1,
                    -(1f - s) * 2f,
                    -(1f - s) * page,
                    page,
                    page,
                    false,
                    false,
                    true,
                    2.625f,
                    incoming);
            assertTrue(
                    "RTL blank frame at pct=" + pct, outgoing.isVisible() || incoming.isVisible());
            if (pct > 0 && pct < 50) {
                assertTrue(outgoing.isVisible());
                assertTrue(incoming.isVisible());
                assertEquals(1f, outgoing.getPivotFractionX(), 0.001f);
                assertTrue(outgoing.getRotationY() > 0f);
                assertEquals(0f, incoming.getRotationY(), 0.001f);
                assertTrue(outgoing.getZOrder() > incoming.getZOrder());
            }

            // Vertical: outgoing moves 0 -> -1080, bottom edge lifts toward +Z (+rotationX).
            book.evaluateRawWithContext(
                    0, -s * 2f, -s * page, page, page, true, false, false, 2.625f, outgoing);
            book.evaluateRawWithContext(
                    1,
                    (1f - s) * 2f,
                    (1f - s) * page,
                    page,
                    page,
                    true,
                    false,
                    false,
                    2.625f,
                    incoming);
            assertTrue(
                    "Vertical blank frame at pct=" + pct,
                    outgoing.isVisible() || incoming.isVisible());
            if (pct > 0 && pct < 50) {
                assertEquals(0f, outgoing.getPivotFractionY(), 0.001f);
                assertTrue(outgoing.getRotationX() > 0f);
                assertTrue(outgoing.getZOrder() > incoming.getZOrder());
            }
        }
    }

    @Test
    public void accordionFoldGeometryInvariantsZeroOverlapAndZeroSeamGap() {
        final MotionTransform3D.InternalSpatialEvaluator accordion =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.accordionFold();
        final MotionTransform3D leftOut = new MotionTransform3D();
        final MotionTransform3D centerOut = new MotionTransform3D();
        final MotionTransform3D rightOut = new MotionTransform3D();

        final float[][] layouts = {
            {1080f, 525f},
            {400f, 200f},
            {1600f, 525f},
        };
        for (final float[] layout : layouts) {
            final float viewport = layout[0];
            final float extent = layout[1];

            // Test BOTH even-centered (pos 2 at center) AND odd-centered (pos 1 at center) in both
            // horizontal and vertical orientations.
            for (final int centerPos : new int[] {2, 1}) {
                for (final boolean vertical : new boolean[] {false, true}) {
                    accordion.evaluateRawWithContext(
                            centerPos - 1,
                            -extent / (viewport * 0.5f),
                            -extent,
                            viewport,
                            extent,
                            vertical,
                            false,
                            false,
                            2.625f,
                            leftOut);
                    accordion.evaluateRawWithContext(
                            centerPos, 0f, 0f, viewport, extent, vertical, false, false, 2.625f,
                            centerOut);
                    accordion.evaluateRawWithContext(
                            centerPos + 1,
                            extent / (viewport * 0.5f),
                            extent,
                            viewport,
                            extent,
                            vertical,
                            false,
                            false,
                            2.625f,
                            rightOut);

                    final float centerLeading = -extent * 0.5f;
                    final float centerTrailing = extent * 0.5f;

                    final float leftPivot =
                            vertical ? leftOut.getPivotFractionY() : leftOut.getPivotFractionX();
                    final float leftRot =
                            vertical ? leftOut.getRotationX() : leftOut.getRotationY();
                    final float leftTx =
                            vertical ? leftOut.getTranslationY() : leftOut.getTranslationX();
                    final float leftProjWidth =
                            extent * (float) Math.cos(Math.toRadians(Math.abs(leftRot)));
                    final float leftProjectedTrailing =
                            leftPivot == 0f
                                    ? ((-extent - (extent * 0.5f)) + leftTx) + leftProjWidth
                                    : (-extent + (extent * 0.5f)) + leftTx;
                    assertEquals(
                            "Left seam must have zero overlap and zero gap",
                            centerLeading,
                            leftProjectedTrailing,
                            0.1f);

                    final float rightPivot =
                            vertical ? rightOut.getPivotFractionY() : rightOut.getPivotFractionX();
                    final float rightRot =
                            vertical ? rightOut.getRotationX() : rightOut.getRotationY();
                    final float rightTx =
                            vertical ? rightOut.getTranslationY() : rightOut.getTranslationX();
                    final float rightProjWidth =
                            extent * (float) Math.cos(Math.toRadians(Math.abs(rightRot)));
                    final float rightProjectedLeading =
                            rightPivot == 0f
                                    ? (extent - (extent * 0.5f)) + rightTx
                                    : ((extent + (extent * 0.5f)) + rightTx) - rightProjWidth;
                    assertEquals(
                            "Right seam must have zero overlap and zero gap",
                            centerTrailing,
                            rightProjectedLeading,
                            0.1f);

                    // Verify vertical folds consistently into -Z: even (pivot=0) uses rotX < 0,
                    // odd (pivot=1) uses rotX > 0.
                    if (vertical) {
                        if (((centerPos - 1) & 1) == 0) {
                            assertTrue(leftOut.getRotationX() < 0f);
                        } else {
                            assertTrue(leftOut.getRotationX() > 0f);
                        }
                        if (((centerPos + 1) & 1) == 0) {
                            assertTrue(rightOut.getRotationX() < 0f);
                        } else {
                            assertTrue(rightOut.getRotationX() > 0f);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void cardDeckStackGeometryInvariantsPixel8ShelfFullPageRtlAndPeel() {
        final MotionTransform3D.InternalSpatialEvaluator deck =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.cardDeckStack();
        final MotionTransform3D out = new MotionTransform3D();

        // Pixel 8 shelf (w=525), Pixel 8 full-page (w=1080), small widget (w=200), tablet (w=525).
        final float[][] configs = {
            {1080f, 525f, 32f, 2.625f},
            {1080f, 1080f, 0f, 2.625f},
            {400f, 200f, 16f, 1.0f},
            {1600f, 525f, 32f, 2.0f},
        };
        for (final float[] cfg : configs) {
            final float viewportW = cfg[0];
            final float itemW = cfg[1];
            final float pitch = itemW + cfg[2];
            final float density = cfg[3];

            // LTR horizontal: cards 0, 1, 2, 3 must all be visible with strictly increasing
            // trailing edge (never hidden behind Card 0 even on 1080px cards!).
            float prevTrailingEdge = Float.NEGATIVE_INFINITY;
            float prevZ = Float.POSITIVE_INFINITY;
            for (int depth = 0; depth < 4; depth++) {
                final float c = depth * pitch;
                deck.evaluateRawWithContext(
                        depth,
                        c / (viewportW * 0.5f),
                        c,
                        viewportW,
                        itemW,
                        false,
                        false,
                        false,
                        density,
                        out);
                assertTrue("Deck card " + depth + " must be visible", out.isVisible());
                assertTrue("Deck card " + depth + " must stay crisp", out.getAlpha() >= 0.65f);
                final float visualCenter = c + out.getTranslationX();
                final float trailingEdge = visualCenter + (0.5f * itemW * out.getScaleX());
                assertTrue(
                        "Deck card " + depth + " must peek past previous card",
                        trailingEdge > prevTrailingEdge + 1f);
                assertTrue("Deck zOrder must decrease with depth", out.getZOrder() < prevZ);
                prevTrailingEdge = trailingEdge;
                prevZ = out.getZOrder();
            }

            // RTL horizontal mirrors cleanly: cards 1, 2, 3 sit at c < 0 and peek strictly leftward
            // past Card 0's left edge with negated fan rotation.
            float prevLeftEdge = Float.POSITIVE_INFINITY;
            for (int depth = 0; depth < 4; depth++) {
                final float c = -depth * pitch;
                deck.evaluateRawWithContext(
                        depth,
                        c / (viewportW * 0.5f),
                        c,
                        viewportW,
                        itemW,
                        false,
                        false,
                        true,
                        density,
                        out);
                assertTrue(out.isVisible());
                final float visualCenter = c + out.getTranslationX();
                final float leftEdge = visualCenter - (0.5f * itemW * out.getScaleX());
                assertTrue(leftEdge < prevLeftEdge - 1f);
                if (depth > 0) {
                    assertTrue(out.getRotationZ() < 0f);
                }
                prevLeftEdge = leftEdge;
            }
        }

        // Smooth peel alpha down to 0 and RTL peel rotation mirroring.
        deck.evaluateRawWithContext(
                0, -0.5f, -262.5f, 1080f, 525f, false, false, false, 2.625f, out);
        assertTrue(out.isVisible());
        assertEquals(0.5f, out.getAlpha(), 0.01f);
        assertTrue(out.getRotationZ() < 0f);

        deck.evaluateRawWithContext(
                0, -0.95f, -498.75f, 1080f, 525f, false, false, false, 2.625f, out);
        assertTrue(out.isVisible());
        assertEquals(0.05f, out.getAlpha(), 0.01f);

        deck.evaluateRawWithContext(0, -1f, -525f, 1080f, 525f, false, false, false, 2.625f, out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);

        // RTL peel moves rightward (c > 0) and rotates positive Z.
        deck.evaluateRawWithContext(0, 0.5f, 262.5f, 1080f, 525f, false, false, true, 2.625f, out);
        assertTrue(out.isVisible());
        assertEquals(0.5f, out.getAlpha(), 0.01f);
        assertTrue(out.getRotationZ() > 0f);
    }

    @Test
    public void coverFlow3DGeometryInvariantsMonotonicOrderAndPixel8Overlap() {
        final MotionTransform3D.InternalSpatialEvaluator defaultFlow =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.coverFlow3D();
        final MotionTransform3D.InternalSpatialEvaluator extremeFlow =
                (MotionTransform3D.InternalSpatialEvaluator)
                        CardTransformPresets.coverFlow3D(75f, 0.6f, 0.5f, 1.5f, 0.4f, 8f);
        final MotionTransform3D out = new MotionTransform3D();

        final float[][] configs = {
            {1080f, 525f},
            {1080f, 1080f},
            {400f, 200f},
            {1600f, 525f},
        };
        for (final MotionTransform3D.InternalSpatialEvaluator policy :
                new MotionTransform3D.InternalSpatialEvaluator[] {defaultFlow, extremeFlow}) {
            for (final float[] cfg : configs) {
                final float viewportW = cfg[0];
                final float itemW = cfg[1];
                final float halfW = viewportW * 0.5f;
                float prevVisualX = Float.NEGATIVE_INFINITY;
                for (int step = -24; step <= 24; step++) {
                    final float c = (step / 20f) * halfW;
                    policy.evaluateRawWithContext(
                            0, c / halfW, c, viewportW, itemW, false, false, false, 2.625f, out);
                    assertTrue(out.isVisible());
                    final float visualX = c + out.getTranslationX();
                    assertTrue(
                            "CoverFlow3D fold-back detected at c="
                                    + c
                                    + ": "
                                    + prevVisualX
                                    + " -> "
                                    + visualX,
                            visualX > prevVisualX);
                    prevVisualX = visualX;
                }
            }
        }

        // Pixel 8 shelf (W=1080, w=525, gap=32): Card 1 at rest (c=557) tucks cleanly behind
        // Card 0 (right edge +262.5) with tight overlap and stays strictly right of center.
        defaultFlow.evaluateRawWithContext(
                1, 1f, 557f, 1080f, 525f, false, false, false, 2.625f, out);
        final float card1VisualCenter = 557f + out.getTranslationX();
        final float card1ProjHalfW =
                525f
                        * 0.5f
                        * out.getScaleX()
                        * (float) Math.cos(Math.toRadians(Math.abs(out.getRotationY())));
        final float card1LeftEdge = card1VisualCenter - card1ProjHalfW;
        assertTrue(card1VisualCenter > 262.5f);
        assertTrue("Expected tight overlap behind Card 0", card1LeftEdge < 262.5f);
        assertTrue("Card 1 must not cross behind Card 0 center", card1LeftEdge > 0f);
    }
}
