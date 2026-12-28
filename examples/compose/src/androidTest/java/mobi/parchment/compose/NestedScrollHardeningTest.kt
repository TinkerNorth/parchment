// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class NestedScrollHardeningTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun nestedContentControllerSwapPreservesSuccessorFlingConnection() =
        onMainScreen { screen ->
            val column = LazyListState()
            val rows = CollectionRows(1L)
            val firstController = ParchmentListController(ShelfStateStore())
            val secondController = ParchmentListController(ShelfStateStore())
            val activeController = mutableStateOf(firstController)
            val host = ComposeView(screen)
            host.setContent {
                LazyColumn(state = column) {
                    item {
                        ParchmentList(
                            listId = 1L,
                            adapter = rows,
                            controller = activeController.value,
                            modifier = Modifier.fillParentMaxSize(),
                            nestedScroll = ParchmentNestedScroll.DRAG_AND_FLING,
                        )
                    }
                    item { Spacer(Modifier.fillParentMaxSize(0.75f)) }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(640, 480))
            val list = awaitReadyList(screen, R.id.parchment_compose_list)
            assertTrue(firstController.isAttached)

            activeController.value = secondController
            awaitCondition { !firstController.isAttached && secondController.isAttached }
            awaitFrame()

            val start = positionNearEnd(list, remainingTravel = 184)
            sendVerticalSwipe(host, list, fling = true)
            while (list.scrollItemState.scrollState != ScrollState.idle) awaitFrame()
            awaitFrame()

            assertEquals(start + 184, verticalReading(list))
            assertTrue(
                "Successor NestedFlingConnection must survive controller swap",
                column.firstVisibleItemScrollOffset > 0,
            )
            screen.setContentView(View(screen))
        }

    @Test
    fun runtimeNestedScrollModeSwitchSucceedsWithoutDoubleAttachCrash() =
        onMainScreen { screen ->
            val column = LazyListState()
            val rows = CollectionRows(10L)
            val controller = ParchmentListController(ShelfStateStore())
            val mode = mutableStateOf(ParchmentNestedScroll.NONE)
            val host = ComposeView(screen)
            host.setContent {
                LazyColumn(state = column) {
                    item {
                        ParchmentList(
                            listId = 1L,
                            adapter = rows,
                            controller = controller,
                            modifier = Modifier.fillParentMaxSize(),
                            nestedScroll = mode.value,
                        )
                    }
                    item { Spacer(Modifier.fillParentMaxSize(0.75f)) }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(640, 480))

            var list = awaitReadyList(screen, R.id.parchment_compose_list)
            assertTrue(controller.isAttached)
            assertFalse(list.parent is FrameLayout)

            mode.value = ParchmentNestedScroll.DRAG_AND_FLING
            awaitCondition {
                val current = screen.findViewById<ListView<*>>(R.id.parchment_compose_list)
                current != null && current.parent is FrameLayout && current.isNotEmpty() && !current.isLayoutRequested
            }
            list = screen.findViewById(R.id.parchment_compose_list)
            assertTrue(controller.isAttached)
            assertTrue(list.parent is FrameLayout)
            assertEquals(40, controller.scrollByPixels(40))

            mode.value = ParchmentNestedScroll.NONE
            awaitCondition {
                val current = screen.findViewById<ListView<*>>(R.id.parchment_compose_list)
                current != null && current.parent !is FrameLayout && current.isNotEmpty() && !current.isLayoutRequested
            }
            assertTrue(controller.isAttached)
            assertEquals(40, controller.scrollByPixels(40))
            screen.setContentView(View(screen))
        }

    @Test
    fun nestedHostCompensatesSynchronousOriginShiftSkipsCopyAtZeroAndTracksAxes() =
        onMainScreen { screen ->
            val rows = CollectionRows(20L)
            val controller = ParchmentListController(ShelfStateStore())
            val spyRoot = DisallowSpyParent(screen)
            val host = ComposeView(screen)
            host.setContent {
                ParchmentList(
                    listId = 1L,
                    adapter = rows,
                    controller = controller,
                    modifier = Modifier.fillMaxSize(),
                    nestedScroll = ParchmentNestedScroll.DRAG,
                )
            }
            spyRoot.addView(host, ViewGroup.LayoutParams(480, 480))
            screen.setContentView(spyRoot, ViewGroup.LayoutParams(480, 480))
            val list = awaitReadyList(screen, R.id.parchment_compose_list)
            val nestedHost = list.parent as FrameLayout

            verifyTouchCompensationAndZeroCopy(screen, nestedHost)
            verifyNestedParentHelperAndDisallowGuard(spyRoot, nestedHost, list)
            screen.setContentView(View(screen))
        }

    @Test
    fun parchmentShelfNestedScrollSharesHorizontalOverflowWithLazyRow() =
        onMainScreen { screen ->
            val rowState = LazyListState()
            val cards = ShelfConsumerActivity.Cards(100L)
            val controller = ParchmentShelfController(ShelfStateStore())
            val mode = mutableStateOf(ParchmentNestedScroll.NONE)
            val host = ComposeView(screen)
            host.setContent {
                LazyRow(state = rowState) {
                    item {
                        ParchmentShelf(
                            shelfId = 1L,
                            adapter = cards,
                            controller = controller,
                            modifier = Modifier.fillParentMaxSize(),
                            nestedScroll = mode.value,
                        )
                    }
                    item { Spacer(Modifier.fillParentMaxSize(0.75f)) }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(640, 480))
            var shelf = awaitReadyList(screen, R.id.compose_shelf)
            assertTrue(controller.isAttached)
            assertFalse(shelf.parent is FrameLayout)

            mode.value = ParchmentNestedScroll.DRAG
            awaitCondition {
                val current = screen.findViewById<ListView<*>>(R.id.compose_shelf)
                current != null && current.parent is FrameLayout && current.isNotEmpty() && !current.isLayoutRequested
            }
            shelf = screen.findViewById(R.id.compose_shelf)
            assertTrue(controller.isAttached)
            assertTrue(shelf.parent is FrameLayout)

            val start = positionNearEnd(shelf, remainingTravel = 40)
            sendHorizontalSwipe(host, shelf)
            awaitFrame()
            assertEquals(start + 40, horizontalReading(shelf))
            assertTrue("Parent LazyRow received horizontal overflow drag", rowState.firstVisibleItemScrollOffset > 0)
            screen.setContentView(View(screen))
        }

    private suspend fun verifyTouchCompensationAndZeroCopy(
        screen: ShelfConsumerActivity,
        nestedHost: FrameLayout,
    ) {
        val probe = TouchProbeView(screen, shiftHostOnDown = nestedHost)
        nestedHost.addView(
            probe,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        awaitFrame()
        try {
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 120f, 200f, 0)
            val shiftedMove = MotionEvent.obtain(downTime, downTime + 16L, MotionEvent.ACTION_MOVE, 120f, 240f, 0)
            val cancel = MotionEvent.obtain(downTime, downTime + 24L, MotionEvent.ACTION_CANCEL, 120f, 240f, 0)
            val steadyDown = MotionEvent.obtain(downTime + 32L, downTime + 32L, MotionEvent.ACTION_DOWN, 120f, 200f, 0)
            val steadyMove = MotionEvent.obtain(downTime + 48L, downTime + 48L, MotionEvent.ACTION_MOVE, 120f, 180f, 0)
            try {
                assertTrue(nestedHost.dispatchTouchEvent(down))
                assertSame("Zero-adjustment DOWN must pass original event", down, probe.events[0])
                assertEquals(200f, probe.ys[0], 0.01f)

                assertTrue(nestedHost.dispatchTouchEvent(shiftedMove))
                assertNotSame("Non-zero adjustment must copy event", shiftedMove, probe.events[1])
                assertEquals(
                    "Synchronous -40px origin shift must compensate next MOVE",
                    200f,
                    probe.ys[1],
                    0.01f,
                )
                assertTrue(nestedHost.dispatchTouchEvent(cancel))

                probe.shiftEnabled = false
                assertTrue(nestedHost.dispatchTouchEvent(steadyDown))
                assertSame(steadyDown, probe.events[3])
                assertTrue(nestedHost.dispatchTouchEvent(steadyMove))
                assertSame("Zero-adjustment MOVE must skip MotionEvent.obtain", steadyMove, probe.events[4])
            } finally {
                down.recycle()
                shiftedMove.recycle()
                cancel.recycle()
                steadyDown.recycle()
                steadyMove.recycle()
            }
        } finally {
            nestedHost.removeView(probe)
            nestedHost.offsetTopAndBottom(40)
        }
    }

    private fun verifyNestedParentHelperAndDisallowGuard(
        spyRoot: DisallowSpyParent,
        nestedHost: FrameLayout,
        list: ListView<*>,
    ) {
        assertEquals(View.SCROLL_AXIS_NONE, nestedHost.nestedScrollAxes)
        nestedHost.onNestedScrollAccepted(list, list, View.SCROLL_AXIS_VERTICAL)
        assertEquals(View.SCROLL_AXIS_VERTICAL, nestedHost.nestedScrollAxes)
        nestedHost.onStopNestedScroll(list)
        assertEquals(View.SCROLL_AXIS_NONE, nestedHost.nestedScrollAxes)

        nestedHost.requestDisallowInterceptTouchEvent(true)
        spyRoot.disallowCalls.clear()
        nestedHost.onStopNestedScroll(list)
        assertTrue(
            "Inactive onStopNestedScroll must not clobber requestDisallowInterceptTouchEvent",
            spyRoot.disallowCalls.isEmpty(),
        )
        nestedHost.requestDisallowInterceptTouchEvent(false)

        // Start nested scroll directly without a touch target so ACTION_CANCEL does not stop childView,
        // exercising the explicit fallback cleanup on detach.
        assertTrue(list.startNestedScroll(View.SCROLL_AXIS_VERTICAL))
        nestedHost.onNestedPreScroll(list, 0, 12, IntArray(2))
        assertTrue(list.hasNestedScrollingParent())
        spyRoot.disallowCalls.clear()
        val nestedParent = nestedHost.parent as ViewGroup
        nestedParent.removeView(nestedHost)
        assertFalse("Detach fallback must clear nested scrolling parent", list.hasNestedScrollingParent())
        assertEquals(View.SCROLL_AXIS_NONE, nestedHost.nestedScrollAxes)
        assertTrue("Detach fallback must release disallowIntercept", false in spyRoot.disallowCalls)
    }

    private suspend fun positionNearEnd(
        view: ListView<*>,
        remainingTravel: Int,
    ): Int {
        view.stopScroll()
        val end = view.scrollByPixels(100_000)
        val back = view.scrollByPixels(-remainingTravel)
        assertTrue(end >= 0 && back == -remainingTravel)
        awaitFrame()
        return if (view.viewportState.isVertical) verticalReading(view) else horizontalReading(view)
    }

    private fun verticalReading(list: ListView<*>): Int {
        val row = list.getChildAt(0)
        return list.getPositionForView(row) * row.height - row.top
    }

    private fun horizontalReading(shelf: ListView<*>): Int {
        val card = shelf.getChildAt(0)
        return shelf.getPositionForView(card) * card.width - card.left
    }

    private fun sendVerticalSwipe(
        host: ComposeView,
        child: ListView<*>,
        fling: Boolean,
    ) {
        val offsets = intArrayOf(0, -48, -96, -144, -144)
        val down = SystemClock.uptimeMillis() - 64L
        val location = IntArray(2)
        for (step in offsets.indices) {
            val action = actionForStep(step)
            child.getLocationInWindow(location)
            val x = location[0] + child.width / 2f
            val y = location[1] + child.height * 0.75f + offsets[step]
            val event = MotionEvent.obtain(down, down + step * if (fling) 8L else 32L, action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue(host.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
    }

    private fun sendHorizontalSwipe(
        host: ComposeView,
        child: ListView<*>,
    ) {
        val offsets = intArrayOf(0, -48, -96, -144, -144)
        val down = SystemClock.uptimeMillis() - 64L
        val location = IntArray(2)
        for (step in offsets.indices) {
            val action = actionForStep(step)
            child.getLocationInWindow(location)
            val x = location[0] + child.width * 0.75f + offsets[step]
            val y = location[1] + child.height / 2f
            val event = MotionEvent.obtain(down, down + step * 32L, action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue(host.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
    }

    private fun actionForStep(step: Int): Int =
        when (step) {
            0 -> MotionEvent.ACTION_DOWN
            4 -> MotionEvent.ACTION_UP
            else -> MotionEvent.ACTION_MOVE
        }

    private suspend fun awaitReadyList(
        screen: ShelfConsumerActivity,
        viewId: Int,
    ): ListView<*> {
        awaitCondition {
            val candidate = screen.findViewById<ListView<*>>(viewId)
            candidate != null && candidate.isNotEmpty() && !candidate.isLayoutRequested
        }
        return screen.findViewById(viewId)
    }

    private fun onMainScreen(block: suspend (ShelfConsumerActivity) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) {
            withTimeout(10_000L) {
                block(screen)
            }
        }
    }

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(8_000L) {
            while (!predicate()) awaitFrame()
        }
    }

    private class TouchProbeView(
        context: Context,
        private val shiftHostOnDown: FrameLayout,
    ) : View(context) {
        val events = mutableListOf<MotionEvent>()
        val ys = mutableListOf<Float>()
        var shiftEnabled = true

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            events += event
            ys += event.y
            if (shiftEnabled && event.actionMasked == MotionEvent.ACTION_DOWN) {
                shiftHostOnDown.offsetTopAndBottom(-40)
            }
            return true
        }
    }

    private class DisallowSpyParent(
        context: Context,
    ) : FrameLayout(context) {
        val disallowCalls = mutableListOf<Boolean>()

        override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
            disallowCalls += disallowIntercept
            super.requestDisallowInterceptTouchEvent(disallowIntercept)
        }
    }
}
