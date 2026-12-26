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

internal class ListLayoutFlags(
    val reverseLayout: Boolean,
    val circular: Boolean = false,
)

internal class ListLayoutConfig(
    val orientation: Orientation,
    val spacingPx: Int,
    val extentProvider: ItemExtentProvider?,
    val followTailPx: Int,
    val contentPadding: PaddingValues,
    val flags: ListLayoutFlags,
) {
    val reverseLayout: Boolean
        get() = flags.reverseLayout

    val circular: Boolean
        get() = flags.circular
}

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

internal fun listCircularPeriod(
    surface: ListExtentSurface,
    spacingPx: Int,
): Long = (surface.totalContentExtent() + spacingPx.toLong()).coerceAtLeast(1L)

internal fun restoreCircularListOffset(
    state: ParchmentState,
    provider: ListItemProvider,
    surface: ListExtentSurface,
    period: Long,
    alreadyInitialized: Boolean,
): Boolean {
    val pending = state.pendingTarget
    val initialized =
        if (pending != null) {
            state.pendingTarget = null
            val bounded = pending.index.coerceIn(0, provider.itemCount - 1)
            val target = circularCenterOffset(period) + surface.startOf(bounded) + pending.scrollOffset.toLong()
            state.scrollEngine.setOffsetSilently(target)
            true
        } else if (!alreadyInitialized) {
            val saved = state.anchor
            val resolved = saved?.positionIn(provider)?.takeIf { it >= 0 }
            val baseOffset =
                if (saved != null && resolved != null) {
                    circularCenterOffset(period) + surface.startOf(resolved) - saved.edgeFromPadding.toLong()
                } else {
                    circularCenterOffset(period)
                }
            state.scrollEngine.setOffsetSilently(baseOffset)
            true
        } else {
            true
        }
    return initialized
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

internal fun LazyLayoutMeasureScope.measureFiniteListWindow(
    state: ParchmentState,
    pass: ListMeasurePass,
    queryStart: Long,
    queryEnd: Long,
    offset: Long,
): Set<Int> {
    val measuredPositions = HashSet<Int>()
    var cursor = pass.surface.firstIndexAt(queryStart)
    while (cursor < pass.provider.itemCount) {
        val start = pass.surface.startOf(cursor)
        if (start >= queryEnd && pass.rows.isNotEmpty()) break
        val placeable = compose(cursor).single().measure(pass.childConstraints)
        val measuredMain = if (pass.vertical) placeable.height else placeable.width
        if (pass.surface.observeMeasured(cursor, measuredMain)) {
            val totalSpan = pass.surface.totalContentExtent() + pass.padding.beforePx + pass.padding.afterPx
            val updatedMax = (totalSpan - pass.viewportMain).coerceAtLeast(0L)
            state.scrollEngine.updateBounds(updatedMax)
        }
        val mainCoord = (start - offset + pass.padding.beforePx.toLong()).toInt()
        val posOffset = pass.itemOffset(layoutDirection, mainCoord, placeable)
        val key = pass.provider.idAt(cursor)
        val size = IntSize(placeable.width, placeable.height)
        val spec = placeable.parentData as? ParchmentItemAnimationSpec
        pass.rows.add(ListMeasuredRow(cursor, key, placeable, posOffset))
        pass.infos.add(ParchmentItemInfo(cursor, key, posOffset, size))
        pass.inputs.add(VisibleItemAnimationInput(key, posOffset, size, spec))
        measuredPositions.add(cursor)
        cursor++
    }
    return measuredPositions
}

internal fun LazyLayoutMeasureScope.measureCircularListWindow(
    pass: ListMeasurePass,
    offset: Long,
): Set<Int> {
    val count = pass.provider.itemCount
    val period = listCircularPeriod(pass.surface, pass.config.spacingPx)
    val wrappedStart = wrapCircularPosition(offset, period)
    val measuredPositions = HashSet<Int>()
    var cursor = pass.surface.firstIndexAt(wrappedStart)
    var mainCoord = (pass.surface.startOf(cursor) - wrappedStart + pass.padding.beforePx.toLong()).toInt()
    val limit = pass.viewportMain + pass.padding.afterPx
    var safety = 0
    while (mainCoord < limit && safety < count) {
        val dataIndex = Math.floorMod(cursor, count)
        if (dataIndex in measuredPositions) break
        val placeable = compose(dataIndex).single().measure(pass.childConstraints)
        val measuredMain = if (pass.vertical) placeable.height else placeable.width
        val posOffset = pass.itemOffset(layoutDirection, mainCoord, placeable)
        val key = pass.provider.idAt(dataIndex)
        val size = IntSize(placeable.width, placeable.height)
        val spec = placeable.parentData as? ParchmentItemAnimationSpec
        pass.rows.add(ListMeasuredRow(dataIndex, key, placeable, posOffset))
        pass.infos.add(ParchmentItemInfo(dataIndex, key, posOffset, size))
        pass.inputs.add(VisibleItemAnimationInput(key, posOffset, size, spec))
        measuredPositions.add(dataIndex)
        mainCoord += measuredMain + pass.config.spacingPx
        cursor++
        safety++
    }
    return measuredPositions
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
    val edgeFromPadding =
        if (first == null) {
            0
        } else if (pass.config.circular) {
            val coord = if (pass.vertical) first.offset.y else first.offset.x
            coord - pass.padding.beforePx
        } else {
            (pass.surface.startOf(first.index) - offset).toInt()
        }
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
