// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.ui.unit.Constraints

private const val DEFAULT_LOOKAHEAD_COUNT = 2

/**
 * Directional lookahead prefetcher backed by [LazyLayoutPrefetchState].
 *
 * Cancels pending work immediately when scroll direction reverses, when prefetched positions enter
 * the viewport, or when the host disposes.
 */
internal class ParchmentPrefetcher(
    val prefetchState: LazyLayoutPrefetchState = LazyLayoutPrefetchState(),
    private val lookaheadCount: Int = DEFAULT_LOOKAHEAD_COUNT,
) {
    private val activeHandles = HashMap<Int, LazyLayoutPrefetchState.PrefetchHandle>()
    private var lastDirection = 0

    fun update(
        scrollDelta: Long,
        firstVisible: Int,
        lastVisible: Int,
        itemCount: Int,
        constraintsFor: (Int) -> Constraints?,
    ) {
        if (itemCount <= 0 || firstVisible > lastVisible) {
            cancelAll()
            return
        }
        if (scrollDelta == 0L) {
            cancelOutsideOrVisible(firstVisible, lastVisible, itemCount)
            return
        }
        val direction = if (scrollDelta > 0L) 1 else -1
        if (lastDirection != 0 && direction != lastDirection) {
            cancelAll()
        }
        lastDirection = direction
        val start = if (direction > 0) lastVisible + 1 else maxOf(0, firstVisible - lookaheadCount)
        val end = if (direction > 0) minOf(itemCount - 1, lastVisible + lookaheadCount) else firstVisible - 1
        retainRange(start, end)
        for (index in start..end) {
            if (!activeHandles.containsKey(index)) {
                val constraints = constraintsFor(index)
                val handle =
                    if (constraints != null) {
                        prefetchState.schedulePrecompositionAndPremeasure(index, constraints)
                    } else {
                        prefetchState.schedulePrecomposition(index)
                    }
                activeHandles[index] = handle
            }
        }
    }

    fun cancelAll() {
        for (handle in activeHandles.values) {
            handle.cancel()
        }
        activeHandles.clear()
        lastDirection = 0
    }

    private fun cancelOutsideOrVisible(
        firstVisible: Int,
        lastVisible: Int,
        itemCount: Int,
    ) {
        val iterator = activeHandles.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val index = entry.key
            val outOfRange = index < 0 || index >= itemCount
            val enteredViewport = index in firstVisible..lastVisible
            if (outOfRange || enteredViewport) {
                entry.value.cancel()
                iterator.remove()
            }
        }
    }

    private fun retainRange(
        start: Int,
        end: Int,
    ) {
        val iterator = activeHandles.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in start..end) {
                entry.value.cancel()
                iterator.remove()
            }
        }
    }
}
