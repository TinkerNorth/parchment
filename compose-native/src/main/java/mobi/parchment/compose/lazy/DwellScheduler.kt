// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mobi.parchment.compose.lazy.internal.core.Disposal
import java.util.concurrent.atomic.AtomicLong

internal const val NO_DEADLINE: Long = -1L

@Stable
internal fun interface DwellSample {
    fun evaluate(
        layout: ParchmentLayoutInfo,
        nowMillis: Long,
    ): Long
}

internal fun interface DwellWakeup {
    fun evaluate(nowMillis: Long): Long
}

/** One history per started tracker, confined to its collecting coroutine dispatcher. */
internal class DwellLayouts(
    state: ParchmentState,
) {
    private val layout = state.layoutState
    private var previous: ParchmentLayoutInfo? = null

    // A timer or focus change may sample B between two equal layouts A. Use the same
    // immutable value for both change detection and evaluation so the return to A is seen.
    fun sample(): ParchmentLayoutInfo = layout.value.also { previous = it }

    /** Register before sampling. Apply callbacks can run on any thread and only signal the collector. */
    suspend fun observe(onChange: (ParchmentLayoutInfo) -> Unit) {
        val pending = Channel<Unit>(1)
        val observer =
            Snapshot.registerApplyObserver { changes, _ ->
                if (layout in changes) pending.trySend(Unit)
            }
        try {
            while (currentCoroutineContext().isActive) {
                val last = previous
                val current = sample()
                if (current != last) onChange(current)
                pending.receive()
            }
        } finally {
            observer.dispose()
        }
    }
}

/** One timer per started tracker. Moving the deadline later never needs to interrupt its wait. */
internal class DwellScheduler {
    private val deadline = AtomicLong(NO_DEADLINE)
    private val changed = Channel<Unit>(Channel.CONFLATED)

    fun schedule(
        nowMillis: Long,
        delayMillis: Long,
    ) {
        val next = deadlineAt(nowMillis, delayMillis)
        val previous = deadline.getAndSet(next)
        if (next != NO_DEADLINE && (previous == NO_DEADLINE || next < previous)) {
            changed.trySend(Unit)
        }
    }

    suspend fun run(wakeup: DwellWakeup) {
        while (currentCoroutineContext().isActive) {
            val target = deadline.get()
            val now = SystemClock.uptimeMillis()
            when {
                target == NO_DEADLINE -> changed.receive()
                target > now -> withTimeoutOrNull(target - now) { changed.receive() }
                else -> deadline.compareAndSet(target, deadlineAt(now, wakeup.evaluate(now)))
            }
        }
    }

    private fun deadlineAt(
        now: Long,
        delay: Long,
    ): Long = if (delay == NO_DEADLINE) NO_DEADLINE else now + delay.coerceAtMost(Long.MAX_VALUE - now)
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
        var job: Job? = null

        fun stop() {
            job?.cancel()
            job = null
            onStop()
        }
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> job = scope.observeDwell(state, sample, extraInput)
                    Lifecycle.Event.ON_STOP -> stop()
                    else -> Unit
                }
            }
        lifecycle.addObserver(observer)
        Disposal {
            lifecycle.removeObserver(observer)
            stop()
        }
    }
}

private fun CoroutineScope.observeDwell(
    state: ParchmentState,
    sample: DwellSample,
    extraInput: (() -> Int)?,
): Job =
    launch {
        val scheduler = DwellScheduler()
        val layouts = DwellLayouts(state)

        fun update(layout: ParchmentLayoutInfo) {
            val now = SystemClock.uptimeMillis()
            scheduler.schedule(now, sample.evaluate(layout, now))
        }
        launch { scheduler.run { now -> sample.evaluate(layouts.sample(), now) } }
        if (extraInput != null) {
            launch(start = CoroutineStart.UNDISPATCHED) {
                snapshotFlow(extraInput).drop(1).collect { update(layouts.sample()) }
            }
        }
        layouts.observe { update(it) }
    }
