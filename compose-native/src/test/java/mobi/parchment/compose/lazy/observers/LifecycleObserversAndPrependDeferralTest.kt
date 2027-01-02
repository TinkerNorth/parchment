// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.ParchmentPrependEvent
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentViewabilityConfig
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityEventType
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.DwellEffect
import mobi.parchment.compose.lazy.internal.core.DwellSample
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.layout.GridLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.GridLayoutController
import mobi.parchment.compose.lazy.internal.layout.GridLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.ListLayoutConfig
import mobi.parchment.compose.lazy.internal.layout.ListLayoutController
import mobi.parchment.compose.lazy.internal.layout.ListLayoutFlags
import mobi.parchment.compose.lazy.internal.layout.SpatialGridConfig
import mobi.parchment.compose.lazy.internal.layout.SpatialGridController
import mobi.parchment.compose.lazy.internal.layout.SpatialGridFlags
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentAutoPlayFocusPause
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.compose.lazy.testing.FakeMeasurable
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.FakeRemeasurement
import mobi.parchment.compose.lazy.testing.fakeLazyLayoutMeasureScope
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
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
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class LifecycleObserversAndPrependDeferralTest {
    @Test
    public fun focusedControlMovesOnlyItsOwnPauseWhenTheControllerIsReplaced() {
        val first = ParchmentAutoPlayController(ParchmentState())
        val second = ParchmentAutoPlayController(ParchmentState())
        val controller = mutableStateOf(first)
        val otherControl = first.acquirePauseHandle()
        val requester = FocusRequester()
        withComposeNativeHost(
            width = 200,
            height = 100,
            content = {
                Box(
                    Modifier
                        .fillMaxSize()
                        .parchmentAutoPlayFocusPause(controller.value)
                        .focusRequester(requester)
                        .focusable(),
                )
            },
        ) { host ->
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
        withComposeNativeHost(
            width = 200,
            height = 500,
            content = {
                playback =
                    rememberParchmentPlaybackFocusState(
                        target.value,
                        ParchmentPlaybackFocusConfig(dwellMillis = 0L),
                        ::eligiblePlayback,
                    )
                viewability = rememberParchmentViewabilityTracker(target.value) { events.add(it) }
            },
        ) { host ->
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
        withComposeNativeHost(
            width = 200,
            height = 500,
            content = { DwellEffect(state, sample) },
        ) { host ->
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
        withComposeNativeHost(
            width = 360,
            height = 360,
            content = {
                LazyParchmentCardDeck(
                    modifier = Modifier.fillMaxSize(),
                    state = activeState.value,
                    visibleDepth = 2,
                    offsetStep = Dp(24f),
                ) {
                    items(4, key = { it.toLong() + 1L }) {
                        Box(Modifier.fillMaxSize())
                    }
                }
            },
        ) { host ->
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

    private fun eligiblePlayback(
        index: Int,
        key: Long,
    ): Boolean = index > 127 && key > 127L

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
        listState.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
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
            val mScope = deferredMeasureScope(100)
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
        gridState.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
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
            val mScope = deferredMeasureScope(100)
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
        spatialState.scrollEngine.onRemeasurementAvailable(FakeRemeasurement())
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
            val mScope = deferredMeasureScope(150)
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
}

private fun deferredMeasureScope(itemHeight: Int) =
    fakeLazyLayoutMeasureScope(FakeMeasureScope(parentWidth = 300)) {
        listOf(
            FakeMeasurable(height = itemHeight) { constraints ->
                FakePlaceable(constraints.maxWidth.coerceAtLeast(1), itemHeight)
            },
        )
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
    val view: ComposeView,
    val owner: ControllableLifecycleOwner,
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
        val host = LifecycleComposeHost(composeView, owner, IntSize(width, height), frameClock)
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
