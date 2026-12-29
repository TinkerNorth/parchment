// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.SpatialIndexSurface
import mobi.parchment.widget.adapterview.SpatialTilePlacement

internal enum class SpatialGridMode {
    MASONRY,
    JUSTIFIED,
}

internal class SpatialGridConfig(
    @JvmField val mode: SpatialGridMode,
    @JvmField val aspectRatios: ItemAspectRatios,
    @JvmField val fixedLanes: Int,
    @JvmField val minLaneOrTargetRowPx: Int,
    @JvmField val horizontalSpacingPx: Int,
    @JvmField val verticalSpacingPx: Int,
) {
    fun matchesLayout(other: SpatialGridConfig): Boolean =
        mode == other.mode &&
            aspectRatios == other.aspectRatios &&
            fixedLanes == other.fixedLanes &&
            minLaneOrTargetRowPx == other.minLaneOrTargetRowPx &&
            horizontalSpacingPx == other.horizontalSpacingPx &&
            verticalSpacingPx == other.verticalSpacingPx
}

internal class SpatialGridFlags(
    @JvmField val contentPadding: PaddingValues,
    @JvmField val reverseLayout: Boolean,
    @JvmField val clipToPadding: Boolean,
    @JvmField val isInspection: Boolean,
    @JvmField val animationsDisabled: Boolean,
    @JvmField val prependOptions: PrependAnchorOptions = DEFAULT_PREPEND_ANCHOR_OPTIONS,
) {
    fun matchesLayout(other: SpatialGridFlags): Boolean =
        contentPadding == other.contentPadding &&
            reverseLayout == other.reverseLayout &&
            clipToPadding == other.clipToPadding &&
            isInspection == other.isInspection
}

internal class SpatialMeasureFrame(
    @JvmField val provider: PatternItemProvider,
    val viewportSize: IntSize,
    @JvmField val padding: ResolvedContentPadding,
    @JvmField val flags: SpatialGridFlags,
) {
    fun tileOffset(
        slot: SpatialTilePlacement,
        layoutDirection: LayoutDirection,
    ): IntOffset {
        val mainCoord = if (flags.clipToPadding) slot.top + padding.beforePx else slot.top
        val rawX = padding.crossStartPx + slot.left
        val x = if (layoutDirection == LayoutDirection.Rtl) viewportSize.width - rawX - slot.width else rawX
        val y = if (flags.reverseLayout) viewportSize.height - mainCoord - slot.height else mainCoord
        return IntOffset(x, y)
    }

    fun LazyLayoutMeasureScope.placeExtraFocusTile(
        focusIndex: Int,
        indexSurface: SpatialIndexSurface,
        queryOffset: Long,
        placed: MutableList<MeasuredTilePlacement>,
    ) {
        if (focusIndex !in 0 until provider.itemCount) return
        val slot = indexSurface.tilePlacement(focusIndex, queryOffset, provider.itemCount) ?: return
        val measured = measureItemSafely(slot.position, Constraints.fixed(slot.width, slot.height))
        val primary = measured.primary
        if (primary != null) {
            val posOffset = tileOffset(slot, layoutDirection)
            placed.add(MeasuredTilePlacement(provider.idAt(slot.position), primary, posOffset, measured.extras))
        }
    }

    fun LazyLayoutMeasureScope.placeSpatialExtraRange(
        focusRange: IntRange,
        seen: HashSet<Int>,
        indexSurface: SpatialIndexSurface,
        queryOffset: Long,
        placed: MutableList<MeasuredTilePlacement>,
    ) {
        for (pos in focusRange) {
            if (seen.add(pos)) {
                placeExtraFocusTile(pos, indexSurface, queryOffset, placed)
            }
        }
    }

    fun LazyLayoutMeasureScope.placeSpatialPinnedList(
        pinnedIndices: IntArray,
        seen: HashSet<Int>,
        indexSurface: SpatialIndexSurface,
        queryOffset: Long,
        placed: MutableList<MeasuredTilePlacement>,
    ) {
        for (i in pinnedIndices.indices) {
            val pos = pinnedIndices[i]
            if (seen.add(pos)) {
                placeExtraFocusTile(pos, indexSurface, queryOffset, placed)
            }
        }
    }
}

internal class SpatialSurfaceCache(
    val surface: SpatialIndexSurface,
    val config: SpatialGridConfig,
    val itemCount: Int,
    val snapshot: ParchmentSnapshot,
)

internal class SpatialJumpSpec(
    val index: Int,
    val edgeFromPadding: Int,
    val viewportExtent: Int,
    val paddingTotalPx: Int,
)

internal fun resolveSpatialScrollOffset(
    state: ParchmentState,
    surface: SpatialIndexSurface,
    itemCount: Int,
    spec: SpatialJumpSpec,
): Long {
    if (itemCount <= 0) return 0L
    val bounded = spec.index.coerceIn(0, itemCount - 1)
    val top = surface.topOf(bounded, itemCount)
    val target = (top + spec.edgeFromPadding.toLong()).coerceAtLeast(0L)
    surface.ensureThrough(target + spec.viewportExtent.toLong(), itemCount)
    val contentSpan = surface.knownHeight() + spec.paddingTotalPx.toLong()
    val rawMax = (contentSpan - spec.viewportExtent.toLong()).coerceAtLeast(0L)
    val bound =
        if (surface.packedCount() < itemCount) {
            maxOf(state.scrollEngine.maximum, rawMax, target + spec.viewportExtent.toLong())
        } else {
            rawMax
        }
    state.scrollEngine.updateBounds(bound)
    return target.coerceIn(0L, state.scrollEngine.maximum)
}

internal fun isSameSpatialGeometry(
    cached: SpatialSurfaceCache,
    next: SpatialGridConfig,
    breadth: Int,
): Boolean {
    if (cached.surface.widthPx != breadth) return false
    val prev = cached.config
    val sameMode = prev.mode == next.mode && prev.aspectRatios === next.aspectRatios
    val sameSizing = prev.fixedLanes == next.fixedLanes && prev.minLaneOrTargetRowPx == next.minLaneOrTargetRowPx
    val sameH = prev.horizontalSpacingPx == next.horizontalSpacingPx
    val sameV = prev.verticalSpacingPx == next.verticalSpacingPx
    val sameGaps = sameH && sameV
    return sameMode && sameSizing && sameGaps
}

internal fun canReuseSpatialSurface(
    cached: SpatialSurfaceCache?,
    next: SpatialGridConfig,
    provider: PatternItemProvider,
    breadth: Int,
): Boolean {
    if (cached == null) return false
    val sameData = cached.itemCount == provider.itemCount && cached.snapshot === provider.snapshot
    return sameData && isSameSpatialGeometry(cached, next, breadth)
}

internal fun detectSpatialPrependResult(
    cached: SpatialSurfaceCache?,
    provider: PatternItemProvider,
    anchor: ParchmentAnchor?,
): ExtentResolveResult {
    if (cached == null || cached.itemCount <= 0) return ExtentResolveResult(ExtentReuseMode.REBUILT)
    val boundary = captureSnapshotBoundary(cached.snapshot)
    val delta = detectPrependDelta(provider, boundary, anchor)
    return if (delta > 0) {
        ExtentResolveResult(
            mode = ExtentReuseMode.PREPENDED,
            prependedCount = delta,
            oldFirstId = boundary.firstId,
            hasOldFirstId = true,
        )
    } else {
        ExtentResolveResult(ExtentReuseMode.REBUILT)
    }
}

private class SpatialTargetResolution(
    val offset: Long?,
    val prependTarget: ResolvedPrependTarget? = null,
)

internal fun restoreSpatialOffset(
    state: ParchmentState,
    frame: SpatialMeasureFrame,
    built: SpatialIndexSurface,
    resolveResult: ExtentResolveResult,
): Long {
    val count = frame.provider.itemCount
    val previousOffset = state.scrollEngine.offset
    val resolution = resolveSpatialTarget(state, frame, built, resolveResult)
    val viewportHeight = frame.viewportSize.height
    val probeOffset = resolution.offset ?: previousOffset
    built.ensureThrough(probeOffset + viewportHeight.toLong(), count)
    val contentSpan = built.knownHeight() + frame.padding.beforePx + frame.padding.afterPx
    val rawMax = (contentSpan - viewportHeight).coerceAtLeast(0L)
    val bound = if (built.packedCount() < count) maxOf(rawMax, probeOffset + viewportHeight) else rawMax
    state.scrollEngine.updateBounds(bound)
    if (resolution.offset != null) {
        state.scrollEngine.setOffsetSilently(resolution.offset)
    }
    val prepend = resolution.prependTarget
    val event = prepend?.event
    if (prepend != null && event != null) {
        state.anchor = ParchmentAnchor(event.anchorKey, prepend.anchorPosition, prepend.anchorEdgeFromPadding)
        dispatchPrependEvent(frame.flags.prependOptions.onPrepend, event)
    }
    return state.scrollEngine.offset - previousOffset
}

private fun resolveSpatialTarget(
    state: ParchmentState,
    frame: SpatialMeasureFrame,
    built: SpatialIndexSurface,
    resolveResult: ExtentResolveResult,
): SpatialTargetResolution {
    val count = frame.provider.itemCount
    val pending = state.pendingTarget
    val previousAnchor = state.anchor
    return when {
        pending != null -> {
            state.pendingTarget = null
            val target = built.topOf(pending.index.coerceIn(0, count - 1), count) + pending.scrollOffset.toLong()
            SpatialTargetResolution(offset = target)
        }
        resolveResult.mode == ExtentReuseMode.PREPENDED -> {
            val prependTarget =
                resolvePrependAnchor(
                    provider = frame.provider,
                    previousOffset = state.scrollEngine.offset,
                    previousAnchor = previousAnchor,
                    resolveResult = resolveResult,
                    policy = frame.flags.prependOptions.policy,
                )
            SpatialTargetResolution(
                offset = computeSpatialPrependTargetOffset(built, count, prependTarget),
                prependTarget = prependTarget,
            )
        }
        !resolveResult.isReusable -> {
            val resolved = previousAnchor?.positionIn(frame.provider)
            val offset =
                if (previousAnchor != null && resolved != null && resolved >= 0) {
                    (built.topOf(resolved, count) - previousAnchor.edgeFromPadding.toLong()).coerceAtLeast(0L)
                } else {
                    null
                }
            SpatialTargetResolution(offset = offset)
        }
        else -> SpatialTargetResolution(offset = null)
    }
}

private fun computeSpatialPrependTargetOffset(
    built: SpatialIndexSurface,
    count: Int,
    target: ResolvedPrependTarget?,
): Long? =
    when {
        target == null -> null
        target.pinToStart -> 0L
        else -> (built.topOf(target.anchorPosition, count) - target.anchorEdgeFromPadding.toLong()).coerceAtLeast(0L)
    }

internal fun recordSpatialState(
    state: ParchmentState,
    frame: SpatialMeasureFrame,
    tiles: List<SpatialTilePlacement>,
    infos: List<ParchmentItemInfo>,
) {
    val firstTile = tiles.firstOrNull()
    val firstEdge =
        if (firstTile != null) {
            val mainCoord = if (frame.flags.clipToPadding) firstTile.top + frame.padding.beforePx else firstTile.top
            mainCoord - frame.padding.beforePx
        } else {
            0
        }
    val anchor = firstTile?.let { ParchmentAnchor(frame.provider.idAt(it.position), it.position, firstEdge) }
    val offset = state.scrollEngine.offset
    val axis =
        ParchmentAxisConfig(
            Orientation.Vertical,
            frame.flags.reverseLayout,
            frame.padding.beforePx,
            frame.padding.afterPx,
        )
    val info =
        ParchmentLayoutInfo(
            infos,
            offset,
            offset + frame.viewportSize.height.toLong(),
            frame.provider.itemCount,
            frame.viewportSize,
            axis,
        )
    state.applyMeasureResult(info, firstTile?.position ?: 0, (-firstEdge).coerceAtLeast(0), anchor)
}

internal fun buildSpatialSurface(
    config: SpatialGridConfig,
    breadth: Int,
): SpatialIndexSurface =
    if (config.mode == SpatialGridMode.MASONRY) {
        val lanes =
            if (config.fixedLanes > 0) {
                config.fixedLanes
            } else {
                val pitch = config.minLaneOrTargetRowPx.toLong() + config.horizontalSpacingPx.toLong()
                ((breadth.toLong() + config.horizontalSpacingPx.toLong()) / pitch).coerceAtLeast(1L).toInt()
            }
        SpatialIndexSurface.masonry(
            ratios = config.aspectRatios,
            widthPx = breadth,
            columns = lanes,
            horizontalGapPx = config.horizontalSpacingPx,
            verticalGapPx = config.verticalSpacingPx,
        )
    } else {
        SpatialIndexSurface.justified(
            ratios = config.aspectRatios,
            widthPx = breadth,
            targetRowHeightPx = config.minLaneOrTargetRowPx,
            gapPx = config.horizontalSpacingPx,
        )
    }
