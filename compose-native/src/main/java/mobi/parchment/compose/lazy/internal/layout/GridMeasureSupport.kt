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
import mobi.parchment.compose.lazy.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.engine.GridSpanEngine
import mobi.parchment.widget.adapterview.HingeSpanPolicy
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup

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
    @JvmField val prependOptions: PrependAnchorOptions = PrependAnchorCore.DEFAULT_OPTIONS,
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
) {
    @JvmField var silentShift: Long = 0L

    @JvmField var prependAnchorBand: Int = -1
}

internal class GridMeasurePass(
    @JvmField val provider: PatternItemProvider,
    @JvmField val spans: GridSpanEngine,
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

    fun configureUpwardHeal(
        state: ParchmentState,
        prependBand: Int,
        programmaticJump: Boolean,
        initialOffset: Long,
    ) {
        val scrollingUp = state.scrollEngine.lastConsumedPixels < 0L && initialOffset > 0L
        val savedAnchor = state.anchor
        val anchorBand =
            if (savedAnchor != null) {
                spans.band(savedAnchor.position.coerceIn(0, provider.itemCount - 1))
            } else {
                -1
            }
        upwardAnchorBand =
            when {
                prependBand >= 0 -> prependBand
                scrollingUp && !programmaticJump -> anchorBand
                else -> -1
            }
    }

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
        val measured =
            LayoutPlacementCore.measureItemSafely(this, pos, Constraints(width, width, 0, Constraints.Infinity))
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
        val measured =
            LayoutPlacementCore.measureItemSafely(this, pos, Constraints(width, width, 0, Constraints.Infinity))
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
        val measured =
            LayoutPlacementCore.measureItemSafely(this, pos, Constraints(width, width, 0, Constraints.Infinity))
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
    spans: GridSpanEngine,
    bands: ListExtentSurface,
    context: GridOffsetRestoreContext,
) {
    val pending = state.pendingTarget
    when {
        pending != null -> {
            state.pendingTarget = null
            val band = spans.band(pending.index.coerceIn(0, provider.itemCount - 1))
            state.scrollEngine.setOffsetSilently(bands.startOf(band) + pending.scrollOffset.toLong())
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
                context.silentShift = state.scrollEngine.offset - before
            }
        }
    }
}

private fun applyGridPrependAnchor(
    state: ParchmentState,
    provider: PatternItemProvider,
    spans: GridSpanEngine,
    bands: ListExtentSurface,
    context: GridOffsetRestoreContext,
) {
    val target =
        PrependAnchorCore.resolvePrependAnchor(
            provider = provider,
            previousOffset = context.previousOffset,
            previousAnchor = context.previousAnchor,
            resolveResult = context.resolveResult,
            policy = context.prependOptions.policy,
        ) ?: return
    val before = state.scrollEngine.offset
    if (target.pinToStart) {
        state.scrollEngine.setOffsetSilently(0L)
        context.silentShift = state.scrollEngine.offset - before
    } else {
        val anchorBand = spans.band(target.anchorPosition)
        val desiredOffset = bands.startOf(anchorBand) - target.anchorEdgeFromPadding.toLong()
        state.scrollEngine.setOffsetSilently(desiredOffset)
        val event = target.event
        if (event != null) {
            state.anchor = ParchmentAnchor(event.anchorKey, target.anchorPosition, target.anchorEdgeFromPadding)
            PrependAnchorCore.dispatchPrependEvent(context.prependOptions.onPrepend, event)
        }
        context.silentShift = state.scrollEngine.offset - before
        context.prependAnchorBand = anchorBand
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

internal class GridPaneGeometry(
    @JvmField val split: ParchmentHingePaneSplit,
    @JvmField val breadthPx: Int,
    horizontalSpacingPx: Int,
    @JvmField val totalLanes: Int,
) {
    private val leftSpacing: Int = resolvePaneSpacing(split.leftPaneWidthPx, split.leftLaneCount, horizontalSpacingPx)
    private val rightSpacing: Int =
        resolvePaneSpacing(split.rightPaneWidthPx, split.rightLaneCount, horizontalSpacingPx)
    private val leftBase: Int
    private val leftExtra: Int
    private val rightBase: Int
    private val rightExtra: Int

    init {
        val leftUsable = (split.leftPaneWidthPx - leftSpacing * (split.leftLaneCount - 1)).coerceAtLeast(0)
        leftBase = leftUsable / split.leftLaneCount
        leftExtra = leftUsable % split.leftLaneCount
        val rightUsable = (split.rightPaneWidthPx - rightSpacing * (split.rightLaneCount - 1)).coerceAtLeast(0)
        rightBase = rightUsable / split.rightLaneCount
        rightExtra = rightUsable % split.rightLaneCount
    }

    fun laneLeft(laneIndex: Int): Int =
        if (laneIndex < split.leftLaneCount) {
            laneIndex * (leftBase + leftSpacing) + minOf(laneIndex, leftExtra)
        } else {
            val rightIndex = laneIndex - split.leftLaneCount
            split.rightPaneStartPx + rightIndex * (rightBase + rightSpacing) + minOf(rightIndex, rightExtra)
        }

    fun laneRight(laneIndex: Int): Int {
        val left = laneLeft(laneIndex)
        return if (laneIndex < split.leftLaneCount) {
            val width = (leftBase + if (laneIndex < leftExtra) 1 else 0).coerceAtLeast(1)
            minOf(left + width, split.leftPaneWidthPx)
        } else {
            val rightIndex = laneIndex - split.leftLaneCount
            val width = (rightBase + if (rightIndex < rightExtra) 1 else 0).coerceAtLeast(1)
            minOf(left + width, split.rightPaneStartPx + split.rightPaneWidthPx)
        }
    }

    fun spanWidth(
        laneIndex: Int,
        spanCount: Int,
    ): Int {
        if (laneIndex == 0 && spanCount >= totalLanes) return breadthPx.coerceAtLeast(1)
        val endLane = (laneIndex + spanCount - 1).coerceIn(laneIndex, totalLanes - 1)
        return (laneRight(endLane) - laneLeft(laneIndex)).coerceAtLeast(1)
    }

    companion object {
        fun createSpanEngine(
            breadthPx: Int,
            horizontalSpacingPx: Int,
            fixedLanes: Int,
            minLaneSizePx: Int,
            lookup: GridSpanSizeLookup?,
        ): GridSpanEngine {
            val spanLookup =
                lookup?.let { source ->
                    object : GridSpanEngine.SpanLookup {
                        override fun getSpanSize(
                            position: Int,
                            laneCount: Int,
                        ): Int = source.getSpanSize(position, laneCount)

                        override fun getHingeSpanPolicy(
                            position: Int,
                            laneCount: Int,
                        ): Int {
                            val policy = source.getHingeSpanPolicy(position, laneCount)
                            return if (policy == HingeSpanPolicy.LEFT_PANE_ONLY) {
                                GridSpanEngine.HINGE_LEFT_PANE_ONLY
                            } else if (policy == HingeSpanPolicy.RIGHT_PANE_ONLY) {
                                GridSpanEngine.HINGE_RIGHT_PANE_ONLY
                            } else {
                                GridSpanEngine.HINGE_SPAN_ACROSS
                            }
                        }
                    }
                }
            return if (minLaneSizePx > 0) {
                GridSpanEngine.adaptive(breadthPx, horizontalSpacingPx, minLaneSizePx, spanLookup)
            } else {
                GridSpanEngine.fixed(breadthPx, horizontalSpacingPx, fixedLanes, spanLookup)
            }
        }

        fun resolve(
            hingeBounds: ParchmentHingeBounds,
            viewportWidthPx: Int,
            padding: ResolvedContentPadding,
            layoutDirection: LayoutDirection,
            spans: GridSpanEngine,
        ): GridPaneGeometry? {
            val active =
                hingeBounds.isVerticalHinge &&
                    hingeBounds.isSeparating &&
                    !hingeBounds.isEmpty &&
                    spans.laneCount() >= 2
            if (!active || spans.breadthPx() <= 0) return null
            val physicalLeft = hingeBounds.leftPx.coerceIn(0, viewportWidthPx)
            val physicalRight = hingeBounds.rightPx.coerceIn(physicalLeft, viewportWidthPx)
            val logicalLeft =
                if (layoutDirection == LayoutDirection.Rtl) viewportWidthPx - physicalRight else physicalLeft
            val logicalRight =
                if (layoutDirection == LayoutDirection.Rtl) viewportWidthPx - physicalLeft else physicalRight
            val localHinge =
                ParchmentHingeBounds(
                    leftPx = logicalLeft - padding.crossStartPx,
                    topPx = hingeBounds.topPx,
                    rightPx = logicalRight - padding.crossStartPx,
                    bottomPx = hingeBounds.bottomPx,
                    isVerticalHinge = true,
                    isSeparating = true,
                )
            val split = localHinge.computeBookPaneSplit(spans.breadthPx(), spans.laneCount(), spans.spacingPx())
            return if (split.isSplit) {
                GridPaneGeometry(split, spans.breadthPx(), spans.spacingPx(), spans.laneCount())
            } else {
                null
            }
        }

        private fun resolvePaneSpacing(
            paneWidthPx: Int,
            laneCount: Int,
            requestedSpacingPx: Int,
        ): Int {
            if (laneCount <= 1 || requestedSpacingPx <= 0) return 0
            val maxTotalGap = (paneWidthPx - laneCount).coerceAtLeast(0)
            return minOf(requestedSpacingPx, maxTotalGap / (laneCount - 1))
        }
    }
}
