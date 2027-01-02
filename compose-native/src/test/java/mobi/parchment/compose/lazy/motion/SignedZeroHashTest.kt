// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentDepthLayer
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentMagneticSnapPolicy
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentParallaxLayer
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentProjectedBounds
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.StickyHeaderState
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.parchmentImageParallax
import mobi.parchment.compose.lazy.withDimAlpha
import mobi.parchment.compose.lazy.withShadowElevation
import mobi.parchment.compose.lazy.withSpecularIntensity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

internal class SignedZeroHashTest {
    @Test
    fun observerEventsAndConfigurationUseOneKeyForBothSignsOfZero() {
        assertZeroKey { ParchmentViewabilityEvent(ParchmentViewabilityEventType.EXITED, 0, 1L, it, 0L) }
        assertZeroKey { ParchmentPlaybackFocusConfig(targetFocusFraction = it) }
        assertZeroKey { ParchmentPlaybackFocusConfig(hysteresisFraction = it) }
        assertZeroKey { ParchmentHapticDetentConfig(maxVelocityPxPerSec = it) }
        assertZeroKey { ParchmentMagneticSnapPolicy(1f, it) }
        assertZeroKey { ParchmentPivotBringIntoViewSpec(pivotFraction = it) }
        assertZeroKey { ParchmentPivotBringIntoViewSpec(itemFraction = it) }
    }

    @Test
    fun itemGeometryAndModifiersUseOneKeyForBothSignsOfZero() {
        assertZeroKey { StickyHeaderState(1L, 0, it) }
        assertZeroKey { StickyHeaderState(1L, 0, 0f, pushProgress = it) }
        assertZeroKey { ParchmentCarouselItemInfo(it, 0f, 1, 1) }
        assertZeroKey { ParchmentCarouselItemInfo(0f, it, 1, 1) }
        assertZeroKey { ParchmentCarouselOptions(itemMaskParallaxFactor = it) }
        assertZeroKey { Modifier.maskClipFade(minAlpha = it) }
        assertZeroKey { Modifier.maskClipFade(startMaskFraction = it) }
        assertZeroKey { ParchmentDepthLayer(it) }
        assertZeroKey { ParchmentDepthLayer(1f, it) }
        val scenes = ParchmentSceneList(listOf(ParchmentSceneSpec(1L, 1.dp)))
        assertZeroKey { ParchmentParallaxLayer(0, it, scenes) {} }
        val state = ParchmentState()
        assertZeroKey { Modifier.parchmentImageParallax(state, 0, speed = it) }
        assertZeroKey { Modifier.parchmentImageParallax(state, 0, maxTravelPx = it) }
    }

    @Test
    fun motionAndBoundsUseOneKeyForBothSignsOfZero() {
        assertZeroKey { ParchmentMotionPose(0, it, 0f, 1f, 1, false) }
        assertZeroKey { ParchmentMotionPose(0, 0f, it, 1f, 1, false) }
        assertZeroKey { ParchmentMotionPose(0, 0f, 0f, it, 1, false) }
        val pose = ParchmentMotionPose(0, 0f, 0f, 1f, 1, false)
        assertZeroKey { pose.withContext(scrollVelocityPxPerSecond = it) }
        assertZeroKey { ParchmentProjectedBounds(it, 0f, 1f, 1f) }
        assertZeroKey { ParchmentProjectedBounds(0f, it, 1f, 1f) }
        assertZeroKey { ParchmentProjectedBounds(-1f, 0f, it, 1f) }
        assertZeroKey { ParchmentProjectedBounds(0f, -1f, 1f, it) }
    }

    @Test
    fun transformsUseOneKeyForBothSignsOfZero() {
        val identity = ParchmentTransformResult.Identity
        assertZeroKey { identity.withScale(it, 1f) }
        assertZeroKey { identity.withScale(1f, it) }
        assertZeroKey { identity.withAlpha(it) }
        assertZeroKey { identity.withZIndex(it) }
        assertZeroKey { identity.withTranslation(translationX = it) }
        assertZeroKey { identity.withTranslation(translationY = it) }
        assertZeroKey { identity.withRotation(rotationX = it) }
        assertZeroKey { identity.withRotation(rotationY = it) }
        assertZeroKey { identity.withRotation(rotationZ = it) }
        assertZeroKey { identity.withShadowElevation(it) }
        assertZeroKey { identity.withDimAlpha(it) }
        assertZeroKey { identity.withSpecularIntensity(it) }
    }

    @Test
    fun presetsUseOneKeyForBothSignsOfZero() {
        val presets = ParchmentMotionPresets
        assertZeroKey { presets.arcPath(it) }
        assertZeroKey { presets.arcPath(1f, it) }
        assertZeroKey { presets.coverFlow(maxRotationYDeg = it) }
        assertZeroKey { presets.coverFlow(minScale = it) }
        assertZeroKey { presets.coverFlow(minAlpha = it) }
        assertZeroKey { presets.stackedCards(scaleStep = it) }
        assertZeroKey { presets.stackedCards(offsetStepPx = it) }
        assertZeroKey { presets.coverFlow3D(maxRotationDeg = it) }
        assertZeroKey { presets.coverFlow3D(minScale = it) }
        assertZeroKey { presets.coverFlow3D(overlapCompressionFraction = it) }
        assertZeroKey { presets.coverFlow3D(maxDimAlpha = it) }
        assertZeroKey { presets.cylindricalWheel(radiusPx = it) }
        assertZeroKey { presets.cylindricalWheel(minScale = it) }
        assertZeroKey { presets.cardCube(maxDimAlpha = it) }
        assertZeroKey { presets.bookFlip(maxDimAlpha = it) }
        assertZeroKey { presets.accordionFold(maxDimAlpha = it) }
        assertZeroKey { presets.helixDepthWheel(twistDegrees = it) }
        assertZeroKey { presets.helixDepthWheel(depthScale = it) }
        assertZeroKey { presets.helixDepthWheel(radialOffsetPx = it) }
        assertZeroKey { presets.cardDeckStack(scaleStep = it) }
        assertZeroKey { presets.cardDeckStack(offsetStepPx = it) }
        assertZeroKey { presets.cardDeckStack(fanRotationDeg = it) }
    }

    // Vary one field at a time because two sign changes can cancel out in a combined hash.
    private fun assertZeroKey(create: (Float) -> Any) {
        val positive = create(0f)
        val negative = create(-0f)
        assertEquals(positive, negative)
        assertEquals(positive.hashCode(), negative.hashCode())
        assertFalse(hashSetOf(positive).add(negative))
        assertEquals("found", hashMapOf(negative to "found")[positive])
    }
}
