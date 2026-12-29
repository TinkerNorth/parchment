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
import mobi.parchment.widget.adapterview.AbstractAdapterView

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
    private var axis: Int = View.SCROLL_AXIS_VERTICAL
    private var vertical: Boolean = true
    internal val helper = NestedScrollingChildHelper(this)
    internal val parentHelper = NestedScrollingParentHelper(this)
    private val location = IntArray(2)
    private val nestedOffset = IntArray(2)
    private var previousOrigin = 0
    private var adjustment = 0
    private var inTouchDispatch = false
    internal var disallowInterceptRequested = false
    internal var cancellingTouch = false
    internal var flingConnection: ComposeNestedFling? = null

    init {
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        isNestedScrollingEnabled = true
        helper.isNestedScrollingEnabled = true
    }

    constructor(context: Context, child: V, scrollAxis: Int) : this(context) {
        childView = child
        axis = scrollAxis
        vertical = scrollAxis == View.SCROLL_AXIS_VERTICAL
        child.isNestedScrollingEnabled = true
        addView(child, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onDetachedFromWindow() {
        cancelActiveNestedTouch()
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (cancellingTouch) return super.dispatchTouchEvent(event)
        val start = event.actionMasked == MotionEvent.ACTION_DOWN
        if (start) disallowInterceptRequested = false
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
        if (!::childView.isInitialized || target !== childView || axes != axis) return false
        return helper.startNestedScroll(axes, ViewCompat.TYPE_TOUCH)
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
