// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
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

@Composable
public fun ParchmentMasonryGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    controller: ParchmentMasonryGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    masonryHost.Content(gridId, adapter, controller, columns, modifier, callbacks)
}

@Stable
public class ParchmentMasonryGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    public val laneCount: Int
        get() = (attachedView as? MasonryGridView<*>)?.laneCount ?: 0
}

@Composable
public fun rememberParchmentMasonryGridController(): ParchmentMasonryGridController {
    val state = rememberShelfStateStore()
    return rememberParchmentMasonryGridController(state)
}

@Composable
public fun rememberParchmentMasonryGridController(state: ShelfStateStore): ParchmentMasonryGridController {
    val controller = remember(state) { ParchmentMasonryGridController(state) }
    return controller
}

private fun createMasonryGrid(context: Context): MasonryGridView<Adapter> = MasonryGridView(context)

private fun applyMasonryColumns(
    grid: MasonryGridView<Adapter>,
    columns: Int,
) {
    grid.setFixedLaneCount(columns)
}
