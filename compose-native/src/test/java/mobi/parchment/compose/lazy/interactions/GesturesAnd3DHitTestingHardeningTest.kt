// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.parchmentSpatialMotion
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
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class GesturesAnd3DHitTestingHardeningTest {
    @Test
    public fun dragRangeSelectInGridSelectsRangeWithoutScrollingOrFiringChildClicks() {
        val gridState = ParchmentState()
        val selectionState = ParchmentSelectionState()
        val keys = List(20) { (it + 1).toLong() }
        val childClicks = IntArray(20)

        withMountedGestureHost(width = 360, height = 400, content = {
            val density = LocalDensity.current
            val rowHeight = with(density) { 100.toDp() }
            val baseConfig = LocalViewConfiguration.current
            CompositionLocalProvider(LocalViewConfiguration provides ShortLongPressConfig(baseConfig, 40L)) {
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(2),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .parchmentDragRangeSelect(
                                state = gridState,
                                selectionState = selectionState,
                                orderedKeys = { keys },
                            ),
                    state = gridState,
                    overscrollEffect = null,
                ) {
                    items(keys.size, key = { keys[it] }) { index ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .clickable { childClicks[index]++ },
                        )
                    }
                }
            }
        }) { host ->
            verifyLassoDragStationaryToggleAndQuickTap(host, gridState, selectionState, childClicks)
        }
    }

    private fun verifyLassoDragStationaryToggleAndQuickTap(
        host: MountedGestureHost,
        gridState: ParchmentState,
        selectionState: ParchmentSelectionState,
        childClicks: IntArray,
    ) {
        // 1. Long-press on item 0 (90, 50), wait for lasso activation, drag across rows to item 5 (270, 250).
        val downTime = SystemClock.uptimeMillis()
        sendGestureMotion(host.view, downTime, downTime, MotionEvent.ACTION_DOWN, Offset(90f, 50f))
        awaitHostCondition(host, "Lasso must activate on long-press") { selectionState.count == 1 }
        assertEquals(setOf(1L), selectionState.selectedKeys.toSet())

        val dragPath =
            listOf(
                Offset(120f, 70f),
                Offset(180f, 120f),
                Offset(240f, 170f),
                Offset(270f, 250f),
            )
        var t = SystemClock.uptimeMillis()
        for (pt in dragPath) {
            t += 16L
            sendGestureMotion(host.view, downTime, t, MotionEvent.ACTION_MOVE, pt)
            host.stepFrames(1)
        }
        sendGestureMotion(host.view, downTime, t + 16L, MotionEvent.ACTION_UP, Offset(270f, 250f))
        host.stepFrames(2)

        assertEquals(setOf(1L, 2L, 3L, 4L, 5L, 6L), selectionState.selectedKeys.toSet())
        assertEquals("Active lasso must block Modifier.scrollable", 0L, gridState.scrollOffsetPixels)
        assertEquals("Active lasso must not fire child clickables", 0, childClicks.sum())

        // 2. Long-press without moving and lift: toggles item 0 without firing child click.
        val tapDown = SystemClock.uptimeMillis()
        sendGestureMotion(host.view, tapDown, tapDown, MotionEvent.ACTION_DOWN, Offset(90f, 50f))
        awaitHostCondition(host, "Second long-press must toggle item 0 off") { !selectionState.isSelected(1L) }
        sendGestureMotion(
            host.view,
            tapDown,
            SystemClock.uptimeMillis() + 16L,
            MotionEvent.ACTION_UP,
            Offset(90f, 50f),
        )
        host.stepFrames(2)
        assertEquals("Releasing stationary lasso must not trigger child click", 0, childClicks.sum())

        // 3. Normal quick tap still hits child clickable without starting lasso.
        val quickDown = SystemClock.uptimeMillis()
        sendGestureMotion(host.view, quickDown, quickDown, MotionEvent.ACTION_DOWN, Offset(90f, 50f))
        sendGestureMotion(host.view, quickDown, quickDown + 10L, MotionEvent.ACTION_UP, Offset(90f, 50f))
        host.stepFrames(2)
        assertEquals("Quick tap must reach child clickable", 1, childClicks[0])
        assertFalse("Quick tap must not select item", selectionState.isSelected(1L))
    }

    @Test
    public fun dragRangeSelectKeepsIdleVerticalScrollWorking() {
        val gridState = ParchmentState()
        val selectionState = ParchmentSelectionState()
        val keys = List(20) { (it + 1).toLong() }

        withMountedGestureHost(width = 360, height = 400, content = {
            val density = LocalDensity.current
            val rowHeight = with(density) { 100.toDp() }
            val baseConfig = LocalViewConfiguration.current
            CompositionLocalProvider(LocalViewConfiguration provides ShortLongPressConfig(baseConfig, 500L)) {
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(2),
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .parchmentDragRangeSelect(
                                state = gridState,
                                selectionState = selectionState,
                                orderedKeys = { keys },
                            ),
                    state = gridState,
                    overscrollEffect = null,
                ) {
                    items(keys.size, key = { keys[it] }) {
                        Box(Modifier.fillMaxWidth().height(rowHeight))
                    }
                }
            }
        }) { host ->
            dispatchGestureDrag(host.view, Offset(180f, 320f), Offset(180f, 80f), steps = 6, stepMs = 10L)
            host.stepFrames(4)
            assertTrue(
                "Idle vertical drag must scroll grid, got ${gridState.scrollOffsetPixels}",
                gridState.scrollOffsetPixels > 80L,
            )
            assertEquals(0, selectionState.count)
        }
    }

    @Test
    public fun itemGesturesWithDragAndSwipeEnabledReordersHorizontallyWithoutSwipeCancellation() {
        val shelfState = ParchmentState()
        val gestureState = ParchmentItemGestureState(shelfState)
        val items = mutableStateListOf(10L, 20L, 30L, 40L)
        val moves = ArrayList<Pair<Int, Int>>()
        val swipes = ArrayList<Pair<Int, Long>>()

        withMountedGestureHost(width = 480, height = 200, content = {
            val density = LocalDensity.current
            val cardWidth = with(density) { 120.toDp() }
            val baseConfig = LocalViewConfiguration.current
            CompositionLocalProvider(LocalViewConfiguration provides ShortLongPressConfig(baseConfig, 40L)) {
                LazyParchmentShelf(
                    modifier = Modifier.fillMaxSize(),
                    state = shelfState,
                    overscrollEffect = null,
                ) {
                    items(items.size, key = { items[it] }) { index ->
                        val key = items[index]
                        Box(
                            Modifier
                                .width(cardWidth)
                                .fillMaxHeight()
                                .parchmentItemGestures(
                                    key = key,
                                    index = index,
                                    gestureState = gestureState,
                                    config =
                                        ParchmentItemGestureConfig(
                                            dragEnabled = true,
                                            swipeStartEnabled = true,
                                            swipeEndEnabled = true,
                                            swipeThreshold = 48.dp,
                                        ),
                                    callbacks =
                                        ParchmentItemGestureCallbacks(
                                            onMove = { from, to ->
                                                assertTrue(moves.add(from to to))
                                                val moved = items.removeAt(from)
                                                items.add(to, moved)
                                            },
                                            onSwipeEnd = { idx, swipedKey ->
                                                assertTrue(swipes.add(idx to swipedKey))
                                            },
                                        ),
                                ),
                        )
                    }
                }
            }
        }) { host ->
            assertHorizontalDragReordersWithoutSwipe(host, gestureState, items, moves, swipes)
        }
    }

    private fun assertHorizontalDragReordersWithoutSwipe(
        host: MountedGestureHost,
        gestureState: ParchmentItemGestureState,
        items: List<Long>,
        moves: List<Pair<Int, Int>>,
        swipes: List<Pair<Int, Long>>,
    ) {
        val downTime = SystemClock.uptimeMillis()
        sendGestureMotion(host.view, downTime, downTime, MotionEvent.ACTION_DOWN, Offset(60f, 100f))
        awaitHostCondition(host, "Long-press must engage drag") { gestureState.activeDragKey == 10L }

        var t = SystemClock.uptimeMillis()
        for (step in 1..6) {
            t += 16L
            val x = 60f + 20f * step
            sendGestureMotion(host.view, downTime, t, MotionEvent.ACTION_MOVE, Offset(x, 100f))
            host.stepFrames(1)
            assertEquals("Swipe must never cancel active drag at step=$step", 10L, gestureState.activeDragKey)
            assertNull("Swipe must remain inactive while dragging", gestureState.activeSwipeKey)
        }
        sendGestureMotion(host.view, downTime, t + 16L, MotionEvent.ACTION_UP, Offset(180f, 100f))
        host.stepFrames(2)

        assertNull(gestureState.activeDragKey)
        assertEquals(listOf(0 to 1, 1 to 2), moves)
        assertEquals(listOf(20L, 30L, 10L, 40L), items.toList())
        assertTrue("Expected zero swipe commits during long-press drag, got $swipes", swipes.isEmpty())
    }

    @Test
    public fun itemGesturesWithDragAndSwipeEnabledStillCommitsNormalHorizontalSwipe() {
        val listState = ParchmentState()
        val gestureState = ParchmentItemGestureState(listState)
        val moves = ArrayList<Pair<Int, Int>>()
        val swipes = ArrayList<Pair<Int, Long>>()

        withMountedGestureHost(width = 360, height = 300, content = {
            val density = LocalDensity.current
            val rowHeight = with(density) { 100.toDp() }
            val baseConfig = LocalViewConfiguration.current
            CompositionLocalProvider(LocalViewConfiguration provides ShortLongPressConfig(baseConfig, 500L)) {
                LazyParchmentList(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    overscrollEffect = null,
                ) {
                    items(4, key = { (it + 1).toLong() }) { index ->
                        val key = (index + 1).toLong()
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .parchmentItemGestures(
                                    key = key,
                                    index = index,
                                    gestureState = gestureState,
                                    config =
                                        ParchmentItemGestureConfig(
                                            dragEnabled = true,
                                            swipeEndEnabled = true,
                                            swipeThreshold = 60.dp,
                                        ),
                                    callbacks =
                                        ParchmentItemGestureCallbacks(
                                            onMove = { from, to -> assertTrue(moves.add(from to to)) },
                                            onSwipeEnd = { idx, k -> assertTrue(swipes.add(idx to k)) },
                                        ),
                                ),
                        )
                    }
                }
            }
        }) { host ->
            dispatchGestureDrag(host.view, Offset(60f, 50f), Offset(260f, 50f), steps = 6, stepMs = 10L)
            host.stepFrames(2)

            assertEquals(listOf(0 to 1L), swipes)
            assertTrue("Normal swipe must not trigger drag reorder", moves.isEmpty())
            assertNull(gestureState.activeDragKey)
            assertNull(gestureState.activeSwipeKey)
        }
    }

    @Test
    public fun cardDeckStackPeeledCulledCardDropsZIndexAndNeverStealsTaps() {
        val deckPolicy =
            ParchmentMotionPresets.cardDeckStack(
                visibleDepth = 3,
                scaleStep = 0.05f,
                offsetStepPx = 20f,
                fanRotationDeg = 2f,
            )
        val peeledPose =
            ParchmentMotionPose(0, -360f, -1f, visibleFraction = 0f, viewportExtentPx = 360, reducedMotion = false)
                .withContext(
                    orientation = androidx.compose.foundation.gestures.Orientation.Horizontal,
                    itemExtentPx = 360,
                )
        val peeledScope = ParchmentMotionTransformScope()
        with(deckPolicy) { peeledScope.evaluate(peeledPose) }
        assertFalse("Fully peeled card must have visible = false", peeledScope.visible)
        assertEquals("Fully peeled invisible card must have zIndex = -1f", -1f, peeledScope.zIndex, 1e-4f)

        val pagerState = ParchmentState()
        pagerState.candidateOverscanPx = 360
        val cardClicks = IntArray(5)

        withMountedGestureHost(width = 360, height = 400, content = {
            LazyParchmentPager(
                modifier = Modifier.fillMaxSize(),
                state = pagerState,
                overscrollEffect = null,
            ) {
                items(5, key = { it.toLong() + 1L }) { index ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .parchmentSpatialMotion(pagerState, index, deckPolicy)
                            .clickable { cardClicks[index]++ },
                    )
                }
            }
        }) { host ->
            // Scroll to page 1 (360px): overscan keeps page 0 at peel=1f (visible=false).
            val consumed = pagerState.dispatchRawDelta(360f)
            assertEquals(360f, consumed, 0.5f)
            host.stepFrames(2)

            val visibleIndices = pagerState.layoutInfo.visibleItemsInfo.map { it.index }
            assertTrue(
                "Overscan keeps peeled card 0 composed alongside visible card 1: $visibleIndices",
                0 in visibleIndices && 1 in visibleIndices,
            )

            dispatchGestureTap(host.view, x = 180f, y = 200f)
            host.stepFrames(2)
            assertEquals("Visible front card 1 must receive tap", 1, cardClicks[1])
            assertEquals("Peeled invisible card 0 must NOT steal tap", 0, cardClicks[0])
        }
    }

    @Test
    public fun bookFlipBackFaceCulledPageNeverStealsTapFromUnderlyingVisiblePage() {
        val pagerState = ParchmentState()
        val bookPolicy = ParchmentMotionPresets.bookFlip()
        val pageClicks = IntArray(4)

        withMountedGestureHost(width = 360, height = 400, content = {
            LazyParchmentPager(
                modifier = Modifier.fillMaxSize(),
                state = pagerState,
                overscrollEffect = null,
            ) {
                items(4, key = { it.toLong() + 1L }) { index ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .parchmentSpatialMotion(pagerState, index, bookPolicy)
                            .clickable { pageClicks[index]++ },
                    )
                }
            }
        }) { host ->
            // Scroll 70% (252px): page 0 is back-face culled while page 1 is visible underneath.
            val consumed = pagerState.dispatchRawDelta(252f)
            assertEquals(252f, consumed, 0.5f)
            host.stepFrames(2)

            dispatchGestureTap(host.view, x = 180f, y = 200f)
            host.stepFrames(2)
            assertEquals("Visible underlying page 1 must receive tap", 1, pageClicks[1])
            assertEquals("Back-face culled page 0 must NOT steal tap", 0, pageClicks[0])
        }
    }
}

internal class ShortLongPressConfig(
    private val delegate: ViewConfiguration,
    override val longPressTimeoutMillis: Long,
) : ViewConfiguration by delegate

internal class MountedGestureHost(
    val view: ComposeView,
    private val width: Int,
    private val height: Int,
    private val frameClock: BroadcastFrameClock,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(frameCount: Int) {
        repeat(frameCount) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(16L, TimeUnit.MILLISECONDS)
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            layoutGestureHostView(view, width, height)
        }
    }
}

@OptIn(InternalCoroutinesApi::class, ExperimentalCoroutinesApi::class)
private class GestureMainLooperDispatcher :
    CoroutineDispatcher(),
    Delay {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        assertTrue(handler.post(block))
    }

    override fun scheduleResumeAfterDelay(
        timeMillis: Long,
        continuation: CancellableContinuation<Unit>,
    ) {
        val resumeTask = Runnable { with(continuation) { resumeUndispatched(Unit) } }
        assertTrue(handler.postDelayed(resumeTask, timeMillis.coerceAtLeast(0L)))
        continuation.invokeOnCancellation { handler.removeCallbacks(resumeTask) }
    }

    override fun invokeOnTimeout(
        timeMillis: Long,
        block: Runnable,
        context: CoroutineContext,
    ): DisposableHandle {
        assertTrue(handler.postDelayed(block, timeMillis.coerceAtLeast(0L)))
        return DisposableHandle { handler.removeCallbacks(block) }
    }
}

internal fun withMountedGestureHost(
    width: Int,
    height: Int,
    content: @Composable () -> Unit,
    block: (MountedGestureHost) -> Unit,
) {
    val activityController = Robolectric.buildActivity(Activity::class.java).setup()
    val composeView = ComposeView(activityController.get())
    val owner = GestureTestLifecycleOwner()
    val frameClock = BroadcastFrameClock()
    val durationScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }
    val hostContext = GestureMainLooperDispatcher() + frameClock + durationScale
    val recomposer = Recomposer(hostContext)
    val recomposeScope = CoroutineScope(SupervisorJob() + hostContext)
    val recomposeJob = recomposeScope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activityController.get().window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activityController.get().setContentView(composeView, ViewGroup.LayoutParams(width, height))
        composeView.setContent(content)
        val host = MountedGestureHost(composeView, width, height, frameClock)
        layoutGestureHostView(composeView, width, height)
        host.stepFrames(frameCount = 2)
        block(host)
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        recomposeScope.cancel()
        owner.destroy()
        activityController.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private fun layoutGestureHostView(
    view: View,
    width: Int,
    height: Int,
) {
    view.forceLayout()
    val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
    val hSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
    view.measure(wSpec, hSpec)
    view.layout(0, 0, width, height)
    view.draw(android.graphics.Canvas())
    shadowOf(Looper.getMainLooper()).idle()
}

private const val MAX_DETERMINISTIC_SETTLE_FRAMES = 120

internal fun awaitHostCondition(
    host: MountedGestureHost,
    failureMessage: String,
    condition: () -> Boolean,
) {
    var frame = 0
    while (!condition() && frame < MAX_DETERMINISTIC_SETTLE_FRAMES) {
        host.stepFrames(1)
        frame++
    }
    assertTrue(failureMessage, condition())
}

private fun dispatchGestureTap(
    view: View,
    x: Float,
    y: Float,
) {
    val downTime = SystemClock.uptimeMillis()
    sendGestureMotion(view, downTime, downTime, MotionEvent.ACTION_DOWN, Offset(x, y))
    sendGestureMotion(view, downTime, downTime + 20L, MotionEvent.ACTION_UP, Offset(x, y))
}

internal fun dispatchGestureDrag(
    view: View,
    start: Offset,
    end: Offset,
    steps: Int,
    stepMs: Long,
) {
    val downTime = SystemClock.uptimeMillis()
    sendGestureMotion(view, downTime, downTime, MotionEvent.ACTION_DOWN, start)
    for (step in 1..steps) {
        val frac = step.toFloat() / steps.toFloat()
        val pt = Offset(start.x + (end.x - start.x) * frac, start.y + (end.y - start.y) * frac)
        sendGestureMotion(view, downTime, downTime + step * stepMs, MotionEvent.ACTION_MOVE, pt)
    }
    sendGestureMotion(view, downTime, downTime + (steps + 1) * stepMs, MotionEvent.ACTION_UP, end)
}

internal fun sendGestureMotion(
    view: View,
    downTime: Long,
    eventTime: Long,
    action: Int,
    point: Offset,
) {
    val event = MotionEvent.obtain(downTime, eventTime, action, point.x, point.y, 0)
    event.source = InputDevice.SOURCE_TOUCHSCREEN
    try {
        view.dispatchTouchEvent(event)
        shadowOf(Looper.getMainLooper()).idle()
    } finally {
        event.recycle()
    }
}

private class GestureTestLifecycleOwner :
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

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}
