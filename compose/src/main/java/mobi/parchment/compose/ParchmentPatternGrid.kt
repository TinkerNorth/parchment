// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.annotation.MainThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup

private val patternHost = CollectionHost(::createPatternGrid, ::applyPatternLayout, ::releasePatternGrid)

/**
 * Hosts a Parchment [GridPatternView] laid out by [layout] and backed by [state].
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying tile views
 * @param layout repeating mosaic or grid section layout definition
 * @param state state store persisting the reading anchor
 * @param modifier layout modifier applied to the host
 */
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

/**
 * Hosts a controller-managed Parchment [GridPatternView] laid out by [layout].
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying tile views
 * @param layout repeating mosaic or grid section layout definition
 * @param controller single-owner controller attached to this pattern grid
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 */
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

/**
 * Single-owner controller for [ParchmentPatternGrid] adding snap alignment and stable-ID smooth
 * scrolling.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentPatternGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var snapAlignment: SnapAlignment? = null

    private val attachedPatternGrid: GridPatternView<*>?
        get() = attachedView as? GridPatternView<*>

    /**
     * Sets or clears snap alignment on the attached pattern grid.
     *
     * @param alignment snap alignment rule, or `null` to disable snapping
     */
    @MainThread
    public fun setSnapAlignment(alignment: SnapAlignment?) {
        snapAlignment = alignment
        attachedPatternGrid?.setSnapAlignment(alignment)
    }

    /**
     * Starts an animated scroll to stable [itemId] using [alignment] (or the configured snap rule
     * when `null`) on the main looper and awaits its terminal [Outcome]. Returns `null` when
     * detached or when the pattern grid rejects the request.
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
            attachedPatternGrid?.smoothScrollToItemId(itemId, alignment, receipt) == true
        }

    internal fun applyPatternSettings(view: AbstractAdapterView<*, *>) {
        val grid = view as? GridPatternView<*> ?: return
        grid.setSnapAlignment(snapAlignment)
    }
}

/**
 * Remembers a [ParchmentPatternGridController] backed by a saveable [ShelfStateStore].
 *
 * @return remembered [ParchmentPatternGridController]
 */
@Composable
public fun rememberParchmentPatternGridController(): ParchmentPatternGridController {
    val state = rememberShelfStateStore()
    return rememberParchmentPatternGridController(state)
}

/**
 * Remembers a [ParchmentPatternGridController] bound to an existing [state] store.
 *
 * @param state shared or hoisted [ShelfStateStore]
 * @return remembered [ParchmentPatternGridController]
 */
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
    grid.setSnapAlignment(null)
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
