// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.internal

import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Adapter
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
import mobi.parchment.compose.ParchmentHostPrefetchConfig
import mobi.parchment.compose.ParchmentItemCallbacks
import mobi.parchment.compose.ParchmentPlaybackFocusHandle
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ScrollState
import mobi.parchment.widget.adapterview.ViewportState
import mobi.parchment.widget.adapterview.WorkingRangeSpec

internal interface HostLifecycleCallbacks {
    fun applySettings(view: AbstractAdapterView<*, *>)

    fun resetSettings(view: AbstractAdapterView<*, *>)

    fun syncState(view: AbstractAdapterView<*, *>)

    fun clearState()
}

internal class HostControllerBridge(
    internal val lifecycle: HostLifecycleCallbacks,
) {
    val focus: HostFocusCoordinator = HostFocusCoordinator()

    var attachedView: AbstractAdapterView<*, *>? = null
        private set

    var attachmentGeneration: Long = 0L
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

    var prefetchConfig: ParchmentHostPrefetchConfig? by mutableStateOf(null)
        private set

    internal var callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None
    internal var pendingPreDrawSync: OneShotPreDrawListener? = null
    private var appliedCallbackMultiSelect: Boolean = false
    private var activeScrollReceipt: ControllerScrollReceipt? = null
    private val playbackFocusHandles = mutableListOf<ParchmentPlaybackFocusHandle>()
    private val observer = BridgeViewObserver(this)

    fun attach(
        view: AbstractAdapterView<*, *>,
        initialCallbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    ) {
        val current = attachedView
        check(current == null || current === view) {
            "ParchmentHostController is already attached to another host view."
        }
        if (current === view) return
        var completed = false
        try {
            attachedView = view
            attachmentGeneration++
            appliedCallbackMultiSelect = view.isMultiSelectEnabled
            isAttached = true
            syncViewport(view.viewportState)
            view.addOnViewportChangedListener(observer)
            view.addOnLayoutChangeListener(observer)
            view.addOnAttachStateChangeListener(observer)
            view.setOnCheckedItemsChangedListener(observer)
            updateCallbacks(initialCallbacks)
            focus.attach(view, initialCallbacks.onItemFocused)
            syncCheckedState(view)
            applyPrefetch(view, prefetchConfig)
            lifecycle.applySettings(view)
            for (index in 0 until playbackFocusHandles.size) {
                playbackFocusHandles[index].attachToHost(view)
            }
            lifecycle.syncState(view)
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
        callbacks = ParchmentItemCallbacks.None
        focus.detach(view)
        view.removeOnViewportChangedListener(observer)
        view.removeOnLayoutChangeListener(observer)
        view.removeOnAttachStateChangeListener(observer)
        if (view.onItemClickListener === observer) {
            view.onItemClickListener = null
        }
        if (view.onItemLongClickListener === observer) {
            view.setOnItemLongClickListener(null)
        }
        view.setOnCheckedItemsChangedListener(null)
        view.isMultiSelectEnabled = false
        applyPrefetch(view, null)
        resetHostSettings(view)
        lifecycle.resetSettings(view)
        val pendingReceipt = activeScrollReceipt
        activeScrollReceipt = null
        if (pendingReceipt != null) {
            MAIN_HANDLER.post(pendingReceipt)
        }
        attachedView = null
        attachmentGeneration++
        appliedCallbackMultiSelect = false
        isAttached = false
        syncViewport(ViewportState.EMPTY)
        checkedItemIds = emptyList()
        isCheckedItemRestoreRequired = false
        lifecycle.clearState()
        // Closing an active observer delivers its final pause synchronously. Publish detachment
        // first and visit a snapshot so listeners may close handles or register for the next host.
        for (handle in playbackFocusHandles.toList()) {
            handle.detachFromHost()
        }
    }

    fun updatePrefetchConfig(next: ParchmentHostPrefetchConfig?) {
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
            val previous = activeScrollReceipt
            if (!submit(receipt)) return@withContext null
            if (previous != null && previous !== receipt) {
                previous.complete(Outcome.REPLACED)
            }
            activeScrollReceipt = receipt
            try {
                receipt.result.await()
            } finally {
                if (activeScrollReceipt === receipt) activeScrollReceipt = null
                receipt.result.cancel()
            }
        }

    fun prepareForBind(
        view: AbstractAdapterView<*, *>,
        adapter: Adapter,
        next: ParchmentItemCallbacks,
    ) {
        // Disabling selection and binding a different adapter can both report changes inline.
        // Enabling selection must wait for the incoming stable-ID adapter.
        if (attachedView === view) installListeners(view, next)
        if (!next.multiSelectEnabled && view.isMultiSelectEnabled && !adapter.hasStableIds()) {
            view.isMultiSelectEnabled = false
            syncCheckedState(view)
        }
    }

    fun updateCallbacks(next: ParchmentItemCallbacks) {
        val view = attachedView ?: return
        installListeners(view, next)
        if (appliedCallbackMultiSelect == next.multiSelectEnabled) return
        appliedCallbackMultiSelect = next.multiSelectEnabled
        view.isMultiSelectEnabled = next.multiSelectEnabled
        syncCheckedState(view)
    }

    private fun installListeners(
        view: AbstractAdapterView<*, *>,
        next: ParchmentItemCallbacks,
    ) {
        if (callbacks == next) return
        callbacks = next
        focus.updateCallback(next.onItemFocused)
        syncClickListeners(view, observer, next)
    }

    fun syncCheckedState(
        view: AbstractAdapterView<*, *>,
        ids: LongArray = view.checkedItemIds,
    ) {
        isCheckedItemRestoreRequired = view.isCheckedItemRestoreRequired
        checkedItemIds = if (ids.isEmpty()) emptyList() else ids.toList()
    }

    fun observePlaybackFocus(
        config: PlaybackFocusConfig,
        eligibility: PlaybackEligibilityPredicate?,
        listener: OnActivePlaybackItemListener,
    ): ParchmentPlaybackFocusHandle {
        val handle =
            ParchmentPlaybackFocusHandle(
                config = config,
                eligibility = eligibility,
                listener = listener,
                onClose = playbackFocusHandles::remove,
            )
        playbackFocusHandles.add(handle)
        val view = attachedView
        if (view != null) {
            handle.attachToHost(view)
        }
        return handle
    }

    fun schedulePostLayoutSync(view: AbstractAdapterView<*, *>) {
        if (attachedView !== view || pendingPreDrawSync != null) return
        pendingPreDrawSync =
            OneShotPreDrawListener.add(view) {
                pendingPreDrawSync = null
                val current = attachedView
                if (current === view) {
                    focus.applyPendingFocus(current) { schedulePostLayoutSync(current) }
                    focus.syncFocusState(current)
                    lifecycle.syncState(current)
                }
            }
    }

    private companion object {
        val MAIN_HANDLER: Handler = Handler(Looper.getMainLooper())
    }
}

private class BridgeViewObserver(
    private val owner: HostControllerBridge,
) : OnViewportChangedListener,
    View.OnLayoutChangeListener,
    View.OnAttachStateChangeListener,
    AdapterView.OnItemClickListener,
    AdapterView.OnItemLongClickListener,
    AbstractAdapterView.OnCheckedItemsChangedListener {
    override fun onViewportChanged(
        host: View,
        state: ViewportState,
    ) {
        val current = owner.attachedView
        if (current === host) {
            owner.syncViewport(state)
            if (owner.focus.hasPendingFocus) {
                owner.schedulePostLayoutSync(current)
            }
            owner.focus.syncFocusState(current)
            owner.lifecycle.syncState(current)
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
        val current = owner.attachedView
        if (current === v) {
            if (owner.focus.hasPendingFocus) {
                owner.schedulePostLayoutSync(current)
            }
            owner.focus.syncFocusState(current)
            owner.lifecycle.syncState(current)
        }
    }

    override fun onViewAttachedToWindow(v: View) {
        val current = owner.attachedView
        if (current === v) {
            owner.focus.onWindowAttachmentChanged(current, attached = true)
            owner.lifecycle.syncState(current)
            owner.schedulePostLayoutSync(current)
        }
    }

    override fun onViewDetachedFromWindow(v: View) {
        val current = owner.attachedView
        if (current === v) {
            owner.clearPendingPreDrawSync()
            owner.focus.onWindowAttachmentChanged(current, attached = false)
            owner.lifecycle.syncState(current)
        }
    }

    override fun onItemClick(
        parent: AdapterView<*>?,
        view: View?,
        position: Int,
        id: Long,
    ) {
        if (owner.attachedView !== parent) return
        owner.callbacks.onItemClick?.invoke(position, id)
    }

    override fun onItemLongClick(
        parent: AdapterView<*>?,
        view: View?,
        position: Int,
        id: Long,
    ): Boolean {
        if (owner.attachedView !== parent) return false
        return owner.callbacks.onItemLongClick?.invoke(position, id) ?: false
    }

    override fun onCheckedItemsChanged(host: AbstractAdapterView<*, *>) {
        if (owner.attachedView !== host) return
        val ids = host.checkedItemIds
        owner.syncCheckedState(host, ids)
        owner.callbacks.onCheckedItemsChanged?.invoke(ids)
    }
}

internal class ControllerScrollReceipt :
    ScrollCompletion,
    Runnable {
    val result: CompletableDeferred<Outcome> = CompletableDeferred()

    fun complete(outcome: Outcome) {
        val completed = result.complete(outcome)
        if (!completed) return
    }

    override fun onFinished(outcome: Outcome) {
        complete(outcome)
    }

    override fun run() {
        complete(Outcome.INTERRUPTED)
    }
}

private fun HostControllerBridge.clearPendingPreDrawSync() {
    pendingPreDrawSync?.removeListener()
    pendingPreDrawSync = null
}

private fun HostControllerBridge.syncViewport(next: ViewportState) {
    viewport = next
    firstVisiblePosition = next.firstVisiblePosition
    lastVisiblePosition = next.lastVisiblePosition
    itemCount = next.itemCount
    scrollState = next.scrollState
}

private fun syncClickListeners(
    view: AbstractAdapterView<*, *>,
    observer: BridgeViewObserver,
    next: ParchmentItemCallbacks,
) {
    val wantClick = next.onItemClick != null
    if (wantClick && view.onItemClickListener !== observer) {
        view.onItemClickListener = observer
    } else if (!wantClick && view.onItemClickListener === observer) {
        view.onItemClickListener = null
    }
    val wantLongClick = next.onItemLongClick != null
    if (wantLongClick && view.onItemLongClickListener !== observer) {
        view.setOnItemLongClickListener(observer)
    } else if (!wantLongClick && view.onItemLongClickListener === observer) {
        view.setOnItemLongClickListener(null)
    }
}

internal fun resetHostSettings(view: AbstractAdapterView<*, *>) {
    view.setItemMotionPolicy(null)
    view.setHapticDetentConfig(null)
    view.setPrependAnchorPolicy(PrependAnchorPolicy.DEFAULT)
    view.setFoldHingeBounds(null)
    view.setFocusAlignment(null)
}

private fun applyPrefetch(
    view: AbstractAdapterView<*, *>,
    config: ParchmentHostPrefetchConfig?,
) {
    if (config == null || config == ParchmentHostPrefetchConfig.Disabled) {
        view.setItemPrefetchCount(0)
        view.workingRangeSpec = WorkingRangeSpec.DEFAULT
    } else {
        view.workingRangeSpec = config.workingRangeSpec
        view.setItemPrefetchCount(config.itemPrefetchCount)
    }
}
