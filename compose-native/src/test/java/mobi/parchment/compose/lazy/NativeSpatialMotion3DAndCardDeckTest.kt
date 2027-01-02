// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.layout.ListMeasuredRow
import mobi.parchment.compose.lazy.internal.layout.MeasuredPage
import mobi.parchment.compose.lazy.internal.layout.PagerWindowCore
import mobi.parchment.compose.lazy.internal.layout.placeListRows
import mobi.parchment.compose.lazy.internal.motion.CardSurfaceDrawNode
import mobi.parchment.compose.lazy.internal.motion.CardTransformNode
import mobi.parchment.compose.lazy.internal.motion.resolveDeckExitTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeSpatialMotion3DAndCardDeckTest {
    private val allowAllSaverScope = SaverScope { true }

    @Test
    public fun transformResultAndMotionPoseExtensionsPreserveCoreAndSurfaceFields() {
        val origin = TransformOrigin(0f, 0.5f)
        val built =
            ParchmentTransformResult.Identity
                .withTransformOrigin(origin)
                .withShadowElevation(12f)
                .withClip(true)
                .withDimAlpha(1.5f)
                .withSpecularIntensity(-0.2f)
                .withVisible(false)
                .withScale(0.85f, 0.9f)
                .withZIndex(2.5f)

        assertEquals(origin, built.transformOrigin)
        assertEquals(12f, built.shadowElevation, 0f)
        assertTrue(built.clip)
        assertEquals(1f, built.dimAlpha, 0f)
        assertEquals(0f, built.specularIntensity, 0f)
        assertFalse(built.visible)
        assertEquals(0.85f, built.scaleX, 0f)
        assertEquals(0.9f, built.scaleY, 0f)
        assertEquals(2.5f, built.zIndex, 0f)

        val clampedShadow = ParchmentTransformResult.Identity.withShadowElevation(-4f)
        assertEquals(0f, clampedShadow.shadowElevation, 0f)
        assertNotEquals(built, built.withVisible(true))
        assertEquals(built, built.withDimAlpha(1f))
        assertEquals(built.hashCode(), built.withDimAlpha(1f).hashCode())

        val defaultPose = ParchmentMotionPose(1, 0f, 0f, 1f, 400, reducedMotion = false)
        assertEquals(Orientation.Vertical, defaultPose.orientation)
        assertEquals(0, defaultPose.itemExtentPx)
        assertEquals(0f, defaultPose.scrollVelocityPxPerSecond, 0f)

        val info = horizontalInfo(IntOffset(100, 0), IntSize(200, 300), IntSize(400, 300))
        val computed = requireNotNull(ParchmentMotionPose.compute(info, itemIndex = 0))
        assertEquals(Orientation.Horizontal, computed.orientation)
        assertEquals(200, computed.itemExtentPx)
        val enriched = computed.withContext(scrollVelocityPxPerSecond = 840f)
        assertEquals(840f, enriched.scrollVelocityPxPerSecond, 0f)
        assertEquals(Orientation.Horizontal, enriched.orientation)
    }

    @Test
    public fun parentDataCoexistsBetweenZIndexProviderAndAnimationSpecInBothOrders() {
        val density = Density(1f)
        val state = ParchmentState()
        val policy = ParchmentMotionPresets.coverFlow3D()
        val cardNode = CardTransformNode(state, itemIndex = 0, policy = policy, 0, cullOffscreen = false)
        val spec = ParchmentItemAnimationSpec(tween(120), tween(120), tween(120))
        val animNode = ParchmentItemAnimationNode(spec)
        val foreignParentData = Any()

        // Order A: animateItem outer, parchmentSpatialMotion inner, custom data deepest.
        val innerZ = with(cardNode) { density.modifyParentData(foreignParentData) }
        val outerAnim = with(animNode) { density.modifyParentData(innerZ) }
        assertTrue(outerAnim is ParchmentCompositeParentData)
        assertSame(spec, extractItemAnimationSpec(outerAnim))
        assertSame(cardNode, extractZIndexProvider(outerAnim))

        // Order B: parchmentSpatialMotion outer, animateItem inner, custom data deepest.
        val innerAnim = with(animNode) { density.modifyParentData(foreignParentData) }
        val outerZ = with(cardNode) { density.modifyParentData(innerAnim) }
        assertTrue(outerZ is ParchmentZIndexParentData)
        assertSame(spec, extractItemAnimationSpec(outerZ))
        assertSame(cardNode, extractZIndexProvider(outerZ))

        // Re-wrapping z-index provider replaces previous provider cleanly without nesting.
        val replacement = CardTransformNode(state, itemIndex = 1, policy = policy, 0, cullOffscreen = false)
        val replaced = with(replacement) { density.modifyParentData(outerZ) }
        assertSame(replacement, extractZIndexProvider(replaced))
        assertSame(spec, extractItemAnimationSpec(replaced))
    }

    @Test
    public fun parentPlacementPropagatesLiveZIndexAcrossListRowsAndStickyBase() {
        val state = threeCardHorizontalState()
        val placeables = buildCoverFlowPlaceables(state)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val animator = ParchmentItemAnimator(scope, graphicsContext = null)
            with(SpatialPlacementScope()) {
                placeListRows(
                    listOf(
                        ListMeasuredRow(0, 10L, placeables[0], IntOffset(-100, 0)),
                        ListMeasuredRow(1, 20L, placeables[1], IntOffset(100, 0)),
                        ListMeasuredRow(2, 30L, placeables[2], IntOffset(300, 0), zIndex = 2f),
                    ),
                    animator,
                )
            }
            assertEquals(1f, placeables[1].lastZIndex, 1e-4f)
            assertTrue(placeables[1].lastZIndex > placeables[0].lastZIndex)
            assertEquals(2f + placeables[0].lastZIndex, placeables[2].lastZIndex, 1e-4f)
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun pagerPlacementsAndAnimatedItemsPropagateLiveZIndexAndAnimationSpec() {
        val state = threeCardHorizontalState()
        val spec = ParchmentItemAnimationSpec(tween(100), tween(100), tween(100))
        val placeables = buildCoverFlowPlaceables(state, animationSpec = spec)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val animator = ParchmentItemAnimator(scope, graphicsContext = null)
            val pagerBatch =
                PagerWindowCore.collectPlacements(
                    measured =
                        listOf(
                            MeasuredPage(0, 10L, -100, 0, placeables[0]),
                            MeasuredPage(1, 20L, 100, 0, placeables[1]),
                            MeasuredPage(2, 30L, 300, 0, placeables[2]),
                        ),
                    viewportSize = IntSize(400, 300),
                    axisMask = 0,
                )
            assertEquals(3, pagerBatch.placedVisible.size)
            assertSame(spec, pagerBatch.animInputs[1].spec)
            LayoutPlacementCore.placeAnimatedItems(SpatialPlacementScope(), pagerBatch.placedVisible, animator)
            assertEquals(1f, placeables[1].lastZIndex, 1e-4f)
            assertTrue(placeables[1].lastZIndex > placeables[0].lastZIndex)
            assertTrue(placeables[1].lastZIndex > placeables[2].lastZIndex)
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun cardTransformNodeAndSurfaceDrawNodeHonorBackFaceCullDimAndSpecular() {
        val state = ParchmentState()
        val info = horizontalInfo(IntOffset(100, 0), IntSize(200, 100), IntSize(400, 100))
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)

        val hiddenPolicy = ParchmentSpatialMotionPolicy { visible = false }
        val cullNode = CardTransformNode(state, itemIndex = 0, policy = hiddenPolicy, 0, cullOffscreen = true)
        val culledPlaceable = SpatialRecordingPlaceable(200, 100, parentData = null)
        val measureScope = SpatialMeasureScope()
        val cullResult = with(cullNode) { measureScope.measure(SpatialMeasurable(culledPlaceable), Constraints()) }
        cullResult.placeChildren()
        assertEquals(0, culledPlaceable.placeCount)

        val hiddenDraw = CardSurfaceDrawNode(state, itemIndex = 0, policy = hiddenPolicy)
        val hiddenRecorder = SpatialContentDrawRecorder()
        hiddenRecorder.runDraw { with(hiddenDraw) { draw() } }
        assertEquals(0, hiddenRecorder.drawContentCalls)
        assertEquals(0, hiddenRecorder.drawnRectColors.size)

        val shadedPolicy =
            ParchmentSpatialMotionPolicy {
                transformOrigin = TransformOrigin(0f, 0.5f)
                shadowElevation = 8f
                clip = true
                dimAlpha = 0.35f
                specularIntensity = 0.14f
                visible = true
            }
        val layerNode = CardTransformNode(state, itemIndex = 0, policy = shadedPolicy, 0, cullOffscreen = false)
        val layerPlaceable = SpatialRecordingPlaceable(200, 100, parentData = null)
        val layerResult = with(layerNode) { measureScope.measure(SpatialMeasurable(layerPlaceable), Constraints()) }
        layerResult.placeChildren()
        val layer = GraphicsLayerScope()
        requireNotNull(layerPlaceable.lastLayerBlock).invoke(layer)
        assertEquals(TransformOrigin(0f, 0.5f), layer.transformOrigin)
        assertEquals(8f, layer.shadowElevation, 0f)
        assertTrue(layer.clip)

        val shadedDraw = CardSurfaceDrawNode(state, itemIndex = 0, policy = shadedPolicy)
        val shadedRecorder = SpatialContentDrawRecorder()
        shadedRecorder.runDraw { with(shadedDraw) { draw() } }
        assertEquals(1, shadedRecorder.drawContentCalls)
        assertEquals(4, shadedRecorder.drawnRectColors.size)
        assertEquals(0.35f, shadedRecorder.drawnRectColors[0].alpha, 0.02f)
    }

    @Test
    public fun coverFlow3DHonorsOrientationInwardPullShadingDirectParityAndReducedMotion() {
        val policy = ParchmentMotionPresets.coverFlow3D()
        val hCenter = pose(1, 0f, 0f, Orientation.Horizontal)
        val hLeft = pose(0, -200f, -0.5f, Orientation.Horizontal)
        val hRight = pose(2, 200f, 0.5f, Orientation.Horizontal)
        val vRight = pose(2, 200f, 0.5f, Orientation.Vertical)

        val center = evalScope(policy, hCenter)
        val left = evalScope(policy, hLeft)
        val right = evalScope(policy, hRight)
        val vertical = evalScope(policy, vRight)

        assertEquals(1f, center.scaleX, 1e-4f)
        assertEquals(1f, center.zIndex, 1e-4f)
        assertEquals(0f, center.dimAlpha, 1e-4f)
        assertTrue(center.specularIntensity > right.specularIntensity)
        assertTrue(center.zIndex > right.zIndex)
        assertEquals(21f, left.rotationY, 1e-3f)
        assertEquals(-21f, right.rotationY, 1e-3f)
        assertTrue(left.translationX > 0f)
        assertTrue(right.translationX < 0f)
        assertTrue(right.dimAlpha > 0f)
        assertEquals(21f, vertical.rotationX, 1e-3f)
        assertEquals(0f, vertical.rotationY, 1e-4f)
        assertTrue(vertical.translationY < 0f)

        assertDirectParity(policy, hRight)
        assertReducedMotionIdentity(policy, hRight)
    }

    @Test
    public fun cylindricalWheelHonorsTrigProjectionBackFaceCullAndReducedMotion() {
        val radius = 640f
        val wheel = ParchmentMotionPresets.cylindricalWheel(radiusPx = radius, maxArcDegrees = 85f, backFaceFade = true)
        val hMid = pose(1, 200f, 0.5f, Orientation.Horizontal)
        val mid = evalScope(wheel, hMid)
        val expectedRad = 200f / radius
        val expectedDeg = (expectedRad * 180.0 / PI).toFloat()
        assertEquals(radius * sin(expectedRad) - 200f, mid.translationX, 1e-2f)
        assertEquals(expectedDeg, mid.rotationY, 1e-3f)
        assertEquals(cos(expectedRad), mid.zIndex, 1e-4f)
        assertEquals(cos(expectedRad), mid.alpha, 1e-4f)
        assertTrue(mid.visible)

        val vMid = evalScope(wheel, pose(1, 200f, 0.5f, Orientation.Vertical))
        assertEquals(-expectedDeg, vMid.rotationX, 1e-3f)

        // Past maxArcDegrees triggers back-face culling cleanly.
        val pastHorizon = pose(3, 960f, 1f, Orientation.Horizontal)
        val culled = evalScope(wheel, pastHorizon)
        assertFalse(culled.visible)
        assertEquals(0f, culled.alpha, 0f)

        // Default auto-radius for viewport=800, item=200 is R=520; past 90 degrees (> 816.8px) culls.
        val wideWheel = ParchmentMotionPresets.cylindricalWheel(maxArcDegrees = 110f, backFaceFade = false)
        val wideEdge = pose(4, 820f, 1f, Orientation.Vertical)
        assertFalse(evalScope(wideWheel, wideEdge).visible)

        assertDirectParity(wheel, hMid)
        assertReducedMotionIdentity(wheel, hMid)
    }

    @Test
    public fun cardCubeBookFlipAndAccordionFoldHonorEdgePivotsBackFaceCullAndReducedMotion() {
        val cube = ParchmentMotionPresets.cardCube()
        val hLeft = pose(0, -400f, -1f, Orientation.Horizontal)
        val hRight = pose(1, 400f, 1f, Orientation.Horizontal)
        val vTop = pose(0, -400f, -1f, Orientation.Vertical)
        val vBottom = pose(1, 400f, 1f, Orientation.Vertical)

        val cubeLeft = evalScope(cube, hLeft)
        val cubeRight = evalScope(cube, hRight)
        assertEquals(TransformOrigin(1f, 0.5f), cubeLeft.transformOrigin)
        assertEquals(-45f, cubeLeft.rotationY, 1e-3f)
        assertEquals(TransformOrigin(0f, 0.5f), cubeRight.transformOrigin)
        assertEquals(45f, cubeRight.rotationY, 1e-3f)
        assertEquals(TransformOrigin(0.5f, 1f), evalScope(cube, vTop).transformOrigin)
        assertEquals(TransformOrigin(0.5f, 0f), evalScope(cube, vBottom).transformOrigin)
        assertReducedMotionIdentity(cube, hRight)

        val book = ParchmentMotionPresets.bookFlip()
        val flipping = pose(0, -50f, -0.125f, Orientation.Horizontal, itemExtent = 200)
        val past90 = pose(0, -120f, -0.3f, Orientation.Horizontal, itemExtent = 200)
        val underneath = pose(1, 100f, 0.25f, Orientation.Horizontal, itemExtent = 200)
        val flipScope = evalScope(book, flipping)
        val underScope = evalScope(book, underneath)
        assertEquals(TransformOrigin(0f, 0.5f), flipScope.transformOrigin)
        assertEquals(50f, flipScope.translationX, 1e-3f)
        assertEquals(-45f, flipScope.rotationY, 1e-3f)
        assertTrue(flipScope.visible)
        assertTrue(flipScope.zIndex > underScope.zIndex)
        assertFalse(evalScope(book, past90).visible)
        assertEquals(0f, underScope.rotationY, 1e-4f)
        assertTrue(underScope.dimAlpha > 0f)
        assertReducedMotionIdentity(book, flipping)

        val accordion = ParchmentMotionPresets.accordionFold()
        val evenRight = evalScope(accordion, pose(0, 200f, 0.5f, Orientation.Horizontal))
        val evenLeft = evalScope(accordion, pose(0, -200f, -0.5f, Orientation.Horizontal))
        val oddRight = evalScope(accordion, pose(1, 200f, 0.5f, Orientation.Horizontal))
        val oddLeft = evalScope(accordion, pose(1, -200f, -0.5f, Orientation.Horizontal))
        assertEquals(TransformOrigin(0f, 0.5f), evenRight.transformOrigin)
        assertEquals(TransformOrigin(1f, 0.5f), oddRight.transformOrigin)
        assertTrue(evenRight.rotationY > 0f && oddRight.rotationY < 0f)
        assertEquals(0f, evenRight.translationX, 1e-4f)
        assertTrue(evenLeft.translationX > 0f)
        assertTrue(oddRight.translationX < 0f)
        assertEquals(0f, oddLeft.translationX, 1e-4f)
        assertReducedMotionIdentity(accordion, hRight)
    }

    @Test
    public fun helixDepthWheelAndCardDeckStackHonorHelixArcAnchorCollapseAndPeel() {
        val helix = ParchmentMotionPresets.helixDepthWheel(twistDegrees = 24f, depthScale = 0.76f, radialOffsetPx = 48f)
        val vOff = pose(2, 200f, 0.5f, Orientation.Vertical)
        val vCenter = pose(1, 0f, 0f, Orientation.Vertical)
        val helixCenter = evalScope(helix, vCenter)
        val helixOff = evalScope(helix, vOff)
        assertEquals(1f, helixCenter.zIndex, 1e-4f)
        assertEquals(0f, helixCenter.translationX, 1e-4f)
        assertTrue(helixOff.translationX > 0f)
        assertTrue(helixOff.scaleX < 1f && helixOff.scaleX > 0.76f)
        assertTrue(helixCenter.zIndex > helixOff.zIndex)
        assertDirectParity(helix, vOff)
        assertReducedMotionIdentity(helix, vOff)

        val deck =
            ParchmentMotionPresets.cardDeckStack(
                visibleDepth = 4,
                scaleStep = 0.05f,
                offsetStepPx = 22f,
                fanRotationDeg = 2.5f,
            )
        val front = pose(0, 0f, 0f, Orientation.Vertical)
        val behindOne = pose(1, 200f, 0.5f, Orientation.Vertical)
        val behindFour = pose(4, 800f, 1f, Orientation.Vertical)
        val peeling = pose(0, -100f, -0.25f, Orientation.Vertical)

        val frontOut = evalScope(deck, front)
        val oneOut = evalScope(deck, behindOne)
        val fourOut = evalScope(deck, behindFour)
        val peelOut = evalScope(deck, peeling)

        assertEquals(0f, frontOut.translationY, 1e-4f)
        assertEquals(-200f + 22f + 5f, oneOut.translationY, 1e-3f)
        assertEquals(0.95f, oneOut.scaleX, 1e-4f)
        assertEquals(-2.5f, oneOut.rotationZ, 1e-4f)
        assertTrue(frontOut.zIndex > oneOut.zIndex)
        assertFalse(fourOut.visible)
        assertEquals(0f, peelOut.translationY, 1e-4f)
        assertTrue(peelOut.zIndex > frontOut.zIndex)
        assertTrue(peelOut.alpha < 1f && peelOut.alpha > 0f)
        assertDirectParity(deck, behindOne)
        assertReducedMotionIdentity(deck, behindOne)
    }

    @Test
    public fun cardDeckStateHandlesDismissMultiStepUndoBringToFrontResetAndSaver() {
        val state = ParchmentCardDeckState(initialTopIndex = 0)
        assertEquals(0, state.topIndex)
        assertFalse(state.canUndo)
        assertEquals(0, state.dismissedCount)
        assertFalse(state.undo())

        state.dismiss(ParchmentCardSwipeDirection.RIGHT)
        state.dismiss(ParchmentCardSwipeDirection.LEFT)
        state.dismiss(ParchmentCardSwipeDirection.UP)
        assertEquals(3, state.topIndex)
        assertEquals(3, state.dismissedCount)
        assertTrue(state.canUndo)
        assertEquals(ParchmentCardSwipeDirection.UP, state.lastDismissedDirection)

        val savedBundle = with(ParchmentCardDeckState.Saver) { allowAllSaverScope.save(state) }
        assertNotNull(savedBundle)
        val restored = requireNotNull(ParchmentCardDeckState.Saver.restore(requireNotNull(savedBundle)))
        assertEquals(3, restored.topIndex)
        assertEquals(3, restored.dismissedCount)
        assertTrue(restored.canUndo)

        assertTrue(restored.undo())
        assertEquals(2, restored.topIndex)
        assertTrue(restored.undo())
        assertEquals(1, restored.topIndex)
        assertTrue(restored.undo())
        assertEquals(0, restored.topIndex)
        assertFalse(restored.canUndo)
        assertFalse(restored.undo())

        state.bringToFront(7)
        assertEquals(7, state.topIndex)
        assertEquals(3, state.dismissedCount)

        state.reset(topIndex = 2)
        assertEquals(2, state.topIndex)
        assertEquals(0, state.dismissedCount)
        assertFalse(state.canUndo)
    }

    @Test
    public fun cardDeckThresholdMathLazyWindowAndAccessibilityActionsWorkEndToEnd() {
        val state = ParchmentCardDeckState(initialTopIndex = 0)
        state.updateDrag(offsetX = 160f, offsetY = 20f, deckWidthPx = 400f, deckHeightPx = 600f)
        assertEquals(0.4f, state.swipeProgressX, 1e-4f)
        assertEquals(ParchmentCardSwipeDirection.RIGHT, state.activeSwipeDirection)

        state.updateDrag(offsetX = 4f, offsetY = -4f, deckWidthPx = 400f, deckHeightPx = 600f)
        assertNull(state.activeSwipeDirection)

        val allDirs = ALL_DECK_SWIPE_DIRECTIONS
        val horizOnly =
            ParchmentCardSwipeDirections(
                ParchmentCardSwipeDirection.LEFT,
                ParchmentCardSwipeDirection.RIGHT,
            )
        val overDist = DeckReleaseSample(160f, 0f, 0f, 0f, 400f, 600f)
        val underDist = DeckReleaseSample(100f, 0f, 0f, 0f, 400f, 600f)
        val fastFling = DeckReleaseSample(40f, 0f, -1_200f, 0f, 400f, 600f)
        val cancelFling = DeckReleaseSample(160f, 0f, -1_200f, 0f, 400f, 600f)
        val upSwipe = DeckReleaseSample(0f, -260f, 0f, 0f, 400f, 600f)

        assertEquals(ParchmentCardSwipeDirection.RIGHT, resolveDeckCommitDirection(overDist, 0.38f, allDirs))
        assertNull(resolveDeckCommitDirection(underDist, 0.38f, allDirs))
        assertEquals(ParchmentCardSwipeDirection.LEFT, resolveDeckCommitDirection(fastFling, 0.38f, allDirs))
        assertNull(resolveDeckCommitDirection(cancelFling, 0.38f, allDirs))
        assertEquals(ParchmentCardSwipeDirection.UP, resolveDeckCommitDirection(upSwipe, 0.38f, allDirs))
        assertNull(resolveDeckCommitDirection(upSwipe, 0.38f, horizOnly))

        assertEquals(4, computeDeckVisibleCount(topIndex = 0, itemCount = 10_000, visibleDepth = 3))
        assertEquals(2, computeDeckVisibleCount(topIndex = 9_998, itemCount = 10_000, visibleDepth = 3))
        assertEquals(0, computeDeckVisibleCount(topIndex = 10_000, itemCount = 10_000, visibleDepth = 3))
        assertTrue(resolveDeckExitTarget(ParchmentCardSwipeDirection.LEFT, 0f, 0f, 400f, 600f).x < -400f)
        assertTrue(resolveDeckExitTarget(ParchmentCardSwipeDirection.RIGHT, 0f, 0f, 400f, 600f).x > 400f)
        assertTrue(resolveDeckExitTarget(ParchmentCardSwipeDirection.UP, 0f, 0f, 400f, 600f).y < -600f)
        assertTrue(resolveDeckExitTarget(ParchmentCardSwipeDirection.DOWN, 0f, 0f, 400f, 600f).y > 600f)

        val dismissedLog = ArrayList<Triple<Int, Long, ParchmentCardSwipeDirection>>()
        val topSlot = DeckCardSlotInfo(cardIndex = 0, cardKey = 100L, depth = 0, visibleCount = 4)
        val topActions =
            buildDeckAccessibilityActions(
                topSlot,
                state,
                horizOnly,
                onDismissed = { idx, key, dir ->
                    check(dismissedLog.add(Triple(idx, key, dir)))
                },
            )
        assertEquals(listOf("Dismiss left", "Dismiss right"), topActions.map { it.label })
        assertTrue(topActions[1].action())
        assertEquals(1, state.topIndex)
        assertEquals(listOf(Triple(0, 100L, ParchmentCardSwipeDirection.RIGHT)), dismissedLog)

        val undoActions = buildDeckAccessibilityActions(topSlot, state, horizOnly, onDismissed = null)
        assertTrue(undoActions.any { it.label == "Undo" })
        assertTrue(undoActions.first { it.label == "Undo" }.action())
        assertEquals(0, state.topIndex)

        val bgSlot = DeckCardSlotInfo(cardIndex = 2, cardKey = 102L, depth = 2, visibleCount = 4)
        val bgActions = buildDeckAccessibilityActions(bgSlot, state, allDirs, onDismissed = null)
        assertEquals(listOf("Bring to front"), bgActions.map { it.label })
        assertTrue(bgActions[0].action())
        assertEquals(2, state.topIndex)
    }
}

private fun threeCardHorizontalState(): ParchmentState {
    val state = ParchmentState()
    val items =
        listOf(
            ParchmentItemInfo(0, 10L, IntOffset(-100, 0), IntSize(200, 300)),
            ParchmentItemInfo(1, 20L, IntOffset(100, 0), IntSize(200, 300)),
            ParchmentItemInfo(2, 30L, IntOffset(300, 0), IntSize(200, 300)),
        )
    state.applyMeasureResult(
        ParchmentLayoutInfo(items, 0L, 400L, 3, IntSize(400, 300), Orientation.Horizontal),
        firstIndex = 0,
        firstOffset = 0,
        nextAnchor = null,
    )
    return state
}

private fun buildCoverFlowPlaceables(
    state: ParchmentState,
    animationSpec: ParchmentItemAnimationSpec? = null,
): List<SpatialRecordingPlaceable> {
    val density = Density(1f)
    val policy = ParchmentMotionPresets.coverFlow3D()
    val animNode = animationSpec?.let { ParchmentItemAnimationNode(it) }
    return List(3) { idx ->
        val cardNode = CardTransformNode(state, idx, policy, 0, cullOffscreen = false)
        val zData = with(cardNode) { density.modifyParentData(null) }
        val finalData = if (animNode != null) with(animNode) { density.modifyParentData(zData) } else zData
        SpatialRecordingPlaceable(200, 300, finalData)
    }
}

private fun horizontalInfo(
    offset: IntOffset,
    size: IntSize,
    viewport: IntSize,
): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, offset, size)),
        viewportStartOffset = 0L,
        viewportEndOffset = viewport.width.toLong(),
        totalItemsCount = 1,
        viewportSize = viewport,
        orientation = Orientation.Horizontal,
    )

private fun pose(
    index: Int,
    dist: Float,
    progress: Float,
    orientation: Orientation = Orientation.Horizontal,
    itemExtent: Int = 200,
): ParchmentMotionPose =
    ParchmentMotionPose(index, dist, progress, visibleFraction = 1f, viewportExtentPx = 800, reducedMotion = false)
        .withContext(orientation = orientation, itemExtentPx = itemExtent)

private fun evalScope(
    policy: ParchmentSpatialMotionPolicy,
    pose: ParchmentMotionPose,
): ParchmentMotionTransformScope {
    val scope = ParchmentMotionTransformScope()
    with(policy) { scope.evaluate(pose) }
    return scope
}

private fun assertDirectParity(
    policy: ParchmentSpatialMotionPolicy,
    pose: ParchmentMotionPose,
) {
    assertTrue(policy is DirectSpatialMotionPolicy)
    val expected = ParchmentTransformResult(evalScope(policy, pose))
    val scratch = MutableSpatialPose()
    scratch.itemIndex = pose.itemIndex
    scratch.centerDistancePx = pose.centerDistancePx
    scratch.normalizedProgress = pose.normalizedProgress
    scratch.visibleFraction = pose.visibleFraction
    scratch.viewportExtentPx = pose.viewportExtentPx
    scratch.reducedMotion = pose.reducedMotion
    scratch.orientation = pose.orientation
    scratch.itemExtentPx = pose.itemExtentPx
    scratch.scrollVelocityPxPerSecond = pose.scrollVelocityPxPerSecond
    scratch.isRtl = pose.isRtl
    scratch.reverseLayout = pose.reverseLayout
    val directScope = ParchmentMotionTransformScope()
    with(policy as DirectSpatialMotionPolicy) { directScope.evaluateDirect(scratch) }
    assertEquals(expected, ParchmentTransformResult(directScope))
}

private fun assertReducedMotionIdentity(
    policy: ParchmentSpatialMotionPolicy,
    basePose: ParchmentMotionPose,
) {
    val reduced =
        ParchmentMotionPose(
            itemIndex = basePose.itemIndex,
            centerDistancePx = basePose.centerDistancePx,
            normalizedProgress = basePose.normalizedProgress,
            visibleFraction = basePose.visibleFraction,
            viewportExtentPx = basePose.viewportExtentPx,
            reducedMotion = true,
        ).withContext(orientation = basePose.orientation, itemExtentPx = basePose.itemExtentPx)
    val dirty = ParchmentMotionTransformScope()
    dirty.rotationY = 45f
    dirty.dimAlpha = 0.5f
    dirty.visible = false
    with(policy) { dirty.evaluate(reduced) }
    assertEquals(ParchmentTransformResult.Identity, ParchmentTransformResult(dirty))
}

private class SpatialRecordingPlaceable(
    width: Int,
    height: Int,
    override val parentData: Any?,
) : Placeable() {
    var placeCount: Int = 0
        private set
    var lastOffset: IntOffset = IntOffset.Zero
        private set
    var lastZIndex: Float = 0f
        private set
    var lastLayerBlock: (GraphicsLayerScope.() -> Unit)? = null
        private set

    init {
        measurementConstraints = Constraints.fixed(width, height)
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        placeCount++
        lastOffset = position
        lastZIndex = zIndex
        lastLayerBlock = layerBlock
    }
}

private class SpatialMeasurable(
    private val placeable: SpatialRecordingPlaceable,
) : Measurable {
    override val parentData: Any? = placeable.parentData

    override fun measure(constraints: Constraints): Placeable = placeable

    override fun minIntrinsicWidth(height: Int): Int = placeable.width

    override fun maxIntrinsicWidth(height: Int): Int = placeable.width

    override fun minIntrinsicHeight(width: Int): Int = placeable.height

    override fun maxIntrinsicHeight(width: Int): Int = placeable.height
}

private class SpatialPlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 400
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class SpatialMeasureScope : MeasureScope {
    override val density: Float = 1f
    override val fontScale: Float = 1f
    override val layoutDirection: LayoutDirection = LayoutDirection.Ltr

    override fun layout(
        width: Int,
        height: Int,
        alignmentLines: Map<AlignmentLine, Int>,
        rulers: (RulerScope.() -> Unit)?,
        placementBlock: Placeable.PlacementScope.() -> Unit,
    ): MeasureResult =
        object : MeasureResult {
            override val width: Int = width
            override val height: Int = height
            override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

            override fun placeChildren() {
                SpatialPlacementScope().placementBlock()
            }
        }
}

private class CountingCanvas(
    private val delegate: Canvas,
) : Canvas by delegate {
    val rectColors: MutableList<Color> = ArrayList()

    override fun drawRect(
        rect: Rect,
        paint: Paint,
    ) {
        drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    }

    override fun drawRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        paint: Paint,
    ) {
        rectColors.add(paint.color)
        delegate.drawRect(left, top, right, bottom, paint)
    }
}

private class SpatialContentDrawRecorder(
    private val delegate: CanvasDrawScope = CanvasDrawScope(),
    private val countingCanvas: CountingCanvas = CountingCanvas(Canvas(android.graphics.Canvas())),
) : ContentDrawScope,
    DrawScope by delegate {
    var drawContentCalls: Int = 0
        private set

    val drawnRectColors: List<Color>
        get() = countingCanvas.rectColors

    override fun drawContent() {
        drawContentCalls++
    }

    fun runDraw(block: ContentDrawScope.() -> Unit) {
        delegate.draw(Density(1f), LayoutDirection.Ltr, countingCanvas, Size(200f, 100f)) {
            this@SpatialContentDrawRecorder.block()
        }
    }
}
