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
    private var flags: GridLayoutFlags = GridLayoutFlags()
    private var spanSurface: GridSpanSurface? by mutableStateOf(null)
    private var bandExtents: ListExtentSurface? by mutableStateOf(null)
    private val surfaceCache = GridSurfaceCache()
    private var pendingSilentShift: Long = 0L
    private var pendingPrependAnchorBand: Int = -1
    private var lastMeasureCommandGeneration: Int = 0
    private var lastScrollOffset: Long? = null
    private var extraFocusBand: Int = -1
    private var measuredViewportExtent: Int by mutableIntStateOf(0)
    internal var layoutConfigVersion: Int by mutableIntStateOf(0)
        private set

    internal val currentBandExtents: ListExtentSurface?
        get() = bandExtents

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = Orientation.Vertical

    override val reverseLayout: Boolean
        get() = flags.reverseLayout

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
        val axis = ViewportAxis(Orientation.Vertical, flags.reverseLayout)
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
        check(layoutConfigVersion >= 0)
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = resolveViewportSize(constraints, flags.isInspection)
        val padding =
            resolveContentPadding(
                currentConfig.contentPadding,
                Orientation.Vertical,
                layoutDirection,
                flags.reverseLayout,
            )
        val breadth = (viewportSize.width - padding.crossTotalPx).coerceAtLeast(0)
        measuredViewportExtent = if (breadth > 0) viewportSize.height else 0

        if (measuredViewportExtent <= 0 || provider.itemCount == 0) {
            lastScrollOffset = null
            prefetcher.cancelAll()
            val frame =
                AnimationFrameContext(0L, IntOffset.Zero, flags.animationsDisabled) { k ->
                    provider.positionForStableId(k) >= 0
                }
            animator.prepareFrame(emptyList(), frame)
            state.scrollEngine.updateBounds(0L)
            state.applyMeasureResult(emptyGridInfo(flags.reverseLayout, padding, viewportSize), 0, 0, null)
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val spans = ensureSurfaces(currentConfig, provider, breadth, viewportSize.height, padding)
        val pass =
            GridMeasurePass(provider, spans, checkNotNull(bandExtents), viewportSize, padding, flags.reverseLayout)
        pass.paneGeometry =
            resolveGridPaneGeometry(currentConfig.hingeBounds, viewportSize.width, padding, layoutDirection, spans)
        return measureVisibleBands(pass)
    }

    private fun ensureSurfaces(
        currentConfig: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        viewportHeight: Int,
        padding: ResolvedContentPadding,
    ): GridSpanSurface {
        val previousOffset = state.scrollEngine.offset
        val previousAnchor = state.anchor
        val resolved = surfaceCache.resolve(currentConfig, provider, breadth, previousAnchor)
        val spans = checkNotNull(surfaceCache.spans)
        val bands = checkNotNull(surfaceCache.bands)
        spanSurface = spans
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
        val outcome = restoreGridOffset(state, provider, spans, bands, restoreContext)
        pendingSilentShift = outcome.silentShift
        pendingPrependAnchorBand = outcome.prependAnchorBand
        return spans
    }

    private fun LazyLayoutMeasureScope.measureVisibleBands(pass: GridMeasurePass): MeasureResult {
        val initialOffset = state.scrollEngine.offset
        pass.silentOffsetShift += pendingSilentShift
        val prependBand = pendingPrependAnchorBand
        pendingSilentShift = 0L
        pendingPrependAnchorBand = -1
        val scrollingUp = state.scrollEngine.lastConsumedPixels < 0L && initialOffset > 0L
        val jumpGeneration = state.scrollCommandGeneration + state.programmaticJumpGeneration
        val programmaticJump = jumpGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = jumpGeneration
        val savedAnchor = state.anchor
        val anchorBand =
            if (savedAnchor != null) {
                pass.spans.band(savedAnchor.position.coerceIn(0, pass.provider.itemCount - 1))
            } else {
                -1
            }
        pass.upwardAnchorBand =
            when {
                prependBand >= 0 -> prependBand
                scrollingUp && !programmaticJump -> anchorBand
                else -> -1
            }

        measureGridWindow(state, pass, flags.clipToPadding, extraFocusBand)

        val finalOffset = state.scrollEngine.offset
        val scrollDelta = (lastScrollOffset?.let { finalOffset - it } ?: 0L) - pass.silentOffsetShift
        lastScrollOffset = finalOffset
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val shift = IntOffset(0, if (flags.reverseLayout) clampedDelta else -clampedDelta)
        val frame =
            AnimationFrameContext(finalOffset, shift, flags.animationsDisabled) { k ->
                pass.provider.positionForStableId(k) >= 0
            }
        animator.prepareFrame(entries = pass.inputs, frame = frame)
        recordGridState(state, pass)
        if (!flags.isInspection && pass.infos.isNotEmpty()) {
            val window =
                PrefetchWindow(
                    state.scrollEngine.lastConsumedPixels,
                    pass.infos.first().index,
                    pass.infos.last().index,
                    pass.provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { pos ->
                val width = pass.spanWidth(pass.spans.lane(pos), pass.spans.span(pos))
                Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = Constraints.Infinity)
            }
        }
        return layout(pass.viewportSize.width, pass.viewportSize.height) {
            placeAnimatedItems(pass.placed, animator)
        }
    }
}

private class GridSurfaceCache {
    var spans: GridSpanSurface? = null
        private set
    var bands: ListExtentSurface? = null
        private set
    private var fixedLanes: Int = 0
    private var minLanePx: Int = 0
    private var lookup: GridSpanSizeLookup? = null
    private var boundary: SnapshotBoundaryMeta = SnapshotBoundaryMeta.Empty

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
            isSnapshotUnchanged(provider, boundary, anchor) ->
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
        val prependDelta = detectPrependDelta(provider, boundary, anchor)
        if (prependDelta <= 0) return null
        val oldFirstId = boundary.firstId
        if (trySpliceBands(config, provider, prependDelta)) {
            boundary = SnapshotBoundaryMeta.capture(provider)
        } else {
            rebuild(config, provider, breadth)
        }
        return ExtentResolveResult(
            mode = ExtentReuseMode.PREPENDED,
            prependedCount = prependDelta,
            oldFirstId = oldFirstId,
            hasOldFirstId = true,
        )
    }

    private fun trySpliceBands(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        prependDelta: Int,
    ): Boolean {
        val currentSpans = spans
        val currentBands = bands
        val ready = currentSpans != null && currentBands != null && config.spanSizeLookup == null
        val aligned = ready && prependDelta % checkNotNull(currentSpans).laneCount == 0
        if (!aligned) return false
        val bandDelta = prependDelta / checkNotNull(currentSpans).laneCount
        val nextBandCount = currentSpans.bandCount(provider.itemCount)
        val activeBands = checkNotNull(currentBands)
        val trimmedBands = activeBands.itemCount + bandDelta - nextBandCount
        return when {
            trimmedBands == 0 && activeBands.canSplicePrepend(bandDelta) -> {
                activeBands.splicePrepend(bandDelta)
                true
            }
            trimmedBands > 0 && activeBands.canSplicePrepend(bandDelta, trimmedBands) -> {
                activeBands.splicePrependAndTrim(bandDelta, trimmedBands)
                true
            }
            else -> false
        }
    }

    private fun tryAppend(
        provider: PatternItemProvider,
        anchor: ParchmentAnchor?,
    ): Boolean {
        val currentSpans = spans
        val currentBands = bands
        if (currentSpans == null || currentBands == null) return false
        val oldCount = boundary.count
        val grew = oldCount > 0 && provider.itemCount > oldCount
        val endsMatch = grew && provider.idAt(0) == boundary.firstId && provider.idAt(oldCount - 1) == boundary.lastId
        val bandDelta = if (endsMatch) currentSpans.bandCount(provider.itemCount) - currentBands.itemCount else -1
        val canExpand = endsMatch && isAnchorStable(provider, anchor, oldCount)
        val appended = canExpand && bandDelta >= 0 && currentBands.canAppend(bandDelta)
        if (appended) {
            if (bandDelta > 0) currentBands.appendItems(bandDelta)
            boundary = SnapshotBoundaryMeta.capture(provider)
        }
        return appended
    }

    private fun rebuild(
        config: GridLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
    ) {
        val nextSpans =
            GridSpanSurface(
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
        boundary = SnapshotBoundaryMeta.capture(provider)
    }

    private fun matchesGeometry(
        currentSpans: GridSpanSurface,
        currentBands: ListExtentSurface,
        config: GridLayoutConfig,
        breadth: Int,
    ): Boolean {
        val laneMatch =
            currentSpans.breadthPx == breadth &&
                currentSpans.horizontalSpacingPx == config.horizontalSpacingPx &&
                fixedLanes == config.fixedLanes
        val spanMatch =
            minLanePx == config.minLanePx &&
                lookup === config.spanSizeLookup &&
                currentBands.spacingPx == config.verticalSpacingPx
        return laneMatch && spanMatch
    }
}
