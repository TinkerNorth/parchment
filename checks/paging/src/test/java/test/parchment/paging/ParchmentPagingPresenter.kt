// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import mobi.parchment.widget.adapterview.IncrementalAdapter

/**
 * Translates all five sealed [PagingDataEvent] subtypes into exact [IncrementalAdapter] granular
 * notifications while keeping [IncrementalAdapter.getCount] synchronized with [size].
 *
 * Structural edits (`INSERT` / `REMOVE`) are emitted before `CHANGE` notifications so attached
 * views remap to post-event indices before changed slots rebind against the already-updated
 * presenter snapshot.
 */
internal open class ParchmentPagingPresenter<T : Any>(
    private val adapter: IncrementalAdapter,
    private val observer: DispatchObserver? = null,
) : PagingDataPresenter<T>() {
    internal interface DispatchObserver {
        fun onDataSetChanged()

        fun onRangeChanged(
            start: Int,
            count: Int,
        )

        fun onRangeInserted(
            start: Int,
            count: Int,
        )

        fun onRangeRemoved(
            start: Int,
            count: Int,
        )
    }

    override suspend fun presentPagingDataEvent(event: PagingDataEvent<T>) {
        check(adapter.count == size) {
            "Adapter count (${adapter.count}) must match presenter size ($size) before presenting $event"
        }
        when (event) {
            is PagingDataEvent.Refresh -> emitDataSetChanged()
            is PagingDataEvent.Append -> presentAppend(event)
            is PagingDataEvent.Prepend -> presentPrepend(event)
            is PagingDataEvent.DropPrepend -> presentDropPrepend(event)
            is PagingDataEvent.DropAppend -> presentDropAppend(event)
        }
        check(adapter.count == size) {
            "Adapter count (${adapter.count}) must match presenter size ($size) after presenting $event"
        }
    }

    private fun presentAppend(event: PagingDataEvent.Append<T>) {
        val insertedCount = event.inserted.size
        val oldSize = event.startIndex + event.oldPlaceholdersAfter
        val newSize = event.startIndex + insertedCount + event.newPlaceholdersAfter
        val delta = newSize - oldSize
        if (delta > 0) {
            emitRangeInserted(oldSize, delta)
        } else if (delta < 0) {
            emitRangeRemoved(newSize, -delta)
        }
        val placeholdersChanged = minOf(insertedCount, event.oldPlaceholdersAfter)
        if (placeholdersChanged > 0) {
            emitRangeChanged(event.startIndex, placeholdersChanged)
        }
    }

    private fun presentPrepend(event: PagingDataEvent.Prepend<T>) {
        val insertedCount = event.inserted.size
        val delta = event.newPlaceholdersBefore + insertedCount - event.oldPlaceholdersBefore
        if (delta > 0) {
            emitRangeInserted(0, delta)
        } else if (delta < 0) {
            emitRangeRemoved(0, -delta)
        }
        val placeholdersChanged = minOf(insertedCount, event.oldPlaceholdersBefore)
        if (placeholdersChanged > 0) {
            val changedStart = event.newPlaceholdersBefore + insertedCount - placeholdersChanged
            emitRangeChanged(changedStart, placeholdersChanged)
        }
    }

    private fun presentDropPrepend(event: PagingDataEvent.DropPrepend<T>) {
        presentDropPrependCounts(
            dropCount = event.dropCount,
            newPlaceholdersBefore = event.newPlaceholdersBefore,
            oldPlaceholdersBefore = event.oldPlaceholdersBefore,
        )
    }

    internal fun presentDropPrependCounts(
        dropCount: Int,
        newPlaceholdersBefore: Int,
        oldPlaceholdersBefore: Int,
    ) {
        val placeholderDelta = newPlaceholdersBefore - oldPlaceholdersBefore
        val delta = placeholderDelta - dropCount
        if (delta > 0) {
            // Never emit INSERT at index 0 during a DropPrepend so OnPrependAnchorListener is not falsely triggered.
            if (oldPlaceholdersBefore == 0 && dropCount == 0) {
                emitDataSetChanged()
            } else if (oldPlaceholdersBefore == 0) {
                emitRangeInserted(dropCount, delta)
                emitRangeChanged(0, dropCount)
            } else {
                emitRangeInserted(oldPlaceholdersBefore, delta)
                if (dropCount > 0) {
                    emitRangeChanged(oldPlaceholdersBefore + delta, dropCount)
                }
            }
        } else if (delta < 0) {
            val removeStart = minOf(oldPlaceholdersBefore, newPlaceholdersBefore)
            emitRangeRemoved(removeStart, -delta)
            if (placeholderDelta > 0) {
                emitRangeChanged(oldPlaceholdersBefore, placeholderDelta)
            }
        } else if (dropCount > 0) {
            emitRangeChanged(oldPlaceholdersBefore, dropCount)
        }
    }

    private fun presentDropAppend(event: PagingDataEvent.DropAppend<T>) {
        val placeholderDelta = event.newPlaceholdersAfter - event.oldPlaceholdersAfter
        val delta = placeholderDelta - event.dropCount
        if (delta > 0) {
            val oldSize = event.startIndex + event.dropCount + event.oldPlaceholdersAfter
            emitRangeInserted(oldSize, delta)
            if (event.dropCount > 0) {
                emitRangeChanged(event.startIndex, event.dropCount)
            }
        } else if (delta < 0) {
            emitRangeRemoved(event.startIndex, -delta)
            if (placeholderDelta > 0) {
                emitRangeChanged(event.startIndex, placeholderDelta)
            }
        } else if (event.dropCount > 0) {
            emitRangeChanged(event.startIndex, event.dropCount)
        }
    }

    private fun emitDataSetChanged() {
        observer?.onDataSetChanged()
        adapter.notifyDataSetChanged()
    }

    private fun emitRangeChanged(
        start: Int,
        count: Int,
    ) {
        observer?.onRangeChanged(start, count)
        adapter.notifyItemRangeChanged(start, count, null)
    }

    private fun emitRangeInserted(
        start: Int,
        count: Int,
    ) {
        observer?.onRangeInserted(start, count)
        adapter.notifyItemRangeInserted(start, count)
    }

    private fun emitRangeRemoved(
        start: Int,
        count: Int,
    ) {
        observer?.onRangeRemoved(start, count)
        adapter.notifyItemRangeRemoved(start, count)
    }
}
