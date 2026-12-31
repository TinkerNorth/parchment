// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.PackedTileLimit
import mobi.parchment.compose.lazy.internal.core.SafeMeasuredContent
import mobi.parchment.compose.lazy.internal.core.SpatialScrollEngine
import mobi.parchment.compose.lazy.internal.core.setJumpOffset

// Reuse the signed reading edge so a short tail fills back to the new
// leading edge on the first measure. Resizing must preserve subpixel input.
internal inline fun ParchmentState.prepareExpansion(
    count: Int,
    prepare: (Int, Long) -> Unit,
): Long {
    val saved = anchor
    if (saved == null || saved.position !in 0 until count) return 0L
    val offset = scrollEngine.offset
    scrollEngine.postJumpFraction = scrollEngine.fraction
    prepare(saved.position, -saved.edgeFromPadding.toLong())
    return scrollEngine.offset - offset
}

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
): Int {
    val atStart = drag > 0L && surface.startOf(position) + offset <= drag
    val fromEnd = !atStart && offset < 0L && surface.startOf(position) + offset > 0L
    val base = if (atStart) 0 else position
    val edge =
        when {
            atStart -> (drag - leading).coerceAtLeast(0L)
            fromEnd -> offset + inner + trailing - 1L
            offset > 0L -> (offset - leading).coerceAtLeast(0L)
            else -> offset
        }
    // A missing estimate invalidates the prefix and can change the base itself.
    val wasPrefix = surface.usesPrefix
    var index = surface.firstIndexAt(surface.startOf(base) + edge)
    if (wasPrefix && !surface.usesPrefix) index = surface.firstIndexAt(surface.startOf(base) + edge)
    return if (fromEnd) index + 1 else index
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
    val adjusted =
        when {
            drag > 0L && (drag > 2L * inner || offset < -backward) -> maxOf(offset, drag - surface.startOf(position))
            drag < -backward -> minOf(offset, surface.totalContentExtent() - inner - surface.startOf(position) + drag)
            else -> offset
        }
    val local = adjusted in -backward..2L * inner
    val anchor = if (local) position else landing(position, adjusted, drag)
    // Missing prefix estimates can change every absolute start while measuring a row.
    val within =
        if (anchor == position) {
            adjusted
        } else {
            (surface.startOf(position) + adjusted).coerceAtLeast(0L) - surface.startOf(anchor)
        }
    return fillJump(engine, anchor, within, local, measure)
}

private inline fun ScrollWindow.fillJump(
    engine: SpatialScrollEngine,
    anchor: Int,
    within: Long,
    local: Boolean,
    measure: (Int, Boolean) -> Boolean,
): Int {
    val drag = engine.postJumpPixels
    val backward = maxOf(2L * inner, inner + trailing)
    val movement = if (local && drag in -backward..2L * inner) drag else 0L
    val prepared = measureBeforeDrag(anchor, within, movement, measure)
    var destination = measureJumpForward(anchor, within, local, movement, measure)
    val tail = surface.totalContentExtent() - surface.startOf(anchor)
    // A drag away from the end starts after the jump clamps, even if the last
    // unmeasured rows are shorter than estimated. Backfill that strip too.
    var target = minOf(destination, tail - inner + minOf(0L, drag))
    var needed = leading - target
    var first = prepared
    var available = if (first == anchor) 0L else surface.startOf(anchor) - surface.startOf(first)
    val skipLimit = maxOf(inner, MAX_SKIPPED_ROWS)
    while (first > 0 && available < needed) {
        first--
        if (!measure(first, true)) break
        available += surface.extentOf(first).toLong() + surface.spacingPx
        // A tall estimated predecessor can collapse to a few pixels. Keep the
        // landing before the request while limiting how many hidden rows we visit.
        if (movement == 0L && anchor - first == skipLimit && available < -target - inner - trailing) {
            target = -available - inner - trailing
            destination = target
            needed = -target + leading
        }
    }
    // Reaching row zero can expose rows past a disjoint backward window whose
    // forward pass was empty. Fill the uncovered end before placement heals it.
    if (!local && first == 0 && target + inner + trailing <= 0L) {
        measureJumpForward(anchor, -surface.startOf(anchor), false, 0L, measure)
    }
    settleJump(engine, anchor, target, destination - drag)
    return first
}

private fun ScrollWindow.settleJump(
    engine: SpatialScrollEngine,
    anchor: Int,
    target: Long,
    requested: Long,
) {
    if (surface.usesPrefix) {
        // The final lookup itself can invalidate a sparse prefix. Resolve it before settling.
        val maximum = (surface.totalContentExtent() - inner).coerceAtLeast(0L)
        val query = (surface.startOf(anchor) + target).coerceIn(0L, maximum) - leading
        surface.firstIndexAt(query)
    }
    engine.updateBounds(surface.totalContentExtent() - inner)
    // Let the engine clamp the request and the drag separately. A clipped
    // whole-pixel movement must also discard its subpixel remainder.
    engine.setJumpOffset(surface.startOf(anchor) + requested)
}

// A forward drag can hide rows needed to locate the start of the original jump.
// Skip the probe if even one-pixel rows would leave the start out of reach.
private inline fun ScrollWindow.measureBeforeDrag(
    anchor: Int,
    offset: Long,
    movement: Long,
    measure: (Int, Boolean) -> Boolean,
): Int {
    val needed = movement - offset
    if (movement <= 0L || anchor * (1L + surface.spacingPx) >= needed) return anchor
    var first = anchor
    var available = 0L
    while (first > 0 && available < needed) {
        first--
        if (!measure(first, true)) break
        available += surface.extentOf(first).toLong() + surface.spacingPx
    }
    return first
}

private inline fun ScrollWindow.measureJumpForward(
    anchor: Int,
    offset: Long,
    local: Boolean,
    movement: Long,
    measure: (Int, Boolean) -> Boolean,
): Long {
    // A forward drag can hide row zero even when the request started there.
    var target = if (movement > 0L) maxOf(offset, movement - surface.startOf(anchor)) else offset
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
        if (!needsRow && -movement > trailing) {
            // Only look past the drag window if the original jump could clamp.
            // Remaining rows occupy at least a pixel apiece, plus spacing between rows.
            val minimumSpan = (surface.itemCount - cursor) * (1L + surface.spacingPx)
            needsRow = next + minimumSpan - surface.spacingPx < target + inner - movement
        }
    }
    return target
}
