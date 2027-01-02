// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.assertIdentityTransform3D;
import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.assertThrowsIllegalArgument;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class SpatialMotionPresetsEvaluationTest {

    @Test
    public void coverFlow3DHorizontalVerticalTrigPullAndReducedMotion() {
        final SpatialMotionPolicy policy =
                CardTransformPresets.coverFlow3D(45f, 0.75f, 0.5f, 0.5f, 0.4f, 9f);
        final MotionTransform3D out = new MotionTransform3D();

        // Center card: scale=1, alpha=1, rot=0, pull=0, zOrder=1, dim=0, specular=0.14.
        policy.evaluate(new ItemMotionPose(2, 0f, 0f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getTranslationX(), 0.001f);
        assertEquals(0f, out.getRotationY(), 0.001f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(1f, out.getAlpha(), 0.001f);
        assertEquals(1f, out.getZOrder(), 0.001f);
        assertEquals(0f, out.getDimAlpha(), 0.001f);
        assertEquals(0.14f, out.getSpecularIntensity(), 0.001f);
        assertEquals(9f, out.getCameraDistanceMultiplier(), 0.001f);
        assertTrue(out.isVisible());

        // Horizontal right card (p = +0.5): rotationY = -22.5, inward pull < 0, dim = 0.2.
        policy.evaluate(new ItemMotionPose(3, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        final float cos225 = (float) Math.cos(Math.toRadians(22.5));
        final float expectedPull = -((1f - (0.875f * cos225)) + (0.5f * 0.5f)) * 100f;
        assertEquals(-22.5f, out.getRotationY(), 0.01f);
        assertEquals(0f, out.getRotationX(), 0.001f);
        assertEquals(expectedPull, out.getTranslationX(), 0.01f);
        assertTrue(out.getTranslationX() < 0f);
        assertEquals(0.875f, out.getScaleX(), 0.001f);
        assertEquals(0.75f, out.getAlpha(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertEquals(0.2f, out.getDimAlpha(), 0.001f);
        assertEquals(0f, out.getSpecularIntensity(), 0.001f);

        // Horizontal left card (p = -0.5): symmetric positive rotationY and positive inward pull.
        policy.evaluate(new ItemMotionPose(1, -100f, -0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(22.5f, out.getRotationY(), 0.01f);
        assertEquals(-expectedPull, out.getTranslationX(), 0.01f);
        assertTrue(out.getTranslationX() > 0f);

        // Vertical orientation uses rotationX and translationY!
        policy.evaluate(new ItemMotionPose(3, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(22.5f, out.getRotationX(), 0.01f);
        assertEquals(0f, out.getRotationY(), 0.001f);
        assertEquals(expectedPull, out.getTranslationY(), 0.01f);
        assertEquals(0f, out.getTranslationX(), 0.001f);

        // Reduced motion returns clean identity.
        policy.evaluate(new ItemMotionPose(3, 100f, 0.5f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);
    }

    @Test
    public void cylindricalWheelTrigBackFaceCullingAndReducedMotion() {
        final SpatialMotionPolicy wheel =
                CardTransformPresets.cylindricalWheel(300f, 120f, 0.7f, true, 8f);
        final MotionTransform3D out = new MotionTransform3D();

        // Center (c = 0): theta = 0, scale = 1, alpha = 1, zOrder = 1, visible = true.
        wheel.evaluate(new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getTranslationX(), 0.01f);
        assertEquals(0f, out.getRotationY(), 0.01f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(1f, out.getAlpha(), 0.001f);
        assertEquals(1f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());

        // Arc-length coupled mid-arc (c = 300 * pi/3 -> theta = 60 deg):
        // R*sin(60) - c wraps inward, convex drum rotY = +60, full minScale range, z = cos(60).
        final double rad60 = Math.toRadians(60.0);
        final float centerDist60 = (float) (300.0 * rad60);
        wheel.evaluate(new ItemMotionPose(1, centerDist60, 1f, 1f, 400f, 0f, false, false), out);
        final float expectedTx = (float) (300.0 * Math.sin(rad60)) - centerDist60;
        final float expectedScale = 0.7f + (0.3f * (float) Math.cos(rad60));
        assertEquals(expectedTx, out.getTranslationX(), 0.05f);
        assertTrue(out.getTranslationX() < 0f);
        assertEquals(60f, out.getRotationY(), 0.05f);
        assertEquals(expectedScale, out.getScaleX(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertEquals(0.5f, out.getAlpha(), 0.001f);
        assertTrue(out.isVisible());

        // Vertical orientation uses convex drum rotationX = -60 and translationY.
        wheel.evaluate(new ItemMotionPose(1, centerDist60, 1f, 1f, 400f, 0f, true, false), out);
        assertEquals(expectedTx, out.getTranslationY(), 0.05f);
        assertEquals(-60f, out.getRotationX(), 0.05f);

        // Past 90 deg (c = 500 -> theta = 95.5 deg >= 90 deg): back-face culled!
        wheel.evaluate(new ItemMotionPose(2, 500f, 1f, 1f, 400f, 0f, false, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);
        assertEquals(-1f, out.getZOrder(), 0.001f);

        // Default overload auto-scales radius cleanly and reduced motion returns identity.
        final SpatialMotionPolicy defaultWheel = CardTransformPresets.cylindricalWheel();
        defaultWheel.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertTrue(out.isVisible());
        assertTrue(out.getRotationY() > 0f);
        defaultWheel.evaluate(new ItemMotionPose(1, 500f, 1f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);
    }

    @Test
    public void cardCubeBookFlipAndAccordionFoldEdgePivotsAndReducedMotion() {
        final MotionTransform3D out = new MotionTransform3D();

        // 1. cardCube: edge pivots 0f for t > 0, 1f for t < 0 in both horizontal and vertical.
        final SpatialMotionPolicy cube = CardTransformPresets.cardCube(8f, 0.4f);
        cube.evaluate(new ItemMotionPose(1, 200f, 1f, 0.5f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(0.5f, out.getPivotFractionY(), 0.001f);
        assertEquals(45f, out.getRotationY(), 0.01f);
        assertEquals(0.2f, out.getDimAlpha(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());

        cube.evaluate(new ItemMotionPose(0, -200f, -1f, 0.5f, 400f, 0f, false, false), out);
        assertEquals(1f, out.getPivotFractionX(), 0.001f);
        assertEquals(-45f, out.getRotationY(), 0.01f);
        assertTrue(out.isVisible());

        cube.evaluate(new ItemMotionPose(1, 200f, 1f, 0.5f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getPivotFractionY(), 0.001f);
        assertEquals(-45f, out.getRotationX(), 0.01f);

        cube.evaluate(new ItemMotionPose(0, -200f, -1f, 0.5f, 400f, 0f, true, false), out);
        assertEquals(1f, out.getPivotFractionY(), 0.001f);
        assertEquals(45f, out.getRotationX(), 0.01f);

        cube.evaluate(new ItemMotionPose(2, 400f, 1f, 0f, 400f, 0f, false, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);

        cube.evaluate(new ItemMotionPose(1, 200f, 1f, 0.5f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 2. bookFlip: outgoing leaf (c <= 0) pivots on leading spine & lifts toward +Z; incoming
        // leaf (c > 0) sits flat underneath at center; back-face culls past 90 deg.
        final SpatialMotionPolicy book = CardTransformPresets.bookFlip(8f, 0.35f);
        book.evaluate(new ItemMotionPose(0, -50f, -0.25f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(-45f, out.getRotationY(), 0.01f);
        assertEquals(50f, out.getTranslationX(), 0.01f);
        assertEquals(1.75f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());
        assertTrue(out.getDimAlpha() > 0f);

        // Past 90 deg (c = -120, denom = 200 -> flip = 0.6 >= 0.5): back-face culled.
        book.evaluate(new ItemMotionPose(0, -120f, -0.6f, 1f, 400f, 0f, false, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);
        assertEquals(-1f, out.getZOrder(), 0.001f);

        // Incoming leaf (c = +100, denom = 200 -> u = 0.5): sits flat underneath at center.
        book.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(-100f, out.getTranslationX(), 0.01f);
        assertEquals(0f, out.getRotationY(), 0.001f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertTrue(out.isVisible());

        // Vertical outgoing leaf lifts bottom edge toward +Z (+rotationX).
        book.evaluate(new ItemMotionPose(0, -50f, -0.25f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getPivotFractionY(), 0.001f);
        assertEquals(45f, out.getRotationX(), 0.01f);
        assertEquals(50f, out.getTranslationY(), 0.01f);
        assertTrue(out.isVisible());

        book.evaluate(new ItemMotionPose(0, -120f, -0.6f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 3. accordionFold: alternating even (0f) / odd (1f) pivots, opposing +-65, free-edge pull.
        final SpatialMotionPolicy accordion = CardTransformPresets.accordionFold(8f, 0.35f);
        final float fullForeshorten = (float) ((1.0 - Math.cos(Math.toRadians(32.5))) * 200.0);

        // Even panel on right: left edge is the hinge facing center -> zero pull.
        accordion.evaluate(new ItemMotionPose(0, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(32.5f, out.getRotationY(), 0.01f);
        assertEquals(0f, out.getTranslationX(), 0.01f);

        // Odd panel on right: right edge is hinge, free left edge pulls inward by -foreshorten.
        accordion.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(1f, out.getPivotFractionX(), 0.001f);
        assertEquals(-32.5f, out.getRotationY(), 0.01f);
        assertEquals(-fullForeshorten, out.getTranslationX(), 0.05f);

        // Even panel on left: left edge is hinge, free right edge pulls inward by +foreshorten.
        accordion.evaluate(new ItemMotionPose(0, -100f, -0.5f, 1f, 400f, 0f, false, false), out);
        assertEquals(0f, out.getPivotFractionX(), 0.001f);
        assertEquals(32.5f, out.getRotationY(), 0.01f);
        assertEquals(fullForeshorten, out.getTranslationX(), 0.05f);

        // Vertical odd panel below center: bottom edge hinge, free top edge folds into -Z (+rotX).
        accordion.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(1f, out.getPivotFractionY(), 0.001f);
        assertEquals(32.5f, out.getRotationX(), 0.01f);
        assertEquals(-fullForeshorten, out.getTranslationY(), 0.05f);

        accordion.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);
    }

    @Test
    public void helixDepthWheelAndCardDeckStackAnchorCollapseAndReducedMotion() {
        final MotionTransform3D out = new MotionTransform3D();

        // 1. helixDepthWheel: cross-axis sin(p*pi/2)*radialOffset, focal scale, zOrder = 1 - |p|.
        final SpatialMotionPolicy helix = CardTransformPresets.helixDepthWheel(30f, 0.75f, 60f, 8f);
        helix.evaluate(new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, false, false), out);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertEquals(1f, out.getZOrder(), 0.001f);
        assertTrue(out.getSpecularIntensity() > 0f);

        helix.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false), out);
        final float expectedArc = (float) Math.sin(0.5 * Math.PI * 0.5) * 60f;
        assertEquals(expectedArc, out.getTranslationY(), 0.05f);
        assertTrue(out.getScaleX() < 1f && out.getScaleX() > 0.75f);
        assertEquals(0.5f, out.getZOrder(), 0.001f);
        assertTrue(out.getRotationZ() > 0f);
        assertEquals(-15f, out.getRotationY(), 0.01f);
        assertEquals(7.5f, out.getRotationX(), 0.01f);

        helix.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(expectedArc, out.getTranslationX(), 0.05f);
        assertEquals(15f, out.getRotationX(), 0.01f);
        assertEquals(-7.5f, out.getRotationY(), 0.01f);

        helix.evaluate(new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, true), out);
        assertIdentityTransform3D(out, false);

        // 2. cardDeckStack: anchor collapse for signedDepth >= 0, leading peel for signedDepth < 0.
        final SpatialMotionPolicy deck = CardTransformPresets.cardDeckStack(4, 0.06f, 20f, 3f);

        // Front card (c = 0): scale = 1, translation = 0, zOrder = 4, rotZ = 0.
        deck.evaluate(new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertEquals(1f, out.getScaleX(), 0.001f);
        assertEquals(4f, out.getZOrder(), 0.001f);
        assertEquals(0f, out.getRotationZ(), 0.001f);
        assertTrue(out.isVisible());

        // Depth 1 (c = 200, itemExtent = 200 -> signedDepth = 1): scale = 0.94,
        // anchorShift = -200 + 20 + 0.5 * 200 * 0.06 = -174 (protrudes exact 20px past front card).
        deck.evaluate(new ItemMotionPose(1, 200f, 1f, 1f, 400f, 0f, true, false), out);
        assertEquals(-174f, out.getTranslationY(), 0.01f);
        assertEquals(0.94f, out.getScaleX(), 0.001f);
        assertEquals(3f, out.getZOrder(), 0.001f);
        assertEquals(3f, out.getRotationZ(), 0.01f);
        assertEquals(1f - (0.35f / 4f), out.getAlpha(), 0.001f);
        assertTrue(out.isVisible());

        // Beyond visibleDepth (c = 800, signedDepth = 4): culled cleanly.
        deck.evaluate(new ItemMotionPose(4, 800f, 1f, 0f, 400f, 0f, true, false), out);
        assertFalse(out.isVisible());
        assertEquals(0f, out.getAlpha(), 0.001f);

        // Peeling card (c = -100, signedDepth = -0.5): frontmost zOrder > 4, smooth alpha = 0.5.
        deck.evaluate(new ItemMotionPose(0, -100f, -0.5f, 1f, 400f, 0f, true, false), out);
        assertEquals(0f, out.getTranslationY(), 0.001f);
        assertTrue(out.getZOrder() > 4f);
        assertTrue(out.getRotationZ() < 0f);
        assertEquals(0.5f, out.getAlpha(), 0.001f);
        assertTrue(out.isVisible());

        // Reduced motion: identity transforms, dim=0, specular=0, visible=true, keeps deck zOrder.
        deck.evaluate(new ItemMotionPose(1, 200f, 1f, 1f, 400f, 0f, true, true), out);
        assertIdentityTransform3D(out, true);
        assertEquals(3f, out.getZOrder(), 0.001f);
    }

    @Test
    public void helixDepthWheelSymmetrizesAxesAndScalesDefaultOffsetWithDensity() {
        final MotionTransform3D.InternalSpatialEvaluator defaultHelix =
                (MotionTransform3D.InternalSpatialEvaluator) CardTransformPresets.helixDepthWheel();
        final MotionTransform3D.InternalSpatialEvaluator explicitHelix =
                (MotionTransform3D.InternalSpatialEvaluator)
                        CardTransformPresets.helixDepthWheel(28f, 0.78f, 48f, 8f);
        final MotionTransform3D hOut = new MotionTransform3D();
        final MotionTransform3D vOut = new MotionTransform3D();

        // Symmetrized axes: horizontal rotationX magnitude matches vertical rotationY magnitude.
        defaultHelix.evaluateRawWithContext(
                1, 0.5f, 200f, 1080f, 525f, false, false, false, 2.625f, hOut);
        defaultHelix.evaluateRawWithContext(
                1, 0.5f, 200f, 1080f, 525f, true, false, false, 2.625f, vOut);
        assertEquals(Math.abs(vOut.getRotationX()), Math.abs(hOut.getRotationY()), 0.01f);
        assertEquals(Math.abs(vOut.getRotationY()), Math.abs(hOut.getRotationX()), 0.01f);
        assertTrue(hOut.getRotationX() > 0f);
        assertTrue(vOut.getRotationY() < 0f);

        // Default overload scales radialOffsetPx with display density; explicit overload stays
        // fixed in pixels.
        defaultHelix.evaluateRawWithContext(
                1, 1f, 540f, 1080f, 525f, false, false, false, 1.0f, hOut);
        final float arcAt1x = hOut.getTranslationY();
        defaultHelix.evaluateRawWithContext(
                1, 1f, 540f, 1080f, 525f, false, false, false, 2.625f, hOut);
        assertEquals(arcAt1x * 2.625f, hOut.getTranslationY(), 0.05f);

        explicitHelix.evaluateRawWithContext(
                1, 1f, 540f, 1080f, 525f, false, false, false, 2.625f, hOut);
        assertEquals(48f, hOut.getTranslationY(), 0.01f);
    }

    @Test
    public void presetFactoriesValidateInvalidParameters() {
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.coverFlow3D(-1f, 0.8f, 0.5f, 0.4f, 0.3f, 8f));
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.coverFlow3D(30f, 0f, 0.5f, 0.4f, 0.3f, 8f));
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.coverFlow3D(30f, 0.8f, 1.2f, 0.4f, 0.3f, 8f));
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.cylindricalWheel(0f, 90f, 0.7f, true, 8f));
        assertThrowsIllegalArgument(
                () -> CardTransformPresets.cylindricalWheel(200f, 0f, 0.7f, true, 8f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.cardCube(0f, 0.3f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.bookFlip(8f, 1.5f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.accordionFold(Float.NaN, 0.3f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.helixDepthWheel(-5f, 0.8f, 40f, 8f));
        assertThrowsIllegalArgument(() -> CardTransformPresets.cardDeckStack(0, 0.06f, 20f, 2f));
    }
}
