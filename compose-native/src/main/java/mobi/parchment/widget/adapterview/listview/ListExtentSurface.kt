// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview

private const val DEFAULT_ESTIMATED_EXTENT_PX = 96

/**
 * Thin bridge over package-private [ExtentSumTree] and [ItemExtentProvider].
 *
 * Uses O(log N) prefix queries with a sparse residual-delta B+ SumTree when the provider supplies
 * exact prefixes, and a run-length compressed [ExtentSumTree] otherwise so even 1,000,000+ row
 * lists jump and heal measured extents in logarithmic time.
 */
internal class ListExtentSurface(
    val itemCount: Int,
    val spacingPx: Int,
    private val provider: ItemExtentProvider?,
    private val vertical: Boolean,
    private val defaultExtentPx: Int = DEFAULT_ESTIMATED_EXTENT_PX,
) {
    private val prefixMode: Boolean
    private val deltas: ExtentSumTree.SparseDeltaTree?
    private val tree: ExtentSumTree?

    init {
        require(itemCount >= 0 && spacingPx >= 0 && defaultExtentPx > 0) {
            "Invalid list extent configuration."
        }
        val usePrefix = canUsePrefixMode(itemCount, provider, vertical)
        prefixMode = usePrefix
        if (usePrefix) {
            deltas = ExtentSumTree.SparseDeltaTree()
            tree = null
        } else {
            deltas = null
            val built = ExtentSumTree()
            populateInitialRuns(built)
            tree = built
        }
    }

    private fun populateInitialRuns(target: ExtentSumTree) {
        if (itemCount == 0) return
        if (provider == null) {
            val appended = target.appendRun(itemCount, defaultExtentPx.toLong() + spacingPx.toLong())
            check(appended) { "Failed to initialize uniform extent tree." }
            return
        }
        var runStep = -1L
        var runLen = 0
        for (index in 0 until itemCount) {
            val raw = provider.getItemExtent(index, null, vertical)
            val extent = if (raw > 0) raw else defaultExtentPx
            val step = extent.toLong() + spacingPx.toLong()
            if (step == runStep) {
                runLen++
            } else {
                if (runLen > 0) {
                    val flushed = target.appendRun(runLen, runStep)
                    check(flushed) { "Failed to append extent run." }
                }
                runStep = step
                runLen = 1
            }
        }
        if (runLen > 0) {
            val flushed = target.appendRun(runLen, runStep)
            check(flushed) { "Failed to append final extent run." }
        }
    }

    fun totalContentExtent(): Long {
        if (itemCount == 0) return 0L
        return (startOf(itemCount) - spacingPx.toLong()).coerceAtLeast(0L)
    }

    fun startOf(position: Int): Long {
        val clamped = position.coerceIn(0, itemCount)
        if (clamped == 0) return 0L
        return if (prefixMode) {
            val raw = requireNotNull(provider).getItemExtentPrefix(clamped, null, vertical)
            val delta = requireNotNull(deltas).prefixSum(clamped)
            (raw + clamped.toLong() * spacingPx.toLong() + delta).coerceAtLeast(0L)
        } else {
            requireNotNull(tree).start(clamped)
        }
    }

    fun extentOf(position: Int): Int {
        if (position !in 0 until itemCount) return defaultExtentPx
        val step = startOf(position + 1) - startOf(position)
        return (step - spacingPx.toLong()).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }

    fun firstIndexAt(offset: Long): Int {
        if (itemCount == 0 || offset <= 0L) return 0
        val target = offset + 1L
        return if (prefixMode) {
            findInPrefix(target)
        } else {
            requireNotNull(tree).find(target).coerceIn(0, itemCount - 1)
        }
    }

    fun observeMeasured(
        position: Int,
        measuredExtentPx: Int,
    ): Boolean {
        val valid = position in 0 until itemCount && measuredExtentPx > 0
        val previousExtent = if (valid) extentOf(position) else measuredExtentPx
        return if (!valid || previousExtent == measuredExtentPx) {
            false
        } else if (prefixMode) {
            val diff = measuredExtentPx.toLong() - previousExtent.toLong()
            requireNotNull(deltas).addDelta(position, diff)
        } else {
            requireNotNull(tree).setStep(position, measuredExtentPx.toLong() + spacingPx.toLong())
        }
    }

    private fun findInPrefix(minimumNextStart: Long): Int {
        var low = 0
        var high = itemCount - 1
        while (low < high) {
            val mid = (low + high) ushr 1
            if (startOf(mid + 1) < minimumNextStart) {
                low = mid + 1
            } else {
                high = mid
            }
        }
        return low
    }
}

private fun canUsePrefixMode(
    itemCount: Int,
    provider: ItemExtentProvider?,
    vertical: Boolean,
): Boolean {
    if (itemCount <= 0 || provider == null) return false
    val total = provider.getItemExtentPrefix(itemCount, null, vertical)
    val start = provider.getItemExtentPrefix(0, null, vertical)
    val maxAllowed = itemCount.toLong() * Int.MAX_VALUE.toLong()
    return start == 0L && total >= itemCount.toLong() && total <= maxAllowed
}
