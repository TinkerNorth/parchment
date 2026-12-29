// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.Adapter
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore

/**
 * Unified single-owner mount coordinator managing dirty-tracked binding, non-stable-ID
 * multi-select fallback, and single-path detach/release transitions for both direct/nested
 * [AbstractAdapterView] hosts and composite [mobi.parchment.widget.adapterview.ParallaxView]
 * stages.
 */
internal class HostMountController<H : Any, C, T : ParchmentHostController>(
    private val detachFromHost: (T, H) -> Unit,
    private val releaseHostView: (H) -> Unit,
) {
    private var mountedHost: H? = null
    private var mountedController: T? = null
    private var hasBound: Boolean = false
    private var boundId: Long = 0L
    private var boundAdapterToken: Any? = null
    private var boundState: ShelfStateStore? = null
    private var boundConfig: C? = null

    fun needsBind(
        host: H,
        controller: T,
        id: Long,
        adapterToken: Any,
        config: C,
    ): Boolean =
        !hasBound ||
            mountedHost !== host ||
            mountedController !== controller ||
            boundId != id ||
            boundAdapterToken !== adapterToken ||
            boundState !== controller.state ||
            boundConfig != config

    fun prepareBind(
        host: H,
        controller: T,
    ) {
        val previousController = mountedController
        val previousHost = mountedHost
        if (previousController != null && previousHost != null) {
            if (previousController !== controller || previousHost !== host) {
                detachFromHost(previousController, previousHost)
            }
        }
        mountedHost = host
        mountedController = controller
    }

    fun markBound(
        id: Long,
        adapterToken: Any,
        state: ShelfStateStore,
        config: C,
    ) {
        hasBound = true
        boundId = id
        boundAdapterToken = adapterToken
        boundState = state
        boundConfig = config
    }

    fun onControllerDisposed(controller: T) {
        val host = mountedHost
        if (host != null && mountedController === controller) {
            detachFromHost(controller, host)
            mountedController = null
            clearBound()
        }
    }

    fun onHostReleased(
        host: H,
        controller: T,
    ) {
        if (mountedHost === host && mountedController === controller) {
            detachFromHost(controller, host)
            mountedHost = null
            mountedController = null
            clearBound()
        } else {
            detachFromHost(controller, host)
            if (mountedHost === host) {
                mountedHost = null
                mountedController = null
                clearBound()
            }
        }
        releaseHostView(host)
    }

    private fun clearBound() {
        hasBound = false
        boundAdapterToken = null
        boundState = null
        boundConfig = null
    }
}

internal fun disableStaleMultiSelectIfNeeded(
    view: AbstractAdapterView<*, *>,
    adapter: Adapter,
    callbacks: ParchmentItemCallbacks,
    controller: ParchmentHostController,
) {
    if (!callbacks.multiSelectEnabled &&
        view.isMultiSelectEnabled &&
        !adapter.hasStableIds()
    ) {
        view.isMultiSelectEnabled = false
        controller.bridge.syncCheckedState(view)
    }
}
