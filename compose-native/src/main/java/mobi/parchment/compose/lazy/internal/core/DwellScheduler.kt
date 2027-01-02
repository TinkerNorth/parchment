// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.intercepted
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.resume

internal const val NO_DEADLINE: Long = -1L

@Stable
internal fun interface DwellSample {
    fun evaluate(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
    ): Long

    fun attach(
        layouts: DwellLayouts,
        checkActive: () -> Unit,
    ) = Unit
}

internal fun interface DwellWakeup {
    fun evaluate(nowMillis: Long): Long
}

/**
 * One collector, one pending signal. A channel cycles through segments during continuous
 * scrolling. Reuse the collector's continuation instead, with one cancellation hook for
 * the whole lifetime. Only the collector reads the state or calls the observer.
 */
private class DwellSignal {
    private var waiter: Continuation<Unit>? = null
    private var pending = false

    fun send() {
        val receiver =
            synchronized(this) {
                val current = waiter
                waiter = null
                pending = current == null
                current
            }
        // May resume inline. Never run the observer under our lock.
        receiver?.resume(Unit)
    }

    suspend fun await(): Unit =
        suspendCoroutineUninterceptedOrReturn { continuation ->
            val receiver = continuation.intercepted()
            synchronized(this) {
                if (pending) {
                    pending = false
                    Unit
                } else {
                    waiter = receiver
                    COROUTINE_SUSPENDED
                }
            }
        }
}

/** One history per started tracker, confined to its collecting coroutine dispatcher. */
internal class DwellLayouts(
    state: ParchmentState,
) {
    private val layout = state.layoutState
    private val detached = state.layoutDetached
    private val pending = DwellSignal()
    private val invalidated = AtomicBoolean(false)
    private var previous: ParchmentLayoutInfo? = null

    var unchangedAtDeadline: Boolean = false
        private set

    var invalidationOnly: Boolean = false
        private set

    // A timer or focus change may sample B between two equal layouts A. Use the same
    // immutable value for both change detection and evaluation so the return to A is seen.
    fun sample(): ParchmentLayoutInfo = sample(force = false)

    fun sampleAtDeadline(): ParchmentLayoutInfo = sample(force = false, deadline = true)

    private fun sample(
        force: Boolean,
        deadline: Boolean = false,
    ): ParchmentLayoutInfo {
        val current = if (detached.value) ParchmentLayoutInfo.Empty else layout.value
        unchangedAtDeadline = deadline && current == previous
        invalidationOnly = force && current == previous
        previous = current
        return current
    }

    fun invalidate() {
        invalidated.set(true)
        pending.send()
    }

    /** Register before sampling. Apply callbacks can run on any thread and only signal the collector. */
    suspend fun observe(onChange: (ParchmentLayoutInfo) -> Unit) {
        val context = currentCoroutineContext()
        // A child completes on parent cancellation even when the collector is suspended.
        val cancellation = Job(context[Job])
        cancellation.invokeOnCompletion { pending.send() }
        val observer =
            Snapshot.registerApplyObserver { changes, _ ->
                // A detach and equal remeasure can arrive together. Refresh provider reads
                // even when no empty interval was sampled between the two matching windows.
                if (detached in changes) {
                    invalidate()
                } else if (layout in changes) {
                    pending.send()
                }
            }
        try {
            while (context.isActive && cancellation.isActive) {
                val force = invalidated.getAndSet(false)
                val last = previous
                val current = sample(force)
                if (force || current != last) onChange(current)
                pending.await()
            }
        } finally {
            cancellation.complete()
            observer.dispose()
        }
    }
}

/** One timer per started tracker. Moving the deadline later never needs to interrupt its wait. */
internal class DwellScheduler {
    private val deadline = AtomicLong(NO_DEADLINE)
    private val changed = Channel<Unit>(1)
    private val alarm = Runnable { changed.trySend(Unit) }

    fun schedule(
        nowMillis: Long,
        delayMillis: Long,
    ) {
        val next = deadlineAt(nowMillis, delayMillis)
        val previous = deadline.getAndSet(next)
        if (next != previous && (previous == NO_DEADLINE || next < previous)) {
            changed.trySend(Unit)
        }
    }

    suspend fun run(wakeup: DwellWakeup) {
        val handler = Handler(Looper.getMainLooper())
        val context = currentCoroutineContext()
        try {
            while (context.isActive) {
                changed.receive()
                handler.removeCallbacks(alarm)
                val next = recheck(wakeup)
                if (next != NO_DEADLINE && context.isActive) {
                    val message = Message.obtain(handler, alarm)
                    message.isAsynchronous = true
                    check(handler.sendMessageAtTime(message, next))
                }
            }
        } finally {
            handler.removeCallbacks(alarm)
        }
    }

    // A callback may replace even the currently firing deadline with the same timestamp.
    private fun recheck(wakeup: DwellWakeup): Long {
        val target = deadline.get()
        val now = SystemClock.uptimeMillis()
        if (target != NO_DEADLINE && target <= now && deadline.compareAndSet(target, EVALUATING)) {
            val next = deadlineAt(now, wakeup.evaluate(now))
            deadline.compareAndSet(EVALUATING, next)
        }
        return deadline.get()
    }

    private fun deadlineAt(
        now: Long,
        delay: Long,
    ): Long = if (delay == NO_DEADLINE) NO_DEADLINE else now + delay.coerceAtMost(Long.MAX_VALUE - now)

    private companion object {
        const val EVALUATING = -2L
    }
}

@Composable
internal fun DwellEffect(
    state: ParchmentState,
    sample: DwellSample,
    extraInput: (() -> Int)? = null,
    onStop: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    DisposableEffect(lifecycle, sample) {
        val observer = DwellBinding(scope, lifecycle, state, sample, extraInput, onStop)
        lifecycle.addObserver(observer)
        Disposal {
            lifecycle.removeObserver(observer)
            observer.stop()
        }
    }
}

/** Stop invalidates the current job immediately. A nested restart waits for callbacks to return. */
private class DwellBinding(
    private val scope: CoroutineScope,
    private val lifecycle: Lifecycle,
    private val state: ParchmentState,
    private val sample: DwellSample,
    private val extraInput: (() -> Int)?,
    private val onStop: () -> Unit,
) : LifecycleEventObserver {
    private var job: Job? = null
    private var dispatching = false
    private var restart = false
    private val started: Boolean
        get() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    override fun onStateChanged(
        source: LifecycleOwner,
        event: Lifecycle.Event,
    ) {
        when (event) {
            Lifecycle.Event.ON_START -> start()
            Lifecycle.Event.ON_STOP -> stop()
            else -> Unit
        }
    }

    private fun start() {
        if (dispatching) {
            restart = true
            return
        }
        val next = scope.launch(start = CoroutineStart.LAZY) { observeDwell() }
        job = next
        next.start()
    }

    fun stop() {
        restart = false
        val previous = job ?: return
        job = null
        previous.cancel()
        if (dispatching) onStop() else dispatch(onStop)
    }

    // During inline ON_START, the registry can coalesce a stop in a callback
    // and a restart in its exit flush. Recheck the final state after dispatch.
    private fun checkActive() {
        if (job?.isActive != true) {
            stop()
        } else if (!started) {
            stop()
            restart = true
        }
    }

    private fun evaluate(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
    ): Long =
        dispatch {
            val next = sample.evaluate(layout, nowMillis)
            if (job == null) NO_DEADLINE else next
        }

    private inline fun <T> dispatch(block: () -> T): T {
        dispatching = true
        try {
            return block()
        } finally {
            dispatching = false
            if (restart) {
                restart = false
                if (started) start()
            }
        }
    }

    private suspend fun CoroutineScope.observeDwell() {
        val scheduler = DwellScheduler()
        val layouts = DwellLayouts(state)

        fun update(layout: ParchmentLayoutInfo) {
            val now = SystemClock.uptimeMillis()
            scheduler.schedule(now, evaluate(layout, now))
        }
        try {
            sample.attach(layouts, ::checkActive)
            launch { scheduler.run { now -> evaluate(layouts.sampleAtDeadline(), now) } }
            if (extraInput != null) {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    snapshotFlow(extraInput).drop(1).collect { update(layouts.sample()) }
                }
            }
            layouts.observe { update(it) }
        } finally {
            if (job === coroutineContext[Job]) stop()
        }
    }
}
