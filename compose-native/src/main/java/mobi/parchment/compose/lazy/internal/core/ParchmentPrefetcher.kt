// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.collection.IntList
import androidx.collection.MutableIntList
import androidx.collection.MutableIntObjectMap
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.ui.unit.Constraints
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentWorkingRange
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver

internal class PrefetchWindow(
    @JvmField val scrollDelta: Long,
    @JvmField val firstVisible: Int,
    @JvmField val lastVisible: Int,
    @JvmField val itemCount: Int,
    @JvmField val initialBind: Boolean = false,
)

internal class ParchmentPrefetcher(
    val prefetchState: LazyLayoutPrefetchState = LazyLayoutPrefetchState(),
) {
    private val activeHandles = MutableIntObjectMap<LazyLayoutPrefetchState.PrefetchHandle>()
    private val scratchEntered = MutableIntList()
    private val scratchExited = MutableIntList()
    private var activeRange: ParchmentWorkingRange = ParchmentWorkingRange.Empty
    private var lastObserver: ParchmentWorkingRangeObserver? = null
    private var lastDirection = 0

    val activeHandleCount: Int
        get() = activeHandles.size

    val currentWorkingRange: ParchmentWorkingRange
        get() = activeRange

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
            if (window.initialBind && lastDirection == 0 && activeHandles.isEmpty()) {
                scheduleInitialForwardLookahead(lastVisible, itemCount, lookahead, constraintsFor)
            } else {
                cancelOutsideOrVisible(firstVisible, lastVisible, itemCount)
            }
            return
        }
        val direction = if (window.scrollDelta > 0L) 1 else -1
        if (lastDirection != 0 && direction != lastDirection) {
            cancelAll()
        }
        lastDirection = direction
        val start = if (direction > 0) lastVisible + 1 else maxOf(0, firstVisible - lookahead)
        val end = if (direction > 0) minOf(itemCount - 1, lastVisible + lookahead) else firstVisible - 1
        scheduleRange(start, end, direction, constraintsFor)
    }

    fun cancelAll() {
        if (activeHandles.isEmpty() && activeRange == ParchmentWorkingRange.Empty) {
            lastDirection = 0
            return
        }
        scratchEntered.clear()
        scratchExited.clear()
        activeHandles.forEach { index, handle ->
            handle.cancel()
            scratchExited += index
        }
        activeHandles.clear()
        lastDirection = 0
        notifyRangeDiff(scratchEntered, scratchExited, 0, -1, 0)
    }

    private fun scheduleInitialForwardLookahead(
        lastVisible: Int,
        itemCount: Int,
        lookahead: Int,
        constraintsFor: (Int) -> Constraints?,
    ) {
        val start = lastVisible + 1
        val end = minOf(itemCount - 1, lastVisible + lookahead)
        if (start > end) return
        lastDirection = 1
        scheduleRange(start, end, direction = 1, constraintsFor = constraintsFor)
    }

    private fun scheduleRange(
        start: Int,
        end: Int,
        direction: Int,
        constraintsFor: (Int) -> Constraints?,
    ) {
        scratchEntered.clear()
        scratchExited.clear()
        retainRange(start, end, scratchExited)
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
                scratchEntered += index
            }
        }
        notifyRangeDiff(scratchEntered, scratchExited, start, end, direction)
    }

    private fun cancelOutsideOrVisible(
        firstVisible: Int,
        lastVisible: Int,
        itemCount: Int,
    ) {
        if (activeHandles.isEmpty()) return
        scratchEntered.clear()
        scratchExited.clear()
        activeHandles.removeIf { index, handle ->
            val outOfRange = index < 0 || index >= itemCount
            val enteredViewport = index in firstVisible..lastVisible
            val shouldRemove = outOfRange || enteredViewport
            if (shouldRemove) {
                handle.cancel()
                scratchExited += index
            }
            shouldRemove
        }
        if (scratchExited.isNotEmpty()) {
            emitComputedActiveRange()
        }
    }

    private fun retainRange(
        start: Int,
        end: Int,
        exited: MutableIntList,
    ) {
        if (activeHandles.isEmpty()) return
        activeHandles.removeIf { index, handle ->
            val outside = index !in start..end
            if (outside) {
                handle.cancel()
                exited += index
            }
            outside
        }
    }

    private fun emitComputedActiveRange() {
        if (activeHandles.isEmpty()) {
            notifyRangeDiff(scratchEntered, scratchExited, 0, -1, 0)
            return
        }
        var minIndex = Int.MAX_VALUE
        var maxIndex = Int.MIN_VALUE
        activeHandles.forEachKey { index ->
            if (index < minIndex) minIndex = index
            if (index > maxIndex) maxIndex = index
        }
        notifyRangeDiff(scratchEntered, scratchExited, minIndex, maxIndex, lastDirection)
    }

    private fun resolveWorkingRange(
        firstIndex: Int,
        lastIndex: Int,
        direction: Int,
    ): ParchmentWorkingRange {
        val isEmpty = firstIndex > lastIndex
        val normFirst = if (isEmpty) 0 else firstIndex
        val normLast = if (isEmpty) -1 else lastIndex
        val normDir = if (isEmpty) 0 else direction
        val unchanged =
            activeRange.firstIndex == normFirst &&
                activeRange.lastIndex == normLast &&
                activeRange.direction == normDir
        return when {
            unchanged -> activeRange
            isEmpty -> ParchmentWorkingRange.Empty
            else -> ParchmentWorkingRange(normFirst, normLast, normDir)
        }
    }

    private fun notifyRangeDiff(
        entered: IntList,
        exited: IntList,
        firstIndex: Int,
        lastIndex: Int,
        direction: Int,
    ) {
        val nextRange = resolveWorkingRange(firstIndex, lastIndex, direction)
        if (entered.isEmpty() && exited.isEmpty() && nextRange === activeRange) return
        activeRange = nextRange
        val observer = lastObserver ?: return
        val empty = LayoutPlacementCore.EmptyIntArray
        val enteredArray = if (entered.isEmpty()) empty else IntArray(entered.size) { entered[it] }
        val exitedArray = if (exited.isEmpty()) empty else IntArray(exited.size) { exited[it] }
        observer.onWorkingRangeChanged(enteredArray, exitedArray, nextRange)
    }
}
