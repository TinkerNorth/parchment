// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import mobi.parchment.benchmark.Telemetry
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLog
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w540dp-h960dp-xhdpi")
class BenchmarkSceneTest {
    @Test
    fun reportingDelayCannotAddTrackedEventsOrMountedItemCommits() {
        ShadowLog.clear()
        val trial = TrialRequest.from(request(Workload.CORE, "list-tracked"))
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val host = controller.get()
            val scene = trackedScene(trial)
            val driver = CoreTrial(scene, host.window.decorView)
            val telemetry = Telemetry(host, trial)
            val scope = CoroutineScope(Dispatchers.Main.immediate)
            val item = scene.counts.item()
            try {
                item.commit()
                scene.viewabilityEvents++
                telemetry.start(1L, driver)
                scene.viewabilityEvents++
                scope.launch { telemetry.finish(2L, driver) }
                scene.playback = null
                scene.viewability = null
                item.commit()
                scene.viewabilityEvents++
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
                val log = messages().single { it.startsWith("BENCH32_RESULT") }
                val result = JSONObject(log.substringAfter("trial-list-tracked "))
                assertNull(driver.failure)
                assertTrue(result.getBoolean("trackerWindowMeasured"))
                assertTrue(result.getBoolean("trackersAttached"))
                assertEquals(-1, result.getInt("playbackIndex"))
                assertEquals(1, result.getInt("viewabilityEvents"))
                assertEquals(0, result.getInt("recompositionCount"))
            } finally {
                scope.cancel()
            }
        }
    }

    private fun trackedScene(trial: TrialRequest): Scene {
        val scene = Scene(trial)
        scene.playback = ParchmentPlaybackFocusState()
        scene.viewability = ParchmentViewabilityTracker()
        return scene
    }

    @Test
    fun bareTrialsRejectEitherTrackerEvenWithoutVisibleEvents() {
        val trial = TrialRequest.from(request(Workload.CORE, "list"))
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val host = controller.get().window.decorView
            val viewabilityOnly = Scene(trial)
            viewabilityOnly.viewability = ParchmentViewabilityTracker()
            val playbackOnly = Scene(trial)
            playbackOnly.playback = ParchmentPlaybackFocusState()
            for (scene in listOf(viewabilityOnly, playbackOnly)) {
                val driver = CoreTrial(scene, host)
                driver.captureMeasurements()
                assertEquals("Tracker attachment changed", driver.failure)
            }
        }
    }

    @Test
    fun warmupAloneCannotSatisfyTrackerActivity() {
        val trial = TrialRequest.from(request(Workload.CORE, "grid-tracked"))
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val host = controller.get()
            val scene = trackedScene(trial)
            val driver = CoreTrial(scene, host.window.decorView)
            scene.viewabilityEvents++
            Telemetry(host, trial).start(1L, driver)
            driver.captureMeasurements()
            assertEquals("Unexpected measured tracker activity", driver.failure)
        }
    }

    @Test
    fun everyCoreLayoutBindsTheSameSnapshotAndOnlyTrackedArmsInstallObservers() {
        for (arm in Workload.CORE.arms) {
            val result = runTrial(Workload.CORE, arm)
            assertEquals(arm, 10_000, result.getInt("itemCount"))
            assertEquals(arm, 180, result.getInt("scrollFrames"))
            assertEquals(arm, 3, result.getInt("flingCount"))
            assertEquals(arm, 3, result.getInt("jumpCount"))
            assertEquals(arm, 1, result.getInt("maxJumpFrames"))
            assertTrue(arm, result.getBoolean("trackerWindowMeasured"))
            assertEquals(arm, arm.endsWith("-tracked"), result.getBoolean("trackersAttached"))
            assertEquals(arm, arm.endsWith("-tracked"), result.getInt("viewabilityEvents") > 0)
            assertEquals(arm, 0, result.getInt("recompositionCount"))
        }
    }

    @Test
    fun spatialGridsReallyChangeWidthAndAppendRatherThanRestart() {
        for (arm in Workload.GALLERY.arms) {
            val result = runTrial(Workload.GALLERY, arm)
            assertEquals(arm, 11_000, result.getInt("itemCount"))
            assertEquals(arm, 180, result.getInt("scrollFrames"))
            assertEquals(arm, 2, result.getInt("reflowCount"))
            assertTrue(arm, result.getInt("anchorDriftPx") <= 2)
        }
    }

    @Test
    fun deckPeelsWithRealTouchAndReturnsToExactTopAfterEachUndo() {
        val deck = runTrial(Workload.DECK, "deck")
        assertEquals(10, deck.getInt("cycleCount"))
        assertEquals(10, deck.getInt("dismissCount"))
        assertEquals(10, deck.getInt("undoCount"))
        assertEquals(380, deck.getInt("dragFrames"))
        assertEquals(deck.toString(), 0, deck.getInt("recompositionCount"))
        assertEquals(0, deck.getInt("topIndex"))
        assertEquals(0.0, deck.getDouble("residualOffsetPx"), 0.0)
        assertTrue(deck.getDouble("snapBackSettleMsP95") > 0.0)
        assertTrue(deck.getDouble("undoSettleMsP95") > 0.0)
    }

    @Test
    fun simulatedScrollAndFlingAdvanceRealCoverFlowAndChooseTheCenteredCard() {
        val result = runTrial(Workload.COVERFLOW, "coverflow")
        assertEquals(120, result.getInt("dragFrames"))
        assertTrue(result.getLong("scrollDistancePx") > 120 * 36)
        assertTrue(result.getBoolean("topZMatchesCenter"))
        assertTrue(result.toString(), result.getInt("centerErrorPx") <= 2)
        assertTrue(result.getBoolean("flingSettled"))
        assertEquals(0, result.getInt("recompositionCount"))
    }

    @Test
    fun carouselSnapsToUnmaskedCenteredHeroWithSymmetricPreviews() {
        for (arm in Workload.CAROUSEL.arms) {
            val result = runTrial(Workload.CAROUSEL, arm)
            assertEquals(96, result.getInt("dragFrames"))
            assertEquals(if (arm == "tv") 680 else 520, result.getInt("preferredCardWidthPx"))
            assertTrue(result.getLong("scrollDistancePx") > 96 * 36)
            assertTrue(result.getInt("focalErrorPx") <= 2)
            assertTrue(result.getBoolean("flingSettled"))
            assertTrue(result.getBoolean("heroExpanded"))
        }
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-television-mdpi-dpad")
    fun heroOnFullHdTelevisionSettlesWithTheRequestedCardWidthAndPreservesDpadMode() {
        val result = runTrial(Workload.CAROUSEL, "tv")
        assertEquals("dpad", result.getString("inputMode"))
        assertEquals(1920, result.getInt("viewportWidthPx"))
        assertEquals(340, result.getInt("preferredCardWidthPx"))
        assertTrue(result.getBoolean("symmetricPreviews"))
        assertTrue(result.getBoolean("heroExpanded"))
        assertTrue(result.getInt("focalErrorPx") <= 2)
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-television-mdpi-dpad")
    fun repeatedDpadKeysKeepFocusAcrossPagesAndRestoreShelfAnchors() {
        for (arm in Workload.TV.arms) {
            val result = runTrial(Workload.TV, arm)
            assertEquals(100, result.getInt("repeatCount"))
            assertEquals(100, result.getInt("focusMoves"))
            val step = if (arm == "grid") COLUMN_COUNT else 1
            assertEquals(arm, 100 * step, result.getInt("lastRepeatedIndex"))
            assertEquals(0, result.getInt("focusLossCount"))
            assertTrue(result.getBoolean("pageAdvanced"))
            assertTrue(result.getInt("pivotErrorPx") <= 2)
            assertEquals(if (arm == "shelves") 5 else 0, result.getInt("restoreCount"))
        }
    }

    @Test
    @Config(qualifiers = "w1920dp-h1080dp-land-television-mdpi-dpad")
    fun carouselMovesOneCardPerPressWhenFramesFallBehind() {
        val result = runTrial(Workload.TV, "carousel", frameMillis = 80L)
        assertEquals(100, result.getInt("lastRepeatedIndex"))
        assertEquals(100, result.getInt("focusMoves"))
    }

    // Keep AndroidUiDispatcher on an independent SDK sandbox from the manual frame-clock fixtures.
    @Test
    @Config(sdk = [36])
    fun platformRecomposerStartsAndCancelsWhenHostCloses() {
        ShadowLog.clear()
        val main = shadowOf(Looper.getMainLooper())
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val intent = request(Workload.CORE, "grid")
        Robolectric.buildActivity(BenchmarkComposeActivity::class.java, intent).setup().use { controller ->
            main.idleFor(Duration.ofMillis(100))
            controller.windowFocusChanged(true)
            val content = controller.get().findViewById<ViewGroup>(android.R.id.content)
            val view = content.getChildAt(0) as ComposeView
            repeat(60) {
                main.idleFor(Duration.ofMillis(16))
                view.draw(Canvas())
            }
            assertTrue(controller.get().hasWindowFocus())
            assertTrue("ComposeView lacks width", view.width > 0)
            assertTrue("Native host lacks width", view.getChildAt(0).width > 0)
            assertTrue(messages().toString(), messages().contains("BENCH32_ACTIVE trial-grid"))
        }
        main.idleFor(Duration.ofSeconds(2))
        assertTrue(messages().none { it.startsWith("BENCH32_RESULT") })
    }

    @Test
    fun invalidTrialsCannotPublishSuccess() {
        ShadowLog.clear()
        Robolectric.buildActivity(BenchmarkComposeActivity::class.java, Intent()).create().use { controller ->
            assertTrue(controller.get().isFinishing)
        }
        assertEquals(listOf("Rejected benchmark trial ID"), messages())
    }

    @Test
    fun malformedRequestsLogOnlyTheTrialIdAndStage() {
        ShadowLog.clear()
        val intent = request(Workload.CORE, "bad").putExtra("scenario", "untrusted input")
        Robolectric.buildActivity(BenchmarkComposeActivity::class.java, intent).create().use { controller ->
            assertTrue(controller.get().isFinishing)
        }
        assertEquals(listOf("FAILED trial-bad setup"), messages())
        assertTrue(ShadowLog.getLogsForTag("ParchmentBench").single().throwable == null)
    }

    private fun runTrial(
        workload: Workload,
        arm: String,
        frameMillis: Long = 16L,
    ): JSONObject {
        ShadowLog.clear()
        val prefix = "BENCH32_RESULT trial-$arm "
        val intent = request(workload, arm)
        Robolectric.buildActivity(BenchmarkComposeActivity::class.java, intent).create().use { controller ->
            val clock = BroadcastFrameClock()
            var failure: Throwable? = null
            val handler = CoroutineExceptionHandler { _, error -> failure = error }
            val scope = CoroutineScope(Dispatchers.Main + clock + handler)
            val recomposer = Recomposer(scope.coroutineContext)
            val content = controller.get().findViewById<ViewGroup>(android.R.id.content)
            val view = content.getChildAt(0) as ComposeView
            view.setParentCompositionContext(recomposer)
            val runner = scope.launch { recomposer.runRecomposeAndApplyChanges() }
            try {
                controller
                    .start()
                    .resume()
                    .visible()
                    .windowFocusChanged(true)
                assertTrue("window lacks focus", controller.get().hasWindowFocus())
                assertTrue("window lacks width", view.width > 0)
                stepFrames(view, clock, controller.get(), frameMillis) { failure }
            } finally {
                view.disposeComposition()
                recomposer.cancel()
                runner.cancel()
                scope.cancel()
            }
        }
        val events = messages()
        assertEquals(events.toString(), 1, events.count { it == "BENCH32_ACTIVE trial-$arm" })
        assertEquals(events.toString(), 1, events.count { it.startsWith(prefix) })
        val result = JSONObject(events.single { it.startsWith(prefix) }.removePrefix(prefix))
        assertEquals(arm, result.getString("arm"))
        assertEquals(workload.id, result.getString("scenario"))
        assertEquals("host-jvm", result.getString("environment"))
        assertFalse(result.getBoolean("scenarioValid"))
        assertEquals(result.toString(), "No measured frames", result.getString("validationDetail"))
        assertTrue(result.isNull("totalMsP95"))
        assertTrue(result.isNull("pssKb"))
        return result
    }

    private fun stepFrames(
        view: ComposeView,
        clock: BroadcastFrameClock,
        activity: BenchmarkComposeActivity,
        frameMillis: Long,
        failure: () -> Throwable?,
    ) {
        val main = shadowOf(Looper.getMainLooper())
        val width = View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(view.height, View.MeasureSpec.EXACTLY)
        val first = SystemClock.elapsedRealtimeNanos()
        for (frame in 1..2900) {
            clock.sendFrame(first + frame * frameMillis * 1_000_000L)
            Snapshot.sendApplyNotifications()
            main.idleFor(Duration.ofMillis(frameMillis))
            Snapshot.sendApplyNotifications()
            view.forceLayout()
            view.measure(width, height)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            view.draw(Canvas())
            main.idle()
            failure()?.let { throw AssertionError("Uncaught trial failure", it) }
            if (frame == 100) assertTrue("No active marker after 100 frames", messages().isNotEmpty())
            if (activity.isFinishing) break
        }
    }

    private fun messages() = ShadowLog.getLogsForTag("ParchmentBench").map { it.msg }

    private fun request(
        workload: Workload,
        arm: String,
    ): Intent =
        Intent(RuntimeEnvironment.getApplication(), BenchmarkComposeActivity::class.java)
            .putExtra("scenario", workload.id)
            .putExtra("arm", arm)
            .putExtra("token", "trial-$arm")
}
