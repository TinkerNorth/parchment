// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.widget.adapterview.gridpatternview.PatternViewportSurface
import mobi.parchment.widget.adapterview.gridpatternview.PatternVisibleTile

internal class PatternLayoutController(
    state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : BaseParchmentLayoutController(state, scope, graphicsContext) {
    private var config: PatternLayoutConfig? = null
    private var isInspection: Boolean = false
    private var animationsDisabled: Boolean = false
    private var surface: PatternViewportSurface? by mutableStateOf(null)
    private var surfacePattern: ParchmentPattern? = null
    private var circularInitialized: Boolean = false
    private var extraFocusEdge: Long? = null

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

    override val orientation: Orientation
        get() = config?.pattern?.orientation ?: Orientation.Vertical

    override val reverseLayout: Boolean
        get() = config?.reverseLayout ?: false

    override val lineCount: Int
        get() = surface?.lineCount ?: 0

    override val breadthUnits: Int
        get() = surface?.breadthUnits ?: 0

    override val isCircular: Boolean
        get() {
            val cfg = config ?: return false
            val win = surface ?: return false
            return cfg.circular && win.length > 0L
        }

    override val circularPeriod: Long
        get() {
            val cfg = config ?: return 0L
            val win = surface ?: return 0L
            return if (cfg.circular && win.length > 0L) (win.length + cfg.spacingPx.toLong()).coerceAtLeast(1L) else 0L
        }

    fun sync(
        nextConfig: PatternLayoutConfig,
        inspection: Boolean,
        disableAnimations: Boolean,
    ) {
        val prevConfig = config
        val prevInspection = isInspection
        if (prevConfig?.circular != nextConfig.circular) {
            circularInitialized = false
            wrapTracker.clear()
        }
        config = nextConfig
        isInspection = inspection
        animationsDisabled = disableAnimations
        val changed = prevConfig != null && (!prevConfig.matchesLayout(nextConfig) || prevInspection != inspection)
        if (changed) {
            layoutConfigVersion++
        }
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val current = surface
        val currentConfig = config
        return if (current == null || currentConfig == null || surfacePattern != currentConfig.pattern) {
            null
        } else if (current.itemCount == 0) {
            0L
        } else if (currentConfig.circular && current.length > 0L) {
            val period = (current.length + currentConfig.spacingPx.toLong()).coerceAtLeast(1L)
            val targetInPeriod = current.tileStart(index) + edgeFromPadding.toLong()
            nearestCircularOffset(state.scrollEngine.offset, period, targetInPeriod, state.scrollEngine.maximum)
        } else {
            (current.tileStart(index) + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        }
    }

    override fun canScrollToIndex(position: Int): Boolean = super.canScrollToIndex(position) && surface != null

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val host = state.scrollEngine.host
        val window = surface
        if (host == null || window == null || window.itemCount <= 0) return null
        val circular = isCircular
        val rawEdge = if (forward) scrollOffset + measuredViewportExtent else scrollOffset
        val startEdge = if (circular) wrapCircularPosition(rawEdge, circularPeriod) else rawEdge
        var lastEdge: Long? = null
        val modeFlags = (if (forward) PATTERN_SEARCH_FORWARD else 0) or (if (circular) PATTERN_SEARCH_CIRCULAR else 0)
        val result =
            runPatternBeyondBounds(window, startEdge, maxSteps, modeFlags) { edge, hasMore ->
                if (edge == null) {
                    extraFocusEdge = null
                    extraFocusForward = true
                    host.forceRemeasure()
                    null
                } else {
                    lastEdge = edge
                    extraFocusEdge = edge
                    extraFocusForward = forward
                    host.forceRemeasure()
                    block(hasMore)
                }
            }
        if (circular && result != null && lastEdge != null) {
            wrapTracker.record(WRAP_ANY_INDEX, forward, state.scrollEngine.offset)
        }
        return result
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        check(layoutConfigVersion >= 0)
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = resolveViewportSize(constraints, isInspection)
        val vertical = currentConfig.pattern.orientation == Orientation.Vertical
        val padding =
            resolveContentPadding(
                paddingValues = currentConfig.contentPadding,
                orientation = currentConfig.pattern.orientation,
                layoutDirection = layoutDirection,
                reverseLayout = currentConfig.reverseLayout,
            )
        val viewportMain = if (vertical) viewportSize.height else viewportSize.width
        val viewportCross = if (vertical) viewportSize.width else viewportSize.height
        val breadth = (viewportCross - padding.crossTotalPx).coerceAtLeast(0)
        measuredViewportExtent = if (breadth > 0) viewportMain else 0

        if (measuredViewportExtent <= 0) {
            state.applyMeasureResult(buildEmptyInfo(currentConfig, padding, viewportSize), 0, 0, null)
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val window = ensureSurface(currentConfig, provider, breadth, viewportMain, padding)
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
        val effectiveCircular = currentConfig.circular && window.length > 0L
        val period = if (effectiveCircular) (window.length + currentConfig.spacingPx.toLong()).coerceAtLeast(1L) else 0L
        val visibleTiles =
            if (effectiveCircular) {
                queryCircularPatternTiles(window, period, queryOffset, queryExtent)
            } else {
                window.visible(queryOffset, queryExtent)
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
        val pinned = collectPinnedIndices(state, this@PatternLayoutController)
        val extraTiles =
            placement.collectExtraTiles(this@PatternLayoutController, visibleTiles, window, pinned)
        return measureAndPlaceTiles(provider, window, visibleTiles, extraTiles, placement)
    }

    private fun ensureSurface(
        currentConfig: PatternLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        viewportMain: Int,
        padding: ResolvedContentPadding,
    ): PatternViewportSurface {
        val existing = surface
        val window =
            if (
                existing != null &&
                isSurfaceReusable(existing, surfacePattern, currentConfig, provider.itemCount, breadth)
            ) {
                existing
            } else {
                val built =
                    currentConfig.pattern.groupSpec.measureSurface(
                        itemCount = provider.itemCount,
                        breadth = breadth,
                        spacing = currentConfig.spacingPx,
                        ratio = currentConfig.ratio,
                    )
                surface = built
                surfacePattern = currentConfig.pattern
                built
            }
        val reusable = window === existing
        val effectiveCircular = currentConfig.circular && window.length > 0L
        val maxScroll =
            if (effectiveCircular) {
                circularVirtualMaxScroll((window.length + currentConfig.spacingPx.toLong()).coerceAtLeast(1L))
            } else {
                (window.length + padding.beforePx + padding.afterPx - viewportMain).coerceAtLeast(0L)
            }
        state.scrollEngine.updateBounds(maxScroll)
        if (effectiveCircular) {
            val period = (window.length + currentConfig.spacingPx.toLong()).coerceAtLeast(1L)
            val pending = state.pendingTarget
            if (pending != null) {
                state.pendingTarget = null
                state.scrollEngine.setOffsetSilently(
                    circularCenterOffset(period) + window.tileStart(pending.index) + pending.scrollOffset.toLong(),
                )
                circularInitialized = true
            } else if (!circularInitialized) {
                val saved = state.anchor
                val resolved = saved?.positionIn(provider)?.takeIf { it >= 0 }
                val baseOffset =
                    if (saved != null && resolved != null) {
                        circularCenterOffset(period) + window.tileStart(resolved) - saved.edgeFromPadding.toLong()
                    } else {
                        circularCenterOffset(period)
                    }
                state.scrollEngine.setOffsetSilently(baseOffset)
                circularInitialized = true
            }
        } else {
            restorePendingOrAnchor(state, provider, window, reusable)
        }
        return window
    }

    private fun LazyLayoutMeasureScope.measureAndPlaceTiles(
        provider: PatternItemProvider,
        window: PatternViewportSurface,
        tiles: List<PatternVisibleTile>,
        extraTiles: List<PatternVisibleTile>,
        placement: PlacementContext,
    ): MeasureResult {
        val placed = ArrayList<MeasuredTilePlacement>(tiles.size + extraTiles.size)
        val infos = ArrayList<ParchmentItemInfo>(tiles.size)
        val inputs = ArrayList<VisibleItemAnimationInput>(tiles.size)

        for (slot in tiles) {
            val measured = measureItemSafely(slot.position, Constraints.fixed(slot.width, slot.height))
            val primary = measured.primary ?: continue
            val offset = placement.tileOffset(slot)
            val key = provider.idAt(slot.position)
            val size = IntSize(slot.width, slot.height)
            placed.add(MeasuredTilePlacement(key, primary, offset, measured.extras))
            infos.add(ParchmentItemInfo(slot.position, key, offset, size))
            inputs.add(VisibleItemAnimationInput(key, offset, size, measured.animationSpec))
        }
        for (slot in extraTiles) {
            val measured = measureItemSafely(slot.position, Constraints.fixed(slot.width, slot.height))
            val primary = measured.primary ?: continue
            val offset = placement.tileOffset(slot)
            val key = provider.idAt(slot.position)
            placed.add(MeasuredTilePlacement(key, primary, offset, measured.extras))
        }

        val currentOffset = state.scrollEngine.offset
        val scrollDelta = lastScrollOffset?.let { currentOffset - it } ?: 0L
        lastScrollOffset = currentOffset

        prepareAnimatorFrame(provider, currentOffset, placement.scrollShift(scrollDelta), animationsDisabled, inputs)

        recordLayoutState(state, provider, tiles, infos, placement)
        if (!isInspection && tiles.isNotEmpty() && config?.circular != true) {
            val prefetchWindow =
                PrefetchWindow(
                    scrollDelta = state.scrollEngine.lastConsumedPixels,
                    firstVisible = tiles.first().position,
                    lastVisible = tiles.last().position,
                    itemCount = provider.itemCount,
                )
            prefetcher.update(
                window = prefetchWindow,
                config = state.prefetchConfig,
                constraintsFor = { pos -> window.tileConstraints(pos) },
            )
        }

        return layout(placement.viewportSize.width, placement.viewportSize.height) {
            placeMeasuredTiles(placed, animator)
        }
    }
}
