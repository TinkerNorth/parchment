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
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

private const val DEFAULT_PREVIEW_VIEWPORT_DP = 360

internal class PagerLayoutController(
    private val state: ParchmentState,
    private val providerState: State<PatternItemProvider>,
) : LazyLayoutMeasurePolicy,
    ScrollTargetResolver,
    ParchmentSemantics,
    BeyondBoundsNavigator {
    val prefetcher: ParchmentPrefetcher = ParchmentPrefetcher()

    private var config: PagerLayoutConfig =
        PagerLayoutConfig(Orientation.Horizontal, false, 0, PaddingValues(0.dp), false)
    private var circularInitialized: Boolean = false
    private var lastStridePx: Int = 1
    private var lastViewportMain: Int by mutableIntStateOf(0)
    private var extraFocusIndex: Int = -1

    val currentProvider: PatternItemProvider
        get() = providerState.value

    override val scrollHostState: ParchmentState
        get() = state

    override val orientation: Orientation
        get() = config.orientation

    override val reverseLayout: Boolean
        get() = false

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

    fun sync(next: PagerLayoutConfig) {
        if (config.circular != next.circular) {
            circularInitialized = false
        }
        config = next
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
        val count = currentProvider.itemCount
        val stride = lastStridePx.toLong()
        return if (count <= 0 || index !in 0 until count) {
            null
        } else if (config.circular && count > 1) {
            val currentSlot = state.scrollEngine.offset / stride
            val targetSlot = nearestCircularSlot(currentSlot, index, count)
            (targetSlot * stride - edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        } else {
            (index.toLong() * stride - edgeFromPadding.toLong()).coerceIn(0L, state.scrollEngine.maximum)
        }
    }

    override fun <T> searchBeyondBounds(
        forward: Boolean,
        focusedBounds: () -> Rect?,
        block: () -> T?,
    ): T? {
        val host = state.scrollEngine.host
        val count = currentProvider.itemCount
        val target = resolveBeyondBoundsTarget(forward, count)
        if (host == null || target !in 0 until count) return null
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
        val provider = currentProvider
        val count = provider.itemCount
        val vertical = config.orientation == Orientation.Vertical
        val previewPx = DEFAULT_PREVIEW_VIEWPORT_DP.dp.roundToPx().coerceAtLeast(1)
        val viewportWidth = resolveAxisExtent(constraints.hasBoundedWidth, constraints.maxWidth, previewPx)
        val viewportHeight = resolveAxisExtent(constraints.hasBoundedHeight, constraints.maxHeight, previewPx)
        val padding = resolveContentPadding(config.contentPadding, config.orientation, layoutDirection, false)
        val viewportMain = if (vertical) viewportHeight else viewportWidth
        val viewportCross = if (vertical) viewportWidth else viewportHeight
        lastViewportMain = viewportMain
        if (count == 0) {
            publishEmptyPagerInfo(state, config, viewportWidth, viewportHeight, padding)
            return layout(viewportWidth, viewportHeight) {}
        }

        val pageMain = (viewportMain - padding.beforePx - padding.afterPx).coerceAtLeast(1)
        val pageCross = (viewportCross - padding.crossTotalPx).coerceAtLeast(1)
        val stride = (pageMain + config.spacingPx).coerceAtLeast(1)
        lastStridePx = stride
        val effectiveCircular = config.circular && count > 1
        val totalSlots = if (effectiveCircular) circularTotalSlots(count) else count.toLong()
        state.scrollEngine.updateBounds(((totalSlots - 1L) * stride.toLong()).coerceAtLeast(0L))
        resolveInitialOrPendingOffset(count, stride.toLong(), effectiveCircular)

        val viewportSpec = PagerViewportSpec(viewportWidth, viewportHeight, viewportMain, pageMain, pageCross, stride)
        val frame =
            PagerMeasureFrame(
                provider = provider,
                viewport = viewportSpec,
                padding = padding,
                currentOffset = state.scrollEngine.offset,
                effectiveCircular = effectiveCircular,
                extraFocusIndex = extraFocusIndex,
            )
        val measured = measurePagerPass(config, frame)
        publishPagerInfo(state, config, frame, measured)
        val isRtl = !vertical && layoutDirection == LayoutDirection.Rtl
        return layout(viewportWidth, viewportHeight) {
            for (page in measured) {
                val x =
                    if (vertical) {
                        page.crossStart
                    } else {
                        resolvePagerHorizontalX(page.mainStart, page.placeable.width, viewportWidth, isRtl)
                    }
                val y = if (vertical) page.mainStart else page.crossStart
                page.placeable.place(x, y)
            }
        }
    }

    private fun resolveBeyondBoundsTarget(
        forward: Boolean,
        count: Int,
    ): Int {
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || count <= 0) return -1
        val raw = if (forward) visible.last().index + 1 else visible.first().index - 1
        return if (config.circular && count > 1) circularDataIndex(raw.toLong(), count) else raw
    }

    private fun resolveInitialOrPendingOffset(
        count: Int,
        stride: Long,
        effectiveCircular: Boolean,
    ) {
        val pending = state.pendingTarget
        if (pending != null) {
            val clampedIndex = pending.index.coerceIn(0, count - 1)
            val baseSlot =
                if (effectiveCircular) {
                    circularCenterSlot(count) + clampedIndex.toLong()
                } else {
                    clampedIndex.toLong()
                }
            state.scrollEngine.setOffsetSilently(baseSlot * stride - pending.scrollOffset.toLong())
            state.pendingTarget = null
            circularInitialized = true
        } else if (effectiveCircular && !circularInitialized) {
            state.scrollEngine.setOffsetSilently(circularCenterSlot(count) * stride)
            circularInitialized = true
        }
    }

    private fun resolveAxisExtent(
        bounded: Boolean,
        maxExtent: Int,
        previewFallback: Int,
    ): Int {
        val unboundedFallback = if (config.isInspection) previewFallback else max(min(maxExtent, previewFallback), 1)
        return if (bounded) maxExtent else unboundedFallback
    }
}
