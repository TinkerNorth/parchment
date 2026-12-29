// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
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

private const val MAX_PENDING_FOCUS_ATTEMPTS = 16

@Suppress("TooManyFunctions")
internal class HostControllerBridge(
    private val owner: ParchmentHostController,
) : OnViewportChangedListener,
    View.OnLayoutChangeListener,
    View.OnAttachStateChangeListener,
    ViewTreeObserver.OnGlobalFocusChangeListener,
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

    var focusedPosition: Int by mutableIntStateOf(AdapterView.INVALID_POSITION)
        private set

    var checkedItemIds: List<Long> by mutableStateOf(emptyList())
        private set

    var isCheckedItemRestoreRequired: Boolean by mutableStateOf(false)
        private set

    private var callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None
    private var callbacksAppliedView: AbstractAdapterView<*, *>? = null
    private var appliedCallbackMultiSelect: Boolean = false
    private var activeScrollReceipt: ControllerScrollReceipt? = null
    private var pendingPreDrawSync: OneShotPreDrawListener? = null
    private var focusObserverTree: ViewTreeObserver? = null
    private var lastFocusedItemId: Long = AdapterView.INVALID_ROW_ID
    private var pendingFocusPosition: Int = AdapterView.INVALID_POSITION
    private var pendingFocusAttempts: Int = 0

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
            installFocusObserver(view)
            updateCallbacks(initialCallbacks)
            syncCheckedState(view)
            syncFocusedPosition(view, view.findFocus(), notifyCallback = false)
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
        clearPendingFocus()
        removeFocusObserver(view)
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
        owner.resetViewSettings(view)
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
        clearFocusedState()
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

    fun clearPendingFocus() {
        pendingFocusPosition = AdapterView.INVALID_POSITION
        pendingFocusAttempts = 0
    }

    fun syncFocusState(view: AbstractAdapterView<*, *>) {
        if (attachedView !== view) return
        syncFocusedPosition(view, view.findFocus(), notifyCallback = false)
    }

    fun focusPosition(position: Int): Boolean {
        val view = attachedView
        if (view == null || position !in 0 until view.count || !view.isAttachedToWindow) {
            clearPendingFocus()
            return false
        }
        view.scrollToPosition(position)
        val child = findChildForPosition(view, position)
        return if (child != null && !view.isLayoutRequested) {
            clearPendingFocus()
            val focused = requestChildItemFocus(view, child)
            if (focused) {
                syncFocusedPosition(view, view.findFocus(), notifyCallback = true)
            }
            focused
        } else {
            pendingFocusPosition = position
            pendingFocusAttempts = MAX_PENDING_FOCUS_ATTEMPTS
            if (view.isLayoutRequested) {
                view.postOnAnimation(view::requestLayout)
            }
            schedulePostLayoutSync(view)
            true
        }
    }

    fun schedulePostLayoutSync(view: AbstractAdapterView<*, *>) {
        if (attachedView !== view || pendingPreDrawSync != null) return
        pendingPreDrawSync =
            OneShotPreDrawListener.add(view) {
                pendingPreDrawSync = null
                val current = attachedView
                if (current === view) {
                    applyPendingFocus(current)
                    syncFocusedPosition(current, current.findFocus(), notifyCallback = false)
                    owner.syncViewState(current)
                }
            }
    }

    private fun clearPendingPreDrawSync() {
        pendingPreDrawSync?.removeListener()
        pendingPreDrawSync = null
    }

    private fun installFocusObserver(view: AbstractAdapterView<*, *>) {
        val tree = view.viewTreeObserver
        if (focusObserverTree === tree && tree.isAlive) return
        removeFocusObserver(view)
        if (tree.isAlive) {
            tree.addOnGlobalFocusChangeListener(this)
            focusObserverTree = tree
        }
    }

    private fun removeFocusObserver(view: AbstractAdapterView<*, *>) {
        val saved = focusObserverTree
        focusObserverTree = null
        if (saved != null && saved.isAlive) {
            saved.removeOnGlobalFocusChangeListener(this)
        }
        val current = view.viewTreeObserver
        if (current !== saved && current.isAlive) {
            current.removeOnGlobalFocusChangeListener(this)
        }
    }

    private fun clearFocusedState() {
        if (focusedPosition != AdapterView.INVALID_POSITION) {
            focusedPosition = AdapterView.INVALID_POSITION
        }
        lastFocusedItemId = AdapterView.INVALID_ROW_ID
    }

    private fun syncFocusedPosition(
        view: AbstractAdapterView<*, *>,
        focusedView: View?,
        notifyCallback: Boolean,
    ) {
        val adapter = view.adapter
        val rawPosition =
            if (focusedView == null || focusedView === view || adapter == null) {
                AdapterView.INVALID_POSITION
            } else {
                view.getPositionForView(focusedView)
            }
        val nextPosition =
            if (adapter != null && rawPosition in 0 until adapter.count) {
                rawPosition
            } else {
                AdapterView.INVALID_POSITION
            }
        if (nextPosition == AdapterView.INVALID_POSITION) {
            clearFocusedState()
            return
        }
        val nextItemId = requireNotNull(adapter).getItemId(nextPosition)
        val changed = focusedPosition != nextPosition || lastFocusedItemId != nextItemId
        if (focusedPosition != nextPosition) {
            focusedPosition = nextPosition
        }
        lastFocusedItemId = nextItemId
        if (notifyCallback && changed) {
            callbacks.onItemFocused?.invoke(nextPosition, nextItemId)
        }
    }

    private fun applyPendingFocus(view: AbstractAdapterView<*, *>) {
        val targetPosition = pendingFocusPosition
        if (targetPosition == AdapterView.INVALID_POSITION) return
        if (!view.isAttachedToWindow) {
            clearPendingFocus()
            return
        }
        val child = findChildForPosition(view, targetPosition)
        if (child != null && !view.isLayoutRequested) {
            clearPendingFocus()
            if (requestChildItemFocus(view, child)) {
                syncFocusedPosition(view, view.findFocus(), notifyCallback = true)
            }
        } else if (pendingFocusAttempts > 0) {
            pendingFocusAttempts--
            if (view.isLayoutRequested) {
                view.postOnAnimation(view::requestLayout)
            }
            schedulePostLayoutSync(view)
        } else {
            clearPendingFocus()
            if (child != null && requestChildItemFocus(view, child)) {
                syncFocusedPosition(view, view.findFocus(), notifyCallback = true)
            }
        }
    }

    override fun onGlobalFocusChanged(
        oldFocus: View?,
        newFocus: View?,
    ) {
        val current = attachedView ?: return
        syncFocusedPosition(current, newFocus, notifyCallback = true)
    }

    override fun onViewportChanged(
        host: View,
        state: ViewportState,
    ) {
        val current = attachedView
        if (current === host) {
            syncViewport(state)
            if (pendingFocusPosition != AdapterView.INVALID_POSITION) {
                schedulePostLayoutSync(current)
            }
            syncFocusedPosition(current, current.findFocus(), notifyCallback = false)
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
            if (pendingFocusPosition != AdapterView.INVALID_POSITION) {
                schedulePostLayoutSync(current)
            }
            syncFocusedPosition(current, current.findFocus(), notifyCallback = false)
            owner.syncViewState(current)
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        val current = attachedView
        if (current === v) {
            installFocusObserver(current)
            syncFocusedPosition(current, current.findFocus(), notifyCallback = false)
            owner.syncViewState(current)
            schedulePostLayoutSync(current)
        }
    }

    override fun onViewDetachedFromWindow(v: View) {
        val current = attachedView
        if (current === v) {
            clearPendingPreDrawSync()
            clearPendingFocus()
            removeFocusObserver(current)
            clearFocusedState()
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
    view.setFocusAlignment(null)
}

private fun findChildForPosition(
    view: AbstractAdapterView<*, *>,
    position: Int,
): View? {
    for (index in 0 until view.childCount) {
        val child = view.getChildAt(index)
        if (view.getPositionForView(child) == position) {
            return child
        }
    }
    return null
}

private fun requestChildItemFocus(
    view: AbstractAdapterView<*, *>,
    child: View,
): Boolean = child.requestFocus() || (view.isInTouchMode && child.hasFocusable() && child.requestFocusFromTouch())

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
