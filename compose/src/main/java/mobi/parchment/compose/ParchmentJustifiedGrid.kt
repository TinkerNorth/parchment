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

@Composable
public fun ParchmentJustifiedGrid(
    gridId: Long,
    adapter: Adapter,
    targetRowHeightPx: Int,
    controller: ParchmentJustifiedGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    justifiedHost.Content(gridId, adapter, controller, targetRowHeightPx, modifier, callbacks)
}

@Stable
public class ParchmentJustifiedGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    public val targetRowHeightPx: Int
        get() = (attachedView as? JustifiedGridView<*>)?.targetRowHeight ?: 0
}

@Composable
public fun rememberParchmentJustifiedGridController(): ParchmentJustifiedGridController {
    val state = rememberShelfStateStore()
    return rememberParchmentJustifiedGridController(state)
}

@Composable
public fun rememberParchmentJustifiedGridController(state: ShelfStateStore): ParchmentJustifiedGridController {
    val controller = remember(state) { ParchmentJustifiedGridController(state) }
    return controller
}

private fun createJustifiedGrid(context: Context): JustifiedGridView<Adapter> = JustifiedGridView(context)

private fun applyRowHeight(
    grid: JustifiedGridView<Adapter>,
    targetRowHeightPx: Int,
) {
    grid.setTargetRowHeight(targetRowHeightPx)
}
