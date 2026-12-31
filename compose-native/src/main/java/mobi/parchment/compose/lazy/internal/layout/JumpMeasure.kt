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
    offset: Long,
) {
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
    offset: Long,
) {
    val inner = viewportMain - padding.beforePx - padding.afterPx
    val leading = state.candidateOverscanPx.toLong() + if (clip) 0 else padding.beforePx
    val minimumTail = (surface.itemCount - position) * (1L + surface.spacingPx) - surface.spacingPx
    val safeTail = leading == 0L && minimumTail >= inner && !surface.usesPrefix
    if (offset == 0L && (position == 0 || safeTail)) return
    val window = padding.window(surface, viewportMain, clip, state.candidateOverscanPx.toLong())
    preparedWindow = window
    val nearby = 2L * inner
    if (offset > nearby) {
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
): Int {
    if (offset < 0L && surface.startOf(position) + offset > 0L) {
        val end = offset + inner + trailing
        return surface.jumpAnchor(position, end - 1L) + 1
    }
    val start = if (offset > 0L) (offset - leading).coerceAtLeast(0L) else offset
    return surface.jumpAnchor(position, start)
}

private fun ListExtentSurface.jumpAnchor(
    position: Int,
    offset: Long,
): Int {
    val wasPrefix = usesPrefix
    val index = firstIndexAt(startOf(position) + offset)
    return if (wasPrefix && !usesPrefix) firstIndexAt(startOf(position) + offset) else index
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
    val local = offset in -backward..2L * inner
    val anchor = if (local) position else landing(position, offset)
    // Missing prefix estimates can change every absolute start while measuring a row.
    val within =
        if (anchor == position) {
            offset
        } else {
            (surface.startOf(position) + offset).coerceAtLeast(0L) - surface.startOf(anchor)
        }
    var target = measureJumpForward(anchor, within, local, measure)
    val tail = surface.totalContentExtent() - surface.startOf(anchor)
    var needed = maxOf(-target, inner - tail) + leading
    var first = anchor
    var available = 0L
    while (first > 0 && available < needed) {
        first--
        if (!measure(first, true)) break
        available += surface.extentOf(first).toLong() + surface.spacingPx
        // A tall estimated predecessor can collapse to a few pixels. Keep the
        // landing before the request while limiting how many hidden rows we visit.
        if (!local && anchor - first == maxOf(inner, MAX_SKIPPED_ROWS) && available < -target - inner - trailing) {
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
    engine.setOffsetSilently(surface.startOf(anchor) + target)
    return first
}

private inline fun ScrollWindow.measureJumpForward(
    anchor: Int,
    offset: Long,
    local: Boolean,
    measure: (Int, Boolean) -> Boolean,
): Long {
    var target = offset
    val margin = if (local) 0L else leading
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
        if (cursor - anchor == maxOf(inner, MAX_SKIPPED_ROWS) && next < target - margin) target = next + margin
        needsRow = next < target + inner + trailing
    }
    return target
}
