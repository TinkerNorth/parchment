// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.AnimationFrameContext
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.focus.FocusNav

internal class PagerLayoutController private constructor(
    state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
    private val animatorScope: CoroutineScope,
    private val ownsScope: Boolean,
    graphicsContext: GraphicsContext?,
) : BaseParchmentLayoutController(state, animatorScope, graphicsContext) {
    constructor(
        state: ParchmentState,
        providerState: State<PatternItemProvider>,
        scope: CoroutineScope? = null,
        graphicsContext: GraphicsContext? = null,
    ) : this(
        state = state,
        providerState = providerState,
        animatorScope = scope ?: PagerWindowCore.createDefaultAnimatorScope(),
        ownsScope = scope == null,
        graphicsContext = graphicsContext,
    )

    private var config: PagerLayoutConfig =
        PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(0.dp), false)
    private var hasSynced: Boolean = false
    private var animationsDisabled: Boolean = false
    private var circularInitialized: Boolean = false
    private var hasMeasuredGeometry: Boolean = false
    private var lastStridePx: Int = 1
    private var lastItemCount: Int = -1
    private var lastMeasureCommandGeneration: Int = 0

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val activeItemProvider: LazyLayoutItemProvider
        get() = currentProvider

    override val activeSnapshot: ParchmentSnapshot
        get() = currentProvider

    override val orientation: Orientation
        get() = config.orientation

    override val reverseLayout: Boolean
        get() = config.reverseLayout

    override val lineCount: Int
        get() = currentProvider.itemCount

    override val breadthUnits: Int
        get() = 1

    override val isCircular: Boolean
        get() = config.circular && currentProvider.itemCount > 1

    override val circularPeriod: Long
        get() =
            if (isCircular && hasMeasuredGeometry) {
                currentProvider.itemCount.toLong() * lastStridePx.toLong()
            } else {
                0L
            }

    fun sync(
        next: PagerLayoutConfig,
        disableAnimations: Boolean = next.isInspection,
    ) {
        val prevConfig = config
        val previouslySynced = hasSynced
        if (prevConfig.circular != next.circular) {
            circularInitialized = false
            wrapTracker.clear()
        }
        config = next
        hasSynced = true
        animationsDisabled = disableAnimations
        if (previouslySynced && !prevConfig.matchesLayout(next)) {
            layoutConfigVersion++
        }
    }

    override fun dispose() {
        super.dispose()
        if (ownsScope) animatorScope.cancel()
    }

    override fun canScrollToIndex(position: Int): Boolean = true

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        if (!hasMeasuredGeometry) return null
        val count = currentProvider.itemCount
        val stride = lastStridePx.toLong().coerceAtLeast(1L)
        return when {
            count <= 0 || index !in 0 until count -> null
            config.circular && count > 1 -> {
                val period = count.toLong() * stride
                val targetInPeriod = index.toLong() * stride + edgeFromPadding.toLong()
                CircularVirtualSpace.nearestCircularOffset(
                    state.scrollEngine.offset,
                    period,
                    targetInPeriod,
                    state.scrollEngine.maximum,
                )
            }
            else -> (index.toLong() * stride + edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        }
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
        val provider = currentProvider
        val count = provider.itemCount
        val vertical = config.orientation == Orientation.Vertical
        val axisMask =
            (if (vertical) PagerWindowCore.AXIS_VERTICAL else 0) or
                (if (layoutDirection == LayoutDirection.Rtl) PagerWindowCore.AXIS_RTL else 0) or
                (if (config.reverseLayout) PagerWindowCore.AXIS_REVERSE else 0)
        val viewportSize = resolvePagerViewportSize(constraints)
        val padding =
            LayoutPlacementCore.resolveContentPadding(
                this,
                config.contentPadding,
                config.orientation,
                layoutDirection,
                config.reverseLayout,
            )
        measuredViewportExtent = if (vertical) viewportSize.height else viewportSize.width
        val disableAnims = PagerWindowCore.isAnimationsDisabled(animatorScope, animationsDisabled, config.isInspection)
        if (count == 0) {
            resetEmptyPager(viewportSize, padding, disableAnims)
            return layout(viewportSize.width, viewportSize.height) {}
        }
        val viewportSpec = buildViewportSpec(viewportSize, padding, vertical, count)
        val pinned = FocusNav.collectPinnedIndices(state, this@PagerLayoutController)
        val frame =
            PagerMeasureFrame(
                provider = provider,
                viewport = viewportSpec,
                padding = padding,
                currentOffset = state.scrollEngine.offset,
                effectiveCircular = config.circular && count > 1,
                focus = PagerFocusRequest(extraFocusIndex, extraFocusForward, pinned, wrapTracker),
            )
        val measured = PagerWindowCore.measurePass(this, config, frame, overscanPx = state.candidateOverscanPx)
        val batch = PagerWindowCore.collectPlacements(measured, viewportSize, axisMask)
        prepareAndPublishFrame(frame, measured, batch, axisMask, disableAnims)
        return layout(viewportSize.width, viewportSize.height) {
            LayoutPlacementCore.placeAnimatedItems(this, batch.placedVisible, animator)
            for ((extra, offset) in batch.extraPlaced) {
                extra.place(offset)
            }
        }
    }

    private fun LazyLayoutMeasureScope.resolvePagerViewportSize(constraints: Constraints): IntSize {
        val previewPx =
            PagerWindowCore.DEFAULT_PREVIEW_VIEWPORT_DP.dp
                .roundToPx()
                .coerceAtLeast(1)
        val width =
            PagerWindowCore.resolveAxisExtent(
                constraints.hasBoundedWidth,
                constraints.maxWidth,
                previewPx,
                config.isInspection,
            )
        val height =
            PagerWindowCore.resolveAxisExtent(
                constraints.hasBoundedHeight,
                constraints.maxHeight,
                previewPx,
                config.isInspection,
            )
        return IntSize(width, height)
    }

    private fun resetEmptyPager(
        viewportSize: IntSize,
        padding: ResolvedContentPadding,
        disableAnims: Boolean,
    ) {
        hasMeasuredGeometry = false
        lastItemCount = 0
        lastScrollOffset = null
        circularInitialized = false
        wrapTracker.clear()
        prefetcher.cancelAll()
        animator.prepareFrame(emptyList(), AnimationFrameContext(0L, IntOffset.Zero, disableAnims) { false })
        PagerWindowCore.publishEmptyInfo(state, config, viewportSize, padding)
    }

    private fun buildViewportSpec(
        viewportSize: IntSize,
        padding: ResolvedContentPadding,
        vertical: Boolean,
        count: Int,
    ): PagerViewportSpec {
        val viewportMain = if (vertical) viewportSize.height else viewportSize.width
        val viewportCross = if (vertical) viewportSize.width else viewportSize.height
        val pageMain = (viewportMain - padding.beforePx - padding.afterPx).coerceAtLeast(1)
        val pageCross = (viewportCross - padding.crossTotalPx).coerceAtLeast(1)
        val stride = (pageMain + config.spacingPx).coerceAtLeast(1)
        val geometryChanged = !hasMeasuredGeometry || stride != lastStridePx || count != lastItemCount
        lastStridePx = stride
        lastItemCount = count
        hasMeasuredGeometry = true
        val effectiveCircular = config.circular && count > 1
        val totalSlots = if (effectiveCircular) circularTotalSlots(count) else count.toLong()
        state.scrollEngine.updateBounds(((totalSlots - 1L) * stride.toLong()).coerceAtLeast(0L))
        val restore =
            PagerRestoreRequest(count, stride.toLong(), effectiveCircular, circularInitialized, geometryChanged)
        circularInitialized = effectiveCircular && restorePagerScrollOffset(state, currentProvider, restore)
        return PagerViewportSpec(viewportSize.width, viewportSize.height, viewportMain, pageMain, pageCross, stride)
    }

    private fun prepareAndPublishFrame(
        frame: PagerMeasureFrame,
        measured: List<MeasuredPage>,
        batch: PagerPlacementBatch,
        axisMask: Int,
        disableAnims: Boolean,
    ) {
        val jumpGeneration = state.scrollCommandGeneration + state.programmaticJumpGeneration
        val programmaticJump = jumpGeneration != lastMeasureCommandGeneration
        lastMeasureCommandGeneration = jumpGeneration
        val isInitialBind = lastScrollOffset == null || programmaticJump
        val scrollDelta = lastScrollOffset?.let { frame.currentOffset - it } ?: 0L
        lastScrollOffset = frame.currentOffset
        val shift = PagerWindowCore.resolveScrollShift(scrollDelta, axisMask)
        prepareAnimatorFrame(frame.provider, frame.currentOffset, shift, disableAnims, batch.animInputs)
        val isRtl = (axisMask and PagerWindowCore.AXIS_RTL) != 0
        PagerWindowCore.publishInfo(state, config, frame, measured, isRtl = isRtl)
        if (!config.isInspection && !frame.effectiveCircular && batch.firstVisibleIndex >= 0) {
            val childConstraints = pagerChildConstraints(config.orientation, frame.viewport)
            val window =
                PrefetchWindow(
                    scrollDelta = state.scrollEngine.lastConsumedPixels,
                    firstVisible = batch.firstVisibleIndex,
                    lastVisible = batch.lastVisibleIndex,
                    itemCount = frame.provider.itemCount,
                    initialBind = isInitialBind,
                )
            prefetcher.update(window, state.prefetchConfig) { childConstraints }
        } else if (frame.effectiveCircular || batch.firstVisibleIndex < 0) {
            prefetcher.cancelAll()
        }
    }
}
