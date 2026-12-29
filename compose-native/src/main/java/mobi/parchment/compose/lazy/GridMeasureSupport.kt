// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.gridview.GridSpanSurface
import mobi.parchment.widget.adapterview.listview.ListExtentSurface

internal class GridLayoutConfig(
    @JvmField val fixedLanes: Int,
    @JvmField val minLanePx: Int,
    @JvmField val horizontalSpacingPx: Int,
    @JvmField val verticalSpacingPx: Int,
    @JvmField val spanSizeLookup: GridSpanSizeLookup?,
    @JvmField val contentPadding: PaddingValues,
) {
    var hingeBounds: ParchmentHingeBounds = ParchmentHingeBounds.None
        private set

    fun withHingeBounds(bounds: ParchmentHingeBounds): GridLayoutConfig {
        hingeBounds = bounds
        return this
    }

    fun matchesLayout(other: GridLayoutConfig): Boolean =
        fixedLanes == other.fixedLanes &&
            minLanePx == other.minLanePx &&
            horizontalSpacingPx == other.horizontalSpacingPx &&
            verticalSpacingPx == other.verticalSpacingPx &&
            spanSizeLookup == other.spanSizeLookup &&
            contentPadding == other.contentPadding &&
            hingeBounds == other.hingeBounds
}

internal class GridLayoutFlags(
    @JvmField val reverseLayout: Boolean = false,
    @JvmField val clipToPadding: Boolean = false,
    @JvmField val isInspection: Boolean = false,
    @JvmField val animationsDisabled: Boolean = false,
    @JvmField val prependOptions: PrependAnchorOptions = DEFAULT_PREPEND_ANCHOR_OPTIONS,
) {
    fun matchesLayout(other: GridLayoutFlags): Boolean =
        reverseLayout == other.reverseLayout &&
            clipToPadding == other.clipToPadding &&
            isInspection == other.isInspection
}

internal class GridOffsetRestoreContext(
    @JvmField val resolveResult: ExtentResolveResult,
    @JvmField val previousOffset: Long,
    @JvmField val previousAnchor: ParchmentAnchor?,
    @JvmField val prependOptions: PrependAnchorOptions,
)

internal class GridOffsetRestoreOutcome(
    @JvmField val silentShift: Long = 0L,
    @JvmField val prependAnchorBand: Int = -1,
)

internal class GridMeasurePass(
    @JvmField val provider: PatternItemProvider,
    @JvmField val spans: GridSpanSurface,
    @JvmField val bands: ListExtentSurface,
    val viewportSize: IntSize,
    @JvmField val padding: ResolvedContentPadding,
    @JvmField val reversed: Boolean,
) {
    @JvmField val placed: MutableList<MeasuredTilePlacement> = ArrayList()

    @JvmField val infos: MutableList<ParchmentItemInfo> = ArrayList()

    @JvmField val inputs: MutableList<VisibleItemAnimationInput> = ArrayList()

    @JvmField var upwardAnchorBand: Int = -1

    @JvmField var silentOffsetShift: Long = 0L

    @JvmField var paneGeometry: GridPaneGeometry? = null

    fun laneLeft(lane: Int): Int = paneGeometry?.laneLeft(lane) ?: spans.laneLeft(lane)

    fun spanWidth(
        lane: Int,
        span: Int,
    ): Int = paneGeometry?.spanWidth(lane, span) ?: spans.spanWidth(lane, span)

    fun shiftRecordedY(dy: Int) {
        if (dy == 0) return
        val delta = IntOffset(0, dy)
        for (i in placed.indices) {
            val item = placed[i]
            placed[i] = MeasuredTilePlacement(item.key, item.placeable, item.offset + delta, item.extraPlaceables)
        }
        for (i in infos.indices) {
            val info = infos[i]
            infos[i] = ParchmentItemInfo(info.index, info.key, info.offset + delta, info.size)
        }
        for (i in inputs.indices) {
            val input = inputs[i]
            inputs[i] = VisibleItemAnimationInput(input.key, input.offset + delta, input.size, input.spec)
        }
    }
}

internal fun LazyLayoutMeasureScope.measureGridWindow(
    state: ParchmentState,
    pass: GridMeasurePass,
    clipToPadding: Boolean,
    extraFocusBand: Int,
): IntRange {
    var currentOffset = state.scrollEngine.offset
    val padding = pass.padding
    val queryStart =
        if (clipToPadding) {
            currentOffset
        } else {
            (currentOffset - padding.beforePx.toLong()).coerceAtLeast(0L)
        }
    val paddedSpan = (pass.viewportSize.height - padding.beforePx - padding.afterPx).coerceAtLeast(0)
    val unclippedEnd = currentOffset - padding.beforePx.toLong() + pass.viewportSize.height
    var effectiveEnd = if (clipToPadding) currentOffset + paddedSpan else unclippedEnd

    var band = pass.bands.firstIndexAt(queryStart)
    var firstBand = -1
    var lastBand = -1
    while (band < pass.bands.itemCount) {
        val bandStart = pass.bands.startOf(band)
        if (bandStart >= effectiveEnd && pass.placed.isNotEmpty()) break
        if (firstBand < 0) firstBand = band
        lastBand = band
        val prevBandHeight = pass.bands.extentOf(band)
        val bandHeight = measureGridBand(pass, band, bandStart, currentOffset)
        val healedShift = observeGridBandHeal(state, pass, band, bandStart, bandHeight - prevBandHeight)
        if (healedShift != 0L) {
            effectiveEnd += healedShift
            currentOffset = state.scrollEngine.offset
        }
        band++
    }
    val visibleBands = if (firstBand >= 0) firstBand..lastBand else IntRange.EMPTY
    if (extraFocusBand in 0 until pass.bands.itemCount && extraFocusBand !in visibleBands) {
        measureExtraFocusGridBand(state, pass, extraFocusBand, leading = firstBand >= 0 && extraFocusBand < firstBand)
    }
    return visibleBands
}

internal fun LazyLayoutMeasureScope.measurePinnedGridItems(
    state: ParchmentState,
    pass: GridMeasurePass,
    pinnedIndices: IntArray,
    visibleBands: IntRange,
    measuredFocusBand: Int,
) {
    val offset = state.scrollEngine.offset
    for (i in pinnedIndices.indices) {
        val pos = pinnedIndices[i]
        val band = pass.spans.band(pos)
        if (band in visibleBands || band == measuredFocusBand) continue
        val lane = pass.spans.lane(pos)
        val width = pass.spanWidth(lane, pass.spans.span(pos))
        val measured = measureItemSafely(pos, Constraints(width, width, 0, Constraints.Infinity))
        val primary = measured.primary
        if (primary != null) {
            val rawMain = pass.bands.startOf(band) - offset + pass.padding.beforePx.toLong()
            val mainCoord = rawMain.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            val rawLeft = pass.padding.crossStartPx + pass.laneLeft(lane)
            val x =
                if (layoutDirection == LayoutDirection.Rtl) {
                    pass.viewportSize.width - rawLeft - width
                } else {
                    rawLeft
                }
            val y = if (pass.reversed) pass.viewportSize.height - mainCoord - measured.height else mainCoord
            val placement = MeasuredTilePlacement(pass.provider.idAt(pos), primary, IntOffset(x, y), measured.extras)
            pass.placed.add(placement)
        }
    }
}

private fun observeGridBandHeal(
    state: ParchmentState,
    pass: GridMeasurePass,
    band: Int,
    bandStart: Long,
    deltaPx: Int,
): Long {
    val prevHeight = pass.bands.extentOf(band)
    val measuredHeight = prevHeight + deltaPx
    if (measuredHeight <= 0 || !pass.bands.observeMeasured(band, measuredHeight)) return 0L
    val prevOffset = state.scrollEngine.offset
    val contentSpan = pass.bands.totalContentExtent() + pass.padding.beforePx + pass.padding.afterPx
    state.scrollEngine.updateBounds((contentSpan - pass.viewportSize.height).coerceAtLeast(0L))
    val aboveLead = bandStart < prevOffset || (pass.upwardAnchorBand >= 0 && band < pass.upwardAnchorBand)
    if (deltaPx != 0 && aboveLead) {
        val compensated = (prevOffset + deltaPx.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        state.scrollEngine.setOffsetSilently(compensated)
    }
    val shift = state.scrollEngine.offset - prevOffset
    if (shift != 0L) {
        pass.silentOffsetShift += shift
        val dy = shift.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        pass.shiftRecordedY(if (pass.reversed) dy else -dy)
    }
    return shift
}

internal fun LazyLayoutMeasureScope.measureGridBand(
    pass: GridMeasurePass,
    band: Int,
    bandStart: Long,
    offset: Long,
): Int {
    val itemCount = pass.provider.itemCount
    val firstPos = pass.spans.firstInBand(band, itemCount)
    val totalBands = pass.spans.bandCount(itemCount)
    val endPos = if (band + 1 < totalBands) pass.spans.firstInBand(band + 1, itemCount) else itemCount
    val mainCoord = (bandStart - offset + pass.padding.beforePx.toLong()).toInt()
    var maxHeight = 1
    for (pos in firstPos until endPos) {
        val lane = pass.spans.lane(pos)
        val width = pass.spanWidth(lane, pass.spans.span(pos))
        val measured = measureItemSafely(pos, Constraints(width, width, 0, Constraints.Infinity))
        val primary = measured.primary ?: continue
        if (measured.height > maxHeight) maxHeight = measured.height
        val rawLeft = pass.padding.crossStartPx + pass.laneLeft(lane)
        val x = if (layoutDirection == LayoutDirection.Rtl) pass.viewportSize.width - rawLeft - width else rawLeft
        val y = if (pass.reversed) pass.viewportSize.height - mainCoord - measured.height else mainCoord
        val itemOffset = IntOffset(x, y)
        val key = pass.provider.idAt(pos)
        val size = IntSize(width, measured.height)
        pass.placed.add(MeasuredTilePlacement(key, primary, itemOffset, measured.extras))
        pass.infos.add(ParchmentItemInfo(pos, key, itemOffset, size))
        pass.inputs.add(VisibleItemAnimationInput(key, itemOffset, size, measured.animationSpec))
    }
    return maxHeight
}

internal fun LazyLayoutMeasureScope.measureExtraFocusGridBand(
    state: ParchmentState,
    pass: GridMeasurePass,
    band: Int,
    leading: Boolean,
) {
    val itemCount = pass.provider.itemCount
    val firstPos = pass.spans.firstInBand(band, itemCount)
    val totalBands = pass.spans.bandCount(itemCount)
    val endPos = if (band + 1 < totalBands) pass.spans.firstInBand(band + 1, itemCount) else itemCount
    val rawMainCoord = (pass.bands.startOf(band) - state.scrollEngine.offset + pass.padding.beforePx.toLong()).toInt()
    var maxHeight = 1
    for (pos in firstPos until endPos) {
        val lane = pass.spans.lane(pos)
        val width = pass.spanWidth(lane, pass.spans.span(pos))
        val measured = measureItemSafely(pos, Constraints(width, width, 0, Constraints.Infinity))
        val primary = measured.primary ?: continue
        if (measured.height > maxHeight) maxHeight = measured.height
        val mainCoord =
            if (leading) {
                minOf(rawMainCoord, -measured.height)
            } else {
                maxOf(rawMainCoord, pass.viewportSize.height)
            }
        val rawLeft = pass.padding.crossStartPx + pass.laneLeft(lane)
        val x = if (layoutDirection == LayoutDirection.Rtl) pass.viewportSize.width - rawLeft - width else rawLeft
        val y = if (pass.reversed) pass.viewportSize.height - mainCoord - measured.height else mainCoord
        val key = pass.provider.idAt(pos)
        pass.placed.add(MeasuredTilePlacement(key, primary, IntOffset(x, y), measured.extras))
    }
    if (pass.bands.observeMeasured(band, maxHeight)) {
        val contentSpan = pass.bands.totalContentExtent() + pass.padding.beforePx + pass.padding.afterPx
        state.scrollEngine.updateBounds((contentSpan - pass.viewportSize.height).coerceAtLeast(0L))
    }
}

internal fun restoreGridOffset(
    state: ParchmentState,
    provider: PatternItemProvider,
    spans: GridSpanSurface,
    bands: ListExtentSurface,
    context: GridOffsetRestoreContext,
): GridOffsetRestoreOutcome {
    val pending = state.pendingTarget
    return when {
        pending != null -> {
            state.pendingTarget = null
            val band = spans.band(pending.index.coerceIn(0, provider.itemCount - 1))
            state.scrollEngine.setOffsetSilently(bands.startOf(band) + pending.scrollOffset.toLong())
            GridOffsetRestoreOutcome()
        }
        context.resolveResult.mode == ExtentReuseMode.PREPENDED ->
            applyGridPrependAnchor(state, provider, spans, bands, context)
        !context.resolveResult.isReusable -> {
            val saved = context.previousAnchor
            val resolved = saved?.positionIn(provider)
            if (saved != null && resolved != null && resolved >= 0) {
                val before = state.scrollEngine.offset
                val target = bands.startOf(spans.band(resolved)) - saved.edgeFromPadding.toLong()
                state.scrollEngine.setOffsetSilently(target)
                GridOffsetRestoreOutcome(silentShift = state.scrollEngine.offset - before)
            } else {
                GridOffsetRestoreOutcome()
            }
        }
        else -> GridOffsetRestoreOutcome()
    }
}

private fun applyGridPrependAnchor(
    state: ParchmentState,
    provider: PatternItemProvider,
    spans: GridSpanSurface,
    bands: ListExtentSurface,
    context: GridOffsetRestoreContext,
): GridOffsetRestoreOutcome {
    val target =
        resolvePrependAnchor(
            provider = provider,
            previousOffset = context.previousOffset,
            previousAnchor = context.previousAnchor,
            resolveResult = context.resolveResult,
            policy = context.prependOptions.policy,
        ) ?: return GridOffsetRestoreOutcome()
    val before = state.scrollEngine.offset
    return if (target.pinToStart) {
        state.scrollEngine.setOffsetSilently(0L)
        GridOffsetRestoreOutcome(silentShift = state.scrollEngine.offset - before)
    } else {
        val anchorBand = spans.band(target.anchorPosition)
        val desiredOffset = bands.startOf(anchorBand) - target.anchorEdgeFromPadding.toLong()
        state.scrollEngine.setOffsetSilently(desiredOffset)
        val event = target.event
        if (event != null) {
            state.anchor = ParchmentAnchor(event.anchorKey, target.anchorPosition, target.anchorEdgeFromPadding)
            dispatchPrependEvent(context.prependOptions.onPrepend, event)
        }
        GridOffsetRestoreOutcome(
            silentShift = state.scrollEngine.offset - before,
            prependAnchorBand = anchorBand,
        )
    }
}

internal fun emptyGridInfo(
    reversed: Boolean,
    padding: ResolvedContentPadding,
    viewportSize: IntSize,
): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo = emptyList(),
        viewportStartOffset = 0L,
        viewportEndOffset = 0L,
        totalItemsCount = 0,
        viewportSize = viewportSize,
        axisConfig = ParchmentAxisConfig(Orientation.Vertical, reversed, padding.beforePx, padding.afterPx),
    )

internal fun recordGridState(
    state: ParchmentState,
    pass: GridMeasurePass,
) {
    val first = pass.infos.firstOrNull()
    val offset = state.scrollEngine.offset
    val edgeFromPadding = if (first != null) (pass.bands.startOf(pass.spans.band(first.index)) - offset).toInt() else 0
    val anchor = first?.let { ParchmentAnchor(pass.provider.idAt(it.index), it.index, edgeFromPadding) }
    val axis = ParchmentAxisConfig(Orientation.Vertical, pass.reversed, pass.padding.beforePx, pass.padding.afterPx)
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = pass.infos,
            viewportStartOffset = offset,
            viewportEndOffset = offset + pass.viewportSize.height.toLong(),
            totalItemsCount = pass.provider.itemCount,
            viewportSize = pass.viewportSize,
            axisConfig = axis,
        )
    state.applyMeasureResult(info, first?.index ?: 0, (-edgeFromPadding).coerceAtLeast(0), anchor)
}
