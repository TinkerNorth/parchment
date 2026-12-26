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
        nestedScrollAxis = View.SCROLL_AXIS_HORIZONTAL,
    )

@Composable
public fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    shelfHost.Content(shelfId, adapter, state, Unit, modifier)
}

@Composable
public fun ParchmentShelf(
    shelfId: Long,
    adapter: Adapter,
    controller: ParchmentShelfController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    shelfHost.Content(shelfId, adapter, controller, Unit, modifier, callbacks)
}

@Stable
public class ParchmentShelfController(
    state: ShelfStateStore,
) : ParchmentHostController(state)

@Composable
public fun rememberParchmentShelfController(): ParchmentShelfController {
    val state = rememberShelfStateStore()
    return rememberParchmentShelfController(state)
}

@Composable
public fun rememberParchmentShelfController(state: ShelfStateStore): ParchmentShelfController {
    val controller = remember(state) { ParchmentShelfController(state) }
    return controller
}

private fun createShelf(context: Context): ListView<Adapter> =
    View.inflate(context, R.layout.compose_shelf, null).findViewById(R.id.compose_shelf)
