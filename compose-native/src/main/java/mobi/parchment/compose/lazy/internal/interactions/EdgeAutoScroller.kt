// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.interactions

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ViewportItemMetrics

/** A drag owns a frame loop only while near an edge that can still scroll. */
internal class EdgeAutoScroller(
    private val step: Step,
) {
    fun interface Step {
        fun advance(elapsedNanos: Long): Float
    }

    private var job: Job? = null

    fun update(
        scope: CoroutineScope,
        speed: Float,
    ) {
        if (speed == 0f) {
            stop()
        } else if (job?.isActive != true) {
            job =
                scope.launch {
                    var last = withFrameNanos { it }
                    while (true) {
                        val now = withFrameNanos { it }
                        if (now > last && step.advance(now - last) == 0f) break
                        last = now
                    }
                }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    companion object {
        private const val MAX_FRAME_NANOS = 32_000_000L
        private const val NANOS_PER_SECOND = 1_000_000_000f

        fun speed(
            state: ParchmentState,
            position: Float,
            zone: Float,
            maxSpeed: Float,
        ): Float =
            computeQuadraticEdgeAutoScrollSpeed(
                position,
                ViewportItemMetrics.viewportMainExtent(state.layoutInfo),
                zone,
                maxSpeed,
            )

        /** Returns physical movement so a lifted item can compensate for the same visual distance. */
        fun scroll(
            state: ParchmentState,
            direction: LayoutDirection,
            speed: Float,
            elapsedNanos: Long,
        ): Float {
            if (speed == 0f || elapsedNanos <= 0L) return 0f
            val info = state.layoutInfo
            val reversed =
                CircularVirtualSpace.isEffectiveReverseScrolling(info.orientation, info.reverseLayout, direction)
            val delta = speed * (elapsedNanos.coerceAtMost(MAX_FRAME_NANOS) / NANOS_PER_SECOND)
            val consumed = state.dispatchRawDelta(if (reversed) -delta else delta)
            return if (reversed) -consumed else consumed
        }
    }
}

internal fun computeQuadraticEdgeAutoScrollSpeed(
    positionPx: Float,
    viewportExtentPx: Int,
    zonePx: Float,
    maxSpeedPxPerSec: Float,
): Float {
    val zone = minOf(zonePx, viewportExtentPx / 2f)
    val invalid = zone <= 0f || !zonePx.isFinite() || !positionPx.isFinite()
    if (invalid || maxSpeedPxPerSec <= 0f || !maxSpeedPxPerSec.isFinite()) return 0f
    val leading = positionPx < zone
    val distance = if (leading) positionPx else viewportExtentPx - positionPx
    val proximity = (1f - distance / zone).coerceIn(0f, 1f)
    return (if (leading) -maxSpeedPxPerSec else maxSpeedPxPerSec) * proximity * proximity
}
