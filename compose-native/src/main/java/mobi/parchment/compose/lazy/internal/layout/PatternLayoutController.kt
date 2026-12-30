// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentPattern
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SnapshotBoundaryMeta
import mobi.parchment.compose.lazy.internal.focus.CircularFocusWrapTracker
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.engine.PatternViewportEngine

internal class PatternLayoutController(
    state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : BaseParchmentLayoutController(state, scope, graphicsContext) {
    private var config: PatternLayoutConfig? = null
    private var isInspection: Boolean = false
    private var animationsDisabled: Boolean = false
    private var engine: PatternViewportEngine? by mutableStateOf(null)
    private var surfacePattern: ParchmentPattern? = null
    private var boundary: SnapshotBoundaryMeta = PrependAnchorCore.EMPTY_BOUNDARY
    private var circularInitialized: Boolean = false
    private var extraFocusEdge: Long? = null
    private var pendingSilentShift: Long = 0L
    private var prefetchViewport: IntSize = IntSize.Zero
    private var lastMeasureCommandGeneration: Int = 0

    private val prefetchEnabled: Boolean
        get() = !isInspection && config?.circular != true

    internal val activeExtraFocusEdge: Long?
        get() = extraFocusEdge

    internal val activeExtraFocusForward: Boolean
        get() = extraFocusForward

    internal val activeWrapTracker: CircularFocusWrapTracker
        get() = wrapTracker

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val activeItemProvider: LazyLayoutItemProvider
        get() = currentProvider

    override val activeSnapshot: ParchmentSnapshot
        get() = currentProvider

    override val orientation: Orientation
        get() = config?.pattern?.orientation ?: Orientation.Vertical

    override val reverseLayout: Boolean
        get() = config?.reverseLayout ?: false

    override val lineCount: Int
        get() = engine?.lineCount() ?: 0

    override fun collectionItemInfo(index: Int): CollectionItemInfo {
        val window = engine
        val pattern = surfacePattern
        if (window == null || pattern == null || index >= window.itemCount()) return super.collectionItemInfo(index)
        val group = window.groupForPosition(index)
        val line = window.lineForGroup(group)
        val local = index - window.firstPositionInGroup(group)
        val tile = pattern.groups[group % pattern.groups.size].items[local]
        val row = if (window.isVertical) tile.top + line else tile.top.toLong()
        val column = if (window.isVertical) tile.left.toLong() else tile.left + line
        return CollectionItemInfo(
            row.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            tile.height,
            column.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            tile.width,
        )
    }

    override val breadthUnits: Int
        get() = engine?.breadthUnits() ?: 0

    override val isCircular: Boolean
        get() {
            val cfg = config ?: return false
            val win = engine ?: return false
            return cfg.circular && win.totalLength() > 0L
        }

    override val circularPeriod: Long
        get() {
            val cfg = config ?: return 0L
            val win = engine ?: return 0L
            return if (cfg.circular && win.totalLength() > 0L) {
                (win.totalLength() + cfg.spacingPx.toLong()).coerceAtLeast(1L)
            } else {
                0L
            }
        }

    fun sync(
        nextConfig: PatternLayoutConfig,
        inspection: Boolean,
        disableAnimations: Boolean,
    ) {
        val prevConfig = config
        val prevInspection = isInspection
        if (prevConfig?.circular != nextConfig.circular) {
            wrapTracker.clear()
        }
        config = nextConfig
        isInspection = inspection
        animationsDisabled = disableAnimations
        val changed = prevConfig != null && (!prevConfig.matchesLayout(nextConfig) || prevInspection != inspection)
        if (changed) {
            layoutConfigVersion++
            prefetchViewport = IntSize.Zero
        }
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val current = engine
        val currentConfig = config
        return if (current == null || currentConfig == null || surfacePattern != currentConfig.pattern) {
            null
        } else if (current.itemCount() == 0) {
            0L
        } else if (currentConfig.circular && current.totalLength() > 0L) {
            val period = (current.totalLength() + currentConfig.spacingPx.toLong()).coerceAtLeast(1L)
            val targetInPeriod = current.tileStart(index) + edgeFromPadding.toLong()
            CircularVirtualSpace.nearestCircularOffset(
                state.scrollEngine.offset,
                period,
                targetInPeriod,
                state.scrollEngine.maximum,
            )
        } else {
            (current.tileStart(index) + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        }
    }

    override fun canScrollToIndex(position: Int): Boolean = super.canScrollToIndex(position) && engine != null

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val host = state.scrollEngine.host
        val window = engine
        if (host == null || window == null || window.itemCount() <= 0) return null
        val circular = isCircular
        val rawEdge = if (forward) scrollOffset + measuredViewportExtent else scrollOffset
        val startEdge = if (circular) CircularVirtualSpace.wrapCircularPosition(rawEdge, circularPeriod) else rawEdge
        val modeFlags = (if (forward) PATTERN_SEARCH_FORWARD else 0) or (if (circular) PATTERN_SEARCH_CIRCULAR else 0)
        return runPatternBeyondBounds(window, startEdge, maxSteps, modeFlags) { edge, hasMore ->
            if (edge == null) {
                extraFocusEdge = null
                extraFocusForward = true
                host.forceRemeasure()
                null
            } else {
                extraFocusEdge = edge
                extraFocusForward = forward
                host.forceRemeasure()
                val found = block(hasMore)
                if (circular && found != null) {
                    wrapTracker.record(FocusNav.WRAP_ANY_INDEX, forward, state.scrollEngine.offset)
                }
                found
            }
        }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        check(layoutConfigVersion >= 0)
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = LayoutPlacementCore.resolveViewportSize(this, constraints, isInspection)
        val vertical = currentConfig.pattern.orientation == Orientation.Vertical
        val padding =
            LayoutPlacementCore.resolveContentPadding(
                density = this,
                paddingValues = currentConfig.contentPadding,
                orientation = currentConfig.pattern.orientation,
                layoutDirection = layoutDirection,
                reverseLayout = currentConfig.reverseLayout,
            )
        val viewportMain = if (vertical) viewportSize.height else viewportSize.width
        val viewportCross = if (vertical) viewportSize.width else viewportSize.height
        if (!prepareMeasure(provider, viewportSize, padding, animationsDisabled)) {
            if (provider.itemCount == 0) clearPattern()
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val breadth = viewportCross - padding.crossTotalPx
        val window = ensureEngine(currentConfig, provider, breadth, viewportMain, padding)
        val queryOffset =
            if (currentConfig.clipToPadding) {
                state.scrollEngine.offset
            } else {
                state.scrollEngine.offset - padding.beforePx.toLong()
            }
        val queryExtent =
            if (currentConfig.clipToPadding) {
                (viewportMain - padding.beforePx - padding.afterPx).coerceAtLeast(0)
            } else {
                viewportMain
            }
        val effectiveCircular = currentConfig.circular && window.totalLength() > 0L
        val period =
            if (effectiveCircular) (window.totalLength() + currentConfig.spacingPx.toLong()).coerceAtLeast(1L) else 0L
        val visibleTiles =
            if (effectiveCircular) {
                queryCircularPatternTiles(window, period, queryOffset, queryExtent)
            } else {
                queryPatternVisibleTiles(window, queryOffset, queryExtent)
            }
        val placement =
            PlacementContext(
                vertical = vertical,
                reverseLayout = currentConfig.reverseLayout,
                layoutDirection = layoutDirection,
                viewportSize = viewportSize,
                padding = padding,
                clipToPadding = currentConfig.clipToPadding,
            )
        val pinned = FocusNav.collectPinnedIndices(state, this@PatternLayoutController)
        val extraTiles =
            placement.collectExtraTiles(this@PatternLayoutController, visibleTiles, window, pinned)
        return measureAndPlaceTiles(provider, window, visibleTiles, extraTiles, placement)
    }

    private fun clearPattern() {
        engine = null
        surfacePattern = null
        boundary = PrependAnchorCore.EMPTY_BOUNDARY
        circularInitialized = false
    }

    private fun ensureEngine(
        currentConfig: PatternLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        viewportMain: Int,
        padding: ResolvedContentPadding,
    ): PatternViewportEngine {
        val existing = engine
        val previousOffset = state.scrollEngine.offset
        val previousAnchor = state.anchor
        val sameGeo = existing != null && currentConfig.matchesEngine(existing, surfacePattern, breadth)
        if (!sameGeo) prefetchViewport = IntSize.Zero
        val resolveResult: ExtentResolveResult
        val window =
            if (sameGeo && PrependAnchorCore.isSnapshotUnchanged(provider, boundary, previousAnchor)) {
                boundary = boundary.refreshed(provider)
                resolveResult = ExtentResolveResult(ExtentReuseMode.UNCHANGED)
                checkNotNull(existing)
            } else {
                resolveResult =
                    if (sameGeo && boundary.count > 0) {
                        classifyPatternMutation(provider, boundary, previousAnchor)
                    } else {
                        boundary.afterRebuild(provider, previousAnchor)
                    }
                val built =
                    PatternViewportEngine.forChapters(
                        currentConfig.pattern.template,
                        null,
                        provider.itemCount,
                        breadth,
                        currentConfig.spacingPx,
                        currentConfig.ratio,
                    )
                engine = built
                surfacePattern = currentConfig.pattern
                boundary = PrependAnchorCore.capture(provider)
                built
            }
        val effectiveCircular = currentConfig.circular && window.totalLength() > 0L
        val maxScroll =
            if (effectiveCircular) {
                val period = (window.totalLength() + currentConfig.spacingPx.toLong()).coerceAtLeast(1L)
                CircularVirtualSpace.circularVirtualMaxScroll(period)
            } else {
                (window.totalLength() + padding.beforePx + padding.afterPx - viewportMain).coerceAtLeast(0L)
            }
        state.scrollEngine.updateBounds(maxScroll)
        pendingSilentShift =
            if (effectiveCircular) {
                val preserveOffset = circularInitialized && resolveResult.mode == ExtentReuseMode.UNCHANGED
                restoreCircularPatternOffset(window, currentConfig, provider, preserveOffset)
            } else {
                val restoreContext =
                    PatternOffsetRestoreContext(
                        resolveResult = resolveResult.forFiniteLayout(circularInitialized),
                        previousOffset = previousOffset,
                        previousAnchor = previousAnchor,
                        prependOptions = currentConfig.prependOptions,
                    )
                circularInitialized = false
                restorePatternOffset(state, provider, window, restoreContext)
            }
        return window
    }

    private fun restoreCircularPatternOffset(
        window: PatternViewportEngine,
        currentConfig: PatternLayoutConfig,
        provider: PatternItemProvider,
        preserveOffset: Boolean,
    ): Long {
        val before = state.scrollEngine.offset
        val period = (window.totalLength() + currentConfig.spacingPx.toLong()).coerceAtLeast(1L)
        val pending = state.pendingTarget
        if (pending != null) {
            state.pendingTarget = null
            state.scrollEngine.setOffsetSilently(
                CircularVirtualSpace.circularCenterOffset(period) +
                    window.tileStart(pending.index) +
                    pending.scrollOffset.toLong(),
            )
            circularInitialized = true
        } else if (!preserveOffset) {
            val saved = state.anchor
            val resolved = saved?.positionIn(provider)?.takeIf { it >= 0 }
            val baseOffset =
                if (saved != null && resolved != null) {
                    CircularVirtualSpace.circularCenterOffset(period) +
                        window.tileStart(resolved) -
                        saved.edgeFromPadding.toLong()
                } else {
                    CircularVirtualSpace.circularCenterOffset(period)
                }
            state.scrollEngine.setOffsetSilently(baseOffset)
            circularInitialized = true
        }
        return state.scrollEngine.offset - before
    }

    private fun LazyLayoutMeasureScope.measureAndPlaceTiles(
        provider: PatternItemProvider,
        window: PatternViewportEngine,
        tiles: List<PatternVisibleTile>,
        extraTiles: List<PatternVisibleTile>,
        placement: PlacementContext,
    ): MeasureResult {
        val placed = ArrayList<MeasuredTilePlacement>(tiles.size + extraTiles.size)
        val infos = ArrayList<ParchmentItemInfo>(tiles.size)

        for (slot in tiles) {
            val measured =
                LayoutPlacementCore.measureItemSafely(this, slot.position, Constraints.fixed(slot.width, slot.height))
            val primary = measured.primary ?: continue
            val offset = placement.tileOffset(slot)
            val key = provider.idAt(slot.position)
            val size = IntSize(slot.width, slot.height)
            placed.add(MeasuredTilePlacement(key, primary, offset, measured.extras))
            infos.add(ParchmentItemInfo(slot.position, key, offset, size))
            animator.frame.record(key, offset, size, measured.animationSpec)
        }
        for (slot in extraTiles) {
            val measured =
                LayoutPlacementCore.measureItemSafely(this, slot.position, Constraints.fixed(slot.width, slot.height))
            val primary = measured.primary ?: continue
            val offset = placement.tileOffset(slot)
            val key = provider.idAt(slot.position)
            placed.add(MeasuredTilePlacement(key, primary, offset, measured.extras))
        }

        val currentOffset = state.scrollEngine.offset
        val jumpGeneration = state.scrollCommandGeneration + state.programmaticJumpGeneration
        val programmaticJump = jumpGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = jumpGeneration
        val isInitialBind = lastScrollOffset == null || programmaticJump
        val scrollDelta = (lastScrollOffset?.let { currentOffset - it } ?: 0L) - pendingSilentShift
        pendingSilentShift = 0L
        lastScrollOffset = currentOffset

        animator.frame.prepare(animator, placement.scrollShift(scrollDelta))

        recordLayoutState(state, provider, tiles, infos, placement)
        val resetPrefetch = prefetchViewport != placement.viewportSize
        prefetchViewport = placement.viewportSize
        if (resetPrefetch) prefetcher.cancelAll()
        if (prefetchEnabled && tiles.isNotEmpty()) {
            val prefetchWindow =
                PrefetchWindow(
                    scrollDelta = state.scrollEngine.lastConsumedPixels,
                    firstVisible = tiles.first().position,
                    lastVisible = tiles.last().position,
                    itemCount = provider.itemCount,
                    initialBind = isInitialBind || resetPrefetch,
                )
            prefetcher.update(
                window = prefetchWindow,
                config = state.prefetchConfig,
                constraintsFor = { pos -> window.tileConstraints(pos) },
            )
        }

        return layout(placement.viewportSize.width, placement.viewportSize.height) {
            LayoutPlacementCore.placeAnimatedItems(this, placed, animator)
        }
    }
}
