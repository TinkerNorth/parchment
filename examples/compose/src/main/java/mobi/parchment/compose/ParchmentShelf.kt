// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView

@Composable
fun rememberShelfStateStore(): ShelfStateStore =
    rememberSaveable(saver = ShelfSaver, init = ::ShelfStateStore)

@Composable
fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    val binding = ShelfBinding(shelfId, adapter, state)
    AndroidView(
        factory = ::createShelf,
        modifier = modifier,
        onReset = ::releaseShelf,
        onRelease = ::releaseShelf,
        update = binding::bind,
    )
}

private fun createShelf(context: Context): ListView<Adapter> =
    View.inflate(context, R.layout.compose_shelf, null).findViewById(R.id.compose_shelf)

private class ShelfBinding(
    private val shelfId: Long,
    private val adapter: Adapter,
    private val state: ShelfStateStore,
) {
    fun bind(view: ListView<Adapter>) {
        state.bind(shelfId, view, adapter)
        if (view.isAttachedToWindow && view.isLayoutRequested) {
            view.postOnAnimation(view::requestLayout)
        }
    }
}

private fun releaseShelf(view: ListView<Adapter>) {
    view.adapter = null
}

private object ShelfSaver : Saver<ShelfStateStore, Bundle> {
    override fun SaverScope.save(value: ShelfStateStore): Bundle = value.saveState()

    override fun restore(value: Bundle): ShelfStateStore {
        val store = ShelfStateStore()
        store.restoreState(value)
        return store
    }
}
