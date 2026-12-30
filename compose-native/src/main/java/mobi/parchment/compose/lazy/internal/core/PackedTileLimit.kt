// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import mobi.parchment.engine.TileExtentLimit

/** The two packed axes are symmetric. A finite maximum makes Compose expose the other axis's limit. */
internal object PackedTileLimit : TileExtentLimit {
    override fun maxExtentPx(breadthPx: Int): Int =
        Constraints.fitPrioritizingWidth(breadthPx, breadthPx, 0, Constraints.Infinity - 1).maxHeight
}

/** Fit unbounded fallbacks around the bounded axis, always leaving room for the parent's minima. */
internal fun Constraints.constrainPackedSize(
    desiredWidth: Int,
    desiredHeight: Int,
): IntSize {
    val width = constrainWidth(desiredWidth)
    val height = constrainHeight(desiredHeight)
    if (hasBoundedWidth && hasBoundedHeight) return IntSize(width, height)
    val requiredWidth = if (hasBoundedWidth) width else minWidth
    val fittedHeight = height.coerceAtMost(PackedTileLimit.maxExtentPx(requiredWidth))
    val fittedWidth = width.coerceAtMost(PackedTileLimit.maxExtentPx(fittedHeight))
    return IntSize(fittedWidth, fittedHeight)
}
