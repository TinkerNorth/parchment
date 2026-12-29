// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.NestedScrollingChildHelper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isEmpty
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.recyclerview.AndroidXNestedFling
import mobi.parchment.widget.adapterview.Orientation
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TV_TOP_PADDING = 37

@RunWith(AndroidJUnit4::class)
class NestedVerticalListTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val statusBars = WindowInsetsCompat.Type.statusBars()
    private lateinit var controller: WindowInsetsControllerCompat
    private val column = LazyListState()
    private val rows = CollectionRows(1L)
    private val model = mutableStateOf(rows)
    private val expanded = mutableStateOf(false)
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

    @Test
    fun draggingTowardTheStartGivesTheColumnOnlyTheRemainder() = drag(40, reverse = true)

    @Test
    fun aNewDragInterruptsSharedSettling() =
        exercise(184) { start ->
            AndroidXNestedFling.install(child)
            val down = SystemClock.uptimeMillis() - 128L
            for (step in 0..4) send(down, step, fling = true)
            assertEquals(ScrollState.settling, child.scrollItemState.scrollState)
            for (step in 0..4) send(down + 64L, step, fling = false, reverse = true)
            awaitFrame()
            awaitFrame()
            assertEquals(ScrollState.idle, child.scrollItemState.scrollState)
            assertEquals(start, reading())
            assertEquals(0, column.firstVisibleItemScrollOffset)
        }

    @Test
    fun sharingSettlingRequiresTheFlingConnection() =
        exercise(184) { start ->
            val down = SystemClock.uptimeMillis() - 64L
            for (step in 0..4) send(down, step, fling = true)
            assertEquals(start + 144, reading())
            while (child.scrollItemState.scrollState != ScrollState.idle) awaitFrame()
            awaitFrame()
            assertEquals(start + 184, reading())
            assertEquals(0, column.firstVisibleItemScrollOffset)
        }

    @Test
    fun disablingNestedScrollLeavesTheGestureAvailableToTheColumn() =
        exercise(900) {
            child.isNestedScrollingEnabled = false
            val down = SystemClock.uptimeMillis() - 64L
            for (step in 0..4) send(down, step, fling = false)
            while (column.firstVisibleItemScrollOffset == 0) awaitFrame()
            assertFalse(child.hasNestedScrollingParent())
            child.isNestedScrollingEnabled = true
            val before = reading()
            val parent = column.firstVisibleItemScrollOffset
            for (step in 0..4) send(down + 64L, step, fling = false)
            awaitFrame()
            assertEquals(before + 144, reading())
            assertEquals(parent, column.firstVisibleItemScrollOffset)
        }

    @Test
    fun replacingTheAdapterEndsTheOutgoingTouch() =
        exercise(900) {
            val down = SystemClock.uptimeMillis() - 64L
            for (step in 0..1) send(down, step, fling = false)
            assertTrue(child.hasNestedScrollingParent())
            val next = CollectionRows(50L)
            model.value = next
            while (child.adapter !== next || child.isLayoutRequested || child.isEmpty()) awaitFrame()
            assertFalse(child.hasNestedScrollingParent())
            assertEquals(0, rows.observers)
            val before = reading()
            for (step in 2..4) send(down, step, fling = false)
            awaitFrame()
            assertEquals(before, reading())
            for (step in 0..4) send(down + 64L, step, fling = false)
            awaitFrame()
            assertEquals(before + 144, reading())
        }

    @Test
    fun evictionAndDisposalLeaveNoTouchParentOrObserver() =
        exercise(900) {
            val down = SystemClock.uptimeMillis() - 64L
            for (step in 0..1) send(down, step, fling = false)
            assertTrue(child.hasNestedScrollingParent())
            assertTrue(rows.observers > 0)
            expanded.value = true
            while (column.layoutInfo.totalItemsCount < 8) awaitFrame()
            column.scrollToItem(6)
            while (child.isAttachedToWindow || rows.observers != 0) awaitFrame()
            assertFalse(child.hasNestedScrollingParent())
            send(down, 4, fling = false)
            column.scrollToItem(0)
            awaitHost()
            assertTrue(rows.observers > 0)
            (host.parent as ViewGroup).removeView(host)
            while (rows.observers != 0 || child.isAttachedToWindow) awaitFrame()
        }

    @Test
    fun theListIsTheOnlyTargetAllowedToClaimVerticalTouch() =
        exercise(900) {
            val row = child.getChildAt(0)
            row.isNestedScrollingEnabled = true
            assertFalse(row.startNestedScroll(View.SCROLL_AXIS_VERTICAL))
            assertFalse(child.startNestedScroll(View.SCROLL_AXIS_HORIZONTAL))
            assertTrue(child.startNestedScroll(View.SCROLL_AXIS_VERTICAL))
            child.stopNestedScroll()
        }

    @Test
    fun aSelectedListKeepsItsPartlyVisibleRowWhenTheStatusBarChanges() =
        exercise(13 * 80 + 17, fromStart = true, mode = Host.INSET_LIST) { start ->
            child.setSelection(14)
            awaitFrame()
            assertPosition(start)
            assertEquals(rows.getItemId(14), child.selectedItemId)
            withoutTopInset {
                assertPosition(start)
                assertEquals(rows.getItemId(14), child.selectedItemId)
            }
            assertPosition(start)
            assertEquals(rows.getItemId(14), child.selectedItemId)
        }

    @Test
    fun movingTheStatusBarDuringADragPreservesFingerTravel() =
        exercise(13 * 80 + 17, fromStart = true, mode = Host.INSET_TOUCH) { start ->
            val down = SystemClock.uptimeMillis() - 64L
            for (step in 0..1) send(down, step, fling = false)
            awaitFrame()
            assertPosition(start + 48)
            withoutTopInset {
                assertPosition(start + 48)
                send(down, 2, fling = false)
                awaitFrame()
                assertPosition(start + 96)
            }
            assertPosition(start + 96)
            for (step in 3..4) send(down, step, fling = false)
            awaitFrame()
            assertPosition(start + 144)
        }

    private suspend fun assertPosition(offset: Int) {
        assertTravel(offset)
        while (child.isLayoutRequested) {
            awaitFrame()
            assertTravel(offset)
        }
        val viewport = child.viewportState
        assertEquals(rows.getItemId(offset / 80), child.getItemIdAtPosition(viewport.firstVisiblePosition))
        assertEquals(-(offset % 80), viewport.firstVisibleEdgePixels)
    }

    private fun assertTravel(offset: Int) {
        assertEquals(offset, reading())
        assertEquals(0, column.firstVisibleItemIndex)
        assertEquals(0, column.firstVisibleItemScrollOffset)
    }

    private suspend fun withoutTopInset(check: suspend () -> Unit) {
        if (host.paddingTop == 0) {
            withoutStatusBar(check)
        } else {
            withoutTvPadding(check)
        }
    }

    private suspend fun withoutTvPadding(check: suspend () -> Unit) {
        assertEquals(TV_TOP_PADDING, host.paddingTop)
        try {
            host.setPadding(0, 0, 0, 0)
            awaitInset(0)
            check()
        } finally {
            host.setPadding(0, TV_TOP_PADDING, 0, 0)
        }
        awaitInset(TV_TOP_PADDING, statusTop = 0)
    }

    private suspend fun withoutStatusBar(check: suspend () -> Unit) {
        val shown = statusInset()
        assertTrue(shown > 0)
        try {
            controller.hide(statusBars)
            awaitInset(0)
            check()
        } finally {
            controller.show(statusBars)
        }
        awaitInset(shown)
    }

    private fun rootInsets(): WindowInsetsCompat? {
        val insets = host.rootWindowInsets ?: return null
        return WindowInsetsCompat.toWindowInsetsCompat(insets, host)
    }

    private fun statusInset(): Int = rootInsets()?.getInsets(statusBars)?.top ?: -1

    private suspend fun awaitInset(
        top: Int,
        statusTop: Int = top,
    ) {
        do {
            awaitFrame()
        } while (statusInset() != statusTop || child.isLayoutRequested || child.height != host.height - top)
        val location = IntArray(2)
        host.getLocationInWindow(location)
        val start = location[1]
        child.getLocationInWindow(location)
        assertEquals(top, location[1] - start)
    }

    private fun drag(
        remaining: Int,
        reverse: Boolean = false,
    ) = exercise(remaining, fromStart = reverse) { start ->
        val direction = if (reverse) -1 else 1
        val parent = if (reverse) 120 else 0
        if (reverse) {
            column.scrollToItem(0, parent)
            awaitFrame()
        }
        val down = SystemClock.uptimeMillis() - 64L
        for (step in 0..4) {
            send(down, step, fling = false, reverse = reverse)
            awaitFrame()
            val travel = 48 * step.coerceAtMost(3)
            assertEquals(start + direction * minOf(remaining, travel), reading())
            val remainder = (travel - remaining).coerceAtLeast(0)
            assertEquals(parent + direction * remainder, column.firstVisibleItemScrollOffset)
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
        fromStart: Boolean = false,
        mode: Host = Host.TOUCH,
        check: suspend (Int) -> Unit,
    ) {
        activity.scenario.onActivity { screen ->
            host = ComposeView(screen)
            if (mode != Host.TOUCH) {
                WindowCompat.setDecorFitsSystemWindows(screen.window, false)
                controller = WindowCompat.getInsetsController(screen.window, host)
            }
            host.setContent {
                val padding = if (mode == Host.TOUCH) Modifier else Modifier.statusBarsPadding()
                LazyColumn(modifier = padding, state = column) {
                    item { Content(mode, Modifier.fillParentMaxSize()) }
                    item { Spacer(Modifier.fillParentMaxSize(0.75f)) }
                    if (expanded.value) items(8) { Spacer(Modifier.fillParentMaxSize()) }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(640, 480))
        }
        runBlocking(Dispatchers.Main) {
            withTimeout(12_000) {
                awaitHost(mode)
                val contentHeight = rows.count * child.getChildAt(0).height
                val end = contentHeight - child.height
                val start = if (fromStart) remaining else end - remaining
                assertEquals(start, child.scrollByPixels(start))
                assertEquals(start, reading())
                check(start)
                assertFalse(child.hasNestedScrollingParent())
            }
        }
    }

    @Composable
    private fun Content(
        mode: Host,
        modifier: Modifier,
    ) {
        if (mode == Host.INSET_LIST) {
            ParchmentList(1L, rows, rememberShelfStateStore(), modifier)
        } else {
            AndroidView(
                factory = ::TouchHost,
                modifier = modifier,
                onReset = TouchHost::clear,
                onRelease = TouchHost::clear,
                update = { it.bind(model.value) },
            )
        }
    }

    private suspend fun awaitHost(mode: Host = Host.TOUCH) {
        var list: ListView<*>?
        do {
            awaitFrame()
            list =
                host.findFirstHostView<ListView<*>>()?.takeIf {
                    host.hasWindowFocus() && it.isNotEmpty() && !it.isLayoutRequested
                }
        } while (list == null)
        child = list
        if (mode == Host.TOUCH) {
            assertEquals(480, child.height)
        } else {
            awaitTopInset()
        }
        assertEquals(0, column.firstVisibleItemScrollOffset)
        assertTrue(child.isNestedScrollingEnabled)
    }

    private suspend fun awaitTopInset() {
        var insets: WindowInsetsCompat?
        do {
            awaitFrame()
            insets = rootInsets()
        } while (insets == null)
        val type = host.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        if (type == Configuration.UI_MODE_TYPE_TELEVISION && insets.getInsetsIgnoringVisibility(statusBars).top == 0) {
            host.setPadding(0, TV_TOP_PADDING, 0, 0)
            awaitInset(TV_TOP_PADDING, statusTop = 0)
        } else {
            while (statusInset() <= 0) awaitFrame()
            awaitInset(statusInset())
        }
    }

    private fun reading(): Int {
        val row = child.getChildAt(0)
        return child.getPositionForView(row) * row.height - row.top
    }

    private fun send(
        down: Long,
        step: Int,
        fling: Boolean,
        reverse: Boolean = false,
    ) {
        val action =
            when (step) {
                0 -> MotionEvent.ACTION_DOWN
                4 -> if (fling) MotionEvent.ACTION_UP else MotionEvent.ACTION_CANCEL
                else -> MotionEvent.ACTION_MOVE
            }
        val travel = 48f * step.coerceAtMost(3)
        val y = if (reverse) 120f + travel else 320f - travel
        val event = MotionEvent.obtain(down, down + step * 16L, action, 240f, y, 0)
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            val handled = host.dispatchTouchEvent(event)
            if (action != MotionEvent.ACTION_CANCEL) assertTrue(handled)
        } finally {
            event.recycle()
        }
    }

    private enum class Host {
        TOUCH,
        INSET_TOUCH,
        INSET_LIST,
    }

    private class TouchHost(
        context: Context,
    ) : FrameLayout(context) {
        private val list: ListView<Adapter>
        private val helper = NestedScrollingChildHelper(this)
        private val location = IntArray(2)
        private var previousTop = 0
        private var adjustment = 0

        init {
            isNestedScrollingEnabled = true
            helper.isNestedScrollingEnabled = true
            list =
                ListView<Adapter>(context, Orientation.vertical, SnapPosition.onScreen).apply {
                    descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
                }
            addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        fun clear() {
            bind(null)
            list.setNestedFlingConnection(null)
        }

        fun bind(rows: CollectionRows?) {
            if (list.adapter === rows) return
            if (list.hasNestedScrollingParent()) cancelTouch()
            list.adapter = rows
        }

        private fun cancelTouch() {
            val time = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(time, time, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            try {
                super.dispatchTouchEvent(cancel)
            } finally {
                cancel.recycle()
            }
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
        ): Boolean {
            if (target !== list || axes != View.SCROLL_AXIS_VERTICAL) return false
            return helper.startNestedScroll(axes, ViewCompat.TYPE_TOUCH)
        }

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
