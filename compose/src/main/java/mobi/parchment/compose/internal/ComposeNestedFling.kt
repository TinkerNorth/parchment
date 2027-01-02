// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.internal

import android.view.View
import androidx.core.view.NestedScrollingChildHelper
import androidx.core.view.ViewCompat
import mobi.parchment.widget.adapterview.NestedFlingConnection

internal class ComposeNestedFling(
    view: View,
) : NestedFlingConnection {
    private val child = NestedScrollingChildHelper(view).apply { isNestedScrollingEnabled = true }
    private val consumed = IntArray(2)
    private var vertical = false

    override fun start(axis: Int): Boolean {
        vertical = axis == View.SCROLL_AXIS_VERTICAL
        return child.startNestedScroll(axis, ViewCompat.TYPE_NON_TOUCH)
    }

    override fun preScroll(distance: Int): Int {
        consumed[0] = 0
        consumed[1] = 0
        child.dispatchNestedPreScroll(
            if (vertical) 0 else distance,
            if (vertical) distance else 0,
            consumed,
            null,
            ViewCompat.TYPE_NON_TOUCH,
        )
        return consumed[if (vertical) 1 else 0]
    }

    override fun scroll(
        consumedDistance: Int,
        unconsumedDistance: Int,
    ): Int {
        consumed[0] = 0
        consumed[1] = 0
        child.dispatchNestedScroll(
            if (vertical) 0 else consumedDistance,
            if (vertical) consumedDistance else 0,
            if (vertical) 0 else unconsumedDistance,
            if (vertical) unconsumedDistance else 0,
            null,
            ViewCompat.TYPE_NON_TOUCH,
            consumed,
        )
        return consumed[if (vertical) 1 else 0]
    }

    override fun stop() {
        child.stopNestedScroll(ViewCompat.TYPE_NON_TOUCH)
    }
}
