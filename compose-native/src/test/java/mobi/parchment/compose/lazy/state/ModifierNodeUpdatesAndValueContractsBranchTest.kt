// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import android.os.Looper
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.MutableSpatialPose
import mobi.parchment.compose.lazy.ParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentChromeScrollState
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.computeCarouselContentShiftPx
import mobi.parchment.compose.lazy.computeMaskClipFadeAlpha
import mobi.parchment.compose.lazy.internal.motion.CoverFlow3DPolicy
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.parchmentHapticDetents
import mobi.parchment.compose.lazy.parchmentPlaybackFocusTarget
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.parchmentWorkloadHints
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.WorkloadHintSink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class ModifierNodeUpdatesAndValueContractsBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertReflexiveEquals(value: Any) {
        val alias: Any = value
        assertTrue(value == alias)
        assertEquals(value.hashCode(), alias.hashCode())
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected IllegalArgumentException but got $error", error is IllegalArgumentException)
    }

    private fun makeState(orientation: Orientation = Orientation.Vertical): ParchmentState {
        val state = ParchmentState()
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(1000L)
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 1L, IntOffset(0, 0), IntSize(160, 160)),
                        ParchmentItemInfo(1, 2L, IntOffset(160, 160), IntSize(160, 160)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 320L,
                totalItemsCount = 10,
                viewportSize = IntSize(320, 320),
                orientation = orientation,
            ),
            0,
            0,
            null,
        )
        return state
    }

    @Test
    public fun hapticNodeCoversScrollBoundaryConfigSwitchesAndDetach() {
        val stateA = makeState()
        val stateB = makeState()
        val initCfg = ParchmentHapticDetentConfig(enabled = true, soundFallbackEnabled = true, minIntervalMillis = 0L)
        var hapticState by mutableStateOf(stateA)
        var hapticCfg by mutableStateOf(initCfg)
        var mountHaptic by mutableStateOf(true)

        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                val mod =
                    if (mountHaptic) {
                        Modifier.fillMaxSize().parchmentHapticDetents(hapticState, hapticCfg)
                    } else {
                        Modifier.fillMaxSize()
                    }
                Box(modifier = mod)
            },
        ) { host ->
            stateA.applyMeasureResult(
                ParchmentLayoutInfo(
                    visibleItemsInfo = listOf(ParchmentItemInfo(1, 2L, IntOffset(0, 10), IntSize(160, 160))),
                    viewportStartOffset = 100L,
                    viewportEndOffset = 420L,
                    totalItemsCount = 10,
                    viewportSize = IntSize(320, 320),
                    orientation = Orientation.Vertical,
                ),
                1,
                10,
                null,
            )
            host.stepFrames(2)
            hapticState = stateB
            host.stepFrames(1)
            hapticCfg = ParchmentHapticDetentConfig(true, snapTickEnabled = false, soundFallbackEnabled = true)
            host.stepFrames(1)
            hapticCfg = ParchmentHapticDetentConfig.Disabled
            host.stepFrames(1)
            hapticCfg = ParchmentHapticDetentConfig(enabled = true, soundFallbackEnabled = false)
            host.stepFrames(1)
            mountHaptic = false
            host.stepFrames(1)
        }
    }

    @Test
    public fun workloadHintsNodeCoversDragInteractionsAndUpdates() {
        val stateA = makeState()
        val stateB = makeState()
        val hintEvents = AtomicInteger(0)
        val sinkA = WorkloadHintSink { _, _, _ -> hintEvents.incrementAndGet() }
        val sinkB = WorkloadHintSink { _, _, _ -> hintEvents.addAndGet(2) }
        var hintState by mutableStateOf(stateA)
        var activeSink by mutableStateOf<WorkloadHintSink?>(sinkA)
        var hintThreshold by mutableFloatStateOf(500f)

        assertThrowsIllegalArgument { Modifier.parchmentWorkloadHints(stateA, sinkA, 0f) }
        assertThrowsIllegalArgument { Modifier.parchmentWorkloadHints(stateA, sinkA, Float.NaN) }
        assertEquals(Modifier, Modifier.parchmentWorkloadHints(stateA, null))

        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                Box(Modifier.fillMaxSize().parchmentWorkloadHints(hintState, activeSink, hintThreshold))
            },
        ) { host ->
            val dragStart = DragInteraction.Start()
            runBlocking {
                stateA.interactionSource.emit(dragStart)
                stateA.interactionSource.emit(DragInteraction.Stop(dragStart))
                val drag2 = DragInteraction.Start()
                stateA.interactionSource.emit(drag2)
                stateA.interactionSource.emit(DragInteraction.Cancel(drag2))
            }
            stateA.scrollCommandGeneration++
            host.stepFrames(2)
            activeSink = sinkB
            host.stepFrames(1)
            hintThreshold = 800f
            host.stepFrames(1)
            hintState = stateB
            host.stepFrames(1)
            activeSink = null
            host.stepFrames(1)
            assertTrue(hintEvents.get() > 0)
        }
    }

    @Test
    public fun playbackFocusTargetAndChromeScrollCoverUpdatesAndSaveRestore() {
        val stateA = makeState()
        val focusCfg = ParchmentPlaybackFocusConfig(dwellMillis = 0L, preferFocusedItem = true)
        val focusStateA = ParchmentPlaybackFocusState(focusCfg)
        val focusStateB = ParchmentPlaybackFocusState(focusCfg)
        var playbackFocus by mutableStateOf(focusStateA)
        var targetIndex by mutableIntStateOf(0)
        var targetKey by mutableLongStateOf(1L)
        var mountFocusTarget by mutableStateOf(true)
        val requester = FocusRequester()
        lateinit var chromeState: ParchmentChromeScrollState

        assertThrowsIllegalArgument { Modifier.parchmentPlaybackFocusTarget(focusStateA, -1, 1L) }

        withComposeNativeHost(
            width = 240,
            height = 240,
            content = {
                chromeState = rememberParchmentChromeScrollState(stateA, 100.dp, 20.dp, 20.dp)
                val baseMod =
                    Modifier
                        .fillMaxSize()
                        .parchmentCollapsingHeader(chromeState, parallaxFactor = 0.5f, fadeContent = true)
                        .parchmentCollapsingHeader(chromeState, parallaxFactor = 0.5f, fadeContent = false)
                Box(modifier = baseMod) {
                    if (mountFocusTarget) {
                        Box(
                            Modifier
                                .size(100.dp)
                                .focusRequester(requester)
                                .parchmentPlaybackFocusTarget(playbackFocus, targetIndex, targetKey)
                                .focusable(),
                        )
                    }
                }
            },
        ) { host ->
            targetIndex = 1
            host.stepFrames(1)
            val revA0 = focusStateA.focusRevision
            requester.requestFocus()
            host.stepFrames(2)
            assertTrue(focusStateA.focusRevision > revA0)
            targetIndex = 2
            host.stepFrames(1)
            targetKey = 2L
            host.stepFrames(1)
            val revB0 = focusStateB.focusRevision
            playbackFocus = focusStateB
            host.stepFrames(1)
            assertTrue(focusStateB.focusRevision > revB0)
            mountFocusTarget = false
            host.stepFrames(1)
            verifyChromeSaveRestore(chromeState)
        }
        assertThrowsIllegalArgument { Modifier.parchmentCollapsingHeader(chromeState, Float.NaN) }
    }

    private fun verifyChromeSaveRestore(chromeState: ParchmentChromeScrollState) {
        val saved = chromeState.save()
        chromeState.restore(saved)
        chromeState.restore(doubleArrayOf(1.0))
        chromeState.restore(doubleArrayOf(0.5, 0.0, Double.NaN))
        chromeState.snapToNearestEdge()
        chromeState.reset()
    }

    private fun shadingMotionPolicy(): ParchmentSpatialMotionPolicy =
        ParchmentSpatialMotionPolicy { pose ->
            dimAlpha = if (pose.itemIndex == 0) 0.4f else 0f
            specularIntensity = if (pose.itemIndex == 0) 0.35f else 0f
            visible = pose.itemIndex != 99
            zIndex = 2f
        }

    @Test
    public fun cardTransformAndSurfaceDrawNodesCoverShadingClippingCullingAndUpdateTarget() {
        val stateV = makeState(Orientation.Vertical)
        val stateH = makeState(Orientation.Horizontal)
        val shadingPolicy = shadingMotionPolicy()
        val coverFlow3d = ParchmentMotionPresets.coverFlow3D()
        val cullingPolicy =
            ParchmentSpatialMotionPolicy { _ ->
                visible = false
                alpha = 0f
            }
        var activeState by mutableStateOf(stateV)
        var activeIndex by mutableIntStateOf(0)
        var activePolicy by mutableStateOf<ParchmentSpatialMotionPolicy>(shadingPolicy)
        var cullOffscreen by mutableStateOf(false)
        var clipShape by mutableStateOf<Shape?>(null)
        val requester = FocusRequester()

        withComposeNativeHost(
            width = 200,
            height = 200,
            content = {
                Box(
                    Modifier
                        .size(120.dp)
                        .focusRequester(requester)
                        .parchmentSpatialMotion(activeState, activeIndex, activePolicy, cullOffscreen, clipShape)
                        .focusable(),
                )
            },
        ) { host ->
            host.drawFrame()
            clipShape = RoundedCornerShape(12.dp)
            requester.requestFocus()
            host.stepFrames(2)
            host.drawFrame()
            activeState = stateH
            host.stepFrames(2)
            host.drawFrame()
            activeIndex = 1
            host.stepFrames(1)
            host.drawFrame()
            activeIndex = 50
            host.stepFrames(1)
            host.drawFrame()
            activeIndex = 0
            cullOffscreen = true
            activePolicy = cullingPolicy
            host.stepFrames(2)
            host.drawFrame()
            activePolicy = coverFlow3d
            host.stepFrames(2)
            host.drawFrame()
        }
        verifyReducedMotionSpatialDraw(stateV, shadingPolicy)
    }

    private fun verifyReducedMotionSpatialDraw(
        stateV: ParchmentState,
        shadingPolicy: ParchmentSpatialMotionPolicy,
    ) {
        withComposeNativeHost(
            width = 200,
            height = 200,
            motionScaleFactor = 0f,
            content = {
                Box(Modifier.size(120.dp).parchmentSpatialMotion(stateV, 0, shadingPolicy, cullOffscreen = true))
            },
        ) { host ->
            host.drawFrame()
        }
    }

    @Test
    public fun viewabilityEventCarouselItemInfoAndSpatialPoliciesCoverValidationAndEquality() {
        // ParchmentViewabilityEvent
        val enter = ParchmentViewabilityEventType.ENTERED
        assertThrowsIllegalArgument { ParchmentViewabilityEvent(enter, -1, 1L, 0.5f, 0L) }
        assertThrowsIllegalArgument { ParchmentViewabilityEvent(enter, 0, 1L, -0.1f, 0L) }
        assertThrowsIllegalArgument { ParchmentViewabilityEvent(enter, 0, 1L, 1.1f, 0L) }
        assertThrowsIllegalArgument { ParchmentViewabilityEvent(enter, 0, 1L, Float.NaN, 0L) }
        assertThrowsIllegalArgument { ParchmentViewabilityEvent(enter, 0, 1L, 0.5f, -1L) }
        val ev = ParchmentViewabilityEvent(ParchmentViewabilityEventType.ENTERED, 1, 10L, 0.7f, 100L)
        assertReflexiveEquals(ev)
        assertFalse(ev.equals("x"))
        assertTrue(ev.toString().contains("ParchmentViewabilityEvent"))
        assertNotEquals(ev, ParchmentViewabilityEvent(ParchmentViewabilityEventType.EXITED, 1, 10L, 0.7f, 100L))
        assertNotEquals(ev, ParchmentViewabilityEvent(ParchmentViewabilityEventType.ENTERED, 2, 10L, 0.7f, 100L))
        assertNotEquals(ev, ParchmentViewabilityEvent(ParchmentViewabilityEventType.ENTERED, 1, 11L, 0.7f, 100L))
        assertNotEquals(ev, ParchmentViewabilityEvent(ParchmentViewabilityEventType.ENTERED, 1, 10L, 0.8f, 100L))
        assertNotEquals(ev, ParchmentViewabilityEvent(ParchmentViewabilityEventType.ENTERED, 1, 10L, 0.7f, 200L))

        // ParchmentCarouselItemInfo & scope helpers
        assertThrowsIllegalArgument { ParchmentCarouselItemInfo(-0.1f, 0.5f, 10, 20) }
        assertThrowsIllegalArgument { ParchmentCarouselItemInfo(1.1f, 0.5f, 10, 20) }
        assertThrowsIllegalArgument { ParchmentCarouselItemInfo(Float.NaN, 0.5f, 10, 20) }
        assertThrowsIllegalArgument { ParchmentCarouselItemInfo(0.5f, -0.1f, 10, 20) }
        assertThrowsIllegalArgument { ParchmentCarouselItemInfo(0.5f, 1.1f, 10, 20) }
        assertThrowsIllegalArgument { ParchmentCarouselItemInfo(0.5f, Float.NaN, 10, 20) }
        assertThrowsIllegalArgument { ParchmentCarouselItemInfo(0.5f, 0.5f, -1, 20) }
        assertThrowsIllegalArgument { ParchmentCarouselItemInfo(0.5f, 0.5f, 10, -1) }
        val ci = ParchmentCarouselItemInfo.fromExtents(50, 100)
        assertReflexiveEquals(ci)
        assertFalse(ci.equals("x"))
        assertTrue(ci.toString().contains("ParchmentCarouselItemInfo"))
        assertNotEquals(ci, ParchmentCarouselItemInfo(0.2f, 0.5f, 50, 100))
        assertNotEquals(ci, ParchmentCarouselItemInfo(0.5f, 0.2f, 50, 100))
        assertNotEquals(ci, ParchmentCarouselItemInfo(0.5f, 0.5f, 60, 100))
        assertNotEquals(ci, ParchmentCarouselItemInfo(0.5f, 0.5f, 50, 120))
        assertEquals(0f, ParchmentCarouselItemInfo.fromExtents(10, 0).focalFraction, 0f)
        assertEquals(1f, computeMaskClipFadeAlpha(Float.NaN, 0.4f, 0.5f), 0f)
        assertEquals(1f, computeMaskClipFadeAlpha(0.2f, 0.4f, 0.5f), 0f)
        assertEquals(0f, computeMaskClipFadeAlpha(1f, 0f, 1f), 0f)
        assertEquals(0.4f, computeMaskClipFadeAlpha(1f, 0.4f, 0.5f), 1e-5f)
        assertEquals(0.7f, computeMaskClipFadeAlpha(0.75f, 0.4f, 0.5f), 1e-5f)
        assertEquals(0, computeCarouselContentShiftPx(fullExtentPx = 100, exposedExtentPx = 100, parallaxFactor = 0.5f))
        assertEquals(0, computeCarouselContentShiftPx(fullExtentPx = 100, exposedExtentPx = 50, parallaxFactor = 0f))
        assertEquals(-25, computeCarouselContentShiftPx(100, 50, 0.5f))
        assertEquals(-50, computeCarouselContentShiftPx(100, 50, 1f))
        assertEquals(-13, computeCarouselContentShiftPx(100, 50, 0.25f))
    }

    @Test
    public fun coverFlow3dPolicyCoversEqualityAndDirectEvaluation() {
        // CoverFlow3DPolicy equality & direct evaluation across orientations/reducedMotion.
        val cfA = CoverFlow3DPolicy(42f, 0.8f, 0.28f, 0.35f, 12f)
        assertReflexiveEquals(cfA)
        assertFalse(cfA.equals("x"))
        assertNotEquals(cfA, CoverFlow3DPolicy(30f, 0.8f, 0.28f, 0.35f, 12f))
        assertNotEquals(cfA, CoverFlow3DPolicy(42f, 0.7f, 0.28f, 0.35f, 12f))
        assertNotEquals(cfA, CoverFlow3DPolicy(42f, 0.8f, 0.1f, 0.35f, 12f))
        assertNotEquals(cfA, CoverFlow3DPolicy(42f, 0.8f, 0.28f, 0.2f, 12f))
        assertNotEquals(cfA, CoverFlow3DPolicy(42f, 0.8f, 0.28f, 0.35f, 16f))
        val scope = ParchmentMotionTransformScope()
        val pose =
            MutableSpatialPose().apply {
                centerDistancePx = 75f
                normalizedProgress = 0.5f
                itemExtentPx = 100
                viewportExtentPx = 300
                orientation = Orientation.Vertical
                reducedMotion = true
            }
        with(cfA) { scope.evaluateDirect(pose) }
        assertEquals(1f, scope.scaleX, 0f)
        pose.reducedMotion = false
        with(cfA) { scope.evaluateDirect(pose) }
        assertTrue(scope.rotationX != 0f)
        pose.orientation = Orientation.Horizontal
        pose.isRtl = true
        with(cfA) { scope.evaluateDirect(pose) }
        assertTrue(scope.rotationY != 0f)
        pose.viewportExtentPx = 0
        pose.itemExtentPx = 0
        with(cfA) { scope.evaluateDirect(pose) }
        assertTrue(scope.rotationY != 0f)
    }
}
