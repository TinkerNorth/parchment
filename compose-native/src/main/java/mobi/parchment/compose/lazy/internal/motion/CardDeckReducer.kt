// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.motion

private const val UNDO_CAPACITY = 64

/** Pure index transitions. The top may be one past the final card when the deck is exhausted. */
internal class CardDeckReducer(
    initialTopIndex: Int,
) {
    private val history = IntArray(UNDO_CAPACITY)
    private var head = 0
    private var highWaterIndex = -1
    private var count = Int.MAX_VALUE
    private var awaitingInitialData = initialTopIndex > 0

    var top: Int = initialTopIndex
        private set
    var size: Int = 0
        private set

    fun dismiss(): Boolean {
        if (top >= count) return false
        awaitingInitialData = false
        push(top)
        top++
        return true
    }

    fun undo(): Boolean {
        if (size == 0) return false
        size--
        top = history[slot(size)]
        return true
    }

    fun bringToFront(index: Int) {
        top = minOf(index, (count - 1).coerceAtLeast(0))
    }

    fun reset(index: Int) {
        awaitingInitialData = false
        top = minOf(index, count)
        highWaterIndex = -1
        size = 0
    }

    fun sync(itemCount: Int) {
        val previous = count
        count = itemCount.coerceAtLeast(0)
        if (awaitingInitialData && count == 0) return
        val firstData = awaitingInitialData
        awaitingInitialData = false
        if (firstData || count < previous) {
            top = minOf(top, count)
            retain(count, -1)
        }
    }

    fun snapshot(): IntArray = IntArray(size) { history[slot(it)] }

    fun restore(indices: IntArray) {
        val start = (indices.size - UNDO_CAPACITY).coerceAtLeast(0)
        for (i in start until indices.size) {
            val index = indices[i]
            if (index in 0 until Int.MAX_VALUE) push(index)
        }
        awaitingInitialData = top > 0 || size > 0
    }

    private fun slot(offset: Int): Int = (head + offset) % UNDO_CAPACITY

    private fun push(index: Int) {
        // A focus jump can revisit an already dismissed index. Undo should return it just once.
        if (index <= highWaterIndex) retain(Int.MAX_VALUE, index)
        highWaterIndex = maxOf(highWaterIndex, index)
        if (size == UNDO_CAPACITY) {
            head = slot(1)
            size--
        }
        history[slot(size)] = index
        size++
    }

    private fun retain(
        limit: Int,
        exclude: Int,
    ) {
        var write = 0
        for (read in 0 until size) {
            val index = history[slot(read)]
            if (index < limit && index != exclude) {
                if (write != read) history[slot(write)] = index
                write++
            }
        }
        size = write
    }
}
