// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView

@Composable
public fun ParchmentJustifiedGrid(
    gridId: Long,
    adapter: Adapter,
    targetRowHeightPx: Int,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    val binding = CollectionBinding(gridId, adapter, state, RowHeight(targetRowHeightPx)::apply)
    binding.Content(modifier, ::createJustifiedGrid)
}

private fun createJustifiedGrid(context: Context): JustifiedGridView<Adapter> = JustifiedGridView(context)

private class RowHeight(
    private val targetRowHeightPx: Int,
) {
    fun apply(grid: JustifiedGridView<Adapter>) {
        grid.setTargetRowHeight(targetRowHeightPx)
    }
}
