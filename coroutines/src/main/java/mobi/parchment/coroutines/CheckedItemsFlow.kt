// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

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

/**
 * Emits the latest distinct list of checked stable item IDs in selection order (oldest checked
 * first) for each collector, starting with the current snapshot on the main looper.
 *
 * Each collection registers an independent additive listener via
 * [AbstractAdapterView.addOnCheckedItemsChangedListener] and removes it via
 * [AbstractAdapterView.removeOnCheckedItemsChangedListener] on cancellation, leaving any primary
 * listener installed through [AbstractAdapterView.setOnCheckedItemsChangedListener] and all other
 * active collectors undisturbed.
 *
 * @return cold conflated flow of distinct checked stable item ID lists in selection order
 */
public fun AbstractAdapterView<*, *>.checkedItemIds(): Flow<List<Long>> =
    callbackFlow {
        ensureActive()
        val host = this@checkedItemIds
        val listener = CheckedItemsEmitter(channel)
        host.addOnCheckedItemsChangedListener(listener)
        listener.emitCurrent(host)
        awaitClose {
            host.removeOnCheckedItemsChangedListener(listener)
        }
    }.conflate()
        .flowOn(Dispatchers.Main.immediate)
        .distinctUntilChanged()

private class CheckedItemsEmitter(
    private val snapshots: SendChannel<List<Long>>,
) : AbstractAdapterView.OnCheckedItemsChangedListener {
    fun emitCurrent(host: AbstractAdapterView<*, *>) {
        val rawIds = host.checkedItemIds
        snapshots.trySend(if (rawIds.isEmpty()) emptyList() else rawIds.toList())
    }

    override fun onCheckedItemsChanged(host: AbstractAdapterView<*, *>) {
        emitCurrent(host)
    }
}
