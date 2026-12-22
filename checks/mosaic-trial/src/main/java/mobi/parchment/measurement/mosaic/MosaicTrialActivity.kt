// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.os.Bundle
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

internal class MosaicTrialActivity : ComponentActivity() {
    private var trial: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = intent.getStringExtra("renderer")
        val renderer = SparseRenderer.entries.singleOrNull { it.label == label }
        if (renderer == null) {
            finish()
            return
        }
        val workload = showSparseMosaic(renderer)
        val size = workload.host.layoutParams
        workload.host.layoutParams = FrameLayout.LayoutParams(size.width, size.height, Gravity.CENTER)
        trial =
            lifecycleScope.launch {
                val verify = intent.getBooleanExtra("verifyPixels", false)
                report(workload, verify)
                finish()
            }
    }

    private suspend fun report(
        workload: SparseWorkload,
        verify: Boolean,
    ) {
        val label = workload.renderer.label
        val rows =
            withTimeoutOrNull(WATCHDOG_MS) {
                if (verify) {
                    workload.host.awaitLayout()
                    if (!workload.host.isHardwareAccelerated) return@withTimeoutOrNull null
                }
                workload.observeStops(if (verify) window else null)
            }
        when {
            verify && !workload.host.isHardwareAccelerated ->
                Log.e("MosaicTrialError", "Pixel check needs a hardware window")
            rows == null -> Log.e("MosaicTrialError", "Incomplete $label trial")
            verify -> Log.i("MosaicPixels", "Verified $label at four stops")
            else -> for (row in rows) Log.i("MosaicTrial", row)
        }
    }

    override fun onStop() {
        trial?.cancel()
        if (!isFinishing) finish()
        super.onStop()
    }
}

private suspend fun SparseWorkload.observeStops(checkWindow: Window?): List<String>? {
    var valid = true
    val rows = mutableListOf<String>()
    run { stop ->
        // Wait for traversal without measuring, invalidating or drawing the host ourselves.
        // Hardware may reuse a display list after the first draw.
        val requireDraw = stop == "start" || !host.isHardwareAccelerated
        do {
            awaitFrame()
        } while (trace.work.placements == 0 || (requireDraw && trace.work.draws == 0))
        val (id, rect) = visible().entries.single()
        if (checkWindow == null) {
            rows += trace.work.report(renderer.label, stop, id, rect, trace.active)
        } else if (!checkWindow.checkTile(host, stop)) {
            valid = false
            Log.e("MosaicTrialError", "Pixel mismatch for ${renderer.label} at $stop")
        }
        MosaicAnchor(id, Math.toIntExact(id - SPARSE_BASE), rect.top)
    }
    return rows.takeIf { valid }
}

private suspend fun View.awaitLayout() {
    while (!isAttachedToWindow || !isLaidOut) awaitFrame()
}

private suspend fun awaitFrame() {
    val choreographer = Choreographer.getInstance()
    suspendCancellableCoroutine { continuation ->
        val callback = Choreographer.FrameCallback { continuation.resume(Unit) }
        continuation.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
        choreographer.postFrameCallback(callback)
    }
}
