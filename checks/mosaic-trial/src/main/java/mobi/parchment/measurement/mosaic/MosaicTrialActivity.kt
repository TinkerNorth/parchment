// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.content.Intent
import android.os.Bundle
import android.os.Debug
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.widget.adapterview.gridpatternview.SPARSE_BASE
import mobi.parchment.widget.adapterview.gridpatternview.SparseRenderer
import mobi.parchment.widget.adapterview.gridpatternview.SparseWorkload
import mobi.parchment.widget.adapterview.gridpatternview.showSparseMosaic
import org.json.JSONObject
import kotlin.coroutines.resume

private val RUN_ID = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")
internal const val WATCHDOG_MS = 10_000L
private const val ALLOCATED_BYTES = "art.gc.bytes-allocated"

internal class MosaicTrialActivity : ComponentActivity() {
    private var trial: Job? = null
    private var navigation: SettledNavigation? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = intent.getStringExtra("renderer")
        val renderer = SparseRenderer.entries.singleOrNull { it.label == label }
        val verify = intent.getBooleanExtra("verifyPixels", false)
        val record = intent.getBooleanExtra("telemetry", false)
        val tagged = intent.hasExtra("runId")
        val runId = intent.getStringExtra("runId")
        val settled = intent.hasExtra("navigation")
        val mixedModes = record && verify
        val invalidLaunch = mixedModes || intent.invalidRun(runId, tagged, settled, savedInstanceState)
        if (renderer == null || invalidLaunch) {
            if (tagged || settled) Log.e("MosaicTrialError", "Rejected tagged launch")
            finish()
            return
        }
        val marker = runId?.let { LaunchMarker(it, renderer.label, verify, record, settled) }
        marker?.write("begin")
        val workload = showSparseMosaic(renderer)
        val size = workload.host.layoutParams
        workload.host.layoutParams = FrameLayout.LayoutParams(size.width, size.height, Gravity.CENTER)
        if (settled && runId != null) navigation = SettledNavigation(runId, workload, window, ::reject)
        trial =
            lifecycleScope.launch {
                val telemetry = if (record) MosaicTelemetry(renderer.label) else null
                if (report(workload, verify, telemetry)) marker?.write("end")
                finish()
            }
    }

    private suspend fun report(
        workload: SparseWorkload,
        verify: Boolean,
        telemetry: MosaicTelemetry?,
    ): Boolean {
        val label = workload.renderer.label
        val rows =
            withTimeoutOrNull(WATCHDOG_MS) {
                if (verify) {
                    workload.host.awaitLayout()
                    if (!workload.host.isHardwareAccelerated) return@withTimeoutOrNull null
                }
                if (telemetry == null) {
                    workload.observeStops(checkWindow = if (verify) window else null, navigation = navigation)
                } else {
                    telemetry.capture(window) { workload.observeStops(telemetry = telemetry, navigation = navigation) }
                }
            }
        val missingWindow = verify && !workload.host.isHardwareAccelerated
        if (missingWindow || rows == null) {
            val error = if (missingWindow) "Pixel check needs a hardware window" else "Incomplete $label trial"
            Log.e("MosaicTrialError", error)
            return false
        }
        if (verify) {
            Log.i("MosaicPixels", "Verified $label at four stops")
        } else {
            for (row in rows) Log.i("MosaicTrial", row)
            telemetry?.emit { Log.i("MosaicTelemetry", it) }
        }
        return true
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = handleRelease(keyCode, event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean = handleRelease(keyCode, event) || super.onKeyUp(keyCode, event)

    override fun onKeyMultiple(
        keyCode: Int,
        repeatCount: Int,
        event: KeyEvent,
    ): Boolean = handleRelease(keyCode, event) || super.onKeyMultiple(keyCode, repeatCount, event)

    private fun handleRelease(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val current = navigation
        if (current == null || keyCode != KeyEvent.KEYCODE_F12) return false
        if (!isFinishing) current.key(event)
        return true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!isFinishing) navigation?.focusChanged(hasFocus)
    }

    private fun reject(reason: String) {
        Log.e("MosaicTrialError", reason)
        trial?.cancel()
        finish()
    }

    override fun onPause() {
        if (navigation != null && !isFinishing) reject("Paused settled trial")
        super.onPause()
    }

    override fun onStop() {
        trial?.cancel()
        if (!isFinishing) finish()
        super.onStop()
    }
}

private fun Intent.invalidRun(
    runId: String?,
    tagged: Boolean,
    settled: Boolean,
    savedInstanceState: Bundle?,
): Boolean {
    val invalidTag = tagged && (savedInstanceState != null || !RUN_ID.matches(runId.orEmpty()))
    val invalidProtocol = settled && (!tagged || getStringExtra("navigation") != "settled")
    return invalidTag || invalidProtocol
}

private class LaunchMarker(
    id: String,
    renderer: String,
    verify: Boolean,
    record: Boolean,
    settled: Boolean,
) {
    private val mode =
        when {
            verify -> "pixels"
            record -> "telemetry"
            else -> "work"
        }
    private val metadata =
        JSONObject()
            .put("runId", id)
            .put("renderer", renderer)
            .put("mode", mode)
            .put("navigation", if (settled) "settled" else null)
            .put("pid", Process.myPid())
            .put("processStartElapsedMs", Process.getStartElapsedRealtime())

    fun write(event: String) {
        Log.i("MosaicRun", metadata.put("event", event).toString())
    }
}

private suspend fun SparseWorkload.observeStops(
    checkWindow: Window? = null,
    telemetry: MosaicTelemetry? = null,
    navigation: SettledNavigation? = null,
): List<String>? {
    val start = if (navigation == null) null else navigation.awaitStart() ?: return null
    var valid = true
    val rows = mutableListOf<() -> String>()
    run { stop ->
        val frame = if (start != null && stop == "start") start else awaitPlacement(stop)
        val (id, rect) = visible().entries.single()
        if (checkWindow == null) {
            // Each move replaces the work counters. Defer JSON formatting until navigation ends.
            val work = trace.work
            val active = trace.active

            fun report() = work.report(renderer.label, stop, id, rect, active)
            rows += ::report
            telemetry?.mark(stop, frame, if (stop == "start") Debug.getRuntimeStat(ALLOCATED_BYTES) else null)
        } else if (!checkWindow.checkTile(host, stop)) {
            valid = false
            Log.e("MosaicTrialError", "Pixel mismatch for ${renderer.label} at $stop")
        }
        MosaicAnchor(id, Math.toIntExact(id - SPARSE_BASE), rect.top)
    }
    // The restore callback precedes this frame's traversal. End at the following callback.
    telemetry?.mark("end", awaitFrame(), Debug.getRuntimeStat(ALLOCATED_BYTES))
    if (start != null) navigation?.reportStart(start)
    return if (valid) rows.map { it() } else null
}

private suspend fun SparseWorkload.awaitPlacement(stop: String): Long {
    // Hardware may reuse a display list after the first draw.
    val requireDraw = stop == "start" || !host.isHardwareAccelerated
    var frame: Long
    do {
        frame = awaitFrame()
    } while (trace.work.placements == 0 || (requireDraw && trace.work.draws == 0))
    return frame
}

private suspend fun View.awaitLayout() {
    while (!isAttachedToWindow || !isLaidOut) awaitFrame()
}

internal suspend fun awaitFrame(): Long {
    val choreographer = Choreographer.getInstance()
    return suspendCancellableCoroutine { continuation ->
        val callback = Choreographer.FrameCallback { continuation.resume(it) }
        continuation.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
        choreographer.postFrameCallback(callback)
    }
}
