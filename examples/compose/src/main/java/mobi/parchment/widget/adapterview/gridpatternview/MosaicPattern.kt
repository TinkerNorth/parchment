// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth

internal class MosaicPattern(
    val vertical: Boolean,
    tiles: List<GridPatternItemDefinition>,
) {
    private val group: GridPatternGroupDefinition

    val capacity: Int
        get() = group.numberOfItems

    init {
        val source = GridPatternGroupDefinition(vertical, tiles)
        group = GridPatternGroupDefinition(source, vertical)
    }

    fun verticalIndex(itemCount: Int): PatternChapterIndex {
        require(vertical && capacity > 0) { "Supply a nonempty vertical pattern" }
        require(itemCount >= 0) { "Item count must be nonnegative" }
        val template = PatternChapterIndex.Template(true, listOf(group))
        return PatternChapterIndex(template, intArrayOf(), itemCount)
    }

    fun geometry(
        breadth: Int,
        spacingPx: Int,
        ratio: Float,
        childCount: Int,
    ): PatternGeometry {
        require(breadth != Constraints.Infinity) { "A mosaic needs a bounded cross axis" }
        require(childCount <= capacity) { "Each child needs a tile" }
        return group.geometry(breadth, spacingPx, ratio)
    }
}

@Composable
internal fun MosaicGroup(
    pattern: MosaicPattern,
    spacingPx: Int,
    ratio: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val vertical = pattern.vertical
    Layout(content = content, modifier = modifier.clipToBounds()) { children, constraints ->
        val breadth = if (vertical) constraints.maxWidth else constraints.maxHeight
        val geometry = pattern.geometry(breadth, spacingPx, ratio, children.size)
        val measured =
            children.mapIndexed { index, child ->
                val tile = geometry.tile(index)
                child.measure(Constraints.fixed(tile.mWidth, tile.mHeight))
            }
        val last = if (measured.isEmpty()) null else geometry.tile(measured.lastIndex)
        val width = if (vertical) breadth else constraints.constrainWidth(last?.mOccupiedWidth ?: 0)
        val height = if (vertical) constraints.constrainHeight(last?.mOccupiedHeight ?: 0) else breadth
        layout(width, height) {
            measured.forEachIndexed { index, child ->
                val tile = geometry.tile(index)
                if (vertical) {
                    child.place(tile.mLeft, tile.mTop)
                } else {
                    child.placeRelative(tile.mLeft, tile.mTop)
                }
            }
        }
    }
}
