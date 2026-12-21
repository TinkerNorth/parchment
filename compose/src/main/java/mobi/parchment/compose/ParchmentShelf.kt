// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView

@Composable
public fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    AdapterList(shelfId, adapter, state, modifier, ::createShelf)
}

@Composable
internal fun AdapterList(
    id: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier,
    create: (Context) -> ListView<Adapter>,
) {
    val binding = ShelfBinding(id, adapter, state)
    AndroidView(
        factory = create,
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
