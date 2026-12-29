// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.WorkingRangeSpec

@Immutable
internal class CollectionHost<V : AbstractAdapterView<Adapter, *>, C>(
    private val create: (Context) -> V,
    private val configure: ((V, C) -> Unit)? = null,
    private val release: (V) -> Unit = ::releaseCollection,
    private val nestedScrollAxis: Int = View.SCROLL_AXIS_VERTICAL,
) {
    @Composable
    fun Content(
        id: Long,
        adapter: Adapter,
        state: ShelfStateStore,
        config: C,
        modifier: Modifier,
    ) {
        if (LocalInspectionMode.current) {
            ParchmentPreviewPlaceholder(modifier)
            return
        }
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
        nestedScroll: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
    ) {
        if (LocalInspectionMode.current) {
            ParchmentPreviewPlaceholder(modifier)
            return
        }
        val hostRef = remember { AttachedHostRef<V, C>() }
        DisposableEffect(controller) {
            onDispose {
                val bound = hostRef.view
                if (bound != null) {
                    if (hostRef.controller === controller) {
                        bound.setNestedFlingConnection(null)
                        hostRef.clearController(controller)
                    }
                    controller.bridge.detach(bound)
                }
            }
        }
        if (nestedScroll != ParchmentNestedScroll.NONE) {
            NestedContent(hostRef, id, adapter, controller, config, modifier, callbacks, nestedScroll)
        } else {
            DirectContent(hostRef, id, adapter, controller, config, modifier, callbacks)
        }
    }

    @Composable
    private fun DirectContent(
        hostRef: AttachedHostRef<V, C>,
        id: Long,
        adapter: Adapter,
        controller: ParchmentHostController,
        config: C,
        modifier: Modifier,
        callbacks: ParchmentItemCallbacks,
    ) {
        val state = controller.state
        val update =
            remember(id, adapter, state, config, controller, callbacks) {
                { view: V ->
                    if (hostRef.needsBind(view, controller, id, adapter, config)) {
                        hostRef.bind(view, controller)
                        hostRef.callbacks = callbacks
                        applyControlledBind(view, hostRef, id, adapter, config)
                        hostRef.markBound(id, adapter, state, config)
                    } else {
                        hostRef.callbacks = callbacks
                        controller.bridge.updateCallbacks(callbacks)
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
        AndroidView(
            factory = create,
            modifier = modifier,
            onReset = cleanup,
            onRelease = cleanup,
            update = update,
        )
    }

    @Composable
    private fun NestedContent(
        hostRef: AttachedHostRef<V, C>,
        id: Long,
        adapter: Adapter,
        controller: ParchmentHostController,
        config: C,
        modifier: Modifier,
        callbacks: ParchmentItemCallbacks,
        nestedScroll: ParchmentNestedScroll,
    ) {
        val state = controller.state
        val factory =
            remember(create, nestedScrollAxis) {
                { context: Context -> ParchmentNestedScrollHost(context, create(context), nestedScrollAxis) }
            }
        val update =
            remember(id, adapter, state, config, controller, callbacks, nestedScroll) {
                { host: ParchmentNestedScrollHost<V> ->
                    val view = host.childView
                    if (hostRef.needsBind(view, controller, id, adapter, config)) {
                        hostRef.bind(view, controller)
                        hostRef.callbacks = callbacks
                        if (view.adapter !== adapter) host.cancelActiveNestedTouch()
                        applyControlledBind(view, hostRef, id, adapter, config)
                        hostRef.markBound(id, adapter, state, config)
                        syncNestedFling(host, nestedScroll)
                    } else {
                        hostRef.callbacks = callbacks
                        controller.bridge.updateCallbacks(callbacks)
                        syncNestedFling(host, nestedScroll)
                    }
                }
            }
        val cleanup =
            remember(controller) {
                { host: ParchmentNestedScrollHost<V> ->
                    val view = host.childView
                    host.cancelActiveNestedTouch()
                    view.setNestedFlingConnection(null)
                    controller.bridge.detach(view)
                    hostRef.clear(view)
                    release(view)
                }
            }
        AndroidView(
            factory = factory,
            modifier = modifier,
            onReset = cleanup,
            onRelease = cleanup,
            update = update,
        )
    }

    private fun applyControlledBind(
        view: V,
        hostRef: AttachedHostRef<V, C>,
        id: Long,
        adapter: Adapter,
        config: C,
    ) {
        val controller = requireNotNull(hostRef.controller)
        val callbacks = hostRef.callbacks
        if (!callbacks.multiSelectEnabled &&
            view.isMultiSelectEnabled &&
            !adapter.hasStableIds()
        ) {
            view.isMultiSelectEnabled = false
            controller.bridge.syncCheckedState(view)
        }
        configure?.invoke(view, config)
        controller.state.bind(id, view, adapter)
        if (controller.attachedView !== view) {
            controller.bridge.attach(view, callbacks)
        } else {
            controller.applySettings(view)
            controller.bridge.updateCallbacks(callbacks)
            controller.bridge.syncFocusState(view)
        }
        controller.syncViewState(view)
        if (view.isLayoutRequested) {
            controller.bridge.schedulePostLayoutSync(view)
        }
        if (view.isAttachedToWindow && view.isLayoutRequested) {
            view.postOnAnimation(view::requestLayout)
        }
    }
}

private class AttachedHostRef<V : AbstractAdapterView<Adapter, *>, C> {
    var view: V? = null
    var controller: ParchmentHostController? = null
    var callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None
    private var hasBound: Boolean = false
    private var boundId: Long = 0L
    private var boundAdapter: Adapter? = null
    private var boundState: ShelfStateStore? = null
    private var boundConfig: C? = null

    fun needsBind(
        nextView: V,
        nextController: ParchmentHostController,
        id: Long,
        adapter: Adapter,
        config: C,
    ): Boolean =
        !hasBound ||
            view !== nextView ||
            controller !== nextController ||
            boundId != id ||
            boundAdapter !== adapter ||
            boundState !== nextController.state ||
            boundConfig != config

    fun bind(
        nextView: V,
        nextController: ParchmentHostController,
    ) {
        val previousController = controller
        val previousView = view
        if (previousController != null && previousView != null) {
            if (previousView !== nextView) {
                previousView.setNestedFlingConnection(null)
            }
            if (previousController !== nextController || previousView !== nextView) {
                previousController.bridge.detach(previousView)
            }
        }
        view = nextView
        controller = nextController
    }

    fun markBound(
        id: Long,
        adapter: Adapter,
        state: ShelfStateStore,
        config: C,
    ) {
        hasBound = true
        boundId = id
        boundAdapter = adapter
        boundState = state
        boundConfig = config
    }

    fun clear(target: V) {
        if (view === target) {
            view = null
            controller = null
            clearBound()
        }
    }

    fun clearController(target: ParchmentHostController) {
        if (controller === target) {
            controller = null
            clearBound()
        }
    }

    private fun clearBound() {
        hasBound = false
        boundAdapter = null
        boundState = null
        boundConfig = null
    }
}

internal fun releaseCollection(view: AbstractAdapterView<Adapter, *>) {
    view.onItemClickListener = null
    view.setOnItemLongClickListener(null)
    view.setOnCheckedItemsChangedListener(null)
    view.isMultiSelectEnabled = false
    view.setItemPrefetchCount(0)
    view.workingRangeSpec = WorkingRangeSpec.DEFAULT
    resetHostSettings(view)
    view.adapter = null
}
