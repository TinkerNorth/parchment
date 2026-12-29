// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mobi.parchment.widget.adapterview.AsyncListAdapter
import mobi.parchment.widget.adapterview.AsyncListAdapter.OnListSubmittedListener
import mobi.parchment.widget.adapterview.AsyncListAdapter.SubmitOutcome
import java.util.concurrent.Executor

/**
 * Adapts this [CoroutineDispatcher] into an [Executor] suitable for [AsyncListAdapter]'s
 * background diffing worker.
 *
 * Prefer a background dispatcher such as [Dispatchers.Default] so list comparisons and change
 * payload computations never block the main looper.
 *
 * @return [Executor] dispatching diff tasks onto this [CoroutineDispatcher]
 */
public fun CoroutineDispatcher.asDiffExecutor(): Executor = asExecutor()

/**
 * Submits [items] to this [AsyncListAdapter] on the main looper and suspends until the snapshot
 * is committed, superseded, or rejected. Passing `null` clears the adapter identically to passing
 * an empty list.
 *
 * Returns `true` when [items] commits as the active adapter contents (including empty-to-empty
 * and identical-content commits) and `false` if a newer submission supersedes this request before
 * publication. Throws [IllegalArgumentException] if the adapter rejects the snapshot (for example,
 * duplicate stable IDs) and propagates any synchronous worker execution failure. Cancellation
 * before main-thread dispatch skips submission; cancellation afterward stops only this wait
 * without cancelling the adapter's background diff.
 *
 * @param T immutable item model type
 * @param items ordered list of items to diff and publish, or `null` to clear the adapter
 * @return `true` if [items] committed, or `false` if superseded before publication
 */
public suspend fun <T> AsyncListAdapter<T>.submitListAndAwait(items: List<T>?): Boolean =
    withContext(Dispatchers.Main.immediate) {
        ensureActive()
        val receipt = ListSubmissionReceipt()
        try {
            submitList(items, receipt)
            receipt.result.await()
        } finally {
            receipt.cancel()
        }
    }

private class ListSubmissionReceipt : OnListSubmittedListener {
    val result = CompletableDeferred<Boolean>()

    fun cancel() {
        result.cancel()
    }

    override fun onListSubmitted(outcome: SubmitOutcome) {
        val completed =
            when (outcome) {
                SubmitOutcome.COMMITTED -> result.complete(true)
                SubmitOutcome.SUPERSEDED -> result.complete(false)
                SubmitOutcome.REJECTED ->
                    result.completeExceptionally(
                        IllegalArgumentException("AsyncListAdapter rejected list submission."),
                    )
            }
        if (!completed) return
    }
}
