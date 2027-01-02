// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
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
import mobi.parchment.widget.adapterview.listview.ListView

private val shelfHost =
    CollectionHost<ListView<Adapter>, Unit, ParchmentShelfController>(
        create = ::createShelf,
        release = ::releaseShelf,
        resolveAxis = { View.SCROLL_AXIS_HORIZONTAL },
    )

/**
 * Hosts a horizontal Parchment shelf ([ListView]) backed by [state].
 *
 * @param shelfId stable state key for reading position restoration
 * @param adapter adapter supplying horizontal item views
 * @param state state store persisting the shelf reading anchor
 * @param modifier layout modifier applied to the host
 */
@Composable
public fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    shelfHost.Content(shelfId, adapter, state, Unit, modifier)
}

/**
 * Hosts a controller-managed horizontal Parchment shelf ([ListView]) with optional item callbacks
 * and same-axis nested scroll handoff.
 *
 * @param shelfId stable state key for reading position restoration
 * @param adapter adapter supplying horizontal item views
 * @param controller single-owner controller attached to this shelf
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 * @param nestedScroll opt-in same-axis nested drag/fling sharing mode
 */
@Composable
public fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    controller: ParchmentShelfController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    nestedScroll: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
) {
    shelfHost.Content(shelfId, adapter, controller, Unit, modifier, callbacks, nestedScroll)
}

/**
 * Single-owner controller for a horizontal [ParchmentShelf] adding tail-follow, snap alignment,
 * logical RTL direction, and stable-ID smooth scrolling.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentShelfController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var followTailThresholdPxValue: Int? by mutableStateOf(null)
    private var snapAlignmentValue by mutableStateOf<SnapAlignment?>(null, referentialEqualityPolicy())
    private var useLogicalDirectionValue: Boolean by mutableStateOf(false)

    private val attachedShelf: ListView<*>?
        get() = attachedView as? ListView<*>

    /**
     * Nonnegative tail-follow threshold in pixels applied to the attached shelf, or `null` when
     * tail-follow is disabled.
     */
    @set:MainThread
    public var followTailThresholdPx: Int?
        get() = followTailThresholdPxValue
        set(value) {
            if (value != null) {
                require(value >= 0) { "The follow distance must be nonnegative." }
                followTailThresholdPxValue = value
                attachedShelf?.setFollowTailThreshold(value)
            } else {
                followTailThresholdPxValue = null
                attachedShelf?.clearFollowTailThreshold()
            }
        }

    /**
     * Reading-line snap alignment applied to the attached shelf, or `null` to restore the default
     * snap rule.
     */
    @set:MainThread
    public var snapAlignment: SnapAlignment?
        get() = snapAlignmentValue
        set(value) {
            snapAlignmentValue = value
            attachedShelf?.setSnapAlignment(value)
        }

    /**
     * Whether horizontal item progression and reading lines follow the host's layout direction in
     * RTL layouts, retained across reattachments.
     */
    @set:MainThread
    public var useLogicalDirection: Boolean
        get() = useLogicalDirectionValue
        set(value) {
            useLogicalDirectionValue = value
            attachedShelf?.setUseLogicalDirection(value)
        }

    /**
     * Starts an animated scroll to stable [itemId] using [alignment] (or the configured snap rule
     * when `null`) on the main looper and awaits its terminal [Outcome]. Returns `null` when
     * detached or when the shelf rejects the request.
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
            attachedShelf?.smoothScrollToItemId(itemId, alignment, receipt) == true
        }

    override fun applyViewSettings(view: AbstractAdapterView<*, *>) {
        val shelf = view as? ListView<*> ?: return
        val threshold = followTailThresholdPxValue
        if (threshold != null) {
            shelf.setFollowTailThreshold(threshold)
        } else {
            shelf.clearFollowTailThreshold()
        }
        shelf.setSnapAlignment(snapAlignmentValue)
        shelf.setUseLogicalDirection(useLogicalDirectionValue)
    }

    override fun resetViewSettings(view: AbstractAdapterView<*, *>) {
        val shelf = view as? ListView<*> ?: return
        shelf.clearFollowTailThreshold()
        shelf.setSnapAlignment(null)
        shelf.setUseLogicalDirection(false)
    }
}

/**
 * Remembers a [ParchmentShelfController] backed by a saveable [ShelfStateStore].
 *
 * @return remembered [ParchmentShelfController]
 */
@Composable
public fun rememberParchmentShelfController(): ParchmentShelfController {
    val state = rememberShelfStateStore()
    return rememberParchmentShelfController(state)
}

/**
 * Remembers a [ParchmentShelfController] bound to an existing [state] store.
 *
 * @param state shared or hoisted [ShelfStateStore]
 * @return remembered [ParchmentShelfController]
 */
@Composable
public fun rememberParchmentShelfController(state: ShelfStateStore): ParchmentShelfController {
    val controller = remember(state) { ParchmentShelfController(state) }
    return controller
}

private fun createShelf(context: Context): ListView<Adapter> =
    ListView<Adapter>(context, Orientation.horizontal, SnapPosition.onScreen).apply {
        isSaveEnabled = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

private fun releaseShelf(shelf: ListView<Adapter>) {
    shelf.clearFollowTailThreshold()
    shelf.setSnapAlignment(null)
    shelf.setUseLogicalDirection(false)
    releaseCollection(shelf)
}
