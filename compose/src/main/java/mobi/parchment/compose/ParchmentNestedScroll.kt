// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.Adapter
import android.widget.FrameLayout
import androidx.core.view.NestedScrollingChildHelper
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
    private var axis: Int = View.SCROLL_AXIS_VERTICAL
    private var vertical: Boolean = true
    private val helper = NestedScrollingChildHelper(this)
    private val location = IntArray(2)
    private var previousOrigin = 0
    private var adjustment = 0
    internal var flingConnection: ComposeNestedFling? = null

    init {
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

    fun cancelActiveNestedTouch() {
        if (!::childView.isInitialized || !childView.hasNestedScrollingParent()) return
        val time = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(time, time, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        try {
            super.dispatchTouchEvent(cancel)
        } finally {
            cancel.recycle()
        }
    }

    override fun onDetachedFromWindow() {
        cancelActiveNestedTouch()
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val start = event.actionMasked == MotionEvent.ACTION_DOWN
        getLocationInWindow(location)
        val before = if (vertical) location[1] else location[0]
        adjustment = if (start) 0 else adjustment + before - previousOrigin
        val adjusted = MotionEvent.obtain(event)
        try {
            if (vertical) {
                adjusted.offsetLocation(0f, adjustment.toFloat())
            } else {
                adjusted.offsetLocation(adjustment.toFloat(), 0f)
            }
            return super.dispatchTouchEvent(adjusted)
        } finally {
            getLocationInWindow(location)
            previousOrigin = if (vertical) location[1] else location[0]
            adjusted.recycle()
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
    ): Boolean = helper.dispatchNestedPreFling(velocityX, velocityY)

    override fun onNestedFling(
        target: View,
        velocityX: Float,
        velocityY: Float,
        consumed: Boolean,
    ): Boolean = helper.dispatchNestedFling(velocityX, velocityY, consumed)

    override fun onStopNestedScroll(target: View) {
        helper.stopNestedScroll(ViewCompat.TYPE_TOUCH)
        requestDisallowInterceptTouchEvent(false)
    }
}
