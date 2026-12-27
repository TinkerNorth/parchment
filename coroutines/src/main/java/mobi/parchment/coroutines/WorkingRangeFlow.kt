// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnWorkingRangeListener
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot
import mobi.parchment.widget.adapterview.WorkingRangeTier

/**
 * Emits the latest distinct [WorkingRangeSnapshot] for each collector by wrapping
 * [AbstractAdapterView.observeWorkingRange] on the main looper.
 *
 * Each collection owns an independent [mobi.parchment.widget.adapterview.WorkingRangeSubscription]
 * that is closed automatically when collection ends or is cancelled. Slow collectors may skip
 * intermediate snapshots.
 *
 * @return cold conflated flow of distinct [WorkingRangeSnapshot] updates
 */
public fun AbstractAdapterView<*, *>.workingRangeSnapshots(): Flow<WorkingRangeSnapshot> =
    callbackFlow {
        ensureActive()
        val subscription = observeWorkingRange(WorkingRangeSnapshotEmitter(channel))
        awaitClose { subscription.close() }
    }.conflate()
        .flowOn(Dispatchers.Main.immediate)
        .distinctUntilChanged()

/**
 * Emits ordered [WorkingRangeEvent] updates (snapshot changes, tier entries, and tier exits) for
 * each collector by wrapping [AbstractAdapterView.observeWorkingRange] on the main looper.
 *
 * Events are buffered without conflation so item enter and exit transitions remain paired. Each
 * collection owns an independent [mobi.parchment.widget.adapterview.WorkingRangeSubscription] that
 * is closed automatically when collection ends or is cancelled.
 *
 * @return cold un-conflated flow of [WorkingRangeEvent] notifications
 */
public fun AbstractAdapterView<*, *>.workingRangeEvents(): Flow<WorkingRangeEvent> =
    callbackFlow {
        ensureActive()
        val subscription = observeWorkingRange(WorkingRangeEventEmitter(channel))
        awaitClose { subscription.close() }
    }.buffer(Channel.UNLIMITED)
        .flowOn(Dispatchers.Main.immediate)

private class WorkingRangeSnapshotEmitter(
    private val snapshots: SendChannel<WorkingRangeSnapshot>,
) : OnWorkingRangeListener {
    override fun onWorkingRangeChanged(
        view: View,
        snapshot: WorkingRangeSnapshot,
    ) {
        snapshots.trySend(snapshot)
    }
}

private class WorkingRangeEventEmitter(
    private val events: SendChannel<WorkingRangeEvent>,
) : OnWorkingRangeListener {
    override fun onWorkingRangeChanged(
        view: View,
        snapshot: WorkingRangeSnapshot,
    ) {
        events.trySend(WorkingRangeEvent.SnapshotChanged(snapshot))
    }

    override fun onItemEnteredRange(
        position: Int,
        tier: WorkingRangeTier,
    ) {
        events.trySend(WorkingRangeEvent.ItemEntered(position, tier))
    }

    override fun onItemExitedRange(
        position: Int,
        tier: WorkingRangeTier,
    ) {
        events.trySend(WorkingRangeEvent.ItemExited(position, tier))
    }
}
