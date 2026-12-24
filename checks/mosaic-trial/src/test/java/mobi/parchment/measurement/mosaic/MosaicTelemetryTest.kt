// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.os.Looper
import android.view.FrameMetrics
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.FrameMetricsBuilder
import org.robolectric.shadows.ShadowPausedLooper
import org.robolectric.shadows.ShadowWindow
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class MosaicTelemetryTest {
    @Test
    @LooperMode(LooperMode.Mode.PAUSED)
    fun listenerDrainsForExactly160MillisecondsAfterObservation() {
        val main = shadowOf(Looper.getMainLooper()) as ShadowPausedLooper
        val window = ShadowWindow.create(RuntimeEnvironment.getApplication())
        val trial = sample()
        val finishObservation = CompletableDeferred<Unit>()
        val scope = CoroutineScope(Dispatchers.Main.immediate)
        val result = scope.async { trial.capture(window) { finishObservation.await() } }
        try {
            main.idleFor(200, TimeUnit.MILLISECONDS)
            assertTrue(finishObservation.complete(Unit))
            main.idleFor(159, TimeUnit.MILLISECONDS)
            shadowOf(window).reportOnFrameMetricsAvailable(frame(51L))
            main.idleFor(1, TimeUnit.MILLISECONDS)
            shadowOf(window).reportOnFrameMetricsAvailable(frame(52L))
            assertEquals(listOf(51L), trial.rows().dropLast(1).map { it.getLong("vsyncNs") })
            main.awaitCapture(result)
            assertFalse(result.isCancelled)
        } finally {
            scope.cancel()
            main.awaitCapture(result)
        }
    }

    private fun ShadowPausedLooper.awaitCapture(job: Job) {
        // The real IO worker joins the listener thread and resumes on the paused queue.
        repeat(50) {
            if (job.isCompleted) return
            poll(100L)
            idle()
        }
        assertTrue("Timed out waiting for capture", job.isCompleted)
    }

    private fun frame(vsync: Long): FrameMetrics =
        FrameMetricsBuilder()
            .setMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP, vsync)
            .setMetric(FrameMetrics.VSYNC_TIMESTAMP, vsync)
            .setMetric(FrameMetrics.DRAW_DURATION, 5L)
            .setMetric(FrameMetrics.DEADLINE, 9L)
            .build()

    @Test
    fun adjustedVsyncIncludesLateStartAndRestoreTraversalButExcludesDrain() {
        val trial = sample()
        for (vsync in listOf(9L, 10L, 20L, 39L, 40L, 50L)) trial.record(vsync - 2L, vsync, 9L, 8L, 0)
        val rows = trial.rows()
        val frames = rows.dropLast(1)
        assertEquals(listOf(false, true, true, true, true, false), frames.map { it.getBoolean("inWindow") })
        assertEquals((0..5).toList(), frames.map { it.getInt("sequence") })
        assertEquals(8L, frames[1].getLong("intendedVsyncNs"))
        assertEquals(10L, frames[1].getLong("vsyncNs"))
        assertEquals(9L, frames[1].getLong("durationNs"))
        assertEquals(8L, frames[1].getLong("deadlineNs"))
        val summary = rows.last()
        assertEquals(4, summary.getInt("framesInWindow"))
        assertTrue(summary.getBoolean("frameDataComplete"))
        assertEquals(40L, summary.getJSONObject("markersNs").getLong("restore"))
        assertEquals(17L, summary.getLong("artBytesDelta"))
        assertEquals(128L, summary.getLong("pssAfterDrainKiB"))
    }

    @Test
    fun frameAtReturnCannotAlsoCoverTheMoveToReturn() {
        for ((renderer, setup, restore) in listOf(Triple("View", 6L, 14L), Triple("items", 3L, 16L))) {
            val markers =
                mapOf("start" to 10L, "jump" to 11L, "return" to 12L, "restore" to restore, "end" to restore + 1)
            for (intendedReturn in listOf(12L, 11L)) {
                val trial = MosaicTelemetry(renderer)
                for ((stop, time) in markers) trial.mark(stop, time)
                trial.record(setup, setup, 9, 8, 0)
                trial.record(setup + 1, 10, 9, 8, 0)
                trial.record(intendedReturn, 12, 9, 8, 0)
                val rows = trial.rows()
                val frames = rows.dropLast(1)
                assertEquals(3, frames.size)
                assertFrame(frames[0], setup, setup, false)
                assertFrame(frames[1], 10L, setup + 1, true)
                assertFrame(frames[2], 12L, intendedReturn, true)
                val summary = rows.last()
                val emitted = summary.getJSONObject("markersNs")
                for ((stop, time) in markers) assertEquals(time, emitted.getLong(stop))
                assertEquals(3, summary.getInt("retainedReports"))
                assertEquals(2, summary.getInt("framesInWindow"))
                assertFalse("$renderer, intended=$intendedReturn", summary.getBoolean("frameDataComplete"))
            }
        }
    }

    @Test
    fun postRestoreFrameCannotReplaceTheMissingRestoreMove() {
        val trial = sample()
        trial.record(10, 10, 1, 1, 0)
        trial.record(20, 20, 1, 1, 0)
        trial.record(39, 40, 1, 1, 0)
        val summary = trial.rows().last()
        assertEquals(3, summary.getInt("framesInWindow"))
        assertFalse(summary.getBoolean("frameDataComplete"))
    }

    @Test
    fun restoreCoincidingWithReturnOrEndKeepsOriginalMarkersAndFrames() {
        val times = listOf(9L, 10L, 20L, 30L, 50L)
        for (restore in listOf(30L, 50L)) {
            val trial = sample()
            trial.mark("restore", restore)
            for (time in times) trial.record(time - 2, time, 9, 8, 0)
            val rows = trial.rows()
            val frames = rows.dropLast(1)
            val membership = listOf(false, true, true, true, false)
            assertEquals(times.size, frames.size)
            for ((index, frame) in frames.withIndex()) {
                val adjusted = times[index]
                assertFrame(frame, adjusted, adjusted - 2, membership[index])
            }
            val summary = rows.last()
            val markers = summary.getJSONObject("markersNs")
            assertEquals(10L, markers.getLong("start"))
            assertEquals(20L, markers.getLong("jump"))
            assertEquals(30L, markers.getLong("return"))
            assertEquals(restore, markers.getLong("restore"))
            assertEquals(50L, markers.getLong("end"))
            assertEquals(times.size, summary.getInt("retainedReports"))
            assertEquals(3, summary.getInt("framesInWindow"))
            assertFalse(summary.getBoolean("frameDataComplete"))
        }
    }

    @Test
    fun truncationRetainsThePrefixAndCountsEvenInvalidLostReports() {
        val trial = sample(capacity = 3)
        trial.recordMoves()
        assertTrue(trial.rows().last().getBoolean("frameDataComplete"))
        trial.record(50, 50, 1, 1, 0)
        assertFalse(trial.rows().last().getBoolean("frameDataComplete"))
        trial.record(0, 60, -1, 0, 3)
        val rows = trial.rows()
        assertEquals(4, rows.size)
        val summary = rows.last()
        assertEquals(2, summary.getInt("overflowReports"))
        assertEquals(1, summary.getInt("invalidReports"))
        assertEquals(3L, summary.getLong("droppedReports"))
        assertFalse(summary.getBoolean("frameDataComplete"))
    }

    @Test
    fun dropsInvalidSamplesReorderedOrMissingMovesEachVetoCompleteness() {
        fun valid() = sample().apply { recordMoves() }

        val invalid = valid().apply { record(48, 49, -1, 0, 0) }
        val missing = sample()
        missing.record(10, 10, 1, 1, 0)
        missing.record(39, 39, 1, 1, 0)
        val cases =
            mapOf(
                "lost" to valid().apply { record(48, 49, 1, 1, 1) },
                "invalid" to invalid,
                "earlier than intended" to valid().apply { record(51, 49, 1, 1, 0) },
                "reordered" to valid().apply { record(25, 25, 1, 1, 0) },
                "missing return" to missing,
                "wrong markers" to valid().apply { mark("restore", 50) },
                "empty" to sample(),
            )
        for ((label, trial) in cases) {
            assertFalse(label, trial.rows().last().getBoolean("frameDataComplete"))
        }
        val frames = invalid.rows().dropLast(1)
        assertEquals(-1L, frames.last().getLong("durationNs"))
    }

    @Test
    fun unavailableOrRegressedMemoryCountersDoNotBecomeZero() {
        for (after in listOf(null, "malformed", "-1", "9")) {
            val summary = sample(after = after).rows(pss = 0).last()
            assertTrue(summary.has("artBytesDelta") && summary.isNull("artBytesDelta"))
            assertTrue(summary.has("pssAfterDrainKiB") && summary.isNull("pssAfterDrainKiB"))
        }
        assertEquals(9L, sample(after = "9").rows().last().getLong("artBytesAfter"))
        assertEquals(0L, sample(after = "10").rows().last().getLong("artBytesDelta"))
    }

    private fun sample(
        capacity: Int = 8,
        after: String? = "27",
    ) = MosaicTelemetry("items", capacity).apply {
        mark("start", 10, "10")
        mark("jump", 20)
        mark("return", 30)
        mark("restore", 40)
        mark("end", 50, after)
    }

    private fun MosaicTelemetry.recordMoves() {
        for (vsync in listOf(10L, 20L, 30L)) record(vsync, vsync, 1, 1, 0)
    }

    private fun MosaicTelemetry.rows(pss: Long = 128L): List<JSONObject> =
        buildList {
            emit(pss) { add(JSONObject(it)) }
        }
}

private fun assertFrame(
    frame: JSONObject,
    adjusted: Long,
    intended: Long,
    inWindow: Boolean,
) {
    assertEquals(adjusted, frame.getLong("vsyncNs"))
    assertEquals(intended, frame.getLong("intendedVsyncNs"))
    assertEquals(inWindow, frame.getBoolean("inWindow"))
}
