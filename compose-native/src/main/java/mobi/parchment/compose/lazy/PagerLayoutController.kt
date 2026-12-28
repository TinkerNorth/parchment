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
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel

private const val DEFAULT_PREVIEW_VIEWPORT_DP = 360

internal class PagerLayoutController(
    private val state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
    scope: CoroutineScope? = null,
    graphicsContext: GraphicsContext? = null,
) : LazyLayoutMeasurePolicy,
    ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    private val ownedScope: CoroutineScope? =
        if (scope == null) createDefaultPagerAnimatorScope() else null
    private val animatorScope: CoroutineScope = scope ?: checkNotNull(ownedScope)

    val prefetcher: ParchmentPrefetcher = ParchmentPrefetcher()
    val animator: ParchmentItemAnimator = ParchmentItemAnimator(animatorScope, graphicsContext)

    private var config: PagerLayoutConfig =
        PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(0.dp), false)
    private var hasSynced: Boolean = false
    internal var layoutConfigVersion: Int by mutableIntStateOf(0)
        private set
    private var animationsDisabled: Boolean = false
    private var circularInitialized: Boolean = false
    private var hasMeasuredGeometry: Boolean = false
    private var lastStridePx: Int = 1
    private var lastItemCount: Int = -1
    private var lastScrollOffset: Long? = null
    private var lastViewportMain: Int by mutableIntStateOf(0)
    private var extraFocusIndex: Int = -1
    private var extraFocusForward: Boolean = true

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = config.orientation

    override val reverseLayout: Boolean
        get() = config.reverseLayout

    override val lineCount: Int
        get() = currentProvider.itemCount

    override val breadthUnits: Int
        get() = 1

    override val viewportExtent: Int
        get() = lastViewportMain

    override val itemCount: Int
        get() = currentProvider.itemCount

    override val scrollOffset: Long
        get() = state.scrollEngine.offset

    override val maxScrollOffset: Long
        get() = state.scrollEngine.maximum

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
        }
        config = next
        hasSynced = true
        animationsDisabled = disableAnimations
        if (previouslySynced && !prevConfig.matchesLayout(next)) {
            layoutConfigVersion++
        }
    }

    fun drawDisappearing(drawScope: ContentDrawScope) {
        animator.drawDisappearing(drawScope)
    }

    fun dispose() {
        prefetcher.cancelAll()
        animator.releaseAll()
        ownedScope?.cancel()
    }

    override fun indexForKey(key: Any): Int = currentProvider.getIndex(key)

    override fun scrollToIndex(position: Int): Boolean {
        val target = scrollOffsetForItem(position, 0) ?: return false
        state.scrollEngine.jumpTo(target)
        return true
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long? {
        if (!hasMeasuredGeometry) return null
        val bounds =
            PagerScrollBounds(
                itemCount = currentProvider.itemCount,
                stridePx = lastStridePx,
                circular = config.circular,
                currentScrollOffset = state.scrollEngine.offset,
                maxScrollOffset = state.scrollEngine.maximum,
            )
        return resolvePagerScrollOffsetForItem(index, edgeFromPadding, bounds)
    }

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T? {
        val host = state.scrollEngine.host
        val count = currentProvider.itemCount
        val visible = state.layoutInfo.visibleItemsInfo
        val rawTarget =
            when {
                visible.isEmpty() || count <= 0 -> -1
                forward -> visible.last().index + 1
                else -> visible.first().index - 1
            }
        val target =
            if (visible.isNotEmpty() && isCircular && count > 1) {
                circularDataIndex(rawTarget.toLong(), count)
            } else {
                rawTarget
            }
        if (host == null || target !in 0 until count) return null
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
        check(layoutConfigVersion >= 0)
        val provider = currentProvider
        val count = provider.itemCount
        val vertical = config.orientation == Orientation.Vertical
        val axis = PagerAxisFlags(vertical, layoutDirection == LayoutDirection.Rtl, config.reverseLayout)
        val previewPx = DEFAULT_PREVIEW_VIEWPORT_DP.dp.roundToPx().coerceAtLeast(1)
        val width =
            resolvePagerAxisExtent(constraints.hasBoundedWidth, constraints.maxWidth, previewPx, config.isInspection)
        val height =
            resolvePagerAxisExtent(constraints.hasBoundedHeight, constraints.maxHeight, previewPx, config.isInspection)
        val viewportSize = IntSize(width, height)
        val padding =
            resolveContentPadding(config.contentPadding, config.orientation, layoutDirection, config.reverseLayout)
        lastViewportMain = if (vertical) height else width
        val disableAnims = isPagerAnimationsDisabled(animatorScope, animationsDisabled, config.isInspection)
        if (count == 0) {
            hasMeasuredGeometry = false
            lastItemCount = 0
            lastScrollOffset = null
            circularInitialized = false
            prefetcher.cancelAll()
            animator.prepareFrame(emptyList(), AnimationFrameContext(0L, IntOffset.Zero, disableAnims) { false })
            publishEmptyPagerInfo(state, config, viewportSize, padding)
            return layout(width, height) {}
        }
        val viewportSpec = buildViewportSpec(viewportSize, padding, vertical, count)
        val frame =
            PagerMeasureFrame(
                provider = provider,
                viewport = viewportSpec,
                padding = padding,
                currentOffset = state.scrollEngine.offset,
                effectiveCircular = config.circular && count > 1,
                focus = PagerFocusRequest(extraFocusIndex, extraFocusForward),
            )
        val measured = measurePagerPass(config, frame, overscanPx = state.candidateOverscanPx)
        val batch = collectPagerPlacements(measured, viewportSize, axis)
        prepareAndPublishFrame(frame, measured, batch, axis, disableAnims)
        return layout(width, height) {
            placeAnimatedItems(batch.placedVisible, animator)
            for ((extra, offset) in batch.extraPlaced) {
                extra.place(offset)
            }
        }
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
        axis: PagerAxisFlags,
        disableAnims: Boolean,
    ) {
        val scrollDelta = lastScrollOffset?.let { frame.currentOffset - it } ?: 0L
        lastScrollOffset = frame.currentOffset
        val shift = resolvePagerScrollShift(scrollDelta, axis)
        val animFrame =
            AnimationFrameContext(frame.currentOffset, shift, disableAnims) { k ->
                frame.provider.positionForStableId(k) >= 0
            }
        animator.prepareFrame(entries = batch.animInputs, frame = animFrame)
        publishPagerInfo(state, config, frame, measured, isRtl = axis.isRtl)
        if (!config.isInspection && !frame.effectiveCircular && batch.firstVisibleIndex >= 0) {
            val childConstraints = pagerChildConstraints(config.orientation, frame.viewport)
            val window =
                PrefetchWindow(
                    scrollDelta = state.scrollEngine.lastConsumedPixels,
                    firstVisible = batch.firstVisibleIndex,
                    lastVisible = batch.lastVisibleIndex,
                    itemCount = frame.provider.itemCount,
                )
            prefetcher.update(window, state.prefetchConfig) { childConstraints }
        } else if (frame.effectiveCircular || batch.firstVisibleIndex < 0) {
            prefetcher.cancelAll()
        }
    }
}
