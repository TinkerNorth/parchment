// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider
import mobi.parchment.widget.adapterview.listview.ListExtentSurface

internal class ListLayoutController(
    private val state: ParchmentState,
    private val providerState: State<ListItemProvider>,
    private val stickyTracker: StickyPinTracker,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : LazyLayoutMeasurePolicy,
    ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    val prefetcher: ParchmentPrefetcher = ParchmentPrefetcher()
    val animator: ParchmentItemAnimator = ParchmentItemAnimator(scope, graphicsContext)

    private var config: ListLayoutConfig? = null
    private var clipToPadding: Boolean = false
    private var isInspection: Boolean = false
    private var animationsDisabled: Boolean = false
    private val extentCache = ListExtentCache()
    private var previousCount: Int = 0
    private var previousMaxScroll: Long = 0L
    private var circularInitialized: Boolean = false
    private var pinToTailOnHeal: Boolean = false
    private var lastScrollOffset: Long? = null
    private var lastMeasureCommandGeneration: Int = 0
    private var lastFirstMeasured: Int = -1
    private var lastLayoutDirection: LayoutDirection = LayoutDirection.Ltr
    private var extraFocusIndex: Int = -1
    private var measuredViewportExtent: Int by mutableIntStateOf(0)

    val currentProvider: ListItemProvider
        get() = providerState.value

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = config?.orientation ?: Orientation.Vertical

    override val reverseLayout: Boolean
        get() = config?.reverseLayout ?: false

    override val lineCount: Int
        get() = currentProvider.itemCount

    override val breadthUnits: Int
        get() = 1

    override val viewportExtent: Int
        get() = measuredViewportExtent

    override val itemCount: Int
        get() = currentProvider.itemCount

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    fun sync(
        nextConfig: ListLayoutConfig,
        clip: Boolean,
        inspection: Boolean,
        disableAnimations: Boolean,
    ) {
        if (config?.circular != nextConfig.circular) {
            circularInitialized = false
        }
        config = nextConfig
        clipToPadding = clip
        isInspection = inspection
        animationsDisabled = disableAnimations
    }

    fun dispose() {
        prefetcher.cancelAll()
        animator.releaseAll()
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val current = extentCache.current
        val currentConfig = config
        return if (current == null || currentConfig == null) {
            null
        } else if (current.itemCount == 0) {
            0L
        } else {
            val bounded = index.coerceIn(0, current.itemCount - 1)
            if (currentConfig.circular && current.itemCount > 1) {
                val period = listCircularPeriod(current, currentConfig.spacingPx)
                val targetInPeriod = current.startOf(bounded) + edgeFromPadding.toLong()
                nearestCircularOffset(state.scrollEngine.offset, period, targetInPeriod, state.scrollEngine.maximum)
            } else {
                (current.startOf(bounded) + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
            }
        }
    }

    override fun indexForKey(key: Any): Int = currentProvider.getIndex(key)

    override fun scrollToIndex(position: Int): Boolean {
        val attached = state.scrollEngine.host != null && extentCache.current != null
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
        val visible = state.layoutInfo.visibleItemsInfo
        val count = currentProvider.itemCount
        if (host == null || visible.isEmpty() || count <= 0) return null
        val circular = config?.circular == true && count > 1
        val baseIndex =
            if (forward) {
                visible.last().index
            } else if (lastFirstMeasured >= 0) {
                lastFirstMeasured
            } else {
                visible.first().index
            }
        val axis = ViewportAxis(orientation, reverseLayout, lastLayoutDirection)
        return try {
            runBeyondBoundsSteps(
                maxSteps = maxSteps,
                hasTarget = { step ->
                    val raw = if (forward) baseIndex + step else baseIndex - step
                    circular || raw in 0 until count
                },
                evaluate = { step, hasMore ->
                    val raw = if (forward) baseIndex + step else baseIndex - step
                    val target = if (circular) Math.floorMod(raw, count) else raw
                    extraFocusIndex = target
                    host.forceRemeasure()
                    val previous = focusedBounds()
                    val result = block(hasMore)
                    val next = focusedBounds()?.takeUnless { it == previous }
                    if (next != null && isBeyondViewport(next, axis, measuredViewportExtent, forward)) {
                        scrollOffsetForItem(target, 0)?.let { state.scrollEngine.jumpTo(it) }
                    }
                    result
                },
            )
        } finally {
            extraFocusIndex = -1
            host.forceRemeasure()
        }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        lastLayoutDirection = layoutDirection
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = resolveViewportSize(constraints, isInspection)
        val vertical = currentConfig.orientation == Orientation.Vertical
        val padding =
            resolveContentPadding(
                currentConfig.contentPadding,
                currentConfig.orientation,
                layoutDirection,
                currentConfig.reverseLayout,
            )
        val viewportMain = if (vertical) viewportSize.height else viewportSize.width
        val viewportCross = if (vertical) viewportSize.width else viewportSize.height
        val breadth = (viewportCross - padding.crossTotalPx).coerceAtLeast(0)
        measuredViewportExtent = if (breadth > 0) viewportMain else 0

        if (measuredViewportExtent <= 0 || provider.itemCount == 0) {
            pinToTailOnHeal = false
            lastFirstMeasured = -1
            state.scrollEngine.updateBounds(0L)
            state.applyMeasureResult(emptyListInfo(currentConfig, padding, viewportSize), 0, 0, null)
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val surface = ensureExtentSurface(currentConfig, provider, viewportMain, breadth, padding)
        val childConstraints =
            if (vertical) {
                Constraints(minWidth = breadth, maxWidth = breadth, minHeight = 0, maxHeight = Constraints.Infinity)
            } else {
                Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = breadth, maxHeight = breadth)
            }
        val pass = ListMeasurePass(currentConfig, provider, surface, childConstraints, viewportSize, padding)
        return measureVisibleRows(pass)
    }

    private fun ensureExtentSurface(
        currentConfig: ListLayoutConfig,
        provider: ListItemProvider,
        viewportMain: Int,
        breadth: Int,
        padding: ResolvedContentPadding,
    ): ListExtentSurface {
        val grew = previousCount > 0 && provider.itemCount > previousCount
        val tailGap = previousMaxScroll - state.scrollEngine.offset
        val canFollow = !currentConfig.circular && currentConfig.followTailPx > 0
        val wasNearTail = canFollow && grew && tailGap <= currentConfig.followTailPx.toLong()
        pinToTailOnHeal = wasNearTail
        val preserved = extentCache.resolve(currentConfig, provider, breadth, state.anchor)
        val surface = checkNotNull(extentCache.current)
        val effectiveCircular = currentConfig.circular && provider.itemCount > 1
        val maxScroll =
            if (effectiveCircular) {
                circularVirtualMaxScroll(listCircularPeriod(surface, currentConfig.spacingPx))
            } else {
                val contentSpan = surface.totalContentExtent() + padding.beforePx + padding.afterPx
                (contentSpan - viewportMain).coerceAtLeast(0L)
            }
        state.scrollEngine.updateBounds(maxScroll)
        if (effectiveCircular) {
            val period = listCircularPeriod(surface, currentConfig.spacingPx)
            circularInitialized = restoreCircularListOffset(state, provider, surface, period, circularInitialized)
        } else {
            restoreListOffset(state, provider, surface, preserved, wasNearTail)
        }
        previousCount = provider.itemCount
        previousMaxScroll = state.scrollEngine.maximum
        return surface
    }

    private fun LazyLayoutMeasureScope.measureVisibleRows(pass: ListMeasurePass): MeasureResult {
        val initialOffset = state.scrollEngine.offset
        val effectiveCircular = pass.config.circular && pass.provider.itemCount > 1
        pass.pinToTail = pinToTailOnHeal
        pinToTailOnHeal = false
        val scrollingUp = state.scrollEngine.lastConsumedPixels < 0L && initialOffset > 0L
        val programmaticJump = state.scrollCommandGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = state.scrollCommandGeneration
        pass.upwardAnchorPosition = if (scrollingUp && !programmaticJump) state.anchor?.position ?: -1 else -1

        with(pass) { measureWindow(state, clipToPadding, effectiveCircular) }
        lastFirstMeasured = pass.firstMeasured
        val offsetAfterRows = state.scrollEngine.offset
        with(pass) { placeExtraFocusRow(extraFocusIndex, effectiveCircular, offsetAfterRows) }
        applyNestedStickyHeaders(state, pass, stickyTracker, offsetAfterRows)

        val finalOffset = state.scrollEngine.offset
        previousMaxScroll = state.scrollEngine.maximum
        val scrollDelta = (lastScrollOffset?.let { finalOffset - it } ?: 0L) - pass.silentOffsetShift
        lastScrollOffset = finalOffset
        val shift = pass.scrollShift(layoutDirection, scrollDelta)
        val frame =
            AnimationFrameContext(finalOffset, shift, animationsDisabled) { k ->
                pass.provider.positionForStableId(k) >= 0
            }
        animator.prepareFrame(entries = pass.inputs, frame = frame)
        recordListState(state, pass)
        if (!isInspection && pass.firstMeasured >= 0 && !effectiveCircular) {
            val window =
                PrefetchWindow(
                    state.scrollEngine.lastConsumedPixels,
                    pass.firstMeasured,
                    pass.lastMeasured,
                    pass.provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { pass.childConstraints }
        }
        return layout(pass.viewportSize.width, pass.viewportSize.height) {
            placeListRows(pass.rows, animator)
        }
    }
}

private class ListExtentCache {
    var current: ListExtentSurface? = null
        private set
    private var providerRef: ItemExtentProvider? = null
    private var generation: Long = 0L
    private var breadthPx: Int = -1
    private var vertical: Boolean = true
    private var firstId: Long = 0L
    private var lastId: Long = 0L

    fun resolve(
        config: ListLayoutConfig,
        provider: ListItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): Boolean {
        val isVertical = config.orientation == Orientation.Vertical
        val nextGen = config.extentProvider?.getItemExtentGeneration(null, isVertical) ?: 0L
        val existing = current
        val preserved =
            if (existing != null && matchesMeta(existing, config, nextGen, breadth, isVertical)) {
                if (existing.itemCount == provider.itemCount) {
                    true
                } else if (canAppend(existing, provider, anchor)) {
                    existing.appendItems(provider.itemCount - existing.itemCount)
                    lastId = provider.idAt(provider.itemCount - 1)
                    true
                } else {
                    false
                }
            } else {
                false
            }
        if (!preserved) {
            current =
                ListExtentSurface(
                    itemCount = provider.itemCount,
                    spacingPx = config.spacingPx,
                    provider = config.extentProvider,
                    vertical = isVertical,
                )
            providerRef = config.extentProvider
            generation = nextGen
            breadthPx = breadth
            vertical = isVertical
            firstId = provider.idAt(0)
            lastId = provider.idAt(provider.itemCount - 1)
        }
        return preserved
    }

    private fun matchesMeta(
        existing: ListExtentSurface,
        config: ListLayoutConfig,
        nextGen: Long,
        breadth: Int,
        isVertical: Boolean,
    ): Boolean =
        providerRef === config.extentProvider &&
            generation == nextGen &&
            existing.spacingPx == config.spacingPx &&
            breadthPx == breadth &&
            vertical == isVertical

    private fun canAppend(
        existing: ListExtentSurface,
        provider: ListItemProvider,
        anchor: ParchmentAnchor?,
    ): Boolean {
        val oldCount = existing.itemCount
        if (oldCount <= 0 || provider.itemCount <= oldCount) return false
        val anchorStable =
            anchor == null ||
                (anchor.position in 0 until oldCount && provider.idAt(anchor.position) == anchor.itemId)
        return provider.idAt(0) == firstId &&
            provider.idAt(oldCount - 1) == lastId &&
            anchorStable &&
            existing.canAppend(provider.itemCount - oldCount)
    }
}
