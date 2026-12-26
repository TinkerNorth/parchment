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
    val fixedLanes: Int,
    val minLanePx: Int,
    val horizontalSpacingPx: Int,
    val verticalSpacingPx: Int,
    val spanSizeLookup: GridSpanSizeLookup?,
    val contentPadding: PaddingValues,
)

internal class GridMeasurePass(
    val provider: PatternItemProvider,
    val spans: GridSpanSurface,
    val bands: ListExtentSurface,
    val viewportSize: IntSize,
    val padding: ResolvedContentPadding,
    val reversed: Boolean,
) {
    val placed: MutableList<MeasuredTilePlacement> = ArrayList()
    val infos: MutableList<ParchmentItemInfo> = ArrayList()
    val inputs: MutableList<VisibleItemAnimationInput> = ArrayList()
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
        val width = pass.spans.spanWidth(lane, pass.spans.span(pos))
        val placeable = compose(pos).single().measure(Constraints(width, width, 0, Constraints.Infinity))
        if (placeable.height > maxHeight) maxHeight = placeable.height
        val rawLeft = pass.padding.crossStartPx + pass.spans.laneLeft(lane)
        val x = if (layoutDirection == LayoutDirection.Rtl) pass.viewportSize.width - rawLeft - width else rawLeft
        val y = if (pass.reversed) pass.viewportSize.height - mainCoord - placeable.height else mainCoord
        val itemOffset = IntOffset(x, y)
        val key = pass.provider.idAt(pos)
        val size = IntSize(width, placeable.height)
        val spec = placeable.parentData as? ParchmentItemAnimationSpec
        pass.placed.add(MeasuredTilePlacement(key, placeable, itemOffset))
        pass.infos.add(ParchmentItemInfo(pos, key, itemOffset, size))
        pass.inputs.add(VisibleItemAnimationInput(key, itemOffset, size, spec))
    }
    return maxHeight
}

internal fun restoreGridOffset(
    state: ParchmentState,
    provider: PatternItemProvider,
    spans: GridSpanSurface,
    bands: ListExtentSurface,
    reusable: Boolean,
) {
    val pending = state.pendingTarget
    if (pending != null) {
        state.pendingTarget = null
        val band = spans.band(pending.index.coerceIn(0, provider.itemCount - 1))
        state.scrollEngine.setOffsetSilently(bands.startOf(band) + pending.scrollOffset.toLong())
    } else if (!reusable) {
        val saved = state.anchor
        val resolved = saved?.positionIn(provider)
        if (saved != null && resolved != null && resolved >= 0) {
            state.scrollEngine.setOffsetSilently(bands.startOf(spans.band(resolved)) - saved.edgeFromPadding.toLong())
        }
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
