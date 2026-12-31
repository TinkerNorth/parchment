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
import android.widget.FrameLayout
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.createBitmap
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.util.Arrays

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
    @Config(qualifiers = "w412dp-h915dp-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun galleryMarginsOnlyAppearDuringTheCenteredNarrowReflow() {
        for (arm in Workload.GALLERY.arms) {
            val draws = GalleryDraws(arm)
            val result = runTrial(Workload.GALLERY, arm, gallery = draws)
            assertEquals(arm, 11_000, result.getInt("itemCount"))
            draws.verify()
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
        assertEquals(listOf("BENCH32_ACTIVE trial-grid", "FAILED trial-grid frame"), messages())
    }

    @Test
    fun closingBeforeTheEffectStartsReportsSetupFailureOnce() {
        ShadowLog.clear()
        val intent = request(Workload.DECK, "deck")
        Robolectric.buildActivity(BenchmarkComposeActivity::class.java, intent).create().use {
            assertFalse(it.get().isFinishing)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("FAILED trial-deck setup"), messages())
    }

    @Test
    fun timeoutDuringWarmupReportsOnlyFrameFailure() {
        stallDeck(duringWarmup = true)
        assertEquals(listOf("FAILED trial-deck frame"), messages())
    }

    @Test
    fun timeoutAfterActivePublishesOneInvalidResult() {
        stallDeck()
        val events = messages()
        assertEquals(2, events.size)
        assertEquals("BENCH32_ACTIVE trial-deck", events.first())
        val prefix = "BENCH32_RESULT trial-deck "
        assertTrue(events.last().startsWith(prefix))
        val result = JSONObject(events.last().removePrefix(prefix))
        assertFalse(result.getBoolean("scenarioValid"))
        assertEquals("Timed out", result.getString("validationDetail"))
    }

    @Test
    fun cancellingDuringReportGraceLogsOnlyOneFailure() {
        val main = shadowOf(Looper.getMainLooper())
        stallDeck { view ->
            assertEquals(listOf("BENCH32_ACTIVE trial-deck"), messages())
            view.disposeComposition()
            view.createComposition()
            main.idle()
        }
        assertEquals(listOf("BENCH32_ACTIVE trial-deck", "FAILED trial-deck report"), messages())
    }

    private fun stallDeck(
        duringWarmup: Boolean = false,
        atDeadline: (ComposeView) -> Unit = {},
    ) {
        ShadowLog.clear()
        val main = shadowOf(Looper.getMainLooper())
        val intent = request(Workload.DECK, "deck")
        Robolectric.buildActivity(BenchmarkComposeActivity::class.java, intent).create().use { controller ->
            val clock = BroadcastFrameClock()
            val scope = CoroutineScope(Dispatchers.Main + clock)
            val recomposer = Recomposer(scope.coroutineContext)
            val content = controller.get().findViewById<ViewGroup>(android.R.id.content)
            val view = content.getChildAt(0) as ComposeView
            view.setParentCompositionContext(recomposer)
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            try {
                controller
                    .start()
                    .resume()
                    .visible()
                    .windowFocusChanged(true)
                val start = SystemClock.uptimeMillis()
                val frames = if (duringWarmup) 1 else Workload.DECK.warmupFrames + 5
                repeat(frames) { frame ->
                    clock.sendFrame((start + frame * 16L) * 1_000_000L)
                    main.idle()
                }
                assertEquals(if (duringWarmup) emptyList() else listOf("BENCH32_ACTIVE trial-deck"), messages())
                // The 45 s deadline starts report grace only if measurements have begun.
                main.idleFor(Duration.ofMillis(start + 45_000L - SystemClock.uptimeMillis()))
                atDeadline(view)
                main.idleFor(Duration.ofSeconds(3))
                if (duringWarmup) assertTrue(controller.get().isFinishing)
            } finally {
                view.disposeComposition()
                recomposer.cancel()
                scope.cancel()
            }
        }
        main.idleFor(Duration.ofSeconds(3))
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
        gallery: GalleryDraws? = null,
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
            // A dp qualifier alone cannot represent this panel exactly at 420 dpi.
            if (gallery != null) view.layoutParams = FrameLayout.LayoutParams(1080, 2400)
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
                view.stepFrames(clock, controller.get(), frameMillis, gallery) { failure }
            } finally {
                view.disposeComposition()
                recomposer.cancel()
                runner.cancel()
                scope.cancel()
            }
        }
        val events = messages()
        assertEquals(events.toString(), 2, events.size)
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

    private fun ComposeView.stepFrames(
        clock: BroadcastFrameClock,
        activity: BenchmarkComposeActivity,
        frameMillis: Long,
        gallery: GalleryDraws?,
        failure: () -> Throwable?,
    ) {
        val main = shadowOf(Looper.getMainLooper())
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        val first = SystemClock.elapsedRealtimeNanos()
        for (frame in 1..2900) {
            clock.sendFrame(first + frame * frameMillis * 1_000_000L)
            Snapshot.sendApplyNotifications()
            main.idleFor(Duration.ofMillis(frameMillis))
            Snapshot.sendApplyNotifications()
            forceLayout()
            measure(widthSpec, heightSpec)
            layout(0, 0, measuredWidth, measuredHeight)
            draw(gallery?.nextCanvas() ?: Canvas())
            gallery?.record(this, frame)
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

private class GalleryDraws(
    private val arm: String,
) {
    private val widths = mutableListOf<Int>()
    private var narrowDraws = 0
    private var dragSteps = 0
    private var firstDragFrame = 0
    private var lastWide = emptyMap<Rect, Int>()
    private var firstNarrow = emptyMap<Rect, Int>()

    private val bitmap = createBitmap(1080, 2400)
    private val canvas = Canvas(bitmap)
    private val actual = IntArray(bitmap.width * bitmap.height)
    private val expected = IntArray(actual.size)
    private val palette = intArrayOf(0xFF226C79.toInt(), 0xFFF6B56A.toInt(), 0xFF1F4053.toInt(), 0xFFB54841.toInt())

    fun nextCanvas(): Canvas {
        bitmap.eraseColor(0)
        return canvas
    }

    fun record(
        view: ComposeView,
        frame: Int,
    ) {
        val root = (view.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode
        val grid = root.children.single()
        val width = grid.size.width
        val message = "$arm draw $frame, width $width"
        assertEquals(message, IntSize(1080, 2400), root.size)
        val inset = (1080 - width) / 2f
        val bounds = Rect(inset, 0f, 1080f - inset, 2400f)
        assertEquals(message, bounds, grid.boundsInRoot)
        // A removed tile can still be in the semantics tree for one draw. Only placed tiles
        // contribute pixels. Keep the original edges even when a tile crosses the viewport.
        val tiles =
            grid.children
                .filter { it.layoutInfo.isPlaced }
                .map { Rect(it.positionInRoot, it.size.toSize()) }
                .filter { it.overlaps(bounds) }
                .sortedWith(compareBy({ it.top }, { it.left }))
        assertTrue(message, tiles.isNotEmpty())
        checkGaps(message, bounds, tiles)
        val colors = checkPixels(message, bounds, tiles)
        if (widths.lastOrNull() != width) widths.add(width)
        when {
            width == 840 -> {
                // Moving a whole column can leave every gutter intact.
                if (narrowDraws == 0) firstNarrow = colors else assertEquals(message, firstNarrow, colors)
                narrowDraws++
            }
            narrowDraws == 0 -> {
                if (lastWide.isNotEmpty() && lastWide != colors) checkTravel(message, frame, colors)
                lastWide = colors
            }
            else -> assertEquals(message, lastWide, colors)
        }
    }

    private fun checkTravel(
        message: String,
        frame: Int,
        colors: Map<Rect, Int>,
    ) {
        if (dragSteps == 0) firstDragFrame = frame
        assertEquals(message, firstDragFrame + dragSteps, frame)
        // At 420 dpi the trial scrolls 47 px. Only the bottom strip can contain new tiles.
        val shifted = lastWide.mapKeys { it.key.translate(0f, -47f) }.filterKeys { it.bottom > 0f }
        assertEquals(message, shifted, colors.filterKeys { it.top < bitmap.height - 47f })
        dragSteps++
    }

    private fun checkPixels(
        message: String,
        bounds: Rect,
        tiles: List<Rect>,
    ): Map<Rect, Int> {
        bitmap.getPixels(actual, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        expected.fill(0)
        // Semantics exposes rectangles without item IDs. Each visible tile has one solid color.
        val colors =
            tiles.associateWith { tile ->
                val visible = tile.intersect(bounds)
                val center = visible.center
                val color = actual[center.y.toInt() * bitmap.width + center.x.toInt()]
                assertTrue("$message, tile $tile", color in palette)
                for (y in visible.top.toInt() until visible.bottom.toInt()) {
                    val row = y * bitmap.width
                    expected.fill(color, row + visible.left.toInt(), row + visible.right.toInt())
                }
                color
            }
        val index = Arrays.mismatch(expected, actual)
        if (index >= 0) {
            val pixel = "(${index % bitmap.width}, ${index / bitmap.width})"
            assertEquals("$message, pixel $pixel", expected[index], actual[index])
        }
        return colors
    }

    private fun checkGaps(
        message: String,
        grid: Rect,
        tiles: List<Rect>,
    ) {
        // At 420 dpi the 8 dp gutters span exactly 21 physical pixels.
        if (arm == "masonry") {
            val lane = (grid.width - 2 * 21f) / 3
            val columns = tiles.groupBy { it.left }.toSortedMap()
            assertEquals(message, 3, columns.size)
            columns.values.forEachIndexed { index, column ->
                val left = grid.left + index * (lane + 21f)
                for (tile in column) {
                    assertEquals(message, left, tile.left, 0f)
                    assertEquals(message, left + lane, tile.right, 0f)
                }
                checkVerticalGaps(message, column.sortedBy { it.top })
            }
        } else {
            val rows = tiles.groupBy { it.top }.toSortedMap().values
            for (row in rows) {
                val ordered = row.sortedBy { it.left }
                assertTrue(message, ordered.all { it.bottom == ordered.first().bottom })
                assertEquals(message, grid.left, ordered.first().left, 0f)
                assertEquals(message, grid.right, ordered.last().right, 0f)
                for ((a, b) in ordered.zipWithNext()) assertEquals(message, 21f, b.left - a.right, 0f)
            }
            checkVerticalGaps(message, rows.map { it.first() })
        }
    }

    private fun checkVerticalGaps(
        message: String,
        column: List<Rect>,
    ) {
        assertTrue(message, column.first().top <= 21f)
        assertTrue(message, column.last().bottom >= 2400f - 21f)
        for ((a, b) in column.zipWithNext()) assertEquals(message, 21f, b.top - a.bottom, 0f)
    }

    fun verify() {
        assertEquals(arm, Workload.GALLERY.scrollFrames, dragSteps)
        assertTrue(arm, narrowDraws > 0)
        assertEquals("$arm, $narrowDraws narrow draws", listOf(1080, 840, 1080), widths)
    }
}
