// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import mobi.parchment.benchmark.durationMs
import mobi.parchment.benchmark.isTvRateAllowed
import mobi.parchment.compose.lazy.ParchmentState
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

private const val PRESSES = 100
private const val CADENCE_NS = 60_000_000L
private const val RESTORES = 5
private const val SETTLE_FRAMES = 5
private const val P50 = 0.50
private const val P95 = 0.95

internal class TvTrial(
    scene: Scene,
    host: View,
) : TrialDriver(scene, host) {
    private val shelves = scene.trial.arm == "shelves"
    private val carousel = scene.trial.arm == "carousel"
    private val horizontal = shelves || carousel
    private val row: ParchmentState get() = if (shelves) scene.shelves[0] else state
    private val times = LongArray(PRESSES)
    private var peakVote: Float? = null
    private var moves = 0
    private var presses = 0
    private var losses = 0
    private var restores = 0
    private var lastRepeatedIndex = -1
    private var advanced = false
    private var measures = 0
    private var error = Int.MAX_VALUE

    override suspend fun prepare() {
        expect(!host.isInTouchMode, "D-pad requires non-touch input")
        expect(scene.initialFocus.requestFocus(), "Cannot focus first item")
        nextFrame()
        expect(scene.focusedIndex == 0, "Missing initial focus")
    }

    override suspend fun exercise() {
        repeatKeys()
        awaitSettled()
        checkPivot()
        if (shelves) restoreShelves()
        val before = row.scrollOffsetPixels
        val prior = scene.measures
        tap(KeyEvent.KEYCODE_PAGE_DOWN)
        awaitSettled()
        measures = scene.measures - prior
        advanced = row.scrollOffsetPixels > before
        expect(advanced, "PageDown did not move")
        expect(losses == 0, "Lost focus")
    }

    private suspend fun repeatKeys() {
        val key = if (horizontal) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN
        val first = nextFrame()
        val down = SystemClock.uptimeMillis()
        var frame = first
        var firstMiss = -1
        var missedAt = -1
        val step = if (scene.trial.arm == "grid") COLUMN_COUNT else 1
        repeat(PRESSES) { index ->
            val previous = scene.focusedIndex
            val start = frame
            key(down, KeyEvent.ACTION_DOWN, key, index)
            presses++
            val deadline = first + presses * CADENCE_NS
            var acquired = false
            do {
                frame = observe()
                if (!acquired && scene.focusedIndex == previous + step) {
                    times[moves++] = frame - start
                    acquired = true
                }
            } while (frame < deadline)
            if (!acquired && firstMiss < 0) {
                firstMiss = index
                missedAt = previous
            }
        }
        lastRepeatedIndex = scene.focusedIndex
        key(down, KeyEvent.ACTION_UP, key, 0)
        expect(
            moves == PRESSES && lastRepeatedIndex == PRESSES * step,
            "Held key moved $moves/$PRESSES times. First missed repeat $firstMiss " +
                "at $missedAt, final index ${scene.focusedIndex}",
        )
    }

    private suspend fun observe(): Long {
        val frame = nextFrame()
        if (host.findFocus() == null || scene.focusedIndex < 0) losses++
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val vote = host.requestedFrameRate
            if (vote.isFinite()) {
                peakVote = maxOf(peakVote ?: vote, vote)
                val panelHz = host.display?.refreshRate ?: Float.NaN
                expect(isTvRateAllowed(vote, panelHz), "High TV frame rate vote")
            }
        }
        return frame
    }

    private suspend fun awaitSettled() {
        var quiet = 0
        while (quiet < SETTLE_FRAMES) {
            val offset = row.scrollOffsetPixels
            observe()
            quiet = if (offset == row.scrollOffsetPixels && !row.isScrollInProgress) quiet + 1 else 0
        }
    }

    private fun checkPivot() {
        val info = row.layoutInfo
        val focused = info.visibleItemsInfo.find { it.index == scene.focusedIndex }
        if (focused != null) {
            val offset = if (horizontal) focused.offset.x else focused.offset.y
            val size = if (horizontal) focused.size.width else focused.size.height
            val extent = if (horizontal) info.viewportSize.width else info.viewportSize.height
            error =
                if (carousel) {
                    expect(scene.expanded(focused.index), "Focused card still cropped")
                    abs(offset * 2 + size - extent) / 2
                } else {
                    val shift = tvPivot.calculateScrollDistance(offset.toFloat(), size.toFloat(), extent.toFloat())
                    abs(shift).roundToInt()
                }
        }
        expect(error <= ALLOWED_ERROR_PX, "Missed focus pivot")
    }

    private suspend fun restoreShelves() {
        val target = scene.focusedIndex
        repeat(RESTORES) {
            tap(KeyEvent.KEYCODE_DPAD_DOWN)
            expect(scene.focusedShelf == 1, "Missed second shelf")
            tap(KeyEvent.KEYCODE_DPAD_UP)
            if (scene.focusedShelf == 0 && target == scene.focusedIndex) restores++
        }
        expect(restores == RESTORES, "Did not restore shelf focus")
    }

    private suspend fun tap(code: Int) {
        val now = SystemClock.uptimeMillis()
        key(now, KeyEvent.ACTION_DOWN, code, 0)
        key(now, KeyEvent.ACTION_UP, code, 0)
        observe()
    }

    private fun key(
        down: Long,
        action: Int,
        code: Int,
        repeat: Int,
    ) {
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(down, now, action, code, repeat, 0, 0, 0, 0, InputDevice.SOURCE_DPAD)
        host.dispatchKeyEvent(event)
    }

    override fun report(json: JSONObject) {
        super.report(json)
        json.put("repeatCount", presses)
        json.put("focusMoves", moves)
        json.put("lastRepeatedIndex", lastRepeatedIndex)
        json.put("focusLossCount", losses)
        json.put("restoreCount", restores)
        json.put("pageAdvanced", advanced)
        json.put("beyondBoundsRemeasureCount", measures)
        json.put("pivotErrorPx", error)
        json.put("arrVoteHz", peakVote ?: JSONObject.NULL)
        json.put("keyEventToFocusSettleMsP50", durationMs(times, moves, P50))
        json.put("keyEventToFocusSettleMsP95", durationMs(times, moves, P95))
    }
}
