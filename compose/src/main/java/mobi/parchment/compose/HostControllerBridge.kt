// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.widget.AdapterView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.WorkingRangeSpec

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

    var firstVisiblePosition: Int by mutableIntStateOf(ViewportState.EMPTY.firstVisiblePosition)

    var lastVisiblePosition: Int by mutableIntStateOf(ViewportState.EMPTY.lastVisiblePosition)

    var itemCount: Int by mutableIntStateOf(ViewportState.EMPTY.itemCount)

    var scrollState: ScrollState by mutableStateOf(ViewportState.EMPTY.scrollState)

    var checkedItemIds: List<Long> by mutableStateOf(emptyList())
        private set

    var isCheckedItemRestoreRequired: Boolean by mutableStateOf(false)
        private set

    private var callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None
    private var callbacksAppliedView: AbstractAdapterView<*, *>? = null
    private var appliedMultiSelect: Boolean = false
    private var activeScrollReceipt: ControllerScrollReceipt? = null

    var prefetchConfig: ParchmentPrefetchConfig? = null
        private set

    fun attach(view: AbstractAdapterView<*, *>) {
        val current = attachedView
        check(current == null || current === view) {
            "ParchmentHostController is already attached to another host view."
        }
        if (current === view) return
        attachedView = view
        callbacksAppliedView = null
        isAttached = true
        syncViewport(view.viewportState)
        view.addOnViewportChangedListener(this)
        view.setOnCheckedItemsChangedListener(this)
        appliedMultiSelect = view.isMultiSelectEnabled
        updateCallbacks(callbacks)
        syncCheckedState(view)
        applyPrefetch(view, prefetchConfig)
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
        applyPrefetch(view, null)
        activeScrollReceipt?.complete(Outcome.INTERRUPTED)
        activeScrollReceipt = null
        attachedView = null
        callbacksAppliedView = null
        appliedMultiSelect = false
        isAttached = false
        syncViewport(ViewportState.EMPTY)
        checkedItemIds = emptyList()
        isCheckedItemRestoreRequired = false
    }

    fun updatePrefetchConfig(next: ParchmentPrefetchConfig?) {
        if (prefetchConfig == next) return
        prefetchConfig = next
        val view = attachedView ?: return
        applyPrefetch(view, next)
    }

    suspend fun awaitScroll(submit: (ScrollCompletion) -> Boolean): Outcome? =
        withContext(Dispatchers.Main.immediate) {
            ensureActive()
            val view = attachedView
            if (view == null || !view.isAttachedToWindow) return@withContext null
            val receipt = ControllerScrollReceipt()
            if (!submit(receipt)) return@withContext null
            activeScrollReceipt = receipt
            try {
                receipt.result.await()
            } finally {
                if (activeScrollReceipt === receipt) activeScrollReceipt = null
            }
        }

    fun updateCallbacks(next: ParchmentItemCallbacks) {
        val view = attachedView
        if (view == null) {
            callbacks = next
            return
        }
        if (callbacksAppliedView === view && callbacks == next) return
        callbacks = next
        callbacksAppliedView = view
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
            syncCheckedState(view)
        }
    }

    fun syncCheckedState(
        view: AbstractAdapterView<*, *>,
        ids: LongArray = view.checkedItemIds,
    ) {
        appliedMultiSelect = view.isMultiSelectEnabled
        isCheckedItemRestoreRequired = view.isCheckedItemRestoreRequired
        checkedItemIds = if (ids.isEmpty()) emptyList() else ids.toList()
    }

    override fun onViewportChanged(
        host: View,
        state: ViewportState,
    ) {
        if (attachedView === host) {
            syncViewport(state)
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

    fun complete(outcome: Outcome) {
        val ignored = result.complete(outcome)
        if (!ignored) return
    }

    override fun onFinished(outcome: Outcome) {
        complete(outcome)
    }
}

private fun HostControllerBridge.syncViewport(next: ViewportState) {
    viewport = next
    firstVisiblePosition = next.firstVisiblePosition
    lastVisiblePosition = next.lastVisiblePosition
    itemCount = next.itemCount
    scrollState = next.scrollState
}

private fun applyPrefetch(
    view: AbstractAdapterView<*, *>,
    config: ParchmentPrefetchConfig?,
) {
    if (config != null && config.itemPrefetchCount > 0) {
        view.workingRangeSpec = config.workingRangeSpec
        view.setItemPrefetchCount(config.itemPrefetchCount)
    } else {
        view.setItemPrefetchCount(0)
        view.workingRangeSpec = WorkingRangeSpec.DEFAULT
    }
}
