// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.ViewGroup
import android.widget.Adapter
import androidx.annotation.MainThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import mobi.parchment.compose.internal.CollectionHost
import mobi.parchment.compose.internal.releaseCollection
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.Orientation
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.gridview.GridView

private val gridHost =
    CollectionHost<GridView<Adapter>, Int, ParchmentGridController>(
        create = ::createGrid,
        configure = ::applyGridColumns,
        configureControlled = { controller, grid, columns -> controller.applyColumns(grid, columns) },
        release = ::releaseGrid,
    )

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
    require(columns > 0) { "Column count must be positive." }
    gridHost.Content(gridId, adapter, state, columns, modifier)
}

/**
 * Hosts a controller-managed Parchment [GridView] with optional item callbacks and same-axis
 * nested scroll handoff.
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying grid cell views
 * @param columns positive fixed column count
 * @param controller single-owner controller attached to this grid
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 * @param nestedScroll opt-in same-axis nested drag/fling sharing mode
 */
@Composable
public fun ParchmentGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    controller: ParchmentGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    nestedScroll: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
) {
    require(columns > 0) { "Column count must be positive." }
    gridHost.Content(gridId, adapter, controller, columns, modifier, callbacks, nestedScroll)
}

/**
 * Single-owner controller for [ParchmentGrid] supporting adaptive lane sizing, span lookups,
 * snap alignment, logical direction, and stable-ID smooth scrolling.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var minLaneSizePxValue: Int? by mutableStateOf(null)
    private var observedFixedColumns: Int = 0
    private var spanSizeLookupValue by mutableStateOf<GridSpanSizeLookup?>(null, referentialEqualityPolicy())
    private var snapAlignmentValue by mutableStateOf<SnapAlignment?>(null, referentialEqualityPolicy())
    private var useLogicalDirectionValue: Boolean by mutableStateOf(false)
    private var resolvedLaneCountState: Int by mutableIntStateOf(0)

    private val attachedGrid: GridView<*>?
        get() = attachedView as? GridView<*>

    /** Snapshot-backed resolved active lane count of the attached grid, or `0` while detached. */
    public val resolvedLaneCount: Int
        get() = resolvedLaneCountState

    /**
     * Positive adaptive minimum lane size in pixels applied to the attached grid, or `null` to
     * use the host's fixed column count.
     */
    @set:MainThread
    public var minLaneSizePx: Int?
        get() = minLaneSizePxValue
        set(value) {
            if (value != null) {
                require(value > 0) { "Minimum lane size must be positive" }
                minLaneSizePxValue = value
                if (attachedView == null) {
                    observedFixedColumns = 0
                }
                val grid = attachedGrid ?: return
                grid.setMinLaneSize(value)
                syncViewState(grid)
                bridge.schedulePostLayoutSync(grid)
            } else {
                minLaneSizePxValue = null
                val columns = observedFixedColumns
                val grid = attachedGrid ?: return
                if (columns > 0) {
                    grid.setFixedLaneCount(columns)
                    syncViewState(grid)
                    bridge.schedulePostLayoutSync(grid)
                }
            }
        }

    /**
     * Variable [GridSpanSizeLookup] applied to the attached grid, or `null` for uniform 1-span
     * cells.
     */
    @set:MainThread
    public var spanSizeLookup: GridSpanSizeLookup?
        get() = spanSizeLookupValue
        set(value) {
            spanSizeLookupValue = value
            attachedGrid?.setSpanSizeLookup(value)
        }

    /**
     * Reading-line snap alignment applied to the attached grid, or `null` to restore the default
     * snap rule.
     */
    @set:MainThread
    public var snapAlignment: SnapAlignment?
        get() = snapAlignmentValue
        set(value) {
            snapAlignmentValue = value
            attachedGrid?.setSnapAlignment(value)
        }

    /**
     * Whether horizontal progression and reading lines mirror in RTL layouts, retained across
     * reattachments.
     */
    @set:MainThread
    public var useLogicalDirection: Boolean
        get() = useLogicalDirectionValue
        set(value) {
            useLogicalDirectionValue = value
            attachedGrid?.setUseLogicalDirection(value)
        }

    /**
     * Starts an animated scroll to stable [itemId] using [alignment] (or the configured snap rule
     * when `null`) on the main looper and awaits its terminal [Outcome]. Returns `null` when
     * detached or when the grid rejects the request.
     *
     * Cancellation before main-thread dispatch skips the request. After submission, cancellation
     * stops only this wait.
     *
     * @param itemId stable adapter item ID
     * @param alignment optional snap alignment overriding the configured rule for this scroll
     * @return terminal scroll [Outcome], or `null` when detached or rejected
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
            minLaneSizePxValue = null
        }
        val adaptiveMin = minLaneSizePxValue
        if (adaptiveMin != null) {
            grid.setMinLaneSize(adaptiveMin)
        } else {
            grid.setFixedLaneCount(columns)
        }
        syncViewState(grid)
        bridge.schedulePostLayoutSync(grid)
    }

    override fun applyViewSettings(view: AbstractAdapterView<*, *>) {
        val grid = view as? GridView<*> ?: return
        grid.setSpanSizeLookup(spanSizeLookupValue)
        grid.setSnapAlignment(snapAlignmentValue)
        grid.setUseLogicalDirection(useLogicalDirectionValue)
    }

    override fun resetViewSettings(view: AbstractAdapterView<*, *>) {
        val grid = view as? GridView<*> ?: return
        grid.setSpanSizeLookup(null)
        grid.setSnapAlignment(null)
        grid.setUseLogicalDirection(false)
        grid.setFixedLaneCount(1)
    }

    override fun syncViewState(view: AbstractAdapterView<*, *>) {
        val grid = view as? GridView<*> ?: return
        resolvedLaneCountState = grid.resolvedLaneCount
    }

    override fun clearViewState() {
        resolvedLaneCountState = 0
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
    GridView<Adapter>(context, Orientation.vertical, SnapPosition.onScreen).apply {
        isSaveEnabled = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

private fun applyGridColumns(
    grid: GridView<Adapter>,
    columns: Int,
) {
    grid.setFixedLaneCount(columns)
}

private fun releaseGrid(grid: GridView<Adapter>) {
    grid.setSpanSizeLookup(null)
    grid.setSnapAlignment(null)
    grid.setUseLogicalDirection(false)
    grid.setFixedLaneCount(1)
    releaseCollection(grid)
}
