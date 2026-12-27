// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.database.DataSetObserver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mobi.parchment.widget.adapterview.AsyncListAdapter
import java.util.WeakHashMap
import java.util.concurrent.Executor

private val activeSubmissions = WeakHashMap<AsyncListAdapter<*>, PendingListSubmission<*>>()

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
 * is committed or superseded.
 *
 * Returns `true` when [items] is published (or already matches the currently published snapshot)
 * and `false` if a newer submission supersedes this request before it commits. Cancellation before
 * main-thread dispatch skips submission; cancellation after submission unregisters the internal
 * observer without cancelling the adapter's background diff.
 *
 * @param T immutable item model type
 * @param items ordered list of items to diff and publish
 * @return `true` if [items] committed, or `false` if superseded before publication
 */
public suspend fun <T> AsyncListAdapter<T>.submitListAndAwait(items: List<T>): Boolean =
    withContext(Dispatchers.Main.immediate) {
        ensureActive()
        val snapshot = items.toList()
        activeSubmissions.remove(this@submitListAndAwait)?.supersede()
        if (matchesCurrentContents(snapshot)) {
            submitList(snapshot)
            return@withContext true
        }
        val pending = PendingListSubmission(this@submitListAndAwait, snapshot)
        activeSubmissions[this@submitListAndAwait] = pending
        pending.register()
        try {
            submitList(snapshot)
            pending.result.await()
        } finally {
            pending.unregister()
            if (activeSubmissions[this@submitListAndAwait] === pending) {
                activeSubmissions.remove(this@submitListAndAwait)
            }
            pending.cancel()
        }
    }

private fun <T> AsyncListAdapter<T>.matchesCurrentContents(snapshot: List<T>): Boolean {
    var matches = count == snapshot.size
    var index = 0
    while (matches && index < count) {
        matches = getItem(index) == snapshot[index]
        index++
    }
    return matches
}

private fun <T> AsyncListAdapter<T>.matchesPublishedIdentity(snapshot: List<T>): Boolean {
    var matches = count == snapshot.size
    var index = 0
    while (matches && index < count) {
        matches = getItem(index) === snapshot[index]
        index++
    }
    return matches
}

private class PendingListSubmission<T>(
    private val adapter: AsyncListAdapter<T>,
    private val expected: List<T>,
) : DataSetObserver() {
    val result = CompletableDeferred<Boolean>()
    private var registered = false

    fun register() {
        if (registered) return
        adapter.registerDataSetObserver(this)
        registered = true
    }

    fun unregister() {
        if (!registered) return
        registered = false
        adapter.unregisterDataSetObserver(this)
    }

    fun supersede() {
        unregister()
        result.complete(false)
    }

    fun cancel() {
        result.cancel()
    }

    override fun onChanged() {
        result.complete(adapter.matchesPublishedIdentity(expected))
    }

    override fun onInvalidated() {
        result.complete(false)
    }
}
