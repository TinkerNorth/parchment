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

@Composable
public fun ParchmentPatternGrid(
    gridId: Long,
    adapter: Adapter,
    layout: SectionLayout,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    val binding = CollectionBinding(gridId, adapter, state, PatternPolicy(layout)::apply)
    binding.Content(modifier, ::createPatternGrid, ::releasePatternGrid)
}

private fun createPatternGrid(context: Context): GridPatternView<Adapter> =
    View
        .inflate(context, R.layout.parchment_compose_pattern_grid, null)
        .findViewById(R.id.parchment_compose_pattern_grid)

private fun releasePatternGrid(grid: GridPatternView<Adapter>) {
    grid.adapter = null
    grid.setSectionLayoutLookup(null)
    grid.setTag(R.id.parchment_compose_pattern_grid, null)
}

private class PatternPolicy(
    private val layout: SectionLayout,
) : SectionLayoutLookup<Adapter> {
    override fun layoutFor(child: Adapter): SectionLayout = layout

    fun apply(grid: GridPatternView<Adapter>) {
        if (grid.getTag(R.id.parchment_compose_pattern_grid) !== layout) {
            grid.setSectionLayoutLookup(this)
            grid.setTag(R.id.parchment_compose_pattern_grid, layout)
        }
    }
}
