// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView

private val justifiedHost = CollectionHost(::createJustifiedGrid, ::applyRowHeight)

@Composable
public fun ParchmentJustifiedGrid(
    gridId: Long,
    adapter: Adapter,
    targetRowHeightPx: Int,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    justifiedHost.Content(gridId, adapter, state, targetRowHeightPx, modifier)
}

private fun createJustifiedGrid(context: Context): JustifiedGridView<Adapter> = JustifiedGridView(context)

private fun applyRowHeight(
    grid: JustifiedGridView<Adapter>,
    targetRowHeightPx: Int,
) {
    grid.setTargetRowHeight(targetRowHeightPx)
}
