// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.app.Activity
import mobi.parchment.widget.adapterview.gridview.GridView

private const val ROW_HEIGHT_PX = 60

internal fun verifySurface(activity: Activity) {
    activity.setContentView(R.layout.grid)
    val grid = activity.findViewById<GridView<Rows>>(R.id.grid)
    grid.adapter = Rows(ROW_HEIGHT_PX)
    size(grid)
    val first = grid.getChildAt(0)
    val next = grid.getChildAt(1)
    check(first.top == next.top && first.right == next.left)
    check(grid.getChildAt(2).top == first.bottom)
}
