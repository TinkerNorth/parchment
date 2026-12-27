// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.gridview.GridView

private val gridHost = CollectionHost(::createGrid, ::applyGridColumns, ::releaseGrid)
private val controlledGridHost = CollectionHost(::createGrid, ::applyControlledGridColumns, ::releaseGrid)

/**
 * Hosts a Parchment [GridView] with a fixed [columns] count backed by [state].
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying grid cell views
 * @param columns positive fixed column count
 * @param state state store persisting the reading anchor
 * @param modifier layout modifier applied to the host
 */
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

/**
 * Hosts a controller-managed Parchment [GridView] with optional item callbacks.
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying grid cell views
 * @param columns positive fixed column count
 * @param controller single-owner controller attached to this grid
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 */
@Composable
public fun ParchmentGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    controller: ParchmentGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    controlledGridHost.Content(
        gridId,
        adapter,
        controller,
        ControlledGridConfig(columns, controller),
        modifier,
        callbacks,
    )
}

/**
 * Single-owner controller for [ParchmentGrid] supporting adaptive lane sizing, span lookups,
 * snap alignment, and stable-ID smooth scrolling.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var minLaneSizePx: Int? = null
    private var observedFixedColumns: Int = 0
    private var spanSizeLookup: GridSpanSizeLookup? = null
    private var snapAlignment: SnapAlignment? = null

    private val attachedGrid: GridView<*>?
        get() = attachedView as? GridView<*>

    /** Resolved active lane count of the attached grid, or `0` while detached. */
    public val resolvedLaneCount: Int
        get() = attachedGrid?.resolvedLaneCount ?: 0

    /**
     * Switches the attached grid to adaptive lane sizing with minimum lane width [minimumSizePx].
     *
     * @param minimumSizePx positive minimum lane size in pixels
     */
    public fun setMinLaneSize(minimumSizePx: Int) {
        require(minimumSizePx > 0) { "Minimum lane size must be positive" }
        minLaneSizePx = minimumSizePx
        if (attachedView == null) {
            observedFixedColumns = 0
        }
        attachedGrid?.setMinLaneSize(minimumSizePx)
    }

    /** Clears adaptive minimum lane sizing and restores the host's fixed column count. */
    public fun clearMinLaneSize() {
        minLaneSizePx = null
        val columns = observedFixedColumns
        if (columns > 0) {
            attachedGrid?.setFixedLaneCount(columns)
        }
    }

    /**
     * Configures or clears a variable [GridSpanSizeLookup] on the attached grid.
     *
     * @param lookup span lookup, or `null` for uniform 1-span cells
     */
    public fun setSpanSizeLookup(lookup: GridSpanSizeLookup?) {
        spanSizeLookup = lookup
        attachedGrid?.setSpanSizeLookup(lookup)
    }

    /**
     * Sets or clears snap alignment on the attached grid.
     *
     * @param alignment snap alignment rule, or `null` to disable snapping
     */
    public fun setSnapAlignment(alignment: SnapAlignment?) {
        snapAlignment = alignment
        attachedGrid?.setSnapAlignment(alignment)
    }

    /**
     * Starts an animated scroll to stable [itemId] using [alignment] (or the configured snap rule
     * when `null`) on the main looper and awaits its terminal [Outcome]. Returns `null` when
     * detached or when the grid rejects the request.
     *
     * Cancellation before main-thread dispatch skips the request. After submission, cancellation
     * stops only this wait.
     */
    public suspend fun smoothScrollToItemId(
        itemId: Long,
        alignment: SnapAlignment? = null,
    ): Outcome? =
        bridge.awaitScroll { receipt ->
            attachedGrid?.smoothScrollToItemId(itemId, alignment, receipt) == true
        }

    internal fun applyColumns(
        grid: GridView<*>,
        columns: Int,
    ) {
        val previousColumns = observedFixedColumns
        observedFixedColumns = columns
        if (previousColumns != 0 && previousColumns != columns) {
            minLaneSizePx = null
        }
        val adaptiveMin = minLaneSizePx
        if (adaptiveMin != null) {
            grid.setMinLaneSize(adaptiveMin)
        } else {
            grid.setFixedLaneCount(columns)
        }
    }

    internal fun applyGridSettings(view: AbstractAdapterView<*, *>) {
        val grid = view as? GridView<*> ?: return
        grid.setSpanSizeLookup(spanSizeLookup)
        grid.setSnapAlignment(snapAlignment)
    }
}

/**
 * Remembers a [ParchmentGridController] backed by a saveable [ShelfStateStore].
 *
 * @return remembered [ParchmentGridController]
 */
@Composable
public fun rememberParchmentGridController(): ParchmentGridController {
    val state = rememberShelfStateStore()
    return rememberParchmentGridController(state)
}

/**
 * Remembers a [ParchmentGridController] bound to an existing [state] store.
 *
 * @param state shared or hoisted [ShelfStateStore]
 * @return remembered [ParchmentGridController]
 */
@Composable
public fun rememberParchmentGridController(state: ShelfStateStore): ParchmentGridController {
    val controller = remember(state) { ParchmentGridController(state) }
    return controller
}

private fun createGrid(context: Context): GridView<Adapter> =
    View.inflate(context, R.layout.parchment_compose_grid, null).findViewById(R.id.parchment_compose_grid)

private fun applyGridColumns(
    grid: GridView<Adapter>,
    columns: Int,
) {
    grid.setFixedLaneCount(columns)
}

private fun applyControlledGridColumns(
    grid: GridView<Adapter>,
    config: ControlledGridConfig,
) {
    config.controller.applyColumns(grid, config.columns)
}

private fun releaseGrid(grid: GridView<Adapter>) {
    grid.setSpanSizeLookup(null)
    grid.setSnapAlignment(null)
    grid.setFixedLaneCount(1)
    releaseCollection(grid)
}

@Immutable
private data class ControlledGridConfig(
    val columns: Int,
    val controller: ParchmentGridController,
)
