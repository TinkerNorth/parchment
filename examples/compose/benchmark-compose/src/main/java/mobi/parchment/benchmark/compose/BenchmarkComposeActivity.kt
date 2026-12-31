// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import mobi.parchment.benchmark.Telemetry
import mobi.parchment.benchmark.TrialLog
import org.json.JSONObject
import kotlin.math.roundToInt

private const val TIMEOUT_MS = 45_000L

class BenchmarkComposeActivity : ComponentActivity() {
    private var interrupted = false
    private var pendingTrialId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trial =
            try {
                TrialRequest.from(intent)
            } catch (_: IllegalArgumentException) {
                TrialLog.failed(intent.getStringExtra("token"), TrialLog.Stage.SETUP)
                null
            }
        if (savedInstanceState != null || trial == null) {
            finish()
            return
        }
        pendingTrialId = trial.trialId
        val telemetry = Telemetry(this, trial)
        val scene = Scene(trial)
        setContent {
            BenchmarkScene(scene)
            val host = LocalView.current
            LaunchedEffect(scene) {
                // Claim this request once, even if the view recreates its composition.
                if (pendingTrialId == null) return@LaunchedEffect
                pendingTrialId = null
                runTrial(driver(scene, host), telemetry)
                finish()
            }
        }
    }

    override fun onPause() {
        interrupted = true
        super.onPause()
    }

    override fun onDestroy() {
        pendingTrialId?.let { TrialLog.failed(it, TrialLog.Stage.SETUP) }
        pendingTrialId = null
        super.onDestroy()
    }

    private suspend fun runTrial(
        driver: TrialDriver,
        telemetry: Telemetry,
    ) {
        try {
            telemetry.attach()
        } catch (_: RuntimeException) {
            TrialLog.failed(driver.scene.trial.trialId, TrialLog.Stage.SETUP)
            return
        }
        var active = false
        var stage = TrialLog.Stage.FRAME
        try {
            val end =
                withTimeoutOrNull(TIMEOUT_MS) {
                    while (!hasWindowFocus() || driver.host.width == 0) nextFrame()
                    repeat(driver.scene.trial.workload.warmupFrames) { nextFrame() }
                    driver.prepare()
                    telemetry.start(nextFrame(), driver)
                    active = true
                    driver.exercise()
                    nextFrame()
                }
            if (!active) {
                TrialLog.failed(driver.scene.trial.trialId, TrialLog.Stage.FRAME)
                return
            }
            driver.expect(end != null, "Timed out")
            driver.expect(!interrupted && hasWindowFocus(), "Lost foreground")
            stage = TrialLog.Stage.REPORT
            telemetry.finish(end ?: System.nanoTime(), driver)
        } catch (cancelled: CancellationException) {
            TrialLog.failed(driver.scene.trial.trialId, stage)
            throw cancelled
        } finally {
            telemetry.detach()
        }
    }
}

internal suspend fun nextFrame(): Long = withFrameNanos { it }

private fun driver(
    scene: Scene,
    host: View,
): TrialDriver =
    when (scene.trial.workload) {
        Workload.COVERFLOW, Workload.CAROUSEL -> FlingTrial(scene, host)
        Workload.GALLERY -> GalleryTrial(scene, host)
        Workload.CORE -> CoreTrial(scene, host)
        Workload.DECK -> DeckTrial(scene, host)
        Workload.TV -> TvTrial(scene, host)
    }

internal abstract class TrialDriver(
    val scene: Scene,
    val host: View,
) {
    val state = scene.state
    val workload = scene.trial.workload
    val windows = mutableListOf<Intervals>()
    var failure: String? = null
        private set

    fun expect(
        pass: Boolean,
        reason: String,
    ) {
        if (!pass && failure == null) failure = reason
    }

    fun px(dp: Int): Int = (dp * host.resources.displayMetrics.density).roundToInt()

    open suspend fun prepare() {
        expect(state.layoutInfo.totalItemsCount == workload.count, "Wrong item count")
    }

    private var measuredItemCount = 0
    private var measuredEntries = 0
    private var measuredRecompositions = 0

    abstract suspend fun exercise()

    open fun captureMeasurements() {
        measuredItemCount = state.layoutInfo.totalItemsCount
        measuredEntries = scene.counts.entries
        measuredRecompositions = scene.counts.recompositions
    }

    open fun report(json: JSONObject) {
        json.put("itemCount", measuredItemCount)
        json.put("warmupFrames", workload.warmupFrames)
        json.put("entryCount", measuredEntries)
        json.put("recompositionCount", measuredRecompositions)
    }

    fun intervals(
        name: String,
        capacity: Int,
    ): Intervals = Intervals(name, capacity).also { windows.add(it) }
}

internal class Intervals(
    val name: String,
    capacity: Int,
) {
    val starts = LongArray(capacity)
    val ends = LongArray(capacity)
    var count = 0
        private set

    fun add(
        start: Long,
        end: Long,
    ) {
        starts[count] = start
        ends[count] = end
        count++
    }
}
