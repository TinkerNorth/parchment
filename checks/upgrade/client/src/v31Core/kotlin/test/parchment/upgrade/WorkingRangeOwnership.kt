// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.view.View
import android.view.ViewGroup
import mobi.parchment.widget.adapterview.OnWorkingRangeListener
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot
import mobi.parchment.widget.adapterview.listview.ListView

internal fun verifyWorkingRangeOwnership(
    shelf: ListView<Rows>,
    rows: Rows,
) {
    shelf.adapter = rows
    size(shelf)
    check(shelf.isAttachedToWindow)

    val retired = RangeReader(shelf)
    val active = RangeReader(shelf)
    val first = shelf.observeWorkingRange(retired)
    shelf.observeWorkingRange(active).use { second ->
        val initial = retired.snapshots.single()
        check(!initial.isEmpty)
        check(initial.visibleFirst == shelf.firstVisiblePosition)
        check(initial.visibleLast == shelf.lastVisiblePosition)
        check(active.snapshots.single() == initial)

        first.close()
        first.close()
        check(first.isClosed)
        (shelf.parent as ViewGroup).removeView(shelf)
        check(!shelf.isAttachedToWindow)
        check(retired.snapshots == listOf(initial))
        check(active.snapshots == listOf(initial, WorkingRangeSnapshot.EMPTY))
        check(!second.isClosed)
    }
}

private class RangeReader(
    private val shelf: View,
) : OnWorkingRangeListener {
    val snapshots = mutableListOf<WorkingRangeSnapshot>()

    override fun onWorkingRangeChanged(
        view: View,
        snapshot: WorkingRangeSnapshot,
    ) {
        check(view === shelf)
        snapshots.add(snapshot)
    }
}
