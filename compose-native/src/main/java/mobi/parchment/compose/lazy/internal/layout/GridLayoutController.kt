// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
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
) : BaseParchmentLayoutController(state, scope, graphicsContext),
    (Int) -> Constraints? {
    private var config: GridLayoutConfig? = null
    private var flags: GridLayoutFlags = GridLayoutFlags()
    private var spanEngine: GridSpanEngine? by mutableStateOf(null)
    private var bandExtents: ListExtentSurface? by mutableStateOf(null)
    private val surfaceCache = GridSurfaceCache()
    private var lastMeasureCommandGeneration: Int = 0
    private var extraFocusBand: Int = -1
    private var lastFirstBand: Int = -1
    private var lastVisibleCapacity: Int = 0
    private var cachedAxisConfig: ParchmentAxisConfig? = null
    private val windowSize = ScrollWindowSize()
    private val prefetchWindow = PrefetchWindow(0L, 0, -1, 0)
    private var prefetchPass: GridMeasurePass? = null

    override fun invoke(pos: Int): Constraints? {
        val pass = prefetchPass ?: return null
        val width = pass.spanWidth(pass.spans.lane(pos), pass.spans.span(pos))
        return Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = Constraints.Infinity)
    }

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

    override var lineCount: Int by mutableIntStateOf(0)
        private set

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
        if (!prepareMeasure(provider, viewportSize, padding, flags.animationsDisabled, boundedChildMain = false)) {
            lastFirstBand = -1
            if (provider.itemCount == 0) {
                lineCount = 0
                lastVisibleCapacity = 0
                spanEngine = null
                bandExtents = null
                surfaceCache.clear()
            }
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val panes =
            GridPaneGeometry.resolve(currentConfig, viewportSize.width, padding, layoutDirection, surfaceCache.panes)
        val previousSpans = surfaceCache.spans
        val pass = prepareGridPass(currentConfig, provider, viewportSize, padding, panes)
        val repacked = previousSpans != null && (previousSpans !== pass.spans || surfaceCache.repacked)
        return measureVisibleBands(pass, repacked)
    }

    private fun LazyLayoutMeasureScope.prepareGridPass(
        currentConfig: GridLayoutConfig,
        provider: PatternItemProvider,
        viewportSize: IntSize,
        padding: ResolvedContentPadding,
        panes: GridPaneGeometry?,
    ): GridMeasurePass {
        val breadth = viewportSize.width - padding.crossTotalPx
        val previousOffset = state.scrollEngine.offset
        val previousAnchor = state.anchor
        val resolved = surfaceCache.resolve(currentConfig, provider, breadth, previousAnchor, panes)
        val spans = checkNotNull(surfaceCache.spans)
        val bands = checkNotNull(surfaceCache.bands)
        spanEngine = spans
        bandExtents = bands
        lineCount = bands.itemCount
        val pass = GridMeasurePass(provider, spans, bands, viewportSize, padding, flags.reverseLayout)
        if (lastVisibleCapacity > 0) {
            pass.placed.ensureCapacity(lastVisibleCapacity)
            pass.infos.ensureCapacity(lastVisibleCapacity)
        }
        pass.animations = animator.frame
        pass.paneGeometry = panes
        pass.measurements = surfaceCache.measurements
        restoreGridOffset(state, pass, resolved.forRestore(state), previousOffset, flags)
        return pass
    }

    private fun LazyLayoutMeasureScope.measureVisibleBands(
        pass: GridMeasurePass,
        spansChanged: Boolean,
    ): MeasureResult {
        val initialOffset = state.scrollEngine.offset
        val jumpGeneration = state.scrollCommandGeneration + state.programmaticJumpGeneration
        val programmaticJump = jumpGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = jumpGeneration
        val expanded = windowSize.update(viewportExtent, pass.padding, flags.clipToPadding, lastFirstBand, extra = 0)
        if (!programmaticJump && state.needsScrollWindow(lastScrollOffset, expanded)) {
            pass.prepareScrollWindow(this, state, flags.clipToPadding, lastFirstBand)
        }
        pass.configureUpwardHeal(state, programmaticJump, initialOffset)

        val visibleBands = measureGridWindow(state, pass, flags.clipToPadding, extraFocusBand)
        lastFirstBand = visibleBands.first
        val pinned = FocusNav.collectPinnedIndices(state, this@GridLayoutController)
        if (pinned.isNotEmpty()) {
            val measuredExtra = if (extraFocusBand !in visibleBands) extraFocusBand else -1
            measurePinnedGridItems(state, pass, pinned, visibleBands, measuredExtra)
        }

        val measuredCount = pass.placed.size
        if (measuredCount > lastVisibleCapacity || measuredCount * 2 < lastVisibleCapacity) {
            lastVisibleCapacity = measuredCount
        }
        val finalOffset = state.scrollEngine.offset
        val isInitialBind = lastScrollOffset == null || programmaticJump
        val scrollDelta = (lastScrollOffset?.let { finalOffset - it } ?: 0L) - pass.silentOffsetShift
        lastScrollOffset = finalOffset
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val shift = IntOffset(0, if (flags.reverseLayout) clampedDelta else -clampedDelta)
        prepareItemAnimation(state, animator, shift)
        val axis = resolveGridAxisConfig(cachedAxisConfig, pass, flags.clipToPadding)
        cachedAxisConfig = axis
        recordGridState(state, pass, flags.clipToPadding, axis)
        val remaining = pass.bands.itemCount - 1 - visibleBands.last
        state.recordScrollWindow(viewportExtent, pass.padding, remaining)
        if (spansChanged) prefetcher.invalidateConstraints()
        updateGridPrefetch(pass, isInitialBind)
        return layoutItems(state, pass.viewportSize, pass.infos) {
            LayoutPlacementCore.placeAnimatedItems(this, pass.placed, animator)
        }
    }

    private fun updateGridPrefetch(
        pass: GridMeasurePass,
        isInitialBind: Boolean,
    ) {
        if (flags.isInspection || pass.infos.isEmpty()) {
            prefetcher.cancelAll()
            return
        }
        prefetchWindow.scrollDelta = prefetcher.motion.delta(state)
        prefetchWindow.firstVisible = pass.infos.first().index
        prefetchWindow.lastVisible = pass.infos.last().index
        prefetchWindow.itemCount = pass.provider.itemCount
        prefetchWindow.initialBind = isInitialBind
        prefetchPass = pass
        try {
            prefetcher.update(prefetchWindow, state.prefetchConfig, this)
        } finally {
            prefetchPass = null
        }
    }
}

private class GridSurfaceCache {
    var panes: GridPaneGeometry? = null
        private set
    var spans: GridSpanEngine? = null
        private set
    var bands: ListExtentSurface? = null
        private set
    private var fixedLanes: Int = 0
    private var minLanePx: Int = 0
    private var lookup: GridSpanSizeLookup? = null
    private var boundary: SnapshotBoundaryMeta = PrependAnchorCore.EMPTY_BOUNDARY
    private var snapshot: ParchmentSnapshot? = null
    private val unchangedResolve = ExtentResolveResult(ExtentReuseMode.UNCHANGED)

    @JvmField val measurements = GridBandMeasurements()

    var repacked = false
        private set

    fun clear() {
        panes = null
        spans = null
        bands = null
        lookup = null
        snapshot = null
        measurements.clear()
        boundary = PrependAnchorCore.EMPTY_BOUNDARY
    }

    fun resolve(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
        nextPanes: GridPaneGeometry?,
    ): ExtentResolveResult {
        repacked = false
        val existingSpans = spans
        val existingBands = bands
        val sameGeo =
            existingSpans != null &&
                existingBands != null &&
                panes === nextPanes &&
                matchesGeometry(existingSpans, existingBands, config, breadth)
        val result =
            if (sameGeo) {
                val resolved = resolveAgainstExisting(config, provider, breadth, anchor)
                if (resolved != null) return resolved
                ExtentResolveResult(ExtentReuseMode.REBUILT)
            } else {
                boundary.afterRebuild(provider, anchor)
            }
        rebuild(config, provider, breadth, nextPanes)
        return result
    }

    private fun resolveAgainstExisting(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult? {
        if (snapshot === provider.snapshot) return unchangedResolve
        val sameSize = PrependAnchorCore.isSnapshotUnchanged(provider, boundary, anchor)
        val footerCount = if (sameSize) 0 else PrependAnchorCore.detectAppendFooterCount(provider, boundary, anchor)
        return if (footerCount >= 0) {
            refreshPrefix(provider, footerCount, sameSize, anchor)
        } else {
            resolvePrepend(config, provider, breadth, anchor)
        }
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
            rememberSnapshot(provider)
        } else {
            rebuild(config, provider, breadth, panes)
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
            repacked = true
            val oldRetained = minOf(provider.itemCount - prependDelta, boundary.count)
            val retained = oldRetained + prependDelta
            val partial = retained % currentSpans.laneCount()
            val split = partial > 0 && provider.itemCount - prependDelta != boundary.count
            if (split) activeBands.observeMeasured(retained / currentSpans.laneCount(), GridBandMeasurements.ESTIMATE)
            val end = if (split) retained - partial else retained
            measurements.update(provider, currentSpans, activeBands, end, prependDelta)
        }
        return canSplice
    }

    private fun refreshPrefix(
        provider: PatternItemProvider,
        footerCount: Int,
        sameSize: Boolean,
        anchor: ParchmentAnchor?,
    ): ExtentResolveResult? {
        val activeSpans = checkNotNull(spans)
        val activeBands = checkNotNull(bands)
        val limit = boundary.count - footerCount
        if (activeSpans.invalidateChanges(0, limit)) return null
        val oldLimit = if (footerCount > 0) activeSpans.band(limit) else activeBands.itemCount
        if (footerCount > 0) activeSpans.invalidateFrom(limit)
        val nextCount = activeSpans.bandCount(provider.itemCount)
        val retainedBands = if (sameSize) nextCount else minOf(oldLimit, activeSpans.band(limit))
        val retainedItems = activeSpans.firstInBand(retainedBands, provider.itemCount)
        activeBands.truncateTail(retainedBands)
        activeBands.insertItemsBeforeTail(0, nextCount - retainedBands)
        val discarded = measurements.update(provider, activeSpans, activeBands, retainedItems)
        val readingChangedBand = anchor != null && anchor.position in retainedItems until limit
        repacked = footerCount > 0 || discarded || readingChangedBand
        rememberSnapshot(provider)
        val mode =
            when {
                discarded || readingChangedBand -> ExtentReuseMode.REBUILT
                sameSize -> ExtentReuseMode.UNCHANGED
                else -> ExtentReuseMode.APPENDED
            }
        return ExtentResolveResult(mode)
    }

    private fun rememberSnapshot(provider: PatternItemProvider) {
        snapshot = provider.snapshot
        boundary = PrependAnchorCore.capture(provider)
    }

    private fun rebuild(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        nextPanes: GridPaneGeometry?,
    ) {
        val nextSpans = config.createSpanEngine(breadth, nextPanes)
        val bandCount = nextSpans.bandCount(provider.itemCount)
        panes = nextPanes
        spans = nextSpans
        measurements.clear()
        bands = ListExtentSurface(bandCount, config.verticalSpacingPx, null, true, GridBandMeasurements.ESTIMATE)
        fixedLanes = config.fixedLanes
        minLanePx = config.minLanePx
        lookup = config.spanSizeLookup
        rememberSnapshot(provider)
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
