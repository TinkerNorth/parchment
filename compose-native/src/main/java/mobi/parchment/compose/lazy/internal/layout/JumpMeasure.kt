// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.PackedTileLimit
import mobi.parchment.compose.lazy.internal.core.SafeMeasuredContent
import mobi.parchment.compose.lazy.internal.core.SpatialScrollEngine

internal fun GridMeasurePass.prepareJump(
    scope: LazyLayoutMeasureScope,
    state: ParchmentState,
    clip: Boolean,
    band: Int,
    requestedOffset: Long,
) {
    val offset = requestedOffset + state.scrollEngine.postJumpPixels
    val window = padding.window(bands, viewportSize.height, clip)
    preparedWindow = window
    val nearby = 2L * window.inner
    if (offset > nearby && offset <= PackedTileLimit.maxExtentPx(0).toLong() + bands.spacingPx) {
        // A tall band can contain this offset. Reuse its tiles if they are pinned or visible.
        val probe = ArrayDeque<SafeMeasuredContent>()
        measurePreparedBand(scope, band, probe, prepend = false)
        window.probeStart = spans.firstInBand(band, provider.itemCount)
        window.probe = probe
    }
    val first =
        window.jump(state.scrollEngine, band, offset) { index, prepend ->
            measurePreparedBand(scope, index, window.tiles, prepend)
            true
        }
    window.first = spans.firstInBand(first, provider.itemCount)
}

// Keep the requested row until its measured extent and the remaining tail are known.
// Reuse every placeable if a short tail requires rows before the requested one.
internal fun ListMeasurePass.prepareJump(
    scope: LazyLayoutMeasureScope,
    state: ParchmentState,
    clip: Boolean,
    position: Int,
    requestedOffset: Long,
) {
    val offset = requestedOffset + state.scrollEngine.postJumpPixels
    val inner = viewportMain - padding.beforePx - padding.afterPx
    val leading = state.candidateOverscanPx.toLong() + if (clip) 0 else padding.beforePx
    val minimumSpan = (surface.itemCount - position) * (1L + surface.spacingPx)
    val minimumTail = minimumSpan - surface.spacingPx
    val safeTail = leading == 0L && minimumTail >= inner && !surface.usesPrefix
    val aligned = offset == 0L && (position == 0 || safeTail)
    if (aligned && state.scrollEngine.postJumpPixels == 0L) return
    val window = padding.window(surface, viewportMain, clip, state.candidateOverscanPx.toLong())
    preparedWindow = window
    val nearby = 2L * inner
    if (offset > nearby && position < surface.itemCount - 1) {
        // A tall row can contain the offset. Keep the probe even if only focus or a header needs it.
        val tile = measureTile(scope, position)
        surface.observeMeasured(position, if (vertical) tile.height else tile.width)
        window.probeStart = position
        window.probe = listOf(tile)
    }
    var zeros = 0
    window.first =
        window.jump(state.scrollEngine, position, offset) { index, prepend ->
            zeros = if (prepareRow(scope, window, index, prepend)) 0 else zeros + 1
            zeros < MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS
        }
}

// Resolve the edge nearest the requested item so measuring the window leaves
// the distance between that edge and the request unchanged.
private fun ScrollWindow.landing(
    position: Int,
    offset: Long,
    drag: Long,
): Int =
    when {
        drag > 0L && surface.startOf(position) + offset <= drag ->
            surface.jumpAnchor(0, (drag - leading).coerceAtLeast(0L))
        offset < 0L && surface.startOf(position) + offset > 0L ->
            surface.jumpAnchor(position, offset + inner + trailing - 1L) + 1
        else -> {
            val start = if (offset > 0L) (offset - leading).coerceAtLeast(0L) else offset
            surface.jumpAnchor(position, start)
        }
    }

private fun ListExtentSurface.jumpAnchor(
    position: Int,
    offset: Long,
): Int {
    val wasPrefix = usesPrefix
    val index = firstIndexAt(startOf(position) + offset)
    return if (wasPrefix && !usesPrefix) firstIndexAt(startOf(position) + offset) else index
}

// For a distant drag off the end, estimate the new window before walking
// backwards. A nearby drag waits for the actual tail measurements below.
private fun ScrollWindow.afterDrag(
    position: Int,
    offset: Long,
    drag: Long,
    backward: Long,
): Long =
    when {
        drag > 0L -> maxOf(offset, drag - surface.startOf(position))
        drag < -backward -> minOf(offset, surface.totalContentExtent() - inner - surface.startOf(position) + drag)
        else -> offset
    }

private inline fun ScrollWindow.jump(
    engine: SpatialScrollEngine,
    position: Int,
    offset: Long,
    measure: (Int, Boolean) -> Boolean,
): Int {
    // Keep the actual row for nearby offsets and any negative offset that can
    // leave it visible through padding. Estimate across disjoint windows.
    val backward = maxOf(2L * inner, inner + trailing)
    val drag = engine.postJumpPixels
    val adjusted = if (drag == 0L) offset else afterDrag(position, offset, drag, backward)
    val local = adjusted in -backward..2L * inner
    val anchor = if (local) position else landing(position, adjusted, drag)
    // Missing prefix estimates can change every absolute start while measuring a row.
    val within =
        if (anchor == position) {
            adjusted
        } else {
            (surface.startOf(position) + adjusted).coerceAtLeast(0L) - surface.startOf(anchor)
        }
    var target = measureJumpForward(anchor, within, local, measure)
    val tail = surface.totalContentExtent() - surface.startOf(anchor)
    // A drag away from the end starts after the jump clamps, even if the last
    // unmeasured rows are shorter than estimated. Backfill that strip too.
    target = minOf(target, tail - inner + minOf(0L, drag))
    var needed = leading - target
    var first = anchor
    var available = 0L
    while (first > 0 && available < needed) {
        first--
        if (!measure(first, true)) break
        available += surface.extentOf(first).toLong() + surface.spacingPx
        // A tall estimated predecessor can collapse to a few pixels. Keep the
        // landing before the request while limiting how many hidden rows we visit.
        if (anchor - first == maxOf(inner, MAX_SKIPPED_ROWS) && available < -target - inner - trailing) {
            target = -available - inner - trailing
            needed = -target + leading
        }
    }
    // Reaching row zero can expose rows past a disjoint backward window whose
    // forward pass was empty. Fill the uncovered end before placement heals it.
    if (!local && first == 0 && target + inner + trailing <= 0L) {
        measureJumpForward(anchor, -surface.startOf(anchor), false, measure)
    }
    if (surface.usesPrefix) {
        // The final lookup itself can invalidate a sparse prefix. Resolve it before settling.
        val maximum = (surface.totalContentExtent() - inner).coerceAtLeast(0L)
        val query = (surface.startOf(anchor) + target).coerceIn(0L, maximum) - leading
        surface.firstIndexAt(query)
    }
    engine.updateBounds(surface.totalContentExtent() - inner)
    engine.setOffsetSilently(maxOf(drag, surface.startOf(anchor) + target))
    return first
}

private inline fun ScrollWindow.measureJumpForward(
    anchor: Int,
    offset: Long,
    local: Boolean,
    measure: (Int, Boolean) -> Boolean,
): Long {
    var target = offset
    var next = 0L
    var cursor = anchor
    // A distant backward jump starts immediately after the exposed window. Measuring
    // that next band would change the distance used to resolve the same request again.
    var needsRow = local || target + inner + trailing > 0L
    while (cursor < surface.itemCount && needsRow) {
        if (!measure(cursor, false)) break
        next += surface.extentOf(cursor).toLong() + surface.spacingPx
        cursor++
        // A distant estimate can collapse into one-pixel rows. Limit skipped work
        // before computing the final query so placement cannot repeat an unbounded walk.
        // Nearby requests are already bounded by two viewports, even with one-pixel rows.
        if (!local && cursor - anchor == maxOf(inner, MAX_SKIPPED_ROWS) && next < target - leading) {
            target = next + leading
        }
        needsRow = next < target + inner + trailing
    }
    return target
}
