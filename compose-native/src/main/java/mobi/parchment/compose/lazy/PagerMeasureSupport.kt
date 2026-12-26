// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

private const val MAX_VIRTUAL_SLOTS = 2_000_000L
private const val MIN_CIRCULAR_CYCLES_PER_SIDE = 2L

internal fun circularDataIndex(
    virtualSlot: Long,
    pageCount: Int,
): Int {
    require(pageCount > 0) { "pageCount must be positive." }
    return Math.floorMod(virtualSlot, pageCount.toLong()).toInt()
}

internal fun circularCenterSlot(pageCount: Int): Long {
    require(pageCount > 1) { "Circular wrapping requires at least two pages." }
    val cyclesPerSide = (MAX_VIRTUAL_SLOTS / 2L / pageCount.toLong()).coerceAtLeast(MIN_CIRCULAR_CYCLES_PER_SIDE)
    return cyclesPerSide * pageCount.toLong()
}

internal fun circularTotalSlots(pageCount: Int): Long = circularCenterSlot(pageCount) * 2L

internal fun nearestCircularSlot(
    currentSlot: Long,
    targetIndex: Int,
    pageCount: Int,
): Long {
    val currentData = circularDataIndex(currentSlot, pageCount)
    val forward = Math.floorMod((targetIndex - currentData).toLong(), pageCount.toLong())
    val backward = forward - pageCount.toLong()
    val delta = if (forward <= -backward) forward else backward
    val total = circularTotalSlots(pageCount)
    return (currentSlot + delta).coerceIn(0L, total - 1L)
}

internal class PagerLayoutConfig(
    val orientation: Orientation,
    val circular: Boolean,
    val spacingPx: Int,
    val contentPadding: PaddingValues,
    val isInspection: Boolean,
)

internal class PagerViewportSpec(
    val width: Int,
    val height: Int,
    val mainExtent: Int,
    val pageMain: Int,
    val pageCross: Int,
    val stride: Int,
)

internal class PagerMeasureFrame(
    val provider: PatternItemProvider,
    val viewport: PagerViewportSpec,
    val padding: ResolvedContentPadding,
    val currentOffset: Long,
    val effectiveCircular: Boolean,
    val extraFocusIndex: Int,
)

internal class MeasuredPage(
    val dataIndex: Int,
    val key: Long,
    val mainStart: Int,
    val crossStart: Int,
    val placeable: Placeable,
)

internal fun publishEmptyPagerInfo(
    state: ParchmentState,
    config: PagerLayoutConfig,
    viewportWidth: Int,
    viewportHeight: Int,
    padding: ResolvedContentPadding,
) {
    val viewportMain = if (config.orientation == Orientation.Vertical) viewportHeight else viewportWidth
    state.scrollEngine.updateBounds(0L)
    val emptyInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo = emptyList(),
            viewportStartOffset = 0L,
            viewportEndOffset = viewportMain.toLong(),
            totalItemsCount = 0,
            viewportSize = IntSize(viewportWidth, viewportHeight),
            axisConfig = ParchmentAxisConfig(config.orientation, false, padding.beforePx, padding.afterPx),
        )
    state.applyMeasureResult(emptyInfo, 0, 0, null)
}

internal fun LazyLayoutMeasureScope.measurePagerPass(
    config: PagerLayoutConfig,
    frame: PagerMeasureFrame,
): List<MeasuredPage> {
    val count = frame.provider.itemCount
    val vertical = config.orientation == Orientation.Vertical
    val totalSlots = if (frame.effectiveCircular) circularTotalSlots(count) else count.toLong()
    val strideLong = frame.viewport.stride.toLong()
    val firstSlot = ((frame.currentOffset - frame.padding.beforePx.toLong()) / strideLong - 1L).coerceAtLeast(0L)
    val endOffset = frame.currentOffset + frame.viewport.mainExtent.toLong()
    val lastSlot = (endOffset / strideLong + 1L).coerceAtMost(totalSlots - 1L)
    val childConstraints =
        if (vertical) {
            Constraints.fixed(frame.viewport.pageCross, frame.viewport.pageMain)
        } else {
            Constraints.fixed(frame.viewport.pageMain, frame.viewport.pageCross)
        }

    val measured = ArrayList<MeasuredPage>()
    val seenDataIndices = HashSet<Int>()
    var slot = firstSlot
    while (slot <= lastSlot) {
        val mainStart = (slot * strideLong - frame.currentOffset).toInt() + frame.padding.beforePx
        if (mainStart + frame.viewport.pageMain > 0 && mainStart < frame.viewport.mainExtent) {
            val dataIndex = if (frame.effectiveCircular) circularDataIndex(slot, count) else slot.toInt()
            if (seenDataIndices.add(dataIndex)) {
                val placeable = compose(dataIndex).single().measure(childConstraints)
                val key = frame.provider.idAt(dataIndex)
                measured.add(MeasuredPage(dataIndex, key, mainStart, frame.padding.crossStartPx, placeable))
            }
        }
        slot++
    }
    if (frame.extraFocusIndex in 0 until count && seenDataIndices.add(frame.extraFocusIndex)) {
        val idx = frame.extraFocusIndex
        val placeable = compose(idx).single().measure(childConstraints)
        val key = frame.provider.idAt(idx)
        measured.add(MeasuredPage(idx, key, frame.viewport.mainExtent, frame.padding.crossStartPx, placeable))
    }
    return measured
}

internal fun publishPagerInfo(
    state: ParchmentState,
    config: PagerLayoutConfig,
    frame: PagerMeasureFrame,
    measured: List<MeasuredPage>,
) {
    val vertical = config.orientation == Orientation.Vertical
    val items =
        measured.map { page ->
            val offset =
                if (vertical) {
                    IntOffset(page.crossStart, page.mainStart)
                } else {
                    IntOffset(page.mainStart, page.crossStart)
                }
            ParchmentItemInfo(
                index = page.dataIndex,
                key = page.key,
                offset = offset,
                size = IntSize(page.placeable.width, page.placeable.height),
            )
        }
    val first = measured.firstOrNull()
    val firstIndex = first?.dataIndex ?: 0
    val firstOffset = if (first != null) frame.padding.beforePx - first.mainStart else 0
    val nextAnchor = first?.let { ParchmentAnchor(it.key, it.dataIndex, it.mainStart - frame.padding.beforePx) }
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = items,
            viewportStartOffset = frame.currentOffset,
            viewportEndOffset = frame.currentOffset + frame.viewport.mainExtent.toLong(),
            totalItemsCount = frame.provider.itemCount,
            viewportSize = IntSize(frame.viewport.width, frame.viewport.height),
            axisConfig = ParchmentAxisConfig(config.orientation, false, frame.padding.beforePx, frame.padding.afterPx),
        )
    state.applyMeasureResult(info, firstIndex, firstOffset, nextAnchor)
}

internal fun resolvePagerHorizontalX(
    mainStart: Int,
    width: Int,
    viewportWidth: Int,
    isRtl: Boolean,
): Int = if (isRtl) viewportWidth - mainStart - width else mainStart
