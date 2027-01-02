// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotApplyResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.DwellCoordinator
import mobi.parchment.compose.lazy.internal.core.DwellRegistration
import mobi.parchment.compose.lazy.internal.core.DwellSample
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

internal class LayoutObservationTest {
    private val state = ParchmentState()
    private val coordinator = DwellCoordinator(state).also { it.testClock = { 0L } }
    private val first = playbackFrame()
    private val second = playbackFrame(top = -8)
    private val third = playbackFrame(top = -16)

    private fun CoroutineScope.observe(
        context: CoroutineContext = EmptyCoroutineContext,
        onLayout: (ParchmentLayoutInfo) -> Unit,
    ): Pair<Job, DwellRegistration> {
        val sample =
            object : DwellSample(observesScroll = false, extraState = null, invalidationState = null) {
                override fun evaluate(
                    layout: ParchmentLayoutInfo,
                    nowMillis: Long,
                    unchangedAtDeadline: Boolean,
                    invalidationOnly: Boolean,
                ): Long {
                    onLayout(layout)
                    return NO_DEADLINE
                }

                override fun stop() = Unit
            }
        val observer = launch(context, start = CoroutineStart.UNDISPATCHED) { coordinator.runLoop() }
        val registration = DwellRegistration(coordinator, CoroutineScope(observer), StartedLifecycle, sample)
        registration.start()
        return observer to registration
    }

    @Test
    fun changesDuringInitialAndLaterCallbacksAreObservedWithoutRecursion() {
        runBlocking {
            val received = mutableListOf<ParchmentLayoutInfo>()
            var inCallback = false
            val (observer, _) =
                observe {
                    assertFalse(inCallback)
                    inCallback = true
                    received.add(it)
                    when (received.size) {
                        1 -> publish(first)
                        3 -> publish(third)
                    }
                    inCallback = false
                }
            yield()
            assertEquals(listOf(ParchmentLayoutInfo.Empty, first), received)
            publish(second)
            yield()
            assertEquals(listOf(ParchmentLayoutInfo.Empty, first, second, third), received)
            observer.cancelAndJoin()
        }
    }

    @Test
    fun callbackUsesTheRecordedLayoutEvenWhenAnotherValueIsPublishedBeforeEvaluation() {
        runBlocking {
            publish(second)
            val received = mutableListOf<ParchmentLayoutInfo>()
            val (observer, _) =
                observe { current ->
                    if (received.isEmpty()) publish(first)
                    received.add(current)
                    if (received.size == 1) publish(second)
                }
            yield()
            assertEquals(listOf(second), received)
            assertSame(state.layoutInfo, received.last())
            observer.cancelAndJoin()
        }
    }

    @Test
    fun interveningTimerSampleMakesTheReturnToAnEqualLayoutObservable() {
        runBlocking {
            publish(second)
            val received = mutableListOf<ParchmentLayoutInfo>()
            val (observer, registration) = observe { received.add(it) }
            yield()
            publish(first)
            registration.deadline = 0L
            coordinator.evaluate(0L)
            publish(second)
            yield()
            assertEquals(listOf(second, first, second), received)
            publish(third)
            registration.deadline = 0L
            coordinator.evaluate(0L)
            yield()
            assertEquals(listOf(second, first, second, third), received)
            observer.cancelAndJoin()
        }
    }

    @Test
    fun equalLayoutsAndIntermediateValuesAreSuppressedAcrossApplyNotifications() {
        runBlocking {
            publish(first)
            val received = mutableListOf<ParchmentLayoutInfo>()
            val (observer, _) = observe { received.add(it) }
            yield()
            state.candidateOverscanPx = 20
            Snapshot.sendApplyNotifications()
            publish(second)
            publish(playbackFrame())
            yield()
            assertEquals(listOf(first), received)
            publish(second)
            publish(third)
            yield()
            assertEquals(listOf(first, third), received)
            observer.cancelAndJoin()
        }
    }

    @Test
    fun abandonedAndConflictingSnapshotsNeverReachTheObserver() {
        runBlocking {
            publish(first)
            val received = mutableListOf<ParchmentLayoutInfo>()
            val (observer, _) = observe { received.add(it) }
            yield()
            val abandoned = Snapshot.takeMutableSnapshot()
            try {
                abandoned.enter { state.applyMeasureResult(second, 500, 0, null) }
            } finally {
                abandoned.dispose()
            }
            yield()
            assertEquals(listOf(first), received)
            val stale = Snapshot.takeMutableSnapshot()
            try {
                stale.enter { state.applyMeasureResult(second, 500, 0, null) }
                Snapshot.withMutableSnapshot { state.applyMeasureResult(third, 500, 0, null) }
                assertTrue(stale.apply() is SnapshotApplyResult.Failure)
            } finally {
                stale.dispose()
            }
            yield()
            assertEquals(listOf(first, third), received)
            observer.cancelAndJoin()
        }
    }

    @Test
    fun backgroundApplyResumesOnlyTheCollectorAndCancellationDropsPendingWork() {
        runBlocking {
            val collector = Thread.currentThread()
            val received = mutableListOf<ParchmentLayoutInfo>()
            val (observer, _) =
                observe {
                    assertSame(collector, Thread.currentThread())
                    received.add(it)
                }
            yield()
            val apply = FutureTask { Snapshot.withMutableSnapshot { state.applyMeasureResult(first, 500, 0, null) } }
            Thread(apply).start()
            apply.get(5, TimeUnit.SECONDS)
            assertEquals(listOf(ParchmentLayoutInfo.Empty), received)
            yield()
            assertEquals(listOf(ParchmentLayoutInfo.Empty, first), received)
            publish(second)
            observer.cancelAndJoin()
            publish(third)
            yield()
            assertEquals(listOf(ParchmentLayoutInfo.Empty, first), received)
        }
    }

    @Test
    fun backgroundInvalidationsResumeOnTheCollectorWithItsContextAndCancelWhenIdle() {
        runBlocking {
            val owner = Thread.currentThread()
            val local = ThreadLocal<String>()
            val waiting = CompletableDeferred<Unit>()
            var calls = 0
            val (collector, registration) =
                observe(local.asContextElement("collector")) {
                    assertSame(owner, Thread.currentThread())
                    assertEquals("collector", local.get())
                    calls++
                    if (calls == 2) waiting.complete(Unit)
                }
            yield()
            val burst = FutureTask { repeat(1_024) { registration.invalidate() } }
            Thread(burst).start()
            burst.get(5, TimeUnit.SECONDS)
            assertEquals(1, calls)
            withTimeout(5_000L) {
                waiting.await()
                collector.cancelAndJoin()
            }
            registration.invalidate()
            yield()
            assertEquals(2, calls)
        }
    }

    private fun publish(layout: ParchmentLayoutInfo) {
        state.applyMeasureResult(layout, 500, 0, null)
        Snapshot.sendApplyNotifications()
    }

    private object StartedLifecycle : Lifecycle() {
        override val currentState: State = State.STARTED

        override fun addObserver(observer: LifecycleObserver) = Unit

        override fun removeObserver(observer: LifecycleObserver) = Unit
    }
}
