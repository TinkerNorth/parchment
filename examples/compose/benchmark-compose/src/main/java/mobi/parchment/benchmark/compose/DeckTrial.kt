// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import mobi.parchment.benchmark.durationMs
import org.json.JSONObject
import kotlin.math.abs

private const val CYCLES = 10
private const val START_FRACTION = 0.2f
private const val COMMIT_EPSILON = 0.01f
private const val P95 = 0.95

internal class DeckTrial(
    scene: Scene,
    host: View,
) : TrialDriver(scene, host) {
    private val deck = scene.deck
    private val drag = intervals("drag", CYCLES * 2)
    private val settle = intervals("settle", CYCLES * 2)
    private val snapTimes = LongArray(CYCLES)
    private val undoTimes = LongArray(CYCLES)
    private var cycles = 0
    private var dismisses = 0
    private var undos = 0
    private var frames = 0

    override suspend fun prepare() {
        checkTop(0)
    }

    override suspend fun exercise() {
        for (cycle in 0 until CYCLES) {
            snapTimes[cycle] = peel(Peel.PARTIAL)
            checkTop(0)
            peel(Peel.COMMIT)
            checkTop(1)
            if (deck.canUndo) dismisses++
            val start = nextFrame()
            if (deck.undo()) undos++
            undoTimes[cycle] = nextFrame() - start
            checkTop(0)
            if (failure != null) break
            cycles++
        }
        expect(dismisses == CYCLES && undos == CYCLES, "Incomplete deck cycles")
        expect(scene.counts.recompositions == 0, "Deck recomposed existing cards")
    }

    private suspend fun peel(gesture: Peel): Long {
        val start = nextFrame()
        val down = SystemClock.uptimeMillis()
        val x = host.width * START_FRACTION
        touch(down, down, MotionEvent.ACTION_DOWN, x)
        for (frame in 1..gesture.frames) {
            nextFrame()
            val position = x + host.width * gesture.progress(frame)
            touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, position)
            frames++
        }
        val release = nextFrame()
        val error = abs(deck.swipeProgressX - gesture.distance)
        expect(deck.isDragging && error < COMMIT_EPSILON, "Peel missed requested distance")
        touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x + host.width * gesture.distance)
        drag.add(start, release)
        var end = nextFrame()
        while (deck.isDragging) end = nextFrame()
        settle.add(release, end)
        return end - release
    }

    private fun checkTop(expected: Int) {
        expect(deck.topIndex == expected && deck.dismissedCount == expected, "Incorrect deck top or history")
        expect(deck.swipeProgressX == 0f && deck.swipeProgressY == 0f, "Residual swipe")
    }

    override fun report(json: JSONObject) {
        super.report(json)
        json.put("itemCount", scene.data.itemCount)
        json.put("cycleCount", cycles)
        json.put("dismissCount", dismisses)
        json.put("undoCount", undos)
        json.put("dragFrames", frames)
        json.put("topIndex", deck.topIndex)
        json.put("residualOffsetPx", abs(deck.swipeProgressX) * host.width + abs(deck.swipeProgressY) * host.height)
        json.put("snapBackSettleMsP95", durationMs(snapTimes, cycles, P95))
        json.put("undoSettleMsP95", durationMs(undoTimes, cycles, P95))
        val measured = cycles > 0 && !json.isNull("allocatedBytes")
        val allocated = if (measured) json.getDouble("allocatedBytes") / cycles else null
        json.put("allocatedBytesPerCycle", allocated ?: JSONObject.NULL)
    }
}
