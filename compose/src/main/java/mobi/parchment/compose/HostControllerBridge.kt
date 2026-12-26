// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.widget.AdapterView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ViewportState

internal class HostControllerBridge :
    OnViewportChangedListener,
    AdapterView.OnItemClickListener,
    AdapterView.OnItemLongClickListener,
    AbstractAdapterView.OnCheckedItemsChangedListener {
    var attachedView: AbstractAdapterView<*, *>? = null
        private set

    var isAttached: Boolean by mutableStateOf(false)
        private set

    var viewport: ViewportState by mutableStateOf(ViewportState.EMPTY)
        private set

    var checkedItemIds: List<Long> by mutableStateOf(emptyList())
        private set

    var isCheckedItemRestoreRequired: Boolean by mutableStateOf(false)
        private set

    private var callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None
    private var appliedMultiSelect: Boolean = false

    fun attach(view: AbstractAdapterView<*, *>) {
        val current = attachedView
        check(current == null || current === view) {
            "ParchmentHostController is already attached to another host view."
        }
        if (current === view) return
        attachedView = view
        isAttached = true
        viewport = view.viewportState
        view.addOnViewportChangedListener(this)
        view.setOnCheckedItemsChangedListener(this)
        appliedMultiSelect = view.isMultiSelectEnabled
        updateCallbacks(callbacks)
    }

    fun detach(view: AbstractAdapterView<*, *>) {
        if (attachedView !== view) return
        view.removeOnViewportChangedListener(this)
        if (view.onItemClickListener === this) {
            view.onItemClickListener = null
        }
        if (view.onItemLongClickListener === this) {
            view.setOnItemLongClickListener(null)
        }
        view.setOnCheckedItemsChangedListener(null)
        view.isMultiSelectEnabled = false
        attachedView = null
        appliedMultiSelect = false
        isAttached = false
        viewport = ViewportState.EMPTY
        checkedItemIds = emptyList()
        isCheckedItemRestoreRequired = false
    }

    fun updateCallbacks(next: ParchmentItemCallbacks) {
        callbacks = next
        val view = attachedView ?: return
        val wantClick = next.onItemClick != null
        if (wantClick && view.onItemClickListener !== this) {
            view.onItemClickListener = this
        } else if (!wantClick && view.onItemClickListener === this) {
            view.onItemClickListener = null
        }
        val wantLongClick = next.onItemLongClick != null
        if (wantLongClick && view.onItemLongClickListener !== this) {
            view.setOnItemLongClickListener(this)
        } else if (!wantLongClick && view.onItemLongClickListener === this) {
            view.setOnItemLongClickListener(null)
        }
        if (next.multiSelectEnabled != appliedMultiSelect) {
            view.isMultiSelectEnabled = next.multiSelectEnabled
            appliedMultiSelect = next.multiSelectEnabled
        }
        syncCheckedState(view)
    }

    fun syncCheckedState(
        view: AbstractAdapterView<*, *>,
        ids: LongArray = view.checkedItemIds,
    ) {
        isCheckedItemRestoreRequired = view.isCheckedItemRestoreRequired
        checkedItemIds = if (ids.isEmpty()) emptyList() else ids.toList()
    }

    override fun onViewportChanged(
        host: View,
        state: ViewportState,
    ) {
        if (attachedView === host) {
            viewport = state
        }
    }

    override fun onItemClick(
        parent: AdapterView<*>?,
        view: View?,
        position: Int,
        id: Long,
    ) {
        if (attachedView !== parent) return
        callbacks.onItemClick?.invoke(position, id)
    }

    override fun onItemLongClick(
        parent: AdapterView<*>?,
        view: View?,
        position: Int,
        id: Long,
    ): Boolean {
        if (attachedView !== parent) return false
        return callbacks.onItemLongClick?.invoke(position, id) ?: false
    }

    override fun onCheckedItemsChanged(host: AbstractAdapterView<*, *>) {
        if (attachedView !== host) return
        val ids = host.checkedItemIds
        syncCheckedState(host, ids)
        callbacks.onCheckedItemsChanged?.invoke(ids)
    }
}

internal class ControllerScrollReceipt : ScrollCompletion {
    val result: CompletableDeferred<Outcome> = CompletableDeferred()

    override fun onFinished(outcome: Outcome) {
        result.complete(outcome)
    }
}
