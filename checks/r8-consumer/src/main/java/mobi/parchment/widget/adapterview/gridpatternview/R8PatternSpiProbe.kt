// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview

internal object R8PatternSpiProbe {
    fun verify(): Long {
        val definition =
            GridPatternGroupDefinition(
                true,
                listOf(
                    GridPatternItemDefinition(0, 0, 2, 2),
                    GridPatternItemDefinition(0, 2, 1, 1),
                    GridPatternItemDefinition(1, 2, 1, 1),
                ),
            )
        val template = PatternChapterIndex.Template(true, listOf(definition))
        val index = PatternChapterIndex(template, intArrayOf(0), 12)
        val geometry = PatternGeometry(intArrayOf(0, 100), intArrayOf(100, 200))
        return index.itemCount().toLong() + geometry.tile(0).mEnd.toLong()
    }
}
