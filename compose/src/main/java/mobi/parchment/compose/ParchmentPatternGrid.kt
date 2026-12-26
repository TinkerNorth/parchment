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
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup

private val patternHost = CollectionHost(::createPatternGrid, ::applyPatternLayout, ::releasePatternGrid)

@Composable
public fun ParchmentPatternGrid(
    gridId: Long,
    adapter: Adapter,
    layout: SectionLayout,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    patternHost.Content(gridId, adapter, state, layout, modifier)
}

@Composable
public fun ParchmentPatternGrid(
    gridId: Long,
    adapter: Adapter,
    layout: SectionLayout,
    controller: ParchmentPatternGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    patternHost.Content(gridId, adapter, controller, layout, modifier, callbacks)
}

@Stable
public class ParchmentPatternGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private val attachedPatternGrid: GridPatternView<*>?
        get() = attachedView as? GridPatternView<*>

    public fun setSnapAlignment(alignment: SnapAlignment?) {
        attachedPatternGrid?.setSnapAlignment(alignment)
    }

    /**
     * Starts an animated scroll to stable [itemId] using [alignment] (or the configured snap rule
     * when `null`) on the main looper and awaits its terminal [Outcome]. Returns `null` when
     * detached or when the pattern grid rejects the request.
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
            val grid = attachedPatternGrid ?: return@withContext null
            val receipt = ControllerScrollReceipt()
            val accepted = grid.smoothScrollToItemId(itemId, alignment, receipt)
            if (accepted) receipt.result.await() else null
        }
}

@Composable
public fun rememberParchmentPatternGridController(): ParchmentPatternGridController {
    val state = rememberShelfStateStore()
    return rememberParchmentPatternGridController(state)
}

@Composable
public fun rememberParchmentPatternGridController(state: ShelfStateStore): ParchmentPatternGridController {
    val controller = remember(state) { ParchmentPatternGridController(state) }
    return controller
}

private fun createPatternGrid(context: Context): GridPatternView<Adapter> =
    View
        .inflate(context, R.layout.parchment_compose_pattern_grid, null)
        .findViewById(R.id.parchment_compose_pattern_grid)

private fun releasePatternGrid(grid: GridPatternView<Adapter>) {
    releaseCollection(grid)
    grid.setSectionLayoutLookup(null)
    grid.setTag(R.id.parchment_compose_pattern_grid, null)
}

private fun applyPatternLayout(
    grid: GridPatternView<Adapter>,
    layout: SectionLayout,
) {
    if (grid.getTag(R.id.parchment_compose_pattern_grid) !== layout) {
        grid.setSectionLayoutLookup(PatternPolicy(layout))
        grid.setTag(R.id.parchment_compose_pattern_grid, layout)
    }
}

private class PatternPolicy(
    private val layout: SectionLayout,
) : SectionLayoutLookup<Adapter> {
    override fun layoutFor(child: Adapter): SectionLayout = layout
}
