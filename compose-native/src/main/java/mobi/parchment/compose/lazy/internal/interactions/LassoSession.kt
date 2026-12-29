// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.interactions

import androidx.collection.MutableLongSet
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentSelectionState

/** One immutable starting selection. Every preview is a single edit against that starting order. */
internal class LassoSession(
    @JvmField var anchorIndex: Int,
    @JvmField val anchorKey: Long,
    @JvmField val targetSelected: Boolean,
    @JvmField val preLassoSelection: ParchmentKeySet,
) {
    @JvmField var currentIndex = anchorIndex

    @JvmField var cursorKey = anchorKey
    private var appliedKeys = LongArray(0)
    private var appliedCount = 0
    private var lastPreview: ParchmentKeySet? = null

    fun apply(
        selection: ParchmentSelectionState,
        keys: List<Long>,
        index: Int,
    ): Boolean {
        anchorIndex = keys.locate(anchorIndex, anchorKey)
        if (anchorIndex < 0) return selection.publish(preLassoSelection)
        currentIndex = index.coerceIn(keys.indices)
        cursorKey = keys[currentIndex]
        val start = minOf(anchorIndex, currentIndex)
        val count = maxOf(anchorIndex, currentIndex) - start + 1
        val reusable = lastPreview === selection.keySet && count == appliedCount
        return if (reusable && matches(keys, start, count)) false else applyRange(selection, keys, start, count)
    }

    private fun applyRange(
        selection: ParchmentSelectionState,
        keys: List<Long>,
        start: Int,
        count: Int,
    ): Boolean {
        if (count > appliedKeys.size) appliedKeys = LongArray(maxOf(count, appliedKeys.size * 2))
        for (i in 0 until count) appliedKeys[i] = keys[start + i]
        appliedCount = count
        val next =
            if (targetSelected) {
                preLassoSelection.append(count) { appliedKeys[it] }
            } else {
                val removed = MutableLongSet(count)
                for (i in 0 until count) removed.add(appliedKeys[i])
                preLassoSelection.excluding(removed)
            }
        val changed = selection.publish(next)
        lastPreview = selection.keySet
        return changed
    }

    private fun matches(
        keys: List<Long>,
        start: Int,
        count: Int,
    ): Boolean {
        for (i in 0 until count) {
            if (keys[start + i] != appliedKeys[i]) return false
        }
        return true
    }
}

internal fun List<Long>.locate(
    hint: Int,
    key: Long,
): Int = if (hint in indices && this[hint] == key) hint else indexOf(key)
