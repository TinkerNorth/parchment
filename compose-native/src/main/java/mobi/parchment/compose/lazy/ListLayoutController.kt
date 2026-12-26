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
    private var extentSurface: ListExtentSurface? = null
    private var extentProviderRef: ItemExtentProvider? = null
    private var extentGeneration: Long = 0L
    private var previousCount: Int = 0
    private var previousMaxScroll: Long = 0L
    private var circularInitialized: Boolean = false
    private var lastScrollOffset: Long? = null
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
        val current = extentSurface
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
        val attached = state.scrollEngine.host != null && extentSurface != null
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
    ): T? {
        val host = state.scrollEngine.host
        val visible = state.layoutInfo.visibleItemsInfo
        val count = currentProvider.itemCount
        val circular = config?.circular == true && count > 1
        val rawTarget =
            if (visible.isEmpty()) {
                -1
            } else if (forward) {
                visible.last().index + 1
            } else {
                visible.first().index - 1
            }
        val target = if (circular && visible.isNotEmpty()) Math.floorMod(rawTarget, count) else rawTarget
        if (host == null || target !in 0 until count) return null
        extraFocusIndex = target
        return try {
            host.forceRemeasure()
            val previous = focusedBounds()
            val result = block()
            val next = focusedBounds()?.takeUnless { it == previous }
            val beyond =
                next != null && isBeyondViewport(next, orientation, reverseLayout, measuredViewportExtent, forward)
            if (beyond) {
                scrollOffsetForItem(target, 0)?.let { state.scrollEngine.jumpTo(it) }
            }
            result
        } finally {
            extraFocusIndex = -1
            host.forceRemeasure()
        }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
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
            state.scrollEngine.updateBounds(0L)
            state.applyMeasureResult(emptyListInfo(currentConfig, padding, viewportSize), 0, 0, null)
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val surface = ensureExtentSurface(currentConfig, provider, viewportMain, padding)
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
        padding: ResolvedContentPadding,
    ): ListExtentSurface {
        val vertical = currentConfig.orientation == Orientation.Vertical
        val nextGen = currentConfig.extentProvider?.getItemExtentGeneration(null, vertical) ?: 0L
        val existing = extentSurface
        val sameShape = existing != null && existing.itemCount == provider.itemCount
        val sameMeta = extentProviderRef === currentConfig.extentProvider && extentGeneration == nextGen
        val reusable = sameShape && sameMeta && existing.spacingPx == currentConfig.spacingPx
        val grew = previousCount > 0 && provider.itemCount > previousCount
        val tailGap = previousMaxScroll - state.scrollEngine.offset
        val canFollow = !currentConfig.circular && currentConfig.followTailPx > 0
        val wasNearTail = canFollow && grew && tailGap <= currentConfig.followTailPx.toLong()
        val surface =
            if (reusable) {
                checkNotNull(existing)
            } else {
                val built =
                    ListExtentSurface(
                        itemCount = provider.itemCount,
                        spacingPx = currentConfig.spacingPx,
                        provider = currentConfig.extentProvider,
                        vertical = vertical,
                    )
                extentSurface = built
                extentProviderRef = currentConfig.extentProvider
                extentGeneration = nextGen
                built
            }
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
            restoreListOffset(state, provider, surface, reusable, wasNearTail)
        }
        previousCount = provider.itemCount
        previousMaxScroll = state.scrollEngine.maximum
        return surface
    }

    private fun LazyLayoutMeasureScope.measureVisibleRows(pass: ListMeasurePass): MeasureResult {
        val offset = state.scrollEngine.offset
        val padding = pass.padding
        val effectiveCircular = pass.config.circular && pass.provider.itemCount > 1
        val measuredPositions =
            if (effectiveCircular) {
                measureCircularListWindow(pass, offset)
            } else {
                val overscan = state.candidateOverscanPx.toLong()
                val baseStart = if (clipToPadding) offset else (offset - padding.beforePx.toLong()).coerceAtLeast(0L)
                val queryStart = (baseStart - overscan).coerceAtLeast(0L)
                val innerExtent = (pass.viewportMain - padding.beforePx - padding.afterPx).coerceAtLeast(0)
                val unclippedEnd = offset - padding.beforePx.toLong() + pass.viewportMain
                val queryEnd = (if (clipToPadding) offset + innerExtent else unclippedEnd) + overscan
                measureFiniteListWindow(state, pass, queryStart, queryEnd, offset)
            }
        previousMaxScroll = state.scrollEngine.maximum
        if (extraFocusIndex in 0 until pass.provider.itemCount && extraFocusIndex !in measuredPositions) {
            val placeable = compose(extraFocusIndex).single().measure(pass.childConstraints)
            val mainCoord = (pass.surface.startOf(extraFocusIndex) - offset + padding.beforePx.toLong()).toInt()
            val posOffset = pass.itemOffset(layoutDirection, mainCoord, placeable)
            pass.rows.add(ListMeasuredRow(extraFocusIndex, pass.provider.idAt(extraFocusIndex), placeable, posOffset))
        }
        applyNestedStickyHeaders(pass, stickyTracker, offset)

        val scrollDelta = lastScrollOffset?.let { offset - it } ?: 0L
        lastScrollOffset = offset
        val shift = pass.scrollShift(layoutDirection, scrollDelta)
        val frame =
            AnimationFrameContext(offset, shift, animationsDisabled) { k ->
                pass.provider.positionForStableId(k) >= 0
            }
        animator.prepareFrame(entries = pass.inputs, frame = frame)
        recordListState(state, pass)
        if (!isInspection && pass.infos.isNotEmpty() && !effectiveCircular) {
            val window =
                PrefetchWindow(
                    state.scrollEngine.lastConsumedPixels,
                    pass.infos.first().index,
                    pass.infos.last().index,
                    pass.provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { pass.childConstraints }
        }
        return layout(pass.viewportSize.width, pass.viewportSize.height) {
            placeListRows(pass.rows, animator)
        }
    }
}
