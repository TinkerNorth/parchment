// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.adapterview.gridview.GridView

private val gridHost = CollectionHost(::createGrid, ::applyGridColumns)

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

@Composable
public fun ParchmentGrid(
    gridId: Long,
    adapter: Adapter,
    columns: Int,
    controller: ParchmentGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    gridHost.Content(gridId, adapter, controller, columns, modifier, callbacks)
}

@Stable
public class ParchmentGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private val attachedGrid: GridView<*>?
        get() = attachedView as? GridView<*>

    public val resolvedLaneCount: Int
        get() = attachedGrid?.resolvedLaneCount ?: 0

    public fun setMinLaneSize(minimumSizePx: Int) {
        require(minimumSizePx > 0) { "Minimum lane size must be positive" }
        attachedGrid?.setMinLaneSize(minimumSizePx)
    }

    public fun setSpanSizeLookup(lookup: GridSpanSizeLookup?) {
        attachedGrid?.setSpanSizeLookup(lookup)
    }

    public fun setSnapAlignment(alignment: SnapAlignment?) {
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
        withContext(Dispatchers.Main.immediate) {
            ensureActive()
            val grid = attachedGrid ?: return@withContext null
            val receipt = ControllerScrollReceipt()
            val accepted = grid.smoothScrollToItemId(itemId, alignment, receipt)
            if (accepted) receipt.result.await() else null
        }
}

@Composable
public fun rememberParchmentGridController(): ParchmentGridController {
    val state = rememberShelfStateStore()
    return rememberParchmentGridController(state)
}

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
