// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.engine.ExtentSumEngine

/** Estimates belong to positions. Only measured sizes follow the items when the list changes. */
internal class PositionEstimates(
    private val provider: ParchmentItemExtentProvider,
    private val vertical: Boolean,
    private val defaultExtentPx: Int,
    private var count: Int,
) {
    val measured = MeasuredRanges()
    private var engine: ExtentSumEngine? = null

    val usesPrefix: Boolean
        get() = engine == null

    init {
        if (count == 0 || provider.getItemExtentPrefix(0, vertical) != 0L || rawPrefix(count) < 0L) {
            indexEstimates()
        }
    }

    fun splice(
        insertIndex: Int,
        delta: Int,
        newCount: Int,
        replaceLeading: Boolean,
    ) {
        val append = insertIndex == count && newCount >= count
        count = newCount
        engine?.let { resizeEstimates(it) }
        val first = if (append) -1 else measured.splice(insertIndex, delta, newCount, replaceLeading)
        if (rawPrefix(count) < 0L) {
            indexEstimates()
        } else if (first >= 0) {
            rebase(first)
        }
    }

    fun rebase(first: Int) {
        if (!measured.rebase(this, first)) indexEstimates()
    }

    fun firstIndexAt(
        target: Long,
        spacing: Int,
    ): Int {
        val wasPrefix = usesPrefix
        val index = search(target, spacing)
        return if (wasPrefix && !usesPrefix) search(target, spacing) else index
    }

    private fun search(
        target: Long,
        spacing: Int,
    ): Int {
        var low = 0
        var high = count - 1
        while (low < high) {
            val mid = (low + high) ushr 1
            val next = startOf(mid + 1) + (mid + 1).toLong() * spacing
            if (next < target) low = mid + 1 else high = mid
        }
        return low
    }

    fun startOf(position: Int): Long =
        measured.startOf(position) { limit ->
            var raw = rawPrefix(limit)
            if (raw < 0L) {
                indexEstimates()
                raw = rawPrefix(limit)
            }
            raw
        }

    fun extentOf(position: Int): Int {
        val known = measured.sizeAt(position)
        if (known > 0) return known
        val estimate = engine?.stepAt(position) ?: estimateSpan(position, position + 1)
        return if (estimate < 0L) {
            indexEstimates()
            checkNotNull(engine).stepAt(position).toInt()
        } else {
            estimate.toInt()
        }
    }

    fun estimateSpan(
        start: Int,
        end: Int,
    ): Long {
        val before = rawPrefix(start)
        val after = rawPrefix(end)
        val length = (end - start).toLong()
        val valid = before >= 0L && after >= 0L && after - before in length..(length * Int.MAX_VALUE)
        return if (valid) after - before else -1L
    }

    private fun rawPrefix(position: Int): Long {
        if (position == 0) return 0L
        val raw = engine?.start(position) ?: provider.getItemExtentPrefix(position, vertical)
        return if (raw in position.toLong()..(position.toLong() * Int.MAX_VALUE)) raw else -1L
    }

    private fun indexEstimates() {
        val target = ExtentSumEngine()
        resizeEstimates(target)
        engine = target
        check(measured.rebase(this, 0))
    }

    private fun resizeEstimates(target: ExtentSumEngine) {
        val oldSize = target.rowCount()
        if (count <= oldSize) {
            target.truncate(count)
            return
        }
        var step = -1
        var length = 0
        for (index in oldSize until count) {
            val raw = provider.getItemExtent(index, vertical)
            val next = if (raw > 0) raw else defaultExtentPx
            if (step != next) {
                if (length > 0) check(target.appendRun(length, step.toLong()))
                length = 0
                step = next
            }
            length++
        }
        check(target.appendRun(length, step.toLong()))
    }
}
