// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

import mobi.parchment.compose.MosaicAnchor
import mobi.parchment.compose.mosaicPlacements

internal const val TEST_BREADTH = 107

private val verticalTemplate = template(true)
private val horizontalTemplate = template(false)

private fun template(vertical: Boolean): PatternChapterIndex.Template {
    val definition = GridPatternGroupDefinition(vertical, mosaicPlacements(vertical))
    return PatternChapterIndex.Template(vertical, listOf(definition))
}

internal fun testViewport(
    vertical: Boolean,
    itemCount: Int,
    starts: IntArray = intArrayOf(),
): MosaicViewport {
    val template = if (vertical) verticalTemplate else horizontalTemplate
    return MosaicViewport(PatternChapterIndex(template, starts, itemCount), TEST_BREADTH, 3, 1.5f)
}

/** The first visible adapter position can have a later leading edge than its siblings. */
internal fun List<VisibleTile>.firstAnchor(idAt: (Int) -> Long): MosaicAnchor? {
    val first = firstOrNull() ?: return null
    return MosaicAnchor(idAt(first.position), first.position, first.edge)
}
