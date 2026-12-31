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
internal const val MAX_SKIPPED_ROWS = GridBandMeasurements.ESTIMATE

// A larger viewport can pull the end backwards. Extra leading padding or
// overscan can also expose predecessors before the next scroll.
internal class ScrollWindowSize {
    private var leading = 0L
    private var inner = 0

    @JvmField var overscan = 0

    fun update(
        viewport: Int,
        padding: ResolvedContentPadding,
        clip: Boolean,
        previous: Int,
        extra: Int,
    ): Boolean {
        val nextLeading = extra.toLong() + if (clip) 0 else padding.beforePx
        val nextInner = viewport - padding.beforePx - padding.afterPx
        val expanded = previous > 0 && (nextLeading > leading || nextInner > inner)
        leading = nextLeading
        inner = nextInner
        overscan = extra
        return expanded
    }
}

internal fun ParchmentState.needsScrollWindow(
    previousOffset: Long?,
    expanded: Boolean,
): Boolean =
    if (scrollEngine.pendingMotion == null) {
        // A small drag can be published before a simultaneous resize. Only
        // restore the old reading edge at rest or after the new end clamps it.
        expanded && previousOffset?.coerceAtMost(scrollEngine.maximum) == scrollEngine.offset
    } else {
        val movement = scrollEngine.lastConsumedPixels
        val prepare = movement < 0L || movement >= scrollEngine.forwardWindowThreshold
        prepare && previousOffset == scrollEngine.offset - movement
    }

internal fun ParchmentState.recordScrollWindow(
    viewport: Int,
    padding: ResolvedContentPadding,
    remaining: Int,
    circular: Boolean = false,
) {
    // A breadth change can shrink every row during the forced measure.
    // Delay publication when one-pixel rows could move the end into view.
    // Only prepare a new window when the unseen rows could fit in the strip.
    val inner = (viewport - padding.beforePx - padding.afterPx).toLong()
    val edge = (anchor?.edgeFromPadding ?: 0).toLong()
    val forward = (remaining.toLong() + minOf(0L, edge) - inner).coerceIn(1L, inner)
    val leading = padding.beforePx.toLong() + candidateOverscanPx
    val limit = edge + leading - 1L
    scrollEngine.forwardWindowThreshold = minOf(inner, maxOf(1L, remaining.toLong()))
    scrollEngine.forwardThreshold = if (circular) Long.MAX_VALUE else forward
    scrollEngine.backwardThreshold = if (circular) Long.MIN_VALUE else limit.coerceIn(-inner, -1L)
}

internal class ScrollWindow(
    @JvmField val surface: ListExtentSurface,
    @JvmField val inner: Int,
    @JvmField val leading: Long,
    @JvmField val trailing: Long,
) {
    @JvmField val tiles = ArrayDeque<SafeMeasuredContent>()

    @JvmField var silentShift = 0L

    @JvmField var first = -1

    // The requested row can be outside the contiguous window but still needed for focus.
    @JvmField var probeStart = -1

    @JvmField var probe: List<SafeMeasuredContent>? = null

    fun prepared(position: Int): SafeMeasuredContent? {
        val visible = if (first >= 0) tiles.getOrNull(position - first) else null
        return visible ?: probe?.getOrNull(position - probeStart)
    }

    // Compute the window before emitting positions or animation inputs. Keep every
    // placeable, including skipped items that focus or sticky headers may still use.
    inline fun prepare(
        engine: SpatialScrollEngine,
        previous: Int,
        firstAt: (Long) -> Int,
        measure: (Int, Boolean) -> Boolean,
    ): Int {
        val start = backwardStart(engine, previous)
        if (start >= 0L && start - engine.offset <= inner + trailing + surface.spacingPx) {
            return backfill(engine, previous, start, previous, measure)
        }
        val first = firstAt(engine.offset - leading)
        return prepareLanding(engine, previous, first, measure)
    }

    private inline fun prepareLanding(
        engine: SpatialScrollEngine,
        previous: Int,
        landing: Int,
        measure: (Int, Boolean) -> Boolean,
    ): Int {
        var first = landing
        val before = prefixOrigin(previous)
        val start = backwardStart(engine, previous, landing)
        val end = if (start >= 0L) previous else surface.itemCount
        var target = measureForward(first, engine.offset, end, measure)
        // An estimated jump past a whole viewport can still uncover the old
        // leading row. Keep that row fixed and reuse the strip already measured.
        if (start >= 0L && surface.startOf(previous) < target + inner + trailing) {
            return backfill(engine, previous, start, first, measure)
        }
        var maximum = surface.totalContentExtent() - inner
        // When the requested row is too close to the end, fill back to the
        // measured edge even if an unavailable sum changes the origin.
        val shortTail = maximum <= target
        var limit = minOf(maximum, target)
        while (first > 0 && surface.startOf(first) > limit - leading) {
            first--
            if (!measure(first, true)) break
            maximum = surface.totalContentExtent() - inner
            limit = if (before >= 0L && !surface.usesPrefix) maximum else minOf(maximum, target)
        }
        if (shortTail && before >= 0L && !surface.usesPrefix) {
            // Report the distance from the old visible anchor once the tail
            // is known. Unseen rows between disjoint windows are estimated.
            val correction = maxOf(surface.startOf(previous) - before - silentShift, maximum - target)
            silentShift += correction
            target += correction
        }
        if (silentShift != 0L) engine.rebaseScroll(silentShift, engine.maximum + silentShift)
        settle(engine, maximum.coerceAtLeast(0L), target)
        return first
    }

    private inline fun measureForward(
        first: Int,
        offset: Long,
        end: Int,
        measure: (Int, Boolean) -> Boolean,
    ): Long {
        var target = offset
        var origin = prefixOrigin(first)
        var cursor = first
        do {
            if (!measure(cursor, false)) break
            cursor++
            val next = surface.startOf(cursor)
            // When a missing sum changes the origin, adjust the query too.
            if (origin >= 0L && !surface.usesPrefix) {
                silentShift = surface.startOf(first) - origin
                target += silentShift
                origin = -1L
            }
            if (cursor - first == MAX_SKIPPED_ROWS && next < target - leading) {
                target = next + leading
            }
        } while (cursor < end && next < target + inner + trailing)
        return target
    }

    private fun prefixOrigin(position: Int): Long = if (surface.usesPrefix) surface.startOf(position) else -1L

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
            silentShift += engine.offset - before
        }
    }

    // A partially hidden row, leading overscan or spacing can connect the
    // windows even when the scroll covers the entire inner viewport.
    private fun backwardStart(
        engine: SpatialScrollEngine,
        previous: Int,
        landing: Int = 0,
    ): Long =
        if (engine.lastConsumedPixels < 0L && previous > landing && previous < surface.itemCount) {
            surface.startOf(previous)
        } else {
            -1L
        }

    // Keep the previous leading row fixed while measuring the newly exposed strip.
    private inline fun backfill(
        engine: SpatialScrollEngine,
        previous: Int,
        start: Long,
        prepared: Int,
        measure: (Int, Boolean) -> Boolean,
    ): Int {
        val distance = start - engine.offset + leading
        var needed = distance
        var first = prepared
        var available = if (prepared == previous) 0L else surface.startOf(previous) - surface.startOf(prepared)
        while (first > 0 && available < needed) {
            first--
            if (!measure(first, true)) break
            available += surface.extentOf(first).toLong() + surface.spacingPx
            // Bound the extra work if a giant estimate collapses to one pixel.
            // Report only the covered distance and fill the visible strip.
            if (prepared - first == MAX_SKIPPED_ROWS) {
                needed = minOf(needed, available + leading + inner + trailing)
            }
        }
        val unused = distance - needed
        silentShift = surface.startOf(previous) - start
        if (unused != 0L) {
            // Only whole pixels were skipped. The fraction still belongs to this input.
            engine.pendingMotion?.let {
                it.limit((engine.lastConsumedPixels + unused).coerceAtMost(0L))
                it.amount += engine.fraction.toFloat()
            }
        }
        if (silentShift != 0L || unused != 0L) {
            engine.rebaseScroll(silentShift + unused, surface.totalContentExtent() - inner)
        }
        return first
    }
}

internal fun ResolvedContentPadding.window(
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
    previous: Int,
) {
    if (upwardAnchorBand >= 0) return
    if (state.scrollEngine.pendingMotion == null) {
        silentOffsetShift +=
            state.prepareExpansion(provider.itemCount) { position, offset ->
                prepareJump(scope, state, clip, spans.band(position), offset)
            }
        return
    }
    val window = padding.window(bands, viewportSize.height, clip)
    val first =
        window.prepare(state.scrollEngine, previous, { bands.firstIndexAt(it) }) { band, prepend ->
            measurePreparedBand(scope, band, window.tiles, prepend)
            true
        }
    window.first = spans.firstInBand(first, provider.itemCount)
    preparedWindow = window
    silentOffsetShift += window.silentShift
}

internal fun ListMeasurePass.prepareScrollWindow(
    scope: LazyLayoutMeasureScope,
    state: ParchmentState,
    clip: Boolean,
    restored: Int,
    previous: Int,
) {
    if (restored >= 0 || pinToTail || config.circular) return
    if (state.scrollEngine.pendingMotion == null) {
        silentOffsetShift +=
            state.prepareExpansion(provider.itemCount) { position, offset ->
                prepareJump(scope, state, clip, position, offset)
            }
        return
    }
    val window = padding.window(surface, viewportMain, clip, state.candidateOverscanPx.toLong())
    var consecutiveZeroProgress = 0
    window.first =
        window.prepare(state.scrollEngine, previous, { firstFiniteIndex(state, it) }) { position, prepend ->
            val advanced = prepareRow(scope, window, position, prepend)
            consecutiveZeroProgress = if (advanced) 0 else consecutiveZeroProgress + 1
            consecutiveZeroProgress < MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS
        }
    preparedWindow = window
    silentOffsetShift += window.silentShift
}

internal fun ListMeasurePass.prepareRow(
    scope: LazyLayoutMeasureScope,
    window: ScrollWindow,
    index: Int,
    prepend: Boolean,
): Boolean {
    val tile = measureTile(scope, index)
    if (prepend) window.tiles.addFirst(tile) else window.tiles.addLast(tile)
    val extent = if (vertical) tile.height else tile.width
    surface.observeMeasured(index, extent)
    return extent > 0 || surface.spacingPx > 0
}

internal fun ListMeasurePass.measureTile(
    scope: LazyLayoutMeasureScope,
    position: Int,
): SafeMeasuredContent {
    val prepared = preparedWindow?.prepared(position)
    return prepared ?: LayoutPlacementCore.measureItemSafely(scope, position, childConstraints)
}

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

// Searching for the leading row can discover an unavailable sum even when
// the requested window consists entirely of rows measured on the last pass.
internal fun ListMeasurePass.firstFiniteIndex(
    state: ParchmentState,
    queryStart: Long,
): Int {
    if (!surface.usesPrefix) return surface.firstIndexAt(queryStart)
    val anchor = preparedWindow?.first ?: state.anchor?.position ?: 0
    val origin = surface.startOf(anchor)
    val index = surface.firstIndexAt(queryStart)
    return if (surface.usesPrefix) index else surface.firstIndexAt(queryStart + rebasePrefix(state, anchor, origin))
}

// A missing sum can change the coordinate system between adjacent rows.
internal fun ListMeasurePass.rebasePrefix(
    state: ParchmentState,
    position: Int,
    origin: Long,
): Long {
    val shift = surface.startOf(position) - origin
    // Keep the same remaining distance until the measured window sets the final
    // bound. Clamping to the new estimates now could drop part of this drag.
    val engine = state.scrollEngine
    engine.rebaseScroll(shift, engine.maximum + shift)
    silentOffsetShift += shift
    return shift
}
