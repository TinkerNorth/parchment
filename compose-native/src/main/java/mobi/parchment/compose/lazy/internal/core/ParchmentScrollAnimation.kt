// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.ScrollScope
import mobi.parchment.compose.lazy.ParchmentState
import kotlin.math.abs

private const val DEFAULT_GLIDE_VIEWPORT_PX = 800
private const val GLIDE_VIEWPORT_MULTIPLIER = 2L
private const val MAX_CONVERGENCE_PASSES = 2

// Return the last correction to the caller. A pixel-only jump cannot distinguish
// a newly measured target from a row above it when preserving the leading edge.
internal suspend fun ScrollScope.animateToTarget(
    state: ParchmentState,
    target: Long,
    viewportExtent: Int,
    resolveTarget: (() -> Long?)? = null,
): Long? {
    val scrollEngine = state.scrollEngine
    val glideSpan = viewportExtent.coerceAtLeast(DEFAULT_GLIDE_VIEWPORT_PX).toLong() * GLIDE_VIEWPORT_MULTIPLIER
    var desiredTarget = target
    var pass = 0
    var converged = false
    while (pass <= MAX_CONVERGENCE_PASSES && !converged) {
        var currentTarget = desiredTarget.coerceIn(0L, scrollEngine.maximum)
        val totalDelta = currentTarget - scrollEngine.offset
        if (abs(totalDelta) > glideSpan) {
            val approach = if (totalDelta > 0L) currentTarget - glideSpan else currentTarget + glideSpan
            state.programmaticJumpGeneration++
            scrollEngine.jumpTo(approach)
            val jumpRebase = scrollEngine.offset - approach
            if (jumpRebase != 0L) {
                currentTarget =
                    (resolveTarget?.invoke() ?: (currentTarget + jumpRebase))
                        .coerceIn(0L, scrollEngine.maximum)
            }
        }
        if (currentTarget != scrollEngine.offset) {
            currentTarget = runGlideAnimation(scrollEngine, currentTarget, resolveTarget)
        }
        val refreshed = resolveTarget?.invoke()
        val liveTarget = (refreshed ?: currentTarget).coerceIn(0L, scrollEngine.maximum)
        val withinPixel = abs(liveTarget - scrollEngine.offset) <= 1L
        if (liveTarget == scrollEngine.offset) {
            converged = true
        } else if (refreshed == null || pass >= MAX_CONVERGENCE_PASSES || withinPixel) {
            state.programmaticJumpGeneration++
            return liveTarget
        } else {
            desiredTarget = refreshed
            pass++
        }
    }
    return null
}

private suspend fun ScrollScope.runGlideAnimation(
    scrollEngine: SpatialScrollEngine,
    initialTarget: Long,
    resolveTarget: (() -> Long?)?,
): Long {
    var currentTarget = initialTarget
    val remaining = (currentTarget - scrollEngine.offset).toFloat()
    var previous = 0f
    var lastOffset = scrollEngine.offset
    animate(initialValue = 0f, targetValue = remaining) { value, _ ->
        val asyncRebase = scrollEngine.offset - lastOffset
        if (asyncRebase != 0L) {
            currentTarget =
                (resolveTarget?.invoke() ?: (currentTarget + asyncRebase))
                    .coerceIn(0L, scrollEngine.maximum)
        }
        val beforeStep = scrollEngine.offset
        val consumed = scrollBy(value - previous)
        previous += consumed
        val actualStep = scrollEngine.offset - beforeStep
        val syncRebase = if (actualStep != 0L) actualStep - scrollEngine.lastConsumedPixels else 0L
        if (syncRebase != 0L) {
            currentTarget =
                (resolveTarget?.invoke() ?: (currentTarget + syncRebase))
                    .coerceIn(0L, scrollEngine.maximum)
        }
        lastOffset = scrollEngine.offset
    }
    val postAsyncRebase = scrollEngine.offset - lastOffset
    if (postAsyncRebase != 0L) {
        currentTarget =
            (resolveTarget?.invoke() ?: (currentTarget + postAsyncRebase))
                .coerceIn(0L, scrollEngine.maximum)
    }
    return currentTarget
}
