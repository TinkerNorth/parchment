// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun ListPrints(
    cards: GalleryCards,
    compose: Boolean,
) {
    if (compose) {
        LazyColumn {
            items(cards.itemCount, key = cards::idAt) { index ->
                Box(Modifier.height(PRINT_HEIGHT_DP.dp)) { cards.Item(index, cards.idAt(index)) }
            }
        }
    } else {
        ParchmentList(0L, cards, rememberShelfStateStore(), Modifier.fillMaxSize())
    }
}

@Composable
internal fun ShelfPrints(
    cards: GalleryCards,
    compose: Boolean,
    modifier: Modifier,
) {
    if (compose) {
        LazyRow(modifier.wrapContentWidth(), reverseLayout = LocalLayoutDirection.current == LayoutDirection.Rtl) {
            items(cards.itemCount, key = cards::idAt) { index ->
                Box(Modifier.width(SHELF_PRINT_WIDTH_DP.dp)) { cards.Item(index, cards.idAt(index)) }
            }
        }
    } else {
        ParchmentShelf(0L, cards, rememberShelfStateStore(), modifier)
    }
}

@Composable
internal fun GridPrints(
    cards: GalleryCards,
    compose: Boolean,
) {
    if (compose) {
        LazyColumn {
            items((cards.itemCount + COLUMNS - 1) / COLUMNS) { row ->
                GridRow(cards, row * COLUMNS)
            }
        }
    } else {
        ParchmentGrid(0L, cards, COLUMNS, rememberShelfStateStore(), Modifier.fillMaxSize())
    }
}

private const val COLUMNS = 3

@Composable
private fun GridRow(
    cards: GalleryCards,
    start: Int,
) {
    Layout(
        content = {
            for (index in start until minOf(start + COLUMNS, cards.itemCount)) {
                cards.Item(index, cards.idAt(index))
            }
        },
    ) { cells, bounds ->
        val width = bounds.maxWidth / COLUMNS
        val height = PRINT_HEIGHT_DP.dp.roundToPx()
        val tiles = cells.map { it.measure(Constraints.fixed(width, height)) }
        val left = (bounds.maxWidth - tiles.size * width) / 2
        layout(bounds.maxWidth, height) {
            for ((column, tile) in tiles.withIndex()) tile.place(left + column * width, 0)
        }
    }
}
