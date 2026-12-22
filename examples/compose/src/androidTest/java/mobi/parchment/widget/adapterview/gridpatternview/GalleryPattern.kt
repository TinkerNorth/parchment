// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.LazyMosaic

internal fun Modifier.centerFittedPattern(
    pattern: LazyMosaic,
    count: Int,
): Modifier {
    val chapters = pattern.pattern.verticalIndex(count)
    return layout { measurable, bounds ->
        val width = bounds.maxWidth
        val window = MosaicViewport(chapters, width, pattern.spacingPx, pattern.ratio)
        val height = minOf(window.length, bounds.maxHeight.toLong()).toInt()
        val child = measurable.measure(Constraints.fixed(width, height))
        layout(width, bounds.maxHeight) { child.place(0, Alignment.CenterVertically.align(height, bounds.maxHeight)) }
    }
}
