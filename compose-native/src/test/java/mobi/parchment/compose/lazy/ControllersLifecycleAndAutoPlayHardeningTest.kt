// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.internal.core.DwellEffect
import mobi.parchment.compose.lazy.internal.core.DwellSample
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.CarouselLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.MaskedCarouselItemProvider
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.widget.adapterview.ItemAspectRatios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class ControllersLifecycleAndAutoPlayHardeningTest {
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

        withLifecycleComposeHost(width = 360, height = 240, content = {
            controllerRef =
                rememberParchmentAutoPlayController(
                    state = state,
                    intervalMillis = 1_000L,
                    enabled = enabledState.value,
                    loopMode = ParchmentAutoPlayLoopMode.WRAP,
                    resumeDelayMillis = 0L,
                )
        }) { host ->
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
                host.scope.launch {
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

    @Test
    public fun focusedControlMovesOnlyItsOwnPauseWhenTheControllerIsReplaced() {
        val first = ParchmentAutoPlayController(ParchmentState())
        val second = ParchmentAutoPlayController(ParchmentState())
        val controller = mutableStateOf(first)
        val otherControl = first.acquirePauseHandle()
        val requester = FocusRequester()
        withLifecycleComposeHost(width = 200, height = 100, content = {
            Box(
                Modifier
                    .fillMaxSize()
                    .parchmentAutoPlayFocusPause(controller.value)
                    .focusRequester(requester)
                    .focusable(),
            )
        }) { host ->
            assertTrue(requester.requestFocus())
            host.stepFrames(2)
            assertFalse(second.isPaused)
            controller.value = second
            host.stepFrames(2)
            assertTrue(second.isPaused)
            assertTrue(first.isPaused)
            otherControl.close()
            assertFalse(first.isPaused)
        }
        assertFalse(second.isPaused)
    }

    @Test
    public fun replacingLayoutStateCancelsOldObserversAndRoutesOnlyTheNewState() {
        val first = ParchmentState()
        first.applyMeasureResult(playbackFrame(), 500, 0, null)
        val second = ParchmentState()
        second.applyMeasureResult(playbackFrame(leadingKey = 20_000L), 500, 0, null)
        val target = mutableStateOf(first)
        var playback: ParchmentPlaybackFocusState? = null
        var viewability: ParchmentViewabilityTracker? = null
        val events = ArrayList<ParchmentViewabilityEvent>()
        withLifecycleComposeHost(width = 200, height = 500, content = {
            playback =
                rememberParchmentPlaybackFocusState(
                    target.value,
                    ParchmentPlaybackFocusConfig(dwellMillis = 0L),
                    ::eligiblePlayback,
                )
            viewability = rememberParchmentViewabilityTracker(target.value) { events.add(it) }
        }) { host ->
            val oldFocus = requireNotNull(playback)
            val oldTracker = requireNotNull(viewability)
            assertEquals(10_002L, oldFocus.activePlaybackKey)
            target.value = second
            host.stepFrames(2)
            first.applyMeasureResult(playbackFrame(leadingKey = 30_000L), 500, 0, null)
            host.stepFrames(2)
            assertNull(oldFocus.activePlaybackKey)
            assertTrue(oldTracker.visibleKeys.isEmpty())
            assertEquals(20_002L, requireNotNull(playback).activePlaybackKey)
            assertEquals((20_000L..20_004L).toSet(), requireNotNull(viewability).visibleKeys)
            assertEquals(5, events.count { it.type == ParchmentViewabilityEventType.EXITED })
        }
        assertEquals(10, events.count { it.type == ParchmentViewabilityEventType.EXITED })
    }

    private fun eligiblePlayback(
        index: Int,
        key: Long,
    ): Boolean = index > 127 && key > 127L

    @Test
    public fun focusChangesSampleUnchangedLayoutsAndDoNotHidePendingLayoutChanges() {
        val state = ParchmentState()
        val original = playbackFrame()
        val moved = playbackFrame(top = -8)
        state.applyMeasureResult(original, 500, 0, null)
        val input = mutableStateOf(0)
        val received = mutableListOf<ParchmentLayoutInfo>()
        val sample =
            object : DwellSample(observesScroll = false, extraState = input, invalidationState = null) {
                override fun evaluate(
                    layout: ParchmentLayoutInfo,
                    nowMillis: Long,
                    unchangedAtDeadline: Boolean,
                    invalidationOnly: Boolean,
                ): Long {
                    received.add(layout)
                    if (layout === moved) {
                        state.applyMeasureResult(original, 500, 0, null)
                        Snapshot.sendApplyNotifications()
                    }
                    return NO_DEADLINE
                }

                override fun stop() = Unit
            }
        withLifecycleComposeHost(width = 200, height = 500, content = {
            DwellEffect(state, sample)
        }) { host ->
            // Resume the focus collector first. Its callback restores the original layout before
            // the pending layout signal is consumed, so the layout collector must still deliver it.
            input.value = 1
            Snapshot.sendApplyNotifications()
            state.applyMeasureResult(moved, 500, 0, null)
            Snapshot.sendApplyNotifications()
            host.stepFrames(1)
            assertEquals(listOf(original, moved, original), received)
            input.value = 2
            host.stepFrames(1)
            assertEquals(listOf(original, moved, original, original), received)
        }
    }

    @Test
    public fun lifecycleStopAndRestartInOneFrameReevaluatesBothTrackers() {
        val state = ParchmentState()
        state.applyMeasureResult(playbackFrame(), 500, 0, null)
        var playback: ParchmentPlaybackFocusState? = null
        var viewability: ParchmentViewabilityTracker? = null
        val events = ArrayList<ParchmentViewabilityEvent>()
        withLifecycleComposeHost(width = 200, height = 500, content = {
            playback = rememberParchmentPlaybackFocusState(state, ParchmentPlaybackFocusConfig(dwellMillis = 0L))
            viewability = rememberParchmentViewabilityTracker(state) { events.add(it) }
        }) { host ->
            val focus = requireNotNull(playback)
            val tracker = requireNotNull(viewability)
            assertEquals(10_002L, focus.activePlaybackKey)
            assertEquals(5, tracker.visibleKeys.size)
            // Queue a layout, stop before delivery, then publish the original keys while stopped.
            state.applyMeasureResult(playbackFrame(leadingKey = 20_000L), 500, 0, null)
            Snapshot.sendApplyNotifications()
            host.owner.moveTo(Lifecycle.State.CREATED)
            assertNull(focus.activePlaybackKey)
            assertTrue(tracker.visibleKeys.isEmpty())
            state.applyMeasureResult(playbackFrame(), 500, 0, null)
            Snapshot.sendApplyNotifications()
            host.owner.moveTo(Lifecycle.State.RESUMED)
            host.stepFrames(1)
            assertEquals(10_002L, focus.activePlaybackKey)
            assertEquals(5, tracker.visibleKeys.size)
        }
        assertNull(requireNotNull(playback).activePlaybackKey)
        assertTrue(requireNotNull(viewability).visibleKeys.isEmpty())
        assertEquals(10, events.count { it.type == ParchmentViewabilityEventType.ENTERED })
        assertEquals(10, events.count { it.type == ParchmentViewabilityEventType.EXITED })
        assertTrue(events.all { it.key in 10_000L..10_004L })
    }

    @Test
    public fun viewabilityTrackerFlushesExitsOnLifecycleStopAndReEvaluatesOnStart() {
        val state = ParchmentState()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 77L, IntOffset(0, 0), IntSize(300, 200))),
                viewportStartOffset = 0L,
                viewportEndOffset = 400L,
                totalItemsCount = 1,
                viewportSize = IntSize(300, 400),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical),
            )
        state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)
        val events = ArrayList<ParchmentViewabilityEvent>()
        var trackerRef: ParchmentViewabilityTracker? = null

        withLifecycleComposeHost(width = 300, height = 400, content = {
            trackerRef =
                rememberParchmentViewabilityTracker(
                    state = state,
                    config = ParchmentViewabilityConfig(minVisibleFraction = 0.5f, impressionDwellMillis = 1_000L),
                    onEvent = { events.add(it) },
                )
        }) { host ->
            val tracker = requireNotNull(trackerRef)
            host.stepFrames(2)
            assertEquals(setOf(77L), tracker.visibleKeys)
            assertEquals(listOf(ParchmentViewabilityEventType.ENTERED), events.map { it.type })

            // Backgrounding (ON_STOP -> CREATED) flushes EXITED immediately and cancels pending dwell.
            host.owner.moveTo(Lifecycle.State.CREATED)
            host.stepFrames(2)
            assertTrue(tracker.visibleKeys.isEmpty())
            assertEquals(
                listOf(ParchmentViewabilityEventType.ENTERED, ParchmentViewabilityEventType.EXITED),
                events.map { it.type },
            )
            assertEquals(0, tracker.committedImpressionCount)

            // Returning to foreground (ON_START -> STARTED) re-evaluates and emits fresh ENTERED.
            host.owner.moveTo(Lifecycle.State.STARTED)
            host.stepFrames(2)
            assertEquals(setOf(77L), tracker.visibleKeys)
            assertEquals(
                listOf(
                    ParchmentViewabilityEventType.ENTERED,
                    ParchmentViewabilityEventType.EXITED,
                    ParchmentViewabilityEventType.ENTERED,
                ),
                events.map { it.type },
            )
        }
    }

    @Test
    public fun cardDeckSyncItemCountClampsTopIndexPrunesUndoAndReactsToSwappedState() {
        val state = ParchmentCardDeckState()
        state.syncItemCount(10)
        repeat(6) { state.dismiss(ParchmentCardSwipeDirection.RIGHT) }
        assertEquals(6, state.topIndex)
        assertEquals(6, state.dismissedCount)

        // Shrinking below topIndex clamps topIndex to new count and prunes out-of-bounds undo history.
        state.syncItemCount(3)
        assertEquals(3, state.topIndex)
        assertEquals(3, state.dismissedCount)
        assertTrue(state.undo())
        assertEquals(2, state.topIndex)
        assertEquals(2, state.dismissedCount)

        // Shrinking to empty resets topIndex to 0 and clears undo stack.
        state.syncItemCount(0)
        assertEquals(0, state.topIndex)
        assertEquals(0, state.dismissedCount)
        assertFalse(state.canUndo)

        // Swapping state instance updates pointerInput immediately without stale captures.
        val stateA = ParchmentCardDeckState()
        val stateB = ParchmentCardDeckState()
        val activeState = mutableStateOf(stateA)
        withLifecycleComposeHost(width = 360, height = 360, content = {
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = activeState.value,
                visibleDepth = 2,
                offsetStep =
                    androidx.compose.ui.unit
                        .Dp(24f),
            ) {
                items(4, key = { it.toLong() + 1L }) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }) { host ->
            activeState.value = stateB
            host.stepFrames(3)
            // Tap peeking depth=1 background card strip (336..360): must mutate stateB, NOT stale stateA.
            dispatchHostTap(host.view, x = 180f, y = 348f)
            host.stepFrames(2)
            assertEquals(0, stateA.topIndex)
            assertEquals(1, stateB.topIndex)
        }
    }

    @Test
    public fun prependCallbacksAreDeferredOutOfSynchronousMeasurePass() {
        verifyDeferredListPrepend()
        verifyDeferredGridPrepend()
        verifyDeferredSpatialPrepend()
    }

    private fun verifyDeferredListPrepend() {
        val listEvents = ArrayList<ParchmentPrependEvent>()
        val listState = ParchmentState()
        val listIds = mutableStateOf((100L until 140L).toList())
        val listScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val stickyTracker = StickyPinTracker()
        val listProvider =
            mutableStateOf(
                ListItemProvider.collect(stickyTracker) { items(listIds.value, key = { it }) {} },
            )
        val listController = ListLayoutController(listState, listProvider, stickyTracker, listScope, null)
        listState.scrollEngine.onRemeasurementAvailable(noopHardeningRemeasurement())
        listState.attach(listController, listController)
        try {
            val listFlags =
                ListLayoutFlags(
                    reverseLayout = false,
                    circular = false,
                    prependOptions =
                        PrependAnchorOptions(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR) {
                            listEvents.add(it)
                        },
                )
            val listConfig = ListLayoutConfig(Orientation.Vertical, 0, null, 0, PaddingValues(), listFlags)
            listController.sync(listConfig, clip = false, inspection = true, disableAnimations = true)
            val mScope = createDeferredMeasureScope(100)
            with(listController) { mScope.measure(Constraints.fixed(300, 400)) }.placeChildren()

            listIds.value = (90L until 140L).toList()
            listProvider.value = ListItemProvider.collect(stickyTracker) { items(listIds.value, key = { it }) {} }
            with(listController) { mScope.measure(Constraints.fixed(300, 400)) }.placeChildren()

            assertTrue("onPrepend must NOT fire synchronously inside list measure()", listEvents.isEmpty())
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(ParchmentPrependEvent(10, 0, 100L)), listEvents)
        } finally {
            listController.dispose()
            listState.detach(listController)
            listScope.cancel()
        }
    }

    private fun verifyDeferredGridPrepend() {
        val gridEvents = ArrayList<ParchmentPrependEvent>()
        val gridState = ParchmentState()
        val gridIds = mutableStateOf((100L until 140L).toList())
        val gridScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val gridProvider = mutableStateOf(PatternItemProvider.collect { items(gridIds.value, key = { it }) {} })
        val gridController = GridLayoutController(gridState, gridProvider, gridScope, null)
        gridState.scrollEngine.onRemeasurementAvailable(noopHardeningRemeasurement())
        gridState.attach(gridController, gridController)
        try {
            val gridConfig = GridLayoutConfig(2, 0, 0, 0, null, PaddingValues())
            val gridFlags =
                GridLayoutFlags(
                    isInspection = true,
                    animationsDisabled = true,
                    prependOptions =
                        PrependAnchorOptions(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR) {
                            gridEvents.add(it)
                        },
                )
            gridController.sync(gridConfig, gridFlags)
            val mScope = createDeferredMeasureScope(100)
            with(gridController) { mScope.measure(Constraints.fixed(300, 400)) }.placeChildren()

            gridIds.value = (90L until 140L).toList()
            gridProvider.value = PatternItemProvider.collect { items(gridIds.value, key = { it }) {} }
            with(gridController) { mScope.measure(Constraints.fixed(300, 400)) }.placeChildren()

            assertTrue("onPrepend must NOT fire synchronously inside grid measure()", gridEvents.isEmpty())
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(ParchmentPrependEvent(10, 0, 100L)), gridEvents)
        } finally {
            gridController.dispose()
            gridState.detach(gridController)
            gridScope.cancel()
        }
    }

    private fun verifyDeferredSpatialPrepend() {
        val spatialEvents = ArrayList<ParchmentPrependEvent>()
        val spatialState = ParchmentState()
        val spatialIds = mutableStateOf((100L until 140L).toList())
        val spatialScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val spatialProvider = mutableStateOf(PatternItemProvider.collect { items(spatialIds.value, key = { it }) {} })
        val spatialController = SpatialGridController(spatialState, spatialProvider, spatialScope, null)
        spatialState.scrollEngine.onRemeasurementAvailable(noopHardeningRemeasurement())
        spatialState.attach(spatialController, spatialController)
        try {
            val ratios = ItemAspectRatios { 1f }
            val spatialConfig = SpatialGridConfig(true, ratios, fixedLanes = 2, 0, 0, 0)
            val spatialFlags =
                SpatialGridFlags(
                    contentPadding = PaddingValues(),
                    reverseLayout = false,
                    clipToPadding = false,
                    isInspection = true,
                    animationsDisabled = true,
                    prependOptions =
                        PrependAnchorOptions(ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR) {
                            spatialEvents.add(it)
                        },
                )
            spatialController.sync(spatialConfig, spatialFlags)
            val mScope = createDeferredMeasureScope(150)
            with(spatialController) { mScope.measure(Constraints.fixed(300, 400)) }.placeChildren()

            spatialIds.value = (90L until 140L).toList()
            spatialProvider.value = PatternItemProvider.collect { items(spatialIds.value, key = { it }) {} }
            with(spatialController) { mScope.measure(Constraints.fixed(300, 400)) }.placeChildren()

            assertTrue("onPrepend must NOT fire synchronously inside spatial measure()", spatialEvents.isEmpty())
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(ParchmentPrependEvent(10, 0, 100L)), spatialEvents)
        } finally {
            spatialController.dispose()
            spatialState.detach(spatialController)
            spatialScope.cancel()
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
        val measureScope = createCarouselMeasureProxy(viewportWidth, 200)
        val remeasurement =
            object : Remeasurement {
                override fun forceRemeasure() {
                    with(controller) { measureScope.measure(Constraints.fixed(viewportWidth, 200)) }.placeChildren()
                }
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
        val clock = DeterministicStepClock(16_000_000L)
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

private class DeterministicStepClock(
    private val stepNanos: Long,
) : MonotonicFrameClock {
    private var nowNanos: Long = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        val current = nowNanos
        nowNanos += stepNanos
        return onFrame(current)
    }
}

private class ControllableLifecycleOwner :
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun moveTo(state: Lifecycle.State) {
        registry.currentState = state
    }
}

private class LifecycleComposeHost(
    val activity: Activity,
    val view: ComposeView,
    val owner: ControllableLifecycleOwner,
    val scope: CoroutineScope,
    private val size: IntSize,
    private val frameClock: BroadcastFrameClock,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(count: Int) {
        repeat(count) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            view.forceLayout()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size.height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, size.width, size.height)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}

private class MainHandlerTestDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun withLifecycleComposeHost(
    width: Int,
    height: Int,
    content: @Composable () -> Unit,
    block: (LifecycleComposeHost) -> Unit,
) {
    val activityController = Robolectric.buildActivity(Activity::class.java).setup()
    val activity = activityController.get()
    val composeView = ComposeView(activity)
    val owner = ControllableLifecycleOwner()
    val frameClock = BroadcastFrameClock()
    val durationScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }
    val hostContext = MainHandlerTestDispatcher() + frameClock + durationScale
    val recomposer = Recomposer(hostContext)
    val scope = CoroutineScope(SupervisorJob() + hostContext)
    val recomposeJob = scope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activity.window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activity.setContentView(composeView, ViewGroup.LayoutParams(width, height))
        composeView.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                content()
            }
        }
        val host = LifecycleComposeHost(activity, composeView, owner, scope, IntSize(width, height), frameClock)
        host.stepFrames(2)
        block(host)
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        scope.cancel()
        owner.moveTo(Lifecycle.State.DESTROYED)
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private fun dispatchHostTap(
    view: View,
    x: Float,
    y: Float,
) {
    val downTime = SystemClock.uptimeMillis()
    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
    down.source = InputDevice.SOURCE_TOUCHSCREEN
    val up = MotionEvent.obtain(downTime, downTime + 20L, MotionEvent.ACTION_UP, x, y, 0)
    up.source = InputDevice.SOURCE_TOUCHSCREEN
    try {
        view.dispatchTouchEvent(down)
        shadowOf(Looper.getMainLooper()).idle()
        view.dispatchTouchEvent(up)
        shadowOf(Looper.getMainLooper()).idle()
    } finally {
        down.recycle()
        up.recycle()
    }
}

private fun noopHardeningRemeasurement(): Remeasurement =
    object : Remeasurement {
        override fun forceRemeasure() = Unit
    }

private fun createDeferredMeasureScope(itemHeight: Int): LazyLayoutMeasureScope {
    val delegate = DeferredTestMeasureScope()
    return Proxy.newProxyInstance(
        LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            listOf(FixedSizeTestMeasurable(itemHeight))
        } else {
            delegate.javaClass.getMethod(method.name, *method.parameterTypes).invoke(delegate, *safeArgs)
        }
    } as LazyLayoutMeasureScope
}

private fun createCarouselMeasureProxy(
    width: Int,
    height: Int,
): LazyLayoutMeasureScope {
    val delegate = DeferredTestMeasureScope(parentW = width)
    return Proxy.newProxyInstance(
        LazyLayoutMeasureScope::class.java.classLoader,
        arrayOf(LazyLayoutMeasureScope::class.java),
    ) { _, method, args ->
        val safeArgs = args ?: emptyArray()
        if (method.name == "compose" && safeArgs.size == 1 && safeArgs[0] is Int) {
            listOf(CarouselFixedMeasurable(height))
        } else {
            delegate.javaClass.getMethod(method.name, *method.parameterTypes).invoke(delegate, *safeArgs)
        }
    } as LazyLayoutMeasureScope
}

private class DeferredTestPlacementScope(
    override val parentWidth: Int,
) : Placeable.PlacementScope() {
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class DeferredTestMeasureScope(
    private val parentW: Int = 300,
) : MeasureScope {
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
                DeferredTestPlacementScope(parentW).placementBlock()
            }
        }
}

private class FixedSizeTestMeasurable(
    private val heightPx: Int,
) : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable =
        object : Placeable() {
            init {
                measuredSize = IntSize(constraints.maxWidth.coerceAtLeast(1), heightPx)
            }

            override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

            override fun placeAt(
                position: IntOffset,
                zIndex: Float,
                layerBlock: (GraphicsLayerScope.() -> Unit)?,
            ) = Unit
        }

    override fun minIntrinsicWidth(height: Int): Int = 0

    override fun maxIntrinsicWidth(height: Int): Int = 0

    override fun minIntrinsicHeight(width: Int): Int = heightPx

    override fun maxIntrinsicHeight(width: Int): Int = heightPx
}

private class CarouselFixedMeasurable(
    private val heightPx: Int,
) : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable =
        object : Placeable() {
            init {
                measuredSize = IntSize(constraints.minWidth.coerceAtLeast(1), heightPx)
            }

            override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

            override fun placeAt(
                position: IntOffset,
                zIndex: Float,
                layerBlock: (GraphicsLayerScope.() -> Unit)?,
            ) = Unit
        }

    override fun minIntrinsicWidth(height: Int): Int = 0

    override fun maxIntrinsicWidth(height: Int): Int = 0

    override fun minIntrinsicHeight(width: Int): Int = heightPx

    override fun maxIntrinsicHeight(width: Int): Int = heightPx
}
