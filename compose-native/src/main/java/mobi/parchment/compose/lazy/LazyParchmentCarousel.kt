// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.collection.MutableLongSet
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnableItem
import androidx.compose.foundation.lazy.layout.LazyLayoutPinnedItemList
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.CarouselSurface
import mobi.parchment.widget.adapterview.CarouselSurfaceSpec
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ScrollPhysicsSurface
import mobi.parchment.widget.adapterview.unpackSlotEnd
import mobi.parchment.widget.adapterview.unpackSlotStart
import kotlin.math.abs

private const val DEFAULT_PREFERRED_CARD_WIDTH_DP = 180
private const val MAX_PREVIEW_DP = 48
private const val DEFAULT_DENSITY_DPI = 160f
private const val FOCAL_SETTLE_EPSILON_PX = 0.5
private const val HASH_MULTIPLIER = 31

/**
 * Native Compose masked carousel supporting all five Material 3 [MaskedCarouselView.Preset] modes
 * (`HERO`, `MULTI_BROWSE`, `CENTERED_HERO`, `UNCONTAINED`, `FULL_SCREEN`) along either axis with
 * optional circular wrapping, per-item mask parallax, tap-to-focus on cropped preview cards,
 * live [LocalParchmentCarouselItemInfo] mask metrics, D-pad / Tab focus traversal, and optional
 * focal snapping.
 *
 * @param modifier layout modifier applied to the carousel surface
 * @param preset Material 3 carousel sizing preset
 * @param preferredCardWidth positive preferred main-axis card extent for multi-browse/uncontained
 * @param state hoistable, saveable [ParchmentState] owning scroll position
 * @param spacing nonnegative gap in `Dp` between adjacent carousel cards
 * @param cornerRadius nonnegative rounded-rectangle mask radius applied to each card window
 * @param focalSnap whether flings snap onto reachable carousel focal offsets
 * @param flingBehavior fallback fling behavior used when [focalSnap] is `false`
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this carousel
 * @param overscrollEffect edge overscroll effect (automatically disabled when `options.circular`)
 * @param options behavioral options controlling orientation, circular wrapping, mask parallax, and
 *     tap-to-focus
 * @param content item builder DSL declaring keyed carousel items or snapshots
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
    options: ParchmentCarouselOptions = ParchmentCarouselOptions.Default,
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
    val infoStore = remember(state) { CarouselItemInfoStore() }
    val providerState =
        remember(latestContent, maskShape, options, infoStore, state) {
            derivedStateOf {
                val pattern = PatternItemProvider.collect(content = latestContent.value)
                MaskedCarouselItemProvider(pattern, maskShape, options, infoStore, state.pinnedItems)
            }
        }
    val controller =
        remember(state, providerState, infoStore) {
            CarouselLayoutController(state, providerState, coroutineScope, graphicsContext, infoStore)
        }
    controller.sync(rememberCarouselLayoutConfig(preset, preferredCardWidth, spacing, motionScale, options))
    val densityDpi = density.density * DEFAULT_DENSITY_DPI
    val effectiveFling =
        if (focalSnap) {
            remember(state, controller, densityDpi) { CarouselFocalSnapFlingBehavior(state, controller, densityDpi) }
        } else {
            flingBehavior
        }

    val effectiveOverscroll = if (options.circular) null else overscrollEffect
    val scrollOptions =
        ScrollSurfaceOptions(options.orientation, false, effectiveFling, userScrollEnabled, effectiveOverscroll, false)
    val tapModifier =
        if (options.tapToFocus) modifier.carouselTapToFocus(state, controller, coroutineScope) else modifier
    val bringIntoViewSpec = if (options.focusToFocus) CarouselFocusBringIntoViewSpec else null
    ParchmentLazyHost(
        state = state,
        controller = controller,
        modifier = tapModifier,
        contentPadding = PaddingValues(0.dp),
        scrollOptions = scrollOptions,
        bringIntoViewSpec = bringIntoViewSpec,
    )
}

internal object CarouselFocusBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = 0f
}

/**
 * Binary-compatibility overload forwarding precompiled callers to [LazyParchmentCarousel] with
 * [ParchmentCarouselOptions.Default].
 *
 * @param modifier layout modifier applied to the carousel surface
 * @param preset Material 3 carousel sizing preset
 * @param preferredCardWidth positive preferred main-axis card extent
 * @param state hoistable, saveable [ParchmentState] owning scroll position
 * @param spacing nonnegative gap in `Dp` between adjacent carousel cards
 * @param cornerRadius nonnegative rounded-rectangle mask radius applied to each card window
 * @param focalSnap whether flings snap onto reachable carousel focal offsets
 * @param flingBehavior fallback fling behavior used when [focalSnap] is `false`
 * @param userScrollEnabled whether user touch/wheel gestures can scroll this carousel
 * @param overscrollEffect edge overscroll effect
 * @param content item builder DSL declaring keyed carousel items or snapshots
 */
@Deprecated(
    message = "Binary compatibility overload for callers compiled before options was added.",
    level = DeprecationLevel.HIDDEN,
)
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
    LazyParchmentCarousel(
        modifier = modifier,
        preset = preset,
        preferredCardWidth = preferredCardWidth,
        state = state,
        spacing = spacing,
        cornerRadius = cornerRadius,
        focalSnap = focalSnap,
        flingBehavior = flingBehavior,
        userScrollEnabled = userScrollEnabled,
        overscrollEffect = overscrollEffect,
        options = ParchmentCarouselOptions.Default,
        content = content,
    )
}

@Composable
private fun rememberCarouselLayoutConfig(
    preset: MaskedCarouselView.Preset,
    preferredCardWidth: Dp,
    spacing: Dp,
    motionScale: Float,
    options: ParchmentCarouselOptions,
): CarouselLayoutConfig {
    val density = LocalDensity.current
    val isInspection = LocalInspectionMode.current
    return with(density) {
        CarouselLayoutConfig(
            preset = preset,
            metrics =
                CarouselMetricSpec(
                    preferredWidthPx = preferredCardWidth.roundToPx().coerceAtLeast(1),
                    previewPx = MAX_PREVIEW_DP.dp.roundToPx().coerceAtLeast(1),
                    spacingPx = spacing.roundToPx(),
                ),
            isInspection = isInspection,
            animationsDisabled = isInspection || motionScale == 0f,
            options = options,
        )
    }
}

private class TapFocusJobHolder {
    var job: Job? = null

    fun launchFocus(
        scope: CoroutineScope,
        state: ParchmentState,
        targetIndex: Int,
    ) {
        job?.cancel()
        job = scope.launch { state.animateScrollToItem(targetIndex) }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}

@Composable
private fun Modifier.carouselTapToFocus(
    state: ParchmentState,
    controller: CarouselLayoutController,
    coroutineScope: CoroutineScope,
): Modifier {
    val jobHolder = remember(state) { TapFocusJobHolder() }
    DisposableEffect(jobHolder) {
        onDispose { jobHolder.cancel() }
    }
    return this.pointerInput(state, controller, jobHolder) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            val ignoreDown = down.isConsumed || currentEvent.changes.size > 1 || state.isScrollInProgress
            val upChange = if (ignoreDown) null else awaitCarouselTapWithinSlop(down, viewConfiguration.touchSlop)
            val surface = controller.currentSurface
            val hitIndex =
                if (upChange != null && !upChange.isConsumed && surface != null) {
                    resolveTapToFocusIndex(state.layoutInfo, upChange.position, surface.fullWidth)
                } else {
                    -1
                }
            if (upChange != null && hitIndex >= 0) {
                upChange.consume()
                jobHolder.launchFocus(coroutineScope, state, hitIndex)
            }
        }
    }
}

internal fun resolveTapToFocusIndex(
    info: ParchmentLayoutInfo,
    tapPosition: Offset,
    fullExtentPx: Int,
): Int {
    if (fullExtentPx <= 0) return -1
    val vertical = info.orientation == Orientation.Vertical
    val x = tapPosition.x
    val y = tapPosition.y
    var hitIndex = -1
    for (item in info.visibleItemsInfo) {
        val left = item.offset.x.toFloat()
        val top = item.offset.y.toFloat()
        val insideX = x >= left && x <= left + item.size.width.toFloat()
        val insideY = y >= top && y <= top + item.size.height.toFloat()
        if (insideX && insideY) {
            val itemStart = if (vertical) item.offset.y else item.offset.x
            val itemExtent = if (vertical) item.size.height else item.size.width
            val viewportExtent = if (vertical) info.viewportSize.height else info.viewportSize.width
            val exposed =
                if (viewportExtent > 0) {
                    (minOf(itemStart + itemExtent, viewportExtent) - maxOf(itemStart, 0)).coerceAtLeast(0)
                } else {
                    itemExtent
                }
            hitIndex = if (exposed < fullExtentPx) item.index else -1
            break
        }
    }
    return hitIndex
}

internal class CarouselMetricSpec(
    @JvmField val preferredWidthPx: Int,
    @JvmField val previewPx: Int,
    @JvmField val spacingPx: Int,
)

internal class CarouselLayoutConfig(
    @JvmField val preset: MaskedCarouselView.Preset,
    @JvmField val metrics: CarouselMetricSpec,
    @JvmField val isInspection: Boolean,
    @JvmField val animationsDisabled: Boolean = isInspection,
    @JvmField val options: ParchmentCarouselOptions = ParchmentCarouselOptions.Default,
) {
    constructor(
        preset: MaskedCarouselView.Preset,
        preferredWidthPx: Int,
        previewPx: Int,
        spacingPx: Int,
        isInspection: Boolean,
        animationsDisabled: Boolean = isInspection,
    ) : this(
        preset = preset,
        metrics = CarouselMetricSpec(preferredWidthPx, previewPx, spacingPx),
        isInspection = isInspection,
        animationsDisabled = animationsDisabled,
        options = ParchmentCarouselOptions.Default,
    )

    val preferredWidthPx: Int
        get() = metrics.preferredWidthPx

    val previewPx: Int
        get() = metrics.previewPx

    val spacingPx: Int
        get() = metrics.spacingPx

    val orientation: Orientation
        get() = options.orientation

    val circular: Boolean
        get() = options.circular

    fun matchesLayout(other: CarouselLayoutConfig): Boolean =
        preset == other.preset &&
            preferredWidthPx == other.preferredWidthPx &&
            previewPx == other.previewPx &&
            spacingPx == other.spacingPx &&
            isInspection == other.isInspection &&
            options == other.options
}

internal class CarouselSurfaceCache {
    private var cached: CarouselSurface? = null
    private var cachedWidth: Int = -1
    private var cachedSpacingPx: Int = -1
    private var cachedPreferredWidthPx: Int = -1
    private var cachedPreviewPx: Int = -1
    private var cachedPreset: MaskedCarouselView.Preset? = null
    private var cachedCircular: Boolean = false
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
        val spec =
            CarouselSurfaceSpec(
                viewportExtentPx = widthPx,
                spacingPx = config.spacingPx,
                preferredCardExtentPx = config.preferredWidthPx,
                previewPx = config.previewPx,
                preset = config.preset,
                circular = config.circular,
            )
        val built = CarouselSurface(spec, itemCount)
        cached = built
        cachedWidth = widthPx
        cachedSpacingPx = config.spacingPx
        cachedPreferredWidthPx = config.preferredWidthPx
        cachedPreviewPx = config.previewPx
        cachedPreset = config.preset
        cachedCircular = config.circular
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
        val shapeMatches =
            cachedPreset == config.preset &&
                cachedCircular == config.circular &&
                cachedItemCount == itemCount
        return dimensionsMatch && cardSpecMatches && shapeMatches
    }

    fun needsFocalAlignment(
        info: ParchmentLayoutInfo,
        index: Int,
        fullExtentPx: Int,
    ): Boolean {
        val item = if (fullExtentPx > 0) info.findVisibleItem(index) else null
        return when {
            fullExtentPx <= 0 -> false
            item == null -> true
            else -> {
                val vertical = info.orientation == Orientation.Vertical
                val start = if (vertical) item.offset.y else item.offset.x
                val extent = if (vertical) item.size.height else item.size.width
                val viewport = if (vertical) info.viewportSize.height else info.viewportSize.width
                val exposed =
                    if (viewport > 0) (minOf(start + extent, viewport) - maxOf(start, 0)).coerceAtLeast(0) else extent
                exposed < fullExtentPx
            }
        }
    }

    fun resolveCircularFocalScroll(
        surface: CarouselSurface,
        index: Int,
        currentOffset: Long,
        preferredForward: Boolean?,
    ): Long {
        val period = surface.periodLength
        val valid = preferredForward != null && period > 0L && surface.itemCount > 0
        val candidate =
            if (valid) {
                val targetInPeriod = Math.floorMod(index, surface.itemCount).toLong() * surface.step.toLong()
                val base = Math.floorDiv(currentOffset, period) * period + targetInPeriod
                when {
                    preferredForward && base < currentOffset -> base + period
                    !preferredForward && base > currentOffset -> base - period
                    else -> base
                }
            } else {
                -1L
            }
        return if (valid && candidate in 0L..surface.maxScroll) {
            candidate
        } else {
            surface.nearestFocalScroll(index, currentOffset)
        }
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
    private val options: ParchmentCarouselOptions = ParchmentCarouselOptions.Default,
    private val infoStore: CarouselItemInfoStore = CarouselItemInfoStore(),
    private val pinnedItems: LazyLayoutPinnedItemList? = null,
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
        val pinned = pinnedItems
        if (pinned != null) {
            LazyLayoutPinnableItem(key, index, pinned) {
                MaskedCardHost(index, key)
            }
        } else {
            MaskedCardHost(index, key)
        }
    }

    @Composable
    private fun MaskedCardHost(
        index: Int,
        key: Any,
    ) {
        val longKey = key as? Long ?: delegate.idAt(index)
        val infoState = infoStore.stateFor(longKey)
        val zIndexForwarder = remember(longKey) { CarouselZIndexForwarder() }
        Layout(
            content = {
                CompositionLocalProvider(LocalParchmentCarouselItemInfo provides infoState) {
                    delegate.Item(index, key)
                }
            },
            modifier =
                Modifier
                    .then(CarouselZIndexForwarderElement(zIndexForwarder, index, infoStore))
                    .clip(maskShape)
                    .focusGroup(),
        ) { measurables, bounds ->
            measureMaskedCard(index, measurables, bounds, zIndexForwarder)
        }
    }

    private fun MeasureScope.measureMaskedCard(
        index: Int,
        measurables: List<Measurable>,
        bounds: Constraints,
        zIndexForwarder: CarouselZIndexForwarder,
    ): MeasureResult {
        val vertical = options.orientation == Orientation.Vertical
        val shown = if (vertical) bounds.minHeight else bounds.minWidth
        val full = if (vertical) bounds.maxHeight else bounds.maxWidth
        val childConstraints =
            if (vertical) {
                Constraints.fixed(bounds.maxWidth, full)
            } else {
                Constraints.fixed(full, bounds.maxHeight)
            }
        recordChildParentData(index, measurables, zIndexForwarder)
        val shift = computeCarouselContentShiftPx(full, shown, options.itemMaskParallaxFactor)
        return when (measurables.size) {
            0 -> {
                val width = if (vertical) bounds.maxWidth else shown
                val height = if (vertical) shown else bounds.maxHeight
                layout(width, height) {}
            }
            1 -> placeSingleCard(measurables[0].measure(childConstraints), shown, shift)
            else -> placeMultiCard(measurables, childConstraints, shown, shift)
        }
    }

    private fun MeasureScope.placeSingleCard(
        artwork: Placeable,
        shown: Int,
        shift: Int,
    ): MeasureResult {
        val vertical = options.orientation == Orientation.Vertical
        val width = if (vertical) artwork.width else shown
        val height = if (vertical) shown else artwork.height
        return layout(width, height) {
            if (vertical) artwork.place(0, shift) else artwork.placeRelative(shift, 0)
        }
    }

    private fun MeasureScope.placeMultiCard(
        measurables: List<Measurable>,
        childConstraints: Constraints,
        shown: Int,
        shift: Int,
    ): MeasureResult {
        val vertical = options.orientation == Orientation.Vertical
        val placeables = ArrayList<Placeable>(measurables.size)
        var maxCross = 0
        for (i in measurables.indices) {
            val child = measurables[i].measure(childConstraints)
            placeables.add(child)
            val cross = if (vertical) child.width else child.height
            if (cross > maxCross) maxCross = cross
        }
        val width = if (vertical) maxCross else shown
        val height = if (vertical) shown else maxCross
        return layout(width, height) {
            for (child in placeables) {
                if (vertical) child.place(0, shift) else child.placeRelative(shift, 0)
            }
        }
    }

    private fun recordChildParentData(
        index: Int,
        measurables: List<Measurable>,
        zIndexForwarder: CarouselZIndexForwarder,
    ) {
        var foundSpec: ParchmentItemAnimationSpec? = null
        var foundZProvider: ParchmentZIndexProvider? = null
        for (i in measurables.indices) {
            val data = measurables[i].parentData
            if (foundSpec == null) {
                foundSpec = extractItemAnimationSpec(data)
            }
            if (foundZProvider == null) {
                foundZProvider = extractZIndexProvider(data)
            }
        }
        zIndexForwarder.delegate = foundZProvider
        if (foundSpec != null || itemAnimationSpecs.containsKey(index)) {
            itemAnimationSpecs[index] = foundSpec
        }
    }
}

internal class CarouselZIndexForwarder : ParchmentZIndexProvider {
    @JvmField var delegate: ParchmentZIndexProvider? = null

    override fun resolveZIndex(): Float = delegate?.resolveZIndex() ?: 0f
}

private class CarouselZIndexForwarderElement(
    private val forwarder: CarouselZIndexForwarder,
    private val index: Int,
    private val infoStore: CarouselItemInfoStore,
) : ModifierNodeElement<CarouselZIndexForwarderNode>() {
    override fun create(): CarouselZIndexForwarderNode = CarouselZIndexForwarderNode(forwarder, index, infoStore)

    override fun update(node: CarouselZIndexForwarderNode) {
        node.forwarder = forwarder
        node.index = index
        node.infoStore = infoStore
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "carouselZIndexForwarder"
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is CarouselZIndexForwarderElement &&
            forwarder == other.forwarder &&
            index == other.index &&
            infoStore === other.infoStore
    }

    override fun hashCode(): Int {
        var result = forwarder.hashCode()
        result = HASH_MULTIPLIER * result + index
        return HASH_MULTIPLIER * result + infoStore.hashCode()
    }
}

private class CarouselZIndexForwarderNode(
    @JvmField var forwarder: CarouselZIndexForwarder,
    @JvmField var index: Int,
    @JvmField var infoStore: CarouselItemInfoStore,
) : Modifier.Node(),
    ParentDataModifierNode,
    FocusEventModifierNode {
    private var wasFocused: Boolean = false

    override fun Density.modifyParentData(parentData: Any?): Any =
        chainZIndexParentData(
            parentData = parentData,
            provider = forwarder,
        )

    override fun onFocusEvent(focusState: FocusState) {
        val focused = focusState.isFocused || focusState.hasFocus
        if (focused && !wasFocused) {
            infoStore.focusController?.onCardFocused(index)
        }
        wasFocused = focused
    }

    override fun onDetach() {
        wasFocused = false
    }
}

internal class CarouselLayoutController(
    state: ParchmentState,
    private val providerState: State<MaskedCarouselItemProvider>,
    private val controllerScope: CoroutineScope,
    graphicsContext: GraphicsContext?,
    private val infoStore: CarouselItemInfoStore = CarouselItemInfoStore(),
) : BaseParchmentLayoutController(state, controllerScope, graphicsContext) {
    private val surfaceCache: CarouselSurfaceCache = CarouselSurfaceCache()
    private var config: CarouselLayoutConfig? = null
    private var circularInitialized: Boolean = false
    private var lastProvider: MaskedCarouselItemProvider? = null
    private var focusAlignJob: Job? = null

    init {
        infoStore.focusController = this
    }

    val currentProvider: MaskedCarouselItemProvider
        get() = providerState.value

    override val activeItemProvider: LazyLayoutItemProvider
        get() = currentProvider

    val currentSurface: CarouselSurface?
        get() = surfaceCache.current

    override val orientation: Orientation
        get() = config?.orientation ?: Orientation.Horizontal

    override val reverseLayout: Boolean
        get() = false

    override val lineCount: Int
        get() = currentProvider.itemCount

    override val breadthUnits: Int
        get() = 1

    override val isCircular: Boolean
        get() = surfaceCache.current?.isCircular ?: false

    override val circularPeriod: Long
        get() = surfaceCache.current?.periodLength ?: 0L

    fun sync(nextConfig: CarouselLayoutConfig) {
        val prevConfig = config
        if (prevConfig?.circular != nextConfig.circular) {
            circularInitialized = false
            wrapTracker.clear()
        }
        config = nextConfig
        if (prevConfig != null && !prevConfig.matchesLayout(nextConfig)) {
            layoutConfigVersion++
        }
    }

    override fun dispose() {
        focusAlignJob?.cancel()
        focusAlignJob = null
        super.dispose()
        infoStore.clear()
    }

    internal fun onCardFocused(index: Int) {
        val currentConfig = config
        val surface = currentSurface
        val eligible =
            currentConfig != null &&
                surface != null &&
                currentConfig.options.focusToFocus &&
                surface.fullWidth > 0 &&
                surface.itemCount > 1 &&
                index in 0 until surface.itemCount
        val target =
            if (eligible && surfaceCache.needsFocalAlignment(state.layoutInfo, index, surface.fullWidth)) {
                scrollOffsetForItem(index, 0)
            } else {
                null
            }
        if (target != null && target != state.scrollOffsetPixels) {
            focusAlignJob?.cancel()
            focusAlignJob = controllerScope.launch { state.animateScrollToItem(index) }
        } else if (eligible && focusAlignJob?.isActive == true) {
            focusAlignJob?.cancel()
        }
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
            val base =
                if (current.isCircular) {
                    val clearDist = (current.step / 2).coerceAtLeast(1).toLong()
                    val preferred = wrapTracker.preferredForwardFor(bounded, state.scrollEngine.offset, clearDist)
                    surfaceCache.resolveCircularFocalScroll(current, bounded, state.scrollEngine.offset, preferred)
                } else {
                    current.focalScroll(bounded)
                }
            (base + edgeFromPadding.toLong()).coerceIn(0L, current.maxScroll)
        }
    }

    override fun canScrollToIndex(position: Int): Boolean = super.canScrollToIndex(position) && currentSurface != null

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
        maxSteps: Int,
        block: (hasMoreContent: Boolean) -> T?,
    ): T? {
        val count = currentProvider.itemCount
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || count <= 0) return null
        val baseIndex = if (forward) visible.last().index else visible.first().index
        return searchLinearBeyondBounds(forward, maxSteps, baseIndex, isCircular && count > 1, block)
    }

    override fun LazyLayoutMeasureScope.measure(constraints: Constraints): MeasureResult {
        check(layoutConfigVersion >= 0)
        val currentConfig = checkNotNull(config)
        val provider = currentProvider
        val viewportSize = resolveViewportSize(constraints, currentConfig.isInspection)
        val vertical = currentConfig.orientation == Orientation.Vertical
        val mainExtent = if (vertical) viewportSize.height else viewportSize.width
        val crossExtent = if (vertical) viewportSize.width else viewportSize.height
        measuredViewportExtent = if (crossExtent > 0) mainExtent else 0
        val previousSurface = surfaceCache.current
        val geometry = surfaceCache.resolve(mainExtent, currentConfig, provider.itemCount)
        val reusable = geometry === previousSurface
        state.scrollEngine.updateBounds(if (crossExtent > 0) geometry.maxScroll else 0L)
        if (!geometry.isCircular) {
            circularInitialized = false
            restoreCarouselScrollOffset(state, provider, geometry, reusable)
        } else if (!circularInitialized) {
            restoreCarouselScrollOffset(state, provider, geometry, reusable = false)
            if (state.scrollOffsetPixels == 0L) {
                state.scrollEngine.setOffsetSilently(geometry.centerScrollOffset)
            }
            circularInitialized = true
        } else {
            restoreCarouselScrollOffset(state, provider, geometry, reusable)
        }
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
                infoStore = infoStore,
                viewportSize = viewportSize,
                flags = CarouselPassFlags(layoutDirection == LayoutDirection.Rtl, pureScroll),
            )
        pass.measureVisibleCards(this, offset, extraFocusIndex, wrapTracker)
        val pinned = collectPinnedIndices(state, this@CarouselLayoutController)
        pass.measureFocusTarget(this, extraFocusIndex, extraFocusForward)
        pass.measurePinnedCards(this, pinned, offset, wrapTracker)
        pass.prepareAnimator(animator, offset, scrollDelta)
        pass.publishAndPrefetch(state, prefetcher, offset)

        return layout(viewportSize.width, viewportSize.height) {
            placeAnimatedItems(pass.placed, animator)
            for ((extra, extraOffset) in pass.extraPlaced) {
                extra.place(extraOffset)
            }
        }
    }
}

private class CarouselPassFlags(
    @JvmField val rtl: Boolean,
    @JvmField val pureScroll: Boolean,
)

private class CarouselMeasurePass(
    @JvmField val config: CarouselLayoutConfig,
    @JvmField val geometry: CarouselSurface,
    @JvmField val provider: MaskedCarouselItemProvider,
    @JvmField val infoStore: CarouselItemInfoStore,
    val viewportSize: IntSize,
    @JvmField val flags: CarouselPassFlags,
) {
    @JvmField val vertical: Boolean = config.orientation == Orientation.Vertical

    @JvmField val mainExtent: Int = if (vertical) viewportSize.height else viewportSize.width

    @JvmField val crossExtent: Int = if (vertical) viewportSize.width else viewportSize.height

    @JvmField val fullExtent: Int = geometry.fullWidth.coerceAtLeast(1)

    @JvmField val placed: MutableList<MeasuredTilePlacement> = ArrayList()

    @JvmField val extraPlaced: MutableList<Pair<Placeable, IntOffset>> = ArrayList()

    @JvmField val infos: MutableList<ParchmentItemInfo> = ArrayList()

    @JvmField val inputs: MutableList<VisibleItemAnimationInput> = ArrayList()
    private val measuredIndices: HashSet<Int> = HashSet()
    private val activeKeys: MutableLongSet = MutableLongSet()

    fun measureVisibleCards(
        scope: LazyLayoutMeasureScope,
        offset: Long,
        extraFocusIndex: Int,
        wrapTracker: CircularFocusWrapTracker,
    ) {
        if (crossExtent <= 0 || provider.itemCount <= 0) return
        val firstSlot = geometry.firstSlot(offset)
        val endSlot = geometry.endExclusiveSlot(offset)
        val clearDist = (geometry.step / 2).coerceAtLeast(1).toLong()
        var slot = firstSlot
        while (slot < endSlot) {
            val packed = geometry.slotBounds(slot, offset)
            val start = unpackSlotStart(packed)
            val exposed = unpackSlotEnd(packed) - start
            val dataIndex = Math.floorMod(slot, provider.itemCount.toLong()).toInt()
            val preferredDir =
                if (geometry.isCircular && exposed > 0) {
                    wrapTracker.preferredForwardFor(dataIndex, offset, clearDist)
                } else {
                    null
                }
            val deferForCircularFocus =
                geometry.isCircular &&
                    exposed > 0 &&
                    (extraFocusIndex == dataIndex || isOppositeCircularSlot(preferredDir, start, exposed))
            if (!deferForCircularFocus) {
                measureCardSlot(scope, dataIndex, start, exposed)
            }
            slot++
        }
        infoStore.pruneOutside(activeKeys)
    }

    private fun isOppositeCircularSlot(
        preferredForward: Boolean?,
        start: Int,
        exposed: Int,
    ): Boolean {
        val preferred = preferredForward ?: return false
        val center = start + exposed / 2
        val halfViewport = mainExtent / 2
        return if (preferred) center < halfViewport else center > halfViewport
    }

    private fun measureCardSlot(
        scope: LazyLayoutMeasureScope,
        index: Int,
        start: Int,
        exposed: Int,
    ) {
        if (exposed <= 0 || !measuredIndices.add(index)) return
        val key = provider.idAt(index)
        val visibleExposed = (minOf(start + exposed, mainExtent) - maxOf(start, 0)).coerceAtLeast(0)
        infoStore.update(key, visibleExposed, fullExtent)
        activeKeys += key
        val cardBounds = buildCardConstraints(exposed)
        val measurables = scope.compose(index)
        if (measurables.isEmpty()) return
        val itemOffset =
            if (vertical) {
                IntOffset(0, start)
            } else {
                val physicalX = if (flags.rtl) viewportSize.width - start - exposed else start
                IntOffset(physicalX, 0)
            }
        val itemSize = if (vertical) IntSize(viewportSize.width, exposed) else IntSize(exposed, viewportSize.height)
        val primary = measurables[0].measure(cardBounds)
        placed.add(MeasuredTilePlacement(key, primary, itemOffset))
        for (i in 1 until measurables.size) {
            extraPlaced.add(measurables[i].measure(cardBounds) to itemOffset)
        }
        val rawSpec = extractItemAnimationSpec(primary.parentData) ?: provider.animationSpecAt(index)
        val effectiveSpec =
            if (flags.pureScroll && rawSpec != null) {
                ParchmentItemAnimationSpec(rawSpec.fadeInSpec, null, rawSpec.fadeOutSpec)
            } else {
                rawSpec
            }
        infos.add(ParchmentItemInfo(index, key, itemOffset, itemSize))
        inputs.add(VisibleItemAnimationInput(key, itemOffset, itemSize, effectiveSpec))
    }

    private fun buildCardConstraints(exposed: Int): Constraints {
        val clamped = exposed.coerceIn(0, fullExtent)
        return if (vertical) {
            Constraints(crossExtent, crossExtent, clamped, fullExtent)
        } else {
            Constraints(clamped, fullExtent, crossExtent, crossExtent)
        }
    }

    fun measureFocusTarget(
        scope: LazyLayoutMeasureScope,
        extraFocusIndex: Int,
        extraFocusForward: Boolean,
    ) {
        val eligible =
            extraFocusIndex in 0 until provider.itemCount &&
                extraFocusIndex !in measuredIndices &&
                crossExtent > 0
        if (!eligible) return
        measuredIndices.add(extraFocusIndex)
        val firstVisible = infos.firstOrNull()?.index
        val lastVisible = infos.lastOrNull()?.index
        val isLeading =
            when {
                geometry.isCircular -> !extraFocusForward
                firstVisible != null && extraFocusIndex < firstVisible -> true
                lastVisible != null && extraFocusIndex > lastVisible -> false
                else -> !extraFocusForward
            }
        val mainStart = if (isLeading) -fullExtent else mainExtent
        placeOffscreenCard(scope, extraFocusIndex, mainStart)
    }

    fun measurePinnedCards(
        scope: LazyLayoutMeasureScope,
        pinnedIndices: IntArray,
        offset: Long,
        wrapTracker: CircularFocusWrapTracker,
    ) {
        if (pinnedIndices.isEmpty() || crossExtent <= 0) return
        val clearDist = (geometry.step / 2).coerceAtLeast(1).toLong()
        val period = geometry.periodLength
        val wrappedOffset = if (geometry.isCircular && period > 0L) wrapCircularPosition(offset, period) else 0L
        for (i in pinnedIndices.indices) {
            val idx = pinnedIndices[i]
            if (idx !in 0 until provider.itemCount || !measuredIndices.add(idx)) continue
            val mainStart =
                if (geometry.isCircular && period > 0L) {
                    val preferred = wrapTracker.preferredForwardFor(idx, offset, clearDist)
                    wrapTracker.resolvePinnedMainCoord(
                        period = period,
                        deltaInPeriod = idx.toLong() * geometry.step.toLong() - wrappedOffset,
                        itemMainExtent = fullExtent,
                        viewportMain = mainExtent,
                        preferredForward = preferred,
                    )
                } else {
                    val delta = geometry.focalScroll(idx) - offset
                    val raw = if (delta < 0L) minOf(delta, -fullExtent.toLong()) else maxOf(delta, mainExtent.toLong())
                    raw.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
                }
            placeOffscreenCard(scope, idx, mainStart)
        }
    }

    private fun placeOffscreenCard(
        scope: LazyLayoutMeasureScope,
        index: Int,
        mainStart: Int,
    ) {
        val focusConstraints =
            if (vertical) {
                Constraints.fixed(crossExtent, fullExtent)
            } else {
                Constraints.fixed(fullExtent, crossExtent)
            }
        val measurables = scope.compose(index)
        val cardOffset =
            if (vertical) {
                IntOffset(0, mainStart)
            } else {
                val physicalX = if (flags.rtl) viewportSize.width - mainStart - fullExtent else mainStart
                IntOffset(physicalX, 0)
            }
        for (i in measurables.indices) {
            extraPlaced.add(measurables[i].measure(focusConstraints) to cardOffset)
        }
    }

    fun prepareAnimator(
        animator: ParchmentItemAnimator,
        offset: Long,
        scrollDelta: Long,
    ) {
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val scrollShift =
            if (vertical) {
                IntOffset(0, -clampedDelta)
            } else {
                IntOffset(if (flags.rtl) clampedDelta else -clampedDelta, 0)
            }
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
        val firstFocal = first?.let { focalFor(it.index, offset) } ?: offset
        val firstOffset = if (first != null) (offset - firstFocal).toInt().coerceAtLeast(0) else 0
        val anchor =
            resolveCarouselAnchorItem(infos, vertical, mainExtent)?.let { item ->
                ParchmentAnchor(item.key, item.index, (focalFor(item.index, offset) - offset).toInt())
            }
        val info =
            ParchmentLayoutInfo(
                infos,
                offset,
                offset + mainExtent.toLong(),
                provider.itemCount,
                viewportSize,
                ParchmentAxisConfig(config.orientation),
            )
        state.applyMeasureResult(info, first?.index ?: 0, firstOffset, anchor)

        val prefetchAllowed = !config.isInspection && !geometry.isCircular
        val hasVisibleContent = infos.isNotEmpty() && crossExtent > 0
        if (prefetchAllowed && hasVisibleContent) {
            val window =
                PrefetchWindow(
                    scrollDelta = state.scrollEngine.lastConsumedPixels,
                    firstVisible = infos.first().index,
                    lastVisible = infos.last().index,
                    itemCount = provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { idx ->
                val rawExposed = geometry.end(idx, offset) - geometry.start(idx, offset)
                val minMain = if (rawExposed > 0) rawExposed.coerceAtMost(fullExtent) else fullExtent
                buildCardConstraints(minMain)
            }
        } else if (infos.isEmpty() || geometry.isCircular) {
            prefetcher.cancelAll()
        }
    }

    private fun focalFor(
        index: Int,
        offset: Long,
    ): Long = if (geometry.isCircular) geometry.nearestFocalScroll(index, offset) else geometry.focalScroll(index)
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

private fun resolveCarouselAnchorItem(
    infos: List<ParchmentItemInfo>,
    vertical: Boolean,
    viewportExtent: Int,
): ParchmentItemInfo? {
    if (infos.isEmpty()) return null
    var best = infos[0]
    var bestExtent = -1
    for (i in infos.indices) {
        val candidate = infos[i]
        val start = if (vertical) candidate.offset.y else candidate.offset.x
        val rawExtent = if (vertical) candidate.size.height else candidate.size.width
        val extent =
            if (viewportExtent > 0) {
                (minOf(start + rawExtent, viewportExtent) - maxOf(start, 0)).coerceAtLeast(0)
            } else {
                rawExtent
            }
        if (extent > bestExtent) {
            best = candidate
            bestExtent = extent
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
    val projectedScroll = (currentScrollOffset.toDouble() + projectedDelta).coerceIn(0.0, maxScroll.toDouble())
    val lowerScroll: Long
    val upperScroll: Long
    if (surface.isCircular) {
        val maxSlot = maxScroll / step
        val lowerSlot = (projectedScroll.toLong() / step).coerceIn(0L, maxSlot)
        val upperSlot = minOf(maxSlot, lowerSlot + 1L)
        lowerScroll = lowerSlot * step
        upperScroll = upperSlot * step
    } else {
        val maxFocalIndex = ((maxScroll + step - 1L) / step).toInt().coerceAtMost(surface.itemCount - 1)
        val lowerIndex = (projectedScroll.toLong() / step).toInt().coerceIn(0, maxFocalIndex)
        val upperIndex = minOf(maxFocalIndex, lowerIndex + 1)
        lowerScroll = surface.focalScroll(lowerIndex)
        upperScroll = surface.focalScroll(upperIndex)
    }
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
