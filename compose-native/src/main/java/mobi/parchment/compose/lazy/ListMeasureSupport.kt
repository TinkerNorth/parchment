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
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ListExtentSurface

private const val STICKY_Z_INDEX = 1f

internal class ListLayoutConfig(
    val orientation: Orientation,
    val spacingPx: Int,
    val extentProvider: ItemExtentProvider?,
    val followTailPx: Int,
    val contentPadding: PaddingValues,
    val reverseLayout: Boolean,
)

internal class ListMeasuredRow(
    val position: Int,
    val key: Long,
    val placeable: Placeable,
    val offset: IntOffset,
    val zIndex: Float = 0f,
)

internal class ListMeasurePass(
    val config: ListLayoutConfig,
    val provider: ListItemProvider,
    val surface: ListExtentSurface,
    val childConstraints: Constraints,
    val viewportSize: IntSize,
    val padding: ResolvedContentPadding,
) {
    val vertical: Boolean = config.orientation == Orientation.Vertical
    val viewportMain: Int = if (vertical) viewportSize.height else viewportSize.width
    val rows: MutableList<ListMeasuredRow> = ArrayList()
    val infos: MutableList<ParchmentItemInfo> = ArrayList()
    val inputs: MutableList<VisibleItemAnimationInput> = ArrayList()

    fun itemOffset(
        layoutDirection: LayoutDirection,
        mainCoord: Int,
        placeable: Placeable,
    ): IntOffset {
        val mirrorHorizontal = (layoutDirection == LayoutDirection.Rtl) xor config.reverseLayout
        return if (vertical) {
            val rtlX = viewportSize.width - padding.crossStartPx - placeable.width
            val x = if (layoutDirection == LayoutDirection.Rtl) rtlX else padding.crossStartPx
            val y = if (config.reverseLayout) viewportSize.height - mainCoord - placeable.height else mainCoord
            IntOffset(x, y)
        } else {
            val x = if (mirrorHorizontal) viewportSize.width - mainCoord - placeable.width else mainCoord
            IntOffset(x, padding.crossStartPx)
        }
    }

    fun scrollShift(
        layoutDirection: LayoutDirection,
        scrollDelta: Long,
    ): IntOffset {
        val clamped = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val mirrorHorizontal = (layoutDirection == LayoutDirection.Rtl) xor config.reverseLayout
        return if (vertical) {
            IntOffset(0, if (config.reverseLayout) clamped else -clamped)
        } else {
            IntOffset(if (mirrorHorizontal) clamped else -clamped, 0)
        }
    }
}

internal fun restoreListOffset(
    state: ParchmentState,
    provider: ListItemProvider,
    surface: ListExtentSurface,
    reusable: Boolean,
    wasNearTail: Boolean,
) {
    val pending = state.pendingTarget
    if (pending != null) {
        state.pendingTarget = null
        val bounded = pending.index.coerceIn(0, provider.itemCount - 1)
        state.scrollEngine.setOffsetSilently(surface.startOf(bounded) + pending.scrollOffset.toLong())
    } else if (wasNearTail) {
        state.scrollEngine.setOffsetSilently(state.scrollEngine.maximum)
    } else if (!reusable) {
        val saved = state.anchor
        val resolved = saved?.positionIn(provider)
        if (saved != null && resolved != null && resolved >= 0) {
            state.scrollEngine.setOffsetSilently(surface.startOf(resolved) - saved.edgeFromPadding.toLong())
        }
    }
}

internal fun LazyLayoutMeasureScope.applyStickyHeaderOverlay(
    pass: ListMeasurePass,
    tracker: StickyPinTracker,
    offset: Long,
) {
    val indices = pass.provider.stickyIndices
    val activeSlot = findActiveStickySlot(indices, pass, offset)
    if (activeSlot < 0) {
        tracker.pinnedIndex = -1
        tracker.pinProgress = 0f
        return
    }
    val headerPos = indices[activeSlot]
    val headerKey = pass.provider.idAt(headerPos)
    val existingIndex = pass.rows.indexOfFirst { it.position == headerPos }
    val placeable =
        if (existingIndex >= 0) {
            pass.rows[existingIndex].placeable
        } else {
            compose(headerPos).single().measure(pass.childConstraints)
        }
    val headerHeight = placeable.height.coerceAtLeast(1)
    val nextHeaderEdge =
        if (activeSlot + 1 < indices.size) {
            (pass.surface.startOf(indices[activeSlot + 1]) - offset + pass.padding.beforePx.toLong()).toInt()
        } else {
            Int.MAX_VALUE
        }
    val pinnedMain = minOf(pass.padding.beforePx, nextHeaderEdge - headerHeight)
    val distancePinned = (offset - pass.surface.startOf(headerPos)).coerceAtLeast(0L)
    val rawProgress = (distancePinned.toFloat() / headerHeight.toFloat()).coerceIn(0f, 1f)
    val pushFraction = (pinnedMain - (pass.padding.beforePx - headerHeight)).toFloat() / headerHeight.toFloat()
    val pushRatio = if (pinnedMain < pass.padding.beforePx) pushFraction.coerceIn(0f, 1f) else 1f
    tracker.pinnedIndex = headerPos
    tracker.pinnedKey = headerKey
    tracker.pinProgress = (rawProgress * pushRatio).coerceIn(0f, 1f)

    val pinnedOffset = pass.itemOffset(layoutDirection, pinnedMain, placeable)
    val overlay = ListMeasuredRow(headerPos, headerKey, placeable, pinnedOffset, zIndex = STICKY_Z_INDEX)
    if (existingIndex >= 0) pass.rows[existingIndex] = overlay else pass.rows.add(overlay)
}

private fun findActiveStickySlot(
    indices: IntArray,
    pass: ListMeasurePass,
    offset: Long,
): Int {
    if (indices.isEmpty() || !pass.vertical) return -1
    var active = -1
    for (slot in indices.indices) {
        if (pass.surface.startOf(indices[slot]) <= offset) active = slot else break
    }
    return active
}

internal fun Placeable.PlacementScope.placeListRows(
    rows: List<ListMeasuredRow>,
    animator: ParchmentItemAnimator,
) {
    val revision = animator.frameRevision
    check(revision >= 0)
    for (row in rows) {
        val animated = animator.placementFor(row.key, row.offset)
        val layer = animated.layer
        if (layer != null) {
            layer.alpha = animated.alpha
            row.placeable.placeWithLayer(animated.offset, layer, zIndex = row.zIndex)
        } else if (animated.alpha < 1f) {
            row.placeable.placeWithLayer(animated.offset, zIndex = row.zIndex) { alpha = animated.alpha }
        } else {
            row.placeable.place(animated.offset, zIndex = row.zIndex)
        }
    }
}

internal fun emptyListInfo(
    config: ListLayoutConfig,
    padding: ResolvedContentPadding,
    viewportSize: IntSize,
): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo = emptyList(),
        viewportStartOffset = 0L,
        viewportEndOffset = 0L,
        totalItemsCount = 0,
        viewportSize = viewportSize,
        axisConfig = ParchmentAxisConfig(config.orientation, config.reverseLayout, padding.beforePx, padding.afterPx),
    )

internal fun recordListState(
    state: ParchmentState,
    pass: ListMeasurePass,
) {
    val first = pass.infos.firstOrNull()
    val offset = state.scrollEngine.offset
    val edgeFromPadding = if (first != null) (pass.surface.startOf(first.index) - offset).toInt() else 0
    val anchor = first?.let { ParchmentAnchor(pass.provider.idAt(it.index), it.index, edgeFromPadding) }
    val cfg = pass.config
    val axis = ParchmentAxisConfig(cfg.orientation, cfg.reverseLayout, pass.padding.beforePx, pass.padding.afterPx)
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = pass.infos,
            viewportStartOffset = offset,
            viewportEndOffset = offset + pass.viewportMain.toLong(),
            totalItemsCount = pass.provider.itemCount,
            viewportSize = pass.viewportSize,
            axisConfig = axis,
        )
    state.applyMeasureResult(info, first?.index ?: 0, (-edgeFromPadding).coerceAtLeast(0), anchor)
}
