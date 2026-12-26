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
    private var cachedFixedLanes: Int = 0
    private var cachedMinLanePx: Int = 0
    private var cachedLookup: GridSpanSizeLookup? = null
    private var cachedItemCount: Int = -1
    private var lastScrollOffset: Long? = null
    private var extraFocusBand: Int = -1
    private var measuredViewportExtent: Int by mutableIntStateOf(0)

    val currentProvider: PatternItemProvider
        get() = providerState.value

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
    ): T? {
        val host = state.scrollEngine.host
        val spans = spanSurface
        val bands = bandExtents
        val visible = state.layoutInfo.visibleItemsInfo
        val targetBand =
            if (spans == null || bands == null || visible.isEmpty()) {
                -1
            } else if (forward) {
                spans.band(visible.last().index) + 1
            } else {
                spans.band(visible.first().index) - 1
            }
        if (host == null || bands == null || targetBand !in 0 until bands.itemCount) return null
        extraFocusBand = targetBand
        return try {
            host.forceRemeasure()
            val previous = focusedBounds()
            val result = block()
            val next = focusedBounds()?.takeUnless { it == previous }
            val beyond =
                next != null && isBeyondViewport(next, Orientation.Vertical, reversed, measuredViewportExtent, forward)
            if (beyond) {
                state.scrollEngine.jumpTo(bands.startOf(targetBand))
            }
            result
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
        val reusable = canReuseGridSurface(existingSpans, existingBands, currentConfig, breadth, provider.itemCount)
        val spans =
            if (reusable) {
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
                cachedFixedLanes = currentConfig.fixedLanes
                cachedMinLanePx = currentConfig.minLanePx
                cachedLookup = currentConfig.spanSizeLookup
                cachedItemCount = provider.itemCount
                nextSpans
            }
        val bands = checkNotNull(bandExtents)
        val totalSpan = bands.totalContentExtent() + padding.beforePx + padding.afterPx
        state.scrollEngine.updateBounds((totalSpan - viewportHeight).coerceAtLeast(0L))
        restoreGridOffset(state, provider, spans, bands, reusable)
        return spans
    }

    private fun canReuseGridSurface(
        spans: GridSpanSurface?,
        bands: ListExtentSurface?,
        cfg: GridLayoutConfig,
        breadth: Int,
        itemCount: Int,
    ): Boolean {
        if (spans == null || bands == null) return false
        val sameGeom = spans.breadthPx == breadth && spans.horizontalSpacingPx == cfg.horizontalSpacingPx
        val sameLanes = cachedFixedLanes == cfg.fixedLanes && cachedMinLanePx == cfg.minLanePx
        val sameData = cachedLookup === cfg.spanSizeLookup && cachedItemCount == itemCount
        return sameGeom && sameLanes && sameData && bands.spacingPx == cfg.verticalSpacingPx
    }

    private fun LazyLayoutMeasureScope.measureVisibleBands(pass: GridMeasurePass): MeasureResult {
        val offset = state.scrollEngine.offset
        val padding = pass.padding
        val queryStart = if (clipToPadding) offset else (offset - padding.beforePx.toLong()).coerceAtLeast(0L)
        val paddedSpan = (pass.viewportSize.height - padding.beforePx - padding.afterPx).coerceAtLeast(0)
        val unclippedEnd = offset - padding.beforePx.toLong() + pass.viewportSize.height
        val queryEnd = if (clipToPadding) offset + paddedSpan else unclippedEnd

        var band = pass.bands.firstIndexAt(queryStart)
        while (band < pass.bands.itemCount) {
            val bandStart = pass.bands.startOf(band)
            if (bandStart >= queryEnd && pass.placed.isNotEmpty()) break
            val bandHeight = measureGridBand(pass, band, bandStart, offset)
            if (pass.bands.observeMeasured(band, bandHeight)) {
                val contentSpan = pass.bands.totalContentExtent() + padding.beforePx + padding.afterPx
                state.scrollEngine.updateBounds((contentSpan - pass.viewportSize.height).coerceAtLeast(0L))
            }
            band++
        }

        val scrollDelta = lastScrollOffset?.let { offset - it } ?: 0L
        lastScrollOffset = offset
        val shift = IntOffset(0, if (reversed) scrollDelta.toInt() else -scrollDelta.toInt())
        val frame =
            AnimationFrameContext(offset, shift, animationsDisabled) { k ->
                pass.provider.positionForStableId(k) >= 0
            }
        animator.prepareFrame(entries = pass.inputs, frame = frame)
        recordGridState(state, pass)
        if (!isInspection && pass.infos.isNotEmpty()) {
            prefetcher.update(
                state.scrollEngine.lastConsumedPixels,
                pass.infos.first().index,
                pass.infos.last().index,
                pass.provider.itemCount,
            ) { pos ->
                val width = pass.spans.spanWidth(pass.spans.lane(pos), pass.spans.span(pos))
                Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = Constraints.Infinity)
            }
        }
        return layout(pass.viewportSize.width, pass.viewportSize.height) {
            placeAnimatedItems(pass.placed, animator)
        }
    }
}
