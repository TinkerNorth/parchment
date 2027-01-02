// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentDepthLayer
import mobi.parchment.compose.lazy.ParchmentDepthLayerList
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.computeBackReturnGeometry
import mobi.parchment.compose.lazy.computeImageParallaxOffsetPx
import mobi.parchment.compose.lazy.internal.layout.circularCenterSlot
import mobi.parchment.compose.lazy.internal.layout.circularDataIndex
import mobi.parchment.compose.lazy.internal.layout.computeSnapDelta
import mobi.parchment.compose.lazy.internal.layout.nearestCircularSlot
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

public class NativeMotionAndPresetsTest {
    @Test
    public fun imageParallaxComputesExactClampedOffsetAndZerosOnReducedMotion() {
        val pose =
            ParchmentMotionPose.computeForBounds(
                itemIndex = 2,
                itemStartPx = 230,
                itemExtentPx = 100,
                viewportExtentPx = 400,
            )
        assertEquals(80f, pose.centerDistancePx, 0.001f)
        assertEquals(0.4f, pose.normalizedProgress, 0.001f)
        assertEquals(1f, pose.visibleFraction, 0.001f)

        val offset = computeImageParallaxOffsetPx(pose.centerDistancePx, speed = 0.8f, maxTravelPx = 48f)
        assertEquals(-16f, offset, 0.001f)

        val clamped = computeImageParallaxOffsetPx(centerDistancePx = 500f, speed = 0.8f, maxTravelPx = 48f)
        assertEquals(-48f, clamped, 0.001f)

        val reduced =
            computeImageParallaxOffsetPx(
                centerDistancePx = 80f,
                speed = 0.8f,
                maxTravelPx = 48f,
                reducedMotion = true,
            )
        assertEquals(0f, reduced, 0.001f)
    }

    @Test
    public fun depthLayersTrackSignedTravelReversalPhaseWrapAndReducedMotion() {
        val layers =
            ParchmentDepthLayerList.of(
                ParchmentDepthLayer(speed = 0f),
                ParchmentDepthLayer(speed = 0.25f),
                ParchmentDepthLayer(speed = 0.5f),
            )
        assertEquals(0f, layers[0].resolveOffsetPx(40L), 0.001f)
        assertEquals(10f, layers[1].resolveOffsetPx(40L), 0.001f)
        assertEquals(20f, layers[2].resolveOffsetPx(40L), 0.001f)

        assertEquals(0f, layers[1].resolveOffsetPx(0L), 0.001f)
        assertEquals(-20f, layers[2].resolveOffsetPx(-40L), 0.001f)

        val wrapped = ParchmentDepthLayer(speed = 0.5f, phaseWrapPx = 200f)
        assertEquals(20f, wrapped.resolveOffsetPx(40L), 0.001f)
        assertEquals(120f, wrapped.resolveOffsetPx(1_040L), 0.001f)
        assertEquals(180f, wrapped.resolveOffsetPx(-40L), 0.001f)
        assertEquals(0f, wrapped.resolveOffsetPx(1_040L, reducedMotion = true), 0.001f)
    }

    @Test
    public fun arcCoverFlowAndStackedCardsPresetsHonorBoundsAndReducedMotionIdentity() {
        val center = ParchmentMotionPose(0, 0f, 0f, 1f, 400, reducedMotion = false)
        val right = ParchmentMotionPose(2, 100f, 0.5f, 0.8f, 400, reducedMotion = false)
        val reducedRight = ParchmentMotionPose(2, 100f, 0.5f, 0.8f, 400, reducedMotion = true)
        val hCenter = center.withContext(orientation = Orientation.Horizontal)
        val hLeft =
            ParchmentMotionPose(1, -100f, -0.5f, 0.8f, 400, reducedMotion = false)
                .withContext(orientation = Orientation.Horizontal)
        val hRight = right.withContext(orientation = Orientation.Horizontal)
        val hReducedRight = reducedRight.withContext(orientation = Orientation.Horizontal)

        val arc = ParchmentMotionPresets.arcPath(arcRadiusPx = 500f, maxRotationDeg = 20f)
        assertEquals(0f, arc.evaluate(hCenter).translationY, 0.001f)
        assertTrue(arc.evaluate(hRight).translationY > 0f)
        assertEquals(10f, arc.evaluate(hRight).rotationZ, 0.001f)
        assertTrue(arc.evaluate(right).translationX > 0f)
        assertEquals(-10f, arc.evaluate(right).rotationZ, 0.001f)
        assertEquals(ParchmentTransformResult.Identity, arc.evaluate(hReducedRight))
        assertEquals(
            ParchmentTransformResult.Identity,
            ParchmentMotionPresets.arcPath(arcRadiusPx = 0f).evaluate(hRight),
        )

        val coverFlow = ParchmentMotionPresets.coverFlow(maxRotationYDeg = 30f, minScale = 0.8f, minAlpha = 0.5f)
        val centerResult = coverFlow.evaluate(hCenter)
        val leftResult = coverFlow.evaluate(hLeft)
        val rightResult = coverFlow.evaluate(hRight)
        assertEquals(1f, centerResult.scaleX, 0.001f)
        assertEquals(0f, centerResult.rotationY, 0.001f)
        assertTrue(centerResult.zIndex > leftResult.zIndex)
        assertEquals(15f, leftResult.rotationY, 0.001f)
        assertEquals(-15f, rightResult.rotationY, 0.001f)
        assertEquals(15f, coverFlow.evaluate(right).rotationX, 0.001f)
        assertEquals(ParchmentTransformResult.Identity, coverFlow.evaluate(hReducedRight))

        val stack = ParchmentMotionPresets.stackedCards(visibleDepth = 4, scaleStep = 0.05f, offsetStepPx = 20f)
        val front = stack.evaluate(center)
        val mid = stack.evaluate(right)
        val beyond = stack.evaluate(ParchmentMotionPose(5, 300f, 1f, 0.2f, 400, reducedMotion = false))
        assertTrue(front.zIndex > mid.zIndex)
        assertEquals(0.9f, mid.scaleX, 0.001f)
        assertEquals(-40f, mid.translationY, 0.001f)
        assertEquals(0f, beyond.alpha, 0.001f)
        assertEquals(ParchmentTransformResult.Identity, stack.evaluate(reducedRight))
    }

    @Test
    public fun circularPagerIndexMappingPreservesFiniteKeysAndShortestWrapPath() {
        val pageCount = 5
        val center = circularCenterSlot(pageCount)
        assertEquals(0, circularDataIndex(center, pageCount))
        assertEquals(4, circularDataIndex(center - 1L, pageCount))
        assertEquals(1, circularDataIndex(center + 1L, pageCount))
        assertEquals(3, circularDataIndex(-2L, pageCount))

        assertEquals(center - 1L, nearestCircularSlot(center, targetIndex = 4, pageCount = pageCount))
        assertEquals(center + 1L, nearestCircularSlot(center, targetIndex = 1, pageCount = pageCount))

        val wrappedLayout =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(index = 4, key = 50L, offset = IntOffset(-220, 0), size = IntSize(300, 300)),
                        ParchmentItemInfo(index = 0, key = 10L, offset = IntOffset(80, 0), size = IntSize(300, 300)),
                    ),
                viewportStartOffset = center * 300L,
                viewportEndOffset = center * 300L + 300L,
                totalItemsCount = pageCount,
                viewportSize = IntSize(300, 300),
                orientation = Orientation.Horizontal,
            )
        val delta = computeSnapDelta(wrappedLayout, SnapAlignment(0.5, 0.5), projectedDelta = 0.0, maxCellsPerFling = 1)
        assertEquals(80.0, delta, 0.001)
    }

    @Test
    public fun backReturnStateHandlesCancelCommitAndTargetRectInterpolation() {
        val backState = ParchmentBackReturnState()
        assertFalse(backState.isActive)
        assertFalse(backState.isCommitted)
        assertEquals(0f, backState.progress, 0.001f)

        backState.start()
        backState.updateProgress(0.5f)
        assertTrue(backState.isActive)
        assertEquals(0.5f, backState.progress, 0.001f)

        val targetRect = Rect(left = 100f, top = 200f, right = 300f, bottom = 400f)
        val mid =
            computeBackReturnGeometry(
                progress = backState.progress,
                sourceSize = IntSize(400, 800),
                targetRect = targetRect,
                maxCornerRadiusPx = 24f,
            )
        assertEquals(0.75f, mid.scaleX, 0.001f)
        assertEquals(0.625f, mid.scaleY, 0.001f)
        assertEquals(0f, mid.translationX, 0.001f)
        assertEquals(-50f, mid.translationY, 0.001f)
        assertEquals(12f, mid.cornerRadiusPx, 0.001f)

        val reducedMid =
            computeBackReturnGeometry(
                progress = 0.5f,
                sourceSize = IntSize(400, 800),
                targetRect = targetRect,
                maxCornerRadiusPx = 24f,
                reducedMotion = true,
            )
        assertEquals(1f, reducedMid.scaleX, 0.001f)
        assertEquals(0f, reducedMid.cornerRadiusPx, 0.001f)

        backState.cancel()
        assertFalse(backState.isActive)
        assertFalse(backState.isCommitted)
        assertEquals(0f, backState.progress, 0.001f)

        backState.start()
        backState.updateProgress(0.5f)
        backState.commit()
        assertFalse(backState.isActive)
        assertTrue(backState.isCommitted)
        assertEquals(1f, backState.progress, 0.001f)
    }
}
