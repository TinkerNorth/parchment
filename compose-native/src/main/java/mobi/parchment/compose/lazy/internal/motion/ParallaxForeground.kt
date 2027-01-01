// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.LayoutPlacementCore
import mobi.parchment.compose.lazy.internal.core.setJumpOffset

internal fun restoreParallaxScrollOffset(
    state: ParchmentState,
    fgStrip: ParallaxPlaneStrip,
    geometryChanged: Boolean,
) {
    val pending = state.pendingTarget
    when {
        pending != null && fgStrip.entries.isNotEmpty() -> {
            state.pendingTarget = null
            val idx = pending.index.coerceIn(0, fgStrip.entries.lastIndex)
            state.scrollEngine.setJumpOffset(fgStrip.starts[idx] + pending.scrollOffset.toLong())
        }
        !geometryChanged -> Unit
        fgStrip.entries.isEmpty() -> {
            state.scrollEngine.setOffsetSilently(0L)
            state.anchor = null
        }
        else -> {
            val saved = state.anchor
            if (saved != null) {
                val byId = fgStrip.entries.indexOfFirst { it.id == saved.itemId }
                val resolved = if (byId >= 0) byId else minOf(saved.position, fgStrip.entries.lastIndex)
                if (resolved >= 0) {
                    state.scrollEngine.setOffsetSilently(fgStrip.starts[resolved] - saved.edgeFromPadding.toLong())
                }
            }
        }
    }
}

internal fun publishParallaxForegroundState(
    state: ParchmentState,
    fgStrip: ParallaxPlaneStrip,
    fgInfos: List<ParchmentItemInfo>,
    offset: Long,
    viewport: StageViewport,
) {
    val firstFg = fgInfos.firstOrNull()
    val edgeFromPadding =
        if (firstFg != null) {
            (fgStrip.starts[firstFg.index] - offset).coerceIn(-Int.MAX_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        } else {
            0
        }
    val firstOffset = (-edgeFromPadding).coerceAtLeast(0)
    val anchor = firstFg?.let { ParchmentAnchor(it.key, it.index, edgeFromPadding) }
    val info =
        ParchmentLayoutInfo(
            fgInfos,
            offset,
            offset + viewport.pane.height.toLong(),
            fgStrip.entries.size,
            viewport.pane,
            viewport.axis,
        )
    state.applyMeasureResult(info, firstFg?.index ?: 0, firstOffset, anchor)
}

internal class StageForeground(
    @JvmField val entries: List<ParallaxSceneEntry>,
    @JvmField val gapPx: Int,
    @JvmField val padding: PaddingValues,
)

internal class StageViewport(
    val pane: IntSize,
    val content: IntSize,
    @JvmField val axis: ParchmentAxisConfig,
    @JvmField val leftPx: Int,
)

internal fun SubcomposeMeasureScope.stageViewport(
    pane: IntSize,
    padding: PaddingValues,
    origin: Int = 0,
): StageViewport {
    val px = LayoutPlacementCore.resolveContentPadding(this, padding, Orientation.Vertical, layoutDirection, false)
    val width = (pane.width.toLong() - px.crossStartPx - px.crossEndPx).coerceAtLeast(0L).toInt()
    val height = (pane.height.toLong() - px.beforePx - px.afterPx).coerceAtLeast(0L).toInt()
    val left = if (layoutDirection == LayoutDirection.Rtl) px.crossEndPx else px.crossStartPx
    val axis = ParchmentAxisConfig(Orientation.Vertical, false, px.beforePx, px.afterPx, origin)
    return StageViewport(pane, IntSize(width, height), axis, left)
}

internal fun StageViewport.prepareForeground(
    resolver: ParallaxStageResolver,
    cache: ParallaxStripCache,
    foreground: StageForeground,
): ParallaxPlaneStrip? {
    val entries = foreground.entries
    val state = resolver.scrollHostState
    if (entries.isEmpty() || content.width == 0 || content.height == 0) {
        val edge = if (entries.isEmpty()) 0L else state.scrollEngine.offset
        resolver.clearViewport(entries.size)
        cache.clear()
        state.applyEmptyMeasure(ParchmentLayoutInfo(emptyList(), edge, edge, entries.size, pane, axis))
        return null
    }
    val strip = cache.resolve(content, foreground.gapPx, entries)
    val changed = strip !== resolver.currentForegroundStrip
    state.prepareForMeasure(reapplyJump = changed)
    resolver.update(strip, content.height, foreground)
    state.scrollEngine.updateBounds(strip.maximumScroll)
    restoreParallaxScrollOffset(state, strip, changed)
    return strip
}

internal fun SubcomposeMeasureScope.measureForeground(
    viewport: StageViewport,
    resolver: ParallaxStageResolver,
    children: MutableList<StagePlacedChild>,
    pane: TabletopPaneWindow?,
    content: @Composable (Long) -> Unit,
) {
    val state = resolver.scrollHostState
    val strip = checkNotNull(resolver.currentForegroundStrip)
    val offset = state.scrollEngine.offset
    val infos = ArrayList<ParchmentItemInfo>()
    PlaneMeasureSpec(strip, 0, -offset, 0.0, false, viewport.content)
        .configureForeground(resolver, state, infos, viewport, pane)
        .measurePlane(this, content, children)
    publishParallaxForegroundState(state, strip, infos, offset, viewport)
}
