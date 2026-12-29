// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.engine.ExtentSumEngine

/**
 * Pure-Kotlin extent surface directly wrapping `:library`'s pure-JVM [ExtentSumEngine] and
 * [ExtentSumEngine.SparseDeltaIndex].
 */
internal class ListExtentSurface(
    itemCount: Int,
    val spacingPx: Int,
    private val provider: ParchmentItemExtentProvider?,
    private val vertical: Boolean,
    private val defaultExtentPx: Int = DEFAULT_ESTIMATED_EXTENT_PX,
) {
    private var count: Int = itemCount
    private val prefixMode: Boolean
    private val deltas: ExtentSumEngine.SparseDeltaIndex?
    private val engine: ExtentSumEngine?

    val itemCount: Int
        get() = count

    init {
        require(itemCount >= 0 && spacingPx >= 0 && defaultExtentPx > 0) {
            "Invalid list extent configuration."
        }
        val usePrefix = canUsePrefixMode(itemCount, provider, vertical)
        prefixMode = usePrefix
        if (usePrefix) {
            deltas = ExtentSumEngine.SparseDeltaIndex()
            engine = null
        } else {
            deltas = null
            val built = ExtentSumEngine()
            appendExtentRuns(built, 0, itemCount, this)
            engine = built
        }
    }

    fun canInsertItemsBeforeTail(
        tailCount: Int,
        delta: Int,
    ): Boolean {
        val inBounds = tailCount in 0..count && delta >= 0 && delta <= Int.MAX_VALUE - count
        val prefixReady = delta == 0 || !prefixMode || canUsePrefixMode(count + delta, provider, vertical)
        return inBounds && prefixReady
    }

    fun insertItemsBeforeTail(
        tailCount: Int,
        delta: Int,
    ) {
        require(canInsertItemsBeforeTail(tailCount, delta)) {
            "Cannot insert $delta items before trailing $tailCount item(s)."
        }
        if (delta == 0) return
        val insertIndex = count - tailCount
        val nextCount = count + delta
        if (prefixMode) {
            if (tailCount > 0) requireNotNull(deltas).shiftPositionsFrom(insertIndex, delta)
        } else if (tailCount == 0) {
            appendExtentRuns(requireNotNull(engine), count, nextCount, this)
        } else {
            insertExtentRunsAt(requireNotNull(engine), insertIndex, delta, this)
        }
        count = nextCount
    }

    fun canSpliceInsertAt(
        insertIndex: Int,
        delta: Int,
        trimmedTailCount: Int = 0,
    ): Boolean {
        val validRange =
            insertIndex in 0..count && delta >= 0 && trimmedTailCount >= 0 && delta <= Int.MAX_VALUE - count
        val afterInsert = if (validRange) count + delta else -1
        val nextCount = afterInsert - trimmedTailCount
        return when {
            !validRange || trimmedTailCount > afterInsert -> false
            delta == 0 && trimmedTailCount == 0 -> true
            prefixMode -> nextCount == 0 || canUsePrefixMode(nextCount, provider, vertical)
            else -> provider == null
        }
    }

    fun spliceInsertAt(
        insertIndex: Int,
        delta: Int,
        trimmedTailCount: Int = 0,
        replaceLeading: Boolean = false,
    ) {
        require(canSpliceInsertAt(insertIndex, delta, trimmedTailCount)) {
            "Cannot splice insert $delta items at $insertIndex and trim $trimmedTailCount items."
        }
        if (delta == 0 && trimmedTailCount == 0 && !replaceLeading) return
        require(!replaceLeading || (insertIndex == 0 && count > 0))
        val newCount = count + delta - trimmedTailCount
        if (prefixMode) {
            val sparse = requireNotNull(deltas)
            if (replaceLeading) sparse.clearRange(0, 1)
            if (delta > 0) sparse.shiftPositionsFrom(insertIndex, delta)
            if (trimmedTailCount > 0) sparse.clearRange(newCount, Int.MAX_VALUE)
        } else {
            val target = requireNotNull(engine)
            val step = defaultExtentPx.toLong() + spacingPx.toLong()
            if (replaceLeading) check(target.setStep(0, step))
            if (delta > 0) {
                val inserted =
                    if (insertIndex == 0) {
                        target.prependRun(delta, step)
                    } else {
                        target.insertRunAt(insertIndex, delta, step)
                    }
                check(inserted) { "Failed to insert uniform extent run at $insertIndex." }
            }
            if (trimmedTailCount > 0) target.truncate(newCount)
        }
        count = newCount
    }

    fun truncateTail(newCount: Int) {
        require(newCount in 0..count) { "Truncated count $newCount out of 0..$count." }
        if (newCount == count) return
        if (prefixMode) {
            requireNotNull(deltas).clearRange(newCount, Int.MAX_VALUE)
        } else {
            requireNotNull(engine).truncate(newCount)
        }
        count = newCount
    }

    fun totalContentExtent(): Long = if (count == 0) 0L else (startOf(count) - spacingPx.toLong()).coerceAtLeast(0L)

    fun startOf(position: Int): Long {
        val clamped = position.coerceIn(0, count)
        if (clamped == 0) return 0L
        return if (prefixMode) {
            val raw = requireNotNull(provider).getItemExtentPrefix(clamped, vertical)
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
            requireNotNull(engine).start(clamped)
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
            var low = 0
            var high = count - 1
            while (low < high) {
                val mid = (low + high) ushr 1
                if (startOf(mid + 1) < target) low = mid + 1 else high = mid
            }
            low
        } else {
            requireNotNull(engine).find(target).coerceIn(0, count - 1)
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
            requireNotNull(deltas).addDelta(position, measuredExtentPx.toLong() - previousExtent.toLong())
        } else {
            requireNotNull(engine).setStep(position, measuredExtentPx.toLong() + spacingPx.toLong())
        }
    }

    private companion object {
        const val DEFAULT_ESTIMATED_EXTENT_PX = 96

        fun appendExtentRuns(
            target: ExtentSumEngine,
            startIndex: Int,
            endExclusive: Int,
            surface: ListExtentSurface,
        ) {
            val span = endExclusive - startIndex
            if (span <= 0) return
            val extentProvider = surface.provider
            if (extentProvider == null) {
                check(target.appendRun(span, surface.defaultExtentPx.toLong() + surface.spacingPx.toLong())) {
                    "Failed to append uniform extent run."
                }
                return
            }
            var runStep = -1L
            var runLen = 0
            for (index in startIndex until endExclusive) {
                val raw = extentProvider.getItemExtent(index, surface.vertical)
                val extent = if (raw > 0) raw else surface.defaultExtentPx
                val step = extent.toLong() + surface.spacingPx.toLong()
                if (step == runStep) {
                    runLen++
                } else {
                    if (runLen > 0) check(target.appendRun(runLen, runStep)) { "Failed to append extent run." }
                    runStep = step
                    runLen = 1
                }
            }
            if (runLen > 0) check(target.appendRun(runLen, runStep)) { "Failed to append final extent run." }
        }

        fun insertExtentRunsAt(
            target: ExtentSumEngine,
            insertIndex: Int,
            delta: Int,
            surface: ListExtentSurface,
        ) {
            if (delta <= 0) return
            if (surface.provider == null) {
                val step = surface.defaultExtentPx.toLong() + surface.spacingPx.toLong()
                check(target.insertRunAt(insertIndex, delta, step)) { "Failed to insert uniform extent run." }
            } else {
                val inserted = ExtentSumEngine()
                appendExtentRuns(inserted, insertIndex, insertIndex + delta, surface)
                check(target.spliceInsertAt(insertIndex, inserted)) { "Failed to splice extent runs at $insertIndex." }
            }
        }

        fun canUsePrefixMode(
            itemCount: Int,
            provider: ParchmentItemExtentProvider?,
            vertical: Boolean,
        ): Boolean {
            if (itemCount <= 0 || provider == null) return false
            val total = provider.getItemExtentPrefix(itemCount, vertical)
            val start = provider.getItemExtentPrefix(0, vertical)
            val maxAllowed = itemCount.toLong() * Int.MAX_VALUE.toLong()
            return start == 0L && total >= itemCount.toLong() && total <= maxAllowed
        }
    }
}
