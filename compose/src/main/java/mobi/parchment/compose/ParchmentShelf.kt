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
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView

@Composable
public fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    val binding = CollectionBinding<ListView<Adapter>>(shelfId, adapter, state)
    binding.Content(modifier, ::createShelf)
}

private fun createShelf(context: Context): ListView<Adapter> =
    View.inflate(context, R.layout.compose_shelf, null).findViewById(R.id.compose_shelf)

internal class CollectionBinding<V : AbstractAdapterView<Adapter, *>>(
    private val id: Long,
    private val adapter: Adapter,
    private val state: ShelfStateStore,
    private val configure: ((V) -> Unit)? = null,
) {
    @Composable
    fun Content(
        modifier: Modifier,
        create: (Context) -> V,
        release: (V) -> Unit = ::releaseCollection,
    ) {
        AndroidView(
            factory = create,
            modifier = modifier,
            onReset = release,
            onRelease = release,
            update = ::bind,
        )
    }

    private fun bind(view: V) {
        configure?.invoke(view)
        state.bind(id, view, adapter)
        if (view.isAttachedToWindow && view.isLayoutRequested) {
            view.postOnAnimation(view::requestLayout)
        }
    }
}

private fun releaseCollection(view: AbstractAdapterView<Adapter, *>) {
    view.adapter = null
}
