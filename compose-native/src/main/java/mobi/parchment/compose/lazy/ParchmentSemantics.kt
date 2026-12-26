// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.getScrollViewportLength
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.indexForKey
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.scrollByOffset
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange

internal interface ParchmentSemantics {
    val scrollHostState: ParchmentState
    val orientation: Orientation
    val reverseLayout: Boolean
    val lineCount: Int
    val breadthUnits: Int
    val viewportExtent: Int
    val scrollOffset: Long
    val maxScrollOffset: Long

    fun indexForKey(key: Any): Int

    fun scrollToIndex(position: Int): Boolean
}

internal fun scrollSurfaceByDelta(
    surface: ParchmentSemantics,
    x: Float,
    y: Float,
): Boolean {
    val raw = if (surface.orientation == Orientation.Vertical) y else x
    if (!raw.isFinite() || raw == 0f) return false
    val signed = if (surface.reverseLayout) -raw else raw
    val consumed = surface.scrollHostState.dispatchRawDelta(signed)
    return consumed != 0f
}

internal suspend fun scrollSurfaceByOffset(
    surface: ParchmentSemantics,
    delta: Offset,
): Offset {
    val vertical = surface.orientation == Orientation.Vertical
    val raw = if (vertical) delta.y else delta.x
    if (!raw.isFinite() || raw == 0f) return Offset.Zero
    val signed = if (surface.reverseLayout) -raw else raw
    var consumedSigned = 0f
    surface.scrollHostState.scroll {
        consumedSigned = scrollBy(signed)
    }
    val consumedLogical = if (surface.reverseLayout) -consumedSigned else consumedSigned
    return if (vertical) Offset(0f, consumedLogical) else Offset(consumedLogical, 0f)
}

internal fun Modifier.parchmentSemantics(surface: ParchmentSemantics): Modifier =
    semantics {
        isTraversalGroup = true
        val vertical = surface.orientation == Orientation.Vertical
        collectionInfo =
            if (vertical) {
                CollectionInfo(rowCount = surface.lineCount, columnCount = surface.breadthUnits)
            } else {
                CollectionInfo(rowCount = surface.breadthUnits, columnCount = surface.lineCount)
            }
        val axisRange =
            ScrollAxisRange(
                value = { surface.scrollOffset.toFloat() },
                maxValue = { surface.maxScrollOffset.toFloat() },
                reverseScrolling = surface.reverseLayout,
            )
        if (vertical) {
            verticalScrollAxisRange = axisRange
        } else {
            horizontalScrollAxisRange = axisRange
        }
        getScrollViewportLength { surface.viewportExtent.toFloat() }
        indexForKey(surface::indexForKey)
        scrollToIndex { position -> surface.scrollToIndex(position) }
        scrollBy { x, y -> scrollSurfaceByDelta(surface, x, y) }
        scrollByOffset { delta -> scrollSurfaceByOffset(surface, delta) }
    }
