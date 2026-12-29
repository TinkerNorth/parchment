// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnViewportChangedListener
import mobi.parchment.widget.adapterview.ViewportState

/**
 * Emits the latest distinct viewport for each collector, starting with the current snapshot.
 * Collection owns one listener on the main looper until cancellation. Slow collectors can
 * skip intermediate snapshots, and an unavailable layout emits [ViewportState.EMPTY].
 *
 * @return cold conflated flow of distinct [ViewportState] updates
 */
public fun AbstractAdapterView<*, *>.viewportStates(): Flow<ViewportState> =
    callbackFlow {
        // A channel producer can start after its collector has already cancelled off main.
        ensureActive()
        val listener = ViewportEmitter(channel)
        addOnViewportChangedListener(listener)
        awaitClose { removeOnViewportChangedListener(listener) }
    }.conflate()
        .flowOn(Dispatchers.Main.immediate)
        .distinctUntilChanged()

private class ViewportEmitter(
    private val snapshots: SendChannel<ViewportState>,
) : OnViewportChangedListener {
    override fun onViewportChanged(
        host: View,
        state: ViewportState,
    ) {
        snapshots.trySend(state)
    }
}
