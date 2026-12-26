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
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import mobi.parchment.widget.adapterview.gridpatternview.PatternViewportSurface
import mobi.parchment.widget.adapterview.gridpatternview.PatternVisibleTile

internal class PatternLayoutController(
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

    private var config: PatternLayoutConfig? = null
    private var isInspection: Boolean = false
    private var animationsDisabled: Boolean = false
    private var surface: PatternViewportSurface? by mutableStateOf(null)
    private var surfacePattern: ParchmentPattern? = null
    private var lastScrollOffset: Long? = null
    private var extraFocusEdge: Long? = null
    private var measuredViewportExtent: Int by mutableIntStateOf(0)

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val orientation: Orientation
        get() = config?.pattern?.orientation ?: Orientation.Vertical

    override val reverseLayout: Boolean
        get() = config?.reverseLayout ?: false

    override val lineCount: Int
        get() = surface?.lineCount ?: 0

    override val breadthUnits: Int
        get() = surface?.breadthUnits ?: 0

    override val viewportExtent: Int
        get() = measuredViewportExtent

    override val itemCount: Int
        get() = currentProvider.itemCount

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    fun sync(
        nextConfig: PatternLayoutConfig,
        inspection: Boolean,
        disableAnimations: Boolean,
    ) {
        if (surfacePattern != nextConfig.pattern) {
            surface = null
        }
        config = nextConfig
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
        val current = surface ?: return null
        return if (current.itemCount == 0) {
            0L
        } else {
            (current.tileStart(index) + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        }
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
    ): T? {
        val host = state.scrollEngine.host
        val window = surface
        val edge = if (forward) scrollOffset + measuredViewportExtent else scrollOffset
        val target = window?.adjacent(edge, forward)
        if (host == null || target == null) return null
        extraFocusEdge = target
        return try {
            host.forceRemeasure()
            val previous = focusedBounds()
            val result = block()
            val next = focusedBounds()?.takeUnless { it == previous }
            if (next != null && isBeyondViewport(next, orientation, reverseLayout, measuredViewportExtent, forward)) {
                val destination = if (forward) target else target + 1L - measuredViewportExtent
                state.scrollEngine.jumpTo(destination)
            }
            result
        } finally {
            extraFocusEdge = null
            host.forceRemeasure()
        }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = resolveViewportSize(constraints, isInspection)
        val vertical = currentConfig.pattern.orientation == Orientation.Vertical
        val padding =
            resolveContentPadding(
                paddingValues = currentConfig.contentPadding,
                orientation = currentConfig.pattern.orientation,
                layoutDirection = layoutDirection,
                reverseLayout = currentConfig.reverseLayout,
            )
        val viewportMain = if (vertical) viewportSize.height else viewportSize.width
        val viewportCross = if (vertical) viewportSize.width else viewportSize.height
        val breadth = (viewportCross - padding.crossTotalPx).coerceAtLeast(0)
        measuredViewportExtent = if (breadth > 0) viewportMain else 0

        if (measuredViewportExtent <= 0) {
            state.applyMeasureResult(buildEmptyInfo(currentConfig, padding, viewportSize), 0, 0, null)
            return layout(viewportSize.width, viewportSize.height) {}
        }

        val window = ensureSurface(currentConfig, provider, breadth, viewportMain, padding)
        val queryOffset =
            if (currentConfig.clipToPadding) {
                state.scrollEngine.offset
            } else {
                state.scrollEngine.offset - padding.beforePx.toLong()
            }
        val queryExtent =
            if (currentConfig.clipToPadding) {
                (viewportMain - padding.beforePx - padding.afterPx).coerceAtLeast(0)
            } else {
                viewportMain
            }
        val tiles = appendFocusTiles(window.visible(queryOffset, queryExtent), window, queryOffset, extraFocusEdge)
        val placement =
            PlacementContext(
                vertical = vertical,
                reverseLayout = currentConfig.reverseLayout,
                layoutDirection = layoutDirection,
                viewportSize = viewportSize,
                padding = padding,
                clipToPadding = currentConfig.clipToPadding,
            )
        return measureAndPlaceTiles(provider, window, tiles, placement)
    }

    private fun ensureSurface(
        currentConfig: PatternLayoutConfig,
        provider: PatternItemProvider,
        breadth: Int,
        viewportMain: Int,
        padding: ResolvedContentPadding,
    ): PatternViewportSurface {
        val existing = surface
        val window =
            if (
                existing != null &&
                isSurfaceReusable(existing, surfacePattern, currentConfig, provider.itemCount, breadth)
            ) {
                existing
            } else {
                val built =
                    currentConfig.pattern.groupSpec.measureSurface(
                        itemCount = provider.itemCount,
                        breadth = breadth,
                        spacing = currentConfig.spacingPx,
                        ratio = currentConfig.ratio,
                    )
                surface = built
                surfacePattern = currentConfig.pattern
                built
            }
        val reusable = window === existing
        val maxScroll = (window.length + padding.beforePx + padding.afterPx - viewportMain).coerceAtLeast(0L)
        state.scrollEngine.updateBounds(maxScroll)
        restorePendingOrAnchor(state, provider, window, reusable)
        return window
    }

    private fun LazyLayoutMeasureScope.measureAndPlaceTiles(
        provider: PatternItemProvider,
        window: PatternViewportSurface,
        tiles: List<PatternVisibleTile>,
        placement: PlacementContext,
    ): MeasureResult {
        val placed = ArrayList<MeasuredTilePlacement>(tiles.size)
        val infos = ArrayList<ParchmentItemInfo>(tiles.size)
        val inputs = ArrayList<VisibleItemAnimationInput>(tiles.size)

        for (slot in tiles) {
            val placeable = compose(slot.position).single().measure(Constraints.fixed(slot.width, slot.height))
            val offset = placement.tileOffset(slot)
            val key = provider.idAt(slot.position)
            val size = IntSize(slot.width, slot.height)
            placed.add(MeasuredTilePlacement(key, placeable, offset))
            infos.add(ParchmentItemInfo(slot.position, key, offset, size))
            val animSpec = placeable.parentData as? ParchmentItemAnimationSpec
            inputs.add(VisibleItemAnimationInput(key, offset, size, animSpec))
        }

        val currentOffset = state.scrollEngine.offset
        val scrollDelta = lastScrollOffset?.let { currentOffset - it } ?: 0L
        lastScrollOffset = currentOffset

        animator.prepareFrame(
            entries = inputs,
            frame =
                AnimationFrameContext(
                    scrollOffset = currentOffset,
                    scrollShift = placement.scrollShift(scrollDelta),
                    animationsDisabled = animationsDisabled,
                    isStillInSnapshot = { key -> provider.positionForStableId(key) >= 0 },
                ),
        )

        recordLayoutState(state, provider, tiles, infos, placement)
        if (!isInspection && tiles.isNotEmpty()) {
            prefetcher.update(
                scrollDelta = state.scrollEngine.lastConsumedPixels,
                firstVisible = tiles.first().position,
                lastVisible = tiles.last().position,
                itemCount = provider.itemCount,
                constraintsFor = window::tileConstraints,
            )
        }

        return layout(placement.viewportSize.width, placement.viewportSize.height) {
            val revision = animator.frameRevision
            check(revision >= 0)
            for (item in placed) {
                val animated = animator.placementFor(item.key, item.offset)
                val layer = animated.layer
                if (layer != null) {
                    layer.alpha = animated.alpha
                    item.placeable.placeWithLayer(animated.offset, layer)
                } else if (animated.alpha < 1f) {
                    item.placeable.placeWithLayer(animated.offset) { alpha = animated.alpha }
                } else {
                    item.placeable.place(animated.offset)
                }
            }
        }
    }
}
