// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark.compose

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import org.json.JSONObject
import kotlin.math.abs

private const val VELOCITY_PX_PER_SECOND = 5_400f
private const val VELOCITY_SAMPLES = 6
private const val SAMPLE_INTERVAL_MS = 10L
private const val MILLIS_PER_SECOND = 1_000f
private const val FLING_START = 0.85f
private const val CENTER = 0.5f
private const val QUIET_FRAMES = 4

internal class FlingTrial(
    scene: Scene,
    host: View,
) : ScrollTrial(scene, host) {
    private var settled = false
    private var zMatchesCenter = false
    private var symmetric = false
    private var expanded = false
    private var error = Int.MAX_VALUE

    override suspend fun exercise() {
        drag()
        val before = state.scrollOffsetPixels
        if (workload == Workload.COVERFLOW) {
            fling(VELOCITY_PX_PER_SECOND)
            zMatchesCenter = checkZOrder()
            expect(zMatchesCenter, "Off-center top Z")
            expect(scene.counts.recompositions == 0, "CoverFlow recomposed existing items")
        } else {
            flingCarousel()
            inspectHero()
        }
        distance += state.scrollOffsetPixels - before
        settled = state.scrollOffsetPixels > before && !state.isScrollInProgress
        expect(settled, "Fling failed to advance or settle")
    }

    private fun checkZOrder(): Boolean {
        val info = state.layoutInfo
        val transform = ParchmentMotionTransformScope()
        val top =
            info.visibleItemsInfo.maxByOrNull { item ->
                val pose = checkNotNull(ParchmentMotionPose.compute(info, item.index))
                transform.reset()
                with(scene.coverFlow) { transform.evaluate(pose) }
                transform.zIndex
            } ?: return false
        error = info.visibleItemsInfo.minOf(::centerError)
        return info.visibleItemsInfo.size > 1 && centerError(top) == error && error <= ALLOWED_ERROR_PX
    }

    private fun centerError(item: ParchmentItemInfo): Int =
        abs(item.offset.x * 2 + item.size.width - state.layoutInfo.viewportSize.width) / 2

    // The carousel owns its focal snap behavior. Feed it a real velocity history via Compose's input pipeline.
    private suspend fun flingCarousel() {
        val first = SystemClock.uptimeMillis() - VELOCITY_SAMPLES * SAMPLE_INTERVAL_MS
        val x = host.width * FLING_START
        val step = VELOCITY_PX_PER_SECOND * SAMPLE_INTERVAL_MS / MILLIS_PER_SECOND
        touch(first, first, MotionEvent.ACTION_DOWN, x)
        for (index in 1..VELOCITY_SAMPLES) {
            touch(first, first + index * SAMPLE_INTERVAL_MS, MotionEvent.ACTION_MOVE, x - index * step)
        }
        touch(first, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x - VELOCITY_SAMPLES * step)
        var quiet = 0
        while (quiet < QUIET_FRAMES) {
            val offset = state.scrollOffsetPixels
            nextFrame()
            quiet = if (state.isScrollInProgress || offset != state.scrollOffsetPixels) 0 else quiet + 1
        }
    }

    private fun inspectHero() {
        val visible = state.layoutInfo.visibleItemsInfo
        val hero = visible.minByOrNull(::centerError) ?: return
        error = centerError(hero)
        val left = visible.find { it.index == hero.index - 1 }
        val right = visible.find { it.index == hero.index + 1 }
        symmetric = left != null && right != null && abs(left.size.width - right.size.width) <= ALLOWED_ERROR_PX
        expanded = scene.expanded(hero.index)
        expect(symmetric && expanded && error <= ALLOWED_ERROR_PX, "Carousel missed focal slot")
    }

    override fun report(json: JSONObject) {
        super.report(json)
        json.put("dragFrames", frames)
        json.put("flingSettled", settled)
        if (workload == Workload.COVERFLOW) {
            json.put("topZMatchesCenter", zMatchesCenter)
            json.put("centerErrorPx", error)
        } else {
            json.put("preferredCardWidthPx", px(scene.preferredWidthDp))
            json.put("cardCornerRadiusPx", px(MASK_RADIUS_DP))
            json.put("focalErrorPx", error)
            json.put("symmetricPreviews", symmetric)
            json.put("heroExpanded", expanded)
        }
    }
}

internal fun Scene.expanded(index: Int): Boolean {
    val mask = masks.getOrNull(index)?.value ?: return false
    return mask.fullExtentPx > 0 && mask.fullExtentPx == mask.exposedExtentPx
}

internal fun TrialDriver.touch(
    down: Long,
    time: Long,
    action: Int,
    x: Float,
) {
    val event = MotionEvent.obtain(down, time, action, x, host.height * CENTER, 0)
    event.source = InputDevice.SOURCE_TOUCHSCREEN
    try {
        expect(host.dispatchTouchEvent(event), "Unhandled touch")
    } finally {
        event.recycle()
    }
}
