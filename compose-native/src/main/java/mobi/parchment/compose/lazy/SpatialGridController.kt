// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.widget.adapterview.SpatialIndexSurface
import mobi.parchment.widget.adapterview.SpatialTilePlacement

internal class SpatialGridController(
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

    private var config: SpatialGridConfig? = null
    private var flags: SpatialGridFlags = SpatialGridFlags(PaddingValues(), false, false, false, false)
    private var surface: SpatialIndexSurface? by mutableStateOf(null)
    private var surfaceCache: SpatialSurfaceCache? = null
    private var pendingSilentShift: Long = 0L
    private var lastScrollOffset: Long? = null
    private var lastPaddingTotalPx: Int = 0
    private var extraFocusIndex: Int = -1
    private var measuredViewportExtent: Int by mutableIntStateOf(0)
    internal var layoutConfigVersion: Int by mutableIntStateOf(0)
        private set

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = Orientation.Vertical

    override val reverseLayout: Boolean
        get() = flags.reverseLayout

    override val lineCount: Int
        get() = surface?.knownRowCount ?: 0

    override val breadthUnits: Int
        get() = surface?.columnCount ?: 1

    override val viewportExtent: Int
        get() = measuredViewportExtent

    override val itemCount: Int
        get() = currentProvider.itemCount

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    fun sync(
        nextConfig: SpatialGridConfig,
        nextFlags: SpatialGridFlags,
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
        val current = surface ?: return null
        val spec = SpatialJumpSpec(index, edgeFromPadding, measuredViewportExtent, lastPaddingTotalPx)
        return resolveSpatialScrollOffset(state, current, currentProvider.itemCount, spec)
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
        val visible = state.layoutInfo.visibleItemsInfo
        val count = currentProvider.itemCount
        if (host == null || visible.isEmpty() || count <= 0) return null
        val baseIndex = if (forward) visible.last().index else visible.first().index
        val axis = ViewportAxis(Orientation.Vertical, reverseLayout)
        return try {
            runBeyondBoundsSteps(
                maxSteps = maxSteps,
                hasTarget = { step ->
                    val candidate = if (forward) baseIndex + step else baseIndex - step
                    candidate in 0 until count
                },
                evaluate = { step, hasMore ->
                    val target = if (forward) baseIndex + step else baseIndex - step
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
        check(layoutConfigVersion >= 0)
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = resolveViewportSize(constraints, flags.isInspection)
        val padding =
            resolveContentPadding(flags.contentPadding, Orientation.Vertical, layoutDirection, flags.reverseLayout)
        lastPaddingTotalPx = padding.beforePx + padding.afterPx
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
            val emptyInfo =
                ParchmentLayoutInfo(
                    emptyList(),
                    0L,
                    0L,
                    0,
                    viewportSize,
                    ParchmentAxisConfig(Orientation.Vertical, flags.reverseLayout, padding.beforePx, padding.afterPx),
                )
            state.applyMeasureResult(emptyInfo, 0, 0, null)
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val frame = SpatialMeasureFrame(provider, viewportSize, padding, flags)
        val indexSurface = ensureSpatialSurface(currentConfig, frame, breadth)
        val queryOffset =
            if (flags.clipToPadding) {
                state.scrollEngine.offset
            } else {
                state.scrollEngine.offset - padding.beforePx.toLong()
            }
        val queryExtent =
            if (flags.clipToPadding) {
                (viewportSize.height - padding.beforePx - padding.afterPx).coerceAtLeast(0)
            } else {
                viewportSize.height
            }
        val tiles = indexSurface.visible(queryOffset, queryExtent, provider.itemCount)
        return placeSpatialTiles(frame, indexSurface, tiles, queryOffset)
    }

    private fun ensureSpatialSurface(
        currentConfig: SpatialGridConfig,
        frame: SpatialMeasureFrame,
        breadth: Int,
    ): SpatialIndexSurface {
        val cached = surfaceCache
        val provider = frame.provider
        val reusable = canReuseSpatialSurface(cached, currentConfig, provider, breadth)
        val resolveResult: ExtentResolveResult
        val built =
            if (reusable) {
                resolveResult = ExtentResolveResult(ExtentReuseMode.UNCHANGED)
                checkNotNull(cached).surface
            } else if (cached != null && isSameSpatialGeometry(cached, currentConfig, breadth)) {
                resolveResult = detectSpatialPrependResult(cached, provider, state.anchor)
                cached.surface.invalidateFrom(0)
                surfaceCache = SpatialSurfaceCache(cached.surface, currentConfig, provider.itemCount, provider.snapshot)
                cached.surface
            } else {
                resolveResult = ExtentResolveResult(ExtentReuseMode.REBUILT)
                val created = buildSpatialSurface(currentConfig, breadth)
                surface = created
                surfaceCache = SpatialSurfaceCache(created, currentConfig, provider.itemCount, provider.snapshot)
                created
            }
        pendingSilentShift = restoreSpatialOffset(state, frame, built, resolveResult)
        return built
    }

    private fun LazyLayoutMeasureScope.placeSpatialTiles(
        frame: SpatialMeasureFrame,
        indexSurface: SpatialIndexSurface,
        tiles: List<SpatialTilePlacement>,
        queryOffset: Long,
    ): MeasureResult {
        val placed = ArrayList<MeasuredTilePlacement>(tiles.size)
        val infos = ArrayList<ParchmentItemInfo>(tiles.size)
        val inputs = ArrayList<VisibleItemAnimationInput>(tiles.size)
        val offset = state.scrollEngine.offset
        var focusPlaced = extraFocusIndex < 0

        for (slot in tiles) {
            if (slot.position == extraFocusIndex) focusPlaced = true
            val measured = measureItemSafely(slot.position, Constraints.fixed(slot.width, slot.height))
            val primary = measured.primary ?: continue
            val posOffset = frame.tileOffset(slot, layoutDirection)
            val key = frame.provider.idAt(slot.position)
            val size = IntSize(slot.width, slot.height)
            placed.add(MeasuredTilePlacement(key, primary, posOffset, measured.extras))
            infos.add(ParchmentItemInfo(slot.position, key, posOffset, size))
            inputs.add(VisibleItemAnimationInput(key, posOffset, size, measured.animationSpec))
        }
        if (!focusPlaced) {
            with(frame) { placeExtraFocusTile(extraFocusIndex, indexSurface, queryOffset, placed) }
        }

        val scrollDelta = (lastScrollOffset?.let { offset - it } ?: 0L) - pendingSilentShift
        pendingSilentShift = 0L
        lastScrollOffset = offset
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val shift = IntOffset(0, if (flags.reverseLayout) clampedDelta else -clampedDelta)
        val animContext =
            AnimationFrameContext(offset, shift, flags.animationsDisabled) { k ->
                frame.provider.positionForStableId(k) >= 0
            }
        animator.prepareFrame(entries = inputs, frame = animContext)
        recordSpatialState(state, frame, tiles, infos)

        if (!flags.isInspection && tiles.isNotEmpty()) {
            val window =
                PrefetchWindow(
                    state.scrollEngine.lastConsumedPixels,
                    tiles.first().position,
                    tiles.last().position,
                    frame.provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { pos ->
                indexSurface.tileConstraints(pos, frame.provider.itemCount)
            }
        }
        return layout(frame.viewportSize.width, frame.viewportSize.height) {
            placeMeasuredTiles(placed, animator)
        }
    }
}
