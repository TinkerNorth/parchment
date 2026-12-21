// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import mobi.parchment.widget.adapterview.gridpatternview.MosaicGroup
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern

internal fun LazyListScope.mosaicGroups(
    pattern: MosaicPattern,
    itemCount: Int,
    spacingPx: Int,
    ratio: Float,
    tile: @Composable (Int) -> Unit,
) {
    groupSlots(pattern, itemCount, spacingPx, ratio) { first, count ->
        repeat(count) { offset -> tile(first + offset) }
    }
}

private inline fun LazyListScope.groupSlots(
    pattern: MosaicPattern,
    itemCount: Int,
    spacingPx: Int,
    ratio: Float,
    crossinline content: @Composable (Int, Int) -> Unit,
) {
    items(pattern.groupCount(itemCount), contentType = { pattern }) { group ->
        val first = group * pattern.capacity
        val count = minOf(pattern.capacity, itemCount - first)
        MosaicGroup(pattern, spacingPx, ratio) { content(first, count) }
    }
}

internal fun <Id : Any> LazyListScope.keyedMosaicGroups(
    pattern: MosaicPattern,
    ids: List<Id>,
    spacingPx: Int,
    ratio: Float,
    tile: @Composable (Id) -> Unit,
) {
    groupSlots(pattern, ids.size, spacingPx, ratio) { first, count ->
        repeat(count) { offset ->
            val id = ids[first + offset]
            key(id) { tile(id) }
        }
    }
}

internal fun MosaicPattern.groupCount(itemCount: Int): Int {
    require(itemCount >= 0) { "Item count must be nonnegative" }
    if (itemCount == 0) return 0
    require(capacity > 0) { "A mosaic pattern needs at least one tile" }
    return 1 + (itemCount - 1) / capacity
}
