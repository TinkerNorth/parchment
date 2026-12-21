// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.compose.mosaicPlacements
import java.util.BitSet

internal const val TEST_BREADTH = 107

private val verticalTemplate = template(true)
private val horizontalTemplate = template(false)

private fun template(vertical: Boolean): PatternChapterIndex.Template {
    val definition = GridPatternGroupDefinition(vertical, mosaicPlacements(vertical))
    return PatternChapterIndex.Template(vertical, listOf(definition))
}

internal class MosaicViewport(
    private val chapters: PatternChapterIndex,
    breadth: Int,
    spacing: Int,
    ratio: Float,
) {
    constructor(
        vertical: Boolean,
        itemCount: Int,
        starts: IntArray = intArrayOf(),
    ) : this(
        PatternChapterIndex(if (vertical) verticalTemplate else horizontalTemplate, starts, itemCount),
        TEST_BREADTH,
        3,
        1.5f,
    )

    val pixels = chapters.measure(breadth, spacing, ratio)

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
