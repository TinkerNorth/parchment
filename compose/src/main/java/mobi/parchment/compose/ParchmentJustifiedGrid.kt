// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.ViewGroup
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.justifiedgridview.JustifiedGridView

private val justifiedHost = CollectionHost(::createJustifiedGrid, ::applyRowHeight)

/**
 * Hosts a Parchment [JustifiedGridView] with pixel [targetRowHeightPx] backed by [state].
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying views and optional [mobi.parchment.widget.adapterview.ItemAspectRatios]
 * @param targetRowHeightPx positive target row height in pixels
 * @param state state store persisting the reading anchor
 * @param modifier layout modifier applied to the host
 */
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

/**
 * Hosts a controller-managed Parchment [JustifiedGridView] with pixel [targetRowHeightPx].
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying views and optional [mobi.parchment.widget.adapterview.ItemAspectRatios]
 * @param targetRowHeightPx positive target row height in pixels
 * @param controller single-owner controller attached to this justified grid
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 */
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

/**
 * Single-owner controller for [ParchmentJustifiedGrid] exposing the snapshot-backed active target
 * row height.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentJustifiedGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var targetRowHeightPxState: Int by mutableIntStateOf(0)

    /** Snapshot-backed active target row height in pixels of the attached justified grid, or `0` while detached. */
    public val targetRowHeightPx: Int
        get() = targetRowHeightPxState

    override fun syncViewState(view: AbstractAdapterView<*, *>) {
        val grid = view as? JustifiedGridView<*> ?: return
        targetRowHeightPxState = grid.targetRowHeight
    }

    override fun clearViewState() {
        targetRowHeightPxState = 0
    }
}

/**
 * Remembers a [ParchmentJustifiedGridController] backed by a saveable [ShelfStateStore].
 *
 * @return remembered [ParchmentJustifiedGridController]
 */
@Composable
public fun rememberParchmentJustifiedGridController(): ParchmentJustifiedGridController {
    val state = rememberShelfStateStore()
    return rememberParchmentJustifiedGridController(state)
}

/**
 * Remembers a [ParchmentJustifiedGridController] bound to an existing [state] store.
 *
 * @param state shared or hoisted [ShelfStateStore]
 * @return remembered [ParchmentJustifiedGridController]
 */
@Composable
public fun rememberParchmentJustifiedGridController(state: ShelfStateStore): ParchmentJustifiedGridController {
    val controller = remember(state) { ParchmentJustifiedGridController(state) }
    return controller
}

private fun createJustifiedGrid(context: Context): JustifiedGridView<Adapter> =
    JustifiedGridView<Adapter>(context).apply {
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

private fun applyRowHeight(
    grid: JustifiedGridView<Adapter>,
    targetRowHeightPx: Int,
) {
    grid.setTargetRowHeight(targetRowHeightPx)
}
