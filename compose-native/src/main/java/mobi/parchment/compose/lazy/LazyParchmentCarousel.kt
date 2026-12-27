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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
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
    val maskShape: Shape = if (cornerRadius > 0.dp) RoundedCornerShape(cornerRadius) else RectangleShape
    val coroutineScope = rememberCoroutineScope()
    val graphicsContext = LocalGraphicsContext.current
    val motionScale = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val latestContent = rememberUpdatedState(content)
    val providerState =
        remember(latestContent, maskShape) {
            derivedStateOf { MaskedCarouselItemProvider(PatternItemProvider.collect(latestContent.value), maskShape) }
        }
    val controller =
        remember(state, providerState) {
            CarouselLayoutController(state, providerState, coroutineScope, graphicsContext)
        }
    controller.sync(rememberCarouselLayoutConfig(preset, preferredCardWidth, spacing, motionScale))
    val densityDpi = density.density * DEFAULT_DENSITY_DPI
    val effectiveFling =
        if (focalSnap) {
            remember(state, controller, densityDpi) { CarouselFocalSnapFlingBehavior(state, controller, densityDpi) }
        } else {
            flingBehavior
        }

    DisposableEffect(state, controller) {
        state.attach(controller, controller)
        onDispose {
            controller.dispose()
            state.detach(controller)
        }
    }

    val scrollOptions =
        ScrollSurfaceOptions(Orientation.Horizontal, false, effectiveFling, userScrollEnabled, overscrollEffect, false)
    val surfaceModifier = modifier.carouselSurfaceModifier(state, controller, scrollOptions)
    LazyLayout(
        itemProvider = { controller.currentProvider },
        modifier = surfaceModifier,
        prefetchState = controller.prefetcher.prefetchState,
        measurePolicy = controller,
    )
}

@Composable
private fun rememberCarouselLayoutConfig(
    preset: MaskedCarouselView.Preset,
    preferredCardWidth: Dp,
    spacing: Dp,
    motionScale: Float,
): CarouselLayoutConfig {
    val density = LocalDensity.current
    val isInspection = LocalInspectionMode.current
    return with(density) {
        CarouselLayoutConfig(
            preset = preset,
            preferredWidthPx = preferredCardWidth.roundToPx().coerceAtLeast(1),
            previewPx = MAX_PREVIEW_DP.dp.roundToPx().coerceAtLeast(1),
            spacingPx = spacing.roundToPx(),
            isInspection = isInspection,
            animationsDisabled = isInspection || motionScale == 0f,
        )
    }
}

@Composable
private fun Modifier.carouselSurfaceModifier(
    state: ParchmentState,
    controller: CarouselLayoutController,
    scrollOptions: ScrollSurfaceOptions,
): Modifier =
    this
        .parchmentScrollSurface(
            state,
            state.scrollEngine,
            state.interactionSource,
            PaddingValues(0.dp),
            scrollOptions,
        ).then(ParchmentBeyondBoundsElement(controller, Orientation.Horizontal, false))
        .parchmentSemantics(controller)
        .drawWithContent {
            check(controller.animator.frameRevision >= 0)
            drawContent()
            controller.animator.drawDisappearing(this)
        }

internal class CarouselLayoutConfig(
    val preset: MaskedCarouselView.Preset,
    val preferredWidthPx: Int,
    val previewPx: Int,
    val spacingPx: Int,
    val isInspection: Boolean,
    val animationsDisabled: Boolean = isInspection,
)

internal class CarouselSurfaceCache {
    private var cached: CarouselSurface? = null
    private var cachedWidth: Int = -1
    private var cachedSpacingPx: Int = -1
    private var cachedPreferredWidthPx: Int = -1
    private var cachedPreviewPx: Int = -1
    private var cachedPreset: MaskedCarouselView.Preset? = null
    private var cachedItemCount: Int = -1

    val current: CarouselSurface?
        get() = cached

    fun resolve(
        widthPx: Int,
        config: CarouselLayoutConfig,
        itemCount: Int,
    ): CarouselSurface {
        val existing = cached
        if (existing != null && matches(widthPx, config, itemCount)) {
            return existing
        }
        val built =
            CarouselSurface(
                widthPx = widthPx,
                spacingPx = config.spacingPx,
                preferredCardWidthPx = config.preferredWidthPx,
                previewPx = config.previewPx,
                multiBrowse = config.preset == MaskedCarouselView.Preset.MULTI_BROWSE,
                itemCount = itemCount,
            )
        cached = built
        cachedWidth = widthPx
        cachedSpacingPx = config.spacingPx
        cachedPreferredWidthPx = config.preferredWidthPx
        cachedPreviewPx = config.previewPx
        cachedPreset = config.preset
        cachedItemCount = itemCount
        return built
    }

    private fun matches(
        widthPx: Int,
        config: CarouselLayoutConfig,
        itemCount: Int,
    ): Boolean {
        val dimensionsMatch = cachedWidth == widthPx && cachedSpacingPx == config.spacingPx
        val cardSpecMatches =
            cachedPreferredWidthPx == config.preferredWidthPx &&
                cachedPreviewPx == config.previewPx
        val shapeMatches = cachedPreset == config.preset && cachedItemCount == itemCount
        return dimensionsMatch && cardSpecMatches && shapeMatches
    }
}

internal fun resolveOffscreenFocusX(
    isLeading: Boolean,
    itemWidth: Int,
    viewportWidth: Int,
    isRtl: Boolean,
    reverseLayout: Boolean = false,
): Int {
    val logicalStart = if (isLeading) -itemWidth else viewportWidth
    val mirror = isRtl xor reverseLayout
    return if (mirror) viewportWidth - logicalStart - itemWidth else logicalStart
}

internal class MaskedCarouselItemProvider(
    private val delegate: PatternItemProvider,
    private val maskShape: Shape,
) : LazyLayoutItemProvider by delegate,
    ParchmentSnapshot by delegate {
    private val itemAnimationSpecs = HashMap<Int, ParchmentItemAnimationSpec?>()

    override val itemCount: Int
        get() = delegate.itemCount

    fun animationSpecAt(index: Int): ParchmentItemAnimationSpec? = itemAnimationSpecs[index]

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
            val childConstraints = Constraints.fixed(full, bounds.maxHeight)
            var foundSpec: ParchmentItemAnimationSpec? = null
            for (i in measurables.indices) {
                val candidate = extractItemAnimationSpec(measurables[i].parentData)
                if (candidate != null) {
                    foundSpec = candidate
                    break
                }
            }
            if (foundSpec != null || itemAnimationSpecs.containsKey(index)) {
                itemAnimationSpecs[index] = foundSpec
            }
            if (measurables.isEmpty()) {
                layout(shown, bounds.maxHeight) {}
            } else if (measurables.size == 1) {
                val artwork = measurables[0].measure(childConstraints)
                layout(shown, artwork.height) { artwork.place(-(full - shown) / 2, 0) }
            } else {
                val placeables = ArrayList<Placeable>(measurables.size)
                var maxHeight = 0
                for (i in measurables.indices) {
                    val child = measurables[i].measure(childConstraints)
                    placeables.add(child)
                    if (child.height > maxHeight) maxHeight = child.height
                }
                val shiftX = -(full - shown) / 2
                layout(shown, maxHeight) {
                    for (child in placeables) {
                        child.place(shiftX, 0)
                    }
                }
            }
        }
    }
}

internal class CarouselLayoutController(
    private val state: ParchmentState,
    private val providerState: State<MaskedCarouselItemProvider>,
    scope: CoroutineScope,
    graphicsContext: GraphicsContext?,
) : LazyLayoutMeasurePolicy,
    ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    val prefetcher: ParchmentPrefetcher = ParchmentPrefetcher()
    val animator: ParchmentItemAnimator = ParchmentItemAnimator(scope, graphicsContext)

    private val surfaceCache: CarouselSurfaceCache = CarouselSurfaceCache()
    private var config: CarouselLayoutConfig? = null
    private var extraFocusIndex: Int = -1
    private var extraFocusForward: Boolean = true
    private var lastScrollOffset: Long? = null
    private var lastProvider: MaskedCarouselItemProvider? = null
    private var measuredWidth: Int by mutableIntStateOf(0)

    val currentProvider: MaskedCarouselItemProvider
        get() = providerState.value

    val currentSurface: CarouselSurface?
        get() = surfaceCache.current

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

    fun dispose() {
        prefetcher.cancelAll()
        animator.releaseAll()
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val current = surfaceCache.current ?: return null
        return if (current.itemCount == 0) {
            0L
        } else {
            val bounded = index.coerceIn(0, current.itemCount - 1)
            (current.focalScroll(bounded) + edgeFromPadding.toLong()).coerceIn(0L, current.maxScroll)
        }
    }

    override fun indexForKey(key: Any): Int = currentProvider.getIndex(key)

    override fun scrollToIndex(position: Int): Boolean {
        val attached = state.scrollEngine.host != null && surfaceCache.current != null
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
        val current = surfaceCache.current ?: return 0.0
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
        extraFocusForward = forward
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
            extraFocusForward = true
            host.forceRemeasure()
        }
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = resolveViewportSize(constraints, currentConfig.isInspection)
        measuredWidth = if (viewportSize.height > 0) viewportSize.width else 0
        val previousSurface = surfaceCache.current
        val geometry = surfaceCache.resolve(viewportSize.width, currentConfig, provider.itemCount)
        val reusable = geometry === previousSurface
        state.scrollEngine.updateBounds(if (viewportSize.height > 0) geometry.maxScroll else 0L)
        restoreCarouselScrollOffset(state, provider, geometry, reusable)
        return measureCarouselWindows(currentConfig, geometry, provider, viewportSize)
    }

    private fun LazyLayoutMeasureScope.measureCarouselWindows(
        currentConfig: CarouselLayoutConfig,
        geometry: CarouselSurface,
        provider: MaskedCarouselItemProvider,
        viewportSize: IntSize,
    ): MeasureResult {
        val offset = state.scrollEngine.offset
        val scrollDelta = lastScrollOffset?.let { offset - it } ?: 0L
        val pureScroll = scrollDelta != 0L && provider === lastProvider
        lastScrollOffset = offset
        lastProvider = provider

        val pass =
            CarouselMeasurePass(
                config = currentConfig,
                geometry = geometry,
                provider = provider,
                viewportSize = viewportSize,
                rtl = layoutDirection == LayoutDirection.Rtl,
                pureScroll = pureScroll,
            )
        pass.measureVisibleCards(this, offset)
        val focusPlacement = pass.measureFocusTarget(this, extraFocusIndex, extraFocusForward)
        pass.prepareAnimator(animator, offset, scrollDelta)
        pass.publishAndPrefetch(state, prefetcher, offset)

        return layout(viewportSize.width, viewportSize.height) {
            placeAnimatedItems(pass.placed, animator)
            for ((extra, extraOffset) in pass.extraPlaced) {
                extra.place(extraOffset)
            }
            for (focusChild in focusPlacement.placeables) {
                focusChild.place(focusPlacement.x, 0)
            }
        }
    }
}

private class CarouselFocusPlacement(
    val placeables: List<Placeable>,
    val x: Int,
)

private class CarouselMeasurePass(
    val config: CarouselLayoutConfig,
    val geometry: CarouselSurface,
    val provider: MaskedCarouselItemProvider,
    val viewportSize: IntSize,
    val rtl: Boolean,
    val pureScroll: Boolean,
) {
    val fullWidth: Int = geometry.fullWidth.coerceAtLeast(1)
    val placed: MutableList<MeasuredTilePlacement> = ArrayList()
    val extraPlaced: MutableList<Pair<Placeable, IntOffset>> = ArrayList()
    val infos: MutableList<ParchmentItemInfo> = ArrayList()
    val inputs: MutableList<VisibleItemAnimationInput> = ArrayList()
    private val measuredIndices: HashSet<Int> = HashSet()

    fun measureVisibleCards(
        scope: LazyLayoutMeasureScope,
        offset: Long,
    ) {
        if (viewportSize.height <= 0 || provider.itemCount <= 0) return
        for (index in geometry.first(offset) until geometry.endExclusive(offset)) {
            measureCardSlot(scope, index, offset)
        }
    }

    private fun measureCardSlot(
        scope: LazyLayoutMeasureScope,
        index: Int,
        offset: Long,
    ) {
        val start = geometry.start(index, offset)
        val exposed = geometry.end(index, offset) - start
        if (exposed <= 0) return
        val cardBounds = Constraints(exposed, fullWidth, viewportSize.height, viewportSize.height)
        val measurables = scope.compose(index)
        if (measurables.isEmpty()) return
        val physicalX = if (rtl) viewportSize.width - start - exposed else start
        val itemOffset = IntOffset(physicalX, 0)
        val key = provider.idAt(index)
        val primary = measurables[0].measure(cardBounds)
        placed.add(MeasuredTilePlacement(key, primary, itemOffset))
        for (i in 1 until measurables.size) {
            extraPlaced.add(measurables[i].measure(cardBounds) to itemOffset)
        }
        val itemSize = IntSize(exposed, viewportSize.height)
        val rawSpec = extractItemAnimationSpec(primary.parentData) ?: provider.animationSpecAt(index)
        val effectiveSpec = if (pureScroll) rawSpec?.copy(placementSpec = null) else rawSpec
        infos.add(ParchmentItemInfo(index, key, itemOffset, itemSize))
        inputs.add(VisibleItemAnimationInput(key, itemOffset, itemSize, effectiveSpec))
        val added = measuredIndices.add(index)
        check(added)
    }

    fun measureFocusTarget(
        scope: LazyLayoutMeasureScope,
        extraFocusIndex: Int,
        extraFocusForward: Boolean,
    ): CarouselFocusPlacement {
        val eligible =
            extraFocusIndex in 0 until provider.itemCount &&
                extraFocusIndex !in measuredIndices &&
                viewportSize.height > 0
        if (!eligible) return CarouselFocusPlacement(emptyList(), 0)
        val focusConstraints = Constraints.fixed(fullWidth, viewportSize.height)
        val measurables = scope.compose(extraFocusIndex)
        val placeables = List(measurables.size) { i -> measurables[i].measure(focusConstraints) }
        val firstVisible = infos.firstOrNull()?.index
        val lastVisible = infos.lastOrNull()?.index
        val isLeading =
            when {
                firstVisible != null && extraFocusIndex < firstVisible -> true
                lastVisible != null && extraFocusIndex > lastVisible -> false
                else -> !extraFocusForward
            }
        val focusX = resolveOffscreenFocusX(isLeading, fullWidth, viewportSize.width, rtl)
        return CarouselFocusPlacement(placeables, focusX)
    }

    fun prepareAnimator(
        animator: ParchmentItemAnimator,
        offset: Long,
        scrollDelta: Long,
    ) {
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val scrollShift = IntOffset(if (rtl) clampedDelta else -clampedDelta, 0)
        animator.prepareFrame(
            entries = inputs,
            frame =
                AnimationFrameContext(
                    scrollOffset = offset,
                    scrollShift = scrollShift,
                    animationsDisabled = config.animationsDisabled,
                    isStillInSnapshot = { k -> provider.positionForStableId(k) >= 0 },
                ),
        )
    }

    fun publishAndPrefetch(
        state: ParchmentState,
        prefetcher: ParchmentPrefetcher,
        offset: Long,
    ) {
        val first = infos.firstOrNull()
        val firstOffset =
            if (first != null) {
                (offset - geometry.focalScroll(first.index)).toInt().coerceAtLeast(0)
            } else {
                0
            }
        val anchorItem = resolveCarouselAnchorItem(infos)
        val anchor =
            anchorItem?.let { item ->
                ParchmentAnchor(item.key, item.index, (geometry.focalScroll(item.index) - offset).toInt())
            }
        val info =
            ParchmentLayoutInfo(
                infos,
                offset,
                offset + viewportSize.width.toLong(),
                provider.itemCount,
                viewportSize,
                ParchmentAxisConfig(Orientation.Horizontal),
            )
        state.applyMeasureResult(info, first?.index ?: 0, firstOffset, anchor)

        if (!config.isInspection && infos.isNotEmpty() && viewportSize.height > 0) {
            val window =
                PrefetchWindow(
                    scrollDelta = state.scrollEngine.lastConsumedPixels,
                    firstVisible = infos.first().index,
                    lastVisible = infos.last().index,
                    itemCount = provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { idx ->
                val rawExposed = geometry.end(idx, offset) - geometry.start(idx, offset)
                val minWidth = if (rawExposed > 0) rawExposed.coerceAtMost(fullWidth) else fullWidth
                Constraints(minWidth, fullWidth, viewportSize.height, viewportSize.height)
            }
        } else if (infos.isEmpty()) {
            prefetcher.cancelAll()
        }
    }
}

internal fun restoreCarouselScrollOffset(
    state: ParchmentState,
    provider: ParchmentSnapshot,
    geometry: CarouselSurface,
    reusable: Boolean,
) {
    val pending = state.pendingTarget
    when {
        pending != null && provider.itemCount > 0 -> {
            state.pendingTarget = null
            val bounded = pending.index.coerceIn(0, provider.itemCount - 1)
            state.scrollEngine.setOffsetSilently(geometry.focalScroll(bounded) + pending.scrollOffset.toLong())
        }
        reusable -> Unit
        provider.itemCount == 0 -> {
            state.scrollEngine.setOffsetSilently(0L)
            state.anchor = null
        }
        else -> {
            val saved = state.anchor
            val resolved = saved?.positionIn(provider)
            if (saved != null && resolved != null && resolved >= 0) {
                state.scrollEngine.setOffsetSilently(geometry.focalScroll(resolved) - saved.edgeFromPadding.toLong())
            }
        }
    }
}

private fun resolveCarouselAnchorItem(infos: List<ParchmentItemInfo>): ParchmentItemInfo? {
    if (infos.isEmpty()) return null
    var best = infos[0]
    for (i in 1 until infos.size) {
        val candidate = infos[i]
        if (candidate.size.width > best.size.width) {
            best = candidate
        }
    }
    return best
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
internal class CarouselFocalSnapFlingBehavior(
    private val state: ParchmentState,
    private val controller: CarouselLayoutController,
    private val densityDpi: Float,
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float =
        when {
            !initialVelocity.isFinite() -> 0f
            state.layoutInfo.visibleItemsInfo.isEmpty() -> initialVelocity
            else -> {
                val physics = ScrollPhysicsSurface()
                val projectedDelta = projectCoastDistance(physics, initialVelocity, densityDpi)
                val delta = controller.nearestFocalDelta(projectedDelta, initialVelocity)
                if (abs(delta) >= FOCAL_SETTLE_EPSILON_PX) {
                    settleToTarget(physics, delta, initialVelocity, densityDpi)
                } else {
                    boundaryResidualVelocity(state, initialVelocity)
                }
            }
        }
}
