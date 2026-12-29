// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import android.os.Looper
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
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
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.PatternItemProvider
import mobi.parchment.compose.lazy.VisibleItemAnimationInput
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.internal.core.CircularVirtualSpace
import mobi.parchment.compose.lazy.internal.core.MeasuredTilePlacement
import mobi.parchment.compose.lazy.internal.core.ResolvedContentPadding
import mobi.parchment.compose.lazy.internal.focus.CircularFocusWrapTracker
import mobi.parchment.compose.lazy.internal.focus.FocusNav
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val MAX_VIRTUAL_SLOTS = 2_000_000L
private const val MIN_CIRCULAR_CYCLES_PER_SIDE = 2L

internal fun circularDataIndex(
    virtualSlot: Long,
    pageCount: Int,
): Int {
    require(pageCount > 0) { "pageCount must be positive." }
    return Math.floorMod(virtualSlot, pageCount.toLong()).toInt()
}

internal fun circularCenterSlot(pageCount: Int): Long {
    require(pageCount > 1) { "Circular wrapping requires at least two pages." }
    val cyclesPerSide = (MAX_VIRTUAL_SLOTS / 2L / pageCount.toLong()).coerceAtLeast(MIN_CIRCULAR_CYCLES_PER_SIDE)
    return cyclesPerSide * pageCount.toLong()
}

internal fun circularTotalSlots(pageCount: Int): Long = circularCenterSlot(pageCount) * 2L

internal fun nearestCircularSlot(
    currentSlot: Long,
    targetIndex: Int,
    pageCount: Int,
): Long {
    val currentData = circularDataIndex(currentSlot, pageCount)
    val forward = Math.floorMod((targetIndex - currentData).toLong(), pageCount.toLong())
    val backward = forward - pageCount.toLong()
    val delta = if (forward <= -backward) forward else backward
    val total = circularTotalSlots(pageCount)
    return (currentSlot + delta).coerceIn(0L, total - 1L)
}

internal class PagerRestoreRequest(
    @JvmField val count: Int,
    @JvmField val stride: Long,
    @JvmField val effectiveCircular: Boolean,
    @JvmField val circularInitialized: Boolean,
    @JvmField val geometryChanged: Boolean,
)

internal fun restorePagerScrollOffset(
    state: ParchmentState,
    provider: ParchmentSnapshot,
    request: PagerRestoreRequest,
): Boolean {
    val pending = state.pendingTarget
    return when {
        pending != null -> {
            val clampedIndex = pending.index.coerceIn(0, request.count - 1)
            val baseSlot =
                if (request.effectiveCircular) {
                    circularCenterSlot(request.count) + clampedIndex.toLong()
                } else {
                    clampedIndex.toLong()
                }
            state.scrollEngine.setOffsetSilently(baseSlot * request.stride + pending.scrollOffset.toLong())
            state.pendingTarget = null
            true
        }
        request.effectiveCircular && !request.circularInitialized -> {
            val saved = state.anchor
            val resolved = saved?.positionIn(provider)?.takeIf { it >= 0 }
            val baseOffset =
                if (saved != null && resolved != null) {
                    (circularCenterSlot(request.count) + resolved.toLong()) * request.stride -
                        saved.edgeFromPadding.toLong()
                } else {
                    circularCenterSlot(request.count) * request.stride
                }
            state.scrollEngine.setOffsetSilently(baseOffset)
            true
        }
        request.geometryChanged -> {
            val saved = state.anchor
            val resolved = saved?.positionIn(provider)?.takeIf { it >= 0 }
            if (saved != null && resolved != null) {
                val baseSlot = if (request.effectiveCircular) circularCenterSlot(request.count) else 0L
                val targetSlot = baseSlot + resolved.toLong()
                state.scrollEngine.setOffsetSilently(targetSlot * request.stride - saved.edgeFromPadding.toLong())
            }
            request.circularInitialized
        }
        else -> request.circularInitialized
    }
}

internal class PagerLayoutConfig(
    @JvmField val orientation: Orientation,
    @JvmField val circular: Boolean,
    @JvmField val spacingPx: Int,
    @JvmField val contentPadding: PaddingValues,
    @JvmField val isInspection: Boolean,
    @JvmField val reverseLayout: Boolean = false,
) {
    fun matchesLayout(other: PagerLayoutConfig): Boolean =
        orientation == other.orientation &&
            circular == other.circular &&
            spacingPx == other.spacingPx &&
            contentPadding == other.contentPadding &&
            isInspection == other.isInspection &&
            reverseLayout == other.reverseLayout
}

internal class PagerViewportSpec(
    @JvmField val width: Int,
    @JvmField val height: Int,
    @JvmField val mainExtent: Int,
    @JvmField val pageMain: Int,
    @JvmField val pageCross: Int,
    @JvmField val stride: Int,
)

internal class PagerFocusRequest(
    @JvmField val index: Int = -1,
    @JvmField val forward: Boolean = true,
    @JvmField val pinnedIndices: IntArray = FocusNav.EMPTY_PINNED_INDICES,
    @JvmField val wrapTracker: CircularFocusWrapTracker? = null,
)

internal class PagerMeasureFrame(
    @JvmField val provider: PatternItemProvider,
    @JvmField val viewport: PagerViewportSpec,
    @JvmField val padding: ResolvedContentPadding,
    val currentOffset: Long,
    val effectiveCircular: Boolean,
    val focus: PagerFocusRequest = PagerFocusRequest(),
) {
    fun measurePageAt(
        scope: LazyLayoutMeasureScope,
        dataIndex: Int,
        mainStart: Int,
        childConstraints: Constraints,
        isFocusExtra: Boolean,
    ): MeasuredPage? {
        val measurables = scope.compose(dataIndex)
        if (measurables.isEmpty()) return null
        val primary = measurables[0].measure(childConstraints)
        val extras =
            if (measurables.size == 1) {
                emptyList()
            } else {
                List(measurables.size - 1) { idx -> measurables[idx + 1].measure(childConstraints) }
            }
        return MeasuredPage(
            dataIndex = dataIndex,
            key = provider.idAt(dataIndex),
            mainStart = mainStart,
            crossStart = padding.crossStartPx,
            placeable = primary,
            extraPlaceables = extras,
        ).also { it.isFocusExtra = isFocusExtra }
    }

    fun resolvePinnedMainStart(
        pos: Int,
        period: Long,
        effectiveWrapped: Long,
    ): Int {
        val strideLong = viewport.stride.toLong()
        val wrapTracker = focus.wrapTracker
        return if (period > 0L && wrapTracker != null) {
            val clearDist = (viewport.stride / 2).coerceAtLeast(1).toLong()
            val preferred = wrapTracker.preferredForwardFor(pos, currentOffset, clearDist)
            wrapTracker.resolvePinnedMainCoord(
                period = period,
                deltaInPeriod = pos.toLong() * strideLong - effectiveWrapped,
                itemMainExtent = viewport.pageMain,
                viewportMain = viewport.mainExtent,
                preferredForward = preferred,
            )
        } else {
            val raw = pos.toLong() * strideLong - currentOffset + padding.beforePx.toLong()
            raw.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        }
    }
}

internal class MeasuredPage(
    @JvmField val dataIndex: Int,
    @JvmField val key: Long,
    @JvmField val mainStart: Int,
    @JvmField val crossStart: Int,
    @JvmField val placeable: Placeable,
    @JvmField val extraPlaceables: List<Placeable> = emptyList(),
) {
    @JvmField var isFocusExtra: Boolean = false
}

internal class PagerPlacementBatch(
    @JvmField val placedVisible: List<MeasuredTilePlacement>,
    @JvmField val extraPlaced: List<Pair<Placeable, IntOffset>>,
    @JvmField val animInputs: List<VisibleItemAnimationInput>,
    @JvmField val firstVisibleIndex: Int,
    @JvmField val lastVisibleIndex: Int,
)

internal fun pagerChildConstraints(
    orientation: Orientation,
    viewport: PagerViewportSpec,
): Constraints =
    if (orientation == Orientation.Vertical) {
        Constraints.fixed(viewport.pageCross, viewport.pageMain)
    } else {
        Constraints.fixed(viewport.pageMain, viewport.pageCross)
    }

internal fun resolvePagerFocusMainStart(
    isLeading: Boolean,
    pageMainExtent: Int,
    viewportMainExtent: Int,
): Int = if (isLeading) -pageMainExtent else viewportMainExtent

internal fun resolvePagerHorizontalX(
    mainStart: Int,
    width: Int,
    viewportWidth: Int,
    isRtl: Boolean,
): Int = if (isRtl) viewportWidth - mainStart - width else mainStart

internal fun resolvePagerPageOffset(
    mainStart: Int,
    crossStart: Int,
    pageSize: IntSize,
    viewportSize: IntSize,
    axisMask: Int,
): IntOffset {
    val vertical = (axisMask and PagerWindowCore.AXIS_VERTICAL) != 0
    val isRtl = (axisMask and PagerWindowCore.AXIS_RTL) != 0
    val reverseLayout = (axisMask and PagerWindowCore.AXIS_REVERSE) != 0
    return if (vertical) {
        val x = if (isRtl) viewportSize.width - crossStart - pageSize.width else crossStart
        val y = if (reverseLayout) viewportSize.height - mainStart - pageSize.height else mainStart
        IntOffset(x, y)
    } else {
        val mirrorHorizontal = isRtl xor reverseLayout
        val x = resolvePagerHorizontalX(mainStart, pageSize.width, viewportSize.width, mirrorHorizontal)
        IntOffset(x, crossStart)
    }
}

internal object PagerWindowCore {
    const val DEFAULT_PREVIEW_VIEWPORT_DP: Int = 360
    const val AXIS_VERTICAL: Int = 1
    const val AXIS_RTL: Int = 2
    const val AXIS_REVERSE: Int = 4

    fun publishEmptyInfo(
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

    fun measurePass(
        scope: LazyLayoutMeasureScope,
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
                frame
                    .measurePageAt(scope, dataIndex, mainStart, childConstraints, isFocusExtra = false)
                    ?.let(measured::add)
            }
            slot++
        }
        measureFocusExtra(scope, frame, measured, seenDataIndices, childConstraints)
        return measured
    }

    private fun measureFocusExtra(
        scope: LazyLayoutMeasureScope,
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
            val focusMainStart =
                resolvePagerFocusMainStart(isLeading, frame.viewport.pageMain, frame.viewport.mainExtent)
            frame
                .measurePageAt(scope, focusIndex, focusMainStart, childConstraints, isFocusExtra = true)
                ?.let(measured::add)
        }
        val pinned = frame.focus.pinnedIndices
        val strideLong = frame.viewport.stride.toLong()
        val period = if (frame.effectiveCircular) count.toLong() * strideLong else 0L
        val effectiveWrapped =
            if (period > 0L) {
                CircularVirtualSpace.wrapCircularPosition(frame.currentOffset - frame.padding.beforePx.toLong(), period)
            } else {
                0L
            }
        for (i in pinned.indices) {
            val pos = pinned[i]
            if (pos in 0 until count && seenDataIndices.add(pos)) {
                val mainStart = frame.resolvePinnedMainStart(pos, period, effectiveWrapped)
                frame.measurePageAt(scope, pos, mainStart, childConstraints, isFocusExtra = true)?.let(measured::add)
            }
        }
    }

    fun publishInfo(
        state: ParchmentState,
        config: PagerLayoutConfig,
        frame: PagerMeasureFrame,
        measured: List<MeasuredPage>,
        isRtl: Boolean = false,
    ) {
        val axisMask =
            (if (config.orientation == Orientation.Vertical) AXIS_VERTICAL else 0) or
                (if (isRtl) AXIS_RTL else 0) or
                (if (config.reverseLayout) AXIS_REVERSE else 0)
        val viewportSize = IntSize(frame.viewport.width, frame.viewport.height)
        val items = ArrayList<ParchmentItemInfo>(measured.size)
        for (page in measured) {
            if (page.isFocusExtra) continue
            val pageSize = IntSize(page.placeable.width, page.placeable.height)
            val offset = resolvePagerPageOffset(page.mainStart, page.crossStart, pageSize, viewportSize, axisMask)
            items.add(ParchmentItemInfo(page.dataIndex, page.key, offset, pageSize))
        }
        val (first, anchorPage) = selectFirstAndAnchorPages(measured, frame)
        val firstIndex = first?.dataIndex ?: 0
        val firstOffset = if (first != null) (frame.padding.beforePx - first.mainStart).coerceAtLeast(0) else 0
        val pad = frame.padding
        val nextAnchor =
            anchorPage?.let { ParchmentAnchor(it.key, it.dataIndex, it.mainStart - pad.beforePx) }
        val axisCfg = ParchmentAxisConfig(config.orientation, config.reverseLayout, pad.beforePx, pad.afterPx)
        val endOffset = frame.currentOffset + frame.viewport.mainExtent.toLong()
        val info =
            ParchmentLayoutInfo(items, frame.currentOffset, endOffset, frame.provider.itemCount, viewportSize, axisCfg)
        state.applyMeasureResult(info, firstIndex, firstOffset, nextAnchor)
    }

    private fun selectFirstAndAnchorPages(
        measured: List<MeasuredPage>,
        frame: PagerMeasureFrame,
    ): Pair<MeasuredPage?, MeasuredPage?> {
        var firstVisible: MeasuredPage? = null
        var firstFallback: MeasuredPage? = null
        var bestVisible: MeasuredPage? = null
        var bestVisibleDist = Int.MAX_VALUE
        var bestFallback: MeasuredPage? = null
        var bestFallbackDist = Int.MAX_VALUE
        for (page in measured) {
            if (page.isFocusExtra) continue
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
        return (firstVisible ?: firstFallback) to (bestVisible ?: bestFallback)
    }

    fun collectPlacements(
        measured: List<MeasuredPage>,
        viewportSize: IntSize,
        axisMask: Int,
    ): PagerPlacementBatch {
        val placedVisible = ArrayList<MeasuredTilePlacement>(measured.size)
        val extraPlaced = ArrayList<Pair<Placeable, IntOffset>>()
        val animInputs = ArrayList<VisibleItemAnimationInput>(measured.size)
        var firstVisibleIndex = -1
        var lastVisibleIndex = -1
        for (page in measured) {
            val pageSize = IntSize(page.placeable.width, page.placeable.height)
            val offset = resolvePagerPageOffset(page.mainStart, page.crossStart, pageSize, viewportSize, axisMask)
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

    fun resolveScrollShift(
        scrollDelta: Long,
        axisMask: Int,
    ): IntOffset {
        val clamped = scrollDelta.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        val vertical = (axisMask and AXIS_VERTICAL) != 0
        val isRtl = (axisMask and AXIS_RTL) != 0
        val reverseLayout = (axisMask and AXIS_REVERSE) != 0
        return if (vertical) {
            IntOffset(0, if (reverseLayout) clamped else -clamped)
        } else {
            val mirrorHorizontal = isRtl xor reverseLayout
            IntOffset(if (mirrorHorizontal) clamped else -clamped, 0)
        }
    }

    fun resolveAxisExtent(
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

    fun isAnimationsDisabled(
        scope: CoroutineScope,
        animationsDisabled: Boolean,
        isInspection: Boolean,
    ): Boolean {
        val disabledByPolicy = animationsDisabled || isInspection
        val motionScale = scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val missingClock = scope.coroutineContext[MonotonicFrameClock] == null
        return disabledByPolicy || motionScale == 0f || missingClock
    }

    fun createDefaultAnimatorScope(): CoroutineScope {
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
        val onMainThread = mainLooper != null && Looper.myLooper() === mainLooper
        val context = if (onMainThread) AndroidUiDispatcher.Main else Dispatchers.Unconfined
        return CoroutineScope(SupervisorJob() + context)
    }
}
