// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.content.Intent
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.KeyEvent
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
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], instrumentedPackages = ["mobi.parchment.measurement.mosaic"])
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

    @Test
    fun settledNavigationRequiresAFreshTagAndAnExactProtocol() {
        val intent = Intent().putExtra("renderer", "items").putExtra("navigation", "settled")
        assertRejected(intent)
        assertRejected(intent.putExtra("runId", "fresh"), Bundle())
        assertRejected(intent.putExtra("navigation", "other"))
        assertRejected(intent.putExtra("navigation", true))
    }

    @Test
    fun earlyReleaseCannotStartTheTrial() {
        ShadowLog.clear()
        settled().use { controller ->
            val activity = controller.setup().get()
            val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F12)
            assertTrue(event.dispatch(activity, null, activity))
            assertTrue(activity.isFinishing)
            assertEquals(listOf("MosaicRun", "MosaicTrialError"), trialLogs().map { it.tag })
            val marker = JSONObject(trialLogs().first().msg)
            assertEquals("settled", marker.getString("navigation"))
            assertEquals("early", marker.getString("runId"))
        }
    }

    @Test
    fun losingFocusBeforeReleaseCannotResumeOnFocusReturn() {
        ShadowLog.clear()
        settled().use { controller ->
            val activity = controller.setup().get()
            activity.onWindowFocusChanged(true)
            activity.onWindowFocusChanged(false)
            activity.onWindowFocusChanged(true)
            shadowOf(Looper.getMainLooper()).idleFor(11, TimeUnit.SECONDS)
            assertTrue(activity.isFinishing)
            assertEquals(listOf("MosaicRun", "MosaicTrialError"), trialLogs().map { it.tag })
            assertEquals("Lost focus for early", trialLogs().last().msg)
        }
    }

    @Test
    fun stalledSettledLaunchTimesOutWithoutReportingStops() {
        ShadowLog.clear()
        settled().use { controller ->
            val activity = controller.setup().get()
            shadowOf(Looper.getMainLooper()).idleFor(11, TimeUnit.SECONDS)
            assertTrue(activity.isFinishing)
            assertEquals(listOf("MosaicRun", "MosaicTrialError"), trialLogs().map { it.tag })
            assertEquals("Incomplete items trial", trialLogs().last().msg)
        }
    }

    @Test
    fun settledMovementKeepsTheOriginalSetupReportAndTheFirstMotionTimestamp() {
        ShadowLog.clear()
        settled("View", telemetry = true).use { controller ->
            val activity = controller.setup().get()
            val frame = setupFrame()
            shadowOf(activity.window).reportOnFrameMetricsAvailable(frame, 0)
            val ready = ready(controller)
            val first = ready.getLong("firstStableNs")
            assertEquals(first, ready.getLong("firstCallbackNs"))
            assertTrue(first > ready.getLong("committedNs"))
            assertTrue(ready.getLong("lastStableNs") - first >= 50_000_000L)
            assertEquals(50_000_000L, ready.getLong("quietNs"))
            activity.release()
            repeat(3) { advance(20) }
            drawFrames(activity)
            drainTelemetry(activity)
            val logs = trialLogs()
            val before = listOf("MosaicRun", "MosaicReady", "MosaicRelease", "MosaicStart")
            val after = listOf("MosaicTelemetry", "MosaicTelemetry", "MosaicRun")
            assertEquals(before + workTags + after, logs.map { it.tag })
            val start = JSONObject(logs[3].msg).getLong("startNs")
            val release = JSONObject(logs[2].msg)
            assertTrue(release.getLong("downReceiptNs") < release.getLong("releasedNs"))
            assertTrue(release.getLong("downMs") > ready.getLong("readyMs"))
            assertEquals(release.getLong("downMs"), release.getLong("upMs"))
            assertEquals(release.getLong("releasedNs") + 40_000_000L, start)
            val frameReport = JSONObject(logs[8].msg)
            assertEquals(8L, frameReport.getLong("intendedVsyncNs"))
            assertEquals(10L, frameReport.getLong("vsyncNs"))
            assertFalse(frameReport.getBoolean("inWindow"))
            val summary = JSONObject(logs[9].msg)
            assertEquals(start, summary.getJSONObject("markersNs").getLong("start"))
            assertFalse(summary.getBoolean("frameDataComplete"))
            assertEquals("settled", JSONObject(logs.last().msg).getString("navigation"))
            assertTrue(activity.isFinishing)
        }
    }

    @Test
    fun setupOrMovementCannotResumeAfterPause() {
        for (released in listOf(false, true)) {
            ShadowLog.clear()
            settled("View").use { controller ->
                val activity = controller.setup().get()
                if (released) {
                    ready(controller)
                    activity.release()
                }
                controller.pause()
                advance(200)
                assertTrue(activity.isFinishing)
                assertEquals("MosaicTrialError", trialLogs().last().tag)
                assertTrue(ShadowLog.getLogsForTag("MosaicStart").isEmpty())
            }
        }
    }

    @Test
    fun anotherDrawDuringTheReleaseWaitPreventsMovement() {
        ShadowLog.clear()
        settled("View").use { controller ->
            val activity = controller.setup().get()
            ready(controller)
            drawFrames(activity)
            activity.release()
            repeat(3) { advance(20) }
            assertTrue(activity.isFinishing)
            val tags = listOf("MosaicRun", "MosaicReady", "MosaicRelease", "MosaicTrialError")
            assertEquals(tags, trialLogs().map { it.tag })
        }
    }

    @Test
    fun staleOrMismatchedKeysCannotBeRetried() {
        val down = Stroke()
        val up = Stroke(action = KeyEvent.ACTION_UP)
        val sequences =
            listOf(
                listOf(Stroke(delay = 0)),
                listOf(Stroke(delay = 1000)),
                listOf(Stroke(time = 2)),
                listOf(Stroke(repeat = 1)),
                listOf(Stroke(flags = KeyEvent.FLAG_CANCELED)),
                listOf(up),
                listOf(down, down),
                listOf(down, up.copy(device = 2)),
                listOf(down, Stroke(action = KeyEvent.ACTION_UP, delay = 2)),
                listOf(down, up.copy(time = 0)),
                listOf(down, up.copy(time = 1000)),
                listOf(down, up.copy(flags = KeyEvent.FLAG_CANCELED)),
            )
        for (sequence in sequences) {
            ShadowLog.clear()
            settled("View").use { controller ->
                val activity = controller.setup().get()
                val origin = ready(controller).getLong("readyMs")
                for (event in sequence) {
                    activity.send(event.at(origin))
                    advance(1)
                }
                assertTrue(sequence.toString(), activity.isFinishing)
                activity.release()
                assertEquals(listOf("MosaicRun", "MosaicReady", "MosaicTrialError"), trialLogs().map { it.tag })
            }
        }
    }

    @Test
    fun aSingleRepeatedF12CannotReleaseTheTrial() {
        ShadowLog.clear()
        settled("View").use { controller ->
            val activity = controller.setup().get()
            ready(controller)
            val multiple = multipleKey(KeyEvent.KEYCODE_F12)
            assertTrue(multiple.dispatch(TimedKeyReceiver(activity), null, activity))
            assertEquals(listOf("MosaicRun", "MosaicReady", "MosaicTrialError"), trialLogs().map { it.tag })
            assertTrue(activity.isFinishing)
        }
    }

    // KeyEvent.dispatch still synthesizes a press for an unhandled multiple event.
    @Suppress("DEPRECATION")
    private fun multipleKey(code: Int): KeyEvent {
        val time = SystemClock.uptimeMillis()
        return KeyEvent(time, time, KeyEvent.ACTION_MULTIPLE, code, 2)
    }

    private class TimedKeyReceiver(
        private val activity: MosaicTrialActivity,
    ) : KeyEvent.Callback by activity {
        override fun onKeyUp(
            keyCode: Int,
            event: KeyEvent,
        ): Boolean {
            ShadowSystemClock.advanceBy(Duration.ofMillis(1))
            return activity.onKeyUp(keyCode, event)
        }
    }

    @Test
    fun otherMultipleKeysKeepTheDefaultHandler() {
        for (navigation in listOf(null, "settled")) {
            ShadowLog.clear()
            launch("View", runId = "other", navigation = navigation).use { controller ->
                val activity = controller.setup().get()
                val code = if (navigation == null) KeyEvent.KEYCODE_F12 else KeyEvent.KEYCODE_F11
                val event = multipleKey(code)
                assertFalse(activity.onKeyMultiple(code, event.repeatCount, event))
                assertFalse(activity.isFinishing)
                assertEquals(listOf("MosaicRun"), trialLogs().map { it.tag })
            }
        }
    }

    @Test
    fun queuedKeyCannotReleaseAfterTheWatchdogDeadline() {
        ShadowLog.clear()
        settled("View").use { controller ->
            val activity = controller.setup().get()
            ready(controller)
            val down = SystemClock.uptimeMillis()
            activity.send(key(down))
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            activity.send(key(down, KeyEvent.ACTION_UP))
            assertTrue(activity.isFinishing)
            assertEquals(listOf("MosaicRun", "MosaicReady", "MosaicTrialError"), trialLogs().map { it.tag })
        }
    }

    @Test
    fun keyAfterReleaseCancelsBeforeMovement() {
        ShadowLog.clear()
        settled("View").use { controller ->
            val activity = controller.setup().get()
            ready(controller)
            activity.release()
            activity.send(key(SystemClock.uptimeMillis()))
            advance(200)
            assertTrue(activity.isFinishing)
            val tags = listOf("MosaicRun", "MosaicReady", "MosaicRelease", "MosaicTrialError")
            assertEquals(tags, trialLogs().map { it.tag })
        }
    }

    private fun setupFrame() =
        FrameMetricsBuilder()
            .setMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP, 8L)
            .setMetric(FrameMetrics.VSYNC_TIMESTAMP, 10L)
            .setMetric(FrameMetrics.DRAW_DURATION, 5L)
            .setMetric(FrameMetrics.DEADLINE, 9L)
            .build()

    private fun drainTelemetry(activity: MosaicTrialActivity) {
        val main = shadowOf(Looper.getMainLooper()) as ShadowPausedLooper
        main.idleFor(500, TimeUnit.MILLISECONDS)
        if (!activity.isFinishing) main.poll(5000L)
        main.idle()
    }

    private fun MosaicTrialActivity.release() {
        val down = SystemClock.uptimeMillis()
        send(key(down))
        advance(1)
        send(key(down, KeyEvent.ACTION_UP))
    }

    @Test
    fun anotherDrawDuringTheQuietIntervalPreventsReadiness() {
        ShadowLog.clear()
        settled("View").use { controller ->
            val activity = controller.setup().get()
            commit(controller)
            advance(20)
            drawFrames(activity)
            assertTrue(activity.isFinishing)
            assertEquals(listOf("MosaicRun", "MosaicTrialError"), trialLogs().map { it.tag })
        }
    }

    private fun commit(controller: ActivityController<MosaicTrialActivity>) {
        val activity = controller.get()
        drawFrames(activity)
        controller.windowFocusChanged(true)
        advance(20)
        val observer = activity.window.decorView.viewTreeObserver
        val commits = ReflectionHelpers.callInstanceMethod<List<Runnable>>(observer, "captureFrameCommitCallbacks")
        assertEquals(1, commits?.size)
        commits.single().run()
    }

    private fun ready(controller: ActivityController<MosaicTrialActivity>): JSONObject {
        commit(controller)
        repeat(7) { advance(20) }
        val logs = trialLogs()
        assertEquals(listOf("MosaicRun", "MosaicReady"), logs.map { it.tag })
        return JSONObject(logs.last().msg)
    }

    private fun advance(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    }

    private data class Stroke(
        val action: Int = KeyEvent.ACTION_DOWN,
        val delay: Long = 1L,
        val time: Long = delay,
        val device: Int = 1,
        val repeat: Int = 0,
        val flags: Int = 0,
    ) {
        fun at(origin: Long): KeyEvent {
            val downMs = origin + delay
            val eventMs = origin + time
            return KeyEvent(downMs, eventMs, action, KeyEvent.KEYCODE_F12, repeat, 0, device, 0, flags)
        }
    }

    private fun key(
        down: Long,
        action: Int = KeyEvent.ACTION_DOWN,
    ) = KeyEvent(down, down, action, KeyEvent.KEYCODE_F12, 0)

    private fun MosaicTrialActivity.send(event: KeyEvent) {
        assertTrue(event.dispatch(this, null, this))
    }

    private fun settled(
        label: String = "items",
        telemetry: Boolean = false,
    ) = launch(label, telemetry, runId = "early", navigation = "settled")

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
            val frame = setupFrame()
            shadowOf(activity.window).reportOnFrameMetricsAvailable(frame, 2)
            drawFrames(activity)
            drainTelemetry(activity)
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
        navigation: String? = null,
    ): ActivityController<MosaicTrialActivity> {
        val intent =
            Intent()
                .putExtra("renderer", label)
                .putExtra("telemetry", telemetry)
                .putExtra("verifyPixels", pixels)
        if (runId != null) intent.putExtra("runId", runId)
        if (navigation != null) intent.putExtra("navigation", navigation)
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
