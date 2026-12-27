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
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView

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
 * Single-owner controller for a horizontal [ParchmentShelf].
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentShelfController(
    state: ShelfStateStore,
) : ParchmentHostController(state)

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
    releaseCollection(shelf)
}
