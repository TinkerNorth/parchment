// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.DeferredJumps
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.compose.lazy.internal.focus.ItemNode
import mobi.parchment.compose.lazy.internal.focus.SpatialCellSemanticsHost
import mobi.parchment.engine.SpatialIndexEngine

internal class SpatialGridController(
    state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : BaseParchmentLayoutController(state, scope, graphicsContext),
    SpatialCellSemanticsHost {
    private var config: SpatialGridConfig? = null
    private var flags: SpatialGridFlags = SpatialGridFlags(PaddingValues(), false, false, false, false)
    private var engine: SpatialIndexEngine? = null
    private var surfaceCache: SpatialSurfaceCache? = null
    private var previousWidthCache: SpatialSurfaceCache? = null
    private var semanticsNodes: ArrayList<ItemNode>? = null
    private var pendingSilentShift: Long = 0L
    private var prefetchAction: Int = 0
    private var refreshSemantics: Boolean = false
    private var lastPaddingTotalPx: Int = 0
    private var lastMeasureCommandGeneration: Int = 0
    private var extraFocusStart: Int = -1
    private var extraFocusEndExclusive: Int = -1

    private val jumps = DeferredJumps(state)

    override val deferredJumps: DeferredJumps?
        get() = jumps.takeIf { it.resolving }

    internal val currentSpatialEngine: SpatialIndexEngine?
        get() = engine

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val activeItemProvider: LazyLayoutItemProvider
        get() = currentProvider

    override val activeSnapshot: ParchmentSnapshot
        get() = currentProvider

    override val orientation: Orientation
        get() = Orientation.Vertical

    override val reverseLayout: Boolean
        get() = flags.reverseLayout

    override var lineCount: Int by mutableIntStateOf(0)
        private set

    override fun collectionItemInfo(index: Int): CollectionItemInfo {
        val spatial = engine
        return if (spatial != null && index < spatial.packedCount()) {
            CollectionItemInfo(spatial.itemRow(index), 1, spatial.itemLane(index), 1)
        } else {
            super.collectionItemInfo(index)
        }
    }

    override fun syncCellSemantics(
        node: ItemNode,
        attached: Boolean,
    ): CollectionItemInfo? {
        if (!attached) {
            val list = semanticsNodes
            val slot = node.semanticsSlot
            if (list != null && slot in list.indices && list[slot] === node) {
                val last = list.removeAt(list.lastIndex)
                if (slot < list.size) {
                    list[slot] = last
                    last.semanticsSlot = slot
                }
            }
            node.semanticsSlot = -1
            node.reportedRow = -1
            node.reportedColumn = -1
            return null
        }
        val idx = node.item.index
        val spatial = engine
        val packed = spatial != null && idx < spatial.packedCount()
        val row = if (packed) spatial.itemRow(idx) else idx
        val col = if (packed) spatial.itemLane(idx) else 0
        node.reportedRow = row
        node.reportedColumn = col
        if (node.semanticsSlot < 0) {
            val list = semanticsNodes ?: ArrayList<ItemNode>().also { semanticsNodes = it }
            node.semanticsSlot = list.size
            list.add(node)
        }
        return CollectionItemInfo(row, 1, col, 1)
    }

    override fun dispose() {
        super.dispose()
        previousWidthCache = null
        val list = semanticsNodes
        if (list != null) {
            for (i in list.indices) {
                val node = list[i]
                node.semanticsSlot = -1
                node.reportedRow = -1
                node.reportedColumn = -1
            }
            list.clear()
        }
    }

    override var breadthUnits: Int by mutableIntStateOf(1)
        private set

    fun sync(
        nextConfig: SpatialGridConfig,
        nextFlags: SpatialGridFlags,
    ) {
        val prevConfig = config
        val prevFlags = flags
        config = nextConfig
        flags = nextFlags
        val changed =
            prevConfig != null &&
                (!prevConfig.matchesLayout(nextConfig) || !prevFlags.matchesLayout(nextFlags))
        if (changed) {
            layoutConfigVersion++
        }
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? =
        jumps.resolve(index, edgeFromPadding) { position, edge ->
            val current = engine ?: return@resolve null
            val count = currentProvider.itemCount
            if (count <= 0) {
                0L
            } else {
                val bounded = position.coerceIn(0, count - 1)
                val owner = state.targetResolver
                val generation = state.scrollCommandGeneration
                val top = current.topOf(bounded, count)
                val target = (top + edge.toLong()).coerceAtLeast(0L)
                current.ensureThrough(target + measuredViewportExtent.toLong(), count)
                val contentSpan = current.totalExtent() + lastPaddingTotalPx.toLong()
                val rawMax = (contentSpan - measuredViewportExtent.toLong()).coerceAtLeast(0L)
                val bound =
                    if (current.packedCount() < count) {
                        maxOf(state.scrollEngine.maximum, rawMax, target + measuredViewportExtent.toLong())
                    } else {
                        rawMax
                    }
                // ItemAspectRatios can synchronously replace the command or the attached layout.
                if (state.targetResolver !== owner || generation != state.scrollCommandGeneration) return@resolve null
                state.scrollEngine.updateBounds(bound)
                target.coerceIn(0L, state.scrollEngine.maximum)
            }
        }

    override fun canScrollToIndex(position: Int): Boolean = super.canScrollToIndex(position) && engine != null

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val visible = state.layoutInfo.visibleItemsInfo
        val count = currentProvider.itemCount
        if (visible.isEmpty() || count <= 0) return null
        val bandSize = (engine?.columnCount() ?: 1).coerceAtLeast(1)
        val baseIndex = if (forward) visible.last().index else visible.first().index
        return FocusNav.runBeyondBoundsFocusSearch(
            host = state.scrollEngine.host,
            maxSteps = maxSteps,
            hasTarget = { step ->
                if (forward) {
                    baseIndex + 1 + (step - 1) * bandSize < count
                } else {
                    baseIndex - (step - 1) * bandSize > 0
                }
            },
            onStep = { step ->
                if (step == 0) {
                    extraFocusStart = -1
                    extraFocusEndExclusive = -1
                } else if (forward) {
                    val start = baseIndex + 1 + (step - 1) * bandSize
                    extraFocusStart = start
                    extraFocusEndExclusive = (start + bandSize).coerceAtMost(count)
                } else {
                    val end = baseIndex - (step - 1) * bandSize
                    extraFocusStart = (end - bandSize).coerceAtLeast(0)
                    extraFocusEndExclusive = end
                }
            },
            block = block,
        )
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        check(layoutConfigVersion >= 0)
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = LayoutPlacementCore.resolveViewportSize(this, constraints, flags.isInspection)
        val padding =
            LayoutPlacementCore.resolveContentPadding(
                this,
                flags.contentPadding,
                Orientation.Vertical,
                layoutDirection,
                flags.reverseLayout,
            )
        if (!prepareMeasure(provider, viewportSize, padding, flags.animationsDisabled, boundedChildMain = false)) {
            if (provider.itemCount == 0) {
                lineCount = 0
                breadthUnits = 1
                engine = null
                surfaceCache = null
                previousWidthCache = null
            }
            return layout(viewportSize.width, viewportSize.height) {}
        }

        lastPaddingTotalPx = padding.beforePx + padding.afterPx
        val breadth = viewportSize.width - padding.crossTotalPx
        val frame = SpatialMeasureFrame(provider, viewportSize, padding, flags)
        frame.animations = animator.frame
        val indexEngine = ensureSpatialEngine(currentConfig, frame, breadth)
        val queryOffset =
            if (flags.clipToPadding) {
                state.scrollEngine.offset
            } else {
                state.scrollEngine.offset - padding.beforePx.toLong()
            }
        val queryExtent =
            if (flags.clipToPadding) {
                (viewportSize.height - padding.beforePx - padding.afterPx).coerceAtLeast(0)
            } else {
                viewportSize.height
            }
        val visibleCount =
            if (queryExtent > 0 && breadth > 0) {
                indexEngine.queryVisible(queryOffset, queryOffset + queryExtent.toLong(), provider.itemCount)
            } else {
                0
            }
        return placeSpatialTiles(frame, indexEngine, visibleCount, queryOffset)
    }

    private fun ensureSpatialEngine(
        currentConfig: SpatialGridConfig,
        frame: SpatialMeasureFrame,
        breadth: Int,
    ): SpatialIndexEngine {
        val cached = surfaceCache
        val previousEngine = engine
        val provider = frame.provider
        val reusable = canReuseSpatialSurface(cached, currentConfig, provider, breadth)
        val resolveResult: ExtentResolveResult
        var geometryOnly = false
        var repacked = false
        val built =
            if (reusable) {
                prefetchAction = 0
                resolveResult = ExtentResolveResult(ExtentReuseMode.UNCHANGED)
                checkNotNull(cached).engine
            } else if (cached != null && isSameSpatialGeometry(cached, currentConfig, breadth)) {
                previousWidthCache = null
                val packed = cached.engine.packedCount()
                resolveResult = cached.update(provider, state.anchor)
                repacked = cached.engine.packedCount() < packed
                prefetchAction = if (!resolveResult.isReusable || repacked) 1 else 0
                surfaceCache =
                    SpatialSurfaceCache(
                        engine = cached.engine,
                        config = currentConfig,
                        itemCount = provider.itemCount,
                        snapshot = provider.snapshot,
                        boundary = PrependAnchorCore.capture(provider),
                        ratios = cached.ratios,
                    )
                cached.engine
            } else {
                val unchanged = cached?.takeIf { it.matchesData(provider) }
                geometryOnly = unchanged != null
                resolveResult =
                    if (geometryOnly) {
                        ExtentResolveResult(ExtentReuseMode.REBUILT)
                    } else {
                        (cached?.boundary ?: PrependAnchorCore.EMPTY_BOUNDARY).afterRebuild(provider, state.anchor)
                    }
                val reusableRatios = unchanged?.takeIf { it.config.aspectRatios === currentConfig.aspectRatios }
                prefetchAction =
                    if (reusableRatios != null) {
                        -1
                    } else if (cached != null) {
                        1
                    } else {
                        0
                    }
                val nextCache =
                    resolveRebuiltSpatialSurface(currentConfig, provider, breadth, unchanged, previousWidthCache)
                previousWidthCache = reusableRatios?.takeIf { it.engine.widthPx() > 0 }
                engine = nextCache.engine
                surfaceCache = nextCache
                nextCache.engine
            }
        refreshSemantics = previousEngine != null && (previousEngine !== built || repacked)
        pendingSilentShift = restoreSpatialOffset(state, frame, built, resolveResult.forRestore(state), geometryOnly)
        return built
    }

    private fun LazyLayoutMeasureScope.placeSpatialTiles(
        frame: SpatialMeasureFrame,
        indexEngine: SpatialIndexEngine,
        visibleCount: Int,
        queryOffset: Long,
    ): MeasureResult {
        val offset = state.scrollEngine.offset
        val focusRange = if (extraFocusStart >= 0) extraFocusStart until extraFocusEndExclusive else IntRange.EMPTY
        val pinned = FocusNav.collectPinnedIndices(state, this@SpatialGridController)
        // Subcomposing a visible tile can refresh semantics for all retained items. Pack
        // distant pins first so their collection cells resolve against the new geometry.
        for (index in pinned) {
            if (index in indexEngine.packedCount() until frame.provider.itemCount) {
                indexEngine.ensurePosition(index, frame.provider.itemCount)
            }
        }
        with(frame) {
            measureVisibleSpatialTiles(indexEngine, visibleCount, queryOffset)
            placeExtrasAndPinned(focusRange, pinned, indexEngine, queryOffset)
        }
        if (refreshSemantics) {
            refreshSemantics = false
            frame.syncSemanticsCells(semanticsNodes, indexEngine, focusRange, pinned)
        }
        val jumpGeneration = state.scrollCommandGeneration + state.programmaticJumpGeneration
        val programmaticJump = jumpGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = jumpGeneration
        val isInitialBind = lastScrollOffset == null || programmaticJump
        val scrollDelta = (lastScrollOffset?.let { offset - it } ?: 0L) - pendingSilentShift
        pendingSilentShift = 0L
        lastScrollOffset = offset
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val shift = IntOffset(0, if (flags.reverseLayout) clampedDelta else -clampedDelta)
        prepareItemAnimation(state, animator, shift)
        recordSpatialState(state, frame, frame.firstPos, frame.firstTop, frame.infos)
        frame.updatePrefetch(prefetcher, state, indexEngine, isInitialBind, prefetchAction)
        val complete = indexEngine.packedCount() == frame.provider.itemCount
        lineCount = if (complete) indexEngine.knownRowCount() else -1
        breadthUnits = if (complete || config?.isMasonry == true) indexEngine.columnCount() else -1
        return layoutItems(state, frame.viewportSize, frame.infos) {
            LayoutPlacementCore.placeAnimatedItems(this, frame.placed, animator)
        }
    }
}
