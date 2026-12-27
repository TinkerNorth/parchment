// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.listview.ListView

/**
 * Starts an animated scroll to [position] on the main looper and awaits its [Outcome].
 * Returns `null` immediately if the view is detached from a window or if the collection rejects
 * the request.
 *
 * Cancellation before main-thread dispatch skips the request. After submission, cancellation stops
 * only this wait. Native motion can finish or be replaced by another request.
 *
 * @param position target adapter position
 * @return terminal [Outcome], or `null` when detached or rejected
 */
public suspend fun AbstractAdapterView<*, *>.awaitSmoothScrollToPosition(position: Int): Outcome? =
    awaitScroll { receipt -> smoothScrollToPosition(position, receipt) }

/**
 * Starts an animated scroll to stable [itemId] on the main looper using [alignment] (or the
 * configured snap rule when `null`) and awaits its [Outcome]. Returns `null` immediately if the
 * list is detached from a window or rejects the request.
 *
 * Cancellation before main-thread dispatch skips the request. After submission, cancellation stops
 * only this wait. Native motion can finish or be replaced by another request.
 *
 * @param itemId stable adapter item ID
 * @param alignment reading-line alignment for this scroll, or `null` to use the configured rule
 * @return terminal [Outcome], or `null` when detached or rejected
 */
public suspend fun ListView<*>.awaitSmoothScrollToItemId(
    itemId: Long,
    alignment: SnapAlignment? = null,
): Outcome? = awaitScroll { receipt -> smoothScrollToItemId(itemId, alignment, receipt) }

/**
 * Starts an animated scroll to stable [itemId] on the main looper using [alignment] (or the
 * configured snap rule when `null`) and awaits its [Outcome]. Returns `null` immediately if the
 * grid is detached from a window or rejects the request.
 *
 * Cancellation before main-thread dispatch skips the request. After submission, cancellation stops
 * only this wait. Native motion can finish or be replaced by another request.
 *
 * @param itemId stable adapter item ID
 * @param alignment reading-line alignment for this scroll, or `null` to use the configured rule
 * @return terminal [Outcome], or `null` when detached or rejected
 */
public suspend fun GridView<*>.awaitSmoothScrollToItemId(
    itemId: Long,
    alignment: SnapAlignment? = null,
): Outcome? = awaitScroll { receipt -> smoothScrollToItemId(itemId, alignment, receipt) }

/**
 * Starts an animated scroll to stable [itemId] on the main looper using [alignment] (or the
 * configured snap rule when `null`) and awaits its [Outcome]. Returns `null` immediately if the
 * pattern grid is detached from a window or rejects the request.
 *
 * Cancellation before main-thread dispatch skips the request. After submission, cancellation stops
 * only this wait. Native motion can finish or be replaced by another request.
 *
 * @param itemId stable adapter item ID
 * @param alignment reading-line alignment for this scroll, or `null` to use the configured rule
 * @return terminal [Outcome], or `null` when detached or rejected
 */
public suspend fun GridPatternView<*>.awaitSmoothScrollToItemId(
    itemId: Long,
    alignment: SnapAlignment? = null,
): Outcome? = awaitScroll { receipt -> smoothScrollToItemId(itemId, alignment, receipt) }

private suspend fun AbstractAdapterView<*, *>.awaitScroll(submit: (ScrollCompletion) -> Boolean): Outcome? =
    withContext(Dispatchers.Main.immediate) {
        ensureActive()
        if (!isAttachedToWindow) return@withContext null
        val receipt = ScrollReceipt()
        if (!submit(receipt)) return@withContext null
        try {
            receipt.result.await()
        } finally {
            receipt.cancel()
        }
    }

private class ScrollReceipt : ScrollCompletion {
    // A cancelled waiter detaches even if the view retains its callback until a later frame.
    val result = CompletableDeferred<Outcome>()

    fun cancel() {
        result.cancel()
    }

    override fun onFinished(outcome: Outcome) {
        result.complete(outcome)
    }
}
