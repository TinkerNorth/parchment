// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.graphics.TransformOrigin
import mobi.parchment.compose.lazy.DeckVisualConfig
import mobi.parchment.compose.lazy.MutableSpatialPose
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.internal.motion.AccordionFoldPolicy
import mobi.parchment.compose.lazy.internal.motion.ArcPathPolicy
import mobi.parchment.compose.lazy.internal.motion.BookFlipPolicy
import mobi.parchment.compose.lazy.internal.motion.CardCubePolicy
import mobi.parchment.compose.lazy.internal.motion.CardDeckStackPolicy
import mobi.parchment.compose.lazy.internal.motion.CoverFlowPolicy
import mobi.parchment.compose.lazy.internal.motion.CylindricalWheelPolicy
import mobi.parchment.compose.lazy.internal.motion.HelixDepthWheelPolicy
import mobi.parchment.compose.lazy.internal.motion.StackedCardsPolicy
import mobi.parchment.compose.lazy.withClip
import mobi.parchment.compose.lazy.withDimAlpha
import mobi.parchment.compose.lazy.withShadowElevation
import mobi.parchment.compose.lazy.withSpecularIntensity
import mobi.parchment.compose.lazy.withTransformOrigin
import mobi.parchment.compose.lazy.withVisible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

public class SpatialMotionPoliciesDirectBranchTest {
    private fun assertReflexiveEquals(value: Any) {
        val alias: Any = value
        assertTrue(value == alias)
        assertEquals(value.hashCode(), alias.hashCode())
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected IllegalArgumentException but got $error", error is IllegalArgumentException)
    }

    private fun pose(block: MutableSpatialPose.() -> Unit = {}): MutableSpatialPose =
        MutableSpatialPose().apply {
            itemIndex = 0
            centerDistancePx = 80f
            normalizedProgress = 0.5f
            itemExtentPx = 120
            viewportExtentPx = 360
            orientation = Orientation.Horizontal
            block()
        }

    @Test
    public fun arcPathAndCoverFlowPoliciesCoverDirectEvalAndEquality() {
        val scope = ParchmentMotionTransformScope()
        val arcBadRadius = ArcPathPolicy(0f, 12f)
        val arcBadNan = ArcPathPolicy(Float.NaN, 12f)
        val arcBadRot = ArcPathPolicy(200f, Float.NaN)
        val arcValid = ArcPathPolicy(200f, 15f)
        val arcPose = ParchmentMotionPose(0, 80f, 0.5f, 1f, 360, false)
        assertEquals(ParchmentTransformResult.Identity, arcBadRadius.evaluate(arcPose))
        assertEquals(ParchmentTransformResult.Identity, arcBadNan.evaluate(arcPose))
        assertEquals(ParchmentTransformResult.Identity, arcBadRot.evaluate(arcPose))
        scope.reset()
        with(arcBadRadius) { scope.evaluateDirect(pose()) }
        assertEquals(0f, scope.rotationZ, 0f)
        with(arcValid) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(0f, scope.rotationZ, 0f)
        with(arcValid) { scope.evaluateDirect(pose { orientation = Orientation.Vertical }) }
        assertTrue(scope.translationX > 0f)
        assertTrue(scope.rotationZ < 0f)
        scope.reset()
        with(arcValid) { scope.evaluateDirect(pose { orientation = Orientation.Horizontal }) }
        assertTrue(scope.translationY > 0f)
        assertTrue(scope.rotationZ > 0f)
        assertReflexiveEquals(arcValid)
        assertFalse(arcValid.equals("x"))
        assertNotEquals(arcValid, ArcPathPolicy(250f, 15f))
        assertNotEquals(arcValid, ArcPathPolicy(200f, 20f))

        val cf = CoverFlowPolicy(40f, 0.8f, 0.5f, 12f)
        scope.reset()
        with(cf) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(1f, scope.scaleX, 0f)
        with(cf) { scope.evaluateDirect(pose { orientation = Orientation.Vertical }) }
        assertTrue(scope.rotationX != 0f)
        assertEquals(0f, scope.rotationY, 0f)
        scope.reset()
        with(cf) { scope.evaluateDirect(pose { orientation = Orientation.Horizontal }) }
        assertTrue(scope.rotationY != 0f)
        assertEquals(0f, scope.rotationX, 0f)
        assertReflexiveEquals(cf)
        assertFalse(cf.equals("x"))
        assertNotEquals(cf, CoverFlowPolicy(30f, 0.8f, 0.5f, 12f))
        assertNotEquals(cf, CoverFlowPolicy(40f, 0.7f, 0.5f, 12f))
        assertNotEquals(cf, CoverFlowPolicy(40f, 0.8f, 0.4f, 12f))
        assertNotEquals(cf, CoverFlowPolicy(40f, 0.8f, 0.5f, 16f))
    }

    @Test
    public fun stackedCardsPolicyCoversDirectEvalAndEquality() {
        val scope = ParchmentMotionTransformScope()
        val stack = StackedCardsPolicy(3, 0.08f, 18f)
        scope.reset()
        with(stack) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(1f, scope.alpha, 0f)
        with(stack) {
            scope.evaluateDirect(
                pose {
                    normalizedProgress = -0.4f
                    orientation = Orientation.Vertical
                },
            )
        }
        assertTrue(scope.zIndex > 3f)
        with(stack) {
            scope.evaluateDirect(
                pose {
                    normalizedProgress = 0.5f
                    orientation = Orientation.Vertical
                    reverseLayout = true
                },
            )
        }
        assertTrue(scope.alpha in 0f..1f)
        with(stack) {
            scope.evaluateDirect(
                pose {
                    normalizedProgress = 1.0f
                    orientation = Orientation.Horizontal
                    isRtl = true
                },
            )
        }
        assertTrue(scope.alpha <= 1f)
        with(stack) {
            scope.evaluateDirect(
                pose {
                    normalizedProgress = 1.0f
                    orientation = Orientation.Horizontal
                },
            )
        }
        assertEquals(0f, scope.alpha, 0f)
        assertReflexiveEquals(stack)
        assertFalse(stack.equals("x"))
        assertNotEquals(stack, StackedCardsPolicy(4, 0.08f, 18f))
        assertNotEquals(stack, StackedCardsPolicy(3, 0.10f, 18f))
        assertNotEquals(stack, StackedCardsPolicy(3, 0.08f, 24f))
    }

    @Test
    public fun cylindricalWheelAndCardCubePoliciesCoverDirectEvalAndEquality() {
        val scope = ParchmentMotionTransformScope()
        // CylindricalWheelPolicy: auto/explicit radius, culled back-face, backFaceFade, orientations, equality.
        val wheelAuto = CylindricalWheelPolicy(0f, 75f, 0.7f, backFaceFade = true, cameraDistance = 12f)
        val wheelNan = CylindricalWheelPolicy(Float.NaN, 75f, 0.7f, backFaceFade = false, cameraDistance = 12f)
        val wheelFixed = CylindricalWheelPolicy(180f, 75f, 0.7f, backFaceFade = false, cameraDistance = 12f)
        with(wheelAuto) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(1f, scope.scaleX, 0f)
        with(wheelAuto) { scope.evaluateDirect(pose { centerDistancePx = 5000f }) }
        assertFalse(scope.visible)
        with(wheelFixed) { scope.evaluateDirect(pose { centerDistancePx = 40f }) }
        assertTrue(scope.visible)
        assertEquals(1f, scope.alpha, 0f)
        with(wheelNan) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = 40f
                    orientation = Orientation.Vertical
                },
            )
        }
        assertTrue(scope.visible)
        assertTrue(scope.rotationX != 0f)
        assertReflexiveEquals(wheelFixed)
        assertFalse(wheelFixed.equals("x"))
        assertNotEquals(wheelFixed, CylindricalWheelPolicy(200f, 75f, 0.7f, false, 12f))
        assertNotEquals(wheelFixed, CylindricalWheelPolicy(180f, 60f, 0.7f, false, 12f))
        assertNotEquals(wheelFixed, CylindricalWheelPolicy(180f, 75f, 0.6f, false, 12f))
        assertNotEquals(wheelFixed, CylindricalWheelPolicy(180f, 75f, 0.7f, true, 12f))
        assertNotEquals(wheelFixed, CylindricalWheelPolicy(180f, 75f, 0.7f, false, 16f))
    }

    @Test
    public fun cardCubePolicyCoversDirectEvalAndEquality() {
        val scope = ParchmentMotionTransformScope()
        // CardCubePolicy: reducedMotion, culled, negative/zero/positive t across orientations, equality.
        val cube = CardCubePolicy(14f, 0.35f)
        with(cube) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(1f, scope.alpha, 0f)
        with(cube) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = 500f
                    itemExtentPx = 100
                    viewportExtentPx = 200
                },
            )
        }
        assertFalse(scope.visible)
        for (dist in floatArrayOf(-50f, 0f, 50f)) {
            with(cube) { scope.evaluateDirect(pose { centerDistancePx = dist }) }
            assertTrue(scope.visible)
            with(cube) {
                scope.evaluateDirect(
                    pose {
                        centerDistancePx = dist
                        orientation = Orientation.Vertical
                    },
                )
            }
            assertTrue(scope.visible)
        }
        assertReflexiveEquals(cube)
        assertFalse(cube.equals("x"))
        assertNotEquals(cube, CardCubePolicy(16f, 0.35f))
        assertNotEquals(cube, CardCubePolicy(14f, 0.25f))
    }

    @Test
    public fun bookFlipAndAccordionFoldPoliciesCoverDirectEvalAndEquality() {
        val scope = ParchmentMotionTransformScope()
        // BookFlipPolicy: fallback extent, outgoing & underlying ranges, orientations, RTL/reverse, equality.
        val book = BookFlipPolicy(14f, 0.4f)
        with(book) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(1f, scope.alpha, 0f)
        with(book) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = -40f
                    itemExtentPx = 0
                    viewportExtentPx = 200
                },
            )
        }
        assertTrue(scope.visible)
        with(book) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = -150f
                    itemExtentPx = 200
                    orientation = Orientation.Vertical
                    reverseLayout = true
                },
            )
        }
        assertTrue(scope.visible)
        with(book) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = -150f
                    itemExtentPx = 200
                },
            )
        }
        assertFalse(scope.visible)
        with(book) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = 250f
                    itemExtentPx = 200
                },
            )
        }
        assertFalse(scope.visible)
        with(book) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = 60f
                    itemExtentPx = 200
                    orientation = Orientation.Vertical
                },
            )
        }
        assertTrue(scope.visible)
        assertReflexiveEquals(book)
        assertFalse(book.equals("x"))
        assertNotEquals(book, BookFlipPolicy(18f, 0.4f))
        assertNotEquals(book, BookFlipPolicy(14f, 0.2f))
    }

    @Test
    public fun accordionFoldPolicyCoversDirectEvalAndEquality() {
        val scope = ParchmentMotionTransformScope()
        // AccordionFoldPolicy: resolveFoldExtent fallbacks, even/odd index, orientations, equality.
        val fold = AccordionFoldPolicy(14f, 0.3f)
        with(fold) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(1f, scope.alpha, 0f)
        with(fold) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = -40f
                    itemExtentPx = 0
                    viewportExtentPx = 200
                },
            )
        }
        assertTrue(scope.translationX >= 0f)
        with(fold) {
            scope.evaluateDirect(
                pose {
                    itemIndex = 1
                    centerDistancePx = 40f
                    itemExtentPx = 0
                    viewportExtentPx = 0
                    orientation = Orientation.Vertical
                },
            )
        }
        assertTrue(scope.visible)
        with(fold) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = 40f
                    itemExtentPx = 100
                    viewportExtentPx = 200
                    orientation = Orientation.Vertical
                },
            )
        }
        assertEquals(0f, scope.translationY, 0f)
        assertReflexiveEquals(fold)
        assertFalse(fold.equals("x"))
        assertNotEquals(fold, AccordionFoldPolicy(18f, 0.3f))
        assertNotEquals(fold, AccordionFoldPolicy(14f, 0.1f))
    }

    @Test
    public fun helixDepthWheelAndCardDeckPoliciesCoverDirectEvalAndEquality() {
        val scope = ParchmentMotionTransformScope()
        val helix = HelixDepthWheelPolicy(28f, 0.78f, 24f, 14f)
        with(helix) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(1f, scope.scaleX, 0f)
        with(helix) { scope.evaluateDirect(pose()) }
        assertTrue(scope.rotationY != 0f)
        with(helix) { scope.evaluateDirect(pose { orientation = Orientation.Vertical }) }
        assertTrue(scope.rotationX != 0f)
        assertReflexiveEquals(helix)
        assertFalse(helix.equals("x"))
        assertNotEquals(helix, HelixDepthWheelPolicy(20f, 0.78f, 24f, 14f))
        assertNotEquals(helix, HelixDepthWheelPolicy(28f, 0.70f, 24f, 14f))
        assertNotEquals(helix, HelixDepthWheelPolicy(28f, 0.78f, 30f, 14f))
        assertNotEquals(helix, HelixDepthWheelPolicy(28f, 0.78f, 24f, 18f))
    }

    @Test
    public fun cardDeckStackPolicyCoversDirectEvalAndEquality() {
        val scope = ParchmentMotionTransformScope()
        val deck = CardDeckStackPolicy(3, 0.06f, 16f, 4f)
        with(deck) { scope.evaluateDirect(pose { reducedMotion = true }) }
        assertEquals(1f, scope.scaleX, 0f)
        with(deck) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = -40f
                    itemExtentPx = 100
                },
            )
        }
        assertTrue(scope.visible)
        with(deck) {
            scope.evaluateDirect(
                pose {
                    itemIndex = 1
                    centerDistancePx = -200f
                    itemExtentPx = 100
                },
            )
        }
        assertFalse(scope.visible)
        with(deck) {
            scope.evaluateDirect(
                pose {
                    itemIndex = 1
                    centerDistancePx = 80f
                    itemExtentPx = 100
                    orientation = Orientation.Vertical
                },
            )
        }
        assertTrue(scope.visible)
        with(deck) {
            scope.evaluateDirect(
                pose {
                    centerDistancePx = 400f
                    itemExtentPx = 100
                    isRtl = true
                },
            )
        }
        assertFalse(scope.visible)
        assertReflexiveEquals(deck)
        assertFalse(deck.equals("x"))
        assertNotEquals(deck, CardDeckStackPolicy(4, 0.06f, 16f, 4f))
        assertNotEquals(deck, CardDeckStackPolicy(3, 0.08f, 16f, 4f))
        assertNotEquals(deck, CardDeckStackPolicy(3, 0.06f, 20f, 4f))
        assertNotEquals(deck, CardDeckStackPolicy(3, 0.06f, 16f, 6f))
    }

    @Test
    public fun transformCopyExtensionsAndDeckVisualConfigCoverAllBranches() {
        // Exercise both clip (true/false) and visible (true/false) flag combinations across every with* extension.
        val baseClipFalseVisFalse = ParchmentTransformResult.Identity.withClip(false).withVisible(false)
        assertFalse(baseClipFalseVisFalse.clip)
        assertFalse(baseClipFalseVisFalse.visible)
        val baseClipTrueVisTrue = ParchmentTransformResult.Identity.withClip(true).withVisible(true)
        assertTrue(baseClipTrueVisTrue.clip)
        assertTrue(baseClipTrueVisTrue.visible)

        val originA = TransformOrigin(0f, 1f)
        val originB = TransformOrigin(1f, 0f)
        assertEquals(originA, baseClipFalseVisFalse.withTransformOrigin(originA).transformOrigin)
        assertEquals(originB, baseClipTrueVisTrue.withTransformOrigin(originB).transformOrigin)
        assertEquals(8f, baseClipFalseVisFalse.withShadowElevation(8f).shadowElevation, 0f)
        assertEquals(4f, baseClipTrueVisTrue.withShadowElevation(4f).shadowElevation, 0f)
        assertEquals(0.25f, baseClipFalseVisFalse.withDimAlpha(0.25f).dimAlpha, 1e-5f)
        assertEquals(0.5f, baseClipTrueVisTrue.withDimAlpha(0.5f).dimAlpha, 1e-5f)
        assertEquals(0.3f, baseClipFalseVisFalse.withSpecularIntensity(0.3f).specularIntensity, 1e-5f)
        assertEquals(0.7f, baseClipTrueVisTrue.withSpecularIntensity(0.7f).specularIntensity, 1e-5f)
        assertTrue(baseClipFalseVisFalse.withClip(true).clip)
        assertFalse(baseClipTrueVisTrue.withClip(false).clip)
        assertTrue(baseClipFalseVisFalse.withVisible(true).visible)
        assertFalse(baseClipTrueVisTrue.withVisible(false).visible)

        // DeckVisualConfig validation branches.
        val valid = DeckVisualConfig(3, 0.05f, 12f, 4f, 0.35f)
        assertEquals(3, valid.visibleDepth)
        assertThrowsIllegalArgument { DeckVisualConfig(0, 0.05f, 12f, 4f, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, -0.1f, 12f, 4f, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.6f, 12f, 4f, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, Float.NaN, 12f, 4f, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.05f, -1f, 4f, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.05f, Float.NaN, 4f, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.05f, Float.POSITIVE_INFINITY, 4f, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.05f, 12f, Float.NaN, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.05f, 12f, Float.POSITIVE_INFINITY, 0.35f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.05f, 12f, 4f, 0.05f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.05f, 12f, 4f, 0.99f) }
        assertThrowsIllegalArgument { DeckVisualConfig(3, 0.05f, 12f, 4f, Float.NaN) }
    }
}
