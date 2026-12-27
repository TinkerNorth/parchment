// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.widget.adapterview.gridpatternview.PatternViewportSurface
import mobi.parchment.widget.adapterview.gridpatternview.PatternVisibleTile

internal class PatternLayoutController(
    private val state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : LazyLayoutMeasurePolicy,
    ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    val prefetcher: ParchmentPrefetcher = ParchmentPrefetcher()
    val animator: ParchmentItemAnimator = ParchmentItemAnimator(scope, graphicsContext)

    private var config: PatternLayoutConfig? = null
    private var isInspection: Boolean = false
    private var animationsDisabled: Boolean = false
    private var surface: PatternViewportSurface? by mutableStateOf(null)
    private var surfacePattern: ParchmentPattern? = null
    private var circularInitialized: Boolean = false
    private var lastScrollOffset: Long? = null
    private var extraFocusEdge: Long? = null
    private var lastLayoutDirection: LayoutDirection = LayoutDirection.Ltr
    private var measuredViewportExtent: Int by mutableIntStateOf(0)
    private var layoutConfigVersion: Int by mutableIntStateOf(0)

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = config?.pattern?.orientation ?: Orientation.Vertical

    override val reverseLayout: Boolean
        get() = config?.reverseLayout ?: false

    override val lineCount: Int
        get() = surface?.lineCount ?: 0

    override val breadthUnits: Int
        get() = surface?.breadthUnits ?: 0

    override val viewportExtent: Int
        get() = measuredViewportExtent

    override val itemCount: Int
        get() = currentProvider.itemCount

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    fun sync(
        nextConfig: PatternLayoutConfig,
        inspection: Boolean,
        disableAnimations: Boolean,
    ) {
        val prevConfig = config
        val prevInspection = isInspection
        if (prevConfig?.circular != nextConfig.circular) {
            circularInitialized = false
        }
        config = nextConfig
        isInspection = inspection
        animationsDisabled = disableAnimations
        val changed = prevConfig != null && (!prevConfig.matchesLayout(nextConfig) || prevInspection != inspection)
        if (changed) {
            layoutConfigVersion++
            state.scrollEngine.host?.forceRemeasure()
        }
    }

    fun dispose() {
        prefetcher.cancelAll()
        animator.releaseAll()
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

    override fun indexForKey(key: Any): Int = currentProvider.getIndex(key)

    override fun scrollToIndex(position: Int): Boolean {
        val attached = state.scrollEngine.host != null && surface != null
        val inBounds = position in 0 until currentProvider.itemCount && measuredViewportExtent > 0
        val target = if (attached && inBounds) scrollOffsetForItem(position, 0) else null
        if (target == null) return false
        state.scrollEngine.jumpTo(target)
        return true
    }

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T? = searchBeyondBounds(forward, focusedBounds, 1) { block() }

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val host = state.scrollEngine.host
        val window = surface
        if (host == null || window == null) return null
        val startEdge = if (forward) scrollOffset + measuredViewportExtent else scrollOffset
        val axis = ViewportAxis(orientation, reverseLayout, lastLayoutDirection)
        val stepAction: (Long, Boolean) -> T? = { target, hasMore ->
            extraFocusEdge = target
            host.forceRemeasure()
            val previous = focusedBounds()
            val stepResult = block(hasMore)
            val destination = if (forward) target else target + 1L - measuredViewportExtent
            val current = focusedBounds()
            val beyond =
                current != null &&
                    current != previous &&
                    isBeyondViewport(current, axis, measuredViewportExtent, forward)
            if (beyond) state.scrollEngine.jumpTo(destination)
            stepResult
        }
        return try {
            PatternBeyondBoundsTraversal.run(window, startEdge, forward, maxSteps, stepAction)
        } finally {
            extraFocusEdge = null
            host.forceRemeasure()
        }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        check(layoutConfigVersion >= 0)
        lastLayoutDirection = layoutDirection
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
        val tiles =
            if (effectiveCircular) {
                val period = (window.length + currentConfig.spacingPx.toLong()).coerceAtLeast(1L)
                queryCircularPatternTiles(window, period, queryOffset, queryExtent)
            } else {
                appendFocusTiles(window.visible(queryOffset, queryExtent), window, queryOffset, extraFocusEdge)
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
        return measureAndPlaceTiles(provider, window, tiles, placement)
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
        placement: PlacementContext,
    ): MeasureResult {
        val placed = ArrayList<MeasuredTilePlacement>(tiles.size)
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

        val currentOffset = state.scrollEngine.offset
        val scrollDelta = lastScrollOffset?.let { currentOffset - it } ?: 0L
        lastScrollOffset = currentOffset

        animator.prepareFrame(
            entries = inputs,
            frame =
                AnimationFrameContext(
                    scrollOffset = currentOffset,
                    scrollShift = placement.scrollShift(scrollDelta),
                    animationsDisabled = animationsDisabled,
                    isStillInSnapshot = { key -> provider.positionForStableId(key) >= 0 },
                ),
        )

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
                constraintsFor = window::tileConstraints,
            )
        }

        return layout(placement.viewportSize.width, placement.viewportSize.height) {
            placeMeasuredTiles(placed, animator)
        }
    }
}

private object PatternBeyondBoundsTraversal {
    fun <T> run(
        window: PatternViewportSurface,
        startEdge: Long,
        forward: Boolean,
        maxSteps: Int,
        stepAction: (target: Long, hasMoreContent: Boolean) -> T?,
    ): T? {
        val limit = maxSteps.coerceAtLeast(1)
        var searchEdge = startEdge
        var result: T? = null
        var step = 1
        while (step <= limit && result == null) {
            val target = window.adjacent(searchEdge, forward) ?: break
            val nextEdge = if (forward) target + 1L else target
            val hasMore = step < limit && window.adjacent(nextEdge, forward) != null
            result = stepAction(target, hasMore)
            searchEdge = nextEdge
            step++
        }
        return result
    }
}
