// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.observers

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.internal.core.DwellCoordinator
import mobi.parchment.compose.lazy.internal.core.DwellRegistration
import mobi.parchment.compose.lazy.internal.core.DwellSample
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.testing.minimumAllocatedBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.startCoroutine

/** Isolate observer delivery while two measured layouts alternate without crossing a threshold. */
internal class LayoutObservationAllocationTest {
    private val layouts = arrayOf(playbackFrame(), playbackFrame(top = -8))

    @Test
    fun bothTrackersAllocateLessPerLayoutThanTwoSnapshotFlows() {
        val bare = measure(Observation.NONE)
        val before = measure(Observation.FLOW)
        val after = measure(Observation.SHARED_COORDINATOR)
        val report =
            "JVM bytes per layout with fixed membership: " +
                "bare=$bare, snapshotFlow=$before, sharedCoordinator=$after"
        println(report)
        assertTrue(report, after < before)
        // Delivery itself must not periodically allocate a new buffer while scrolling.
        assertTrue(report, after <= bare + 1.0)
    }

    private fun measure(observation: Observation): Double {
        val state = ParchmentState()
        state.applyMeasureResult(layouts.last(), 500, 0, null)
        Snapshot.sendApplyNotifications()
        // Register even in the bare arm so the same global snapshot advances on each frame.
        val publication = Snapshot.registerApplyObserver { _, _ -> }
        val queue = FrameQueue()
        val scope = CoroutineScope(queue)
        val playback = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 0L))
        val viewability = ParchmentViewabilityTracker()
        val eligible = ParchmentPlaybackEligibility { _, _ -> true }
        var events = 0
        val emit: (ParchmentViewabilityEvent) -> Unit = { events++ }
        val samplesPerLayout = if (observation == Observation.NONE) 0L else 1L
        val playbackSamples = Samples("playback")
        val viewabilitySamples = Samples("viewability")
        try {
            scope.startObservation(
                observation = observation,
                state = state,
                queue = queue,
                onPlayback = {
                    playback.evaluate(it, 0f, 1, 0L, eligible)
                    playbackSamples.record(it)
                },
                onViewability = {
                    viewability.evaluateLayoutInfo(it, 0L, emit)
                    viewabilitySamples.record(it)
                },
            )
            if (observation != Observation.NONE) {
                queue.drain()
                Snapshot.sendApplyNotifications()
                assertEquals(5, events)
            }
            // The initial layout and every subsequent measure must reach both observers exactly once.
            var expectedSamples = samplesPerLayout
            playbackSamples.verify(expectedSamples, layouts.last())
            viewabilitySamples.verify(expectedSamples, layouts.last())
            val frames = 2048
            val bytes =
                minimumAllocatedBytes(frames) { index ->
                    val frame = layouts[index and 1]
                    state.applyMeasureResult(frame, 500, 0, null)
                    Snapshot.sendApplyNotifications()
                    queue.drain()
                    expectedSamples += samplesPerLayout
                    playbackSamples.verify(expectedSamples, frame)
                    viewabilitySamples.verify(expectedSamples, frame)
                }
            if (observation != Observation.NONE) {
                assertEquals(5, events)
                assertEquals(10_002L, playback.activePlaybackKey)
            }
            return bytes.toDouble() / frames
        } finally {
            publication.dispose()
            scope.cancel()
            queue.drain()
        }
    }

    private fun CoroutineScope.startObservation(
        observation: Observation,
        state: ParchmentState,
        queue: FrameQueue,
        onPlayback: (ParchmentLayoutInfo) -> Unit,
        onViewability: (ParchmentLayoutInfo) -> Unit,
    ) {
        when (observation) {
            Observation.NONE -> Unit
            Observation.FLOW -> {
                startCollector { snapshotFlow { state.layoutInfo }.collect { onPlayback(state.layoutInfo) } }
                startCollector { snapshotFlow { state.layoutInfo }.collect { onViewability(state.layoutInfo) } }
            }
            Observation.SHARED_COORDINATOR -> {
                val coordinator = DwellCoordinator(state).also { it.testClock = { 0L } }
                startCollector { coordinator.runLoop() }
                queue.drain()
                DwellRegistration(coordinator, this, StartedLifecycle, testSample(onPlayback)).start()
                DwellRegistration(coordinator, this, StartedLifecycle, testSample(onViewability)).start()
            }
        }
    }

    private fun testSample(onLayout: (ParchmentLayoutInfo) -> Unit): DwellSample =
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

    // With assertions enabled, launch adds a debug coroutine ID and renames the thread
    // on every resume. Use the same dispatcher and Job in both arms without that probe.
    private fun CoroutineScope.startCollector(block: suspend () -> Unit) {
        val completion =
            Continuation<Unit>(coroutineContext) { result ->
                val failure = result.exceptionOrNull()
                if (failure != null && failure !is CancellationException) throw failure
            }
        block.startCoroutine(completion)
    }

    private class Samples(
        private val name: String,
    ) {
        private var total = 0L
        private var last: ParchmentLayoutInfo? = null

        fun record(layout: ParchmentLayoutInfo) {
            total++
            last = layout
        }

        fun verify(
            expected: Long,
            frame: ParchmentLayoutInfo,
        ) {
            assertEquals(name, expected, total)
            assertSame(name, if (expected == 0L) null else frame, last)
        }
    }

    private enum class Observation {
        NONE,
        FLOW,
        SHARED_COORDINATOR,
    }

    private object StartedLifecycle : Lifecycle() {
        override val currentState: State = State.STARTED

        override fun addObserver(observer: LifecycleObserver) = Unit

        override fun removeObserver(observer: LifecycleObserver) = Unit
    }

    /** Run every resumption on the thread measured by the probe. */
    private class FrameQueue : CoroutineDispatcher() {
        private val tasks = ArrayDeque<Runnable>()

        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) {
            tasks.addLast(block)
        }

        fun drain() {
            while (tasks.isNotEmpty()) tasks.removeFirst().run()
        }
    }
}
