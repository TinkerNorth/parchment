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
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup
import java.util.WeakHashMap

private val patternHost =
    CollectionHost<GridPatternView<Adapter>, SectionLayout, ParchmentPatternGridController>(
        create = ::createPatternGrid,
        configure = ::applyPatternLayout,
        release = ::releasePatternGrid,
    )

private val appliedPatternLayouts = WeakHashMap<GridPatternView<*>, SectionLayout>()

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
 * Hosts a controller-managed Parchment [GridPatternView] laid out by [layout] with optional item
 * callbacks and same-axis nested scroll handoff.
 *
 * @param gridId stable state key for reading position restoration
 * @param adapter adapter supplying tile views
 * @param layout repeating mosaic or grid section layout definition
 * @param controller single-owner controller attached to this pattern grid
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 * @param nestedScroll opt-in same-axis nested drag/fling sharing mode
 */
@Composable
public fun ParchmentPatternGrid(
    gridId: Long,
    adapter: Adapter,
    layout: SectionLayout,
    controller: ParchmentPatternGridController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    nestedScroll: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
) {
    patternHost.Content(gridId, adapter, controller, layout, modifier, callbacks, nestedScroll)
}

/**
 * Single-owner controller for [ParchmentPatternGrid] adding snap alignment, logical direction, and
 * stable-ID smooth scrolling.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentPatternGridController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var snapAlignmentValue by mutableStateOf<SnapAlignment?>(null, referentialEqualityPolicy())
    private var useLogicalDirectionValue: Boolean by mutableStateOf(false)

    private val attachedPatternGrid: GridPatternView<*>?
        get() = attachedView as? GridPatternView<*>

    /**
     * Reading-line snap alignment applied to the attached pattern grid, or `null` to restore the
     * default snap rule.
     */
    @set:MainThread
    public var snapAlignment: SnapAlignment?
        get() = snapAlignmentValue
        set(value) {
            snapAlignmentValue = value
            attachedPatternGrid?.setSnapAlignment(value)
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
            attachedPatternGrid?.setUseLogicalDirection(value)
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

    override fun applyViewSettings(view: AbstractAdapterView<*, *>) {
        val grid = view as? GridPatternView<*> ?: return
        grid.setSnapAlignment(snapAlignmentValue)
        grid.setUseLogicalDirection(useLogicalDirectionValue)
    }

    override fun resetViewSettings(view: AbstractAdapterView<*, *>) {
        val grid = view as? GridPatternView<*> ?: return
        grid.setSnapAlignment(null)
        grid.setUseLogicalDirection(false)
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
    GridPatternView<Adapter>(context, Orientation.vertical, SnapPosition.onScreen).apply {
        isSaveEnabled = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

private fun releasePatternGrid(grid: GridPatternView<Adapter>) {
    grid.setSnapAlignment(null)
    grid.setUseLogicalDirection(false)
    releaseCollection(grid)
    grid.setSectionLayoutLookup(null)
    appliedPatternLayouts.remove(grid)
}

private fun applyPatternLayout(
    grid: GridPatternView<Adapter>,
    layout: SectionLayout,
) {
    if (appliedPatternLayouts[grid] !== layout) {
        grid.setSectionLayoutLookup(PatternPolicy(layout))
        appliedPatternLayouts[grid] = layout
    }
}

private class PatternPolicy(
    private val layout: SectionLayout,
) : SectionLayoutLookup<Adapter> {
    override fun layoutFor(child: Adapter): SectionLayout = layout
}
