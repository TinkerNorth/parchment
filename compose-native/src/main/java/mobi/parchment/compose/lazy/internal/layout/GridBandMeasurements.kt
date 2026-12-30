// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

import androidx.collection.MutableLongIntMap
import mobi.parchment.compose.lazy.ParchmentSnapshot
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.engine.GridSpanEngine

/** Keep the keys of every member of a band whose measured maximum differs from the estimate. */
internal class GridBandMeasurements {
    private val positions = MutableLongIntMap()

    fun clear() = positions.clear()

    fun record(
        pass: GridMeasurePass,
        band: Int,
        height: Int,
    ) {
        val count = pass.provider.itemCount
        val first = pass.spans.firstInBand(band, count)
        val end = pass.spans.firstInBand(band + 1, count)
        for (position in first until end) {
            val key = pass.provider.idAt(position)
            if (height == ESTIMATE) positions.remove(key) else positions[key] = position
        }
    }

    /** Only whole bands with unchanged packing survive the splice. Check their actual keys too. */
    fun update(
        next: ParchmentSnapshot,
        spans: GridSpanEngine,
        bands: ListExtentSurface,
        retainedItems: Int,
        shift: Int = 0,
    ): Boolean {
        if (positions.isEmpty()) return false
        var discarded = false
        positions.removeIf { key, position ->
            val removed = position >= retainedItems - shift
            val target = if (removed) -1 else position + shift
            val replaced = !removed && next.idAt(target) != key
            if (replaced) {
                bands.observeMeasured(spans.band(target), ESTIMATE)
                discarded = true
            } else if (!removed && shift != 0) {
                positions[key] = target
            }
            removed || replaced
        }
        if (discarded) positions.removeIf { _, index -> bands.extentOf(spans.band(index)) == ESTIMATE }
        return discarded
    }

    companion object {
        const val ESTIMATE = 96
    }
}
