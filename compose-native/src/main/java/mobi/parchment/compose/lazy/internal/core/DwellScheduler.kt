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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.intercepted
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.resume

internal const val NO_DEADLINE: Long = -1L
private const val EVALUATING_DEADLINE: Long = -2L
private const val FLAG_DETACHED = 1
private const val FLAG_LAYOUT = 2
private const val FLAG_SCROLL = 4

internal fun ParchmentState.dwellCoordinator(): DwellCoordinator =
    sharedDwellCoordinator ?: DwellCoordinator(this).also { sharedDwellCoordinator = it }

private fun DwellCoordinator.currentTimeMillis(): Long = testClock?.invoke() ?: SystemClock.uptimeMillis()

internal fun dwellDeadlineAt(
    now: Long,
    delay: Long,
): Long = if (delay == NO_DEADLINE) NO_DEADLINE else now + delay.coerceAtMost(Long.MAX_VALUE - now)

@Stable
internal abstract class DwellSample(
    @JvmField val observesScroll: Boolean,
    @JvmField val extraState: Any?,
    @JvmField val invalidationState: Any?,
) {
    open fun attach(registration: DwellRegistration) = Unit

    abstract fun evaluate(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
        unchangedAtDeadline: Boolean,
        invalidationOnly: Boolean,
    ): Long

    abstract fun stop()
}

internal fun interface DwellWakeup {
    fun evaluate(nowMillis: Long): Long
}

/**
 * One collector, one pending signal. A channel cycles through segments during continuous
 * scrolling. Reuse the collector's continuation instead, with one cancellation hook for
 * the whole lifetime. Only the collector reads the state or calls the observer.
 */
internal class DwellSignal {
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

    fun consumePending() {
        synchronized(this) {
            pending = false
        }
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

/** Shared alarm scheduler. Moving the deadline later never needs to interrupt its wait. */
internal class DwellScheduler : Runnable {
    @JvmField internal val signal: DwellSignal = DwellSignal()
    private val deadline = AtomicLong(NO_DEADLINE)
    private val alarmDirty = AtomicBoolean(false)

    override fun run() {
        alarmDirty.set(true)
        signal.send()
    }

    fun schedule(
        nowMillis: Long,
        delayMillis: Long,
    ) {
        if (updateDeadline(dwellDeadlineAt(nowMillis, delayMillis))) {
            signal.send()
        }
    }

    internal fun updateDeadline(next: Long): Boolean {
        val previous = deadline.getAndSet(next)
        val earlier = next != previous && (previous == NO_DEADLINE || next < previous)
        if (earlier) alarmDirty.set(true)
        return earlier
    }

    internal fun clear(handler: Handler?) {
        deadline.set(NO_DEADLINE)
        alarmDirty.set(false)
        handler?.removeCallbacks(this)
    }

    internal fun syncAlarm(
        handler: Handler?,
        context: CoroutineContext,
        wakeup: DwellWakeup,
    ): Handler? {
        var resolved = handler
        if (alarmDirty.getAndSet(false)) {
            resolved?.removeCallbacks(this)
            val next = recheck(wakeup)
            if (next != NO_DEADLINE && context.isActive) {
                val activeHandler = resolved ?: Handler(Looper.getMainLooper())
                val message = Message.obtain(activeHandler, this)
                message.isAsynchronous = true
                check(activeHandler.sendMessageAtTime(message, next))
                resolved = activeHandler
            }
        }
        return resolved
    }

    suspend fun run(wakeup: DwellWakeup) {
        var handler: Handler? = null
        val context = currentCoroutineContext()
        // A child completes on parent cancellation even when the collector is suspended.
        val cancellation = Job(context[Job])
        cancellation.invokeOnCompletion {
            handler?.removeCallbacks(this)
            signal.send()
        }
        try {
            while (context.isActive && cancellation.isActive) {
                signal.await()
                if (!context.isActive) break
                handler = syncAlarm(handler, context, wakeup)
            }
        } finally {
            cancellation.complete()
            handler?.removeCallbacks(this)
        }
    }

    // A callback may replace even the currently firing deadline with the same timestamp.
    private fun recheck(wakeup: DwellWakeup): Long {
        val target = deadline.get()
        val now = SystemClock.uptimeMillis()
        if (target != NO_DEADLINE && target <= now && deadline.compareAndSet(target, EVALUATING_DEADLINE)) {
            val next = dwellDeadlineAt(now, wakeup.evaluate(now))
            deadline.compareAndSet(EVALUATING_DEADLINE, next)
        }
        return deadline.get()
    }
}

@Composable
internal fun DwellEffect(
    state: ParchmentState,
    sample: DwellSample,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    DisposableEffect(lifecycle, sample) {
        val registration = DwellRegistration(state.dwellCoordinator(), scope, lifecycle, sample)
        lifecycle.addObserver(registration)
        Disposal {
            lifecycle.removeObserver(registration)
            registration.stop(notifyCoordinator = true)
        }
    }
}

/** Per-tracker lifecycle binding attached to a state's shared [DwellCoordinator]. */
internal class DwellRegistration internal constructor(
    private val coordinator: DwellCoordinator,
    @JvmField internal val scope: CoroutineScope,
    private val lifecycle: Lifecycle,
    @JvmField internal val sample: DwellSample,
) : LifecycleEventObserver {
    @JvmField internal var active: Boolean = false

    @JvmField internal var needsInitialSample: Boolean = false

    @JvmField internal var extraDirty: Boolean = false

    @JvmField internal var invalidated: Boolean = false

    @JvmField internal var deadline: Long = NO_DEADLINE

    @JvmField internal var lastLayout: ParchmentLayoutInfo? = null

    private var dispatching = false
    private var restart = false

    override fun onStateChanged(
        source: LifecycleOwner,
        event: Lifecycle.Event,
    ) {
        if (event == Lifecycle.Event.ON_START) {
            start()
        } else if (event == Lifecycle.Event.ON_STOP) {
            stop(notifyCoordinator = true)
        }
    }

    fun invalidate() {
        coordinator.invalidateEntry(this)
    }

    // During inline ON_START, the registry can coalesce a stop in a callback
    // and a restart in its exit flush. Recheck the final state after dispatch.
    fun checkActive() {
        if (!active || !scope.isActive || coordinator.activeJob?.isActive != true) {
            stop(notifyCoordinator = true)
        } else if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            stop(notifyCoordinator = true)
            restart = true
        }
    }

    internal fun start() {
        if (dispatching) {
            restart = true
            return
        }
        if (active) return
        active = true
        needsInitialSample = true
        extraDirty = false
        invalidated = false
        deadline = NO_DEADLINE
        lastLayout = null
        sample.attach(this)
        coordinator.activate(this)
    }

    internal fun stop(notifyCoordinator: Boolean) {
        restart = false
        if (!active) return
        active = false
        needsInitialSample = false
        extraDirty = false
        invalidated = false
        deadline = NO_DEADLINE
        lastLayout = null
        if (notifyCoordinator) coordinator.deactivate(this)
        if (dispatching) sample.stop() else dispatch { sample.stop() }
    }

    internal fun evaluateIfNeeded(
        current: ParchmentLayoutInfo,
        eventFlags: Int,
        nowMillis: Long,
    ): Long {
        val extra: Boolean
        val invalidated: Boolean
        synchronized(coordinator) {
            extra = extraDirty
            invalidated = this.invalidated
            extraDirty = false
            this.invalidated = false
        }
        val initial = needsInitialSample
        needsInitialSample = false
        val detachedEvent = (eventFlags and FLAG_DETACHED) != 0
        val needsScroll = (eventFlags and FLAG_SCROLL) != 0 && sample.observesScroll
        val directTrigger = initial || extra || needsScroll
        val invalidationTrigger = detachedEvent || invalidated
        val layoutDiffered = current != lastLayout
        val layoutTrigger = (eventFlags and FLAG_LAYOUT) != 0 && layoutDiffered
        var now = nowMillis
        if (directTrigger || invalidationTrigger || layoutTrigger) {
            if (now == NO_DEADLINE) now = coordinator.currentTimeMillis()
            val invalidationOnly = !directTrigger && invalidationTrigger && !layoutDiffered
            deadline = evaluate(current, now, unchangedAtDeadline = false, invalidationOnly)
        }
        return now
    }

    internal fun evaluate(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
        unchangedAtDeadline: Boolean,
        invalidationOnly: Boolean,
    ): Long =
        dispatch {
            evaluateBody(layout, nowMillis, unchangedAtDeadline, invalidationOnly)
        }

    private fun evaluateBody(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
        unchangedAtDeadline: Boolean,
        invalidationOnly: Boolean,
    ): Long {
        if (!active) return NO_DEADLINE
        lastLayout = layout
        return try {
            val delay = sample.evaluate(layout, nowMillis, unchangedAtDeadline, invalidationOnly)
            if (!active) NO_DEADLINE else dwellDeadlineAt(nowMillis, delay)
        } catch (cancelled: CancellationException) {
            if (active) throw cancelled
            NO_DEADLINE
        }
    }

    private inline fun <T> dispatch(block: () -> T): T {
        dispatching = true
        try {
            return block()
        } finally {
            dispatching = false
            if (restart) {
                restart = false
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) start()
            }
        }
    }
}

/**
 * Single apply observer, signal, collector coroutine, and alarm scheduler shared by all dwell
 * trackers attached to the same [ParchmentState]. All attached samples run back-to-back in the
 * same coroutine turn so their snapshot writes coalesce into a single apply batch.
 */
internal class DwellCoordinator(
    state: ParchmentState,
) : DwellWakeup,
    (Set<Any>, Snapshot) -> Unit {
    private val layout = state.layoutState
    private val detached = state.layoutDetached
    private val scrolling = state.scrollMutations.inProgressState
    private val scheduler = DwellScheduler()
    private val entries = ArrayList<DwellRegistration>(2)
    private val activeSnapshot = ArrayList<DwellRegistration>(2)

    @Volatile
    internal var activeJob: Job? = null
        private set

    private var scrollObserverCount = 0
    private var detachedChanged = false
    private var layoutChanged = false
    private var scrollChanged = false

    @JvmField internal var testClock: (() -> Long)? = null

    internal fun activate(entry: DwellRegistration) {
        val shouldLaunch: Boolean
        synchronized(this) {
            if (entry !in entries) {
                entries.add(entry)
                if (entry.sample.observesScroll) scrollObserverCount++
            }
            shouldLaunch = activeJob == null
        }
        if (shouldLaunch) {
            startLoop(entry.scope)
        } else {
            scheduler.signal.send()
        }
    }

    internal fun deactivate(entry: DwellRegistration) {
        var cancelJob: Job? = null
        synchronized(this) {
            if (entries.remove(entry) && entry.sample.observesScroll) {
                scrollObserverCount--
            }
            if (entries.isEmpty()) {
                cancelJob = activeJob
                activeJob = null
            }
        }
        cancelJob?.cancel()
    }

    internal fun invalidateEntry(entry: DwellRegistration) {
        val shouldWake =
            synchronized(this) {
                val present = entry.active && entry in entries
                if (present) entry.invalidated = true
                present
            }
        if (shouldWake) scheduler.signal.send()
    }

    private fun startLoop(scope: CoroutineScope) {
        val next = scope.launch(start = CoroutineStart.LAZY) { runLoop() }
        synchronized(this) {
            if (activeJob != null || entries.isEmpty()) {
                next.cancel()
                return
            }
            activeJob = next
        }
        next.start()
    }

    internal suspend fun runLoop() {
        val context = currentCoroutineContext()
        val currentJob = context[Job]
        synchronized(this) {
            if (activeJob == null) activeJob = currentJob
        }
        var handler: Handler? = null
        // A child completes on parent cancellation even when the collector is suspended.
        val cancellation = Job(currentJob)
        cancellation.invokeOnCompletion {
            scheduler.clear(handler)
            scheduler.signal.send()
        }
        val observer = Snapshot.registerApplyObserver(this)
        try {
            while (context.isActive && cancellation.isActive) {
                scheduler.signal.consumePending()
                val earliest = drainTurn(context)
                if (!context.isActive) break
                scheduler.updateDeadline(earliest)
                handler = scheduler.syncAlarm(handler, context, this)
                scheduler.signal.await()
            }
        } finally {
            cancellation.complete()
            observer.dispose()
            scheduler.clear(handler)
            onLoopExit(currentJob)
        }
    }

    override fun invoke(
        changes: Set<Any>,
        snapshot: Snapshot,
    ) {
        val wake =
            synchronized(this) {
                var dirty = false
                if (detached in changes) {
                    detachedChanged = true
                    dirty = true
                } else if (layout in changes) {
                    layoutChanged = true
                    dirty = true
                }
                if (scrollObserverCount > 0 && scrolling in changes) {
                    scrollChanged = true
                    dirty = true
                }
                for (i in 0 until entries.size) {
                    val entry = entries[i]
                    val extra = entry.sample.extraState
                    if (extra != null && extra in changes) {
                        entry.extraDirty = true
                        dirty = true
                    }
                    val inv = entry.sample.invalidationState
                    if (inv != null && inv in changes) {
                        entry.invalidated = true
                        dirty = true
                    }
                }
                dirty
            }
        if (wake) scheduler.signal.send()
    }

    private fun drainTurn(context: CoroutineContext): Long {
        val current = if (detached.value) ParchmentLayoutInfo.Empty else layout.value
        val eventFlags =
            synchronized(this) {
                val bits =
                    (if (detachedChanged) FLAG_DETACHED else 0) or
                        (if (layoutChanged) FLAG_LAYOUT else 0) or
                        (if (scrollChanged) FLAG_SCROLL else 0)
                detachedChanged = false
                layoutChanged = false
                scrollChanged = false
                activeSnapshot.clear()
                for (i in 0 until entries.size) activeSnapshot.add(entries[i])
                bits
            }
        var now = NO_DEADLINE
        var index = 0
        while (index < activeSnapshot.size && context.isActive) {
            val entry = activeSnapshot[index++]
            if (entry.active) {
                now = entry.evaluateIfNeeded(current, eventFlags, now)
            }
        }
        activeSnapshot.clear()
        return earliestDeadline()
    }

    override fun evaluate(nowMillis: Long): Long {
        val current = if (detached.value) ParchmentLayoutInfo.Empty else layout.value
        synchronized(this) {
            activeSnapshot.clear()
            for (i in 0 until entries.size) activeSnapshot.add(entries[i])
        }
        for (i in 0 until activeSnapshot.size) {
            val entry = activeSnapshot[i]
            if (!entry.active) continue
            val due = entry.deadline != NO_DEADLINE && entry.deadline <= nowMillis
            if (due) {
                val unchanged = current == entry.lastLayout
                entry.deadline =
                    entry.evaluate(current, nowMillis, unchangedAtDeadline = unchanged, invalidationOnly = false)
            }
        }
        activeSnapshot.clear()
        val earliest = earliestDeadline()
        return if (earliest == NO_DEADLINE) NO_DEADLINE else (earliest - nowMillis).coerceAtLeast(0L)
    }

    private fun earliestDeadline(): Long {
        var earliest = NO_DEADLINE
        synchronized(this) {
            for (i in 0 until entries.size) {
                val target = entries[i].deadline
                if (target != NO_DEADLINE && (earliest == NO_DEADLINE || target < earliest)) {
                    earliest = target
                }
            }
        }
        return earliest
    }

    private fun onLoopExit(exitingJob: Job?) {
        var nextHost: CoroutineScope? = null
        var stopped: ArrayList<DwellRegistration>? = null
        synchronized(this) {
            if (activeJob !== exitingJob) return
            activeJob = null
            var i = entries.size - 1
            while (i >= 0) {
                val entry = entries[i]
                if (!entry.scope.isActive) {
                    entries.removeAt(i)
                    if (entry.sample.observesScroll) scrollObserverCount--
                    val list = stopped ?: ArrayList<DwellRegistration>(2).also { stopped = it }
                    list.add(entry)
                } else if (nextHost == null) {
                    nextHost = entry.scope
                }
                i--
            }
        }
        stopped?.let { list ->
            for (i in 0 until list.size) {
                list[i].stop(notifyCoordinator = false)
            }
        }
        val survivor = nextHost
        if (survivor != null && activeJob == null) {
            startLoop(survivor)
        }
    }
}
