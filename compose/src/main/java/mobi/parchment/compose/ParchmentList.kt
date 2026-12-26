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
import mobi.parchment.widget.adapterview.listview.ListView

private val listHost = CollectionHost<ListView<Adapter>, Unit>(::createList)

@Composable
public fun ParchmentList(
    listId: Long,
    adapter: Adapter,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    listHost.Content(listId, adapter, state, Unit, modifier)
}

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

@Stable
public class ParchmentListController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private val attachedList: ListView<*>?
        get() = attachedView as? ListView<*>

    public fun setFollowTailThreshold(distancePx: Int) {
        require(distancePx >= 0) { "The follow distance must be nonnegative." }
        attachedList?.setFollowTailThreshold(distancePx)
    }

    public fun clearFollowTailThreshold() {
        attachedList?.clearFollowTailThreshold()
    }

    public fun setSnapAlignment(alignment: SnapAlignment?) {
        attachedList?.setSnapAlignment(alignment)
    }

    /**
     * Starts an animated scroll to stable [itemId] using [alignment] (or the configured snap rule
     * when `null`) on the main looper and awaits its terminal [Outcome]. Returns `null` when
     * detached or when the list rejects the request.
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
            val list = attachedList ?: return@withContext null
            val receipt = ControllerScrollReceipt()
            val accepted = list.smoothScrollToItemId(itemId, alignment, receipt)
            if (accepted) receipt.result.await() else null
        }
}

@Composable
public fun rememberParchmentListController(): ParchmentListController {
    val state = rememberShelfStateStore()
    return rememberParchmentListController(state)
}

@Composable
public fun rememberParchmentListController(state: ShelfStateStore): ParchmentListController {
    val controller = remember(state) { ParchmentListController(state) }
    return controller
}

private fun createList(context: Context): ListView<Adapter> =
    View.inflate(context, R.layout.parchment_compose_list, null).findViewById(R.id.parchment_compose_list)
