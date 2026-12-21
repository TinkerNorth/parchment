// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.shelf

import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import mobi.parchment.compose.ParchmentGrid
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout

@Composable
fun Reader(
    id: Long,
    adapter: Adapter,
    modifier: Modifier = Modifier,
) {
    val state: ShelfStateStore = rememberShelfStateStore()
    ParchmentShelf(id, adapter, state, modifier)
}

@Composable
fun ListReader(
    id: Long,
    adapter: Adapter,
    modifier: Modifier = Modifier,
) {
    ParchmentList(id, adapter, rememberShelfStateStore(), modifier)
}

@Composable
fun GridReader(
    id: Long,
    adapter: Adapter,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    ParchmentGrid(id, adapter, columns, rememberShelfStateStore(), modifier)
}

@Composable
fun PatternGridReader(
    id: Long,
    adapter: Adapter,
    layout: SectionLayout,
    modifier: Modifier = Modifier,
) {
    ParchmentPatternGrid(id, adapter, layout, rememberShelfStateStore(), modifier)
}
