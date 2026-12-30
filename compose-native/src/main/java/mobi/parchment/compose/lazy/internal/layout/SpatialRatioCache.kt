// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import mobi.parchment.engine.SpatialIndexEngine
import mobi.parchment.widget.adapterview.ItemAspectRatios

/** Captures only ratios requested by the engine, including justified lookahead beyond packedCount. */
internal class SpatialRatioCache(
    private val source: ItemAspectRatios,
) : SpatialIndexEngine.AspectRatioLookup {
    private var values = FloatArray(INITIAL_CAPACITY)
    private var count = 0
    private var revision = 0

    override fun getItemAspectRatio(position: Int): Float {
        if (position < count) return values[position]
        val started = revision
        val value = source.getItemAspectRatio(position)
        // A callback may have filled a longer prefix or reset the cache. Never
        // overwrite a committed ratio or skip a hole in the current prefix.
        if (position == count && started == revision) {
            if (position >= values.size) values = values.copyOf(values.size * 2)
            values[position] = value
            count = position + 1
        }
        return if (position < count) values[position] else value
    }

    fun clear() {
        revision++
        count = 0
    }

    fun validatePrefix(limit: Int): Int {
        val started = ++revision
        var firstChanged = limit
        count = minOf(count, limit)
        for (index in 0 until count) {
            val ratio = source.getItemAspectRatio(index)
            if (started != revision) return 0
            if (ratio != values[index]) {
                values[index] = ratio
                count = index + 1
                firstChanged = index
                break
            }
        }
        return firstChanged
    }

    private companion object {
        const val INITIAL_CAPACITY = 32
    }
}
