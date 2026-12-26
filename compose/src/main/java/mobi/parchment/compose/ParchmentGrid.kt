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
import mobi.parchment.widget.adapterview.gridview.GridView

private val gridHost = CollectionHost(::createGrid, ::applyGridColumns)

@Composable
public fun ParchmentGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    gridHost.Content(gridId, adapter, state, columns, modifier)
}

private fun createGrid(context: Context): GridView<Adapter> =
    View.inflate(context, R.layout.parchment_compose_grid, null).findViewById(R.id.parchment_compose_grid)

private fun applyGridColumns(
    grid: GridView<Adapter>,
    columns: Int,
) {
    grid.setFixedLaneCount(columns)
}
