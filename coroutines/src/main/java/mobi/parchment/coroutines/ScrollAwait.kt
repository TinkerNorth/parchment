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

/**
 * Starts an animated scroll to [position] on the main looper and awaits its [Outcome].
 * Returns null immediately if the collection rejects the request.
 *
 * Cancellation before main-thread dispatch skips the request. After submission, cancellation stops
 * only this wait. Native motion can finish or be replaced by another request.
 */
public suspend fun AbstractAdapterView<*, *>.awaitSmoothScrollToPosition(position: Int): Outcome? =
    withContext(Dispatchers.Main.immediate) {
        ensureActive()
        val receipt = ScrollReceipt()
        if (smoothScrollToPosition(position, receipt)) receipt.result.await() else null
    }

private class ScrollReceipt : ScrollCompletion {
    // A cancelled waiter detaches even if the view retains its callback until a later frame.
    val result = CompletableDeferred<Outcome>()

    override fun onFinished(outcome: Outcome) {
        result.complete(outcome)
    }
}
