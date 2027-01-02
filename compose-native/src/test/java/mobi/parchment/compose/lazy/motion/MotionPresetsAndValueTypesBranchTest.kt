// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.packFloats
import mobi.parchment.compose.lazy.MutableSpatialPose
import mobi.parchment.compose.lazy.ParchmentCardTransformPolicy
import mobi.parchment.compose.lazy.ParchmentCompositeParentData
import mobi.parchment.compose.lazy.ParchmentDepthLayer
import mobi.parchment.compose.lazy.ParchmentDepthLayerList
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentIndicatorDimensions
import mobi.parchment.compose.lazy.ParchmentItemAnimationElement
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMagneticSnapPolicy
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentParallaxLayer
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentScrubberColors
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.ParchmentViewabilityConfig
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.TRANSFORM_FLAG_CLIP
import mobi.parchment.compose.lazy.TRANSFORM_FLAG_VISIBLE
import mobi.parchment.compose.lazy.internal.layout.ListMeasuredRow
import mobi.parchment.compose.lazy.parchmentCardTransform
import mobi.parchment.compose.lazy.testing.TestFixedPlaceable
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

public class MotionPresetsAndValueTypesBranchTest {
    private fun assertReflexiveEquals(value: Any) {
        val alias: Any = value
        assertTrue(value == alias)
        assertEquals(value.hashCode(), alias.hashCode())
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected IllegalArgumentException but got $error", error is IllegalArgumentException)
    }

    @Test
    public fun motionPresetsValidateAllParameterBoundariesAndAcceptEdgeValues() {
        // coverFlow
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(maxRotationYDeg = -1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(maxRotationYDeg = Float.NaN) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(maxRotationYDeg = Float.POSITIVE_INFINITY) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(minScale = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(minScale = 1.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(minAlpha = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(minAlpha = 1.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(cameraDistance = 0f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow(cameraDistance = Float.POSITIVE_INFINITY) }
        assertNotEquals(null, ParchmentMotionPresets.coverFlow(0f, 0f, 0f, 1f))
        assertNotEquals(null, ParchmentMotionPresets.coverFlow(90f, 1f, 1f, 20f))

        // stackedCards
        assertThrowsIllegalArgument { ParchmentMotionPresets.stackedCards(visibleDepth = 0) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.stackedCards(scaleStep = -0.01f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.stackedCards(scaleStep = 0.51f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.stackedCards(offsetStepPx = -1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.stackedCards(offsetStepPx = Float.POSITIVE_INFINITY) }
        assertNotEquals(null, ParchmentMotionPresets.stackedCards(1, 0f, 0f))
        assertNotEquals(null, ParchmentMotionPresets.stackedCards(3, 0.5f, 10f))

        // coverFlow3D
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(maxRotationDeg = -1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(maxRotationDeg = 91f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(minScale = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(minScale = 1.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(overlapCompressionFraction = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(overlapCompressionFraction = 0.85f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(maxDimAlpha = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(maxDimAlpha = 1.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(cameraDistance = 0f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.coverFlow3D(cameraDistance = Float.NaN) }
        assertNotEquals(null, ParchmentMotionPresets.coverFlow3D(0f, 0f, 0f, 0f, 1f))
        assertNotEquals(null, ParchmentMotionPresets.coverFlow3D(90f, 1f, 0.8f, 1f, 16f))

        // cylindricalWheel
        assertThrowsIllegalArgument { ParchmentMotionPresets.cylindricalWheel(radiusPx = -1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cylindricalWheel(radiusPx = Float.POSITIVE_INFINITY) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cylindricalWheel(maxArcDegrees = 0f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cylindricalWheel(maxArcDegrees = 181f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cylindricalWheel(minScale = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cylindricalWheel(minScale = 1.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cylindricalWheel(cameraDistance = 0f) }
        assertThrowsIllegalArgument {
            ParchmentMotionPresets.cylindricalWheel(cameraDistance = Float.POSITIVE_INFINITY)
        }
        assertNotEquals(null, ParchmentMotionPresets.cylindricalWheel(0f, 180f, 0f, false, 1f))
    }

    @Test
    public fun foldingHelixAndDeckMotionPresetsValidateBoundaries() {
        // cardCube, bookFlip, accordionFold
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardCube(cameraDistance = 0f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardCube(cameraDistance = Float.NaN) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardCube(maxDimAlpha = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardCube(maxDimAlpha = 1.1f) }
        assertNotEquals(null, ParchmentMotionPresets.cardCube(2f, 0f))

        assertThrowsIllegalArgument { ParchmentMotionPresets.bookFlip(cameraDistance = 0f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.bookFlip(cameraDistance = Float.POSITIVE_INFINITY) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.bookFlip(maxDimAlpha = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.bookFlip(maxDimAlpha = 1.1f) }
        assertNotEquals(null, ParchmentMotionPresets.bookFlip(2f, 1f))

        assertThrowsIllegalArgument { ParchmentMotionPresets.accordionFold(cameraDistance = 0f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.accordionFold(cameraDistance = Float.NaN) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.accordionFold(maxDimAlpha = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.accordionFold(maxDimAlpha = 1.1f) }
        assertNotEquals(null, ParchmentMotionPresets.accordionFold(2f, 1f))

        // helixDepthWheel
        assertThrowsIllegalArgument { ParchmentMotionPresets.helixDepthWheel(twistDegrees = -1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.helixDepthWheel(twistDegrees = Float.NaN) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.helixDepthWheel(depthScale = -0.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.helixDepthWheel(depthScale = 1.1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.helixDepthWheel(radialOffsetPx = -1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.helixDepthWheel(radialOffsetPx = Float.POSITIVE_INFINITY) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.helixDepthWheel(cameraDistance = 0f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.helixDepthWheel(cameraDistance = Float.NaN) }
        assertNotEquals(null, ParchmentMotionPresets.helixDepthWheel(0f, 0f, 0f, 1f))

        // cardDeckStack
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardDeckStack(visibleDepth = 0) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardDeckStack(scaleStep = -0.01f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardDeckStack(scaleStep = 0.51f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardDeckStack(offsetStepPx = -1f) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardDeckStack(offsetStepPx = Float.NaN) }
        assertThrowsIllegalArgument { ParchmentMotionPresets.cardDeckStack(fanRotationDeg = Float.POSITIVE_INFINITY) }
        assertNotEquals(null, ParchmentMotionPresets.cardDeckStack(1, 0f, 0f, -5f))
    }

    @Test
    public fun transformResultAndMotionPoseCoverSanitizationEqualityAndFormatting() {
        val base = ParchmentTransformResult.Identity
        assertReflexiveEquals(base)
        assertFalse(base.equals("not-a-transform"))
        assertTrue(base.toString().contains("ParchmentTransformResult"))

        val varied =
            listOf(
                base.withScale(0.5f, 1f),
                base.withScale(1f, 0.5f),
                base.withAlpha(0.5f),
                base.withZIndex(2f),
                base.withTranslation(translationX = 5f),
                base.withTranslation(translationY = 5f),
                base.withRotation(rotationX = 10f),
                base.withRotation(rotationY = 10f),
                base.withRotation(rotationZ = 10f),
                base.withCameraDistance(14f),
                ParchmentTransformResult(base, TransformOrigin(0f, 0f), 0f, packFloats(0f, 0f), TRANSFORM_FLAG_VISIBLE),
                ParchmentTransformResult(base, TransformOrigin.Center, 4f, packFloats(0f, 0f), TRANSFORM_FLAG_VISIBLE),
                ParchmentTransformResult(
                    base,
                    TransformOrigin.Center,
                    0f,
                    packFloats(0f, 0f),
                    TRANSFORM_FLAG_CLIP or TRANSFORM_FLAG_VISIBLE,
                ),
                ParchmentTransformResult(base, TransformOrigin.Center, 0f, packFloats(0.2f, 0f), 2),
                ParchmentTransformResult(base, TransformOrigin.Center, 0f, packFloats(0f, 0.2f), 2),
                ParchmentTransformResult(base, TransformOrigin.Center, 0f, packFloats(0f, 0f), 0),
            )
        for (candidate in varied) {
            assertNotEquals(base, candidate)
        }

        // Non-finite surface sanitization in both internal constructors.
        val sanitizedDirect =
            ParchmentTransformResult(
                base = base,
                transformOrigin = TransformOrigin.Center,
                shadowElevation = Float.NaN,
                dimSpecularPacked = packFloats(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY),
                flags = 0,
            )
        assertEquals(0f, sanitizedDirect.shadowElevation, 0f)
        assertEquals(0f, sanitizedDirect.dimAlpha, 0f)
        assertEquals(0f, sanitizedDirect.specularIntensity, 0f)
        assertFalse(sanitizedDirect.visible)

        val scope =
            ParchmentMotionTransformScope().apply {
                shadowElevation = Float.NaN
                dimAlpha = Float.NaN
                specularIntensity = Float.NaN
            }
        val fromScope = ParchmentTransformResult(scope)
        assertEquals(0f, fromScope.shadowElevation, 0f)
        assertEquals(0f, fromScope.dimAlpha, 0f)
        assertEquals(0f, fromScope.specularIntensity, 0f)
        assertEquals(base, ParchmentTransformResult.ofPacked())
    }

    @Test
    public fun motionPoseCoversSanitizationEqualityAndComputeBounds() {
        // ParchmentMotionPose equality, context sanitization, computeForBounds.
        val pose = ParchmentMotionPose(1, 10f, 0.2f, 0.8f, 300, false)
        assertReflexiveEquals(pose)
        assertFalse(pose.equals("other"))
        assertTrue(pose.toString().contains("ParchmentMotionPose"))
        assertEquals(0f, pose.withContext(scrollVelocityPxPerSecond = Float.NaN).scrollVelocityPxPerSecond, 0f)
        assertEquals(0, pose.withContext(itemExtentPx = -5).itemExtentPx)

        val mutableNonFinite = MutableSpatialPose().apply { scrollVelocityPxPerSecond = Float.POSITIVE_INFINITY }
        assertEquals(0f, ParchmentMotionPose(mutableNonFinite).scrollVelocityPxPerSecond, 0f)

        val poseDiffs =
            listOf(
                ParchmentMotionPose(2, 10f, 0.2f, 0.8f, 300, false),
                ParchmentMotionPose(1, 11f, 0.2f, 0.8f, 300, false),
                ParchmentMotionPose(1, 10f, 0.3f, 0.8f, 300, false),
                ParchmentMotionPose(1, 10f, 0.2f, 0.7f, 300, false),
                ParchmentMotionPose(1, 10f, 0.2f, 0.8f, 400, false),
                ParchmentMotionPose(1, 10f, 0.2f, 0.8f, 300, true),
                pose.withContext(orientation = Orientation.Horizontal),
                pose.withContext(itemExtentPx = 50),
                pose.withContext(scrollVelocityPxPerSecond = 25f),
                pose.withContext(isRtl = true),
                pose.withContext(reverseLayout = true),
            )
        for (diff in poseDiffs) {
            assertNotEquals(pose, diff)
        }
        assertNull(ParchmentMotionPose.compute(ParchmentLayoutInfo.Empty, 0))
        val boundsPose = ParchmentMotionPose.computeForBounds(0, 0, 100, 200, reducedMotion = true)
        assertTrue(boundsPose.reducedMotion)
        assertEquals(1f, boundsPose.visibleFraction, 0.001f)
    }

    @Test
    public fun magneticSnapPolicyHingeBoundsAndPlaybackConfigCoverAllBranches() {
        // ParchmentMagneticSnapPolicy
        assertThrowsIllegalArgument { ParchmentMagneticSnapPolicy(0f, 100f) }
        assertThrowsIllegalArgument { ParchmentMagneticSnapPolicy(Float.NaN, 100f) }
        assertThrowsIllegalArgument { ParchmentMagneticSnapPolicy(10f, -1f) }
        assertThrowsIllegalArgument { ParchmentMagneticSnapPolicy(10f, Float.POSITIVE_INFINITY) }

        val policy = ParchmentMagneticSnapPolicy(40f, 500f)
        assertReflexiveEquals(policy)
        assertFalse(policy.equals("other"))
        assertNotEquals(policy, ParchmentMagneticSnapPolicy(50f, 500f))
        assertNotEquals(policy, ParchmentMagneticSnapPolicy(40f, 600f))
        assertTrue(policy.toString().contains("ParchmentMagneticSnapPolicy"))
        assertFalse(policy.shouldCapture(Double.NaN, 100f))
        assertFalse(policy.shouldCapture(10.0, Float.NaN))
        assertFalse(policy.shouldCapture(10.0, 600f))
        assertFalse(policy.shouldCapture(50.0, 100f))
        assertTrue(policy.shouldCapture(40.0, 500f))
        assertEquals(10.0, policy.evaluateTarget(Double.NaN, 10.0, 100f).let { if (it.isNaN()) 10.0 else it }, 0.0)
        assertEquals(10.0, policy.evaluateTarget(10.0, Double.NaN, 100f), 0.0)
        assertEquals(10.0, policy.evaluateTarget(10.0, 20.0, Float.NaN), 0.0)
        assertEquals(5.0, policy.evaluateTarget(5.0, -5.0, 100f), 0.0) // reverses direction -> not captured
        assertEquals(0.0, policy.evaluateTarget(10.0, 0.0, 100f), 0.0) // zero candidate captured
        assertEquals(15.0, policy.evaluateTarget(10.0, 15.0, 0f), 0.0)
    }

    @Test
    public fun hingeBoundsAndPaneSplitCoverAllGeometryBranches() {
        // ParchmentHingeBounds & ParchmentHingePaneSplit
        val flat = ParchmentHingeBounds.None
        assertTrue(flat.isEmpty)
        assertEquals(SnapAlignment.CENTER, flat.preferredSnapAlignment(800, 600))
        assertTrue(ParchmentHingeBounds(100, 0, 50, 600, true, true).isEmpty) // right < left
        assertTrue(ParchmentHingeBounds(0, 100, 800, 50, false, true).isEmpty) // bottom < top
        assertTrue(ParchmentHingeBounds(100, 100, 100, 100, true, true).isEmpty) // vertical crease height 0
        assertTrue(ParchmentHingeBounds(100, 100, 100, 100, false, true).isEmpty) // horizontal crease width 0
        assertFalse(ParchmentHingeBounds(400, 0, 400, 800, true, true).isEmpty) // vertical zero-width crease
        assertFalse(ParchmentHingeBounds(0, 400, 800, 400, false, true).isEmpty) // horizontal zero-height crease

        val bookRightLarger = ParchmentHingeBounds(200, 0, 220, 800, isVerticalHinge = true, isSeparating = true)
        assertReflexiveEquals(bookRightLarger)
        assertFalse(bookRightLarger.equals("x"))
        assertTrue(bookRightLarger.toString().contains("ParchmentHingeBounds"))
        assertNotEquals(bookRightLarger, ParchmentHingeBounds(201, 0, 220, 800, true, true))
        assertNotEquals(bookRightLarger, ParchmentHingeBounds(200, 1, 220, 800, true, true))
        assertNotEquals(bookRightLarger, ParchmentHingeBounds(200, 0, 221, 800, true, true))
        assertNotEquals(bookRightLarger, ParchmentHingeBounds(200, 0, 220, 801, true, true))
        assertNotEquals(bookRightLarger, ParchmentHingeBounds(200, 0, 220, 800, false, true))
        assertNotEquals(bookRightLarger, ParchmentHingeBounds(200, 0, 220, 800, true, false))

        assertTrue(bookRightLarger.preferredSnapAlignment(800, 800).viewportFraction > 0.5)
        assertEquals(SnapAlignment.CENTER, bookRightLarger.preferredSnapAlignment(0, 800))
        val zeroLeftRight = ParchmentHingeBounds(0, 0, 800, 800, isVerticalHinge = true, isSeparating = true)
        assertEquals(SnapAlignment.CENTER, zeroLeftRight.preferredSnapAlignment(800, 800))
        val splitFalse = zeroLeftRight.computeBookPaneSplit(800, 4, 8)
        assertFalse(splitFalse.isSplit)
        val splitTrue = bookRightLarger.computeBookPaneSplit(800, 4, 8)
        assertTrue(splitTrue.isSplit)
        assertReflexiveEquals(splitTrue)
        assertFalse(splitTrue.equals("x"))
        assertNotEquals(splitTrue, splitFalse)
        assertTrue(splitTrue.toString().contains("ParchmentHingePaneSplit"))

        val tabletopTopZero = ParchmentHingeBounds(0, 0, 800, 20, isVerticalHinge = false, isSeparating = true)
        assertEquals(SnapAlignment.CENTER, tabletopTopZero.preferredSnapAlignment(800, 600))
        assertEquals(SnapAlignment.CENTER, tabletopTopZero.preferredSnapAlignment(800, 0))
        assertFalse(tabletopTopZero.computeBookPaneSplit(800, 4, 8).isSplit)
        assertFalse(ParchmentHingeBounds(200, 0, 220, 800, true, false).computeBookPaneSplit(800, 4, 8).isSplit)
        assertFalse(bookRightLarger.computeBookPaneSplit(800, 1, 8).isSplit)
    }

    @Test
    public fun playbackFocusConfigValidatesBoundariesAndEquality() {
        // ParchmentPlaybackFocusConfig
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(minVisibleFraction = 0f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(minVisibleFraction = 1.1f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(minVisibleFraction = Float.NaN) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(targetFocusFraction = -0.1f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(targetFocusFraction = 1.1f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(targetFocusFraction = Float.NaN) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(maxScrollVelocityPxPerSec = 0f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(maxScrollVelocityPxPerSec = Float.NaN) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(dwellMillis = -1L) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(hysteresisFraction = -0.1f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(hysteresisFraction = 1.1f) }
        assertThrowsIllegalArgument { ParchmentPlaybackFocusConfig(hysteresisFraction = Float.NaN) }
        val pfc = ParchmentPlaybackFocusConfig.Default
        assertReflexiveEquals(pfc)
        assertFalse(pfc.equals("x"))
        assertTrue(pfc.toString().contains("ParchmentPlaybackFocusConfig"))
        assertNotEquals(pfc, ParchmentPlaybackFocusConfig(minVisibleFraction = 0.5f))
        assertNotEquals(pfc, ParchmentPlaybackFocusConfig(targetFocusFraction = 0.3f))
        assertNotEquals(pfc, ParchmentPlaybackFocusConfig(maxScrollVelocityPxPerSec = 900f))
        assertNotEquals(pfc, ParchmentPlaybackFocusConfig(dwellMillis = 200L))
        assertNotEquals(pfc, ParchmentPlaybackFocusConfig(hysteresisFraction = 0.25f))
        assertNotEquals(pfc, ParchmentPlaybackFocusConfig(preferFocusedItem = false))
    }

    @Test
    public fun indicatorScrubberCardTransformLayersAnimationSpecRowAndArrayKeysCoverBranches() {
        // ParchmentIndicatorDimensions
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(dotSize = 0.dp) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(dotSize = Float.NaN.dp) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(spacing = (-1).dp) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(spacing = Float.POSITIVE_INFINITY.dp) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(dotSize = 8.dp, activeIndicatorWidth = 4.dp) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(activeIndicatorWidth = Float.NaN.dp) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(barHeight = 0.dp) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(barHeight = Float.NaN.dp) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(maxVisibleDots = 4) }
        assertThrowsIllegalArgument { ParchmentIndicatorDimensions(maxVisibleDots = 10) }
        val dims = ParchmentIndicatorDimensions.Default
        assertReflexiveEquals(dims)
        assertFalse(dims.equals("x"))
        assertTrue(dims.toString().contains("ParchmentIndicatorDimensions"))
        assertNotEquals(dims, ParchmentIndicatorDimensions(dotSize = 10.dp))
        assertNotEquals(dims, ParchmentIndicatorDimensions(spacing = 8.dp))
        assertNotEquals(dims, ParchmentIndicatorDimensions(activeIndicatorWidth = 30.dp))
        assertNotEquals(dims, ParchmentIndicatorDimensions(barHeight = 4.dp))
        assertNotEquals(dims, ParchmentIndicatorDimensions(maxVisibleDots = 5))

        // ParchmentScrubberColors
        val colors = ParchmentScrubberColors.Default
        assertReflexiveEquals(colors)
        assertFalse(colors.equals("x"))
        assertNotEquals(colors, ParchmentScrubberColors(Color.Red, colors.thumbColor, colors.tickColor))
        assertNotEquals(colors, ParchmentScrubberColors(colors.trackColor, Color.Green, colors.tickColor))
        assertNotEquals(colors, ParchmentScrubberColors(colors.trackColor, colors.thumbColor, Color.Blue))

        // ParchmentCardTransformKt.parchmentCardTransform (DirectLayerTransformPolicy vs custom + negative overscan)
        val state = ParchmentState()
        assertThrowsIllegalArgument {
            Modifier.parchmentCardTransform(state, 0, ParchmentMotionPresets.coverFlow(), candidateOverscanPx = -1)
        }
        val directMod = Modifier.parchmentCardTransform(state, 0, ParchmentMotionPresets.coverFlow(), 10, true)
        val idPolicy = ParchmentCardTransformPolicy { ParchmentTransformResult.Identity }
        val customMod = Modifier.parchmentCardTransform(state, 0, idPolicy)
        assertNotEquals(Modifier, directMod)
        assertNotEquals(directMod, customMod)

        // ParchmentDepthLayer & ParchmentDepthLayerList
        assertThrowsIllegalArgument { ParchmentDepthLayer(Float.NaN) }
        assertThrowsIllegalArgument { ParchmentDepthLayer(0.5f, -1f) }
        assertThrowsIllegalArgument { ParchmentDepthLayer(0.5f, Float.POSITIVE_INFINITY) }
        val dl = ParchmentDepthLayer(0.5f, 100f)
        assertReflexiveEquals(dl)
        assertFalse(dl.equals("x"))
        assertNotEquals(dl, ParchmentDepthLayer(0.25f, 100f))
        assertNotEquals(dl, ParchmentDepthLayer(0.5f, 200f))
        assertTrue(dl.toString().contains("ParchmentDepthLayer"))
        assertEquals(0f, ParchmentDepthLayer(0f, 100f).resolveOffsetPx(500L), 0f)
        assertEquals(50f, dl.resolveOffsetPx(-100L), 0.001f)
        val dllEmpty = ParchmentDepthLayerList.of()
        assertEquals(ParchmentDepthLayerList.Empty, dllEmpty)
        val dll = ParchmentDepthLayerList.of(dl)
        assertReflexiveEquals(dll)
        assertFalse(dll.equals("x"))
        assertNotEquals(dll, dllEmpty)
        assertTrue(dll.toString().contains("ParchmentDepthLayerList"))
    }

    @Test
    public fun parallaxLayerAndAnimationSpecElementCoverBranches() {
        // ParchmentParallaxLayer & ParchmentParallaxLayerList
        val scenes = ParchmentSceneList.of(ParchmentSceneSpec(1L, 100.dp))
        val contentA: @androidx.compose.runtime.Composable (Long) -> Unit = {}
        val contentB: @androidx.compose.runtime.Composable (Long) -> Unit = { _ -> }
        assertThrowsIllegalArgument { ParchmentParallaxLayer(1, -0.1f, scenes, content = contentA) }
        assertThrowsIllegalArgument { ParchmentParallaxLayer(1, Float.NaN, scenes, content = contentA) }
        assertThrowsIllegalArgument { ParchmentParallaxLayer(1, 0.5f, scenes, spacing = (-1).dp, content = contentA) }
        val pl = ParchmentParallaxLayer(1, 0.5f, scenes, 4.dp, contentA)
        assertReflexiveEquals(pl)
        assertFalse(pl.equals("x"))
        assertNotEquals(pl, ParchmentParallaxLayer(2, 0.5f, scenes, 4.dp, contentA))
        assertNotEquals(pl, ParchmentParallaxLayer(1, 0.8f, scenes, 4.dp, contentA))
        val scenes2 = ParchmentSceneList.of(ParchmentSceneSpec(2L, 100.dp))
        assertNotEquals(pl, ParchmentParallaxLayer(1, 0.5f, scenes2, 4.dp, contentA))
        assertNotEquals(pl, ParchmentParallaxLayer(1, 0.5f, scenes, 8.dp, contentA))
        assertNotEquals(pl, ParchmentParallaxLayer(1, 0.5f, scenes, 4.dp, contentB))
        assertTrue(pl.toString().contains("ParchmentParallaxLayer"))
        val plList = ParchmentParallaxLayerList.of(pl)
        assertReflexiveEquals(plList)
        assertFalse(plList.equals("x"))
        assertNotEquals(plList, ParchmentParallaxLayerList(emptyList()))
        assertTrue(plList.toString().contains("ParchmentParallaxLayerList"))
        val dupLayer = ParchmentParallaxLayer(1, 0.2f, scenes, content = contentA)
        assertThrowsIllegalArgument { ParchmentParallaxLayerList.of(pl, dupLayer) }

        // ParchmentItemAnimationSpec & ParchmentItemAnimationElement & Node
        val fadeSpec = tween<Float>(100)
        val placeSpec = tween<IntOffset>(100)
        val spec = ParchmentItemAnimationSpec(fadeSpec, placeSpec, fadeSpec)
        val emptySpec = ParchmentItemAnimationSpec(null, null, null)
        assertReflexiveEquals(spec)
        assertReflexiveEquals(emptySpec)
        assertFalse(spec.equals("x"))
        assertNotEquals(spec, ParchmentItemAnimationSpec(null, placeSpec, fadeSpec))
        assertNotEquals(spec, ParchmentItemAnimationSpec(fadeSpec, null, fadeSpec))
        assertNotEquals(spec, ParchmentItemAnimationSpec(fadeSpec, placeSpec, null))
        assertTrue(spec.isEnabled)
        assertFalse(emptySpec.isEnabled)

        val animEl = ParchmentItemAnimationElement(fadeSpec, placeSpec, fadeSpec)
        val animEmptyEl = ParchmentItemAnimationElement(null, null, null)
        assertReflexiveEquals(animEl)
        assertReflexiveEquals(animEmptyEl)
        assertFalse(animEl.equals("x"))
        assertNotEquals(animEl, ParchmentItemAnimationElement(null, placeSpec, fadeSpec))
        assertNotEquals(animEl, ParchmentItemAnimationElement(fadeSpec, null, fadeSpec))
        assertNotEquals(animEl, ParchmentItemAnimationElement(fadeSpec, placeSpec, null))
        val animNode = animEl.create()
        animEmptyEl.update(animNode)
        assertEquals(emptySpec, animNode.spec)
        val info = InspectorInfo()
        with(animEl) { info.inspectableProperties() }
        with(animNode) {
            val existing = ParchmentCompositeParentData(spec, "payload")
            val replaced = Density(1f).modifyParentData(existing) as ParchmentCompositeParentData
            assertEquals(emptySpec, replaced.animationSpec)
            assertEquals("payload", replaced.previous)
        }

        // ListMeasuredRow.maxAxisDimension (null extras, smaller & larger extras across both axes)
        verifyMeasuredRowAndArrayKeys()
    }

    private fun verifyMeasuredRowAndArrayKeys() {
        val basePlaceable = TestFixedPlaceable(40, 50)
        val rowNoExtras = ListMeasuredRow(0, 1L, basePlaceable, IntOffset.Zero)
        assertEquals(40, rowNoExtras.width)
        assertEquals(50, rowNoExtras.height)
        val rowWithExtras =
            ListMeasuredRow(
                position = 0,
                key = 1L,
                placeable = basePlaceable,
                offset = IntOffset.Zero,
                extraPlaceables = listOf(TestFixedPlaceable(30, 80), TestFixedPlaceable(70, 20)),
            )
        assertEquals(70, rowWithExtras.width)
        assertEquals(80, rowWithExtras.height)

        // ArrayKeys in ParchmentViewability: wide LongArray branch & compact ByteArray branch.
        val viewCfg = ParchmentViewabilityConfig(minVisibleFraction = 0.1f, impressionDwellMillis = 0L)
        val wideTracker = ParchmentViewabilityTracker(viewCfg)
        val wideItems =
            listOf(
                ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(100, 10)),
                ParchmentItemInfo(1, 1_000L, IntOffset(0, 10), IntSize(100, 10)),
                ParchmentItemInfo(2, 2_000L, IntOffset(0, 20), IntSize(100, 10)),
                ParchmentItemInfo(3, 3_000L, IntOffset(0, 30), IntSize(100, 10)),
                ParchmentItemInfo(4, 10_000L, IntOffset(0, 40), IntSize(100, 10)),
            )
        wideTracker.evaluateLayoutInfo(
            ParchmentLayoutInfo(wideItems, 0L, 100L, 5, IntSize(100, 100), Orientation.Vertical),
            nowMillis = 0L,
            onEvent = {},
        )
        assertTrue(0L in wideTracker.visibleKeys)
        assertTrue(10_000L in wideTracker.visibleKeys)
        assertFalse(5L in wideTracker.visibleKeys)
        assertEquals(5, wideTracker.visibleKeys.size)
        assertEquals(setOf(0L, 1_000L, 2_000L, 3_000L, 10_000L), wideTracker.visibleKeys.toSet())

        val byteSpanTracker = ParchmentViewabilityTracker(viewCfg)
        val byteSpanItems =
            listOf(
                ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(100, 10)),
                ParchmentItemInfo(1, 10L, IntOffset(0, 10), IntSize(100, 10)),
                ParchmentItemInfo(2, 20L, IntOffset(0, 20), IntSize(100, 10)),
                ParchmentItemInfo(3, 30L, IntOffset(0, 30), IntSize(100, 10)),
                ParchmentItemInfo(4, 40L, IntOffset(0, 40), IntSize(100, 10)),
            )
        byteSpanTracker.evaluateLayoutInfo(
            ParchmentLayoutInfo(byteSpanItems, 0L, 200L, 5, IntSize(100, 200), Orientation.Vertical),
            nowMillis = 0L,
            onEvent = {},
        )
        assertEquals(5, byteSpanTracker.visibleKeys.size)
        assertTrue(0L in byteSpanTracker.visibleKeys)
        assertTrue(40L in byteSpanTracker.visibleKeys)
        assertFalse(999L in byteSpanTracker.visibleKeys)
        assertFalse(25L in byteSpanTracker.visibleKeys)
        assertEquals(setOf(0L, 10L, 20L, 30L, 40L), byteSpanTracker.visibleKeys.toSet())
    }
}
