// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.os.Bundle
import android.os.Debug
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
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
import kotlin.coroutines.resume

private const val WATCHDOG_MS = 10_000L
private const val ALLOCATED_BYTES = "art.gc.bytes-allocated"

internal class MosaicTrialActivity : ComponentActivity() {
    private var trial: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = intent.getStringExtra("renderer")
        val renderer = SparseRenderer.entries.singleOrNull { it.label == label }
        val verify = intent.getBooleanExtra("verifyPixels", false)
        val record = intent.getBooleanExtra("telemetry", false)
        if (renderer == null || (record && verify)) {
            finish()
            return
        }
        val workload = showSparseMosaic(renderer)
        val size = workload.host.layoutParams
        workload.host.layoutParams = FrameLayout.LayoutParams(size.width, size.height, Gravity.CENTER)
        trial =
            lifecycleScope.launch {
                val telemetry = if (record) MosaicTelemetry(renderer.label) else null
                report(workload, verify, telemetry)
                finish()
            }
    }

    private suspend fun report(
        workload: SparseWorkload,
        verify: Boolean,
        telemetry: MosaicTelemetry?,
    ) {
        val label = workload.renderer.label
        val rows =
            withTimeoutOrNull(WATCHDOG_MS) {
                if (verify) {
                    workload.host.awaitLayout()
                    if (!workload.host.isHardwareAccelerated) return@withTimeoutOrNull null
                }
                if (telemetry == null) {
                    workload.observeStops(checkWindow = if (verify) window else null)
                } else {
                    telemetry.capture(window) { workload.observeStops(telemetry = telemetry) }
                }
            }
        when {
            verify && !workload.host.isHardwareAccelerated ->
                Log.e("MosaicTrialError", "Pixel check needs a hardware window")
            rows == null -> Log.e("MosaicTrialError", "Incomplete $label trial")
            verify -> Log.i("MosaicPixels", "Verified $label at four stops")
            else -> {
                for (row in rows) Log.i("MosaicTrial", row)
                telemetry?.emit { Log.i("MosaicTelemetry", it) }
            }
        }
    }

    override fun onStop() {
        trial?.cancel()
        if (!isFinishing) finish()
        super.onStop()
    }
}

private suspend fun SparseWorkload.observeStops(
    checkWindow: Window? = null,
    telemetry: MosaicTelemetry? = null,
): List<String>? {
    var valid = true
    val rows = mutableListOf<() -> String>()
    run { stop ->
        // Wait for traversal without measuring, invalidating or drawing the host ourselves.
        // Hardware may reuse a display list after the first draw.
        val requireDraw = stop == "start" || !host.isHardwareAccelerated
        var frame: Long
        do {
            frame = awaitFrame()
        } while (trace.work.placements == 0 || (requireDraw && trace.work.draws == 0))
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
    return if (valid) rows.map { it() } else null
}

private suspend fun View.awaitLayout() {
    while (!isAttachedToWindow || !isLaidOut) awaitFrame()
}

private suspend fun awaitFrame(): Long {
    val choreographer = Choreographer.getInstance()
    return suspendCancellableCoroutine { continuation ->
        val callback = Choreographer.FrameCallback { continuation.resume(it) }
        continuation.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
        choreographer.postFrameCallback(callback)
    }
}
