// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.widget.adapterview.SpatialIndexSurface
import mobi.parchment.widget.adapterview.SpatialTilePlacement

internal class SpatialGridController(
    state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : BaseParchmentLayoutController(state, scope, graphicsContext) {
    private var config: SpatialGridConfig? = null
    private var flags: SpatialGridFlags = SpatialGridFlags(PaddingValues(), false, false, false, false)
    private var surface: SpatialIndexSurface? by mutableStateOf(null)
    private var surfaceCache: SpatialSurfaceCache? = null
    private var pendingSilentShift: Long = 0L
    private var lastPaddingTotalPx: Int = 0
    private var extraFocusStart: Int = -1
    private var extraFocusEndExclusive: Int = -1

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val activeItemProvider: LazyLayoutItemProvider
        get() = currentProvider

    override val orientation: Orientation
        get() = Orientation.Vertical

    override val reverseLayout: Boolean
        get() = flags.reverseLayout

    override val lineCount: Int
        get() = surface?.knownRowCount ?: 0

    override val breadthUnits: Int
        get() = surface?.columnCount ?: 1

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

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val current = surface ?: return null
        val spec = SpatialJumpSpec(index, edgeFromPadding, measuredViewportExtent, lastPaddingTotalPx)
        return resolveSpatialScrollOffset(state, current, currentProvider.itemCount, spec)
    }

    override fun canScrollToIndex(position: Int): Boolean = super.canScrollToIndex(position) && surface != null

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val visible = state.layoutInfo.visibleItemsInfo
        val count = currentProvider.itemCount
        if (visible.isEmpty() || count <= 0) return null
        val bandSize = (surface?.columnCount ?: 1).coerceAtLeast(1)
        val baseIndex = if (forward) visible.last().index else visible.first().index
        return runBeyondBoundsFocusSearch(
            host = state.scrollEngine.host,
            maxSteps = maxSteps,
            hasTarget = { step ->
                if (forward) {
                    baseIndex + 1 + (step - 1) * bandSize < count
                } else {
                    baseIndex - (step - 1) * bandSize > 0
                }
            },
            onStep = { step ->
                if (step == 0) {
                    extraFocusStart = -1
                    extraFocusEndExclusive = -1
                } else if (forward) {
                    val start = baseIndex + 1 + (step - 1) * bandSize
                    extraFocusStart = start
                    extraFocusEndExclusive = (start + bandSize).coerceAtMost(count)
                } else {
                    val end = baseIndex - (step - 1) * bandSize
                    extraFocusStart = (end - bandSize).coerceAtLeast(0)
                    extraFocusEndExclusive = end
                }
            },
            block = block,
        )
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
            val emptyInfo =
                ParchmentLayoutInfo(
                    emptyList(),
                    0L,
                    0L,
                    0,
                    viewportSize,
                    ParchmentAxisConfig(Orientation.Vertical, flags.reverseLayout, padding.beforePx, padding.afterPx),
                )
            resetEmptyMeasure(provider, flags.animationsDisabled, emptyInfo)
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
        for (slot in tiles) {
            val measured = measureItemSafely(slot.position, Constraints.fixed(slot.width, slot.height))
            val primary = measured.primary ?: continue
            val posOffset = frame.tileOffset(slot, layoutDirection)
            val key = frame.provider.idAt(slot.position)
            val size = IntSize(slot.width, slot.height)
            placed.add(MeasuredTilePlacement(key, primary, posOffset, measured.extras))
            infos.add(ParchmentItemInfo(slot.position, key, posOffset, size))
            inputs.add(VisibleItemAnimationInput(key, posOffset, size, measured.animationSpec))
        }
        val focusRange = if (extraFocusStart >= 0) extraFocusStart until extraFocusEndExclusive else IntRange.EMPTY
        val pinned = collectPinnedIndices(state, this@SpatialGridController)
        if (!focusRange.isEmpty() || pinned.isNotEmpty()) {
            val seen = HashSet<Int>(tiles.size + pinned.size)
            for (slot in tiles) {
                seen.add(slot.position)
            }
            with(frame) {
                placeSpatialExtraRange(focusRange, seen, indexSurface, queryOffset, placed)
                placeSpatialPinnedList(pinned, seen, indexSurface, queryOffset, placed)
            }
        }

        val scrollDelta = (lastScrollOffset?.let { offset - it } ?: 0L) - pendingSilentShift
        pendingSilentShift = 0L
        lastScrollOffset = offset
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val shift = IntOffset(0, if (flags.reverseLayout) clampedDelta else -clampedDelta)
        prepareAnimatorFrame(frame.provider, offset, shift, flags.animationsDisabled, inputs)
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
