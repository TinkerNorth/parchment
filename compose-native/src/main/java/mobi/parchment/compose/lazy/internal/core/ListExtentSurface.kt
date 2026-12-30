// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import mobi.parchment.compose.lazy.ParchmentItemExtentProvider
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.engine.ExtentSumEngine

/** Indexed positions for lists, shelves and grid bands. */
internal class ListExtentSurface(
    itemCount: Int,
    val spacingPx: Int,
    provider: ParchmentItemExtentProvider?,
    vertical: Boolean,
    private val defaultExtentPx: Int = DEFAULT_ESTIMATED_EXTENT_PX,
    snapshot: ParchmentSnapshot? = null,
) {
    private var count = itemCount
    private val uniform: ExtentSumEngine?
    private val indexed: PositionEstimates?
    val keys: ListMeasurements?

    val itemCount: Int
        get() = count

    val usesPrefix: Boolean
        get() = indexed?.usesPrefix == true

    init {
        require(itemCount >= 0 && spacingPx >= 0 && defaultExtentPx > 0) {
            "Invalid list extent configuration."
        }
        if (provider == null) {
            uniform = ExtentSumEngine()
            if (count > 0) check(uniform.appendRun(count, defaultExtentPx.toLong() + spacingPx))
            indexed = null
        } else {
            uniform = null
            indexed = PositionEstimates(provider, vertical, defaultExtentPx, count)
        }
        keys = snapshot?.let { ListMeasurements(it, uniform, indexed, defaultExtentPx.toLong() + spacingPx) }
    }

    fun canInsertItemsBeforeTail(
        tailCount: Int,
        delta: Int,
    ): Boolean = tailCount in 0..count && delta in 0..(Int.MAX_VALUE - count)

    fun insertItemsBeforeTail(
        tailCount: Int,
        delta: Int,
    ) {
        require(canInsertItemsBeforeTail(tailCount, delta)) {
            "Cannot insert $delta items before trailing $tailCount item(s)."
        }
        spliceInsertAt(count - tailCount, delta)
    }

    fun canSpliceInsertAt(
        insertIndex: Int,
        delta: Int,
        trimmedTailCount: Int = 0,
    ): Boolean =
        insertIndex in 0..count &&
            delta in 0..(Int.MAX_VALUE - count) &&
            trimmedTailCount in 0..(count + delta)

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
        if (uniform != null) {
            val step = defaultExtentPx.toLong() + spacingPx
            if (replaceLeading) check(uniform.setStep(0, step))
            if (delta > 0) check(uniform.insertRunAt(insertIndex, delta, step))
            if (trimmedTailCount > 0) uniform.truncate(newCount)
        } else {
            checkNotNull(indexed).splice(insertIndex, delta, newCount, replaceLeading)
        }
        count = newCount
    }

    fun truncateTail(newCount: Int) {
        require(newCount in 0..count) { "Truncated count $newCount out of 0..$count." }
        spliceInsertAt(count, 0, count - newCount)
    }

    fun totalContentExtent(): Long = if (count == 0) 0L else startOf(count) - spacingPx

    fun startOf(position: Int): Long {
        val clamped = position.coerceIn(0, count)
        return uniform?.start(clamped) ?: (checkNotNull(indexed).startOf(clamped) + clamped.toLong() * spacingPx)
    }

    fun extentOf(position: Int): Int {
        if (position !in 0 until count) return defaultExtentPx
        return indexed?.extentOf(position) ?: (checkNotNull(uniform).stepAt(position) - spacingPx).toInt()
    }

    fun firstIndexAt(offset: Long): Int {
        if (count == 0 || offset <= 0L) return 0
        val target = if (offset == Long.MAX_VALUE) Long.MAX_VALUE else offset + 1L
        return if (uniform != null) {
            uniform.find(target).coerceIn(0, count - 1)
        } else {
            checkNotNull(indexed).firstIndexAt(target, spacingPx)
        }
    }

    fun observeMeasured(
        position: Int,
        measuredExtentPx: Int,
    ): Boolean {
        if (position !in 0 until count || measuredExtentPx <= 0) return false
        val previous = extentOf(position)
        if (indexed != null) {
            val first = indexed.measured.record(position, measuredExtentPx, previous)
            if (first) keys?.record(position, retain = true)
        } else if (previous != measuredExtentPx) {
            check(checkNotNull(uniform).setStep(position, measuredExtentPx.toLong() + spacingPx))
            if (previous == defaultExtentPx || measuredExtentPx == defaultExtentPx) {
                keys?.record(position, retain = measuredExtentPx != defaultExtentPx)
            }
        }
        return previous != measuredExtentPx
    }

    private companion object {
        const val DEFAULT_ESTIMATED_EXTENT_PX = 96
    }
}
