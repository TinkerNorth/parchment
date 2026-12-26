// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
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

    @Composable
    fun Content(
        id: Long,
        adapter: Adapter,
        controller: ParchmentHostController,
        config: C,
        modifier: Modifier,
        callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    ) {
        val hostRef = remember { AttachedHostRef<V>() }
        hostRef.callbacks = callbacks
        val state = controller.state
        val update =
            remember(id, adapter, state, config, controller) {
                { view: V ->
                    hostRef.bind(view, controller)
                    val pendingCallbacks = hostRef.callbacks
                    if (!pendingCallbacks.multiSelectEnabled &&
                        view.isMultiSelectEnabled &&
                        !adapter.hasStableIds()
                    ) {
                        view.isMultiSelectEnabled = false
                    }
                    configure?.invoke(view, config)
                    state.bind(id, view, adapter)
                    controller.bridge.attach(view)
                    controller.bridge.updateCallbacks(pendingCallbacks)
                    if (view.isAttachedToWindow && view.isLayoutRequested) {
                        view.postOnAnimation(view::requestLayout)
                    }
                }
            }
        val cleanup =
            remember(controller) {
                { view: V ->
                    controller.bridge.detach(view)
                    hostRef.clear(view)
                    release(view)
                }
            }
        SideEffect {
            controller.bridge.updateCallbacks(callbacks)
        }
        DisposableEffect(controller) {
            onDispose {
                val bound = hostRef.view
                if (bound != null) {
                    controller.bridge.detach(bound)
                    hostRef.clearController(controller)
                }
            }
        }
        AndroidView(
            factory = create,
            modifier = modifier,
            onReset = cleanup,
            onRelease = cleanup,
            update = update,
        )
    }
}

private class AttachedHostRef<V : AbstractAdapterView<Adapter, *>> {
    var view: V? = null
    var controller: ParchmentHostController? = null
    var callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None

    fun bind(
        nextView: V,
        nextController: ParchmentHostController,
    ) {
        val previousController = controller
        val previousView = view
        if (previousController != null && previousView != null) {
            if (previousController !== nextController || previousView !== nextView) {
                previousController.bridge.detach(previousView)
            }
        }
        view = nextView
        controller = nextController
    }

    fun clear(target: V) {
        if (view === target) {
            view = null
            controller = null
        }
    }

    fun clearController(target: ParchmentHostController) {
        if (controller === target) {
            controller = null
        }
    }
}

internal fun releaseCollection(view: AbstractAdapterView<Adapter, *>) {
    view.onItemClickListener = null
    view.setOnItemLongClickListener(null)
    view.setOnCheckedItemsChangedListener(null)
    view.isMultiSelectEnabled = false
    view.adapter = null
}
