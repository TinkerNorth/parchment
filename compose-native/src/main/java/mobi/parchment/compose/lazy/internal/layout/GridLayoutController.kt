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
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.ExtentResolveResult
import mobi.parchment.compose.lazy.internal.core.ExtentReuseMode
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.PrependAnchorCore
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SnapshotBoundaryMeta
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.engine.GridSpanEngine
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup

internal class GridLayoutController(
    state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : BaseParchmentLayoutController(state, scope, graphicsContext) {
    private var config: GridLayoutConfig? = null
    private var flags: GridLayoutFlags = GridLayoutFlags()
    private var spanEngine: GridSpanEngine? by mutableStateOf(null)
    private var bandExtents: ListExtentSurface? by mutableStateOf(null)
    private val surfaceCache = GridSurfaceCache()
    private var pendingSilentShift: Long = 0L
    private var pendingPrependAnchorBand: Int = -1
    private var lastMeasureCommandGeneration: Int = 0
    private var extraFocusBand: Int = -1

    internal val currentBandExtents: ListExtentSurface?
        get() = bandExtents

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

    override val lineCount: Int
        get() = bandExtents?.itemCount ?: 0

    override fun collectionItemInfo(index: Int): CollectionItemInfo {
        val spans = spanEngine ?: return super.collectionItemInfo(index)
        return CollectionItemInfo(spans.band(index), 1, spans.lane(index), spans.span(index))
    }

    override val breadthUnits: Int
        get() = spanEngine?.laneCount() ?: 1

    fun sync(
        nextConfig: GridLayoutConfig,
        nextFlags: GridLayoutFlags,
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
    ): Long? {
        val spans = spanEngine
        val bands = bandExtents
        val ready = spans != null && bands != null && currentProvider.itemCount > 0
        if (!ready) return null
        val bounded = index.coerceIn(0, currentProvider.itemCount - 1)
        val band = spans.band(bounded)
        return (bands.startOf(band) + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
    }

    override fun canScrollToIndex(position: Int): Boolean = super.canScrollToIndex(position) && spanEngine != null

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val spans = spanEngine
        val bands = bandExtents
        val visible = state.layoutInfo.visibleItemsInfo
        if (spans == null || bands == null || visible.isEmpty()) return null
        val baseBand = if (forward) spans.band(visible.last().index) else spans.band(visible.first().index)
        return FocusNav.runBeyondBoundsFocusSearch(
            host = state.scrollEngine.host,
            maxSteps = maxSteps,
            hasTarget = { step ->
                val candidate = if (forward) baseBand + step else baseBand - step
                candidate in 0 until bands.itemCount
            },
            onStep = { step ->
                extraFocusBand =
                    if (step == 0) {
                        -1
                    } else if (forward) {
                        baseBand + step
                    } else {
                        baseBand - step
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
                currentConfig.contentPadding,
                Orientation.Vertical,
                layoutDirection,
                flags.reverseLayout,
            )
        if (!prepareMeasure(provider, viewportSize, padding, flags.animationsDisabled)) {
            if (provider.itemCount == 0) {
                spanEngine = null
                bandExtents = null
                surfaceCache.clear()
            }
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val breadth = viewportSize.width - padding.crossTotalPx
        val spans = ensureSurfaces(currentConfig, provider, breadth, viewportSize.height, padding)
        val pass =
            GridMeasurePass(provider, spans, checkNotNull(bandExtents), viewportSize, padding, flags.reverseLayout)
        pass.animations = animator.frame
        pass.paneGeometry =
            GridPaneGeometry.resolve(currentConfig.hingeBounds, viewportSize.width, padding, layoutDirection, spans)
        return measureVisibleBands(pass)
    }

    private fun ensureSurfaces(
        currentConfig: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        viewportHeight: Int,
        padding: ResolvedContentPadding,
    ): GridSpanEngine {
        val previousOffset = state.scrollEngine.offset
        val previousAnchor = state.anchor
        val resolved = surfaceCache.resolve(currentConfig, provider, breadth, previousAnchor)
        val spans = checkNotNull(surfaceCache.spans)
        val bands = checkNotNull(surfaceCache.bands)
        spanEngine = spans
        bandExtents = bands
        val totalSpan = bands.totalContentExtent() + padding.beforePx + padding.afterPx
        state.scrollEngine.updateBounds((totalSpan - viewportHeight).coerceAtLeast(0L))
        val restoreContext =
            GridOffsetRestoreContext(
                resolveResult = resolved,
                previousOffset = previousOffset,
                previousAnchor = previousAnchor,
                prependOptions = flags.prependOptions,
            )
        restoreGridOffset(state, provider, spans, bands, restoreContext)
        pendingSilentShift = restoreContext.silentShift
        pendingPrependAnchorBand = restoreContext.prependAnchorBand
        return spans
    }

    private fun LazyLayoutMeasureScope.measureVisibleBands(pass: GridMeasurePass): MeasureResult {
        val initialOffset = state.scrollEngine.offset
        pass.silentOffsetShift += pendingSilentShift
        val prependBand = pendingPrependAnchorBand
        pendingSilentShift = 0L
        pendingPrependAnchorBand = -1
        val jumpGeneration = state.scrollCommandGeneration + state.programmaticJumpGeneration
        val programmaticJump = jumpGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = jumpGeneration
        pass.configureUpwardHeal(state, prependBand, programmaticJump, initialOffset)

        val visibleBands = measureGridWindow(state, pass, flags.clipToPadding, extraFocusBand)
        val pinned = FocusNav.collectPinnedIndices(state, this@GridLayoutController)
        if (pinned.isNotEmpty()) {
            val measuredExtra = if (extraFocusBand !in visibleBands) extraFocusBand else -1
            measurePinnedGridItems(state, pass, pinned, visibleBands, measuredExtra)
        }

        val finalOffset = state.scrollEngine.offset
        val isInitialBind = lastScrollOffset == null || programmaticJump
        val scrollDelta = (lastScrollOffset?.let { finalOffset - it } ?: 0L) - pass.silentOffsetShift
        lastScrollOffset = finalOffset
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val shift = IntOffset(0, if (flags.reverseLayout) clampedDelta else -clampedDelta)
        animator.frame.prepare(animator, shift)
        recordGridState(state, pass)
        updateGridPrefetch(pass, isInitialBind)
        return layout(pass.viewportSize.width, pass.viewportSize.height) {
            LayoutPlacementCore.placeAnimatedItems(this, pass.placed, animator)
        }
    }

    private fun updateGridPrefetch(
        pass: GridMeasurePass,
        isInitialBind: Boolean,
    ) {
        if (flags.isInspection || pass.infos.isEmpty()) return
        val window =
            PrefetchWindow(
                scrollDelta = state.scrollEngine.lastConsumedPixels,
                firstVisible = pass.infos.first().index,
                lastVisible = pass.infos.last().index,
                itemCount = pass.provider.itemCount,
                initialBind = isInitialBind,
            )
        prefetcher.update(window, state.prefetchConfig) { pos ->
            val width = pass.spanWidth(pass.spans.lane(pos), pass.spans.span(pos))
            Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = Constraints.Infinity)
        }
    }
}

private class GridSurfaceCache {
    var spans: GridSpanEngine? = null
        private set
    var bands: ListExtentSurface? = null
        private set
    private var fixedLanes: Int = 0
    private var minLanePx: Int = 0
    private var lookup: GridSpanSizeLookup? = null
    private var boundary: SnapshotBoundaryMeta = PrependAnchorCore.EMPTY_BOUNDARY

    fun clear() {
        spans = null
        bands = null
        lookup = null
        boundary = PrependAnchorCore.EMPTY_BOUNDARY
    }

    fun resolve(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult {
        val existingSpans = spans
        val existingBands = bands
        val sameGeo =
            existingSpans != null &&
                existingBands != null &&
                matchesGeometry(existingSpans, existingBands, config, breadth)
        if (sameGeo) {
            val resolved = resolveAgainstExisting(config, provider, breadth, anchor)
            if (resolved != null) return resolved
        }
        rebuild(config, provider, breadth)
        return ExtentResolveResult(ExtentReuseMode.REBUILT)
    }

    private fun resolveAgainstExisting(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult? =
        when {
            PrependAnchorCore.isSnapshotUnchanged(provider, boundary, anchor) ->
                ExtentResolveResult(ExtentReuseMode.UNCHANGED)
            tryAppend(provider, anchor) ->
                ExtentResolveResult(ExtentReuseMode.APPENDED)
            else -> resolvePrepend(config, provider, breadth, anchor)
        }

    private fun resolvePrepend(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult? {
        val packed = PrependAnchorCore.detectPrependPacked(provider, boundary, anchor)
        if (packed < 0L) return null
        val insertIndex = PrependAnchorCore.unpackInsertIndex(packed)
        val prependedCount = PrependAnchorCore.unpackDelta(packed)
        val oldFirstId = PrependAnchorCore.unpackAnchorFirstId(packed, boundary)
        if (insertIndex == 0 && trySpliceBands(config, provider, packed)) {
            boundary = PrependAnchorCore.capture(provider)
        } else {
            rebuild(config, provider, breadth)
        }
        return ExtentResolveResult(
            mode = ExtentReuseMode.PREPENDED,
            prependedCount = prependedCount,
            oldFirstId = oldFirstId,
            hasOldFirstId = true,
            insertIndex = insertIndex,
        )
    }

    private fun trySpliceBands(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        packed: Long,
    ): Boolean {
        val prependDelta = PrependAnchorCore.unpackDelta(packed)
        val currentSpans = spans
        val currentBands = bands
        val ready = currentSpans != null && currentBands != null && config.spanSizeLookup == null
        val aligned = ready && prependDelta % checkNotNull(currentSpans).laneCount() == 0
        if (!aligned) return false
        val bandDelta = prependDelta / checkNotNull(currentSpans).laneCount()
        val nextBandCount = currentSpans.bandCount(provider.itemCount)
        val activeBands = checkNotNull(currentBands)
        val trimmedBands = activeBands.itemCount + bandDelta - nextBandCount
        val canSplice = activeBands.canSpliceInsertAt(0, bandDelta, trimmedBands)
        if (canSplice) {
            val replaceLeading = PrependAnchorCore.replacesLeadingSeparator(packed)
            activeBands.spliceInsertAt(0, bandDelta, trimmedBands, replaceLeading)
        }
        return canSplice
    }

    private fun tryAppend(
        provider: PatternItemProvider,
        anchor: ParchmentAnchor?,
    ): Boolean {
        val currentSpans = spans
        val currentBands = bands
        val footerCount =
            if (currentSpans != null && currentBands != null) {
                PrependAnchorCore.detectAppendFooterCount(provider, boundary, anchor)
            } else {
                -1
            }
        if (footerCount < 0) return false
        val activeSpans = checkNotNull(currentSpans)
        val activeBands = checkNotNull(currentBands)
        if (footerCount > 0) {
            val footerPos = (boundary.count - footerCount).coerceAtLeast(0)
            val footerBand = activeSpans.band(footerPos)
            val retainBands = (footerBand - 1).coerceAtLeast(0).coerceAtMost(activeBands.itemCount)
            activeSpans.invalidateFrom(footerPos)
            activeBands.truncateTail(retainBands)
        }
        val bandDelta = activeSpans.bandCount(provider.itemCount) - activeBands.itemCount
        val applied = bandDelta >= 0 && activeBands.canInsertItemsBeforeTail(0, bandDelta)
        if (applied) {
            if (bandDelta > 0) activeBands.insertItemsBeforeTail(0, bandDelta)
            boundary = PrependAnchorCore.capture(provider)
        }
        return applied
    }

    private fun rebuild(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
    ) {
        val nextSpans =
            GridPaneGeometry.createSpanEngine(
                breadthPx = breadth,
                horizontalSpacingPx = config.horizontalSpacingPx,
                fixedLanes = config.fixedLanes,
                minLaneSizePx = config.minLanePx,
                lookup = config.spanSizeLookup,
            )
        val bandCount = nextSpans.bandCount(provider.itemCount)
        spans = nextSpans
        bands = ListExtentSurface(bandCount, config.verticalSpacingPx, null, true)
        fixedLanes = config.fixedLanes
        minLanePx = config.minLanePx
        lookup = config.spanSizeLookup
        boundary = PrependAnchorCore.capture(provider)
    }

    private fun matchesGeometry(
        currentSpans: GridSpanEngine,
        currentBands: ListExtentSurface,
        config: GridLayoutConfig,
        breadth: Int,
    ): Boolean {
        val laneMatch =
            currentSpans.breadthPx() == breadth &&
                currentSpans.spacingPx() == config.horizontalSpacingPx &&
                fixedLanes == config.fixedLanes
        val spanMatch =
            minLanePx == config.minLanePx &&
                lookup === config.spanSizeLookup &&
                currentBands.spacingPx == config.verticalSpacingPx
        return laneMatch && spanMatch
    }
}
