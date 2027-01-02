// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.extractItemAnimationSpec
import mobi.parchment.compose.lazy.internal.core.SafeMeasuredContent
import java.util.Collections

internal fun ListMeasurePass.recordFiniteRow(
    direction: LayoutDirection,
    position: Int,
    edge: Long,
    measured: SafeMeasuredContent,
) {
    val primary = measured.primary ?: return
    val offset = itemOffset(direction, (edge + padding.beforePx).toInt(), measured.width, measured.height)
    val key = provider.idAt(position)
    val size = IntSize(measured.width, measured.height)
    val spec = measured.animationSpec ?: extractItemAnimationSpec(primary.parentData)
    rows.add(ListMeasuredRow(position, key, primary, offset, extraPlaceables = measured.extras))
    infos.add(ParchmentItemInfo(position, key, offset, size))
    animations?.record(key, offset, size, spec)
}

// The measured geometry can reach the start without cancelling the input
// already accepted by this frame. Keep its fraction unless the edge clamps.
internal fun ListMeasurePass.shiftAfterHeal(
    state: ParchmentState,
    target: Long,
    maximum: Long,
) {
    val engine = state.scrollEngine
    val previous = engine.offset
    engine.postJumpFraction = if (target in 0L..maximum) engine.fraction else 0.0
    engine.updateBounds(maximum)
    engine.setOffsetSilently(target)
    silentOffsetShift += engine.offset - previous
}

// Shrinking a partially hidden row or clamping a shorter tail can expose
// predecessors. Measure back from the same edge before publishing this frame.
internal fun ListMeasurePass.fillExposedRows(
    scope: LazyLayoutMeasureScope,
    state: ParchmentState,
) {
    val engine = state.scrollEngine
    val offset = engine.offset
    val anchor = firstMeasured
    val origin = surface.startOf(anchor)
    val leading = state.candidateOverscanPx.toLong() + if (windowClipToPadding) 0 else padding.beforePx
    var needed = origin - offset + leading
    if (needed <= 0L) return

    val window = padding.window(surface, viewportMain, windowClipToPadding)
    var zeros = 0
    while (firstMeasured > 0 && needed > 0L && zeros < MAX_CONSECUTIVE_ZERO_EXTENT_ITEMS) {
        firstMeasured--
        zeros = if (prepareRow(scope, window, firstMeasured, true)) 0 else zeros + 1
        needed -= surface.extentOf(firstMeasured).toLong() + surface.spacingPx
    }

    // A missing prefix can move the entire window. Only a clamp at row zero
    // changes where the rows already recorded belong on screen.
    val shift = surface.startOf(anchor) - origin
    shiftAfterHeal(state, offset + shift, surface.totalContentExtent() - window.inner)
    shiftRecorded(scrollShift(scope.layoutDirection, engine.offset - offset - shift))
    val recorded = rows.size
    for (position in firstMeasured until anchor) {
        val edge = surface.startOf(position) - engine.offset
        recordFiniteRow(scope.layoutDirection, position, edge, window.tiles.removeFirst())
    }
    if (recorded > 0) {
        Collections.rotate(rows, -recorded)
        Collections.rotate(infos, -recorded)
    }
}
