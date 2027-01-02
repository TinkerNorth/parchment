// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentAutoPlayLoopMode
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.VelocitySampleTracker
import mobi.parchment.compose.lazy.buildIntervalSnapshot
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.resolveAutoPlayReachableCount
import mobi.parchment.compose.lazy.testing.FakeMeasurable
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.fakeLazyLayoutMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class PlaybackFocusAndAutoPlayContractTest {
    @Test
    public fun playbackFocusVelocityTrackerAccumulates144HzFramesWithoutZeroing() {
        val tracker = VelocitySampleTracker()
        assertEquals(0f, tracker.sample(currentOffset = 0L, nowMillis = 100L, scrolling = true), 1e-4f)
        // 6ms frame (< 8ms threshold): accumulates without overwriting anchor.
        assertEquals(0f, tracker.sample(currentOffset = 30L, nowMillis = 106L, scrolling = true), 1e-4f)
        assertEquals(1, tracker.lastDirection)
        // Second 6ms frame (dt = 12ms >= 8ms): computes 60px / 12ms = 5000 px/s!
        assertEquals(5_000f, tracker.sample(currentOffset = 60L, nowMillis = 112L, scrolling = true), 1e-2f)
        // Next short 6ms frame retains active fast velocity instead of flickering back to 0f.
        assertEquals(5_000f, tracker.sample(currentOffset = 90L, nowMillis = 118L, scrolling = true), 1e-2f)
        // Next 6ms frame (dt = 12ms) updates smoothly.
        assertEquals(5_000f, tracker.sample(currentOffset = 120L, nowMillis = 124L, scrolling = true), 1e-2f)
        // Stopping scroll resets anchor and returns 0f.
        assertEquals(0f, tracker.sample(currentOffset = 120L, nowMillis = 130L, scrolling = false), 1e-4f)
        // Backward 7ms frames accumulate negative velocity cleanly.
        assertEquals(0f, tracker.sample(currentOffset = 92L, nowMillis = 137L, scrolling = true), 1e-4f)
        assertEquals(-1, tracker.lastDirection)
        assertEquals(-4_000f, tracker.sample(currentOffset = 64L, nowMillis = 144L, scrolling = true), 1e-2f)
    }

    @Test
    public fun playbackFocusLooksAheadPastSingleVisibleItemForReelsAndPagerFeeds() {
        val snapshot = buildIntervalSnapshot(count = 100) { idx -> 1_000L + idx.toLong() }
        val focus = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 0L))
        focus.syncContext(LayoutDirection.Ltr, snapshot)

        val singleReel =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(2, 1_002L, IntOffset(0, 0), IntSize(400, 800))),
                viewportStartOffset = 1_600L,
                viewportEndOffset = 2_400L,
                totalItemsCount = 100,
                viewportSize = IntSize(400, 800),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical),
            )
        // Forward lookahead skips non-playable indices 3, 4 and pre-buffers index 5 with exact key.
        assertEquals(
            NO_DEADLINE,
            focus.evaluate(singleReel, 0f, scrollDirection = 1, nowMillis = 10L) { idx, _ -> idx == 2 || idx == 5 },
        )
        assertEquals(1_002L, focus.activePlaybackKey)
        assertEquals(5, focus.upcomingPlaybackIndex)
        assertEquals(1_005L, focus.upcomingPlaybackKey)

        // Backward lookahead finds index 0 with exact key.
        assertEquals(
            NO_DEADLINE,
            focus.evaluate(singleReel, 0f, scrollDirection = -1, nowMillis = 20L) { idx, _ -> idx == 2 || idx == 0 },
        )
        assertEquals(0, focus.upcomingPlaybackIndex)
        assertEquals(1_000L, focus.upcomingPlaybackKey)

        // Lookahead is capped at 64 indices past anchor.
        assertEquals(
            NO_DEADLINE,
            focus.evaluate(singleReel, 0f, scrollDirection = 1, nowMillis = 30L) { idx, _ -> idx == 2 || idx == 90 },
        )
        assertEquals(-1, focus.upcomingPlaybackIndex)
        assertNull(focus.upcomingPlaybackKey)

        // Without snapshot key lookup, upcomingPlaybackIndex still pre-buffers while key stays null.
        focus.syncContext(LayoutDirection.Ltr, snapshot = null)
        assertEquals(
            NO_DEADLINE,
            focus.evaluate(singleReel, 0f, scrollDirection = 1, nowMillis = 40L) { idx, _ -> idx == 2 || idx == 3 },
        )
        assertEquals(3, focus.upcomingPlaybackIndex)
        assertNull(focus.upcomingPlaybackKey)
    }

    @Test
    public fun playbackFocusMirrorsTargetFocusFractionInRtlAndReverseLayout() {
        val rtlConfig = ParchmentPlaybackFocusConfig(targetFocusFraction = 0.2f, dwellMillis = 0L)
        val rtlFocus = ParchmentPlaybackFocusState(rtlConfig)
        val horizontalInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 10L, IntOffset(600, 0), IntSize(300, 300)),
                        ParchmentItemInfo(1, 20L, IntOffset(100, 0), IntSize(300, 300)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 1_000L,
                totalItemsCount = 2,
                viewportSize = IntSize(1_000, 300),
                axisConfig = ParchmentAxisConfig(Orientation.Horizontal, reverseLayout = false),
            )
        rtlFocus.syncContext(LayoutDirection.Ltr, null)
        assertEquals(NO_DEADLINE, rtlFocus.evaluate(horizontalInfo, 0f, 1, 50L) { _, _ -> true })
        assertEquals(20L, rtlFocus.activePlaybackKey)

        rtlFocus.syncContext(LayoutDirection.Rtl, null)
        assertEquals(NO_DEADLINE, rtlFocus.evaluate(horizontalInfo, 0f, 1, 60L) { _, _ -> true })
        assertEquals(10L, rtlFocus.activePlaybackKey)

        val reversedVerticalInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo =
                    listOf(
                        ParchmentItemInfo(0, 100L, IntOffset(0, 650), IntSize(300, 300)),
                        ParchmentItemInfo(1, 200L, IntOffset(0, 100), IntSize(300, 300)),
                    ),
                viewportStartOffset = 0L,
                viewportEndOffset = 1_000L,
                totalItemsCount = 2,
                viewportSize = IntSize(300, 1_000),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical, reverseLayout = true),
            )
        val revFocus = ParchmentPlaybackFocusState(rtlConfig)
        revFocus.syncContext(LayoutDirection.Ltr, null)
        assertEquals(NO_DEADLINE, revFocus.evaluate(reversedVerticalInfo, 0f, 1, 70L) { _, _ -> true })
        assertEquals(100L, revFocus.activePlaybackKey)
    }

    @Test
    public fun autoPlayFiniteMultiBrowseAndUncontainedNeverStallAcrossWrapPingPongAndStop() {
        verifyFiniteCarouselAutoPlay(ParchmentCarouselPreset.MULTI_BROWSE, viewportWidth = 600, itemCount = 6)
        verifyFiniteCarouselAutoPlay(ParchmentCarouselPreset.UNCONTAINED, viewportWidth = 400, itemCount = 5)
    }

    @Test
    public fun autoPlayPausesForTalkBackTouchExplorationAndActiveScrollWithoutSelfPausing() {
        val state = ParchmentState()
        val enabledState = mutableStateOf(true)
        var controllerRef: ParchmentAutoPlayController? = null
        val activeScrollGate = CompletableDeferred<Unit>()
        val scrollEntered = CompletableDeferred<Unit>()
        lateinit var compositionScope: CoroutineScope

        withComposeNativeHost(
            width = 360,
            height = 240,
            content = {
                compositionScope = rememberCoroutineScope()
                controllerRef =
                    rememberParchmentAutoPlayController(
                        state = state,
                        intervalMillis = 1_000L,
                        enabled = enabledState.value,
                        loopMode = ParchmentAutoPlayLoopMode.WRAP,
                        resumeDelayMillis = 0L,
                    )
            },
        ) { host ->
            val controller = requireNotNull(controllerRef)
            assertFalse(controller.isPaused)

            // TalkBack touch exploration pauses auto-play immediately and resumes when turned off.
            val am = host.activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
            shadowOf(am).setTouchExplorationEnabled(true)
            host.stepFrames(2)
            assertTrue("Expected TalkBack touch exploration to pause auto-play", controller.isPaused)
            shadowOf(am).setTouchExplorationEnabled(false)
            host.stepFrames(2)
            assertFalse("Expected auto-play to resume when touch exploration turns off", controller.isPaused)

            // Non-dragged user scroll (fling / wheel) pauses auto-play while isScrollInProgress is true.
            val scrollJob =
                compositionScope.launch {
                    state.scroll {
                        scrollEntered.complete(Unit)
                        activeScrollGate.await()
                    }
                }
            host.stepFrames(3)
            assertTrue(scrollEntered.isCompleted)
            assertTrue(state.isScrollInProgress)
            assertTrue("Active user scroll/fling must pause auto-play", controller.isDragPaused)
            assertTrue(controller.isPaused)

            activeScrollGate.complete(Unit)
            host.stepFrames(4)
            scrollJob.cancel()
            assertFalse(state.isScrollInProgress)
            assertFalse("Auto-play must resume once fling settles", controller.isDragPaused)
            assertFalse(controller.isPaused)

            // Dynamic config update applies cleanly via SideEffect without composition-time state write.
            enabledState.value = false
            host.stepFrames(2)
            assertTrue(controller.isPaused)
        }
    }

    private fun verifyFiniteCarouselAutoPlay(
        preset: ParchmentCarouselPreset,
        viewportWidth: Int,
        itemCount: Int,
    ) {
        val state = ParchmentState()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val options = ParchmentCarouselOptions(circular = false)
        val provider =
            mutableStateOf(
                MaskedCarouselItemProvider(
                    PatternItemProvider.collect { items(itemCount, key = { it.toLong() + 1L }) {} },
                    RectangleShape,
                    options,
                ),
            )
        val controller = CarouselLayoutController(state, provider, scope, graphicsContext = null)
        controller.sync(
            CarouselLayoutConfig(
                preset = preset,
                preferredWidthPx = 180,
                previewPx = 48,
                spacingPx = 8,
                isInspection = false,
            ).withOptions(options),
        )
        val measureScope =
            fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = viewportWidth)) {
                listOf(
                    FakeMeasurable(height = 200) { constraints ->
                        FakePlaceable(constraints.minWidth.coerceAtLeast(1), 200)
                    },
                )
            }
        val remeasurement =
            FakeRemeasurement {
                with(controller) { measureScope.measure(Constraints.fixed(viewportWidth, 200)) }.placeChildren()
            }
        state.scrollEngine.onRemeasurementAvailable(remeasurement)
        state.attach(controller, controller)
        try {
            remeasurement.forceRemeasure()
            val engine = requireNotNull(controller.currentEngine)
            val reachable = resolveAutoPlayReachableCount(state, itemCount)
            assertTrue("Expected finite $preset reachable count < itemCount", reachable in 2 until itemCount)
            assertFiniteCarouselLoopModes(state, remeasurement, engine.maxScroll(), preset, itemCount)
        } finally {
            controller.dispose()
            state.detach(controller)
            scope.cancel()
        }
    }

    private fun assertFiniteCarouselLoopModes(
        state: ParchmentState,
        remeasurement: Remeasurement,
        maxScroll: Long,
        preset: ParchmentCarouselPreset,
        itemCount: Int,
    ) {
        val reachable = resolveAutoPlayReachableCount(state, itemCount)
        val zeroMotion =
            object : MotionDurationScale {
                override val scaleFactor: Float = 0f
            }
        val clock = FakeMonotonicFrameClock(stepNanos = 16_000_000L)
        runBlocking(clock + zeroMotion) {
            // STOP terminates cleanly at reachable - 1 without stalling.
            val stopController =
                ParchmentAutoPlayController(state, intervalMillis = 100L, loopMode = ParchmentAutoPlayLoopMode.STOP)
            var stopSteps = 0
            while (stopController.advanceSingleStep()) {
                remeasurement.forceRemeasure()
                stopSteps++
                assertTrue("STOP stalled on $preset", stopSteps <= itemCount + 1)
            }
            assertEquals(reachable - 1, stopSteps)
            assertEquals(maxScroll, state.scrollOffsetPixels)
            assertTrue(stopController.isPaused)

            // WRAP from end wraps cleanly back to 0 without stalling.
            val wrapController =
                ParchmentAutoPlayController(state, intervalMillis = 100L, loopMode = ParchmentAutoPlayLoopMode.WRAP)
            assertTrue(wrapController.advanceSingleStep())
            remeasurement.forceRemeasure()
            assertEquals("WRAP must jump from maxScroll back to 0", 0L, state.scrollOffsetPixels)

            // PING_PONG advances to maxScroll and reverses cleanly back to 0.
            val pingController =
                ParchmentAutoPlayController(
                    state,
                    intervalMillis = 100L,
                    loopMode = ParchmentAutoPlayLoopMode.PING_PONG,
                )
            val visitedOffsets = ArrayList<Long>()
            repeat(2 * (reachable - 1)) {
                assertTrue(pingController.advanceSingleStep())
                remeasurement.forceRemeasure()
                visitedOffsets.add(state.scrollOffsetPixels)
            }
            assertEquals(maxScroll, visitedOffsets[reachable - 2])
            assertEquals(0L, visitedOffsets.last())
        }
    }
}
