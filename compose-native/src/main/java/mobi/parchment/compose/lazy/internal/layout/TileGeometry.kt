// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.layout

/** Leave room for padding, mirroring and the far edge of a retained offscreen child. */
internal fun Long.boundedTileEdge(
    itemExtent: Int,
    viewportExtent: Int,
): Int {
    val margin = viewportExtent.toLong() + itemExtent
    return coerceIn(Int.MIN_VALUE + margin, Int.MAX_VALUE - margin).toInt()
}
