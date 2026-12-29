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

private const val NO_SHELF_FOLLOW_TAIL = -1

private val shelfHost =
    CollectionHost<ListView<Adapter>, Unit>(
        create = ::createShelf,
        release = ::releaseShelf,
        nestedScrollAxis = View.SCROLL_AXIS_HORIZONTAL,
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
 * Binary-compatibility overload forwarding precompiled callers to the [ParchmentShelf] overload
 * supporting `nestedScroll`.
 *
 * @param shelfId stable state key for reading position restoration
 * @param adapter adapter supplying horizontal item views
 * @param controller single-owner controller attached to this shelf
 * @param modifier layout modifier applied to the host
 * @param callbacks optional item click, long-click, and multi-select callbacks
 */
@Deprecated(
    message = "Binary compatibility overload for callers compiled before nestedScroll was added.",
    level = DeprecationLevel.HIDDEN,
)
@Composable
public fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    controller: ParchmentShelfController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    ParchmentShelf(
        shelfId = shelfId,
        adapter = adapter,
        controller = controller,
        modifier = modifier,
        callbacks = callbacks,
        nestedScroll = ParchmentNestedScroll.NONE,
    )
}

/**
 * Single-owner controller for a horizontal [ParchmentShelf] adding tail-follow, snap alignment,
 * and stable-ID smooth scrolling.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentShelfController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var followTailThresholdPx: Int = NO_SHELF_FOLLOW_TAIL
    private var snapAlignment: SnapAlignment? = null
    private var useLogicalDirection: Boolean = false

    private val attachedShelf: ListView<*>?
        get() = attachedView as? ListView<*>

    /**
     * Enables tail-follow within [distancePx] pixels of the trailing edge on the attached shelf.
     *
     * @param distancePx nonnegative threshold in pixels
     */
    @MainThread
    public fun setFollowTailThreshold(distancePx: Int) {
        require(distancePx >= 0) { "The follow distance must be nonnegative." }
        followTailThresholdPx = distancePx
        attachedShelf?.setFollowTailThreshold(distancePx)
    }

    /** Disables tail-follow on the attached shelf. */
    @MainThread
    public fun clearFollowTailThreshold() {
        followTailThresholdPx = NO_SHELF_FOLLOW_TAIL
        attachedShelf?.clearFollowTailThreshold()
    }

    /**
     * Sets or clears snap alignment on the attached shelf.
     *
     * @param alignment snap alignment rule, or `null` to disable snapping
     */
    @MainThread
    public fun setSnapAlignment(alignment: SnapAlignment?) {
        snapAlignment = alignment
        attachedShelf?.setSnapAlignment(alignment)
    }

    /**
     * Configures whether horizontal item progression and reading lines follow the host's layout
     * direction in RTL layouts, retaining [enabled] across reattachments.
     *
     * @param enabled `true` to mirror horizontal progression in RTL layouts
     */
    @MainThread
    public fun setUseLogicalDirection(enabled: Boolean) {
        useLogicalDirection = enabled
        attachedShelf?.setUseLogicalDirection(enabled)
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

    internal fun applyShelfSettings(view: AbstractAdapterView<*, *>) {
        val shelf = view as? ListView<*> ?: return
        if (followTailThresholdPx >= 0) {
            shelf.setFollowTailThreshold(followTailThresholdPx)
        } else {
            shelf.clearFollowTailThreshold()
        }
        shelf.setSnapAlignment(snapAlignment)
        shelf.setUseLogicalDirection(useLogicalDirection)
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
    View.inflate(context, R.layout.compose_shelf, null).findViewById(R.id.compose_shelf)

private fun releaseShelf(shelf: ListView<Adapter>) {
    shelf.clearFollowTailThreshold()
    shelf.setSnapAlignment(null)
    shelf.setUseLogicalDirection(false)
    releaseCollection(shelf)
}
