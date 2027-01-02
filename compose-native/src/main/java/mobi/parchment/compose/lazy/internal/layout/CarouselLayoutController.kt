// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.collection.MutableLongSet
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemAnimationSpec
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.internal.core.AnimationFrameContext
import mobi.parchment.compose.lazy.internal.core.CarouselPageSource
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.ParchmentItemAnimator
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.core.SpatialScrollEngine
import mobi.parchment.compose.lazy.internal.focus.CircularFocusWrapTracker
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import mobi.parchment.engine.CarouselEngine

private val NO_CAROUSEL_PADDING = ResolvedContentPadding(0, 0, 0, 0)
private const val CAROUSEL_FLAG_RTL = 1
private const val CAROUSEL_FLAG_PURE_SCROLL = 2
private const val CAROUSEL_FLAG_INITIAL_BIND = 4

internal class CarouselLayoutConfig(
    @JvmField val preset: ParchmentCarouselPreset,
    @JvmField val preferredWidthPx: Int,
    @JvmField val previewPx: Int,
    @JvmField val spacingPx: Int,
    @JvmField val isInspection: Boolean,
    @JvmField val animationsDisabled: Boolean = isInspection,
) {
    @JvmField var options: ParchmentCarouselOptions = ParchmentCarouselOptions.Default

    fun withOptions(nextOptions: ParchmentCarouselOptions): CarouselLayoutConfig {
        options = nextOptions
        return this
    }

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

internal class CarouselEngineCache {
    private var cached: CarouselEngine? = null
    private var cachedWidth: Int = -1
    private var cachedSpacingPx: Int = -1
    private var cachedPreferredWidthPx: Int = -1
    private var cachedPreviewPx: Int = -1
    private var cachedPreset: ParchmentCarouselPreset? = null
    private var cachedCircular: Boolean = false
    private var cachedItemCount: Int = -1

    val current: CarouselEngine?
        get() = cached

    fun clear() {
        cached = null
    }

    fun resolve(
        widthPx: Int,
        config: CarouselLayoutConfig,
        itemCount: Int,
    ): CarouselEngine {
        val existing = cached
        if (existing != null && matches(widthPx, config, itemCount)) {
            return existing
        }
        val built =
            CarouselEngine.create(
                widthPx,
                config.spacingPx,
                config.preferredWidthPx,
                config.previewPx,
                config.preset.enginePreset,
                itemCount,
                config.circular,
            )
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
        engine: CarouselEngine,
        index: Int,
        currentOffset: Long,
        preferredForward: Boolean?,
    ): Long {
        val period = engine.periodLength()
        val count = engine.itemCount()
        val valid = preferredForward != null && period > 0L && count > 0
        val candidate =
            if (valid) {
                val targetInPeriod = Math.floorMod(index, count).toLong() * engine.step().toLong()
                val base = Math.floorDiv(currentOffset, period) * period + targetInPeriod
                when {
                    preferredForward && base < currentOffset -> base + period
                    !preferredForward && base > currentOffset -> base - period
                    else -> base
                }
            } else {
                -1L
            }
        return if (valid && candidate in 0L..engine.maxScroll()) {
            candidate
        } else {
            engine.nearestFocalScroll(index, currentOffset)
        }
    }
}

internal class CarouselLayoutController(
    state: ParchmentState,
    private val providerState: State<MaskedCarouselItemProvider>,
    private val controllerScope: CoroutineScope,
    graphicsContext: GraphicsContext?,
    private val infoStore: CarouselItemInfoStore = CarouselItemInfoStore(),
) : BaseParchmentLayoutController(state, controllerScope, graphicsContext),
    CarouselPageSource {
    private val engineCache: CarouselEngineCache = CarouselEngineCache()
    private var config: CarouselLayoutConfig? = null
    private var circularInitialized: Boolean = false
    private var lastProvider: MaskedCarouselItemProvider? = null
    private var focusAlignJob: Job? = null

    init {
        infoStore.focusController = this
    }

    val currentProvider: MaskedCarouselItemProvider
        get() = providerState.value

    override val pageInput = SpatialScrollEngine.PageInput(state)

    override val activeItemProvider: LazyLayoutItemProvider
        get() = currentProvider

    override val activeSnapshot: ParchmentSnapshot
        get() = currentProvider

    val currentEngine: CarouselEngine?
        get() = engineCache.current

    override val carouselStep: Int
        get() = engineCache.current?.step() ?: 0

    override val carouselItemCount: Int
        get() = engineCache.current?.itemCount() ?: 0

    override val carouselMaxScroll: Long
        get() = engineCache.current?.maxScroll() ?: 0L

    override val carouselIsCircular: Boolean
        get() = engineCache.current?.isCircular() ?: false

    override val orientation: Orientation
        get() = config?.orientation ?: Orientation.Horizontal

    override val reverseLayout: Boolean
        get() = false

    override val lineCount: Int
        get() = currentProvider.itemCount

    override val breadthUnits: Int
        get() = 1

    override val isCircular: Boolean
        get() = engineCache.current?.isCircular() ?: false

    override val circularPeriod: Long
        get() = engineCache.current?.periodLength() ?: 0L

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
        val engine = currentEngine
        val eligible =
            currentConfig != null &&
                engine != null &&
                currentConfig.options.focusToFocus &&
                engine.fullWidth() > 0 &&
                engine.itemCount() > 1 &&
                index in 0 until engine.itemCount()
        val target =
            if (eligible && engineCache.needsFocalAlignment(state.layoutInfo, index, engine.fullWidth())) {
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

    // Compose searches from the unmasked child bounds. During a glide those bounds can
    // enclose the next preview completely, so finish the interrupted glide before searching.
    fun finishFocusAlignment(
        index: Int,
        axis: Orientation,
    ) {
        val pending = focusAlignJob ?: return
        val enabled = axis == orientation && config?.options?.focusToFocus == true
        val owner = state.scrollEngine.animationOwner
        // Consecutive keys can arrive before a cancelled glide releases its mutation.
        val available = if (owner == null) !state.isScrollInProgress else owner === pending || owner.isCancelled
        if (!enabled || !pending.isActive || !available) return
        pending.cancel()
        focusAlignJob = null
        val target = scrollOffsetForItem(index, 0)
        if (target != null && target != state.scrollOffsetPixels) state.scrollEngine.jumpTo(target)
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        val current = engineCache.current ?: return null
        return if (current.itemCount() == 0) {
            0L
        } else {
            val bounded = index.coerceIn(0, current.itemCount() - 1)
            val base =
                if (current.isCircular()) {
                    val clearDist = (current.step() / 2).coerceAtLeast(1).toLong()
                    val preferred = wrapTracker.preferredForwardFor(bounded, state.scrollEngine.offset, clearDist)
                    engineCache.resolveCircularFocalScroll(current, bounded, state.scrollEngine.offset, preferred)
                } else {
                    current.focalScroll(bounded)
                }
            (base + edgeFromPadding.toLong()).coerceIn(0L, current.maxScroll())
        }
    }

    override fun canScrollToIndex(position: Int): Boolean = super.canScrollToIndex(position) && currentEngine != null

    fun nearestFocalDelta(
        projectedDelta: Double,
        velocity: Float,
    ): Double {
        val current = engineCache.current ?: return 0.0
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
        val viewportSize = LayoutPlacementCore.resolveViewportSize(this, constraints, currentConfig.isInspection)
        val vertical = currentConfig.orientation == Orientation.Vertical
        val mainExtent = if (vertical) viewportSize.height else viewportSize.width
        if (!prepareMeasure(provider, viewportSize, NO_CAROUSEL_PADDING, currentConfig.animationsDisabled)) {
            focusAlignJob?.cancel()
            focusAlignJob = null
            lastProvider = null
            if (provider.itemCount == 0) {
                engineCache.clear()
                circularInitialized = false
            }
            return layout(viewportSize.width, viewportSize.height) {}
        }
        val previousEngine = engineCache.current
        val geometry = engineCache.resolve(mainExtent, currentConfig, provider.itemCount)
        val reusable = geometry === previousEngine && (provider === lastProvider || state.canRetainOffset(provider))
        // Capture user movement before bounds and focal restoration move the scroll origin.
        val scrollDelta = lastScrollOffset?.let { state.scrollEngine.offset - it } ?: 0L
        state.scrollEngine.updateBounds(geometry.maxScroll())
        if (!geometry.isCircular()) {
            circularInitialized = false
            restoreCarouselScrollOffset(state, provider, geometry, reusable)
        } else if (!circularInitialized) {
            restoreCarouselScrollOffset(state, provider, geometry, reusable = false)
            if (state.scrollOffsetPixels == 0L) {
                state.scrollEngine.setOffsetSilently(geometry.centerScrollOffset())
            }
            circularInitialized = true
        } else {
            restoreCarouselScrollOffset(state, provider, geometry, reusable)
        }
        val motion = pageInput.apply()
        prefetcher.motion.onPageScroll(motion)
        return measureCarouselWindows(currentConfig, geometry, provider, viewportSize, scrollDelta + motion)
    }

    private fun LazyLayoutMeasureScope.measureCarouselWindows(
        currentConfig: CarouselLayoutConfig,
        geometry: CarouselEngine,
        provider: MaskedCarouselItemProvider,
        viewportSize: IntSize,
        scrollDelta: Long,
    ): MeasureResult {
        val offset = state.scrollEngine.offset
        val initialBind = lastScrollOffset == null
        val pureScroll = !initialBind && offset != lastScrollOffset && provider === lastProvider
        lastScrollOffset = offset
        lastProvider = provider

        val flagMask =
            (if (layoutDirection == LayoutDirection.Rtl) CAROUSEL_FLAG_RTL else 0) or
                (if (pureScroll) CAROUSEL_FLAG_PURE_SCROLL else 0) or
                (if (initialBind) CAROUSEL_FLAG_INITIAL_BIND else 0)
        val pass =
            CarouselMeasurePass(
                config = currentConfig,
                geometry = geometry,
                provider = provider,
                infoStore = infoStore,
                viewportSize = viewportSize,
                flagMask = flagMask,
            )
        pass.animations = animator.frame
        pass.measureVisibleCards(this, offset, extraFocusIndex, wrapTracker)
        val pinned = FocusNav.collectPinnedIndices(state, this@CarouselLayoutController)
        pass.measureFocusTarget(this, extraFocusIndex, extraFocusForward)
        pass.measurePinnedCards(this, pinned, offset, wrapTracker)
        pass.prepareAnimator(animator, scrollDelta)
        pass.publishAndPrefetch(state, prefetcher, offset)

        return layout(viewportSize.width, viewportSize.height) {
            LayoutPlacementCore.placeAnimatedItems(this, pass.placed, animator)
            for ((extra, extraOffset) in pass.extraPlaced) {
                extra.place(extraOffset)
            }
        }
    }
}

private fun ParchmentState.canRetainOffset(provider: MaskedCarouselItemProvider): Boolean {
    val saved = anchor
    return pendingJumpIndex >= 0 || saved == null || provider.idAt(saved.position) == saved.itemId
}

private class CarouselMeasurePass(
    @JvmField val config: CarouselLayoutConfig,
    @JvmField val geometry: CarouselEngine,
    @JvmField val provider: MaskedCarouselItemProvider,
    @JvmField val infoStore: CarouselItemInfoStore,
    val viewportSize: IntSize,
    @JvmField val flagMask: Int,
) {
    private val isRtl: Boolean
        get() = (flagMask and CAROUSEL_FLAG_RTL) != 0

    private val isPureScroll: Boolean
        get() = (flagMask and CAROUSEL_FLAG_PURE_SCROLL) != 0

    private val isInitialBind: Boolean
        get() = (flagMask and CAROUSEL_FLAG_INITIAL_BIND) != 0

    @JvmField val vertical: Boolean = config.orientation == Orientation.Vertical

    @JvmField val mainExtent: Int = if (vertical) viewportSize.height else viewportSize.width

    @JvmField val crossExtent: Int = if (vertical) viewportSize.width else viewportSize.height

    @JvmField val fullExtent: Int = geometry.fullWidth().coerceAtLeast(1)

    @JvmField val placed: MutableList<MeasuredTilePlacement> = ArrayList()

    @JvmField val extraPlaced: MutableList<Pair<Placeable, IntOffset>> = ArrayList()

    @JvmField val infos: MutableList<ParchmentItemInfo> = ArrayList()

    @JvmField var animations: AnimationFrameContext? = null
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
        val clearDist = (geometry.step() / 2).coerceAtLeast(1).toLong()
        var slot = firstSlot
        while (slot < endSlot) {
            val packed = geometry.slotBounds(slot, offset)
            val start = CarouselEngine.unpackSlotStart(packed)
            val exposed = CarouselEngine.unpackSlotEnd(packed) - start
            val dataIndex = Math.floorMod(slot, provider.itemCount.toLong()).toInt()
            val preferredDir =
                if (geometry.isCircular() && exposed > 0) {
                    wrapTracker.preferredForwardFor(dataIndex, offset, clearDist)
                } else {
                    null
                }
            val deferForCircularFocus =
                geometry.isCircular() &&
                    exposed > 0 &&
                    (extraFocusIndex == dataIndex || isOppositeCircularSlot(preferredDir, start, exposed))
            val ownsSlot = preferredDir != null || geometry.isPrimarySlotForPosition(slot, offset, firstSlot, endSlot)
            if (!deferForCircularFocus && ownsSlot) {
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
                val physicalX = if (isRtl) viewportSize.width - start - exposed else start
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
            if (isPureScroll && rawSpec != null) {
                ParchmentItemAnimationSpec(rawSpec.fadeInSpec, null, rawSpec.fadeOutSpec)
            } else {
                rawSpec
            }
        infos.add(ParchmentItemInfo(index, key, itemOffset, itemSize))
        animations?.record(key, itemOffset, itemSize, effectiveSpec)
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
                geometry.isCircular() -> !extraFocusForward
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
        val clearDist = (geometry.step() / 2).coerceAtLeast(1).toLong()
        val period = geometry.periodLength()
        val wrappedOffset =
            if (geometry.isCircular() && period > 0L) {
                CircularVirtualSpace.wrapCircularPosition(offset, period)
            } else {
                0L
            }
        for (i in pinnedIndices.indices) {
            val idx = pinnedIndices[i]
            if (idx !in 0 until provider.itemCount || !measuredIndices.add(idx)) continue
            val mainStart =
                if (geometry.isCircular() && period > 0L) {
                    val preferred = wrapTracker.preferredForwardFor(idx, offset, clearDist)
                    wrapTracker.resolvePinnedMainCoord(
                        period = period,
                        deltaInPeriod = idx.toLong() * geometry.step().toLong() - wrappedOffset,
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
                val physicalX = if (isRtl) viewportSize.width - mainStart - fullExtent else mainStart
                IntOffset(physicalX, 0)
            }
        for (i in measurables.indices) {
            extraPlaced.add(measurables[i].measure(focusConstraints) to cardOffset)
        }
    }

    fun prepareAnimator(
        animator: ParchmentItemAnimator,
        scrollDelta: Long,
    ) {
        val clampedDelta = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val scrollShift =
            if (vertical) {
                IntOffset(0, -clampedDelta)
            } else {
                IntOffset(if (isRtl) clampedDelta else -clampedDelta, 0)
            }
        val stride = if (config.preset == ParchmentCarouselPreset.FULL_SCREEN) geometry.step() else 0
        animator.frame.prepare(animator, scrollShift, stride)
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

        val prefetchAllowed = !config.isInspection && !geometry.isCircular()
        val hasVisibleContent = infos.isNotEmpty() && crossExtent > 0
        if (prefetchAllowed && hasVisibleContent) {
            val window =
                PrefetchWindow(
                    scrollDelta = prefetcher.motion.delta(state),
                    firstVisible = infos.first().index,
                    lastVisible = infos.last().index,
                    itemCount = provider.itemCount,
                    initialBind = isInitialBind,
                )
            prefetcher.update(window, state.prefetchConfig) { idx ->
                val rawExposed = geometry.end(idx, offset) - geometry.start(idx, offset)
                val minMain = if (rawExposed > 0) rawExposed.coerceAtMost(fullExtent) else fullExtent
                buildCardConstraints(minMain)
            }
        } else {
            prefetcher.cancelAll()
        }
    }

    private fun focalFor(
        index: Int,
        offset: Long,
    ): Long = if (geometry.isCircular()) geometry.nearestFocalScroll(index, offset) else geometry.focalScroll(index)
}
