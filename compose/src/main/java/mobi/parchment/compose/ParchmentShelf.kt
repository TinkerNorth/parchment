// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView

private val shelfHost = CollectionHost<ListView<Adapter>, Unit>(::createShelf)

@Composable
public fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    shelfHost.Content(shelfId, adapter, state, Unit, modifier)
}

private fun createShelf(context: Context): ListView<Adapter> =
    View.inflate(context, R.layout.compose_shelf, null).findViewById(R.id.compose_shelf)

@Immutable
internal class CollectionHost<V : AbstractAdapterView<Adapter, *>, C>(
    private val create: (Context) -> V,
    private val configure: ((V, C) -> Unit)? = null,
    private val release: (V) -> Unit = ::releaseCollection,
) {
    @Composable
    fun Content(
        id: Long,
        adapter: Adapter,
        state: ShelfStateStore,
        config: C,
        modifier: Modifier,
    ) {
        val update =
            remember(id, adapter, state, config) {
                { view: V ->
                    configure?.invoke(view, config)
                    state.bind(id, view, adapter)
                    if (view.isAttachedToWindow && view.isLayoutRequested) {
                        view.postOnAnimation(view::requestLayout)
                    }
                }
            }
        AndroidView(
            factory = create,
            modifier = modifier,
            onReset = release,
            onRelease = release,
            update = update,
        )
    }
}

private fun releaseCollection(view: AbstractAdapterView<Adapter, *>) {
    view.adapter = null
}
