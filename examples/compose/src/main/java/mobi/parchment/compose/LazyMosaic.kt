// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import mobi.parchment.widget.adapterview.gridpatternview.MosaicGroup
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern

internal class LazyMosaic(
    val pattern: MosaicPattern,
    val spacingPx: Int,
    val ratio: Float,
)

internal fun LazyListScope.mosaicGroups(
    layout: LazyMosaic,
    itemCount: Int,
    tile: @Composable (Int) -> Unit,
) {
    groupSlots(layout, itemCount) { first, count ->
        repeat(count) { offset -> tile(first + offset) }
    }
}

private inline fun LazyListScope.groupSlots(
    layout: LazyMosaic,
    itemCount: Int,
    noinline groupKey: ((Int) -> Any)? = null,
    crossinline content: @Composable (Int, Int) -> Unit,
) {
    val pattern = layout.pattern
    items(pattern.groupCount(itemCount), key = groupKey, contentType = { pattern }) { group ->
        val first = group * pattern.capacity
        val count = minOf(pattern.capacity, itemCount - first)
        MosaicGroup(pattern, layout.spacingPx, layout.ratio) { content(first, count) }
    }
}

internal fun <Id : Any> LazyListScope.keyedMosaicGroups(
    layout: LazyMosaic,
    ids: List<Id>,
    groupKey: ((Int) -> Any)? = null,
    tile: @Composable (Id) -> Unit,
) {
    groupSlots(layout, ids.size, groupKey) { first, count ->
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
