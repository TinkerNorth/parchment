// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SafeMeasuredContent
import mobi.parchment.compose.lazy.internal.core.SpatialScrollEngine

// With one-pixel rows this covers the default list and grid estimate.
private const val MAX_SKIPPED_ROWS = GridBandMeasurements.ESTIMATE

internal fun ParchmentState.needsScrollWindow(previousOffset: Long?): Boolean =
    scrollEngine.pendingMotion != null && previousOffset == scrollEngine.offset - scrollEngine.lastConsumedPixels

internal fun ParchmentState.recordScrollWindow(
    viewport: Int,
    padding: ResolvedContentPadding,
    remaining: Int,
    circular: Boolean = false,
) {
    // An overlapping scroll keeps a measured leading row. A short tail can still
    // move the end backwards if the remaining items would fit in the new strip.
    val inner = (viewport - padding.beforePx - padding.afterPx).toLong()
    val forward = if (remaining > 0) minOf(inner, remaining.toLong()) else inner
    val leading = padding.beforePx.toLong() + candidateOverscanPx
    val limit = (anchor?.edgeFromPadding ?: 0) + leading - 1L
    scrollEngine.forwardThreshold = if (circular) Long.MAX_VALUE else forward
    scrollEngine.backwardThreshold = if (circular) Long.MIN_VALUE else limit.coerceIn(-inner, -1L)
}

private class ScrollWindow(
    private val surface: ListExtentSurface,
    private val inner: Int,
    private val leading: Long,
    private val trailing: Long,
) {
    val tiles = ArrayDeque<SafeMeasuredContent>()
    var silentShift = 0L

    // Compute the window before emitting positions or animation inputs. Keep every
    // placeable, including skipped items that focus or sticky headers may still use.
    inline fun prepare(
        engine: SpatialScrollEngine,
        previous: Int,
        measure: (Int, Boolean) -> Boolean,
    ): Int {
        val delta = engine.lastConsumedPixels
        val overlapping = delta < 0L && delta > -inner && previous in 1 until surface.itemCount
        if (overlapping) return backfill(engine, previous, measure)
        var target = engine.offset
        var first = surface.firstIndexAt(target - leading)
        var cursor = first
        do {
            if (!measure(cursor, false)) break
            cursor++
            val next = surface.startOf(cursor)
            if (cursor - first == MAX_SKIPPED_ROWS && next < target - leading) {
                target = next + leading
            }
        } while (cursor < surface.itemCount && next < target + inner + trailing)

        var maximum = surface.totalContentExtent() - inner
        while (first > 0 && surface.startOf(first) > minOf(maximum, target) - leading) {
            first--
            if (!measure(first, true)) break
            maximum = surface.totalContentExtent() - inner
        }
        settle(engine, maximum.coerceAtLeast(0L), target)
        return first
    }

    private fun settle(
        engine: SpatialScrollEngine,
        maximum: Long,
        target: Long,
    ) {
        if (engine.lastConsumedPixels > 0L) {
            val limit = minOf(maximum, target)
            val excess = engine.offset - limit
            if (excess > 0L || (engine.offset == maximum && engine.fraction > 0.0)) {
                engine.pendingMotion?.limit((engine.lastConsumedPixels - excess).coerceAtLeast(0L))
                if (target < maximum) engine.updateBounds(limit)
            }
            engine.updateBounds(maximum)
        } else {
            // Shrinking estimates after a backward seek can move the entire
            // trailing window. Keep that change separate from the scroll.
            val before = engine.offset
            engine.updateBounds(maximum)
            if (target < engine.offset) engine.setOffsetSilently(target)
            silentShift = engine.offset - before
        }
    }

    // For a smaller backward scroll the old anchor is still on screen. Keep
    // its coordinate and measure preceding rows until they cover the new strip.
    private inline fun backfill(
        engine: SpatialScrollEngine,
        previous: Int,
        measure: (Int, Boolean) -> Boolean,
    ): Int {
        val start = surface.startOf(previous)
        val needed = start - engine.offset + leading
        if (needed > leading + inner + trailing) return previous
        var first = previous
        var available = 0L
        while (first > 0 && available < needed) {
            first--
            if (!measure(first, true)) break
            available += surface.extentOf(first).toLong() + surface.spacingPx
        }
        silentShift = surface.startOf(previous) - start
        if (silentShift != 0L) {
            engine.rebaseBackwardScroll(silentShift, surface.totalContentExtent() - inner)
        }
        return first
    }
}

private fun ResolvedContentPadding.window(
    surface: ListExtentSurface,
    viewport: Int,
    clip: Boolean,
    extra: Long = 0L,
): ScrollWindow {
    val inner = viewport - beforePx - afterPx
    val leading = if (clip) extra else extra + beforePx
    val trailing = if (clip) extra else extra + afterPx
    return ScrollWindow(surface, inner, leading, trailing)
}

internal fun GridMeasurePass.prepareScrollWindow(
    scope: LazyLayoutMeasureScope,
    state: ParchmentState,
    clip: Boolean,
) {
    if (upwardAnchorBand >= 0) return
    val window = padding.window(bands, viewportSize.height, clip)
    val index = state.anchor?.position ?: -1
    val previous = if (index in 0 until provider.itemCount) spans.band(index) else -1
    val first =
        window.prepare(state.scrollEngine, previous) { band, prepend ->
            measurePreparedBand(scope, band, window.tiles, prepend)
            true
        }
    preparedStart = spans.firstInBand(first, provider.itemCount)
    preparedItems = window.tiles
    silentOffsetShift += window.silentShift
}

internal fun ListMeasurePass.prepareScrollWindow(
    scope: LazyLayoutMeasureScope,
    state: ParchmentState,
    clip: Boolean,
    restored: Int,
) {
    if (restored >= 0 || pinToTail || config.circular) return
    val window = padding.window(surface, viewportMain, clip, state.candidateOverscanPx.toLong())
    var consecutiveZeroProgress = 0
    preparedStart =
        window.prepare(state.scrollEngine, state.anchor?.position ?: -1) { position, prepend ->
            val tile = measureTile(scope, position)
            if (prepend) window.tiles.addFirst(tile) else window.tiles.addLast(tile)
            val extent = if (vertical) tile.height else tile.width
            surface.observeMeasured(position, extent)
            consecutiveZeroProgress = if (extent == 0 && surface.spacingPx == 0) consecutiveZeroProgress + 1 else 0
            consecutiveZeroProgress < MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS
        }
    preparedRows = window.tiles
    silentOffsetShift += window.silentShift
}

internal fun ListMeasurePass.measureTile(
    scope: LazyLayoutMeasureScope,
    position: Int,
): SafeMeasuredContent =
    preparedRows?.getOrNull(position - preparedStart)
        ?: LayoutPlacementCore.measureItemSafely(scope, position, childConstraints)

internal fun GridMeasurePass.measurePreparedBand(
    scope: LazyLayoutMeasureScope,
    band: Int,
    tiles: ArrayDeque<SafeMeasuredContent>,
    prepend: Boolean,
) {
    val first = spans.firstInBand(band, provider.itemCount)
    val end = spans.firstInBand(band + 1, provider.itemCount)
    var height = 1
    for (index in if (prepend) end - 1 downTo first else first until end) {
        val width = spanWidth(spans.lane(index), spans.span(index))
        val tile = measureTile(scope, index, width)
        height = maxOf(height, tile.height)
        if (prepend) tiles.addFirst(tile) else tiles.addLast(tile)
    }
    observeBand(band, height)
}
