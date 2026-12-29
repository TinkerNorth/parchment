// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SnapshotBoundaryMeta
import mobi.parchment.engine.PatternViewportEngine

internal class PatternVisibleTile(
    @JvmField val position: Int,
    @JvmField val width: Int,
    @JvmField val height: Int,
    @JvmField val mainEdge: Int,
    @JvmField val crossEdge: Int,
)

internal class PatternLayoutFlags(
    @JvmField val reverseLayout: Boolean,
    @JvmField val clipToPadding: Boolean,
    @JvmField val circular: Boolean = false,
    @JvmField val prependOptions: PrependAnchorOptions = PrependAnchorCore.DEFAULT_OPTIONS,
)

internal class PatternLayoutConfig(
    @JvmField val pattern: ParchmentPattern,
    @JvmField val spacingPx: Int,
    @JvmField val ratio: Float,
    @JvmField val contentPadding: PaddingValues,
    @JvmField val flags: PatternLayoutFlags,
) {
    val reverseLayout: Boolean
        get() = flags.reverseLayout

    val clipToPadding: Boolean
        get() = flags.clipToPadding

    val circular: Boolean
        get() = flags.circular

    val prependOptions: PrependAnchorOptions
        get() = flags.prependOptions

    fun matchesLayout(other: PatternLayoutConfig): Boolean =
        pattern == other.pattern &&
            spacingPx == other.spacingPx &&
            ratio == other.ratio &&
            contentPadding == other.contentPadding &&
            reverseLayout == other.reverseLayout &&
            clipToPadding == other.clipToPadding &&
            circular == other.circular

    fun matchesEngine(
        existing: PatternViewportEngine,
        surfacePattern: ParchmentPattern?,
        breadth: Int,
    ): Boolean =
        surfacePattern == pattern &&
            existing.breadthPx() == breadth &&
            existing.spacingPx() == spacingPx &&
            existing.ratio() == ratio
}

internal class PatternOffsetRestoreContext(
    @JvmField val resolveResult: ExtentResolveResult,
    @JvmField val previousOffset: Long,
    @JvmField val previousAnchor: ParchmentAnchor?,
    @JvmField val prependOptions: PrependAnchorOptions,
)

internal fun PatternViewportEngine.tileConstraints(position: Int): Constraints? =
    if (position in 0 until itemCount()) {
        Constraints.fixed(tileWidth(position), tileHeight(position))
    } else {
        null
    }

internal fun queryPatternVisibleTiles(
    window: PatternViewportEngine,
    offset: Long,
    extent: Int,
): List<PatternVisibleTile> {
    val count = if (extent > 0 && window.itemCount() > 0) window.queryVisible(offset, extent) else 0
    if (count <= 0) return emptyList()
    val result = ArrayList<PatternVisibleTile>(count)
    for (slot in 0 until count) {
        result.add(
            PatternVisibleTile(
                position = window.visiblePosition(slot),
                width = window.visibleWidth(slot),
                height = window.visibleHeight(slot),
                mainEdge = window.visibleMainEdge(slot),
                crossEdge = window.visibleCrossEdge(slot),
            ),
        )
    }
    return result
}

internal class PlacementContext(
    val vertical: Boolean,
    val reverseLayout: Boolean,
    val layoutDirection: LayoutDirection,
    val viewportSize: IntSize,
    val padding: ResolvedContentPadding,
    val clipToPadding: Boolean,
) {
    val mirrorHorizontal: Boolean = (layoutDirection == LayoutDirection.Rtl) xor reverseLayout

    fun tileOffset(slot: PatternVisibleTile): IntOffset {
        val mainCoord = if (clipToPadding) slot.mainEdge + padding.beforePx else slot.mainEdge
        return if (vertical) {
            val x =
                if (layoutDirection == LayoutDirection.Rtl) {
                    viewportSize.width - padding.crossStartPx - slot.crossEdge - slot.width
                } else {
                    padding.crossStartPx + slot.crossEdge
                }
            val y = if (reverseLayout) viewportSize.height - mainCoord - slot.height else mainCoord
            IntOffset(x, y)
        } else {
            val x = if (mirrorHorizontal) viewportSize.width - mainCoord - slot.width else mainCoord
            val y = padding.crossStartPx + slot.crossEdge
            IntOffset(x, y)
        }
    }

    fun scrollShift(scrollDelta: Long): IntOffset {
        val clamped = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        return if (vertical) {
            IntOffset(0, if (reverseLayout) clamped else -clamped)
        } else {
            IntOffset(if (mirrorHorizontal) clamped else -clamped, 0)
        }
    }

    fun collectExtraTiles(
        controller: PatternLayoutController,
        visible: List<PatternVisibleTile>,
        window: PatternViewportEngine,
        pinnedIndices: IntArray,
    ): List<PatternVisibleTile> {
        val focusEdge = controller.activeExtraFocusEdge
        if (focusEdge == null && pinnedIndices.isEmpty()) return emptyList()
        val seen = HashSet<Int>(visible.size + pinnedIndices.size)
        for (slot in visible) {
            seen.add(slot.position)
        }
        val extras = ArrayList<PatternVisibleTile>()
        if (focusEdge != null) {
            appendEdgeExtras(controller, window, seen, extras)
        }
        appendPinnedExtras(controller, window, pinnedIndices, seen, extras)
        return extras
    }

    private fun queryExtentPx(): Int {
        val viewportMain = if (vertical) viewportSize.height else viewportSize.width
        return if (clipToPadding) (viewportMain - padding.beforePx - padding.afterPx).coerceAtLeast(0) else viewportMain
    }

    private fun baseOffsetPx(controller: PatternLayoutController): Long {
        val queryOffset = if (clipToPadding) controller.scrollOffset else controller.scrollOffset - padding.beforePx
        val period = controller.circularPeriod
        return if (period > 0L) CircularVirtualSpace.wrapCircularPosition(queryOffset, period) else queryOffset
    }

    private fun resolveExtraMain(
        controller: PatternLayoutController,
        delta: Long,
        tileMain: Int,
        preferredForward: Boolean?,
    ): Int {
        val period = controller.circularPeriod
        return if (period > 0L) {
            controller.activeWrapTracker.resolvePinnedMainCoord(
                period,
                delta,
                tileMain,
                queryExtentPx(),
                preferredForward,
            )
        } else {
            delta.toInt()
        }
    }

    private fun appendEdgeExtras(
        controller: PatternLayoutController,
        window: PatternViewportEngine,
        seen: HashSet<Int>,
        extras: MutableList<PatternVisibleTile>,
    ) {
        val focusEdge = controller.activeExtraFocusEdge ?: return
        val baseOffset = baseOffsetPx(controller)
        val count = window.queryVisible(focusEdge, 1)
        for (slot in 0 until count) {
            val pos = window.visiblePosition(slot)
            if (seen.add(pos)) {
                val width = window.visibleWidth(slot)
                val height = window.visibleHeight(slot)
                val delta = focusEdge + window.visibleMainEdge(slot).toLong() - baseOffset
                val tileMain = if (vertical) height else width
                val main = resolveExtraMain(controller, delta, tileMain, controller.activeExtraFocusForward)
                extras.add(PatternVisibleTile(pos, width, height, main, window.visibleCrossEdge(slot)))
            }
        }
    }

    private fun appendPinnedExtras(
        controller: PatternLayoutController,
        window: PatternViewportEngine,
        pinnedIndices: IntArray,
        seen: HashSet<Int>,
        extras: MutableList<PatternVisibleTile>,
    ) {
        val baseOffset = baseOffsetPx(controller)
        val period = controller.circularPeriod
        for (i in pinnedIndices.indices) {
            val pos = pinnedIndices[i]
            if (!seen.add(pos) || pos !in 0 until window.itemCount()) continue
            val tileStart = window.tileStart(pos)
            val width = window.tileWidth(pos)
            val height = window.tileHeight(pos)
            val crossEdge = window.tileCrossStart(pos)
            val tileMain = if (vertical) height else width
            val clearDist = (tileMain / 2).coerceAtLeast(1).toLong()
            val preferred =
                if (period > 0L) {
                    controller.activeWrapTracker.preferredForwardFor(pos, controller.scrollOffset, clearDist)
                } else {
                    null
                }
            val main = resolveExtraMain(controller, tileStart - baseOffset, tileMain, preferred)
            extras.add(PatternVisibleTile(pos, width, height, main, crossEdge))
        }
    }
}

internal fun classifyPatternMutation(
    provider: PatternItemProvider,
    boundary: SnapshotBoundaryMeta,
    anchor: ParchmentAnchor?,
): ExtentResolveResult {
    if (PrependAnchorCore.detectAppendFooterCount(provider, boundary, anchor) >= 0) {
        return ExtentResolveResult(ExtentReuseMode.APPENDED)
    }
    val packed = PrependAnchorCore.detectPrependPacked(provider, boundary, anchor)
    return if (packed >= 0L) {
        ExtentResolveResult(
            mode = ExtentReuseMode.PREPENDED,
            prependedCount = PrependAnchorCore.unpackDelta(packed),
            oldFirstId = PrependAnchorCore.unpackAnchorFirstId(packed, boundary),
            hasOldFirstId = true,
            insertIndex = PrependAnchorCore.unpackInsertIndex(packed),
        )
    } else {
        ExtentResolveResult(ExtentReuseMode.REBUILT)
    }
}

internal fun restorePatternOffset(
    state: ParchmentState,
    provider: PatternItemProvider,
    window: PatternViewportEngine,
    context: PatternOffsetRestoreContext,
): Long {
    val before = state.scrollEngine.offset
    val pending = state.pendingTarget
    when {
        pending != null -> {
            state.pendingTarget = null
            state.scrollEngine.setOffsetSilently(window.tileStart(pending.index) + pending.scrollOffset.toLong())
        }
        provider.itemCount == 0 -> {
            state.scrollEngine.setOffsetSilently(0L)
            state.anchor = null
        }
        context.resolveResult.mode == ExtentReuseMode.PREPENDED ->
            applyPatternPrependAnchor(state, provider, window, context)
        !context.resolveResult.isReusable -> {
            val savedAnchor = context.previousAnchor
            val resolved = savedAnchor?.positionIn(provider)
            if (savedAnchor != null && resolved != null && resolved >= 0) {
                state.scrollEngine.setOffsetSilently(window.tileStart(resolved) - savedAnchor.edgeFromPadding.toLong())
            }
        }
    }
    return state.scrollEngine.offset - before
}

private fun applyPatternPrependAnchor(
    state: ParchmentState,
    provider: PatternItemProvider,
    window: PatternViewportEngine,
    context: PatternOffsetRestoreContext,
) {
    val target =
        PrependAnchorCore.resolvePrependAnchor(
            provider = provider,
            previousOffset = context.previousOffset,
            previousAnchor = context.previousAnchor,
            resolveResult = context.resolveResult,
            policy = context.prependOptions.policy,
        ) ?: return
    if (target.pinToStart) {
        state.scrollEngine.setOffsetSilently(0L)
    } else {
        val desired = window.tileStart(target.anchorPosition) - target.anchorEdgeFromPadding.toLong()
        state.scrollEngine.setOffsetSilently(desired)
        val event = target.event
        if (event != null) {
            state.anchor = ParchmentAnchor(event.anchorKey, target.anchorPosition, target.anchorEdgeFromPadding)
            PrependAnchorCore.dispatchPrependEvent(context.prependOptions.onPrepend, event)
        }
    }
}

internal fun recordLayoutState(
    state: ParchmentState,
    provider: PatternItemProvider,
    tiles: List<PatternVisibleTile>,
    infos: List<ParchmentItemInfo>,
    placement: PlacementContext,
) {
    val firstTile = tiles.firstOrNull()
    val firstEdgeFromPadding =
        if (firstTile != null) {
            val mainCoord =
                if (placement.clipToPadding) {
                    firstTile.mainEdge + placement.padding.beforePx
                } else {
                    firstTile.mainEdge
                }
            mainCoord - placement.padding.beforePx
        } else {
            0
        }
    val anchor =
        firstTile?.let { tile ->
            ParchmentAnchor(provider.idAt(tile.position), tile.position, firstEdgeFromPadding)
        }
    val orientation = if (placement.vertical) Orientation.Vertical else Orientation.Horizontal
    val viewportMain = if (placement.vertical) placement.viewportSize.height else placement.viewportSize.width
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = infos,
            viewportStartOffset = state.scrollEngine.offset,
            viewportEndOffset = state.scrollEngine.offset + viewportMain.toLong(),
            totalItemsCount = provider.itemCount,
            viewportSize = placement.viewportSize,
            axisConfig =
                ParchmentAxisConfig(
                    orientation = orientation,
                    reverseLayout = placement.reverseLayout,
                    beforeContentPadding = placement.padding.beforePx,
                    afterContentPadding = placement.padding.afterPx,
                ),
        )
    state.applyMeasureResult(
        info = info,
        firstIndex = firstTile?.position ?: 0,
        firstOffset = (-firstEdgeFromPadding).coerceAtLeast(0),
        nextAnchor = anchor,
    )
}

internal fun buildEmptyInfo(
    config: PatternLayoutConfig,
    padding: ResolvedContentPadding,
    viewportSize: IntSize,
): ParchmentLayoutInfo =
    ParchmentLayoutInfo(
        visibleItemsInfo = emptyList(),
        viewportStartOffset = 0L,
        viewportEndOffset = 0L,
        totalItemsCount = 0,
        viewportSize = viewportSize,
        axisConfig =
            ParchmentAxisConfig(
                orientation = config.pattern.orientation,
                reverseLayout = config.reverseLayout,
                beforeContentPadding = padding.beforePx,
                afterContentPadding = padding.afterPx,
            ),
    )

internal fun queryCircularPatternTiles(
    window: PatternViewportEngine,
    period: Long,
    queryOffset: Long,
    queryExtent: Int,
): List<PatternVisibleTile> {
    val valid = queryExtent > 0 && window.itemCount() > 0 && period > 0L
    if (!valid) return emptyList()
    val wrapped = CircularVirtualSpace.wrapCircularPosition(queryOffset, period)
    val primary = queryPatternVisibleTiles(window, wrapped, queryExtent)
    val overflow = (wrapped + queryExtent.toLong() - period).toInt()
    val seamTiles = if (overflow > 0) queryPatternVisibleTiles(window, 0L, overflow) else emptyList()
    return if (seamTiles.isEmpty()) {
        primary
    } else {
        val seen = HashSet<Int>(primary.size + seamTiles.size)
        val merged = ArrayList<PatternVisibleTile>(primary.size + seamTiles.size)
        for (tile in primary) {
            seen.add(tile.position)
            merged.add(tile)
        }
        val seamShift = (period - wrapped).toInt()
        for (tile in seamTiles) {
            if (seen.add(tile.position)) {
                val shifted =
                    PatternVisibleTile(
                        position = tile.position,
                        width = tile.width,
                        height = tile.height,
                        mainEdge = tile.mainEdge + seamShift,
                        crossEdge = tile.crossEdge,
                    )
                merged.add(shifted)
            }
        }
        merged
    }
}

internal const val PATTERN_SEARCH_FORWARD: Int = 1
internal const val PATTERN_SEARCH_CIRCULAR: Int = 2

internal fun <T> runPatternBeyondBounds(
    window: PatternViewportEngine,
    startEdge: Long,
    maxSteps: Int,
    modeFlags: Int,
    stepAction: (targetEdge: Long?, hasMoreContent: Boolean) -> T?,
): T? {
    val forward = (modeFlags and PATTERN_SEARCH_FORWARD) != 0
    val circular = (modeFlags and PATTERN_SEARCH_CIRCULAR) != 0
    val limit = maxSteps.coerceAtLeast(1)
    var searchEdge = startEdge
    var result: T? = null
    var step = 1
    try {
        while (step <= limit && result == null) {
            val target = resolveNextPatternEdge(window, searchEdge, forward, circular) ?: break
            val nextEdge = if (forward) target + 1L else target
            val nextTarget = resolveNextPatternEdge(window, nextEdge, forward, circular)
            result = stepAction(target, step < limit && nextTarget != null)
            searchEdge = nextEdge
            step++
        }
    } finally {
        val cleared = stepAction(null, false)
        check(cleared == null)
    }
    return result
}

private fun resolveNextPatternEdge(
    window: PatternViewportEngine,
    edge: Long,
    forward: Boolean,
    circular: Boolean,
): Long? {
    val direct = window.adjacentEdge(edge, forward)
    val resolved =
        if (direct != PatternViewportEngine.NO_EDGE) {
            direct
        } else if (circular) {
            window.adjacentEdge(if (forward) 0L else window.totalLength(), forward)
        } else {
            PatternViewportEngine.NO_EDGE
        }
    return if (resolved != PatternViewportEngine.NO_EDGE) resolved else null
}
