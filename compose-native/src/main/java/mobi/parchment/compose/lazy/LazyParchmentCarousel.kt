// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasurePolicy
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.widget.adapterview.CarouselSurface
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ScrollPhysicsSurface
import kotlin.math.abs

private const val DEFAULT_PREFERRED_CARD_WIDTH_DP = 180
private const val MAX_PREVIEW_DP = 48
private const val DEFAULT_DENSITY_DPI = 160f
private const val FOCAL_SETTLE_EPSILON_PX = 0.5

/**
 * Native Compose masked carousel backed by Parchment's `CarouselGeometry`, clipping each card to
 * its exposed window while measuring full-width centered artwork, expanding offscreen cards for
 * D-pad / Tab focus traversal, and optionally snapping flings onto reachable focal offsets.
 */
@Composable
public fun LazyParchmentCarousel(
    modifier: Modifier = Modifier,
    preset: MaskedCarouselView.Preset = MaskedCarouselView.Preset.HERO,
    preferredCardWidth: Dp = DEFAULT_PREFERRED_CARD_WIDTH_DP.dp,
    state: ParchmentState = rememberParchmentState(),
    spacing: Dp = 0.dp,
    cornerRadius: Dp = 0.dp,
    focalSnap: Boolean = false,
    flingBehavior: FlingBehavior = ScrollableDefaults.flingBehavior(),
    userScrollEnabled: Boolean = true,
    overscrollEffect: OverscrollEffect? = rememberOverscrollEffect(),
    content: ParchmentPatternScope.() -> Unit,
) {
    require(preferredCardWidth > 0.dp) { "Carousel preferredCardWidth must be positive." }
    require(spacing >= 0.dp && cornerRadius >= 0.dp) { "Carousel spacing and cornerRadius must be nonnegative." }

    val density = LocalDensity.current
    val spacingPx = with(density) { spacing.roundToPx() }
    val preferredPx = with(density) { preferredCardWidth.roundToPx().coerceAtLeast(1) }
    val previewPx = with(density) { MAX_PREVIEW_DP.dp.roundToPx().coerceAtLeast(1) }
    val maskShape: Shape = if (cornerRadius > 0.dp) RoundedCornerShape(cornerRadius) else RectangleShape
    val isInspection = LocalInspectionMode.current
    val latestContent = rememberUpdatedState(content)
    val providerState =
        remember(latestContent, maskShape) {
            derivedStateOf { MaskedCarouselItemProvider(PatternItemProvider.collect(latestContent.value), maskShape) }
        }
    val controller = remember(state, providerState) { CarouselLayoutController(state, providerState) }
    controller.sync(CarouselLayoutConfig(preset, preferredPx, previewPx, spacingPx, isInspection))
    val densityDpi = density.density * DEFAULT_DENSITY_DPI
    val effectiveFling =
        if (focalSnap) {
            remember(state, controller, densityDpi) {
                CarouselFocalSnapFlingBehavior(state, controller, densityDpi)
            }
        } else {
            flingBehavior
        }

    DisposableEffect(state, controller) {
        state.attach(controller, controller)
        onDispose {
            controller.prefetcher.cancelAll()
            state.detach(controller)
        }
    }

    val scrollOptions =
        ScrollSurfaceOptions(Orientation.Horizontal, false, effectiveFling, userScrollEnabled, overscrollEffect, false)
    val scrollModifier =
        modifier.parchmentScrollSurface(
            state,
            state.scrollEngine,
            state.interactionSource,
            PaddingValues(0.dp),
            scrollOptions,
        )
    val surfaceModifier =
        scrollModifier
            .then(ParchmentBeyondBoundsElement(controller, Orientation.Horizontal, false))
            .parchmentSemantics(controller)

    LazyLayout(
        itemProvider = { controller.currentProvider },
        modifier = surfaceModifier,
        prefetchState = controller.prefetcher.prefetchState,
        measurePolicy = controller,
    )
}

private class CarouselLayoutConfig(
    val preset: MaskedCarouselView.Preset,
    val preferredWidthPx: Int,
    val previewPx: Int,
    val spacingPx: Int,
    val isInspection: Boolean,
)

private class CarouselMeasuredWindow(
    val start: Int,
    val placeable: Placeable,
)

private class MaskedCarouselItemProvider(
    private val delegate: PatternItemProvider,
    private val maskShape: Shape,
) : LazyLayoutItemProvider by delegate,
    ParchmentSnapshot by delegate {
    override val itemCount: Int
        get() = delegate.itemCount

    @Composable
    override fun Item(
        index: Int,
        key: Any,
    ) {
        Layout(
            content = { delegate.Item(index, key) },
            modifier = Modifier.clip(maskShape).focusGroup(),
        ) { measurables, bounds ->
            val shown = bounds.minWidth
            val full = bounds.maxWidth
            val artwork = measurables.single().measure(Constraints.fixed(full, bounds.maxHeight))
            layout(shown, artwork.height) { artwork.place(-(full - shown) / 2, 0) }
        }
    }
}

private class CarouselLayoutController(
    private val state: ParchmentState,
    private val providerState: State<MaskedCarouselItemProvider>,
) : LazyLayoutMeasurePolicy,
    ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    val prefetcher: ParchmentPrefetcher = ParchmentPrefetcher()

    private var config: CarouselLayoutConfig? = null
    private var surface: CarouselSurface? = null
    private var extraFocusIndex: Int = -1
    private var measuredWidth: Int by mutableIntStateOf(0)

    val currentProvider: MaskedCarouselItemProvider
        get() = providerState.value

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = Orientation.Horizontal

    override val reverseLayout: Boolean
        get() = false

    override val lineCount: Int
        get() = currentProvider.itemCount

    override val breadthUnits: Int
        get() = 1

    override val viewportExtent: Int
        get() = measuredWidth

    override val itemCount: Int
        get() = currentProvider.itemCount

    override val scrollOffset: Long
        get() = state.scrollOffsetPixels

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

    fun sync(nextConfig: CarouselLayoutConfig) {
        config = nextConfig
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val current = surface ?: return null
        return if (current.itemCount == 0) {
            0L
        } else {
            val bounded = index.coerceIn(0, current.itemCount - 1)
            (current.focalScroll(bounded) + edgeFromPadding.toLong()).coerceIn(0L, current.maxScroll)
        }
    }

    override fun indexForKey(key: Any): Int = currentProvider.getIndex(key)

    override fun scrollToIndex(position: Int): Boolean {
        val attached = state.scrollEngine.host != null && surface != null
        val inBounds = position in 0 until currentProvider.itemCount && measuredWidth > 0
        val target = if (attached && inBounds) scrollOffsetForItem(position, 0) else null
        if (target == null) return false
        state.scrollEngine.jumpTo(target)
        return true
    }

    fun nearestFocalDelta(
        projectedDelta: Double,
        velocity: Float,
    ): Double {
        val current = surface ?: return 0.0
        return nearestCarouselFocalDelta(current, state.scrollOffsetPixels, projectedDelta, velocity)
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
            if (next != null) {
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
        val viewportSize = resolveViewportSize(constraints, currentConfig.isInspection)
        measuredWidth = if (viewportSize.height > 0) viewportSize.width else 0
        val geometry =
            CarouselSurface(
                widthPx = viewportSize.width,
                spacingPx = currentConfig.spacingPx,
                preferredCardWidthPx = currentConfig.preferredWidthPx,
                previewPx = currentConfig.previewPx,
                multiBrowse = currentConfig.preset == MaskedCarouselView.Preset.MULTI_BROWSE,
                itemCount = provider.itemCount,
            )
        surface = geometry
        state.scrollEngine.updateBounds(if (viewportSize.height > 0) geometry.maxScroll else 0L)
        val pending = state.pendingTarget
        if (pending != null && provider.itemCount > 0) {
            state.pendingTarget = null
            val bounded = pending.index.coerceIn(0, provider.itemCount - 1)
            state.scrollEngine.setOffsetSilently(geometry.focalScroll(bounded))
        }
        return measureCarouselWindows(geometry, provider, viewportSize)
    }

    private fun LazyLayoutMeasureScope.measureCarouselWindows(
        geometry: CarouselSurface,
        provider: MaskedCarouselItemProvider,
        viewportSize: IntSize,
    ): MeasureResult {
        val offset = state.scrollEngine.offset
        val windows = ArrayList<CarouselMeasuredWindow>()
        val infos = ArrayList<ParchmentItemInfo>()
        val rtl = layoutDirection == LayoutDirection.Rtl
        val fullWidth = geometry.fullWidth.coerceAtLeast(1)
        if (viewportSize.height > 0 && provider.itemCount > 0) {
            for (index in geometry.first(offset) until geometry.endExclusive(offset)) {
                val start = geometry.start(index, offset)
                val exposed = geometry.end(index, offset) - start
                if (exposed <= 0) continue
                val cardBounds = Constraints(exposed, fullWidth, viewportSize.height, viewportSize.height)
                val placeable = compose(index).single().measure(cardBounds)
                val physicalX = if (rtl) viewportSize.width - start - exposed else start
                val key = provider.idAt(index)
                windows.add(CarouselMeasuredWindow(physicalX, placeable))
                infos.add(ParchmentItemInfo(index, key, IntOffset(physicalX, 0), IntSize(exposed, viewportSize.height)))
            }
        }
        val focusPlaceable =
            if (extraFocusIndex in 0 until provider.itemCount && viewportSize.height > 0) {
                compose(extraFocusIndex).single().measure(Constraints.fixed(fullWidth, viewportSize.height))
            } else {
                null
            }
        val first = infos.firstOrNull()
        val info =
            ParchmentLayoutInfo(
                infos,
                offset,
                offset + viewportSize.width.toLong(),
                provider.itemCount,
                viewportSize,
                ParchmentAxisConfig(Orientation.Horizontal),
            )
        state.applyMeasureResult(info, first?.index ?: 0, 0, first?.let { ParchmentAnchor(it.key, it.index, 0) })
        return layout(viewportSize.width, viewportSize.height) {
            for (window in windows) window.placeable.place(window.start, 0)
            focusPlaceable?.place(viewportSize.width, 0)
        }
    }
}

internal fun nearestCarouselFocalDelta(
    surface: CarouselSurface,
    currentScrollOffset: Long,
    projectedDelta: Double,
    velocity: Float,
): Double {
    val step = surface.step.toLong()
    val maxScroll = surface.maxScroll
    if (step <= 0L || maxScroll <= 0L || surface.itemCount <= 0) return 0.0
    val maxFocalIndex = (maxScroll / step).toInt()
    val projectedScroll = (currentScrollOffset.toDouble() + projectedDelta).coerceIn(0.0, maxScroll.toDouble())
    val lowerIndex = (projectedScroll.toLong() / step).toInt().coerceIn(0, maxFocalIndex)
    val upperIndex = minOf(maxFocalIndex, lowerIndex + 1)
    val lowerScroll = surface.focalScroll(lowerIndex)
    val upperScroll = surface.focalScroll(upperIndex)
    val distLower = abs(projectedScroll - lowerScroll.toDouble())
    val distUpper = abs(upperScroll.toDouble() - projectedScroll)
    val targetScroll =
        when {
            distLower < distUpper -> lowerScroll
            distUpper < distLower -> upperScroll
            velocity > 0f -> upperScroll
            else -> lowerScroll
        }
    return (targetScroll - currentScrollOffset).toDouble()
}

@Stable
private class CarouselFocalSnapFlingBehavior(
    private val state: ParchmentState,
    private val controller: CarouselLayoutController,
    private val densityDpi: Float,
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        if (state.layoutInfo.visibleItemsInfo.isEmpty()) return 0f
        val physics = ScrollPhysicsSurface()
        val projectedDelta = projectCoastDistance(physics, initialVelocity, densityDpi)
        val delta = controller.nearestFocalDelta(projectedDelta, initialVelocity)
        if (abs(delta) >= FOCAL_SETTLE_EPSILON_PX) {
            settleToTarget(physics, delta, initialVelocity, densityDpi)
        }
        return 0f
    }
}
