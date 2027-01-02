// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.PackedTileLimit
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.PrependAnchorOptions
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.ResolvedPrependTarget
import mobi.parchment.compose.lazy.internal.core.SnapshotBoundaryMeta
import mobi.parchment.compose.lazy.internal.core.dispatchPrependEvent
import mobi.parchment.compose.lazy.internal.core.setJumpOffset
import mobi.parchment.compose.lazy.internal.focus.ItemNode
import mobi.parchment.engine.SpatialIndexEngine
import mobi.parchment.widget.adapterview.ItemAspectRatios

private const val RESIZE_CAPACITY_MIN_MARGIN = 32
private const val RESIZE_CAPACITY_GROWTH_SHIFT = 2

internal class SpatialGridConfig(
    @JvmField val isMasonry: Boolean,
    @JvmField val aspectRatios: ItemAspectRatios,
    @JvmField val fixedLanes: Int,
    @JvmField val minLaneOrTargetRowPx: Int,
    @JvmField val horizontalSpacingPx: Int,
    @JvmField val verticalSpacingPx: Int,
) {
    fun matchesLayout(other: SpatialGridConfig): Boolean =
        isMasonry == other.isMasonry &&
            aspectRatios === other.aspectRatios &&
            fixedLanes == other.fixedLanes &&
            minLaneOrTargetRowPx == other.minLaneOrTargetRowPx &&
            horizontalSpacingPx == other.horizontalSpacingPx &&
            verticalSpacingPx == other.verticalSpacingPx
}

internal class SpatialGridFlags(
    @JvmField val contentPadding: PaddingValues,
    @JvmField val reverseLayout: Boolean,
    @JvmField val clipToPadding: Boolean,
    @JvmField val isInspection: Boolean,
    @JvmField val animationsDisabled: Boolean,
    @JvmField val prependOptions: PrependAnchorOptions = PrependAnchorCore.DEFAULT_OPTIONS,
) {
    fun matchesLayout(other: SpatialGridFlags): Boolean =
        contentPadding == other.contentPadding &&
            reverseLayout == other.reverseLayout &&
            clipToPadding == other.clipToPadding &&
            isInspection == other.isInspection
}

internal class SpatialMeasureFrame(
    @JvmField val provider: PatternItemProvider,
    val viewportSize: IntSize,
    @JvmField val padding: ResolvedContentPadding,
    @JvmField val flags: SpatialGridFlags,
) {
    @JvmField var placed: ArrayList<MeasuredTilePlacement> = ArrayList(0)

    @JvmField var infos: ArrayList<ParchmentItemInfo> = ArrayList(0)

    @JvmField var animations: AnimationFrameContext? = null

    @JvmField var firstPos: Int = -1

    @JvmField var firstTop: Int = 0

    @JvmField var lastPos: Int = -1

    fun resolveAnchorPosition(
        anchor: ParchmentAnchor,
        geometryOnly: Boolean,
    ): Int? {
        val index = anchor.position
        return if (geometryOnly && index < provider.itemCount && provider.idAt(index) == anchor.itemId) {
            index
        } else {
            anchor.positionIn(provider)
        }
    }

    fun tileOffset(
        left: Int,
        top: Int,
        width: Int,
        height: Int,
        layoutDirection: LayoutDirection,
    ): IntOffset {
        val mainCoord = if (flags.clipToPadding) top + padding.beforePx else top
        val rawX = padding.crossStartPx + left
        val x = if (layoutDirection == LayoutDirection.Rtl) viewportSize.width - rawX - width else rawX
        val y = if (flags.reverseLayout) viewportSize.height - mainCoord - height else mainCoord
        return IntOffset(x, y)
    }

    fun LazyLayoutMeasureScope.measureVisibleSpatialTiles(
        indexEngine: SpatialIndexEngine,
        visibleCount: Int,
        queryOffset: Long,
    ) {
        firstPos = -1
        firstTop = 0
        lastPos = -1
        if (visibleCount > 0) {
            placed = ArrayList(visibleCount)
            infos = ArrayList(visibleCount)
        }
        for (slot in 0 until visibleCount) {
            val pos = indexEngine.visiblePosition(slot)
            val width = indexEngine.itemCrossSize(pos)
            val height = indexEngine.itemMainSize(pos)
            val left = indexEngine.itemCrossStart(pos)
            val top = (indexEngine.itemStart(pos) - queryOffset).toInt()
            if (firstPos < 0) {
                firstPos = pos
                firstTop = top
            }
            lastPos = pos
            val measured = LayoutPlacementCore.measureItemSafely(this, pos, Constraints.fixed(width, height))
            val primary = measured.primary ?: continue
            val posOffset = tileOffset(left, top, width, height, layoutDirection)
            val key = provider.idAt(pos)
            val size = IntSize(width, height)
            placed.add(MeasuredTilePlacement(key, primary, posOffset, measured.extras))
            infos.add(ParchmentItemInfo(pos, key, posOffset, size))
            animations?.record(key, posOffset, size, measured.animationSpec)
        }
    }

    fun LazyLayoutMeasureScope.placeExtrasAndPinned(
        focusRange: IntRange,
        pinnedIndices: IntArray,
        indexEngine: SpatialIndexEngine,
        queryOffset: Long,
    ) {
        if (focusRange.isEmpty() && pinnedIndices.isEmpty()) return
        val seen = HashSet<Int>(infos.size + pinnedIndices.size)
        for (i in infos.indices) {
            seen.add(infos[i].index)
        }
        for (pos in focusRange) {
            if (seen.add(pos)) placeExtraFocusTile(pos, indexEngine, queryOffset)
        }
        for (i in pinnedIndices.indices) {
            val pos = pinnedIndices[i]
            if (seen.add(pos)) placeExtraFocusTile(pos, indexEngine, queryOffset)
        }
    }

    fun LazyLayoutMeasureScope.placeExtraFocusTile(
        focusIndex: Int,
        indexEngine: SpatialIndexEngine,
        queryOffset: Long,
    ) {
        if (focusIndex !in 0 until provider.itemCount || indexEngine.widthPx() <= 0) return
        indexEngine.ensurePosition(focusIndex, provider.itemCount)
        val width = indexEngine.itemCrossSize(focusIndex)
        val height = indexEngine.itemMainSize(focusIndex)
        val left = indexEngine.itemCrossStart(focusIndex)
        val delta = indexEngine.itemStart(focusIndex) - queryOffset
        val top = delta.boundedTileEdge(height, viewportSize.height)
        val measured = LayoutPlacementCore.measureItemSafely(this, focusIndex, Constraints.fixed(width, height))
        val primary = measured.primary
        if (primary != null) {
            val posOffset = tileOffset(left, top, width, height, layoutDirection)
            placed.add(MeasuredTilePlacement(provider.idAt(focusIndex), primary, posOffset, measured.extras))
        }
    }

    fun syncSemanticsCells(
        nodes: ArrayList<ItemNode>?,
        indexEngine: SpatialIndexEngine,
        focusRange: IntRange,
        pinned: IntArray,
    ) {
        if (nodes.isNullOrEmpty()) return
        val packedCount = indexEngine.packedCount()
        var i = nodes.lastIndex
        while (i >= 0) {
            val limit = nodes.size
            if (i >= limit) {
                i = limit - 1
                continue
            }
            val node = nodes[i--]
            val idx = node.item.index
            val targeted = idx in firstPos..lastPos || idx in focusRange || idx in pinned
            if (node.isAttached && targeted && idx in 0 until provider.itemCount) {
                val row = if (idx < packedCount) indexEngine.itemRow(idx) else idx
                val col = if (idx < packedCount) indexEngine.itemLane(idx) else 0
                if (row != node.reportedRow || col != node.reportedColumn) node.invalidateSemantics()
            }
        }
    }

    fun updatePrefetch(
        prefetcher: ParchmentPrefetcher,
        state: ParchmentState,
        indexEngine: SpatialIndexEngine,
        isInitialBind: Boolean,
        prefetchAction: Int,
    ) {
        val scrollMotionDelta = prefetcher.motion.delta(state)
        if (prefetchAction != 0) prefetcher.invalidateConstraints()
        val deferResize = prefetchAction < 0 && !isInitialBind
        if (flags.isInspection || firstPos < 0 || deferResize) {
            prefetcher.cancelAll()
            return
        }
        val window =
            PrefetchWindow(
                scrollDelta = scrollMotionDelta,
                firstVisible = firstPos,
                lastVisible = lastPos,
                itemCount = provider.itemCount,
                initialBind = isInitialBind,
            )
        prefetcher.update(window, state.prefetchConfig) { pos ->
            indexEngine.tileConstraints(pos, provider.itemCount)
        }
    }
}

internal class SpatialSurfaceCache(
    @JvmField val engine: SpatialIndexEngine,
    @JvmField val config: SpatialGridConfig,
    @JvmField val itemCount: Int,
    private val snapshot: ParchmentSnapshot,
    @JvmField val boundary: SnapshotBoundaryMeta,
    @JvmField val ratios: SpatialRatioCache = SpatialRatioCache(config.aspectRatios),
) {
    fun matchesData(next: PatternItemProvider): Boolean = itemCount == next.itemCount && snapshot === next.snapshot

    fun update(
        provider: PatternItemProvider,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult {
        val footerCount = PrependAnchorCore.detectAppendFooterCount(provider, boundary, anchor)
        if (footerCount >= 0) {
            val limit = itemCount - footerCount
            val firstChanged = ratios.validatePrefix(limit)
            engine.invalidateFrom(firstChanged)
            val mode = if (firstChanged < limit) ExtentReuseMode.REBUILT else ExtentReuseMode.APPENDED
            return ExtentResolveResult(mode)
        }
        ratios.clear()
        engine.invalidateFrom(0)
        return boundary.afterRebuild(provider, anchor)
    }
}

internal fun SpatialIndexEngine.tileConstraints(
    position: Int,
    itemCount: Int,
): Constraints? {
    if (itemCount <= 0 || position !in 0 until itemCount || widthPx() <= 0) return null
    ensurePosition(position, itemCount)
    return Constraints.fixed(itemCrossSize(position), itemMainSize(position))
}

internal fun isSameSpatialGeometry(
    cached: SpatialSurfaceCache,
    next: SpatialGridConfig,
    breadth: Int,
): Boolean {
    if (cached.engine.widthPx() != breadth) return false
    val prev = cached.config
    val sameMode = prev.isMasonry == next.isMasonry && prev.aspectRatios === next.aspectRatios
    val sameSizing = prev.fixedLanes == next.fixedLanes && prev.minLaneOrTargetRowPx == next.minLaneOrTargetRowPx
    val sameH = prev.horizontalSpacingPx == next.horizontalSpacingPx
    val sameV = prev.verticalSpacingPx == next.verticalSpacingPx
    return sameMode && sameSizing && sameH && sameV
}

internal fun canReuseSpatialSurface(
    cached: SpatialSurfaceCache?,
    next: SpatialGridConfig,
    provider: PatternItemProvider,
    breadth: Int,
): Boolean {
    if (cached == null) return false
    return cached.matchesData(provider) && isSameSpatialGeometry(cached, next, breadth)
}

internal fun restoreSpatialOffset(
    state: ParchmentState,
    frame: SpatialMeasureFrame,
    built: SpatialIndexEngine,
    resolveResult: ExtentResolveResult,
    geometryOnly: Boolean,
): Long {
    val count = frame.provider.itemCount
    val previousOffset = state.scrollEngine.offset
    val prependTarget =
        if (state.pendingTarget == null && resolveResult.mode == ExtentReuseMode.PREPENDED) {
            PrependAnchorCore.resolvePrependAnchor(
                provider = frame.provider,
                previousOffset = previousOffset,
                previousAnchor = state.anchor,
                resolveResult = resolveResult,
                policy = frame.flags.prependOptions.policy,
            )
        } else {
            null
        }
    val targetOffset = frame.resolveSpatialTargetOffset(state, built, resolveResult, prependTarget, geometryOnly)
    val viewportHeight = frame.viewportSize.height
    // Resolve the original destination, plus any forward travel accepted before layout.
    // A backward drag may start at the end, which still needs to be discovered.
    val forward = state.scrollEngine.postJumpPixels.coerceAtLeast(0L)
    val probeOffset = targetOffset?.let { it.coerceAtLeast(0L) + forward } ?: previousOffset
    built.ensureThrough(probeOffset + viewportHeight.toLong(), count)
    val contentSpan = built.totalExtent() + frame.padding.beforePx + frame.padding.afterPx
    val rawMax = (contentSpan - viewportHeight).coerceAtLeast(0L)
    val bound = if (built.packedCount() < count) maxOf(rawMax, probeOffset + viewportHeight) else rawMax
    state.scrollEngine.updateBounds(bound)
    if (targetOffset != null) {
        state.scrollEngine.setJumpOffset(targetOffset)
    }
    val event = prependTarget?.event
    if (prependTarget != null && event != null) {
        val anchor = ParchmentAnchor(event.anchorKey, prependTarget.anchorPosition, prependTarget.anchorEdgeFromPadding)
        state.anchor = anchor
        state.dispatchPrependEvent(frame.flags.prependOptions.onPrepend, event)
    }
    return state.scrollEngine.offset - previousOffset
}

private fun SpatialMeasureFrame.resolveSpatialTargetOffset(
    state: ParchmentState,
    built: SpatialIndexEngine,
    resolveResult: ExtentResolveResult,
    prependTarget: ResolvedPrependTarget?,
    geometryOnly: Boolean,
): Long? {
    val count = provider.itemCount
    val pending = state.pendingTarget
    val previousAnchor = state.anchor
    return when {
        pending != null -> {
            state.pendingTarget = null
            built.topOf(pending.index.coerceIn(0, count - 1), count) + pending.scrollOffset.toLong()
        }
        resolveResult.mode == ExtentReuseMode.PREPENDED ->
            when {
                prependTarget == null -> null
                prependTarget.pinToStart -> 0L
                else ->
                    (built.topOf(prependTarget.anchorPosition, count) - prependTarget.anchorEdgeFromPadding.toLong())
                        .coerceAtLeast(0L)
            }
        !resolveResult.isReusable && previousAnchor != null -> {
            val resolved = resolveAnchorPosition(previousAnchor, geometryOnly)
            if (resolved != null && resolved >= 0) {
                (built.topOf(resolved, count) - previousAnchor.edgeFromPadding.toLong()).coerceAtLeast(0L)
            } else {
                null
            }
        }
        else -> null
    }
}

internal fun recordSpatialState(
    state: ParchmentState,
    frame: SpatialMeasureFrame,
    firstPos: Int,
    firstTop: Int,
    infos: List<ParchmentItemInfo>,
) {
    val firstEdge =
        if (firstPos >= 0) {
            val mainCoord = if (frame.flags.clipToPadding) firstTop + frame.padding.beforePx else firstTop
            mainCoord - frame.padding.beforePx
        } else {
            0
        }
    val anchor = if (firstPos >= 0) ParchmentAnchor(frame.provider.idAt(firstPos), firstPos, firstEdge) else null
    val offset = state.scrollEngine.offset
    val axis =
        ParchmentAxisConfig(
            Orientation.Vertical,
            frame.flags.reverseLayout,
            frame.padding,
            frame.flags.clipToPadding,
        )
    val info =
        ParchmentLayoutInfo(
            infos,
            offset,
            offset + frame.viewportSize.height.toLong(),
            frame.provider.itemCount,
            frame.viewportSize,
            axis,
        )
    val firstOffset = (-firstEdge).coerceAtLeast(0)
    state.applyMeasureResult(info, if (firstPos >= 0) firstPos else 0, firstOffset, anchor, awaitPlacement = true)
}

internal fun resolveRebuiltSpatialSurface(
    currentConfig: SpatialGridConfig,
    provider: PatternItemProvider,
    breadth: Int,
    unchanged: SpatialSurfaceCache?,
    prior: SpatialSurfaceCache?,
): SpatialSurfaceCache {
    val reusableRatios = unchanged?.takeIf { it.config.aspectRatios === currentConfig.aspectRatios }
    if (reusableRatios != null && canReuseSpatialSurface(prior, currentConfig, provider, breadth)) {
        return checkNotNull(prior)
    }
    val ratios = reusableRatios?.ratios ?: SpatialRatioCache(currentConfig.aspectRatios)
    val prevPacked = reusableRatios?.engine?.packedCount() ?: 0
    val initialCapacity =
        if (prevPacked > 0 && provider.itemCount > 0) {
            minOf(
                provider.itemCount,
                prevPacked + maxOf(RESIZE_CAPACITY_MIN_MARGIN, prevPacked ushr RESIZE_CAPACITY_GROWTH_SHIFT),
            )
        } else {
            0
        }
    val created = buildSpatialEngine(currentConfig, breadth, ratios, initialCapacity)
    return SpatialSurfaceCache(
        engine = created,
        config = currentConfig,
        itemCount = provider.itemCount,
        snapshot = provider.snapshot,
        boundary = unchanged?.boundary ?: PrependAnchorCore.capture(provider),
        ratios = ratios,
    )
}

internal fun buildSpatialEngine(
    config: SpatialGridConfig,
    breadth: Int,
    ratios: SpatialRatioCache,
    initialCapacity: Int,
): SpatialIndexEngine =
    if (config.isMasonry) {
        val lanes =
            if (config.fixedLanes > 0) {
                config.fixedLanes
            } else {
                val pitch = config.minLaneOrTargetRowPx.toLong() + config.horizontalSpacingPx.toLong()
                ((breadth.toLong() + config.horizontalSpacingPx.toLong()) / pitch).coerceAtLeast(1L).toInt()
            }
        SpatialIndexEngine.masonry(
            ratios,
            breadth,
            lanes,
            config.horizontalSpacingPx,
            config.verticalSpacingPx,
            PackedTileLimit,
            initialCapacity,
        )
    } else {
        SpatialIndexEngine.justified(
            ratios,
            breadth,
            config.minLaneOrTargetRowPx,
            config.horizontalSpacingPx,
            PackedTileLimit,
        )
    }
