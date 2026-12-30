// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.interactions

import androidx.compose.foundation.gestures.Orientation
import mobi.parchment.compose.lazy.ParchmentLayoutInfo

/** Shared grid geometry for range selection, keyboard reordering, and pointer drop targets. */
internal object ParchmentGridNavigation {
    fun step(
        info: ParchmentLayoutInfo,
        horizontal: Int,
        vertical: Int,
        reversed: Boolean,
        rtl: Boolean,
    ): Int {
        val lanes = laneCount(info)
        val verticalList = info.orientation == Orientation.Vertical
        val main = if (verticalList) vertical else horizontal
        val cross = if (verticalList) horizontal else vertical
        return when {
            main != 0 -> main * if (reversed) -lanes else lanes
            lanes == 1 -> 0
            verticalList && rtl -> -cross
            else -> cross
        }
    }

    fun laneCount(info: ParchmentLayoutInfo): Int {
        val items = info.visibleItemsInfo
        if (items.size < 2) return 1
        val vertical = info.orientation == Orientation.Vertical
        val first = items[0].offset
        val cross = if (vertical) first.x else first.y
        var previous = if (vertical) first.y else first.x
        var lanes = 1
        var run = 1
        for (i in 1 until items.size) {
            val offset = items[i].offset
            val main = if (vertical) offset.y else offset.x
            val across = if (vertical) offset.x else offset.y
            run = if (previous == main) run + 1 else 1
            previous = main
            if (across != cross) lanes = maxOf(lanes, 2)
            lanes = maxOf(lanes, run)
        }
        return lanes
    }
}
