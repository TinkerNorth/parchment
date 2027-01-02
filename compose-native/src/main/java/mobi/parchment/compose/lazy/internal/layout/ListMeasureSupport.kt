// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.AnimationFrameContext
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemAnimator
import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.dispatchPrependEvent
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SafeMeasuredContent
import mobi.parchment.compose.lazy.internal.core.setJumpOffset
import mobi.parchment.compose.lazy.internal.focus.CircularFocusWrapTracker

internal const val MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS: Int = 64
private const val PACK_INDEX_SHIFT = 32
private const val LOW_INT_MASK = 0xFFFF_FFFFL

internal class ListLayoutFlags(
    @JvmField val reverseLayout: Boolean,
    @JvmField val circular: Boolean = false,
    @JvmField val prependOptions: PrependAnchorOptions = PrependAnchorCore.DEFAULT_OPTIONS,
)

internal class ListLayoutConfig(
    @JvmField val orientation: Orientation,
    @JvmField val spacingPx: Int,
    @JvmField val extentProvider: ParchmentItemExtentProvider?,
    @JvmField val followTailPx: Int,
    @JvmField val contentPadding: PaddingValues,
    @JvmField val flags: ListLayoutFlags,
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

    fun circularPeriod(surface: ListExtentSurface): Long {
        val total = surface.totalContentExtent() + spacingPx.toLong()
        return total.coerceAtLeast(1L)
    }
}

internal class ListMeasuredRow(
    @JvmField val position: Int,
    @JvmField val key: Long,
    @JvmField val placeable: Placeable,
    val offset: IntOffset,
    @JvmField val zIndex: Float = 0f,
    @JvmField val extraPlaceables: List<Placeable>? = null,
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
    @JvmField val config: ListLayoutConfig,
    @JvmField val provider: ListItemProvider,
    @JvmField val surface: ListExtentSurface,
    val childConstraints: Constraints,
    val viewportSize: IntSize,
    @JvmField val padding: ResolvedContentPadding,
) {
    @JvmField val vertical: Boolean = config.orientation == Orientation.Vertical

    @JvmField val viewportMain: Int = if (vertical) viewportSize.height else viewportSize.width

    @JvmField val rows: MutableList<ListMeasuredRow> = ArrayList()

    @JvmField val infos: MutableList<ParchmentItemInfo> = ArrayList()

    @JvmField var animations: AnimationFrameContext? = null

    @JvmField var firstMeasured: Int = -1

    @JvmField var lastMeasured: Int = -1

    @JvmField var circularMeasuredCount: Int = 0

    @JvmField var firstCircularMainCoord: Int? = null

    @JvmField var firstVisibleCircular: Long = -1L

    @JvmField var circularAnchorIndex: Int = -1

    @JvmField var circularAnchorMainCoord: Int = 0

    @JvmField var windowClipToPadding: Boolean = false

    @JvmField var pinToTail: Boolean = false

    @JvmField var upwardAnchorPosition: Int = -1

    @JvmField var silentOffsetShift: Long = 0L

    @JvmField var preparedWindow: ScrollWindow? = null

    @JvmField var prefixOrigin: Long = -1L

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
        val inputs = animations?.entries ?: return
        for (i in inputs.indices) {
            val input = inputs[i]
            input.offset += shift
        }
    }

    fun configureUpwardHeal(
        state: ParchmentState,
        restoredAnchorPos: Int,
        programmaticJump: Boolean,
        initialOffset: Long,
    ) {
        val scrollingUp = state.scrollEngine.lastConsumedPixels < 0L && initialOffset > 0L
        upwardAnchorPosition =
            when {
                restoredAnchorPos >= 0 -> restoredAnchorPos
                programmaticJump && config.circular -> -1
                programmaticJump -> state.pendingJumpIndex.coerceAtMost(provider.itemCount - 1)
                scrollingUp -> state.anchor?.position ?: -1
                else -> -1
            }
    }

    fun LazyLayoutMeasureScope.measureWindow(
        state: ParchmentState,
        clipToPadding: Boolean,
        effectiveCircular: Boolean,
    ) {
        windowClipToPadding = clipToPadding
        if (effectiveCircular) {
            measureCircularListWindow(state, this@ListMeasurePass, clipToPadding)
        } else {
            val offset = state.scrollEngine.offset
            val overscan = state.candidateOverscanPx.toLong()
            val baseStart = if (clipToPadding) offset else (offset - padding.beforePx.toLong()).coerceAtLeast(0L)
            val queryStart = (baseStart - overscan).coerceAtLeast(0L)
            val innerExtent = (viewportMain - padding.beforePx - padding.afterPx).coerceAtLeast(0)
            val unclippedEnd = offset - padding.beforePx.toLong() + viewportMain
            val queryEnd = (if (clipToPadding) offset + innerExtent else unclippedEnd) + overscan
            val wasPrefix = surface.usesPrefix
            measureFiniteListWindow(state, this@ListMeasurePass, queryStart, queryEnd)
            if (wasPrefix && !surface.usesPrefix) {
                val previous = state.scrollEngine.offset
                val span = surface.totalContentExtent() + padding.beforePx + padding.afterPx
                state.scrollEngine.updateBounds((span - viewportMain).coerceAtLeast(0L))
                shiftRecorded(scrollShift(layoutDirection, state.scrollEngine.offset - previous))
            }
        }
    }

    fun LazyLayoutMeasureScope.placeExtraFocusRow(
        focusIndex: Int,
        forward: Boolean,
        circular: Boolean,
        offset: Long,
    ) {
        if (focusIndex !in 0 until provider.itemCount) return
        if (wasMeasured(focusIndex, circular)) {
            val existingIdx = if (circular) rows.indexOfFirst { it.position == focusIndex } else -1
            if (existingIdx >= 0) {
                val row = rows[existingIdx]
                val measuredMain = if (vertical) row.height else row.width
                val mainEdge = if (forward) viewportMain else -measuredMain
                val posOffset = itemOffset(layoutDirection, mainEdge, row.width, row.height)
                rows[existingIdx] =
                    ListMeasuredRow(row.position, row.key, row.placeable, posOffset, row.zIndex, row.extraPlaceables)
            }
            return
        }
        val measured = measureTile(this, focusIndex)
        val primary = measured.primary
        if (primary != null) {
            val measuredMain = if (vertical) measured.height else measured.width
            val mainCoord =
                if (circular) {
                    if (forward) viewportMain else -measuredMain
                } else {
                    val rawMain = overlayStart(focusIndex) - offset + padding.beforePx.toLong()
                    val clamped = rawMain.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
                    if (forward) maxOf(clamped, viewportMain) else minOf(clamped, -measuredMain)
                }
            val posOffset = itemOffset(layoutDirection, mainCoord, measured.width, measured.height)
            rows.add(ListMeasuredRow(focusIndex, provider.idAt(focusIndex), primary, posOffset, 0f, measured.extras))
        }
    }

    fun selectFirstCircular(): ParchmentItemInfo? {
        val idx = if (firstVisibleCircular != -1L) (firstVisibleCircular ushr PACK_INDEX_SHIFT).toInt() else -1
        return infos.firstOrNull { it.index == idx } ?: infos.firstOrNull()
    }

    fun selectFirstFinite(offset: Long): ParchmentItemInfo? {
        val leadEdge = if (windowClipToPadding) padding.beforePx.toLong() else 0L
        var chosen: ParchmentItemInfo? = null
        var fallback: ParchmentItemInfo? = null
        var i = 0
        while (i < infos.size && chosen == null) {
            val item = infos[i]
            if (item.index >= firstMeasured) {
                if (fallback == null) fallback = item
                val extent = (if (vertical) item.size.height else item.size.width).toLong()
                val end = surface.startOf(item.index) - offset + padding.beforePx.toLong() + extent
                // The extent lookup includes trailing spacing. Only the row itself can anchor the viewport.
                if (end > leadEdge) {
                    chosen = item
                }
            }
            i++
        }
        return chosen ?: fallback ?: infos.firstOrNull()
    }

    fun resolveFirstEdge(
        first: ParchmentItemInfo?,
        offset: Long,
        effectiveCircular: Boolean,
    ): Int =
        when {
            first == null -> 0
            !effectiveCircular -> (surface.startOf(first.index) - offset).toInt()
            else -> {
                val hasVisible = firstVisibleCircular != -1L
                val visibleIdx = if (hasVisible) (firstVisibleCircular ushr PACK_INDEX_SHIFT).toInt() else -1
                val logicalMain =
                    if (hasVisible && first.index == visibleIdx) {
                        firstVisibleCircular.toInt()
                    } else {
                        firstCircularMainCoord ?: (if (vertical) first.offset.y else first.offset.x)
                    }
                logicalMain - padding.beforePx
            }
        }
}

internal fun restoreCircularListOffset(
    state: ParchmentState,
    provider: ListItemProvider,
    surface: ListExtentSurface,
    period: Long,
    alreadyInitialized: Boolean,
): Boolean {
    val pending = state.pendingTarget
    if (pending == null && alreadyInitialized) return true
    val wasPrefix = surface.usesPrefix
    val localOffset =
        if (pending != null) {
            state.pendingTarget = null
            val bounded = pending.index.coerceIn(0, provider.itemCount - 1)
            surface.startOf(bounded) + pending.scrollOffset.toLong()
        } else {
            val saved = state.anchor
            val resolved = saved?.positionIn(provider)?.takeIf { it >= 0 }
            if (saved != null && resolved != null) {
                surface.startOf(resolved) - saved.edgeFromPadding.toLong()
            } else {
                0L
            }
        }
    val effectivePeriod =
        if (wasPrefix && !surface.usesPrefix) {
            val updated = surface.startOf(surface.itemCount)
            state.scrollEngine.updateBounds(CircularVirtualSpace.circularVirtualMaxScroll(updated))
            updated
        } else {
            period
        }
    val center = CircularVirtualSpace.circularCenterOffset(effectivePeriod)
    if (pending != null) {
        val wrapped = CircularVirtualSpace.wrapCircularPosition(localOffset, effectivePeriod)
        state.scrollEngine.setJumpOffset(center + wrapped)
    } else {
        state.scrollEngine.setOffsetSilently(center + localOffset)
    }
    return true
}

internal class ListOffsetRestoreContext(
    @JvmField val resolveResult: ExtentResolveResult,
    @JvmField val previousOffset: Long,
    @JvmField val previousAnchor: ParchmentAnchor?,
    @JvmField val wasNearTail: Boolean,
    private val contentViewport: Int,
    @JvmField val prependOptions: PrependAnchorOptions,
) {
    @JvmField var silentShift: Long = 0L

    @JvmField var anchorPosition: Int = -1

    fun restoreAt(
        state: ParchmentState,
        surface: ListExtentSurface,
        position: Int,
        offset: Long,
    ) {
        val wasPrefix = surface.usesPrefix
        val desired = surface.startOf(position) + offset
        if (wasPrefix && !surface.usesPrefix) {
            state.scrollEngine.updateBounds((surface.totalContentExtent() - contentViewport).coerceAtLeast(0L))
        }
        anchorPosition = position
        state.scrollEngine.setOffsetSilently(desired)
    }

    fun applyPrepend(
        state: ParchmentState,
        provider: ListItemProvider,
        surface: ListExtentSurface,
    ) {
        val target =
            PrependAnchorCore.resolvePrependAnchor(
                provider = provider,
                previousOffset = previousOffset,
                previousAnchor = previousAnchor,
                resolveResult = resolveResult,
                policy = prependOptions.policy,
            ) ?: return
        val before = state.scrollEngine.offset
        if (target.pinToStart) {
            state.scrollEngine.setOffsetSilently(0L)
            silentShift = state.scrollEngine.offset - before
        } else {
            restoreAt(state, surface, target.anchorPosition, -target.anchorEdgeFromPadding.toLong())
            val event = target.event
            if (event != null) {
                state.anchor = ParchmentAnchor(event.anchorKey, target.anchorPosition, target.anchorEdgeFromPadding)
                state.dispatchPrependEvent(prependOptions.onPrepend, event)
            }
            silentShift = state.scrollEngine.offset - before
        }
    }
}

internal fun restoreListOffset(
    state: ParchmentState,
    provider: ListItemProvider,
    surface: ListExtentSurface,
    context: ListOffsetRestoreContext,
) {
    val pending = state.pendingTarget
    when {
        pending != null -> {
            state.pendingTarget = null
            val bounded = pending.index.coerceIn(0, provider.itemCount - 1)
            context.restoreAt(state, surface, bounded, pending.scrollOffset.toLong())
        }
        context.wasNearTail -> state.scrollEngine.setOffsetSilently(state.scrollEngine.maximum)
        context.resolveResult.mode == ExtentReuseMode.PREPENDED -> context.applyPrepend(state, provider, surface)
        !context.resolveResult.isReusable -> {
            val saved = context.previousAnchor
            val resolved = saved?.positionIn(provider)
            if (saved != null && resolved != null && resolved >= 0) {
                val before = state.scrollEngine.offset
                context.restoreAt(state, surface, resolved, -saved.edgeFromPadding.toLong())
                context.silentShift = state.scrollEngine.offset - before
            }
        }
    }
}

internal fun LazyLayoutMeasureScope.measureFiniteListWindow(
    state: ParchmentState,
    pass: ListMeasurePass,
    queryStart: Long,
    queryEnd: Long,
) {
    val previousOffset = state.scrollEngine.offset
    var cursor = pass.firstFiniteIndex(state, queryStart)
    var currentOffset = state.scrollEngine.offset
    var effectiveEnd = queryEnd + (currentOffset - previousOffset)
    var consecutiveZeroProgress = 0
    val count = pass.provider.itemCount
    while (cursor < count && consecutiveZeroProgress < MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS) {
        var start = pass.surface.startOf(cursor)
        if (start >= effectiveEnd && pass.rows.isNotEmpty()) break
        val measured = pass.measureTile(this, cursor)
        val measuredMain = if (pass.vertical) measured.height else measured.width
        if (pass.firstMeasured < 0) pass.firstMeasured = cursor
        pass.lastMeasured = cursor
        if (measuredMain + pass.config.spacingPx <= 0) {
            consecutiveZeroProgress++
        } else {
            consecutiveZeroProgress = 0
        }
        val wasPrefix = pass.surface.usesPrefix
        val healedShift = observeFiniteHeal(state, pass, cursor, start, measuredMain)
        if (wasPrefix && !pass.surface.usesPrefix) {
            val shiftedStart = pass.surface.startOf(cursor)
            effectiveEnd += shiftedStart - start
            currentOffset += shiftedStart - start
            start = shiftedStart
        }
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
            pass.animations?.record(key, posOffset, size, animSpec)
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
    val wasPrefix = pass.surface.usesPrefix
    val prevExtent = if (measuredMain > 0) pass.surface.extentOf(cursor) else measuredMain
    val healed = measuredMain > 0 && pass.surface.observeMeasured(cursor, measuredMain)
    val shift = if (wasPrefix && !pass.surface.usesPrefix) pass.rebasePrefix(state, cursor, start) else 0L
    if (!healed) return 0L
    val previousOffset = state.scrollEngine.offset
    val totalSpan = pass.surface.totalContentExtent() + pass.padding.beforePx + pass.padding.afterPx
    val updatedMax = (totalSpan - pass.viewportMain).coerceAtLeast(0L)
    state.scrollEngine.updateBounds(updatedMax)
    val diff = measuredMain.toLong() - prevExtent.toLong()
    val anchor = pass.upwardAnchorPosition
    val aboveLead = if (anchor >= 0) cursor < anchor else start + shift < previousOffset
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
    clipToPadding: Boolean = false,
) {
    CircularListWindowMeasurer(state, pass, clipToPadding).measure(this)
}

private class CircularMeasuredEntry(
    @JvmField val cursor: Int,
    @JvmField val dataIndex: Int,
    @JvmField var mainCoord: Int,
    @JvmField val measuredMain: Int,
    @JvmField val measured: SafeMeasuredContent,
)

private class CircularListWindowMeasurer(
    private val state: ParchmentState,
    private val pass: ListMeasurePass,
    clipToPadding: Boolean,
) {
    private val count: Int = pass.provider.itemCount
    private val spacingPx: Int = pass.config.spacingPx
    private val overscan: Int = state.candidateOverscanPx
    private val leadLimit: Int = (if (clipToPadding) pass.padding.beforePx else 0) - overscan
    private val trailLimit: Int =
        (if (clipToPadding) pass.viewportMain - pass.padding.afterPx else pass.viewportMain) + overscan
    private val initialOffset: Long = state.scrollEngine.offset
    private val wasPrefix = pass.surface.usesPrefix
    private val oldPeriod: Long = pass.config.circularPeriod(pass.surface)
    private val cycle: Long = Math.floorDiv(initialOffset, oldPeriod)
    private val wrappedStart: Long = CircularVirtualSpace.wrapCircularPosition(initialOffset, oldPeriod)
    private val startCursor: Int = pass.surface.firstIndexAt(wrappedStart)
    private val anchorDataIndex: Int = if (count > 0) Math.floorMod(startCursor, count) else 0
    private val initialFirstMain: Int =
        (pass.surface.startOf(startCursor) - wrappedStart + pass.padding.beforePx.toLong()).toInt()
    private val upwardAnchor: Int = resolveUpwardAnchor()

    private var anyHealed: Boolean = false
    private var lastStepMain: Int = 0
    private var lastStepHealDiff: Int = 0
    private var rebaseAnchorIndex: Int = anchorDataIndex
    private var rebaseAnchorMain: Int = initialFirstMain
    private var totalCompensatedDiff: Int = 0
    private var forwardEmittedCount: Int = 0
    private var skippedMeasured: HashMap<Int, SafeMeasuredContent>? = null

    fun measure(scope: LazyLayoutMeasureScope) {
        if (count <= 0) return
        val forward = measureForward(scope)
        val backfilled = backfillLeading(scope, forward)
        val direction = scope.layoutDirection
        for (i in backfilled.lastIndex downTo 0) {
            emitSingle(direction, backfilled[i])
        }
        for (i in forward.indices) {
            emitSingle(direction, forward[i])
        }
        if (pass.circularAnchorIndex < 0 && pass.firstMeasured >= 0) {
            pass.circularAnchorIndex = pass.firstMeasured
            pass.circularAnchorMainCoord = pass.firstCircularMainCoord ?: 0
        }
        if (anyHealed || (wasPrefix && !pass.surface.usesPrefix)) {
            rebaseCircularOffsetAfterHeal()
        }
    }

    private fun resolveUpwardAnchor(): Int {
        val candidate = pass.upwardAnchorPosition
        val valid = candidate in 0 until count && Math.floorMod(candidate - anchorDataIndex, count) > 0
        if (!valid) return -1
        val offsetInPeriod = Math.floorMod(pass.surface.startOf(candidate) - wrappedStart, oldPeriod)
        val expectedMain = pass.padding.beforePx.toLong() + offsetInPeriod
        return if (expectedMain < trailLimit.toLong()) candidate else -1
    }

    private fun measureForward(scope: LazyLayoutMeasureScope): ArrayList<CircularMeasuredEntry> {
        val entries = ArrayList<CircularMeasuredEntry>()
        var cursor = startCursor
        var mainCoord = initialFirstMain
        var iterations = 0
        var zeroProgress = 0
        var compensating = upwardAnchor >= 0
        val maxIterations = count * 2
        while (mainCoord < trailLimit && forwardEmittedCount < count && iterations < maxIterations) {
            if (zeroProgress >= MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS) break
            val dataIndex = Math.floorMod(cursor, count)
            if (compensating && dataIndex == upwardAnchor) {
                compensating = false
                rebaseAnchorIndex = dataIndex
                rebaseAnchorMain = mainCoord
            }
            val measured = measureAndObserve(scope, dataIndex)
            val measuredMain = lastStepMain
            val healDiff = lastStepHealDiff
            if (compensating && healDiff != 0) {
                mainCoord -= healDiff
                totalCompensatedDiff += healDiff
                forwardEmittedCount -= shiftForwardEntries(entries, -healDiff)
            }
            val candidate =
                CircularMeasuredEntry(
                    cursor = cursor,
                    dataIndex = dataIndex,
                    mainCoord = mainCoord,
                    measuredMain = measuredMain,
                    measured = measured,
                )
            recordForwardCandidate(entries, candidate)
            val stepPx = measuredMain + spacingPx
            zeroProgress = if (stepPx <= 0) zeroProgress + 1 else 0
            mainCoord += stepPx
            cursor++
            iterations++
        }
        if (compensating) {
            rebaseAnchorMain = initialFirstMain - totalCompensatedDiff
        }
        return entries
    }

    private fun recordForwardCandidate(
        entries: ArrayList<CircularMeasuredEntry>,
        entry: CircularMeasuredEntry,
    ) {
        val isBeforeLead = entry.mainCoord < leadLimit && entry.mainCoord + entry.measuredMain <= leadLimit
        if (isBeforeLead) {
            val cache = skippedMeasured ?: HashMap<Int, SafeMeasuredContent>().also { skippedMeasured = it }
            cache[entry.dataIndex] = entry.measured
        } else {
            forwardEmittedCount++
            if (entry.measured.primary != null) {
                entries.add(entry)
            }
        }
    }

    private fun backfillLeading(
        scope: LazyLayoutMeasureScope,
        forward: List<CircularMeasuredEntry>,
    ): List<CircularMeasuredEntry> {
        if (leadLimit >= trailLimit) return emptyList()
        var backCursor = startCursor - 1
        var leadingEdge = initialFirstMain
        if (forward.isNotEmpty()) {
            backCursor = forward[0].cursor - 1
            leadingEdge = forward[0].mainCoord
        }
        var totalEmitted = forwardEmittedCount
        var visited = 0
        var zeroProgress = 0
        val backfilled = ArrayList<CircularMeasuredEntry>()
        while (leadingEdge - spacingPx > leadLimit && totalEmitted < count && visited < count) {
            if (zeroProgress >= MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS) break
            val dataIndex = Math.floorMod(backCursor, count)
            val measured = measureAndObserve(scope, dataIndex)
            val measuredMain = lastStepMain
            val backMain = leadingEdge - spacingPx - measuredMain
            if (backMain < trailLimit) {
                totalEmitted++
                if (measured.primary != null) {
                    val entry =
                        CircularMeasuredEntry(
                            cursor = backCursor,
                            dataIndex = dataIndex,
                            mainCoord = backMain,
                            measuredMain = measuredMain,
                            measured = measured,
                        )
                    backfilled.add(entry)
                }
            }
            val backStepPx = measuredMain + spacingPx
            zeroProgress = if (backStepPx <= 0) zeroProgress + 1 else 0
            leadingEdge = backMain
            backCursor--
            visited++
        }
        return backfilled
    }

    private fun measureAndObserve(
        scope: LazyLayoutMeasureScope,
        dataIndex: Int,
    ): SafeMeasuredContent {
        val cached = skippedMeasured?.remove(dataIndex)
        val measured = cached ?: LayoutPlacementCore.measureItemSafely(scope, dataIndex, pass.childConstraints)
        val measuredMain = if (pass.vertical) measured.height else measured.width
        lastStepMain = measuredMain
        lastStepHealDiff =
            if (measuredMain > 0) {
                val prevExtent = pass.surface.extentOf(dataIndex)
                val healed = pass.surface.observeMeasured(dataIndex, measuredMain)
                if (healed) {
                    anyHealed = true
                    measuredMain - prevExtent
                } else {
                    0
                }
            } else {
                0
            }
        return measured
    }

    private fun shiftForwardEntries(
        entries: ArrayList<CircularMeasuredEntry>,
        delta: Int,
    ): Int {
        for (i in entries.indices) {
            entries[i].mainCoord += delta
        }
        var pruned = 0
        while (entries.isNotEmpty()) {
            val head = entries[0]
            val beforeLead = head.mainCoord < leadLimit && head.mainCoord + head.measuredMain <= leadLimit
            if (!beforeLead) break
            val dropped = entries.removeAt(0)
            val cache = skippedMeasured ?: HashMap<Int, SafeMeasuredContent>().also { skippedMeasured = it }
            cache[dropped.dataIndex] = dropped.measured
            pruned++
        }
        return pruned
    }

    private fun emitSingle(
        layoutDirection: LayoutDirection,
        entry: CircularMeasuredEntry,
    ) {
        val primary = entry.measured.primary ?: return
        if (pass.firstMeasured < 0) {
            pass.firstMeasured = entry.dataIndex
            pass.firstCircularMainCoord = entry.mainCoord
        }
        val visibleLeadEdge = if (pass.windowClipToPadding) pass.padding.beforePx else 0
        if (pass.firstVisibleCircular == -1L && entry.mainCoord + entry.measuredMain > visibleLeadEdge) {
            pass.firstVisibleCircular =
                (entry.dataIndex.toLong() shl PACK_INDEX_SHIFT) or (entry.mainCoord.toLong() and LOW_INT_MASK)
        }
        val reachesPad =
            entry.mainCoord >= pass.padding.beforePx || entry.mainCoord + entry.measuredMain > pass.padding.beforePx
        if (pass.circularAnchorIndex < 0 && reachesPad) {
            pass.circularAnchorIndex = entry.dataIndex
            pass.circularAnchorMainCoord = entry.mainCoord
        }
        pass.circularMeasuredCount++
        val posOffset = pass.itemOffset(layoutDirection, entry.mainCoord, entry.measured.width, entry.measured.height)
        val key = pass.provider.idAt(entry.dataIndex)
        val size = IntSize(entry.measured.width, entry.measured.height)
        val animSpec = entry.measured.animationSpec ?: extractItemAnimationSpec(primary.parentData)
        val row =
            ListMeasuredRow(
                position = entry.dataIndex,
                key = key,
                placeable = primary,
                offset = posOffset,
                extraPlaceables = entry.measured.extras,
            )
        pass.rows.add(row)
        pass.infos.add(ParchmentItemInfo(entry.dataIndex, key, posOffset, size))
        pass.animations?.record(key, posOffset, size, animSpec)
    }

    private fun rebaseCircularOffsetAfterHeal() {
        val previousOffset = state.scrollEngine.offset
        val newPeriod = pass.config.circularPeriod(pass.surface)
        val newMax = CircularVirtualSpace.circularVirtualMaxScroll(newPeriod)
        state.scrollEngine.updateBounds(newMax)
        val anchorStart = pass.surface.startOf(rebaseAnchorIndex)
        val leadDelta = (rebaseAnchorMain - pass.padding.beforePx).toLong()
        val newWrapped = Math.floorMod(anchorStart - leadDelta, newPeriod)
        val safeCycle = cycle.coerceIn(1L, (newMax / newPeriod - 1L).coerceAtLeast(1L))
        val rebased = (safeCycle * newPeriod + newWrapped).coerceIn(0L, newMax)
        state.scrollEngine.setOffsetSilently(rebased)
        pass.silentOffsetShift += rebased - previousOffset
    }
}

internal fun LazyLayoutMeasureScope.placePinnedListRows(
    pass: ListMeasurePass,
    pinnedIndices: IntArray,
    extraFocusIndex: Int,
    offset: Long,
    wrapTracker: CircularFocusWrapTracker,
) {
    if (pinnedIndices.isEmpty()) return
    val circular = pass.config.circular && pass.provider.itemCount > 1
    for (i in pinnedIndices.indices) {
        val pos = pinnedIndices[i]
        if (pos == extraFocusIndex) continue
        if (!pass.wasMeasured(pos, circular)) {
            placeUnmeasuredPinnedRow(pass, pos, offset, circular, wrapTracker)
        } else if (circular) {
            repositionWrappedRow(pass, pos, offset, wrapTracker)
        }
    }
}

private fun LazyLayoutMeasureScope.placeUnmeasuredPinnedRow(
    pass: ListMeasurePass,
    pos: Int,
    offset: Long,
    circular: Boolean,
    wrapTracker: CircularFocusWrapTracker,
) {
    val measured = pass.measureTile(this, pos)
    val primary = measured.primary ?: return
    val measuredMain = if (pass.vertical) measured.height else measured.width
    val mainCoord =
        if (circular) {
            val period = pass.config.circularPeriod(pass.surface)
            val effectiveWrapped =
                CircularVirtualSpace.wrapCircularPosition(offset - pass.padding.beforePx.toLong(), period)
            val clearDist = (measuredMain / 2).coerceAtLeast(1).toLong()
            val preferred = wrapTracker.preferredForwardFor(pos, offset, clearDist)
            wrapTracker.resolvePinnedMainCoord(
                period,
                pass.surface.startOf(pos) - effectiveWrapped,
                measuredMain,
                pass.viewportMain,
                preferred,
            )
        } else {
            val rawMain = pass.overlayStart(pos) - offset + pass.padding.beforePx.toLong()
            rawMain.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        }
    val posOffset = pass.itemOffset(layoutDirection, mainCoord, measured.width, measured.height)
    pass.rows.add(ListMeasuredRow(pos, pass.provider.idAt(pos), primary, posOffset, 0f, measured.extras))
}

private fun LazyLayoutMeasureScope.repositionWrappedRow(
    pass: ListMeasurePass,
    pos: Int,
    offset: Long,
    wrapTracker: CircularFocusWrapTracker,
) {
    val existingIdx = pass.rows.indexOfFirst { it.position == pos }
    if (existingIdx < 0) return
    val row = pass.rows[existingIdx]
    val measuredMain = if (pass.vertical) row.height else row.width
    val clearDist = (measuredMain / 2).coerceAtLeast(1).toLong()
    val preferred = wrapTracker.preferredForwardFor(pos, offset, clearDist) ?: return
    val period = pass.config.circularPeriod(pass.surface)
    val effectiveWrapped = CircularVirtualSpace.wrapCircularPosition(offset - pass.padding.beforePx.toLong(), period)
    val delta = pass.surface.startOf(pos) - effectiveWrapped
    val wrapped = wrapTracker.resolvePinnedMainCoord(period, delta, measuredMain, pass.viewportMain, preferred)
    val posOffset = pass.itemOffset(layoutDirection, wrapped, row.width, row.height)
    pass.rows[existingIdx] =
        ListMeasuredRow(row.position, row.key, row.placeable, posOffset, row.zIndex, row.extraPlaceables)
}

internal fun Placeable.PlacementScope.placeListRows(
    rows: List<ListMeasuredRow>,
    animator: ParchmentItemAnimator,
) {
    if (!animator.hasActiveAnimations) {
        for (index in rows.indices) {
            val row = rows[index]
            val z = LayoutPlacementCore.resolvePlacedZIndex(row.placeable, row.zIndex)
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
        val z = LayoutPlacementCore.resolvePlacedZIndex(row.placeable, row.zIndex)
        val animated = animator.placementFor(row.key, row.offset)
        LayoutPlacementCore.placeSingleAnimated(this, row.placeable, animated, z)
        val extras = row.extraPlaceables ?: continue
        for (i in extras.indices) {
            LayoutPlacementCore.placeExtraAnimated(this, extras[i], animated, z)
        }
    }
}

internal fun recordListState(
    state: ParchmentState,
    pass: ListMeasurePass,
) {
    val effectiveCircular = pass.config.circular && pass.provider.itemCount > 1
    val offset = state.scrollEngine.offset
    val first =
        if (effectiveCircular) {
            pass.selectFirstCircular()
        } else {
            pass.selectFirstFinite(offset)
        }
    val edgeFromPadding = pass.resolveFirstEdge(first, offset, effectiveCircular)
    val anchor =
        if (effectiveCircular && pass.circularAnchorIndex >= 0) {
            ParchmentAnchor(
                itemId = pass.provider.idAt(pass.circularAnchorIndex),
                position = pass.circularAnchorIndex,
                edgeFromPadding = pass.circularAnchorMainCoord - pass.padding.beforePx,
            )
        } else {
            first?.let { ParchmentAnchor(pass.provider.idAt(it.index), it.index, edgeFromPadding) }
        }
    val cfg = pass.config
    val axis = ParchmentAxisConfig(cfg.orientation, cfg.reverseLayout, pass.padding, pass.windowClipToPadding)
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = pass.infos,
            viewportStartOffset = offset,
            viewportEndOffset = offset + pass.viewportMain.toLong(),
            totalItemsCount = pass.provider.itemCount,
            viewportSize = pass.viewportSize,
            axisConfig = axis,
        )
    val firstOffset = (-edgeFromPadding).coerceAtLeast(0)
    state.applyMeasureResult(info, first?.index ?: 0, firstOffset, anchor, awaitPlacement = true)
}
