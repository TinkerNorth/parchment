// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

/** Isolate observer delivery while two measured layouts alternate without crossing a threshold. */
internal class LayoutObservationAllocationTest {
    private val layouts = arrayOf(playbackFrame(), playbackFrame(top = -8))

    @Test
    fun bothTrackersAllocateLessPerLayoutThanTwoSnapshotFlows() {
        val bare = measure(Observation.NONE)
        val before = measure(Observation.FLOW)
        val after = measure(Observation.FIXED_INPUT)
        val report = "JVM bytes per layout with fixed membership: bare=$bare, snapshotFlow=$before, fixed input=$after"
        println(report)
        assertTrue(report, after < before)
    }

    private fun measure(observation: Observation): Double {
        val state = ParchmentState()
        state.applyMeasureResult(layouts.last(), 500, 0, null)
        Snapshot.sendApplyNotifications()
        val queue = FrameQueue()
        val scope = CoroutineScope(queue)
        val playback = ParchmentPlaybackFocusState(ParchmentPlaybackFocusConfig(dwellMillis = 0L))
        val viewability = ParchmentViewabilityTracker()
        val eligible = ParchmentPlaybackEligibility { _, _ -> true }
        var events = 0
        val emit: (ParchmentViewabilityEvent) -> Unit = { events++ }
        var playbackSamples = 0
        var viewabilitySamples = 0
        try {
            if (observation != Observation.NONE) {
                scope.launch {
                    observation.collect(state) {
                        playback.evaluate(it, 0f, 1, 0L, eligible)
                        playbackSamples++
                    }
                }
                scope.launch {
                    observation.collect(state) {
                        viewability.evaluateLayoutInfo(it, 0L, emit)
                        viewabilitySamples++
                    }
                }
                queue.drain()
                Snapshot.sendApplyNotifications()
                assertEquals(5, events)
            }
            val frames = 2048
            val bytes =
                minimumAllocatedBytes(frames) { index ->
                    val previous = playbackSamples
                    state.applyMeasureResult(layouts[index and 1], 500, 0, null)
                    Snapshot.sendApplyNotifications()
                    queue.drain()
                    if (observation != Observation.NONE) {
                        check(playbackSamples == previous + 1 && viewabilitySamples == playbackSamples)
                    }
                }
            if (observation != Observation.NONE) {
                assertEquals(5, events)
                assertEquals(10_002L, playback.activePlaybackKey)
            }
            return bytes.toDouble() / frames
        } finally {
            scope.cancel()
            queue.drain()
        }
    }

    private enum class Observation {
        NONE,
        FLOW,
        FIXED_INPUT,
        ;

        suspend fun collect(
            state: ParchmentState,
            sample: (ParchmentLayoutInfo) -> Unit,
        ) {
            when (this) {
                NONE -> error("No observers in the bare arm")
                FLOW -> snapshotFlow { state.layoutInfo }.collect { sample(state.layoutInfo) }
                FIXED_INPUT -> DwellLayouts(state).observe(sample)
            }
        }
    }

    /** Run every resumption, including the two collectors, on the thread measured by the probe. */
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
