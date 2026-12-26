// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.ui.unit.Constraints

internal class PrefetchWindow(
    val scrollDelta: Long,
    val firstVisible: Int,
    val lastVisible: Int,
    val itemCount: Int,
)

/**
 * Directional lookahead prefetcher backed by [LazyLayoutPrefetchState], supporting configurable
 * lookahead count and an opt-in [ParchmentWorkingRangeObserver].
 *
 * Cancels pending work immediately when scroll direction reverses, when prefetched positions enter
 * the viewport, or when the host disposes.
 */
internal class ParchmentPrefetcher(
    val prefetchState: LazyLayoutPrefetchState = LazyLayoutPrefetchState(),
) {
    private val activeHandles = HashMap<Int, LazyLayoutPrefetchState.PrefetchHandle>()
    private var activeRange: ParchmentWorkingRange = ParchmentWorkingRange.Empty
    private var lastObserver: ParchmentWorkingRangeObserver? = null
    private var lastDirection = 0

    fun update(
        window: PrefetchWindow,
        config: ParchmentPrefetchConfig = ParchmentPrefetchConfig.Default,
        constraintsFor: (Int) -> Constraints?,
    ) {
        lastObserver = config.workingRangeObserver
        val lookahead = config.lookaheadCount
        val firstVisible = window.firstVisible
        val lastVisible = window.lastVisible
        val itemCount = window.itemCount
        if (itemCount <= 0 || firstVisible > lastVisible || lookahead <= 0) {
            cancelAll()
            return
        }
        if (window.scrollDelta == 0L) {
            cancelOutsideOrVisible(firstVisible, lastVisible, itemCount)
            return
        }
        val direction = if (window.scrollDelta > 0L) 1 else -1
        if (lastDirection != 0 && direction != lastDirection) {
            cancelAll()
        }
        lastDirection = direction
        val start = if (direction > 0) lastVisible + 1 else maxOf(0, firstVisible - lookahead)
        val end = if (direction > 0) minOf(itemCount - 1, lastVisible + lookahead) else firstVisible - 1
        val exited = retainRange(start, end)
        val entered = ArrayList<Int>()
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
                entered.add(index)
            }
        }
        val nextRange = if (start <= end) ParchmentWorkingRange(start, end, direction) else ParchmentWorkingRange.Empty
        notifyRangeDiff(entered, exited, nextRange)
    }

    fun cancelAll() {
        val exited = ArrayList<Int>(activeHandles.size)
        for ((index, handle) in activeHandles) {
            handle.cancel()
            exited.add(index)
        }
        activeHandles.clear()
        lastDirection = 0
        notifyRangeDiff(emptyList(), exited, ParchmentWorkingRange.Empty)
    }

    private fun cancelOutsideOrVisible(
        firstVisible: Int,
        lastVisible: Int,
        itemCount: Int,
    ) {
        val exited = ArrayList<Int>()
        val iterator = activeHandles.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val index = entry.key
            val outOfRange = index < 0 || index >= itemCount
            val enteredViewport = index in firstVisible..lastVisible
            if (outOfRange || enteredViewport) {
                entry.value.cancel()
                exited.add(index)
                iterator.remove()
            }
        }
        if (exited.isNotEmpty()) {
            val nextRange = computeActiveRange()
            notifyRangeDiff(emptyList(), exited, nextRange)
        }
    }

    private fun retainRange(
        start: Int,
        end: Int,
    ): List<Int> {
        val exited = ArrayList<Int>()
        val iterator = activeHandles.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in start..end) {
                entry.value.cancel()
                exited.add(entry.key)
                iterator.remove()
            }
        }
        return exited
    }

    private fun computeActiveRange(): ParchmentWorkingRange {
        if (activeHandles.isEmpty()) return ParchmentWorkingRange.Empty
        var minIndex = Int.MAX_VALUE
        var maxIndex = Int.MIN_VALUE
        for (index in activeHandles.keys) {
            if (index < minIndex) minIndex = index
            if (index > maxIndex) maxIndex = index
        }
        return ParchmentWorkingRange(minIndex, maxIndex, lastDirection)
    }

    private fun notifyRangeDiff(
        entered: List<Int>,
        exited: List<Int>,
        nextRange: ParchmentWorkingRange,
    ) {
        val observer = lastObserver
        if (entered.isEmpty() && exited.isEmpty() && nextRange == activeRange) return
        activeRange = nextRange
        if (observer == null) return
        val enteredArray = IntArray(entered.size) { entered[it] }
        val exitedArray = IntArray(exited.size) { exited[it] }
        observer.onWorkingRangeChanged(enteredArray, exitedArray, nextRange)
    }
}
