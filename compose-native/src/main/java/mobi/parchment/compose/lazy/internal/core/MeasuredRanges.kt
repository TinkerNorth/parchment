// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.collection.MutableIntList
import androidx.collection.MutableLongList
import mobi.parchment.engine.ExtentSumEngine.SparseDeltaIndex

/**
 * Absolute pixel sizes survive position changes, including a move through a zero residual.
 * Each disjoint measured interval `[a, b)` excludes P(b) - P(a) from all later estimates.
 * Inside the interval we use P(a) and the measured partial sum. Moving a contiguous page
 * needs only two prefix endpoints, regardless of how many different row heights it contains.
 */
internal class MeasuredRanges {
    private val sizes = SparseDeltaIndex()
    private val excluded = MutableLongList().apply { add(0L) }
    private val starts = MutableIntList()
    private val ends = MutableIntList()

    fun sizeAt(position: Int): Int = sizes.deltaAt(position).toInt()

    inline fun startOf(
        position: Int,
        prefix: (Int) -> Long,
    ): Long {
        val slot = firstEndingAfter(position)
        val limit = if (slot < starts.size) minOf(position, starts[slot]) else position
        val base = prefix(limit)
        return base - excluded[slot] + sizes.prefixSum(position)
    }

    fun record(
        position: Int,
        measured: Int,
        previous: Int,
    ): Boolean {
        val known = sizeAt(position)
        if (known == measured) return false
        check(sizes.addDelta(position, measured.toLong() - known))
        if (known == 0) addCoverage(position, previous.toLong())
        return known == 0
    }

    private fun addCoverage(
        position: Int,
        estimate: Long,
    ) {
        val next = firstEndingAfter(position)
        val left = next > 0 && ends[next - 1] == position
        val right = next < starts.size && starts[next] == position + 1
        val end = if (right) ends[next] else position + 1
        if (left) {
            ends[next - 1] = end
            if (right) {
                removeRange(next)
                excluded.removeAt(next)
            }
        } else if (right) {
            starts[next] = position
        } else {
            starts.add(next, position)
            ends.add(next, end)
            excluded.add(next + 1, excluded[next])
        }
        val affected = if (left) next else next + 1
        for (i in affected until excluded.size) excluded[i] += estimate
    }

    /**
     * Each discarded row can split a range at most once. Reserve that space and write backwards
     * so a replacement of many unrelated keys shifts the surviving ranges just once.
     */
    fun remove(positions: MutableIntList): Int {
        positions.sort()
        val first = firstEndingAfter(positions.first())
        val last = starts.size - 1
        starts.addAll(positions)
        ends.addAll(positions)
        var write = starts.size
        var cursor = positions.size - 1
        for (slot in last downTo first) {
            val start = starts[slot]
            var end = ends[slot]
            while (cursor >= 0 && positions[cursor] >= start) {
                val cut = positions[cursor--]
                sizes.clearRange(cut, cut + 1)
                if (cut + 1 < end) {
                    starts[--write] = cut + 1
                    ends[write] = end
                }
                end = cut
            }
            if (start < end) {
                starts[--write] = start
                ends[write] = end
            }
        }
        starts.removeRange(first, write)
        ends.removeRange(first, write)
        return first
    }

    fun splice(
        insertIndex: Int,
        delta: Int,
        newCount: Int,
        replaceLeading: Boolean,
    ): Int {
        if (replaceLeading && starts.isNotEmpty() && starts[0] == 0) {
            sizes.clearRange(0, 1)
            if (ends[0] == 1) removeRange(0) else starts[0] = 1
        }
        val cut = minOf(insertIndex, newCount)
        val first = firstEndingAfter(cut)
        if (delta > 0) {
            sizes.shiftPositionsFrom(insertIndex, delta)
            shiftRanges(insertIndex, delta)
        }
        sizes.clearRange(newCount, Int.MAX_VALUE)
        while (starts.isNotEmpty() && starts.last() >= newCount) removeRange(starts.lastIndex)
        val last = ends.lastIndex
        if (last >= 0 && ends[last] > newCount) ends[last] = newCount
        return first
    }

    private fun shiftRanges(
        position: Int,
        delta: Int,
    ) {
        var first = firstEndingAfter(position)
        if (first < starts.size && starts[first] < position) {
            starts.add(first + 1, position)
            ends.add(first, position)
            first++
        }
        for (i in first until starts.size) {
            starts[i] += delta
            ends[i] += delta
        }
    }

    fun rebase(
        surface: PositionEstimates,
        first: Int,
    ): Boolean {
        excluded.removeRange(first + 1, excluded.size)
        for (i in first until starts.size) {
            val estimate = surface.estimateSpan(starts[i], ends[i])
            if (estimate < 0L) return false
            excluded.add(excluded.last() + estimate)
        }
        return true
    }

    private fun removeRange(index: Int) {
        starts.removeAt(index)
        ends.removeAt(index)
    }

    private fun firstEndingAfter(position: Int): Int {
        var low = 0
        var high = ends.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (ends[mid] <= position) low = mid + 1 else high = mid
        }
        return low
    }
}
