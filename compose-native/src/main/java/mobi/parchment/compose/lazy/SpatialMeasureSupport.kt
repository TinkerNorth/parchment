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
    val mode: SpatialGridMode,
    val aspectRatios: ItemAspectRatios,
    val fixedLanes: Int,
    val minLaneOrTargetRowPx: Int,
    val horizontalSpacingPx: Int,
    val verticalSpacingPx: Int,
)

internal class SpatialGridFlags(
    val contentPadding: PaddingValues,
    val reverseLayout: Boolean,
    val clipToPadding: Boolean,
    val isInspection: Boolean,
    val animationsDisabled: Boolean,
)

internal class SpatialMeasureFrame(
    val provider: PatternItemProvider,
    val viewportSize: IntSize,
    val padding: ResolvedContentPadding,
    val flags: SpatialGridFlags,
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

internal fun restoreSpatialOffset(
    state: ParchmentState,
    frame: SpatialMeasureFrame,
    built: SpatialIndexSurface,
    reusable: Boolean,
) {
    val count = frame.provider.itemCount
    val pending = state.pendingTarget
    val targetOffset =
        if (pending != null) {
            state.pendingTarget = null
            built.topOf(pending.index.coerceIn(0, count - 1), count) + pending.scrollOffset.toLong()
        } else if (!reusable) {
            val saved = state.anchor
            val resolved = saved?.positionIn(frame.provider)
            if (saved != null && resolved != null && resolved >= 0) {
                (built.topOf(resolved, count) - saved.edgeFromPadding.toLong()).coerceAtLeast(0L)
            } else {
                null
            }
        } else {
            null
        }
    val viewportHeight = frame.viewportSize.height
    val probeOffset = targetOffset ?: state.scrollEngine.offset
    built.ensureThrough(probeOffset + viewportHeight.toLong(), count)
    val contentSpan = built.knownHeight() + frame.padding.beforePx + frame.padding.afterPx
    val rawMax = (contentSpan - viewportHeight).coerceAtLeast(0L)
    val bound = if (built.packedCount() < count) maxOf(rawMax, probeOffset + viewportHeight) else rawMax
    state.scrollEngine.updateBounds(bound)
    if (targetOffset != null) {
        state.scrollEngine.setOffsetSilently(targetOffset)
    }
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
