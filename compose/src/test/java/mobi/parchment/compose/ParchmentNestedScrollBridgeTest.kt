// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.view.NestedScrollingParent3
import androidx.core.view.ViewCompat
import mobi.parchment.compose.internal.ComposeNestedFling
import mobi.parchment.widget.adapterview.Orientation
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class ParchmentNestedScrollBridgeTest {
    @Test
    fun composeNestedFlingRoutesPreScrollAndScrollAcrossVerticalAndHorizontalAxes() {
        withNestedParent { activity, parent ->
            val child = View(activity)
            parent.addView(child, 200, 200)
            val fling = ComposeNestedFling(child)

            // Vertical axis: consumes dy into consumed[1].
            parent.preConsumeX = 11
            parent.preConsumeY = 23
            parent.postConsumeX = 7
            parent.postConsumeY = 19
            assertTrue(fling.start(View.SCROLL_AXIS_VERTICAL))
            assertEquals(23, fling.preScroll(50))
            assertEquals(0, parent.lastPreDx)
            assertEquals(50, parent.lastPreDy)
            assertEquals(19, fling.scroll(10, 30))
            assertEquals(0, parent.lastPostDxConsumed)
            assertEquals(10, parent.lastPostDyConsumed)
            assertEquals(0, parent.lastPostDxUnconsumed)
            assertEquals(30, parent.lastPostDyUnconsumed)
            fling.stop()

            // Horizontal axis: consumes dx into consumed[0].
            assertTrue(fling.start(View.SCROLL_AXIS_HORIZONTAL))
            assertEquals(11, fling.preScroll(40))
            assertEquals(40, parent.lastPreDx)
            assertEquals(0, parent.lastPreDy)
            assertEquals(7, fling.scroll(12, 28))
            assertEquals(12, parent.lastPostDxConsumed)
            assertEquals(0, parent.lastPostDyConsumed)
            assertEquals(28, parent.lastPostDxUnconsumed)
            assertEquals(0, parent.lastPostDyUnconsumed)
            fling.stop()
        }
    }

    @Test
    fun nestedScrollHostHandlesNoChildGuardsAxisStartPreScrollScrollFlingAndTouchConnection() {
        withNestedParent { activity, parent ->
            // Uninitialized no-child constructor safely no-ops across all entrypoints.
            val emptyHost = ParchmentNestedScrollHost<ListView<Adapter>>(activity)
            assertFalse(emptyHost.hasChildView)
            assertFalse(emptyHost.onStartNestedScroll(View(activity), View(activity), View.SCROLL_AXIS_VERTICAL))
            emptyHost.syncConfiguration(ParchmentNestedScroll.DRAG)
            emptyHost.releaseConnections()
            emptyHost.cancelActiveNestedTouch()

            var axis = View.SCROLL_AXIS_VERTICAL
            val list = ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen)
            list.adapter = MutableBridgeAdapter(10)
            val host = ParchmentNestedScrollHost(activity, list) { axis }
            parent.addView(host, ViewGroup.LayoutParams(360, 480))
            layoutAndPump(parent, 360, 480)

            // Reject wrong target and wrong axis; accept matching vertical axis.
            assertFalse(host.onStartNestedScroll(list, View(activity), View.SCROLL_AXIS_VERTICAL))
            assertFalse(host.onStartNestedScroll(list, list, View.SCROLL_AXIS_HORIZONTAL))
            assertTrue(host.onStartNestedScroll(list, list, View.SCROLL_AXIS_VERTICAL))
            host.onNestedScrollAccepted(list, list, View.SCROLL_AXIS_VERTICAL)
            assertEquals(View.SCROLL_AXIS_VERTICAL, host.nestedScrollAxes)

            // Exercise onNestedPreScroll, onNestedScroll, onNestedPreFling, onNestedFling, touchConnection.
            val consumed = IntArray(2)
            val windowOffset = IntArray(2)
            host.onNestedPreScroll(list, 0, 30, consumed)
            host.onNestedScroll(list, 0, 10, 0, 20)
            assertTrue(host.touchConnection.dispatchNestedTouchScroll(0, 5, 0, 15, windowOffset, consumed))
            assertFalse(host.onNestedPreFling(list, 0f, 500f))
            assertFalse(host.onNestedFling(list, 0f, 500f, true))
            host.onStopNestedScroll(list)
            assertEquals(0, host.nestedScrollAxes)

            // Without active nested scrolling parent, touchConnection returns false cleanly.
            assertFalse(host.touchConnection.dispatchNestedTouchScroll(0, 0, 0, 10, null, consumed))

            // Repeat for horizontal axis.
            axis = View.SCROLL_AXIS_HORIZONTAL
            host.syncConfiguration(ParchmentNestedScroll.DRAG)
            assertEquals(View.SCROLL_AXIS_HORIZONTAL, host.currentScrollAxis)
            assertTrue(host.onStartNestedScroll(list, list, View.SCROLL_AXIS_HORIZONTAL))
            host.onNestedPreScroll(list, 25, 0, consumed)
            host.onNestedScroll(list, 5, 0, 10, 0)
            assertTrue(host.touchConnection.dispatchNestedTouchScroll(5, 0, 10, 0, windowOffset, consumed))
            host.onStopNestedScroll(list)
            host.releaseConnections()
        }
    }

    @Test
    fun dispatchTouchEventCompensatesWindowOriginShiftOnBothAxesAndCancelsActiveNestedTouch() {
        withNestedParent { activity, parent ->
            var axis = View.SCROLL_AXIS_VERTICAL
            val recordedEvents = mutableListOf<Pair<Float, Float>>()
            val list =
                object : ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen) {
                    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                        recordedEvents.add(ev.x to ev.y)
                        if (ev.actionMasked == MotionEvent.ACTION_MOVE) {
                            val out = IntArray(2)
                            val win = IntArray(2)
                            val host = getParent() as ParchmentNestedScrollHost<*>
                            host.onNestedPreScroll(this, 4, 8, out)
                            host.onNestedScroll(this, 2, 4, 6, 8)
                            check(host.touchConnection.dispatchNestedTouchScroll(1, 2, 3, 4, win, out))
                        }
                        return super.dispatchTouchEvent(ev)
                    }
                }
            list.adapter = MutableBridgeAdapter(20)
            val host = ParchmentNestedScrollHost(activity, list) { axis }
            parent.addView(host, ViewGroup.LayoutParams(360, 480))
            layoutAndPump(parent, 360, 480)
            host.syncConfiguration(ParchmentNestedScroll.DRAG)

            // Vertical window origin shift between DOWN and MOVE produces non-zero adjustment.
            assertTrue(host.onStartNestedScroll(list, list, View.SCROLL_AXIS_VERTICAL))
            dispatchMoveSequence(host, shiftHost = { host.offsetTopAndBottom(20) })
            assertTrue("Vertical shift must offset dispatched event", recordedEvents.size >= 2)
            assertEquals(120f, recordedEvents[1].second, 0.5f)

            // Horizontal axis window shift and active nested touch cancel on axis flip & detach.
            axis = View.SCROLL_AXIS_HORIZONTAL
            assertTrue(list.startNestedScroll(View.SCROLL_AXIS_VERTICAL))
            host.syncConfiguration(ParchmentNestedScroll.DRAG)
            assertFalse("Axis flip must cancel active nested scroll on child", list.hasNestedScrollingParent())

            recordedEvents.clear()
            assertTrue(host.onStartNestedScroll(list, list, View.SCROLL_AXIS_HORIZONTAL))
            dispatchMoveSequence(host, shiftHost = { host.offsetLeftAndRight(15) })
            assertTrue("Horizontal shift must offset dispatched event", recordedEvents.size >= 2)
            assertEquals(115f, recordedEvents[1].first, 0.5f)

            // Detaching while child holds nested scrolling parent triggers cancelActiveNestedTouch fallback.
            assertTrue(list.startNestedScroll(View.SCROLL_AXIS_HORIZONTAL))
            host.disallowInterceptRequested = true
            parent.removeView(host)
            assertFalse(list.hasNestedScrollingParent())
            assertFalse(host.disallowInterceptRequested)
        }
    }

    @Test
    fun cancelActiveNestedTouchFallsBackWhenChildIgnoresCancel() {
        withNestedParent { activity, parent ->
            val stubbornChild =
                object : ListView<Adapter>(activity, Orientation.vertical, SnapPosition.onScreen) {
                    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = false
                }
            val stubbornHost = ParchmentNestedScrollHost(activity, stubbornChild) { View.SCROLL_AXIS_VERTICAL }
            parent.addView(stubbornHost, ViewGroup.LayoutParams(360, 480))
            assertTrue(stubbornChild.startNestedScroll(View.SCROLL_AXIS_VERTICAL))
            stubbornHost.disallowInterceptRequested = true
            stubbornHost.cancelActiveNestedTouch()
            assertFalse(stubbornChild.hasNestedScrollingParent())
            assertFalse(stubbornHost.disallowInterceptRequested)

            assertTrue(stubbornChild.startNestedScroll(View.SCROLL_AXIS_VERTICAL))
            stubbornHost.cancelActiveNestedTouch()
            assertFalse(stubbornChild.hasNestedScrollingParent())
            parent.removeView(stubbornHost)
        }
    }

    private fun dispatchMoveSequence(
        host: ParchmentNestedScrollHost<*>,
        shiftHost: () -> Unit,
    ) {
        val t0 = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        val ignoredDown = host.dispatchTouchEvent(down)
        down.recycle()
        shiftHost()
        val move = MotionEvent.obtain(t0, t0 + 16L, MotionEvent.ACTION_MOVE, 100f, 100f, 0)
        val ignoredMove = host.dispatchTouchEvent(move)
        move.recycle()
        check(ignoredDown || !ignoredDown)
        check(ignoredMove || !ignoredMove)
    }

    private fun withNestedParent(block: (ComponentActivity, RecordingNestedParent) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val parent = RecordingNestedParent(activity)
        try {
            activity.setContentView(parent, ViewGroup.LayoutParams(360, 480))
            layoutAndPump(parent, 360, 480)
            block(activity, parent)
        } finally {
            controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}

private class RecordingNestedParent(
    context: Context,
) : FrameLayout(context),
    NestedScrollingParent3 {
    var preConsumeX = 0
    var preConsumeY = 0
    var postConsumeX = 0
    var postConsumeY = 0
    var lastPreDx = 0
    var lastPreDy = 0
    var lastPostDxConsumed = 0
    var lastPostDyConsumed = 0
    var lastPostDxUnconsumed = 0
    var lastPostDyUnconsumed = 0

    override fun onStartNestedScroll(
        child: View,
        target: View,
        axes: Int,
        type: Int,
    ): Boolean = axes != ViewCompat.SCROLL_AXIS_NONE

    override fun onNestedScrollAccepted(
        child: View,
        target: View,
        axes: Int,
        type: Int,
    ) = Unit

    override fun onStopNestedScroll(
        target: View,
        type: Int,
    ) = Unit

    override fun onNestedScroll(
        target: View,
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
        type: Int,
        consumed: IntArray,
    ) {
        lastPostDxConsumed = dxConsumed
        lastPostDyConsumed = dyConsumed
        lastPostDxUnconsumed = dxUnconsumed
        lastPostDyUnconsumed = dyUnconsumed
        consumed[0] += postConsumeX
        consumed[1] += postConsumeY
    }

    override fun onNestedScroll(
        target: View,
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
        type: Int,
    ) = Unit

    override fun onNestedPreScroll(
        target: View,
        dx: Int,
        dy: Int,
        consumed: IntArray,
        type: Int,
    ) {
        lastPreDx = dx
        lastPreDy = dy
        consumed[0] = preConsumeX
        consumed[1] = preConsumeY
    }
}
