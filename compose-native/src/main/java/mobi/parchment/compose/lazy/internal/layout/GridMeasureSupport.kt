// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentHingePaneSplit
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SafeMeasuredContent
import mobi.parchment.compose.lazy.internal.core.dispatchPrependEvent
import mobi.parchment.engine.GridSpanEngine
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.foldable.HingeSpanPolicy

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

    fun laneCount(breadth: Int): Int =
        if (minLanePx > 0) {
            GridSpanEngine.resolveAdaptiveLaneCount(breadth, minLanePx, horizontalSpacingPx)
        } else {
            fixedLanes
        }

    fun createSpanEngine(
        breadth: Int,
        panes: GridPaneGeometry?,
    ): GridSpanEngine {
        val lookup = spanSizeLookup?.let { GridSpanLookupBridge(it, panes?.rtl == true) }
        return if (panes == null) {
            GridSpanEngine.fixed(breadth, horizontalSpacingPx, laneCount(breadth), lookup)
        } else {
            GridSpanEngine.withHinge(breadth, horizontalSpacingPx, panes.totalLanes, panes.startLanes, lookup)
        }
    }

    fun matchesLayout(other: GridLayoutConfig): Boolean =
        fixedLanes == other.fixedLanes &&
            minLanePx == other.minLanePx &&
            horizontalSpacingPx == other.horizontalSpacingPx &&
            verticalSpacingPx == other.verticalSpacingPx &&
            spanSizeLookup === other.spanSizeLookup &&
            contentPadding == other.contentPadding &&
            hingeBounds == other.hingeBounds
}

internal class GridLayoutFlags(
    @JvmField val reverseLayout: Boolean = false,
    @JvmField val clipToPadding: Boolean = false,
    @JvmField val isInspection: Boolean = false,
    @JvmField val animationsDisabled: Boolean = false,
    @JvmField val prependOptions: PrependAnchorOptions = PrependAnchorCore.DEFAULT_OPTIONS,
) {
    fun matchesLayout(other: GridLayoutFlags): Boolean =
        reverseLayout == other.reverseLayout &&
            clipToPadding == other.clipToPadding &&
            isInspection == other.isInspection
}

private fun Long.clampedCoordinate(): Int = coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

internal class GridMeasurePass(
    @JvmField val provider: PatternItemProvider,
    @JvmField val spans: GridSpanEngine,
    @JvmField val bands: ListExtentSurface,
    val viewportSize: IntSize,
    @JvmField val padding: ResolvedContentPadding,
    @JvmField val reversed: Boolean,
) {
    @JvmField val placed: ArrayList<MeasuredTilePlacement> = ArrayList()

    @JvmField val infos: ArrayList<ParchmentItemInfo> = ArrayList()

    @JvmField var animations: AnimationFrameContext? = null

    @JvmField var upwardAnchorBand: Int = -1

    @JvmField var silentOffsetShift: Long = 0L

    @JvmField var paneGeometry: GridPaneGeometry? = null

    @JvmField var measurements: GridBandMeasurements? = null

    @JvmField var preparedWindow: ScrollWindow? = null

    val maximumOffset: Long
        get() {
            val span = bands.totalContentExtent() + padding.beforePx + padding.afterPx
            return (span - viewportSize.height).coerceAtLeast(0L)
        }

    fun measureTile(
        scope: LazyLayoutMeasureScope,
        position: Int,
        width: Int,
    ): SafeMeasuredContent {
        val prepared = preparedWindow?.prepared(position)
        if (prepared != null) return prepared
        val constraints = Constraints(width, width, 0, Constraints.Infinity)
        return LayoutPlacementCore.measureItemSafely(scope, position, constraints)
    }

    fun restoreBand(
        scope: LazyLayoutMeasureScope,
        state: ParchmentState,
        position: Int,
        offset: Long,
        clip: Boolean,
    ) {
        val band = spans.band(position)
        upwardAnchorBand = band
        val inner = viewportSize.height - padding.beforePx - padding.afterPx
        // A band always occupies at least one pixel, even when all its tiles are empty.
        val minimumSpan = (bands.itemCount - band) * (1L + bands.spacingPx)
        val minimumTail = minimumSpan - bands.spacingPx
        val aligned = offset == 0L && (clip || padding.beforePx == 0) && minimumTail >= inner
        val atStart = band == 0 && offset <= 0L
        if ((aligned || atStart) && state.scrollEngine.postJumpPixels == 0L) {
            state.scrollEngine.setOffsetSilently(bands.startOf(band) + offset)
        } else {
            prepareJump(scope, state, clip, band, offset)
        }
    }

    fun observeBand(
        band: Int,
        height: Int,
    ): Boolean {
        val changed = bands.observeMeasured(band, height)
        if (changed) measurements?.record(this, band, height)
        return changed
    }

    fun laneLeft(lane: Int): Int = paneGeometry?.laneLeft(lane) ?: spans.laneLeft(lane)

    fun spanWidth(
        lane: Int,
        span: Int,
    ): Int = paneGeometry?.spanWidth(lane, span) ?: spans.spanWidth(lane, span)

    fun configureUpwardHeal(
        state: ParchmentState,
        programmaticJump: Boolean,
        initialOffset: Long,
    ) {
        if (upwardAnchorBand >= 0) return
        val scrollingUp = state.scrollEngine.lastConsumedPixels < 0L && initialOffset > 0L
        val index = if (programmaticJump) state.pendingJumpIndex else state.anchor?.position ?: -1
        if ((programmaticJump || scrollingUp) && index >= 0) {
            upwardAnchorBand = spans.band(index.coerceAtMost(provider.itemCount - 1))
        }
    }

    fun placementY(
        main: Long,
        height: Int,
    ): Int {
        val physical = if (reversed) viewportSize.height.toLong() - main - height else main
        return physical.clampedCoordinate()
    }

    private fun IntOffset.shiftY(delta: Long): IntOffset = IntOffset(x, (y + delta).clampedCoordinate())

    fun shiftRecordedY(dy: Long) {
        if (dy == 0L) return
        for (i in placed.indices) {
            val item = placed[i]
            placed[i] = MeasuredTilePlacement(item.key, item.placeable, item.offset.shiftY(dy), item.extraPlaceables)
        }
        for (i in infos.indices) {
            val info = infos[i]
            infos[i] = ParchmentItemInfo(info.index, info.key, info.offset.shiftY(dy), info.size)
        }
        val inputs = animations?.entries ?: return
        for (i in inputs.indices) {
            val input = inputs[i]
            input.offset = input.offset.shiftY(dy)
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
        val measured = pass.measureTile(this, pos, width)
        val primary = measured.primary
        if (primary != null) {
            val rawMain = pass.bands.startOf(band) - offset + pass.padding.beforePx.toLong()
            val rawLeft = pass.padding.crossStartPx + pass.laneLeft(lane)
            val x =
                if (layoutDirection == LayoutDirection.Rtl) {
                    pass.viewportSize.width - rawLeft - width
                } else {
                    rawLeft
                }
            val y = pass.placementY(rawMain, measured.height)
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
    if (measuredHeight <= 0 || !pass.observeBand(band, measuredHeight)) return 0L
    val prevOffset = state.scrollEngine.offset
    state.scrollEngine.updateBounds(pass.maximumOffset)
    val anchor = pass.upwardAnchorBand
    val aboveLead = if (anchor >= 0) band < anchor else bandStart < prevOffset
    if (deltaPx != 0 && aboveLead) {
        val compensated = (prevOffset + deltaPx.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        state.scrollEngine.setOffsetSilently(compensated)
    }
    val shift = state.scrollEngine.offset - prevOffset
    if (shift != 0L) {
        pass.silentOffsetShift += shift
        pass.shiftRecordedY(if (pass.reversed) shift else -shift)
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
    val mainCoord = bandStart - offset + pass.padding.beforePx
    var maxHeight = 1
    for (pos in firstPos until endPos) {
        val lane = pass.spans.lane(pos)
        val width = pass.spanWidth(lane, pass.spans.span(pos))
        val measured = pass.measureTile(this, pos, width)
        val primary = measured.primary ?: continue
        if (measured.height > maxHeight) maxHeight = measured.height
        val rawLeft = pass.padding.crossStartPx + pass.laneLeft(lane)
        val x = if (layoutDirection == LayoutDirection.Rtl) pass.viewportSize.width - rawLeft - width else rawLeft
        val y = pass.placementY(mainCoord, measured.height)
        val itemOffset = IntOffset(x, y)
        val key = pass.provider.idAt(pos)
        val size = IntSize(width, measured.height)
        pass.placed.add(MeasuredTilePlacement(key, primary, itemOffset, measured.extras))
        pass.infos.add(ParchmentItemInfo(pos, key, itemOffset, size))
        pass.animations?.record(key, itemOffset, size, measured.animationSpec)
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
    val rawMainCoord = pass.bands.startOf(band) - state.scrollEngine.offset + pass.padding.beforePx
    var maxHeight = 1
    for (pos in firstPos until endPos) {
        val lane = pass.spans.lane(pos)
        val width = pass.spanWidth(lane, pass.spans.span(pos))
        val measured = pass.measureTile(this, pos, width)
        val primary = measured.primary ?: continue
        if (measured.height > maxHeight) maxHeight = measured.height
        val mainCoord =
            if (leading) {
                minOf(rawMainCoord, -measured.height.toLong())
            } else {
                maxOf(rawMainCoord, pass.viewportSize.height.toLong())
            }
        val rawLeft = pass.padding.crossStartPx + pass.laneLeft(lane)
        val x = if (layoutDirection == LayoutDirection.Rtl) pass.viewportSize.width - rawLeft - width else rawLeft
        val y = pass.placementY(mainCoord, measured.height)
        val key = pass.provider.idAt(pos)
        pass.placed.add(MeasuredTilePlacement(key, primary, IntOffset(x, y), measured.extras))
    }
    if (pass.observeBand(band, maxHeight)) {
        state.scrollEngine.updateBounds(pass.maximumOffset)
    }
}

internal fun LazyLayoutMeasureScope.restoreGridOffset(
    state: ParchmentState,
    pass: GridMeasurePass,
    resolveResult: ExtentResolveResult,
    previousOffset: Long,
    flags: GridLayoutFlags,
) {
    state.scrollEngine.updateBounds(pass.maximumOffset)
    val clip = flags.clipToPadding
    val pending = state.pendingTarget
    val clampedAppend =
        resolveResult.mode == ExtentReuseMode.APPENDED && previousOffset > state.scrollEngine.maximum
    when {
        pending != null -> {
            state.pendingTarget = null
            val position = pending.index.coerceIn(0, pass.provider.itemCount - 1)
            pass.restoreBand(this, state, position, pending.scrollOffset.toLong(), clip)
        }
        state.pendingJumpIndex >= 0 -> {
            val position = state.pendingJumpIndex.coerceAtMost(pass.provider.itemCount - 1)
            pass.restoreBand(this, state, position, state.pendingJumpScrollOffset.toLong(), clip)
        }
        resolveResult.mode == ExtentReuseMode.PREPENDED ->
            applyGridPrependAnchor(state, pass, resolveResult, previousOffset, flags)
        !resolveResult.isReusable || clampedAppend -> {
            val saved = state.anchor
            val resolved = saved?.positionIn(pass.provider)
            if (saved != null && resolved != null && resolved >= 0) {
                pass.restoreBand(this, state, resolved, -saved.edgeFromPadding.toLong(), clip)
                pass.silentOffsetShift = state.scrollEngine.offset - previousOffset
            }
        }
    }
}

private fun LazyLayoutMeasureScope.applyGridPrependAnchor(
    state: ParchmentState,
    pass: GridMeasurePass,
    resolveResult: ExtentResolveResult,
    previousOffset: Long,
    flags: GridLayoutFlags,
) {
    val target =
        PrependAnchorCore.resolvePrependAnchor(
            provider = pass.provider,
            previousOffset = previousOffset,
            previousAnchor = state.anchor,
            resolveResult = resolveResult,
            policy = flags.prependOptions.policy,
        ) ?: return
    if (target.pinToStart) {
        state.scrollEngine.setOffsetSilently(0L)
    } else {
        val anchorOffset = -target.anchorEdgeFromPadding.toLong()
        pass.restoreBand(this, state, target.anchorPosition, anchorOffset, flags.clipToPadding)
        val event = target.event
        if (event != null) {
            state.anchor = ParchmentAnchor(event.anchorKey, target.anchorPosition, target.anchorEdgeFromPadding)
            state.dispatchPrependEvent(flags.prependOptions.onPrepend, event)
        }
    }
    pass.silentOffsetShift = state.scrollEngine.offset - previousOffset
}

internal fun resolveGridAxisConfig(
    cached: ParchmentAxisConfig?,
    pass: GridMeasurePass,
    clipToPadding: Boolean,
): ParchmentAxisConfig {
    val padding = pass.padding
    val crossStart = if (clipToPadding) padding.crossStartPx else 0
    val crossEnd = if (clipToPadding) padding.crossEndPx else 0
    val matchesMain =
        cached != null &&
            cached.reverseLayout == pass.reversed &&
            cached.beforeContentPadding == padding.beforePx &&
            cached.afterContentPadding == padding.afterPx
    val matchesCross =
        matchesMain &&
            cached.clipToPadding == clipToPadding &&
            cached.crossPadding.x == crossStart &&
            cached.crossPadding.y == crossEnd
    return if (matchesCross) {
        checkNotNull(cached)
    } else {
        ParchmentAxisConfig(Orientation.Vertical, pass.reversed, padding, clipToPadding)
    }
}

internal fun recordGridState(
    state: ParchmentState,
    pass: GridMeasurePass,
    clipToPadding: Boolean,
    axis: ParchmentAxisConfig,
) {
    // A band can cover the leading edge with spacing or with just one of its taller tiles.
    val lead = if (clipToPadding) pass.padding.beforePx else 0
    var first = pass.infos.firstOrNull()
    for (i in pass.infos.indices) {
        val item = pass.infos[i]
        val end =
            if (pass.reversed) {
                pass.viewportSize.height.toLong() - item.offset.y
            } else {
                item.offset.y.toLong() + item.size.height
            }
        if (end > lead) {
            first = item
            break
        }
    }
    val offset = state.scrollEngine.offset
    val edgeFromPadding = if (first != null) (pass.bands.startOf(pass.spans.band(first.index)) - offset).toInt() else 0
    val anchor = first?.let { ParchmentAnchor(pass.provider.idAt(it.index), it.index, edgeFromPadding) }
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = pass.infos,
            viewportStartOffset = offset,
            viewportEndOffset = offset + pass.viewportSize.height.toLong(),
            totalItemsCount = pass.provider.itemCount,
            viewportSize = pass.viewportSize,
            axisConfig = axis,
        )
    val firstOffset = (-edgeFromPadding).coerceAtLeast(0)
    state.applyMeasureResult(info, first?.index ?: 0, firstOffset, anchor, awaitPlacement = true)
}

private class GridSpanLookupBridge(
    private val source: GridSpanSizeLookup,
    private val rtl: Boolean,
) : GridSpanEngine.SpanLookup {
    override fun getSpanSize(
        position: Int,
        laneCount: Int,
    ): Int = source.getSpanSize(position, laneCount)

    override fun getHingeSpanPolicy(
        position: Int,
        laneCount: Int,
    ): Int {
        // The lookup names physical panes. The engine packs logical lanes before RTL placement.
        val policy = source.getHingeSpanPolicy(position, laneCount)
        return when (policy) {
            HingeSpanPolicy.LEFT_PANE_ONLY ->
                if (rtl) GridSpanEngine.HINGE_RIGHT_PANE_ONLY else GridSpanEngine.HINGE_LEFT_PANE_ONLY
            HingeSpanPolicy.RIGHT_PANE_ONLY ->
                if (rtl) GridSpanEngine.HINGE_LEFT_PANE_ONLY else GridSpanEngine.HINGE_RIGHT_PANE_ONLY
            HingeSpanPolicy.SPAN_ACROSS -> GridSpanEngine.HINGE_SPAN_ACROSS
        }
    }
}

internal class GridPaneGeometry private constructor(
    private val split: ParchmentHingePaneSplit,
    spacingPx: Int,
    @JvmField val rtl: Boolean,
) {
    @JvmField val startLanes = split.leftLaneCount

    @JvmField val totalLanes = startLanes + split.rightLaneCount
    private val start = GridSpanEngine.fixed(split.leftPaneWidthPx, spacingPx, startLanes, null)
    private val end = GridSpanEngine.fixed(split.rightPaneWidthPx, spacingPx, split.rightLaneCount, null)

    fun laneLeft(laneIndex: Int): Int =
        if (laneIndex < startLanes) {
            start.laneLeft(laneIndex)
        } else {
            split.rightPaneStartPx + end.laneLeft(laneIndex - startLanes)
        }

    fun spanWidth(
        laneIndex: Int,
        spanCount: Int,
    ): Int {
        if (laneIndex >= startLanes) return end.spanWidth(laneIndex - startLanes, spanCount)
        val endSpan = spanCount - (startLanes - laneIndex)
        return if (endSpan <= 0) {
            start.spanWidth(laneIndex, spanCount)
        } else {
            split.rightPaneStartPx + end.spanWidth(0, endSpan) - start.laneLeft(laneIndex)
        }
    }

    private fun matches(
        breadth: Int,
        lanes: Int,
        spacing: Int,
        hingeStart: Int,
        hingeEnd: Int,
    ): Boolean =
        lanes == totalLanes &&
            spacing == start.spacingPx() &&
            hingeStart == split.leftPaneWidthPx &&
            hingeEnd == split.rightPaneStartPx &&
            breadth - hingeEnd == split.rightPaneWidthPx

    companion object {
        fun resolve(
            config: GridLayoutConfig,
            viewportWidthPx: Int,
            padding: ResolvedContentPadding,
            layoutDirection: LayoutDirection,
            cached: GridPaneGeometry?,
        ): GridPaneGeometry? {
            val hinge = config.hingeBounds
            if (!hinge.isVerticalHinge || !hinge.isSeparating || hinge.isEmpty) return null
            val rtl = layoutDirection == LayoutDirection.Rtl
            val breadth = viewportWidthPx - padding.crossTotalPx
            val left = if (rtl) padding.crossEndPx else padding.crossStartPx
            val right = left + breadth
            val foldLeft = hinge.leftPx.coerceIn(left, right)
            val foldRight = hinge.rightPx.coerceIn(left, right)
            val hingeStart = if (rtl) right - foldRight else foldLeft - left
            val hingeEnd = if (rtl) right - foldLeft else foldRight - left
            val lanes = config.laneCount(breadth)
            val spacing = config.horizontalSpacingPx
            return when {
                lanes < 2 || hingeStart == 0 || hingeEnd == breadth -> null
                cached?.rtl == rtl && cached.matches(breadth, lanes, spacing, hingeStart, hingeEnd) -> cached
                else -> {
                    val local = ParchmentHingeBounds(hingeStart, hinge.topPx, hingeEnd, hinge.bottomPx, true, true)
                    GridPaneGeometry(local.computeBookPaneSplit(breadth, lanes, spacing), spacing, rtl)
                }
            }
        }
    }
}
