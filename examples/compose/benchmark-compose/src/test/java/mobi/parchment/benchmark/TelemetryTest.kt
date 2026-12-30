// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark

import mobi.parchment.benchmark.compose.TrialRequest
import mobi.parchment.benchmark.compose.Workload
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelemetryTest {
    private val trial = TrialRequest(Workload.CORE, "list", "A-1", 8, 1, true)
    private val collector = Phase14FrameCollector()

    @Test
    fun measurementUsesInclusiveWindowBoundariesAndNearestRanks() {
        frame(9, 99)
        frame(10, 16)
        frame(11, 88, firstDraw = true)
        frame(12, 55, deadline = 0)
        frame(13, 30, dropped = 3)
        frame(14, 99)
        val result = report()
        assertEquals(2, result.getInt("schemaVersion"))
        assertEquals("compose-native", result.getString("engine"))
        assertEquals("compose-native-core-10k", result.getString("scenario"))
        assertEquals("list", result.getString("arm"))
        assertEquals("A-1", result.getString("trialId"))
        assertEquals(8, result.getInt("block"))
        assertEquals(1, result.getInt("orderIndex"))
        assertTrue(result.getBoolean("warmup"))
        assertEquals(2, result.getInt("frameCount"))
        assertEquals(1, result.getInt("firstDrawFrames"))
        assertEquals(1, result.getInt("invalidFrameReports"))
        assertEquals(3, result.getInt("droppedFrames"))
        assertEquals(1, result.getInt("overrunCount"))
        assertEquals(16.0, result.getDouble("totalMsP50"), 0.0)
        assertEquals(30.0, result.getDouble("totalMsP99"), 0.0)
        assertEquals(32.5, result.getDouble("allocatedBytesPerFrame"), 0.0)
        assertFalse(result.getBoolean("scenarioValid"))
    }

    @Test
    fun emptyWindowsAndMissingCountersNeverProduceSuccessfulZeroes() {
        val result = report(null)
        assertFalse(result.getBoolean("scenarioValid"))
        for (key in listOf("allocatedBytes", "allocatedBytesPerFrame", "gpuMsP50", "totalMsP95")) {
            assertTrue(key, result.has(key) && result.isNull(key))
        }
    }

    @Test
    fun cleanFrameReportsCannotHideStructuralFailures() {
        frame(10, 17)
        assertTrue(report().getBoolean("scenarioValid"))
        val result = report(failure = "lost focus")
        assertFalse(result.getBoolean("scenarioValid"))
        assertEquals("lost focus", result.getString("validationDetail"))
    }

    @Test
    fun droppedReportsInvalidateOtherwiseUsableMeasurementsAndMissingGpuStaysNull() {
        frame(10, 14, dropped = 1)
        val result = report(null)
        assertFalse(result.getBoolean("scenarioValid"))
        assertEquals("Dropped frame reports", result.getString("validationDetail"))
        assertTrue(result.isNull("allocatedBytesPerFrame"))
        assertTrue(result.isNull("gpuMsP95"))
        assertEquals(0.0, result.getDouble("layoutMeasureMsP99"), 0.0)
    }

    @Test
    fun phaseIntervalsExcludeTheNextFrameAndEmptyTimingArraysAreNull() {
        frame(11, 15)
        frame(12, 18)
        frame(13, 75)
        val phases = JSONObject()
        collector.writeIntervalMetrics(phases, "settle", longArrayOf(11L), longArrayOf(13L), 1)
        assertEquals(2, phases.getInt("settleFrameCount"))
        assertEquals(18.0, phases.getDouble("settleTotalMsP95"), 0.0)
        assertEquals(JSONObject.NULL, durationMs(longArrayOf(), 0, 0.95))
        assertEquals(3.0, durationMs(longArrayOf(3_000_000, 1_000_000), 2, 0.95))
    }

    private fun report(
        allocated: Long? = 65L,
        failure: String? = null,
    ): JSONObject = telemetry(trial, collector, 10L..13L, allocated, failure)

    private fun frame(
        timestamp: Long,
        total: Long,
        deadline: Long = 16,
        dropped: Int = 0,
        firstDraw: Boolean = false,
    ) {
        collector.recordSample(
            timestamp,
            total * 1_000_000,
            deadline * 1_000_000,
            0,
            0,
            0,
            0,
            0,
            -1,
            0,
            dropped,
            firstDraw,
        )
    }
}
