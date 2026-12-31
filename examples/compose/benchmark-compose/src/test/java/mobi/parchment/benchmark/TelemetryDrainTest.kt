// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.FrameMetrics
import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.benchmark.compose.CoreTrial
import mobi.parchment.benchmark.compose.Scene
import mobi.parchment.benchmark.compose.TrialRequest
import mobi.parchment.benchmark.compose.Workload
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.FrameMetricsBuilder
import org.robolectric.shadows.ShadowLog
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelemetryDrainTest {
    @Test
    fun lateLossInvalidatesReportBeforePublication() =
        pendingFrame { release ->
            idle(180)
            assertTrue(reports().isEmpty())
            release()
            idle(10)
            assertLateLoss()
        }

    @Test
    fun timeoutCannotPublishAnIncompleteResult() =
        pendingFrame { release ->
            idle(2500)
            release()
            idle(10)
            assertEquals(listOf("FAILED drain report"), reports())
        }

    @Test
    fun cancellationWhileWaitingCannotPublishALateResult() =
        pendingFrame { release ->
            idle(180)
            cancel()
            release()
            idle(2500)
            assertTrue(reports().isEmpty())
        }

    @Test
    fun cancellationBeforeReportingPreventsDelivery() =
        pendingFrame { release ->
            idle(179)
            assertTrue(reports().isEmpty())
            cancel()
            idle(1)
            release()
            idle(2500)
            assertTrue(reports().isEmpty())
        }

    @Test
    fun composeDispatcherCancelsBeforeReporting() =
        pendingFrame(compose = true) { release ->
            idle(179)
            assertTrue(reports().isEmpty())
            cancel()
            idle(2)
            release()
            idle(2500)
            assertTrue(reports().isEmpty())
        }

    @Test
    fun composeDispatcherWaitsForQueuedFrames() =
        pendingFrame(compose = true) { release ->
            idle(180)
            assertTrue(reports().isEmpty())
            release()
            idle(30)
            assertLateLoss()
        }

    private fun assertLateLoss() {
        val result = JSONObject(reports().single().substringAfter("BENCH32_RESULT drain "))
        assertFalse(result.getBoolean("scenarioValid"))
        assertEquals("Dropped frame reports", result.getString("validationDetail"))
        assertEquals(2, result.getInt("frameCount"))
        assertEquals(2, result.getInt("scrollFrameCount"))
        assertEquals(3, result.getInt("droppedFrames"))
        assertEquals(0, result.getInt("viewabilityEvents"))
    }

    private fun reports(): List<String> =
        ShadowLog
            .getLogsForTag(TrialLog.TAG)
            .map { it.msg }
            .filter { it.startsWith("BENCH32_RESULT") || it.startsWith("FAILED") }

    private fun idle(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    private fun pendingFrame(
        compose: Boolean = false,
        check: CoroutineScope.(() -> Unit) -> Unit,
    ) {
        ShadowLog.clear()
        val trial = TrialRequest(Workload.CORE, "list", "drain", 0, 0, false)
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val host = controller.get()
            val driver = CoreTrial(Scene(trial), host.window.decorView)
            driver.windows.single().add(1L, 20L)
            val telemetry = Telemetry(host, trial)
            val frames = ReflectionHelpers.getField<Phase14FrameCollector>(telemetry, "collector")
            frames.attach(host.window)
            val worker = ReflectionHelpers.getField<HandlerThread>(frames, "mThread")
            val scope = CoroutineScope(if (compose) AndroidUiDispatcher.Main else Dispatchers.Main.immediate)
            val entered = CountDownLatch(1)
            val resume = CountDownLatch(1)

            fun release() {
                resume.countDown()
                worker.join(5000)
                assertFalse(worker.isAlive)
            }
            try {
                val last =
                    FrameMetricsBuilder()
                        .setMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP, 12L)
                        .setMetric(FrameMetrics.VSYNC_TIMESTAMP, 12L)
                        .setMetric(FrameMetrics.DRAW_DURATION, 5L)
                        .setMetric(FrameMetrics.DEADLINE, 9L)
                        .build()
                val queue = Handler(worker.looper)
                queue.post {
                    frames.recordSample(1, 5, 9, 0, 0, 0, 0, 0, 0, 0, 0)
                    entered.countDown()
                    resume.await(5, TimeUnit.SECONDS)
                }
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                assertTrue(queue.post { frames.onFrameMetricsAvailable(host.window, last, 3) })
                telemetry.start(1, driver)
                scope.launch {
                    try {
                        telemetry.finish(20, driver)
                    } finally {
                        telemetry.detach()
                    }
                }
                idle(0)
                driver.scene.viewabilityEvents++
                scope.check(::release)
            } finally {
                scope.cancel()
                telemetry.detach()
                release()
            }
        }
    }
}
