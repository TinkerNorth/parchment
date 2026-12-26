// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import androidx.compose.ui.unit.Constraints
import java.util.BitSet

internal class PatternGroupSpec(
    val vertical: Boolean,
    groupTiles: List<List<GridPatternItemDefinition>>,
) {
    private val groups: List<GridPatternGroupDefinition>

    val capacity: Int
        get() {
            var total = 0
            for (group in groups) {
                total += group.numberOfItems
            }
            return total
        }

    val groupCount: Int
        get() = groups.size

    init {
        require(groupTiles.isNotEmpty()) { "A pattern requires at least one tile group." }
        val built = ArrayList<GridPatternGroupDefinition>(groupTiles.size)
        for (tiles in groupTiles) {
            require(tiles.isNotEmpty()) { "Each pattern group requires at least one tile definition." }
            val source = GridPatternGroupDefinition(vertical, tiles.toList())
            val normalized = GridPatternGroupDefinition(source, vertical)
            require(normalized.numberOfItems > 0) { "A pattern group must place at least one tile." }
            built.add(normalized)
        }
        groups = built
    }

    fun measureSurface(
        itemCount: Int,
        breadth: Int,
        spacing: Int,
        ratio: Float,
    ): PatternViewportSurface {
        require(itemCount >= 0) { "Item count must be nonnegative." }
        val template = PatternChapterIndex.Template(vertical, groups)
        val chapters = PatternChapterIndex(template, intArrayOf(), itemCount)
        return PatternViewportSurface(chapters, vertical, breadth, spacing, ratio)
    }
}

internal class PatternVisibleTile(
    val position: Int,
    val width: Int,
    val height: Int,
    val mainEdge: Int,
    val crossEdge: Int,
)

/**
 * Thin viewport geometry bridge over package-private [PatternChapterIndex] and [PatternGeometry].
 *
 * Reuses a single scratch [BitSet] and primitive loops to keep hot-path queries allocation-free.
 */
internal class PatternViewportSurface internal constructor(
    private val chapters: PatternChapterIndex,
    val vertical: Boolean,
    val breadth: Int,
    val spacing: Int,
    val ratio: Float,
) {
    private val pixels: PatternChapterIndex.Pixels = chapters.measure(breadth, spacing, ratio)
    private val scratchMatches: BitSet = BitSet()

    val length: Long = (pixels.start(chapters.groupCount()) - spacing).coerceAtLeast(0L)
    val lineCount: Int = chapters.line(chapters.groupCount()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    val breadthUnits: Int = chapters.breadth()
    val itemCount: Int
        get() = chapters.itemCount()

    fun scrollForTile(
        position: Int,
        edgeFromPadding: Int,
        viewportExtent: Int,
    ): Long = pixels.scrollForTile(position, edgeFromPadding, viewportExtent)

    fun tileStart(position: Int): Long {
        if (chapters.itemCount() == 0) return 0L
        val bounded = position.coerceIn(0, chapters.itemCount() - 1)
        val group = chapters.groupForPosition(bounded)
        val tile = bounded - chapters.first(group)
        return pixels.start(group) + pixels.geometry(group).tile(tile).mStart
    }

    fun tileConstraints(position: Int): Constraints? {
        if (position !in 0 until chapters.itemCount()) return null
        val group = chapters.groupForPosition(position)
        val tile = pixels.geometry(group).tile(position - chapters.first(group))
        return Constraints.fixed(tile.mWidth, tile.mHeight)
    }

    fun adjacent(
        edge: Long,
        forward: Boolean,
    ): Long? {
        val groupCount = chapters.groupCount()
        if (groupCount == 0) return null
        val first = pixels.groupForPixel(if (forward) edge else edge - 1L)
        val second = first + if (forward) 1 else -1
        return findAdjacentInGroup(first, edge, forward)
            ?: findAdjacentInGroup(second, edge, forward)
    }

    fun visible(
        offset: Long,
        extent: Int,
    ): List<PatternVisibleTile> {
        val groupCount = chapters.groupCount()
        val queryEnd = offset + extent.toLong()
        if (extent <= 0 || groupCount == 0 || queryEnd <= 0L) return emptyList()
        val queryStart = offset.coerceAtLeast(0L)
        val first = pixels.groupForPixel(queryStart)
        val last = pixels.groupForPixel(queryEnd - 1L)
        val result = ArrayList<PatternVisibleTile>()
        for (group in first..last) {
            appendGroupVisible(group, offset, queryEnd, result)
        }
        return result
    }

    private fun appendGroupVisible(
        group: Int,
        offset: Long,
        queryEnd: Long,
        out: MutableList<PatternVisibleTile>,
    ) {
        val origin = pixels.start(group)
        val localStart = offset - origin
        val localEnd = queryEnd - origin
        val geometry = pixels.geometry(group)
        geometry.intersecting(localStart, localEnd, chapters.count(group), scratchMatches)
        val basePosition = chapters.first(group)
        var index = scratchMatches.nextSetBit(0)
        while (index >= 0) {
            val tile = geometry.tile(index)
            val mainEdge = (tile.mStart.toLong() - localStart).toInt()
            val crossEdge = if (vertical) tile.mLeft else tile.mTop
            out.add(PatternVisibleTile(basePosition + index, tile.mWidth, tile.mHeight, mainEdge, crossEdge))
            index = scratchMatches.nextSetBit(index + 1)
        }
    }

    private fun findAdjacentInGroup(
        group: Int,
        edge: Long,
        forward: Boolean,
    ): Long? {
        if (group !in 0 until chapters.groupCount()) return null
        val origin = pixels.start(group)
        val geometry = pixels.geometry(group)
        val count = chapters.count(group)
        var found = false
        var best = if (forward) Long.MAX_VALUE else Long.MIN_VALUE
        for (index in 0 until count) {
            val tile = geometry.tile(index)
            val candidate = if (forward) origin + tile.mStart else origin + tile.mEnd - 1L
            val matches = if (forward) candidate >= edge && candidate < best else candidate < edge && candidate > best
            if (matches) {
                best = candidate
                found = true
            }
        }
        return if (found) best else null
    }
}
