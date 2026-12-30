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

    override fun getItemAspectRatio(position: Int): Float {
        if (position < count) return values[position]
        val value = source.getItemAspectRatio(position)
        if (position >= values.size) values = values.copyOf(values.size * 2)
        values[position] = value
        count = position + 1
        return value
    }

    fun clear() {
        count = 0
    }

    fun validatePrefix(limit: Int): Int {
        count = minOf(count, limit)
        for (index in 0 until count) {
            val ratio = source.getItemAspectRatio(index)
            if (ratio != values[index]) {
                values[index] = ratio
                count = index + 1
                return index
            }
        }
        return limit
    }

    private companion object {
        const val INITIAL_CAPACITY = 32
    }
}
