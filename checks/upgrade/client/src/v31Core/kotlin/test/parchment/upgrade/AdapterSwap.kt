// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.app.Activity
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView

internal fun Activity.verify310Surface() {
    setContentView(R.layout.horizontal_list)
    val shelf = findViewById<ListView<Rows>>(R.id.horizontal_list)
    val original = Rows(80, 120, true)
    val store = ShelfStateStore()
    store.bind(42L, shelf, original, true)
    size(shelf)
    check(shelf.adapter === original)
    check(shelf.getChildAt(0).width == 80)

    val replacement = Rows(100, 120, true)
    shelf.swapAdapter(replacement, true)
    size(shelf)
    check(shelf.adapter === replacement)
    check(shelf.getChildAt(0).width == 100)

    shelf.swapAdapter(null, false)
    size(shelf)
    check(shelf.adapter == null)
    check(shelf.childCount == 0)
}
