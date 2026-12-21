// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView

@Composable
public fun ParchmentMasonryGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    val binding = CollectionBinding(gridId, adapter, state, MasonryColumns(columns)::apply)
    binding.Content(modifier, ::createMasonryGrid)
}

private fun createMasonryGrid(context: Context): MasonryGridView<Adapter> = MasonryGridView(context)

private class MasonryColumns(
    private val columns: Int,
) {
    fun apply(grid: MasonryGridView<Adapter>) {
        grid.setFixedLaneCount(columns)
    }
}
