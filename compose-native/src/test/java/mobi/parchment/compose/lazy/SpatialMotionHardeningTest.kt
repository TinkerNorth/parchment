// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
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
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class SpatialMotionHardeningTest {
    private data class ViewportSpec(
        val name: String,
        val viewportPx: Int,
        val itemPx: Int,
        val spacingPx: Int,
        val density: Float,
    ) {
        val stridePx: Int
            get() = itemPx + spacingPx
    }

    private data class PoseFlags(
        val orientation: Orientation = Orientation.Horizontal,
        val isRtl: Boolean = false,
        val reverseLayout: Boolean = false,
    )

    private val pixel8Shelf = ViewportSpec("Pixel8Shelf", 1_038, 525, 32, 2.625f)
    private val pixel8Pager = ViewportSpec("Pixel8Pager", 1_038, 1_038, 0, 2.625f)
    private val smallWidget = ViewportSpec("SmallWidget", 400, 200, 12, 1f)
    private val tabletShelf = ViewportSpec("TabletShelf", 1_600, 525, 32, 2f)
    private val tabletPager = ViewportSpec("TabletPager", 1_600, 1_600, 0, 2f)

    @Test
    public fun cylindricalWheelAutoRadiusHasUnitCenterDerivativeConvexSignsAndVisibleNeighbors() {
        val wheel = ParchmentMotionPresets.cylindricalWheel()
        val verticalFlags = PoseFlags(orientation = Orientation.Vertical)

        for (spec in listOf(pixel8Shelf, pixel8Pager, smallWidget, tabletShelf, tabletPager)) {
            val plus1 = eval(wheel, makePose(1, 1f, spec))
            val minus1 = eval(wheel, makePose(1, -1f, spec))
            val derivative = ((1f + plus1.translationX) - (-1f + minus1.translationX)) * 0.5f
            assertEquals("${spec.name} center dX/ds must be 1.0", 1f, derivative, 1e-3f)

            val right = eval(wheel, makePose(2, spec.stridePx * 0.5f, spec))
            assertTrue("${spec.name} horizontal convex drum must have positive rotationY", right.rotationY > 0f)
            assertEquals(0f, right.rotationX, 1e-5f)

            val vBottom = eval(wheel, makePose(2, spec.stridePx * 0.5f, spec, verticalFlags))
            assertTrue("${spec.name} vertical convex drum must have negative rotationX", vBottom.rotationX < 0f)
            assertEquals(0f, vBottom.rotationY, 1e-5f)
        }

        for (spec in listOf(pixel8Shelf, smallWidget, tabletShelf)) {
            val neighbor = eval(wheel, makePose(1, spec.stridePx.toFloat(), spec))
            assertTrue("${spec.name} resting neighbor must be visible", neighbor.visible)
            assertTrue("${spec.name} resting neighbor alpha > 0", neighbor.alpha > 0f)
            val expectedRadius = maxOf(spec.viewportPx * 0.65f, spec.itemPx * 1.15f, 1f)
            val expectedCos = cos(spec.stridePx / expectedRadius)
            assertEquals(0.72f + (1f - 0.72f) * expectedCos, neighbor.scaleX, 1e-4f)
        }

        val midLeft = eval(wheel, makePose(0, -pixel8Shelf.stridePx * 0.5f, pixel8Shelf))
        val midRight = eval(wheel, makePose(1, pixel8Shelf.stridePx * 0.5f, pixel8Shelf))
        val leftCenter = -pixel8Shelf.stridePx * 0.5f + midLeft.translationX
        val rightCenter = pixel8Shelf.stridePx * 0.5f + midRight.translationX
        val halfProj = (pixel8Shelf.itemPx * 0.5f) * midRight.scaleX * cos(midRight.rotationY * PI / 180.0).toFloat()
        val gap = (rightCenter - halfProj) - (leftCenter + halfProj)
        assertTrue("Pixel 8 midpoint gap must be compact (was $gap)", gap in 20f..110f)

        val explicitWheel = ParchmentMotionPresets.cylindricalWheel(radiusPx = 900f)
        val explicitSample = eval(explicitWheel, makePose(1, 180f, pixel8Shelf))
        assertEquals(900f * sin(180f / 900f) - 180f, explicitSample.translationX, 1e-3f)
        val nonFinite = eval(wheel, makePose(0, Float.NaN, pixel8Shelf))
        assertTrue(nonFinite.visible)
        assertEquals(0f, nonFinite.translationX, 1e-4f)
    }

    @Test
    public fun cardCubeEliminatesBlankMidSwipeAndKeepsShelfNeighborsVisibleAcrossScreens() {
        val cube = ParchmentMotionPresets.cardCube()

        for (pager in listOf(pixel8Pager, tabletPager)) {
            for (pct in 1..99) {
                val frac = pct / 100f
                val face0 = eval(cube, makePose(0, -frac * pager.itemPx, pager))
                val face1 = eval(cube, makePose(1, (1f - frac) * pager.itemPx, pager))
                assertTrue("${pager.name} pct=$pct must keep both cube faces visible", face0.visible && face1.visible)
                assertEquals(90f, abs(face0.rotationY) + abs(face1.rotationY), 1e-2f)
            }
            val mid0 = eval(cube, makePose(0, -pager.itemPx * 0.5f, pager))
            val mid1 = eval(cube, makePose(1, pager.itemPx * 0.5f, pager))
            assertEquals(-45f, mid0.rotationY, 1e-3f)
            assertEquals(45f, mid1.rotationY, 1e-3f)
            assertEquals(TransformOrigin(1f, 0.5f), mid0.transformOrigin)
            assertEquals(TransformOrigin(0f, 0.5f), mid1.transformOrigin)
        }

        for (shelf in listOf(pixel8Shelf, smallWidget, tabletShelf)) {
            val leftNeighbor = eval(cube, makePose(0, -shelf.stridePx.toFloat(), shelf))
            val rightNeighbor = eval(cube, makePose(2, shelf.stridePx.toFloat(), shelf))
            assertTrue("${shelf.name} left resting neighbor visible", leftNeighbor.visible)
            assertTrue("${shelf.name} right resting neighbor visible", rightNeighbor.visible)
        }

        val vFlags = PoseFlags(orientation = Orientation.Vertical)
        val vTop = eval(cube, makePose(0, -pixel8Pager.itemPx * 0.5f, pixel8Pager, vFlags))
        val vBot = eval(cube, makePose(1, pixel8Pager.itemPx * 0.5f, pixel8Pager, vFlags))
        assertEquals(TransformOrigin(0.5f, 1f), vTop.transformOrigin)
        assertEquals(TransformOrigin(0.5f, 0f), vBot.transformOrigin)
        assertEquals(45f, vTop.rotationX, 1e-3f)
        assertEquals(-45f, vBot.rotationX, 1e-3f)
    }

    @Test
    public fun bookFlipEliminatesBlankFramesAndMirrorsSpineInRtlAndReverseLayout() {
        val book = ParchmentMotionPresets.bookFlip()

        for (pager in listOf(pixel8Pager, tabletPager)) {
            for (pct in 0..100) {
                val frac = pct / 100f
                val p0 = eval(book, makePose(0, -frac * pager.itemPx, pager))
                val p1 = eval(book, makePose(1, (1f - frac) * pager.itemPx, pager))
                assertTrue("${pager.name} pct=$pct must render at least one page", p0.visible || p1.visible)
                if (pct in 1..49) {
                    assertTrue(p0.visible && p1.visible && p0.zIndex > p1.zIndex)
                    assertEquals(0f, p1.rotationY, 1e-4f)
                } else if (pct in 50..99) {
                    assertFalse(p0.visible)
                    assertTrue(p1.visible)
                }
            }
        }

        val rtlFlags = PoseFlags(isRtl = true)
        val rtlOutgoing = eval(book, makePose(0, 259.5f, pixel8Pager, rtlFlags))
        val rtlIncoming = eval(book, makePose(1, -778.5f, pixel8Pager, rtlFlags))
        assertEquals(TransformOrigin(1f, 0.5f), rtlOutgoing.transformOrigin)
        assertEquals(45f, rtlOutgoing.rotationY, 1e-2f)
        assertEquals(-259.5f, rtlOutgoing.translationX, 1e-2f)
        assertTrue(rtlOutgoing.visible && rtlIncoming.visible && rtlOutgoing.zIndex > rtlIncoming.zIndex)
        assertEquals(0f, rtlIncoming.rotationY, 1e-4f)

        val revOutgoing = eval(book, makePose(0, 259.5f, pixel8Pager, PoseFlags(reverseLayout = true)))
        assertEquals(TransformOrigin(1f, 0.5f), revOutgoing.transformOrigin)
        assertEquals(45f, revOutgoing.rotationY, 1e-2f)
        val cancelled = eval(book, makePose(0, -259.5f, pixel8Pager, PoseFlags(isRtl = true, reverseLayout = true)))
        assertEquals(TransformOrigin(0f, 0.5f), cancelled.transformOrigin)
        assertEquals(-45f, cancelled.rotationY, 1e-2f)

        val vNormal = eval(book, makePose(0, -259.5f, pixel8Pager, PoseFlags(orientation = Orientation.Vertical)))
        assertEquals(TransformOrigin(0.5f, 0f), vNormal.transformOrigin)
        assertEquals(45f, vNormal.rotationX, 1e-2f)
        val vRevFlags = PoseFlags(orientation = Orientation.Vertical, reverseLayout = true)
        val vRev = eval(book, makePose(0, 259.5f, pixel8Pager, vRevFlags))
        assertEquals(TransformOrigin(0.5f, 1f), vRev.transformOrigin)
        assertEquals(-45f, vRev.rotationX, 1e-2f)
    }

    @Test
    public fun accordionFoldEliminatesCenterOverlapCrashAndSeamGapAcrossViewports() {
        val accordion = ParchmentMotionPresets.accordionFold()

        for (spec in listOf(pixel8Shelf, pixel8Pager, smallWidget, tabletShelf)) {
            val halfCard = spec.itemPx * 0.5f
            for (centerIndex in 0..1) {
                val leftScope = eval(accordion, makePose(centerIndex - 1, -spec.stridePx.toFloat(), spec))
                val rightScope = eval(accordion, makePose(centerIndex + 1, spec.stridePx.toFloat(), spec))

                val leftRightEdge = projectedEdge(leftScope, -spec.stridePx.toFloat(), spec.itemPx.toFloat(), false)
                val rightLeftEdge = projectedEdge(rightScope, spec.stridePx.toFloat(), spec.itemPx.toFloat(), true)

                assertEquals(spec.spacingPx.toFloat(), (-halfCard) - leftRightEdge, 0.5f)
                assertEquals(spec.spacingPx.toFloat(), rightLeftEdge - halfCard, 0.5f)
            }
        }

        val stride = pixel8Shelf.stridePx.toFloat()
        val vFlags = PoseFlags(orientation = Orientation.Vertical)
        val vEvenAbove = eval(accordion, makePose(0, -stride, pixel8Shelf, vFlags))
        val vOddBelow = eval(accordion, makePose(1, stride, pixel8Shelf, vFlags))
        val vEvenBelow = eval(accordion, makePose(0, stride, pixel8Shelf, vFlags))
        assertTrue(vEvenAbove.translationY > 0f)
        assertTrue(vOddBelow.translationY < 0f)
        assertEquals(0f, vEvenBelow.translationY, 1e-4f)
    }

    @Test
    public fun cardDeckStackPreservesVisiblePeekInWideCardsRtlAndBreaksPeelZIndexTies() {
        val offsetStep = 22f
        val deck =
            ParchmentMotionPresets.cardDeckStack(
                visibleDepth = 4,
                scaleStep = 0.05f,
                offsetStepPx = offsetStep,
                fanRotationDeg = 2.5f,
            )

        for (spec in listOf(pixel8Shelf, pixel8Pager, smallWidget, tabletShelf, tabletPager)) {
            val frontRightEdge = spec.itemPx * 0.5f
            for (depth in 1..2) {
                val dist = depth * spec.itemPx.toFloat()
                val stacked = eval(deck, makePose(depth, dist, spec))
                val visualRightEdge = (dist + stacked.translationX) + (spec.itemPx * 0.5f) * stacked.scaleX
                assertEquals(depth * offsetStep, visualRightEdge - frontRightEdge, 1e-2f)
            }
        }

        val rtlFlags = PoseFlags(isRtl = true)
        val rtlDepth1 = eval(deck, makePose(1, -pixel8Shelf.itemPx.toFloat(), pixel8Shelf, rtlFlags))
        val rtlLeftEdge =
            (-pixel8Shelf.itemPx.toFloat() + rtlDepth1.translationX) - (pixel8Shelf.itemPx * 0.5f) * rtlDepth1.scaleX
        assertEquals(-pixel8Shelf.itemPx * 0.5f - offsetStep, rtlLeftEdge, 1e-2f)
        assertTrue(rtlDepth1.visible)

        val rtlPeelEarly = eval(deck, makePose(0, pixel8Shelf.itemPx * 0.25f, pixel8Shelf, rtlFlags))
        val rtlPeelLate = eval(deck, makePose(0, pixel8Shelf.itemPx * 0.75f, pixel8Shelf, rtlFlags))
        assertTrue(rtlPeelEarly.visible && rtlPeelLate.visible)
        assertTrue("RTL peel flips Z-rotation sign", rtlPeelEarly.rotationZ > 0f)
        assertTrue("Deeper peel must break zIndex tie", rtlPeelLate.zIndex > rtlPeelEarly.zIndex)
    }

    @Test
    public fun arcPathAndCoverFlowHonorOrientationClampingAndFiniteGuards() {
        val arc = ParchmentMotionPresets.arcPath(arcRadiusPx = 500f, maxRotationDeg = 20f)
        val hArc = arc.evaluate(makePose(1, 200f, pixel8Shelf))
        val vArc = arc.evaluate(makePose(1, 200f, pixel8Shelf, PoseFlags(orientation = Orientation.Vertical)))
        val expectedSagitta = (200.0 * 200.0 / (500.0 + sqrt((500.0 - 200.0) * (500.0 + 200.0)))).toFloat()
        assertEquals(0f, hArc.translationX, 1e-4f)
        assertEquals(expectedSagitta, hArc.translationY, 1e-3f)
        assertEquals(expectedSagitta, vArc.translationX, 1e-3f)
        assertEquals(0f, vArc.translationY, 1e-4f)
        assertEquals(-hArc.rotationZ, vArc.rotationZ, 1e-4f)

        val clampedArc = arc.evaluate(makePose(1, 10_000f, pixel8Shelf))
        val maxDist = 500.0 * 0.95
        val expectedClamped = (maxDist * maxDist / (500.0 + sqrt((500.0 - maxDist) * (500.0 + maxDist)))).toFloat()
        assertEquals(expectedClamped, clampedArc.translationY, 1e-2f)
        assertEquals(0f, arc.evaluate(makePose(1, Float.NaN, pixel8Shelf)).translationY, 1e-4f)

        val cf = ParchmentMotionPresets.coverFlow(maxRotationYDeg = 30f, minScale = 0.8f, minAlpha = 0.5f)
        val overProgressH =
            ParchmentMotionPose(1, 1_000f, 2.5f, 0.2f, 400, reducedMotion = false)
                .withContext(orientation = Orientation.Horizontal)
        val cfH = cf.evaluate(overProgressH)
        assertEquals(-30f, cfH.rotationY, 1e-3f)
        assertEquals(0f, cfH.rotationX, 1e-4f)
        assertEquals(0.8f, cfH.scaleX, 1e-4f)
        val cfV = cf.evaluate(overProgressH.withContext(orientation = Orientation.Vertical))
        assertEquals(30f, cfV.rotationX, 1e-3f)
        assertEquals(0f, cfV.rotationY, 1e-4f)
    }

    @Test
    public fun coverFlow3DStackedCardsAndHelixHonorMonotonicityRtlAndSymmetry() {
        val extremeCf3d =
            ParchmentMotionPresets.coverFlow3D(
                maxRotationDeg = 90f,
                minScale = 0.5f,
                overlapCompressionFraction = 0.8f,
            )
        var prevVisualX = Float.NEGATIVE_INFINITY
        var dist = -3_000f
        while (dist <= 3_000f) {
            val visualX = dist + eval(extremeCf3d, makePose(1, dist, pixel8Pager)).translationX
            assertTrue("CoverFlow3D visualX must increase strictly at dist=$dist", visualX > prevVisualX)
            prevVisualX = visualX
            dist += 25f
        }

        val stack = ParchmentMotionPresets.stackedCards(visibleDepth = 4, scaleStep = 0.05f, offsetStepPx = 20f)
        val midH =
            ParchmentMotionPose(1, 200f, 0.5f, 0.8f, 800, reducedMotion = false)
                .withContext(orientation = Orientation.Horizontal)
        val midHRtl =
            ParchmentMotionPose(1, -200f, -0.5f, 0.8f, 800, reducedMotion = false)
                .withContext(orientation = Orientation.Horizontal, isRtl = true)
        val stackH = stack.evaluate(midH)
        val stackHRtl = stack.evaluate(midHRtl)
        val stackV = stack.evaluate(midH.withContext(orientation = Orientation.Vertical))
        assertEquals(-40f, stackH.translationX, 1e-3f)
        assertEquals(0.75f, stackH.alpha, 1e-4f)
        assertEquals(40f, stackHRtl.translationX, 1e-3f)
        assertEquals(0.75f, stackHRtl.alpha, 1e-4f)
        assertEquals(-40f, stackV.translationY, 1e-3f)
        assertEquals(0.75f, stackV.alpha, 1e-4f)
        val stackBeyond =
            stack.evaluate(
                ParchmentMotionPose(4, 800f, 1f, 0f, 800, reducedMotion = false)
                    .withContext(orientation = Orientation.Horizontal),
            )
        assertEquals(0f, stackBeyond.alpha, 1e-4f)

        val helix = ParchmentMotionPresets.helixDepthWheel()
        val helixH = eval(helix, makePose(1, 250f, pixel8Shelf))
        val helixV = eval(helix, makePose(1, 250f, pixel8Shelf, PoseFlags(orientation = Orientation.Vertical)))
        assertEquals(helixH.translationY, helixV.translationX, 1e-4f)
        assertEquals(helixH.translationX, helixV.translationY, 1e-4f)
        assertEquals(-helixH.rotationY, helixV.rotationX, 1e-4f)
        assertEquals(-helixH.rotationX, helixV.rotationY, 1e-4f)
        assertTrue(eval(helix, makePose(1, 2_000f, pixel8Shelf)).zIndex >= 0f)
        val helixNan = eval(helix, ParchmentMotionPose(1, Float.NaN, Float.POSITIVE_INFINITY, 1f, 400, false))
        assertTrue(helixNan.translationX.isFinite() && helixNan.rotationY.isFinite())
    }

    @Test
    public fun cameraDistanceDensityScalingAndBoundsClearancePreventsCameraPlanePierce() {
        assertEquals(12f, resolveSafeLayerCameraDistance(12f, density = 1f, 200f, 100f), 1e-4f)

        val p8Cam = resolveSafeLayerCameraDistance(12f, density = 2.625f, 1_038f, 1_920f)
        val p8ZCamPx = p8Cam * 72f
        val p8MaxDz = 1_038f * sin(89.0 * PI / 180.0).toFloat()
        assertTrue("Pixel 8 Z_cam ($p8ZCamPx) must clear full page swing ($p8MaxDz)", p8ZCamPx > p8MaxDz * 1.5f)

        val tabCam = resolveSafeLayerCameraDistance(12f, density = 2f, 1_600f, 1_000f)
        val tabZCamPx = tabCam * 72f
        val tabMaxDz = 1_600f * sin(89.0 * PI / 180.0).toFloat()
        assertTrue("Tablet Z_cam ($tabZCamPx) must clear 1600px swing ($tabMaxDz)", tabZCamPx > tabMaxDz * 1.5f)

        val coverFlow = ParchmentMotionPresets.coverFlow() as DirectLayerTransformPolicy
        val layer = ScaledGraphicsLayerScope(density = 2.625f, size = Size(1_038f, 1_920f))
        val pose = MutableSpatialPose()
        pose.normalizedProgress = 0.5f
        pose.orientation = Orientation.Horizontal
        coverFlow.applyDirect(layer, pose)
        assertEquals(p8Cam, layer.cameraDistance, 1e-3f)
    }

    @Test
    public fun paddedViewportCenterAlignsAsymmetricContentPaddingAcrossOrientationsAndRtl() {
        val verticalItem = ParchmentItemInfo(0, 1L, IntOffset(0, 314), IntSize(400, 200))
        val vAxis = ParchmentAxisConfig(Orientation.Vertical, beforeContentPadding = 0, afterContentPadding = 210)
        val verticalPadded = paddedLayoutInfo(verticalItem, IntSize(400, 1_038), vAxis)
        val computedV = requireNotNull(ParchmentMotionPose.compute(verticalPadded, itemIndex = 0))
        assertEquals(0f, computedV.centerDistancePx, 1e-4f)
        assertEquals(0f, computedV.normalizedProgress, 1e-4f)
        assertEquals(828, computedV.viewportExtentPx)

        val scratch = MutableSpatialPose()
        populateSpatialPose(verticalPadded, verticalItem, velocityPxPerSec = 0f, target = scratch)
        assertEquals(0f, scratch.centerDistancePx, 1e-4f)
        assertEquals(828, scratch.viewportExtentPx)

        val hAxis = ParchmentAxisConfig(Orientation.Horizontal, beforeContentPadding = 120, afterContentPadding = 40)
        val hLtrItem = ParchmentItemInfo(0, 1L, IntOffset(440, 0), IntSize(200, 300))
        val hLtrInfo = paddedLayoutInfo(hLtrItem, IntSize(1_000, 300), hAxis)
        val computedLtr = requireNotNull(ParchmentMotionPose.compute(hLtrInfo, itemIndex = 0, isRtl = false))
        assertEquals(0f, computedLtr.centerDistancePx, 1e-4f)
        assertEquals(840, computedLtr.viewportExtentPx)

        val hRtlItem = ParchmentItemInfo(0, 1L, IntOffset(360, 0), IntSize(200, 300))
        val hRtlInfo = paddedLayoutInfo(hRtlItem, IntSize(1_000, 300), hAxis)
        val computedRtl = requireNotNull(ParchmentMotionPose.compute(hRtlInfo, itemIndex = 0, isRtl = true))
        assertEquals(0f, computedRtl.centerDistancePx, 1e-4f)
        assertTrue(computedRtl.isRtl)
    }

    @Test
    public fun projectedBoundsHonorsEdgeOriginHwuiZSignsDensityAndAuthoritativeCulling() {
        val leftSpine =
            ParchmentTransformResult.Identity
                .withTransformOrigin(TransformOrigin(0f, 0.5f))
                .withRotation(rotationY = -60f)
                .withCameraDistance(12f)
        val p8Bounds = ParchmentProjectedBounds.project(Rect(0f, 0f, 1_038f, 1_920f), leftSpine, density = 2.625f)
        assertEquals(0f, p8Bounds.left, 1e-3f)
        assertTrue("Right edge projects positively without camera-plane inversion", p8Bounds.right > 500f)

        val rightHinge =
            ParchmentTransformResult.Identity
                .withTransformOrigin(TransformOrigin(1f, 0.5f))
                .withRotation(rotationY = -45f)
                .withCameraDistance(12f)
        val cubeBounds = ParchmentProjectedBounds.project(Rect(-519f, 0f, 519f, 600f), rightHinge, density = 2.625f)
        assertEquals(519f, cubeBounds.right, 1e-3f)
        assertTrue(cubeBounds.left < 519f)

        val rotYPos = ParchmentTransformResult.Identity.withRotation(rotationY = 35f).withCameraDistance(12f)
        val lowDensityBounds = ParchmentProjectedBounds.project(Rect(100f, 100f, 300f, 220f), rotYPos, density = 1f)
        val highDensityBounds = ParchmentProjectedBounds.project(Rect(100f, 100f, 300f, 220f), rotYPos, density = 3f)
        assertTrue("Near-edge perspective flare increases height beyond 120px", lowDensityBounds.height > 120f)
        assertTrue("Higher density reduces perspective flare", highDensityBounds.height < lowDensityBounds.height)

        val state = ParchmentState()
        val offscreenItem = ParchmentItemInfo(1, 2L, IntOffset(1_100, 0), IntSize(525, 300))
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(offscreenItem),
                viewportStartOffset = 0L,
                viewportEndOffset = 1_038L,
                totalItemsCount = 4,
                viewportSize = IntSize(1_038, 300),
                orientation = Orientation.Horizontal,
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)

        val pullIntoViewportPolicy = ParchmentSpatialMotionPolicy { translationX = -850f }
        val node = CardTransformNode(state, itemIndex = 1, policy = pullIntoViewportPolicy, 0, cullOffscreen = true)
        val placeable = SpatialHardeningPlaceable(525, 300)
        val measureScope = SpatialHardeningMeasureScope(density = 2.625f)
        val result = with(node) { measureScope.measure(SpatialHardeningMeasurable(placeable), Constraints()) }
        result.placeChildren()
        assertEquals("Item pulled into viewport by 3D transform must NOT be culled", 1, placeable.placeCount)
    }

    @Test
    public fun cardSurfaceDrawNodeUsesSrcAtopSaveLayerAndSkipsLayerWhenFlat() {
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(100, 0), IntSize(200, 100))),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 1,
                viewportSize = IntSize(400, 100),
                orientation = Orientation.Horizontal,
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)

        val shadedPolicy =
            ParchmentSpatialMotionPolicy {
                dimAlpha = 0.30f
                specularIntensity = 0.14f
                visible = true
            }
        val shadedNode = CardSurfaceDrawNode(state, itemIndex = 0, policy = shadedPolicy)
        val shadedRecorder = LayerTrackingDrawRecorder()
        shadedRecorder.runDraw { with(shadedNode) { draw() } }
        assertEquals(1, shadedRecorder.saveLayerCount)
        assertEquals(shadedRecorder.saveCount + shadedRecorder.saveLayerCount, shadedRecorder.restoreCount)
        assertEquals(1, shadedRecorder.drawContentCalls)
        assertEquals(4, shadedRecorder.rectBlendModes.size)
        assertTrue(shadedRecorder.rectBlendModes.all { it == BlendMode.SrcAtop })

        val flatPolicy =
            ParchmentSpatialMotionPolicy {
                dimAlpha = 0f
                specularIntensity = 0f
                visible = true
            }
        val flatNode = CardSurfaceDrawNode(state, itemIndex = 0, policy = flatPolicy)
        val flatRecorder = LayerTrackingDrawRecorder()
        flatRecorder.runDraw { with(flatNode) { draw() } }
        assertEquals(0, flatRecorder.saveLayerCount)
        assertEquals(flatRecorder.saveCount, flatRecorder.restoreCount)
        assertEquals(1, flatRecorder.drawContentCalls)
        assertTrue(flatRecorder.rectBlendModes.isEmpty())
    }

    @Test
    public fun unifiedScrollVelocityMatchesAcrossZIndexLayerAndSurfaceDrawNodes() {
        val state = createScrollStateWithSingleItem()
        var clockNanos = 1_000_000_000L
        state.scrollEngine.velocityClockNanos = { clockNanos }

        val observedZVelocity = ArrayList<Float>()
        val observedLayerVelocity = ArrayList<Float>()
        val observedDrawVelocity = ArrayList<Float>()
        val velocityPolicy = ParchmentSpatialMotionPolicy { pose -> zIndex = pose.scrollVelocityPxPerSecond }
        val cardNode = CardTransformNode(state, itemIndex = 0, policy = velocityPolicy, 0, cullOffscreen = false)
        val drawNode = CardSurfaceDrawNode(state, itemIndex = 0, policy = velocityPolicy)

        runBlocking {
            state.scroll {
                assertEquals(20f, scrollBy(20f), 1e-4f)
                clockNanos += 20_000_000L
                assertEquals(50f, scrollBy(50f), 1e-4f)

                assertEquals(2_500f, state.scrollEngine.scrollVelocityPxPerSec, 1e-1f)
                assertTrue(observedZVelocity.add(cardNode.resolveZIndex()))

                val placeable = SpatialHardeningPlaceable(200, 100)
                val measureScope = SpatialHardeningMeasureScope()
                val measureResult =
                    with(cardNode) { measureScope.measure(SpatialHardeningMeasurable(placeable), Constraints()) }
                measureResult.placeChildren()
                val layerPolicy =
                    ParchmentSpatialMotionPolicy { pose ->
                        assertTrue(observedLayerVelocity.add(pose.scrollVelocityPxPerSecond))
                    }
                cardNode.updateTarget(state, 0, layerPolicy, 0, nextCullOffscreen = false)
                requireNotNull(placeable.lastLayerBlock).invoke(GraphicsLayerScope())

                val drawSpyPolicy =
                    ParchmentSpatialMotionPolicy { pose ->
                        assertTrue(observedDrawVelocity.add(pose.scrollVelocityPxPerSecond))
                    }
                drawNode.updateTarget(state, 0, drawSpyPolicy)
                LayerTrackingDrawRecorder().runDraw { with(drawNode) { draw() } }
            }
        }

        assertEquals(listOf(2_500f), observedZVelocity)
        assertEquals(listOf(2_500f), observedLayerVelocity)
        assertEquals(listOf(2_500f), observedDrawVelocity)
        assertEquals(0f, readLiveScrollVelocity(state), 1e-4f)
        assertEquals(0f, state.scrollEngine.scrollVelocityPxPerSec, 1e-4f)
    }

    @Test
    public fun livePolicySwapRefreshesZIndexAndInvalidatesParentZOrderWithoutSynchronousRemeasure() {
        var remeasureCount = 0
        val state =
            createScrollStateWithSingleItem(
                host =
                    object : Remeasurement {
                        override fun forceRemeasure() {
                            remeasureCount++
                        }
                    },
            )
        val policyA = ParchmentSpatialMotionPolicy { zIndex = 1.5f }
        val policyB = ParchmentSpatialMotionPolicy { zIndex = 9.25f }
        val cardNode = CardTransformNode(state, itemIndex = 0, policy = policyA, 0, cullOffscreen = false)
        assertEquals(1.5f, cardNode.resolveZIndex(), 1e-4f)
        cardNode.updateTarget(state, 0, policyB, 0, nextCullOffscreen = false)
        assertEquals(9.25f, cardNode.resolveZIndex(), 1e-4f)

        val beforeRevision = state.scrollEngine.zOrderRevision
        notifyParentZIndexChanged(state, state)
        assertEquals(beforeRevision + 1, state.scrollEngine.zOrderRevision)
        assertEquals(
            "Z-order invalidation must not invoke host.forceRemeasure() synchronously during SubcomposeLayout reuse",
            0,
            remeasureCount,
        )
    }

    private fun createScrollStateWithSingleItem(
        host: Remeasurement =
            object : Remeasurement {
                override fun forceRemeasure() {
                    // No-op test double when callers do not inspect remeasure counts.
                }
            },
    ): ParchmentState {
        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(host)
        state.scrollEngine.updateBounds(5_000L)
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(100, 0), IntSize(200, 100))),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 5,
                viewportSize = IntSize(400, 100),
                orientation = Orientation.Horizontal,
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)
        return state
    }

    private fun paddedLayoutInfo(
        item: ParchmentItemInfo,
        viewportSize: IntSize,
        axisConfig: ParchmentAxisConfig,
    ): ParchmentLayoutInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo = listOf(item),
            viewportStartOffset = 0L,
            viewportEndOffset =
                if (axisConfig.orientation == Orientation.Vertical) {
                    viewportSize.height.toLong()
                } else {
                    viewportSize.width.toLong()
                },
            totalItemsCount = 5,
            viewportSize = viewportSize,
            axisConfig = axisConfig,
        )

    private fun makePose(
        index: Int,
        centerDistancePx: Float,
        spec: ViewportSpec,
        flags: PoseFlags = PoseFlags(),
    ): ParchmentMotionPose {
        val halfViewport = maxOf(spec.viewportPx * 0.5f, 1f)
        val progress =
            if (centerDistancePx.isFinite()) {
                (centerDistancePx / halfViewport).coerceIn(-1f, 1f)
            } else {
                0f
            }
        return ParchmentMotionPose(
            itemIndex = index,
            centerDistancePx = centerDistancePx,
            normalizedProgress = progress,
            visibleFraction = 1f,
            viewportExtentPx = spec.viewportPx,
            reducedMotion = false,
        ).withContext(
            orientation = flags.orientation,
            itemExtentPx = spec.itemPx,
            isRtl = flags.isRtl,
            reverseLayout = flags.reverseLayout,
        )
    }

    private fun eval(
        policy: ParchmentSpatialMotionPolicy,
        pose: ParchmentMotionPose,
    ): ParchmentMotionTransformScope {
        val scope = ParchmentMotionTransformScope()
        with(policy) { scope.evaluate(pose) }
        return scope
    }

    private fun projectedEdge(
        scope: ParchmentMotionTransformScope,
        centerPx: Float,
        extentPx: Float,
        leftEdge: Boolean,
    ): Float {
        val half = extentPx * 0.5f
        val pivotFraction = scope.transformOrigin.pivotFractionX
        val pivotWorld = (centerPx - half) + extentPx * pivotFraction + scope.translationX
        val localX = if (leftEdge) -extentPx * pivotFraction else extentPx * (1f - pivotFraction)
        val cosY = cos(scope.rotationY * PI / 180.0).toFloat()
        return pivotWorld + localX * cosY
    }
}

private class ScaledGraphicsLayerScope(
    override val density: Float,
    override val size: Size,
    private val delegate: GraphicsLayerScope = GraphicsLayerScope(),
) : GraphicsLayerScope by delegate {
    override val fontScale: Float = 1f
}

private class SpatialHardeningPlaceable(
    width: Int,
    height: Int,
) : Placeable() {
    var placeCount: Int = 0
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
        lastLayerBlock = layerBlock
    }
}

private class SpatialHardeningMeasurable(
    private val placeable: SpatialHardeningPlaceable,
) : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable = placeable

    override fun minIntrinsicWidth(height: Int): Int = placeable.width

    override fun maxIntrinsicWidth(height: Int): Int = placeable.width

    override fun minIntrinsicHeight(width: Int): Int = placeable.height

    override fun maxIntrinsicHeight(width: Int): Int = placeable.height
}

private class SpatialHardeningPlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 1_038
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class SpatialHardeningMeasureScope(
    override val density: Float = 1f,
) : MeasureScope {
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
                SpatialHardeningPlacementScope().placementBlock()
            }
        }
}

private class RecordingLayerCanvas(
    private val delegate: Canvas,
) : Canvas by delegate {
    var saveCount: Int = 0
        private set
    var saveLayerCount: Int = 0
        private set
    var restoreCount: Int = 0
        private set
    val rectBlendModes: MutableList<BlendMode> = ArrayList()

    override fun save() {
        saveCount++
        delegate.save()
    }

    override fun saveLayer(
        bounds: Rect,
        paint: Paint,
    ) {
        saveLayerCount++
        delegate.saveLayer(bounds, paint)
    }

    override fun restore() {
        restoreCount++
        delegate.restore()
    }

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
        assertTrue(rectBlendModes.add(paint.blendMode))
        delegate.drawRect(left, top, right, bottom, paint)
    }
}

private class LayerTrackingDrawRecorder(
    private val delegate: CanvasDrawScope = CanvasDrawScope(),
    private val canvas: RecordingLayerCanvas = RecordingLayerCanvas(Canvas(android.graphics.Canvas())),
) : ContentDrawScope,
    DrawScope by delegate {
    var drawContentCalls: Int = 0
        private set

    val saveCount: Int
        get() = canvas.saveCount

    val saveLayerCount: Int
        get() = canvas.saveLayerCount

    val restoreCount: Int
        get() = canvas.restoreCount

    val rectBlendModes: List<BlendMode>
        get() = canvas.rectBlendModes

    override fun drawContent() {
        drawContentCalls++
    }

    fun runDraw(block: ContentDrawScope.() -> Unit) {
        delegate.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(200f, 100f)) {
            this@LayerTrackingDrawRecorder.block()
        }
    }
}
