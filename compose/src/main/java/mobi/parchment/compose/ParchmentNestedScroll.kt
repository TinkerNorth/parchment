// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import androidx.core.view.NestedScrollingChildHelper
import androidx.core.view.NestedScrollingParentHelper
import androidx.core.view.ViewCompat
import mobi.parchment.compose.internal.ComposeNestedFling
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.NestedTouchConnection

/**
 * Opt-in same-axis nested scrolling bridge mode for Parchment Compose hosts inside a scrollable
 * Compose ancestor.
 */
public enum class ParchmentNestedScroll {
    /** Do not install a nested-scroll interop wrapper around the native collection. */
    NONE,

    /** Share touch drag deltas with an ancestor Compose scrollable along the same axis. */
    DRAG,

    /** Share both touch drag deltas and post-release settling fling frames along the same axis. */
    DRAG_AND_FLING,
}

internal class ParchmentNestedScrollHost<V : AbstractAdapterView<Adapter, *>>(
    context: Context,
) : FrameLayout(context) {
    internal lateinit var childView: V
        private set
    internal val hasChildView: Boolean
        get() = ::childView.isInitialized
    internal var resolveAxis: () -> Int = { View.SCROLL_AXIS_VERTICAL }
        private set
    internal var axis: Int = View.SCROLL_AXIS_VERTICAL
    internal var vertical: Boolean = true
    internal val helper = NestedScrollingChildHelper(this)
    internal val parentHelper = NestedScrollingParentHelper(this)
    internal val location = IntArray(2)
    internal val nestedOffset = IntArray(2)
    internal var previousOrigin = 0
    internal var adjustment = 0
    internal var inTouchDispatch = false
    internal var disallowInterceptRequested = false
    internal var cancellingTouch = false
    internal var flingConnection: ComposeNestedFling? = null

    internal val touchConnection: NestedTouchConnection =
        NestedTouchConnection { dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, offsetInWindow, consumed ->
            consumed[0] = 0
            consumed[1] = 0
            nestedOffset[0] = 0
            nestedOffset[1] = 0
            if (!helper.hasNestedScrollingParent(ViewCompat.TYPE_TOUCH)) {
                false
            } else {
                helper.dispatchNestedScroll(
                    dxConsumed,
                    dyConsumed,
                    dxUnconsumed,
                    dyUnconsumed,
                    nestedOffset,
                    ViewCompat.TYPE_TOUCH,
                    consumed,
                )
                if (offsetInWindow != null) {
                    offsetInWindow[0] = nestedOffset[0]
                    offsetInWindow[1] = nestedOffset[1]
                }
                if (inTouchDispatch) {
                    previousOrigin += if (vertical) nestedOffset[1] else nestedOffset[0]
                }
                true
            }
        }

    init {
        isSaveEnabled = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        isNestedScrollingEnabled = true
        helper.isNestedScrollingEnabled = true
    }

    constructor(
        context: Context,
        child: V,
        resolveAxis: (V) -> Int,
    ) : this(context) {
        childView = child
        this.resolveAxis = { resolveAxis(child) }
        val resolved = this.resolveAxis()
        axis = resolved
        vertical = resolved == View.SCROLL_AXIS_VERTICAL
        child.isNestedScrollingEnabled = true
        child.setNestedTouchConnection(touchConnection)
        addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    internal val currentScrollAxis: Int
        get() = axis

    override fun onDetachedFromWindow() {
        cancelActiveNestedTouch()
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (cancellingTouch) return super.dispatchTouchEvent(event)
        val start = event.actionMasked == MotionEvent.ACTION_DOWN
        if (start) {
            syncHostAxis()
            disallowInterceptRequested = false
        }
        getLocationInWindow(location)
        val before = if (vertical) location[1] else location[0]
        adjustment = if (start) 0 else adjustment + before - previousOrigin
        previousOrigin = before
        val wasInTouchDispatch = inTouchDispatch
        inTouchDispatch = true
        val dispatched =
            if (adjustment == 0) {
                event
            } else {
                MotionEvent.obtain(event).apply {
                    offsetLocation(
                        if (vertical) 0f else adjustment.toFloat(),
                        if (vertical) adjustment.toFloat() else 0f,
                    )
                }
            }
        return try {
            super.dispatchTouchEvent(dispatched)
        } finally {
            if (dispatched !== event) dispatched.recycle()
            inTouchDispatch = wasInTouchDispatch
        }
    }

    override fun onStartNestedScroll(
        child: View,
        target: View,
        axes: Int,
    ): Boolean {
        if (!hasChildView || target !== childView) return false
        syncHostAxis()
        return axes == axis && helper.startNestedScroll(axes, ViewCompat.TYPE_TOUCH)
    }

    override fun onNestedScrollAccepted(
        child: View,
        target: View,
        axes: Int,
    ) {
        parentHelper.onNestedScrollAccepted(child, target, axes)
    }

    override fun getNestedScrollAxes(): Int = parentHelper.nestedScrollAxes

    override fun onNestedPreScroll(
        target: View,
        dx: Int,
        dy: Int,
        consumed: IntArray,
    ) {
        requestDisallowInterceptTouchEvent(true)
        disallowInterceptRequested = true
        nestedOffset[0] = 0
        nestedOffset[1] = 0
        helper.dispatchNestedPreScroll(dx, dy, consumed, nestedOffset, ViewCompat.TYPE_TOUCH)
        if (inTouchDispatch) {
            previousOrigin += if (vertical) nestedOffset[1] else nestedOffset[0]
        }
    }

    override fun onNestedScroll(
        target: View,
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
    ) {
        nestedOffset[0] = 0
        nestedOffset[1] = 0
        helper.dispatchNestedScroll(
            dxConsumed,
            dyConsumed,
            dxUnconsumed,
            dyUnconsumed,
            nestedOffset,
            ViewCompat.TYPE_TOUCH,
        )
        if (inTouchDispatch) {
            previousOrigin += if (vertical) nestedOffset[1] else nestedOffset[0]
        }
    }

    override fun onNestedPreFling(
        target: View,
        velocityX: Float,
        velocityY: Float,
    ): Boolean = helper.dispatchNestedPreFling(velocityX, velocityY)

    override fun onNestedFling(
        target: View,
        velocityX: Float,
        velocityY: Float,
        consumed: Boolean,
    ): Boolean = helper.dispatchNestedFling(velocityX, velocityY, consumed)

    override fun onStopNestedScroll(target: View) {
        parentHelper.onStopNestedScroll(target)
        helper.stopNestedScroll(ViewCompat.TYPE_TOUCH)
        if (disallowInterceptRequested) {
            disallowInterceptRequested = false
            requestDisallowInterceptTouchEvent(false)
        }
    }
}

internal fun ParchmentNestedScrollHost<*>.syncConfiguration(mode: ParchmentNestedScroll) {
    if (!hasChildView) return
    syncHostAxis()
    childView.setNestedTouchConnection(if (mode == ParchmentNestedScroll.NONE) null else touchConnection)
    if (mode == ParchmentNestedScroll.DRAG_AND_FLING) {
        val connection = flingConnection ?: ComposeNestedFling(childView).also { flingConnection = it }
        childView.setNestedFlingConnection(connection)
    } else {
        childView.setNestedFlingConnection(null)
    }
}

internal fun ParchmentNestedScrollHost<*>.releaseConnections() {
    cancelActiveNestedTouch()
    if (hasChildView) {
        childView.setNestedTouchConnection(null)
        childView.setNestedFlingConnection(null)
    }
}

internal fun ParchmentNestedScrollHost<*>.cancelActiveNestedTouch() {
    if (!hasChildView || !childView.hasNestedScrollingParent()) return
    val time = SystemClock.uptimeMillis()
    val cancel = MotionEvent.obtain(time, time, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
    cancellingTouch = true
    try {
        val dispatched = dispatchTouchEvent(cancel)
        if (!dispatched && !childView.hasNestedScrollingParent()) return
    } finally {
        cancellingTouch = false
        cancel.recycle()
    }
    if (childView.hasNestedScrollingParent()) {
        childView.stopNestedScroll()
        parentHelper.onStopNestedScroll(childView)
        helper.stopNestedScroll(ViewCompat.TYPE_TOUCH)
        if (disallowInterceptRequested) {
            disallowInterceptRequested = false
            requestDisallowInterceptTouchEvent(false)
        }
    }
}

private fun ParchmentNestedScrollHost<*>.syncHostAxis() {
    if (!hasChildView) return
    val nextAxis = resolveAxis()
    if (nextAxis != axis) {
        cancelActiveNestedTouch()
        axis = nextAxis
        vertical = nextAxis == View.SCROLL_AXIS_VERTICAL
        previousOrigin = 0
        adjustment = 0
    }
}
