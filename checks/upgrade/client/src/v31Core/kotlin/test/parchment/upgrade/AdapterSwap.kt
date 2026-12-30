// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.app.Activity
import android.view.View
import android.widget.Adapter
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.WorkloadHintSink
import mobi.parchment.widget.adapterview.listview.ListView

private const val SHELF_KEY = 42L
private const val ORIGINAL_WIDTH_PX = 80
private const val REPLACEMENT_WIDTH_PX = 100
private const val ROW_HEIGHT_PX = 120

internal fun Activity.verify310Surface() {
    RenderingProbe.verify(this)
    setContentView(R.layout.horizontal_list)
    val shelf = findViewById<ListView<Rows>>(R.id.horizontal_list)
    verifyShelfOptions(shelf)
    val original = Rows(ORIGINAL_WIDTH_PX, ROW_HEIGHT_PX, true)
    val store = ShelfStateStore()
    store.bind(SHELF_KEY, shelf, original, true)
    size(shelf)
    val installed: Rows = shelf.adapter
    check(installed === original)
    verifyStagedInputs(shelf)
    check(shelf.getChildAt(0).width == ORIGINAL_WIDTH_PX)

    val replacement = Rows(REPLACEMENT_WIDTH_PX, ROW_HEIGHT_PX, true)
    shelf.swapAdapter(replacement, true)
    size(shelf)
    check(shelf.adapter === replacement)
    check(shelf.getChildAt(0).width == REPLACEMENT_WIDTH_PX)

    shelf.setSelection(0)
    size(shelf)
    val selected: View = shelf.selectedView
    check(selected === shelf.getChildAt(0))

    shelf.swapAdapter(null, false)
    size(shelf)
    check(shelf.adapter == null)
    check(shelf.childCount == 0)
    check(shelf.selectedView == null)

    shelf.adapter = original
    clearAdapter(shelf, original)
    shelf.adapter = replacement
    shelf.adapter = null
    check(shelf.adapter == null)
    verifyWorkingRangeOwnership(shelf, original)
}

private fun <A : Adapter> clearAdapter(
    view: AbstractAdapterView<A, *>,
    expected: A,
) {
    val current: A = view.adapter
    check(current === expected)
    view.setAdapter(null)
    check(view.adapter == null)
}

private fun verifyShelfOptions(shelf: ListView<Rows>) {
    shelf.isTouchPredictionEnabled = true
    shelf.isFlingLayerCachingEnabled = true
    check(shelf.isTouchPredictionEnabled && shelf.isFlingLayerCachingEnabled)
    shelf.isTouchPredictionEnabled = false
    shelf.isFlingLayerCachingEnabled = false
    check(!shelf.isTouchPredictionEnabled && !shelf.isFlingLayerCachingEnabled)

    val sink = LegacySink()
    shelf.workloadHintSink = sink
    val stored = checkNotNull(shelf.workloadHintSink)
    check(stored === sink)
    stored.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.FLING_START)
    sink.verifyCalls(1, 0)
    shelf.workloadHintSink = null
}
