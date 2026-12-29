// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal fun publishEmptyPagerInfo(
    state: ParchmentState,
    config: PagerLayoutConfig,
    viewportSize: IntSize,
    padding: ResolvedContentPadding,
) {
    val viewportMain = if (config.orientation == Orientation.Vertical) viewportSize.height else viewportSize.width
    state.scrollEngine.updateBounds(0L)
    val emptyInfo =
        ParchmentLayoutInfo(
            visibleItemsInfo = emptyList(),
            viewportStartOffset = 0L,
            viewportEndOffset = viewportMain.toLong(),
            totalItemsCount = 0,
            viewportSize = viewportSize,
            axisConfig =
                ParchmentAxisConfig(
                    orientation = config.orientation,
                    reverseLayout = config.reverseLayout,
                    beforeContentPadding = padding.beforePx,
                    afterContentPadding = padding.afterPx,
                ),
        )
    state.applyMeasureResult(emptyInfo, 0, 0, null)
}

internal fun LazyLayoutMeasureScope.measurePagerPass(
    config: PagerLayoutConfig,
    frame: PagerMeasureFrame,
    overscanPx: Int = 0,
): List<MeasuredPage> {
    val count = frame.provider.itemCount
    val totalSlots = if (frame.effectiveCircular) circularTotalSlots(count) else count.toLong()
    val strideLong = frame.viewport.stride.toLong()
    val overscan = overscanPx.coerceAtLeast(0)
    val overscanLong = overscan.toLong()
    val leadOffset = frame.currentOffset - frame.padding.beforePx.toLong() - overscanLong
    val firstSlot = (Math.floorDiv(leadOffset, strideLong) - 1L).coerceAtLeast(0L)
    val trailOffset =
        frame.currentOffset - frame.padding.beforePx.toLong() + frame.viewport.mainExtent.toLong() + overscanLong
    val lastSlot = (Math.floorDiv(trailOffset, strideLong) + 1L).coerceAtMost(totalSlots - 1L)
    val childConstraints = pagerChildConstraints(config.orientation, frame.viewport)

    val measured = ArrayList<MeasuredPage>()
    val seenDataIndices = HashSet<Int>()
    val clearDist = (frame.viewport.stride / 2).coerceAtLeast(1).toLong()
    val leadPad = frame.padding.beforePx
    var slot = firstSlot
    while (slot <= lastSlot) {
        val mainStart = (slot * strideLong - frame.currentOffset).toInt() + leadPad
        val inViewport =
            mainStart + frame.viewport.pageMain > -overscan &&
                mainStart < frame.viewport.mainExtent + overscan
        val dataIndex = if (frame.effectiveCircular) circularDataIndex(slot, count) else slot.toInt()
        val preferredDir =
            if (!frame.effectiveCircular || !inViewport) {
                null
            } else if (frame.focus.index == dataIndex) {
                frame.focus.forward
            } else {
                frame.focus.wrapTracker?.preferredForwardFor(dataIndex, frame.currentOffset, clearDist)
            }
        val skipOpposite = preferredDir != null && (if (preferredDir) mainStart < leadPad else mainStart > leadPad)
        if (inViewport && !skipOpposite && seenDataIndices.add(dataIndex)) {
            measurePageAt(frame, dataIndex, mainStart, childConstraints, isFocusExtra = false)?.let(measured::add)
        }
        slot++
    }
    measurePagerFocusExtra(frame, measured, seenDataIndices, childConstraints)
    return measured
}

private fun LazyLayoutMeasureScope.measurePagerFocusExtra(
    frame: PagerMeasureFrame,
    measured: MutableList<MeasuredPage>,
    seenDataIndices: HashSet<Int>,
    childConstraints: Constraints,
) {
    val count = frame.provider.itemCount
    val focusIndex = frame.focus.index
    if (focusIndex in 0 until count && seenDataIndices.add(focusIndex)) {
        val firstVisible = measured.firstOrNull()?.dataIndex
        val lastVisible = measured.lastOrNull()?.dataIndex
        val isLeading =
            when {
                frame.effectiveCircular -> !frame.focus.forward
                firstVisible != null && focusIndex < firstVisible -> true
                lastVisible != null && focusIndex > lastVisible -> false
                else -> !frame.focus.forward
            }
        val focusMainStart = resolvePagerFocusMainStart(isLeading, frame.viewport.pageMain, frame.viewport.mainExtent)
        measurePageAt(frame, focusIndex, focusMainStart, childConstraints, isFocusExtra = true)?.let(measured::add)
    }
    val pinned = frame.focus.pinnedIndices
    val strideLong = frame.viewport.stride.toLong()
    val period = if (frame.effectiveCircular) count.toLong() * strideLong else 0L
    val effectiveWrapped =
        if (period > 0L) wrapCircularPosition(frame.currentOffset - frame.padding.beforePx.toLong(), period) else 0L
    for (i in pinned.indices) {
        val pos = pinned[i]
        if (pos in 0 until count && seenDataIndices.add(pos)) {
            val mainStart = frame.resolvePinnedMainStart(pos, period, effectiveWrapped)
            measurePageAt(frame, pos, mainStart, childConstraints, isFocusExtra = true)?.let(measured::add)
        }
    }
}

private fun LazyLayoutMeasureScope.measurePageAt(
    frame: PagerMeasureFrame,
    dataIndex: Int,
    mainStart: Int,
    childConstraints: Constraints,
    isFocusExtra: Boolean,
): MeasuredPage? {
    val measurables = compose(dataIndex)
    if (measurables.isEmpty()) return null
    val primary = measurables[0].measure(childConstraints)
    val flags =
        if (measurables.size == 1) {
            if (isFocusExtra) FOCUS_EXTRA_MEASURED_PAGE_FLAGS else NORMAL_MEASURED_PAGE_FLAGS
        } else {
            val extras = List(measurables.size - 1) { idx -> measurables[idx + 1].measure(childConstraints) }
            MeasuredPageFlags(extraPlaceables = extras, isFocusExtra = isFocusExtra)
        }
    return MeasuredPage(
        dataIndex = dataIndex,
        key = frame.provider.idAt(dataIndex),
        mainStart = mainStart,
        crossStart = frame.padding.crossStartPx,
        placeable = primary,
        flags = flags,
    )
}

internal fun publishPagerInfo(
    state: ParchmentState,
    config: PagerLayoutConfig,
    frame: PagerMeasureFrame,
    measured: List<MeasuredPage>,
    isRtl: Boolean = false,
) {
    val axis = PagerAxisFlags(config.orientation == Orientation.Vertical, isRtl, config.reverseLayout)
    val viewportSize = IntSize(frame.viewport.width, frame.viewport.height)
    val items = ArrayList<ParchmentItemInfo>(measured.size)
    var firstVisible: MeasuredPage? = null
    var firstFallback: MeasuredPage? = null
    var bestVisible: MeasuredPage? = null
    var bestVisibleDist = Int.MAX_VALUE
    var bestFallback: MeasuredPage? = null
    var bestFallbackDist = Int.MAX_VALUE
    for (page in measured) {
        if (page.isFocusExtra) continue
        val pageSize = IntSize(page.placeable.width, page.placeable.height)
        val offset = resolvePagerPageOffset(page.mainStart, page.crossStart, pageSize, viewportSize, axis)
        items.add(ParchmentItemInfo(page.dataIndex, page.key, offset, pageSize))
        if (firstFallback == null) firstFallback = page
        val inViewport = page.mainStart + frame.viewport.pageMain > 0 && page.mainStart < frame.viewport.mainExtent
        val dist = abs(page.mainStart - frame.padding.beforePx)
        if (inViewport) {
            if (firstVisible == null) firstVisible = page
            if (dist < bestVisibleDist) {
                bestVisibleDist = dist
                bestVisible = page
            }
        }
        if (dist < bestFallbackDist) {
            bestFallbackDist = dist
            bestFallback = page
        }
    }
    val first = firstVisible ?: firstFallback
    val anchorPage = bestVisible ?: bestFallback
    val firstIndex: Int
    val firstOffset: Int
    if (first != null) {
        firstIndex = first.dataIndex
        firstOffset = (frame.padding.beforePx - first.mainStart).coerceAtLeast(0)
    } else {
        firstIndex = 0
        firstOffset = 0
    }
    val pad = frame.padding
    val nextAnchor =
        if (anchorPage != null) {
            ParchmentAnchor(anchorPage.key, anchorPage.dataIndex, anchorPage.mainStart - pad.beforePx)
        } else {
            null
        }
    val axisCfg = ParchmentAxisConfig(config.orientation, config.reverseLayout, pad.beforePx, pad.afterPx)
    val endOffset = frame.currentOffset + frame.viewport.mainExtent.toLong()
    val info =
        ParchmentLayoutInfo(items, frame.currentOffset, endOffset, frame.provider.itemCount, viewportSize, axisCfg)
    state.applyMeasureResult(info, firstIndex, firstOffset, nextAnchor)
}

internal fun collectPagerPlacements(
    measured: List<MeasuredPage>,
    viewportSize: IntSize,
    axis: PagerAxisFlags,
): PagerPlacementBatch {
    val placedVisible = ArrayList<MeasuredTilePlacement>(measured.size)
    val extraPlaced = ArrayList<Pair<Placeable, IntOffset>>()
    val animInputs = ArrayList<VisibleItemAnimationInput>(measured.size)
    var firstVisibleIndex = -1
    var lastVisibleIndex = -1
    for (page in measured) {
        val pageSize = IntSize(page.placeable.width, page.placeable.height)
        val offset = resolvePagerPageOffset(page.mainStart, page.crossStart, pageSize, viewportSize, axis)
        if (page.isFocusExtra) {
            extraPlaced.add(page.placeable to offset)
            for (extra in page.extraPlaceables) {
                extraPlaced.add(extra to offset)
            }
        } else {
            if (firstVisibleIndex < 0) firstVisibleIndex = page.dataIndex
            lastVisibleIndex = page.dataIndex
            val extras = page.extraPlaceables.takeIf { it.isNotEmpty() }
            placedVisible.add(MeasuredTilePlacement(page.key, page.placeable, offset, extras))
            val spec = extractItemAnimationSpec(page.placeable.parentData)
            animInputs.add(VisibleItemAnimationInput(page.key, offset, pageSize, spec))
        }
    }
    return PagerPlacementBatch(placedVisible, extraPlaced, animInputs, firstVisibleIndex, lastVisibleIndex)
}

internal fun resolvePagerScrollShift(
    scrollDelta: Long,
    axis: PagerAxisFlags,
): IntOffset {
    val clamped = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    return if (axis.vertical) {
        IntOffset(0, if (axis.reverseLayout) clamped else -clamped)
    } else {
        val mirrorHorizontal = axis.isRtl xor axis.reverseLayout
        IntOffset(if (mirrorHorizontal) clamped else -clamped, 0)
    }
}

internal fun resolvePagerAxisExtent(
    bounded: Boolean,
    maxExtent: Int,
    previewFallback: Int,
    isInspection: Boolean,
    minExtent: Int = 0,
): Int {
    val desired = max(previewFallback, minExtent)
    val unboundedFallback = if (isInspection) max(desired, 1) else max(min(maxExtent, desired), 1)
    return if (bounded) maxExtent else unboundedFallback
}

internal fun isPagerAnimationsDisabled(
    scope: CoroutineScope,
    animationsDisabled: Boolean,
    isInspection: Boolean,
): Boolean {
    val disabledByPolicy = animationsDisabled || isInspection
    val motionScale = scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val missingClock = scope.coroutineContext[MonotonicFrameClock] == null
    return disabledByPolicy || motionScale == 0f || missingClock
}

internal fun createDefaultPagerAnimatorScope(): CoroutineScope {
    val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
    val onMainThread = mainLooper != null && Looper.myLooper() === mainLooper
    val context = if (onMainThread) AndroidUiDispatcher.Main else Dispatchers.Unconfined
    return CoroutineScope(SupervisorJob() + context)
}
