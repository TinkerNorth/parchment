// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView

private val masonryHost = CollectionHost(::createMasonryGrid, ::applyMasonryColumns)

@Composable
public fun ParchmentMasonryGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    masonryHost.Content(gridId, adapter, state, columns, modifier)
}

private fun createMasonryGrid(context: Context): MasonryGridView<Adapter> = MasonryGridView(context)

private fun applyMasonryColumns(
    grid: MasonryGridView<Adapter>,
    columns: Int,
) {
    grid.setFixedLaneCount(columns)
}
