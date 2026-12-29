// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.listview

private const val DEFAULT_ESTIMATED_EXTENT_PX = 96

/**
 * Thin bridge over package-private [ExtentSumTree] and [ItemExtentProvider].
 *
 * Uses O(log N) prefix queries with a sparse residual-delta B+ SumTree when the provider supplies
 * exact prefixes, and a run-length compressed [ExtentSumTree] otherwise so even 1,000,000+ row
 * lists jump, prepend, trim, and heal measured extents in logarithmic time.
 */
internal class ListExtentSurface(
    itemCount: Int,
    val spacingPx: Int,
    private val provider: ItemExtentProvider?,
    private val vertical: Boolean,
    private val defaultExtentPx: Int = DEFAULT_ESTIMATED_EXTENT_PX,
) {
    private var count: Int = itemCount
    private val prefixMode: Boolean
    private val deltas: ExtentSumTree.SparseDeltaTree?
    private val tree: ExtentSumTree?
    private val runParams: ExtentRunParams = ExtentRunParams(provider, vertical, defaultExtentPx, spacingPx)

    val itemCount: Int
        get() = count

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
            appendExtentRuns(built, 0, itemCount, runParams)
            tree = built
        }
    }

    fun canAppend(delta: Int): Boolean {
        if (delta < 0 || delta > Int.MAX_VALUE - count) return false
        return delta == 0 || !prefixMode || canUsePrefixMode(count + delta, provider, vertical)
    }

    fun appendItems(delta: Int) {
        require(delta >= 0) { "Append delta must be nonnegative." }
        if (delta == 0) return
        require(delta <= Int.MAX_VALUE - count) { "Appended item count overflows Int." }
        val startIndex = count
        val nextCount = startIndex + delta
        if (prefixMode) {
            require(canUsePrefixMode(nextCount, provider, vertical)) {
                "Prefix provider cannot serve appended item count $nextCount."
            }
        } else {
            appendExtentRuns(requireNotNull(tree), startIndex, nextCount, runParams)
        }
        count = nextCount
    }

    fun canSplicePrepend(
        delta: Int,
        trimmedTailCount: Int = 0,
    ): Boolean {
        val validRange =
            delta >= 0 &&
                trimmedTailCount >= 0 &&
                delta <= Int.MAX_VALUE - count
        val afterPrepend = if (validRange) count + delta else -1
        if (!validRange || trimmedTailCount > afterPrepend) return false
        val nextCount = afterPrepend - trimmedTailCount
        return when {
            delta == 0 && trimmedTailCount == 0 -> true
            prefixMode -> nextCount == 0 || canUsePrefixMode(nextCount, provider, vertical)
            else -> provider == null
        }
    }

    fun splicePrepend(delta: Int) {
        require(delta >= 0) { "Prepend delta must be nonnegative." }
        if (delta == 0) return
        require(canSplicePrepend(delta)) { "Cannot splice prepend of $delta items." }
        val nextCount = count + delta
        if (prefixMode) {
            requireNotNull(deltas).shiftPositions(delta)
        } else {
            val step = defaultExtentPx.toLong() + spacingPx.toLong()
            val prepended = requireNotNull(tree).prependRun(delta, step)
            check(prepended) { "Failed to prepend uniform extent run." }
        }
        count = nextCount
    }

    fun splicePrependAndTrim(
        prependedCount: Int,
        trimmedTailCount: Int,
    ) {
        require(prependedCount >= 0 && trimmedTailCount >= 0) {
            "Prepend and trim counts must be nonnegative."
        }
        if (prependedCount == 0 && trimmedTailCount == 0) return
        require(canSplicePrepend(prependedCount, trimmedTailCount)) {
            "Cannot splice prepend $prependedCount and trim $trimmedTailCount items."
        }
        val newCount = count + prependedCount - trimmedTailCount
        if (prefixMode) {
            val sparse = requireNotNull(deltas)
            if (prependedCount > 0) sparse.shiftPositions(prependedCount)
            if (trimmedTailCount > 0) sparse.clearRange(newCount, Int.MAX_VALUE)
            count = newCount
        } else {
            if (prependedCount > 0) {
                splicePrepend(prependedCount)
            }
            if (trimmedTailCount > 0) {
                requireNotNull(tree).truncate(newCount)
                count = newCount
            }
        }
    }

    fun totalContentExtent(): Long {
        if (count == 0) return 0L
        return (startOf(count) - spacingPx.toLong()).coerceAtLeast(0L)
    }

    fun startOf(position: Int): Long {
        val clamped = position.coerceIn(0, count)
        if (clamped == 0) return 0L
        return if (prefixMode) {
            val raw = requireNotNull(provider).getItemExtentPrefix(clamped, null, vertical)
            val delta = requireNotNull(deltas).prefixSum(clamped)
            val spacing = clamped.toLong() * spacingPx.toLong()
            val s1 = raw + spacing
            val withSpacing = if (((raw xor s1) and (spacing xor s1)) < 0L) Long.MAX_VALUE else s1
            val s2 = withSpacing + delta
            val total =
                if (((withSpacing xor s2) and (delta xor s2)) >= 0L) {
                    s2
                } else if (withSpacing >= 0L) {
                    Long.MAX_VALUE
                } else {
                    Long.MIN_VALUE
                }
            total.coerceAtLeast(0L)
        } else {
            requireNotNull(tree).start(clamped)
        }
    }

    fun extentOf(position: Int): Int {
        if (position !in 0 until count) return defaultExtentPx
        val step = startOf(position + 1) - startOf(position)
        return (step - spacingPx.toLong()).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    }

    fun firstIndexAt(offset: Long): Int {
        if (count == 0 || offset <= 0L) return 0
        val target = if (offset == Long.MAX_VALUE) Long.MAX_VALUE else offset + 1L
        return if (prefixMode) {
            findIndexInPrefix(count, target, ::startOf)
        } else {
            requireNotNull(tree).find(target).coerceIn(0, count - 1)
        }
    }

    fun observeMeasured(
        position: Int,
        measuredExtentPx: Int,
    ): Boolean {
        val valid = position in 0 until count && measuredExtentPx > 0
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
}
