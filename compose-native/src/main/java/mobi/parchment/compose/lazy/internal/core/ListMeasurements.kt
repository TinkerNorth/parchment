// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.core

import androidx.collection.MutableIntList
import androidx.collection.MutableLongIntMap
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.engine.ExtentSumEngine

/** Capture keys at measurement time. A lazy key callback can already refer to newer data at edit time. */
internal class ListMeasurements(
    private var snapshot: ParchmentSnapshot,
    private val uniform: ExtentSumEngine?,
    private val indexed: PositionEstimates?,
    private val defaultStep: Long,
) {
    private val keys = MutableLongIntMap()

    fun record(
        position: Int,
        retain: Boolean,
    ) {
        val key = snapshot.idAt(position)
        if (retain) keys[key] = position else keys.remove(key)
    }

    fun update(
        next: ParchmentSnapshot,
        insertIndex: Int = snapshot.itemCount,
        delta: Int = 0,
        replaceLeading: Boolean = false,
    ): Boolean {
        if (snapshot === next) return false
        var mismatches: MutableIntList? = null
        keys.removeIf { key, position ->
            val target = if (position >= insertIndex) position + delta else position
            val removed = (position == 0 && replaceLeading) || target >= next.itemCount
            val replaced = !removed && key != next.idAt(target)
            if (replaced) {
                val positions = mismatches ?: MutableIntList().also { mismatches = it }
                positions.add(target)
            } else if (!removed && target != position) {
                keys[key] = target
            }
            removed || replaced
        }
        snapshot = next
        return discard(mismatches)
    }

    private fun discard(invalid: MutableIntList?): Boolean {
        if (invalid == null) return false
        if (uniform != null) {
            invalid.forEach { check(uniform.setStep(it, defaultStep)) }
        } else {
            val estimates = checkNotNull(indexed)
            estimates.rebase(estimates.measured.remove(invalid))
        }
        return true
    }
}
