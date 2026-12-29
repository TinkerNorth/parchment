// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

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

internal class PagerScrollBounds(
    val itemCount: Int,
    val stridePx: Int,
    val circular: Boolean,
    val currentScrollOffset: Long,
    val maxScrollOffset: Long,
)

internal fun resolvePagerScrollOffsetForItem(
    index: Int,
    edgeFromPadding: Int,
    bounds: PagerScrollBounds,
): Long? {
    val stride = bounds.stridePx.toLong().coerceAtLeast(1L)
    return when {
        bounds.itemCount <= 0 || index !in 0 until bounds.itemCount -> null
        bounds.circular && bounds.itemCount > 1 -> {
            val period = bounds.itemCount.toLong() * stride
            val targetInPeriod = index.toLong() * stride + edgeFromPadding.toLong()
            nearestCircularOffset(bounds.currentScrollOffset, period, targetInPeriod, bounds.maxScrollOffset)
        }
        else -> (index.toLong() * stride + edgeFromPadding.toLong()).coerceIn(0L, bounds.maxScrollOffset)
    }
}

internal class PagerRestoreRequest(
    val count: Int,
    val stride: Long,
    val effectiveCircular: Boolean,
    val circularInitialized: Boolean,
    val geometryChanged: Boolean,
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
    val orientation: Orientation,
    val circular: Boolean,
    val spacingPx: Int,
    val contentPadding: PaddingValues,
    val isInspection: Boolean,
    val reverseLayout: Boolean = false,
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
    val width: Int,
    val height: Int,
    val mainExtent: Int,
    val pageMain: Int,
    val pageCross: Int,
    val stride: Int,
)

internal class PagerFocusRequest(
    val index: Int = -1,
    val forward: Boolean = true,
    val pinnedIndices: IntArray = EMPTY_PINNED_INDICES,
    val wrapTracker: CircularFocusWrapTracker? = null,
)

internal class PagerMeasureFrame(
    val provider: PatternItemProvider,
    val viewport: PagerViewportSpec,
    val padding: ResolvedContentPadding,
    val currentOffset: Long,
    val effectiveCircular: Boolean,
    val focus: PagerFocusRequest = PagerFocusRequest(),
) {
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

internal class MeasuredPageFlags(
    val extraPlaceables: List<Placeable> = emptyList(),
    val isFocusExtra: Boolean = false,
) {
    companion object {
        val Normal: MeasuredPageFlags = MeasuredPageFlags()
        val FocusExtra: MeasuredPageFlags = MeasuredPageFlags(isFocusExtra = true)
    }
}

internal class MeasuredPage(
    val dataIndex: Int,
    val key: Long,
    val mainStart: Int,
    val crossStart: Int,
    val placeable: Placeable,
    val flags: MeasuredPageFlags = MeasuredPageFlags.Normal,
) {
    val extraPlaceables: List<Placeable>
        get() = flags.extraPlaceables

    val isFocusExtra: Boolean
        get() = flags.isFocusExtra
}

internal class PagerPlacementBatch(
    val placedVisible: List<MeasuredTilePlacement>,
    val extraPlaced: List<Pair<Placeable, IntOffset>>,
    val animInputs: List<VisibleItemAnimationInput>,
    val firstVisibleIndex: Int,
    val lastVisibleIndex: Int,
)

internal class PagerAxisFlags(
    val vertical: Boolean,
    val isRtl: Boolean,
    val reverseLayout: Boolean = false,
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
    axis: PagerAxisFlags,
): IntOffset =
    if (axis.vertical) {
        val x = if (axis.isRtl) viewportSize.width - crossStart - pageSize.width else crossStart
        val y = if (axis.reverseLayout) viewportSize.height - mainStart - pageSize.height else mainStart
        IntOffset(x, y)
    } else {
        val mirrorHorizontal = axis.isRtl xor axis.reverseLayout
        val x = resolvePagerHorizontalX(mainStart, pageSize.width, viewportSize.width, mirrorHorizontal)
        IntOffset(x, crossStart)
    }
