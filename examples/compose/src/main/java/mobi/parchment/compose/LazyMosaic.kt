// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import mobi.parchment.widget.adapterview.gridpatternview.MosaicGroup
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern

internal fun LazyListScope.mosaicGroups(
    pattern: MosaicPattern,
    itemCount: Int,
    spacingPx: Int,
    ratio: Float,
    tile: @Composable (Int) -> Unit,
) {
    items(pattern.groupCount(itemCount), contentType = { pattern }) { group ->
        val first = group * pattern.capacity
        val count = minOf(pattern.capacity, itemCount - first)
        MosaicGroup(pattern, spacingPx, ratio) {
            repeat(count) { offset -> tile(first + offset) }
        }
    }
}

internal fun MosaicPattern.groupCount(itemCount: Int): Int {
    require(itemCount >= 0) { "Item count must be nonnegative" }
    if (itemCount == 0) return 0
    require(capacity > 0) { "A mosaic pattern needs at least one tile" }
    return 1 + (itemCount - 1) / capacity
}
