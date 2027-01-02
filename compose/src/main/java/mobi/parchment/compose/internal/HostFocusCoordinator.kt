// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.internal

import android.view.View
import android.view.ViewTreeObserver
import android.widget.AdapterView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import mobi.parchment.widget.adapterview.AbstractAdapterView

private const val MAX_PENDING_FOCUS_ATTEMPTS = 16

internal class HostFocusCoordinator : ViewTreeObserver.OnGlobalFocusChangeListener {
    var focusedPosition: Int by mutableIntStateOf(AdapterView.INVALID_POSITION)
        private set

    val hasPendingFocus: Boolean
        get() = pendingRequest != null

    private var attachedView: AbstractAdapterView<*, *>? = null
    private var focusObserverTree: ViewTreeObserver? = null
    private var onItemFocused: ((Int, Long) -> Unit)? = null
    private var lastFocusedItemId: Long = AdapterView.INVALID_ROW_ID
    private var focusRequestGeneration: Long = 0L
    private var pendingRequest: PendingFocusRequest? = null

    fun attach(
        view: AbstractAdapterView<*, *>,
        onItemFocused: ((Int, Long) -> Unit)?,
    ) {
        attachedView = view
        this.onItemFocused = onItemFocused
        focusObserverTree = installTreeFocusObserver(view, focusObserverTree, this)
        syncFocusedPosition(view, view.findFocus(), notifyCallback = false)
    }

    fun updateCallback(onItemFocused: ((Int, Long) -> Unit)?) {
        this.onItemFocused = onItemFocused
    }

    fun detach(view: AbstractAdapterView<*, *>) {
        clearPendingFocus()
        focusObserverTree = removeTreeFocusObserver(view, focusObserverTree, this)
        attachedView = null
        onItemFocused = null
        focusedPosition = AdapterView.INVALID_POSITION
        lastFocusedItemId = AdapterView.INVALID_ROW_ID
    }

    fun onWindowAttachmentChanged(
        view: AbstractAdapterView<*, *>,
        attached: Boolean,
    ) {
        if (attachedView !== view) return
        if (attached) {
            focusObserverTree = installTreeFocusObserver(view, focusObserverTree, this)
            syncFocusedPosition(view, view.findFocus(), notifyCallback = false)
        } else {
            clearPendingFocus()
            focusObserverTree = removeTreeFocusObserver(view, focusObserverTree, this)
            focusedPosition = AdapterView.INVALID_POSITION
            lastFocusedItemId = AdapterView.INVALID_ROW_ID
        }
    }

    fun clearPendingFocus() {
        focusRequestGeneration++
        pendingRequest = null
    }

    fun syncFocusState(view: AbstractAdapterView<*, *>) {
        if (attachedView !== view) return
        syncFocusedPosition(view, view.findFocus(), notifyCallback = false)
    }

    fun focusPosition(
        view: AbstractAdapterView<*, *>?,
        position: Int,
        schedulePostLayoutSync: () -> Unit,
    ): Boolean {
        if (!canFocusPosition(view, attachedView, position)) {
            clearPendingFocus()
            return false
        }
        val host = requireNotNull(view)
        host.scrollToPosition(position)
        val child = findChildForPosition(host, position)
        return if (child != null && !host.isLayoutRequested) {
            clearPendingFocus()
            val focused = requestChildItemFocus(host, child)
            if (focused) {
                syncFocusedPosition(host, host.findFocus(), notifyCallback = true)
            }
            focused
        } else {
            val generation = ++focusRequestGeneration
            pendingRequest = PendingFocusRequest(generation, position, MAX_PENDING_FOCUS_ATTEMPTS)
            if (host.isLayoutRequested) {
                host.postOnAnimation(host::requestLayout)
            }
            schedulePostLayoutSync()
            true
        }
    }

    fun applyPendingFocus(
        view: AbstractAdapterView<*, *>,
        schedulePostLayoutSync: () -> Unit,
    ) {
        val request = pendingRequest ?: return
        if (attachedView !== view || request.generation != focusRequestGeneration || !view.isAttachedToWindow) {
            clearPendingFocus()
            return
        }
        val child = findChildForPosition(view, request.position)
        if (child != null && !view.isLayoutRequested) {
            clearPendingFocus()
            if (requestChildItemFocus(view, child)) {
                syncFocusedPosition(view, view.findFocus(), notifyCallback = true)
            }
        } else if (request.remainingAttempts > 0) {
            request.remainingAttempts--
            if (view.isLayoutRequested) {
                view.postOnAnimation(view::requestLayout)
            }
            schedulePostLayoutSync()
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

    private fun syncFocusedPosition(
        view: AbstractAdapterView<*, *>,
        focusedView: View?,
        notifyCallback: Boolean,
    ) {
        val adapter = view.adapter
        val nextPosition = resolveFocusedPosition(view, focusedView, adapter)
        if (nextPosition == AdapterView.INVALID_POSITION) {
            if (focusedPosition != AdapterView.INVALID_POSITION) {
                focusedPosition = AdapterView.INVALID_POSITION
            }
            lastFocusedItemId = AdapterView.INVALID_ROW_ID
            return
        }
        val nextItemId = requireNotNull(adapter).getItemId(nextPosition)
        val changed = focusedPosition != nextPosition || lastFocusedItemId != nextItemId
        if (focusedPosition != nextPosition) {
            focusedPosition = nextPosition
        }
        lastFocusedItemId = nextItemId
        if (notifyCallback && changed) {
            onItemFocused?.invoke(nextPosition, nextItemId)
        }
    }

    private class PendingFocusRequest(
        val generation: Long,
        val position: Int,
        var remainingAttempts: Int,
    )
}

private fun canFocusPosition(
    view: AbstractAdapterView<*, *>?,
    attachedView: AbstractAdapterView<*, *>?,
    position: Int,
): Boolean {
    if (view == null || attachedView !== view || !view.isAttachedToWindow) {
        return false
    }
    return position in 0 until view.count
}

private fun resolveFocusedPosition(
    view: AbstractAdapterView<*, *>,
    focusedView: View?,
    adapter: android.widget.Adapter?,
): Int {
    if (focusedView == null || focusedView === view || adapter == null) {
        return AdapterView.INVALID_POSITION
    }
    val rawPosition = view.getPositionForView(focusedView)
    return if (rawPosition in 0 until adapter.count) rawPosition else AdapterView.INVALID_POSITION
}

private fun installTreeFocusObserver(
    view: AbstractAdapterView<*, *>,
    previous: ViewTreeObserver?,
    listener: ViewTreeObserver.OnGlobalFocusChangeListener,
): ViewTreeObserver? {
    val tree = view.viewTreeObserver
    if (previous === tree && tree.isAlive) return previous
    removeTreeFocusObserver(view, previous, listener)
    return if (tree.isAlive) {
        tree.addOnGlobalFocusChangeListener(listener)
        tree
    } else {
        null
    }
}

private fun removeTreeFocusObserver(
    view: AbstractAdapterView<*, *>,
    saved: ViewTreeObserver?,
    listener: ViewTreeObserver.OnGlobalFocusChangeListener,
): ViewTreeObserver? {
    if (saved != null && saved.isAlive) {
        saved.removeOnGlobalFocusChangeListener(listener)
    }
    val current = view.viewTreeObserver
    if (current !== saved && current.isAlive) {
        current.removeOnGlobalFocusChangeListener(listener)
    }
    return null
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
