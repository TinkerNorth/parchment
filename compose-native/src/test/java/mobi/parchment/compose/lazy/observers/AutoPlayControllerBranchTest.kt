// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.FLAG_DRAG_PAUSED
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentAutoPlayLoopMode
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.computeNextAutoPlayStep
import mobi.parchment.compose.lazy.interactions.withMountedGestureHost
import mobi.parchment.compose.lazy.internal.core.CarouselPageSource
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.isSpokenAccessibilityActive
import mobi.parchment.compose.lazy.parchmentAutoPlayFocusPause
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.resolveActiveAutoPlayIndex
import mobi.parchment.compose.lazy.resolveAutoPlayReachableCount
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class AutoPlayControllerBranchTest {
    @After
    public fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        val error = runCatching(block).exceptionOrNull()
        assertTrue("Expected IllegalArgumentException but got $error", error is IllegalArgumentException)
    }

    private class FakeCarouselResolver(
        override val itemCount: Int,
        override val carouselStep: Int,
        override val carouselMaxScroll: Long,
        override val carouselIsCircular: Boolean = false,
    ) : ScrollTargetResolver,
        CarouselPageSource {
        override val viewportExtent: Int = 200
        override val carouselItemCount: Int
            get() = itemCount

        override fun indexForKey(key: Any): Int = (key as? Long)?.toInt() ?: -1

        override fun scrollOffsetForItem(
            index: Int,
            edgeFromPadding: Int,
        ): Long = (index * carouselStep.toLong() + edgeFromPadding).coerceIn(0L, carouselMaxScroll)
    }

    @Test
    public fun autoPlayPureMathSaverConfigAndClampedCarouselEdgesCoverAllBranches() {
        val state = ParchmentState()
        assertThrowsIllegalArgument { ParchmentAutoPlayController(state, intervalMillis = 0L) }
        assertThrowsIllegalArgument { ParchmentAutoPlayController(state, resumeDelayMillis = -1L) }

        // computeNextAutoPlayStep: itemCount <= 1, WRAP, PING_PONG both ends & negative dir, STOP mid & end.
        assertTrue(computeNextAutoPlayStep(0, 1, ParchmentAutoPlayLoopMode.WRAP, 1).reachedStop)
        assertEquals(0, computeNextAutoPlayStep(2, 3, ParchmentAutoPlayLoopMode.WRAP, 1).nextIndex)
        val bounceEnd = computeNextAutoPlayStep(2, 3, ParchmentAutoPlayLoopMode.PING_PONG, 1)
        assertEquals(1, bounceEnd.nextIndex)
        assertEquals(-1, bounceEnd.nextDirection)
        val bounceStart = computeNextAutoPlayStep(0, 3, ParchmentAutoPlayLoopMode.PING_PONG, -1)
        assertEquals(1, bounceStart.nextIndex)
        assertEquals(1, bounceStart.nextDirection)
        val midBack = computeNextAutoPlayStep(1, 3, ParchmentAutoPlayLoopMode.PING_PONG, -1)
        assertEquals(0, midBack.nextIndex)
        assertFalse(computeNextAutoPlayStep(1, 3, ParchmentAutoPlayLoopMode.STOP, 1).reachedStop)
        assertTrue(computeNextAutoPlayStep(2, 3, ParchmentAutoPlayLoopMode.STOP, 1).reachedStop)

        // resolveAutoPlayReachableCount: <=1, non-carousel, circular, zero max, finite.
        assertEquals(1, resolveAutoPlayReachableCount(state, 1))
        assertEquals(5, resolveAutoPlayReachableCount(state, 5))
        val circularCarousel = FakeCarouselResolver(5, 100, 1000L, carouselIsCircular = true)
        state.attach(circularCarousel, circularCarousel)
        assertEquals(5, resolveAutoPlayReachableCount(state, 5))
        state.detach(circularCarousel)
        val zeroMaxCarousel = FakeCarouselResolver(5, 100, 0L, carouselIsCircular = false)
        state.attach(zeroMaxCarousel, zeroMaxCarousel)
        assertEquals(1, resolveAutoPlayReachableCount(state, 5))
        state.detach(zeroMaxCarousel)
        val finiteCarousel = FakeCarouselResolver(5, 100, 200L, carouselIsCircular = false)
        state.attach(finiteCarousel, finiteCarousel)
        assertEquals(3, resolveAutoPlayReachableCount(state, 5))

        // resolveActiveAutoPlayIndex: empty fallback, vertical, horizontal.
        assertEquals(0, resolveActiveAutoPlayIndex(state))
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(2, 2L, IntOffset(10, 0), IntSize(180, 100))),
                viewportStartOffset = 200L,
                viewportEndOffset = 400L,
                totalItemsCount = 5,
                viewportSize = IntSize(200, 100),
                orientation = Orientation.Horizontal,
            ),
            firstIndex = 2,
            firstOffset = 0,
            nextAnchor = null,
        )
        assertEquals(2, resolveActiveAutoPlayIndex(state))
    }

    @Test
    public fun autoPlayControllerConfigAndAdvanceCoverAllBranches() {
        val state = ParchmentState()
        val finiteCarousel = FakeCarouselResolver(5, 100, 200L, carouselIsCircular = false)
        state.attach(finiteCarousel, finiteCarousel)
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(2, 2L, IntOffset(10, 0), IntSize(180, 100))),
                viewportStartOffset = 200L,
                viewportEndOffset = 400L,
                totalItemsCount = 5,
                viewportSize = IntSize(200, 100),
                orientation = Orientation.Horizontal,
            ),
            firstIndex = 2,
            firstOffset = 0,
            nextAnchor = null,
        )

        // Clamped-forward carousel advanceNow & advanceSingleStep with STOP mode.
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(200L)
        state.scrollEngine.jumpTo(200L)
        val controller =
            ParchmentAutoPlayController(
                state = state,
                intervalMillis = 500L,
                enabled = true,
                loopMode = ParchmentAutoPlayLoopMode.STOP,
                resumeDelayMillis = 100L,
            )
        controller.advanceNow()
        assertTrue(controller.isPaused)
        assertEquals(1f, controller.progress, 0f)
        controller.togglePaused() // resumes from FLAG_STOPPED_END
        assertFalse(controller.isPaused)
        controller.togglePaused() // pauses
        assertTrue(controller.isPaused)

        // syncConfig changing loopMode & invalid arguments.
        assertThrowsIllegalArgument { controller.syncConfig(0L, true, ParchmentAutoPlayLoopMode.WRAP, 0L, false) }
        assertThrowsIllegalArgument { controller.syncConfig(100L, true, ParchmentAutoPlayLoopMode.WRAP, -1L, false) }
        controller.syncConfig(200L, true, ParchmentAutoPlayLoopMode.PING_PONG, 50L, false)
        assertEquals(ParchmentAutoPlayLoopMode.PING_PONG, controller.loopMode)
        controller.syncConfig(200L, false, ParchmentAutoPlayLoopMode.WRAP, 50L, true)
        assertFalse(controller.isEnabled)
        assertTrue(controller.isPaused)

        // Saver saves & restores paused=true and paused=false.
        verifySaverSingleStepAndAccessibility(state, controller)
    }

    private fun verifySaverSingleStepAndAccessibility(
        state: ParchmentState,
        controller: ParchmentAutoPlayController,
    ) {
        val saver = ParchmentAutoPlayController.saver(state, 300L, true, ParchmentAutoPlayLoopMode.WRAP, 50L)
        val scope = SaverScope { true }
        val savedPaused = with(saver) { scope.save(controller) }
        assertEquals(true, savedPaused)
        val restoredPaused = checkNotNull(saver.restore(true))
        assertTrue(restoredPaused.isPaused)
        val restoredActive = checkNotNull(saver.restore(false))
        assertFalse(restoredActive.isPaused)

        val singleState = ParchmentState()
        val singleController = ParchmentAutoPlayController(singleState)
        runBlocking {
            assertFalse(singleController.advanceSingleStep())
        }

        assertFalse(isSpokenAccessibilityActive(null))
        val app = RuntimeEnvironment.getApplication()
        val am = app.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(am).setTouchExplorationEnabled(false)
        shadowOf(am).setEnabled(false)
        assertFalse(isSpokenAccessibilityActive(am))
        shadowOf(am).setTouchExplorationEnabled(true)
        assertTrue(isSpokenAccessibilityActive(am))
        shadowOf(am).setTouchExplorationEnabled(false)
        shadowOf(am).setEnabled(false)
    }

    @Test
    public fun autoPlayEffectsFocusPauseAndLoopAdvanceInsideMountedHost() {
        val stateA = createMountedAutoPlayState()
        val stateB = ParchmentState()
        var intervalMs by mutableLongStateOf(48L)
        var enabled by mutableStateOf(true)
        var loopMode by mutableStateOf(ParchmentAutoPlayLoopMode.WRAP)
        var resumeDelayMs by mutableLongStateOf(16L)
        var useControllerB by mutableStateOf(false)
        var mountFocusBox by mutableStateOf(true)
        val focusRequester = FocusRequester()
        lateinit var controllerA: ParchmentAutoPlayController
        val controllerB = ParchmentAutoPlayController(stateB)

        withMountedGestureHost(
            width = 200,
            height = 200,
            content = {
                controllerA = rememberParchmentAutoPlayController(stateA, intervalMs, enabled, loopMode, resumeDelayMs)
                if (mountFocusBox) {
                    val activeCtrl = if (useControllerB) controllerB else controllerA
                    Box(
                        Modifier
                            .fillMaxSize()
                            .focusRequester(focusRequester)
                            .parchmentAutoPlayFocusPause(activeCtrl)
                            .focusable(),
                    )
                }
            },
        ) { host ->
            host.stepFrames(8)
            assertTrue(controllerA.progress >= 0f)
            focusRequester.requestFocus()
            host.stepFrames(2)
            assertTrue(controllerA.isPaused)

            val beforeEpoch = controllerA.keyInteractionEpoch
            host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            host.view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(controllerA.keyInteractionEpoch > beforeEpoch)

            useControllerB = true
            host.stepFrames(2)
            assertTrue(controllerB.isPaused)
            host.stepFrames(4)
            mountFocusBox = false
            host.stepFrames(2)
            assertFalse(controllerB.isPaused)

            controllerA.setFlag(FLAG_DRAG_PAUSED, active = true, cancelJob = true, resetProgress = true)
            host.stepFrames(2)
            resumeDelayMs = 0L
            intervalMs = 64L
            loopMode = ParchmentAutoPlayLoopMode.STOP
            host.stepFrames(3)
            enabled = false
            host.stepFrames(2)
            assertTrue(controllerA.isPaused)
            assertNotNull(controllerA)
        }
    }

    private fun createMountedAutoPlayState(): ParchmentState {
        val state = ParchmentState()
        val resolver = FakeCarouselResolver(itemCount = 4, carouselStep = 100, carouselMaxScroll = 300L)
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.scrollEngine.updateBounds(300L)
        state.attach(resolver, resolver)
        state.applyMeasureResult(
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 0L, IntOffset(0, 0), IntSize(100, 100))),
                viewportStartOffset = 0L,
                viewportEndOffset = 200L,
                totalItemsCount = 4,
                viewportSize = IntSize(200, 100),
                orientation = Orientation.Horizontal,
            ),
            0,
            0,
            null,
        )
        return state
    }
}
