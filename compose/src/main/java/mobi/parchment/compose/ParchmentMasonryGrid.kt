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
import mobi.parchment.compose.internal.CollectionHost
import mobi.parchment.compose.internal.releaseCollection
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView

private val masonryHost =
    CollectionHost<MasonryGridView<Adapter>, Int, ParchmentMasonryGridController>(
        create = ::createMasonryGrid,
        configure = ::applyMasonryColumns,
        release = ::releaseMasonryGrid,
    )

/**
 * Hosts a Parchment [MasonryGridView] with [columns] lanes backed by [state].
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying views and optional [mobi.parchment.widget.adapterview.ItemAspectRatios]
 * @param columns positive fixed lane count
 * @param state state store persisting the reading anchor
 * @param modifier layout modifier applied to the host
 */
@Composable
public fun ParchmentMasonryGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    require(columns > 0) { "Column count must be positive." }
    masonryHost.Content(gridId, adapter, state, columns, modifier)
}

/**
 * Hosts a controller-managed Parchment [MasonryGridView] with [columns] lanes, optional item
 * callbacks, and same-axis nested scroll handoff.
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying views and optional [mobi.parchment.widget.adapterview.ItemAspectRatios]
 * @param columns positive fixed lane count
 * @param controller single-owner controller attached to this masonry grid
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 * @param nestedScroll opt-in same-axis nested drag/fling sharing mode
 */
@Composable
public fun ParchmentMasonryGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    controller: ParchmentMasonryGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    nestedScroll: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
) {
    require(columns > 0) { "Column count must be positive." }
    masonryHost.Content(gridId, adapter, controller, columns, modifier, callbacks, nestedScroll)
}

/**
 * Single-owner controller for [ParchmentMasonryGrid] exposing the snapshot-backed active lane count.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentMasonryGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var laneCountState: Int by mutableIntStateOf(0)

    /** Snapshot-backed active lane count of the attached masonry grid, or `0` while detached. */
    public val laneCount: Int
        get() = laneCountState

    override fun syncViewState(view: AbstractAdapterView<*, *>) {
        val grid = view as? MasonryGridView<*> ?: return
        laneCountState = grid.laneCount
    }

    override fun clearViewState() {
        laneCountState = 0
    }
}

/**
 * Remembers a [ParchmentMasonryGridController] backed by a saveable [ShelfStateStore].
 *
 * @return remembered [ParchmentMasonryGridController]
 */
@Composable
public fun rememberParchmentMasonryGridController(): ParchmentMasonryGridController {
    val state = rememberShelfStateStore()
    return rememberParchmentMasonryGridController(state)
}

/**
 * Remembers a [ParchmentMasonryGridController] bound to an existing [state] store.
 *
 * @param state shared or hoisted [ShelfStateStore]
 * @return remembered [ParchmentMasonryGridController]
 */
@Composable
public fun rememberParchmentMasonryGridController(state: ShelfStateStore): ParchmentMasonryGridController {
    val controller = remember(state) { ParchmentMasonryGridController(state) }
    return controller
}

private fun createMasonryGrid(context: Context): MasonryGridView<Adapter> =
    MasonryGridView<Adapter>(context).apply {
        isSaveEnabled = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

private fun applyMasonryColumns(
    grid: MasonryGridView<Adapter>,
    columns: Int,
) {
    grid.setFixedLaneCount(columns)
}

private fun releaseMasonryGrid(grid: MasonryGridView<Adapter>) {
    grid.setFixedLaneCount(1)
    releaseCollection(grid)
}
