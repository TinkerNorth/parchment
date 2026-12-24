// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.measurement.mosaic

import android.graphics.Rect
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.Window
import kotlinx.coroutines.CompletableDeferred
import mobi.parchment.widget.adapterview.gridpatternview.SPARSE_BASE
import mobi.parchment.widget.adapterview.gridpatternview.SparseWorkload
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val QUIET_NS = 50_000_000L
private const val WIDTH = 96
private const val HEIGHT = 48

internal class SettledNavigation(
    private val runId: String,
    private val workload: SparseWorkload,
    private val window: Window,
    private val reject: (String) -> Unit,
) {
    private val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WATCHDOG_MS)
    private val released = CompletableDeferred<Long>()
    private var focused = false
    private var eligibleAfterMs = Long.MAX_VALUE
    private var down: Press? = null

    fun focusChanged(hasFocus: Boolean) {
        if (focused && !hasFocus) reject("Lost focus for $runId")
        focused = hasFocus
    }

    fun key(event: KeyEvent) {
        val receiptNs = System.nanoTime()
        val invalid = event.isCanceled || event.repeatCount != 0 || !workload.host.hasWindowFocus()
        val stale = event.downTime <= eligibleAfterMs || event.eventTime > TimeUnit.NANOSECONDS.toMillis(receiptNs)
        val closed = receiptNs >= deadlineNs || released.isCompleted
        val accepted = !invalid && !stale && !closed && accept(event, receiptNs)
        if (!accepted) {
            val times = "eligibleAfterMs=$eligibleAfterMs downMs=${event.downTime} eventMs=${event.eventTime}"
            reject("Rejected F12 for $runId action=${event.action} $times receiptNs=$receiptNs")
        }
    }

    private fun accept(
        event: KeyEvent,
        receiptNs: Long,
    ): Boolean {
        val press = down
        if (event.action == KeyEvent.ACTION_DOWN && press == null && event.eventTime == event.downTime) {
            down = Press(event.deviceId, event.downTime, receiptNs)
            return true
        }
        return press != null && press.matches(event, receiptNs) && release(press, event.eventTime, receiptNs)
    }

    private fun release(
        press: Press,
        upMs: Long,
        receiptNs: Long,
    ): Boolean {
        val record =
            metadata()
                .put("deviceId", press.deviceId)
                .put("downMs", press.downMs)
                .put("upMs", upMs)
                .put("downReceiptNs", press.receiptNs)
                .put("releasedNs", receiptNs)
        Log.i("MosaicRelease", record.toString())
        return released.complete(receiptNs)
    }

    suspend fun awaitStart(): Long? {
        while (!workload.isReady()) awaitFrame()
        focused = true
        window.awaitCommit()
        val committed = System.nanoTime()
        val callback = awaitFrame()
        val home = workload.initialWork()
        if (home == null || !confirmReady(committed, callback, home)) return null
        val acknowledgement = released.await()
        val intervening = awaitFrame()
        val start = awaitFrame()
        val later = start > acknowledgement && start > intervening && System.nanoTime() < deadlineNs
        return start.takeIf { later && workload.initialWork() == home }
    }

    private suspend fun confirmReady(
        committed: Long,
        callback: Long,
        home: List<Int>,
    ): Boolean {
        val first = stableUntil(callback, committed + 1L, home) ?: return false
        val last = stableUntil(first, first + QUIET_NS, home)
        if (last != null) reportReady(committed, callback, first, last)
        return last != null
    }

    private suspend fun stableUntil(
        first: Long,
        minimumNs: Long,
        home: List<Int>,
    ): Long? {
        var frame = first
        while (frame < minimumNs) {
            val next = awaitFrame()
            if (next <= frame || workload.initialWork() != home) return null
            frame = next
        }
        return frame
    }

    private fun reportReady(
        committed: Long,
        callback: Long,
        first: Long,
        last: Long,
    ) {
        val readyMs = SystemClock.uptimeMillis()
        val readyNs = System.nanoTime()
        eligibleAfterMs = maxOf(readyMs, TimeUnit.NANOSECONDS.toMillis(readyNs))
        val record =
            metadata()
                .put("committedNs", committed)
                .put("firstCallbackNs", callback)
                .put("firstStableNs", first)
                .put("lastStableNs", last)
                .put("quietNs", QUIET_NS)
                .put("readyMs", readyMs)
                .put("readyNs", readyNs)
        Log.i("MosaicReady", record.toString())
    }

    fun reportStart(startNs: Long) {
        Log.i("MosaicStart", metadata().put("startNs", startNs).toString())
    }

    private fun metadata() =
        JSONObject()
            .put("runId", runId)
            .put("pid", Process.myPid())
            .put("renderer", workload.renderer.label)

    private data class Press(
        val deviceId: Int,
        val downMs: Long,
        val receiptNs: Long,
    ) {
        fun matches(
            event: KeyEvent,
            nowNs: Long,
        ): Boolean {
            val sameKey = event.deviceId == deviceId && event.downTime == downMs
            val later = event.eventTime >= downMs && nowNs > receiptNs
            return event.action == KeyEvent.ACTION_UP && sameKey && later
        }
    }
}

private fun SparseWorkload.isReady(): Boolean {
    val attached = host.isAttachedToWindow && host.isHardwareAccelerated && host.hasWindowFocus()
    val measured = host.isLaidOut && host.measuredWidth == WIDTH && host.measuredHeight == HEIGHT
    val laidOut = host.width == WIDTH && host.height == HEIGHT && !host.isLayoutRequested
    val drawn = trace.work.measures > 0 && trace.work.placements > 0 && trace.work.draws > 0
    val sized = measured && laidOut
    return attached && sized && drawn
}

private fun SparseWorkload.initialWork(): List<Int>? {
    val tile = visible().entries.singleOrNull()
    val home = tile?.key == SPARSE_BASE && tile.value == Rect(0, 0, WIDTH, WIDTH)
    if (!isReady() || !home) return null
    val work = trace.work
    return listOf(
        work.reads,
        work.creates,
        work.binds,
        work.applies,
        work.measures,
        work.placements,
        work.draws,
        trace.active,
    )
}
