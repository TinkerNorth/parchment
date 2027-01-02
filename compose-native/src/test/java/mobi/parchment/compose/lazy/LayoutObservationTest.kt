// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotApplyResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.internal.core.DwellLayouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

internal class LayoutObservationTest {
    private val state = ParchmentState()
    private val layouts = DwellLayouts(state)
    private val first = playbackFrame()
    private val second = playbackFrame(top = -8)
    private val third = playbackFrame(top = -16)

    @Test
    fun changesDuringInitialAndLaterCallbacksAreObservedWithoutRecursion() {
        runBlocking {
            val received = mutableListOf<ParchmentLayoutInfo>()
            var inCallback = false
            val observer =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    layouts.observe {
                        assertFalse(inCallback)
                        inCallback = true
                        received.add(it)
                        when (received.size) {
                            1 -> publish(first)
                            3 -> publish(third)
                        }
                        inCallback = false
                    }
                }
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
            val observer =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    layouts.observe { current ->
                        if (received.isEmpty()) publish(first)
                        received.add(current)
                        if (received.size == 1) publish(second)
                    }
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
            val observer =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    layouts.observe { received.add(it) }
                }
            publish(first)
            received.add(layouts.sample())
            publish(second)
            yield()
            assertEquals(listOf(second, first, second), received)
            publish(third)
            received.add(layouts.sample())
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
            val observer =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    layouts.observe { received.add(it) }
                }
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
            val observer =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    layouts.observe { received.add(it) }
                }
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
            val observer =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    layouts.observe {
                        assertSame(collector, Thread.currentThread())
                        received.add(it)
                    }
                }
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
            val collector =
                launch(local.asContextElement("collector"), start = CoroutineStart.UNDISPATCHED) {
                    layouts.observe {
                        assertSame(owner, Thread.currentThread())
                        assertEquals("collector", local.get())
                        calls++
                        if (calls == 2) waiting.complete(Unit)
                    }
                }
            val burst = FutureTask { repeat(1_024) { layouts.invalidate() } }
            Thread(burst).start()
            burst.get(5, TimeUnit.SECONDS)
            assertEquals(1, calls)
            withTimeout(5_000L) {
                waiting.await()
                collector.cancelAndJoin()
            }
            layouts.invalidate()
            yield()
            assertEquals(2, calls)
        }
    }

    private fun publish(layout: ParchmentLayoutInfo) {
        state.applyMeasureResult(layout, 500, 0, null)
        Snapshot.sendApplyNotifications()
    }
}
