// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScope
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.MosaicAnchor
import java.util.BitSet

internal class MosaicViewport(
    private val chapters: PatternChapterIndex,
    val breadth: Int,
    spacing: Int,
    ratio: Float,
) {
    val pixels = chapters.measure(breadth, spacing, ratio)
    val length = (pixels.start(chapters.groupCount()) - spacing).coerceAtLeast(0L)

    fun adjacent(
        edge: Long,
        forward: Boolean,
    ): Long? {
        val first = pixels.groupForPixel(if (forward) edge else edge - 1)
        val step = if (forward) 1 else -1
        for (group in intArrayOf(first, first + step)) {
            if (group !in 0 until chapters.groupCount()) continue
            val origin = pixels.start(group)
            val geometry = pixels.geometry(group)
            val tiles = (0 until chapters.count(group)).asSequence().map(geometry::tile)
            val nearest =
                if (forward) {
                    tiles.map { origin + it.mStart }.filter { it >= edge }.minOrNull()
                } else {
                    tiles.map { origin + it.mEnd - 1 }.filter { it < edge }.maxOrNull()
                }
            if (nearest != null) return nearest
        }
        return null
    }

    fun visible(
        offset: Long,
        extent: Int,
    ): List<VisibleTile> {
        if (extent <= 0 || chapters.groupCount() == 0) return emptyList()
        val first = pixels.groupForPixel(offset)
        val last = pixels.groupForPixel(offset + extent - 1)
        val result = mutableListOf<VisibleTile>()
        val matches = BitSet()
        for (group in first..last) {
            val local = offset - pixels.start(group)
            val geometry = pixels.geometry(group)
            geometry.intersecting(local, local + extent, chapters.count(group), matches)
            var index = matches.nextSetBit(0)
            while (index >= 0) {
                val tile = geometry.tile(index)
                result += VisibleTile(chapters.first(group) + index, tile, (tile.mStart - local).toInt())
                index = matches.nextSetBit(index + 1)
            }
        }
        return result
    }
}

internal class VisibleTile(
    val position: Int,
    val tile: PatternGeometry.Tile,
    val edge: Int,
)

/** The first visible adapter position can have a later leading edge than its siblings. */
internal fun List<VisibleTile>.firstAnchor(idAt: (Int) -> Long): MosaicAnchor? {
    val first = firstOrNull() ?: return null
    return MosaicAnchor(idAt(first.position), first.position, first.edge)
}

internal fun LazyLayoutMeasureScope.measureTiles(
    visible: List<VisibleTile>,
    constraints: Constraints,
): MeasureResult {
    val children =
        visible.map { slot ->
            val tile = slot.tile
            compose(slot.position).single().measure(Constraints.fixed(tile.mWidth, tile.mHeight))
        }
    return layout(constraints.maxWidth, constraints.maxHeight) {
        children.forEachIndexed { index, child ->
            val slot = visible[index]
            child.place(slot.tile.mLeft, slot.edge)
        }
    }
}
