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
import mobi.parchment.widget.adapterview.listview.ListView

private const val NO_FOLLOW_TAIL = -1

private val listHost = CollectionHost<ListView<Adapter>, Unit>(::createList, release = ::releaseList)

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
 * Single-owner controller for [ParchmentList] adding tail-follow, snap alignment, and stable-ID
 * smooth scrolling.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentListController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var followTailThresholdPx: Int = NO_FOLLOW_TAIL
    private var snapAlignment: SnapAlignment? = null

    private val attachedList: ListView<*>?
        get() = attachedView as? ListView<*>

    /**
     * Enables tail-follow within [distancePx] pixels of the trailing edge on the attached list.
     *
     * @param distancePx nonnegative threshold in pixels
     */
    @MainThread
    public fun setFollowTailThreshold(distancePx: Int) {
        require(distancePx >= 0) { "The follow distance must be nonnegative." }
        followTailThresholdPx = distancePx
        attachedList?.setFollowTailThreshold(distancePx)
    }

    /** Disables tail-follow on the attached list. */
    @MainThread
    public fun clearFollowTailThreshold() {
        followTailThresholdPx = NO_FOLLOW_TAIL
        attachedList?.clearFollowTailThreshold()
    }

    /**
     * Sets or clears snap alignment on the attached list.
     *
     * @param alignment snap alignment rule, or `null` to disable snapping
     */
    @MainThread
    public fun setSnapAlignment(alignment: SnapAlignment?) {
        snapAlignment = alignment
        attachedList?.setSnapAlignment(alignment)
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

    internal fun applyListSettings(view: AbstractAdapterView<*, *>) {
        val list = view as? ListView<*> ?: return
        if (followTailThresholdPx >= 0) {
            list.setFollowTailThreshold(followTailThresholdPx)
        } else {
            list.clearFollowTailThreshold()
        }
        list.setSnapAlignment(snapAlignment)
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
    View.inflate(context, R.layout.parchment_compose_list, null).findViewById(R.id.parchment_compose_list)

private fun releaseList(list: ListView<Adapter>) {
    list.clearFollowTailThreshold()
    list.setSnapAlignment(null)
    releaseCollection(list)
}
