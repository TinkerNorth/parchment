// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth

/** Single measurement per control. Arrangement owns alignment, spacing and RTL placement. */
@Composable
internal fun CoastalWrapRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = horizontalArrangement.spacing.roundToPx()
        val lines = mutableListOf<ControlLine>()
        for (measurable in measurables) {
            val child = measurable.measure(childConstraints)
            val current = lines.lastOrNull()
            if (current == null || current.width + gap + child.width > constraints.maxWidth) {
                lines.add(ControlLine(child))
            } else {
                current.append(child, gap)
            }
        }
        val width = constraints.constrainWidth(lines.maxOfOrNull { it.width } ?: 0)
        val heights = IntArray(lines.size) { lines[it].height }
        val spacing = (lines.size - 1).coerceAtLeast(0) * verticalArrangement.spacing.roundToPx()
        val height = constraints.constrainHeight(heights.sum() + spacing)
        val top = IntArray(lines.size)
        with(verticalArrangement) { arrange(height, heights, top) }
        layout(width, height) {
            lines.forEachIndexed { index, line ->
                val left = IntArray(line.items.size)
                val widths = IntArray(left.size) { line.items[it].width }
                with(horizontalArrangement) { arrange(width, widths, layoutDirection, left) }
                line.items.forEachIndexed { i, item -> item.place(left[i], top[index]) }
            }
        }
    }
}

private class ControlLine(
    first: Placeable,
) {
    val items = mutableListOf(first)
    var width = first.width
        private set
    var height = first.height
        private set

    fun append(
        child: Placeable,
        gap: Int,
    ) {
        items.add(child)
        width += gap + child.width
        height = maxOf(height, child.height)
    }
}
