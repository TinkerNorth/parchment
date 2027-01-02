// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.collection.IntList
import androidx.collection.IntObjectMap
import androidx.collection.MutableIntList
import androidx.collection.MutableIntObjectMap
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentWorkingRange
import mobi.parchment.compose.lazy.ParchmentWorkingRangeObserver

internal class PrefetchWindow(
    @JvmField var scrollDelta: Long,
    @JvmField var firstVisible: Int,
    @JvmField var lastVisible: Int,
    @JvmField var itemCount: Int,
    @JvmField var initialBind: Boolean = false,
) {
    fun direction(
        previous: Int,
        refresh: Boolean,
    ): Int =
        when {
            scrollDelta < 0L -> -1
            scrollDelta > 0L -> 1
            refresh && previous < 0 -> -1
            refresh || (initialBind && previous == 0) -> 1
            else -> 0
        }
}

// A pending jump is resolved silently during layout. The engine's last consumed delta
// can still describe a previous gesture, including on later stationary measurements.
internal class PrefetchMotion {
    private var previousAnchor: ParchmentAnchor? = null
    private var pendingJump = false
    private var moved = false

    fun prepare(
        state: ParchmentState,
        previousOffset: Long?,
    ) {
        pendingJump = state.pendingTarget != null && previousOffset != null
        moved = previousOffset == null || state.scrollOffsetPixels != previousOffset
    }

    fun onPageScroll(pixels: Long) {
        if (pixels != 0L) moved = true
    }

    fun delta(state: ParchmentState): Long {
        val previous = previousAnchor
        val current = state.anchor
        previousAnchor = current
        return when {
            pendingJump && previous != null && current != null -> {
                // A resize can increase absolute pixels even on a jump to an earlier item.
                if (current.position == previous.position) {
                    previous.edgeFromPadding.toLong() - current.edgeFromPadding
                } else {
                    current.position.toLong() - previous.position
                }
            }
            moved -> state.scrollEngine.lastConsumedPixels
            else -> 0L
        }
    }
}

internal class ParchmentPrefetcher(
    @JvmField val prefetchState: LazyLayoutPrefetchState = LazyLayoutPrefetchState(),
) {
    @JvmField val motion = PrefetchMotion()
    private val activeHandles = MutableIntObjectMap<LazyLayoutPrefetchState.PrefetchHandle>()
    private val scratchEntered = MutableIntList()
    private val scratchExited = MutableIntList()
    private var rangeFirst = 0
    private var rangeLast = -1
    private var rangeDirection = 0
    private var cachedRange: ParchmentWorkingRange? = ParchmentWorkingRange.Empty
    private var lastObserver: ParchmentWorkingRangeObserver? = null
    private var lastDirection = 0
    private var lastLookahead = -1
    private var measured = false
    private var childBounds = IntSize.Zero
    private var constraintsChanged = false

    val activeHandleCount: Int
        get() = activeHandles.size

    val currentWorkingRange: ParchmentWorkingRange
        get() =
            cachedRange ?: run {
                val materialized =
                    if (rangeFirst > rangeLast) {
                        ParchmentWorkingRange.Empty
                    } else {
                        ParchmentWorkingRange(rangeFirst, rangeLast, rangeDirection)
                    }
                cachedRange = materialized
                materialized
            }

    /** A complete measure can change coverage at rest, even with no change to child constraints. */
    fun onMeasure(
        breadth: Int,
        extent: Int,
        boundedMain: Boolean,
        layoutChanged: Boolean,
    ) {
        // Rows and tiles are sized from their breadth. Pages and carousel cards also depend on length.
        val bounds = IntSize(breadth, if (boundedMain) extent else 0)
        measured = true
        constraintsChanged = layoutChanged || childBounds != bounds
        childBounds = bounds
    }

    fun invalidateConstraints() {
        constraintsChanged = true
    }

    fun update(
        window: PrefetchWindow,
        config: ParchmentPrefetchConfig = ParchmentPrefetchConfig.Default,
        constraintsFor: (Int) -> Constraints?,
    ) {
        val observer = config.workingRangeObserver
        if (lastObserver === observer || activeHandles.isEmpty()) {
            lastObserver = observer
            updateWindow(window, config.lookaheadCount, constraintsFor)
            return
        }

        // Close the previous subscription, then give its successor only the final membership.
        // Changing observers does not invalidate already scheduled measurements.
        val previous = lastObserver
        val empty = LayoutPlacementCore.EmptyIntArray
        val exited = if (previous != null) activeHandles.indicesArray() else empty
        lastObserver = null
        updateWindow(window, config.lookaheadCount, constraintsFor)
        previous?.onWorkingRangeChanged(empty, exited, ParchmentWorkingRange.Empty)
        if (activeHandles.isNotEmpty() && lastObserver == null) {
            lastObserver = observer
            observer?.onWorkingRangeChanged(activeHandles.indicesArray(), empty, currentWorkingRange)
        }
    }

    private fun updateWindow(
        window: PrefetchWindow,
        lookahead: Int,
        constraintsFor: (Int) -> Constraints?,
    ) {
        val refresh = measured || (lastLookahead >= 0 && lastLookahead != lookahead)
        val remeasure = constraintsChanged
        measured = false
        constraintsChanged = false
        lastLookahead = lookahead
        val firstVisible = window.firstVisible
        val lastVisible = window.lastVisible
        val itemCount = window.itemCount
        if (itemCount <= 0 || firstVisible > lastVisible || lookahead <= 0) {
            cancelAll()
            return
        }
        val direction = window.direction(lastDirection, refresh)
        if (direction == 0) {
            cancelOutsideOrVisible(firstVisible, lastVisible, itemCount)
            return
        }
        if (lastDirection != 0 && direction != lastDirection) {
            val observer = lastObserver
            cancelAll()
            lastObserver = observer
        }
        lastDirection = direction
        val start = if (direction > 0) lastVisible + 1 else maxOf(0, firstVisible - lookahead)
        val remaining = itemCount - 1 - lastVisible
        val end = if (direction > 0) lastVisible + minOf(lookahead, remaining) else firstVisible - 1
        scheduleRange(start, end, direction, remeasure, constraintsFor)
    }

    fun cancelAll() {
        val observer = lastObserver
        lastObserver = null
        lastDirection = 0
        measured = false
        constraintsChanged = false
        if (activeHandles.isEmpty()) return
        val empty = LayoutPlacementCore.EmptyIntArray
        val exited = if (observer != null) activeHandles.indicesArray() else empty
        activeHandles.forEachValue { it.cancel() }
        activeHandles.clear()
        rangeFirst = 0
        rangeLast = -1
        rangeDirection = 0
        cachedRange = ParchmentWorkingRange.Empty
        observer?.onWorkingRangeChanged(empty, exited, ParchmentWorkingRange.Empty)
    }

    private fun scheduleRange(
        start: Int,
        end: Int,
        direction: Int,
        remeasure: Boolean,
        constraintsFor: (Int) -> Constraints?,
    ) {
        val unchanged = rangeFirst == start && rangeLast == end && rangeDirection == direction
        if (unchanged && !remeasure && activeHandles.size == end - start + 1) return
        scratchEntered.clear()
        scratchExited.clear()
        retainRange(start, end, scratchExited)
        for (index in start..end) {
            val previous = activeHandles[index]
            if (previous == null || remeasure) {
                previous?.cancel()
                val constraints = constraintsFor(index)
                val handle =
                    if (constraints != null) {
                        prefetchState.schedulePrecompositionAndPremeasure(index, constraints)
                    } else {
                        prefetchState.schedulePrecomposition(index)
                    }
                activeHandles[index] = handle
                if (previous == null) scratchEntered += index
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

    private fun notifyRangeDiff(
        entered: IntList,
        exited: IntList,
        firstIndex: Int,
        lastIndex: Int,
        direction: Int,
    ) {
        val isEmpty = firstIndex > lastIndex
        val normFirst = if (isEmpty) 0 else firstIndex
        val normLast = if (isEmpty) -1 else lastIndex
        val normDir = if (isEmpty) 0 else direction
        val rangeChanged = rangeFirst != normFirst || rangeLast != normLast || rangeDirection != normDir
        if (entered.isEmpty() && exited.isEmpty() && !rangeChanged) return
        if (rangeChanged) {
            rangeFirst = normFirst
            rangeLast = normLast
            rangeDirection = normDir
            cachedRange = if (isEmpty) ParchmentWorkingRange.Empty else null
        }
        val observer = lastObserver ?: return
        val empty = LayoutPlacementCore.EmptyIntArray
        val enteredArray = if (entered.isEmpty()) empty else IntArray(entered.size) { entered[it] }
        val exitedArray = if (exited.isEmpty()) empty else IntArray(exited.size) { exited[it] }
        observer.onWorkingRangeChanged(enteredArray, exitedArray, currentWorkingRange)
    }
}

private fun IntObjectMap<*>.indicesArray(): IntArray {
    val indices = IntArray(size)
    var position = 0
    forEachKey { indices[position++] = it }
    return indices
}
