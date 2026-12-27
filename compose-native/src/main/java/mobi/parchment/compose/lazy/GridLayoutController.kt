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
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.gridview.GridSpanSurface
import mobi.parchment.widget.adapterview.listview.ListExtentSurface

internal class GridLayoutController(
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

    private var config: GridLayoutConfig? = null
    private var reversed: Boolean = false
    private var clipToPadding: Boolean = false
    private var isInspection: Boolean = false
    private var animationsDisabled: Boolean = false
    private var spanSurface: GridSpanSurface? by mutableStateOf(null)
    private var bandExtents: ListExtentSurface? by mutableStateOf(null)
    private val surfaceMeta = GridSurfaceMeta()
    private var lastScrollOffset: Long? = null
    private var extraFocusBand: Int = -1
    private var measuredViewportExtent: Int by mutableIntStateOf(0)

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = Orientation.Vertical

    override val reverseLayout: Boolean
        get() = reversed

    override val lineCount: Int
        get() = bandExtents?.itemCount ?: 0

    override val breadthUnits: Int
        get() = spanSurface?.laneCount ?: 1

    override val viewportExtent: Int
        get() = measuredViewportExtent

    override val itemCount: Int
        get() = currentProvider.itemCount

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    fun sync(
        nextConfig: GridLayoutConfig,
        reverse: Boolean,
        clip: Boolean,
        inspection: Boolean,
        disableAnimations: Boolean,
    ) {
        config = nextConfig
        reversed = reverse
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
        val spans = spanSurface
        val bands = bandExtents
        val ready = spans != null && bands != null && currentProvider.itemCount > 0
        if (!ready) return null
        val bounded = index.coerceIn(0, currentProvider.itemCount - 1)
        val band = spans.band(bounded)
        return (bands.startOf(band) + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
    }

    override fun indexForKey(key: Any): Int = currentProvider.getIndex(key)

    override fun scrollToIndex(position: Int): Boolean {
        val attached = state.scrollEngine.host != null && spanSurface != null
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
        val spans = spanSurface
        val bands = bandExtents
        val visible = state.layoutInfo.visibleItemsInfo
        val ready = host != null && spans != null && bands != null
        if (!ready || visible.isEmpty()) return null
        val baseBand = if (forward) spans.band(visible.last().index) else spans.band(visible.first().index)
        val axis = ViewportAxis(Orientation.Vertical, reversed)
        return try {
            runBeyondBoundsSteps(
                maxSteps = maxSteps,
                hasTarget = { step ->
                    val candidate = if (forward) baseBand + step else baseBand - step
                    candidate in 0 until bands.itemCount
                },
                evaluate = { step, hasMore ->
                    val targetBand = if (forward) baseBand + step else baseBand - step
                    extraFocusBand = targetBand
                    host.forceRemeasure()
                    val previous = focusedBounds()
                    val result = block(hasMore)
                    val next = focusedBounds()?.takeUnless { it == previous }
                    if (next != null && isBeyondViewport(next, axis, measuredViewportExtent, forward)) {
                        state.scrollEngine.jumpTo(bands.startOf(targetBand))
                    }
                    result
                },
            )
        } finally {
            extraFocusBand = -1
            host.forceRemeasure()
        }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = resolveViewportSize(constraints, isInspection)
        val padding =
            resolveContentPadding(currentConfig.contentPadding, Orientation.Vertical, layoutDirection, reversed)
        val breadth = (viewportSize.width - padding.crossTotalPx).coerceAtLeast(0)
        measuredViewportExtent = if (breadth > 0) viewportSize.height else 0

        if (measuredViewportExtent <= 0 || provider.itemCount == 0) {
            state.scrollEngine.updateBounds(0L)
            state.applyMeasureResult(emptyGridInfo(reversed, padding, viewportSize), 0, 0, null)
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val spans = ensureSurfaces(currentConfig, provider, breadth, viewportSize.height, padding)
        val pass = GridMeasurePass(provider, spans, checkNotNull(bandExtents), viewportSize, padding, reversed)
        return measureVisibleBands(pass)
    }

    private fun ensureSurfaces(
        currentConfig: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        viewportHeight: Int,
        padding: ResolvedContentPadding,
    ): GridSpanSurface {
        val existingSpans = spanSurface
        val existingBands = bandExtents
        val preserved =
            if (existingSpans != null && existingBands != null) {
                if (surfaceMeta.matchesGeometry(existingSpans, existingBands, currentConfig, breadth)) {
                    surfaceMeta.itemCount == provider.itemCount ||
                        tryAppendGridSurfaces(existingSpans, existingBands, provider, surfaceMeta, state.anchor)
                } else {
                    false
                }
            } else {
                false
            }
        val spans =
            if (preserved) {
                checkNotNull(existingSpans)
            } else {
                val nextSpans =
                    GridSpanSurface(
                        breadthPx = breadth,
                        horizontalSpacingPx = currentConfig.horizontalSpacingPx,
                        fixedLanes = currentConfig.fixedLanes,
                        minLaneSizePx = currentConfig.minLanePx,
                        lookup = currentConfig.spanSizeLookup,
                    )
                val bandCount = nextSpans.bandCount(provider.itemCount)
                spanSurface = nextSpans
                bandExtents = ListExtentSurface(bandCount, currentConfig.verticalSpacingPx, null, true)
                surfaceMeta.record(currentConfig, provider)
                nextSpans
            }
        val bands = checkNotNull(bandExtents)
        val totalSpan = bands.totalContentExtent() + padding.beforePx + padding.afterPx
        state.scrollEngine.updateBounds((totalSpan - viewportHeight).coerceAtLeast(0L))
        restoreGridOffset(state, provider, spans, bands, preserved)
        return spans
    }

    private fun LazyLayoutMeasureScope.measureVisibleBands(pass: GridMeasurePass): MeasureResult {
        measureGridWindow(state, pass, clipToPadding, extraFocusBand)

        val finalOffset = state.scrollEngine.offset
        val scrollDelta = lastScrollOffset?.let { finalOffset - it } ?: 0L
        lastScrollOffset = finalOffset
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val shift = IntOffset(0, if (reversed) clampedDelta else -clampedDelta)
        val frame =
            AnimationFrameContext(finalOffset, shift, animationsDisabled) { k ->
                pass.provider.positionForStableId(k) >= 0
            }
        animator.prepareFrame(entries = pass.inputs, frame = frame)
        recordGridState(state, pass)
        if (!isInspection && pass.infos.isNotEmpty()) {
            val window =
                PrefetchWindow(
                    state.scrollEngine.lastConsumedPixels,
                    pass.infos.first().index,
                    pass.infos.last().index,
                    pass.provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { pos ->
                val width = pass.spans.spanWidth(pass.spans.lane(pos), pass.spans.span(pos))
                Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = Constraints.Infinity)
            }
        }
        return layout(pass.viewportSize.width, pass.viewportSize.height) {
            placeAnimatedItems(pass.placed, animator)
        }
    }
}

private class GridSurfaceMeta {
    var fixedLanes: Int = 0
    var minLanePx: Int = 0
    var lookup: GridSpanSizeLookup? = null
    var itemCount: Int = -1
    var firstId: Long = 0L
    var lastId: Long = 0L

    fun matchesGeometry(
        spans: GridSpanSurface,
        bands: ListExtentSurface,
        config: GridLayoutConfig,
        breadth: Int,
    ): Boolean {
        val laneMatch =
            spans.breadthPx == breadth &&
                spans.horizontalSpacingPx == config.horizontalSpacingPx &&
                fixedLanes == config.fixedLanes
        val spanMatch =
            minLanePx == config.minLanePx &&
                lookup === config.spanSizeLookup &&
                bands.spacingPx == config.verticalSpacingPx
        return laneMatch && spanMatch
    }

    fun record(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
    ) {
        fixedLanes = config.fixedLanes
        minLanePx = config.minLanePx
        lookup = config.spanSizeLookup
        itemCount = provider.itemCount
        firstId = provider.idAt(0)
        lastId = provider.idAt(provider.itemCount - 1)
    }
}

private fun tryAppendGridSurfaces(
    existingSpans: GridSpanSurface,
    existingBands: ListExtentSurface,
    provider: PatternItemProvider,
    meta: GridSurfaceMeta,
    anchor: ParchmentAnchor?,
): Boolean {
    val oldCount = meta.itemCount
    val grew = oldCount > 0 && provider.itemCount > oldCount
    if (!grew || provider.idAt(0) != meta.firstId || provider.idAt(oldCount - 1) != meta.lastId) {
        return false
    }
    val anchorStable =
        anchor == null ||
            (anchor.position in 0 until oldCount && provider.idAt(anchor.position) == anchor.itemId)
    val bandDelta = existingSpans.bandCount(provider.itemCount) - existingBands.itemCount
    val appended = anchorStable && bandDelta >= 0 && existingBands.canAppend(bandDelta)
    if (appended) {
        if (bandDelta > 0) existingBands.appendItems(bandDelta)
        meta.itemCount = provider.itemCount
        meta.lastId = provider.idAt(provider.itemCount - 1)
    }
    return appended
}
