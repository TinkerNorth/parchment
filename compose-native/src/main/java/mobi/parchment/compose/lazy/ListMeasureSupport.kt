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

internal const val MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS: Int = 64

internal class ListLayoutFlags(
    val reverseLayout: Boolean,
    val circular: Boolean = false,
    val prependOptions: PrependAnchorOptions = PrependAnchorOptions.Default,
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

    val prependOptions: PrependAnchorOptions
        get() = flags.prependOptions

    fun matchesLayout(other: ListLayoutConfig): Boolean =
        orientation == other.orientation &&
            spacingPx == other.spacingPx &&
            extentProvider == other.extentProvider &&
            followTailPx == other.followTailPx &&
            contentPadding == other.contentPadding &&
            reverseLayout == other.reverseLayout &&
            circular == other.circular
}

internal class ListMeasuredRow(
    val position: Int,
    val key: Long,
    val placeable: Placeable,
    val offset: IntOffset,
    val zIndex: Float = 0f,
    val extraPlaceables: List<Placeable>? = null,
) {
    val width: Int
        get() = maxAxisDimension(placeable.width, extraPlaceables, vertical = false)

    val height: Int
        get() = maxAxisDimension(placeable.height, extraPlaceables, vertical = true)

    private fun maxAxisDimension(
        base: Int,
        extras: List<Placeable>?,
        vertical: Boolean,
    ): Int {
        if (extras == null) return base
        var best = base
        for (i in extras.indices) {
            val value = if (vertical) extras[i].height else extras[i].width
            if (value > best) best = value
        }
        return best
    }
}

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
    var firstMeasured: Int = -1
    var lastMeasured: Int = -1
    var circularMeasuredCount: Int = 0
    var pinToTail: Boolean = false
    var upwardAnchorPosition: Int = -1
    var silentOffsetShift: Long = 0L

    fun itemOffset(
        layoutDirection: LayoutDirection,
        mainCoord: Int,
        width: Int,
        height: Int,
    ): IntOffset {
        val mirrorHorizontal = (layoutDirection == LayoutDirection.Rtl) xor config.reverseLayout
        return if (vertical) {
            val rtlX = viewportSize.width - padding.crossStartPx - width
            val x = if (layoutDirection == LayoutDirection.Rtl) rtlX else padding.crossStartPx
            val y = if (config.reverseLayout) viewportSize.height - mainCoord - height else mainCoord
            IntOffset(x, y)
        } else {
            val x = if (mirrorHorizontal) viewportSize.width - mainCoord - width else mainCoord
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

    fun wasMeasured(
        position: Int,
        circular: Boolean,
    ): Boolean =
        if (firstMeasured < 0) {
            false
        } else if (circular) {
            val count = provider.itemCount
            count > 0 && Math.floorMod(position - firstMeasured, count) < circularMeasuredCount
        } else {
            position in firstMeasured..lastMeasured
        }

    fun shiftRecorded(shift: IntOffset) {
        if (shift == IntOffset.Zero) return
        for (i in rows.indices) {
            val row = rows[i]
            rows[i] =
                ListMeasuredRow(
                    row.position,
                    row.key,
                    row.placeable,
                    row.offset + shift,
                    row.zIndex,
                    row.extraPlaceables,
                )
        }
        for (i in infos.indices) {
            val info = infos[i]
            infos[i] = ParchmentItemInfo(info.index, info.key, info.offset + shift, info.size)
        }
        for (i in inputs.indices) {
            val input = inputs[i]
            inputs[i] = VisibleItemAnimationInput(input.key, input.offset + shift, input.size, input.spec)
        }
    }

    fun configureUpwardHeal(
        state: ParchmentState,
        prependAnchorPos: Int,
        programmaticJump: Boolean,
        initialOffset: Long,
    ) {
        val scrollingUp = state.scrollEngine.lastConsumedPixels < 0L && initialOffset > 0L
        upwardAnchorPosition =
            when {
                prependAnchorPos >= 0 -> prependAnchorPos
                scrollingUp && !programmaticJump -> state.anchor?.position ?: -1
                else -> -1
            }
    }

    fun LazyLayoutMeasureScope.measureWindow(
        state: ParchmentState,
        clipToPadding: Boolean,
        effectiveCircular: Boolean,
    ) {
        if (effectiveCircular) {
            measureCircularListWindow(state, this@ListMeasurePass)
        } else {
            val offset = state.scrollEngine.offset
            val overscan = state.candidateOverscanPx.toLong()
            val baseStart = if (clipToPadding) offset else (offset - padding.beforePx.toLong()).coerceAtLeast(0L)
            val queryStart = (baseStart - overscan).coerceAtLeast(0L)
            val innerExtent = (viewportMain - padding.beforePx - padding.afterPx).coerceAtLeast(0)
            val unclippedEnd = offset - padding.beforePx.toLong() + viewportMain
            val queryEnd = (if (clipToPadding) offset + innerExtent else unclippedEnd) + overscan
            measureFiniteListWindow(state, this@ListMeasurePass, queryStart, queryEnd)
        }
    }

    fun LazyLayoutMeasureScope.placeExtraFocusRow(
        focusIndex: Int,
        circular: Boolean,
        offset: Long,
    ) {
        if (focusIndex !in 0 until provider.itemCount || wasMeasured(focusIndex, circular)) return
        val measured = measureItemSafely(focusIndex, childConstraints)
        val primary = measured.primary ?: return
        val baseOffset =
            if (circular) {
                wrapCircularPosition(offset, listCircularPeriod(surface, config.spacingPx))
            } else {
                offset
            }
        val rawMain = surface.startOf(focusIndex) - baseOffset + padding.beforePx.toLong()
        val mainCoord = rawMain.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val posOffset = itemOffset(layoutDirection, mainCoord, measured.width, measured.height)
        val key = provider.idAt(focusIndex)
        rows.add(ListMeasuredRow(focusIndex, key, primary, posOffset, extraPlaceables = measured.extras))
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

internal class ListOffsetRestoreContext(
    val resolveResult: ExtentResolveResult,
    val previousOffset: Long,
    val previousAnchor: ParchmentAnchor?,
    val wasNearTail: Boolean,
    val prependOptions: PrependAnchorOptions,
) {
    fun applyPrepend(
        state: ParchmentState,
        provider: ListItemProvider,
        surface: ListExtentSurface,
    ): ListOffsetRestoreOutcome {
        val target =
            resolvePrependAnchor(
                provider = provider,
                previousOffset = previousOffset,
                previousAnchor = previousAnchor,
                resolveResult = resolveResult,
                policy = prependOptions.policy,
            ) ?: return ListOffsetRestoreOutcome()
        val before = state.scrollEngine.offset
        return if (target.pinToStart) {
            state.scrollEngine.setOffsetSilently(0L)
            ListOffsetRestoreOutcome(silentShift = state.scrollEngine.offset - before)
        } else {
            val desiredOffset = surface.startOf(target.anchorPosition) - target.anchorEdgeFromPadding.toLong()
            state.scrollEngine.setOffsetSilently(desiredOffset)
            val event = target.event
            if (event != null) {
                state.anchor = ParchmentAnchor(event.anchorKey, target.anchorPosition, target.anchorEdgeFromPadding)
                prependOptions.onPrepend?.invoke(event)
            }
            ListOffsetRestoreOutcome(
                silentShift = state.scrollEngine.offset - before,
                prependAnchorPosition = target.anchorPosition,
            )
        }
    }
}

internal class ListOffsetRestoreOutcome(
    val silentShift: Long = 0L,
    val prependAnchorPosition: Int = -1,
)

internal fun restoreListOffset(
    state: ParchmentState,
    provider: ListItemProvider,
    surface: ListExtentSurface,
    context: ListOffsetRestoreContext,
): ListOffsetRestoreOutcome {
    val pending = state.pendingTarget
    return when {
        pending != null -> {
            state.pendingTarget = null
            val bounded = pending.index.coerceIn(0, provider.itemCount - 1)
            state.scrollEngine.setOffsetSilently(surface.startOf(bounded) + pending.scrollOffset.toLong())
            ListOffsetRestoreOutcome()
        }
        context.wasNearTail -> {
            state.scrollEngine.setOffsetSilently(state.scrollEngine.maximum)
            ListOffsetRestoreOutcome()
        }
        context.resolveResult.mode == ExtentReuseMode.PREPENDED ->
            context.applyPrepend(state, provider, surface)
        !context.resolveResult.isReusable -> {
            val saved = context.previousAnchor
            val resolved = saved?.positionIn(provider)
            if (saved != null && resolved != null && resolved >= 0) {
                val before = state.scrollEngine.offset
                state.scrollEngine.setOffsetSilently(surface.startOf(resolved) - saved.edgeFromPadding.toLong())
                ListOffsetRestoreOutcome(silentShift = state.scrollEngine.offset - before)
            } else {
                ListOffsetRestoreOutcome()
            }
        }
        else -> ListOffsetRestoreOutcome()
    }
}

internal fun LazyLayoutMeasureScope.measureFiniteListWindow(
    state: ParchmentState,
    pass: ListMeasurePass,
    queryStart: Long,
    queryEnd: Long,
) {
    var currentOffset = state.scrollEngine.offset
    var effectiveEnd = queryEnd
    var cursor = pass.surface.firstIndexAt(queryStart)
    var consecutiveZeroProgress = 0
    val count = pass.provider.itemCount
    while (cursor < count && consecutiveZeroProgress < MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS) {
        val start = pass.surface.startOf(cursor)
        if (start >= effectiveEnd && pass.rows.isNotEmpty()) break
        val measured = measureItemSafely(cursor, pass.childConstraints)
        val measuredMain = if (pass.vertical) measured.height else measured.width
        if (pass.firstMeasured < 0) pass.firstMeasured = cursor
        pass.lastMeasured = cursor
        if (measuredMain + pass.config.spacingPx <= 0) {
            consecutiveZeroProgress++
        } else {
            consecutiveZeroProgress = 0
        }
        val healedShift = observeFiniteHeal(state, pass, cursor, start, measuredMain)
        if (healedShift != 0L) {
            pass.shiftRecorded(pass.scrollShift(layoutDirection, healedShift))
            effectiveEnd += healedShift
            currentOffset = state.scrollEngine.offset
        }
        val primary = measured.primary
        if (primary != null) {
            val mainCoord = (start - currentOffset + pass.padding.beforePx.toLong()).toInt()
            val posOffset = pass.itemOffset(layoutDirection, mainCoord, measured.width, measured.height)
            val key = pass.provider.idAt(cursor)
            val size = IntSize(measured.width, measured.height)
            val animSpec = measured.animationSpec ?: extractItemAnimationSpec(primary.parentData)
            pass.rows.add(ListMeasuredRow(cursor, key, primary, posOffset, extraPlaceables = measured.extras))
            pass.infos.add(ParchmentItemInfo(cursor, key, posOffset, size))
            pass.inputs.add(VisibleItemAnimationInput(key, posOffset, size, animSpec))
        }
        cursor++
    }
}

internal fun observeFiniteHeal(
    state: ParchmentState,
    pass: ListMeasurePass,
    cursor: Int,
    start: Long,
    measuredMain: Int,
): Long {
    val prevExtent = if (measuredMain > 0) pass.surface.extentOf(cursor) else measuredMain
    val healed = measuredMain > 0 && pass.surface.observeMeasured(cursor, measuredMain)
    if (!healed) return 0L
    val previousOffset = state.scrollEngine.offset
    val totalSpan = pass.surface.totalContentExtent() + pass.padding.beforePx + pass.padding.afterPx
    val updatedMax = (totalSpan - pass.viewportMain).coerceAtLeast(0L)
    state.scrollEngine.updateBounds(updatedMax)
    val diff = measuredMain.toLong() - prevExtent.toLong()
    val aboveLead = start < previousOffset || (pass.upwardAnchorPosition >= 0 && cursor < pass.upwardAnchorPosition)
    val compensateUpward = !pass.pinToTail && diff != 0L && aboveLead
    if (pass.pinToTail) {
        state.scrollEngine.setOffsetSilently(state.scrollEngine.maximum)
    } else if (compensateUpward) {
        val compensated = (previousOffset + diff).coerceIn(0L, state.scrollEngine.maximum)
        state.scrollEngine.setOffsetSilently(compensated)
        pass.silentOffsetShift += compensated - previousOffset
    }
    return state.scrollEngine.offset - previousOffset
}

internal fun LazyLayoutMeasureScope.measureCircularListWindow(
    state: ParchmentState,
    pass: ListMeasurePass,
) {
    val count = pass.provider.itemCount
    val initialOffset = state.scrollEngine.offset
    val oldPeriod = listCircularPeriod(pass.surface, pass.config.spacingPx)
    val cycle = Math.floorDiv(initialOffset, oldPeriod)
    val wrappedStart = wrapCircularPosition(initialOffset, oldPeriod)
    var cursor = pass.surface.firstIndexAt(wrappedStart)
    val firstDataIndex = Math.floorMod(cursor, count)
    val initialFirstMain = (pass.surface.startOf(cursor) - wrappedStart + pass.padding.beforePx.toLong()).toInt()
    var mainCoord = initialFirstMain
    val limit = pass.viewportMain + pass.padding.afterPx
    var safety = 0
    var consecutiveZeroProgress = 0
    var anyHealed = false
    while (mainCoord < limit && safety < count && consecutiveZeroProgress < MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS) {
        val dataIndex = Math.floorMod(cursor, count)
        val measured = measureItemSafely(dataIndex, pass.childConstraints)
        val measuredMain = if (pass.vertical) measured.height else measured.width
        if (pass.firstMeasured < 0) pass.firstMeasured = firstDataIndex
        pass.circularMeasuredCount++
        if (measuredMain > 0 && pass.surface.observeMeasured(dataIndex, measuredMain)) {
            anyHealed = true
        }
        val primary = measured.primary
        if (primary != null) {
            val posOffset = pass.itemOffset(layoutDirection, mainCoord, measured.width, measured.height)
            val key = pass.provider.idAt(dataIndex)
            val size = IntSize(measured.width, measured.height)
            val animSpec = measured.animationSpec ?: extractItemAnimationSpec(primary.parentData)
            pass.rows.add(ListMeasuredRow(dataIndex, key, primary, posOffset, extraPlaceables = measured.extras))
            pass.infos.add(ParchmentItemInfo(dataIndex, key, posOffset, size))
            pass.inputs.add(VisibleItemAnimationInput(key, posOffset, size, animSpec))
        }
        val step = measuredMain + pass.config.spacingPx
        if (step <= 0) {
            consecutiveZeroProgress++
        } else {
            consecutiveZeroProgress = 0
        }
        mainCoord += step
        cursor++
        safety++
    }
    if (anyHealed) {
        rebaseCircularOffsetAfterHeal(state, pass, firstDataIndex, initialFirstMain, cycle)
    }
}

private fun rebaseCircularOffsetAfterHeal(
    state: ParchmentState,
    pass: ListMeasurePass,
    firstDataIndex: Int,
    initialFirstMain: Int,
    cycle: Long,
) {
    val previousOffset = state.scrollEngine.offset
    val newPeriod = listCircularPeriod(pass.surface, pass.config.spacingPx)
    val newMax = circularVirtualMaxScroll(newPeriod)
    state.scrollEngine.updateBounds(newMax)
    val firstStart = pass.surface.startOf(firstDataIndex)
    val leadDelta = (initialFirstMain - pass.padding.beforePx).toLong()
    val newWrapped = Math.floorMod(firstStart - leadDelta, newPeriod)
    val safeCycle = cycle.coerceIn(1L, (newMax / newPeriod - 1L).coerceAtLeast(1L))
    val rebased = (safeCycle * newPeriod + newWrapped).coerceIn(0L, newMax)
    state.scrollEngine.setOffsetSilently(rebased)
    pass.silentOffsetShift += rebased - previousOffset
}

internal fun Placeable.PlacementScope.placeListRows(
    rows: List<ListMeasuredRow>,
    animator: ParchmentItemAnimator,
) {
    if (!animator.hasActiveAnimations) {
        for (index in rows.indices) {
            val row = rows[index]
            val z = resolvePlacedZIndex(row.placeable, row.zIndex)
            row.placeable.place(row.offset, zIndex = z)
            val extras = row.extraPlaceables ?: continue
            for (i in extras.indices) {
                extras[i].place(row.offset, zIndex = z)
            }
        }
        return
    }
    val revision = animator.frameRevision
    check(revision >= 0)
    for (index in rows.indices) {
        val row = rows[index]
        val z = resolvePlacedZIndex(row.placeable, row.zIndex)
        val animated = animator.placementFor(row.key, row.offset)
        val layer = animated.layer
        if (layer != null) {
            layer.alpha = animated.alpha
            row.placeable.placeWithLayer(animated.offset, layer, zIndex = z)
        } else if (animated.alpha < 1f) {
            row.placeable.placeWithLayer(animated.offset, zIndex = z) { alpha = animated.alpha }
        } else {
            row.placeable.place(animated.offset, zIndex = z)
        }
        val extras = row.extraPlaceables ?: continue
        for (i in extras.indices) {
            val extra = extras[i]
            if (animated.alpha < 1f) {
                extra.placeWithLayer(animated.offset, zIndex = z) { alpha = animated.alpha }
            } else {
                extra.place(animated.offset, zIndex = z)
            }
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
    val first =
        if (pass.firstMeasured >= 0 && !pass.config.circular) {
            pass.infos.firstOrNull { it.index >= pass.firstMeasured } ?: pass.infos.firstOrNull()
        } else {
            pass.infos.firstOrNull()
        }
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
