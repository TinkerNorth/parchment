// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.content.Intent
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.os.Process
import android.view.FrameMetrics
import android.view.ViewGroup
import androidx.core.graphics.createBitmap
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.FrameMetricsBuilder
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowPausedLooper
import org.robolectric.shadows.ShadowProcess
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
internal class MosaicTrialActivityTest {
    private val previousPause = ShadowChoreographer.isPaused()
    private val previousDelay = ShadowChoreographer.getFrameDelay()

    @Before
    fun pauseFrames() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    @After
    fun restoreFrames() {
        ShadowChoreographer.setFrameDelay(previousDelay)
        ShadowChoreographer.setPaused(previousPause)
    }

    @Test
    fun eachRendererReportsOnlyTheFourDrawnStops() {
        for (renderer in listOf("View", "AndroidView", "groups", "items")) {
            ShadowLog.clear()
            launch(renderer).use { controller ->
                val activity = controller.setup().get()
                drawFrames(activity)
                val records = ShadowLog.getLogsForTag("MosaicTrial").map { JSONObject(it.msg) }
                val stops = listOf("start", "jump", "return", "restore")
                assertEquals(renderer, stops, records.map { it.getString("stop") })
                records.forEachIndexed { index, record ->
                    val clipped = index % 2 != 0
                    assertEquals(renderer, record.getString("renderer"))
                    assertEquals(if (clipped) 4_295_031_333L else 4_294_967_296L, record.getLong("id"))
                    val bounds = if (clipped) "[0,-13,96,83]" else "[0,0,96,96]"
                    assertEquals(bounds, record.getJSONArray("boundsPx").toString())
                    assertTrue(record.getInt("placements") > 0 && record.getInt("draws") > 0)
                    println(record)
                }
                assertTrue(activity.isFinishing)
                assertTrue(ShadowLog.getLogsForTag("MosaicTelemetry").isEmpty())
                assertTrue(ShadowLog.getLogsForTag("MosaicRun").isEmpty())
            }
        }
    }

    @Test
    fun warmLaunchesAndReusedPidsKeepDistinctBrackets() {
        ShadowProcess.setPid(3182)
        val warmStart = 4_294_967_296L
        val launches = listOf("pilot-00001" to warmStart, "pilot-00002" to warmStart, "A".repeat(64) to warmStart + 1)
        for ((id, start) in launches) {
            ShadowLog.clear()
            ShadowProcess.setStartElapsedRealtime(start)
            launch("groups", runId = id).use { controller ->
                drawFrames(controller.setup().get())
                assertRun(id, "groups", "work", listOf("MosaicRun") + workTags + "MosaicRun")
            }
        }
    }

    @Test
    fun invalidTaggedInputsAreRejectedWithoutEchoingTheValue() {
        val intent = Intent().putExtra("renderer", "items")
        for (id in listOf(null, "", "-abc", "two words", "é", "a\nend", "a\r", "a\"", "x".repeat(65))) {
            assertRejected(intent.putExtra("runId", id))
        }
        assertRejected(intent.putExtra("runId", 123))
        intent.putExtra("runId", "pilot-00001")
        assertRejected(intent, Bundle())
        assertRejected(intent.putExtra("renderer", "unknown"))
        assertRejected(intent.putExtra("renderer", "items").putExtra("telemetry", true).putExtra("verifyPixels", true))
    }

    private fun assertRejected(
        intent: Intent,
        saved: Bundle? = null,
    ) {
        ShadowLog.clear()
        Robolectric.buildActivity(MosaicTrialActivity::class.java, intent).use { controller ->
            assertTrue(controller.create(saved).get().isFinishing)
            assertEquals(listOf("MosaicTrialError"), trialLogs().map { it.tag })
            assertEquals("Rejected tagged launch", trialLogs().single().msg)
        }
    }

    @Test
    fun missingWindowCommitTimesOutWithoutReportingPixelsOrWork() {
        launch("items", pixels = true, runId = "pixels_1").use { controller ->
            val activity = controller.setup().get()
            drawFrames(activity)
            assertFalse(activity.isFinishing)
            shadowOf(Looper.getMainLooper()).idleFor(11, TimeUnit.SECONDS)
            assertTrue(activity.isFinishing)
            assertTrue(ShadowLog.getLogsForTag("MosaicTrial").isEmpty())
            assertTrue(ShadowLog.getLogsForTag("MosaicPixels").isEmpty())
            val error = ShadowLog.getLogsForTag("MosaicTrialError").single()
            assertEquals("Incomplete items trial", error.msg)
            assertRun("pixels_1", "items", "pixels", listOf("MosaicRun", "MosaicTrialError"))
        }
    }

    @Test
    fun pixelAndTelemetryPassesCannotBeCombined() {
        launch("items", telemetry = true, pixels = true).use { controller ->
            assertTrue(controller.create().get().isFinishing)
            assertTrue(ShadowLog.getLogsForTag("MosaicTelemetry").isEmpty())
            assertTrue(ShadowLog.getLogsForTag("MosaicTrial").isEmpty())
        }
    }

    @Test
    fun telemetryPassReportsTheWindowCallbackAndRejectsLostFrames() {
        launch("View", telemetry = true, runId = "T").use { controller ->
            val activity = controller.setup().get()
            val frame =
                FrameMetricsBuilder()
                    .setMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP, 8L)
                    .setMetric(FrameMetrics.VSYNC_TIMESTAMP, 10L)
                    .setMetric(FrameMetrics.DRAW_DURATION, 5L)
                    .setMetric(FrameMetrics.DEADLINE, 9L)
                    .build()
            shadowOf(activity.window).reportOnFrameMetricsAvailable(frame, 2)
            drawFrames(activity)
            val main = shadowOf(Looper.getMainLooper()) as ShadowPausedLooper
            main.idleFor(500, TimeUnit.MILLISECONDS)
            if (!activity.isFinishing) main.poll(5000L)
            main.idle()
            val records = ShadowLog.getLogsForTag("MosaicTelemetry").map { JSONObject(it.msg) }
            assertEquals(2, records.size)
            val sample = records.first()
            assertEquals(8L, sample.getLong("intendedVsyncNs"))
            assertEquals(10L, sample.getLong("vsyncNs"))
            assertEquals(frame.getMetric(FrameMetrics.TOTAL_DURATION), sample.getLong("durationNs"))
            assertEquals(9L, sample.getLong("deadlineNs"))
            val summary = records.last()
            assertEquals("View", summary.getString("renderer"))
            assertEquals(2L, summary.getLong("droppedReports"))
            assertEquals(0, summary.getInt("framesInWindow"))
            val times = summary.getJSONObject("markersNs")
            assertTrue(times.getLong("end") > times.getLong("restore"))
            assertFalse(summary.getBoolean("frameDataComplete"))
            assertEquals(4, ShadowLog.getLogsForTag("MosaicTrial").size)
            val tags = listOf("MosaicRun") + workTags + listOf("MosaicTelemetry", "MosaicTelemetry", "MosaicRun")
            assertRun("T", "View", "telemetry", tags)
            assertTrue(activity.isFinishing)
        }
    }

    @Test
    fun stoppingBeforeTheFirstFrameLeavesJustTheBeginMarker() {
        assertStopsWithoutOutput(false)
        assertStopsWithoutOutput(true)
    }

    private fun assertStopsWithoutOutput(record: Boolean) {
        ShadowLog.clear()
        launch("items", telemetry = record, runId = "cancel").use { controller ->
            controller
                .create()
                .start()
                .resume()
                .pause()
                .stop()
            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
            assertTrue(controller.get().isFinishing)
            assertTrue(ShadowLog.getLogsForTag("MosaicTelemetry").isEmpty())
            assertTrue(ShadowLog.getLogsForTag("MosaicTrial").isEmpty())
            assertRun("cancel", "items", if (record) "telemetry" else "work", listOf("MosaicRun"))
        }
    }

    private val workTags = List(4) { "MosaicTrial" }

    private fun trialLogs() = ShadowLog.getLogs().filter { it.tag.startsWith("Mosaic") }

    private fun assertRun(
        id: String,
        renderer: String,
        mode: String,
        tags: List<String>,
    ) {
        val logs = trialLogs()
        assertEquals(tags, logs.map { it.tag })
        assertFalse(logs.any { it.tag != "MosaicRun" && it.msg.contains("\"runId\"") })
        for ((index, item) in logs.filter { it.tag == "MosaicRun" }.withIndex()) {
            val row = JSONObject(item.msg)
            assertEquals(6, row.length())
            assertEquals(if (index == 0) "begin" else "end", row.getString("event"))
            assertEquals(id, row.getString("runId"))
            assertEquals(renderer, row.getString("renderer"))
            assertEquals(mode, row.getString("mode"))
            assertEquals(Process.myPid(), row.getInt("pid"))
            assertEquals(Process.getStartElapsedRealtime(), row.getLong("processStartElapsedMs"))
        }
    }

    @Test
    fun unknownRendererDoesNotStartAWorkload() {
        launch("unknown").use { controller ->
            assertTrue(controller.create().get().isFinishing)
            assertTrue(ShadowLog.getLogsForTag("MosaicTrial").isEmpty())
        }
    }

    private fun launch(
        label: String,
        telemetry: Boolean = false,
        pixels: Boolean = false,
        runId: String? = null,
    ): ActivityController<MosaicTrialActivity> {
        val intent =
            Intent()
                .putExtra("renderer", label)
                .putExtra("telemetry", telemetry)
                .putExtra("verifyPixels", pixels)
        if (runId != null) intent.putExtra("runId", runId)
        return Robolectric.buildActivity(MosaicTrialActivity::class.java, intent)
    }

    private fun drawFrames(activity: MosaicTrialActivity) {
        // Advancing the paused looper alone does not draw the window in Robolectric.
        val host = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val canvas = Canvas(createBitmap(96, 48))
        repeat(12) {
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
            if (activity.isFinishing) return
            assertTrue(host.isAttachedToWindow)
            host.draw(canvas)
        }
    }
}
