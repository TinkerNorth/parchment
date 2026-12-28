// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.AdapterView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.OneShotPreDrawListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.WorkingRangeSpec

@Suppress("TooManyFunctions")
internal class HostControllerBridge(
    private val owner: ParchmentHostController,
) : OnViewportChangedListener,
    View.OnLayoutChangeListener,
    View.OnAttachStateChangeListener,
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
    private var appliedCallbackMultiSelect: Boolean = false
    private var activeScrollReceipt: ControllerScrollReceipt? = null
    private var pendingPreDrawSync: OneShotPreDrawListener? = null

    var prefetchConfig: ParchmentPrefetchConfig? by mutableStateOf(null)
        private set

    fun attach(
        view: AbstractAdapterView<*, *>,
        initialCallbacks: ParchmentItemCallbacks = callbacks,
    ) {
        val current = attachedView
        check(current == null || current === view) {
            "ParchmentHostController is already attached to another host view."
        }
        if (current === view) return
        var completed = false
        try {
            attachedView = view
            callbacksAppliedView = null
            appliedCallbackMultiSelect = view.isMultiSelectEnabled
            isAttached = true
            syncViewport(view.viewportState)
            view.addOnViewportChangedListener(this)
            view.addOnLayoutChangeListener(this)
            view.addOnAttachStateChangeListener(this)
            view.setOnCheckedItemsChangedListener(this)
            updateCallbacks(initialCallbacks)
            syncCheckedState(view)
            applyPrefetch(view, prefetchConfig)
            owner.applySettings(view)
            owner.syncViewState(view)
            if (view.isLayoutRequested || !view.isLaidOut) {
                schedulePostLayoutSync(view)
            }
            completed = true
        } finally {
            if (!completed) {
                detach(view)
            }
        }
    }

    fun detach(view: AbstractAdapterView<*, *>) {
        if (attachedView !== view) return
        clearPendingPreDrawSync()
        view.removeOnViewportChangedListener(this)
        view.removeOnLayoutChangeListener(this)
        view.removeOnAttachStateChangeListener(this)
        if (view.onItemClickListener === this) {
            view.onItemClickListener = null
        }
        if (view.onItemLongClickListener === this) {
            view.setOnItemLongClickListener(null)
        }
        view.setOnCheckedItemsChangedListener(null)
        view.isMultiSelectEnabled = false
        applyPrefetch(view, null)
        resetHostSettings(view)
        val pendingReceipt = activeScrollReceipt
        activeScrollReceipt = null
        if (pendingReceipt != null) {
            Handler(Looper.getMainLooper()).post(pendingReceipt)
        }
        attachedView = null
        callbacksAppliedView = null
        appliedCallbackMultiSelect = false
        isAttached = false
        syncViewport(ViewportState.EMPTY)
        checkedItemIds = emptyList()
        isCheckedItemRestoreRequired = false
        owner.clearViewState()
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
                receipt.result.cancel()
            }
        }

    fun updateCallbacks(next: ParchmentItemCallbacks) {
        val view = attachedView
        if (view == null) {
            callbacks = next
            return
        }
        if (callbacksAppliedView === view && callbacks == next) return
        val multiSelectChanged =
            callbacksAppliedView !== view || next.multiSelectEnabled != appliedCallbackMultiSelect
        if (multiSelectChanged && view.isMultiSelectEnabled != next.multiSelectEnabled) {
            view.isMultiSelectEnabled = next.multiSelectEnabled
        }
        appliedCallbackMultiSelect = next.multiSelectEnabled
        callbacks = next
        callbacksAppliedView = view
        syncClickListeners(view, next)
        if (multiSelectChanged) {
            syncCheckedState(view)
        }
    }

    private fun syncClickListeners(
        view: AbstractAdapterView<*, *>,
        next: ParchmentItemCallbacks,
    ) {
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
    }

    fun syncCheckedState(
        view: AbstractAdapterView<*, *>,
        ids: LongArray = view.checkedItemIds,
    ) {
        isCheckedItemRestoreRequired = view.isCheckedItemRestoreRequired
        checkedItemIds = if (ids.isEmpty()) emptyList() else ids.toList()
    }

    fun schedulePostLayoutSync(view: AbstractAdapterView<*, *>) {
        if (attachedView !== view || pendingPreDrawSync != null) return
        pendingPreDrawSync =
            OneShotPreDrawListener.add(view) {
                pendingPreDrawSync = null
                val current = attachedView
                if (current === view) {
                    owner.syncViewState(current)
                }
            }
    }

    private fun clearPendingPreDrawSync() {
        pendingPreDrawSync?.removeListener()
        pendingPreDrawSync = null
    }

    override fun onViewportChanged(
        host: View,
        state: ViewportState,
    ) {
        val current = attachedView
        if (current === host) {
            syncViewport(state)
            owner.syncViewState(current)
        }
    }

    override fun onLayoutChange(
        v: View,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        oldLeft: Int,
        oldTop: Int,
        oldRight: Int,
        oldBottom: Int,
    ) {
        val current = attachedView
        if (current === v) {
            owner.syncViewState(current)
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        val current = attachedView
        if (current === v) {
            owner.syncViewState(current)
            schedulePostLayoutSync(current)
        }
    }

    override fun onViewDetachedFromWindow(v: View) {
        val current = attachedView
        if (current === v) {
            clearPendingPreDrawSync()
            owner.syncViewState(current)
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

internal class ControllerScrollReceipt :
    ScrollCompletion,
    Runnable {
    val result: CompletableDeferred<Outcome> = CompletableDeferred()

    fun complete(outcome: Outcome) {
        val ignored = result.complete(outcome)
        if (!ignored) return
    }

    override fun onFinished(outcome: Outcome) {
        complete(outcome)
    }

    override fun run() {
        complete(Outcome.INTERRUPTED)
    }
}

private fun HostControllerBridge.syncViewport(next: ViewportState) {
    viewport = next
    firstVisiblePosition = next.firstVisiblePosition
    lastVisiblePosition = next.lastVisiblePosition
    itemCount = next.itemCount
    scrollState = next.scrollState
}

internal fun resetHostSettings(view: AbstractAdapterView<*, *>) {
    view.setItemMotionPolicy(null)
    view.setHapticDetentConfig(null)
    view.setPrependAnchorPolicy(PrependAnchorPolicy.DEFAULT)
    view.setFoldHingeBounds(null)
}

private fun applyPrefetch(
    view: AbstractAdapterView<*, *>,
    config: ParchmentPrefetchConfig?,
) {
    if (config == null || config == ParchmentPrefetchConfig.Disabled) {
        view.setItemPrefetchCount(0)
        view.workingRangeSpec = WorkingRangeSpec.DEFAULT
    } else {
        view.workingRangeSpec = config.workingRangeSpec
        view.setItemPrefetchCount(config.itemPrefetchCount)
    }
}
