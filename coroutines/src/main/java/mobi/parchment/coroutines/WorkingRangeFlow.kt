// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.view.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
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
 * When this view is already laid out without a pending layout pass, the current
 * [WorkingRangeSnapshot] is emitted immediately upon subscription. Before layout completes (or
 * while layout is pending), no synthetic [WorkingRangeSnapshot.EMPTY] snapshot is emitted upfront;
 * the first emission arrives once layout settles.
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
 * Events are buffered with [Channel.UNLIMITED] without conflation so ordered
 * [WorkingRangeEvent.ItemEntered] and [WorkingRangeEvent.ItemExited] transitions remain strictly
 * paired. Collectors should offload slow or blocking work to a background dispatcher rather than
 * suspending inside `collect` so queued events do not accumulate unboundedly during fast scrolls.
 *
 * Each collection owns an independent [mobi.parchment.widget.adapterview.WorkingRangeSubscription]
 * that is closed automatically when collection ends or is cancelled. Closing a subscription does
 * not emit synthetic [WorkingRangeEvent.ItemExited] events for active items, so callers should
 * release any started work in a `finally` block.
 *
 * @return cold un-conflated flow of [WorkingRangeEvent] notifications
 */
public fun AbstractAdapterView<*, *>.workingRangeEvents(): Flow<WorkingRangeEvent> =
    rawWorkingRangeEvents()
        .buffer(capacity = Channel.UNLIMITED)
        .flowOn(Dispatchers.Main.immediate)

/**
 * Emits ordered [WorkingRangeEvent] updates (snapshot changes, tier entries, and tier exits) for
 * each collector with bounded non-suspending channel buffering by wrapping
 * [AbstractAdapterView.observeWorkingRange] on the main looper.
 *
 * Pass a positive [capacity] and [BufferOverflow.DROP_OLDEST] (or [BufferOverflow.DROP_LATEST]) on
 * memory-constrained devices such as Android TV sticks so rapid D-pad repeat scrolling cannot grow
 * the event channel unboundedly while a slow collector catches up. Because native UI callbacks push
 * events synchronously via [SendChannel.trySend], [BufferOverflow.SUSPEND] is rejected fail-fast;
 * use the zero-argument [workingRangeEvents] overload for lossless unbounded buffering or
 * [workingRangeSnapshots] when only the latest working-range bounds are needed.
 *
 * Each collection owns an independent [mobi.parchment.widget.adapterview.WorkingRangeSubscription]
 * that is closed automatically when collection ends or is cancelled. Closing a subscription does
 * not emit synthetic [WorkingRangeEvent.ItemExited] events for active items, so callers should
 * release any started work in a `finally` block.
 *
 * @param capacity positive bounded buffer capacity forwarded to [kotlinx.coroutines.flow.buffer]
 * @param onBufferOverflow non-suspending overflow policy applied when [capacity] is exceeded,
 *   defaulting to [BufferOverflow.DROP_OLDEST]
 * @return cold flow of [WorkingRangeEvent] notifications buffered with [capacity] and
 *   [onBufferOverflow]
 */
public fun AbstractAdapterView<*, *>.workingRangeEvents(
    capacity: Int,
    onBufferOverflow: BufferOverflow = BufferOverflow.DROP_OLDEST,
): Flow<WorkingRangeEvent> {
    require(capacity > 0 && capacity != Channel.UNLIMITED) {
        "Bounded workingRangeEvents capacity must be positive and finite; " +
            "use 0-arg workingRangeEvents() for lossless buffering."
    }
    require(onBufferOverflow != BufferOverflow.SUSPEND) {
        "Bounded workingRangeEvents does not support BufferOverflow.SUSPEND; use DROP_OLDEST or DROP_LATEST."
    }
    return rawWorkingRangeEvents()
        .buffer(capacity = capacity, onBufferOverflow = onBufferOverflow)
        .flowOn(Dispatchers.Main.immediate)
}

private fun AbstractAdapterView<*, *>.rawWorkingRangeEvents(): Flow<WorkingRangeEvent> =
    callbackFlow {
        ensureActive()
        val subscription = observeWorkingRange(WorkingRangeEventEmitter(channel))
        awaitClose { subscription.close() }
    }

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
