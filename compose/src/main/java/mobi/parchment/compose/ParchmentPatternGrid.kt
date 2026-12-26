// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup

private val patternHost = CollectionHost(::createPatternGrid, ::applyPatternLayout, ::releasePatternGrid)

@Composable
public fun ParchmentPatternGrid(
    gridId: Long,
    adapter: Adapter,
    layout: SectionLayout,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    patternHost.Content(gridId, adapter, state, layout, modifier)
}

private fun createPatternGrid(context: Context): GridPatternView<Adapter> =
    View
        .inflate(context, R.layout.parchment_compose_pattern_grid, null)
        .findViewById(R.id.parchment_compose_pattern_grid)

private fun releasePatternGrid(grid: GridPatternView<Adapter>) {
    releaseCollection(grid)
    grid.setSectionLayoutLookup(null)
    grid.setTag(R.id.parchment_compose_pattern_grid, null)
}

private fun applyPatternLayout(
    grid: GridPatternView<Adapter>,
    layout: SectionLayout,
) {
    if (grid.getTag(R.id.parchment_compose_pattern_grid) !== layout) {
        grid.setSectionLayoutLookup(PatternPolicy(layout))
        grid.setTag(R.id.parchment_compose_pattern_grid, layout)
    }
}

private class PatternPolicy(
    private val layout: SectionLayout,
) : SectionLayoutLookup<Adapter> {
    override fun layoutFor(child: Adapter): SectionLayout = layout
}
