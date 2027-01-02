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
import mobi.parchment.widget.adapterview.listview.ListView

private val listHost =
    CollectionHost<ListView<Adapter>, Unit, ParchmentListController>(
        create = ::createList,
        release = ::releaseList,
    )

/**
 * Hosts a vertical Parchment [ListView] backed by [state].
 *
 * @param listId stable state key for reading position restoration
 * @param adapter adapter supplying row views and optional stable IDs
 * @param state state store persisting the reading anchor
 * @param modifier layout modifier applied to the host
 */
@Composable
public fun ParchmentList(
    listId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    listHost.Content(listId, adapter, state, Unit, modifier)
}

/**
 * Hosts a controller-managed vertical Parchment [ListView] with optional item callbacks and
 * same-axis nested scroll handoff.
 *
 * @param listId stable state key for reading position restoration
 * @param adapter adapter supplying row views and optional stable IDs
 * @param controller single-owner controller attached to this list
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 * @param nestedScroll opt-in same-axis nested drag/fling sharing mode
 */
@Composable
public fun ParchmentList(
    listId: Long,
    adapter: Adapter,
    controller: ParchmentListController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    nestedScroll: ParchmentNestedScroll = ParchmentNestedScroll.NONE,
) {
    listHost.Content(listId, adapter, controller, Unit, modifier, callbacks, nestedScroll)
}

/**
 * Single-owner controller for [ParchmentList] adding tail-follow, snap alignment, logical
 * direction, and stable-ID smooth scrolling.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentListController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var followTailThresholdPxValue: Int? by mutableStateOf(null)
    private var snapAlignmentValue by mutableStateOf<SnapAlignment?>(null, referentialEqualityPolicy())
    private var useLogicalDirectionValue: Boolean by mutableStateOf(false)

    private val attachedList: ListView<*>?
        get() = attachedView as? ListView<*>

    /**
     * Nonnegative tail-follow threshold in pixels applied to the attached list, or `null` when
     * tail-follow is disabled.
     */
    @set:MainThread
    public var followTailThresholdPx: Int?
        get() = followTailThresholdPxValue
        set(value) {
            if (value != null) {
                require(value >= 0) { "The follow distance must be nonnegative." }
                followTailThresholdPxValue = value
                attachedList?.setFollowTailThreshold(value)
            } else {
                followTailThresholdPxValue = null
                attachedList?.clearFollowTailThreshold()
            }
        }

    /**
     * Reading-line snap alignment applied to the attached list, or `null` to restore the default
     * snap rule.
     */
    @set:MainThread
    public var snapAlignment: SnapAlignment?
        get() = snapAlignmentValue
        set(value) {
            snapAlignmentValue = value
            attachedList?.setSnapAlignment(value)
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
            attachedList?.setUseLogicalDirection(value)
        }

    /**
     * Starts an animated scroll to stable [itemId] using [alignment] (or the configured snap rule
     * when `null`) on the main looper and awaits its terminal [Outcome]. Returns `null` when
     * detached or when the list rejects the request.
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
            attachedList?.smoothScrollToItemId(itemId, alignment, receipt) == true
        }

    override fun applyViewSettings(view: AbstractAdapterView<*, *>) {
        val list = view as? ListView<*> ?: return
        val threshold = followTailThresholdPxValue
        if (threshold != null) {
            list.setFollowTailThreshold(threshold)
        } else {
            list.clearFollowTailThreshold()
        }
        list.setSnapAlignment(snapAlignmentValue)
        list.setUseLogicalDirection(useLogicalDirectionValue)
    }

    override fun resetViewSettings(view: AbstractAdapterView<*, *>) {
        val list = view as? ListView<*> ?: return
        list.clearFollowTailThreshold()
        list.setSnapAlignment(null)
        list.setUseLogicalDirection(false)
    }
}

/**
 * Remembers a [ParchmentListController] backed by a saveable [ShelfStateStore].
 *
 * @return remembered [ParchmentListController]
 */
@Composable
public fun rememberParchmentListController(): ParchmentListController {
    val state = rememberShelfStateStore()
    return rememberParchmentListController(state)
}

/**
 * Remembers a [ParchmentListController] bound to an existing [state] store.
 *
 * @param state shared or hoisted [ShelfStateStore]
 * @return remembered [ParchmentListController]
 */
@Composable
public fun rememberParchmentListController(state: ShelfStateStore): ParchmentListController {
    val controller = remember(state) { ParchmentListController(state) }
    return controller
}

private fun createList(context: Context): ListView<Adapter> =
    ListView<Adapter>(context, Orientation.vertical, SnapPosition.onScreen).apply {
        isSaveEnabled = false
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

private fun releaseList(list: ListView<Adapter>) {
    list.clearFollowTailThreshold()
    list.setSnapAlignment(null)
    list.setUseLogicalDirection(false)
    releaseCollection(list)
}
