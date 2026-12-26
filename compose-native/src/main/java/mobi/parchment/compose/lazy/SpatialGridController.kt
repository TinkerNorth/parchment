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
import androidx.compose.ui.unit.LayoutDirection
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
    private var surfaceConfig: SpatialGridConfig? = null
    private var lastScrollOffset: Long? = null
    private var extraFocusIndex: Int = -1
    private var measuredViewportExtent: Int by mutableIntStateOf(0)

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
        config = nextConfig
        flags = nextFlags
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
        val count = currentProvider.itemCount
        return if (count <= 0) {
            0L
        } else {
            val top = current.topOf(index.coerceIn(0, count - 1), count)
            current.ensureThrough(top + measuredViewportExtent.toLong() + edgeFromPadding.toLong(), count)
            (top + edgeFromPadding.toLong()).coerceAtLeast(0L)
        }
    }

    override fun indexForKey(key: Any): Int = currentProvider.getIndex(key)

    override fun scrollToIndex(position: Int): Boolean {
        val attached = state.scrollEngine.host != null && surface != null
        val inBounds = position in 0 until currentProvider.itemCount && measuredViewportExtent > 0
        val target = if (attached && inBounds) scrollOffsetForItem(position, 0) else null
        if (target == null) return false
        val maxKnown = (checkNotNull(surface).knownHeight() - measuredViewportExtent).coerceAtLeast(0L)
        state.scrollEngine.updateBounds(maxOf(maxScrollOffset, maxKnown, target))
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
        val target =
            if (visible.isEmpty()) {
                -1
            } else if (forward) {
                visible.last().index + 1
            } else {
                visible.first().index - 1
            }
        if (host == null || target !in 0 until currentProvider.itemCount) return null
        extraFocusIndex = target
        return try {
            host.forceRemeasure()
            val previous = focusedBounds()
            val result = block()
            val next = focusedBounds()?.takeUnless { it == previous }
            val beyond =
                next != null &&
                    isBeyondViewport(next, Orientation.Vertical, reverseLayout, measuredViewportExtent, forward)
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
        val viewportSize = resolveViewportSize(constraints, flags.isInspection)
        val padding =
            resolveContentPadding(flags.contentPadding, Orientation.Vertical, layoutDirection, flags.reverseLayout)
        val breadth = (viewportSize.width - padding.crossTotalPx).coerceAtLeast(0)
        measuredViewportExtent = if (breadth > 0) viewportSize.height else 0

        if (measuredViewportExtent <= 0 || provider.itemCount == 0) {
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
        return placeSpatialTiles(frame, indexSurface, tiles)
    }

    private fun ensureSpatialSurface(
        currentConfig: SpatialGridConfig,
        frame: SpatialMeasureFrame,
        breadth: Int,
    ): SpatialIndexSurface {
        val existing = surface
        val reusable = canReuseSpatialSurface(existing, surfaceConfig, currentConfig, breadth)
        val built =
            if (reusable) {
                checkNotNull(existing)
            } else {
                val created = buildSpatialSurface(currentConfig, breadth)
                surface = created
                surfaceConfig = currentConfig
                created
            }
        restoreSpatialOffset(state, frame, built, reusable)
        return built
    }

    private fun LazyLayoutMeasureScope.placeSpatialTiles(
        frame: SpatialMeasureFrame,
        indexSurface: SpatialIndexSurface,
        tiles: List<SpatialTilePlacement>,
    ): MeasureResult {
        val placed = ArrayList<MeasuredTilePlacement>(tiles.size)
        val infos = ArrayList<ParchmentItemInfo>(tiles.size)
        val inputs = ArrayList<VisibleItemAnimationInput>(tiles.size)
        val offset = state.scrollEngine.offset

        for (slot in tiles) {
            val placeable = compose(slot.position).single().measure(Constraints.fixed(slot.width, slot.height))
            val mainCoord = if (flags.clipToPadding) slot.top + frame.padding.beforePx else slot.top
            val rawX = frame.padding.crossStartPx + slot.left
            val x = if (layoutDirection == LayoutDirection.Rtl) frame.viewportSize.width - rawX - slot.width else rawX
            val y = if (flags.reverseLayout) frame.viewportSize.height - mainCoord - slot.height else mainCoord
            val posOffset = IntOffset(x, y)
            val key = frame.provider.idAt(slot.position)
            val size = IntSize(slot.width, slot.height)
            val spec = placeable.parentData as? ParchmentItemAnimationSpec
            placed.add(MeasuredTilePlacement(key, placeable, posOffset))
            infos.add(ParchmentItemInfo(slot.position, key, posOffset, size))
            inputs.add(VisibleItemAnimationInput(key, posOffset, size, spec))
        }

        val scrollDelta = lastScrollOffset?.let { offset - it } ?: 0L
        lastScrollOffset = offset
        val shift = IntOffset(0, if (flags.reverseLayout) scrollDelta.toInt() else -scrollDelta.toInt())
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
                if (pos < indexSurface.packedCount()) null else null
            }
        }
        return layout(frame.viewportSize.width, frame.viewportSize.height) {
            placeAnimatedItems(placed, animator)
        }
    }
}
