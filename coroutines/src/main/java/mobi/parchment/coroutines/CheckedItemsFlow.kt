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
import java.util.WeakHashMap

private val checkedItemHubs = WeakHashMap<AbstractAdapterView<*, *>, CheckedItemsHub>()

/**
 * Emits the latest distinct list of checked stable item IDs for each collector, starting with the
 * current snapshot on the main looper.
 *
 * Because [AbstractAdapterView.setOnCheckedItemsChangedListener] exposes a single listener slot,
 * active `checkedItemIds()` collectors share an internal multiplexing listener on this host and
 * clear the host listener when the last collector cancels. Avoid installing a separate
 * [AbstractAdapterView.OnCheckedItemsChangedListener] directly while collecting this flow.
 *
 * @return cold conflated flow of distinct checked stable item ID lists
 */
public fun AbstractAdapterView<*, *>.checkedItemIds(): Flow<List<Long>> =
    callbackFlow {
        ensureActive()
        val host = this@checkedItemIds
        val hub = acquireCheckedHub(host)
        hub.add(channel)
        val initial = host.checkedItemIds
        channel.trySend(if (initial.isEmpty()) emptyList() else initial.toList())
        awaitClose {
            releaseCheckedHub(host, hub, channel)
        }
    }.conflate()
        .flowOn(Dispatchers.Main.immediate)
        .distinctUntilChanged()

private fun acquireCheckedHub(host: AbstractAdapterView<*, *>): CheckedItemsHub {
    val existing = checkedItemHubs[host]
    if (existing != null) return existing
    val created = CheckedItemsHub()
    checkedItemHubs[host] = created
    host.setOnCheckedItemsChangedListener(created)
    return created
}

private fun releaseCheckedHub(
    host: AbstractAdapterView<*, *>,
    hub: CheckedItemsHub,
    channel: SendChannel<List<Long>>,
) {
    hub.remove(channel)
    if (hub.isEmpty() && checkedItemHubs[host] === hub) {
        checkedItemHubs.remove(host)
        host.setOnCheckedItemsChangedListener(null)
    }
}

private class CheckedItemsHub : AbstractAdapterView.OnCheckedItemsChangedListener {
    private val channels = ArrayList<SendChannel<List<Long>>>()

    fun add(channel: SendChannel<List<Long>>) {
        channels.add(channel)
    }

    fun remove(channel: SendChannel<List<Long>>) {
        channels.remove(channel)
    }

    fun isEmpty(): Boolean = channels.isEmpty()

    override fun onCheckedItemsChanged(host: AbstractAdapterView<*, *>) {
        val rawIds = host.checkedItemIds
        val snapshot = if (rawIds.isEmpty()) emptyList() else rawIds.toList()
        for (channel in channels.toList()) {
            channel.trySend(snapshot)
        }
    }
}
