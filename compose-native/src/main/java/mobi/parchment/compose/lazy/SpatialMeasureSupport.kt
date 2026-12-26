// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.IntSize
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
)

internal fun canReuseSpatialSurface(
    existing: SpatialIndexSurface?,
    prev: SpatialGridConfig?,
    next: SpatialGridConfig,
    breadth: Int,
): Boolean {
    if (existing == null || prev == null || existing.widthPx != breadth) return false
    val sameMode = prev.mode == next.mode && prev.aspectRatios === next.aspectRatios
    val sameSizing = prev.fixedLanes == next.fixedLanes && prev.minLaneOrTargetRowPx == next.minLaneOrTargetRowPx
    val sameH = prev.horizontalSpacingPx == next.horizontalSpacingPx
    val sameV = prev.verticalSpacingPx == next.verticalSpacingPx
    val sameGaps = sameH && sameV
    return sameMode && sameSizing && sameGaps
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
