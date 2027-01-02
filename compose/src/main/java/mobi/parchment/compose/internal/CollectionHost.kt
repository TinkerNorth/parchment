// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.internal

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
import mobi.parchment.compose.ParchmentHostController
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentNestedScroll
import mobi.parchment.compose.ParchmentNestedScrollHost
import mobi.parchment.compose.cancelActiveNestedTouch
import mobi.parchment.compose.releaseConnections
import mobi.parchment.compose.syncConfiguration
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.WorkingRangeSpec

@Immutable
internal class CollectionHost<V : AbstractAdapterView<Adapter, *>, C, T : ParchmentHostController>(
    private val create: (Context) -> V,
    private val configure: ((V, C) -> Unit)? = null,
    private val configureControlled: ((T, V, C) -> Unit)? = null,
    private val release: (V) -> Unit = ::releaseCollection,
    private val resolveAxis: (V) -> Int = { View.SCROLL_AXIS_VERTICAL },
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
            remember(id, AdapterKey(adapter), state, config) {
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
        controller: T,
        config: C,
        modifier: Modifier,
        callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
        nestedScroll: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
    ) {
        if (LocalInspectionMode.current) {
            ParchmentPreviewPlaceholder(modifier)
            return
        }
        // Share one mount coordinator across NONE <-> DRAG/DRAG_AND_FLING branch transitions so a
        // newly entered branch detaches the outgoing host before attaching the same controller.
        val mount =
            remember {
                HostMountController<MountedCollection<V>, C, T>(
                    detachFromHost = { boundController, mounted ->
                        mounted.nestedHost?.releaseConnections()
                        boundController.bridge.detach(mounted.view)
                    },
                    releaseHostView = { mounted ->
                        mounted.nestedHost?.releaseConnections()
                        release(mounted.view)
                    },
                )
            }
        DisposableEffect(controller) {
            onDispose { mount.onControllerDisposed(controller) }
        }
        if (nestedScroll != ParchmentNestedScroll.NONE) {
            NestedContent(mount, id, adapter, controller, config, modifier, callbacks, nestedScroll)
        } else {
            DirectContent(mount, id, adapter, controller, config, modifier, callbacks)
        }
    }

    @Composable
    private fun DirectContent(
        mount: HostMountController<MountedCollection<V>, C, T>,
        id: Long,
        adapter: Adapter,
        controller: T,
        config: C,
        modifier: Modifier,
        callbacks: ParchmentItemCallbacks,
    ) {
        val state = controller.state
        val directRef = remember { MountedSlot<V>() }
        val update =
            remember(id, AdapterKey(adapter), state, config, controller, callbacks) {
                { view: V ->
                    val token = directRef.forDirect(view)
                    if (mount.needsBind(token, controller, id, adapter, config)) {
                        mount.prepareBind(token, controller)
                        controller.bindHost(token, id, adapter, config, callbacks)
                        mount.markBound(id, adapter, state, config)
                    } else {
                        controller.bridge.updateCallbacks(callbacks)
                    }
                }
            }
        val cleanup =
            remember(controller) {
                { view: V ->
                    mount.onHostReleased(directRef.forDirect(view), controller)
                    directRef.clearIfMatches(view)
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
        mount: HostMountController<MountedCollection<V>, C, T>,
        id: Long,
        adapter: Adapter,
        controller: T,
        config: C,
        modifier: Modifier,
        callbacks: ParchmentItemCallbacks,
        nestedScroll: ParchmentNestedScroll,
    ) {
        val state = controller.state
        val nestedRef = remember { MountedSlot<V>() }
        val factory =
            remember(create, resolveAxis) {
                { context: Context -> ParchmentNestedScrollHost(context, create(context), resolveAxis) }
            }
        val update =
            remember(id, AdapterKey(adapter), state, config, controller, callbacks, nestedScroll) {
                { host: ParchmentNestedScrollHost<V> ->
                    val token = nestedRef.forNested(host)
                    if (mount.needsBind(token, controller, id, adapter, config)) {
                        mount.prepareBind(token, controller)
                        controller.bindHost(token, id, adapter, config, callbacks)
                        mount.markBound(id, adapter, state, config)
                        host.syncConfiguration(nestedScroll)
                    } else {
                        controller.bridge.updateCallbacks(callbacks)
                        host.syncConfiguration(nestedScroll)
                    }
                }
            }
        val cleanup =
            remember(controller) {
                { host: ParchmentNestedScrollHost<V> ->
                    mount.onHostReleased(nestedRef.forNested(host), controller)
                    nestedRef.clearIfMatches(host.childView)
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

    private fun T.bindHost(
        mounted: MountedCollection<V>,
        id: Long,
        adapter: Adapter,
        config: C,
        callbacks: ParchmentItemCallbacks,
    ) {
        val view = mounted.view
        bridge.prepareForBind(view, adapter, callbacks)
        if (view.adapter !== adapter) mounted.nestedHost?.cancelActiveNestedTouch()
        if (configureControlled != null) {
            configureControlled.invoke(this, view, config)
        } else {
            configure?.invoke(view, config)
        }
        state.bind(id, view, adapter)
        attachOrSyncController(view, this, callbacks)
    }

    private fun attachOrSyncController(
        view: V,
        controller: T,
        callbacks: ParchmentItemCallbacks,
    ) {
        if (controller.attachedView !== view) {
            controller.bridge.attach(view, callbacks)
        } else {
            controller.applyAllSettings(view)
            controller.bridge.updateCallbacks(callbacks)
            controller.bridge.focus.syncFocusState(view)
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

// remember compares keys by value. Each adapter instance owns its own observer registrations.
private class AdapterKey(
    private val adapter: Adapter,
) {
    override fun equals(other: Any?): Boolean = other is AdapterKey && adapter === other.adapter

    override fun hashCode(): Int = System.identityHashCode(adapter)
}

private class MountedCollection<V : AbstractAdapterView<Adapter, *>>(
    val view: V,
    val nestedHost: ParchmentNestedScrollHost<V>?,
)

private class MountedSlot<V : AbstractAdapterView<Adapter, *>> {
    private var current: MountedCollection<V>? = null

    fun forDirect(view: V): MountedCollection<V> {
        val existing = current
        if (existing != null && existing.view === view && existing.nestedHost == null) {
            return existing
        }
        return MountedCollection(view, null).also { current = it }
    }

    fun forNested(host: ParchmentNestedScrollHost<V>): MountedCollection<V> {
        val existing = current
        if (existing != null && existing.nestedHost === host) {
            return existing
        }
        return MountedCollection(host.childView, host).also { current = it }
    }

    fun clearIfMatches(view: V) {
        if (current?.view === view) {
            current = null
        }
    }
}

internal fun releaseCollection(view: AbstractAdapterView<Adapter, *>) {
    view.setNestedTouchConnection(null)
    view.setNestedFlingConnection(null)
    view.onItemClickListener = null
    view.setOnItemLongClickListener(null)
    view.setOnCheckedItemsChangedListener(null)
    view.isMultiSelectEnabled = false
    view.setItemPrefetchCount(0)
    view.workingRangeSpec = WorkingRangeSpec.DEFAULT
    resetHostSettings(view)
    view.adapter = null
}
