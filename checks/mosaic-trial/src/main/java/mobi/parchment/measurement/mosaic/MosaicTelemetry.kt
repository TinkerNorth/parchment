// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject

private const val FRAME_CAPACITY = 2048
private const val DRAIN_MS = 160L

internal class MosaicTelemetry(
    private val renderer: String,
    capacity: Int = FRAME_CAPACITY,
) : Window.OnFrameMetricsAvailableListener {
    private val intended = LongArray(capacity)
    private val vsync = LongArray(capacity)
    private val duration = LongArray(capacity)
    private val deadline = LongArray(capacity)
    private val dropped = IntArray(capacity)
    private var retained = 0
    private var previousVsync = 0L
    private var overflow = 0
    private var invalid = 0
    private var lost = 0L
    private val markers = linkedMapOf<String, Long>()
    private var before: Long? = null
    private var after: Long? = null
    private var pssAfterDrain = 0L

    suspend fun <T> capture(
        window: Window,
        observe: suspend () -> T,
    ): T {
        val thread = HandlerThread("MosaicFrames")
        thread.start()
        val rows: T
        try {
            window.addOnFrameMetricsAvailableListener(this, Handler(thread.looper))
            try {
                rows = observe()
                delay(DRAIN_MS)
            } finally {
                window.removeOnFrameMetricsAvailableListener(this)
            }
        } finally {
            thread.quitSafely()
        }
        pssAfterDrain =
            runInterruptible(Dispatchers.IO) {
                thread.join()
                Debug.getPss()
            }
        return rows
    }

    fun mark(
        stop: String,
        vsyncNs: Long,
        bytes: String? = null,
    ) {
        markers[stop] = vsyncNs
        val allocated = bytes?.toLongOrNull()?.takeIf { it >= 0L }
        if (stop == "start") before = allocated
        if (stop == "end") after = allocated
    }

    override fun onFrameMetricsAvailable(
        window: Window,
        metrics: FrameMetrics,
        dropCountSinceLastInvocation: Int,
    ) {
        record(
            metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
            metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP),
            metrics.getMetric(FrameMetrics.TOTAL_DURATION),
            metrics.getMetric(FrameMetrics.DEADLINE),
            dropCountSinceLastInvocation,
        )
    }

    fun record(
        intendedNs: Long,
        vsyncNs: Long,
        durationNs: Long,
        deadlineNs: Long,
        drops: Int,
    ) {
        lost += drops.coerceAtLeast(0)
        val badVsync = intendedNs <= 0L || vsyncNs < intendedNs || vsyncNs <= previousVsync
        val badDuration = durationNs <= 0L || deadlineNs <= 0L
        if (badVsync || badDuration || drops < 0) invalid++
        previousVsync = vsyncNs
        if (retained == vsync.size) {
            overflow++
            return
        }
        intended[retained] = intendedNs
        vsync[retained] = vsyncNs
        duration[retained] = durationNs
        deadline[retained] = deadlineNs
        dropped[retained] = drops
        retained++
    }

    fun emit(
        pss: Long = pssAfterDrain,
        publish: (String) -> Unit,
    ) {
        // Choreographer passes the adjusted VSYNC_TIMESTAMP, which can differ from the intended one.
        val window = markers.getValue("start") until markers.getValue("end")
        var inWindow = 0
        for (i in 0 until retained) {
            val included = vsync[i] in window
            if (included) inWindow++
            val sample =
                JSONObject()
                    .put("renderer", renderer)
                    .put("sequence", i)
                    .put("intendedVsyncNs", intended[i])
                    .put("vsyncNs", vsync[i])
                    .put("durationNs", duration[i])
                    .put("deadlineNs", deadline[i])
                    .put("droppedReports", dropped[i])
                    .put("inWindow", included)
            publish(sample.toString())
        }
        val complete = invalid == 0 && lost == 0L && overflow == 0 && coversMoves()
        val summary =
            JSONObject()
                .put("renderer", renderer)
                .put("markersNs", JSONObject(markers))
                .put("retainedReports", retained)
                .put("framesInWindow", inWindow)
                .put("invalidReports", invalid)
                .put("droppedReports", lost)
                .put("overflowReports", overflow)
                .put("frameDataComplete", complete)
                .put("artBytesBefore", before ?: JSONObject.NULL)
                .put("artBytesAfter", after ?: JSONObject.NULL)
                .put("artBytesDelta", allocationDelta() ?: JSONObject.NULL)
                .put("pssAfterDrainKiB", pss.takeIf { it > 0 } ?: JSONObject.NULL)
        publish(summary.toString())
    }

    private fun coversMoves(): Boolean {
        val ordered = listOf("start", "jump", "return", "restore", "end").map(markers::getValue)
        if (ordered.first() <= 0L || !ordered.zipWithNext().all { (left, right) -> left < right }) return false
        // A frame after the restore observation cannot establish coverage of the move to it.
        val moves = ordered.dropLast(1)
        return moves.zipWithNext().all { (from, to) -> (0 until retained).any { vsync[it] in from until to } }
    }

    private fun allocationDelta(): Long? {
        val start = before
        val end = after
        return if (start == null || end == null || end < start) null else end - start
    }
}
