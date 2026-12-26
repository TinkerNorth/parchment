// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.isEmpty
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class NestedScrollOptionTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val column = LazyListState()
    private val rows = CollectionRows(1L)
    private val model = mutableStateOf(rows)
    private val expanded = mutableStateOf(false)
    private val controller = ParchmentListController(ShelfStateStore())
    private lateinit var host: ComposeView
    private lateinit var child: ListView<*>

    @Test
    fun noneModeUsesDirectListViewWithoutNestedHostWrapper() {
        runInColumn(ParchmentNestedScroll.NONE, remainingChildTravel = 200) {
            assertFalse("NONE should not wrap ListView in nested host", child.parent is FrameLayout)
            assertTrue(controller.isAttached)
        }
    }

    @Test
    fun dragModeSharesWindowShiftedTouchAndCancelsOnAdapterSwap() {
        runInColumn(ParchmentNestedScroll.DRAG, remainingChildTravel = 40) { start ->
            assertTrue("DRAG wraps ListView in nested host", child.parent is FrameLayout)
            val down = SystemClock.uptimeMillis() - 64L
            for (step in 0..4) sendTouch(down, step, fling = false)
            awaitFrame()
            assertEquals(start + 40, reading())
            assertTrue("Parent column received overflow drag", column.firstVisibleItemScrollOffset > 0)

            column.scrollToItem(0)
            awaitFrame()
            positionNearEnd(184)
            val flingDown = SystemClock.uptimeMillis() - 64L
            for (step in 0..4) sendTouch(flingDown, step, fling = true)
            while (child.scrollItemState.scrollState != ScrollState.idle) awaitFrame()
            awaitFrame()
            assertEquals("DRAG must not share settling fling frames", 0, column.firstVisibleItemScrollOffset)

            positionNearEnd(900)
            val swapDown = SystemClock.uptimeMillis() - 64L
            for (step in 0..1) sendTouch(swapDown, step, fling = false)
            assertTrue(child.hasNestedScrollingParent())
            val next = CollectionRows(50L)
            model.value = next
            while (child.adapter !== next || child.isLayoutRequested || child.isEmpty()) awaitFrame()
            assertFalse("Adapter swap must cancel active nested touch", child.hasNestedScrollingParent())
            assertEquals(0, rows.observers)
        }
    }

    @Test
    fun dragAndFlingModeSharesSettlingFlingAndCleansUpOnDetach() {
        runInColumn(ParchmentNestedScroll.DRAG_AND_FLING, remainingChildTravel = 184) { start ->
            val down = SystemClock.uptimeMillis() - 64L
            for (step in 0..4) sendTouch(down, step, fling = true)
            while (child.scrollItemState.scrollState != ScrollState.idle) awaitFrame()
            awaitFrame()
            assertEquals(start + 184, reading())
            assertTrue("Parent column received settling fling overflow", column.firstVisibleItemScrollOffset > 0)

            column.scrollToItem(0)
            awaitFrame()
            positionNearEnd(900)
            val detachDown = SystemClock.uptimeMillis() - 64L
            for (step in 0..1) sendTouch(detachDown, step, fling = false)
            assertTrue(child.hasNestedScrollingParent())
            expanded.value = true
            while (column.layoutInfo.totalItemsCount < 8) awaitFrame()
            column.scrollToItem(6)
            while (child.isAttachedToWindow || rows.observers != 0) awaitFrame()
            assertFalse(controller.isAttached)
            assertFalse(child.hasNestedScrollingParent())
        }
    }

    private fun runInColumn(
        mode: ParchmentNestedScroll,
        remainingChildTravel: Int,
        action: suspend (Int) -> Unit,
    ) = runBlocking(Dispatchers.Main.immediate) {
        withTimeout(10_000L) {
            activity.scenario.onActivity { screen ->
                host = ComposeView(screen)
                host.setContent {
                    LazyColumn(state = column) {
                        item {
                            ParchmentList(
                                listId = 1L,
                                adapter = model.value,
                                controller = controller,
                                modifier = Modifier.fillParentMaxSize(),
                                nestedScroll = mode,
                            )
                        }
                        item { Spacer(Modifier.fillParentMaxSize(0.75f)) }
                        if (expanded.value) items(8) { Spacer(Modifier.fillParentMaxSize()) }
                    }
                }
                screen.setContentView(host, ViewGroup.LayoutParams(640, 480))
            }
            while (true) {
                val candidateRef = AtomicReference<ListView<*>?>(null)
                activity.scenario.onActivity { candidateRef.set(it.findViewById(R.id.parchment_compose_list)) }
                val candidate = candidateRef.get()
                val ready = candidate != null && candidate.isNotEmpty() && !candidate.isLayoutRequested
                if (ready) {
                    child = requireNotNull(candidate)
                    break
                }
                awaitFrame()
            }
            val start = positionNearEnd(remainingChildTravel)
            action(start)
            activity.scenario.onActivity { screen -> screen.setContentView(View(screen)) }
        }
    }

    private suspend fun positionNearEnd(remainingTravel: Int): Int {
        child.stopScroll()
        val end = child.scrollByPixels(100_000)
        val back = child.scrollByPixels(-remainingTravel)
        assertTrue(end >= 0 && back == -remainingTravel)
        awaitFrame()
        return reading()
    }

    private fun reading(): Int {
        val row = child.getChildAt(0)
        return child.getPositionForView(row) * row.height - row.top
    }

    private fun sendTouch(
        downTime: Long,
        step: Int,
        fling: Boolean,
    ) {
        val offsets = intArrayOf(0, -48, -96, -144, -144)
        val action =
            when (step) {
                0 -> MotionEvent.ACTION_DOWN
                4 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
        val location = IntArray(2)
        child.getLocationInWindow(location)
        val x = location[0] + child.width / 2f
        val y = location[1] + child.height * 0.75f + offsets[step]
        val eventTime = downTime + step * if (fling) 8L else 32L
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            host.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }
}
