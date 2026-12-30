// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import android.view.View
import org.json.JSONObject
import kotlin.math.abs

private const val STEP_DP = 18
private const val MIDDLE = 5_000
private const val NEAR_END = 9_950
private const val NEAR_START = 50
private const val CORE_FLING_PX_PER_SECOND = 6_500f
private const val FLING_COUNT = 3
private const val APPEND_COUNT = 1_000
private const val REFLOW_COUNT = 2
private const val MAX_LAYOUT_FRAMES = 8
internal const val ALLOWED_ERROR_PX = 2

internal abstract class ScrollTrial(
    scene: Scene,
    host: View,
) : TrialDriver(scene, host) {
    private val scroll = intervals("scroll", 1)
    protected var frames = 0
    protected var distance = 0L

    protected suspend fun drag() {
        val start = state.scrollOffsetPixels
        val step = px(STEP_DP).toFloat()
        val first = nextFrame()
        state.scroll {
            repeat(workload.scrollFrames) {
                expect(abs(scrollBy(step) - step) <= 1f, "Scroll stopped early")
                frames++
                nextFrame()
            }
        }
        scroll.add(first, nextFrame())
        distance = state.scrollOffsetPixels - start
        expect(distance > 0L, "Stationary drag")
    }

    protected suspend fun fling(velocity: Float) {
        val before = state.scrollOffsetPixels
        state.scroll { with(scene.fling) { performFling(velocity) } }
        nextFrame()
        expect(state.scrollOffsetPixels > before, "Stationary fling")
    }

    override fun report(json: JSONObject) {
        super.report(json)
        json.put("scrollFrames", frames)
        json.put("scrollDistancePx", distance)
    }
}

internal class CoreTrial(
    scene: Scene,
    host: View,
) : ScrollTrial(scene, host) {
    private val targets = intArrayOf(MIDDLE, NEAR_END, NEAR_START)
    private val attachmentMatchesTrial: Boolean
        get() = scene.trial.tracked == (scene.playback != null) && scene.trial.tracked == (scene.viewability != null)
    private var flings = 0
    private var jumps = 0
    private var maxJumpFrames = 0
    private var measuredEvents = 0
    private var measuredPlaybackIndex: Int? = null
    private var measuredAttachment = false

    override suspend fun exercise() {
        expect(attachmentMatchesTrial, "Tracker attachment mismatch")
        drag()
        repeat(FLING_COUNT) {
            fling(CORE_FLING_PX_PER_SECOND)
            flings++
        }
        expect(scene.counts.recompositions == 0, "Existing items recomposed while scrolling")
        state.scrollToItem(0)
        nextFrame()
        expect(state.firstVisibleItemIndex == 0, "Failed to reset to start")
        for (target in targets) {
            state.scrollToItem(target)
            val elapsed = awaitLayout { state.layoutInfo.visibleItemsInfo.any { it.index == target } }
            maxJumpFrames = maxOf(elapsed, maxJumpFrames)
            expect(elapsed == 1, "Jump missed its first frame")
            jumps++
        }
    }

    override fun captureMeasurements() {
        super.captureMeasurements()
        measuredEvents = scene.viewabilityEvents
        measuredPlaybackIndex = scene.playback?.activePlaybackIndex
        measuredAttachment = scene.playback != null && scene.viewability != null
        expect(attachmentMatchesTrial, "Tracker attachment changed")
        expect(scene.trial.tracked == (measuredEvents > 0), "Unexpected measured tracker activity")
    }

    override fun report(json: JSONObject) {
        super.report(json)
        json.put("flingCount", flings)
        json.put("jumpCount", jumps)
        json.put("maxJumpFrames", maxJumpFrames)
        json.put("trackersAttached", measuredAttachment)
        json.put("trackerWindowMeasured", true)
        json.put("viewabilityEvents", measuredEvents)
        json.put("playbackIndex", measuredPlaybackIndex ?: JSONObject.NULL)
    }
}

internal class GalleryTrial(
    scene: Scene,
    host: View,
) : ScrollTrial(scene, host) {
    private val reflow = intervals("reflow", REFLOW_COUNT)
    private val append = intervals("append", 1)
    private var drift = 0

    override suspend fun exercise() {
        expect(state.layoutInfo.viewportSize.width == WIDE_PX, "Initial width mismatch")
        drag()
        resize(NARROW_PX)
        resize(WIDE_PX)
        val start = nextFrame()
        val expanded = workload.count + APPEND_COUNT
        scene.data = TrialData(expanded)
        awaitLayout { state.layoutInfo.totalItemsCount == expanded }
        append.add(start, nextFrame())
        expect(state.layoutInfo.totalItemsCount == expanded, "Append missing")
    }

    private suspend fun resize(width: Int) {
        val first = state.firstVisibleItemIndex
        val anchor = state.layoutInfo.visibleItemsInfo.find { it.index == first }
        val start = nextFrame()
        scene.widthPx = width
        awaitLayout { state.layoutInfo.viewportSize.width == width }
        reflow.add(start, nextFrame())
        val measured = state.layoutInfo.viewportSize.width
        expect(measured == width, "Expected $width px but measured $measured px")
        val restored = state.layoutInfo.visibleItemsInfo.find { it.key == anchor?.key }
        if (anchor == null || restored == null) {
            expect(false, "Lost anchor during reflow")
        } else {
            drift = maxOf(drift, abs(anchor.offset.y - restored.offset.y))
            expect(drift <= ALLOWED_ERROR_PX, "Reflow anchor drift")
        }
    }

    override fun report(json: JSONObject) {
        super.report(json)
        json.put("reflowCount", reflow.count)
        json.put("anchorDriftPx", drift)
    }
}

private suspend inline fun awaitLayout(ready: () -> Boolean): Int {
    var elapsed = 0
    do {
        nextFrame()
        elapsed++
    } while (!ready() && elapsed < MAX_LAYOUT_FRAMES)
    return elapsed
}
