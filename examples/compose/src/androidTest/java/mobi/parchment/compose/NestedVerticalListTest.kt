// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.NestedScrollingChildHelper
import androidx.core.view.ViewCompat
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.library.R
import mobi.parchment.recyclerview.AndroidXNestedFling
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NestedVerticalListTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val column = LazyListState()
    private val rows = CollectionRows(1L)
    private lateinit var host: ComposeView
    private lateinit var child: ListView<*>

    @Test
    fun dragUsesChildTravelBeforeTheColumnMoves() = drag(85)

    @Test
    fun movingTheListBetweenFramesPreservesTheNextDragDelta() = drag(40)

    @Test
    fun reachingTheEdgeBeforeReleaseGivesTheColumnTheFling() = exercise(40) { start -> fling(start, 40) }

    @Test
    fun anOptedInFlingSharesRemainingFramesAfterRelease() =
        exercise(184) { start ->
            AndroidXNestedFling.install(child)
            fling(start, 184)
        }

    private fun drag(remaining: Int) =
        exercise(remaining) { start ->
            val down = SystemClock.uptimeMillis() - 64L
            for (step in 0..4) {
                send(down, step, fling = false)
                awaitFrame()
                val travel = 48 * step.coerceAtMost(3)
                assertEquals(start + minOf(remaining, travel), reading())
                assertEquals((travel - remaining).coerceAtLeast(0), column.firstVisibleItemScrollOffset)
            }
        }

    private suspend fun fling(
        start: Int,
        remaining: Int,
    ) {
        val down = SystemClock.uptimeMillis() - 64L
        for (step in 0..4) send(down, step, fling = true)
        val columnAtRelease = (144 - remaining).coerceAtLeast(0)
        assertEquals(start + minOf(remaining, 144), reading())
        assertEquals(columnAtRelease, column.firstVisibleItemScrollOffset)
        while (column.firstVisibleItemScrollOffset <= columnAtRelease) awaitFrame()
        while (child.scrollItemState.scrollState != ScrollState.idle || column.isScrollInProgress) awaitFrame()
        assertEquals(start + remaining, reading())
        assertTrue(column.firstVisibleItemScrollOffset > columnAtRelease)
    }

    private fun exercise(
        remaining: Int,
        check: suspend (Int) -> Unit,
    ) {
        activity.scenario.onActivity { screen ->
            host = ComposeView(screen)
            host.setContent {
                LazyColumn(state = column) {
                    item {
                        AndroidView(factory = { TouchHost(it, rows) }, modifier = Modifier.fillParentMaxSize())
                    }
                    item { Spacer(Modifier.fillParentMaxSize(0.75f)) }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(640, 480))
        }
        runBlocking(Dispatchers.Main) {
            withTimeout(12_000) {
                awaitHost()
                val end = rows.count * child.getChildAt(0).height - child.height
                val start = end - remaining
                assertEquals(start, child.scrollByPixels(start))
                assertEquals(start, reading())
                check(start)
                assertFalse(child.hasNestedScrollingParent())
            }
        }
    }

    private suspend fun awaitHost() {
        var list: ListView<*>?
        do {
            awaitFrame()
            list =
                host.findViewById<ListView<*>>(R.id.parchment_compose_list)?.takeIf {
                    host.hasWindowFocus() && it.isNotEmpty() && !it.isLayoutRequested
                }
        } while (list == null)
        child = list
        assertEquals(480, child.height)
        assertEquals(0, column.firstVisibleItemScrollOffset)
        assertTrue(child.isNestedScrollingEnabled)
    }

    private fun reading(): Int {
        val row = child.getChildAt(0)
        return child.getPositionForView(row) * row.height - row.top
    }

    private fun send(
        down: Long,
        step: Int,
        fling: Boolean,
    ) {
        val action =
            when (step) {
                0 -> MotionEvent.ACTION_DOWN
                4 -> if (fling) MotionEvent.ACTION_UP else MotionEvent.ACTION_CANCEL
                else -> MotionEvent.ACTION_MOVE
            }
        val y = 320f - 48f * step.coerceAtMost(3)
        val event = MotionEvent.obtain(down, down + step * 16L, action, 240f, y, 0)
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            val handled = host.dispatchTouchEvent(event)
            if (action != MotionEvent.ACTION_CANCEL) assertTrue(handled)
        } finally {
            event.recycle()
        }
    }

    private class TouchHost(
        context: Context,
        rows: CollectionRows,
    ) : FrameLayout(context) {
        private val helper = NestedScrollingChildHelper(this)
        private val location = IntArray(2)
        private var previousTop = 0
        private var adjustment = 0

        init {
            isNestedScrollingEnabled = true
            helper.isNestedScrollingEnabled = true
            View.inflate(context, R.layout.parchment_compose_list, this)
            findViewById<ListView<Adapter>>(R.id.parchment_compose_list).adapter = rows
        }

        // NestedDrag already adjusts movement during dispatch. Compose can move the host between events too.
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val start = event.actionMasked == MotionEvent.ACTION_DOWN
            adjustment = if (start) 0 else adjustment + windowTop() - previousTop
            val adjusted = MotionEvent.obtain(event)
            try {
                adjusted.offsetLocation(0f, adjustment.toFloat())
                return super.dispatchTouchEvent(adjusted)
            } finally {
                previousTop = windowTop()
                adjusted.recycle()
            }
        }

        private fun windowTop(): Int {
            getLocationInWindow(location)
            return location[1]
        }

        override fun onStartNestedScroll(
            child: View,
            target: View,
            axes: Int,
        ): Boolean = helper.startNestedScroll(axes, ViewCompat.TYPE_TOUCH)

        override fun onNestedScrollAccepted(
            child: View,
            target: View,
            axes: Int,
        ) = Unit

        override fun onNestedPreScroll(
            target: View,
            dx: Int,
            dy: Int,
            consumed: IntArray,
        ) {
            requestDisallowInterceptTouchEvent(true)
            helper.dispatchNestedPreScroll(dx, dy, consumed, null, ViewCompat.TYPE_TOUCH)
        }

        override fun onNestedScroll(
            target: View,
            dxConsumed: Int,
            dyConsumed: Int,
            dxUnconsumed: Int,
            dyUnconsumed: Int,
        ) {
            helper.dispatchNestedScroll(
                dxConsumed,
                dyConsumed,
                dxUnconsumed,
                dyUnconsumed,
                null,
                ViewCompat.TYPE_TOUCH,
            )
        }

        override fun onNestedPreFling(
            target: View,
            velocityX: Float,
            velocityY: Float,
        ) = helper.dispatchNestedPreFling(velocityX, velocityY)

        override fun onNestedFling(
            target: View,
            velocityX: Float,
            velocityY: Float,
            consumed: Boolean,
        ) = helper.dispatchNestedFling(velocityX, velocityY, consumed)

        override fun onStopNestedScroll(target: View) {
            helper.stopNestedScroll(ViewCompat.TYPE_TOUCH)
            requestDisallowInterceptTouchEvent(false)
        }
    }
}
