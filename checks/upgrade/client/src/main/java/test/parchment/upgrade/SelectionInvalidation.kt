// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.app.Activity
import android.view.View
import android.widget.AdapterView
import mobi.parchment.widget.adapterview.listview.ListView

private const val ROW_HEIGHT_PX = 60

internal fun Activity.verifySelectionInvalidation() {
    setContentView(R.layout.vertical_list)
    val list = findViewById<ListView<Rows>>(R.id.vertical_list)
    val rows = Rows(ROW_HEIGHT_PX)
    val events = SelectionEvents()
    list.adapter = rows
    list.onItemSelectedListener = events
    size(list)
    list.checkNoSelection()

    val original = rows.getItemId(0)
    list.setSelection(0)
    size(list)
    check(events.ids == listOf(original))

    rows.invalidateAll()
    check(events.ids == listOf(original, AdapterView.INVALID_ROW_ID))
    size(list)
    list.checkNoSelection()

    rows.prependItems(1)
    size(list)
    list.checkNoSelection()
    val replacement = rows.getItemId(0)
    list.setSelection(0)
    size(list)
    check(events.ids == listOf(original, AdapterView.INVALID_ROW_ID, replacement))
}

private fun AdapterView<*>.checkNoSelection() {
    check(selectedItemPosition == AdapterView.INVALID_POSITION)
    check(selectedItemId == AdapterView.INVALID_ROW_ID)
    check(selectedItem == null)
    check(selectedView == null)
}

private class SelectionEvents : AdapterView.OnItemSelectedListener {
    val ids = mutableListOf<Long>()

    override fun onItemSelected(
        parent: AdapterView<*>,
        view: View,
        position: Int,
        id: Long,
    ) {
        check(parent.selectedView === view)
        check(parent.selectedItemPosition == position)
        check(parent.selectedItemId == id)
        check(parent.selectedItem == id)
        ids.add(id)
    }

    override fun onNothingSelected(parent: AdapterView<*>) {
        parent.checkNoSelection()
        ids.add(AdapterView.INVALID_ROW_ID)
    }
}
